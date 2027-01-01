package com.clearway.nav.data

import com.clearway.nav.domain.AchievementCategory
import com.clearway.nav.domain.AchievementDefinition
import com.clearway.nav.domain.AchievementProgress
import com.clearway.nav.domain.DrivingStats
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.MilestoneCelebration
import com.clearway.nav.domain.MilestoneEffectStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Catalog of 14 curated real-world driving achievements.
 */
object AchievementCatalog {
    val ALL: List<AchievementDefinition> = listOf(
        // Distance
        AchievementDefinition("dist_1mi", "First Mile", "Drive your first mile with Clearway", AchievementCategory.DISTANCE, 100, 1609, "distance"),
        AchievementDefinition("dist_10mi", "Local Cruiser", "Clock 10 miles on the road", AchievementCategory.DISTANCE, 200, 16093, "distance"),
        AchievementDefinition("dist_50mi", "Road Regular", "Log 50 miles of real-world driving", AchievementCategory.DISTANCE, 400, 80467, "distance"),
        AchievementDefinition("dist_100mi", "Century Driver", "Complete 100 miles with Clearway", AchievementCategory.DISTANCE, 750, 160934, "trophy"),
        // Turns
        AchievementDefinition("left_5", "Left-Hander", "Make 5 clean left turns", AchievementCategory.TURNS, 75, 5, "turn_left"),
        AchievementDefinition("left_25", "Apex Seeker", "Make 25 clean left turns", AchievementCategory.TURNS, 225, 25, "turn_left"),
        AchievementDefinition("right_5", "Right Stuff", "Make 5 clean right turns", AchievementCategory.TURNS, 75, 5, "turn_right"),
        AchievementDefinition("right_25", "Corner Carver", "Make 25 clean right turns", AchievementCategory.TURNS, 225, 25, "turn_right"),
        // Discovery
        AchievementDefinition("area_1", "First Discovery", "Explore your first map zone", AchievementCategory.DISCOVERY, 80, 1, "compass"),
        AchievementDefinition("area_5", "Town Scout", "Discover 5 unique map zones", AchievementCategory.DISCOVERY, 200, 5, "compass"),
        AchievementDefinition("area_15", "Region Explorer", "Discover 15 unique map zones", AchievementCategory.DISCOVERY, 450, 15, "map"),
        // Community & Style
        AchievementDefinition("style_custom", "Fresh Coat", "Customize your map theme, icon, or trail", AchievementCategory.COMMUNITY, 100, 1, "palette"),
        AchievementDefinition("report_1", "Road Guardian", "Report a live roadwork or hazard", AchievementCategory.COMMUNITY, 150, 1, "shield"),
        AchievementDefinition("trip_1", "Arrival Achieved", "Complete a guided navigation trip", AchievementCategory.COMMUNITY, 200, 1, "flag")
    )
}

/**
 * Computed driver rank and XP progress within the current level.
 */
data class DriverRankInfo(
    val level: Int,
    val title: String,
    val currentXp: Int,
    val xpIntoLevel: Int,
    val xpForNextLevel: Int,
    val progressFraction: Float
)

/**
 * Output of a stats mutation containing updated [DrivingStats] and any celebration to display.
 */
data class StatsUpdateResult(
    val stats: DrivingStats,
    val celebration: MilestoneCelebration?
)

/**
 * Tracks real-world driving stats, sustained left/right turns (with wobble filtering and
 * cooldown), new map zone discovery (`%.2f,%.2f` grid cells ~1.1 km), XP, rank progression,
 * and milestone celebrations.
 */
class DrivingAchievementsEngine {
    private var accumulatedTurnDeg: Float = 0f
    private var lastTurnTimestampMs: Long = Long.MIN_VALUE

    /** Resets transient turn tracking state (e.g., on new session). */
    fun resetTurnTracker() {
        accumulatedTurnDeg = 0f
        lastTurnTimestampMs = Long.MIN_VALUE
    }

