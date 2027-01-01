package com.clearway.nav.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Theme-matched color palette for active route, alternative routes, and destination accents.
 */
data class RouteThemePalette(
    val coreHex: String,
    val casingHex: String,
    val altCoreHex: String,
    val destAccentHex: String
)

/**
 * Generates and caches crisp, high-DPI [Bitmap] assets for MapLibre symbol layers.
 *
 * Includes 5 distinct driver icon styles (all pointing UP = north 0°):
 * - `CLASSIC_ARROW`: Signature dark disc with white ring & navigation chevron
 * - `SPORT_COUPE`: Sleek top-down GT coupe with swept windshield, headlights & tail bar
 * - `PIXEL_KART`: Chunky 16x16 retro 8-bit arcade racer (zero anti-aliasing)
 * - `CYBER_SHIP`: Synthwave cyan/magenta/violet interceptor with glowing thruster plumes
 * - `CUSTOM_IMAGE`: User-imported circular photo badge with white ring & north heading pip
 */
internal class MapBitmapFactory(private val density: Float) {

    private val cache = ConcurrentHashMap<String, Bitmap>()

    companion object {
        const val ID_VEHICLE_PUCK = "clearway_vehicle_puck"
        const val ID_SPORT_COUPE = "clearway_icon_sport_coupe"
        const val ID_PIXEL_KART = "clearway_icon_pixel_kart"
        const val ID_CYBER_SHIP = "clearway_icon_cyber_ship"
        const val ID_DEST_PIN_PREVIEW = "clearway_dest_pin_preview"
        const val ID_DEST_PIN_NAV = "clearway_dest_pin_nav"
        const val ID_TRIP_START = "clearway_trip_start"
        const val ID_TRIP_END = "clearway_trip_end"
        const val ID_TRIP_PAUSE = "clearway_trip_pause"
        const val ID_TRIP_INSPECT_DOT = "clearway_trip_inspect_dot"

        fun customDriverIconId(version: Long): String = "clearway_icon_custom_$version"

        fun destinationPreviewId(theme: MapTheme): String =
            "clearway_dest_pin_preview_${theme.name.lowercase()}"

        fun situationIconId(type: SituationType, severity: Severity): String =
            "clearway_sit_${type.name.lowercase()}_${severity.name.lowercase()}"

        fun delayPillIconId(label: String, severity: Severity): String {
            val sanitized = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            return "clearway_pill_${severity.name.lowercase()}_$sanitized"
        }

        fun routePaletteFor(theme: MapTheme): RouteThemePalette = when (theme) {
            MapTheme.SERIOUS -> RouteThemePalette(
                coreHex = "#EAECEF",
                casingHex = "#14181E",
                altCoreHex = "#C8D2DC",
                destAccentHex = "#276EF1"
            )
            MapTheme.LIGHT -> RouteThemePalette(
                coreHex = "#1B6CE5",
                casingHex = "#0F2952",
                altCoreHex = "#7FA7E8",
                destAccentHex = "#1B6CE5"
            )
            MapTheme.DARK -> RouteThemePalette(
                coreHex = "#E2E8F0",
                casingHex = "#05080F",
                altCoreHex = "#475569",
                destAccentHex = "#38BDF8"
            )
            MapTheme.RETRO_8BIT -> RouteThemePalette(
                coreHex = "#F4D35E",
                casingHex = "#0C1412",
                altCoreHex = "#68B684",
                destAccentHex = "#F97316"
            )
            MapTheme.GAMER_NEON -> RouteThemePalette(
                coreHex = "#00F5FF",
                casingHex = "#FF2E93",
                altCoreHex = "#7C3AED",
                destAccentHex = "#FF2E93"
            )
        }

        private val COLOR_OBSIDIAN = Color.parseColor("#111316")
        private val COLOR_PUCK_CORE = Color.parseColor("#1B1F24")
        private val COLOR_CRISP_WHITE = Color.parseColor("#F5F7FA")
        private val COLOR_RING_DARK = Color.parseColor("#181A1E")
        private val COLOR_TRAFFIC_RED = Color.parseColor("#E12D39")
        private val COLOR_ROADWORK_AMBER = Color.parseColor("#F59E0B")
        private val COLOR_PILL_AMBER = Color.parseColor("#D97706")
        private val COLOR_SHADOW = Color.argb(115, 0, 0, 0)
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = value * density

    /**
     * Returns a `(styleImageId, bitmap)` pair for the active [DriverIconStyle].
     * Includes [customVersion] in the custom image ID so MapLibre refreshes immediately on re-import.
     */
    fun driverIconBitmap(
        style: DriverIconStyle,
        customPath: String?,
        customVersion: Long
    ): Pair<String, Bitmap> = when (style) {
        DriverIconStyle.CLASSIC_ARROW -> ID_VEHICLE_PUCK to vehiclePuck()
        DriverIconStyle.SPORT_COUPE -> ID_SPORT_COUPE to sportCoupe()
        DriverIconStyle.PIXEL_KART -> ID_PIXEL_KART to pixelKart()
        DriverIconStyle.CYBER_SHIP -> ID_CYBER_SHIP to cyberShip()
        DriverIconStyle.CUSTOM_IMAGE -> {
            val loaded = customPath?.takeIf { it.isNotBlank() }?.let { path ->
                customPhotoBadge(path, customVersion)
            }
            if (loaded != null) {
                customDriverIconId(customVersion) to loaded
            } else {
                ID_VEHICLE_PUCK to vehiclePuck()
            }
        }
    }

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
     * Minimalist top-down GT sports coupe silhouette pointing UP (north = 0°).
     */
    private fun sportCoupe(): Bitmap = cache.getOrPut(ID_SPORT_COUPE) {
        val sizePx = dp(58f).toInt().coerceAtLeast(40)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f

        // Soft headlight glow beams ahead of car
        val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 255, 248, 220)
            style = Paint.Style.FILL
        }
        val leftBeam = Path().apply {
            moveTo(cx - dp(7.2f), cy - dp(16f))
            lineTo(cx - dp(11.5f), cy - dp(25f))
            lineTo(cx - dp(3.0f), cy - dp(25f))
            lineTo(cx - dp(4.0f), cy - dp(16f))
            close()
        }
        val rightBeam = Path().apply {
            moveTo(cx + dp(7.2f), cy - dp(16f))
            lineTo(cx + dp(11.5f), cy - dp(25f))
            lineTo(cx + dp(3.0f), cy - dp(25f))
            lineTo(cx + dp(4.0f), cy - dp(16f))
            close()
        }
        canvas.drawPath(leftBeam, beamPaint)
        canvas.drawPath(rightBeam, beamPaint)

