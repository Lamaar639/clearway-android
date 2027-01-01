package com.clearway.nav.auto

import androidx.car.app.model.CarColor
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.RoutingInfo
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RerouteOffer
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.VehicleTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarTemplateMapperTest {

    private val yorkOrigin = GeoPoint(53.9866, -1.0745)
    private val yorkMinster = GeoPoint(53.9623, -1.0819)

    private fun sampleRoute(
        delaySeconds: Double = 0.0,
        situations: List<RoadSituation> = emptyList(),
        steps: List<RouteStep> = defaultSteps()
    ): NavRoute = NavRoute(
        id = "route_1",
        label = "Via Haxby Road",
        tag = "Fastest",
        geometry = listOf(yorkOrigin, yorkMinster),
        steps = steps,
        distanceMeters = 3218.688, // 2.0 mi
        durationSeconds = 480.0,
        delaySeconds = delaySeconds,
        intersectingSituations = situations
    )

    private fun defaultSteps(): List<RouteStep> = listOf(
        RouteStep(
            index = 0,
            instruction = "Take the 2nd exit onto Foss Islands Road",
            roadName = "Foss Islands Road",
            maneuver = ManeuverType.ROUNDABOUT,
            roundaboutExit = 2,
            distanceMeters = 450.0,
            durationSeconds = 60.0,
            startLocation = yorkOrigin,
            geometry = listOf(yorkOrigin, yorkMinster)
        ),
        RouteStep(
            index = 1,
            instruction = "Turn left onto Deangate",
            roadName = "Deangate",
            maneuver = ManeuverType.LEFT,
            distanceMeters = 300.0,
            durationSeconds = 40.0,
            startLocation = yorkMinster,
            geometry = listOf(yorkMinster)
        )
    )

    @Test
    fun mapManeuverType_mapsAll12Types() {
        assertEquals(Maneuver.TYPE_STRAIGHT, CarTemplateMapper.mapManeuverType(ManeuverType.STRAIGHT))
        assertEquals(Maneuver.TYPE_TURN_SLIGHT_RIGHT, CarTemplateMapper.mapManeuverType(ManeuverType.SLIGHT_RIGHT))
        assertEquals(Maneuver.TYPE_TURN_NORMAL_RIGHT, CarTemplateMapper.mapManeuverType(ManeuverType.RIGHT))
        assertEquals(Maneuver.TYPE_TURN_SHARP_RIGHT, CarTemplateMapper.mapManeuverType(ManeuverType.SHARP_RIGHT))
        assertEquals(Maneuver.TYPE_TURN_SLIGHT_LEFT, CarTemplateMapper.mapManeuverType(ManeuverType.SLIGHT_LEFT))
        assertEquals(Maneuver.TYPE_TURN_NORMAL_LEFT, CarTemplateMapper.mapManeuverType(ManeuverType.LEFT))
        assertEquals(Maneuver.TYPE_TURN_SHARP_LEFT, CarTemplateMapper.mapManeuverType(ManeuverType.SHARP_LEFT))
        assertEquals(Maneuver.TYPE_U_TURN_RIGHT, CarTemplateMapper.mapManeuverType(ManeuverType.UTURN))
        assertEquals(
            Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW,
            CarTemplateMapper.mapManeuverType(ManeuverType.ROUNDABOUT, roundaboutExit = 2)
        )
        assertEquals(
            Maneuver.TYPE_ROUNDABOUT_ENTER_CW,
            CarTemplateMapper.mapManeuverType(ManeuverType.ROUNDABOUT, roundaboutExit = null)
        )
        assertEquals(
            Maneuver.TYPE_ROUNDABOUT_ENTER_CW,
            CarTemplateMapper.mapManeuverType(ManeuverType.ROUNDABOUT, roundaboutExit = 0)
        )
        assertEquals(Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED, CarTemplateMapper.mapManeuverType(ManeuverType.MERGE))
        assertEquals(Maneuver.TYPE_DESTINATION, CarTemplateMapper.mapManeuverType(ManeuverType.ARRIVE))
        assertEquals(Maneuver.TYPE_DEPART, CarTemplateMapper.mapManeuverType(ManeuverType.DEPART))
    }

    @Test
    fun toCarDistance_ukImperialRanges() {
        val feet = CarTemplateMapper.toCarDistance(45.0, DistanceUnit.IMPERIAL_UK)
        assertEquals(Distance.UNIT_FEET, feet.displayUnit)
        assertEquals(150.0, feet.displayDistance, 0.01)

        val yards = CarTemplateMapper.toCarDistance(250.0, DistanceUnit.IMPERIAL_UK)
        assertEquals(Distance.UNIT_YARDS, yards.displayUnit)
        assertEquals(270.0, yards.displayDistance, 0.01)

        val milesP1 = CarTemplateMapper.toCarDistance(3218.688, DistanceUnit.IMPERIAL_UK)
        assertEquals(Distance.UNIT_MILES_P1, milesP1.displayUnit)
        assertEquals(2.0, milesP1.displayDistance, 0.01)

        val milesWhole = CarTemplateMapper.toCarDistance(20_000.0, DistanceUnit.IMPERIAL_UK)
        assertEquals(Distance.UNIT_MILES, milesWhole.displayUnit)
        assertEquals(20_000.0 / 1609.344, milesWhole.displayDistance, 0.01)
    }

    @Test
    fun toCarDistance_metricRangesAndInvalidInputs() {
        val meters = CarTemplateMapper.toCarDistance(340.0, DistanceUnit.METRIC)
        assertEquals(Distance.UNIT_METERS, meters.displayUnit)
        assertEquals(350.0, meters.displayDistance, 0.01)

        val kmP1 = CarTemplateMapper.toCarDistance(3700.0, DistanceUnit.METRIC)
        assertEquals(Distance.UNIT_KILOMETERS_P1, kmP1.displayUnit)
        assertEquals(3.7, kmP1.displayDistance, 0.01)

        val kmWhole = CarTemplateMapper.toCarDistance(15_400.0, DistanceUnit.METRIC)
        assertEquals(Distance.UNIT_KILOMETERS, kmWhole.displayUnit)
        assertEquals(15.4, kmWhole.displayDistance, 0.01)

        val nanDist = CarTemplateMapper.toCarDistance(Double.NaN, DistanceUnit.METRIC)
        assertEquals(0.0, nanDist.displayDistance, 0.01)

        val negDist = CarTemplateMapper.toCarDistance(-50.0, DistanceUnit.IMPERIAL_UK)
        assertEquals(0.0, negDist.displayDistance, 0.01)
    }

    @Test
    fun buildTravelEstimate_delayColorCodingAndIdleGuard() {
        val idleState = NavUiState(mode = AppMode.IDLE, routes = listOf(sampleRoute()))
        assertNull(CarTemplateMapper.buildTravelEstimate(idleState, nowEpochMs = 1_000_000L))

        val clearRoute = sampleRoute(delaySeconds = 30.0)
        val clearEstimate = CarTemplateMapper.buildTravelEstimate(
            NavUiState(
                mode = AppMode.NAVIGATING,
                routes = listOf(clearRoute),
                selectedRouteId = clearRoute.id,
                remainingDistanceMeters = 3218.688,
                remainingDurationSeconds = 480.0
            ),
            nowEpochMs = 1_000_000L
        )
        assertNotNull(clearEstimate)
        assertEquals(CarColor.GREEN, clearEstimate!!.remainingTimeColor)
        assertEquals(480L, clearEstimate.remainingTimeSeconds)

        val moderateRoute = sampleRoute(delaySeconds = 180.0)
        val moderateEstimate = CarTemplateMapper.buildTravelEstimate(
            NavUiState(
                mode = AppMode.NAVIGATING,
                routes = listOf(moderateRoute),
                selectedRouteId = moderateRoute.id,
                remainingDistanceMeters = 3218.688,
                remainingDurationSeconds = 600.0
            ),
            nowEpochMs = 1_000_000L
        )
        assertEquals(CarColor.YELLOW, moderateEstimate!!.remainingTimeColor)

        val heavyRoute = sampleRoute(delaySeconds = 420.0)
        val heavyEstimate = CarTemplateMapper.buildTravelEstimate(
            NavUiState(
                mode = AppMode.NAVIGATING,
                routes = listOf(heavyRoute),
                selectedRouteId = heavyRoute.id,
                remainingDistanceMeters = 3218.688,
                remainingDurationSeconds = 900.0
            ),
            nowEpochMs = 1_000_000L
        )
        assertEquals(CarColor.RED, heavyEstimate!!.remainingTimeColor)
    }

    @Test
    fun buildRoutingInfo_prioritizesUpcomingRoadworkWarningOverNextStep() {
        val idle = NavUiState(mode = AppMode.IDLE, routes = listOf(sampleRoute()))
        assertNull(CarTemplateMapper.buildRoutingInfo(idle))

        val clearRoute = sampleRoute(situations = emptyList())
        val clearInfo = CarTemplateMapper.buildRoutingInfo(
            NavUiState(
                mode = AppMode.NAVIGATING,
                routes = listOf(clearRoute),
                selectedRouteId = clearRoute.id,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = 450.0,
                prefs = MapLayerPrefs(distanceUnit = DistanceUnit.IMPERIAL_UK)
            )
        ) as RoutingInfo
        assertEquals(
            Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW,
            clearInfo.currentStep!!.maneuver!!.type
        )
        assertEquals(2, clearInfo.currentStep!!.maneuver!!.roundaboutExitNumber)
        assertEquals("Turn left onto Deangate", clearInfo.nextStep!!.cue!!.toString())

        val roadwork = RoadSituation(
            id = "rw_1",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Temp Lights",
            roadName = "Haxby Road",
            description = "Utility works",
            location = yorkOrigin,
            delayMinutes = 4,
            source = DataSourceBadge.LIVE_OSM
        )
        val warnedRoute = sampleRoute(situations = listOf(roadwork))
        val warnedInfo = CarTemplateMapper.buildRoutingInfo(
            NavUiState(
                mode = AppMode.NAVIGATING,
                routes = listOf(warnedRoute),
                selectedRouteId = warnedRoute.id,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = 450.0
            )
        ) as RoutingInfo
        assertEquals("Temp Lights · +4 min", warnedInfo.nextStep!!.cue!!.toString())
        assertEquals("Haxby Road", warnedInfo.nextStep!!.road!!.toString())
    }

    @Test
    fun buildTrip_handlesLoadingAndActiveNavigation() {
        val loadingTrip = CarTemplateMapper.buildTrip(
            NavUiState(
                mode = AppMode.ROUTE_PREVIEW,
                isRouting = true,
                vehicle = VehicleTelemetry(currentRoadName = "Gillygate", speedLimitMph = 30)
            ),
            nowEpochMs = 1_000_000L
        )
        assertTrue(loadingTrip.isLoading)
        assertEquals("Gillygate", loadingTrip.currentRoad!!.toString())

        val route = sampleRoute(delaySeconds = 60.0)
        val activeTrip = CarTemplateMapper.buildTrip(
            NavUiState(
                mode = AppMode.NAVIGATING,
                vehicle = VehicleTelemetry(currentRoadName = "Haxby Road", speedLimitMph = 30),
                selectedDestination = SearchPlace(
                    id = "dest",
                    name = "York Minster",
                    subtitle = "Deangate, York YO1 7HH",
                    location = yorkMinster
                ),
                routes = listOf(route),
                selectedRouteId = route.id,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = 450.0,
                remainingDistanceMeters = 3218.688,
                remainingDurationSeconds = 540.0
            ),
            nowEpochMs = 1_000_000L
        )
        assertEquals("Haxby Road", activeTrip.currentRoad!!.toString())
        assertEquals(1, activeTrip.destinations.size)
        assertEquals("York Minster", activeTrip.destinations[0].name!!.toString())
        assertEquals(1, activeTrip.steps.size)
        assertEquals("Foss Islands Road", activeTrip.steps[0].road!!.toString())
    }

    @Test
    fun buildRerouteAlert_populatesTitleSubtitleAndActions() {
        val offer = RerouteOffer(
            id = "reroute_a1237",
            headline = "Faster route via A1237",
            badgeText = "Avoids Roadworks",
            badgeType = SituationType.ROADWORKS,
            timeSavedMinutes = 5,
            distanceDeltaMeters = 800.0,
            affectedRoad = "Haxby Road",
            alternateRoute = sampleRoute(),
            expiresInSeconds = 12
        )
        val alert = CarTemplateMapper.buildRerouteAlert(offer, onAccept = {}, onDismiss = {})
        assertTrue(alert.id > 0)
        assertEquals("Faster route via A1237", alert.title.toString())
        assertEquals("Save 5 min · Avoids Roadworks", alert.subtitle!!.toString())
        assertEquals(12_000L, alert.durationMillis)
        assertEquals(2, alert.actions.size)
        assertEquals("Reroute", alert.actions[0].title!!.toString())
        assertEquals("Keep", alert.actions[1].title!!.toString())
    }

    @Test
    fun formatPlaceDistanceSubtitle_formatsImperialAndMetric() {
        val place = SearchPlace(
            id = "york_minster",
            name = "York Minster",
            subtitle = "Deangate, York",
            location = yorkMinster
        )
        val imperial = CarTemplateMapper.formatPlaceDistanceSubtitle(yorkOrigin, place, DistanceUnit.IMPERIAL_UK)
        assertTrue(imperial.endsWith("· Deangate, York"))
        assertTrue(imperial.contains("mi"))

        val metric = CarTemplateMapper.formatPlaceDistanceSubtitle(yorkOrigin, place, DistanceUnit.METRIC)
        assertTrue(metric.endsWith("· Deangate, York"))
        assertTrue(metric.contains("km"))
    }

    @Test
    fun computeScaleZoomDelta_clampsAndHandlesInvalid() {
        assertEquals(1.0, CarTemplateMapper.computeScaleZoomDelta(2.0f), 1e-4)
        assertEquals(-1.0, CarTemplateMapper.computeScaleZoomDelta(0.5f), 1e-4)
        assertEquals(2.5, CarTemplateMapper.computeScaleZoomDelta(100f), 1e-4)
        assertEquals(-2.5, CarTemplateMapper.computeScaleZoomDelta(0.01f), 1e-4)
        assertEquals(0.0, CarTemplateMapper.computeScaleZoomDelta(0f), 1e-6)
        assertEquals(0.0, CarTemplateMapper.computeScaleZoomDelta(-2f), 1e-6)
        assertEquals(0.0, CarTemplateMapper.computeScaleZoomDelta(Float.NaN), 1e-6)
        assertEquals(0.0, CarTemplateMapper.computeScaleZoomDelta(Float.POSITIVE_INFINITY), 1e-6)
    }

    @Test
    fun computeFlingScrollOffset_clampsAndHandlesInvalid() {
        val (dx, dy) = CarTemplateMapper.computeFlingScrollOffset(1000f, -500f)
        assertEquals(180f, dx, 0.01f)
        assertEquals(-90f, dy, 0.01f)

        val (clampedX, clampedY) = CarTemplateMapper.computeFlingScrollOffset(10_000f, -10_000f)
        assertEquals(750f, clampedX, 0.01f)
        assertEquals(-750f, clampedY, 0.01f)

        val (badX, badY) = CarTemplateMapper.computeFlingScrollOffset(Float.NaN, Float.NEGATIVE_INFINITY)
        assertEquals(0f, badX, 0.01f)
        assertEquals(0f, badY, 0.01f)
    }
}
