package com.clearway.nav.domain

import kotlinx.serialization.Serializable

/**
 * Geographic coordinate pair in WGS84 decimal degrees.
 */
@Serializable
data class GeoPoint(
    val lat: Double,
    val lon: Double
)

/**
 * High-level interaction state of the Clearway navigation screen.
 */
enum class AppMode {
    IDLE,
    FREE_DRIVE,
    SEARCH,
    ROUTE_PREVIEW,
    NAVIGATING
}

/**
 * Camera tracking behavior for the MapLibre map surface.
 */
enum class CameraMode {
    OVERVIEW,
    FOLLOW_HEADING,
    FREE_PAN,
    ROUTE_FIT
}

/**
 * Distance and speed display units.
 */
@Serializable
enum class DistanceUnit {
    IMPERIAL_UK,
    METRIC
}

/**
 * Category of road disruption or hazard shown on the map and route analysis.
 */
@Serializable
enum class SituationType {
    ROADWORKS,
    CONGESTION,
    CLOSURE,
    ACCIDENT,
    HAZARD
}

/**
 * Severity level for traffic segments and road situations.
 */
@Serializable
enum class Severity {
    LOW,
    MODERATE,
    HIGH,
    CRITICAL
}

/**
 * Provenance badge displayed to clarify live vs. simulated/user-reported incidents.
 */
@Serializable
enum class DataSourceBadge {
    LIVE_OSM,
    USER_REPORTED
}

/**
 * Normalized turn-by-turn maneuver type mapped from OSRM / routing instructions.
 */
enum class ManeuverType {
    STRAIGHT,
    SLIGHT_RIGHT,
    RIGHT,
    SHARP_RIGHT,
    SLIGHT_LEFT,
    LEFT,
    SHARP_LEFT,
    UTURN,
    ROUNDABOUT,
    MERGE,
    ARRIVE,
    DEPART
}

/**
 * A roadwork, congestion zone, closure, accident, or hazard rendered on the map.
 */
@Serializable
data class RoadSituation(
    val id: String,
    val type: SituationType,
    val severity: Severity,
    val title: String,
    val roadName: String,
    val description: String,
    val location: GeoPoint,
    val affectedSegment: List<GeoPoint> = emptyList(),
    val delayMinutes: Int = 0,
    val radiusMeters: Double = 280.0,
    val source: DataSourceBadge = DataSourceBadge.LIVE_OSM,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Weighted point used to feed the ambient dark-map traffic HeatmapLayer.
 */
data class TrafficHotspot(
    val id: String,
    val location: GeoPoint,
    val intensity: Float,
    val delayLabel: String? = null
)

/**
 * Geocoded or curated destination result shown in search and recents.
 */
@Serializable
data class SearchPlace(
    val id: String,
    val name: String,
    val subtitle: String,
    val location: GeoPoint,
    val category: String = "place"
)

/**
 * Pinned quick-access destination (e.g., Home, Work).
 */
@Serializable
data class SavedPlace(
    val label: String,
    val address: String,
    val location: GeoPoint,
    val iconKey: String
)

/**
 * Single turn-by-turn instruction step along a [NavRoute].
 */
data class RouteStep(
    val index: Int,
    val instruction: String,
    val roadName: String,
    val towardsRoad: String? = null,
    val maneuver: ManeuverType,
    val roundaboutExit: Int? = null,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val startLocation: GeoPoint,
    val geometry: List<GeoPoint>
)

/**
 * Contiguous stretch of a route affected by elevated traffic or disruption.
 */
data class TrafficSegment(
    val startIndex: Int,
    val endIndex: Int,
    val severity: Severity,
    val points: List<GeoPoint>
)

/**
 * Complete navigable route with geometry, steps, traffic overlays, and disruptions.
 */
data class NavRoute(
    val id: String,
    val label: String,
    val tag: String,
    val geometry: List<GeoPoint>,
    val steps: List<RouteStep>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val delaySeconds: Double = 0.0,
    val trafficSegments: List<TrafficSegment> = emptyList(),
    val intersectingSituations: List<RoadSituation> = emptyList()
)

/**
 * Actionable reroute proposal surfaced while navigating when a better or clearer option exists.
 */
data class RerouteOffer(
    val id: String,
    val headline: String,
    val badgeText: String,
    val badgeType: SituationType,
    val timeSavedMinutes: Int,
    val distanceDeltaMeters: Double,
    val affectedRoad: String,
    val alternateRoute: NavRoute,
    val expiresInSeconds: Int = 15
)

/**
 * Live or simulated vehicle kinematics and road context.
 */
data class VehicleTelemetry(
    val location: GeoPoint = GeoPoint(53.9591, -1.0815),
    val bearingDegrees: Float = 180f,
    val speedMps: Float = 0f,
    val speedLimitMph: Int = 0,
    val currentRoadName: String = "",
    val accuracyMeters: Float = 8f
)

/**
 * User-configurable map layer and navigation preferences.
 */
@Serializable
data class MapLayerPrefs(
    val showTrafficGlow: Boolean = true,
    val showRoadworks: Boolean = true,
    val showSpeedLimit: Boolean = true,
    val calmHudMode: Boolean = false,
    val distanceUnit: DistanceUnit = DistanceUnit.IMPERIAL_UK,
    val speedWarningThreshold: Int = 5,
    val offlineModeEnabled: Boolean = false
)

/**
 * Geographic bounding box representing a route corridor caching tile.
 */
@Serializable
data class CorridorBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
)

