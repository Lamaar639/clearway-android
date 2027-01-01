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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Result of snapping a raw GPS fix onto a drivable road via local road graph or OSRM Nearest API.
 */
@Serializable
data class SnappedRoadPoint(
    val location: GeoPoint,
    val roadName: String? = null,
    val snapDistanceMeters: Double = 0.0,
    val bearingDegrees: Float? = null,
    val speedLimitMph: Int = 0,
    val wayId: Long? = null,
    val fromLocalGraph: Boolean = false
)

/**
 * Monotonic heading-aware projection result along an active [NavRoute].
 */
data class RouteSnapResult(
    val location: GeoPoint,
    val bearingDegrees: Float,
    val distanceAlongRouteMeters: Double,
    val offRouteDistanceMeters: Double,
    val isOnRoute: Boolean
)

/**
 * HMM-inspired heading-aware road snapper with trajectory continuity, wrong-way one-way
 * rejection, junction-connected immediate turns, 2-fix switch hysteresis, and monotonic
 * route-leg tracking so dual carriageways, parallel roads, and overpasses never flicker.
 */
class RoadSnapper(
    private val fetchUrl: suspend (String) -> Result<String> = { NetworkClient.get(it) },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    @Volatile
    private var lastLockedEdge: RoadEdge? = null

    @Volatile
    private var lastSnappedPoint: SnappedRoadPoint? = null

    @Volatile
    private var lastLockedDistanceAlongEdge: Double = 0.0

    @Volatile
    private var pendingSwitchWayId: Long? = null

    @Volatile
    private var pendingSwitchRoadName: String? = null

    @Volatile
    private var pendingSwitchHits: Int = 0

    private val recentTrace = ArrayDeque<GeoPoint>(MAX_TRACE_POINTS)

    /** Clears locked trajectory history (e.g., when switching modes or restarting navigation). */
    @Synchronized
    fun resetTrajectory() {
        lastLockedEdge = null
        lastSnappedPoint = null
        lastLockedDistanceAlongEdge = 0.0
        pendingSwitchWayId = null
        pendingSwitchRoadName = null
        pendingSwitchHits = 0
        recentTrace.clear()
    }

    /**
     * Snaps a raw GPS fix onto the most plausible road edge using heading alignment,
     * one-way obedience, junction connectivity, and 2-fix switch hysteresis.
     *
     * Uses [localGraph] first (instant, 100% offline), falling back to multi-candidate
     * OSRM Nearest API (`number=5`) when local coverage is absent.
     */
    suspend fun snapHeadingAware(
        rawPoint: GeoPoint,
        bearingDegrees: Float,
        speedMps: Float,
        accuracyMeters: Float,
        localGraph: LocalRoadGraph = LocalRoadGraph.EMPTY,
        maxSnapDistanceMeters: Double = 65.0
    ): SnappedRoadPoint? {
        recordTrace(rawPoint)
        val effectiveBearing = resolveEffectiveBearing(bearingDegrees, speedMps)

        if (localGraph.edges.isNotEmpty()) {
            val candidates = localGraph.findCandidateEdges(rawPoint, maxSnapDistanceMeters)
            if (candidates.isNotEmpty()) {
                val localSnap = selectBestLocalEdge(
                    rawPoint = rawPoint,
                    candidates = candidates,
                    bearing = effectiveBearing,
                    speedMps = speedMps,
                    accuracyMeters = accuracyMeters,
                    localGraph = localGraph
                )
                if (localSnap != null) return localSnap
            }
        }

        // Local graph lacked coverage — try multi-candidate OSRM nearest fallback.
        return snapViaOsrmMultiCandidate(
            rawPoint = rawPoint,
            bearing = effectiveBearing,
            speedMps = speedMps,
            maxSnapDistanceMeters = maxSnapDistanceMeters
        )
    }

    /**
     * Backward-compatible single-point road snap using OSRM Nearest API (`number=1`).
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
     * Monotonically projects [rawPoint] onto [route] using a forward window around
     * [lastProgressMeters] weighted by heading alignment so overlapping loops, U-turns,
     * and dual carriageways never jump to the wrong leg.
     */
    fun snapToRouteProgress(
        rawPoint: GeoPoint,
        bearingDegrees: Float,
        speedMps: Float,
        route: NavRoute,
        lastProgressMeters: Double? = null,
        maxDistanceMeters: Double = 55.0
    ): RouteSnapResult {
        val geometry = route.geometry
        if (geometry.size < 2) {
            return RouteSnapResult(
                location = rawPoint,
                bearingDegrees = bearingDegrees,
                distanceAlongRouteMeters = lastProgressMeters ?: 0.0,
                offRouteDistanceMeters = Double.POSITIVE_INFINITY,
                isOnRoute = false
            )
        }

        val moving = speedMps >= 1.8f
        val windowMatch = if (lastProgressMeters != null) {
            findBestRouteSegment(
                rawPoint = rawPoint,
                geometry = geometry,
                bearing = bearingDegrees,
                useHeading = moving,
                minAlong = max(0.0, lastProgressMeters - 60.0),
                maxAlong = lastProgressMeters + 450.0
            )
        } else {
            null
        }

        val chosen = if (windowMatch != null && windowMatch.distanceMeters <= maxDistanceMeters + 15.0) {
            windowMatch
        } else {
            findBestRouteSegment(
                rawPoint = rawPoint,
                geometry = geometry,
                bearing = bearingDegrees,
                useHeading = moving,
                minAlong = null,
                maxAlong = null
            )
        }

        if (chosen == null) {
            return RouteSnapResult(
                location = rawPoint,
                bearingDegrees = bearingDegrees,
                distanceAlongRouteMeters = lastProgressMeters ?: 0.0,
                offRouteDistanceMeters = Double.POSITIVE_INFINITY,
                isOnRoute = false
            )
        }

        val onRoute = chosen.distanceMeters <= maxDistanceMeters
        return RouteSnapResult(
            location = if (onRoute) chosen.projectedPoint else rawPoint,
            bearingDegrees = if (onRoute) chosen.segmentBearing else bearingDegrees,
            distanceAlongRouteMeters = chosen.distanceAlongMeters,
            offRouteDistanceMeters = chosen.distanceMeters,
            isOnRoute = onRoute
        )
    }

    /**
     * Backward-compatible simple polyline snap returning projected point + segment bearing.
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

    @Synchronized
    private fun selectBestLocalEdge(
        rawPoint: GeoPoint,
        candidates: List<EdgeProjection>,
        bearing: Float,
        speedMps: Float,
        accuracyMeters: Float,
        localGraph: LocalRoadGraph
    ): SnappedRoadPoint? {
        val prevEdge = lastLockedEdge
        val moving = speedMps >= 1.8f
        val sigmaDist = accuracyMeters.toDouble().coerceIn(8.0, 28.0)

        var bestCand: EdgeProjection? = null
        var bestScore = Double.POSITIVE_INFINITY

        for (cand in candidates) {
            val edge = cand.edge
            val diff = angleDiff(bearing, cand.segmentBearingDegrees)

            // Reject/heavily reject wrong-way travel along one-way carriageways.
            if (edge.oneWay && speedMps >= 2.0f && diff > 105f) {
                continue
            }

            // Spatial emission cost
            val emissionCost = (cand.distanceMeters / sigmaDist) * 14.0 + cand.distanceMeters * 0.45

            // Heading alignment cost
            val headingCost = if (moving) {
                when {
                    diff <= 25f -> 0.0
                    diff <= 55f -> (diff - 25f) * 0.35
                    diff <= 90f -> 10.5 + (diff - 55f) * 0.6
                    else -> 32.0 + (diff - 90f) * 0.8
                }
            } else {
                diff * 0.08
            }

            // Trajectory continuity cost
            val continuityCost = if (prevEdge != null) {
                when {
                    edge.wayId == prevEdge.wayId -> {
                        val sameDir = angleDiff(prevEdge.bearingDegrees, edge.bearingDegrees) < 60f
                        val backward = moving && sameDir &&
                            cand.distanceAlongEdgeMeters + 8.0 < lastLockedDistanceAlongEdge &&
                            edge.id == prevEdge.id
                        if (backward) -14.0 + 15.0 else -14.0
                    }
                    localGraph.areConnected(prevEdge, edge, maxHops = 2) -> -8.0
                    prevEdge.roadName.isNotBlank() &&
                        edge.roadName.equals(prevEdge.roadName, ignoreCase = true) &&
                        diff < 50f -> -10.0
                    else -> 22.0 // Unconnected parallel road or overpass jump penalty
                }
            } else {
                0.0
            }

            val total = emissionCost + headingCost + continuityCost
            if (total < bestScore) {
                bestScore = total
                bestCand = cand
            }
        }

        val winner = bestCand ?: return null

        // 2-fix switch hysteresis: prevent brief GPS jitter from jumping to unconnected parallel roads/overpasses.
        if (prevEdge != null && winner.edge.wayId != prevEdge.wayId) {
            val isConnected = localGraph.areConnected(prevEdge, winner.edge, maxHops = 2)
            if (!isConnected) {
                val prevProj = GeoMath.distanceToPolylineMeters(rawPoint, prevEdge.geometry)
                if (prevProj.distanceMeters <= HYSTERESIS_STICKY_DISTANCE_METERS) {
                    if (pendingSwitchWayId == winner.edge.wayId) {
                        pendingSwitchHits++
                    } else {
                        pendingSwitchWayId = winner.edge.wayId
                        pendingSwitchHits = 1
                    }
                    if (pendingSwitchHits < REQUIRED_SWITCH_HITS) {
                        val segIdx = prevProj.segmentIndex.coerceIn(0, max(0, prevEdge.geometry.lastIndex - 1))
                        val prevBearing = if (prevEdge.geometry.size >= 2) {
                            GeoMath.bearingDegrees(prevEdge.geometry[segIdx], prevEdge.geometry[segIdx + 1])
                        } else {
                            prevEdge.bearingDegrees
                        }
                        lastLockedDistanceAlongEdge = prevProj.distanceAlongMeters
                        val stayed = SnappedRoadPoint(
                            location = prevProj.projectedPoint,
                            roadName = prevEdge.roadName.takeIf { it.isNotBlank() },
                            snapDistanceMeters = prevProj.distanceMeters,
                            bearingDegrees = prevBearing,
                            speedLimitMph = prevEdge.maxSpeedMph,
                            wayId = prevEdge.wayId,
                            fromLocalGraph = true
                        )
                        lastSnappedPoint = stayed
                        return stayed
                    }
                }
            }
        }

        // Connected junction turn OR confirmed 2-fix switch commits immediately!
        pendingSwitchWayId = null
        pendingSwitchHits = 0
        lastLockedEdge = winner.edge
        lastLockedDistanceAlongEdge = winner.distanceAlongEdgeMeters
        val snapped = SnappedRoadPoint(
            location = winner.snappedPoint,
            roadName = winner.edge.roadName.takeIf { it.isNotBlank() },
            snapDistanceMeters = winner.distanceMeters,
            bearingDegrees = winner.segmentBearingDegrees,
            speedLimitMph = winner.edge.maxSpeedMph,
            wayId = winner.edge.wayId,
            fromLocalGraph = true
        )
        lastSnappedPoint = snapped
        return snapped
    }

    private suspend fun snapViaOsrmMultiCandidate(
        rawPoint: GeoPoint,
        bearing: Float,
        speedMps: Float,
        maxSnapDistanceMeters: Double
    ): SnappedRoadPoint? {
        val key = snapCacheKey(rawPoint) + if (speedMps >= 1.8f) "_m" else "_s"
        val cachedRaw = offlineCache.getFresh(NS_ROAD_SNAP, key)
        val raw = if (cachedRaw != null) {
            cachedRaw
        } else if (isOffline()) {
            offlineCache.getStale(NS_ROAD_SNAP, key) ?: offlineCache.getStale(NS_ROAD_SNAP, snapCacheKey(rawPoint))
        } else {
            val bearingQuery = if (speedMps >= 1.8f) {
                "&bearings=${GeoMath.normalizeAngle(bearing).toInt()},45"
            } else {
                ""
            }
            val url = String.format(
                Locale.US,
                "https://router.project-osrm.org/nearest/v1/driving/%.6f,%.6f?number=5%s",
                rawPoint.lon,
                rawPoint.lat,
                bearingQuery
            )
            val fetched = fetchUrl(url).getOrNull()
            if (fetched != null) {
                offlineCache.put(NS_ROAD_SNAP, key, fetched, ROAD_SNAP_TTL_MS)
                fetched
            } else {
                offlineCache.getStale(NS_ROAD_SNAP, key)
            }
        } ?: return null

        val candidates = parseOsrmNearestCandidates(raw)
            .filter { it.snapDistanceMeters <= maxSnapDistanceMeters }
        if (candidates.isEmpty()) return null

        val prevName = lastSnappedPoint?.roadName
        val winner = candidates.minByOrNull { cand ->
            val continuity = if (!prevName.isNullOrBlank() && cand.roadName.equals(prevName, ignoreCase = true)) {
                -12.0
            } else {
                0.0
            }
            cand.snapDistanceMeters + continuity
        } ?: return null

        // Light 2-fix hysteresis on road-name switches without local graph connectivity.
        synchronized(this) {
            if (!prevName.isNullOrBlank() &&
                !winner.roadName.isNullOrBlank() &&
                !winner.roadName.equals(prevName, ignoreCase = true) &&
                lastSnappedPoint != null &&
                GeoMath.distanceMeters(rawPoint, lastSnappedPoint!!.location) <= HYSTERESIS_STICKY_DISTANCE_METERS
            ) {
                if (pendingSwitchRoadName.equals(winner.roadName, ignoreCase = true)) {
                    pendingSwitchHits++
                } else {
                    pendingSwitchRoadName = winner.roadName
                    pendingSwitchHits = 1
                }
                if (pendingSwitchHits < REQUIRED_SWITCH_HITS) {
                    return lastSnappedPoint
                }
            }
            pendingSwitchRoadName = null
            pendingSwitchHits = 0
            lastSnappedPoint = winner.copy(bearingDegrees = bearing, fromLocalGraph = false)
            return lastSnappedPoint
        }
    }

    private data class RouteSegmentMatch(
        val projectedPoint: GeoPoint,
        val distanceMeters: Double,
        val distanceAlongMeters: Double,
        val segmentBearing: Float,
        val score: Double
    )

    private fun findBestRouteSegment(
        rawPoint: GeoPoint,
        geometry: List<GeoPoint>,
        bearing: Float,
        useHeading: Boolean,
        minAlong: Double?,
        maxAlong: Double?
    ): RouteSegmentMatch? {
        val cosLat = kotlin.math.cos(Math.toRadians(rawPoint.lat)).coerceAtLeast(1e-6)
        val earthRadius = 6_371_000.0
        val degToRad = Math.PI / 180.0

        var accumulated = 0.0
        var best: RouteSegmentMatch? = null

        for (i in 0 until geometry.lastIndex) {
            val a = geometry[i]
            val b = geometry[i + 1]
            val segLen = GeoMath.distanceMeters(a, b)
            val segEnd = accumulated + segLen

            if (minAlong != null && maxAlong != null && (segEnd < minAlong || accumulated > maxAlong)) {
                accumulated = segEnd
                continue
            }

            val ax = (a.lon - rawPoint.lon) * degToRad * earthRadius * cosLat
            val ay = (a.lat - rawPoint.lat) * degToRad * earthRadius
            val bx = (b.lon - rawPoint.lon) * degToRad * earthRadius * cosLat
            val by = (b.lat - rawPoint.lat) * degToRad * earthRadius
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-9) (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val px = ax + dx * t
            val py = ay + dy * t
            val approxDist = hypot(px, py)
            val proj = GeoMath.interpolatePoint(a, b, t.toFloat())
            val exactDist = GeoMath.distanceMeters(rawPoint, proj)
            val segBearing = if (segLen > 0.5) GeoMath.bearingDegrees(a, b) else bearing
            val headingPenalty = if (useHeading) {
                val diff = angleDiff(bearing, segBearing)
                when {
                    diff <= 35f -> 0.0
                    diff <= 80f -> diff * 0.45
                    else -> 65.0 + (diff - 80f) * 0.9
                }
            } else {
                0.0
            }
            val score = exactDist + headingPenalty + (if (approxDist < 0.0) 0.0 else 0.0)
            if (best == null || score < best.score) {
                best = RouteSegmentMatch(
                    projectedPoint = proj,
                    distanceMeters = exactDist,
                    distanceAlongMeters = accumulated + segLen * t,
                    segmentBearing = segBearing,
                    score = score
                )
            }
            accumulated = segEnd
        }
        return best
    }

    private fun recordTrace(point: GeoPoint) {
        synchronized(recentTrace) {
            if (recentTrace.size >= MAX_TRACE_POINTS) recentTrace.removeFirst()
            recentTrace.addLast(point)
        }
    }

    private fun resolveEffectiveBearing(sensorBearing: Float, speedMps: Float): Float {
        if (speedMps >= 1.8f) return GeoMath.normalizeAngle(sensorBearing)
        synchronized(recentTrace) {
            if (recentTrace.size >= 2) {
                val first = recentTrace.first()
                val last = recentTrace.last()
                if (GeoMath.distanceMeters(first, last) >= 5.0) {
                    return GeoMath.bearingDegrees(first, last)
                }
            }
        }
        return GeoMath.normalizeAngle(sensorBearing)
    }

    private fun angleDiff(a: Float, b: Float): Float {
        var delta = GeoMath.normalizeAngle(b) - GeoMath.normalizeAngle(a)
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return abs(delta)
    }

    internal fun parseOsrmNearestJson(rawJson: String): SnappedRoadPoint? =
        parseOsrmNearestCandidates(rawJson).firstOrNull()

    internal fun parseOsrmNearestCandidates(rawJson: String): List<SnappedRoadPoint> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != null && !code.equals("Ok", ignoreCase = true)) return emptyList()
        val waypoints = root["waypoints"] as? JsonArray ?: return emptyList()
        return waypoints.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val locArr = obj["location"] as? JsonArray ?: return@mapNotNull null
            if (locArr.size < 2) return@mapNotNull null
            val lon = locArr[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            val lat = locArr[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            val roadName = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val distance = obj["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            SnappedRoadPoint(
                location = GeoPoint(lat = lat, lon = lon),
                roadName = roadName,
                snapDistanceMeters = distance
            )
        }
    }

    private fun snapCacheKey(point: GeoPoint): String =
        String.format(Locale.US, "%.4f,%.4f", point.lat, point.lon)

    companion object {
        const val NS_ROAD_SNAP = "road_snap"
        private const val ROAD_SNAP_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private const val HYSTERESIS_STICKY_DISTANCE_METERS = 42.0
        private const val REQUIRED_SWITCH_HITS = 2
        private const val MAX_TRACE_POINTS = 5
    }
}
