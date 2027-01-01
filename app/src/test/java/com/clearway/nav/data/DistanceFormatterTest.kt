package com.clearway.nav.data

import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DistanceFormatterTest {

    @Test
    fun formatDistance_imperialUk_feetYardsMiles() {
        // 200 ft ~= 60.96 m (< 300 ft)
        assertEquals("200 ft", DistanceFormatter.formatDistance(60.96, DistanceUnit.IMPERIAL_UK))
        // 350 yd ~= 320.04 m (< 0.25 mi)
        assertEquals("350 yd", DistanceFormatter.formatDistance(320.04, DistanceUnit.IMPERIAL_UK))
        // 2.3 mi ~= 3701.49 m
        assertEquals("2.3 mi", DistanceFormatter.formatDistance(3701.49, DistanceUnit.IMPERIAL_UK))
        // >= 10 mi rounds to whole miles
        assertEquals("14 mi", DistanceFormatter.formatDistance(22530.8, DistanceUnit.IMPERIAL_UK))
    }

    @Test
    fun formatDistance_metric_metersAndKilometers() {
        assertEquals("150 m", DistanceFormatter.formatDistance(152.0, DistanceUnit.METRIC))
        assertEquals("3.7 km", DistanceFormatter.formatDistance(3700.0, DistanceUnit.METRIC))
        assertEquals("12 km", DistanceFormatter.formatDistance(12100.0, DistanceUnit.METRIC))
        assertEquals("0 m", DistanceFormatter.formatDistance(-25.0, DistanceUnit.METRIC))
    }

    @Test
    fun formatDuration_minutesAndHours() {
        assertEquals("0 min", DistanceFormatter.formatDuration(0.0))
        assertEquals("1 min", DistanceFormatter.formatDuration(15.0))
        assertEquals("6 min", DistanceFormatter.formatDuration(360.0))
        assertEquals("1 hr", DistanceFormatter.formatDuration(3600.0))
        assertEquals("1 hr 12 min", DistanceFormatter.formatDuration(4320.0))
    }

    @Test
    fun formatSpeed_mphAndKmh() {
        // 30 mph = 13.4112 m/s
        assertEquals(30, DistanceFormatter.formatSpeed(13.4112f, DistanceUnit.IMPERIAL_UK))
        // 50 km/h = 13.8889 m/s
        assertEquals(50, DistanceFormatter.formatSpeed(13.8889f, DistanceUnit.METRIC))
        assertEquals(0, DistanceFormatter.formatSpeed(-3f, DistanceUnit.IMPERIAL_UK))
        assertEquals("mph", DistanceFormatter.speedUnitLabel(DistanceUnit.IMPERIAL_UK))
        assertEquals("km/h", DistanceFormatter.speedUnitLabel(DistanceUnit.METRIC))
    }

    @Test
    fun formatEtaClock_usesExplicitTimeZoneSafely() {
        val epoch = Instant.parse("2027-01-01T14:07:00Z").toEpochMilli()
        assertEquals("14:07", DistanceFormatter.formatEtaClock(epoch, ZoneId.of("UTC")))
        assertEquals("15:07", DistanceFormatter.formatEtaClock(epoch, ZoneId.of("Europe/Paris")))
    }
}
