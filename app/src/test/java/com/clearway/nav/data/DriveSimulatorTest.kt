package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSimulatorTest {

    @Test
    fun simulateRoute_advancesSteps_emitsRerouteOffer_andArrives() = runTest {
        val primaryGeo = listOf(
            GeoPoint(53.9866, -1.0745),
            GeoPoint(53.9800, -1.0750),
            GeoPoint(53.9769, -1.0756),
            GeoPoint(53.9700, -1.0750)
        )
        val altGeo = listOf(
            GeoPoint(53.9866, -1.0745),
            GeoPoint(53.9800, -1.0550),
            GeoPoint(53.9700, -1.0550)
        )
        val primary = NavRoute(
            id = "primary",
            label = "Haxby Road",
            tag = "Roadworks",
            geometry = primaryGeo,
            steps = listOf(
                RouteStep(0, "Depart", "Haxby Road", null, ManeuverType.DEPART, null, 900.0, 90.0, primaryGeo[0], primaryGeo.subList(0, 2)),
                RouteStep(1, "Arrive", "York", null, ManeuverType.ARRIVE, null, 950.0, 95.0, primaryGeo[2], primaryGeo.subList(2, 4))
            ),
            distanceMeters = 1850.0,
            durationSeconds = 185.0
        )
        val alternate = NavRoute(
            id = "outer_alt",
            label = "A1237 Outer Ring",
            tag = "Avoids Roadworks",
            geometry = altGeo,
            steps = listOf(
                RouteStep(0, "Depart", "A1237 Outer Ring", null, ManeuverType.DEPART, null, 2000.0, 180.0, altGeo[0], altGeo)
            ),
            distanceMeters = 2000.0,
            durationSeconds = 180.0
        )
        val roadwork = RoadSituation(
            id = "rw_sim",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Roadworks",
            roadName = "Haxby Road",
            description = "Signals",
            location = GeoPoint(53.9769, -1.0756),
            delayMinutes = 5,
            radiusMeters = 260.0,
            source = DataSourceBadge.LIVE_OSM
        )

        val simulator = DriveSimulator()
        val ticks = simulator.simulateRoute(
            route = primary,
            initialSpeedMultiplier = 4.0f,
            alternateRoute = alternate,
            situations = listOf(roadwork),
            tickIntervalMs = 2000L
        ).toList()

        assertTrue(ticks.size >= 4)
        assertTrue(ticks.last().arrived)
        assertEquals(0.0, ticks.last().remainingDistanceMeters, 0.01)
        assertTrue(ticks.any { it.currentStepIndex == 1 })
        val offerTick = ticks.firstOrNull { it.rerouteOffer != null }
        assertNotNull("Expected a mid-route reroute offer", offerTick)
        assertEquals("outer_alt", offerTick?.rerouteOffer?.alternateRoute?.id)
    }

    @Test
    fun simulateFreeDrive_emitsMultipleSpeedLimitsAndWrapsLoop() = runTest {
        val simulator = DriveSimulator()
        val ticks = simulator.simulateFreeDrive(
            start = GeoPoint(53.9866, -1.0745),
            initialSpeedMultiplier = 4.0f,
            tickIntervalMs = 3000L
        ).take(80).toList()

        assertEquals(80, ticks.size)
        val seenLimits = ticks.map { it.telemetry.speedLimitMph }.toSet()
        // Should hit multiple distinct UK speed limits across York loop (20/30/40/50/70)
        assertTrue("Expected >= 4 distinct speed limits, saw $seenLimits", seenLimits.size >= 4)
        assertTrue(seenLimits.contains(20))
        assertTrue(seenLimits.contains(30))
        assertTrue(seenLimits.contains(70))

        // Verify pause/resume state toggles cleanly
        assertFalse(simulator.isPaused())
        simulator.setPaused(true)
        assertTrue(simulator.isPaused())
        simulator.setPaused(false)
        assertFalse(simulator.isPaused())
    }

    @Test
    fun computeUndulatedSpeedMph_crossesBelowAndAboveLimit() {
        val simulator = DriveSimulator()
        val samples = (0..60).map { sec ->
            simulator.computeUndulatedSpeedMph(limitMph = 30, elapsedSeconds = sec * 0.5)
        }
        val minDisplay = samples.minOf { DistanceFormatter.formatSpeed((it * 0.44704).toFloat(), DistanceUnit.IMPERIAL_UK) }
        val maxDisplay = samples.maxOf { DistanceFormatter.formatSpeed((it * 0.44704).toFloat(), DistanceUnit.IMPERIAL_UK) }
        assertTrue("Expected min below 30 mph, got $minDisplay", minDisplay < 30)
        assertTrue("Expected max at least +6 mph over 30 mph, got $maxDisplay", maxDisplay >= 36)
    }
}
