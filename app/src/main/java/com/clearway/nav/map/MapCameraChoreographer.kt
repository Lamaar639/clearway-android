package com.clearway.nav.map

import android.content.Context
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapCameraCommand
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import kotlin.math.abs

/**
 * Orchestrates smooth 3D camera transitions, speed-adaptive follow pitch/zoom,
 * route fitting with safe UI padding, and north resets for [ClearwayMapView].
 */
internal class MapCameraChoreographer(context: Context) {

    private val density: Float = context.resources.displayMetrics.density

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    /**
     * Dispatches a one-shot [MapCameraCommand] onto the live [MapLibreMap].
     */
    fun execute(
        map: MapLibreMap,
        command: MapCameraCommand,
        viewportHeightPx: Int
    ) {
        when (command) {
            is MapCameraCommand.FocusPoint -> {
                val target = LatLng(command.point.lat, command.point.lon)
                val pos = CameraPosition.Builder()
                    .target(target)
                    .zoom(command.zoom)
                    .tilt(command.pitch)
                    .bearing(command.bearing)
                    .padding(0.0, 0.0, 0.0, 0.0)
                    .build()
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(pos),
                    command.durationMs.coerceAtLeast(120)
                )
            }

            is MapCameraCommand.FitRoute -> {
                fitRoute(
                    map = map,
                    points = command.points,
                    topPaddingDp = command.topPaddingDp,
                    bottomPaddingDp = command.bottomPaddingDp,
                    durationMs = command.durationMs
                )
            }

            is MapCameraCommand.FollowVehicle -> {
                val followPos = buildFollowPosition(
                    location = command.location,
                    bearingDegrees = command.bearing.toDouble(),
                    speedMps = command.speedMps,
                    activeNav = command.activeNav,
                    viewportHeightPx = viewportHeightPx
                )
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(followPos),
                    FOLLOW_LOCK_DURATION_MS
                )
            }

