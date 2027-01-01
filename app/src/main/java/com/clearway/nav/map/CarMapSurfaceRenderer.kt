package com.clearway.nav.map

import android.app.Presentation
import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.widget.FrameLayout
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RoadSituation
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.math.ln

private const val FOLLOW_LOCK_TRANSITION_MS = 560L
private const val CAR_DISPLAY_NAME = "ClearwayCarDisplay"
private const val MIN_MAP_ZOOM = 3.0
private const val MAX_MAP_ZOOM = 19.0

/**
 * Renders Clearway's live themed MapLibre [MapView] and native [CarSpeedLimitOverlayView]
 * onto an Android Auto [Surface] via a dedicated [VirtualDisplay] + [Presentation].
 *
 * Reuses [MapLayersController] and [MapCameraChoreographer] so head-unit rendering
 * matches the phone map's theme, driver icon/trail, ambient traffic glow, 560ms route
 * draw-in, inline roadworks segments, high-DPI badges, delay pills, and 60fps puck.
 */
class CarMapSurfaceRenderer(
    private val context: Context,
    private val onUserMapInteraction: () -> Unit
) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val choreographer = MapCameraChoreographer(appContext)

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var mapView: MapView? = null
    private var mapLibreMap: MapLibreMap? = null
    private var speedLimitOverlay: CarSpeedLimitOverlayView? = null
    private var layersController: MapLayersController? = null

    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var lastVisibleArea: Rect? = null
    private var lastStableArea: Rect? = null

    private var isStyleReady: Boolean = false
    private var currentStyleTheme: MapTheme? = null
    private var loadingStyleTheme: MapTheme? = null
    private var isDestroyed: Boolean = true
    private var surfaceGeneration: Int = 0
    private var followLockUntilMs: Long = 0L

    private var latestState: NavUiState = NavUiState()
    private var pendingCameraCommand: MapCameraCommand? = null

    fun onSurfaceAvailable(surface: Surface, width: Int, height: Int, dpi: Int) {
        runOnMain {
            if (width <= 0 || height <= 0) return@runOnMain

            // Tear down any prior surface cleanly before spinning up a new VirtualDisplay
            destroyInternal()

            isDestroyed = false
            isStyleReady = false
            surfaceWidth = width
            surfaceHeight = height
            surfaceGeneration += 1
            val currentGen = surfaceGeneration

            runCatching { MapLibre.getInstance(appContext) }

            val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                ?: return@runOnMain

            val vDisplay = runCatching {
                displayManager.createVirtualDisplay(
                    CAR_DISPLAY_NAME,
                    width,
                    height,
                    dpi.coerceAtLeast(120),
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                )
            }.getOrNull() ?: return@runOnMain
            virtualDisplay = vDisplay

            val carPresentation = Presentation(context, vDisplay.display)
            presentation = carPresentation

            val presContext = carPresentation.context
            val rootLayout = FrameLayout(presContext)

            val createdMapView = MapView(presContext).apply {
                onCreate(null)
            }
            mapView = createdMapView

            val overlay = CarSpeedLimitOverlayView(presContext)
            speedLimitOverlay = overlay

            rootLayout.addView(
                createdMapView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            rootLayout.addView(
                overlay,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START
                )
            )

            lastStableArea?.let { overlay.updateSafeInsets(it, width, height) }

            val controller = MapLayersController(
                context = presContext,
                onPuckFrame = { location, bearing, speedMps ->
                    if (isDestroyed || currentGen != surfaceGeneration) return@MapLayersController
                    val map = mapLibreMap ?: return@MapLayersController
                    val state = latestState
                    val shouldFollow = state.cameraMode == CameraMode.FOLLOW_HEADING &&
                        (state.mode == AppMode.FREE_DRIVE || state.mode == AppMode.NAVIGATING)
                    if (shouldFollow && SystemClock.uptimeMillis() >= followLockUntilMs) {
                        trackVehicleWithCarInsets(
                            map = map,
                            location = location,
                            bearingDegrees = bearing,
                            speedMps = speedMps,
                            activeNav = state.mode == AppMode.NAVIGATING
                        )
                    }
                }
            )
            layersController = controller

            carPresentation.setContentView(rootLayout)
            carPresentation.show()

            createdMapView.onStart()
            createdMapView.onResume()

            createdMapView.getMapAsync { map ->
                if (isDestroyed || currentGen != surfaceGeneration) return@getMapAsync
                mapLibreMap = map

                map.uiSettings.apply {
                    isCompassEnabled = false
                    isRotateGesturesEnabled = true
                    isTiltGesturesEnabled = true
                    isZoomGesturesEnabled = true
                    isScrollGesturesEnabled = true
                    isLogoEnabled = true
                    isAttributionEnabled = true
                    val density = presContext.resources.displayMetrics.density
                    val marginPx = (10f * density).toInt()
                    logoGravity = Gravity.BOTTOM or Gravity.END
                    attributionGravity = Gravity.BOTTOM or Gravity.END
                    setAttributionMargins(0, 0, marginPx, marginPx)
                    setLogoMargins(0, 0, marginPx + (90f * density).toInt(), marginPx)
                }

                lastVisibleArea?.let { applyVisibleAreaPadding(map, it) }

                val startLoc = latestState.vehicle.location
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(startLoc.lat, startLoc.lon))
                    .zoom(13.8)
                    .tilt(0.0)
                    .bearing(0.0)
                    .build()

                loadThemeStyle(
                    map = map,
                    controller = controller,
                    theme = latestState.prefs.mapTheme,
                    generation = currentGen
                )
            }
        }
    }

    fun onSurfaceDestroyed() {
        runOnMain {
            destroyInternal()
        }
    }

    fun onVisibleAreaChanged(visibleArea: Rect) {
        runOnMain {
            lastVisibleArea = Rect(visibleArea)
            val map = mapLibreMap ?: return@runOnMain
            if (!isDestroyed) {
                applyVisibleAreaPadding(map, visibleArea)
            }
        }
    }

    fun onStableAreaChanged(stableArea: Rect) {
        runOnMain {
            lastStableArea = Rect(stableArea)
            val overlay = speedLimitOverlay ?: return@runOnMain
            if (!isDestroyed && surfaceWidth > 0 && surfaceHeight > 0) {
                overlay.updateSafeInsets(stableArea, surfaceWidth, surfaceHeight)
            }
        }
    }

    fun renderState(state: NavUiState) {
        runOnMain {
            latestState = state
            if (isDestroyed) return@runOnMain
            updateSpeedOverlay(state)

            val map = mapLibreMap
            val controller = layersController
            val desiredTheme = state.prefs.mapTheme
            if (map != null && controller != null &&
                desiredTheme != currentStyleTheme &&
                desiredTheme != loadingStyleTheme
            ) {
                loadThemeStyle(
                    map = map,
                    controller = controller,
                    theme = desiredTheme,
                    generation = surfaceGeneration
                )
                return@runOnMain
            }

            if (isStyleReady) {
                controller?.update(state)
            }
        }
    }

    private fun loadThemeStyle(
        map: MapLibreMap,
        controller: MapLayersController,
        theme: MapTheme,
        generation: Int
    ) {
        isStyleReady = false
        loadingStyleTheme = theme
        map.setStyle(Style.Builder().fromUri(theme.styleAssetUri)) { style ->
            if (isDestroyed || generation != surfaceGeneration || loadingStyleTheme != theme) {
                return@setStyle
            }
            currentStyleTheme = theme
            controller.attachStyle(style, theme)
            isStyleReady = true
            controller.update(latestState)
            updateSpeedOverlay(latestState)

            val queued = pendingCameraCommand
            if (queued != null) {
                pendingCameraCommand = null
                dispatchCameraCommandInternal(map, queued)
            }
        }
    }

    fun executeCameraCommand(command: MapCameraCommand) {
        runOnMain {
            if (isDestroyed) {
                pendingCameraCommand = command
                return@runOnMain
            }
            val map = mapLibreMap
            if (map == null || !isStyleReady) {
                pendingCameraCommand = command
                return@runOnMain
            }
            dispatchCameraCommandInternal(map, command)
        }
    }

    fun scrollBy(distanceX: Float, distanceY: Float) {
        runOnMain {
            val map = mapLibreMap ?: return@runOnMain
            if (isDestroyed) return@runOnMain
            followLockUntilMs = 0L
            map.scrollBy(-distanceX, -distanceY)
            onUserMapInteraction()
        }
    }

    fun fling(velocityX: Float, velocityY: Float) {
        runOnMain {
            val map = mapLibreMap ?: return@runOnMain
            if (isDestroyed) return@runOnMain
            followLockUntilMs = 0L
            val dx = (velocityX * 0.18f).coerceIn(-600f, 600f)
            val dy = (velocityY * 0.18f).coerceIn(-600f, 600f)
            map.scrollBy(dx, dy, 320L)
            onUserMapInteraction()
        }
    }

    fun scaleBy(focusX: Float, focusY: Float, scaleFactor: Float) {
        runOnMain {
            val map = mapLibreMap ?: return@runOnMain
            if (isDestroyed || !scaleFactor.isFinite() || scaleFactor <= 0.05f) return@runOnMain
            followLockUntilMs = 0L
            val deltaZoom = (ln(scaleFactor.toDouble()) / ln(2.0)).coerceIn(-1.5, 1.5)
            val targetZoom = (map.cameraPosition.zoom + deltaZoom).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
            map.moveCamera(CameraUpdateFactory.zoomTo(targetZoom))
            onUserMapInteraction()
        }
    }

    fun zoomStep(deltaZoom: Double) {
        runOnMain {
            val map = mapLibreMap ?: return@runOnMain
            if (isDestroyed) return@runOnMain
            followLockUntilMs = 0L
            val targetZoom = (map.cameraPosition.zoom + deltaZoom).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
            map.animateCamera(CameraUpdateFactory.zoomTo(targetZoom), 280)
            onUserMapInteraction()
        }
    }

    fun handleMapClick(
        x: Float,
        y: Float,
        situations: List<RoadSituation>,
        onSituationTapped: (RoadSituation) -> Unit,
        onAlternateRouteTapped: (String) -> Unit
    ) {
        runOnMain {
            val map = mapLibreMap ?: return@runOnMain
            val controller = layersController ?: return@runOnMain
            if (isDestroyed || !isStyleReady) return@runOnMain

            val screenPoint = PointF(x, y)
            val situationId = controller.querySituationIdAt(map, screenPoint)
            if (situationId != null) {
                val match = situations.firstOrNull { it.id == situationId }
                if (match != null) {
                    onSituationTapped(match)
                    return@runOnMain
                }
            }

            val altRouteId = controller.queryAlternateRouteIdAt(map, screenPoint)
            if (altRouteId != null) {
                onAlternateRouteTapped(altRouteId)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private fun dispatchCameraCommandInternal(map: MapLibreMap, command: MapCameraCommand) {
        if (command is MapCameraCommand.FollowVehicle) {
            followLockUntilMs = SystemClock.uptimeMillis() + FOLLOW_LOCK_TRANSITION_MS
        } else {
            followLockUntilMs = 0L
        }
        val effectiveHeight = lastVisibleArea?.height()?.takeIf { it > 0 } ?: surfaceHeight
        choreographer.execute(map, command, effectiveHeight)
    }

    private fun trackVehicleWithCarInsets(
        map: MapLibreMap,
        location: GeoPoint,
        bearingDegrees: Float,
        speedMps: Float,
        activeNav: Boolean
    ) {
        val visible = lastVisibleArea
        val padLeft = visible?.left?.coerceAtLeast(0)?.toDouble() ?: 0.0
        val padTopBase = visible?.top?.coerceAtLeast(0)?.toDouble() ?: 0.0
        val padRight = if (visible != null && surfaceWidth > 0) {
            (surfaceWidth - visible.right).coerceAtLeast(0).toDouble()
        } else 0.0
        val padBottom = if (visible != null && surfaceHeight > 0) {
            (surfaceHeight - visible.bottom).coerceAtLeast(0).toDouble()
        } else 0.0

        val visibleHeight = visible?.height()?.takeIf { it > 0 } ?: surfaceHeight
        val lookAheadExtra = if (visibleHeight > 0) {
            visibleHeight * (if (activeNav) 0.30 else 0.20)
        } else 0.0

        val current = map.cameraPosition
        val clampedSpeed = speedMps.coerceIn(0f, 28f)
        val t = (clampedSpeed / 22f).coerceIn(0f, 1f)
        val baseUrban = if (activeNav) 16.4 else 15.8
        val fastRoad = if (activeNav) 14.8 else 14.3
        val targetZoom = baseUrban + (fastRoad - baseUrban) * t
        val targetTilt = if (activeNav) 52.0 else 46.0

        val smoothZoom = current.zoom + (targetZoom - current.zoom) * 0.08
        val smoothTilt = current.tilt + (targetTilt - current.tilt) * 0.08
        val smoothBearing = lerpAngle(current.bearing, bearingDegrees.toDouble(), 0.14)

        val pos = CameraPosition.Builder()
            .target(LatLng(location.lat, location.lon))
            .zoom(smoothZoom)
            .tilt(smoothTilt)
            .bearing(smoothBearing)
            .padding(padLeft, padTopBase + lookAheadExtra, padRight, padBottom)
            .build()

        map.moveCamera(CameraUpdateFactory.newCameraPosition(pos))
    }

    private fun applyVisibleAreaPadding(map: MapLibreMap, visibleArea: Rect) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        val left = visibleArea.left.coerceIn(0, surfaceWidth)
        val top = visibleArea.top.coerceIn(0, surfaceHeight)
        val right = (surfaceWidth - visibleArea.right).coerceIn(0, surfaceWidth)
        val bottom = (surfaceHeight - visibleArea.bottom).coerceIn(0, surfaceHeight)
        map.setPadding(left, top, right, bottom)
    }

    private fun updateSpeedOverlay(state: NavUiState) {
        val visible = state.prefs.showSpeedLimit &&
            (state.mode == AppMode.FREE_DRIVE || state.mode == AppMode.NAVIGATING)
        speedLimitOverlay?.updateTelemetry(
            speedLimitMph = state.vehicle.speedLimitMph,
            currentSpeedMps = state.vehicle.speedMps,
            unit = state.prefs.distanceUnit,
            threshold = state.prefs.speedWarningThreshold,
            visible = visible
        )
    }

    private fun destroyInternal() {
        if (isDestroyed && virtualDisplay == null && presentation == null) return
        isDestroyed = true
        isStyleReady = false
        currentStyleTheme = null
        loadingStyleTheme = null
        followLockUntilMs = 0L

        layersController?.dispose()
        layersController = null

        mapView?.let { mv ->
            runCatching { mv.onPause() }
            runCatching { mv.onStop() }
            runCatching { mv.onDestroy() }
        }
        mapView = null
        mapLibreMap = null
        speedLimitOverlay = null

        presentation?.let { pres ->
            runCatching { pres.dismiss() }
        }
        presentation = null

        virtualDisplay?.let { vd ->
            runCatching { vd.release() }
        }
        virtualDisplay = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun lerpAngle(fromDeg: Double, toDeg: Double, factor: Double): Double {
        var delta = ((toDeg - fromDeg + 540.0) % 360.0) - 180.0
        if (delta < -180.0) delta += 360.0
        return (fromDeg + delta * factor + 360.0) % 360.0
    }
}
