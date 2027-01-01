package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.NavRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * Result of snapping a raw GPS fix onto the nearest drivable road via OSRM Nearest API.
 */
@Serializable
data class SnappedRoadPoint(
    val location: GeoPoint,
    val roadName: String? = null,
    val snapDistanceMeters: Double = 0.0
)

/**
 * Keeps Free Drive and active navigation pucks snapped cleanly onto real road geometry.
 * Uses the OSRM Nearest API with a 30-day offline cache (`road_snap`) and pure local
 * polyline projection for active route guidance.
 */
class RoadSnapper(
    private val fetchUrl: suspend (String) -> Result<String> = { NetworkClient.get(it) },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    /**
     * Snaps [rawPoint] to the nearest drivable road within [maxSnapDistanceMeters].
     * Serves cached snaps offline or when the network call fails.
     */
    suspend fun snapToNearestRoad(
        rawPoint: GeoPoint,
        maxSnapDistanceMeters: Double = 60.0
    ): SnappedRoadPoint? {
        val key = snapCacheKey(rawPoint)

        offlineCache.getFresh(NS_ROAD_SNAP, key)
            ?.let { parseOsrmNearestJson(it) }
            ?.let { snapped ->
                return if (snapped.snapDistanceMeters <= maxSnapDistanceMeters) snapped else null
            }

        if (isOffline()) {
            return offlineCache.getStale(NS_ROAD_SNAP, key)
                ?.let { parseOsrmNearestJson(it) }
                ?.takeIf { it.snapDistanceMeters <= maxSnapDistanceMeters }
        }

        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/nearest/v1/driving/%.6f,%.6f?number=1",
            rawPoint.lon,
            rawPoint.lat
        )
        val remoteRaw = fetchUrl(url).getOrNull()
        val parsed = remoteRaw?.let { parseOsrmNearestJson(it) }

        if (remoteRaw != null && parsed != null) {
            offlineCache.put(NS_ROAD_SNAP, key, remoteRaw, ROAD_SNAP_TTL_MS)
            return if (parsed.snapDistanceMeters <= maxSnapDistanceMeters) parsed else null
        }

        return offlineCache.getStale(NS_ROAD_SNAP, key)
            ?.let { parseOsrmNearestJson(it) }
            ?.takeIf { it.snapDistanceMeters <= maxSnapDistanceMeters }
    }

    /**
     * Projects [rawPoint] onto [route]'s geometry when within [maxDistanceMeters].
     * Returns the snapped road coordinate paired with the segment's forward bearing in degrees.
     */
    fun snapToRoutePolyline(
        rawPoint: GeoPoint,
        route: NavRoute,
        maxDistanceMeters: Double = 55.0
    ): Pair<GeoPoint, Float>? {
        val geometry = route.geometry
        if (geometry.size < 2) return null
        val projection = GeoMath.distanceToPolylineMeters(rawPoint, geometry)
        if (projection.distanceMeters > maxDistanceMeters || projection.segmentIndex < 0) return null
        val segIdx = projection.segmentIndex.coerceIn(0, geometry.lastIndex - 1)
        val bearing = GeoMath.bearingDegrees(geometry[segIdx], geometry[segIdx + 1])
        return projection.projectedPoint to bearing
    }

    internal fun parseOsrmNearestJson(rawJson: String): SnappedRoadPoint? {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != null && !code.equals("Ok", ignoreCase = true)) return null
        val waypoints = root["waypoints"] as? JsonArray ?: return null
        val first = waypoints.firstOrNull() as? JsonObject ?: return null
        val locArr = first["location"] as? JsonArray ?: return null
        if (locArr.size < 2) return null
        val lon = locArr[0].jsonPrimitive.doubleOrNull ?: return null
        val lat = locArr[1].jsonPrimitive.doubleOrNull ?: return null
        val roadName = first["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val distance = first["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        return SnappedRoadPoint(
            location = GeoPoint(lat = lat, lon = lon),
            roadName = roadName,
            snapDistanceMeters = distance
        )
    }

    private fun snapCacheKey(point: GeoPoint): String =
        String.format(Locale.US, "%.4f,%.4f", point.lat, point.lon)

    companion object {
        const val NS_ROAD_SNAP = "road_snap"
        private const val ROAD_SNAP_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
