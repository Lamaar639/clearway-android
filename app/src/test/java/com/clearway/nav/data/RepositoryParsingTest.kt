package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoryParsingTest {

    @Test
    fun nominatimSearch_parsesValidArray() {
        val json = """
            [
              {
                "place_id": 12345,
                "lat": "53.957400",
                "lon": "-1.069500",
                "name": "Foss Islands Retail Park",
                "display_name": "Foss Islands Retail Park, Foss Islands Road, York, YO31 7UL, United Kingdom",
                "type": "retail",
                "address": {
                  "road": "Foss Islands Road",
                  "city": "York",
                  "postcode": "YO31 7UL"
                }
              }
            ]
        """.trimIndent()

        val repo = GeocodingRepository()
        val places = repo.parseSearchJson(json)
        assertEquals(1, places.size)
        val first = places.first()
        assertEquals("Foss Islands Retail Park", first.name)
        assertEquals("Foss Islands Road, York, YO31 7UL", first.subtitle)
        assertEquals(53.9574, first.location.lat, 0.0001)
        assertEquals(-1.0695, first.location.lon, 0.0001)
        assertEquals("retail", first.category)
    }

    @Test
    fun nominatimReverse_extractsRoadName() {
        val json = """
            {
              "display_name": "Haxby Road, New Earswick, York, United Kingdom",
              "address": {
                "road": "Haxby Road",
                "suburb": "New Earswick",
                "city": "York"
              }
            }
        """.trimIndent()

        val repo = GeocodingRepository()
        assertEquals("Haxby Road", repo.parseReverseGeocodeJson(json))
    }

    @Test
    fun osrmRouting_parsesMultipleRoutesAndManeuvers() {
        val json = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 3840.5,
                  "duration": 492.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [[-1.0745, 53.9866], [-1.0756, 53.9769], [-1.0695, 53.9574]]
                  },
                  "legs": [
                    {
                      "summary": "Haxby Road",
                      "steps": [
                        {
                          "distance": 1200.0,
                          "duration": 150.0,
                          "name": "Haxby Road",
                          "maneuver": {
                            "type": "depart",
                            "modifier": "south",
                            "location": [-1.0745, 53.9866]
                          },
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-1.0745, 53.9866], [-1.0756, 53.9769]]
                          }
                        },
                        {
                          "distance": 2640.5,
                          "duration": 342.0,
                          "name": "Foss Islands Road",
                          "maneuver": {
                            "type": "roundabout",
                            "exit": 2,
                            "location": [-1.0756, 53.9769]
                          },
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-1.0756, 53.9769], [-1.0695, 53.9574]]
                          }
                        },
                        {
                          "distance": 0.0,
                          "duration": 0.0,
                          "name": "Foss Islands Retail Park",
                          "maneuver": {
                            "type": "arrive",
                            "location": [-1.0695, 53.9574]
                          },
                          "geometry": {
                            "type": "LineString",
                            "coordinates": [[-1.0695, 53.9574]]
                          }
                        }
                      ]
                    }
                  ]
                },
                {
                  "distance": 5100.0,
                  "duration": 540.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [[-1.0745, 53.9866], [-1.0500, 53.9750], [-1.0695, 53.9574]]
                  },
                  "legs": [
                    {
                      "summary": "A1237 Outer Ring",
                      "steps": []
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val repo = RoutingRepository()
        val routes = repo.parseOsrmRoutesJson(json, "Foss Islands Retail Park")
        assertEquals(2, routes.size)
        assertEquals("Via Haxby Road", routes[0].label)
        assertEquals(3, routes[0].steps.size)
        assertEquals(ManeuverType.DEPART, routes[0].steps[0].maneuver)
        assertEquals("Foss Islands Road", routes[0].steps[0].towardsRoad)
        assertEquals(ManeuverType.ROUNDABOUT, routes[0].steps[1].maneuver)
        assertEquals(2, routes[0].steps[1].roundaboutExit)
        assertEquals(ManeuverType.ARRIVE, routes[0].steps[2].maneuver)
        assertEquals("Via A1237 Outer Ring", routes[1].label)
    }

    @Test
    fun overpassJson_parsesRoadworksAndRoadBlock() {
        val json = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 9001,
                  "center": { "lat": 53.9769, "lon": -1.0756 },
                  "tags": {
                    "highway": "construction",
                    "name": "Haxby Road",
                    "note": "Resurfacing works"
                  }
                },
                {
                  "type": "node",
                  "id": 9002,
                  "lat": 53.9632,
                  "lon": -1.0776,
                  "tags": {
                    "barrier": "road_block",
                    "name": "Monk Bar"
                  }
                }
              ]
            }
        """.trimIndent()

        val repo = RoadSituationsRepository()
        val items = repo.parseOverpassJson(json, nowMs = 1000L)
        assertEquals(2, items.size)
        assertEquals(SituationType.ROADWORKS, items[0].type)
        assertEquals(Severity.HIGH, items[0].severity)
        assertEquals("Haxby Road", items[0].roadName)
        assertEquals(DataSourceBadge.LIVE_OSM, items[0].source)
        assertEquals(SituationType.CLOSURE, items[1].type)
        assertEquals(Severity.CRITICAL, items[1].severity)
    }

    @Test
    fun parseMaxSpeedMph_handlesUkTagsKmhAndFallbacks() {
        val repo = RoadSituationsRepository()
        assertEquals(20, repo.parseMaxSpeedMph("20 mph", "residential"))
        assertEquals(30, repo.parseMaxSpeedMph("30 mph", "primary"))
        assertEquals(40, repo.parseMaxSpeedMph("40 mph", "secondary"))
        assertEquals(50, repo.parseMaxSpeedMph("50 mph", "primary"))
        assertEquals(60, repo.parseMaxSpeedMph("60 mph", "trunk"))
        assertEquals(70, repo.parseMaxSpeedMph("70 mph", "motorway"))
        assertEquals(60, repo.parseMaxSpeedMph("national", "trunk"))
        assertEquals(70, repo.parseMaxSpeedMph("national", "motorway"))
        assertEquals(30, repo.parseMaxSpeedMph("GB:urban", "residential"))
        assertEquals(60, repo.parseMaxSpeedMph("GB:rural", "secondary"))
        assertEquals(70, repo.parseMaxSpeedMph("GB:motorway", "motorway"))
        assertEquals(31, repo.parseMaxSpeedMph("50", "primary"))
        assertEquals(50, repo.parseMaxSpeedMph("80", "trunk"))
        assertEquals(70, repo.parseMaxSpeedMph(null, "motorway"))
        assertEquals(60, repo.parseMaxSpeedMph(null, "trunk"))
        assertEquals(30, repo.parseMaxSpeedMph(null, "residential"))
        assertEquals(20, repo.parseMaxSpeedMph(null, "living_street"))
    }

    @Test
    fun overpassRoadContextJson_extractsPreferredRoadNameAndSpeedLimit() {
        val json = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 1001,
                  "tags": {
                    "highway": "service"
                  }
                },
                {
                  "type": "way",
                  "id": 1002,
                  "tags": {
                    "highway": "trunk",
                    "ref": "A64",
                    "maxspeed": "70 mph"
                  }
                }
              ]
            }
        """.trimIndent()

        val repo = RoadSituationsRepository()
        val ctx = repo.parseOverpassRoadContextJson(json)
        assertEquals(RoadSpeedContext(roadName = "A64", speedLimitMph = 70), ctx)
    }

    @Test
    fun roadSnapper_parsesOsrmNearestJson() {
        val json = """
            {
              "code": "Ok",
              "waypoints": [
                {
                  "hint": "abc",
                  "distance": 14.2,
                  "name": "Haxby Road",
                  "location": [-1.07452, 53.98661]
                }
              ]
            }
        """.trimIndent()

        val snapper = RoadSnapper()
        val snapped = snapper.parseOsrmNearestJson(json)
        assertNotNull(snapped)
        assertEquals(53.98661, snapped!!.location.lat, 0.00001)
        assertEquals(-1.07452, snapped.location.lon, 0.00001)
        assertEquals("Haxby Road", snapped.roadName)
        assertEquals(14.2, snapped.snapDistanceMeters, 0.01)
    }

    @Test
    fun roadSnapper_snapToRoutePolyline_snapsWithinThresholdAndReturnsBearing() {
        val snapper = RoadSnapper()
        val route = NavRoute(
            id = "r1",
            label = "Northbound",
            tag = "Fastest",
            geometry = listOf(GeoPoint(53.9800, -1.0750), GeoPoint(53.9900, -1.0750)),
            steps = emptyList(),
            distanceMeters = 1111.0,
            durationSeconds = 90.0
        )

        // ~20 m east of the northbound road
        val near = snapper.snapToRoutePolyline(GeoPoint(53.9850, -1.0747), route, maxDistanceMeters = 55.0)
        assertNotNull(near)
        assertEquals(-1.0750, near!!.first.lon, 0.0001)
        assertEquals(0f, near.second, 1.0f)

        // Far off-route (> 200 m) returns null
        val far = snapper.snapToRoutePolyline(GeoPoint(53.9850, -1.0700), route, maxDistanceMeters = 55.0)
        assertNull(far)
        assertTrue(true)
    }
}