    /**
     * Records a real GPS step, accumulating distance (ignoring noise < 2m and teleports > 500m),
     * detecting sustained left/right turns, discovering new ~1.1 km map zones, and unlocking
     * any newly satisfied achievements.
     */
    fun recordGpsStep(
        currentStats: DrivingStats,
        prevPoint: GeoPoint?,
        prevBearing: Float,
        newPoint: GeoPoint,
        newBearing: Float,
        speedMps: Float,
        mapTheme: MapTheme,
        nowMs: Long = System.currentTimeMillis()
    ): StatsUpdateResult {
        var distMeters = currentStats.totalDistanceMeters
        if (prevPoint != null) {
            val stepMeters = GeoMath.distanceMeters(prevPoint, newPoint)
            if (stepMeters in MIN_STEP_METERS..MAX_STEP_METERS) {
                distMeters += stepMeters
            }
        }

        // Sustained turn detection with speed gate, wobble filter, and 4s cooldown.
        var leftTurns = currentStats.leftTurnCount
        var rightTurns = currentStats.rightTurnCount
        if (speedMps >= MIN_TURN_SPEED_MPS) {
            val delta = signedAngleDiff(prevBearing, newBearing)
            if (abs(delta) >= MIN_DELTA_NOISE_DEG) {
                val cooldownReady = (lastTurnTimestampMs == Long.MIN_VALUE) || (nowMs - lastTurnTimestampMs >= TURN_COOLDOWN_MS)
                if (!cooldownReady) {
                    accumulatedTurnDeg = 0f
                } else {
                    // Reset accumulator if driver reverses turn direction sharply.
                    if ((accumulatedTurnDeg > 8f && delta < -12f) || (accumulatedTurnDeg < -8f && delta > 12f)) {
                        accumulatedTurnDeg = delta
                    } else {
                        accumulatedTurnDeg += delta
                    }

                    if (accumulatedTurnDeg in MIN_TURN_DEG..MAX_TURN_DEG) {
                        rightTurns++
                        accumulatedTurnDeg = 0f
                        lastTurnTimestampMs = nowMs
                    } else if (accumulatedTurnDeg in -MAX_TURN_DEG..-MIN_TURN_DEG) {
                        leftTurns++
                        accumulatedTurnDeg = 0f
                        lastTurnTimestampMs = nowMs
                    } else if (abs(accumulatedTurnDeg) > MAX_TURN_DEG) {
                        // Ignore extreme spin/glitch deltas
                        accumulatedTurnDeg = 0f
                    }
                }
            }
        } else {
            accumulatedTurnDeg = 0f
        }

        // Discovery grid (~1.1 km latitude cell)
        val cellKey = String.format(Locale.US, "%.2f,%.2f", newPoint.lat, newPoint.lon)
        val isNewCell = cellKey !in currentStats.exploredGridCells
        val updatedCells = if (isNewCell) currentStats.exploredGridCells + cellKey else currentStats.exploredGridCells
        val discoveryXp = if (isNewCell) DISCOVERY_XP else 0

        val candidateStats = currentStats.copy(
            totalDistanceMeters = distMeters,
            leftTurnCount = leftTurns,
            rightTurnCount = rightTurns,
            exploredGridCells = updatedCells,
            totalXp = currentStats.totalXp + discoveryXp
        )

        val discoveryCelebration = if (isNewCell) {
            MilestoneCelebration(
                id = "disc_${cellKey}_$nowMs",
                title = "New Area Discovered!",
                subtitle = "Zone #${updatedCells.size} added to your map",
                xpReward = DISCOVERY_XP,
                iconKey = "compass",
                effectStyle = effectStyleForTheme(mapTheme, isDiscovery = true),
                isDiscovery = true
            )
        } else {
            null
        }

        return evaluateUnlocks(candidateStats, mapTheme, nowMs, fallbackCelebration = discoveryCelebration)
    }

    fun recordRoadworkReported(
        currentStats: DrivingStats,
        mapTheme: MapTheme,
        nowMs: Long = System.currentTimeMillis()
    ): StatsUpdateResult {
        val updated = currentStats.copy(
            roadworksReportedCount = currentStats.roadworksReportedCount + 1,
            totalXp = currentStats.totalXp + REPORT_XP
        )
        return evaluateUnlocks(updated, mapTheme, nowMs, fallbackCelebration = null)
    }

    fun recordStyleCustomized(
        currentStats: DrivingStats,
        mapTheme: MapTheme,
        nowMs: Long = System.currentTimeMillis()
    ): StatsUpdateResult {
        val updated = currentStats.copy(
            customizedStyleCount = currentStats.customizedStyleCount + 1
        )
        return evaluateUnlocks(updated, mapTheme, nowMs, fallbackCelebration = null)
    }

    fun recordTripCompleted(
        currentStats: DrivingStats,
        mapTheme: MapTheme,
        nowMs: Long = System.currentTimeMillis()
    ): StatsUpdateResult {
        val updated = currentStats.copy(
            completedTripsCount = currentStats.completedTripsCount + 1,
            totalXp = currentStats.totalXp + TRIP_XP
        )
        return evaluateUnlocks(updated, mapTheme, nowMs, fallbackCelebration = null)
    }

    /**
     * Evaluates progress for all 14 curated achievements in [AchievementCatalog.ALL].
     */
    fun evaluateProgress(stats: DrivingStats): List<AchievementProgress> =
        AchievementCatalog.ALL.map { def ->
            AchievementProgress(
                definition = def,
                currentValue = metricValue(stats, def.id),
                unlockedAtMs = stats.unlockedAchievements[def.id]
            )
        }

