package com.clearway.nav.data

import com.clearway.nav.domain.DrivingStats
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.MilestoneEffectStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingAchievementsEngineTest {

    @Test
    fun recordGpsStep_accumulatesNormalDistanceAndRejectsTeleport() {
        val engine = DrivingAchievementsEngine()
        var stats = DrivingStats()

        // ~111 m north step (valid)
        val r1 = engine.recordGpsStep(
            currentStats = stats,
            prevPoint = GeoPoint(53.9800, -1.0750),
            prevBearing = 0f,
            newPoint = GeoPoint(53.9810, -1.0750),
            newBearing = 0f,
            speedMps = 12f,
            mapTheme = MapTheme.SERIOUS,
            nowMs = 1_000L
        )
        stats = r1.stats
        assertTrue("Expected ~111 m, got ${stats.totalDistanceMeters}", stats.totalDistanceMeters in 105.0..118.0)

        // ~0.5 m stationary jitter (ignored)
        val r2 = engine.recordGpsStep(
            currentStats = stats,
            prevPoint = GeoPoint(53.9810, -1.0750),
            prevBearing = 0f,
            newPoint = GeoPoint(53.981004, -1.0750),
            newBearing = 0f,
            speedMps = 0f,
            mapTheme = MapTheme.SERIOUS,
            nowMs = 2_000L
        )
        assertEquals(stats.totalDistanceMeters, r2.stats.totalDistanceMeters, 0.001)

        // ~11 km GPS teleport jump (> 500 m, rejected!)
        val r3 = engine.recordGpsStep(
            currentStats = stats,
            prevPoint = GeoPoint(53.9810, -1.0750),
            prevBearing = 0f,
            newPoint = GeoPoint(54.0810, -1.0750),
            newBearing = 0f,
            speedMps = 15f,
            mapTheme = MapTheme.SERIOUS,
            nowMs = 3_000L
        )
        assertEquals(stats.totalDistanceMeters, r3.stats.totalDistanceMeters, 0.001)
    }

    @Test
    fun recordGpsStep_detectsSustainedLeftAndRightTurns_ignoresWobbleAndEnforcesCooldown() {
        val engine = DrivingAchievementsEngine()
        var stats = DrivingStats()
        val p0 = GeoPoint(53.9800, -1.0750)
        val p1 = GeoPoint(53.9801, -1.0750)

        // Small wobble (+/- 1.5 deg) is ignored
        stats = engine.recordGpsStep(stats, p0, 0f, p1, 1.5f, 8f, MapTheme.SERIOUS, 10_000L).stats
        stats = engine.recordGpsStep(stats, p0, 1.5f, p1, 0f, 8f, MapTheme.SERIOUS, 11_000L).stats
        assertEquals(0, stats.rightTurnCount)
        assertEquals(0, stats.leftTurnCount)

        // Sustained right turn (0 -> +35 -> +75 deg)
        stats = engine.recordGpsStep(stats, p0, 0f, p1, 35f, 8f, MapTheme.SERIOUS, 12_000L).stats
        stats = engine.recordGpsStep(stats, p0, 35f, p1, 75f, 8f, MapTheme.SERIOUS, 13_000L).stats
        assertEquals(1, stats.rightTurnCount)

        // Immediate second turn within 4000ms cooldown is ignored
        stats = engine.recordGpsStep(stats, p0, 75f, p1, 150f, 8f, MapTheme.SERIOUS, 15_000L).stats
        assertEquals(1, stats.rightTurnCount)

        // Sustained left turn after cooldown passes (+150 -> +110 -> +70 = -80 deg)
        stats = engine.recordGpsStep(stats, p0, 150f, p1, 110f, 8f, MapTheme.SERIOUS, 18_500L).stats
        stats = engine.recordGpsStep(stats, p0, 110f, p1, 70f, 8f, MapTheme.SERIOUS, 19_500L).stats
        assertEquals(1, stats.leftTurnCount)
    }

    @Test
    fun discoveryAndAchievements_unlockCelebrationsXpAndRankProgression() {
        val engine = DrivingAchievementsEngine()
        // Seed first area discovery -> unlocks area_1 (+80 XP + 25 discovery XP = 105 XP)
        val first = engine.recordGpsStep(
            currentStats = DrivingStats(),
            prevPoint = null,
            prevBearing = 0f,
            newPoint = GeoPoint(53.981, -1.075),
            newBearing = 0f,
            speedMps = 5f,
            mapTheme = MapTheme.RETRO_8BIT,
            nowMs = 1_000L
        )
        assertEquals(1, first.stats.exploredGridCells.size)
        assertTrue("area_1" in first.stats.unlockedAchievements)
        assertEquals(105, first.stats.totalXp)
        assertEquals(MilestoneEffectStyle.PIXEL_BURST, first.celebration?.effectStyle)

        // Second zone -> emits "New Area Discovered!" celebration
        val second = engine.recordGpsStep(
            currentStats = first.stats,
            prevPoint = GeoPoint(53.981, -1.075),
            prevBearing = 0f,
            newPoint = GeoPoint(53.991, -1.075),
            newBearing = 0f,
            speedMps = 5f,
            mapTheme = MapTheme.GAMER_NEON,
            nowMs = 5_000L
        )
        assertEquals(2, second.stats.exploredGridCells.size)
        assertTrue(second.celebration!!.isDiscovery)
        assertEquals("New Area Discovered!", second.celebration?.title)
        assertEquals(MilestoneEffectStyle.NEON_SPARKS, second.celebration?.effectStyle)

        // Style customization + report + trip push past level 2 (250+ XP)
        val styled = engine.recordStyleCustomized(second.stats, MapTheme.SERIOUS, 6_000L)
        assertTrue("style_custom" in styled.stats.unlockedAchievements)
        val reported = engine.recordRoadworkReported(styled.stats, MapTheme.SERIOUS, 7_000L)
        assertTrue("report_1" in reported.stats.unlockedAchievements)
        val tripped = engine.recordTripCompleted(reported.stats, MapTheme.SERIOUS, 8_000L)
        assertTrue("trip_1" in tripped.stats.unlockedAchievements)

        val rank = engine.rankFor(tripped.stats)
        assertTrue("Expected level >= 2, got ${rank.level}", rank.level >= 2)
        assertEquals(14, engine.evaluateProgress(tripped.stats).size)

        // Repeating report doesn't re-unlock report_1
        val secondReport = engine.recordRoadworkReported(tripped.stats, MapTheme.SERIOUS, 9_000L)
        assertNull(secondReport.celebration)
    }

    @Test
    fun savedPlacesStore_persistsDrivingStats() {
        val store = SavedPlacesStore(InMemoryStorage())
        val stats = DrivingStats(
            totalDistanceMeters = 3218.0,
            leftTurnCount = 4,
            rightTurnCount = 7,
            exploredGridCells = setOf("53.98,-1.08", "53.99,-1.08"),
            completedTripsCount = 1,
            roadworksReportedCount = 2,
            customizedStyleCount = 1,
            unlockedAchievements = mapOf("dist_1mi" to 12345L),
            totalXp = 320
        )
        store.saveDrivingStats(stats)
        assertEquals(stats, store.getDrivingStats())
        assertNotNull(store.getDrivingStats().unlockedAchievements["dist_1mi"])
    }
}
