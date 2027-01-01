package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RerouteOffer
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.VehicleTelemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.max

/**
 * Snapshot emitted ~20Hz by [DriveSimulator] for smooth 60fps map-layer interpolation.
 */
data class SimulationTick(
    val telemetry: VehicleTelemetry,
    val currentStepIndex: Int = 0,
    val distanceToNextManeuverMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val remainingDurationSeconds: Double = 0.0,
    val arrived: Boolean = false,
    val rerouteOffer: RerouteOffer? = null
)

/**
 * Pure-Kotlin coroutine drive simulator supporting both route playback (with optional
 * mid-route [RerouteOffer] triggers) and an endless realistic York free-drive loop.
 */
class DriveSimulator {
    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var speedMultiplier: Float = 1.5f

    fun setPaused(isPaused: Boolean) {
        paused = isPaused
    }

    fun isPaused(): Boolean = paused

    fun setSpeedMultiplier(multiplier: Float) {
        speedMultiplier = multiplier.coerceIn(0.5f, 4.0f)
    }

    /**
     * Simulates driving along [route] from start to finish, emitting ~20Hz [SimulationTick]s.
     * Emits [RerouteOffer] once mid-route if [alternateRoute] avoids an active disruption ahead.
     */
    fun simulateRoute(
        route: NavRoute,
        initialSpeedMultiplier: Float = speedMultiplier,
        alternateRoute: NavRoute? = null,
        situations: List<RoadSituation> = emptyList(),
        tickIntervalMs: Long = 50L
    ): Flow<SimulationTick> = flow {
        if (route.geometry.size < 2) return@flow
        speedMultiplier = initialSpeedMultiplier.coerceIn(0.5f, 4.0f)

        val totalLength = max(1.0, GeoMath.polylineLengthMeters(route.geometry))
        val baseDuration = max(10.0, route.durationSeconds + route.delaySeconds)
        val baseSpeedMps = (totalLength / baseDuration).coerceIn(7.0, 29.0)

        // Precompute cumulative distance for each step start along route geometry.
        val stepStartDistances = computeStepStartDistances(route)
        val potentialOffer = alternateRoute?.let {
            RouteTrafficAnalyzer.evaluateRerouteOffer(route, listOf(it), situations)
        }
        var offerEmitted = false
        var traveled = 0.0
        var elapsedSeconds = 0.0
        var lastBearing = GeoMath.bearingAlongPolyline(route.geometry, 0.0)

        while (true) {
            if (paused) {
                delay(tickIntervalMs)
                continue
            }

            val progress = (traveled / totalLength).coerceIn(0.0, 1.0)
            val point = GeoMath.pointAlongPolyline(route.geometry, traveled)
            val targetBearing = GeoMath.bearingAlongPolyline(route.geometry, traveled)
            lastBearing = GeoMath.lerpAngleDegrees(lastBearing, targetBearing, 0.25f)

            val stepIdx = stepStartDistances.indexOfLast { it <= traveled + 1.0 }.coerceAtLeast(0)
            val nextStepStart = stepStartDistances.getOrNull(stepIdx + 1) ?: totalLength
            val distToNext = max(0.0, nextStepStart - traveled)
            val remainingDist = max(0.0, totalLength - traveled)
            val remainingDur = baseDuration * (1.0 - progress)

            val step = route.steps.getOrNull(stepIdx)
            val roadName = step?.roadName?.takeIf { it.isNotBlank() } ?: "York"
            val speedLimitMph = inferSpeedLimitMph(roadName, baseSpeedMps)
            val undulatedSpeedMph = computeUndulatedSpeedMph(speedLimitMph, elapsedSeconds)
            val displaySpeedMps = if (progress > 0.96) {
                (baseSpeedMps * 0.45).toFloat()
            } else {
                (undulatedSpeedMph * MPH_TO_MPS).toFloat()
            }

            var emitOffer: RerouteOffer? = null
            if (!offerEmitted && potentialOffer != null && progress in 0.22..0.60) {
                emitOffer = potentialOffer
                offerEmitted = true
            }

            val arrived = traveled >= totalLength
            emit(
                SimulationTick(
                    telemetry = VehicleTelemetry(
                        location = point,
                        bearingDegrees = lastBearing,
                        speedMps = if (arrived) 0f else displaySpeedMps,
                        speedLimitMph = speedLimitMph,
                        currentRoadName = roadName,
                        accuracyMeters = 4f,
                        isSimulated = true
                    ),
                    currentStepIndex = stepIdx.coerceIn(0, max(0, route.steps.lastIndex)),
                    distanceToNextManeuverMeters = if (arrived) 0.0 else distToNext,
                    remainingDistanceMeters = remainingDist,
                    remainingDurationSeconds = remainingDur,
                    arrived = arrived,
                    rerouteOffer = emitOffer
                )
            )

            if (arrived) break
            val dtSeconds = tickIntervalMs / 1000.0
            elapsedSeconds += dtSeconds
            traveled = (traveled + baseSpeedMps * speedMultiplier * dtSeconds).coerceAtMost(totalLength)
            delay(tickIntervalMs)
        }
    }

