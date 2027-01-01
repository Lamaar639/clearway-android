package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.Severity
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import kotlin.math.max

/**
 * Floating dark Turn-by-Turn navigation banner modeled on Uber Driver's dual-strip HUD.
 */
@Composable
fun TurnByTurnBanner(
    uiState: NavUiState,
    modifier: Modifier = Modifier
) {
    val visible = uiState.mode == AppMode.NAVIGATING && uiState.currentStep != null

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) +
            slideInVertically(tween(ClearwayMotion.HudTransitionMs + 40, easing = ClearwayMotion.EaseOutQuart)) { -it },
        exit = fadeOut(tween(ClearwayMotion.HudTransitionMs / 2)) +
            slideOutVertically(tween(ClearwayMotion.HudTransitionMs / 2)) { -it },
        modifier = modifier
    ) {
        val currentStep = uiState.currentStep ?: return@AnimatedVisibility
        val nextStep = uiState.nextStep
        val upcomingHazard = remember(uiState.activeRoute, currentStep, nextStep) {
            findUpcomingHazard(
                situations = uiState.activeRoute?.intersectingSituations.orEmpty(),
                currentStep = currentStep,
                nextStep = nextStep
            )
        }

        val stepTotal = max(currentStep.distanceMeters, 1.0)
        val rawProgress = (1.0 - (uiState.distanceToNextManeuverMeters / stepTotal))
            .toFloat()
            .coerceIn(0f, 1f)
        val animatedProgress by animateFloatAsState(
            targetValue = rawProgress,
            animationSpec = tween(durationMillis = 320, easing = ClearwayMotion.EaseOutQuart),
            label = "stepProgress"
        )
        val progressTint by animateColorAsState(
            targetValue = if (upcomingHazard != null) ClearwayColors.RoadworkAmber
            else ClearwayColors.GoBlueBright,
            animationSpec = tween(260),
            label = "stepProgressTint"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = RoundedCornerShape(16.dp),
                    ambientColor = Color.Black.copy(alpha = 0.65f),
                    spotColor = Color.Black.copy(alpha = 0.65f)
                )
                .clip(RoundedCornerShape(16.dp))
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(16.dp)
                )
        ) {
            // Primary Instruction Strip (#111315)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClearwayColors.BannerPrimaryBg)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                AnimatedContent(
                    targetState = currentStep,
                    transitionSpec = {
                        val forward = targetState.index >= initialState.index
                        val slideIn = slideInHorizontally(tween(ClearwayMotion.BannerStepMs, easing = ClearwayMotion.EaseOutQuart)) { w ->
                            if (forward) w / 4 else -w / 4
                        } + fadeIn(tween(ClearwayMotion.BannerStepMs))
                        val slideOut = slideOutHorizontally(tween(ClearwayMotion.BannerStepMs / 2)) { w ->
                            if (forward) -w / 5 else w / 5
                        } + fadeOut(tween(ClearwayMotion.BannerStepMs / 2))
                        slideIn togetherWith slideOut
                    },
                    label = "bannerStepTransition"
                ) { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(48.dp)
                        ) {
                            ManeuverVectorIcon(
                                maneuver = step.maneuver,
                                roundaboutExit = step.roundaboutExit,
                                color = Color.White,
                                strokeWidthDp = 4.2f,
                                modifier = Modifier.size(42.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = DistanceFormatter.formatDistance(
                                    meters = uiState.distanceToNextManeuverMeters,
                                    unit = uiState.prefs.distanceUnit
                                ),
                                color = ClearwayColors.TextPrimary,
                                fontSize = 26.sp,
                                lineHeight = 29.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                            Text(
                                text = buildInstructionText(step),
                                fontSize = 18.sp,
                                lineHeight = 23.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Thin 2.5dp animated horizontal progress track along seam
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(ClearwayColors.HairlineDivider)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedProgress)
                        .height(2.5.dp)
                        .background(progressTint)
                )
            }

            // Secondary Strip (#23262B): Roadwork Warning OR Next Maneuver OR Destination
            val destinationName = uiState.selectedDestination?.name
            if (upcomingHazard != null || nextStep != null || !destinationName.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ClearwayColors.BannerSecondaryBg)
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        upcomingHazard != null -> {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = ClearwayColors.RoadworkAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            val delaySuffix = if (upcomingHazard.delayMinutes > 0) {
                                " · +${upcomingHazard.delayMinutes} min"
                            } else {
                                ""
                            }
                            Text(
                                text = "${upcomingHazard.title} ahead$delaySuffix",
                                color = ClearwayColors.RoadworkAmber,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        nextStep != null -> {
                            ManeuverVectorIcon(
                                maneuver = nextStep.maneuver,
                                roundaboutExit = nextStep.roundaboutExit,
                                color = ClearwayColors.TextPrimary,
                                strokeWidthDp = 2.6f,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = nextStep.roadName.ifBlank { nextStep.instruction },
                                color = ClearwayColors.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.Place,
                                contentDescription = null,
                                tint = ClearwayColors.TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = destinationName.orEmpty(),
                                color = ClearwayColors.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun findUpcomingHazard(
    situations: List<RoadSituation>,
    currentStep: RouteStep,
    nextStep: RouteStep?
): RoadSituation? {
    if (situations.isEmpty()) return null
    val elevated = situations.filter { it.severity != Severity.LOW }
    if (elevated.isEmpty()) return null

    val targetRoads = buildList {
        nextStep?.roadName?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
        currentStep.towardsRoad?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
        currentStep.roadName.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
    }
    return elevated.firstOrNull { sit ->
        val road = sit.roadName.lowercase()
        targetRoads.any { target -> road.isNotBlank() && (target.contains(road) || road.contains(target)) }
    }
}

private fun buildInstructionText(step: RouteStep) = buildAnnotatedString {
    val road = step.roadName.trim()
    val towards = step.towardsRoad?.trim().orEmpty()
    when {
        road.isNotEmpty() && towards.isNotEmpty() && !towards.equals(road, ignoreCase = true) -> {
            withStyle(SpanStyle(color = ClearwayColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                append(road)
            }
            withStyle(SpanStyle(color = ClearwayColors.TextSecondary, fontWeight = FontWeight.Normal)) {
                append(" towards ")
            }
            withStyle(SpanStyle(color = ClearwayColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                append(towards)
            }
        }
        road.isNotEmpty() -> {
            withStyle(SpanStyle(color = ClearwayColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                append(step.instruction.ifBlank { road })
            }
        }
        else -> {
            withStyle(SpanStyle(color = ClearwayColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                append(step.instruction.ifBlank { "Continue ahead" })
            }
        }
    }
}

/**
 * Crisp geometric Canvas vector icon supporting every [ManeuverType], including roundabout exit numbers.
 */
@Composable
internal fun ManeuverVectorIcon(
    maneuver: ManeuverType,
    roundaboutExit: Int? = null,
    color: Color = Color.White,
    strokeWidthDp: Float = 3.8f,
    modifier: Modifier = Modifier
) {
    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val sw = strokeWidthDp * density * (w / (42f * density)).coerceIn(0.68f, 1.2f)
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val arrowLen = w * 0.22f

            fun drawArrowHead(tip: Offset, wingA: Offset, wingB: Offset) {
                val head = Path().apply {
                    moveTo(wingA.x, wingA.y)
                    lineTo(tip.x, tip.y)
                    lineTo(wingB.x, wingB.y)
                }
                drawPath(head, color = color, style = stroke)
            }

            when (maneuver) {
                ManeuverType.STRAIGHT, ManeuverType.DEPART -> {
                    val x = w * 0.50f
                    val top = h * 0.14f
                    val bottom = h * 0.88f
                    drawLine(color, Offset(x, bottom), Offset(x, top), sw, StrokeCap.Round)
                    drawArrowHead(
                        tip = Offset(x, top),
                        wingA = Offset(x - arrowLen, top + arrowLen),
                        wingB = Offset(x + arrowLen, top + arrowLen)
                    )
                }

                ManeuverType.RIGHT -> {
                    val p = Path().apply {
                        moveTo(w * 0.30f, h * 0.86f)
                        lineTo(w * 0.30f, h * 0.44f)
                        quadraticTo(w * 0.30f, h * 0.28f, w * 0.46f, h * 0.28f)
                        lineTo(w * 0.82f, h * 0.28f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.84f, h * 0.28f),
                        wingA = Offset(w * 0.64f, h * 0.12f),
                        wingB = Offset(w * 0.64f, h * 0.44f)
                    )
                }

                ManeuverType.LEFT -> {
                    val p = Path().apply {
                        moveTo(w * 0.70f, h * 0.86f)
                        lineTo(w * 0.70f, h * 0.44f)
                        quadraticTo(w * 0.70f, h * 0.28f, w * 0.54f, h * 0.28f)
                        lineTo(w * 0.18f, h * 0.28f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.16f, h * 0.28f),
                        wingA = Offset(w * 0.36f, h * 0.12f),
                        wingB = Offset(w * 0.36f, h * 0.44f)
                    )
                }

                ManeuverType.SLIGHT_RIGHT -> {
                    val p = Path().apply {
                        moveTo(w * 0.34f, h * 0.86f)
                        lineTo(w * 0.34f, h * 0.52f)
                        lineTo(w * 0.74f, h * 0.18f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.75f, h * 0.17f),
                        wingA = Offset(w * 0.50f, h * 0.17f),
                        wingB = Offset(w * 0.75f, h * 0.42f)
                    )
                }

                ManeuverType.SLIGHT_LEFT -> {
                    val p = Path().apply {
                        moveTo(w * 0.66f, h * 0.86f)
                        lineTo(w * 0.66f, h * 0.52f)
                        lineTo(w * 0.26f, h * 0.18f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.25f, h * 0.17f),
                        wingA = Offset(w * 0.50f, h * 0.17f),
                        wingB = Offset(w * 0.25f, h * 0.42f)
                    )
                }

                ManeuverType.SHARP_RIGHT -> {
                    val p = Path().apply {
                        moveTo(w * 0.26f, h * 0.84f)
                        lineTo(w * 0.26f, h * 0.34f)
                        quadraticTo(w * 0.26f, h * 0.16f, w * 0.42f, h * 0.28f)
                        lineTo(w * 0.80f, h * 0.66f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.82f, h * 0.68f),
                        wingA = Offset(w * 0.82f, h * 0.42f),
                        wingB = Offset(w * 0.56f, h * 0.68f)
                    )
                }

                ManeuverType.SHARP_LEFT -> {
                    val p = Path().apply {
                        moveTo(w * 0.74f, h * 0.84f)
                        lineTo(w * 0.74f, h * 0.34f)
                        quadraticTo(w * 0.74f, h * 0.16f, w * 0.58f, h * 0.28f)
                        lineTo(w * 0.20f, h * 0.66f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.18f, h * 0.68f),
                        wingA = Offset(w * 0.18f, h * 0.42f),
                        wingB = Offset(w * 0.44f, h * 0.68f)
                    )
                }

                ManeuverType.UTURN -> {
                    val p = Path().apply {
                        moveTo(w * 0.68f, h * 0.86f)
                        lineTo(w * 0.68f, h * 0.36f)
                        arcTo(
                            rect = Rect(
                                left = w * 0.28f,
                                top = h * 0.16f,
                                right = w * 0.68f,
                                bottom = h * 0.56f
                            ),
                            startAngleDegrees = 0f,
                            sweepAngleDegrees = -180f,
                            forceMoveTo = false
                        )
                        lineTo(w * 0.28f, h * 0.68f)
                    }
                    drawPath(p, color = color, style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.28f, h * 0.70f),
                        wingA = Offset(w * 0.13f, h * 0.52f),
                        wingB = Offset(w * 0.43f, h * 0.52f)
                    )
                }

                ManeuverType.ROUNDABOUT -> {
                    val radius = w * 0.26f
                    val center = Offset(w * 0.50f, h * 0.52f)
                    drawCircle(
                        color = color,
                        radius = radius,
                        center = center,
                        style = Stroke(width = sw * 0.88f)
                    )
                    // Entry stem
                    drawLine(
                        color = color,
                        start = Offset(w * 0.50f, h * 0.90f),
                        end = Offset(w * 0.50f, center.y + radius),
                        strokeWidth = sw * 0.88f,
                        cap = StrokeCap.Round
                    )
                    // Exit pointer up-right
                    drawLine(
                        color = color,
                        start = Offset(center.x, center.y - radius),
                        end = Offset(center.x, h * 0.10f),
                        strokeWidth = sw * 0.88f,
                        cap = StrokeCap.Round
                    )
                    drawArrowHead(
                        tip = Offset(center.x, h * 0.09f),
                        wingA = Offset(center.x - w * 0.14f, h * 0.22f),
                        wingB = Offset(center.x + w * 0.14f, h * 0.22f)
                    )
                }

                ManeuverType.MERGE -> {
                    val mainLine = Path().apply {
                        moveTo(w * 0.36f, h * 0.86f)
                        lineTo(w * 0.36f, h * 0.16f)
                    }
                    val mergeLine = Path().apply {
                        moveTo(w * 0.72f, h * 0.86f)
                        quadraticTo(w * 0.72f, h * 0.56f, w * 0.40f, h * 0.32f)
                    }
                    drawPath(mainLine, color = color, style = stroke)
                    drawPath(mergeLine, color = color.copy(alpha = 0.78f), style = stroke)
                    drawArrowHead(
                        tip = Offset(w * 0.36f, h * 0.14f),
                        wingA = Offset(w * 0.18f, h * 0.32f),
                        wingB = Offset(w * 0.54f, h * 0.32f)
                    )
                }

                ManeuverType.ARRIVE -> {
                    // Minimalist checkered/pin arrival marker
                    drawCircle(
                        color = color,
                        radius = w * 0.26f,
                        center = Offset(w * 0.50f, h * 0.40f),
                        style = Stroke(width = sw)
                    )
                    drawCircle(
                        color = color,
                        radius = w * 0.10f,
                        center = Offset(w * 0.50f, h * 0.40f)
                    )
                    drawLine(
                        color = color,
                        start = Offset(w * 0.50f, h * 0.66f),
                        end = Offset(w * 0.50f, h * 0.88f),
                        strokeWidth = sw,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Roundabout exit numeral inside circle
        if (maneuver == ManeuverType.ROUNDABOUT && roundaboutExit != null && roundaboutExit > 0) {
            Text(
                text = roundaboutExit.toString(),
                color = color,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}
