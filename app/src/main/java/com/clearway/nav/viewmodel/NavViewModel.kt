package com.clearway.nav.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearway.nav.data.DriverRankInfo
import com.clearway.nav.data.DrivingAchievementsEngine
import com.clearway.nav.data.GeocodingRepository
import com.clearway.nav.data.InMemoryOfflineCacheStore
import com.clearway.nav.data.LocalRoadGraphStore
import com.clearway.nav.data.LocationTracker
import com.clearway.nav.data.NetworkClient
import com.clearway.nav.data.OfflineCacheStore
import com.clearway.nav.data.RoadSituationsRepository
import com.clearway.nav.data.RoadSnapper
import com.clearway.nav.data.RouteCorridorCacheManager
import com.clearway.nav.data.RoutingRepository
import com.clearway.nav.data.SavedPlacesStore
import com.clearway.nav.data.TripHistoryStore
import com.clearway.nav.data.TripRecorder
import com.clearway.nav.domain.AchievementProgress
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.DriverTrailStyle
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.MilestoneCelebration
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.OfflineCacheStatus
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.SavedPlace
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.VehicleTelemetry
import com.clearway.nav.map.NoOpOfflineMapController
import com.clearway.nav.map.OfflineDownloadProgress
import com.clearway.nav.map.OfflineMapController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.max

/**
 * Single source of truth for Clearway navigation state, camera commands, live data refreshes,
 * debounced geocoding, heading-aware road-snapped GPS guidance, on-device routing, saved places,
 * user reports, adaptive offline corridor caching, themes/icons/trails, driver milestones,
 * and automatic trip recording / history review.
 */
