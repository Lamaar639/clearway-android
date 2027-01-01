package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.TrafficHotspot
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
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
 * Fetches live roadworks, closures, hazards, and per-road speed limits from the
 * **Overpass API (OpenStreetMap)** and optional **TomTom Traffic Incidents v5**,
 * with persistent offline caching for situations, speed zones, and user reports.
 */
class RoadSituationsRepository(
    private val fetchGet: suspend (String) -> Result<String> = { url -> NetworkClient.get(url) },
    private val fetchPostForm: suspend (String, Map<String, String>) -> Result<String> = { url, form ->
        NetworkClient.postForm(url, form)
    },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    /**
     * Loads merged [RoadSituation]s and derived ambient [TrafficHotspot]s around [center].
     * Serves cached area snapshots when offline or when network calls fail, always merging
     * persisted user reports and curated York demo situations.
     */
    suspend fun fetchSituationsAndHotspots(
        center: GeoPoint = FallbackDemoData.defaultOrigin,
        radiusDegrees: Double = 0.055,
        tomtomApiKey: String = ""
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
                val tomtomSituations = if (tomtomApiKey.isNotBlank()) {
                    fetchTomTomSituations(south, west, north, east, tomtomApiKey.trim(), now)
                } else {
                    emptyList()
                }
                val fetched = tomtomSituations + osmSituations
                if (fetched.isNotEmpty()) {
                    runCatching { NetworkClient.json.encodeToString(fetched) }
                        .getOrNull()
                        ?.let { encoded ->
                            offlineCache.put(NS_SITUATIONS, areaKey, encoded, SITUATIONS_TTL_MS, now)
                        }
                    fetched
                } else {
                    loadCachedSituations(areaKey, allowStale = true)
                }
            }
        }

        val merged = LinkedHashMap<String, RoadSituation>()
        // Prioritize persisted user reports and live incidents first, then fill with curated York demo items.
        loadUserReports().forEach { merged[it.id] = it }
        liveSituations.forEach { merged.putIfAbsent(it.id, it) }
        FallbackDemoData.curatedYorkSituations(now).forEach { merged.putIfAbsent(it.id, it) }

        val situations = merged.values.toList()
        val hotspots = FallbackDemoData.buildTrafficHotspots(situations)
        return situations to hotspots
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
        val fetched = fetchPostForm(
            "https://overpass-api.de/api/interpreter",
            mapOf("data" to query)
        )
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

    internal fun parseMaxSpeedMph(maxspeedTag: String?, highwayTag: String?): Int? {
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

        return fetchPostForm(
            "https://overpass-api.de/api/interpreter",
            mapOf("data" to query)
        )
            .mapCatching { parseOverpassJson(it, nowMs) }
            .getOrDefault(emptyList())
    }

    private suspend fun fetchTomTomSituations(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        apiKey: String,
        nowMs: Long
    ): List<RoadSituation> {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", west, south, east, north)
        val encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8.toString())
        val fields = URLEncoder.encode(
            "{incidents{type,geometry{type,coordinates},properties{id,iconCategory,magnitudeOfDelay,events{description,code},from,to,delay,roadNumbers}}}",
            StandardCharsets.UTF_8.toString()
        )
        val url = "https://api.tomtom.com/traffic/services/5/incidentDetails" +
            "?key=$encodedKey&bbox=$bbox&fields=$fields&language=en-GB&timeValidityFilter=present"

        return fetchGet(url)
            .mapCatching { parseTomTomIncidentsJson(it, nowMs) }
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

    internal fun parseTomTomIncidentsJson(
        rawJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<RoadSituation> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val incidents = root["incidents"] as? JsonArray ?: return emptyList()

        return incidents.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val props = obj["properties"] as? JsonObject ?: return@mapNotNull null
            val geo = obj["geometry"] as? JsonObject ?: return@mapNotNull null
            val points = extractTomTomPoints(geo)
            if (points.isEmpty()) return@mapNotNull null

            val iconCat = props["iconCategory"]?.jsonPrimitive?.intOrNull ?: 0
            val magnitude = props["magnitudeOfDelay"]?.jsonPrimitive?.intOrNull ?: 1
            val delaySec = props["delay"]?.jsonPrimitive?.intOrNull ?: 0
            val delayMin = (delaySec / 60.0).toInt().coerceAtLeast(if (magnitude >= 2) 2 else 0)

            val eventsArr = props["events"] as? JsonArray
            val eventDesc = (eventsArr?.firstOrNull() as? JsonObject)
                ?.get("description")?.jsonPrimitive?.contentOrNull
                ?: "Live traffic incident"

            val roadNumbers = props["roadNumbers"] as? JsonArray
            val roadNum = roadNumbers?.firstOrNull()?.jsonPrimitive?.contentOrNull
            val fromRoad = props["from"]?.jsonPrimitive?.contentOrNull
            val roadName = roadNum ?: fromRoad ?: "Local Road"
            val id = props["id"]?.jsonPrimitive?.contentOrNull ?: "tt_${points.first().lat}_${points.first().lon}"

            val type = when (iconCat) {
                1 -> SituationType.ACCIDENT
                6 -> SituationType.CONGESTION
                8 -> SituationType.CLOSURE
                9 -> SituationType.ROADWORKS
                else -> SituationType.HAZARD
            }
            val severity = when (magnitude) {
                3, 4 -> Severity.CRITICAL
                2 -> Severity.HIGH
                1 -> Severity.MODERATE
                else -> Severity.LOW
            }

            RoadSituation(
                id = "tt_$id",
                type = type,
                severity = severity,
                title = eventDesc,
                roadName = roadName,
                description = buildString {
                    append(eventDesc)
                    if (!fromRoad.isNullOrBlank()) append(" near $fromRoad")
                    val toRoad = props["to"]?.jsonPrimitive?.contentOrNull
                    if (!toRoad.isNullOrBlank()) append(" toward $toRoad")
                },
                location = points[points.size / 2],
                affectedSegment = if (points.size >= 2) points else emptyList(),
                delayMinutes = delayMin,
                radiusMeters = if (points.size >= 2) 280.0 else 220.0,
                source = DataSourceBadge.LIVE_TOMTOM,
                timestampMs = nowMs
            )
        }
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

    private fun extractTomTomPoints(geo: JsonObject): List<GeoPoint> {
        val type = geo["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val coords = geo["coordinates"] as? JsonArray ?: return emptyList()
        return when (type) {
            "Point" -> {
                if (coords.size < 2) emptyList()
                else {
                    val lon = coords[0].jsonPrimitive.doubleOrNull ?: return emptyList()
                    val lat = coords[1].jsonPrimitive.doubleOrNull ?: return emptyList()
                    listOf(GeoPoint(lat, lon))
                }
            }
            "LineString" -> coords.mapNotNull { ptEl ->
                val pair = ptEl as? JsonArray ?: return@mapNotNull null
                if (pair.size < 2) return@mapNotNull null
                val lon = pair[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
                val lat = pair[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
                GeoPoint(lat, lon)
            }
            else -> emptyList()
        }
    }

    companion object {
        const val NS_SITUATIONS = "situations"
        const val NS_USER_REPORTS = "user_reports"
        const val NS_ROAD_SPEED = "road_speed"
        private const val SITUATIONS_TTL_MS = 15L * 60L * 1000L
        private const val ROAD_SPEED_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private const val USER_REPORT_TTL_MS = -1L // never expire user reports automatically
    }
}
