package com.clearway.nav.data

import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.NavRoute
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteCorridorCacheManagerTest {

    @Test
    fun adaptiveBufferKm_scalesWithRouteLength() {
        assertEquals(1.5, RouteCorridorPlanner.adaptiveBufferKm(3_000.0), 0.001)
        assertEquals(2.5, RouteCorridorPlanner.adaptiveBufferKm(15_000.0), 0.001)
        assertEquals(4.0, RouteCorridorPlanner.adaptiveBufferKm(60_000.0), 0.001)
        assertEquals(5.0, RouteCorridorPlanner.adaptiveBufferKm(150_000.0), 0.001)
    }

    @Test
    fun buildCorridorBoxes_hugsRouteAndRespectsMaxBoxes() {
        // ~120 km northbound route split into 60 points
        val points = (0..60).map { i -> GeoPoint(53.0 + i * 0.018, -1.0) }
        val boxes = RouteCorridorPlanner.buildCorridorBoxes(points, bufferKm = 4.0, maxSegmentKm = 20.0, maxBoxes = 12)
        assertTrue(boxes.size in 2..12)
        assertTrue(boxes.first().south < 53.0)
        assertTrue(boxes.last().north > points.last().lat)
        // Tight east-west width (~8 km total -> ~0.12 deg at 53.5 lat), NOT a huge nationwide square
        val lonSpan = boxes.first().east - boxes.first().west
        assertTrue("Expected tight corridor lon span < 0.25, got $lonSpan", lonSpan < 0.25)
    }

    @Test
    fun parseOverpassServicesJson_parsesServicesFuelAndToilets() {
        val json = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 201,
                  "center": { "lat": 53.8500, "lon": -1.1000 },
                  "tags": { "highway": "services", "name": "Wetherby Services", "operator": "Moto" }
                },
                {
                  "type": "node",
                  "id": 202,
                  "lat": 53.9200,
                  "lon": -1.0700,
                  "tags": { "amenity": "fuel", "brand": "Shell" }
                },
                {
                  "type": "node",
                  "id": 203,
                  "lat": 53.9500, "lon": -1.0800,
                  "tags": { "amenity": "toilets" }
                }
              ]
            }
        """.trimIndent()

        val repo = RoadSituationsRepository()
        val places = repo.parseOverpassServicesJson(json)
        assertEquals(3, places.size)
        assertEquals("Wetherby Services", places[0].name)
        assertEquals("services", places[0].category)
        assertTrue(places[1].name.contains("Shell"))
        assertEquals("fuel", places[1].category)
        assertEquals("Public Toilets", places[2].name)
        assertEquals("toilets", places[2].category)
    }

    @Test
    fun cacheCorridor_downloadsGraph_prewarmsServices_cachesSituations_andReportsProgress() = runTest {
        val cache = InMemoryOfflineCacheStore()

        val roadGraphJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 100,
                  "nodes": [1, 2],
                  "geometry": [
                    { "lat": 53.9800, "lon": -1.0750 },
                    { "lat": 53.9900, "lon": -1.0750 }
                  ],
                  "tags": { "highway": "primary", "name": "Corridor Rd" }
                }
              ]
            }
        """.trimIndent()
        val servicesJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 301,
                  "lat": 53.9850,
                  "lon": -1.0750,
                  "tags": { "amenity": "fuel", "name": "BP Corridor" }
                }
              ]
            }
        """.trimIndent()
        val situationsJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 401,
                  "center": { "lat": 53.9840, "lon": -1.0750 },
                  "tags": { "highway": "construction", "name": "Corridor Rd" }
                }
              ]
            }
        """.trimIndent()

        val postHandler: suspend (String, Map<String, String>) -> Result<String> = { _, form ->
            val q = form["data"].orEmpty()
            when {
                q.contains("out tags geom") -> Result.success(roadGraphJson)
                q.contains("amenity") -> Result.success(servicesJson)
                else -> Result.success(situationsJson)
            }
        }

        val graphStore = LocalRoadGraphStore(fetchPostForm = postHandler, offlineCache = cache, isOffline = { false })
        val situationsRepo = RoadSituationsRepository(fetchPostForm = postHandler, offlineCache = cache, isOffline = { false })
        val geocodingRepo = GeocodingRepository(offlineCache = cache, isOffline = { true })
        val manager = RouteCorridorCacheManager(graphStore, situationsRepo, geocodingRepo, cache)

        val route = NavRoute(
            id = "r_corr",
            label = "Via Corridor Rd",
            tag = "Fastest",
            geometry = listOf(GeoPoint(53.9800, -1.0750), GeoPoint(53.9900, -1.0750)),
            steps = emptyList(),
            distanceMeters = 12_000.0,
            durationSeconds = 900.0
        )

        val progressValues = ArrayList<Float>()
        var requestedBoxes: List<CorridorBounds> = emptyList()

        val summary = manager.cacheCorridor(
            route = route,
            destinationName = "North Hub",
            onProgress = { progressValues.add(it) },
            onTileDownloadRequested = { _, boxes -> requestedBoxes = boxes }
        )

        assertEquals(2.5, summary.bufferKm, 0.001)
        assertTrue(requestedBoxes.isNotEmpty())
        assertTrue(summary.roadEdgeCount > 0)
        assertEquals(1, summary.servicesCachedCount)
        assertEquals(1, geocodingRepo.cachedPlaceCount())
        assertEquals(1, summary.situationsCachedCount)
        assertEquals(1.0f, progressValues.last(), 0.001f)
    }
}
