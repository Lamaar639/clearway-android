package com.clearway.nav.auto

import androidx.car.app.annotations.RequiresCarApi
import androidx.car.app.model.Action
import androidx.car.app.model.Alert
import androidx.car.app.model.AlertCallback
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.versioning.CarAppApiLevels
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RerouteOffer
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.SituationType
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure, unit-testable mapping helpers between Clearway's domain models and
 * Android Auto Car App Library (`androidx.car.app:app:1.7.0`) navigation models.
 */
object CarTemplateMapper {
    private const val METERS_PER_FOOT = 0.3048
    private const val METERS_PER_YARD = 0.9144
    private const val METERS_PER_MILE = 1609.344
    private const val LN2 = 0.6931471805599453

    private const val MAX_SCALE_ZOOM_DELTA = 2.5
    private const val FLING_OFFSET_FACTOR = 0.18f
    private const val MAX_FLING_OFFSET_PX = 750f

    private const val HIGH_DELAY_SECONDS = 300.0
    private const val MODERATE_DELAY_SECONDS = 120.0

    val ClearwayObsidian: CarColor = CarColor.createCustom(0xFF141517.toInt(), 0xFF141517.toInt())
    val ClearwayBlue: CarColor = CarColor.createCustom(0xFF1B6CE5.toInt(), 0xFF1B6CE5.toInt())
    val ClearwayAmber: CarColor = CarColor.createCustom(0xFFF59E0B.toInt(), 0xFFF59E0B.toInt())
    val ClearwayRed: CarColor = CarColor.createCustom(0xFFE12D39.toInt(), 0xFFE12D39.toInt())
    val ClearwayEmerald: CarColor = CarColor.createCustom(0xFF10B981.toInt(), 0xFF10B981.toInt())

    /**
     * Maps a Clearway [ManeuverType] to its corresponding Car App Library [Maneuver] type constant.
     * Uses clockwise roundabout constants for UK left-hand traffic.
     */
    fun mapManeuverType(type: ManeuverType, roundaboutExit: Int? = null): Int = when (type) {
        ManeuverType.STRAIGHT -> Maneuver.TYPE_STRAIGHT
        ManeuverType.SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
        ManeuverType.RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        ManeuverType.SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
        ManeuverType.SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT
        ManeuverType.LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT
        ManeuverType.SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT
        ManeuverType.UTURN -> Maneuver.TYPE_U_TURN_RIGHT
        ManeuverType.ROUNDABOUT -> {
            if (roundaboutExit != null && roundaboutExit > 0) {
                Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW
            } else {
                Maneuver.TYPE_ROUNDABOUT_ENTER_CW
            }
        }
        ManeuverType.MERGE -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED
        ManeuverType.ARRIVE -> Maneuver.TYPE_DESTINATION
        ManeuverType.DEPART -> Maneuver.TYPE_DEPART
    }

