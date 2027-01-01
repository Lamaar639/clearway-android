package com.clearway.nav.auto

import android.content.Intent
import android.graphics.Rect
import androidx.car.app.AppManager
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.clearway.nav.ClearwayApp
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.map.CarMapSurfaceRenderer
import com.clearway.nav.viewmodel.NavViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Android Auto session owning the lifecycle-bound state collection, [CarMapSurfaceRenderer],
 * [NavigationManager] trip updates, and Car API 5+ reroute alerts.
 */
class ClearwayCarSession : Session() {

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val navViewModel: NavViewModel by lazy {
        (carContext.applicationContext as ClearwayApp).sharedNavViewModel
    }

    private val surfaceRenderer: CarMapSurfaceRenderer by lazy {
        CarMapSurfaceRenderer(carContext) {
            navViewModel.onUserMapInteraction()
        }
    }

    private var navigationManager: NavigationManager? = null
    private var appManager: AppManager? = null
    private var screenManager: ScreenManager? = null

    private var isNavigatingReported = false
    private var isInPanMode = false
    private var lastDisplayedRerouteId: String? = null
    private var lastDisplayedAlertId: Int? = null
    private var lastInvalidatedSnapshot: InvalidationSnapshot? = null
    private var lastNavRefreshMs: Long = 0L
    private var lastTripUpdateMs: Long = 0L

