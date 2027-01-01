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
    NAVIGATING,
    TRIP_REVIEW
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
 * Selectable vehicle marker style rendered on the MapLibre puck layer.
 */
@Serializable
enum class DriverIconStyle(val displayName: String) {
    CLASSIC_ARROW("Chevron"),
    SPORT_COUPE("GT Coupe"),
    PIXEL_KART("8-Bit Kart"),
    CYBER_SHIP("Neon Ship"),
    CUSTOM_IMAGE("Custom Photo")
}

/**
 * Selectable animated trail style rendered behind the vehicle puck.
 */
@Serializable
enum class DriverTrailStyle(val displayName: String) {
    NONE("Off"),
    NEON_PULSE("Neon Glow"),
    PIXEL_BLOCKS("8-Bit Pixel"),
    RAINBOW_RIBBON("Rainbow"),
    EMBER_SPARK("Ember"),
    ICE_COMET("Ice Comet")
}

/**
 * Selectable MapLibre cartography themes with paired default icon and trail styles.
 */
@Serializable
enum class MapTheme(
    val displayName: String,
    val tagline: String,
    val styleAssetUri: String,
    val isLightSurface: Boolean,
    val defaultIcon: DriverIconStyle,
    val defaultTrail: DriverTrailStyle
) {
    SERIOUS("Serious", "Signature charcoal cockpit", "asset://clearway_dark_style.json", false, DriverIconStyle.CLASSIC_ARROW, DriverTrailStyle.NONE),
    LIGHT("Light", "Crisp daylight map", "asset://clearway_light_style.json", true, DriverIconStyle.SPORT_COUPE, DriverTrailStyle.NONE),
    DARK("Midnight", "Deep OLED night drive", "asset://clearway_midnight_style.json", false, DriverIconStyle.SPORT_COUPE, DriverTrailStyle.ICE_COMET),
    RETRO_8BIT("8-Bit Retro", "Pixel arcade streets", "asset://clearway_8bit_style.json", false, DriverIconStyle.PIXEL_KART, DriverTrailStyle.PIXEL_BLOCKS),
    GAMER_NEON("Gamer Neon", "Synthwave cyan & magenta", "asset://clearway_gamer_style.json", false, DriverIconStyle.CYBER_SHIP, DriverTrailStyle.NEON_PULSE)
}

enum class AchievementCategory { DISTANCE, TURNS, DISCOVERY, COMMUNITY }

enum class MilestoneEffectStyle { CONFETTI, PIXEL_BURST, NEON_SPARKS, DISCOVERY_WAVE }

/**
 * Persisted cumulative real-world driving statistics and unlocked badges.
 */
@Serializable
data class DrivingStats(
    val totalDistanceMeters: Double = 0.0,
    val leftTurnCount: Int = 0,
    val rightTurnCount: Int = 0,
    val exploredGridCells: Set<String> = emptySet(),
    val completedTripsCount: Int = 0,
    val roadworksReportedCount: Int = 0,
    val customizedStyleCount: Int = 0,
    val unlockedAchievements: Map<String, Long> = emptyMap(),
    val totalXp: Int = 0
)

/**
 * Static definition of a Clearway driving achievement.
 */
data class AchievementDefinition(
    val id: String,
    val title: String,
    val description: String,
    val category: AchievementCategory,
    val xpReward: Int,
    val targetValue: Int,
    val iconKey: String
)

/**
 * Current unlock state and progress fraction for an [AchievementDefinition].
 */
data class AchievementProgress(
    val definition: AchievementDefinition,
    val currentValue: Int,
    val unlockedAtMs: Long?
) {
    val isUnlocked: Boolean get() = unlockedAtMs != null
    val progressFraction: Float
        get() = if (definition.targetValue <= 0) 1f else (currentValue.toFloat() / definition.targetValue.toFloat()).coerceIn(0f, 1f)
}

/**
 * Transient celebratory overlay payload shown when a milestone or new area unlocks.
 */
data class MilestoneCelebration(
    val id: String,
    val title: String,
    val subtitle: String,
    val xpReward: Int,
    val iconKey: String,
    val effectStyle: MilestoneEffectStyle,
    val isDiscovery: Boolean = false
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
    val offlineModeEnabled: Boolean = false,
    val mapTheme: MapTheme = MapTheme.SERIOUS,
    val driverIconStyle: DriverIconStyle = DriverIconStyle.CLASSIC_ARROW,
    val driverTrailStyle: DriverTrailStyle = DriverTrailStyle.NONE,
    val customDriverIconPath: String? = null,
    val customDriverIconVersion: Long = 0L,
    val milestoneEffectsEnabled: Boolean = true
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
 * Single recorded GPS sample inside a [RecordedTrip].
 */
@Serializable
data class TripTrackPoint(
    val lat: Double,
    val lon: Double,
    val timestampMs: Long,
    val speedMps: Float,
    val speedLimitMph: Int = 0,
    val roadName: String = "",
    val bearingDegrees: Float = 0f
)

/**
 * Detected extended stop/pause during a recorded journey.
 */
@Serializable
data class TripPause(
    val id: String,
    val location: GeoPoint,
    val roadName: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationSeconds: Long
)

/**
 * Aggregated road/speed-limit segment inside a [RecordedTrip].
 */
@Serializable
data class TripLegSummary(
    val index: Int,
    val roadName: String,
    val speedLimitMph: Int,
    val startPointIndex: Int,
    val endPointIndex: Int,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val averageSpeedMps: Float,
    val maxSpeedMps: Float
)

/**
 * Complete recorded journey persisted in Trip History and reviewed on the speed-colored map.
 */
@Serializable
data class RecordedTrip(
    val id: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startLabel: String,
    val endLabel: String,
    val startLocation: GeoPoint,
    val endLocation: GeoPoint,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Long,
    val movingDurationSeconds: Long,
    val pauseDurationSeconds: Long,
    val averageSpeedMps: Float,
    val movingAverageSpeedMps: Float,
    val maxSpeedMps: Float,
    val points: List<TripTrackPoint>,
    val pauses: List<TripPause>,
    val legs: List<TripLegSummary>,
    val isInProgress: Boolean = false
)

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
    val isRefreshingSituations: Boolean = false,
    val driverTrailPoints: List<GeoPoint> = emptyList(),
    val drivingStats: DrivingStats = DrivingStats(),
    val activeMilestone: MilestoneCelebration? = null,
    val showDriverProfileSheet: Boolean = false,
    val isRecordingTrip: Boolean = false,
    val recordedTrips: List<RecordedTrip> = emptyList(),
    val showTripHistorySheet: Boolean = false,
    val reviewTrip: RecordedTrip? = null,
    val inspectedTripPointIndex: Int? = null,
    val inspectedTripPause: TripPause? = null,
    val selectedTripLegIndex: Int? = null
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