            MapCameraCommand.ResetNorth -> {
                val current = map.cameraPosition
                val pos = CameraPosition.Builder(current)
                    .bearing(0.0)
                    .tilt(if (current.tilt > 10.0) 0.0 else current.tilt)
                    .build()
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(pos),
                    RESET_NORTH_DURATION_MS
                )
            }
        }
    }

    /**
     * Continuously tracks the interpolated vehicle puck at 60fps without fighting
     * gesture listeners (uses `moveCamera` for lock-step sync with puck frames).
     */
    fun trackVehicleFrame(
        map: MapLibreMap,
        location: GeoPoint,
        bearingDegrees: Float,
        speedMps: Float,
        activeNav: Boolean,
        viewportHeightPx: Int
    ) {
        val current = map.cameraPosition
        val targetZoom = computeAdaptiveZoom(speedMps, activeNav)
        val targetTilt = if (activeNav) NAV_PITCH_DEGREES else FREE_DRIVE_PITCH_DEGREES
        val topPadPx = computeLookAheadTopPadding(viewportHeightPx, activeNav)

        // Blend zoom & tilt gently per frame so speed ramps feel cinematic and stable
        val smoothZoom = current.zoom + (targetZoom - current.zoom) * CAMERA_LERP_FACTOR
        val smoothTilt = current.tilt + (targetTilt - current.tilt) * CAMERA_LERP_FACTOR
        val smoothBearing = lerpAngle(current.bearing, bearingDegrees.toDouble(), BEARING_LERP_FACTOR)

        val pos = CameraPosition.Builder()
            .target(LatLng(location.lat, location.lon))
            .zoom(smoothZoom)
            .tilt(smoothTilt)
            .bearing(smoothBearing)
            .padding(0.0, topPadPx, 0.0, 0.0)
            .build()

        map.moveCamera(CameraUpdateFactory.newCameraPosition(pos))
    }

    private fun buildFollowPosition(
        location: GeoPoint,
        bearingDegrees: Double,
        speedMps: Float,
        activeNav: Boolean,
        viewportHeightPx: Int
    ): CameraPosition {
        val tilt = if (activeNav) NAV_PITCH_DEGREES else FREE_DRIVE_PITCH_DEGREES
        val zoom = computeAdaptiveZoom(speedMps, activeNav)
        val topPadPx = computeLookAheadTopPadding(viewportHeightPx, activeNav)
        return CameraPosition.Builder()
            .target(LatLng(location.lat, location.lon))
            .zoom(zoom)
            .tilt(tilt)
            .bearing(bearingDegrees)
            .padding(0.0, topPadPx, 0.0, 0.0)
            .build()
    }

    private fun fitRoute(
        map: MapLibreMap,
        points: List<GeoPoint>,
        topPaddingDp: Int,
        bottomPaddingDp: Int,
        durationMs: Int
    ) {
        if (points.isEmpty()) return

        if (points.size == 1) {
            val single = LatLng(points.first().lat, points.first().lon)
            val pos = CameraPosition.Builder()
                .target(single)
                .zoom(14.5)
                .tilt(0.0)
                .bearing(0.0)
                .padding(0.0, 0.0, 0.0, 0.0)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), durationMs.coerceAtLeast(150))
            return
        }

        val builder = LatLngBounds.Builder()
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE

        for (p in points) {
            builder.include(LatLng(p.lat, p.lon))
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }

        val spanLat = abs(maxLat - minLat)
        val spanLon = abs(maxLon - minLon)
        if (spanLat < 1e-5 && spanLon < 1e-5) {
            val center = LatLng((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
            val pos = CameraPosition.Builder()
                .target(center)
                .zoom(15.0)
                .tilt(0.0)
                .bearing(0.0)
                .padding(0.0, 0.0, 0.0, 0.0)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), durationMs.coerceAtLeast(150))
            return
        }

        val sidePad = dpToPx(44)
        val topPad = dpToPx(topPaddingDp.coerceAtLeast(24))
        val bottomPad = dpToPx(bottomPaddingDp.coerceAtLeast(48))

        // Clear any previous look-ahead camera padding before fitting bounds cleanly
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(map.cameraPosition)
                    .padding(0.0, 0.0, 0.0, 0.0)
                    .build()
            )
        )

        val update = CameraUpdateFactory.newLatLngBounds(
            builder.build(),
            sidePad,
            topPad,
            sidePad,
            bottomPad
        )
        map.animateCamera(update, durationMs.coerceAtLeast(180))
    }

    /**
     * Smooth speed-adaptive zoom matching urban driving vs fast A-road cruising:
     * ~16.4 at low city speed, tapering smoothly down to ~14.8 at 50+ mph (22+ m/s).
     */
    private fun computeAdaptiveZoom(speedMps: Float, activeNav: Boolean): Double {
        val clamped = speedMps.coerceIn(0f, 28f)
        val t = (clamped / 22f).coerceIn(0f, 1f)
        val baseUrban = if (activeNav) 16.45 else 15.85
        val fastRoad = if (activeNav) 14.80 else 14.35
        return baseUrban + (fastRoad - baseUrban) * t
    }

    private fun computeLookAheadTopPadding(viewportHeightPx: Int, activeNav: Boolean): Double {
        if (viewportHeightPx <= 0) return dpToPx(140).toDouble()
        val ratio = if (activeNav) 0.42 else 0.30
        return viewportHeightPx * ratio
    }

    private fun lerpAngle(fromDeg: Double, toDeg: Double, factor: Double): Double {
        var delta = ((toDeg - fromDeg + 540.0) % 360.0) - 180.0
        if (delta < -180.0) delta += 360.0
        return (fromDeg + delta * factor + 360.0) % 360.0
    }

    companion object {
        private const val FREE_DRIVE_PITCH_DEGREES = 48.0
        private const val NAV_PITCH_DEGREES = 54.0
        private const val FOLLOW_LOCK_DURATION_MS = 520
        private const val RESET_NORTH_DURATION_MS = 450
        private const val CAMERA_LERP_FACTOR = 0.08
        private const val BEARING_LERP_FACTOR = 0.14
    }
}
