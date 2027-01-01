package com.clearway.nav.map

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.NavUiState
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private const val FOLLOW_LOCK_TRANSITION_MS = 560L

@Composable
fun ClearwayMapView(
    uiState: NavUiState,
    cameraCommand: MapCameraCommand?,
    onCameraCommandConsumed: () -> Unit,
    onUserMapInteraction: () -> Unit,
    onSituationClicked: (RoadSituation) -> Unit,
    onAlternateRouteClicked: (String) -> Unit,
    onMapLongPressed: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier,
    onTripMapTapped: (GeoPoint) -> Unit = {},
    onTripPauseTapped: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Keep latest state & callbacks accessible from imperative MapLibre listeners
    val latestState by rememberUpdatedState(uiState)
    val latestOnCameraCommandConsumed by rememberUpdatedState(onCameraCommandConsumed)
    val latestOnUserMapInteraction by rememberUpdatedState(onUserMapInteraction)
    val latestOnSituationClicked by rememberUpdatedState(onSituationClicked)
    val latestOnAlternateRouteClicked by rememberUpdatedState(onAlternateRouteClicked)
    val latestOnMapLongPressed by rememberUpdatedState(onMapLongPressed)
    val latestOnTripMapTapped by rememberUpdatedState(onTripMapTapped)
    val latestOnTripPauseTapped by rememberUpdatedState(onTripPauseTapped)

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var isStyleReady by remember { mutableStateOf(false) }
    var currentStyleTheme by remember { mutableStateOf<MapTheme?>(null) }
    val loadingStyleTheme = remember { arrayOfNulls<MapTheme>(1) }

    // Guard against cancelling the smooth 520ms FollowVehicle lock-on animation with moveCamera ticks
    val followLockUntilMs = remember { longArrayOf(0L) }
    val isMapDestroyed = remember { booleanArrayOf(false) }

    val choreographer = remember(context) { MapCameraChoreographer(context) }

    val mapView = remember(context) {
        // Defensive init in case MapLibre was not yet initialized (e.g. Compose preview or tests)
        runCatching { MapLibre.getInstance(context.applicationContext) }
        MapView(context).apply {
            onCreate(null)
        }
    }

    val layersController = remember(context, mapView) {
        MapLayersController(
            context = context,
            onPuckFrame = { location, bearing, speedMps ->
                if (isMapDestroyed[0]) return@MapLayersController
                val map = mapInstance ?: return@MapLayersController
                val state = latestState
                val shouldFollow = state.cameraMode == CameraMode.FOLLOW_HEADING &&
                    (state.mode == AppMode.FREE_DRIVE || state.mode == AppMode.NAVIGATING)
                if (shouldFollow && SystemClock.uptimeMillis() >= followLockUntilMs[0]) {
                    choreographer.trackVehicleFrame(
                        map = map,
                        location = location,
                        bearingDegrees = bearing,
                        speedMps = speedMps,
                        activeNav = state.mode == AppMode.NAVIGATING,
                        viewportHeightPx = mapView.height
                    )
                }
            }
        )
    }

    // Wire MapView lifecycle + low-memory callbacks + clean teardown
    DisposableEffect(lifecycleOwner, mapView, layersController) {
        fun destroyOnce() {
            if (!isMapDestroyed[0]) {
                isMapDestroyed[0] = true
                layersController.dispose()
                runCatching { mapView.onPause() }
                runCatching { mapView.onStop() }
                runCatching { mapView.onDestroy() }
                mapInstance = null
                isStyleReady = false
                currentStyleTheme = null
                loadingStyleTheme[0] = null
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            if (isMapDestroyed[0]) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> destroyOnce()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val memoryCallbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                if (!isMapDestroyed[0]) mapView.onLowMemory()
            }
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (!isMapDestroyed[0] && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                    mapView.onLowMemory()
                }
            }
        }
        context.applicationContext.registerComponentCallbacks(memoryCallbacks)

        // Sync initial lifecycle state if already started/resumed
        when {
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> {
                mapView.onStart()
                mapView.onResume()
            }
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> {
                mapView.onStart()
            }
        }

        onDispose {
            context.applicationContext.unregisterComponentCallbacks(memoryCallbacks)
            lifecycleOwner.lifecycle.removeObserver(observer)
            destroyOnce()
        }
    }

    // Initialize MapLibreMap once, load dark style, configure chrome & gesture/click listeners
    DisposableEffect(mapView) {
        mapView.getMapAsync { map ->
            if (isMapDestroyed[0]) return@getMapAsync
            mapInstance = map

            // Clean uncluttered chrome matching Clearway's sleek dark cockpit
            map.uiSettings.apply {
                isCompassEnabled = false
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = true
                isZoomGesturesEnabled = true
                isScrollGesturesEnabled = true
                isLogoEnabled = false
                isAttributionEnabled = false
            }

            // Set initial camera directly over the vehicle (York UK default) before style finishes loading
            val startLoc = latestState.vehicle.location
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(startLoc.lat, startLoc.lon))
                .zoom(13.2)
                .tilt(0.0)
                .bearing(0.0)
                .build()

            // Release follow mode seamlessly whenever the user drags/pinches/rotates
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    followLockUntilMs[0] = 0L
                    latestOnUserMapInteraction()
                }
            }

            // Feature inspection: trip review taps first when reviewing a recorded trip,
            // otherwise situations/delay pills then tappable alternative routes
            map.addOnMapClickListener { latLng ->
                val screenPoint = map.projection.toScreenLocation(latLng)

                if (latestState.mode == AppMode.TRIP_REVIEW) {
                    val pauseId = layersController.queryTripPauseIdAt(map, screenPoint)
                    if (pauseId != null) {
                        latestOnTripPauseTapped(pauseId)
                        return@addOnMapClickListener true
                    }
                    latestOnTripMapTapped(GeoPoint(latLng.latitude, latLng.longitude))
                    return@addOnMapClickListener true
                }

                val situationId = layersController.querySituationIdAt(map, screenPoint)
                if (situationId != null) {
                    val match = latestState.situations.firstOrNull { it.id == situationId }
                    if (match != null) {
                        latestOnSituationClicked(match)
                        return@addOnMapClickListener true
                    }
                }

                val altRouteId = layersController.queryAlternateRouteIdAt(map, screenPoint)
                if (altRouteId != null) {
                    latestOnAlternateRouteClicked(altRouteId)
                    return@addOnMapClickListener true
                }

                false
            }

            // Long-press anywhere on the map to drop a custom destination pin (or inspect trip point in TRIP_REVIEW)
            map.addOnMapLongClickListener { latLng ->
                val geo = GeoPoint(latLng.latitude, latLng.longitude)
                if (latestState.mode == AppMode.TRIP_REVIEW) {
                    latestOnTripMapTapped(geo)
                } else {
                    latestOnMapLongPressed(geo)
                }
                true
            }

            val initialTheme = latestState.prefs.mapTheme
            loadingStyleTheme[0] = initialTheme
            map.setStyle(Style.Builder().fromUri(initialTheme.styleAssetUri)) { style ->
                if (isMapDestroyed[0] || loadingStyleTheme[0] != initialTheme) return@setStyle
                currentStyleTheme = initialTheme
                layersController.attachStyle(style, initialTheme)
                layersController.update(latestState)
                isStyleReady = true
            }
        }
        onDispose { }
    }

    // Hot-swap MapLibre basemap style live whenever the user switches MapTheme
    LaunchedEffect(mapInstance, uiState.prefs.mapTheme) {
        val map = mapInstance ?: return@LaunchedEffect
        val targetTheme = uiState.prefs.mapTheme
        if (targetTheme == currentStyleTheme || targetTheme == loadingStyleTheme[0]) return@LaunchedEffect

        isStyleReady = false
        loadingStyleTheme[0] = targetTheme
        map.setStyle(Style.Builder().fromUri(targetTheme.styleAssetUri)) { style ->
            if (isMapDestroyed[0] || loadingStyleTheme[0] != targetTheme) return@setStyle
            currentStyleTheme = targetTheme
            layersController.attachStyle(style, targetTheme)
            layersController.update(latestState)
            isStyleReady = true
        }
    }

    // Push live UI state updates into dynamic layers & 60fps puck interpolator
    LaunchedEffect(uiState, isStyleReady) {
        if (isStyleReady) {
            layersController.update(uiState)
        }
    }

    // Dispatch one-shot camera commands cleanly once the map is ready
    LaunchedEffect(cameraCommand, mapInstance, isStyleReady) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (!isStyleReady) return@LaunchedEffect

        if (cmd is MapCameraCommand.FollowVehicle) {
            followLockUntilMs[0] = SystemClock.uptimeMillis() + FOLLOW_LOCK_TRANSITION_MS
        } else {
            followLockUntilMs[0] = 0L
        }

        choreographer.execute(
            map = map,
            command = cmd,
            viewportHeightPx = mapView.height
        )
        latestOnCameraCommandConsumed()
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier
    )
}
