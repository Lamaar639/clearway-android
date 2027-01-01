package com.clearway.nav.data

import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.TrafficHotspot
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dynamic per-road name and speed limit context resolved from OpenStreetMap tags.
 */
@Serializable
data class RoadSpeedContext(
    val roadName: String?,
    val speedLimitMph: Int?
)

/**
 * Fetches live roadworks, closures, hazards, and per-road speed limits strictly from the
 * **Overpass API (OpenStreetMap)**, merged with persisted user-submitted reports.
 * Zero TomTom or simulated/demo data.
 */
class RoadSituationsRepository(
    private val fetchPostForm: suspend (String, Map<String, String>) -> Result<String> = { url, form ->
        NetworkClient.postForm(url, form)
    },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    /**
     * Loads real [RoadSituation]s (persisted user reports + live/cached OSM Overpass data)
     * and derived ambient [TrafficHotspot]s around [center].
     */
    suspend fun fetchSituationsAndHotspots(
        center: GeoPoint,
        radiusDegrees: Double = 0.055
    ): Pair<List<RoadSituation>, List<TrafficHotspot>> {
        val now = System.currentTimeMillis()
        val areaKey = areaKey(center)
        val south = center.lat - radiusDegrees
        val west = center.lon - radiusDegrees * 1.4
        val north = center.lat + radiusDegrees
        val east = center.lon + radiusDegrees * 1.4

        val liveSituations: List<RoadSituation> = if (isOffline()) {
            loadCachedSituations(areaKey, allowStale = true)
        } else {
            val fresh = loadCachedSituations(areaKey, allowStale = false)
            if (fresh.isNotEmpty()) {
                fresh
            } else {
                val osmSituations = fetchOverpassSituations(south, west, north, east, now)
                if (osmSituations.isNotEmpty()) {
                    runCatching { NetworkClient.json.encodeToString(osmSituations) }
                        .getOrNull()
                        ?.let { encoded ->
                            offlineCache.put(NS_SITUATIONS, areaKey, encoded, SITUATIONS_TTL_MS, now)
                        }
                    osmSituations
                } else {
                    loadCachedSituations(areaKey, allowStale = true)
                }
            }
        }

        val merged = LinkedHashMap<String, RoadSituation>()
        loadUserReports().forEach { merged[it.id] = it }
        liveSituations.forEach { merged.putIfAbsent(it.id, it) }

        val situations = merged.values.toList()
        val hotspots = buildTrafficHotspots(situations)
        return situations to hotspots
    }

    /**
     * Derives ambient [TrafficHotspot] points strictly from real OSM & user-reported [situations].
     */
    fun buildTrafficHotspots(situations: List<RoadSituation>): List<TrafficHotspot> {
        if (situations.isEmpty()) return emptyList()
        val hotspots = ArrayList<TrafficHotspot>(situations.size * 3)
        for (sit in situations) {
            val baseIntensity = when (sit.severity) {
                Severity.LOW -> 0.30f
                Severity.MODERATE -> 0.56f
                Severity.HIGH -> 0.80f
                Severity.CRITICAL -> 1.0f
            }
            val delayLabel = if (sit.delayMinutes > 0) "${sit.delayMinutes} min" else null
            hotspots.add(
                TrafficHotspot(
                    id = "hs_${sit.id}_c",
                    location = sit.location,
                    intensity = baseIntensity,
                    delayLabel = delayLabel
                )
            )
            sit.affectedSegment.forEachIndexed { idx, pt ->
                hotspots.add(
                    TrafficHotspot(
                        id = "hs_${sit.id}_$idx",
                        location = pt,
                        intensity = (baseIntensity * 0.72f).coerceIn(0.25f, 1.0f),
                        delayLabel = null
                    )
                )
            }
        }
        return hotspots
    }

    /**
     * Persists a user-submitted [RoadSituation] so it survives restarts and offline mode.
     */
    fun saveUserReport(report: RoadSituation) {
        val encoded = runCatching { NetworkClient.json.encodeToString(report) }.getOrNull() ?: return
        offlineCache.put(NS_USER_REPORTS, report.id, encoded, USER_REPORT_TTL_MS, report.timestampMs)
    }

    /**
     * Loads all persisted user-submitted [RoadSituation]s, newest first.
     */
    fun loadUserReports(): List<RoadSituation> =
        offlineCache.listPayloads(NS_USER_REPORTS).mapNotNull { raw ->
            runCatching { NetworkClient.json.decodeFromString<RoadSituation>(raw) }.getOrNull()
        }

    /**
     * Queries Overpass API for the closest highway way around [point] to resolve its
     * real OSM road name and speed limit in mph, cached for 30 days on a `%.3f` grid.
     */
    suspend fun fetchRoadSpeedContext(point: GeoPoint): RoadSpeedContext? {
        val speedKey = speedKey(point)
        offlineCache.getFresh(NS_ROAD_SPEED, speedKey)
            ?.let { raw -> runCatching { NetworkClient.json.decodeFromString<RoadSpeedContext>(raw) }.getOrNull() }
            ?.let { return it }

        if (isOffline()) {
            return offlineCache.getStale(NS_ROAD_SPEED, speedKey)
                ?.let { raw -> runCatching { NetworkClient.json.decodeFromString<RoadSpeedContext>(raw) }.getOrNull() }
        }

        val query = String.format(
            Locale.US,
            "[out:json][timeout:6];way(around:35,%.6f,%.6f)[\"highway\"];out tags 5;",
            point.lat,
            point.lon
        )
        val fetched = postOverpassWithFailover(query, fetchPostForm)
            .mapCatching { parseOverpassRoadContextJson(it) }
            .getOrNull()

        if (fetched != null) {
            runCatching { NetworkClient.json.encodeToString(fetched) }
                .getOrNull()
                ?.let { encoded ->
                    offlineCache.put(NS_ROAD_SPEED, speedKey, encoded, ROAD_SPEED_TTL_MS)
                }
            return fetched
        }

        return offlineCache.getStale(NS_ROAD_SPEED, speedKey)
            ?.let { raw -> runCatching { NetworkClient.json.decodeFromString<RoadSpeedContext>(raw) }.getOrNull() }
    }

    /**
     * Fetches motorway services, rest areas, fuel stations, and public toilets across [boxes]
     * for offline corridor prewarming.
     */
    suspend fun fetchCorridorServices(boxes: List<CorridorBounds>): List<SearchPlace> {
        if (boxes.isEmpty() || isOffline()) return emptyList()
        val collected = LinkedHashMap<String, SearchPlace>()
        for (box in boxes) {
            val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", box.south, box.west, box.north, box.east)
            val query = """
                [out:json][timeout:12];
                (
                  node["highway"~"^(services|rest_area)$"]($bbox);
                  way["highway"~"^(services|rest_area)$"]($bbox);
                  node["amenity"~"^(fuel|toilets)$"]($bbox);
                  way["amenity"~"^(fuel|toilets)$"]($bbox);
                );
                out center 40;
            """.trimIndent()
            val raw = postOverpassWithFailover(query, fetchPostForm).getOrNull() ?: continue
            parseOverpassServicesJson(raw).forEach { place ->
                collected.putIfAbsent(place.id, place)
            }
        }
        return collected.values.toList()
    }

    internal fun parseOverpassServicesJson(rawJson: String): List<SearchPlace> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val elements = root["elements"] as? JsonArray ?: return emptyList()

        return elements.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val tags = obj["tags"] as? JsonObject ?: return@mapNotNull null
            val idVal = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull ?: "node"
            val point = extractOverpassPoint(obj) ?: return@mapNotNull null

            val highwayTag = tags["highway"]?.jsonPrimitive?.contentOrNull
            val amenityTag = tags["amenity"]?.jsonPrimitive?.contentOrNull
            val category = when {
                highwayTag == "services" -> "services"
                highwayTag == "rest_area" -> "rest_area"
                amenityTag == "fuel" -> "fuel"
                amenityTag == "toilets" -> "toilets"
                else -> "services"
            }
            val defaultLabel = when (category) {
                "services" -> "Motorway Services"
                "rest_area" -> "Rest Area"
                "fuel" -> "Fuel Station"
                "toilets" -> "Public Toilets"
                else -> "Roadside Services"
            }
            val name = tags["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: tags["brand"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { "$it ($defaultLabel)" }
                ?: defaultLabel
            val subtitle = listOfNotNull(
                tags["brand"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && !name.contains(it, ignoreCase = true) },
                tags["operator"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                defaultLabel
            ).distinct().joinToString(" · ")

            SearchPlace(
                id = "osm_svc_${typeStr}_$idVal",
                name = name,
                subtitle = subtitle.ifBlank { defaultLabel },
                location = point,
                category = category
            )
        }
    }

    /**
     * Returns the count of cached road speed zones persisted offline.
     */
    fun cachedSpeedZoneCount(): Int = offlineCache.countEntries(NS_ROAD_SPEED)

    private fun loadCachedSituations(areaKey: String, allowStale: Boolean): List<RoadSituation> {
        val raw = if (allowStale) {
            offlineCache.getStale(NS_SITUATIONS, areaKey)
        } else {
            offlineCache.getFresh(NS_SITUATIONS, areaKey)
        } ?: return emptyList()
        return runCatching {
            NetworkClient.json.decodeFromString<List<RoadSituation>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun areaKey(center: GeoPoint): String =
        String.format(Locale.US, "%.2f,%.2f", center.lat, center.lon)

    private fun speedKey(point: GeoPoint): String =
        String.format(Locale.US, "%.3f,%.3f", point.lat, point.lon)

    internal fun parseOverpassRoadContextJson(rawJson: String): RoadSpeedContext? {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val elements = root["elements"] as? JsonArray ?: return null

        var bestContext: RoadSpeedContext? = null
        var bestScore = -1

        for (el in elements) {
            val obj = el as? JsonObject ?: continue
            val tags = obj["tags"] as? JsonObject ?: continue
            val highwayTag = tags["highway"]?.jsonPrimitive?.contentOrNull
            val maxspeedTag = tags["maxspeed"]?.jsonPrimitive?.contentOrNull
            val roadName = tags["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: tags["ref"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val speedLimitMph = parseMaxSpeedMph(maxspeedTag, highwayTag)

            if (roadName == null && speedLimitMph == null) continue

            val score = buildPriorityScore(highwayTag, hasExplicitMaxspeed = maxspeedTag != null, hasName = roadName != null)
            if (score > bestScore) {
                bestScore = score
                bestContext = RoadSpeedContext(roadName = roadName, speedLimitMph = speedLimitMph)
            }
        }
        return bestContext
    }

    internal fun parseMaxSpeedMph(maxspeedTag: String?, highwayTag: String?): Int? =
        resolveMaxSpeedMph(maxspeedTag, highwayTag)

    private fun buildPriorityScore(highwayTag: String?, hasExplicitMaxspeed: Boolean, hasName: Boolean): Int {
        val classScore = when (highwayTag?.lowercase(Locale.US)) {
            "motorway", "trunk" -> 40
            "primary", "secondary" -> 35
            "tertiary", "unclassified", "residential" -> 30
            "motorway_link", "trunk_link", "primary_link", "secondary_link" -> 20
            "living_street", "service" -> 10
            else -> 5
        }
        return classScore + (if (hasExplicitMaxspeed) 50 else 0) + (if (hasName) 20 else 0)
    }

    private suspend fun fetchOverpassSituations(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        nowMs: Long
    ): List<RoadSituation> {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", south, west, north, east)
        val query = """
            [out:json][timeout:10];
            (
              way["highway"="construction"]($bbox);
              way["construction"]($bbox);
              node["barrier"="road_block"]($bbox);
              node["hazard"]($bbox);
              node["highway"="traffic_signals"]($bbox);
            );
            out center 35;
        """.trimIndent()

        return postOverpassWithFailover(query, fetchPostForm)
            .mapCatching { parseOverpassJson(it, nowMs) }
            .getOrDefault(emptyList())
    }

    internal fun parseOverpassJson(
        rawJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<RoadSituation> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val elements = root["elements"] as? JsonArray ?: return emptyList()

        val result = ArrayList<RoadSituation>()
        var signalsCount = 0
        for (el in elements) {
            val obj = el as? JsonObject ?: continue
            val tags = obj["tags"] as? JsonObject ?: continue
            val idVal = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull ?: "node"

            val point = extractOverpassPoint(obj) ?: continue
            val roadName = tags["name"]?.jsonPrimitive?.contentOrNull
                ?: tags["ref"]?.jsonPrimitive?.contentOrNull
                ?: "Local Road"

            val highwayTag = tags["highway"]?.jsonPrimitive?.contentOrNull
            val constructionTag = tags["construction"]?.jsonPrimitive?.contentOrNull
            val barrierTag = tags["barrier"]?.jsonPrimitive?.contentOrNull
            val hazardTag = tags["hazard"]?.jsonPrimitive?.contentOrNull

            // Cap traffic signals to keep the map calm and avoid cluttering roadworks markers.
            if (highwayTag == "traffic_signals" && constructionTag == null && barrierTag == null && hazardTag == null) {
                if (signalsCount >= 6) continue
                signalsCount++
                result.add(
                    RoadSituation(
                        id = "osm_${typeStr}_$idVal",
                        type = SituationType.CONGESTION,
                        severity = Severity.LOW,
                        title = "Signalised Junction",
                        roadName = roadName,
                        description = "Live OSM junction signal control.",
                        location = point,
                        delayMinutes = 1,
                        radiusMeters = 120.0,
                        source = DataSourceBadge.LIVE_OSM,
                        timestampMs = nowMs
                    )
                )
                continue
            }

            val situation = when {
                highwayTag == "construction" || constructionTag != null -> RoadSituation(
                    id = "osm_${typeStr}_$idVal",
                    type = SituationType.ROADWORKS,
                    severity = Severity.HIGH,
                    title = "Roadworks / Construction",
                    roadName = roadName,
                    description = tags["note"]?.jsonPrimitive?.contentOrNull
                        ?: "Active construction reported in OpenStreetMap.",
                    location = point,
                    delayMinutes = 3,
                    radiusMeters = 260.0,
                    source = DataSourceBadge.LIVE_OSM,
                    timestampMs = nowMs
                )
                barrierTag == "road_block" -> RoadSituation(
                    id = "osm_${typeStr}_$idVal",
                    type = SituationType.CLOSURE,
                    severity = Severity.CRITICAL,
                    title = "Road Block / Closure",
                    roadName = roadName,
                    description = "Road block mapped in OpenStreetMap.",
                    location = point,
                    delayMinutes = 5,
                    radiusMeters = 220.0,
                    source = DataSourceBadge.LIVE_OSM,
                    timestampMs = nowMs
                )
                hazardTag != null -> RoadSituation(
                    id = "osm_${typeStr}_$idVal",
                    type = SituationType.HAZARD,
                    severity = Severity.MODERATE,
                    title = "Road Hazard · ${hazardTag.replace('_', ' ')}",
                    roadName = roadName,
                    description = "Hazard tagged in OpenStreetMap.",
                    location = point,
                    delayMinutes = 1,
                    radiusMeters = 180.0,
                    source = DataSourceBadge.LIVE_OSM,
                    timestampMs = nowMs
                )
                else -> null
            }
            if (situation != null) result.add(situation)
        }
        return result
    }

    private fun extractOverpassPoint(obj: JsonObject): GeoPoint? {
        val directLat = obj["lat"]?.jsonPrimitive?.doubleOrNull
        val directLon = obj["lon"]?.jsonPrimitive?.doubleOrNull
        if (directLat != null && directLon != null) return GeoPoint(directLat, directLon)
        val center = obj["center"] as? JsonObject ?: return null
        val lat = center["lat"]?.jsonPrimitive?.doubleOrNull ?: return null
        val lon = center["lon"]?.jsonPrimitive?.doubleOrNull ?: return null
        return GeoPoint(lat, lon)
    }

    companion object {
        const val NS_SITUATIONS = "situations"
        const val NS_USER_REPORTS = "user_reports"
        const val NS_ROAD_SPEED = "road_speed"
        private const val SITUATIONS_TTL_MS = 15L * 60L * 1000L
        private const val ROAD_SPEED_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private const val USER_REPORT_TTL_MS = -1L // never expire user reports automatically

        /**
         * Parses OSM `maxspeed` and `highway` tags into UK mph, returning `null` if unknown.
         */
        fun resolveMaxSpeedMph(maxspeedTag: String?, highwayTag: String?): Int? {
            val hw = highwayTag?.trim()?.lowercase(Locale.US).orEmpty()
            val raw = maxspeedTag?.trim()?.lowercase(Locale.US).orEmpty()

            if (raw.isNotEmpty()) {
                when (raw) {
                    "gb:motorway" -> return 70
                    "gb:rural" -> return 60
                    "gb:urban" -> return 30
                    "national" -> return if (hw == "motorway" || hw == "motorway_link") 70 else 60
                }

                if (raw.endsWith("mph")) {
                    val num = raw.removeSuffix("mph").trim().toDoubleOrNull()
                    if (num != null && num > 0.0) return num.roundToInt().coerceIn(5, 80)
                }

                if (raw.endsWith("km/h") || raw.endsWith("kmh")) {
                    val num = raw.removeSuffix("km/h").removeSuffix("kmh").trim().toDoubleOrNull()
                    if (num != null && num > 0.0) return (num * 0.621371).roundToInt().coerceIn(5, 80)
                }

                // Bare numeric values in OSM represent km/h.
                val bareKmh = raw.toDoubleOrNull()
                if (bareKmh != null && bareKmh > 0.0) {
                    return (bareKmh * 0.621371).roundToInt().coerceIn(5, 80)
                }
            }

            return when (hw) {
                "motorway", "motorway_link" -> 70
                "trunk", "trunk_link" -> 60
                "primary", "primary_link", "secondary", "secondary_link", "tertiary", "tertiary_link", "unclassified", "residential" -> 30
                "living_street" -> 20
                else -> null
            }
        }
    }
}
