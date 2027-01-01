package com.clearway.nav.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clearway.nav.data.DriveSimulator
import com.clearway.nav.data.FallbackDemoData
import com.clearway.nav.data.GeocodingRepository
import com.clearway.nav.data.InMemoryOfflineCacheStore
import com.clearway.nav.data.LocationTracker
import com.clearway.nav.data.NetworkClient
import com.clearway.nav.data.OfflineCacheStore
import com.clearway.nav.data.RoadSituationsRepository
import com.clearway.nav.data.RoutingRepository
import com.clearway.nav.data.SavedPlacesStore
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.OfflineCacheStatus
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
import java.util.UUID

/**
 * Single source of truth for Clearway navigation state, camera commands, live data refreshes,
 * debounced geocoding, route analysis, user reports, offline caching, and simulation playback.
 */
class NavViewModel(
    private val geocodingRepository: GeocodingRepository = GeocodingRepository(),
    private val routingRepository: RoutingRepository = RoutingRepository(),
    private val situationsRepository: RoadSituationsRepository = RoadSituationsRepository(),
    private val savedPlacesStore: SavedPlacesStore = SavedPlacesStore(),
    private val driveSimulator: DriveSimulator = DriveSimulator(),
    private val locationTracker: LocationTracker? = null,
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val offlineMapController: OfflineMapController = NoOpOfflineMapController(),
    private val connectivityFlow: Flow<Boolean> = emptyFlow(),
    initialOnline: Boolean = true,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val autoRefreshOnInit: Boolean = true,
    private val searchDebounceMs: Long = 300L,
    private val toastDurationMs: Long = 2_600L,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val initialPrefs = savedPlacesStore.getPrefs()
    private val persistedReports: List<RoadSituation> = runCatching {
        situationsRepository.loadUserReports()
    }.getOrDefault(emptyList())
    private val initialSituations: List<RoadSituation> = buildList {
        val seen = HashSet<String>()
        persistedReports.forEach { if (seen.add(it.id)) add(it) }
        FallbackDemoData.curatedYorkSituations(nowProvider()).forEach { if (seen.add(it.id)) add(it) }
    }
    private val initialHotspots = FallbackDemoData.buildTrafficHotspots(initialSituations)

    private val _uiState = MutableStateFlow(
        NavUiState(
            mode = AppMode.IDLE,
            cameraMode = CameraMode.OVERVIEW,
            vehicle = VehicleTelemetry(
                location = FallbackDemoData.defaultOrigin,
                bearingDegrees = 180f,
                speedMps = 0f,
                speedLimitMph = 30,
                currentRoadName = "Haxby Road",
                isSimulated = false
            ),
            savedPlaces = savedPlacesStore.getSavedPlaces(),
            recentPlaces = savedPlacesStore.getRecentPlaces(),
            situations = initialSituations,
            trafficHotspots = initialHotspots,
            prefs = initialPrefs,
            offlineStatus = buildOfflineStatus(
                isOnline = initialOnline,
                forceOffline = initialPrefs.offlineModeEnabled,
                mapProgress = offlineMapController.progressFlow.value
            )
        )
    )
    val uiState: StateFlow<NavUiState> = _uiState.asStateFlow()

    private val _cameraCommand = MutableStateFlow<MapCameraCommand?>(null)
    val cameraCommand: StateFlow<MapCameraCommand?> = _cameraCommand.asStateFlow()

    private var userReportedSituations = persistedReports.toMutableList()
    private var lastGpsFixMs: Long = 0L
    private var lastSpeedLookupLocation: GeoPoint? = null
    private var lastSpeedLookupMs: Long = 0L
    private var modeBeforeSearch: AppMode = AppMode.IDLE

    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var simJob: Job? = null
    private var gpsJob: Job? = null
    private var speedLimitJob: Job? = null
    private var toastJob: Job? = null
    private var refreshJob: Job? = null
    private var connectivityJob: Job? = null
    private var mapProgressJob: Job? = null
    private var offlinePrewarmJob: Job? = null

    init {
        NetworkClient.forceOffline = initialPrefs.offlineModeEnabled
        driveSimulator.setSpeedMultiplier(initialPrefs.simulationSpeedMultiplier)
        observeConnectivity()
        observeOfflineMapProgress()
        offlineMapController.refreshStatus()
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
                val now = nowProvider()
                lastGpsFixMs = now
                // Do not overwrite simulated vehicle motion while simulation is active
                if (!_uiState.value.isSimulating) {
                    _uiState.update { state ->
                        state.copy(
                            vehicle = fix.copy(
                                speedLimitMph = state.vehicle.speedLimitMph,
                                currentRoadName = state.vehicle.currentRoadName.ifBlank { "York" }
                            )
                        )
                    }
                    maybeRefreshRoadSpeedContext(fix.location, now)
                }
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

            if (!_uiState.value.isSimulating) {
                _uiState.update { state ->
                    state.copy(
                        vehicle = state.vehicle.copy(
                            speedLimitMph = ctx.speedLimitMph ?: state.vehicle.speedLimitMph,
                            currentRoadName = ctx.roadName?.takeIf { it.isNotBlank() }
                                ?: state.vehicle.currentRoadName
                        )
                    )
                }
            }
            refreshOfflineStatus()
        }
    }

    private fun stopLocationTracking() {
        gpsJob?.cancel()
        gpsJob = null
        speedLimitJob?.cancel()
        speedLimitJob = null
    }

    /**
     * Enters Free-Drive 3D HUD. Uses real GPS if permission is granted and a recent fix arrived,
     * otherwise smoothly starts the York Free-Drive loop simulation for immediate desk usability.
     */
    fun goFreeDrive() {
        val state = _uiState.value
        val hasRecentGps = state.hasLocationPermission &&
            lastGpsFixMs > 0L &&
            (nowProvider() - lastGpsFixMs) < 30_000L

        _uiState.update {
            it.copy(
                mode = AppMode.FREE_DRIVE,
                cameraMode = CameraMode.FOLLOW_HEADING,
                isBottomSheetExpanded = false,
                selectedSituation = null,
                activeRerouteOffer = null
            )
        }

        if (hasRecentGps) {
            stopSimulation()
            _cameraCommand.value = MapCameraCommand.FollowVehicle(
                location = _uiState.value.vehicle.location,
                bearing = _uiState.value.vehicle.bearingDegrees,
                speedMps = _uiState.value.vehicle.speedMps,
                activeNav = false
            )
            showToast("Free Drive active")
        } else {
            startFreeDriveSimulation()
        }
    }

    fun toggleSimulateFreeDrive() {
        val state = _uiState.value
        if (state.isSimulating && state.mode == AppMode.FREE_DRIVE) {
            stopSimulation()
            _uiState.update {
                it.copy(
                    mode = AppMode.IDLE,
                    cameraMode = CameraMode.OVERVIEW,
                    vehicle = it.vehicle.copy(speedMps = 0f, isSimulated = false)
                )
            }
            _cameraCommand.value = MapCameraCommand.FocusPoint(
                point = _uiState.value.vehicle.location,
                zoom = 13.8,
                pitch = 0.0,
                bearing = 0.0
            )
            showToast("Simulation stopped")
        } else {
            startFreeDriveSimulation()
        }
    }

    private fun startFreeDriveSimulation() {
        simJob?.cancel()
        driveSimulator.setPaused(false)
        driveSimulator.setSpeedMultiplier(_uiState.value.prefs.simulationSpeedMultiplier)
        _uiState.update {
            it.copy(
                mode = AppMode.FREE_DRIVE,
                cameraMode = CameraMode.FOLLOW_HEADING,
                isSimulating = true,
                isSimPaused = false,
                isBottomSheetExpanded = false,
                selectedSituation = null
            )
        }
        showToast("Simulated Free Drive")

        val initialVehicle = _uiState.value.vehicle
        _cameraCommand.value = MapCameraCommand.FollowVehicle(
            location = initialVehicle.location,
            bearing = initialVehicle.bearingDegrees,
            speedMps = initialVehicle.speedMps,
            activeNav = false
        )

        simJob = viewModelScope.launch {
            driveSimulator.simulateFreeDrive(
                start = initialVehicle.location,
                initialSpeedMultiplier = _uiState.value.prefs.simulationSpeedMultiplier
            ).collect { tick ->
                _uiState.update { state -> state.copy(vehicle = tick.telemetry) }
            }
        }
    }

    fun stopSimulation() {
        simJob?.cancel()
        simJob = null
        driveSimulator.setPaused(false)
        _uiState.update { it.copy(isSimulating = false, isSimPaused = false) }
    }

    fun toggleSimPause() {
        val nextPaused = !_uiState.value.isSimPaused
        driveSimulator.setPaused(nextPaused)
        _uiState.update { it.copy(isSimPaused = nextPaused) }
    }

    fun setSimSpeedMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.5f, 4.0f)
        driveSimulator.setSpeedMultiplier(clamped)
        updatePrefs { it.copy(simulationSpeedMultiplier = clamped) }
        showToast("Simulation ${if (clamped % 1f == 0f) "${clamped.toInt()}x" else "${clamped}x"}")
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
                mode = if (modeBeforeSearch == AppMode.SEARCH) AppMode.IDLE else modeBeforeSearch,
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
            val results = runCatching {
                geocodingRepository.search(query, near = origin)
            }.getOrDefault(emptyList())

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
     * Independent geocoding search for Android Auto so car head-unit queries work online & offline
     * without interfering with the phone's [NavUiState.searchQuery] overlay state.
     */
    suspend fun searchPlacesForAuto(query: String): List<SearchPlace> {
        val origin = _uiState.value.vehicle.location
        val results = kotlinx.coroutines.withContext(ioDispatcher) {
            runCatching {
                geocodingRepository.search(query, near = origin)
            }.getOrDefault(emptyList())
        }
        refreshOfflineStatus()
        return results
    }

    fun selectDestination(place: SearchPlace) {
        searchJob?.cancel()
        stopSimulation()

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

        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            val origin = _uiState.value.vehicle.location
            val activeSituations = _uiState.value.situations
            val fetchedRoutes = runCatching {
                routingRepository.getRoutes(
                    origin = origin,
                    destination = place.location,
                    destinationName = place.name,
                    situations = activeSituations
                )
            }.getOrElse {
                FallbackDemoData.buildFallbackRoutes(origin, place.location, place.name, activeSituations)
            }

            val bestRoute = fetchedRoutes.firstOrNull()
            _uiState.update {
                it.copy(
                    routes = fetchedRoutes,
                    selectedRouteId = bestRoute?.id,
                    isRouting = false,
                    routeError = if (bestRoute == null) "Could not calculate a route." else null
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

    fun selectSavedPlace(place: SavedPlace) {
        selectDestination(
            SearchPlace(
                id = "saved_${place.label.lowercase()}",
                name = place.label,
                subtitle = place.address,
                location = place.location,
                category = place.iconKey
            )
        )
    }

    fun selectHome() {
        val home = _uiState.value.savedPlaces.firstOrNull {
            it.iconKey.equals("home", ignoreCase = true) || it.label.equals("home", ignoreCase = true)
        } ?: FallbackDemoData.defaultSavedPlaces.first()
        selectSavedPlace(home)
    }

    fun onMapLongPressed(point: GeoPoint) {
        viewModelScope.launch {
            val placeName = runCatching {
                geocodingRepository.reverseGeocode(point)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Dropped Pin"

            selectDestination(
                SearchPlace(
                    id = "pin_${point.lat}_${point.lon}",
                    name = placeName,
                    subtitle = String.format("%.4f, %.4f", point.lat, point.lon),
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

    fun startNavigation(simulate: Boolean = false) {
        val state = _uiState.value
        val activeRoute = state.activeRoute ?: return
        val firstStepDist = activeRoute.steps.firstOrNull()?.distanceMeters ?: activeRoute.distanceMeters
        val totalDur = activeRoute.durationSeconds + activeRoute.delaySeconds
        val eta = nowProvider() + (totalDur * 1000.0).toLong()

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
                activeRerouteOffer = null
            )
        }

        if (simulate) {
            startRouteSimulation(activeRoute)
        } else {
            stopSimulation()
            _cameraCommand.value = MapCameraCommand.FollowVehicle(
                location = _uiState.value.vehicle.location,
                bearing = _uiState.value.vehicle.bearingDegrees,
                speedMps = _uiState.value.vehicle.speedMps,
                activeNav = true
            )
            // Offer proactive reroute immediately if a much clearer alternate exists in route list
            val offer = RouteTrafficAnalyzer.evaluateRerouteOffer(
                currentRoute = activeRoute,
                alternatives = _uiState.value.routes,
                situations = _uiState.value.situations
            )
            if (offer != null) {
                _uiState.update { it.copy(activeRerouteOffer = offer) }
            }
        }
    }

    private fun startRouteSimulation(route: NavRoute) {
        simJob?.cancel()
        driveSimulator.setPaused(false)
        driveSimulator.setSpeedMultiplier(_uiState.value.prefs.simulationSpeedMultiplier)
        _uiState.update { it.copy(isSimulating = true, isSimPaused = false) }

        val initialVehicle = _uiState.value.vehicle
        _cameraCommand.value = MapCameraCommand.FollowVehicle(
            location = initialVehicle.location,
            bearing = initialVehicle.bearingDegrees,
            speedMps = initialVehicle.speedMps,
            activeNav = true
        )

        val alternate = _uiState.value.routes.firstOrNull { it.id != route.id }
        simJob = viewModelScope.launch {
            driveSimulator.simulateRoute(
                route = route,
                initialSpeedMultiplier = _uiState.value.prefs.simulationSpeedMultiplier,
                alternateRoute = alternate,
                situations = _uiState.value.situations
            ).collect { tick ->
                val etaMs = nowProvider() + (tick.remainingDurationSeconds * 1000.0).toLong()
                _uiState.update { state ->
                    state.copy(
                        vehicle = tick.telemetry,
                        currentStepIndex = tick.currentStepIndex,
                        distanceToNextManeuverMeters = tick.distanceToNextManeuverMeters,
                        remainingDistanceMeters = tick.remainingDistanceMeters,
                        remainingDurationSeconds = tick.remainingDurationSeconds,
                        etaEpochMs = etaMs,
                        activeRerouteOffer = tick.rerouteOffer ?: state.activeRerouteOffer
                    )
                }

                if (tick.arrived) {
                    _uiState.update { it.copy(isSimulating = false, isSimPaused = false) }
                    showToast("Arrived at ${itDestinationName()}")
                }
            }
        }
    }

    private fun itDestinationName(): String = _uiState.value.selectedDestination?.name ?: "destination"

    fun endNavigation() {
        stopSimulation()
        routeJob?.cancel()
        _uiState.update {
            it.copy(
                mode = AppMode.IDLE,
                cameraMode = CameraMode.OVERVIEW,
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
                isBottomSheetExpanded = false,
                vehicle = it.vehicle.copy(speedMps = 0f, isSimulated = false)
            )
        }
        _cameraCommand.value = MapCameraCommand.FocusPoint(
            point = _uiState.value.vehicle.location,
            zoom = 13.8,
            pitch = 0.0,
            bearing = 0.0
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
        val wasSimulating = _uiState.value.isSimulating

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
        if (wasSimulating) {
            startRouteSimulation(altRoute)
        }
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
            if (state.mode == AppMode.NAVIGATING && state.isSimulating) {
                startRouteSimulation(altAvoiding)
            }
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
            description = "Community report submitted live from Clearway.",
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
            val hotspots = FallbackDemoData.buildTrafficHotspots(merged)
            val reanalyzedRoutes = state.routes.map { RouteTrafficAnalyzer.analyzeRoute(it, merged) }
            state.copy(
                situations = merged,
                trafficHotspots = hotspots,
                routes = reanalyzedRoutes,
                showQuickReportSheet = false
            )
        }
        refreshOfflineStatus()
        showToast("$label reported · Live")
    }

    fun openSettings() {
        refreshOfflineStatus()
        offlineMapController.refreshStatus()
        _uiState.update { it.copy(showSettingsSheet = true) }
    }

    fun dismissSettings() {
        _uiState.update { it.copy(showSettingsSheet = false) }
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

    fun saveTomTomKey(apiKey: String) {
        val trimmed = apiKey.trim()
        updatePrefs { it.copy(tomtomApiKey = trimmed) }
        showToast(if (trimmed.isEmpty()) "Using OpenStreetMap data" else "TomTom key saved")
        refreshSituations()
    }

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
                        mode = AppMode.IDLE,
                        cameraMode = CameraMode.OVERVIEW,
                        selectedDestination = null,
                        routes = emptyList(),
                        selectedRouteId = null,
                        isRouting = false,
                        routeError = null
                    )
                }
                _cameraCommand.value = MapCameraCommand.FocusPoint(
                    point = _uiState.value.vehicle.location,
                    zoom = 13.8,
                    pitch = 0.0,
                    bearing = 0.0
                )
            }

            AppMode.SEARCH -> closeSearch()
            AppMode.NAVIGATING -> endNavigation()
            AppMode.FREE_DRIVE -> {
                stopSimulation()
                _uiState.update {
                    it.copy(
                        mode = AppMode.IDLE,
                        cameraMode = CameraMode.OVERVIEW,
                        vehicle = it.vehicle.copy(speedMps = 0f, isSimulated = false)
                    )
                }
            }

            AppMode.IDLE -> Unit
        }
    }

    fun refreshSituations() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isRefreshingSituations = true) }
            val center = _uiState.value.vehicle.location
            val apiKey = _uiState.value.prefs.tomtomApiKey
            val (fetchedSituations, _) = runCatching {
                situationsRepository.fetchSituationsAndHotspots(
                    center = center,
                    tomtomApiKey = apiKey
                )
            }.getOrElse {
                val fallback = FallbackDemoData.curatedYorkSituations(nowProvider())
                fallback to FallbackDemoData.buildTrafficHotspots(fallback)
            }

            val mergedMap = LinkedHashMap<String, RoadSituation>()
            userReportedSituations.forEach { mergedMap[it.id] = it }
            fetchedSituations.forEach { mergedMap.putIfAbsent(it.id, it) }
            val mergedList = mergedMap.values.toList()
            val mergedHotspots = FallbackDemoData.buildTrafficHotspots(mergedList)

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
        showToast(if (nextOffline) "Offline mode enabled" else "Back online · Live data")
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
            showToast("Offline · Using cached data")
        } else if (isOnline && !previous && !_uiState.value.prefs.offlineModeEnabled) {
            refreshSituations()
        }
    }

    fun cacheCurrentAreaForOffline() {
        val center = _uiState.value.vehicle.location
        val regionLabel = _uiState.value.vehicle.currentRoadName.ifBlank { "York Area" }
        showToast("Caching area for offline use")

        // Trigger MapLibre vector tile region download
        offlineMapController.downloadArea(
            regionName = regionLabel,
            center = center
        )

        offlinePrewarmJob?.cancel()
        offlinePrewarmJob = viewModelScope.launch(ioDispatcher) {
            // 1. Pre-warm curated + saved destinations into persistent place index
            val savedAsSearch = _uiState.value.savedPlaces.map { saved ->
                SearchPlace(
                    id = "saved_${saved.label.lowercase()}",
                    name = saved.label,
                    subtitle = saved.address,
                    location = saved.location,
                    category = saved.iconKey
                )
            }
            runCatching {
                geocodingRepository.prewarmPlaces(FallbackDemoData.yorkPlaces + savedAsSearch)
            }

            // 2. Refresh & persist situations and current road speed limit
            runCatching {
                situationsRepository.fetchSituationsAndHotspots(
                    center = center,
                    tomtomApiKey = _uiState.value.prefs.tomtomApiKey
                )
            }
            runCatching {
                situationsRepository.fetchRoadSpeedContext(center)
            }

            // 3. Pre-cache routes to Home & Work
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
        runCatching { offlineCache.clearAll() }
        userReportedSituations.clear()
        offlineMapController.clearOfflineMaps {
            refreshOfflineStatus()
        }
        refreshOfflineStatus()
        showToast("Offline cache cleared")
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
            lastSyncedEpochMs = runCatching { offlineCache.lastSavedAtMs() }.getOrNull()
        )
    }

    private fun updatePrefs(transform: (com.clearway.nav.domain.MapLayerPrefs) -> com.clearway.nav.domain.MapLayerPrefs) {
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
        searchJob?.cancel()
        routeJob?.cancel()
        simJob?.cancel()
        gpsJob?.cancel()
        speedLimitJob?.cancel()
        toastJob?.cancel()
        refreshJob?.cancel()
        connectivityJob?.cancel()
        mapProgressJob?.cancel()
        offlinePrewarmJob?.cancel()
        super.onCleared()
    }
}