        // Subtle dark tires peeking out slightly at wheel arches
        val tirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B0D10")
            style = Paint.Style.FILL
        }
        val wheelW = dp(3.2f)
        val wheelH = dp(7.2f)
        canvas.drawRoundRect(RectF(cx - dp(11.6f), cy - dp(13f), cx - dp(11.6f) + wheelW, cy - dp(13f) + wheelH), dp(1.2f), dp(1.2f), tirePaint)
        canvas.drawRoundRect(RectF(cx + dp(11.6f) - wheelW, cy - dp(13f), cx + dp(11.6f), cy - dp(13f) + wheelH), dp(1.2f), dp(1.2f), tirePaint)
        canvas.drawRoundRect(RectF(cx - dp(11.8f), cy + dp(6f), cx - dp(11.8f) + wheelW, cy + dp(6f) + wheelH), dp(1.2f), dp(1.2f), tirePaint)
        canvas.drawRoundRect(RectF(cx + dp(11.8f) - wheelW, cy + dp(6f), cx + dp(11.8f), cy + dp(6f) + wheelH), dp(1.2f), dp(1.2f), tirePaint)

        // Main sleek body with soft shadow + crisp metallic outline
        val bodyRect = RectF(cx - dp(10.0f), cy - dp(18.5f), cx + dp(10.0f), cy + dp(17.5f))
        val bodyShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.FILL
            setShadowLayer(dp(4.0f), 0f, dp(1.8f), Color.argb(145, 0, 0, 0))
        }
        canvas.drawRoundRect(bodyRect, dp(6.8f), dp(7.8f), bodyShadow)

        val bodyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = dp(1.2f)
        }
        canvas.drawRoundRect(bodyRect, dp(6.8f), dp(7.8f), bodyStroke)

        // Subtle hood aero stripe
        val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 56, 189, 248)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(cx - dp(1.3f), cy - dp(17.2f), cx + dp(1.3f), cy + dp(16.0f)),
            dp(0.8f), dp(0.8f), stripePaint
        )

        // Swept cyan-tinted cabin glass windshield
        val windshield = Path().apply {
            moveTo(cx - dp(7.2f), cy - dp(7.0f))
            quadTo(cx, cy - dp(10.0f), cx + dp(7.2f), cy - dp(7.0f))
            lineTo(cx + dp(5.8f), cy - dp(1.2f))
            lineTo(cx - dp(5.8f), cy - dp(1.2f))
            close()
        }
        val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            alpha = 205
            style = Paint.Style.FILL
        }
        canvas.drawPath(windshield, glassPaint)

        // Roof panel
        val roofPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(cx - dp(5.8f), cy - dp(1.2f), cx + dp(5.8f), cy + dp(7.8f)),
            dp(2.6f), dp(2.6f), roofPaint
        )

        // Rear window
        val rearGlass = Path().apply {
            moveTo(cx - dp(5.4f), cy + dp(7.8f))
            lineTo(cx + dp(5.4f), cy + dp(7.8f))
            lineTo(cx + dp(6.6f), cy + dp(12.2f))
            quadTo(cx, cy + dp(13.6f), cx - dp(6.6f), cy + dp(12.2f))
            close()
        }
        canvas.drawPath(rearGlass, glassPaint)

        // Twin warm-white headlights
        val headlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF8DC")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(cx - dp(7.8f), cy - dp(17.6f), cx - dp(3.0f), cy - dp(15.2f)), dp(1.0f), dp(1.0f), headlightPaint)
        canvas.drawRoundRect(RectF(cx + dp(3.0f), cy - dp(17.6f), cx + dp(7.8f), cy - dp(15.2f)), dp(1.0f), dp(1.0f), headlightPaint)

        // Crimson rear tail light bar
        val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EF4444")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(cx - dp(7.8f), cy + dp(15.0f), cx + dp(7.8f), cy + dp(17.2f)),
            dp(1.0f), dp(1.0f), tailPaint
        )

        bitmap
    }

    /**
     * Authentic chunky 16x16 pixel-art top-down arcade racer pointing UP (zero anti-aliasing).
     */
    private fun pixelKart(): Bitmap = cache.getOrPut(ID_PIXEL_KART) {
        val grid = 16
        val sizePx = dp(52f).toInt().coerceAtLeast(32)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cell = sizePx / grid.toFloat()

        // Palette chars:
        // '.' transparent, 'K' outline/tire, 'R' red chassis, 'G' gold trim,
        // 'W' white helmet/stripe/spoiler, 'V' visor, 'Y' headlights, 'O' dark interior
        val sprite = arrayOf(
            "................",
            ".....KK..KK.....",
            "....KYYKKYYK....",
            "...KRRRRRRRRK...",
            "..KKRRRWWWRRKK..",
            "..KKRGGWWGGRKK..",
            "..KKRRROORRRKK..",
            "...KRRWWWWWRK...",
            "...KRRWVVVWRK...",
            "...KRRWWWWWRK...",
            "..KKRGGWWGGRKK..",
            "..KKRRRRRRRRKK..",
            "..KKRRRWWWRRKK..",
            "...KWWWWWWWWK...",
            "....KKKKKKKK....",
            "................"
        )

        val paint = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.FILL
        }

        for (y in 0 until grid) {
            val row = sprite[y]
            for (x in 0 until grid) {
                val color = when (row[x]) {
                    'K' -> Color.parseColor("#0C1412")
                    'R' -> Color.parseColor("#E12D39")
                    'G' -> Color.parseColor("#F4D35E")
                    'W' -> Color.parseColor("#FFF8D6")
                    'V' -> Color.parseColor("#1D4ED8")
                    'Y' -> Color.parseColor("#FEF08A")
                    'O' -> Color.parseColor("#1F2937")
                    else -> continue
                }
                paint.color = color
                // +0.5f overlap avoids hairline gaps between adjacent integer-snapped pixels
                canvas.drawRect(
                    x * cell,
                    y * cell,
                    (x + 1) * cell + 0.5f,
                    (y + 1) * cell + 0.5f,
                    paint
                )
            }
        }

        bitmap
    }

    /**
     * Synthwave neon interceptor craft pointing UP with glowing cyan & magenta edges.
     */
    private fun cyberShip(): Bitmap = cache.getOrPut(ID_CYBER_SHIP) {
        val sizePx = dp(60f).toInt().coerceAtLeast(42)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f

        // Twin neon rear thruster plumes
        val thrusterOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 0, 245, 255)
            style = Paint.Style.FILL
            setShadowLayer(dp(4.0f), 0f, dp(2.0f), Color.parseColor("#00F5FF"))
        }
        val leftPlume = Path().apply {
            moveTo(cx - dp(7.5f), cy + dp(13.5f))
            lineTo(cx - dp(5.0f), cy + dp(23.5f))
            lineTo(cx - dp(2.5f), cy + dp(13.5f))
            close()
        }
        val rightPlume = Path().apply {
            moveTo(cx + dp(2.5f), cy + dp(13.5f))
            lineTo(cx + dp(5.0f), cy + dp(23.5f))
            lineTo(cx + dp(7.5f), cy + dp(13.5f))
            close()
        }
        canvas.drawPath(leftPlume, thrusterOuter)
        canvas.drawPath(rightPlume, thrusterOuter)

        // Outer swept wings (deep violet fill + electric cyan neon stroke)
        val wings = Path().apply {
            moveTo(cx, cy - dp(21.0f))
            lineTo(cx + dp(18.5f), cy + dp(11.5f))
            lineTo(cx + dp(11.5f), cy + dp(16.0f))
            lineTo(cx + dp(6.0f), cy + dp(11.5f))
            lineTo(cx, cy + dp(15.5f))
            lineTo(cx - dp(6.0f), cy + dp(11.5f))
            lineTo(cx - dp(11.5f), cy + dp(16.0f))
            lineTo(cx - dp(18.5f), cy + dp(11.5f))
            close()
        }
        val hullPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E1038")
            style = Paint.Style.FILL
            setShadowLayer(dp(4.5f), 0f, 0f, Color.argb(180, 255, 46, 147))
        }
        canvas.drawPath(wings, hullPaint)

        val cyanEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00F5FF")
            style = Paint.Style.STROKE
            strokeWidth = dp(2.2f)
            strokeJoin = Paint.Join.MITER
        }
        canvas.drawPath(wings, cyanEdge)

        // Inner magenta delta fins
        val innerDelta = Path().apply {
            moveTo(cx, cy - dp(14.5f))
            lineTo(cx + dp(10.0f), cy + dp(9.5f))
            lineTo(cx, cy + dp(6.0f))
            lineTo(cx - dp(10.0f), cy + dp(9.5f))
            close()
        }
        val magentaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2E93")
            style = Paint.Style.FILL
            alpha = 215
        }
        canvas.drawPath(innerDelta, magentaPaint)

        // Glowing electric cyan cockpit canopy
        val canopy = Path().apply {
            moveTo(cx, cy - dp(9.5f))
            lineTo(cx + dp(3.6f), cy + dp(0.5f))
            lineTo(cx, cy + dp(4.5f))
            lineTo(cx - dp(3.6f), cy + dp(0.5f))
            close()
        }
        val canopyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0F2FE")
            style = Paint.Style.FILL
            setShadowLayer(dp(3.0f), 0f, 0f, Color.parseColor("#00F5FF"))
        }
        canvas.drawPath(canopy, canopyPaint)

        bitmap
    }

    /**
     * Loads a user-imported PNG from [customPath], crops it into a crisp circular badge
     * with white ring and small upward directional chevron pip so heading stays clear.
     */
    private fun customPhotoBadge(customPath: String, version: Long): Bitmap? {
        val key = customDriverIconId(version)
        cache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val raw = runCatching { BitmapFactory.decodeFile(customPath) }.getOrNull() ?: return null
        return try {
            val sizePx = dp(58f).toInt().coerceAtLeast(40)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val cx = sizePx / 2f
            val cy = sizePx / 2f + dp(2.0f)
            val outerR = dp(21.0f)
            val ringWidth = dp(2.8f)
            val photoR = outerR - ringWidth

            // Shadow + crisp white ring
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
                setShadowLayer(dp(3.5f), 0f, dp(1.5f), Color.argb(135, 0, 0, 0))
            }
            canvas.drawCircle(cx, cy, outerR, ringPaint)

            // Center-cropped circular photo via BitmapShader
            val minDim = min(raw.width, raw.height).toFloat().coerceAtLeast(1f)
            val scale = (photoR * 2f) / minDim
            val matrix = Matrix().apply {
                postTranslate(-raw.width / 2f, -raw.height / 2f)
                postScale(scale, scale)
                postTranslate(cx, cy)
            }
            val shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(matrix)
            }
            val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, photoR, photoPaint)

            // Small crisp upward directional pointer pip on top edge
            val pip = Path().apply {
                moveTo(cx, cy - outerR - dp(6.2f))
                lineTo(cx + dp(5.5f), cy - outerR + dp(1.2f))
                lineTo(cx - dp(5.5f), cy - outerR + dp(1.2f))
                close()
            }
            val pipFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_CRISP_WHITE
                style = Paint.Style.FILL
                setShadowLayer(dp(2.0f), 0f, dp(0.5f), Color.argb(130, 0, 0, 0))
            }
            canvas.drawPath(pip, pipFill)

            val pipInner = Path().apply {
                moveTo(cx, cy - outerR - dp(3.6f))
                lineTo(cx + dp(2.8f), cy - outerR + dp(0.2f))
                lineTo(cx - dp(2.8f), cy - outerR + dp(0.2f))
                close()
            }
            val pipCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_OBSIDIAN
                style = Paint.Style.FILL
            }
            canvas.drawPath(pipInner, pipCore)

            cache[key] = bitmap
            bitmap
        } finally {
            if (!raw.isRecycled) raw.recycle()
        }
    }

    /**
     * Renders the destination lollipop pin anchored at its bottom ground dot.
     * Accent color adapts to [theme] during route preview; obsidian `#111316` during active nav.
     */
    fun destinationPin(
        isNavigating: Boolean,
        theme: MapTheme = MapTheme.SERIOUS
    ): Bitmap {
        val key = if (isNavigating) ID_DEST_PIN_NAV else destinationPreviewId(theme)
        return cache.getOrPut(key) {
            val widthPx = dp(46f).toInt().coerceAtLeast(32)
            val heightPx = dp(60f).toInt().coerceAtLeast(42)
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val cx = widthPx / 2f

            val pinColor = if (isNavigating) {
                COLOR_OBSIDIAN
            } else {
                Color.parseColor(routePaletteFor(theme).destAccentHex)
            }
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
                    val cone = Path().apply {
                        moveTo(cx - dp(1.6f), cy - dp(5.2f))
                        lineTo(cx + dp(1.6f), cy - dp(5.2f))
                        lineTo(cx + dp(4.5f), cy + dp(3.8f))
                        lineTo(cx - dp(4.5f), cy + dp(3.8f))
                        close()
                    }
                    canvas.drawPath(cone, glyphPaint)

                    val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = badgeColor
                        style = Paint.Style.STROKE
                        strokeWidth = dp(1.6f)
                    }
                    canvas.drawLine(cx - dp(3.2f), cy - dp(0.6f), cx + dp(3.2f), cy - dp(0.6f), stripePaint)

                    val base = RectF(cx - dp(5.8f), cy + dp(3.4f), cx + dp(5.8f), cy + dp(5.2f))
                    canvas.drawRoundRect(base, dp(0.9f), dp(0.9f), glyphPaint)
                }

                SituationType.CLOSURE -> {
                    val bar = RectF(cx - dp(5.6f), cy - dp(2.0f), cx + dp(5.6f), cy + dp(2.0f))
                    canvas.drawRoundRect(bar, dp(1.2f), dp(1.2f), glyphPaint)
                }

                SituationType.ACCIDENT -> {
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

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pillColor
                style = Paint.Style.FILL
                setShadowLayer(dp(3.0f), 0f, dp(1.2f), Color.argb(120, 0, 0, 0))
            }
            canvas.drawRoundRect(rect, pillHeight / 2f, pillHeight / 2f, bgPaint)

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

    /**
     * Emerald `#10B981` circular Start marker with crisp white ring and bold `"S"`.
     */
    fun tripStartPin(): Bitmap = cache.getOrPut(ID_TRIP_START) {
        tripLetterPin(
            fillHex = "#10B981",
            borderHex = "#F5F7FA",
            letter = "S"
        )
    }

    /**
     * Matte obsidian `#111316` circular Finish marker with crisp white ring and bold `"F"`.
     */
    fun tripEndPin(): Bitmap = cache.getOrPut(ID_TRIP_END) {
        tripLetterPin(
            fillHex = "#111316",
            borderHex = "#F5F7FA",
            letter = "F"
        )
    }

    private fun tripLetterPin(fillHex: String, borderHex: String, letter: String): Bitmap {
        val sizePx = dp(38f).toInt().coerceAtLeast(28)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val outerR = dp(13.5f)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(borderHex)
            style = Paint.Style.FILL
            setShadowLayer(dp(3.0f), 0f, dp(1.4f), Color.argb(135, 0, 0, 0))
        }
        canvas.drawCircle(cx, cy, outerR, shadowPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(fillHex)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, outerR - dp(2.2f), fillPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_CRISP_WHITE
            textSize = sp(13.5f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(letter, cx, baseline, textPaint)

        return bitmap
    }

    /**
     * Amber `#F59E0B` rounded badge with dark `#141517` rim and crisp pause `⏸` bars.
     */
    fun tripPauseBadge(): Bitmap = cache.getOrPut(ID_TRIP_PAUSE) {
        val sizePx = dp(34f).toInt().coerceAtLeast(24)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val outerR = dp(12.2f)

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#141517")
            style = Paint.Style.FILL
            setShadowLayer(dp(2.5f), 0f, dp(1.2f), Color.argb(130, 0, 0, 0))
        }
        canvas.drawCircle(cx, cy, outerR, rimPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_ROADWORK_AMBER
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, outerR - dp(1.8f), fillPaint)

        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#141517")
            style = Paint.Style.FILL
        }
        val barW = dp(3.0f)
        val barH = dp(9.5f)
        val gap = dp(2.4f)
        canvas.drawRoundRect(
            RectF(cx - gap / 2f - barW, cy - barH / 2f, cx - gap / 2f, cy + barH / 2f),
            dp(1.0f), dp(1.0f), barPaint
        )
        canvas.drawRoundRect(
            RectF(cx + gap / 2f, cy - barH / 2f, cx + gap / 2f + barW, cy + barH / 2f),
            dp(1.0f), dp(1.0f), barPaint
        )

        bitmap
    }

    /**
     * Luminous white/cyan halo ring cursor marking the inspected point along a reviewed trip.
     */
    fun tripInspectDot(): Bitmap = cache.getOrPut(ID_TRIP_INSPECT_DOT) {
        val sizePx = dp(40f).toInt().coerceAtLeast(28)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 56, 189, 248)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, dp(16.0f), haloPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_CRISP_WHITE
            style = Paint.Style.FILL
            setShadowLayer(dp(3.0f), 0f, dp(1.0f), Color.argb(145, 0, 0, 0))
        }
        canvas.drawCircle(cx, cy, dp(9.8f), ringPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0EA5E9")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, dp(5.4f), corePaint)

        bitmap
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
