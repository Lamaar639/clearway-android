package com.clearway.nav.viewmodel

import com.clearway.nav.data.DriveSimulator
import com.clearway.nav.data.FallbackDemoData
import com.clearway.nav.data.GeocodingRepository
import com.clearway.nav.data.InMemoryOfflineCacheStore
import com.clearway.nav.data.InMemoryStorage
import com.clearway.nav.data.NetworkClient
import com.clearway.nav.data.OfflineCacheStore
import com.clearway.nav.data.RoadSituationsRepository
import com.clearway.nav.data.RoutingRepository
import com.clearway.nav.data.SavedPlacesStore
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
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
        situationsGet: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("offline")) },
        situationsPost: suspend (String, Map<String, String>) -> Result<String> = { _, _ -> Result.failure(IllegalStateException("offline")) },
        offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
        offlineMapController: OfflineMapController = FakeOfflineMapController(),
        storage: InMemoryStorage = InMemoryStorage()
    ): NavViewModel {
        return NavViewModel(
            geocodingRepository = GeocodingRepository(fetchUrl = geocodingFetch, offlineCache = offlineCache),
            routingRepository = RoutingRepository(fetchUrl = routingFetch, offlineCache = offlineCache),
            situationsRepository = RoadSituationsRepository(
                fetchGet = situationsGet,
                fetchPostForm = situationsPost,
                offlineCache = offlineCache
            ),
            savedPlacesStore = SavedPlacesStore(storage),
            driveSimulator = DriveSimulator(),
            locationTracker = null,
            offlineCache = offlineCache,
            offlineMapController = offlineMapController,
            ioDispatcher = testDispatcher,
            autoRefreshOnInit = false,
            searchDebounceMs = 300L,
            toastDurationMs = 2_600L
        )
    }

    @Test
    fun modeTransitions_idleSearchPreviewNavigatingIdle() = runTest(testDispatcher) {
        val vm = createViewModel()
        assertEquals(AppMode.IDLE, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.situations.isNotEmpty())
        assertTrue(vm.uiState.value.trafficHotspots.isNotEmpty())

        // IDLE -> SEARCH
        vm.openSearch()
        assertEquals(AppMode.SEARCH, vm.uiState.value.mode)

        // SEARCH -> ROUTE_PREVIEW
        val destination = FallbackDemoData.yorkPlaces.first()
        vm.selectDestination(destination)
        runCurrent()
        assertEquals(AppMode.ROUTE_PREVIEW, vm.uiState.value.mode)
        assertEquals(destination.name, vm.uiState.value.selectedDestination?.name)
        assertTrue(vm.uiState.value.routes.isNotEmpty())
        assertNotNull(vm.uiState.value.activeRoute)

        // ROUTE_PREVIEW -> NAVIGATING
        vm.startNavigation(simulate = false)
        assertEquals(AppMode.NAVIGATING, vm.uiState.value.mode)
        assertEquals(CameraMode.FOLLOW_HEADING, vm.uiState.value.cameraMode)
        assertTrue(vm.uiState.value.remainingDistanceMeters > 0.0)

        // NAVIGATING -> IDLE
        vm.endNavigation()
        assertEquals(AppMode.IDLE, vm.uiState.value.mode)
        assertNull(vm.uiState.value.selectedDestination)
        assertTrue(vm.uiState.value.routes.isEmpty())
    }

    @Test
    fun goFreeDrive_startsSimulatedDriveWithoutGps() = runTest(testDispatcher) {
        val vm = createViewModel()
        vm.goFreeDrive()
        runCurrent()

        assertEquals(AppMode.FREE_DRIVE, vm.uiState.value.mode)
        assertEquals(CameraMode.FOLLOW_HEADING, vm.uiState.value.cameraMode)
        assertTrue(vm.uiState.value.isSimulating)

        vm.stopSimulation()
        assertFalse(vm.uiState.value.isSimulating)
    }

    @Test
    fun toggleTrafficGlow_andDistanceUnit_persistInState() = runTest(testDispatcher) {
        val vm = createViewModel()
        assertTrue(vm.uiState.value.prefs.showTrafficGlow)

        vm.toggleTrafficGlow()
        assertFalse(vm.uiState.value.prefs.showTrafficGlow)
        assertEquals("Traffic glow hidden", vm.uiState.value.toastMessage)

        vm.setDistanceUnit(DistanceUnit.METRIC)
        assertEquals(DistanceUnit.METRIC, vm.uiState.value.prefs.distanceUnit)

        // Toast auto-dismisses after toastDurationMs
        advanceTimeBy(2_700L)
        runCurrent()
        assertNull(vm.uiState.value.toastMessage)
    }

    @Test
    fun submitUserReport_addsLiveMarkerAndToast() = runTest(testDispatcher) {
        val vm = createViewModel()
        val beforeCount = vm.uiState.value.situations.size

        vm.submitUserReport(SituationType.ROADWORKS, Severity.HIGH)

        val state = vm.uiState.value
        assertEquals(beforeCount + 1, state.situations.size)
        val newest = state.situations.first()
        assertEquals(SituationType.ROADWORKS, newest.type)
        assertEquals(Severity.HIGH, newest.severity)
        assertEquals(DataSourceBadge.USER_REPORTED, newest.source)
        assertFalse(state.showQuickReportSheet)
        assertEquals("Roadwork reported · Live", state.toastMessage)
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
        assertEquals(0, calls) // Still debouncing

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
        vm.selectDestination(
            SearchPlace("dest", "Foss Islands", "York", GeoPoint(53.9574, -1.0695))
        )
        runCurrent()

        // Force selection of the slower Haxby Road route so reroute offer triggers
        val slowerRoute = vm.uiState.value.routes.first { it.label.contains("Haxby") }
        vm.selectRoute(slowerRoute.id)
        vm.startNavigation(simulate = false)

        val offer = vm.uiState.value.activeRerouteOffer
        assertNotNull(offer)

        // Accepting swaps active route to the faster alternate and clears the offer
        vm.acceptRerouteOffer()
        assertNull(vm.uiState.value.activeRerouteOffer)
        assertEquals(offer!!.alternateRoute.id, vm.uiState.value.selectedRouteId)

        // Dismiss is safe when null or after reset
        vm.dismissRerouteOffer()
        assertNull(vm.uiState.value.activeRerouteOffer)
    }

    @Test
    fun setSpeedWarningThreshold_updatesAndPersistsPrefs() = runTest(testDispatcher) {
        val storage = InMemoryStorage()
        val store = SavedPlacesStore(storage)
        val vm = NavViewModel(
            geocodingRepository = GeocodingRepository(fetchUrl = { Result.failure(IllegalStateException("offline")) }),
            routingRepository = RoutingRepository(fetchUrl = { Result.failure(IllegalStateException("offline")) }),
            situationsRepository = RoadSituationsRepository(
                fetchGet = { Result.failure(IllegalStateException("offline")) },
                fetchPostForm = { _, _ -> Result.failure(IllegalStateException("offline")) }
            ),
            savedPlacesStore = store,
            driveSimulator = DriveSimulator(),
            locationTracker = null,
            ioDispatcher = testDispatcher,
            autoRefreshOnInit = false
        )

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
    fun toggleOfflineMode_updatesPrefsNetworkFlagAndStatus() = runTest(testDispatcher) {
        val storage = InMemoryStorage()
        val vm = createViewModel(storage = storage)

        assertFalse(vm.uiState.value.offlineStatus.isEffectivelyOffline)
        assertFalse(NetworkClient.forceOffline)

        vm.toggleOfflineMode()
        assertTrue(vm.uiState.value.prefs.offlineModeEnabled)
        assertTrue(vm.uiState.value.offlineStatus.forceOfflineMode)
        assertTrue(vm.uiState.value.offlineStatus.isEffectivelyOffline)
        assertTrue(NetworkClient.forceOffline)
        assertEquals("Offline mode enabled", vm.uiState.value.toastMessage)

        vm.toggleOfflineMode()
        runCurrent()
        assertFalse(vm.uiState.value.prefs.offlineModeEnabled)
        assertFalse(vm.uiState.value.offlineStatus.isEffectivelyOffline)
        assertFalse(NetworkClient.forceOffline)
    }

    @Test
    fun onConnectivityChanged_updatesOfflineStatusAndToasts() = runTest(testDispatcher) {
        val vm = createViewModel()
        assertTrue(vm.uiState.value.offlineStatus.isOnline)

        vm.onConnectivityChanged(false)
        assertFalse(vm.uiState.value.offlineStatus.isOnline)
        assertTrue(vm.uiState.value.offlineStatus.isEffectivelyOffline)
        assertEquals("Offline · Using cached data", vm.uiState.value.toastMessage)

        vm.onConnectivityChanged(true)
        runCurrent()
        assertTrue(vm.uiState.value.offlineStatus.isOnline)
        assertFalse(vm.uiState.value.offlineStatus.isEffectivelyOffline)
    }

    @Test
    fun offlineSearchAndRouting_serveCachedDataWithZeroNetworkCalls() = runTest(testDispatcher) {
        var geoCalls = 0
        var routeCalls = 0
        val cache = InMemoryOfflineCacheStore()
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
                  "distance": 3100.0,
                  "duration": 420.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0801, 53.9594]]},
                  "legs": [{"summary": "Haxby Road", "steps": [
                    {"distance": 3100.0, "duration": 420.0, "name": "Haxby Road", "maneuver": {"type": "depart", "location": [-1.0745, 53.9866]}, "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0801, 53.9594]]}}
                  ]}]
                }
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
            offlineCache = cache
        )

        // Warm caches online
        vm.openSearch()
        vm.onSearchQueryChanged("York Shambles")
        advanceTimeBy(350L)
        runCurrent()
        assertEquals(1, geoCalls)
        assertTrue(vm.uiState.value.searchResults.any { it.name == "York Shambles" })

        val dest = SearchPlace("shambles", "York Shambles", "YO1 7LX", GeoPoint(53.9594, -1.0801))
        vm.selectDestination(dest)
        runCurrent()
        assertEquals(1, routeCalls)
        assertTrue(vm.uiState.value.routes.any { it.id == "osrm_route_0" })

        // Switch offline and re-query -> zero additional network calls
        vm.toggleOfflineMode()
        vm.openSearch()
        vm.onSearchQueryChanged("York Shambles")
        advanceTimeBy(350L)
        runCurrent()
        assertEquals(1, geoCalls)
        assertTrue(vm.uiState.value.searchResults.any { it.name == "York Shambles" })

        vm.selectDestination(dest)
        runCurrent()
        assertEquals(1, routeCalls)
        assertTrue(vm.uiState.value.routes.any { it.id == "osrm_route_0" })
    }

    @Test
    fun cacheAreaAndClearCache_updatesCountsAndInvokesMapController() = runTest(testDispatcher) {
        val cache = InMemoryOfflineCacheStore()
        val fakeMapController = FakeOfflineMapController()
        val fakeRouteJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1200.0,
                  "duration": 180.0,
                  "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0721, 53.9912]]},
                  "legs": [{"summary": "Haxby Road", "steps": [
                    {"distance": 1200.0, "duration": 180.0, "name": "Haxby Road", "maneuver": {"type": "depart", "location": [-1.0745, 53.9866]}, "geometry": {"type": "LineString", "coordinates": [[-1.0745, 53.9866], [-1.0721, 53.9912]]}}
                  ]}]
                }
              ]
            }
        """.trimIndent()
        val fakeRoadSpeedJson = """
            {
              "elements": [
                {"type": "way", "id": 1, "tags": {"highway": "primary", "name": "Haxby Road", "maxspeed": "30 mph"}}
              ]
            }
        """.trimIndent()

        val vm = createViewModel(
            routingFetch = { Result.success(fakeRouteJson) },
            situationsPost = { _, _ -> Result.success(fakeRoadSpeedJson) },
            offlineCache = cache,
            offlineMapController = fakeMapController
        )

        vm.cacheCurrentAreaForOffline()
        runCurrent()

        assertTrue(fakeMapController.downloadCalled)
        assertTrue(vm.uiState.value.offlineStatus.cachedPlacesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.cachedRoutesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.cachedSpeedZonesCount > 0)
        assertTrue(vm.uiState.value.offlineStatus.mapRegionDownloaded)

        vm.clearOfflineCache()
        runCurrent()

        assertTrue(fakeMapController.clearCalled)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedPlacesCount)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedRoutesCount)
        assertEquals(0, vm.uiState.value.offlineStatus.cachedSpeedZonesCount)
        assertFalse(vm.uiState.value.offlineStatus.mapRegionDownloaded)
        assertEquals("Offline cache cleared", vm.uiState.value.toastMessage)
    }

    @Test
    fun persistedUserReports_surviveViewModelRecreation() = runTest(testDispatcher) {
        val sharedCache = InMemoryOfflineCacheStore()
        val vm1 = createViewModel(offlineCache = sharedCache)

        vm1.submitUserReport(SituationType.CLOSURE, Severity.CRITICAL)
        val reportedId = vm1.uiState.value.situations.first().id
        assertTrue(reportedId.startsWith("user_"))

        // Recreate a fresh ViewModel sharing the persistent cache
        val vm2 = createViewModel(offlineCache = sharedCache)
        assertTrue(vm2.uiState.value.situations.any {
            it.id == reportedId && it.source == DataSourceBadge.USER_REPORTED && it.type == SituationType.CLOSURE
        })
    }

    private class FakeOfflineMapController : OfflineMapController {
        private val _progress = MutableStateFlow(OfflineDownloadProgress())
        override val progressFlow: StateFlow<OfflineDownloadProgress> = _progress.asStateFlow()

        var downloadCalled = false
        var clearCalled = false

        override fun refreshStatus() = Unit

        override fun downloadArea(
            regionName: String,
            center: GeoPoint,
            radiusKm: Double,
            minZoom: Double,
            maxZoom: Double
        ) {
            downloadCalled = true
            _progress.value = OfflineDownloadProgress(
                isDownloading = false,
                progress = 1f,
                completedTiles = 120L,
                requiredTiles = 120L,
                downloadedBytes = 8_400_000L,
                regionCount = 1
            )
        }

        override fun clearOfflineMaps(onComplete: (Boolean) -> Unit) {
            clearCalled = true
            _progress.value = OfflineDownloadProgress()
            onComplete(true)
        }
    }
}
