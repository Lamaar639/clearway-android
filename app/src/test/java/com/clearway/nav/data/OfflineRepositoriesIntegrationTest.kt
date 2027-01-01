package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OfflineRepositoriesIntegrationTest {

    @Test
    fun geocoding_onlineCachesSearchPlaceIndexAndReverse_thenServesOffline() = runTest {
        val cache = InMemoryOfflineCacheStore()
        var offline = false
        var calls = 0

        val searchJson = """
            [
              {
                "place_id": 777,
                "lat": "53.9522",
                "lon": "-1.0801",
                "name": "Clifford's Tower",
                "display_name": "Clifford's Tower, Tower Street, York, YO1 9SA, United Kingdom",
                "type": "attraction",
                "address": { "road": "Tower Street", "city": "York", "postcode": "YO1 9SA" }
              }
            ]
        """.trimIndent()
        val reverseJson = """
            {
              "address": { "road": "Tower Street", "city": "York" }
            }
        """.trimIndent()

        val repo = GeocodingRepository(
            fetchUrl = { url ->
                calls++
                if (offline) Result.failure(IOException("offline"))
                else if (url.contains("/reverse")) Result.success(reverseJson)
                else Result.success(searchJson)
            },
            offlineCache = cache,
            isOffline = { offline }
        )

        // Online fetch warms search cache, reverse cache, and persistent place index
        val onlineRes = repo.search("Clifford's Tower")
        assertEquals("Clifford's Tower", onlineRes.first().name)
        assertEquals("Tower Street", repo.reverseGeocode(GeoPoint(53.9522, -1.0801)))
        assertEquals(1, repo.cachedPlaceCount())
        val onlineCalls = calls

        // Switch offline: zero outbound HTTP calls!
        offline = true
        val exactOffline = repo.search("Clifford's Tower")
        assertEquals("Clifford's Tower", exactOffline.first().name)
        // Fuzzy match via Offline Place Index for a query never searched online
        val fuzzyOffline = repo.search("Tower")
        assertTrue(fuzzyOffline.any { it.name == "Clifford's Tower" })
        // Reverse geocode served from grid cache
        assertEquals("Tower Street", repo.reverseGeocode(GeoPoint(53.9523, -1.0802)))
        assertEquals(onlineCalls, calls)
    }

    @Test
    fun routing_cachesOsrmAndReanalyzesTrafficOffline_withColdFallback() = runTest {
        val cache = InMemoryOfflineCacheStore()
        var offline = false
        var calls = 0
        val origin = GeoPoint(53.9866, -1.0745)
        val dest = GeoPoint(53.9574, -1.0695)

        val osrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 3500.0,
                  "duration": 420.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [[-1.0745, 53.9866], [-1.0756, 53.9769], [-1.0695, 53.9574]]
                  },
                  "legs": [
                    {
                      "summary": "Haxby Road",
                      "steps": [
                        {
                          "distance": 3500.0,
                          "duration": 420.0,
                          "name": "Haxby Road",
                          "maneuver": { "type": "depart", "location": [-1.0745, 53.9866] },
                          "geometry": { "type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0695, 53.9574]] }
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val repo = RoutingRepository(
            fetchUrl = {
                calls++
                if (offline) Result.failure(IOException("offline"))
                else Result.success(osrmJson)
            },
            offlineCache = cache,
            isOffline = { offline }
        )

        val onlineRoutes = repo.getRoutes(origin, dest, "Foss Islands", emptyList())
        assertEquals("osrm_route_0", onlineRoutes.first().id)
        assertTrue(onlineRoutes.first().intersectingSituations.isEmpty())
        assertTrue(repo.cachedRouteCount() >= 1)
        assertEquals(1, calls)

        // Go offline and report a new roadwork right on the cached route geometry
        offline = true
        val newUserReport = RoadSituation(
            id = "user_rw_1",
            type = SituationType.ROADWORKS,
            severity = Severity.CRITICAL,
            title = "Emergency Roadworks",
            roadName = "Haxby Road",
            description = "Freshly reported offline",
            location = GeoPoint(53.9769, -1.0756),
            delayMinutes = 6,
            radiusMeters = 250.0,
            source = DataSourceBadge.USER_REPORTED
        )

        val offlineRoutes = repo.getRoutes(origin, dest, "Foss Islands", listOf(newUserReport))
        assertEquals(1, calls) // zero network calls while offline
        assertEquals("osrm_route_0", offlineRoutes.first().id)
        assertTrue(offlineRoutes.first().intersectingSituations.any { it.id == "user_rw_1" })
        assertEquals(360.0, offlineRoutes.first().delaySeconds, 0.01)

        // Uncached OD pair falls back cleanly to synthetic York routes offline
        val coldRoutes = repo.getRoutes(GeoPoint(53.99, -1.11), GeoPoint(53.92, -1.04), "Outlet", emptyList())
        assertFalse(coldRoutes.isEmpty())
        assertTrue(coldRoutes.first().id.startsWith("fallback_"))
    }

    @Test
    fun roadSituations_cachesSituationsSpeedZonesAndPersistsUserReportsOffline() = runTest {
        val cache = InMemoryOfflineCacheStore()
        var offline = false
        var postCalls = 0

        val overpassSituationsJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 4444,
                  "center": { "lat": 53.9769, "lon": -1.0756 },
                  "tags": { "highway": "construction", "name": "Haxby Road" }
                }
              ]
            }
        """.trimIndent()
        val overpassSpeedJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 5555,
                  "tags": { "highway": "primary", "name": "Haxby Road", "maxspeed": "30 mph" }
                }
              ]
            }
        """.trimIndent()

        val repo = RoadSituationsRepository(
            fetchGet = { Result.failure(IOException("unused")) },
            fetchPostForm = { _, form ->
                postCalls++
                if (offline) Result.failure(IOException("offline"))
                else if (form["data"].orEmpty().contains("around:35")) Result.success(overpassSpeedJson)
                else Result.success(overpassSituationsJson)
            },
            offlineCache = cache,
            isOffline = { offline }
        )

        val userReport = RoadSituation(
            id = "rep_99",
            type = SituationType.HAZARD,
            severity = Severity.HIGH,
            title = "Debris in lane",
            roadName = "A64",
            description = "Fallen branch",
            location = GeoPoint(53.9242, -1.0706),
            delayMinutes = 2,
            source = DataSourceBadge.USER_REPORTED,
            timestampMs = 5000L
        )
        repo.saveUserReport(userReport)

        val (onlineSituations, _) = repo.fetchSituationsAndHotspots(GeoPoint(53.9866, -1.0745))
        assertTrue(onlineSituations.any { it.id == "osm_way_4444" })
        assertTrue(onlineSituations.any { it.id == "rep_99" })

        val speedCtx = repo.fetchRoadSpeedContext(GeoPoint(53.9866, -1.0745))
        assertEquals(RoadSpeedContext("Haxby Road", 30), speedCtx)
        assertEquals(1, repo.cachedSpeedZoneCount())
        val callsWhileOnline = postCalls

        // Recreate repository on same cache while offline: user reports + situations + speed zone survive!
        offline = true
        val offlineRepo = RoadSituationsRepository(
            fetchGet = { Result.failure(IOException("offline")) },
            fetchPostForm = { _, _ ->
                postCalls++
                Result.failure(IOException("offline"))
            },
            offlineCache = cache,
            isOffline = { true }
        )

        val (offlineSituations, _) = offlineRepo.fetchSituationsAndHotspots(GeoPoint(53.9866, -1.0745))
        assertTrue(offlineSituations.any { it.id == "osm_way_4444" })
        assertTrue(offlineSituations.any { it.id == "rep_99" })
        val offlineSpeed = offlineRepo.fetchRoadSpeedContext(GeoPoint(53.9867, -1.0746))
        assertNotNull(offlineSpeed)
        assertEquals(30, offlineSpeed?.speedLimitMph)
        assertEquals(callsWhileOnline, postCalls)
    }
}