/**
 * Snapshot of device connectivity, manual offline mode, and persistent cache inventory.
 */
@Serializable
data class OfflineCacheStatus(
    val isOnline: Boolean = true,
    val forceOfflineMode: Boolean = false,
    val cachedPlacesCount: Int = 0,
    val cachedRoutesCount: Int = 0,
    val cachedSpeedZonesCount: Int = 0,
    val dataCacheBytes: Long = 0L,
    val mapRegionDownloaded: Boolean = false,
    val mapDownloadProgress: Float? = null,
    val mapDownloadedBytes: Long = 0L,
    val lastSyncedEpochMs: Long? = null,
    val corridorCacheProgress: Float? = null,
    val corridorCachedLabel: String? = null,
    val roadGraphEdgeCount: Int = 0
) {
    /** True when the user toggled offline mode on or the device has no active internet. */
    val isEffectivelyOffline: Boolean
        get() = forceOfflineMode || !isOnline
}

/**
 * Single immutable UI state snapshot observed by HUD, sheets, and map layers.
 */
data class NavUiState(
    val mode: AppMode = AppMode.FREE_DRIVE,
    val cameraMode: CameraMode = CameraMode.OVERVIEW,
    val vehicle: VehicleTelemetry = VehicleTelemetry(),
    val hasLocationPermission: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<SearchPlace> = emptyList(),
    val savedPlaces: List<SavedPlace> = emptyList(),
    val recentPlaces: List<SearchPlace> = emptyList(),
    val selectedDestination: SearchPlace? = null,
    val routes: List<NavRoute> = emptyList(),
    val selectedRouteId: String? = null,
    val isRouting: Boolean = false,
    val routeError: String? = null,
    val currentStepIndex: Int = 0,
    val distanceToNextManeuverMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val remainingDurationSeconds: Double = 0.0,
    val etaEpochMs: Long = 0L,
    val situations: List<RoadSituation> = emptyList(),
    val trafficHotspots: List<TrafficHotspot> = emptyList(),
    val selectedSituation: RoadSituation? = null,
    val activeRerouteOffer: RerouteOffer? = null,
    val toastMessage: String? = null,
    val showQuickReportSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val isBottomSheetExpanded: Boolean = false,
    val prefs: MapLayerPrefs = MapLayerPrefs(),
    val offlineStatus: OfflineCacheStatus = OfflineCacheStatus(),
    val isRefreshingSituations: Boolean = false
) {
    /** Currently selected route, falling back to the first available option. */
    val activeRoute: NavRoute?
        get() = routes.firstOrNull { it.id == selectedRouteId } ?: routes.firstOrNull()

    /** Current turn-by-turn step along [activeRoute]. */
    val currentStep: RouteStep?
        get() = activeRoute?.steps?.getOrNull(currentStepIndex)

    /** Upcoming turn-by-turn step after [currentStep], if any. */
    val nextStep: RouteStep?
        get() = activeRoute?.steps?.getOrNull(currentStepIndex + 1)
}

/**
 * One-shot imperative commands sent from ViewModel to the MapLibre renderer.
 */
sealed interface MapCameraCommand {
    data class FocusPoint(
        val point: GeoPoint,
        val zoom: Double = 14.5,
        val pitch: Double = 0.0,
        val bearing: Double = 0.0,
        val durationMs: Int = 650
    ) : MapCameraCommand

    data class FitRoute(
        val points: List<GeoPoint>,
        val topPaddingDp: Int = 96,
        val bottomPaddingDp: Int = 320,
        val durationMs: Int = 700
    ) : MapCameraCommand

    data class FollowVehicle(
        val location: GeoPoint,
        val bearing: Float,
        val speedMps: Float,
        val activeNav: Boolean
    ) : MapCameraCommand

    data object ResetNorth : MapCameraCommand
}
