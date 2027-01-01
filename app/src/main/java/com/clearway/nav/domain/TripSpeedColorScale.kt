package com.clearway.nav.domain

/**
 * Progressive 10-mph speed bracket linking speed ranges to map stroke colors and widths.
 */
data class SpeedColorBracket(
    val minMph: Int,
    val maxMphExclusive: Int?,
    val label: String,
    val hexColor: String,
    val argbInt: Int,
    val lineWidth: Float
)

/**
 * Pure-Kotlin 8-tier speed color scale progressing from bright playful sky-blue (0–10 mph)
 * through emerald, yellow, and orange to deep aggressive crimson (70+ mph).
 */
object TripSpeedColorScale {
    private const val MPS_TO_MPH = 2.23693629f

    val ALL_BRACKETS: List<SpeedColorBracket> = listOf(
        SpeedColorBracket(0, 10, "0–10", "#7EE8FA", 0xFF7EE8FA.toInt(), 5.2f),
        SpeedColorBracket(10, 20, "10–20", "#5CE1E6", 0xFF5CE1E6.toInt(), 5.6f),
        SpeedColorBracket(20, 30, "20–30", "#4ADE80", 0xFF4ADE80.toInt(), 6.0f),
        SpeedColorBracket(30, 40, "30–40", "#FACC15", 0xFFFACC15.toInt(), 6.5f),
        SpeedColorBracket(40, 50, "40–50", "#FB923C", 0xFFFB923C.toInt(), 7.0f),
        SpeedColorBracket(50, 60, "50–60", "#F95738", 0xFFF95738.toInt(), 7.6f),
        SpeedColorBracket(60, 70, "60–70", "#E11D48", 0xFFE11D48.toInt(), 8.2f),
        SpeedColorBracket(70, null, "70+", "#991B1B", 0xFF991B1B.toInt(), 8.8f)
    )

    /** Returns the [SpeedColorBracket] for a speed in miles per hour. */
    fun bracketForSpeedMph(speedMph: Float): SpeedColorBracket {
        val safe = if (speedMph.isFinite() && speedMph > 0f) speedMph else 0f
        return ALL_BRACKETS.firstOrNull { bracket ->
            val maxExcl = bracket.maxMphExclusive
            safe >= bracket.minMph && (maxExcl == null || safe < maxExcl)
        } ?: ALL_BRACKETS.last()
    }

    /** Returns the [SpeedColorBracket] for a speed in metres per second. */
    fun bracketForSpeedMps(speedMps: Float): SpeedColorBracket {
        val safe = if (speedMps.isFinite() && speedMps > 0f) speedMps else 0f
        return bracketForSpeedMph(safe * MPS_TO_MPH)
    }
}
