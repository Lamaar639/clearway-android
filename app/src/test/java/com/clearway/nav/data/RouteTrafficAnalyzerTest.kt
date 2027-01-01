package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrafficAnalyzerTest {

    private fun routeOf(
        id: String,
        label: String,
        points: List<GeoPoint>,
        durationSeconds: Double
    ): NavRoute = NavRoute(
        id = id,
        label = label,
        tag = "Test",
        geometry = points,
        steps = listOf(
            RouteStep(
                index = 0,
                instruction = "Continue",
                roadName = label,
                maneuver = ManeuverType.DEPART,
                distanceMeters = 1000.0,
                durationSeconds = durationSeconds,
                startLocation = points.first(),
                geometry = points
            )
        ),
        distanceMeters = 2000.0,
        durationSeconds = durationSeconds
    )

    @Test
    fun analyzeRoute_detectsIntersectingRoadworksAndCreatesTrafficSegments() {
        val haxbyRoute = routeOf(
            id = "direct",
            label = "Haxby Road",
            points = listOf(
                GeoPoint(53.9820, -1.0755),
                GeoPoint(53.9790, -1.0755),
                GeoPoint(53.9769, -1.0756),
                GeoPoint(53.9748, -1.0755),
                GeoPoint(53.9700, -1.0755)
            ),
            durationSeconds = 420.0
        )

        val roadwork = RoadSituation(
            id = "rw_haxby",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Temporary Lights",
            roadName = "Haxby Road",
            description = "Two-way signals",
            location = GeoPoint(53.9769, -1.0756),
            delayMinutes = 4,
            radiusMeters = 260.0,
            source = DataSourceBadge.LIVE_OSM
        )

        val analyzed = RouteTrafficAnalyzer.analyzeRoute(haxbyRoute, listOf(roadwork))
        assertEquals(1, analyzed.intersectingSituations.size)
        assertEquals("rw_haxby", analyzed.intersectingSituations.first().id)
        assertEquals(240.0, analyzed.delaySeconds, 0.01)
        assertTrue(analyzed.trafficSegments.isNotEmpty())
        assertEquals(Severity.HIGH, analyzed.trafficSegments.first().severity)
    }

    @Test
    fun evaluateRerouteOffer_triggersWhenAlternativeAvoidsHighRoadwork() {
        val direct = routeOf(
            id = "direct",
            label = "Haxby Road",
            points = listOf(
                GeoPoint(53.9820, -1.0755),
                GeoPoint(53.9769, -1.0756),
                GeoPoint(53.9700, -1.0755)
            ),
            durationSeconds = 420.0
        )
        val outerAlt = routeOf(
            id = "outer",
            label = "A1237 Outer Ring",
            points = listOf(
                GeoPoint(53.9820, -1.0550),
                GeoPoint(53.9769, -1.0550),
                GeoPoint(53.9700, -1.0550)
            ),
            durationSeconds = 450.0
        )
        val roadwork = RoadSituation(
            id = "rw_haxby",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Temporary Lights",
            roadName = "Haxby Road",
            description = "Lane closure",
            location = GeoPoint(53.9769, -1.0756),
            delayMinutes = 4,
            radiusMeters = 260.0,
            source = DataSourceBadge.LIVE_OSM
        )

        val offer = RouteTrafficAnalyzer.evaluateRerouteOffer(direct, listOf(outerAlt), listOf(roadwork))
        assertNotNull(offer)
        assertEquals("outer", offer?.alternateRoute?.id)
        assertEquals("Avoids Roadworks", offer?.badgeText)
        assertEquals(SituationType.ROADWORKS, offer?.badgeType)
        assertTrue((offer?.timeSavedMinutes ?: 0) >= 2)
    }

    @Test
    fun evaluateRerouteOffer_returnsNullWhenNoMeaningfulSavings() {
        val current = routeOf(
            id = "c",
            label = "Main",
            points = listOf(GeoPoint(53.98, -1.07), GeoPoint(53.97, -1.07)),
            durationSeconds = 400.0
        )
        val alt = routeOf(
            id = "a",
            label = "Alt",
            points = listOf(GeoPoint(53.98, -1.06), GeoPoint(53.97, -1.06)),
            durationSeconds = 370.0 // only 30s saved
        )
        val offer = RouteTrafficAnalyzer.evaluateRerouteOffer(current, listOf(alt), emptyList())
        assertNull(offer)
    }
}
