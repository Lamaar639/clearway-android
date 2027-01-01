package com.clearway.nav.map

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.DriverTrailStyle
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.TrafficHotspot
import com.clearway.nav.domain.TripSpeedColorScale
import com.clearway.nav.ui.theme.ClearwayMotion
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.HeatmapLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.heatmapColor
import org.maplibre.android.style.layers.PropertyFactory.heatmapIntensity
import org.maplibre.android.style.layers.PropertyFactory.heatmapOpacity
import org.maplibre.android.style.layers.PropertyFactory.heatmapRadius
import org.maplibre.android.style.layers.PropertyFactory.heatmapWeight
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Owns all dynamic MapLibre sources, layers, style bitmaps, and smooth 60fps
 * animations for Clearway:
 * - Ambient feathered congestion heatmap below `highway_minor`
 * - Theme-matched alternative & active route ribbons with 560ms EaseOutQuart draw-in
 * - Inline traffic/roadworks segments above the active route core
 * - Subtle pulsing halo + circular pins + delay callout pills for road situations
 * - Theme-matched destination lollipop pin
 * - Funky fading driver trails (Neon, 8-Bit Pixel, Rainbow, Ember, Ice Comet)
 * - Switchable driver icons (Chevron, GT Coupe, 8-Bit Kart, Cyber Ship, Custom Photo)
 * - Liquid-smooth interpolated vehicle puck with shortest-arc bearing lerp
 */
