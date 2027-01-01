package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceRouterTest {

    @Test
    fun parseOverpassRoadGraphJson_splitsAtSharedIntersectionAndObeysOneWay() {
        val json = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 10,
                  "nodes": [1, 2, 3],
                  "geometry": [
                    { "lat": 53.9800, "lon": -1.0750 },
                    { "lat": 53.9820, "lon": -1.0750 },
                    { "lat": 53.9840, "lon": -1.0750 }
                  ],
                  "tags": {
                    "highway": "primary",
                    "name": "Main St",
                    "oneway": "yes",
                    "maxspeed": "30 mph"
                  }
                },
                {
                  "type": "way",
                  "id": 20,
                  "nodes": [2, 4],
                  "geometry": [
                    { "lat": 53.9820, "lon": -1.0750 },
                    { "lat": 53.9820, "lon": -1.0720 }
                  ],
                  "tags": {
                    "highway": "secondary",
                    "name": "East Rd"
                  }
                }
              ]
            }
        """.trimIndent()

        val store = LocalRoadGraphStore()
        val graph = store.parseOverpassRoadGraphJson(json)

        // Way 10 splits at shared intersection node 2 into 2 forward-only edges (1->2, 2->3)
        // Way 20 is two-way: 2 edges (2->4, 4->2)
        assertEquals(4, graph.edges.size)
        val mainEdges = graph.edges.filter { it.wayId == 10L }
        assertEquals(2, mainEdges.size)
        assertTrue(mainEdges.all { it.oneWay })
        assertEquals(listOf(1L, 2L), mainEdges.map { it.fromNodeId })
        assertEquals(listOf(2L, 3L), mainEdges.map { it.toNodeId })
        assertEquals(2, graph.outgoingEdges(2L).size) // continue north (2->3) or turn east (2->4)
        assertTrue(graph.areConnected(mainEdges.first(), graph.edges.first { it.wayId == 20L && it.fromNodeId == 2L }))
    }

    @Test
    fun route_detoursAroundClosureAndRespectsOneWay() {
        // Direct path: 1 -> 2 -> 3 (West Direct, closed at midpoint!)
        // Bypass path: 1 -> 4 -> 5 -> 3 (East Bypass, open)
        val n1 = RoadNode(1, 53.9800, -1.0750)
        val n2 = RoadNode(2, 53.9825, -1.0750)
        val n3 = RoadNode(3, 53.9850, -1.0750)
        val n4 = RoadNode(4, 53.9800, -1.0710)
        val n5 = RoadNode(5, 53.9850, -1.0710)

        fun e(id: String, wayId: Long, a: RoadNode, b: RoadNode, name: String, oneWay: Boolean = false, rbt: Boolean = false) = RoadEdge(
            id = id,
            wayId = wayId,
            fromNodeId = a.id,
            toNodeId = b.id,
            roadName = name,
            highwayClass = "primary",
            maxSpeedMph = 30,
            oneWay = oneWay,
            isRoundabout = rbt,
            lengthMeters = 300.0,
            bearingDegrees = 0f,
            geometry = listOf(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
        )

        val graph = LocalRoadGraph(
            nodes = listOf(n1, n2, n3, n4, n5).associateBy { it.id },
            edges = listOf(
                e("d1", 1, n1, n2, "Direct Rd", oneWay = true),
                e("d2", 1, n2, n3, "Direct Rd", oneWay = true),
                e("b1", 2, n1, n4, "Link South"),
                e("b2", 3, n4, n5, "East Bypass"),
                e("b3", 4, n5, n3, "Link North")
            )
        )

        val closure = RoadSituation(
            id = "cl_1",
            type = SituationType.CLOSURE,
            severity = Severity.CRITICAL,
            title = "Road Closed",
            roadName = "Direct Rd",
            description = "Closed",
            location = GeoPoint(53.9825, -1.0750),
            delayMinutes = 15,
            radiusMeters = 200.0,
            source = DataSourceBadge.LIVE_OSM
        )

        val routes = OnDeviceRouter.route(
            graph = graph,
            origin = GeoPoint(53.9800, -1.0750),
            destination = GeoPoint(53.9850, -1.0750),
            destinationName = "North End",
            situations = listOf(closure),
            maxAlternatives = 2
        )

        assertTrue(routes.isNotEmpty())
        val best = routes.first()
        assertFalse("Best route must avoid closed Direct Rd", best.intersectingSituations.any { it.id == "cl_1" })
        assertTrue(best.steps.any { it.roadName == "East Bypass" })
        assertEquals(ManeuverType.DEPART, best.steps.first().maneuver)
        assertEquals(ManeuverType.ARRIVE, best.steps.last().maneuver)
    }

    @Test
    fun route_generatesAvoidsRoadworksAlternativeAndTurnManeuvers() {
        val n1 = RoadNode(1, 53.9800, -1.0750)
        val n2 = RoadNode(2, 53.9850, -1.0750)
        val n3 = RoadNode(3, 53.9800, -1.0710)
        val n4 = RoadNode(4, 53.9850, -1.0710)

        fun e(id: String, wayId: Long, a: RoadNode, b: RoadNode, name: String, bearing: Float, rbt: Boolean = false) = RoadEdge(
            id = id,
            wayId = wayId,
            fromNodeId = a.id,
            toNodeId = b.id,
            roadName = name,
            highwayClass = "primary",
            maxSpeedMph = 30,
            oneWay = false,
            isRoundabout = rbt,
            lengthMeters = 450.0,
            bearingDegrees = bearing,
            geometry = listOf(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
        )

        val graph = LocalRoadGraph(
            nodes = listOf(n1, n2, n3, n4).associateBy { it.id },
            edges = listOf(
                e("m1", 1, n1, n2, "Main Ave", 0f),
                e("s1", 2, n1, n3, "South St", 90f),
                e("s2", 3, n3, n4, "Clear Bypass", 0f),
                e("s3", 4, n4, n2, "North St", 270f)
            )
        )

        val roadwork = RoadSituation(
            id = "rw_1",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Temp Lights",
            roadName = "Main Ave",
            description = "Slow",
            location = GeoPoint(53.9825, -1.0750),
            delayMinutes = 3,
            radiusMeters = 180.0,
            source = DataSourceBadge.LIVE_OSM
        )

        val routes = OnDeviceRouter.route(
            graph = graph,
            origin = GeoPoint(53.9800, -1.0750),
            destination = GeoPoint(53.9850, -1.0750),
            destinationName = "Target",
            situations = listOf(roadwork),
            maxAlternatives = 2
        )

        assertEquals(2, routes.size)
        // Turn classification unit assertions
        assertEquals(ManeuverType.RIGHT, OnDeviceRouter.classifyTurn(0f, 90f))
        assertEquals(ManeuverType.LEFT, OnDeviceRouter.classifyTurn(90f, 0f))
        assertEquals(ManeuverType.STRAIGHT, OnDeviceRouter.classifyTurn(0f, 8f))
    }
}