    /**
     * Smoothly loops around York's real road network (Haxby Rd -> City Centre -> Foss Islands ->
     * Fulford Rd -> A64 -> Bishopthorpe Rd -> Nunnery Ln -> Haxby Rd) for instant desk testing.
     */
    fun simulateFreeDrive(
        start: GeoPoint = FallbackDemoData.defaultOrigin,
        initialSpeedMultiplier: Float = speedMultiplier,
        tickIntervalMs: Long = 50L
    ): Flow<SimulationTick> = flow {
        speedMultiplier = initialSpeedMultiplier.coerceIn(0.5f, 4.0f)
        val loop = FallbackDemoData.freeDriveLoop
        val roadNames = FallbackDemoData.freeDriveRoadNames
        val totalLength = max(1.0, GeoMath.polylineLengthMeters(loop))

        // Start nearest to requested point on the loop.
        val projection = GeoMath.distanceToPolylineMeters(start, loop)
        var traveled = projection.distanceAlongMeters.coerceIn(0.0, totalLength)
        var elapsedSeconds = 0.0
        var lastBearing = GeoMath.bearingAlongPolyline(loop, traveled)

        val segStarts = DoubleArray(loop.size)
        for (i in 1 until loop.size) {
            segStarts[i] = segStarts[i - 1] + GeoMath.distanceMeters(loop[i - 1], loop[i])
        }

        val cruiseMps = 13.4f // ~30 mph base city cruise
        while (true) {
            if (paused) {
                delay(tickIntervalMs)
                continue
            }

            val point = GeoMath.pointAlongPolyline(loop, traveled)
            val targetBearing = GeoMath.bearingAlongPolyline(loop, traveled)
            lastBearing = GeoMath.lerpAngleDegrees(lastBearing, targetBearing, 0.22f)

            val segIdx = segStarts.indexOfLast { it <= traveled }.coerceIn(0, roadNames.lastIndex)
            val roadName = roadNames.getOrElse(segIdx) { "Haxby Road" }
            val limitMph = inferSpeedLimitMph(roadName, cruiseMps.toDouble())
            val undulatedSpeedMph = computeUndulatedSpeedMph(limitMph, elapsedSeconds)
            val liveSpeedMps = (undulatedSpeedMph * MPH_TO_MPS).toFloat()

            emit(
                SimulationTick(
                    telemetry = VehicleTelemetry(
                        location = point,
                        bearingDegrees = lastBearing,
                        speedMps = liveSpeedMps,
                        speedLimitMph = limitMph,
                        currentRoadName = roadName,
                        accuracyMeters = 4f,
                        isSimulated = true
                    ),
                    arrived = false
                )
            )

            val dtSeconds = tickIntervalMs / 1000.0
            elapsedSeconds += dtSeconds
            traveled += liveSpeedMps * speedMultiplier * dtSeconds
            if (traveled >= totalLength) {
                traveled -= totalLength
            }
            delay(tickIntervalMs)
        }
    }

    private fun computeStepStartDistances(route: NavRoute): List<Double> {
        if (route.steps.isEmpty()) return listOf(0.0)
        val starts = ArrayList<Double>(route.steps.size)
        var cursor = 0.0
        for (i in route.steps.indices) {
            starts.add(cursor)
            val stepLen = route.steps[i].distanceMeters.takeIf { it > 0.0 }
                ?: GeoMath.polylineLengthMeters(route.steps[i].geometry)
            cursor += stepLen
        }
        return starts
    }

    /**
     * Smoothly undulates simulated speed between -3 mph and +8 mph around [limitMph]
     * so the sliding red speeding card activates and retracts naturally on open stretches.
     */
    internal fun computeUndulatedSpeedMph(limitMph: Int, elapsedSeconds: Double): Double {
        val wave = kotlin.math.sin(elapsedSeconds * 0.42) * 0.5 + 0.5 // 0.0..1.0 (~15s cycle)
        val deltaMph = -3.0 + wave * 11.0 // -3 mph to +8 mph
        return (limitMph + deltaMph).coerceAtLeast(8.0)
    }

    private fun inferSpeedLimitMph(roadName: String, speedMps: Double): Int {
        val lower = roadName.lowercase()
        return when {
            lower.contains("a64") && !lower.contains("interchange") -> 70
            lower.contains("a64 interchange") || lower.contains("a1237") || lower.contains("outer ring") -> 50
            lower.contains("fulford") || lower.contains("wigginton") || lower.contains("a19") -> 40
            lower.contains("monk bar") || lower.contains("layerthorpe") ||
                lower.contains("bishopthorpe") || lower.contains("bootham") ||
                lower.contains("station road") -> 20
            speedMps > 26.0 -> 70
            speedMps > 20.0 -> 50
            speedMps > 15.0 -> 40
            else -> 30
        }
    }

    companion object {
        private const val MPH_TO_MPS = 0.44704
    }
}