    /**
     * Computes driver level, rank title, and XP progress bar data from [stats].
     */
    fun rankFor(stats: DrivingStats): DriverRankInfo {
        val xp = stats.totalXp.coerceAtLeast(0)
        val level = (xp / XP_PER_LEVEL) + 1
        val xpIntoLevel = xp % XP_PER_LEVEL
        val title = when {
            level <= 1 -> "Sunday Cruiser"
            level == 2 -> "City Navigator"
            level == 3 -> "Road Explorer"
            level in 4..5 -> "Highway Pro"
            level in 6..8 -> "Route Master"
            else -> "Clearway Legend"
        }
        return DriverRankInfo(
            level = level,
            title = title,
            currentXp = xp,
            xpIntoLevel = xpIntoLevel,
            xpForNextLevel = XP_PER_LEVEL,
            progressFraction = (xpIntoLevel.toFloat() / XP_PER_LEVEL.toFloat()).coerceIn(0f, 1f)
        )
    }

    /**
     * Maps the active [MapTheme] to its paired celebration particle effect style.
     */
    fun effectStyleForTheme(theme: MapTheme, isDiscovery: Boolean = false): MilestoneEffectStyle =
        when (theme) {
            MapTheme.RETRO_8BIT -> MilestoneEffectStyle.PIXEL_BURST
            MapTheme.GAMER_NEON -> MilestoneEffectStyle.NEON_SPARKS
            else -> if (isDiscovery) MilestoneEffectStyle.DISCOVERY_WAVE else MilestoneEffectStyle.CONFETTI
        }

    /**
     * Builds a preview celebration tailored to [theme] for the Driver Garage preview button.
     */
    fun buildPreviewCelebration(theme: MapTheme): MilestoneCelebration =
        MilestoneCelebration(
            id = "preview_${theme.name}_${System.nanoTime()}",
            title = "${theme.displayName} Effect",
            subtitle = "Ready for your next milestone",
            xpReward = 100,
            iconKey = when (theme) {
                MapTheme.RETRO_8BIT -> "trophy"
                MapTheme.GAMER_NEON -> "palette"
                else -> "compass"
            },
            effectStyle = effectStyleForTheme(theme, isDiscovery = false),
            isDiscovery = false
        )

    private fun evaluateUnlocks(
        stats: DrivingStats,
        mapTheme: MapTheme,
        nowMs: Long,
        fallbackCelebration: MilestoneCelebration?
    ): StatsUpdateResult {
        val unlockedMap = stats.unlockedAchievements.toMutableMap()
        val newlyUnlocked = ArrayList<AchievementDefinition>()
        var bonusXp = 0

        for (def in AchievementCatalog.ALL) {
            if (def.id in unlockedMap) continue
            if (metricValue(stats, def.id) >= def.targetValue) {
                unlockedMap[def.id] = nowMs
                newlyUnlocked.add(def)
                bonusXp += def.xpReward
            }
        }

        val finalStats = if (newlyUnlocked.isEmpty()) {
            stats
        } else {
            stats.copy(
                unlockedAchievements = unlockedMap,
                totalXp = stats.totalXp + bonusXp
            )
        }

        // Prioritize the highest-XP newly unlocked achievement over discovery wave.
        val celebration = newlyUnlocked
            .maxByOrNull { it.xpReward }
            ?.let { def ->
                MilestoneCelebration(
                    id = "ach_${def.id}_$nowMs",
                    title = def.title,
                    subtitle = def.description,
                    xpReward = def.xpReward,
                    iconKey = def.iconKey,
                    effectStyle = effectStyleForTheme(mapTheme, isDiscovery = false),
                    isDiscovery = false
                )
            }
            ?: fallbackCelebration

        return StatsUpdateResult(stats = finalStats, celebration = celebration)
    }

    private fun metricValue(stats: DrivingStats, id: String): Int = when (id) {
        "dist_1mi", "dist_10mi", "dist_50mi", "dist_100mi" -> stats.totalDistanceMeters.roundToInt()
        "left_5", "left_25" -> stats.leftTurnCount
        "right_5", "right_25" -> stats.rightTurnCount
        "area_1", "area_5", "area_15" -> stats.exploredGridCells.size
        "style_custom" -> stats.customizedStyleCount
        "report_1" -> stats.roadworksReportedCount
        "trip_1" -> stats.completedTripsCount
        else -> 0
    }

    private fun signedAngleDiff(from: Float, to: Float): Float {
        var delta = GeoMath.normalizeAngle(to) - GeoMath.normalizeAngle(from)
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    companion object {
        private const val MIN_STEP_METERS = 2.0
        private const val MAX_STEP_METERS = 500.0
        private const val MIN_TURN_SPEED_MPS = 2.2f
        private const val MIN_DELTA_NOISE_DEG = 2.5f
        private const val MIN_TURN_DEG = 52f
        private const val MAX_TURN_DEG = 150f
        private const val TURN_COOLDOWN_MS = 4_000L
        private const val DISCOVERY_XP = 25
        private const val REPORT_XP = 40
        private const val TRIP_XP = 60
        private const val XP_PER_LEVEL = 250
    }
}
