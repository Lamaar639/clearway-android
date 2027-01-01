package com.clearway.nav

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clearway.nav.data.FallbackDemoData
import com.clearway.nav.domain.AppMode
import com.clearway.nav.map.ClearwayMapView
import com.clearway.nav.ui.hud.CurrentRoadPill
import com.clearway.nav.ui.hud.FloatingMapControls
import com.clearway.nav.ui.hud.QuickReportSheet
import com.clearway.nav.ui.hud.SituationAlertCard
import com.clearway.nav.ui.hud.SituationDetailPill
import com.clearway.nav.ui.hud.TurnByTurnBanner
import com.clearway.nav.ui.sheets.BottomDockSheet
import com.clearway.nav.ui.sheets.SearchOverlay
import com.clearway.nav.ui.sheets.SettingsLayerSheet
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayTheme
import com.clearway.nav.viewmodel.NavViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val appContext = applicationContext
        val navViewModel = (application as ClearwayApp).sharedNavViewModel

        setContent {
            ClearwayTheme {
                val uiState by navViewModel.uiState.collectAsStateWithLifecycle()
                val cameraCommand by navViewModel.cameraCommand.collectAsStateWithLifecycle()

                // Keep screen awake while actively driving or navigating
                val keepScreenOn = uiState.mode == AppMode.FREE_DRIVE || uiState.mode == AppMode.NAVIGATING
                DisposableEffect(keepScreenOn) {
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                // Gracefully request location permissions without blocking demo/simulation
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    navViewModel.onLocationPermissionChanged(granted)
                }

                LaunchedEffect(Unit) {
                    val fineGranted = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarseGranted = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED

                    if (fineGranted || coarseGranted) {
                        navViewModel.onLocationPermissionChanged(true)
                    } else {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                }

                // Hardware/gesture back handling matched to Clearway mode stack
                BackHandler(
                    enabled = uiState.showSettingsSheet ||
                        uiState.showQuickReportSheet ||
                        uiState.selectedSituation != null ||
                        uiState.mode == AppMode.SEARCH ||
                        uiState.mode == AppMode.ROUTE_PREVIEW ||
                        uiState.mode == AppMode.NAVIGATING ||
                        uiState.isBottomSheetExpanded
                ) {
                    when {
                        uiState.showSettingsSheet -> navViewModel.dismissSettings()
                        uiState.showQuickReportSheet -> navViewModel.dismissQuickReport()
                        uiState.selectedSituation != null -> navViewModel.dismissSituationDetail()
                        uiState.mode == AppMode.SEARCH -> navViewModel.closeSearch()
                        uiState.isBottomSheetExpanded -> navViewModel.setBottomSheetExpanded(false)
                        uiState.mode == AppMode.ROUTE_PREVIEW -> navViewModel.onBackClick()
                        uiState.mode == AppMode.NAVIGATING -> navViewModel.endNavigation()
                    }
                }

                ClearwayRootScreen(
                    uiState = uiState,
                    cameraCommand = cameraCommand,
                    viewModel = navViewModel
                )
            }
        }
    }
}