    /**
     * Converts metres to a Car App Library [Distance] rounded cleanly for UK imperial or metric display.
     */
    fun toCarDistance(meters: Double, unit: DistanceUnit): Distance {
        val safeMeters = if (meters.isFinite()) max(0.0, meters) else 0.0
        return when (unit) {
            DistanceUnit.IMPERIAL_UK -> {
                val feet = safeMeters / METERS_PER_FOOT
                val miles = safeMeters / METERS_PER_MILE
                when {
                    feet < 300.0 -> {
                        val roundedFeet = when {
                            feet < 50.0 -> (feet / 10.0).roundToInt() * 10
                            else -> (feet / 50.0).roundToInt() * 50
                        }
                        Distance.create(max(0, roundedFeet).toDouble(), Distance.UNIT_FEET)
                    }
                    miles < 0.25 -> {
                        val yards = safeMeters / METERS_PER_YARD
                        val roundedYards = ((yards / 10.0).roundToInt() * 10).coerceAtLeast(10)
                        Distance.create(roundedYards.toDouble(), Distance.UNIT_YARDS)
                    }
                    miles < 10.0 -> Distance.create(miles, Distance.UNIT_MILES_P1)
                    else -> Distance.create(miles, Distance.UNIT_MILES)
                }
            }
            DistanceUnit.METRIC -> {
                when {
                    safeMeters < 1000.0 -> {
                        val roundedMeters = when {
                            safeMeters < 50.0 -> (safeMeters / 5.0).roundToInt() * 5
                            safeMeters < 200.0 -> (safeMeters / 10.0).roundToInt() * 10
                            else -> (safeMeters / 50.0).roundToInt() * 50
                        }
                        Distance.create(max(0, roundedMeters).toDouble(), Distance.UNIT_METERS)
                    }
                    safeMeters < 10_000.0 -> Distance.create(safeMeters / 1000.0, Distance.UNIT_KILOMETERS_P1)
                    else -> Distance.create(safeMeters / 1000.0, Distance.UNIT_KILOMETERS)
                }
            }
        }
    }

    /**
     * Builds turn-by-turn [RoutingInfo] for [NavigationTemplate] while actively navigating.
     * Surfaces an upcoming roadwork/closure/incident warning as `nextStep` when present along the route.
     */
    fun buildRoutingInfo(state: NavUiState): NavigationTemplate.NavigationInfo? {
        if (state.mode != AppMode.NAVIGATING) return null
        val route = state.activeRoute ?: return null
        val step = state.currentStep ?: route.steps.firstOrNull() ?: return null

        val currentManeuver = buildManeuver(step.maneuver, step.roundaboutExit)
        val cueText = step.instruction.ifBlank { step.roadName.ifBlank { "Continue" } }
        val currentStepBuilder = Step.Builder(cueText)
            .setManeuver(currentManeuver)
        if (step.roadName.isNotBlank()) {
            currentStepBuilder.setRoad(step.roadName)
        }
        val currentCarStep = currentStepBuilder.build()
        val currentDistance = toCarDistance(state.distanceToNextManeuverMeters, state.prefs.distanceUnit)

        val routingBuilder = RoutingInfo.Builder()
            .setCurrentStep(currentCarStep, currentDistance)

        val upcomingWarning = route.intersectingSituations.firstOrNull {
            it.type == SituationType.ROADWORKS ||
                it.type == SituationType.CLOSURE ||
                it.type == SituationType.ACCIDENT ||
                it.delayMinutes > 0
        }

        val nextCarStep: Step? = when {
            upcomingWarning != null -> {
                val delayTag = if (upcomingWarning.delayMinutes > 0) " · +${upcomingWarning.delayMinutes} min" else ""
                val warningCue = "${upcomingWarning.title}$delayTag"
                Step.Builder(warningCue)
                    .setManeuver(Maneuver.Builder(Maneuver.TYPE_STRAIGHT).build())
                    .apply {
                        if (upcomingWarning.roadName.isNotBlank()) {
                            setRoad(upcomingWarning.roadName)
                        }
                    }
                    .build()
            }
            state.nextStep != null -> {
                val next = state.nextStep!!
                val nextManeuver = buildManeuver(next.maneuver, next.roundaboutExit)
                Step.Builder(next.instruction.ifBlank { next.roadName.ifBlank { "Then continue" } })
                    .setManeuver(nextManeuver)
                    .apply {
                        if (next.roadName.isNotBlank()) {
                            setRoad(next.roadName)
                        }
                    }
                    .build()
            }
            else -> null
        }

        if (nextCarStep != null) {
            routingBuilder.setNextStep(nextCarStep)
        }

        return routingBuilder.build()
    }

