package com.clearway.nav

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clearway.nav.data.CustomDriverIconStore
import com.clearway.nav.data.TripExporter
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.map.ClearwayMapView
import com.clearway.nav.ui.hud.CurrentRoadPill
import com.clearway.nav.ui.hud.FloatingMapControls
import com.clearway.nav.ui.hud.MilestoneCelebrationOverlay
import com.clearway.nav.ui.hud.QuickReportSheet
import com.clearway.nav.ui.hud.SituationAlertCard
import com.clearway.nav.ui.hud.SituationDetailPill
import com.clearway.nav.ui.hud.TopMapBar
import com.clearway.nav.ui.hud.TripPointInspectorCard
import com.clearway.nav.ui.hud.TurnByTurnBanner
import com.clearway.nav.ui.sheets.BottomDockSheet
import com.clearway.nav.ui.sheets.DriverProfileSheet
import com.clearway.nav.ui.sheets.SearchOverlay
import com.clearway.nav.ui.sheets.SettingsLayerSheet
import com.clearway.nav.ui.sheets.TripHistorySheet
import com.clearway.nav.ui.sheets.TripReviewDock
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayTheme
import com.clearway.nav.viewmodel.NavViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        val appContext = applicationContext
        val activityContext: Context = this
        val navViewModel = (application as ClearwayApp).sharedNavViewModel

        setContent {
            ClearwayTheme {
                val uiState by navViewModel.uiState.collectAsStateWithLifecycle()
                val cameraCommand by navViewModel.cameraCommand.collectAsStateWithLifecycle()
                val editingPlaceKey by navViewModel.settingsEditingPlaceKey.collectAsStateWithLifecycle()
                val coroutineScope = rememberCoroutineScope()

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

                // Request fine/coarse location permissions cleanly
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    navViewModel.onLocationPermissionChanged(granted)
                }

                // Gallery image picker for importing a custom driver puck icon
                val iconPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.GetContent()
                ) { uri ->
                    if (uri != null) {
                        coroutineScope.launch {
                            val importedPath = withContext(Dispatchers.IO) {
                                CustomDriverIconStore.importFromUri(appContext, uri)
                            }
                            if (!importedPath.isNullOrBlank()) {
                                navViewModel.onCustomDriverIconImported(importedPath)
                            } else {
                                Toast.makeText(
                                    appContext,
                                    "Could not import selected image",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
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

                BackHandler(
                    enabled = uiState.showTripHistorySheet ||
                        uiState.showDriverProfileSheet ||
                        uiState.showSettingsSheet ||
                        uiState.showQuickReportSheet ||
                        uiState.selectedSituation != null ||
                        uiState.mode == AppMode.TRIP_REVIEW ||
                        uiState.mode == AppMode.SEARCH ||
                        uiState.mode == AppMode.ROUTE_PREVIEW ||
                        uiState.mode == AppMode.NAVIGATING ||
                        uiState.isBottomSheetExpanded
                ) {
                    when {
                        uiState.showTripHistorySheet -> navViewModel.dismissTripHistory()
                        uiState.showDriverProfileSheet -> navViewModel.dismissDriverProfile()
                        uiState.showSettingsSheet -> navViewModel.dismissSettings()
                        uiState.showQuickReportSheet -> navViewModel.dismissQuickReport()
                        uiState.selectedSituation != null -> navViewModel.dismissSituationDetail()
                        uiState.mode == AppMode.TRIP_REVIEW -> navViewModel.closeTripReview()
                        uiState.mode == AppMode.SEARCH -> navViewModel.closeSearch()
                        uiState.isBottomSheetExpanded -> navViewModel.setBottomSheetExpanded(false)
                        uiState.mode == AppMode.ROUTE_PREVIEW -> navViewModel.onBackClick()
                        uiState.mode == AppMode.NAVIGATING -> navViewModel.endNavigation()
                    }
                }

                fun launchTripExport(
                    trip: RecordedTrip,
                    mimeType: String,
                    chooserTitle: String,
                    writer: () -> File
                ) {
                    coroutineScope.launch {
                        val exported = withContext(Dispatchers.IO) {
                            runCatching { writer() }.getOrNull()
                        }
                        if (exported != null && exported.exists()) {
                            shareExportedFile(
                                context = activityContext,
                                file = exported,
                                mimeType = mimeType,
                                chooserTitle = chooserTitle
                            )
                        } else {
                            Toast.makeText(
                                appContext,
                                "Could not export trip report",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }

                ClearwayRootScreen(
                    uiState = uiState,
                    cameraCommand = cameraCommand,
                    editingPlaceKey = editingPlaceKey,
                    viewModel = navViewModel,
                    onImportCustomIcon = { iconPickerLauncher.launch("image/*") },
                    onClearCustomIcon = {
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                CustomDriverIconStore.clearCustomIcon(appContext)
                            }
                            navViewModel.clearCustomDriverIcon()
                        }
                    },
                    onExportTripPdf = { trip, unit ->
                        launchTripExport(trip, "application/pdf", "Share Trip Report (PDF)") {
                            TripExporter.writePdfFile(appContext, trip, unit)
                        }
                    },
                    onExportTripGpx = { trip ->
                        launchTripExport(trip, "application/gpx+xml", "Share Trip Track (GPX)") {
                            TripExporter.writeGpxFile(appContext, trip)
                        }
                    },
                    onExportTripCsv = { trip ->
                        launchTripExport(trip, "text/csv", "Share Trip Data (CSV)") {
                            TripExporter.writeCsvFile(appContext, trip)
                        }
                    }
                )
            }
        }
    }
}

private fun shareExportedFile(
    context: Context,
    file: File,
    mimeType: String,
    chooserTitle: String
) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun ClearwayRootScreen(
    uiState: NavUiState,
    cameraCommand: MapCameraCommand?,
    editingPlaceKey: String?,
    viewModel: NavViewModel,
    onImportCustomIcon: () -> Unit,
    onClearCustomIcon: () -> Unit,
    onExportTripPdf: (RecordedTrip, DistanceUnit) -> Unit,
    onExportTripGpx: (RecordedTrip) -> Unit,
    onExportTripCsv: (RecordedTrip) -> Unit
) {
    val driverRank = remember(uiState.drivingStats) { viewModel.getDriverRank() }
    val achievementProgress = remember(uiState.drivingStats) { viewModel.getAchievementProgress() }
    val unlockedCount = remember(achievementProgress) { achievementProgress.count { it.isUnlocked } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ClearwayColors.ObsidianSurface)
    ) {
        // Full-bleed MapLibre surface supporting all 5 themes, custom icons, trails & trip review
        ClearwayMapView(
            uiState = uiState,
            cameraCommand = cameraCommand,
            onCameraCommandConsumed = viewModel::consumeCameraCommand,
            onUserMapInteraction = viewModel::onUserMapInteraction,
            onSituationClicked = viewModel::onSituationClicked,
            onAlternateRouteClicked = viewModel::selectRoute,
            onMapLongPressed = viewModel::onMapLongPressed,
            onTripMapTapped = viewModel::onTripMapTapped,
            onTripPauseTapped = viewModel::onTripPauseTapped,
            modifier = Modifier.fillMaxSize()
        )

        // Zero-overlap vertical HUD layout: Top slot -> Middle viewport -> Bottom stack
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Top slot
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                when (uiState.mode) {
                    AppMode.NAVIGATING -> {
                        TurnByTurnBanner(
                            uiState = uiState,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AppMode.SEARCH -> Unit

                    else -> {
                        TopMapBar(
                            uiState = uiState,
                            onBackClick = viewModel::onBackClick,
                            onCalmToggleClick = viewModel::toggleCalmMode,
                            onSearchClick = viewModel::openSearch,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 2. Middle viewport strictly bounded between top bar and bottom stack
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                FloatingMapControls(
                    uiState = uiState,
                    onIncidentRadarClick = viewModel::onIncidentRadarClick,
                    onReportClick = viewModel::openQuickReport,
                    onTrafficToggleClick = viewModel::toggleTrafficGlow,
                    onRecenterOrOverviewClick = viewModel::onRecenterOrOverviewClick,
                    onQuickNavigatePillClick = viewModel::onRecenterOrOverviewClick,
                    modifier = Modifier.fillMaxSize()
                )

                // Celebratory milestone burst overlay (non-blocking, zero overlap with top bar / dock)
                MilestoneCelebrationOverlay(
                    celebration = uiState.activeMilestone,
                    mapTheme = uiState.prefs.mapTheme,
                    onDismiss = viewModel::dismissActiveMilestone,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }

            // 3. Bottom stack
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val reviewTrip = uiState.reviewTrip
                if (uiState.mode == AppMode.TRIP_REVIEW && reviewTrip != null) {
                    TripPointInspectorCard(
                        trip = reviewTrip,
                        pointIndex = uiState.inspectedTripPointIndex,
                        pause = uiState.inspectedTripPause,
                        unit = uiState.prefs.distanceUnit,
                        onDismiss = viewModel::dismissTripInspector,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    )

                    TripReviewDock(
                        trip = reviewTrip,
                        unit = uiState.prefs.distanceUnit,
                        inspectedPointIndex = uiState.inspectedTripPointIndex,
                        selectedLegIndex = uiState.selectedTripLegIndex,
                        onScrubPoint = viewModel::scrubTripPoint,
                        onSelectLeg = viewModel::selectTripLeg,
                        onSelectPause = { pause -> viewModel.onTripPauseTapped(pause.id) },
                        onExportPdf = { onExportTripPdf(reviewTrip, uiState.prefs.distanceUnit) },
                        onExportGpx = { onExportTripGpx(reviewTrip) },
                        onExportCsv = { onExportTripCsv(reviewTrip) }
                    )
                } else {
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
                            uiState.vehicle.currentRoadName.isNotBlank() &&
                            uiState.selectedSituation == null &&
                            uiState.activeRerouteOffer == null &&
                            !uiState.isBottomSheetExpanded,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )

                    if (uiState.mode != AppMode.SEARCH) {
                        BottomDockSheet(
                            uiState = uiState,
                            driverLevel = driverRank.level,
                            onSettingsClick = viewModel::openSettings,
                            onToggleExpand = viewModel::toggleBottomSheetExpanded,
                            onSetExpanded = viewModel::setBottomSheetExpanded,
                            onRefreshSituations = viewModel::refreshSituations,
                            onSituationClick = viewModel::onSituationClicked,
                            onSelectRoute = viewModel::selectRoute,
                            onStartNavigation = viewModel::startNavigation,
                            onRetryRoute = viewModel::retryRoute,
                            onEndNavigation = viewModel::endNavigation,
                            onOpenDriverProfile = viewModel::openDriverProfile,
                            onOpenTripHistory = viewModel::openTripHistory
                        )
                    }
                }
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
            onQueryChange = viewModel::onSearchQueryChanged,
            onClose = viewModel::closeSearch,
            onSelectPlace = viewModel::selectDestination,
            onSelectSavedPlace = viewModel::selectSavedPlace,
            onConfigureSavedPlace = viewModel::openSettingsForSavedPlace
        )

        // Car-safe Quick Report sheet
        QuickReportSheet(
            visible = uiState.showQuickReportSheet,
            onDismiss = viewModel::dismissQuickReport,
            onSubmitReport = viewModel::submitUserReport,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // Settings modal bottom sheet (Saved Places, Map & HUD, Theme/Icon/Trails, Garage, Offline Maps)
        SettingsLayerSheet(
            visible = uiState.showSettingsSheet,
            prefs = uiState.prefs,
            offlineStatus = uiState.offlineStatus,
            savedPlaces = uiState.savedPlaces,
            initialEditingPlaceKey = editingPlaceKey,
            driverRank = driverRank,
            unlockedAchievementsCount = unlockedCount,
            totalAchievementsCount = achievementProgress.size,
            onDismiss = viewModel::dismissSettings,
            onOpenDriverProfile = viewModel::openDriverProfile,
            onSelectMapTheme = viewModel::setMapTheme,
            onSelectDriverIcon = viewModel::setDriverIconStyle,
            onImportCustomIcon = onImportCustomIcon,
            onSelectTrailStyle = viewModel::setDriverTrailStyle,
            onToggleMilestoneEffects = viewModel::toggleMilestoneEffects,
            onToggleTrafficGlow = viewModel::toggleTrafficGlow,
            onToggleRoadworks = viewModel::toggleRoadworks,
            onToggleSpeedLimit = viewModel::toggleSpeedLimit,
            onSelectSpeedWarningThreshold = viewModel::setSpeedWarningThreshold,
            onToggleCalmMode = viewModel::toggleCalmMode,
            onToggleOfflineMode = viewModel::toggleOfflineMode,
            onCacheAreaForOffline = viewModel::cacheCurrentAreaForOffline,
            onClearOfflineCache = viewModel::clearOfflineCache,
            onSelectDistanceUnit = viewModel::setDistanceUnit,
            onSaveHomeOrWork = viewModel::saveHomeOrWork,
            onUseCurrentLocationForPlace = viewModel::saveCurrentLocationAs,
            onClearSavedPlace = viewModel::clearSavedPlace,
            onSearchAddressForSettings = viewModel::searchPlacesForAuto
        )

        // Driver Garage & Milestones modal bottom sheet
        DriverProfileSheet(
            visible = uiState.showDriverProfileSheet,
            prefs = uiState.prefs,
            stats = uiState.drivingStats,
            rank = driverRank,
            achievements = achievementProgress,
            onDismiss = viewModel::dismissDriverProfile,
            onSelectTheme = viewModel::setMapTheme,
            onSelectDriverIcon = viewModel::setDriverIconStyle,
            onImportCustomIcon = onImportCustomIcon,
            onClearCustomIcon = onClearCustomIcon,
            onSelectTrailStyle = viewModel::setDriverTrailStyle,
            onPreviewMilestoneEffect = viewModel::previewMilestoneEffect,
            onOpenTripHistory = viewModel::openTripHistory
        )

        // Recorded Trip History modal bottom sheet
        TripHistorySheet(
            visible = uiState.showTripHistorySheet,
            isRecordingTrip = uiState.isRecordingTrip,
            trips = uiState.recordedTrips,
            unit = uiState.prefs.distanceUnit,
            onDismiss = viewModel::dismissTripHistory,
            onSaveTripNow = viewModel::saveCurrentTripNow,
            onSelectTrip = viewModel::openTripReview,
            onDeleteTrip = viewModel::deleteRecordedTrip
        )
    }
}
