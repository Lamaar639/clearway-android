package com.clearway.nav.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset

object ClearwayMotion {
    val CrispSpringFloat: SpringSpec<Float> = spring(
        dampingRatio = 0.85f,
        stiffness = 460f
    )

    val SheetSpringIntOffset: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.84f,
        stiffness = 380f
    )

    val PressSpringFloat: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 620f
    )

    const val RouteDrawDurationMs = 560
    const val HudTransitionMs = 280
    const val BannerStepMs = 300

    val EaseOutQuart: Easing = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)
    val EaseInOutCubic: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
}