@Composable
private fun ClearwayRootScreen(
    uiState: com.clearway.nav.domain.NavUiState,
    cameraCommand: com.clearway.nav.domain.MapCameraCommand?,
    viewModel: NavViewModel
) {
    val bottomDockReservedPadding = when {
        uiState.mode == AppMode.ROUTE_PREVIEW -> 290.dp
        uiState.mode == AppMode.NAVIGATING && uiState.isSimulating -> 132.dp
        uiState.mode == AppMode.NAVIGATING -> 96.dp
        else -> 82.dp
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClearwayColors.ObsidianSurface)
    ) {
        // Full-bleed dark MapLibre surface
        ClearwayMapView(
            uiState = uiState,
            cameraCommand = cameraCommand,
            onCameraCommandConsumed = viewModel::consumeCameraCommand,
            onUserMapInteraction = viewModel::onUserMapInteraction,
            onSituationClicked = viewModel::onSituationClicked,
            onAlternateRouteClicked = viewModel::selectRoute,
            onMapLongPressed = viewModel::onMapLongPressed,
            modifier = Modifier.fillMaxSize()
        )

        // Floating HUD controls (top row, left speed limit & shield, right action stack, center GO/recenter)
        FloatingMapControls(
            uiState = uiState,
            onHomeClick = viewModel::selectHome,
            onBackClick = viewModel::onBackClick,
            onCalmToggleClick = viewModel::toggleCalmMode,
            onSearchClick = viewModel::openSearch,
            onIncidentRadarClick = viewModel::onIncidentRadarClick,
            onReportClick = viewModel::openQuickReport,
            onTrafficToggleClick = viewModel::toggleTrafficGlow,
            onRecenterOrOverviewClick = viewModel::onRecenterOrOverviewClick,
            onGoFreeDriveClick = viewModel::goFreeDrive,
            onQuickNavigatePillClick = viewModel::onRecenterOrOverviewClick,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = bottomDockReservedPadding)
        )

        // Turn-by-turn navigation banner pinned to the top edge in NAVIGATING mode
        TurnByTurnBanner(
            uiState = uiState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
        )

        // Bottom overlay stack: Reroute offer / Situation detail pill / Current road pill + Obsidian bottom dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val activeOffer = uiState.activeRerouteOffer
            val selectedSit = uiState.selectedSituation

            AnimatedVisibility(
                visible = activeOffer != null && uiState.mode == AppMode.NAVIGATING,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                if (activeOffer != null) {
                    SituationAlertCard(
                        offer = activeOffer,
                        onAcceptReroute = viewModel::acceptRerouteOffer,
                        onDismiss = viewModel::dismissRerouteOffer,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            AnimatedVisibility(
                visible = selectedSit != null && uiState.mode != AppMode.SEARCH,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                if (selectedSit != null) {
                    SituationDetailPill(
                        situation = selectedSit,
                        unit = uiState.prefs.distanceUnit,
                        onDismiss = viewModel::dismissSituationDetail,
                        onAvoidOrNavigate = viewModel::onAvoidOrNavigateSituation,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            CurrentRoadPill(
                roadName = uiState.vehicle.currentRoadName,
                speedMps = uiState.vehicle.speedMps,
                unit = uiState.prefs.distanceUnit,
                visible = (uiState.mode == AppMode.FREE_DRIVE || uiState.mode == AppMode.NAVIGATING) &&
                    uiState.selectedSituation == null &&
                    uiState.activeRerouteOffer == null &&
                    !uiState.isBottomSheetExpanded,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            Spacer(modifier = Modifier.height(2.dp))

            if (uiState.mode != AppMode.SEARCH) {
                BottomDockSheet(
                    uiState = uiState,
                    onSettingsClick = viewModel::openSettings,
                    onToggleExpand = viewModel::toggleBottomSheetExpanded,
                    onSetExpanded = viewModel::setBottomSheetExpanded,
                    onRefreshSituations = viewModel::refreshSituations,
                    onSituationClick = viewModel::onSituationClicked,
                    onToggleSimulateFreeDrive = viewModel::toggleSimulateFreeDrive,
                    onSelectRoute = viewModel::selectRoute,
                    onStartNavigation = { viewModel.startNavigation(simulate = false) },
                    onSimulateRouteNavigation = { viewModel.startNavigation(simulate = true) },
                    onEndNavigation = viewModel::endNavigation,
                    onToggleSimPause = viewModel::toggleSimPause,
                    onCycleSimSpeed = viewModel::setSimSpeedMultiplier
                )
            }
        }

        // Full-screen dark Search overlay
        SearchOverlay(
            visible = uiState.mode == AppMode.SEARCH,
            query = uiState.searchQuery,
            isSearching = uiState.isSearching,
            searchResults = uiState.searchResults,
            savedPlaces = uiState.savedPlaces,
            recentPlaces = uiState.recentPlaces,
            quickDestinations = FallbackDemoData.yorkPlaces,
            onQueryChange = viewModel::onSearchQueryChanged,
            onClose = viewModel::closeSearch,
            onSelectPlace = viewModel::selectDestination,
            onSelectSavedPlace = viewModel::selectSavedPlace
        )

        // Car-safe Quick Report sheet
        QuickReportSheet(
            visible = uiState.showQuickReportSheet,
            onDismiss = viewModel::dismissQuickReport,
            onSubmitReport = viewModel::submitUserReport,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // Minimalist Map Layers & Settings modal bottom sheet
        SettingsLayerSheet(
            visible = uiState.showSettingsSheet,
            prefs = uiState.prefs,
            offlineStatus = uiState.offlineStatus,
            onDismiss = viewModel::dismissSettings,
            onToggleTrafficGlow = viewModel::toggleTrafficGlow,
            onToggleRoadworks = viewModel::toggleRoadworks,
            onToggleSpeedLimit = viewModel::toggleSpeedLimit,
            onSelectSpeedWarningThreshold = viewModel::setSpeedWarningThreshold,
            onToggleCalmMode = viewModel::toggleCalmMode,
            onToggleOfflineMode = viewModel::toggleOfflineMode,
            onCacheAreaForOffline = viewModel::cacheCurrentAreaForOffline,
            onClearOfflineCache = viewModel::clearOfflineCache,
            onSelectDistanceUnit = viewModel::setDistanceUnit,
            onSelectSimulationSpeed = viewModel::setSimSpeedMultiplier,
            onSaveTomTomKey = viewModel::saveTomTomKey
        )
    }
}