    private data class InvalidationSnapshot(
        val mode: AppMode,
        val cameraModeName: String,
        val selectedRouteId: String?,
        val routesCount: Int,
        val isRouting: Boolean,
        val isSearching: Boolean,
        val currentStepIndex: Int,
        val situationsCount: Int,
        val showTrafficGlow: Boolean,
        val showRoadworks: Boolean,
        val distanceUnitName: String,
        val activeRerouteId: String?,
        val isSimulating: Boolean
    )

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            val surface = surfaceContainer.surface ?: return
            surfaceRenderer.onSurfaceAvailable(
                surface = surface,
                width = surfaceContainer.width,
                height = surfaceContainer.height,
                dpi = surfaceContainer.dpi
            )
            surfaceRenderer.renderState(navViewModel.uiState.value)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            surfaceRenderer.onSurfaceDestroyed()
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            surfaceRenderer.onVisibleAreaChanged(visibleArea)
        }

        override fun onStableAreaChanged(stableArea: Rect) {
            surfaceRenderer.onStableAreaChanged(stableArea)
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            surfaceRenderer.scrollBy(distanceX, distanceY)
        }

        override fun onFling(velocityX: Float, velocityY: Float) {
            surfaceRenderer.fling(velocityX, velocityY)
        }

        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            surfaceRenderer.scaleBy(focusX, focusY, scaleFactor)
        }

        override fun onClick(x: Float, y: Float) {
            val state = navViewModel.uiState.value
            surfaceRenderer.handleMapClick(
                x = x,
                y = y,
                situations = state.situations,
                onSituationTapped = { situation ->
                    navViewModel.onSituationClicked(situation)
                    val delayTag = if (situation.delayMinutes > 0) " (+${situation.delayMinutes} min)" else ""
                    CarToast.makeText(carContext, "${situation.title}$delayTag", CarToast.LENGTH_SHORT).show()
                },
                onAlternateRouteTapped = { routeId ->
                    navViewModel.selectRoute(routeId)
                    invalidateTopScreen()
                }
            )
        }
    }

    private val navigationManagerCallback = object : NavigationManagerCallback {
        override fun onStopNavigation() {
            navViewModel.endNavigation()
        }

        override fun onAutoDriveEnabled() {
            // Optional desktop head unit auto-drive hook
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        appManager = carContext.getCarService(AppManager::class.java)
        navigationManager = carContext.getCarService(NavigationManager::class.java)
        screenManager = carContext.getCarService(ScreenManager::class.java)

        appManager?.setSurfaceCallback(surfaceCallback)
        navigationManager?.setNavigationManagerCallback(navigationManagerCallback)

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                cleanup()
            }
        })

        observeState()
        observeCameraCommands()

        return ClearwayCarMapScreen(carContext, this)
    }

    fun isPanModeActive(): Boolean = isInPanMode

    fun onPanModeChanged(inPanMode: Boolean) {
        isInPanMode = inPanMode
        if (inPanMode) {
            navViewModel.onUserMapInteraction()
        }
        invalidateTopScreen()
    }

    fun zoomIn() {
        surfaceRenderer.zoomStep(1.0)
    }

    fun zoomOut() {
        surfaceRenderer.zoomStep(-1.0)
    }

    fun recenterOrOverview() {
        navViewModel.onRecenterOrOverviewClick()
    }

    fun acceptReroute() {
        dismissActiveAlertIfSupported()
        navViewModel.acceptRerouteOffer()
        invalidateTopScreen()
    }

    fun dismissReroute() {
        dismissActiveAlertIfSupported()
        navViewModel.dismissRerouteOffer()
        invalidateTopScreen()
    }

    private fun observeState() {
        sessionScope.launch {
            navViewModel.uiState.collectLatest { state ->
                surfaceRenderer.renderState(state)
                syncNavigationManager(state)
                syncRerouteAlert(state)
                maybeInvalidateTopScreen(state)
            }
        }
    }

    private fun observeCameraCommands() {
        sessionScope.launch {
            navViewModel.cameraCommand.collect { command ->
                if (command != null) {
                    surfaceRenderer.executeCameraCommand(command)
                    navViewModel.consumeCameraCommand()
                }
            }
        }
    }

    private fun syncNavigationManager(state: NavUiState) {
        val manager = navigationManager ?: return
        val shouldNavigate = state.mode == AppMode.NAVIGATING && state.activeRoute != null

        if (shouldNavigate && !isNavigatingReported) {
            isNavigatingReported = true
            lastTripUpdateMs = 0L
            runCatching { manager.navigationStarted() }
        } else if (!shouldNavigate && isNavigatingReported) {
            isNavigatingReported = false
            lastTripUpdateMs = 0L
            dismissActiveAlertIfSupported()
            runCatching { manager.navigationEnded() }
        }

        if (shouldNavigate) {
            val nowMs = System.currentTimeMillis()
            val stepChanged = lastInvalidatedSnapshot?.currentStepIndex != state.currentStepIndex
            val routeChanged = lastInvalidatedSnapshot?.selectedRouteId != state.selectedRouteId
            if (stepChanged || routeChanged || nowMs - lastTripUpdateMs >= TRIP_UPDATE_INTERVAL_MS) {
                lastTripUpdateMs = nowMs
                val trip = CarTemplateMapper.buildTrip(state, nowMs)
                runCatching { manager.updateTrip(trip) }
            }
        }
    }

    private fun syncRerouteAlert(state: NavUiState) {
        val offer = state.activeRerouteOffer
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_5) {
            return
        }

        if (offer == null) {
            if (lastDisplayedRerouteId != null) {
                dismissActiveAlertIfSupported()
            }
            return
        }

        if (offer.id == lastDisplayedRerouteId) return

        dismissActiveAlertIfSupported()
        val alert = CarTemplateMapper.buildRerouteAlert(
            offer = offer,
            onAccept = { acceptReroute() },
            onDismiss = { dismissReroute() }
        )
        lastDisplayedRerouteId = offer.id
        lastDisplayedAlertId = alert.id
        runCatching { appManager?.showAlert(alert) }
    }

    private fun dismissActiveAlertIfSupported() {
        val alertId = lastDisplayedAlertId
        lastDisplayedRerouteId = null
        lastDisplayedAlertId = null
        if (alertId != null && carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5) {
            runCatching { appManager?.dismissAlert(alertId) }
        }
    }

    private fun maybeInvalidateTopScreen(state: NavUiState) {
        val snapshot = InvalidationSnapshot(
            mode = state.mode,
            cameraModeName = state.cameraMode.name,
            selectedRouteId = state.selectedRouteId,
            routesCount = state.routes.size,
            isRouting = state.isRouting,
            isSearching = state.isSearching,
            currentStepIndex = state.currentStepIndex,
            situationsCount = state.situations.size,
            showTrafficGlow = state.prefs.showTrafficGlow,
            showRoadworks = state.prefs.showRoadworks,
            distanceUnitName = state.prefs.distanceUnit.name,
            activeRerouteId = state.activeRerouteOffer?.id,
            isSimulating = state.isSimulating
        )

        val nowMs = System.currentTimeMillis()
        val discreteChanged = snapshot != lastInvalidatedSnapshot
        val activeNavPeriodicTick = state.mode == AppMode.NAVIGATING &&
            nowMs - lastNavRefreshMs >= NAV_INVALIDATE_INTERVAL_MS

        if (discreteChanged || activeNavPeriodicTick) {
            lastInvalidatedSnapshot = snapshot
            if (state.mode == AppMode.NAVIGATING) {
                lastNavRefreshMs = nowMs
            }
            invalidateTopScreen()
        }
    }

    fun invalidateTopScreen() {
        runCatching { screenManager?.top?.invalidate() }
    }

    private fun cleanup() {
        dismissActiveAlertIfSupported()
        if (isNavigatingReported) {
            isNavigatingReported = false
            runCatching { navigationManager?.navigationEnded() }
        }
        runCatching { navigationManager?.clearNavigationManagerCallback() }
        runCatching { appManager?.setSurfaceCallback(null) }
        surfaceRenderer.onSurfaceDestroyed()
        sessionScope.cancel()
    }

    companion object {
        private const val NAV_INVALIDATE_INTERVAL_MS = 1_000L
        private const val TRIP_UPDATE_INTERVAL_MS = 1_000L
    }
}
