package com.clearway.nav.data

import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.SituationType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * Real OSRM multi-alternative turn-by-turn routing repository with persistent offline
 * raw JSON caching and fresh traffic re-analysis against live/user-reported [RoadSituation]s.
 * Returns `emptyList()` when offline/unreachable and no cached route exists.
 */
class RoutingRepository(
    private val fetchUrl: suspend (String) -> Result<String> = { url -> NetworkClient.get(url) },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline },
    private val localRoadGraphStore: LocalRoadGraphStore? = null
) {
    /**
     * Computes up to 3 routes between [origin] and [destination], annotated against [situations].
     *
     * Priority:
     * 1. On-device [OnDeviceRouter] when [localRoadGraphStore] covers origin, midpoint, and destination.
     * 2. OSRM multi-alternative routing online (caching raw JSON) or cached OSRM when offline.
     * 3. Best-effort on-device [OnDeviceRouter] if partial local coverage yields a valid path.
     */
    suspend fun getRoutes(
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String = "Destination",
        situations: List<RoadSituation> = emptyList(),
        originBearing: Float? = null
    ): List<NavRoute> {
        if (localRoadGraphStore != null && localRoadGraphStore.hasCoverageForTrip(origin, destination)) {
            val localRoutes = OnDeviceRouter.route(
                graph = localRoadGraphStore.currentGraph(),
                origin = origin,
                destination = destination,
                destinationName = destinationName,
                situations = situations,
                originBearing = originBearing,
                maxAlternatives = 2
            )
            if (localRoutes.isNotEmpty()) {
                return localRoutes
            }
        }

        val exactKey = routeKey(origin, destination, "%.4f")
        val coarseKey = routeKey(origin, destination, "%.3f")

        if (isOffline()) {
            val cachedRaw = offlineCache.getStale(NS_ROUTES, exactKey)
                ?: offlineCache.getStale(NS_ROUTES, coarseKey)
            val cachedRoutes = cachedRaw?.let { parseOsrmRoutesJson(it, destinationName) }.orEmpty()
            if (cachedRoutes.isNotEmpty()) {
                return enrichAndRelabel(cachedRoutes, situations)
            }
            return tryPartialOnDeviceRoute(origin, destination, destinationName, situations, originBearing)
        }

        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f" +
                "?overview=full&geometries=geojson&steps=true&alternatives=3&annotations=speed,duration,distance",
            origin.lon,
            origin.lat,
            destination.lon,
            destination.lat
        )

        val remoteRaw = fetchUrl(url).getOrNull()
        val parsed = remoteRaw?.let { parseOsrmRoutesJson(it, destinationName) }.orEmpty()

        if (remoteRaw != null && parsed.isNotEmpty()) {
            offlineCache.put(NS_ROUTES, exactKey, remoteRaw, ROUTE_TTL_MS)
            if (coarseKey != exactKey) {
                offlineCache.put(NS_ROUTES, coarseKey, remoteRaw, ROUTE_TTL_MS)
            }
            return enrichAndRelabel(parsed, situations)
        }

        val staleRaw = offlineCache.getStale(NS_ROUTES, exactKey)
            ?: offlineCache.getStale(NS_ROUTES, coarseKey)
        val staleRoutes = staleRaw?.let { parseOsrmRoutesJson(it, destinationName) }.orEmpty()
        if (staleRoutes.isNotEmpty()) {
            return enrichAndRelabel(staleRoutes, situations)
        }

        return tryPartialOnDeviceRoute(origin, destination, destinationName, situations, originBearing)
    }

    private fun tryPartialOnDeviceRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        situations: List<RoadSituation>,
        originBearing: Float?
    ): List<NavRoute> {
        val graph = localRoadGraphStore?.currentGraph() ?: return emptyList()
        if (graph.edges.isEmpty()) return emptyList()
        return OnDeviceRouter.route(
            graph = graph,
            origin = origin,
            destination = destination,
            destinationName = destinationName,
            situations = situations,
            originBearing = originBearing,
            maxAlternatives = 2
        )
    }

    /**
     * Returns the count of cached route entries currently persisted offline.
     */
    fun cachedRouteCount(): Int = offlineCache.countEntries(NS_ROUTES)

    private fun enrichAndRelabel(routes: List<NavRoute>, situations: List<RoadSituation>): List<NavRoute> {
        val enriched = routes
            .map { RouteTrafficAnalyzer.analyzeRoute(it, situations) }
            .sortedBy { it.durationSeconds + it.delaySeconds }
        return relabelRoutes(enriched)
    }

    private fun routeKey(origin: GeoPoint, destination: GeoPoint, format: String): String =
        String.format(
            Locale.US,
            "$format,$format->$format,$format",
            origin.lat,
            origin.lon,
            destination.lat,
            destination.lon
        )

    internal fun parseOsrmRoutesJson(
        rawJson: String,
        destinationName: String = "Destination"
    ): List<NavRoute> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != null && !code.equals("Ok", ignoreCase = true)) return emptyList()

        val routesArray = root["routes"] as? JsonArray ?: return emptyList()
        return routesArray.mapIndexedNotNull { routeIdx, element ->
            val routeObj = element as? JsonObject ?: return@mapIndexedNotNull null
            val distance = routeObj["distance"]?.jsonPrimitive?.doubleOrNull ?: return@mapIndexedNotNull null
            val duration = routeObj["duration"]?.jsonPrimitive?.doubleOrNull ?: return@mapIndexedNotNull null
            val geometry = parseGeoJsonLine(routeObj["geometry"] as? JsonObject)
            if (geometry.size < 2) return@mapIndexedNotNull null

            val legs = routeObj["legs"] as? JsonArray
            val steps = parseSteps(legs, destinationName)
            val summaryRoad = (legs?.firstOrNull() as? JsonObject)
                ?.get("summary")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: steps.firstOrNull { it.roadName.isNotBlank() && it.maneuver != ManeuverType.DEPART }?.roadName
                ?: "Route ${routeIdx + 1}"

            NavRoute(
                id = "osrm_route_$routeIdx",
                label = "Via $summaryRoad",
                tag = if (routeIdx == 0) "Fastest" else "Alternative",
                geometry = geometry,
                steps = steps,
                distanceMeters = distance,
                durationSeconds = duration
            )
        }
    }

    private fun parseSteps(legs: JsonArray?, destinationName: String): List<RouteStep> {
        if (legs == null) return emptyList()
        val rawStepObjs = ArrayList<JsonObject>()
        for (legEl in legs) {
            val legObj = legEl as? JsonObject ?: continue
            val stepsArr = legObj["steps"] as? JsonArray ?: continue
            for (stepEl in stepsArr) {
                (stepEl as? JsonObject)?.let(rawStepObjs::add)
            }
        }

        return rawStepObjs.mapIndexedNotNull { idx, stepObj ->
            val maneuverObj = stepObj["maneuver"] as? JsonObject ?: return@mapIndexedNotNull null
            val typeStr = maneuverObj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val modStr = maneuverObj["modifier"]?.jsonPrimitive?.contentOrNull
            val exit = maneuverObj["exit"]?.jsonPrimitive?.intOrNull
            val maneuver = mapManeuver(typeStr, modStr)

            val locArr = maneuverObj["location"] as? JsonArray
            val startLoc = if (locArr != null && locArr.size >= 2) {
                GeoPoint(
                    lat = locArr[1].jsonPrimitive.doubleOrNull ?: 0.0,
                    lon = locArr[0].jsonPrimitive.doubleOrNull ?: 0.0
                )
            } else {
                GeoPoint(0.0, 0.0)
            }

            val stepGeo = parseGeoJsonLine(stepObj["geometry"] as? JsonObject)
                .ifEmpty { listOf(startLoc) }
            val dist = stepObj["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val dur = stepObj["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val roadName = stepObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: stepObj["ref"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: if (maneuver == ManeuverType.ARRIVE) destinationName else ""

            val nextObj = rawStepObjs.getOrNull(idx + 1)
            val towardsRoad = nextObj?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf {
                it.isNotBlank() && !it.equals(roadName, ignoreCase = true)
            } ?: nextObj?.get("ref")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

            val instruction = formatInstruction(maneuver, roadName, exit, destinationName, modStr)

            RouteStep(
                index = idx,
                instruction = instruction,
                roadName = roadName.ifBlank { destinationName },
                towardsRoad = towardsRoad,
                maneuver = maneuver,
                roundaboutExit = exit,
                distanceMeters = dist,
                durationSeconds = dur,
                startLocation = if (startLoc.lat != 0.0 || startLoc.lon != 0.0) startLoc else stepGeo.first(),
                geometry = stepGeo
            )
        }
    }

    internal fun mapManeuver(type: String, modifier: String?): ManeuverType {
        val t = type.lowercase(Locale.US)
        val m = modifier?.lowercase(Locale.US).orEmpty()
        return when (t) {
            "depart" -> ManeuverType.DEPART
            "arrive" -> ManeuverType.ARRIVE
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> ManeuverType.ROUNDABOUT
            "merge", "on ramp" -> ManeuverType.MERGE
            "uturn" -> ManeuverType.UTURN
            "turn", "end of road", "fork", "off ramp", "new name", "continue", "use lane" -> when {
                m.contains("uturn") -> ManeuverType.UTURN
                m.contains("sharp right") -> ManeuverType.SHARP_RIGHT
                m.contains("slight right") -> ManeuverType.SLIGHT_RIGHT
                m.contains("right") -> ManeuverType.RIGHT
                m.contains("sharp left") -> ManeuverType.SHARP_LEFT
                m.contains("slight left") -> ManeuverType.SLIGHT_LEFT
                m.contains("left") -> ManeuverType.LEFT
                else -> ManeuverType.STRAIGHT
            }
            else -> ManeuverType.STRAIGHT
        }
    }

    private fun formatInstruction(
        maneuver: ManeuverType,
        roadName: String,
        exit: Int?,
        destinationName: String,
        modifier: String?
    ): String {
        val ontoRoad = if (roadName.isNotBlank()) " onto $roadName" else ""
        return when (maneuver) {
            ManeuverType.DEPART -> "Head${if (modifier != null) " $modifier" else ""}$ontoRoad"
            ManeuverType.ARRIVE -> "Arrive at $destinationName"
            ManeuverType.ROUNDABOUT -> {
                if (exit != null) {
                    "At roundabout, take ${ordinal(exit)} exit$ontoRoad"
                } else {
                    "Enter roundabout$ontoRoad"
                }
            }
            ManeuverType.MERGE -> "Merge$ontoRoad"
            ManeuverType.UTURN -> "Make a U-turn$ontoRoad"
            ManeuverType.SLIGHT_RIGHT -> "Keep slight right$ontoRoad"
            ManeuverType.RIGHT -> "Turn right$ontoRoad"
            ManeuverType.SHARP_RIGHT -> "Turn sharp right$ontoRoad"
            ManeuverType.SLIGHT_LEFT -> "Keep slight left$ontoRoad"
            ManeuverType.LEFT -> "Turn left$ontoRoad"
            ManeuverType.SHARP_LEFT -> "Turn sharp left$ontoRoad"
            ManeuverType.STRAIGHT -> if (roadName.isNotBlank()) "Continue on $roadName" else "Continue straight"
        }
    }

    private fun parseGeoJsonLine(geoObj: JsonObject?): List<GeoPoint> {
        val coords = geoObj?.get("coordinates") as? JsonArray ?: return emptyList()
        return coords.mapNotNull { el ->
            val pair = el as? JsonArray ?: return@mapNotNull null
            if (pair.size < 2) return@mapNotNull null
            val lon = pair[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            val lat = pair[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            GeoPoint(lat = lat, lon = lon)
        }
    }

    private fun relabelRoutes(routes: List<NavRoute>): List<NavRoute> {
        val primaryHasRoadworks = routes.firstOrNull()?.intersectingSituations
            ?.any { it.type == SituationType.ROADWORKS || it.type == SituationType.CLOSURE } == true
        return routes.mapIndexed { idx, route ->
            val hasWorks = route.intersectingSituations.any { it.type == SituationType.ROADWORKS }
            val hasClosure = route.intersectingSituations.any { it.type == SituationType.CLOSURE }
            val tag = when {
                idx == 0 && route.intersectingSituations.isEmpty() -> "Fastest · Clear"
                idx == 0 && hasClosure -> "Fastest · Closure"
                idx == 0 && hasWorks -> "Fastest · Roadworks"
                idx == 0 -> "Fastest"
                primaryHasRoadworks && route.intersectingSituations.isEmpty() -> "Avoids Roadworks"
                route.intersectingSituations.isEmpty() -> "Clear Route"
                hasWorks -> "Roadworks"
                else -> "Alternative"
            }
            route.copy(tag = tag)
        }
    }

    private fun ordinal(n: Int): String = when {
        n % 100 in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }

    companion object {
        const val NS_ROUTES = "routes"
        private const val ROUTE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
