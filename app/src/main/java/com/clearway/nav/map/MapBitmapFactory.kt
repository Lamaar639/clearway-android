package com.clearway.nav.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import java.util.concurrent.ConcurrentHashMap

/**
 * Generates and caches crisp, high-DPI [Bitmap] assets for MapLibre symbol layers.
 *
 * All assets are drawn with density-scaled [Canvas] primitives matching the dark
 * Clearway visual system: dark-disc vehicle puck with white chevron, blue/charcoal
 * destination lollipop pin, circular road-situation badges, and compact delay pills.
 */
internal class MapBitmapFactory(private val density: Float) {

    private val cache = ConcurrentHashMap<String, Bitmap>()

    companion object {
        const val ID_VEHICLE_PUCK = "clearway_vehicle_puck"
        const val ID_DEST_PIN_PREVIEW = "clearway_dest_pin_preview"
        const val ID_DEST_PIN_NAV = "clearway_dest_pin_nav"

        fun situationIconId(type: SituationType, severity: Severity): String =
            "clearway_sit_${type.name.lowercase()}_${severity.name.lowercase()}"

        fun delayPillIconId(label: String, severity: Severity): String {
            val sanitized = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            return "clearway_pill_${severity.name.lowercase()}_$sanitized"
        }

        private val COLOR_OBSIDIAN = Color.parseColor("#111316")
        private val COLOR_PUCK_CORE = Color.parseColor("#1B1F24")
        private val COLOR_CRISP_WHITE = Color.parseColor("#F5F7FA")
        private val COLOR_GO_BLUE_BRIGHT = Color.parseColor("#276EF1")
        private val COLOR_RING_DARK = Color.parseColor("#181A1E")
        private val COLOR_TRAFFIC_RED = Color.parseColor("#E12D39")
        private val COLOR_ROADWORK_AMBER = Color.parseColor("#F59E0B")
        private val COLOR_PILL_AMBER = Color.parseColor("#D97706")
        private val COLOR_SHADOW = Color.argb(115, 0, 0, 0)
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = value * density

    fun vehiclePuck(): Bitmap = cache.getOrPut(ID_VEHICLE_PUCK) {
        val sizePx = dp(52f).toInt().coerceAtLeast(32)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f

        // Soft outer shadow halo
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 0, 0, 0)
            style = Paint.Style.FILL
            setShadowLayer(dp(4.5f), 0f, dp(1.5f), Color.argb(135, 0, 0, 0))
        }
        val outerRadius = dp(18f)
        canvas.drawCircle(cx, cy, outerRadius, shadowPaint)

        // Crisp thick white outer ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_CRISP_WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, outerRadius, ringPaint)