class NavViewModel(
    private val geocodingRepository: GeocodingRepository = GeocodingRepository(),
    private val routingRepository: RoutingRepository = RoutingRepository(),
    private val situationsRepository: RoadSituationsRepository = RoadSituationsRepository(),
    private val savedPlacesStore: SavedPlacesStore = SavedPlacesStore(),
    private val roadSnapper: RoadSnapper = RoadSnapper(),
    private val locationTracker: LocationTracker? = null,
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val offlineMapController: OfflineMapController = NoOpOfflineMapController(),
    private val connectivityFlow: Flow<Boolean> = emptyFlow(),
    initialOnline: Boolean = true,
    private val localRoadGraphStore: LocalRoadGraphStore = LocalRoadGraphStore(offlineCache = offlineCache),
    private val routeCorridorCacheManager: RouteCorridorCacheManager = RouteCorridorCacheManager(
        localRoadGraphStore = localRoadGraphStore,
        situationsRepository = situationsRepository,
        geocodingRepository = geocodingRepository,
        offlineCache = offlineCache
    ),
    private val achievementsEngine: DrivingAchievementsEngine = DrivingAchievementsEngine(),
    private val tripHistoryStore: TripHistoryStore = TripHistoryStore(),
    private val tripRecorder: TripRecorder = TripRecorder(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val autoRefreshOnInit: Boolean = true,
    private val searchDebounceMs: Long = 300L,
    private val toastDurationMs: Long = 2_600L,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val initialPrefs = savedPlacesStore.getPrefs()
    private val initialStats = savedPlacesStore.getDrivingStats()
    private val initialRecordedTrips: List<RecordedTrip> = runCatching {
        val checkpoint = tripHistoryStore.loadActiveCheckpoint()
        if (checkpoint != null) {
            if (checkpoint.totalDistanceMeters >= 150.0 && checkpoint.points.size >= 3) {
                tripHistoryStore.saveTrip(checkpoint.copy(isInProgress = false))
            }
            tripHistoryStore.saveActiveCheckpoint(null)
        }
        tripHistoryStore.listTrips()
    }.getOrDefault(emptyList())
    private val persistedReports: List<RoadSituation> = runCatching {
        situationsRepository.loadUserReports()
    }.getOrDefault(emptyList())
    private val initialLocation: GeoPoint = savedPlacesStore.getLastKnownLocation()
        ?: DEFAULT_FALLBACK_CENTER
    private val initialHotspots = situationsRepository.buildTrafficHotspots(persistedReports)

    private val _uiState = MutableStateFlow(
        NavUiState(
            mode = AppMode.FREE_DRIVE,
            cameraMode = CameraMode.OVERVIEW,
            vehicle = VehicleTelemetry(
                location = initialLocation,
                bearingDegrees = 0f,
                speedMps = 0f,
                speedLimitMph = 0,
                currentRoadName = ""
            ),
            savedPlaces = savedPlacesStore.getSavedPlaces(),
            recentPlaces = savedPlacesStore.getRecentPlaces(),
            situations = persistedReports,
            trafficHotspots = initialHotspots,
            prefs = initialPrefs,
            offlineStatus = buildOfflineStatus(
                isOnline = initialOnline,
                forceOffline = initialPrefs.offlineModeEnabled,
                mapProgress = offlineMapController.progressFlow.value
            ),
            drivingStats = initialStats,
            recordedTrips = initialRecordedTrips
        )
    )
    val uiState: StateFlow<NavUiState> = _uiState.asStateFlow()

    private val _cameraCommand = MutableStateFlow<MapCameraCommand?>(null)
    val cameraCommand: StateFlow<MapCameraCommand?> = _cameraCommand.asStateFlow()

    private val _settingsEditingPlaceKey = MutableStateFlow<String?>(null)
    val settingsEditingPlaceKey: StateFlow<String?> = _settingsEditingPlaceKey.asStateFlow()

    private var userReportedSituations = persistedReports.toMutableList()
    private var lastSavedLocation: GeoPoint? = savedPlacesStore.getLastKnownLocation()
    private var lastSavedLocationMs: Long = 0L
    private var lastSnapLocation: GeoPoint? = null
    private var lastSnapMs: Long = 0L
    private var lastSpeedLookupLocation: GeoPoint? = null
    private var lastSpeedLookupMs: Long = 0L
    private var lastRouteProgressMeters: Double? = null
    private var offRouteConsecutiveFixes: Int = 0
    private var lastRerouteMs: Long = 0L
    private var prevStatsPoint: GeoPoint? = null
    private var prevStatsBearing: Float? = null
    private var hasCompletedCurrentTrip: Boolean = false
    private var corridorCacheProgress: Float? = null
    private var corridorCachedLabel: String? = null
    private var hasReceivedRealGpsFix: Boolean = false
    private var modeBeforeSearch: AppMode = AppMode.FREE_DRIVE

    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var gpsJob: Job? = null
    private var snapJob: Job? = null
    private var speedLimitJob: Job? = null
    private var toastJob: Job? = null
    private var refreshJob: Job? = null
    private var connectivityJob: Job? = null
    private var mapProgressJob: Job? = null
    private var offlinePrewarmJob: Job? = null
    private var corridorCacheJob: Job? = null
    private var roadGraphLoadJob: Job? = null
    private var milestoneDismissJob: Job? = null

    init {
        NetworkClient.forceOffline = initialPrefs.offlineModeEnabled
        observeConnectivity()
        observeOfflineMapProgress()
        offlineMapController.refreshStatus()
        roadGraphLoadJob = viewModelScope.launch(ioDispatcher) {
            runCatching { localRoadGraphStore.loadCachedTiles() }
            refreshOfflineStatus()
        }
        if (autoRefreshOnInit) {
            refreshSituations()
        }
    }

    private fun observeConnectivity() {
        connectivityJob = viewModelScope.launch {
            connectivityFlow.collect { isOnline ->
                onConnectivityChanged(isOnline)
            }
        }
    }

    private fun observeOfflineMapProgress() {
        mapProgressJob = viewModelScope.launch {
            offlineMapController.progressFlow.collect { progress ->
                _uiState.update { state ->
                    state.copy(
                        offlineStatus = buildOfflineStatus(
                            isOnline = state.offlineStatus.isOnline,
                            forceOffline = state.prefs.offlineModeEnabled,
                            mapProgress = progress
                        )
                    )
                }
            }
        }
    }

    fun consumeCameraCommand() {
        _cameraCommand.value = null
    }

    fun onLocationPermissionChanged(granted: Boolean) {
        _uiState.update { it.copy(hasLocationPermission = granted) }
        if (granted) {
            startLocationTracking()
        } else {
            stopLocationTracking()
        }
    }

    private fun startLocationTracking() {
        val tracker = locationTracker ?: return
        if (gpsJob?.isActive == true) return
        gpsJob = viewModelScope.launch {
            tracker.telemetryFlow().collect { fix ->
                onRawGpsTelemetry(fix)
            }
        }
    }

    internal fun onRawGpsTelemetry(fix: VehicleTelemetry) {
        val now = nowProvider()
        val firstFix = !hasReceivedRealGpsFix
        hasReceivedRealGpsFix = true

        // Periodically persist last known GPS fix so Clearway reopens at the user's real position
        val prevSaved = lastSavedLocation
        if (prevSaved == null || GeoMath.distanceMeters(prevSaved, fix.location) >= 25.0 ||
            (now - lastSavedLocationMs) >= 10_000L
        ) {
            lastSavedLocation = fix.location
            lastSavedLocationMs = now
            savedPlacesStore.saveLastKnownLocation(fix.location)
        }

        val currentState = _uiState.value
        val activeRoute = currentState.activeRoute

        if (currentState.mode == AppMode.NAVIGATING && activeRoute != null) {
            val snapResult = roadSnapper.snapToRouteProgress(
                rawPoint = fix.location,
                bearingDegrees = fix.bearingDegrees,
                speedMps = fix.speedMps,
                route = activeRoute,
                lastProgressMeters = lastRouteProgressMeters,
                maxDistanceMeters = 65.0
            )
            val displayLocation = if (snapResult.isOnRoute) snapResult.location else fix.location
            val displayBearing = if (snapResult.isOnRoute) snapResult.bearingDegrees else fix.bearingDegrees
            val progressUpdate = computeRouteProgress(displayLocation, activeRoute, fix.speedMps, now)

            if (snapResult.isOnRoute) {
                lastRouteProgressMeters = snapResult.distanceAlongRouteMeters
                offRouteConsecutiveFixes = 0
            } else {
                offRouteConsecutiveFixes++
                if (offRouteConsecutiveFixes >= 2 && (now - lastRerouteMs) >= 6_000L) {
                    offRouteConsecutiveFixes = 0
                    lastRerouteMs = now
                    rerouteFromCurrentLocation()
                }
            }

            _uiState.update { state ->
                state.copy(
                    vehicle = fix.copy(
                        location = displayLocation,
                        bearingDegrees = displayBearing,
                        speedLimitMph = state.vehicle.speedLimitMph,
                        currentRoadName = progressUpdate.roadName.ifBlank { state.vehicle.currentRoadName }
                    ),
                    currentStepIndex = progressUpdate.stepIndex,
                    distanceToNextManeuverMeters = progressUpdate.distanceToNextMeters,
                    remainingDistanceMeters = progressUpdate.remainingDistanceMeters,
                    remainingDurationSeconds = progressUpdate.remainingDurationSeconds,
                    etaEpochMs = progressUpdate.etaEpochMs
                )
            }
        } else {
            _uiState.update { state ->
                state.copy(
                    vehicle = fix.copy(
                        speedLimitMph = state.vehicle.speedLimitMph,
                        currentRoadName = state.vehicle.currentRoadName
                    )
                )
            }
            if (currentState.mode == AppMode.FREE_DRIVE) {
                maybeSnapHeadingAware(fix, now)
            }
        }

        // On first GPS fix in FREE_DRIVE overview, smoothly center on the user's real location
        if (firstFix && _uiState.value.mode == AppMode.FREE_DRIVE) {
            _uiState.update { it.copy(cameraMode = CameraMode.FOLLOW_HEADING) }
            _cameraCommand.value = MapCameraCommand.FollowVehicle(
                location = _uiState.value.vehicle.location,
                bearing = _uiState.value.vehicle.bearingDegrees,
                speedMps = _uiState.value.vehicle.speedMps,
                activeNav = false
            )
        }

        maybeRefreshRoadSpeedContext(fix.location, now)
        recordDrivingStepAndTrail(fix.speedMps, now)
    }

    private fun recordDrivingStepAndTrail(speedMps: Float, nowMs: Long) {
        val state = _uiState.value
        val newPoint = state.vehicle.location
        val newBearing = state.vehicle.bearingDegrees

        // Rolling driver trail (up to 40 points, cleared if NONE or >300m GPS jump, >=6m step spacing)
        val updatedTrail = when {
            state.prefs.driverTrailStyle == DriverTrailStyle.NONE -> emptyList()
            state.driverTrailPoints.isEmpty() -> listOf(newPoint)
            GeoMath.distanceMeters(state.driverTrailPoints.last(), newPoint) > 300.0 -> listOf(newPoint)
            GeoMath.distanceMeters(state.driverTrailPoints.last(), newPoint) >= 6.0 ->
                (state.driverTrailPoints + newPoint).takeLast(40)
            else -> state.driverTrailPoints
        }
        if (updatedTrail !== state.driverTrailPoints) {
            _uiState.update { it.copy(driverTrailPoints = updatedTrail) }
        }

        // Achievements / milestones tracking
        val stepResult = achievementsEngine.recordGpsStep(
            currentStats = _uiState.value.drivingStats,
            prevPoint = prevStatsPoint,
            prevBearing = prevStatsBearing ?: newBearing,
            newPoint = newPoint,
            newBearing = newBearing,
            speedMps = speedMps,
            mapTheme = _uiState.value.prefs.mapTheme,
            nowMs = nowMs
        )
        prevStatsPoint = newPoint
        prevStatsBearing = newBearing
        applyStatsUpdate(stepResult)

        // Automatic trip recording (drives both phone & Android Auto)
        val recorderUpdate = tripRecorder.onTelemetry(_uiState.value.vehicle, nowMs)
        recorderUpdate.checkpointTrip?.let { cp ->
            runCatching { tripHistoryStore.saveActiveCheckpoint(cp) }
        }
        val autoFinalized = recorderUpdate.finalizedTrip
        if (autoFinalized != null) {
            val updatedTrips = runCatching {
                tripHistoryStore.saveActiveCheckpoint(null)
                tripHistoryStore.saveTrip(autoFinalized)
            }.getOrDefault(_uiState.value.recordedTrips)
            _uiState.update {
                it.copy(
                    isRecordingTrip = recorderUpdate.isRecording,
                    recordedTrips = updatedTrips
                )
            }
            showToast("Trip saved to history")
        } else if (recorderUpdate.isRecording != _uiState.value.isRecordingTrip) {
            _uiState.update { it.copy(isRecordingTrip = recorderUpdate.isRecording) }
        }

        // Trip completion milestone + trip finalization when arriving within 40m of destination
        val dest = _uiState.value.selectedDestination
        if (_uiState.value.mode == AppMode.NAVIGATING && dest != null && !hasCompletedCurrentTrip &&
            GeoMath.distanceMeters(newPoint, dest.location) <= 40.0
        ) {
            hasCompletedCurrentTrip = true
            finalizeActiveTripInternal(endLabelOverride = dest.name, nowMs = nowMs, notifyUser = true)
            applyStatsUpdate(
                achievementsEngine.recordTripCompleted(
                    currentStats = _uiState.value.drivingStats,
                    mapTheme = _uiState.value.prefs.mapTheme,
                    nowMs = nowMs
                )
            )
        }
    }

    private fun finalizeActiveTripInternal(
        endLabelOverride: String? = null,
        nowMs: Long = nowProvider(),
        notifyUser: Boolean = false
    ): RecordedTrip? {
        val finalized = tripRecorder.finalizeCurrentTrip(
            endLabelOverride = endLabelOverride,
            nowMs = nowMs
        )
        runCatching { tripHistoryStore.saveActiveCheckpoint(null) }
        if (finalized != null) {
            val updated = runCatching { tripHistoryStore.saveTrip(finalized) }
                .getOrDefault(_uiState.value.recordedTrips)
            _uiState.update {
                it.copy(
                    isRecordingTrip = false,
                    recordedTrips = updated
                )
            }
            if (notifyUser) showToast("Trip saved to history")
        } else {
            _uiState.update { it.copy(isRecordingTrip = false) }
        }
        return finalized
    }

    private fun applyStatsUpdate(result: com.clearway.nav.data.StatsUpdateResult) {
        if (result.stats != _uiState.value.drivingStats) {
            savedPlacesStore.saveDrivingStats(result.stats)
            _uiState.update { it.copy(drivingStats = result.stats) }
        }
        val celebration = result.celebration
        if (celebration != null && _uiState.value.prefs.milestoneEffectsEnabled) {
            showMilestone(celebration)
        }
    }

    private fun showMilestone(celebration: MilestoneCelebration) {
        milestoneDismissJob?.cancel()
        _uiState.update { it.copy(activeMilestone = celebration) }
        milestoneDismissJob = viewModelScope.launch {
            delay(3_800L)
            _uiState.update { state ->
                if (state.activeMilestone?.id == celebration.id) state.copy(activeMilestone = null) else state
            }
        }
    }

    private fun maybeSnapHeadingAware(fix: VehicleTelemetry, nowMs: Long) {
        val localGraph = localRoadGraphStore.currentGraph()
        val hasLocalCoverage = localGraph.edges.isNotEmpty() && localGraph.isCovered(fix.location, 140.0)

        if (!hasLocalCoverage) {
            val prev = lastSnapLocation
            val movedEnough = prev == null || GeoMath.distanceMeters(prev, fix.location) >= 15.0
            val elapsedEnough = lastSnapMs == 0L || (nowMs - lastSnapMs) >= 2_000L
            if (!movedEnough && !elapsedEnough) return
            if (snapJob?.isActive == true) return
        } else {
            snapJob?.cancel()
        }

        lastSnapLocation = fix.location
        lastSnapMs = nowMs
        snapJob = viewModelScope.launch(ioDispatcher) {
            val snapped = runCatching {
                roadSnapper.snapHeadingAware(
                    rawPoint = fix.location,
                    bearingDegrees = fix.bearingDegrees,
                    speedMps = fix.speedMps,
                    accuracyMeters = fix.accuracyMeters,
                    localGraph = localGraph
                )
            }.getOrNull() ?: return@launch

            if (_uiState.value.mode == AppMode.FREE_DRIVE) {
                _uiState.update { state ->
                    state.copy(
                        vehicle = state.vehicle.copy(
                            location = snapped.location,
                            bearingDegrees = snapped.bearingDegrees ?: state.vehicle.bearingDegrees,
                            speedLimitMph = if (snapped.speedLimitMph > 0) snapped.speedLimitMph else state.vehicle.speedLimitMph,
                            currentRoadName = snapped.roadName?.takeIf { it.isNotBlank() }
                                ?: state.vehicle.currentRoadName
                        )
                    )
                }
            }
            if (!snapped.fromLocalGraph) {
                refreshOfflineStatus()
            }
        }
    }

    private fun maybeRefreshRoadSpeedContext(location: GeoPoint, nowMs: Long) {
        val lastLoc = lastSpeedLookupLocation
        val movedEnough = lastLoc == null || GeoMath.distanceMeters(lastLoc, location) >= 80.0
        val elapsedEnough = lastSpeedLookupMs == 0L || (nowMs - lastSpeedLookupMs) >= 12_000L
        if (!movedEnough && !elapsedEnough) return
        if (speedLimitJob?.isActive == true) return

        lastSpeedLookupLocation = location
        lastSpeedLookupMs = nowMs
        speedLimitJob = viewModelScope.launch(ioDispatcher) {
            val ctx = runCatching {
                situationsRepository.fetchRoadSpeedContext(location)
            }.getOrNull() ?: return@launch

            _uiState.update { state ->
                state.copy(
                    vehicle = state.vehicle.copy(
                        speedLimitMph = ctx.speedLimitMph ?: state.vehicle.speedLimitMph,
                        currentRoadName = ctx.roadName?.takeIf { it.isNotBlank() }
                            ?: state.vehicle.currentRoadName
                    )
                )
            }
            refreshOfflineStatus()
        }
    }

    private fun stopLocationTracking() {
        gpsJob?.cancel()
        gpsJob = null
        snapJob?.cancel()
        snapJob = null
        speedLimitJob?.cancel()
        speedLimitJob = null
    }

    fun openSearch() {
        val currentMode = _uiState.value.mode
        if (currentMode != AppMode.SEARCH) {
            modeBeforeSearch = currentMode
        }
        _uiState.update {
            it.copy(
                mode = AppMode.SEARCH,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                isBottomSheetExpanded = false,
                selectedSituation = null
            )
        }
    }

    fun closeSearch() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                mode = if (modeBeforeSearch == AppMode.SEARCH) AppMode.FREE_DRIVE else modeBeforeSearch,
                searchQuery = "",
                isSearching = false
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()

        if (query.isBlank()) {
            _uiState.update { it.copy(isSearching = false, searchResults = emptyList()) }
            return
        }

        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            delay(searchDebounceMs)
            val origin = _uiState.value.vehicle.location
            val results = withContext(ioDispatcher) {
                runCatching {
                    geocodingRepository.search(query, near = origin)
                }.getOrDefault(emptyList())
            }

            _uiState.update { state ->
                if (state.searchQuery == query) {
                    state.copy(isSearching = false, searchResults = results)
                } else {
                    state
                }
            }
            refreshOfflineStatus()
        }
    }

    /**
     * Independent geocoding search for Android Auto and Settings inline place editing
     * so external queries work online & offline without disturbing phone SearchOverlay state.
     */
    suspend fun searchPlacesForAuto(query: String): List<SearchPlace> {
        val origin = _uiState.value.vehicle.location
        val results = withContext(ioDispatcher) {
            runCatching {
                geocodingRepository.search(query, near = origin)
            }.getOrDefault(emptyList())
        }
        refreshOfflineStatus()
        return results
    }

    fun selectDestination(place: SearchPlace) {
        searchJob?.cancel()

        val updatedRecents = savedPlacesStore.recordRecentPlace(place)
        _uiState.update {
            it.copy(
                mode = AppMode.ROUTE_PREVIEW,
                cameraMode = CameraMode.ROUTE_FIT,
                selectedDestination = place,
                recentPlaces = updatedRecents,
                searchQuery = "",
                isSearching = false,
                routes = emptyList(),
                selectedRouteId = null,
                isRouting = true,
                routeError = null,
                isBottomSheetExpanded = false,
                selectedSituation = null,
                activeRerouteOffer = null
            )
        }

        fetchRoutesForDestination(place)
    }

    fun retryRoute() {
        val destination = _uiState.value.selectedDestination ?: return
        _uiState.update {
            it.copy(
                isRouting = true,
                routeError = null,
                routes = emptyList(),
                selectedRouteId = null
            )
        }
        fetchRoutesForDestination(destination)
    }

    private fun fetchRoutesForDestination(place: SearchPlace) {
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            val origin = _uiState.value.vehicle.location
            val originBearing = _uiState.value.vehicle.bearingDegrees
            val activeSituations = _uiState.value.situations
            val fetchedRoutes = withContext(ioDispatcher) {
                runCatching {
                    routingRepository.getRoutes(
                        origin = origin,
                        destination = place.location,
                        destinationName = place.name,
                        situations = activeSituations,
                        originBearing = originBearing
                    )
                }.getOrDefault(emptyList())
            }

            val bestRoute = fetchedRoutes.firstOrNull()
            val errorMsg = if (bestRoute == null) {
                if (_uiState.value.offlineStatus.isEffectivelyOffline) {
                    "You're offline and this route isn't cached yet."
                } else {
                    "Unable to calculate route. Check connection and retry."
                }
            } else {
                null
            }

            _uiState.update {
                it.copy(
                    routes = fetchedRoutes,
                    selectedRouteId = bestRoute?.id,
                    isRouting = false,
                    routeError = errorMsg
                )
            }
            refreshOfflineStatus()

            if (bestRoute != null) {
                _cameraCommand.value = MapCameraCommand.FitRoute(
                    points = bestRoute.geometry,
                    topPaddingDp = 96,
                    bottomPaddingDp = 340,
                    durationMs = 700
                )
            }
        }
    }

    private fun rerouteFromCurrentLocation() {
        val destination = _uiState.value.selectedDestination ?: return
        val origin = _uiState.value.vehicle.location
        val originBearing = _uiState.value.vehicle.bearingDegrees
        val activeSituations = _uiState.value.situations

        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            val newRoutes = withContext(ioDispatcher) {
                runCatching {
                    routingRepository.getRoutes(
                        origin = origin,
                        destination = destination.location,
                        destinationName = destination.name,
                        situations = activeSituations,
                        originBearing = originBearing
                    )
                }.getOrDefault(emptyList())
            }
            val bestRoute = newRoutes.firstOrNull() ?: return@launch
            if (_uiState.value.mode != AppMode.NAVIGATING) return@launch

            lastRouteProgressMeters = 0.0
            offRouteConsecutiveFixes = 0
            val totalDur = bestRoute.durationSeconds + bestRoute.delaySeconds
            _uiState.update { state ->
                state.copy(
                    routes = newRoutes,
                    selectedRouteId = bestRoute.id,
                    currentStepIndex = 0,
                    distanceToNextManeuverMeters = bestRoute.steps.firstOrNull()?.distanceMeters ?: bestRoute.distanceMeters,
                    remainingDistanceMeters = bestRoute.distanceMeters,
                    remainingDurationSeconds = totalDur,
                    etaEpochMs = nowProvider() + (totalDur * 1000.0).toLong(),
                    activeRerouteOffer = null
                )
            }
            showToast("Rerouted")
            refreshOfflineStatus()
        }
    }

    fun selectSavedPlace(place: SavedPlace) {
        selectDestination(
            SearchPlace(
                id = "saved_${place.iconKey.lowercase(Locale.US)}",
                name = place.label,
                subtitle = place.address,
                location = place.location,
                category = place.iconKey
            )
        )
    }

    fun onMapLongPressed(point: GeoPoint) {
        viewModelScope.launch {
            val placeName = withContext(ioDispatcher) {
                runCatching { geocodingRepository.reverseGeocode(point) }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: "Dropped Pin"

            selectDestination(
                SearchPlace(
                    id = "pin_${point.lat}_${point.lon}",
                    name = placeName,
                    subtitle = String.format(Locale.US, "%.4f, %.4f", point.lat, point.lon),
                    location = point,
                    category = "pin"
                )
            )
        }
    }

    fun selectRoute(routeId: String) {
        val selected = _uiState.value.routes.firstOrNull { it.id == routeId } ?: return
        _uiState.update { it.copy(selectedRouteId = selected.id) }
        if (_uiState.value.mode == AppMode.ROUTE_PREVIEW) {
            _cameraCommand.value = MapCameraCommand.FitRoute(
                points = selected.geometry,
                topPaddingDp = 96,
                bottomPaddingDp = 340,
                durationMs = 500
            )
        }
    }

    fun startNavigation() {
        val state = _uiState.value
        val activeRoute = state.activeRoute ?: return
        val firstStepDist = activeRoute.steps.firstOrNull()?.distanceMeters ?: activeRoute.distanceMeters
        val totalDur = activeRoute.durationSeconds + activeRoute.delaySeconds
        val eta = nowProvider() + (totalDur * 1000.0).toLong()

        lastRouteProgressMeters = 0.0
        offRouteConsecutiveFixes = 0
        hasCompletedCurrentTrip = false
        if (state.mode != AppMode.NAVIGATING) {
            roadSnapper.resetTrajectory()
        }

        tripRecorder.startTripExplicitly(
            telemetry = state.vehicle,
            startLabel = state.vehicle.currentRoadName.takeIf { it.isNotBlank() },
            nowMs = nowProvider()
        )

        _uiState.update {
            it.copy(
                mode = AppMode.NAVIGATING,
                cameraMode = CameraMode.FOLLOW_HEADING,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = firstStepDist,
                remainingDistanceMeters = activeRoute.distanceMeters,
                remainingDurationSeconds = totalDur,
                etaEpochMs = eta,
                isBottomSheetExpanded = false,
                selectedSituation = null,
                activeRerouteOffer = null,
                isRecordingTrip = true
            )
        }

        _cameraCommand.value = MapCameraCommand.FollowVehicle(
            location = _uiState.value.vehicle.location,
            bearing = _uiState.value.vehicle.bearingDegrees,
            speedMps = _uiState.value.vehicle.speedMps,
            activeNav = true
        )

        // Offer proactive reroute immediately if a meaningfully clearer alternate exists
        val offer = RouteTrafficAnalyzer.evaluateRerouteOffer(
            currentRoute = activeRoute,
            alternatives = _uiState.value.routes,
            situations = _uiState.value.situations
        )
        if (offer != null) {
            _uiState.update { it.copy(activeRerouteOffer = offer) }
        }

        // Automatically cache adaptive detour corridor, road graph, and nearby services when online
        if (!state.offlineStatus.isEffectivelyOffline) {
            startCorridorCaching(activeRoute, state.selectedDestination?.name ?: "Destination")
        }
    }

    private fun startCorridorCaching(route: com.clearway.nav.domain.NavRoute, destinationName: String) {
        corridorCacheJob?.cancel()
        corridorCachedLabel = null
        corridorCacheProgress = 0.05f
        refreshOfflineStatus()

        if (route.distanceMeters >= 5_000.0) {
            showToast("Caching route & nearby detour roads for offline use")
        }

        corridorCacheJob = viewModelScope.launch(ioDispatcher) {
            val summary = runCatching {
                routeCorridorCacheManager.cacheCorridor(
                    route = route,
                    destinationName = destinationName,
                    onProgress = { progress ->
                        corridorCacheProgress = progress.coerceIn(0f, 1f)
                        refreshOfflineStatus()
                    },
                    onTileDownloadRequested = { label, boxes ->
                        offlineMapController.downloadRouteCorridor(
                            corridorName = label,
                            boxes = boxes,
                            styleUri = _uiState.value.prefs.mapTheme.styleAssetUri
                        )
                    }
                )
            }.getOrNull()

            corridorCacheProgress = null
            if (summary != null) {
                val kmText = if (summary.bufferKm % 1.0 == 0.0) {
                    "${summary.bufferKm.toInt()} km"
                } else {
                    String.format(Locale.US, "%.1f km", summary.bufferKm)
                }
                corridorCachedLabel = "Route & $kmText detour area saved offline"
            }
            refreshOfflineStatus()
        }
    }

    fun endNavigation() {
        val endingDestName = _uiState.value.selectedDestination?.name
        finalizeActiveTripInternal(endLabelOverride = endingDestName, notifyUser = false)
        routeJob?.cancel()
        corridorCacheJob?.cancel()
        corridorCacheJob = null
        corridorCacheProgress = null
        corridorCachedLabel = null
        lastRouteProgressMeters = null
        offRouteConsecutiveFixes = 0
        roadSnapper.resetTrajectory()
        _uiState.update {
            it.copy(
                mode = AppMode.FREE_DRIVE,
                cameraMode = CameraMode.FOLLOW_HEADING,
                selectedDestination = null,
                routes = emptyList(),
                selectedRouteId = null,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = 0.0,
                remainingDistanceMeters = 0.0,
                remainingDurationSeconds = 0.0,
                etaEpochMs = 0L,
                activeRerouteOffer = null,
                selectedSituation = null,
                isBottomSheetExpanded = false
            )
        }
        refreshOfflineStatus()
        _cameraCommand.value = MapCameraCommand.FollowVehicle(
            location = _uiState.value.vehicle.location,
            bearing = _uiState.value.vehicle.bearingDegrees,
            speedMps = _uiState.value.vehicle.speedMps,
            activeNav = false
        )
    }

    fun acceptRerouteOffer() {
        val offer = _uiState.value.activeRerouteOffer ?: return
        val altRoute = offer.alternateRoute
        val updatedRoutes = if (_uiState.value.routes.any { it.id == altRoute.id }) {
            _uiState.value.routes
        } else {
            _uiState.value.routes + altRoute
        }
        val totalDur = altRoute.durationSeconds + altRoute.delaySeconds
        lastRouteProgressMeters = 0.0
        offRouteConsecutiveFixes = 0

        _uiState.update {
            it.copy(
                routes = updatedRoutes,
                selectedRouteId = altRoute.id,
                activeRerouteOffer = null,
                currentStepIndex = 0,
                distanceToNextManeuverMeters = altRoute.steps.firstOrNull()?.distanceMeters ?: altRoute.distanceMeters,
                remainingDistanceMeters = altRoute.distanceMeters,
                remainingDurationSeconds = totalDur,
                etaEpochMs = nowProvider() + (totalDur * 1000.0).toLong()
            )
        }
        showToast("Rerouted · Saved ${offer.timeSavedMinutes} min")
    }

    fun dismissRerouteOffer() {
        _uiState.update { it.copy(activeRerouteOffer = null) }
    }

    fun onSituationClicked(situation: RoadSituation) {
        _uiState.update {
            it.copy(
                selectedSituation = situation,
                isBottomSheetExpanded = false
            )
        }
        _cameraCommand.value = MapCameraCommand.FocusPoint(
            point = situation.location,
            zoom = 15.8,
            pitch = if (_uiState.value.mode == AppMode.NAVIGATING) 45.0 else 0.0,
            bearing = 0.0,
            durationMs = 550
        )
    }

    fun dismissSituationDetail() {
        _uiState.update { it.copy(selectedSituation = null) }
    }

    fun onAvoidOrNavigateSituation(situation: RoadSituation) {
        val state = _uiState.value
        val altAvoiding = state.routes.firstOrNull { route ->
            route.id != state.selectedRouteId &&
                route.intersectingSituations.none { it.id == situation.id }
        }
        if (altAvoiding != null) {
            selectRoute(altAvoiding.id)
            dismissSituationDetail()
            showToast("Avoiding ${situation.roadName}")
        } else {
            dismissSituationDetail()
            showToast("Alert noted · ${situation.roadName}")
        }
    }

    fun openQuickReport() {
        _uiState.update { it.copy(showQuickReportSheet = true) }
    }

    fun dismissQuickReport() {
        _uiState.update { it.copy(showQuickReportSheet = false) }
    }

    fun submitUserReport(type: SituationType, severity: Severity) {
        val vehicle = _uiState.value.vehicle
        val label = when (type) {
            SituationType.ROADWORKS -> "Roadwork"
            SituationType.CONGESTION -> "Congestion"
            SituationType.CLOSURE -> "Road closure"
            SituationType.ACCIDENT -> "Incident"
            SituationType.HAZARD -> "Hazard"
        }
        val delayMin = when (severity) {
            Severity.CRITICAL -> 6
            Severity.HIGH -> 4
            Severity.MODERATE -> 2
            Severity.LOW -> 1
        }
        val report = RoadSituation(
            id = "user_${UUID.randomUUID()}",
            type = type,
            severity = severity,
            title = "Reported $label",
            roadName = vehicle.currentRoadName.ifBlank { "Current Road" },
            description = "Community report submitted from Clearway.",
            location = vehicle.location,
            delayMinutes = delayMin,
            radiusMeters = if (severity == Severity.CRITICAL) 300.0 else 220.0,
            source = DataSourceBadge.USER_REPORTED,
            timestampMs = nowProvider()
        )
        userReportedSituations.add(0, report)
        runCatching { situationsRepository.saveUserReport(report) }

        _uiState.update { state ->
            val merged = listOf(report) + state.situations
            val hotspots = situationsRepository.buildTrafficHotspots(merged)
            val reanalyzedRoutes = state.routes.map { RouteTrafficAnalyzer.analyzeRoute(it, merged) }
            state.copy(
                situations = merged,
                trafficHotspots = hotspots,
                routes = reanalyzedRoutes,
                showQuickReportSheet = false
            )
        }
        refreshOfflineStatus()
        showToast("$label reported · Saved")
        applyStatsUpdate(
            achievementsEngine.recordRoadworkReported(
                currentStats = _uiState.value.drivingStats,
                mapTheme = _uiState.value.prefs.mapTheme,
                nowMs = nowProvider()
            )
        )
    }

    fun openSettings() {
        _settingsEditingPlaceKey.value = null
        refreshOfflineStatus()
        offlineMapController.refreshStatus()
        _uiState.update { it.copy(showSettingsSheet = true) }
    }

    fun openSettingsForSavedPlace(iconKey: String) {
        val normalized = iconKey.lowercase(Locale.US)
        _settingsEditingPlaceKey.value = normalized
        refreshOfflineStatus()
        offlineMapController.refreshStatus()
        _uiState.update {
            it.copy(
                mode = if (it.mode == AppMode.SEARCH) {
                    if (modeBeforeSearch == AppMode.SEARCH) AppMode.FREE_DRIVE else modeBeforeSearch
                } else it.mode,
                showSettingsSheet = true
            )
        }
    }

    fun dismissSettings() {
        _settingsEditingPlaceKey.value = null
        _uiState.update { it.copy(showSettingsSheet = false) }
    }

    fun saveHomeOrWork(iconKey: String, place: SearchPlace) {
        val normalized = iconKey.lowercase(Locale.US)
        val label = if (normalized == "work") "Work" else "Home"
        val address = place.subtitle.ifBlank { place.name }
        val updated = savedPlacesStore.upsertSavedPlace(
            SavedPlace(
                label = label,
                address = address,
                location = place.location,
                iconKey = normalized
            )
        )
        _uiState.update { it.copy(savedPlaces = updated) }
        showToast("$label saved")
    }

    fun saveCurrentLocationAs(iconKey: String) {
        val normalized = iconKey.lowercase(Locale.US)
        val label = if (normalized == "work") "Work" else "Home"
        val loc = _uiState.value.vehicle.location
        val currentRoad = _uiState.value.vehicle.currentRoadName

        viewModelScope.launch {
            val resolvedAddress = withContext(ioDispatcher) {
                runCatching { geocodingRepository.reverseGeocode(loc) }.getOrNull()
            }?.takeIf { it.isNotBlank() }
                ?: currentRoad.takeIf { it.isNotBlank() }
                ?: String.format(Locale.US, "%.4f, %.4f", loc.lat, loc.lon)

            val updated = savedPlacesStore.upsertSavedPlace(
                SavedPlace(
                    label = label,
                    address = resolvedAddress,
                    location = loc,
                    iconKey = normalized
                )
            )
            _uiState.update { it.copy(savedPlaces = updated) }
            showToast("$label set to current location")
        }
    }

    fun clearSavedPlace(iconKey: String) {
        val normalized = iconKey.lowercase(Locale.US)
        val label = if (normalized == "work") "Work" else "Home"
        val updated = savedPlacesStore.removeSavedPlace(normalized)
        _uiState.update { it.copy(savedPlaces = updated) }
        showToast("$label cleared")
    }

    fun toggleBottomSheetExpanded() {
        _uiState.update { it.copy(isBottomSheetExpanded = !it.isBottomSheetExpanded) }
    }

    fun setBottomSheetExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isBottomSheetExpanded = expanded) }
    }

    fun toggleCalmMode() {
        val next = !_uiState.value.prefs.calmHudMode
        updatePrefs { it.copy(calmHudMode = next) }
        showToast(if (next) "Calm Driving HUD" else "Full HUD restored")
    }

    fun toggleTrafficGlow() {
        val next = !_uiState.value.prefs.showTrafficGlow
        updatePrefs { it.copy(showTrafficGlow = next) }
        showToast(if (next) "Traffic glow on" else "Traffic glow hidden")
    }

    fun toggleRoadworks() {
        val next = !_uiState.value.prefs.showRoadworks
        updatePrefs { it.copy(showRoadworks = next) }
        showToast(if (next) "Roadworks visible" else "Roadworks hidden")
    }

    fun toggleSpeedLimit() {
        val next = !_uiState.value.prefs.showSpeedLimit
        updatePrefs { it.copy(showSpeedLimit = next) }
    }

    fun setSpeedWarningThreshold(threshold: Int) {
        val safe = threshold.coerceAtLeast(0)
        val unitLabel = if (_uiState.value.prefs.distanceUnit == DistanceUnit.IMPERIAL_UK) "mph" else "km/h"
        updatePrefs { it.copy(speedWarningThreshold = safe) }
        val message = if (safe == 0) {
            "Speed alert at limit"
        } else {
            "Speed alert at +$safe $unitLabel over"
        }
        showToast(message)
    }

    fun setDistanceUnit(unit: DistanceUnit) {
        updatePrefs { it.copy(distanceUnit = unit) }
        showToast(if (unit == DistanceUnit.IMPERIAL_UK) "Units: UK Miles" else "Units: Metric")
    }

    fun setMapTheme(theme: MapTheme, autoMatchExtras: Boolean = true) {
        updatePrefs { current ->
            if (autoMatchExtras) {
                val keepCustomIcon = current.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE &&
                    !current.customDriverIconPath.isNullOrBlank()
                current.copy(
                    mapTheme = theme,
                    driverIconStyle = if (keepCustomIcon) current.driverIconStyle else theme.defaultIcon,
                    driverTrailStyle = theme.defaultTrail
                )
            } else {
                current.copy(mapTheme = theme)
            }
        }
        if (_uiState.value.prefs.driverTrailStyle == DriverTrailStyle.NONE) {
            _uiState.update { it.copy(driverTrailPoints = emptyList()) }
        }
        showToast("${theme.displayName} theme")
        applyStatsUpdate(
            achievementsEngine.recordStyleCustomized(
                currentStats = _uiState.value.drivingStats,
                mapTheme = theme,
                nowMs = nowProvider()
            )
        )
    }

    fun setDriverIconStyle(style: DriverIconStyle) {
        updatePrefs { it.copy(driverIconStyle = style) }
        showToast("Icon: ${style.displayName}")
        applyStatsUpdate(
            achievementsEngine.recordStyleCustomized(
                currentStats = _uiState.value.drivingStats,
                mapTheme = _uiState.value.prefs.mapTheme,
                nowMs = nowProvider()
            )
        )
    }

    fun setDriverTrailStyle(style: DriverTrailStyle) {
        updatePrefs { it.copy(driverTrailStyle = style) }
        if (style == DriverTrailStyle.NONE) {
            _uiState.update { it.copy(driverTrailPoints = emptyList()) }
        }
        showToast("Trail: ${style.displayName}")
        applyStatsUpdate(
            achievementsEngine.recordStyleCustomized(
                currentStats = _uiState.value.drivingStats,
                mapTheme = _uiState.value.prefs.mapTheme,
                nowMs = nowProvider()
            )
        )
    }

    fun onCustomDriverIconImported(path: String) {
        updatePrefs {
            it.copy(
                driverIconStyle = DriverIconStyle.CUSTOM_IMAGE,
                customDriverIconPath = path,
                customDriverIconVersion = nowProvider()
            )
        }
        showToast("Custom driver icon saved")
        applyStatsUpdate(
            achievementsEngine.recordStyleCustomized(
                currentStats = _uiState.value.drivingStats,
                mapTheme = _uiState.value.prefs.mapTheme,
                nowMs = nowProvider()
            )
        )
    }

    fun clearCustomDriverIcon() {
        updatePrefs {
            val fallback = if (it.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) {
                it.mapTheme.defaultIcon
            } else {
                it.driverIconStyle
            }
            it.copy(
                driverIconStyle = fallback,
                customDriverIconPath = null,
                customDriverIconVersion = nowProvider()
            )
        }
        showToast("Custom icon removed")
    }

    fun toggleMilestoneEffects() {
        val next = !_uiState.value.prefs.milestoneEffectsEnabled
        updatePrefs { it.copy(milestoneEffectsEnabled = next) }
        if (!next) {
            dismissActiveMilestone()
        }
        showToast(if (next) "Milestone effects on" else "Milestone effects off")
    }

    fun openDriverProfile() {
        _uiState.update { it.copy(showSettingsSheet = false, showDriverProfileSheet = true) }
    }

    fun dismissDriverProfile() {
        _uiState.update { it.copy(showDriverProfileSheet = false) }
    }

    fun previewMilestoneEffect() {
        val theme = _uiState.value.prefs.mapTheme
        _uiState.update { it.copy(showDriverProfileSheet = false) }
        showMilestone(achievementsEngine.buildPreviewCelebration(theme))
    }

    fun dismissActiveMilestone() {
        milestoneDismissJob?.cancel()
        milestoneDismissJob = null
        _uiState.update { it.copy(activeMilestone = null) }
    }

    fun getAchievementProgress(): List<AchievementProgress> =
        achievementsEngine.evaluateProgress(_uiState.value.drivingStats)

    fun getDriverRank(): DriverRankInfo =
        achievementsEngine.rankFor(_uiState.value.drivingStats)

    fun onUserMapInteraction() {
        if (_uiState.value.cameraMode != CameraMode.FREE_PAN) {
            _uiState.update { it.copy(cameraMode = CameraMode.FREE_PAN) }
        }
    }

    fun onRecenterOrOverviewClick() {
        val state = _uiState.value
        when {
            state.mode == AppMode.NAVIGATING && state.cameraMode == CameraMode.FOLLOW_HEADING -> {
                val active = state.activeRoute ?: return
                _uiState.update { it.copy(cameraMode = CameraMode.ROUTE_FIT) }
                _cameraCommand.value = MapCameraCommand.FitRoute(
                    points = active.geometry,
                    topPaddingDp = 128,
                    bottomPaddingDp = 148,
                    durationMs = 600
                )
            }

            state.mode == AppMode.NAVIGATING || state.mode == AppMode.FREE_DRIVE -> {
                _uiState.update { it.copy(cameraMode = CameraMode.FOLLOW_HEADING) }
                _cameraCommand.value = MapCameraCommand.FollowVehicle(
                    location = state.vehicle.location,
                    bearing = state.vehicle.bearingDegrees,
                    speedMps = state.vehicle.speedMps,
                    activeNav = state.mode == AppMode.NAVIGATING
                )
            }

            state.mode == AppMode.ROUTE_PREVIEW -> {
                val active = state.activeRoute
                if (active != null) {
                    _uiState.update { it.copy(cameraMode = CameraMode.ROUTE_FIT) }
                    _cameraCommand.value = MapCameraCommand.FitRoute(
                        points = active.geometry,
                        topPaddingDp = 96,
                        bottomPaddingDp = 340,
                        durationMs = 550
                    )
                }
            }

            else -> {
                _uiState.update { it.copy(cameraMode = CameraMode.OVERVIEW) }
                _cameraCommand.value = MapCameraCommand.FocusPoint(
                    point = state.vehicle.location,
                    zoom = 14.0,
                    pitch = 0.0,
                    bearing = 0.0
                )
            }
        }
    }

    fun onIncidentRadarClick() {
        val state = _uiState.value
        val nextExpanded = !state.isBottomSheetExpanded
        _uiState.update { it.copy(isBottomSheetExpanded = nextExpanded) }

        if (nextExpanded && state.situations.isNotEmpty()) {
            val nearest = state.situations.minByOrNull {
                GeoMath.distanceMeters(state.vehicle.location, it.location)
            }
            if (nearest != null) {
                _cameraCommand.value = MapCameraCommand.FocusPoint(
                    point = nearest.location,
                    zoom = 14.6,
                    pitch = 0.0,
                    bearing = 0.0
                )
            }
        }
    }

    fun onBackClick() {
        when (_uiState.value.mode) {
            AppMode.ROUTE_PREVIEW -> {
                routeJob?.cancel()
                _uiState.update {
                    it.copy(
                        mode = AppMode.FREE_DRIVE,
                        cameraMode = CameraMode.FOLLOW_HEADING,
                        selectedDestination = null,
                        routes = emptyList(),
                        selectedRouteId = null,
                        isRouting = false,
                        routeError = null
                    )
                }
                _cameraCommand.value = MapCameraCommand.FocusPoint(
                    point = _uiState.value.vehicle.location,
                    zoom = 14.2,
                    pitch = 0.0,
                    bearing = 0.0
                )
            }

            AppMode.SEARCH -> closeSearch()
            AppMode.NAVIGATING -> endNavigation()
            AppMode.TRIP_REVIEW -> closeTripReview()
            AppMode.FREE_DRIVE, AppMode.IDLE -> Unit
        }
    }

    fun openTripHistory() {
        val trips = runCatching { tripHistoryStore.listTrips() }.getOrDefault(_uiState.value.recordedTrips)
        _uiState.update {
            it.copy(
                recordedTrips = trips,
                showDriverProfileSheet = false,
                showSettingsSheet = false,
                isBottomSheetExpanded = false,
                showTripHistorySheet = true
            )
        }
    }

    fun dismissTripHistory() {
        _uiState.update { it.copy(showTripHistorySheet = false) }
    }

    fun saveCurrentTripNow() {
        val saved = finalizeActiveTripInternal(
            endLabelOverride = _uiState.value.selectedDestination?.name,
            nowMs = nowProvider(),
            notifyUser = false
        )
        if (saved != null) {
            showToast("Trip saved")
        } else {
            showToast("Drive a bit further before saving")
        }
    }

    fun openTripReview(trip: RecordedTrip) {
        _uiState.update {
            it.copy(
                mode = AppMode.TRIP_REVIEW,
                cameraMode = CameraMode.ROUTE_FIT,
                showTripHistorySheet = false,
                showDriverProfileSheet = false,
                showSettingsSheet = false,
                isBottomSheetExpanded = false,
                selectedSituation = null,
                activeRerouteOffer = null,
                reviewTrip = trip,
                inspectedTripPointIndex = null,
                inspectedTripPause = null,
                selectedTripLegIndex = null
            )
        }
        val pts = trip.points.map { GeoPoint(it.lat, it.lon) }
        if (pts.size >= 2) {
            _cameraCommand.value = MapCameraCommand.FitRoute(
                points = pts,
                topPaddingDp = 104,
                bottomPaddingDp = 360,
                durationMs = 650
            )
        } else if (pts.size == 1) {
            _cameraCommand.value = MapCameraCommand.FocusPoint(
                point = pts.first(),
                zoom = 15.0,
                pitch = 0.0,
                bearing = 0.0
            )
        }
    }

    fun closeTripReview() {
        _uiState.update {
            it.copy(
                mode = AppMode.FREE_DRIVE,
                cameraMode = CameraMode.FOLLOW_HEADING,
                reviewTrip = null,
                inspectedTripPointIndex = null,
                inspectedTripPause = null,
                selectedTripLegIndex = null
            )
        }
        _cameraCommand.value = MapCameraCommand.FocusPoint(
            point = _uiState.value.vehicle.location,
            zoom = 14.2,
            pitch = 0.0,
            bearing = 0.0
        )
    }

    fun onTripMapTapped(point: GeoPoint) {
        val trip = _uiState.value.reviewTrip ?: return
        val nearestIdx = TripRecorder.findNearestPointIndex(trip, point, maxDistanceMeters = 85.0)
        if (nearestIdx != null) {
            _uiState.update {
                it.copy(
                    inspectedTripPointIndex = nearestIdx,
                    inspectedTripPause = null
                )
            }
        } else {
            val pause = TripRecorder.findNearestPause(trip, point, maxDistanceMeters = 85.0)
            if (pause != null) {
                onTripPauseTapped(pause.id)
            } else {
                dismissTripInspector()
            }
        }
    }

    fun onTripPauseTapped(pauseId: String) {
        val trip = _uiState.value.reviewTrip ?: return
        val pause = trip.pauses.firstOrNull { it.id == pauseId } ?: return
        _uiState.update {
            it.copy(
                inspectedTripPause = pause,
                inspectedTripPointIndex = null
            )
        }
        _cameraCommand.value = MapCameraCommand.FocusPoint(
            point = pause.location,
            zoom = 16.0,
            pitch = 0.0,
            bearing = 0.0,
            durationMs = 500
        )
    }

    fun scrubTripPoint(index: Int) {
        val trip = _uiState.value.reviewTrip ?: return
        if (trip.points.isEmpty()) return
        val clamped = index.coerceIn(0, trip.points.lastIndex)
        _uiState.update {
            it.copy(
                inspectedTripPointIndex = clamped,
                inspectedTripPause = null
            )
        }
    }

    fun selectTripLeg(legIndex: Int?) {
        val trip = _uiState.value.reviewTrip ?: return
        val current = _uiState.value.selectedTripLegIndex
        val next = if (legIndex == null || current == legIndex) null else legIndex
        _uiState.update { it.copy(selectedTripLegIndex = next) }

        if (next != null) {
            val leg = trip.legs.firstOrNull { it.index == next } ?: return
            val start = leg.startPointIndex.coerceIn(0, trip.points.lastIndex)
            val end = leg.endPointIndex.coerceIn(start, trip.points.lastIndex)
            val legPoints = trip.points.subList(start, end + 1).map { GeoPoint(it.lat, it.lon) }
            if (legPoints.size >= 2) {
                _cameraCommand.value = MapCameraCommand.FitRoute(
                    points = legPoints,
                    topPaddingDp = 104,
                    bottomPaddingDp = 360,
                    durationMs = 550
                )
            } else if (legPoints.size == 1) {
                _cameraCommand.value = MapCameraCommand.FocusPoint(
                    point = legPoints.first(),
                    zoom = 15.8,
                    pitch = 0.0,
                    bearing = 0.0
                )
            }
        } else {
            val allPts = trip.points.map { GeoPoint(it.lat, it.lon) }
            if (allPts.size >= 2) {
                _cameraCommand.value = MapCameraCommand.FitRoute(
                    points = allPts,
                    topPaddingDp = 104,
                    bottomPaddingDp = 360,
                    durationMs = 550
                )
            }
        }
    }

    fun dismissTripInspector() {
        _uiState.update {
            it.copy(
                inspectedTripPointIndex = null,
                inspectedTripPause = null
            )
        }
    }

    fun deleteRecordedTrip(tripId: String) {
        val updated = runCatching { tripHistoryStore.deleteTrip(tripId) }
            .getOrDefault(_uiState.value.recordedTrips.filterNot { it.id == tripId })
        val closingReviewed = _uiState.value.reviewTrip?.id == tripId
        _uiState.update { state ->
            state.copy(
                recordedTrips = updated,
                mode = if (closingReviewed) AppMode.FREE_DRIVE else state.mode,
                reviewTrip = if (closingReviewed) null else state.reviewTrip,
                inspectedTripPointIndex = if (closingReviewed) null else state.inspectedTripPointIndex,
                inspectedTripPause = if (closingReviewed) null else state.inspectedTripPause,
                selectedTripLegIndex = if (closingReviewed) null else state.selectedTripLegIndex
            )
        }
        showToast("Trip deleted")
    }

    fun refreshSituations() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isRefreshingSituations = true) }
            val center = _uiState.value.vehicle.location
            val (fetchedSituations, _) = runCatching {
                situationsRepository.fetchSituationsAndHotspots(center = center)
            }.getOrElse {
                emptyList<RoadSituation>() to emptyList()
            }

            val mergedMap = LinkedHashMap<String, RoadSituation>()
            userReportedSituations.forEach { mergedMap[it.id] = it }
            fetchedSituations.forEach { mergedMap.putIfAbsent(it.id, it) }
            val mergedList = mergedMap.values.toList()
            val mergedHotspots = situationsRepository.buildTrafficHotspots(mergedList)

            _uiState.update { state ->
                val reanalyzed = state.routes.map { RouteTrafficAnalyzer.analyzeRoute(it, mergedList) }
                state.copy(
                    situations = mergedList,
                    trafficHotspots = mergedHotspots,
                    routes = reanalyzed,
                    isRefreshingSituations = false
                )
            }
            refreshOfflineStatus()
        }
    }

    fun toggleOfflineMode() {
        val nextOffline = !_uiState.value.prefs.offlineModeEnabled
        NetworkClient.forceOffline = nextOffline
        updatePrefs { it.copy(offlineModeEnabled = nextOffline) }
        _uiState.update { state ->
            state.copy(
                offlineStatus = buildOfflineStatus(
                    isOnline = state.offlineStatus.isOnline,
                    forceOffline = nextOffline,
                    mapProgress = offlineMapController.progressFlow.value
                )
            )
        }
        showToast(if (nextOffline) "Offline only mode on" else "Online mode restored")
        if (!nextOffline) {
            refreshSituations()
        }
    }

    fun onConnectivityChanged(isOnline: Boolean) {
        val previous = _uiState.value.offlineStatus.isOnline
        _uiState.update { state ->
            state.copy(
                offlineStatus = buildOfflineStatus(
                    isOnline = isOnline,
                    forceOffline = state.prefs.offlineModeEnabled,
                    mapProgress = offlineMapController.progressFlow.value
                )
            )
        }
        if (!isOnline && previous) {
            showToast("Offline · Using saved maps")
        } else if (isOnline && !previous && !_uiState.value.prefs.offlineModeEnabled) {
            refreshSituations()
        }
    }

    fun cacheCurrentAreaForOffline() {
        val center = _uiState.value.vehicle.location
        val regionLabel = _uiState.value.vehicle.currentRoadName.ifBlank { "Saved Area" }
        showToast("Downloading area for offline use")

        offlineMapController.downloadArea(
            regionName = regionLabel,
            center = center,
            styleUri = _uiState.value.prefs.mapTheme.styleAssetUri
        )

        offlinePrewarmJob?.cancel()
        offlinePrewarmJob = viewModelScope.launch(ioDispatcher) {
            // 1. Pre-warm user's saved Home/Work & recent places into persistent index
            val savedAsSearch = _uiState.value.savedPlaces.map { saved ->
                SearchPlace(
                    id = "saved_${saved.iconKey.lowercase(Locale.US)}",
                    name = saved.label,
                    subtitle = saved.address,
                    location = saved.location,
                    category = saved.iconKey
                )
            }
            val placesToWarm = savedAsSearch + _uiState.value.recentPlaces
            if (placesToWarm.isNotEmpty()) {
                runCatching { geocodingRepository.prewarmPlaces(placesToWarm) }
            }

            // 2. Refresh & cache roadworks, speed limit context, nearest road snap, and on-device road graph
            runCatching { situationsRepository.fetchSituationsAndHotspots(center = center) }
            runCatching { situationsRepository.fetchRoadSpeedContext(center) }
            runCatching { roadSnapper.snapToNearestRoad(center) }
            runCatching { localRoadGraphStore.downloadArea(center, radiusKm = 5.0) }

            // 3. Pre-cache routes to saved Home & Work
            val activeSituations = _uiState.value.situations
            for (saved in _uiState.value.savedPlaces.take(2)) {
                runCatching {
                    routingRepository.getRoutes(
                        origin = center,
                        destination = saved.location,
                        destinationName = saved.label,
                        situations = activeSituations
                    )
                }
            }

            refreshOfflineStatus()
        }
    }

    fun clearOfflineCache() {
        offlinePrewarmJob?.cancel()
        corridorCacheJob?.cancel()
        corridorCacheProgress = null
        corridorCachedLabel = null
        runCatching { offlineCache.clearAll() }
        runCatching { localRoadGraphStore.clearMemory() }
        userReportedSituations.clear()
        offlineMapController.clearOfflineMaps {
            refreshOfflineStatus()
        }
        _uiState.update { state ->
            state.copy(
                situations = state.situations.filterNot { it.source == DataSourceBadge.USER_REPORTED },
                trafficHotspots = situationsRepository.buildTrafficHotspots(
                    state.situations.filterNot { it.source == DataSourceBadge.USER_REPORTED }
                )
            )
        }
        refreshOfflineStatus()
        showToast("Offline data cleared")
    }

    private fun refreshOfflineStatus() {
        val progress = offlineMapController.progressFlow.value
        _uiState.update { state ->
            state.copy(
                offlineStatus = buildOfflineStatus(
                    isOnline = state.offlineStatus.isOnline,
                    forceOffline = state.prefs.offlineModeEnabled,
                    mapProgress = progress
                )
            )
        }
    }

    private fun buildOfflineStatus(
        isOnline: Boolean,
        forceOffline: Boolean,
        mapProgress: OfflineDownloadProgress
    ): OfflineCacheStatus {
        return OfflineCacheStatus(
            isOnline = isOnline,
            forceOfflineMode = forceOffline,
            cachedPlacesCount = runCatching { geocodingRepository.cachedPlaceCount() }.getOrDefault(0),
            cachedRoutesCount = runCatching { routingRepository.cachedRouteCount() }.getOrDefault(0),
            cachedSpeedZonesCount = runCatching { situationsRepository.cachedSpeedZoneCount() }.getOrDefault(0),
            dataCacheBytes = runCatching { offlineCache.totalSizeBytes() }.getOrDefault(0L),
            mapRegionDownloaded = mapProgress.regionCount > 0,
            mapDownloadProgress = if (mapProgress.isDownloading) mapProgress.progress else null,
            mapDownloadedBytes = mapProgress.downloadedBytes,
            lastSyncedEpochMs = runCatching { offlineCache.lastSavedAtMs() }.getOrNull(),
            corridorCacheProgress = corridorCacheProgress,
            corridorCachedLabel = corridorCachedLabel,
            roadGraphEdgeCount = runCatching { localRoadGraphStore.currentGraph().edges.size }.getOrDefault(0)
        )
    }

    private fun computeRouteProgress(
        location: GeoPoint,
        route: com.clearway.nav.domain.NavRoute,
        speedMps: Float,
        nowMs: Long
    ): RouteProgressSnapshot {
        val totalLength = max(1.0, GeoMath.polylineLengthMeters(route.geometry))
        val proj = GeoMath.distanceToPolylineMeters(location, route.geometry)
        val traveled = proj.distanceAlongMeters.coerceIn(0.0, totalLength)
        val remainingDist = max(0.0, totalLength - traveled)
        val fractionRemaining = (remainingDist / totalLength).coerceIn(0.0, 1.0)
        val totalDur = route.durationSeconds + route.delaySeconds
        val remainingDur = if (speedMps > 2.5f && remainingDist > 10.0) {
            (remainingDist / speedMps.toDouble()).coerceAtMost(totalDur * 1.6)
        } else {
            totalDur * fractionRemaining
        }

        var cursor = 0.0
        var stepIdx = 0
        var nextStepStart = totalLength
        for (i in route.steps.indices) {
            val stepLen = route.steps[i].distanceMeters.takeIf { it > 0.0 }
                ?: GeoMath.polylineLengthMeters(route.steps[i].geometry)
            if (cursor <= traveled + 5.0) {
                stepIdx = i
                nextStepStart = cursor + stepLen
            } else {
                break
            }
            cursor += stepLen
        }
        val currentStep = route.steps.getOrNull(stepIdx)
        return RouteProgressSnapshot(
            stepIndex = stepIdx,
            distanceToNextMeters = max(0.0, nextStepStart - traveled),
            remainingDistanceMeters = remainingDist,
            remainingDurationSeconds = remainingDur,
            etaEpochMs = nowMs + (remainingDur * 1000.0).toLong(),
            roadName = currentStep?.roadName.orEmpty()
        )
    }

    private data class RouteProgressSnapshot(
        val stepIndex: Int,
        val distanceToNextMeters: Double,
        val remainingDistanceMeters: Double,
        val remainingDurationSeconds: Double,
        val etaEpochMs: Long,
        val roadName: String
    )

    private fun updatePrefs(transform: (MapLayerPrefs) -> MapLayerPrefs) {
        _uiState.update { state ->
            val updated = transform(state.prefs)
            savedPlacesStore.savePrefs(updated)
            state.copy(prefs = updated)
        }
    }

    private fun showToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(toastDurationMs)
            _uiState.update { state ->
                if (state.toastMessage == message) state.copy(toastMessage = null) else state
            }
        }
    }

    override fun onCleared() {
        runCatching { finalizeActiveTripInternal(notifyUser = false) }
        searchJob?.cancel()
        routeJob?.cancel()
        gpsJob?.cancel()
        snapJob?.cancel()
        speedLimitJob?.cancel()
        toastJob?.cancel()
        refreshJob?.cancel()
        connectivityJob?.cancel()
        mapProgressJob?.cancel()
        offlinePrewarmJob?.cancel()
        corridorCacheJob?.cancel()
        roadGraphLoadJob?.cancel()
        milestoneDismissJob?.cancel()
        super.onCleared()
    }

    companion object {
        private val DEFAULT_FALLBACK_CENTER = GeoPoint(53.9591, -1.0815)
    }
}
