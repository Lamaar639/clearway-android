package com.clearway.nav.viewmodel

import com.clearway.nav.data.GeocodingRepository
import com.clearway.nav.data.InMemoryOfflineCacheStore
import com.clearway.nav.data.InMemoryStorage
import com.clearway.nav.data.LocalRoadGraphStore
import com.clearway.nav.data.NetworkClient
import com.clearway.nav.data.OfflineCacheStore
import com.clearway.nav.data.RoadSituationsRepository
import com.clearway.nav.data.RoadSnapper
import com.clearway.nav.data.RouteCorridorCacheManager
import com.clearway.nav.data.InMemoryTripStorage
import com.clearway.nav.data.RoutingRepository
import com.clearway.nav.data.SavedPlacesStore
import com.clearway.nav.data.TripHistoryStore
import com.clearway.nav.data.TripRecorder
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.DriverTrailStyle
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.TripLegSummary
import com.clearway.nav.domain.TripPause
import com.clearway.nav.domain.TripTrackPoint
import com.clearway.nav.domain.VehicleTelemetry
import com.clearway.nav.map.OfflineDownloadProgress
import com.clearway.nav.map.OfflineMapController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NavViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        NetworkClient.forceOffline = false
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        NetworkClient.forceOffline = false
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        geocodingFetch: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("offline")) },
        routingFetch: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("offline")) },
        situationsPost: suspend (String, Map<String, String>) -> Result<String> = { _, _ -> Result.failure(IllegalStateException("offline")) },
        snapFetch: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("offline")) },
        graphPost: suspend (String, Map<String, String>) -> Result<String> = { _, _ -> Result.failure(IllegalStateException("offline")) },
        offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
        offlineMapController: OfflineMapController = FakeOfflineMapController(),
        storage: InMemoryStorage = InMemoryStorage(),
        tripHistoryStore: TripHistoryStore = TripHistoryStore(InMemoryTripStorage()),
        tripRecorder: TripRecorder = TripRecorder(),
        nowProvider: () -> Long = { System.currentTimeMillis() }
    ): NavViewModel {
        val geocoding = GeocodingRepository(fetchUrl = geocodingFetch, offlineCache = offlineCache)
        val situations = RoadSituationsRepository(
            fetchPostForm = situationsPost,
            offlineCache = offlineCache
        )
        val graphStore = LocalRoadGraphStore(fetchPostForm = graphPost, offlineCache = offlineCache)
        val corridorManager = RouteCorridorCacheManager(
            localRoadGraphStore = graphStore,
            situationsRepository = situations,
            geocodingRepository = geocoding,
            offlineCache = offlineCache
        )
        return NavViewModel(
            geocodingRepository = geocoding,
            routingRepository = RoutingRepository(
                fetchUrl = routingFetch,
                offlineCache = offlineCache,
                localRoadGraphStore = graphStore
            ),
            situationsRepository = situations,
            savedPlacesStore = SavedPlacesStore(storage),
            roadSnapper = RoadSnapper(fetchUrl = snapFetch, offlineCache = offlineCache),
            locationTracker = null,
            offlineCache = offlineCache,
            offlineMapController = offlineMapController,
            localRoadGraphStore = graphStore,
            routeCorridorCacheManager = corridorManager,
            tripHistoryStore = tripHistoryStore,
            tripRecorder = tripRecorder,
            ioDispatcher = testDispatcher,
            autoRefreshOnInit = false,
            searchDebounceMs = 300L,
            toastDurationMs = 2_600L,
            nowProvider = nowProvider
        )
    }

    @Test
    fun modeTransitions_freeDriveSearchPreviewNavigatingFreeDrive() = runTest(testDispatcher) {
        val routeJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 3100.0,
                  "duration": 420.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0695, 53.9574]]},
                  "legs": [{"summary": "Foss Islands Road", "steps": [
                    {"distance": 3100.0, "duration": 420.0, "name": "Foss Islands Road", "maneuver": {"type": "depart", "location": [-1.0815, 53.9591]}, "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0695, 53.9574]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(routingFetch = { Result.success(routeJson) })
        assertEquals(AppMode.FREE_DRIVE, vm.uiState.value.mode)
        assertEquals(0, vm.uiState.value.vehicle.speedLimitMph)
        assertEquals("", vm.uiState.value.vehicle.currentRoadName)

        // FREE_DRIVE -> SEARCH
        vm.openSearch()
        assertEquals(AppMode.SEARCH, vm.uiState.value.mode)

        // SEARCH -> ROUTE_PREVIEW
        val destination = SearchPlace("dest_1", "Foss Islands", "York YO31 7UL", GeoPoint(53.9574, -1.0695))
        vm.selectDestination(destination)
        runCurrent()
        assertEquals(AppMode.ROUTE_PREVIEW, vm.uiState.value.mode)
        assertEquals(destination.name, vm.uiState.value.selectedDestination?.name)
        assertNotNull(vm.uiState.value.activeRoute)
        assertNull(vm.uiState.value.routeError)

        // ROUTE_PREVIEW -> NAVIGATING
        vm.startNavigation()
        assertEquals(AppMode.NAVIGATING, vm.uiState.value.mode)
        assertEquals(CameraMode.FOLLOW_HEADING, vm.uiState.value.cameraMode)
        assertTrue(vm.uiState.value.remainingDistanceMeters > 0.0)

        // NAVIGATING -> FREE_DRIVE
        vm.endNavigation()
        assertEquals(AppMode.FREE_DRIVE, vm.uiState.value.mode)
        assertNull(vm.uiState.value.selectedDestination)
        assertTrue(vm.uiState.value.routes.isEmpty())
    }

    @Test
    fun uncachedOfflineRoute_showsHelpfulErrorAndRetryRecovers() = runTest(testDispatcher) {
        var failNetwork = true
        val routeJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1800.0,
                  "duration": 240.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0933, 53.9580]]},
                  "legs": [{"summary": "Station Road", "steps": [
                    {"distance": 1800.0, "duration": 240.0, "name": "Station Road", "maneuver": {"type": "depart", "location": [-1.0815, 53.9591]}, "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0933, 53.9580]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            routingFetch = {
                if (failNetwork) Result.failure(IllegalStateException("no internet"))
                else Result.success(routeJson)
            }
        )

        vm.toggleOfflineMode()
        vm.selectDestination(SearchPlace("station", "York Station", "YO24 1AB", GeoPoint(53.9580, -1.0933)))
        runCurrent()

        assertTrue(vm.uiState.value.routes.isEmpty())
        assertEquals("You're offline and this route isn't cached yet.", vm.uiState.value.routeError)

        // Reconnect and retry
        failNetwork = false
        vm.toggleOfflineMode()
        vm.retryRoute()
        runCurrent()

        assertNull(vm.uiState.value.routeError)
        assertNotNull(vm.uiState.value.activeRoute)
    }

    @Test
    fun savedPlaces_saveUseCurrentAndClearHomeAndWork() = runTest(testDispatcher) {
        val storage = InMemoryStorage()
        val vm = createViewModel(
            geocodingFetch = { Result.success("""{"address":{"road":"Deangate"}}""") },
            storage = storage
        )

        assertTrue(vm.uiState.value.savedPlaces.isEmpty())

        vm.openSettingsForSavedPlace("home")
        assertTrue(vm.uiState.value.showSettingsSheet)
        assertEquals("home", vm.settingsEditingPlaceKey.value)

        val home = SearchPlace("h1", "10 High Street", "York YO1 8DT", GeoPoint(53.9600, -1.0800))
        vm.saveHomeOrWork("home", home)
        assertEquals(1, vm.uiState.value.savedPlaces.size)
        assertEquals("Home", vm.uiState.value.savedPlaces.first().label)

        vm.saveCurrentLocationAs("work")
        runCurrent()
        assertEquals(2, vm.uiState.value.savedPlaces.size)
        assertTrue(vm.uiState.value.savedPlaces.any { it.iconKey == "work" && it.address == "Deangate" })

        vm.clearSavedPlace("home")
        assertEquals(1, vm.uiState.value.savedPlaces.size)
        assertEquals("work", vm.uiState.value.savedPlaces.first().iconKey)

        vm.dismissSettings()
        assertNull(vm.settingsEditingPlaceKey.value)
        assertFalse(vm.uiState.value.showSettingsSheet)
    }

    @Test
    fun roadSnapping_snapsFreeDriveViaNearestAndNavViaPolyline() = runTest(testDispatcher) {
        val nearestJson = """
            {
              "code": "Ok",
              "waypoints": [
                {"name": "Coney Street", "location": [-1.0810, 53.9592], "distance": 12.4}
              ]
            }
        """.trimIndent()
        val routeJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1000.0,
                  "duration": 120.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9592], [-1.0810, 53.9682]]},
                  "legs": [{"summary": "Coney Street", "steps": [
                    {"distance": 1000.0, "duration": 120.0, "name": "Coney Street", "maneuver": {"type": "depart", "location": [-1.0810, 53.9592]}, "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9592], [-1.0810, 53.9682]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            routingFetch = { Result.success(routeJson) },
            snapFetch = { Result.success(nearestJson) }
        )

        // FREE_DRIVE snaps via OSRM Nearest
        vm.onRawGpsTelemetry(
            VehicleTelemetry(
                location = GeoPoint(53.9591, -1.0812),
                bearingDegrees = 10f,
                speedMps = 8f
            )
        )
        runCurrent()
        assertEquals("Coney Street", vm.uiState.value.vehicle.currentRoadName)
        assertEquals(53.9592, vm.uiState.value.vehicle.location.lat, 1e-5)
        assertEquals(-1.0810, vm.uiState.value.vehicle.location.lon, 1e-5)

        // NAVIGATING snaps directly onto route polyline (no network needed)
        vm.selectDestination(SearchPlace("n1", "North End", "York", GeoPoint(53.9682, -1.0810)))
        runCurrent()
        vm.startNavigation()

        vm.onRawGpsTelemetry(
            VehicleTelemetry(
                location = GeoPoint(53.9630, -1.0812), // slightly west of straight north-south route
                bearingDegrees = 45f,
                speedMps = 10f
            )
        )
        assertEquals(-1.0810, vm.uiState.value.vehicle.location.lon, 1e-4)
        assertTrue(vm.uiState.value.remainingDistanceMeters > 0.0)
    }

    @Test
    fun toggleTrafficGlow_andDistanceUnit_persistAndAutoDismissToast() = runTest(testDispatcher) {
        val vm = createViewModel()
        assertTrue(vm.uiState.value.prefs.showTrafficGlow)

        vm.toggleTrafficGlow()
        assertFalse(vm.uiState.value.prefs.showTrafficGlow)
        assertEquals("Traffic glow hidden", vm.uiState.value.toastMessage)

        vm.setDistanceUnit(DistanceUnit.METRIC)
        assertEquals(DistanceUnit.METRIC, vm.uiState.value.prefs.distanceUnit)

        advanceTimeBy(2_700L)
        runCurrent()
        assertNull(vm.uiState.value.toastMessage)
    }

    @Test
    fun setSpeedWarningThreshold_updatesAndPersistsPrefs() = runTest(testDispatcher) {
        val storage = InMemoryStorage()
        val store = SavedPlacesStore(storage)
        val vm = createViewModel(storage = storage)

        assertEquals(5, vm.uiState.value.prefs.speedWarningThreshold)

        vm.setSpeedWarningThreshold(3)
        assertEquals(3, vm.uiState.value.prefs.speedWarningThreshold)
        assertEquals(3, store.getPrefs().speedWarningThreshold)
        assertEquals("Speed alert at +3 mph over", vm.uiState.value.toastMessage)

        vm.setSpeedWarningThreshold(0)
        assertEquals(0, vm.uiState.value.prefs.speedWarningThreshold)
        assertEquals(0, store.getPrefs().speedWarningThreshold)
        assertEquals("Speed alert at limit", vm.uiState.value.toastMessage)
    }

    @Test
    fun submitUserReport_addsSavedMarkerAndSurvivesRecreation() = runTest(testDispatcher) {
        val sharedCache = InMemoryOfflineCacheStore()
        val vm1 = createViewModel(offlineCache = sharedCache)

        vm1.submitUserReport(SituationType.ROADWORKS, Severity.HIGH)
        val newest = vm1.uiState.value.situations.first()
        assertEquals(SituationType.ROADWORKS, newest.type)
        assertEquals(Severity.HIGH, newest.severity)
        assertEquals(DataSourceBadge.USER_REPORTED, newest.source)
        assertEquals("Roadwork reported · Saved", vm1.uiState.value.toastMessage)

        val vm2 = createViewModel(offlineCache = sharedCache)
        assertTrue(vm2.uiState.value.situations.any {
            it.id == newest.id && it.source == DataSourceBadge.USER_REPORTED
        })
    }

    @Test
    fun searchDebounce_waits300msBeforeQuerying() = runTest(testDispatcher) {
        var calls = 0
        val fakeJson = """
            [
              {
                "place_id": 42,
                "name": "York Minster",
                "display_name": "York Minster, Deangate, York, YO1 7HH",
                "lat": "53.9623",
                "lon": "-1.0819",
                "type": "attraction",
                "address": {"road": "Deangate", "city": "York", "postcode": "YO1 7HH"}
              }
            ]
        """.trimIndent()

        val vm = createViewModel(
            geocodingFetch = {
                calls++
                Result.success(fakeJson)
            }
        )

        vm.openSearch()
        vm.onSearchQueryChanged("Yo")
        advanceTimeBy(150L)
        vm.onSearchQueryChanged("York Minster")
        advanceTimeBy(200L)
        assertEquals(0, calls)

        advanceTimeBy(120L)
        runCurrent()
        assertEquals(1, calls)
        assertTrue(vm.uiState.value.searchResults.any { it.name == "York Minster" })
        assertFalse(vm.uiState.value.isSearching)
    }

    @Test
    fun rerouteOffer_acceptAndDismissWorkCorrectly() = runTest(testDispatcher) {
        val sampleRouteJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 3000.0,
                  "duration": 600.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0756, 53.9769], [-1.0695, 53.9574]]},
                  "legs": [{"summary": "Haxby Road", "steps": [
                    {"distance": 3000.0, "duration": 600.0, "name": "Haxby Road", "maneuver": {"type": "depart", "location": [-1.0745, 53.9866]}, "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0695, 53.9574]]}}
                  ]}]
                },
                {
                  "distance": 3200.0,
                  "duration": 360.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0450, 53.9720], [-1.0695, 53.9574]]},
                  "legs": [{"summary": "A1237 Outer Ring", "steps": [
                    {"distance": 3200.0, "duration": 360.0, "name": "A1237 Outer Ring", "maneuver": {"type": "depart", "location": [-1.0745, 53.9866]}, "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0695, 53.9574]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(routingFetch = { Result.success(sampleRouteJson) })
        vm.selectDestination(SearchPlace("dest", "Foss Islands", "York", GeoPoint(53.9574, -1.0695)))
        runCurrent()

        val slowerRoute = vm.uiState.value.routes.first { it.label.contains("Haxby") }
        vm.selectRoute(slowerRoute.id)
        vm.startNavigation()

        val offer = vm.uiState.value.activeRerouteOffer
        assertNotNull(offer)

        vm.acceptRerouteOffer()
        assertNull(vm.uiState.value.activeRerouteOffer)
        assertEquals(offer!!.alternateRoute.id, vm.uiState.value.selectedRouteId)

        vm.dismissRerouteOffer()
        assertNull(vm.uiState.value.activeRerouteOffer)
    }

    @Test
    fun offlineCaching_searchRoutePrewarmAndClearWorkEndToEnd() = runTest(testDispatcher) {
        var geoCalls = 0
        var routeCalls = 0
        val cache = InMemoryOfflineCacheStore()
        val fakeMapController = FakeOfflineMapController()
        val storage = InMemoryStorage()

        val fakeGeoJson = """
            [
              {
                "place_id": 99,
                "name": "York Shambles",
                "display_name": "Shambles, York, YO1 7LX",
                "lat": "53.9594",
                "lon": "-1.0801",
                "type": "street",
                "address": {"road": "Shambles", "city": "York", "postcode": "YO1 7LX"}
              }
            ]
        """.trimIndent()
        val fakeRouteJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1200.0,
                  "duration": 180.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0801, 53.9594]]},
                  "legs": [{"summary": "Shambles", "steps": [
                    {"distance": 1200.0, "duration": 180.0, "name": "Shambles", "maneuver": {"type": "depart", "location": [-1.0815, 53.9591]}, "geometry": {"type": "LineString", "coordinates": [[-1.0815, 53.9591], [-1.0801, 53.9594]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()
        val fakeRoadSpeedJson = """
            {
              "elements": [
                {"type": "way", "id": 1, "tags": {"highway": "primary", "name": "Shambles", "maxspeed": "20 mph"}}
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            geocodingFetch = {
                geoCalls++
                Result.success(fakeGeoJson)
            },
            routingFetch = {
                routeCalls++
                Result.success(fakeRouteJson)
            },
            situationsPost = { _, _ -> Result.success(fakeRoadSpeedJson) },
            offlineCache = cache,
            offlineMapController = fakeMapController,
            storage = storage
        )

        // Save Home so cacheCurrentAreaForOffline pre-warms it + route
        val dest = SearchPlace("shambles", "York Shambles", "YO1 7LX", GeoPoint(53.9594, -1.0801))
        vm.saveHomeOrWork("home", dest)

        // Warm search online
        vm.openSearch()
        vm.onSearchQueryChanged("York Shambles")
        advanceTimeBy(350L)
        runCurrent()
        assertEquals(1, geoCalls)

        // Cache area offline
        vm.cacheCurrentAreaForOffline()
        runCurrent()
        assertTrue(fakeMapController.downloadCalled)
        assertTrue(vm.uiState.value.offlineStatus.cachedPlacesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.cachedRoutesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.cachedSpeedZonesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.mapRegionDownloaded)
        val routeCallsAfterCache = routeCalls

        // Switch offline and re-query -> zero additional network calls
        vm.toggleOfflineMode()
        assertTrue(NetworkClient.forceOffline)
        vm.openSearch()
        vm.onSearchQueryChanged("York Shambles")
        advanceTimeBy(350L)
        runCurrent()
        assertEquals(1, geoCalls)
        assertTrue(vm.uiState.value.searchResults.any { it.name == "York Shambles" })

        vm.selectDestination(dest)
        runCurrent()
        assertEquals(routeCallsAfterCache, routeCalls)
        assertNotNull(vm.uiState.value.activeRoute)

        // Connectivity event
        vm.onConnectivityChanged(false)
        assertFalse(vm.uiState.value.offlineStatus.isOnline)

        // Clear all offline data
        vm.clearOfflineCache()
        runCurrent()
        assertTrue(fakeMapController.clearCalled)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedPlacesCount)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedRoutesCount)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedSpeedZonesCount)
        assertFalse(vm.uiState.value.offlineStatus.mapRegionDownloaded)
    }

    @Test
    fun freeDrive_headingAwareLocalGraphSnapping_picksAlignedRoadAndSpeedLimit() = runTest(testDispatcher) {
        val graphJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 1001,
                  "nodes": [1, 2],
                  "geometry": [
                    {"lat": 53.9590, "lon": -1.0810},
                    {"lat": 53.9610, "lon": -1.0810}
                  ],
                  "tags": {"highway": "primary", "name": "Northbound Road", "oneway": "yes", "maxspeed": "40 mph"}
                },
                {
                  "type": "way",
                  "id": 1002,
                  "nodes": [3, 4],
                  "geometry": [
                    {"lat": 53.9610, "lon": -1.0810},
                    {"lat": 53.9590, "lon": -1.0810}
                  ],
                  "tags": {"highway": "primary", "name": "Southbound Road", "oneway": "yes", "maxspeed": "30 mph"}
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(graphPost = { _, _ -> Result.success(graphJson) })
        // Seed local road graph via cacheCurrentAreaForOffline
        vm.cacheCurrentAreaForOffline()
        runCurrent()
        assertTrue(vm.uiState.value.offlineStatus.roadGraphEdgeCount >= 2)

        // Driving northbound (0°) picks Northbound Road & 40 mph limit
        vm.onRawGpsTelemetry(
            VehicleTelemetry(
                location = GeoPoint(53.9600, -1.08102),
                bearingDegrees = 0f,
                speedMps = 12f
            )
        )
        runCurrent()
        assertEquals("Northbound Road", vm.uiState.value.vehicle.currentRoadName)
        assertEquals(40, vm.uiState.value.vehicle.speedLimitMph)
    }

    @Test
    fun offRouteNavigation_reroutesAutomaticallyAfterTwoOffRouteFixes() = runTest(testDispatcher) {
        var routeCalls = 0
        var clockMs = 1_000_000L
        val routeJson1 = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1000.0,
                  "duration": 120.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9590], [-1.0810, 53.9680]]},
                  "legs": [{"summary": "Main Road", "steps": [
                    {"distance": 1000.0, "duration": 120.0, "name": "Main Road", "maneuver": {"type": "depart", "location": [-1.0810, 53.9590]}, "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9590], [-1.0810, 53.9680]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()
        val routeJson2 = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1150.0,
                  "duration": 140.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0770, 53.9620], [-1.0810, 53.9680]]},
                  "legs": [{"summary": "Detour Road", "steps": [
                    {"distance": 1150.0, "duration": 140.0, "name": "Detour Road", "maneuver": {"type": "depart", "location": [-1.0770, 53.9620]}, "geometry": {"type": "LineString", "coordinates": [[-1.0770, 53.9620], [-1.0810, 53.9680]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            routingFetch = {
                routeCalls++
                Result.success(if (routeCalls == 1) routeJson1 else routeJson2)
            },
            nowProvider = { clockMs }
        )
        vm.selectDestination(SearchPlace("n", "North End", "York", GeoPoint(53.9680, -1.0810)))
        runCurrent()
        vm.startNavigation()
        runCurrent()
        val callsAfterStart = routeCalls

        // 1st off-route fix (~260m east of route) -> no reroute yet
        clockMs += 10_000L
        vm.onRawGpsTelemetry(VehicleTelemetry(location = GeoPoint(53.9620, -1.0770), bearingDegrees = 0f, speedMps = 10f))
        runCurrent()
        assertEquals(callsAfterStart, routeCalls)

        // 2nd consecutive off-route fix -> triggers automatic reroute!
        clockMs += 1_000L
        vm.onRawGpsTelemetry(VehicleTelemetry(location = GeoPoint(53.9622, -1.0770), bearingDegrees = 0f, speedMps = 10f))
        runCurrent()
        assertEquals(callsAfterStart + 1, routeCalls)
        assertEquals("Rerouted", vm.uiState.value.toastMessage)
        assertEquals("Via Detour Road", vm.uiState.value.activeRoute?.label)
    }

    @Test
    fun startNavigation_triggersAdaptiveCorridorCaching() = runTest(testDispatcher) {
        val fakeMapController = FakeOfflineMapController()
        val routeJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 8500.0,
                  "duration": 600.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9590], [-1.0400, 53.9800], [-0.9900, 54.0100]]},
                  "legs": [{"summary": "A64", "steps": [
                    {"distance": 8500.0, "duration": 600.0, "name": "A64", "maneuver": {"type": "depart", "location": [-1.0810, 53.9590]}, "geometry": {"type": "LineString", "coordinates": [[-1.0810, 53.9590], [-0.9900, 54.0100]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()
        val graphJson = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 999,
                  "nodes": [10, 11],
                  "geometry": [{"lat": 53.9590, "lon": -1.0810}, {"lat": 53.9800, "lon": -1.0400}],
                  "tags": {"highway": "trunk", "name": "A64", "maxspeed": "70 mph"}
                }
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            routingFetch = { Result.success(routeJson) },
            graphPost = { _, _ -> Result.success(graphJson) },
            offlineMapController = fakeMapController
        )
        vm.selectDestination(SearchPlace("malton", "Malton", "North Yorkshire", GeoPoint(54.0100, -0.9900)))
        runCurrent()
        vm.startNavigation()
        runCurrent()

        assertTrue(fakeMapController.corridorCalled)
        assertTrue(fakeMapController.lastCorridorBoxes.isNotEmpty())
        assertEquals("Route & 2.5 km detour area saved offline", vm.uiState.value.offlineStatus.corridorCachedLabel)
        assertNull(vm.uiState.value.offlineStatus.corridorCacheProgress)
    }

    @Test
    fun setMapTheme_autoPairsIconAndTrail_butPreservesCustomImportedIcon() = runTest(testDispatcher) {
        val vm = createViewModel()
        assertEquals(MapTheme.SERIOUS, vm.uiState.value.prefs.mapTheme)

        vm.setMapTheme(MapTheme.RETRO_8BIT)
        assertEquals(MapTheme.RETRO_8BIT, vm.uiState.value.prefs.mapTheme)
        assertEquals(DriverIconStyle.PIXEL_KART, vm.uiState.value.prefs.driverIconStyle)
        assertEquals(DriverTrailStyle.PIXEL_BLOCKS, vm.uiState.value.prefs.driverTrailStyle)

        // Import custom icon -> switching themes preserves CUSTOM_IMAGE
        vm.onCustomDriverIconImported("/files/custom_driver_icon.png")
        assertEquals(DriverIconStyle.CUSTOM_IMAGE, vm.uiState.value.prefs.driverIconStyle)
        assertEquals("/files/custom_driver_icon.png", vm.uiState.value.prefs.customDriverIconPath)

        vm.setMapTheme(MapTheme.GAMER_NEON)
        assertEquals(MapTheme.GAMER_NEON, vm.uiState.value.prefs.mapTheme)
        assertEquals(DriverIconStyle.CUSTOM_IMAGE, vm.uiState.value.prefs.driverIconStyle)
        assertEquals(DriverTrailStyle.NEON_PULSE, vm.uiState.value.prefs.driverTrailStyle)

        // Clearing custom icon falls back cleanly to active theme's default icon
        vm.clearCustomDriverIcon()
        assertNull(vm.uiState.value.prefs.customDriverIconPath)
        assertEquals(DriverIconStyle.CYBER_SHIP, vm.uiState.value.prefs.driverIconStyle)
    }

    @Test
    fun driverTrailPoints_accumulatesAndResetsOnJumpOrTrailOff() = runTest(testDispatcher) {
        val vm = createViewModel()
        vm.setDriverTrailStyle(DriverTrailStyle.NEON_PULSE)

        // First point seeded
        vm.onRawGpsTelemetry(VehicleTelemetry(location = GeoPoint(53.9590, -1.0810), bearingDegrees = 0f, speedMps = 8f))
        assertEquals(1, vm.uiState.value.driverTrailPoints.size)

        // ~33m north -> appended
        vm.onRawGpsTelemetry(VehicleTelemetry(location = GeoPoint(53.9593, -1.0810), bearingDegrees = 0f, speedMps = 8f))
        assertEquals(2, vm.uiState.value.driverTrailPoints.size)

        // >300m jump -> trail resets to new point only
        vm.onRawGpsTelemetry(VehicleTelemetry(location = GeoPoint(53.9650, -1.0810), bearingDegrees = 0f, speedMps = 8f))
        assertEquals(1, vm.uiState.value.driverTrailPoints.size)

        // Turning trail off clears immediately
        vm.setDriverTrailStyle(DriverTrailStyle.NONE)
        assertTrue(vm.uiState.value.driverTrailPoints.isEmpty())
    }

    @Test
    fun milestones_unlockOnStyleCustomizeAndPreviewClosesGarage() = runTest(testDispatcher) {
        val vm = createViewModel()
        vm.openDriverProfile()
        assertTrue(vm.uiState.value.showDriverProfileSheet)

        vm.setMapTheme(MapTheme.GAMER_NEON)
        assertTrue(vm.uiState.value.drivingStats.unlockedAchievements.containsKey("style_custom"))
        assertNotNull(vm.uiState.value.activeMilestone)

        vm.dismissActiveMilestone()
        assertNull(vm.uiState.value.activeMilestone)

        vm.previewMilestoneEffect()
        assertFalse(vm.uiState.value.showDriverProfileSheet)
        assertNotNull(vm.uiState.value.activeMilestone)

        advanceTimeBy(4_000L)
        runCurrent()
        assertNull(vm.uiState.value.activeMilestone)
    }

    @Test
    fun openAndDismissDriverProfile_updatesState() = runTest(testDispatcher) {
        val vm = createViewModel()
        vm.openSettings()
        assertTrue(vm.uiState.value.showSettingsSheet)

        vm.openDriverProfile()
        assertFalse(vm.uiState.value.showSettingsSheet)
        assertTrue(vm.uiState.value.showDriverProfileSheet)

        vm.dismissDriverProfile()
        assertFalse(vm.uiState.value.showDriverProfileSheet)
        assertTrue(vm.getAchievementProgress().size >= 14)
        assertTrue(vm.getDriverRank().level >= 1)
    }

    @Test
    fun tripRecording_autoStartsAndFinalizesOnIdleOrManualSave() = runTest(testDispatcher) {
        var clockMs = 1_700_000_000_000L
        val tripStore = TripHistoryStore(InMemoryTripStorage())
        val recorder = TripRecorder(
            pauseThresholdSeconds = 45L,
            idleFinalizeSeconds = 180L,
            minSaveDistanceMeters = 150.0
        )
        val vm = createViewModel(
            tripHistoryStore = tripStore,
            tripRecorder = recorder,
            nowProvider = { clockMs }
        )

        assertFalse(vm.uiState.value.isRecordingTrip)
        assertTrue(vm.uiState.value.recordedTrips.isEmpty())

        // Feed 5 moving fixes northbound (~440m total)
        val latitudes = listOf(53.9590, 53.9600, 53.9610, 53.9620, 53.9630)
        for (lat in latitudes) {
            vm.onRawGpsTelemetry(
                VehicleTelemetry(
                    location = GeoPoint(lat, -1.0810),
                    bearingDegrees = 0f,
                    speedMps = 11f,
                    speedLimitMph = 30,
                    currentRoadName = "Haxby Road"
                )
            )
            clockMs += 10_000L
        }
        assertTrue(vm.uiState.value.isRecordingTrip)

        // Manual save via Save Trip Now
        vm.saveCurrentTripNow()
        assertFalse(vm.uiState.value.isRecordingTrip)
        assertEquals(1, vm.uiState.value.recordedTrips.size)
        assertTrue(vm.uiState.value.recordedTrips.first().totalDistanceMeters >= 150.0)
        assertEquals("Trip saved", vm.uiState.value.toastMessage)
    }

    @Test
    fun tripRecording_autoFinalizesAfterIdleThreshold() = runTest(testDispatcher) {
        var clockMs = 1_700_000_000_000L
        val tripStore = TripHistoryStore(InMemoryTripStorage())
        val recorder = TripRecorder(
            pauseThresholdSeconds = 30L,
            idleFinalizeSeconds = 120L,
            minSaveDistanceMeters = 150.0
        )
        val vm = createViewModel(
            tripHistoryStore = tripStore,
            tripRecorder = recorder,
            nowProvider = { clockMs }
        )

        val lats = listOf(53.9590, 53.9600, 53.9610, 53.9620)
        for (lat in lats) {
            vm.onRawGpsTelemetry(
                VehicleTelemetry(
                    location = GeoPoint(lat, -1.0810),
                    bearingDegrees = 0f,
                    speedMps = 12f
                )
            )
            clockMs += 8_000L
        }
        assertTrue(vm.uiState.value.isRecordingTrip)

        // Stop moving and stay stationary past idleFinalizeSeconds (120s)
        vm.onRawGpsTelemetry(
            VehicleTelemetry(location = GeoPoint(53.9620, -1.0810), bearingDegrees = 0f, speedMps = 0f)
        )
        clockMs += 130_000L
        vm.onRawGpsTelemetry(
            VehicleTelemetry(location = GeoPoint(53.9620, -1.0810), bearingDegrees = 0f, speedMps = 0f)
        )

        assertFalse(vm.uiState.value.isRecordingTrip)
        assertEquals(1, vm.uiState.value.recordedTrips.size)
    }

    @Test
    fun tripReview_openInspectScrubLegSelectAndClose() = runTest(testDispatcher) {
        val sampleTrip = sampleRecordedTrip("trip_review_1")
        val tripStore = TripHistoryStore(InMemoryTripStorage())
        tripStore.saveTrip(sampleTrip)
        val vm = createViewModel(tripHistoryStore = tripStore)

        vm.openTripHistory()
        assertTrue(vm.uiState.value.showTripHistorySheet)
        assertEquals(1, vm.uiState.value.recordedTrips.size)

        vm.openTripReview(sampleTrip)
        assertEquals(AppMode.TRIP_REVIEW, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.showTripHistorySheet)
        assertEquals(sampleTrip.id, vm.uiState.value.reviewTrip?.id)
        assertTrue(vm.cameraCommand.value is MapCameraCommand.FitRoute)

        // Tap near point index 1 on map -> inspects point 1
        vm.onTripMapTapped(GeoPoint(53.9600, -1.0810))
        assertEquals(1, vm.uiState.value.inspectedTripPointIndex)
        assertNull(vm.uiState.value.inspectedTripPause)

        // Tap pause -> inspects pause and clears point index
        vm.onTripPauseTapped("pause_1")
        assertEquals("pause_1", vm.uiState.value.inspectedTripPause?.id)
        assertNull(vm.uiState.value.inspectedTripPointIndex)

        // Scrub slider -> updates point index and clears pause
        vm.scrubTripPoint(2)
        assertEquals(2, vm.uiState.value.inspectedTripPointIndex)
        assertNull(vm.uiState.value.inspectedTripPause)

        // Select leg -> highlights leg and fits camera; tapping same leg toggles off
        vm.selectTripLeg(0)
        assertEquals(0, vm.uiState.value.selectedTripLegIndex)
        vm.selectTripLeg(0)
        assertNull(vm.uiState.value.selectedTripLegIndex)

        // Back / close returns cleanly to FREE_DRIVE
        vm.onBackClick()
        assertEquals(AppMode.FREE_DRIVE, vm.uiState.value.mode)
        assertNull(vm.uiState.value.reviewTrip)
        assertNull(vm.uiState.value.inspectedTripPointIndex)
    }

    @Test
    fun deleteRecordedTrip_removesFromHistoryAndClosesReviewIfActive() = runTest(testDispatcher) {
        val sampleTrip = sampleRecordedTrip("trip_del_1")
        val tripStore = TripHistoryStore(InMemoryTripStorage())
        tripStore.saveTrip(sampleTrip)
        val vm = createViewModel(tripHistoryStore = tripStore)

        vm.openTripReview(sampleTrip)
        assertEquals(AppMode.TRIP_REVIEW, vm.uiState.value.mode)

        vm.deleteRecordedTrip("trip_del_1")
        assertTrue(vm.uiState.value.recordedTrips.isEmpty())
        assertEquals(AppMode.FREE_DRIVE, vm.uiState.value.mode)
        assertNull(vm.uiState.value.reviewTrip)
        assertEquals("Trip deleted", vm.uiState.value.toastMessage)
    }

    private fun sampleRecordedTrip(id: String): RecordedTrip {
        val pts = listOf(
            TripTrackPoint(53.9590, -1.0810, 1_700_000_000_000L, 10f, 30, "Haxby Road", 0f),
            TripTrackPoint(53.9600, -1.0810, 1_700_000_010_000L, 13f, 30, "Haxby Road", 0f),
            TripTrackPoint(53.9615, -1.0810, 1_700_000_025_000L, 18f, 40, "Wigginton Road", 0f),
            TripTrackPoint(53.9630, -1.0810, 1_700_000_040_000L, 15f, 40, "Wigginton Road", 0f)
        )
        val pause = TripPause(
            id = "pause_1",
            location = GeoPoint(53.9615, -1.0810),
            roadName = "Wigginton Road",
            startTimeMs = 1_700_000_025_000L,
            endTimeMs = 1_700_000_085_000L,
            durationSeconds = 60L
        )
        val legs = listOf(
            TripLegSummary(0, "Haxby Road", 30, 0, 1, 111.0, 10.0, 11.5f, 13f),
            TripLegSummary(1, "Wigginton Road", 40, 2, 3, 167.0, 15.0, 16.5f, 18f)
        )
        return RecordedTrip(
            id = id,
            startTimeMs = pts.first().timestampMs,
            endTimeMs = pts.last().timestampMs + 60_000L,
            startLabel = "Haxby Road",
            endLabel = "Wigginton Road",
            startLocation = GeoPoint(pts.first().lat, pts.first().lon),
            endLocation = GeoPoint(pts.last().lat, pts.last().lon),
            totalDistanceMeters = 445.0,
            totalDurationSeconds = 100L,
            movingDurationSeconds = 40L,
            pauseDurationSeconds = 60L,
            averageSpeedMps = 4.45f,
            movingAverageSpeedMps = 11.1f,
            maxSpeedMps = 18f,
            points = pts,
            pauses = listOf(pause),
            legs = legs
        )
    }

    private class FakeOfflineMapController : OfflineMapController {
        private val _progress = MutableStateFlow(OfflineDownloadProgress())
        override val progressFlow: StateFlow<OfflineDownloadProgress> = _progress.asStateFlow()

        var downloadCalled = false
        var corridorCalled = false
        var lastCorridorName: String? = null
        var lastCorridorBoxes: List<CorridorBounds> = emptyList()
        var lastStyleUri: String? = null
        var clearCalled = false

        override fun refreshStatus() = Unit

        override fun downloadArea(
            regionName: String,
            center: GeoPoint,
            radiusKm: Double,
            minZoom: Double,
            maxZoom: Double,
            styleUri: String
        ) {
            downloadCalled = true
            lastStyleUri = styleUri
            _progress.value = OfflineDownloadProgress(
                isDownloading = false,
                progress = 1f,
                completedTiles = 120L,
                requiredTiles = 120L,
                downloadedBytes = 8_400_000L,
                regionCount = 1
            )
        }

        override fun downloadRouteCorridor(
            corridorName: String,
            boxes: List<CorridorBounds>,
            minZoom: Double,
            maxZoom: Double,
            styleUri: String
        ) {
            corridorCalled = true
            lastCorridorName = corridorName
            lastCorridorBoxes = boxes
            lastStyleUri = styleUri
            _progress.value = OfflineDownloadProgress(
                isDownloading = false,
                progress = 1f,
                completedTiles = 200L,
                requiredTiles = 200L,
                downloadedBytes = 12_000_000L,
                regionCount = boxes.size
            )
        }

        override fun clearOfflineMaps(onComplete: (Boolean) -> Unit) {
            clearCalled = true
            lastCorridorName = null
            lastCorridorBoxes = emptyList()
            lastStyleUri = null
            _progress.value = OfflineDownloadProgress()
            onComplete(true)
        }
    }
}
