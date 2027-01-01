package com.clearway.nav.map

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import kotlin.math.roundToInt

/**
 * Hardware-accelerated native Android [View] rendering Clearway's dynamic speed limit sign
 * on the Android Auto VirtualDisplay (avoiding Compose-on-VirtualDisplay issues).
 *
 * Mirrors the phone HUD's layered card animation:
 * - Foreground (`top`): Calm obsidian `#141517` speed limit box (`#2C2E33` border, tabular numeral).
 * - Background (`bottom`): Slightly smaller crimson `#E12D39` current-speed card that slides
 *   smoothly upward out from underneath the top edge when exceeding the limit by at least
 *   `speedWarningThreshold` (zero red bleed when tucked).
 */
class CarSpeedLimitOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density: Float = context.resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float = value * density

    private var displayLimit: Int = 30
    private var currentDisplaySpeed: Int = 0
    private var unitLabel: String = "LIMIT"
    private var shouldShowRedCard: Boolean = false
    private var slideProgress: Float = 0f

    private var slideAnimator: ValueAnimator? = null
    private val easeOutQuart = PathInterpolator(0.25f, 1f, 0.5f, 1f)

    // Pre-allocated drawing objects (zero per-frame allocations)
    private val limitRect = RectF()
    private val speedCardRect = RectF()

    private val limitBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_OBSIDIAN
        style = Paint.Style.FILL
    }
    private val limitBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_BORDER
        style = Paint.Style.STROKE
    }
    private val redCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_TRAFFIC_RED
        style = Paint.Style.FILL
    }
    private val limitNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_TEXT_PRIMARY
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }
    private val unitLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_TEXT_SECONDARY
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val speedNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }

    init {
        visibility = GONE
        limitBorderPaint.strokeWidth = dp(1.5f)
        limitNumberPaint.textSize = sp(23f)
        unitLabelPaint.textSize = sp(9.2f)
        speedNumberPaint.textSize = sp(17.5f)
        // Small fixed 68x114dp badge: software layer guarantees crisp drop shadows on API 26+ VirtualDisplays
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun updateTelemetry(
        speedLimitMph: Int,
        currentSpeedMps: Float,
        unit: DistanceUnit,
        threshold: Int,
        visible: Boolean
    ) {
        if (!visible || speedLimitMph <= 0) {
            if (visibility != GONE) {
                visibility = GONE
            }
            if (shouldShowRedCard || slideProgress > 0f) {
                shouldShowRedCard = false
                slideAnimator?.cancel()
                slideProgress = 0f
                invalidate()
            }
            return
        }

        if (visibility != VISIBLE) {
            visibility = VISIBLE
        }

        val newDisplaySpeed = DistanceFormatter.formatSpeed(currentSpeedMps, unit)
        val newDisplayLimit = when (unit) {
            DistanceUnit.IMPERIAL_UK -> speedLimitMph
            DistanceUnit.METRIC -> ((speedLimitMph * 1.60934f) / 10f).roundToInt() * 10
        }
        val newUnitLabel = when (unit) {
            DistanceUnit.IMPERIAL_UK -> "LIMIT"
            DistanceUnit.METRIC -> "KM/H"
        }

        val overBy = newDisplaySpeed - newDisplayLimit
        val newShowRed = overBy > 0 && overBy >= threshold

        val changed = newDisplayLimit != displayLimit ||
            newDisplaySpeed != currentDisplaySpeed ||
            newUnitLabel != unitLabel

        displayLimit = newDisplayLimit
        currentDisplaySpeed = newDisplaySpeed
        unitLabel = newUnitLabel

        if (newShowRed != shouldShowRedCard) {
            shouldShowRedCard = newShowRed
            animateRedCard(target = if (newShowRed) 1f else 0f)
        } else if (changed) {
            invalidate()
        }
    }

    /**
     * Positions this overlay cleanly inside the bottom-left corner of Android Auto's [stableArea].
     */
    fun updateSafeInsets(stableArea: Rect, surfaceWidth: Int, surfaceHeight: Int) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        val marginPx = dp(14f).toInt()
        val safeLeft = stableArea.left.coerceAtLeast(0)
        val safeBottom = (surfaceHeight - stableArea.bottom).coerceAtLeast(0)

        val params = (layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                dp(WIDTH_DP).toInt(),
                dp(HEIGHT_DP).toInt()
            )
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.width = dp(WIDTH_DP).toInt()
        params.height = dp(HEIGHT_DP).toInt()
        params.leftMargin = safeLeft + marginPx
        params.bottomMargin = safeBottom + marginPx
        layoutParams = params
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = dp(WIDTH_DP).toInt()
        val desiredH = dp(HEIGHT_DP).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val bottomPad = dp(4f)
        val limitW = dp(58f)
        val limitH = dp(60f)
        val limitTop = height - bottomPad - limitH
        val limitRadius = dp(12f)

        limitRect.set(
            cx - limitW / 2f,
            limitTop,
            cx + limitW / 2f,
            height - bottomPad
        )

        // 1. Background crimson speeding card (physically behind the limit box)
        // Skip drawing completely when tucked so zero red bleeds out around edges.
        if (slideProgress >= 0.03f) {
            val redW = dp(48f)
            val redH = dp(36f)
            val restedTopY = limitRect.bottom - redH - dp(4f)
            val activeTopY = limitRect.top - dp(6f) - redH
            val topY = restedTopY + (activeTopY - restedTopY) * slideProgress

            speedCardRect.set(
                cx - redW / 2f,
                topY,
                cx + redW / 2f,
                topY + redH
            )

            val alpha = (slideProgress * 1.15f).coerceIn(0f, 1f)
            redCardPaint.alpha = (alpha * 255).toInt()
            redCardPaint.setShadowLayer(
                dp(4f * slideProgress),
                0f,
                dp(1.5f),
                Color.argb((120 * slideProgress).toInt(), 0, 0, 0)
            )
            canvas.drawRoundRect(speedCardRect, dp(10f), dp(10f), redCardPaint)

            speedNumberPaint.alpha = (alpha * 255).toInt()
            val speedFm = speedNumberPaint.fontMetrics
            val speedBaseline = speedCardRect.centerY() - (speedFm.ascent + speedFm.descent) / 2f
            canvas.drawText(currentDisplaySpeed.toString(), cx, speedBaseline, speedNumberPaint)
        }

        // 2. Foreground calm obsidian speed limit card
        limitBgPaint.setShadowLayer(dp(4f), 0f, dp(2f), Color.argb(135, 0, 0, 0))
        canvas.drawRoundRect(limitRect, limitRadius, limitRadius, limitBgPaint)
        canvas.drawRoundRect(limitRect, limitRadius, limitRadius, limitBorderPaint)

        // Speed limit bold tabular numeral
        val limitFm = limitNumberPaint.fontMetrics
        val limitBaseline = limitRect.top + dp(27f) - (limitFm.ascent + limitFm.descent) / 2f
        canvas.drawText(displayLimit.toString(), cx, limitBaseline, limitNumberPaint)

        // Small-caps unit label ("LIMIT" or "KM/H")
        val unitFm = unitLabelPaint.fontMetrics
        val unitBaseline = limitRect.bottom - dp(13.5f) - (unitFm.ascent + unitFm.descent) / 2f
        canvas.drawText(unitLabel, cx, unitBaseline, unitLabelPaint)
    }

    private fun animateRedCard(target: Float) {
        slideAnimator?.cancel()
        val start = slideProgress
        slideAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = SLIDE_DURATION_MS
            interpolator = easeOutQuart
            addUpdateListener { anim ->
                slideProgress = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        slideAnimator?.cancel()
        slideAnimator = null
        super.onDetachedFromWindow()
    }

    companion object {
        private const val WIDTH_DP = 68f
        private const val HEIGHT_DP = 114f
        private const val SLIDE_DURATION_MS = 280L

        private val COLOR_OBSIDIAN = Color.parseColor("#141517")
        private val COLOR_BORDER = Color.parseColor("#2C2E33")
        private val COLOR_TRAFFIC_RED = Color.parseColor("#E12D39")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F3F4F6")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#9CA3AF")
    }
}
