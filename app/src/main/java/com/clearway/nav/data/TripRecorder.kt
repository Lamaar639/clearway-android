package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.TripLegSummary
import com.clearway.nav.domain.TripPause
import com.clearway.nav.domain.TripTrackPoint
import com.clearway.nav.domain.VehicleTelemetry
import kotlin.math.abs
import kotlin.math.max

/**
 * Result emitted on each telemetry tick fed into [TripRecorder.onTelemetry].
 */
data class TripRecorderUpdate(
    val isRecording: Boolean,
    val checkpointTrip: RecordedTrip? = null,
    val finalizedTrip: RecordedTrip? = null
)

/**
 * Pure-Kotlin automatic journey recorder with movement-triggered start, smart track-point
 * downsampling, extended pause detection, idle auto-finalization, crash-resilient checkpoints,
 * and per-road leg summary construction.
 */
class TripRecorder(
    private val pauseThresholdSeconds: Long = 45L,
    private val idleFinalizeSeconds: Long = 180L,
    private val minSaveDistanceMeters: Double = 150.0
) {
    private var isRecording: Boolean = false
    private var tripId: String = ""
    private var tripStartTimeMs: Long = 0L
    private var tripStartLabel: String? = null
    private var firstObservedLocation: GeoPoint? = null

    private val points = ArrayList<TripTrackPoint>()
    private val pauses = ArrayList<TripPause>()

    private var totalDistanceMeters: Double = 0.0
    private var lastPoint: TripTrackPoint? = null
    private var lastCheckpointMs: Long = 0L
    private var lastCheckpointDistMeters: Double = 0.0

    // Stop / pause tracking
    private var stopAnchorLocation: GeoPoint? = null
    private var stopAnchorRoadName: String = ""
    private var stopStartMs: Long? = null
    private var activePauseId: String? = null

    /**
     * Explicitly starts a new trip (e.g., when tapping Start Navigation).
     */
    fun startTripExplicitly(
        telemetry: VehicleTelemetry,
        startLabel: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (isRecording) {
            if (!startLabel.isNullOrBlank() && tripStartLabel.isNullOrBlank()) {
                tripStartLabel = startLabel
            }
            return
        }
        beginTrip(telemetry, startLabel, nowMs)
    }

    /**
     * Processes a live road-snapped [VehicleTelemetry] update.
     */
    fun onTelemetry(
        telemetry: VehicleTelemetry,
        nowMs: Long = System.currentTimeMillis()
    ): TripRecorderUpdate {
        val loc = telemetry.location
        if (firstObservedLocation == null) {
            firstObservedLocation = loc
        }

        if (!isRecording) {
            val movedFromStart = GeoMath.distanceMeters(firstObservedLocation!!, loc)
            val shouldStart = telemetry.speedMps >= AUTO_START_SPEED_MPS || movedFromStart >= AUTO_START_DISTANCE_METERS
            if (!shouldStart) {
                return TripRecorderUpdate(isRecording = false)
            }
            beginTrip(telemetry, startLabel = null, nowMs = nowMs)
            return TripRecorderUpdate(
                isRecording = true,
                checkpointTrip = buildSnapshot(nowMs, endLabelOverride = null, inProgress = true)
            )
        }

        val prev = lastPoint
        if (prev != null) {
            val stepDist = GeoMath.distanceMeters(GeoPoint(prev.lat, prev.lon), loc)
            // Ignore obvious GPS teleport glitches.
            if (stepDist > MAX_STEP_METERS) {
                return TripRecorderUpdate(isRecording = true)
            }

            // Track stationary pauses & idle auto-finalization.
            val isStationary = telemetry.speedMps < STATIONARY_SPEED_MPS &&
                (stopAnchorLocation == null || GeoMath.distanceMeters(stopAnchorLocation!!, loc) <= STOP_RADIUS_METERS)

            if (isStationary) {
                if (stopStartMs == null) {
                    stopAnchorLocation = loc
                    stopAnchorRoadName = telemetry.currentRoadName
                    stopStartMs = nowMs
                }
                val stoppedSec = ((nowMs - stopStartMs!!) / 1000L).coerceAtLeast(0L)
                if (stoppedSec >= pauseThresholdSeconds) {
                    upsertActivePause(
                        location = stopAnchorLocation ?: loc,
                        roadName = stopAnchorRoadName.ifBlank { telemetry.currentRoadName },
                        startMs = stopStartMs!!,
                        endMs = nowMs,
                        durationSec = stoppedSec
                    )
                }
                if (stoppedSec >= idleFinalizeSeconds) {
                    val finalized = finalizeCurrentTrip(endLabelOverride = null, nowMs = nowMs)
                    return TripRecorderUpdate(isRecording = false, finalizedTrip = finalized)
                }
            } else {
                // Resumed moving — close any active pause cleanly.
                stopAnchorLocation = null
                stopAnchorRoadName = ""
                stopStartMs = null
                activePauseId = null
            }

            val elapsedMs = nowMs - prev.timestampMs
            val bearingDelta = abs(signedAngleDiff(prev.bearingDegrees, telemetry.bearingDegrees))
            val shouldSample = stepDist >= SAMPLE_MIN_DISTANCE_METERS ||
                elapsedMs >= SAMPLE_MIN_INTERVAL_MS ||
                telemetry.speedLimitMph != prev.speedLimitMph ||
                bearingDelta >= SAMPLE_TURN_ANGLE_DEG

            if (shouldSample) {
                if (stepDist >= 1.5) totalDistanceMeters += stepDist
                val sample = toTrackPoint(telemetry, nowMs)
                points.add(sample)
                lastPoint = sample
            }
        } else {
            val sample = toTrackPoint(telemetry, nowMs)
            points.add(sample)
            lastPoint = sample
        }

        val checkpointDue = (nowMs - lastCheckpointMs >= CHECKPOINT_INTERVAL_MS) ||
            (totalDistanceMeters - lastCheckpointDistMeters >= CHECKPOINT_DISTANCE_METERS)
        val checkpoint = if (checkpointDue && points.size >= 2) {
            lastCheckpointMs = nowMs
            lastCheckpointDistMeters = totalDistanceMeters
            buildSnapshot(nowMs, endLabelOverride = null, inProgress = true)
        } else {
            null
        }

        return TripRecorderUpdate(isRecording = true, checkpointTrip = checkpoint)
    }

    /**
     * Finalizes and resets the active trip. Returns a [RecordedTrip] only if it meets
     * minimum distance and sample thresholds; otherwise returns `null`.
     */
    fun finalizeCurrentTrip(
        endLabelOverride: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): RecordedTrip? {
        if (!isRecording) return null
        val snapshot = if (totalDistanceMeters >= minSaveDistanceMeters && points.size >= MIN_SAVE_POINTS) {
            buildSnapshot(nowMs, endLabelOverride = endLabelOverride, inProgress = false)
        } else {
            null
        }
        resetState()
        return snapshot
    }

    /**
     * Returns an in-progress snapshot of the currently recording trip without stopping it.
     */
    fun snapshotActiveTrip(nowMs: Long = System.currentTimeMillis()): RecordedTrip? {
        if (!isRecording || points.isEmpty()) return null
        return buildSnapshot(nowMs, endLabelOverride = null, inProgress = true)
    }

    fun isCurrentlyRecording(): Boolean = isRecording

    private fun beginTrip(telemetry: VehicleTelemetry, startLabel: String?, nowMs: Long) {
        resetState()
        isRecording = true
        tripId = "trip_$nowMs"
        tripStartTimeMs = nowMs
        tripStartLabel = startLabel?.takeIf { it.isNotBlank() }
        val first = toTrackPoint(telemetry, nowMs)
        points.add(first)
        lastPoint = first
        lastCheckpointMs = nowMs
        lastCheckpointDistMeters = 0.0
    }

    private fun resetState() {
        isRecording = false
        tripId = ""
        tripStartTimeMs = 0L
        tripStartLabel = null
        points.clear()
        pauses.clear()
        totalDistanceMeters = 0.0
        lastPoint = null
        lastCheckpointMs = 0L
        lastCheckpointDistMeters = 0.0
        stopAnchorLocation = null
        stopAnchorRoadName = ""
        stopStartMs = null
        activePauseId = null
        firstObservedLocation = null
    }

    private fun upsertActivePause(
        location: GeoPoint,
        roadName: String,
        startMs: Long,
        endMs: Long,
        durationSec: Long
    ) {
        val existingId = activePauseId
        if (existingId != null) {
            val idx = pauses.indexOfFirst { it.id == existingId }
            if (idx >= 0) {
                pauses[idx] = pauses[idx].copy(
                    endTimeMs = endMs,
                    durationSeconds = durationSec,
                    roadName = pauses[idx].roadName.ifBlank { roadName }
                )
                return
            }
        }
        val newId = "pause_${tripId}_$startMs"
        activePauseId = newId
        pauses.add(
            TripPause(
                id = newId,
                location = location,
                roadName = roadName.ifBlank { "Stopped" },
                startTimeMs = startMs,
                endTimeMs = endMs,
                durationSeconds = durationSec
            )
        )
    }

    private fun buildSnapshot(
        nowMs: Long,
        endLabelOverride: String?,
        inProgress: Boolean
    ): RecordedTrip {
        val safePoints = points.toList()
        val safePauses = pauses.toList()
        val first = safePoints.first()
        val last = safePoints.last()
        val endTime = max(last.timestampMs, nowMs)
        val totalDurationSec = ((endTime - tripStartTimeMs) / 1000L).coerceAtLeast(0L)
        val pauseDurationSec = safePauses.sumOf { it.durationSeconds }.coerceAtMost(totalDurationSec)
        val movingDurationSec = (totalDurationSec - pauseDurationSec).coerceAtLeast(0L)

        val computedDist = computePolylineDistance(safePoints)
        val finalDist = max(totalDistanceMeters, computedDist)
        val avgSpeedMps = if (totalDurationSec > 0L) (finalDist / totalDurationSec).toFloat() else 0f
        val movingAvgMps = if (movingDurationSec > 0L) (finalDist / movingDurationSec).toFloat() else avgSpeedMps
        val maxSpeedMps = safePoints.maxOfOrNull { it.speedMps } ?: 0f

        val startLabel = tripStartLabel
            ?: first.roadName.takeIf { it.isNotBlank() }
            ?: "Start"
        val endLabel = endLabelOverride?.takeIf { it.isNotBlank() }
            ?: last.roadName.takeIf { it.isNotBlank() }
            ?: "Destination"

        return RecordedTrip(
            id = tripId,
            startTimeMs = tripStartTimeMs,
            endTimeMs = endTime,
            startLabel = startLabel,
            endLabel = endLabel,
            startLocation = GeoPoint(first.lat, first.lon),
            endLocation = GeoPoint(last.lat, last.lon),
            totalDistanceMeters = finalDist,
            totalDurationSeconds = totalDurationSec,
            movingDurationSeconds = movingDurationSec,
            pauseDurationSeconds = pauseDurationSec,
            averageSpeedMps = avgSpeedMps,
            movingAverageSpeedMps = movingAvgMps,
            maxSpeedMps = maxSpeedMps,
            points = safePoints,
            pauses = safePauses,
            legs = buildLegs(safePoints),
            isInProgress = inProgress
        )
    }

    private fun toTrackPoint(telemetry: VehicleTelemetry, nowMs: Long) = TripTrackPoint(
        lat = telemetry.location.lat,
        lon = telemetry.location.lon,
        timestampMs = nowMs,
        speedMps = telemetry.speedMps.coerceAtLeast(0f),
        speedLimitMph = telemetry.speedLimitMph.coerceAtLeast(0),
        roadName = telemetry.currentRoadName,
        bearingDegrees = telemetry.bearingDegrees
    )

    private fun signedAngleDiff(from: Float, to: Float): Float {
        var delta = GeoMath.normalizeAngle(to) - GeoMath.normalizeAngle(from)
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    companion object {
        private const val AUTO_START_SPEED_MPS = 2.2f
        private const val AUTO_START_DISTANCE_METERS = 80.0
        private const val STATIONARY_SPEED_MPS = 0.9f
        private const val STOP_RADIUS_METERS = 25.0
        private const val MAX_STEP_METERS = 500.0
        private const val SAMPLE_MIN_DISTANCE_METERS = 10.0
        private const val SAMPLE_MIN_INTERVAL_MS = 3_000L
        private const val SAMPLE_TURN_ANGLE_DEG = 18f
        private const val CHECKPOINT_INTERVAL_MS = 30_000L
        private const val CHECKPOINT_DISTANCE_METERS = 250.0
        private const val MIN_SAVE_POINTS = 3
        private const val SLIVER_MERGE_METERS = 30.0

        /**
         * Groups consecutive [points] by road name + speed limit, merging tiny `< 30m` slivers,
         * and computes exact leg distance, duration, average speed, and max speed.
         */
        fun buildLegs(points: List<TripTrackPoint>): List<TripLegSummary> {
            if (points.size < 2) return emptyList()
            val rawRanges = ArrayList<IntRange>()
            var start = 0
            var curRoad = points[0].roadName.ifBlank { "Unnamed Road" }
            var curLimit = points[0].speedLimitMph

            for (i in 1 until points.size) {
                val road = points[i].roadName.ifBlank { curRoad }
                val limit = points[i].speedLimitMph
                if (road != curRoad || limit != curLimit) {
                    rawRanges.add(start..(i - 1).coerceAtLeast(start))
                    start = i
                    curRoad = road
                    curLimit = limit
                }
            }
            rawRanges.add(start..points.lastIndex)

            // Merge tiny sliver legs (< 30 m) into neighbor when multiple legs exist.
            val merged = ArrayList<IntRange>()
            for (range in rawRanges) {
                val sliceEnd = (range.last + 1).coerceAtMost(points.lastIndex)
                val dist = rangeDistance(points, range.first, sliceEnd)
                if (merged.isNotEmpty() && dist < SLIVER_MERGE_METERS) {
                    val prev = merged.removeAt(merged.lastIndex)
                    merged.add(prev.first..range.last)
                } else {
                    merged.add(range)
                }
            }

            return merged.mapIndexed { idx, range ->
                val endIdx = range.last.coerceAtLeast(range.first)
                val linkEnd = (endIdx + 1).coerceAtMost(points.lastIndex)
                val dist = rangeDistance(points, range.first, linkEnd)
                val startTs = points[range.first].timestampMs
                val endTs = points[linkEnd].timestampMs
                val durSec = ((endTs - startTs) / 1000.0).coerceAtLeast(0.0)
                val legPoints = points.subList(range.first, endIdx + 1)
                val avgSpeed = if (durSec > 0.0) (dist / durSec).toFloat() else legPoints.map { it.speedMps }.average().toFloat()
                val maxSpeed = legPoints.maxOfOrNull { it.speedMps } ?: 0f
                val dominantRoad = legPoints.firstOrNull { it.roadName.isNotBlank() }?.roadName ?: "Unnamed Road"
                val dominantLimit = legPoints.firstOrNull { it.speedLimitMph > 0 }?.speedLimitMph ?: 0

                TripLegSummary(
                    index = idx,
                    roadName = dominantRoad,
                    speedLimitMph = dominantLimit,
                    startPointIndex = range.first,
                    endPointIndex = endIdx,
                    distanceMeters = dist,
                    durationSeconds = durSec,
                    averageSpeedMps = avgSpeed,
                    maxSpeedMps = maxSpeed
                )
            }
        }

        /** Finds the index of the track point closest to [tapped] within [maxDistanceMeters]. */
        fun findNearestPointIndex(
            trip: RecordedTrip,
            tapped: GeoPoint,
            maxDistanceMeters: Double = 65.0
        ): Int? {
            if (trip.points.isEmpty()) return null
            var bestIdx = -1
            var bestDist = Double.POSITIVE_INFINITY
            for (i in trip.points.indices) {
                val p = trip.points[i]
                val d = GeoMath.distanceMeters(tapped, GeoPoint(p.lat, p.lon))
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
            return if (bestIdx >= 0 && bestDist <= maxDistanceMeters) bestIdx else null
        }

        /** Finds the nearest [TripPause] to [tapped] within [maxDistanceMeters]. */
        fun findNearestPause(
            trip: RecordedTrip,
            tapped: GeoPoint,
            maxDistanceMeters: Double = 65.0
        ): TripPause? {
            if (trip.pauses.isEmpty()) return null
            val nearest = trip.pauses.minByOrNull { GeoMath.distanceMeters(tapped, it.location) } ?: return null
            return if (GeoMath.distanceMeters(tapped, nearest.location) <= maxDistanceMeters) nearest else null
        }

        /** Returns the [TripLegSummary] containing [pointIndex], if any. */
        fun legForPointIndex(trip: RecordedTrip, pointIndex: Int): TripLegSummary? =
            trip.legs.firstOrNull { pointIndex in it.startPointIndex..it.endPointIndex }

        private fun computePolylineDistance(points: List<TripTrackPoint>): Double {
            if (points.size < 2) return 0.0
            var total = 0.0
            for (i in 0 until points.lastIndex) {
                val d = GeoMath.distanceMeters(
                    GeoPoint(points[i].lat, points[i].lon),
                    GeoPoint(points[i + 1].lat, points[i + 1].lon)
                )
                if (d <= MAX_STEP_METERS) total += d
            }
            return total
        }

        private fun rangeDistance(points: List<TripTrackPoint>, fromIdx: Int, toIdx: Int): Double {
            if (toIdx <= fromIdx || points.size < 2) return 0.0
            var total = 0.0
            for (i in fromIdx until toIdx.coerceAtMost(points.lastIndex)) {
                total += GeoMath.distanceMeters(
                    GeoPoint(points[i].lat, points[i].lon),
                    GeoPoint(points[i + 1].lat, points[i + 1].lon)
                )
            }
            return total
        }
    }
}
