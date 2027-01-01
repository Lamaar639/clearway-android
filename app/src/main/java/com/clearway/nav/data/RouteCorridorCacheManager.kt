package com.clearway.nav.data

import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.NavRoute
import kotlinx.serialization.encodeToString
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Result summary returned after caching an active route corridor for offline satnav use.
 */
data class CorridorCacheSummary(
    val bufferKm: Double,
    val boxCount: Int,
    val roadEdgeCount: Int,
    val servicesCachedCount: Int,
    val situationsCachedCount: Int
)

/**
 * Pure geometry planner creating tight overlapping corridor bounding boxes around a route.
 */
object RouteCorridorPlanner {
    /**
     * Scales corridor half-width cleanly with route length so local errands stay tiny
     * while motorway journeys retain generous detour & services coverage.
     */
    fun adaptiveBufferKm(routeDistanceMeters: Double): Double = when {
        routeDistanceMeters < 5_000.0 -> 1.5
        routeDistanceMeters <= 25_000.0 -> 2.5
        routeDistanceMeters <= 100_000.0 -> 4.0
        else -> 5.0
    }

    /**
     * Chunks [geometry] into at most [maxBoxes] tight overlapping [CorridorBounds] boxes,
     * each buffered by [bufferKm] and capped at [maxSegmentKm] span.
     */
    fun buildCorridorBoxes(
        geometry: List<GeoPoint>,
        bufferKm: Double,
        maxSegmentKm: Double = 20.0,
        maxBoxes: Int = 12
    ): List<CorridorBounds> {
        if (geometry.isEmpty()) return emptyList()
        val totalMeters = GeoMath.polylineLengthMeters(geometry)
        val effectiveSegMeters = max(
            maxSegmentKm * 1000.0,
            if (maxBoxes > 0) totalMeters / maxBoxes else totalMeters
        )

        val rawBoxes = ArrayList<CorridorBounds>()
        var chunkPoints = ArrayList<GeoPoint>()
        var chunkDist = 0.0
        chunkPoints.add(geometry.first())

        for (i in 1 until geometry.size) {
            val prev = geometry[i - 1]
            val cur = geometry[i]
            val segLen = GeoMath.distanceMeters(prev, cur)
            chunkPoints.add(cur)
            chunkDist += segLen

            if (chunkDist >= effectiveSegMeters && i < geometry.lastIndex && rawBoxes.size < maxBoxes - 1) {
                rawBoxes.add(boundingBoxFor(chunkPoints, bufferKm))
                // Overlap slightly with the last point so adjacent tiles share boundary junctions.
                chunkPoints = ArrayList<GeoPoint>().apply { add(cur) }
                chunkDist = 0.0
            }
        }
        if (chunkPoints.isNotEmpty()) {
            rawBoxes.add(boundingBoxFor(chunkPoints, bufferKm))
        }
        return rawBoxes.take(maxBoxes)
    }

    private fun boundingBoxFor(points: List<GeoPoint>, bufferKm: Double): CorridorBounds {
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        for (pt in points) {
            minLat = min(minLat, pt.lat)
            maxLat = max(maxLat, pt.lat)
            minLon = min(minLon, pt.lon)
            maxLon = max(maxLon, pt.lon)
        }
        val midLat = (minLat + maxLat) * 0.5
        val latPad = bufferKm / 111.0
        val cosLat = cos(Math.toRadians(midLat)).coerceAtLeast(0.15)
        val lonPad = bufferKm / (111.0 * cosLat)
        return CorridorBounds(
            south = minLat - latPad,
            west = minLon - lonPad,
            north = maxLat + latPad,
            east = maxLon + lonPad
        )
    }
}

/**
 * Coordinates end-to-end offline corridor caching for an active [NavRoute]:
 * 1. Builds tight corridor boxes around route geometry.
 * 2. Requests MapLibre vector tile corridor caching via callback.
 * 3. Downloads & merges the local OSM road graph for on-device snapping/rerouting.
 * 4. Pre-warms roadside services, fuel stations, and public toilets into Offline Place Index.
 * 5. Fetches & caches corridor roadworks/closures.
 */
class RouteCorridorCacheManager(
    private val localRoadGraphStore: LocalRoadGraphStore,
    private val situationsRepository: RoadSituationsRepository,
    private val geocodingRepository: GeocodingRepository,
    private val offlineCache: OfflineCacheStore
) {
    suspend fun cacheCorridor(
        route: NavRoute,
        destinationName: String,
        onProgress: (Float) -> Unit = {},
        onTileDownloadRequested: (String, List<CorridorBounds>) -> Unit = { _, _ -> }
    ): CorridorCacheSummary {
        val distanceMeters = if (route.distanceMeters > 0.0) {
            route.distanceMeters
        } else {
            GeoMath.polylineLengthMeters(route.geometry)
        }
        val bufferKm = RouteCorridorPlanner.adaptiveBufferKm(distanceMeters)
        val boxes = RouteCorridorPlanner.buildCorridorBoxes(route.geometry, bufferKm)

        onProgress(0.08f)
        if (boxes.isNotEmpty()) {
            onTileDownloadRequested(destinationName, boxes)
        }

        // Step 1: Download & merge directed OSM road graph across corridor boxes
        onProgress(0.25f)
        val graph = localRoadGraphStore.downloadCorridor(boxes)
        onProgress(0.60f)

        // Step 2: Prewarm roadside services, fuel stations, and toilets into Offline Place Index
        val services = situationsRepository.fetchCorridorServices(boxes)
        if (services.isNotEmpty()) {
            geocodingRepository.prewarmPlaces(services)
        }
        onProgress(0.82f)

        // Step 3: Cache roadworks/closures along corridor centerpoints
        var situationsCached = 0
        val sampleCenters = boxes.map { box ->
            GeoPoint((box.south + box.north) * 0.5, (box.west + box.east) * 0.5)
        }.take(4)
        for (center in sampleCenters) {
            val (sits, _) = situationsRepository.fetchSituationsAndHotspots(center)
            situationsCached += sits.size
        }

        // Persist lightweight corridor summary record in offlineCache
        runCatching {
            val summaryText = NetworkClient.json.encodeToString(boxes)
            offlineCache.put(NS_CORRIDORS, destinationName.ifBlank { route.id }, summaryText, CORRIDOR_TTL_MS)
        }
        onProgress(1.0f)

        return CorridorCacheSummary(
            bufferKm = bufferKm,
            boxCount = boxes.size,
            roadEdgeCount = graph.edges.size,
            servicesCachedCount = services.size,
            situationsCachedCount = situationsCached
        )
    }

    companion object {
        const val NS_CORRIDORS = "route_corridors"
        private const val CORRIDOR_TTL_MS = 14L * 24L * 60L * 60L * 1000L
    }
}