internal class MapLayersController(
    context: Context,
    private val onPuckFrame: (location: GeoPoint, bearing: Float, speedMps: Float) -> Unit
) {

    private val density: Float = context.resources.displayMetrics.density
    private val bitmaps = MapBitmapFactory(density)

    private var style: Style? = null
    private var activeTheme: MapTheme = MapTheme.SERIOUS
    private var isDisposed = false

    // Diff keys to avoid unnecessary GeoJSON churn & restart bugs
    private var lastAnimatedRouteId: String? = null
    private var lastRouteGeometrySignature: Int = 0
    private var lastHotspotSignature: Int = 0
    private var lastSituationsSignature: Int = 0
    private var lastTrailSignature: Int = 0
    private var lastDriverIconId: String? = null
    private var lastTrafficGlowVisible: Boolean? = null
    private var lastRoadworksVisible: Boolean? = null
    private var lastIsTripReviewMode: Boolean? = null
    private var lastTripReviewSignature: Int = 0
    private var lastTripInspectSignature: Int = 0

    // Cached active route for draw-in animation
    private var activeRoutePoints: List<GeoPoint> = emptyList()
    private var activeRouteSegments: List<Pair<Severity, List<GeoPoint>>> = emptyList()
    private var drawFraction: Float = 1f

    // Smooth puck interpolation state (preserved across live theme swaps)
    private var currentPuckLoc: GeoPoint? = null
    private var currentPuckBearing: Float = 0f
    private var currentPuckSpeedMps: Float = 0f

    private var startPuckLoc: GeoPoint? = null
    private var targetPuckLoc: GeoPoint? = null
    private var startPuckBearing: Float = 0f
    private var targetPuckBearing: Float = 0f
    private var lastTelemetryUpdateMs: Long = 0L

    // Animators
    private var routeDrawAnimator: ValueAnimator? = null
    private var heatmapFadeAnimator: ValueAnimator? = null
    private var puckAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    private val easeOutQuart = PathInterpolator(0.25f, 1f, 0.5f, 1f)
    private val easeOutCubic = PathInterpolator(0.33f, 1f, 0.68f, 1f)

    /**
     * Installs all custom images, sources, and ordered layers onto the freshly loaded [Style]
     * styled for [mapTheme].
     */
    fun attachStyle(style: Style, mapTheme: MapTheme = MapTheme.SERIOUS) {
        this.style = style
        this.activeTheme = mapTheme
        this.isDisposed = false

        // Reset diff state so first bind populates everything on the new style
        lastAnimatedRouteId = null
        lastRouteGeometrySignature = 0
        lastHotspotSignature = 0
        lastSituationsSignature = 0
        lastTrailSignature = 0
        lastDriverIconId = null
        lastTrafficGlowVisible = null
        lastRoadworksVisible = null
        lastIsTripReviewMode = null
        lastTripReviewSignature = 0
        lastTripInspectSignature = 0

        val routePalette = MapBitmapFactory.routePaletteFor(mapTheme)
        val previewDestId = MapBitmapFactory.destinationPreviewId(mapTheme)

        // Register permanent base bitmaps for this style
        style.addImage(MapBitmapFactory.ID_VEHICLE_PUCK, bitmaps.vehiclePuck())
        style.addImage(previewDestId, bitmaps.destinationPin(isNavigating = false, theme = mapTheme))
        style.addImage(MapBitmapFactory.ID_DEST_PIN_NAV, bitmaps.destinationPin(isNavigating = true, theme = mapTheme))
        style.addImage(MapBitmapFactory.ID_TRIP_START, bitmaps.tripStartPin())
        style.addImage(MapBitmapFactory.ID_TRIP_END, bitmaps.tripEndPin())
        style.addImage(MapBitmapFactory.ID_TRIP_PAUSE, bitmaps.tripPauseBadge())
        style.addImage(MapBitmapFactory.ID_TRIP_INSPECT_DOT, bitmaps.tripInspectDot())

        // 1. Sources
        ensureSource(style, SRC_HEATMAP)
        ensureSource(style, SRC_ALT_ROUTES)
        ensureSource(style, SRC_ACTIVE_ROUTE)
        ensureSource(style, SRC_TRAFFIC_SEGMENTS)
        ensureSource(style, SRC_SITUATION_PULSE)
        ensureSource(style, SRC_SITUATIONS)
        ensureSource(style, SRC_DELAY_PILLS)
        ensureSource(style, SRC_DESTINATION)
        ensureSource(style, SRC_DRIVER_TRAIL_SEGMENTS)
        ensureSource(style, SRC_DRIVER_TRAIL_PIXEL)
        ensureSource(style, SRC_VEHICLE)
        ensureSource(style, SRC_TRIP_REVIEW_SEGMENTS)
        ensureSource(style, SRC_TRIP_REVIEW_MARKERS)
        ensureSource(style, SRC_TRIP_REVIEW_INSPECT)

        // 2. Ambient traffic congestion heatmap BELOW "highway_minor" so dark roads cut through the glow
        if (style.getLayer(LAYER_HEATMAP) == null) {
            val heatmapLayer = HeatmapLayer(LAYER_HEATMAP, SRC_HEATMAP).withProperties(
                heatmapWeight(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.get(PROP_INTENSITY),
                        Expression.stop(0.0, 0.0),
                        Expression.stop(1.0, 1.0)
                    )
                ),
                heatmapIntensity(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(8, 0.72),
                        Expression.stop(12, 1.15),
                        Expression.stop(16, 1.45)
                    )
                ),
                heatmapColor(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.heatmapDensity(),
                        Expression.stop(0.0, Expression.rgba(0, 0, 0, 0.0)),
                        Expression.stop(0.18, Expression.rgba(245, 158, 11, 0.24)),
                        Expression.stop(0.42, Expression.rgba(225, 45, 57, 0.44)),
                        Expression.stop(0.72, Expression.rgba(225, 45, 57, 0.68)),
                        Expression.stop(1.0, Expression.rgba(239, 68, 68, 0.84))
                    )
                ),
                heatmapRadius(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(9, 26),
                        Expression.stop(12, 48),
                        Expression.stop(14, 72),
                        Expression.stop(16, 98)
                    )
                ),
                heatmapOpacity(HEATMAP_TARGET_OPACITY)
            )
            if (style.getLayer(BASEMAP_LAYER_HIGHWAY_MINOR) != null) {
                style.addLayerBelow(heatmapLayer, BASEMAP_LAYER_HIGHWAY_MINOR)
            } else {
                style.addLayer(heatmapLayer)
            }
        }

        val isRetro = mapTheme == MapTheme.RETRO_8BIT
        val routeCap = if (isRetro) Property.LINE_CAP_BUTT else Property.LINE_CAP_ROUND
        val routeJoin = if (isRetro) Property.LINE_JOIN_MITER else Property.LINE_JOIN_ROUND

        // 3. Alternative routes (theme-matched casing + translucent ribbon)
        if (style.getLayer(LAYER_ALT_ROUTES_CASING) == null) {
            style.addLayer(
                LineLayer(LAYER_ALT_ROUTES_CASING, SRC_ALT_ROUTES).withProperties(
                    lineCap(routeCap),
                    lineJoin(routeJoin),
                    lineColor(routePalette.casingHex),
                    lineWidth(8.2f),
                    lineOpacity(0.75f)
                )
            )
        }
        if (style.getLayer(LAYER_ALT_ROUTES_CORE) == null) {
            style.addLayer(
                LineLayer(LAYER_ALT_ROUTES_CORE, SRC_ALT_ROUTES).withProperties(
                    lineCap(routeCap),
                    lineJoin(routeJoin),
                    lineColor(routePalette.altCoreHex),
                    lineWidth(4.8f),
                    lineOpacity(if (mapTheme == MapTheme.LIGHT) 0.72f else 0.50f)
                )
            )
        }

        // 4. Active route (theme-matched casing + crisp core)
        if (style.getLayer(LAYER_ACTIVE_ROUTE_CASING) == null) {
            style.addLayer(
                LineLayer(LAYER_ACTIVE_ROUTE_CASING, SRC_ACTIVE_ROUTE).withProperties(
                    lineCap(routeCap),
                    lineJoin(routeJoin),
                    lineColor(routePalette.casingHex),
                    lineWidth(11.0f),
                    lineOpacity(0.95f)
                )
            )
        }
        if (style.getLayer(LAYER_ACTIVE_ROUTE_CORE) == null) {
            style.addLayer(
                LineLayer(LAYER_ACTIVE_ROUTE_CORE, SRC_ACTIVE_ROUTE).withProperties(
                    lineCap(routeCap),
                    lineJoin(routeJoin),
                    lineColor(routePalette.coreHex),
                    lineWidth(6.5f),
                    lineOpacity(1.0f)
                )
            )
        }

        // 5. Inline colored traffic / roadworks dashes right on top of the white route core
        if (style.getLayer(LAYER_TRAFFIC_SEGMENTS) == null) {
            style.addLayer(
                LineLayer(LAYER_TRAFFIC_SEGMENTS, SRC_TRAFFIC_SEGMENTS).withProperties(
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(Expression.get(PROP_COLOR)),
                    lineWidth(6.8f),
                    lineOpacity(0.98f)
                )
            )
        }

        // 6. Subtle ambient pulsing halo around active roadworks/closures
        if (style.getLayer(LAYER_SITUATION_PULSE) == null) {
            style.addLayer(
                CircleLayer(LAYER_SITUATION_PULSE, SRC_SITUATION_PULSE).withProperties(
                    circleRadius(14f),
                    circleColor(Expression.get(PROP_COLOR)),
                    circleOpacity(0.18f),
                    circleStrokeColor(Expression.get(PROP_COLOR)),
                    circleStrokeWidth(1.5f),
                    circleStrokeOpacity(0.32f)
                )
            )
        }

        // 7. Crisp circular road situation pins
        if (style.getLayer(LAYER_SITUATIONS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_SITUATIONS, SRC_SITUATIONS).withProperties(
                    iconImage(Expression.get(PROP_ICON_ID)),
                    iconSize(1.0f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_CENTER),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT)
                )
            )
        }

        // 8. Sleek capsule delay callout pills (e.g. "1–2 min", "3 min")
        if (style.getLayer(LAYER_DELAY_PILLS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_DELAY_PILLS, SRC_DELAY_PILLS).withProperties(
                    iconImage(Expression.get(PROP_ICON_ID)),
                    iconSize(1.0f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_CENTER),
                    iconOffset(arrayOf(0f, -22f)),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT)
                )
            )
        }

        // 9. Destination lollipop pin (anchored at exact ground dot)
        if (style.getLayer(LAYER_DESTINATION) == null) {
            style.addLayer(
                SymbolLayer(LAYER_DESTINATION, SRC_DESTINATION).withProperties(
                    iconImage(Expression.get(PROP_ICON_ID)),
                    iconSize(1.0f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT)
                )
            )
        }

        // 10. Funky driver trail layers (directly BELOW vehicle puck and ABOVE roads/routes)
        if (style.getLayer(LAYER_DRIVER_TRAIL_GLOW) == null) {
            style.addLayer(
                LineLayer(LAYER_DRIVER_TRAIL_GLOW, SRC_DRIVER_TRAIL_SEGMENTS).withProperties(
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(Expression.get(PROP_COLOR)),
                    lineWidth(Expression.get(PROP_GLOW_WIDTH)),
                    lineOpacity(Expression.get(PROP_GLOW_OPACITY))
                )
            )
        }
        if (style.getLayer(LAYER_DRIVER_TRAIL_CORE) == null) {
            style.addLayer(
                LineLayer(LAYER_DRIVER_TRAIL_CORE, SRC_DRIVER_TRAIL_SEGMENTS).withProperties(
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(Expression.get(PROP_COLOR)),
                    lineWidth(Expression.get(PROP_WIDTH)),
                    lineOpacity(Expression.get(PROP_OPACITY))
                )
            )
        }
        if (style.getLayer(LAYER_DRIVER_TRAIL_PIXEL) == null) {
            style.addLayer(
                LineLayer(LAYER_DRIVER_TRAIL_PIXEL, SRC_DRIVER_TRAIL_PIXEL).withProperties(
                    lineCap(Property.LINE_CAP_BUTT),
                    lineJoin(Property.LINE_JOIN_MITER),
                    lineDasharray(arrayOf(1.2f, 1.0f)),
                    lineColor(Expression.get(PROP_COLOR)),
                    lineWidth(Expression.get(PROP_WIDTH)),
                    lineOpacity(Expression.get(PROP_OPACITY))
                )
            )
        }

        // 11. Topmost vehicle navigation puck (flat on road surface, rotated by heading)
        if (style.getLayer(LAYER_VEHICLE) == null) {
            style.addLayer(
                SymbolLayer(LAYER_VEHICLE, SRC_VEHICLE).withProperties(
                    iconImage(MapBitmapFactory.ID_VEHICLE_PUCK),
                    iconSize(0.95f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_CENTER),
                    iconRotate(Expression.get(PROP_BEARING)),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP)
                )
            )
        }

        // 12. Trip Review speed-colored route overlay (visible strictly in AppMode.TRIP_REVIEW)
        if (style.getLayer(LAYER_TRIP_REVIEW_CASING) == null) {
            style.addLayer(
                LineLayer(LAYER_TRIP_REVIEW_CASING, SRC_TRIP_REVIEW_SEGMENTS).withProperties(
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(COLOR_TRIP_CASING),
                    lineWidth(Expression.sum(Expression.get(PROP_WIDTH), Expression.literal(3.4f))),
                    lineOpacity(Expression.get(PROP_OPACITY)),
                    visibility(Property.NONE)
                )
            )
        }
        if (style.getLayer(LAYER_TRIP_REVIEW_CORE) == null) {
            style.addLayer(
                LineLayer(LAYER_TRIP_REVIEW_CORE, SRC_TRIP_REVIEW_SEGMENTS).withProperties(
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(Expression.get(PROP_COLOR)),
                    lineWidth(Expression.get(PROP_WIDTH)),
                    lineOpacity(Expression.get(PROP_OPACITY)),
                    visibility(Property.NONE)
                )
            )
        }
        if (style.getLayer(LAYER_TRIP_REVIEW_MARKERS) == null) {
            style.addLayer(
                SymbolLayer(LAYER_TRIP_REVIEW_MARKERS, SRC_TRIP_REVIEW_MARKERS).withProperties(
                    iconImage(Expression.get(PROP_ICON_ID)),
                    iconSize(1.0f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_CENTER),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                    visibility(Property.NONE)
                )
            )
        }
        if (style.getLayer(LAYER_TRIP_REVIEW_INSPECT) == null) {
            style.addLayer(
                SymbolLayer(LAYER_TRIP_REVIEW_INSPECT, SRC_TRIP_REVIEW_INSPECT).withProperties(
                    iconImage(MapBitmapFactory.ID_TRIP_INSPECT_DOT),
                    iconSize(1.0f),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                    iconAnchor(Property.ICON_ANCHOR_CENTER),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                    iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                    visibility(Property.NONE)
                )
            )
        }

        // Preserve smooth puck position immediately on live theme swaps
        currentPuckLoc?.let { pushVehicleGeoJson(it, currentPuckBearing) }

        startPulseAnimator()
    }

    /**
     * Synchronizes all map sources, layers, and animations with the latest [NavUiState].
     */
    fun update(state: NavUiState) {
        val currentStyle = style ?: return
        if (isDisposed || !currentStyle.isFullyLoaded) return

        val isTripReview = state.mode == AppMode.TRIP_REVIEW && state.reviewTrip != null
        if (lastIsTripReviewMode != isTripReview) {
            lastIsTripReviewMode = isTripReview
            syncTripReviewLayerVisibility(currentStyle, isTripReview)
            if (isTripReview) {
                puckAnimator?.cancel()
            }
        }

        // Heatmap visibility fade
        val showGlow = state.prefs.showTrafficGlow && !isTripReview
        if (lastTrafficGlowVisible != showGlow) {
            lastTrafficGlowVisible = showGlow
            animateHeatmapOpacity(if (showGlow) HEATMAP_TARGET_OPACITY else 0f)
        }

        // Heatmap data
        val hotspotSig = state.trafficHotspots.hashCode()
        if (hotspotSig != lastHotspotSignature) {
            lastHotspotSignature = hotspotSig
            updateHeatmapSource(currentStyle, state.trafficHotspots)
        }

        // Trip Review speed-colored route, Start/End/Pause markers, and point inspector cursor
        updateTripReviewSources(
            style = currentStyle,
            trip = if (isTripReview) state.reviewTrip else null,
            selectedLegIndex = state.selectedTripLegIndex,
            inspectedPointIndex = state.inspectedTripPointIndex
        )

        // Road situations + pulsing halo + delay pills (hidden cleanly while reviewing a trip)
        val showRoadworks = state.prefs.showRoadworks && !isTripReview
        val situationsSig = state.situations.hashCode() xor state.trafficHotspots.hashCode()
        if (situationsSig != lastSituationsSignature || lastRoadworksVisible != showRoadworks) {
            lastSituationsSignature = situationsSig
            lastRoadworksVisible = showRoadworks
            updateSituationsSources(currentStyle, state.situations, state.trafficHotspots, showRoadworks)
            syncPulseVisibility(currentStyle, state.situations, showRoadworks)
        }

        if (!isTripReview) {
            // Routes & progressive draw-in animation
            val activeRoute = state.activeRoute
            val altRoutes = state.routes.filter { it.id != activeRoute?.id }
            updateAlternateRoutesSource(currentStyle, altRoutes)
            updateActiveRouteAndTraffic(currentStyle, activeRoute, state.mode)

            // Destination lollipop pin
            updateDestinationSource(currentStyle, state, activeRoute)

            // Driver trail segments (fading tail -> head)
            updateDriverTrailSource(
                style = currentStyle,
                points = state.driverTrailPoints,
                trailStyle = state.prefs.driverTrailStyle
            )

            // Dynamic driver icon bitmap swap (Chevron, GT Coupe, 8-Bit Kart, Cyber Ship, Custom Photo)
            updateDriverIcon(
                style = currentStyle,
                iconStyle = state.prefs.driverIconStyle,
                customPath = state.prefs.customDriverIconPath,
                customVersion = state.prefs.customDriverIconVersion
            )

            // Smooth 60fps vehicle puck interpolation
            updateVehicleTarget(
                targetLoc = state.vehicle.location,
                targetBearing = state.vehicle.bearingDegrees,
                speedMps = state.vehicle.speedMps
            )
        }
    }

    /**
     * Hit-tests amber pause badges along a reviewed trip around the tapped screen point.
     */
    fun queryTripPauseIdAt(map: MapLibreMap, screenPoint: PointF): String? {
        val hitHalfPx = 24f * density
        val box = RectF(
            screenPoint.x - hitHalfPx,
            screenPoint.y - hitHalfPx,
            screenPoint.x + hitHalfPx,
            screenPoint.y + hitHalfPx
        )
        val features = map.queryRenderedFeatures(box, LAYER_TRIP_REVIEW_MARKERS)
        return features.firstOrNull { it.hasProperty(PROP_PAUSE_ID) }
            ?.getStringProperty(PROP_PAUSE_ID)
    }

    /**
     * Hit-tests road situation pins and delay callout pills around the tapped screen point.
     */
    fun querySituationIdAt(map: MapLibreMap, screenPoint: PointF): String? {
        val hitHalfPx = 22f * density
        val box = RectF(
            screenPoint.x - hitHalfPx,
            screenPoint.y - hitHalfPx,
            screenPoint.x + hitHalfPx,
            screenPoint.y + hitHalfPx
        )
        val features = map.queryRenderedFeatures(box, LAYER_SITUATIONS, LAYER_DELAY_PILLS)
        return features.firstOrNull { it.hasProperty(PROP_SITUATION_ID) }
            ?.getStringProperty(PROP_SITUATION_ID)
    }

    /**
     * Hit-tests tappable alternative route ribbons around the tapped screen point.
     */
    fun queryAlternateRouteIdAt(map: MapLibreMap, screenPoint: PointF): String? {
        val hitHalfPx = 18f * density
        val box = RectF(
            screenPoint.x - hitHalfPx,
            screenPoint.y - hitHalfPx,
            screenPoint.x + hitHalfPx,
            screenPoint.y + hitHalfPx
        )
        val features = map.queryRenderedFeatures(box, LAYER_ALT_ROUTES_CORE, LAYER_ALT_ROUTES_CASING)
        return features.firstOrNull { it.hasProperty(PROP_ROUTE_ID) }
            ?.getStringProperty(PROP_ROUTE_ID)
    }

    fun dispose() {
        isDisposed = true
        routeDrawAnimator?.cancel()
        routeDrawAnimator = null
        heatmapFadeAnimator?.cancel()
        heatmapFadeAnimator = null
        puckAnimator?.cancel()
        puckAnimator = null
        pulseAnimator?.cancel()
        pulseAnimator = null
        style = null
        bitmaps.clear()
    }

    // -------------------------------------------------------------------------
    // Source builders & animations
    // -------------------------------------------------------------------------

    private fun ensureSource(style: Style, id: String) {
        if (style.getSource(id) == null) {
            style.addSource(GeoJsonSource(id, FeatureCollection.fromFeatures(emptyList())))
        }
    }

    private fun updateHeatmapSource(style: Style, hotspots: List<TrafficHotspot>) {
        val source = style.getSourceAs<GeoJsonSource>(SRC_HEATMAP) ?: return
        val features = hotspots.map { hotspot ->
            Feature.fromGeometry(Point.fromLngLat(hotspot.location.lon, hotspot.location.lat)).apply {
                addNumberProperty(PROP_INTENSITY, hotspot.intensity.coerceIn(0f, 1f).toDouble())
            }
        }
        source.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun updateAlternateRoutesSource(style: Style, altRoutes: List<NavRoute>) {
        val source = style.getSourceAs<GeoJsonSource>(SRC_ALT_ROUTES) ?: return
        val features = altRoutes.mapNotNull { route ->
            if (route.geometry.size < 2) return@mapNotNull null
            val coords = route.geometry.map { Point.fromLngLat(it.lon, it.lat) }
            Feature.fromGeometry(LineString.fromLngLats(coords)).apply {
                addStringProperty(PROP_ROUTE_ID, route.id)
            }
        }
        source.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun updateActiveRouteAndTraffic(
        style: Style,
        activeRoute: NavRoute?,
        mode: AppMode
    ) {
        if (activeRoute == null || activeRoute.geometry.size < 2) {
            routeDrawAnimator?.cancel()
            activeRoutePoints = emptyList()
            activeRouteSegments = emptyList()
            lastAnimatedRouteId = null
            lastRouteGeometrySignature = 0
            style.getSourceAs<GeoJsonSource>(SRC_ACTIVE_ROUTE)
                ?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            style.getSourceAs<GeoJsonSource>(SRC_TRAFFIC_SEGMENTS)
                ?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }

        val sig = activeRoute.geometry.size * 31 + activeRoute.trafficSegments.hashCode()
        val isNewRoute = activeRoute.id != lastAnimatedRouteId
        val shouldRender = isNewRoute || sig != lastRouteGeometrySignature

        activeRoutePoints = activeRoute.geometry
        activeRouteSegments = activeRoute.trafficSegments.mapNotNull { seg ->
            if (seg.points.size < 2 || seg.severity == Severity.LOW) null
            else seg.severity to seg.points
        }

        if (isNewRoute && (mode == AppMode.ROUTE_PREVIEW || mode == AppMode.NAVIGATING)) {
            lastAnimatedRouteId = activeRoute.id
            lastRouteGeometrySignature = sig
            uploadTrafficSegmentsSource(style)
            startRouteDrawAnimation()
        } else if (shouldRender) {
            lastAnimatedRouteId = activeRoute.id
            lastRouteGeometrySignature = sig
            uploadTrafficSegmentsSource(style)
            applyRouteGeometrySlice(drawFraction)
        }
    }

    private fun startRouteDrawAnimation() {
        routeDrawAnimator?.cancel()
        drawFraction = 0.02f
        applyRouteGeometrySlice(drawFraction)

        routeDrawAnimator = ValueAnimator.ofFloat(0.02f, 1f).apply {
            duration = ClearwayMotion.RouteDrawDurationMs.toLong()
            interpolator = easeOutQuart
            addUpdateListener { anim ->
                if (isDisposed) return@addUpdateListener
                val fraction = anim.animatedValue as Float
                drawFraction = fraction
                applyRouteGeometrySlice(fraction)
            }
            start()
        }
    }

    private fun uploadTrafficSegmentsSource(style: Style) {
        val trafficSource = style.getSourceAs<GeoJsonSource>(SRC_TRAFFIC_SEGMENTS) ?: return
        val segFeatures = activeRouteSegments.mapNotNull { (severity, pts) ->
            if (pts.size < 2) return@mapNotNull null
            val colorHex = when (severity) {
                Severity.MODERATE -> COLOR_ROADWORK_AMBER
                Severity.HIGH, Severity.CRITICAL -> COLOR_TRAFFIC_RED
                Severity.LOW -> return@mapNotNull null
            }
            val coords = pts.map { Point.fromLngLat(it.lon, it.lat) }
            Feature.fromGeometry(LineString.fromLngLats(coords)).apply {
                addStringProperty(PROP_COLOR, colorHex)
            }
        }
        trafficSource.setGeoJson(FeatureCollection.fromFeatures(segFeatures))
    }

    private fun applyRouteGeometrySlice(fraction: Float) {
        val currentStyle = style ?: return
        if (isDisposed || !currentStyle.isFullyLoaded) return

        val routeSource = currentStyle.getSourceAs<GeoJsonSource>(SRC_ACTIVE_ROUTE) ?: return
        val sliced = slicePolyline(activeRoutePoints, fraction.coerceIn(0f, 1f))
        if (sliced.size >= 2) {
            val coords = sliced.map { Point.fromLngLat(it.lon, it.lat) }
            routeSource.setGeoJson(
                FeatureCollection.fromFeature(
                    Feature.fromGeometry(LineString.fromLngLats(coords))
                )
            )
        } else {
            routeSource.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        }

        // Fade/reveal inline traffic segments gracefully once route draw reaches 65%
        // (GeoJSON is uploaded once per route update, not per animation frame)
        val segOpacity = ((fraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
        currentStyle.getLayerAs<LineLayer>(LAYER_TRAFFIC_SEGMENTS)
            ?.setProperties(lineOpacity(segOpacity * 0.98f))
    }

    private fun updateSituationsSources(
        style: Style,
        situations: List<RoadSituation>,
        hotspots: List<TrafficHotspot>,
        showRoadworks: Boolean
    ) {
        val situationsSource = style.getSourceAs<GeoJsonSource>(SRC_SITUATIONS) ?: return
        val pulseSource = style.getSourceAs<GeoJsonSource>(SRC_SITUATION_PULSE) ?: return
        val pillsSource = style.getSourceAs<GeoJsonSource>(SRC_DELAY_PILLS) ?: return

        if (!showRoadworks) {
            situationsSource.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            pulseSource.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            pillsSource.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }

        val pinFeatures = mutableListOf<Feature>()
        val pulseFeatures = mutableListOf<Feature>()
        val pillFeatures = mutableListOf<Feature>()

        for (situation in situations) {
            val iconId = MapBitmapFactory.situationIconId(situation.type, situation.severity)
            if (style.getImage(iconId) == null) {
                style.addImage(iconId, bitmaps.situationPin(situation.type, situation.severity))
            }
            val geom = Point.fromLngLat(situation.location.lon, situation.location.lat)
            pinFeatures += Feature.fromGeometry(geom).apply {
                addStringProperty(PROP_SITUATION_ID, situation.id)
                addStringProperty(PROP_ICON_ID, iconId)
            }

            if (situation.type == SituationType.ROADWORKS || situation.type == SituationType.CLOSURE) {
                val pulseColor = if (situation.type == SituationType.CLOSURE || situation.severity == Severity.CRITICAL) {
                    COLOR_TRAFFIC_RED
                } else {
                    COLOR_ROADWORK_AMBER
                }
                pulseFeatures += Feature.fromGeometry(geom).apply {
                    addStringProperty(PROP_COLOR, pulseColor)
                }
            }

            if (situation.delayMinutes >= 1) {
                val label = if (situation.delayMinutes <= 2) "1–2 min" else "${situation.delayMinutes} min"
                val pillSeverity = if (situation.delayMinutes >= 3 || situation.severity == Severity.CRITICAL) {
                    Severity.HIGH
                } else {
                    situation.severity
                }
                val pillId = MapBitmapFactory.delayPillIconId(label, pillSeverity)
                if (style.getImage(pillId) == null) {
                    style.addImage(pillId, bitmaps.delayPill(label, pillSeverity))
                }
                pillFeatures += Feature.fromGeometry(geom).apply {
                    addStringProperty(PROP_SITUATION_ID, situation.id)
                    addStringProperty(PROP_ICON_ID, pillId)
                }
            }
        }

        // Also render crisp ambient delay pills attached to hotspots that specify a delayLabel
        // (and aren't duplicated right on top of a situation pill)
        for (hotspot in hotspots) {
            val label = hotspot.delayLabel?.takeIf { it.isNotBlank() } ?: continue
            val overlapsExisting = situations.any {
                it.delayMinutes >= 1 && haversineMeters(it.location, hotspot.location) < 220.0
            }
            if (overlapsExisting) continue

            val sev = if (hotspot.intensity >= 0.65f) Severity.HIGH else Severity.MODERATE
            val pillId = MapBitmapFactory.delayPillIconId(label, sev)
            if (style.getImage(pillId) == null) {
                style.addImage(pillId, bitmaps.delayPill(label, sev))
            }
            pillFeatures += Feature.fromGeometry(
                Point.fromLngLat(hotspot.location.lon, hotspot.location.lat)
            ).apply {
                addStringProperty(PROP_ICON_ID, pillId)
            }
        }

        situationsSource.setGeoJson(FeatureCollection.fromFeatures(pinFeatures))
        pulseSource.setGeoJson(FeatureCollection.fromFeatures(pulseFeatures))
        pillsSource.setGeoJson(FeatureCollection.fromFeatures(pillFeatures))
    }

    private fun syncPulseVisibility(
        style: Style,
        situations: List<RoadSituation>,
        showRoadworks: Boolean
    ) {
        val hasPulseTargets = showRoadworks && situations.any {
            it.type == SituationType.ROADWORKS || it.type == SituationType.CLOSURE
        }
        if (hasPulseTargets && pulseAnimator == null) {
            startPulseAnimator()
        } else if (!hasPulseTargets) {
            pulseAnimator?.cancel()
            pulseAnimator = null
            style.getLayerAs<CircleLayer>(LAYER_SITUATION_PULSE)
                ?.setProperties(circleOpacity(0f), circleStrokeOpacity(0f))
        }
    }

    private fun updateDestinationSource(
        style: Style,
        state: NavUiState,
        activeRoute: NavRoute?
    ) {
        val source = style.getSourceAs<GeoJsonSource>(SRC_DESTINATION) ?: return
        val destPoint = activeRoute?.geometry?.lastOrNull()
            ?: state.selectedDestination?.location
            ?: run {
                source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
                return
            }

        val showPin = state.mode == AppMode.ROUTE_PREVIEW ||
            state.mode == AppMode.NAVIGATING ||
            state.selectedDestination != null

        if (!showPin) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }

        val iconId = if (state.mode == AppMode.NAVIGATING) {
            MapBitmapFactory.ID_DEST_PIN_NAV
        } else {
            MapBitmapFactory.destinationPreviewId(activeTheme)
        }

        source.setGeoJson(
            FeatureCollection.fromFeature(
                Feature.fromGeometry(Point.fromLngLat(destPoint.lon, destPoint.lat)).apply {
                    addStringProperty(PROP_ICON_ID, iconId)
                }
            )
        )
    }

    private fun updateDriverTrailSource(
        style: Style,
        points: List<GeoPoint>,
        trailStyle: DriverTrailStyle
    ) {
        val smoothSource = style.getSourceAs<GeoJsonSource>(SRC_DRIVER_TRAIL_SEGMENTS) ?: return
        val pixelSource = style.getSourceAs<GeoJsonSource>(SRC_DRIVER_TRAIL_PIXEL) ?: return

        val sig = trailStyle.ordinal * 31 + points.size * 17 + (points.lastOrNull()?.hashCode() ?: 0) +
            (points.firstOrNull()?.hashCode() ?: 0)
        if (sig == lastTrailSignature) return
        lastTrailSignature = sig

        if (trailStyle == DriverTrailStyle.NONE || points.size < 2) {
            val empty = FeatureCollection.fromFeatures(emptyList())
            smoothSource.setGeoJson(empty)
            pixelSource.setGeoJson(empty)
            return
        }

        val segCount = points.size - 1
        val smoothFeatures = ArrayList<Feature>(if (trailStyle == DriverTrailStyle.PIXEL_BLOCKS) 0 else segCount)
        val pixelFeatures = ArrayList<Feature>(if (trailStyle == DriverTrailStyle.PIXEL_BLOCKS) segCount else 0)

        for (i in 0 until segCount) {
            val t = if (segCount <= 1) 1f else i.toFloat() / (segCount - 1).toFloat()
            val fadeAlpha = 0.15f + 0.80f * t
            val widthScale = 0.65f + 0.45f * t

            val geom = LineString.fromLngLats(
                listOf(
                    Point.fromLngLat(points[i].lon, points[i].lat),
                    Point.fromLngLat(points[i + 1].lon, points[i + 1].lat)
                )
            )

            when (trailStyle) {
                DriverTrailStyle.PIXEL_BLOCKS -> {
                    val color = if (i % 2 == 0) "#F4D35E" else "#4ADE80"
                    pixelFeatures += Feature.fromGeometry(geom).apply {
                        addStringProperty(PROP_COLOR, color)
                        addNumberProperty(PROP_WIDTH, (6.4f * widthScale).toDouble())
                        addNumberProperty(PROP_OPACITY, fadeAlpha.toDouble())
                    }
                }

                DriverTrailStyle.NEON_PULSE -> {
                    val color = lerpColorHex(0x00, 0xF5, 0xFF, 0xFF, 0x2E, 0x93, t)
                    smoothFeatures += Feature.fromGeometry(geom).apply {
                        addStringProperty(PROP_COLOR, color)
                        addNumberProperty(PROP_WIDTH, (4.8f * widthScale).toDouble())
                        addNumberProperty(PROP_OPACITY, fadeAlpha.toDouble())
                        addNumberProperty(PROP_GLOW_WIDTH, (13.0f * widthScale).toDouble())
                        addNumberProperty(PROP_GLOW_OPACITY, (fadeAlpha * 0.36f).toDouble())
                    }
                }

                DriverTrailStyle.RAINBOW_RIBBON -> {
                    val color = RAINBOW_COLORS[i % RAINBOW_COLORS.size]
                    smoothFeatures += Feature.fromGeometry(geom).apply {
                        addStringProperty(PROP_COLOR, color)
                        addNumberProperty(PROP_WIDTH, (5.4f * widthScale).toDouble())
                        addNumberProperty(PROP_OPACITY, fadeAlpha.toDouble())
                        addNumberProperty(PROP_GLOW_WIDTH, (10.5f * widthScale).toDouble())
                        addNumberProperty(PROP_GLOW_OPACITY, (fadeAlpha * 0.25f).toDouble())
                    }
                }

                DriverTrailStyle.EMBER_SPARK -> {
                    val color = lerpColorHex(0xF5, 0x9E, 0x0B, 0xE1, 0x2D, 0x39, t)
                    smoothFeatures += Feature.fromGeometry(geom).apply {
                        addStringProperty(PROP_COLOR, color)
                        addNumberProperty(PROP_WIDTH, (4.6f * widthScale).toDouble())
                        addNumberProperty(PROP_OPACITY, fadeAlpha.toDouble())
                        addNumberProperty(PROP_GLOW_WIDTH, (12.0f * widthScale).toDouble())
                        addNumberProperty(PROP_GLOW_OPACITY, (fadeAlpha * 0.34f).toDouble())
                    }
                }

                DriverTrailStyle.ICE_COMET -> {
                    val color = lerpColorHex(0x38, 0xBD, 0xF8, 0xE0, 0xF2, 0xFE, t)
                    smoothFeatures += Feature.fromGeometry(geom).apply {
                        addStringProperty(PROP_COLOR, color)
                        addNumberProperty(PROP_WIDTH, (4.4f * widthScale).toDouble())
                        addNumberProperty(PROP_OPACITY, fadeAlpha.toDouble())
                        addNumberProperty(PROP_GLOW_WIDTH, (11.5f * widthScale).toDouble())
                        addNumberProperty(PROP_GLOW_OPACITY, (fadeAlpha * 0.30f).toDouble())
                    }
                }

                DriverTrailStyle.NONE -> Unit
            }
        }

        smoothSource.setGeoJson(FeatureCollection.fromFeatures(smoothFeatures))
        pixelSource.setGeoJson(FeatureCollection.fromFeatures(pixelFeatures))
    }

    private fun updateDriverIcon(
        style: Style,
        iconStyle: DriverIconStyle,
        customPath: String?,
        customVersion: Long
    ) {
        val (iconId, bitmap) = bitmaps.driverIconBitmap(iconStyle, customPath, customVersion)
        if (iconId == lastDriverIconId && style.getImage(iconId) != null) return

        if (style.getImage(iconId) == null) {
            style.addImage(iconId, bitmap)
        }
        val size = if (iconStyle == DriverIconStyle.CLASSIC_ARROW) 0.95f else 1.0f
        style.getLayerAs<SymbolLayer>(LAYER_VEHICLE)
            ?.setProperties(
                iconImage(iconId),
                iconSize(size)
            )
        lastDriverIconId = iconId
    }

    private fun lerpColorHex(
        r1: Int, g1: Int, b1: Int,
        r2: Int, g2: Int, b2: Int,
        t: Float
    ): String {
        val clamped = t.coerceIn(0f, 1f)
        val r = (r1 + (r2 - r1) * clamped).toInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * clamped).toInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * clamped).toInt().coerceIn(0, 255)
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private fun syncTripReviewLayerVisibility(style: Style, isTripReview: Boolean) {
        val liveVis = if (isTripReview) Property.NONE else Property.VISIBLE
        val reviewVis = if (isTripReview) Property.VISIBLE else Property.NONE

        val liveLayerIds = arrayOf(
            LAYER_ALT_ROUTES_CASING,
            LAYER_ALT_ROUTES_CORE,
            LAYER_ACTIVE_ROUTE_CASING,
            LAYER_ACTIVE_ROUTE_CORE,
            LAYER_TRAFFIC_SEGMENTS,
            LAYER_DESTINATION,
            LAYER_DRIVER_TRAIL_GLOW,
            LAYER_DRIVER_TRAIL_CORE,
            LAYER_DRIVER_TRAIL_PIXEL,
            LAYER_VEHICLE
        )
        for (layerId in liveLayerIds) {
            style.getLayer(layerId)?.setProperties(visibility(liveVis))
        }

        val reviewLayerIds = arrayOf(
            LAYER_TRIP_REVIEW_CASING,
            LAYER_TRIP_REVIEW_CORE,
            LAYER_TRIP_REVIEW_MARKERS,
            LAYER_TRIP_REVIEW_INSPECT
        )
        for (layerId in reviewLayerIds) {
            style.getLayer(layerId)?.setProperties(visibility(reviewVis))
        }
    }

    private fun updateTripReviewSources(
        style: Style,
        trip: RecordedTrip?,
        selectedLegIndex: Int?,
        inspectedPointIndex: Int?
    ) {
        val segmentsSource = style.getSourceAs<GeoJsonSource>(SRC_TRIP_REVIEW_SEGMENTS) ?: return
        val markersSource = style.getSourceAs<GeoJsonSource>(SRC_TRIP_REVIEW_MARKERS) ?: return
        val inspectSource = style.getSourceAs<GeoJsonSource>(SRC_TRIP_REVIEW_INSPECT) ?: return

        if (trip == null) {
            if (lastTripReviewSignature != 0 || lastTripInspectSignature != 0) {
                val empty = FeatureCollection.fromFeatures(emptyList())
                segmentsSource.setGeoJson(empty)
                markersSource.setGeoJson(empty)
                inspectSource.setGeoJson(empty)
                lastTripReviewSignature = 0
                lastTripInspectSignature = 0
            }
            return
        }

        val reviewSig = trip.id.hashCode() * 31 +
            trip.points.size * 17 +
            trip.pauses.size * 7 +
            (selectedLegIndex ?: -1)

        if (reviewSig != lastTripReviewSignature) {
            lastTripReviewSignature = reviewSig

            val selectedLeg = selectedLegIndex?.let { idx ->
                trip.legs.firstOrNull { it.index == idx } ?: trip.legs.getOrNull(idx)
            }

            val dimmedFeatures = ArrayList<Feature>()
            val highlightedFeatures = ArrayList<Feature>(trip.points.size)
            val points = trip.points

            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val segSpeedMps = (p0.speedMps + p1.speedMps) * 0.5f
                val bracket = TripSpeedColorScale.bracketForSpeedMps(segSpeedMps)

                val isHighlighted = selectedLeg == null ||
                    (i >= selectedLeg.startPointIndex &&
                        (i < selectedLeg.endPointIndex ||
                            (selectedLeg.startPointIndex == selectedLeg.endPointIndex && i == selectedLeg.startPointIndex)))

                val segOpacity = if (isHighlighted) 1.0 else 0.26
                val segWidth = if (selectedLeg != null && isHighlighted) {
                    (bracket.lineWidth + 1.0f).toDouble()
                } else {
                    bracket.lineWidth.toDouble()
                }

                val feature = Feature.fromGeometry(
                    LineString.fromLngLats(
                        listOf(
                            Point.fromLngLat(p0.lon, p0.lat),
                            Point.fromLngLat(p1.lon, p1.lat)
                        )
                    )
                ).apply {
                    addStringProperty(PROP_COLOR, bracket.hexColor)
                    addNumberProperty(PROP_WIDTH, segWidth)
                    addNumberProperty(PROP_OPACITY, segOpacity)
                }

                if (isHighlighted) {
                    highlightedFeatures += feature
                } else {
                    dimmedFeatures += feature
                }
            }

            val orderedSegments = ArrayList<Feature>(dimmedFeatures.size + highlightedFeatures.size)
            orderedSegments.addAll(dimmedFeatures)
            orderedSegments.addAll(highlightedFeatures)
            segmentsSource.setGeoJson(FeatureCollection.fromFeatures(orderedSegments))

            val markerFeatures = ArrayList<Feature>(2 + trip.pauses.size)
            val startPt = points.firstOrNull()?.let { GeoPoint(it.lat, it.lon) } ?: trip.startLocation
            val endPt = points.lastOrNull()?.let { GeoPoint(it.lat, it.lon) } ?: trip.endLocation

            markerFeatures += Feature.fromGeometry(
                Point.fromLngLat(startPt.lon, startPt.lat)
            ).apply {
                addStringProperty(PROP_ICON_ID, MapBitmapFactory.ID_TRIP_START)
            }
            markerFeatures += Feature.fromGeometry(
                Point.fromLngLat(endPt.lon, endPt.lat)
            ).apply {
                addStringProperty(PROP_ICON_ID, MapBitmapFactory.ID_TRIP_END)
            }
            for (pause in trip.pauses) {
                markerFeatures += Feature.fromGeometry(
                    Point.fromLngLat(pause.location.lon, pause.location.lat)
                ).apply {
                    addStringProperty(PROP_ICON_ID, MapBitmapFactory.ID_TRIP_PAUSE)
                    addStringProperty(PROP_PAUSE_ID, pause.id)
                }
            }
            markersSource.setGeoJson(FeatureCollection.fromFeatures(markerFeatures))
        }

        val inspectSig = trip.id.hashCode() * 31 + (inspectedPointIndex ?: -1)
        if (inspectSig != lastTripInspectSignature) {
            lastTripInspectSignature = inspectSig
            val inspectedPt = inspectedPointIndex?.let { trip.points.getOrNull(it) }
            if (inspectedPt != null) {
                inspectSource.setGeoJson(
                    FeatureCollection.fromFeature(
                        Feature.fromGeometry(Point.fromLngLat(inspectedPt.lon, inspectedPt.lat))
                    )
                )
            } else {
                inspectSource.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            }
        }
    }

    private fun updateVehicleTarget(
        targetLoc: GeoPoint,
        targetBearing: Float,
        speedMps: Float
    ) {
        currentPuckSpeedMps = speedMps

        val prevLoc = currentPuckLoc
        if (prevLoc == null) {
            currentPuckLoc = targetLoc
            currentPuckBearing = targetBearing
            lastTelemetryUpdateMs = System.currentTimeMillis()
            pushVehicleGeoJson(targetLoc, targetBearing)
            onPuckFrame(targetLoc, targetBearing, speedMps)
            return
        }

        // Skip redundant animation if telemetry didn't actually move or rotate
        val movedMeters = haversineMeters(prevLoc, targetLoc)
        val bearingDelta = kotlin.math.abs(shortestAngleDelta(currentPuckBearing, targetBearing))
        if (movedMeters < 0.08 && bearingDelta < 0.3f) {
            return
        }

        // Teleport immediately on huge jumps (e.g., resetting demo/sim start > 1.5km)
        if (movedMeters > 1500.0) {
            puckAnimator?.cancel()
            currentPuckLoc = targetLoc
            currentPuckBearing = targetBearing
            lastTelemetryUpdateMs = System.currentTimeMillis()
            pushVehicleGeoJson(targetLoc, targetBearing)
            onPuckFrame(targetLoc, targetBearing, speedMps)
            return
        }

        val now = System.currentTimeMillis()
        val elapsedSinceLast = (now - lastTelemetryUpdateMs).coerceIn(50L, 1100L)
        lastTelemetryUpdateMs = now

        startPuckLoc = prevLoc
        targetPuckLoc = targetLoc
        startPuckBearing = currentPuckBearing
        targetPuckBearing = targetBearing

        puckAnimator?.cancel()
        puckAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = elapsedSinceLast.coerceIn(65L, 950L)
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                if (isDisposed) return@addUpdateListener
                val sLoc = startPuckLoc ?: return@addUpdateListener
                val eLoc = targetPuckLoc ?: return@addUpdateListener
                val t = anim.animatedValue as Float
                val interpLoc = GeoPoint(
                    lat = sLoc.lat + (eLoc.lat - sLoc.lat) * t,
                    lon = sLoc.lon + (eLoc.lon - sLoc.lon) * t
                )
                val interpBearing = lerpAngleDegrees(startPuckBearing, targetPuckBearing, t)
                currentPuckLoc = interpLoc
                currentPuckBearing = interpBearing
                pushVehicleGeoJson(interpLoc, interpBearing)
                onPuckFrame(interpLoc, interpBearing, currentPuckSpeedMps)
            }
            start()
        }
    }

    private fun pushVehicleGeoJson(loc: GeoPoint, bearingDegrees: Float) {
        val currentStyle = style ?: return
        if (isDisposed || !currentStyle.isFullyLoaded) return
        val source = currentStyle.getSourceAs<GeoJsonSource>(SRC_VEHICLE) ?: return
        source.setGeoJson(
            FeatureCollection.fromFeature(
                Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat)).apply {
                    addNumberProperty(PROP_BEARING, bearingDegrees.toDouble())
                }
            )
        )
    }

    private fun animateHeatmapOpacity(target: Float) {
        val currentStyle = style ?: return
        val layer = currentStyle.getLayerAs<HeatmapLayer>(LAYER_HEATMAP) ?: return
        val start = if (target > 0f) 0f else HEATMAP_TARGET_OPACITY
        heatmapFadeAnimator?.cancel()
        heatmapFadeAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = ClearwayMotion.HudTransitionMs.toLong()
            interpolator = easeOutCubic
            addUpdateListener { anim ->
                if (isDisposed) return@addUpdateListener
                layer.setProperties(heatmapOpacity(anim.animatedValue as Float))
            }
            start()
        }
    }

    private fun startPulseAnimator() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1900L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = easeOutCubic
            addUpdateListener { anim ->
                val currentStyle = style ?: return@addUpdateListener
                if (isDisposed || !currentStyle.isFullyLoaded) return@addUpdateListener
                val layer = currentStyle.getLayerAs<CircleLayer>(LAYER_SITUATION_PULSE) ?: return@addUpdateListener
                val t = anim.animatedValue as Float
                val radius = 13f + t * 20f
                val fillAlpha = (1f - t) * 0.22f
                val strokeAlpha = (1f - t) * 0.44f
                layer.setProperties(
                    circleRadius(radius),
                    circleOpacity(fillAlpha),
                    circleStrokeOpacity(strokeAlpha)
                )
            }
            start()
        }
    }

    // -------------------------------------------------------------------------
    // Local pure-math helpers (zero cross-worker signature fragility)
    // -------------------------------------------------------------------------

    private fun slicePolyline(points: List<GeoPoint>, fraction: Float): List<GeoPoint> {
        if (points.size < 2 || fraction >= 0.999f) return points
        if (fraction <= 0f) return emptyList()

        val segLengths = DoubleArray(points.size - 1)
        var total = 0.0
        for (i in 0 until points.lastIndex) {
            val d = haversineMeters(points[i], points[i + 1])
            segLengths[i] = d
            total += d
        }
        if (total <= 0.01) return listOf(points.first(), points.last())

        val targetDist = total * fraction
        val result = ArrayList<GeoPoint>(points.size)
        result.add(points.first())

        var acc = 0.0
        for (i in 0 until points.lastIndex) {
            val seg = segLengths[i]
            if (acc + seg >= targetDist) {
                val localT = if (seg > 0.0) ((targetDist - acc) / seg).coerceIn(0.0, 1.0) else 0.0
                val a = points[i]
                val b = points[i + 1]
                result.add(
                    GeoPoint(
                        lat = a.lat + (b.lat - a.lat) * localT,
                        lon = a.lon + (b.lon - a.lon) * localT
                    )
                )
                return result
            }
            acc += seg
            result.add(points[i + 1])
        }
        return result
    }

    private fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * r * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    private fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
        var delta = ((toDeg - fromDeg + 540f) % 360f) - 180f
        if (delta < -180f) delta += 360f
        return delta
    }

    private fun lerpAngleDegrees(fromDeg: Float, toDeg: Float, t: Float): Float {
        val delta = shortestAngleDelta(fromDeg, toDeg)
        return (fromDeg + delta * t + 360f) % 360f
    }

    companion object {
        private const val BASEMAP_LAYER_HIGHWAY_MINOR = "highway_minor"

        private const val SRC_HEATMAP = "clearway-src-heatmap"
        private const val SRC_ALT_ROUTES = "clearway-src-alt-routes"
        private const val SRC_ACTIVE_ROUTE = "clearway-src-active-route"
        private const val SRC_TRAFFIC_SEGMENTS = "clearway-src-traffic-segments"
        private const val SRC_SITUATION_PULSE = "clearway-src-situation-pulse"
        private const val SRC_SITUATIONS = "clearway-src-situations"
        private const val SRC_DELAY_PILLS = "clearway-src-delay-pills"
        private const val SRC_DESTINATION = "clearway-src-destination"
        private const val SRC_DRIVER_TRAIL_SEGMENTS = "clearway-src-driver-trail"
        private const val SRC_DRIVER_TRAIL_PIXEL = "clearway-src-driver-trail-pixel"
        private const val SRC_VEHICLE = "clearway-src-vehicle"
        private const val SRC_TRIP_REVIEW_SEGMENTS = "clearway-src-trip-review-segments"
        private const val SRC_TRIP_REVIEW_MARKERS = "clearway-src-trip-review-markers"
        private const val SRC_TRIP_REVIEW_INSPECT = "clearway-src-trip-review-inspect"

        const val LAYER_HEATMAP = "clearway-layer-heatmap"
        const val LAYER_ALT_ROUTES_CASING = "clearway-layer-alt-routes-casing"
        const val LAYER_ALT_ROUTES_CORE = "clearway-layer-alt-routes-core"
        const val LAYER_ACTIVE_ROUTE_CASING = "clearway-layer-active-route-casing"
        const val LAYER_ACTIVE_ROUTE_CORE = "clearway-layer-active-route-core"
        const val LAYER_TRAFFIC_SEGMENTS = "clearway-layer-traffic-segments"
        const val LAYER_SITUATION_PULSE = "clearway-layer-situation-pulse"
        const val LAYER_SITUATIONS = "clearway-layer-situations"
        const val LAYER_DELAY_PILLS = "clearway-layer-delay-pills"
        const val LAYER_DESTINATION = "clearway-layer-destination"
        const val LAYER_DRIVER_TRAIL_GLOW = "clearway-layer-driver-trail-glow"
        const val LAYER_DRIVER_TRAIL_CORE = "clearway-layer-driver-trail-core"
        const val LAYER_DRIVER_TRAIL_PIXEL = "clearway-layer-driver-trail-pixel"
        const val LAYER_VEHICLE = "clearway-layer-vehicle"
        const val LAYER_TRIP_REVIEW_CASING = "clearway-layer-trip-review-casing"
        const val LAYER_TRIP_REVIEW_CORE = "clearway-layer-trip-review-core"
        const val LAYER_TRIP_REVIEW_MARKERS = "clearway-layer-trip-review-markers"
        const val LAYER_TRIP_REVIEW_INSPECT = "clearway-layer-trip-review-inspect"

        private const val PROP_INTENSITY = "intensity"
        private const val PROP_ROUTE_ID = "routeId"
        private const val PROP_SITUATION_ID = "situationId"
        private const val PROP_PAUSE_ID = "pauseId"
        private const val PROP_ICON_ID = "iconId"
        private const val PROP_COLOR = "color"
        private const val PROP_WIDTH = "width"
        private const val PROP_OPACITY = "opacity"
        private const val PROP_GLOW_WIDTH = "glowWidth"
        private const val PROP_GLOW_OPACITY = "glowOpacity"
        private const val PROP_BEARING = "bearing"

        private const val COLOR_TRIP_CASING = "#111316"
        private const val COLOR_TRAFFIC_RED = "#E12D39"
        private const val COLOR_ROADWORK_AMBER = "#F59E0B"

        private val RAINBOW_COLORS = arrayOf(
            "#FF3B30",
            "#FF9500",
            "#FFCC00",
            "#34C759",
            "#00C7BE",
            "#AF52DE"
        )

        private const val HEATMAP_TARGET_OPACITY = 0.86f
    }
}
