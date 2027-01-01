package com.clearway.nav.data

import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.NavRoute
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingAwareRoadSnapperTest {

    private fun edge(
        id: String,
        wayId: Long,
        from: Long,
        to: Long,
        name: String,
        points: List<GeoPoint>,
        oneWay: Boolean = false,
        bearing: Float = 0f,
        maxSpeedMph: Int = 30
    ) = RoadEdge(
        id = id,
        wayId = wayId,
        fromNodeId = from,
        toNodeId = to,
        roadName = name,
        highwayClass = "primary",
        maxSpeedMph = maxSpeedMph,
        oneWay = oneWay,
        isRoundabout = false,
        lengthMeters = 500.0,
        bearingDegrees = bearing,
        geometry = points
    )

    @Test
    fun dualCarriageway_rejectsWrongWayOneWayEvenWhenSlightlyCloser() = runTest {
        val northBound = edge(
            id = "nb_1",
            wayId = 100L,
            from = 1L,
            to = 2L,
            name = "A64 Northbound",
            points = listOf(GeoPoint(53.9500, -1.0700), GeoPoint(53.9550, -1.0700)),
            oneWay = true,
            bearing = 0f,
            maxSpeedMph = 70
        )
        val southBound = edge(
            id = "sb_1",
            wayId = 200L,
            from = 3L,
            to = 4L,
            name = "A64 Southbound",
            points = listOf(GeoPoint(53.9550, -1.07025), GeoPoint(53.9500, -1.07025)),
            oneWay = true,
            bearing = 180f,
            maxSpeedMph = 70
        )
        val graph = LocalRoadGraph(emptyMap(), listOf(northBound, southBound))
        val snapper = RoadSnapper()

        // Slightly closer to northbound (-1.07005), but traveling south at 25 m/s (bearing 180)
        val snapped = snapper.snapHeadingAware(
            rawPoint = GeoPoint(53.9525, -1.07008),
            bearingDegrees = 180f,
            speedMps = 25f,
            accuracyMeters = 10f,
            localGraph = graph
        )

        assertNotNull(snapped)
        assertEquals("A64 Southbound", snapped?.roadName)
        assertEquals(70, snapped?.speedLimitMph)
        assertTrue(snapped!!.fromLocalGraph)
    }

    @Test
    fun parallelRoad_twoFixHysteresis_preventsSingleGlitchJumpThenCommits() = runTest {
        val roadA = edge(
            id = "a_f",
            wayId = 10L,
            from = 1L,
            to = 2L,
            name = "Main Road",
            points = listOf(GeoPoint(53.9800, -1.0750), GeoPoint(53.9850, -1.0750)),
            bearing = 0f
        )
        val roadB = edge(
            id = "b_f",
            wayId = 20L,
            from = 3L,
            to = 4L,
            name = "Service Road",
            points = listOf(GeoPoint(53.9800, -1.07455), GeoPoint(53.9850, -1.07455)), // ~30 m east, unconnected
            bearing = 0f
        )
        val graph = LocalRoadGraph(emptyMap(), listOf(roadA, roadB))
        val snapper = RoadSnapper()

        // Initial lock onto Main Road
        val first = snapper.snapHeadingAware(GeoPoint(53.9810, -1.0750), 0f, 12f, 10f, graph)
        assertEquals("Main Road", first?.roadName)

        // Single noisy fix closer to Service Road (but still within 42m of Main Road): stays sticky!
        val glitch = snapper.snapHeadingAware(GeoPoint(53.9820, -1.0746), 0f, 12f, 10f, graph)
        assertEquals("Main Road", glitch?.roadName)

        // Second consecutive fix confirms the move onto Service Road
        val confirmed = snapper.snapHeadingAware(GeoPoint(53.9825, -1.07456), 0f, 12f, 10f, graph)
        assertEquals("Service Road", confirmed?.roadName)
    }

    @Test
    fun junctionConnectedTurn_switchesImmediatelyWithoutHysteresisDelay() = runTest {
        val northLeg = edge(
            id = "w1_f",
            wayId = 1L,
            from = 10L,
            to = 20L,
            name = "Haxby Road",
            points = listOf(GeoPoint(53.9800, -1.0750), GeoPoint(53.9830, -1.0750)),
            bearing = 0f
        )
        val eastLeg = edge(
            id = "w2_f",
            wayId = 2L,
            from = 20L, // directly connected to northLeg.toNodeId
            to = 30L,
            name = "Link Road",
            points = listOf(GeoPoint(53.9830, -1.0750), GeoPoint(53.9830, -1.0710)),
            bearing = 90f
        )
        val graph = LocalRoadGraph(emptyMap(), listOf(northLeg, eastLeg))
        val snapper = RoadSnapper()

        val initial = snapper.snapHeadingAware(GeoPoint(53.9826, -1.0750), 0f, 10f, 8f, graph)
        assertEquals("Haxby Road", initial?.roadName)

        // Turn right at connected junction -> switches immediately on fix #1!
        val turned = snapper.snapHeadingAware(GeoPoint(53.9830, -1.0744), 90f, 10f, 8f, graph)
        assertEquals("Link Road", turned?.roadName)
    }

    @Test
    fun overpass_unconnectedCrossingRoad_doesNotJumpOnSingleFix() = runTest {
        val lowerRoad = edge(
            id = "low_f",
            wayId = 50L,
            from = 1L,
            to = 2L,
            name = "Underpass Road",
            points = listOf(GeoPoint(53.9800, -1.0750), GeoPoint(53.9860, -1.0750)),
            bearing = 0f
        )
        val bridgeRoad = edge(
            id = "br_f",
            wayId = 60L,
            from = 3L,
            to = 4L,
            name = "Overpass Bridge",
            points = listOf(GeoPoint(53.9830, -1.0770), GeoPoint(53.9830, -1.0730)),
            bearing = 90f
        )
        val graph = LocalRoadGraph(emptyMap(), listOf(lowerRoad, bridgeRoad))
        val snapper = RoadSnapper()

        assertEquals("Underpass Road", snapper.snapHeadingAware(GeoPoint(53.9826, -1.0750), 0f, 15f, 8f, graph)?.roadName)
        // Passing directly underneath bridge at 0° heading stays firmly on Underpass Road
        val underBridge = snapper.snapHeadingAware(GeoPoint(53.9830, -1.0749), 0f, 15f, 8f, graph)
        assertEquals("Underpass Road", underBridge?.roadName)
    }

    @Test
    fun snapToRouteProgress_tracksCorrectLegOnOverlappingLoopByHeadingAndProgress() {
        val snapper = RoadSnapper()
        // Outbound north leg along -1.0750, U-turn at top, return south leg overlapping ~5m beside it
        val route = NavRoute(
            id = "loop",
            label = "Out & Back",
            tag = "Test",
            geometry = listOf(
                GeoPoint(53.9800, -1.0750),
                GeoPoint(53.9850, -1.0750),
                GeoPoint(53.9850, -1.0749),
                GeoPoint(53.9800, -1.0749)
            ),
            steps = emptyList(),
            distanceMeters = 1120.0,
            durationSeconds = 100.0
        )

        val outbound = snapper.snapToRouteProgress(
            rawPoint = GeoPoint(53.9825, -1.07495),
            bearingDegrees = 0f,
            speedMps = 12f,
            route = route,
            lastProgressMeters = 200.0
        )
        assertTrue(outbound.isOnRoute)
        assertEquals(0f, outbound.bearingDegrees, 2.0f)
        assertTrue("Expected outbound progress < 500m, got ${outbound.distanceAlongRouteMeters}", outbound.distanceAlongRouteMeters < 500.0)

        val returning = snapper.snapToRouteProgress(
            rawPoint = GeoPoint(53.9825, -1.07495),
            bearingDegrees = 180f,
            speedMps = 12f,
            route = route,
            lastProgressMeters = 750.0
        )
        assertTrue(returning.isOnRoute)
        assertEquals(180f, returning.bearingDegrees, 2.0f)
        assertTrue("Expected return progress > 600m, got ${returning.distanceAlongRouteMeters}", returning.distanceAlongRouteMeters > 600.0)
    }
}