    /**
     * Builds the destination [TravelEstimate] with traffic-delay color coding for [NavigationTemplate].
     */
    fun buildTravelEstimate(
        state: NavUiState,
        nowEpochMs: Long = System.currentTimeMillis()
    ): TravelEstimate? {
        if (state.mode != AppMode.NAVIGATING) return null
        val route = state.activeRoute ?: return null

        val remainingDistance = toCarDistance(state.remainingDistanceMeters, state.prefs.distanceUnit)
        val remainingSeconds = state.remainingDurationSeconds.takeIf { it.isFinite() }?.coerceAtLeast(0.0)?.toLong() ?: 0L
        val etaMs = if (state.etaEpochMs > 0L) state.etaEpochMs else nowEpochMs + remainingSeconds * 1000L

        val zoneId = ZoneId.systemDefault()
        val zoned = Instant.ofEpochMilli(etaMs).atZone(zoneId)
        val zoneOffsetSeconds = zoned.offset.totalSeconds
        val zoneShortName = zoneId.getDisplayName(TextStyle.SHORT, Locale.UK)
        val arrivalTime = DateTimeWithZone.create(etaMs, zoneOffsetSeconds, zoneShortName)

        val delayColor = when {
            route.delaySeconds >= HIGH_DELAY_SECONDS -> CarColor.RED
            route.delaySeconds >= MODERATE_DELAY_SECONDS -> CarColor.YELLOW
            else -> CarColor.GREEN
        }

        return TravelEstimate.Builder(remainingDistance, arrivalTime)
            .setRemainingTimeSeconds(remainingSeconds)
            .setRemainingTimeColor(delayColor)
            .setRemainingDistanceColor(CarColor.DEFAULT)
            .build()
    }