        // Dark charcoal inner disc
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PUCK_CORE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, outerRadius - dp(3.1f), discPaint)

        // Razor-sharp white navigation chevron pointing UP (north = 0°)
        val chevron = Path().apply {
            moveTo(cx, cy - dp(8.8f))
            lineTo(cx + dp(6.8f), cy + dp(6.6f))
            lineTo(cx, cy + dp(2.8f))
            lineTo(cx - dp(6.8f), cy + dp(6.6f))
            close()
        }
        val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_CRISP_WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(chevron, chevronPaint)

        bitmap
    }

    /**
     * Renders the destination lollipop pin anchored at its bottom ground dot.
     * Blue (`#276EF1`) during route preview, obsidian charcoal (`#111316`) during active nav.
     */
    fun destinationPin(isNavigating: Boolean): Bitmap {
        val key = if (isNavigating) ID_DEST_PIN_NAV else ID_DEST_PIN_PREVIEW
        return cache.getOrPut(key) {
            val widthPx = dp(46f).toInt().coerceAtLeast(32)
            val heightPx = dp(60f).toInt().coerceAtLeast(42)
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val cx = widthPx / 2f

            val pinColor = if (isNavigating) COLOR_OBSIDIAN else COLOR_GO_BLUE_BRIGHT
            val headRadius = dp(15.5f)
            val headCenterY = dp(20f)
            val anchorY = heightPx - dp(6f)
            val anchorRadius = dp(4.5f)

            // Subtle drop shadow behind head
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, 0, 0, 0)
                style = Paint.Style.FILL
                setShadowLayer(dp(4f), 0f, dp(2f), Color.argb(120, 0, 0, 0))
            }
            canvas.drawCircle(cx, headCenterY, headRadius, shadowPaint)

            // Thin vertical stem connecting head to ground anchor
            val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pinColor
                style = Paint.Style.STROKE
                strokeWidth = dp(2.8f)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(cx, headCenterY + headRadius - dp(2f), cx, anchorY, stemPaint)

            // Ground anchor dot with crisp white border
            val anchorBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, anchorY, anchorRadius + dp(1.5f), anchorBorderPaint)

            val anchorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pinColor
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, anchorY, anchorRadius, anchorFillPaint)

            // Inner white pinpoint dot inside anchor for sharp precision
            val anchorCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, anchorY, dp(1.4f), anchorCorePaint)

            // Lollipop circular head
            val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pinColor
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, headCenterY, headRadius, headPaint)

            // Subtle thin outline on dark navigating pin so it reads clearly against dark roads
            if (isNavigating) {
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(140, 245, 247, 250)
                    style = Paint.Style.STROKE
                    strokeWidth = dp(1.2f)
                }
                canvas.drawCircle(cx, headCenterY, headRadius, borderPaint)
            }

            // Centered crisp white square (■)
            val squareHalf = dp(4.0f)
            val squareRect = RectF(
                cx - squareHalf,
                headCenterY - squareHalf,
                cx + squareHalf,
                headCenterY + squareHalf
            )
            val squarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(squareRect, dp(1.1f), dp(1.1f), squarePaint)

            bitmap
        }
    }

    /**
     * Renders a crisp circular high-DPI badge representing a [RoadSituation].
     */
    fun situationPin(type: SituationType, severity: Severity): Bitmap {
        val key = situationIconId(type, severity)
        return cache.getOrPut(key) {
            val sizePx = dp(34f).toInt().coerceAtLeast(24)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val cx = sizePx / 2f
            val cy = sizePx / 2f
            val outerR = dp(13f)

            val badgeColor = when (type) {
                SituationType.ROADWORKS -> COLOR_ROADWORK_AMBER
                SituationType.CLOSURE -> COLOR_TRAFFIC_RED
                SituationType.ACCIDENT -> COLOR_TRAFFIC_RED
                SituationType.CONGESTION -> if (severity == Severity.MODERATE) COLOR_PILL_AMBER else COLOR_TRAFFIC_RED
                SituationType.HAZARD -> if (severity == Severity.CRITICAL || severity == Severity.HIGH) COLOR_TRAFFIC_RED else COLOR_ROADWORK_AMBER
            }

            // Soft shadow + dark outer ring
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_RING_DARK
                style = Paint.Style.FILL
                setShadowLayer(dp(2.5f), 0f, dp(1.2f), COLOR_SHADOW)
            }
            canvas.drawCircle(cx, cy, outerR, shadowPaint)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = badgeColor
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, outerR - dp(1.6f), fillPaint)

            val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }

            when (type) {
                SituationType.ROADWORKS -> {
                    // Crisp traffic cone glyph
                    val cone = Path().apply {
                        moveTo(cx - dp(1.6f), cy - dp(5.2f))
                        lineTo(cx + dp(1.6f), cy - dp(5.2f))
                        lineTo(cx + dp(4.5f), cy + dp(3.8f))
                        lineTo(cx - dp(4.5f), cy + dp(3.8f))
                        close()
                    }
                    canvas.drawPath(cone, glyphPaint)

                    // Amber stripe cutout across cone
                    val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = badgeColor
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.6f)
                    }
                    canvas.drawLine(cx - dp(3.2f), cy - dp(0.6f), cx + dp(3.2f), cy - dp(0.6f), stripePaint)

                    // Cone base bar
                    val base = RectF(cx - dp(5.8f), cy + dp(3.4f), cx + dp(5.8f), cy + dp(5.2f))
                    canvas.drawRoundRect(base, dp(0.9f), dp(0.9f), glyphPaint)
                }

                SituationType.CLOSURE -> {
                    // No-entry horizontal bar
                    val bar = RectF(cx - dp(5.6f), cy - dp(2.0f), cx + dp(5.6f), cy + dp(2.0f))
                    canvas.drawRoundRect(bar, dp(1.2f), dp(1.2f), glyphPaint)
                }

                SituationType.ACCIDENT -> {
                    // Crisp exclamation warning badge
                    val tri = Path().apply {
                        moveTo(cx, cy - dp(5.8f))
                        lineTo(cx + dp(6.0f), cy + dp(4.6f))
                        lineTo(cx - dp(6.0f), cy + dp(4.6f))
                        close()
                    }
                    canvas.drawPath(tri, glyphPaint)

                    val bangPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = badgeColor
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.7f)
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawLine(cx, cy - dp(2.0f), cx, cy + dp(1.1f), bangPaint)
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = badgeColor
                        style = Paint.Style.FILL
                    }
                    canvas.drawCircle(cx, cy + dp(3.0f), dp(1.0f), dotPaint)
                }

                SituationType.CONGESTION -> {
                    // Compact stacked double chevron pointing up (matching traffic pill glyph)
                    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_CRISP_WHITE
                        style = Paint.Style.STROKE
                        strokeWidth = dp(2.0f)
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    val topChev = Path().apply {
                        moveTo(cx - dp(4.0f), cy + dp(0.1f))
                        lineTo(cx, cy - dp(3.7f))
                        lineTo(cx + dp(4.0f), cy + dp(0.1f))
                    }
                    val botChev = Path().apply {
                        moveTo(cx - dp(4.0f), cy + dp(3.9f))
                        lineTo(cx, cy + dp(0.1f))
                        lineTo(cx + dp(4.0f), cy + dp(3.9f))
                    }
                    canvas.drawPath(topChev, strokePaint)
                    canvas.drawPath(botChev, strokePaint)
                }

                SituationType.HAZARD -> {
                    // Crisp hollow warning triangle with exclamation
                    val triStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_CRISP_WHITE
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.8f)
                        strokeJoin = Paint.Join.ROUND
                    }
                    val tri = Path().apply {
                        moveTo(cx, cy - dp(5.4f))
                        lineTo(cx + dp(5.4f), cy + dp(4.3f))
                        lineTo(cx - dp(5.4f), cy + dp(4.3f))
                        close()
                    }
                    canvas.drawPath(tri, triStroke)
                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_CRISP_WHITE
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.6f)
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawLine(cx, cy - dp(1.7f), cx, cy + dp(1.0f), linePaint)
                    canvas.drawCircle(cx, cy + dp(2.6f), dp(0.9f), glyphPaint)
                }
            }

            bitmap
        }
    }

    /**
     * Renders a sleek capsule delay callout pill (`#E12D39` crimson or `#D97706` amber)
     * with stacked chevrons and bold tabular white text (e.g. `"1–2 min"` or `"3 min"`).
     */
    fun delayPill(label: String, severity: Severity): Bitmap {
        val key = delayPillIconId(label, severity)
        return cache.getOrPut(key) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                textSize = sp(11.5f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                fontFeatureSettings = "tnum"
            }
            val textWidth = textPaint.measureText(label)
            val horizontalPad = dp(9.5f)
            val iconWidth = dp(12.5f)
            val iconGap = dp(5.0f)
            val pillHeight = dp(24f)
            val shadowPad = dp(4f)

            val pillWidth = horizontalPad + iconWidth + iconGap + textWidth + horizontalPad
            val bmpWidth = (pillWidth + shadowPad * 2).toInt().coerceAtLeast(48)
            val bmpHeight = (pillHeight + shadowPad * 2).toInt().coerceAtLeast(28)

            val bitmap = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val pillColor = when (severity) {
                Severity.CRITICAL, Severity.HIGH -> COLOR_TRAFFIC_RED
                else -> COLOR_PILL_AMBER
            }

            val rect = RectF(
                shadowPad,
                shadowPad,
                shadowPad + pillWidth,
                shadowPad + pillHeight
            )

            // Soft elevation shadow
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pillColor
                style = Paint.Style.FILL
                setShadowLayer(dp(3.0f), 0f, dp(1.2f), Color.argb(120, 0, 0, 0))
            }
            canvas.drawRoundRect(rect, pillHeight / 2f, pillHeight / 2f, bgPaint)

            // Crisp triple stacked chevron icon on the left
            val iconCx = rect.left + horizontalPad + iconWidth * 0.42f
            val iconCy = rect.centerY()
            val chevPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = dp(1.45f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val offsets = floatArrayOf(-dp(3.2f), 0f, dp(3.2f))
            for (dy in offsets) {
                val chev = Path().apply {
                    moveTo(iconCx - dp(3.3f), iconCy + dy + dp(1.5f))
                    lineTo(iconCx, iconCy + dy - dp(1.7f))
                    lineTo(iconCx + dp(3.3f), iconCy + dy + dp(1.5f))
                }
                canvas.drawPath(chev, chevPaint)
            }

            // Tabular white delay text
            val fm = textPaint.fontMetrics
            val textBaseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(
                label,
                rect.left + horizontalPad + iconWidth + iconGap,
                textBaseline,
                textPaint
            )

            bitmap
        }
    }

    fun clear() {
        for (bitmap in cache.values) {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
        cache.clear()
    }
}
