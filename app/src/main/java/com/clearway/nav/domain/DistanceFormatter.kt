package com.clearway.nav.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-JVM formatting helpers for UK Imperial and Metric navigation readouts.
 */
object DistanceFormatter {
    private const val METERS_PER_FOOT = 0.3048
    private const val METERS_PER_YARD = 0.9144
    private const val METERS_PER_MILE = 1609.344
    private const val MPS_TO_MPH = 2.23693629
    private const val MPS_TO_KMH = 3.6

    private val etaFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)

    /**
     * Formats [meters] according to [unit]:
     * - `IMPERIAL_UK`: rounded feet under 300 ft (`"200 ft"`), yards under 0.25 mi (`"350 yd"`),
     *   miles with one decimal up to 10 mi (`"2.3 mi"`), whole miles at 10 mi+ (`"14 mi"`).
     * - `METRIC`: rounded metres under 1000 m (`"150 m"`), kilometres with one decimal (`"3.7 km"`).
     */
    fun formatDistance(meters: Double, unit: DistanceUnit): String {
        val safeMeters = if (meters.isFinite()) max(0.0, meters) else 0.0
        return when (unit) {
            DistanceUnit.IMPERIAL_UK -> {
                val feet = safeMeters / METERS_PER_FOOT
                val miles = safeMeters / METERS_PER_MILE
                when {
                    feet < 300.0 -> {
                        val roundedFeet = when {
                            feet < 50.0 -> (feet / 10.0).roundToInt() * 10
                            else -> (feet / 50.0).roundToInt() * 50
                        }
                        "$roundedFeet ft"
                    }
                    miles < 0.25 -> {
                        val yards = safeMeters / METERS_PER_YARD
                        val roundedYards = ((yards / 10.0).roundToInt() * 10).coerceAtLeast(10)
                        "$roundedYards yd"
                    }
                    miles < 10.0 -> String.format(Locale.UK, "%.1f mi", miles)
                    else -> "${miles.roundToInt()} mi"
                }
            }
            DistanceUnit.METRIC -> {
                when {
                    safeMeters < 1000.0 -> {
                        val rounded = when {
                            safeMeters < 50.0 -> (safeMeters / 5.0).roundToInt() * 5
                            safeMeters < 200.0 -> (safeMeters / 10.0).roundToInt() * 10
                            else -> (safeMeters / 50.0).roundToInt() * 50
                        }
                        "$rounded m"
                    }
                    safeMeters < 10_000.0 -> String.format(Locale.UK, "%.1f km", safeMeters / 1000.0)
                    else -> "${(safeMeters / 1000.0).roundToInt()} km"
                }
            }
        }
    }

    /**
     * Formats duration in seconds into concise human-readable text (`"6 min"`, `"1 hr 12 min"`, `"2 hr"`).
     */
    fun formatDuration(seconds: Double): String {
        val safeSeconds = if (seconds.isFinite()) max(0.0, seconds) else 0.0
        val totalMinutes = (safeSeconds / 60.0).roundToInt().coerceAtLeast(if (safeSeconds > 0.0) 1 else 0)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours == 0 -> "$totalMinutes min"
            minutes == 0 -> "$hours hr"
            else -> "$hours hr $minutes min"
        }
    }

    /**
     * Formats an epoch millisecond timestamp as `"HH:mm"` in the specified [zoneId] (system default).
     */
    fun formatEtaClock(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).format(etaFormatter)
    }

    /**
     * Converts metres-per-second to rounded integer mph or km/h.
     */
    fun formatSpeed(speedMps: Float, unit: DistanceUnit): Int {
        val safe = if (speedMps.isFinite()) max(0f, speedMps) else 0f
        return when (unit) {
            DistanceUnit.IMPERIAL_UK -> (safe * MPS_TO_MPH).roundToInt()
            DistanceUnit.METRIC -> (safe * MPS_TO_KMH).roundToInt()
        }
    }

    /**
     * Returns short unit label for speedometer badges (`"mph"` or `"km/h"`).
     */
    fun speedUnitLabel(unit: DistanceUnit): String = when (unit) {
        DistanceUnit.IMPERIAL_UK -> "mph"
        DistanceUnit.METRIC -> "km/h"
    }
}