    /**
     * Builds the [Trip] metadata published to Android Auto's [androidx.car.app.navigation.NavigationManager].
     */
    fun buildTrip(
        state: NavUiState,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Trip {
        val tripBuilder = Trip.Builder()
            .setCurrentRoad(state.vehicle.currentRoadName.ifBlank { "Clearway" })

        if (state.isRouting) {
            return tripBuilder.setLoading(true).build()
        }

        val destination = state.selectedDestination
        val destinationEstimate = buildTravelEstimate(state, nowEpochMs)

        if (destination != null && destinationEstimate != null) {
            val carDestination = Destination.Builder()
                .setName(destination.name.ifBlank { "Destination" })
                .setAddress(destination.subtitle.ifBlank { "Destination" })
                .build()
            tripBuilder.addDestination(carDestination, destinationEstimate)
        }

        val currentStep = state.currentStep
        if (currentStep != null && destinationEstimate != null) {
            val stepCar = Step.Builder(currentStep.instruction.ifBlank { currentStep.roadName.ifBlank { "Continue" } })
                .setManeuver(buildManeuver(currentStep.maneuver, currentStep.roundaboutExit))
                .apply {
                    if (currentStep.roadName.isNotBlank()) {
                        setRoad(currentStep.roadName)
                    }
                }
                .build()

            val stepRemainingSeconds = currentStep.durationSeconds.takeIf { it.isFinite() }?.coerceAtLeast(0.0)?.toLong() ?: 0L
            val stepEtaMs = nowEpochMs + stepRemainingSeconds * 1000L
            val zoneId = ZoneId.systemDefault()
            val zoned = Instant.ofEpochMilli(stepEtaMs).atZone(zoneId)
            val stepArrival = DateTimeWithZone.create(
                stepEtaMs,
                zoned.offset.totalSeconds,
                zoneId.getDisplayName(TextStyle.SHORT, Locale.UK)
            )
            val stepEstimate = TravelEstimate.Builder(
                toCarDistance(state.distanceToNextManeuverMeters, state.prefs.distanceUnit),
                stepArrival
            )
                .setRemainingTimeSeconds(stepRemainingSeconds)
                .build()
            tripBuilder.addStep(stepCar, stepEstimate)
        }

        return tripBuilder.build()
    }

    /**
     * Builds a Car API 5+ reroute [Alert] offering a faster alternate route.
     */
    @RequiresCarApi(CarAppApiLevels.LEVEL_5)
    fun buildRerouteAlert(
        offer: RerouteOffer,
        onAccept: () -> Unit,
        onDismiss: () -> Unit
    ): Alert {
        val alertId = alertIdForOffer(offer.id)
        val durationMs = offer.expiresInSeconds.coerceIn(5, 30) * 1000L
        val title = offer.headline.ifBlank { "Faster route available" }
        val subtitle = buildString {
            if (offer.timeSavedMinutes > 0) {
                append("Save ${offer.timeSavedMinutes} min")
            } else {
                append("Clearer route")
            }
            if (offer.badgeText.isNotBlank()) {
                append(" · ")
                append(offer.badgeText)
            }
        }

        val acceptAction = Action.Builder()
            .setTitle("Reroute")
            .setOnClickListener { onAccept() }
            .build()

        val dismissAction = Action.Builder()
            .setTitle("Keep")
            .setOnClickListener { onDismiss() }
            .build()

        return Alert.Builder(alertId, CarText.create(title), durationMs)
            .setSubtitle(CarText.create(subtitle))
            .addAction(acceptAction)
            .addAction(dismissAction)
            .setCallback(object : AlertCallback {
                override fun onCancel(reason: Int) {
                    if (reason != AlertCallback.REASON_NOT_SUPPORTED) {
                        onDismiss()
                    }
                }

                override fun onDismiss() {
                    onDismiss()
                }
            })
            .build()
    }

    /**
     * Computes a stable positive non-zero alert ID for a given reroute offer identifier.
     */
    fun alertIdForOffer(offerId: String): Int {
        val raw = offerId.hashCode()
        return if (raw == 0 || raw == Int.MIN_VALUE) 1 else abs(raw)
    }

    /**
     * Formats a search result's subtitle prefixed with straight-line distance from [origin].
     */
    fun formatPlaceDistanceSubtitle(
        origin: GeoPoint,
        place: SearchPlace,
        unit: DistanceUnit
    ): String {
        val distMeters = GeoMath.distanceMeters(origin, place.location)
        val distText = DistanceFormatter.formatDistance(distMeters, unit)
        return if (place.subtitle.isNotBlank()) {
            "$distText · ${place.subtitle}"
        } else {
            distText
        }
    }

    /**
     * Converts a pinch gesture [scaleFactor] into a safe clamped zoom delta in log2 space.
     */
    fun computeScaleZoomDelta(scaleFactor: Float): Double {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return 0.0
        val delta = ln(scaleFactor.toDouble()) / LN2
        return if (delta.isFinite()) delta.coerceIn(-MAX_SCALE_ZOOM_DELTA, MAX_SCALE_ZOOM_DELTA) else 0.0
    }

    /**
     * Converts fling velocities (px/s) into a safe clamped kinetic scroll offset pair.
     */
    fun computeFlingScrollOffset(velocityX: Float, velocityY: Float): Pair<Float, Float> {
        val safeVx = if (velocityX.isFinite()) velocityX else 0f
        val safeVy = if (velocityY.isFinite()) velocityY else 0f
        val dx = (safeVx * FLING_OFFSET_FACTOR).coerceIn(-MAX_FLING_OFFSET_PX, MAX_FLING_OFFSET_PX)
        val dy = (safeVy * FLING_OFFSET_FACTOR).coerceIn(-MAX_FLING_OFFSET_PX, MAX_FLING_OFFSET_PX)
        return dx to dy
    }

    private fun buildManeuver(type: ManeuverType, roundaboutExit: Int?): Maneuver {
        val mapped = mapManeuverType(type, roundaboutExit)
        val builder = Maneuver.Builder(mapped)
        if (mapped == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW) {
            builder.setRoundaboutExitNumber((roundaboutExit ?: 1).coerceAtLeast(1))
        }
        return builder.build()
    }
}
