package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.Severity
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Shared tactile press modifier with spring scale (`1f -> 0.93f`) and crisp haptic feedback.
 */
internal fun Modifier.pressScale(
    onClick: () -> Unit,
    enabled: Boolean = true,
    heavyHaptic: Boolean = false
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.93f else 1f,
        animationSpec = ClearwayMotion.PressSpringFloat,
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                haptic.performHapticFeedback(
                    if (heavyHaptic) HapticFeedbackType.LongPress
                    else HapticFeedbackType.TextHandleMove
                )
                onClick()
            }
        )
}

/**
 * Floating translucent/obsidian HUD controls overlaid on the live MapLibre surface.
 */
@Composable
fun FloatingMapControls(
    uiState: NavUiState,
    onHomeClick: () -> Unit,
    onBackClick: () -> Unit,
    onCalmToggleClick: () -> Unit,
    onSearchClick: () -> Unit,
    onIncidentRadarClick: () -> Unit,
    onReportClick: () -> Unit,
    onTrafficToggleClick: () -> Unit,
    onRecenterOrOverviewClick: () -> Unit,
    onGoFreeDriveClick: () -> Unit,
    onQuickNavigatePillClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mode = uiState.mode
    val showTopRow = mode == AppMode.IDLE || mode == AppMode.FREE_DRIVE || mode == AppMode.ROUTE_PREVIEW
    val showBottomControls = mode != AppMode.SEARCH
    val showSpeedLimit = uiState.prefs.showSpeedLimit &&
        (mode == AppMode.FREE_DRIVE || mode == AppMode.NAVIGATING)
    val calmMode = uiState.prefs.calmHudMode
    val activeIncidentCount = remember(uiState.situations) {
        val significant = uiState.situations.count { it.severity != Severity.LOW }
        if (significant > 0) significant else uiState.situations.size
    }
    val showRecenterPill = (mode == AppMode.FREE_DRIVE || mode == AppMode.NAVIGATING) &&
        uiState.cameraMode == CameraMode.FREE_PAN
    val showTrafficFab = mode == AppMode.IDLE || mode == AppMode.FREE_DRIVE || mode == AppMode.ROUTE_PREVIEW
    val showRecenterOrCompassFab = mode == AppMode.FREE_DRIVE ||
        mode == AppMode.NAVIGATING ||
        uiState.cameraMode == CameraMode.FREE_PAN ||
        abs(normalizeBearing(uiState.vehicle.bearingDegrees)) > 8f

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top Control Row + Floating Toast Pill
        AnimatedVisibility(
            visible = showTopRow,
            enter = fadeIn(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) +
                slideInVertically(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) { -it / 2 },
            exit = fadeOut(tween(ClearwayMotion.HudTransitionMs / 2)) +
                slideOutVertically(tween(ClearwayMotion.HudTransitionMs / 2)) { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Top-left: Home <-> Back morph
                    CircleControlButton(
                        onClick = if (mode == AppMode.ROUTE_PREVIEW) onBackClick else onHomeClick,
                        contentDescription = if (mode == AppMode.ROUTE_PREVIEW) "Back" else "Home"
                    ) {
                        AnimatedContent(
                            targetState = mode == AppMode.ROUTE_PREVIEW,
                            transitionSpec = {
                                (fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.8f)) togetherWith
                                    (fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.8f))
                            },
                            label = "homeBackMorph"
                        ) { isPreview ->
                            if (isPreview) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = null,
                                    tint = ClearwayColors.TextPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = null,
                                    tint = ClearwayColors.TextPrimary,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    }

                    // Top-center: Calm / Focus visibility toggle
                    CircleControlButton(
                        onClick = onCalmToggleClick,
                        borderColor = if (calmMode) ClearwayColors.TextSecondary.copy(alpha = 0.5f)
                        else Color.White.copy(alpha = 0.08f),
                        contentDescription = if (calmMode) "Disable calm mode" else "Enable calm mode"
                    ) {
                        AnimatedContent(
                            targetState = calmMode,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.82f)) togetherWith
                                    (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.82f))
                            },
                            label = "calmIconMorph"
                        ) { isCalm ->
                            Icon(
                                imageVector = if (isCalm) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = ClearwayColors.TextPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    // Top-right: Search (smoothly hidden in ROUTE_PREVIEW while preserving symmetry)
                    Box(modifier = Modifier.size(48.dp)) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = mode != AppMode.ROUTE_PREVIEW,
                            enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.8f),
                            exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.8f)
                        ) {
                            CircleControlButton(
                                onClick = onSearchClick,
                                contentDescription = "Search places"
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = ClearwayColors.TextPrimary,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    }
                }

                // Floating Toast Pill / Persistent Offline Status Pill directly below top-center toggle
                Spacer(modifier = Modifier.height(10.dp))
                val topCenterBanner: String? = when {
                    !uiState.toastMessage.isNullOrBlank() -> "toast:${uiState.toastMessage}"
                    uiState.offlineStatus.isEffectivelyOffline -> "offline"
                    else -> null
                }
                AnimatedContent(
                    targetState = topCenterBanner,
                    contentAlignment = Alignment.TopCenter,
                    transitionSpec = {
                        (fadeIn(tween(200)) + slideInVertically(tween(220)) { -it / 2 }) togetherWith
                            (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 2 })
                    },
                    label = "topCenterStatusPill"
                ) { banner ->
                    when {
                        banner != null && banner.startsWith("toast:") ->
                            ToastPill(message = banner.removePrefix("toast:"))
                        banner == "offline" ->
                            OfflineStatusPill()
                        else -> Unit
                    }
                }
            }
        }

        // Bottom-Left Stack: Speed Limit Sign + Incident Shield FAB
        AnimatedVisibility(
            visible = showBottomControls && mode != AppMode.ROUTE_PREVIEW,
            enter = fadeIn(tween(ClearwayMotion.HudTransitionMs)),
            exit = fadeOut(tween(ClearwayMotion.HudTransitionMs / 2)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .alpha(if (calmMode) 0.9f else 1f)
        ) {
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedVisibility(
                    visible = showSpeedLimit,
                    enter = fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.85f),
                    exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.85f)
                ) {
                    SpeedLimitSignCard(
                        speedLimitMph = uiState.vehicle.speedLimitMph,
                        currentSpeedMps = uiState.vehicle.speedMps,
                        unit = uiState.prefs.distanceUnit,
                        speedWarningThreshold = uiState.prefs.speedWarningThreshold
                    )
                }

                IncidentShieldFab(
                    count = if (calmMode) 0 else activeIncidentCount,
                    onClick = onIncidentRadarClick
                )
            }
        }

        // Bottom-Right Stack: Report Road+ FAB, Traffic Glow FAB, Recenter/Compass/Overview FAB
        AnimatedVisibility(
            visible = showBottomControls && mode != AppMode.ROUTE_PREVIEW,
            enter = fadeIn(tween(ClearwayMotion.HudTransitionMs)),
            exit = fadeOut(tween(ClearwayMotion.HudTransitionMs / 2)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .alpha(if (calmMode) 0.85f else 1f)
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Amber Report Road+ FAB
                CircleControlButton(
                    onClick = onReportClick,
                    contentDescription = "Report road issue"
                ) {
                    RoadPlusIcon(
                        color = ClearwayColors.RoadworkAmber,
                        modifier = Modifier.size(23.dp)
                    )
                }

                // Traffic Glow / Insights FAB
                AnimatedVisibility(
                    visible = showTrafficFab,
                    enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.82f),
                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.82f)
                ) {
                    val trafficOn = uiState.prefs.showTrafficGlow
                    val borderColor by animateColorAsState(
                        targetValue = if (trafficOn) ClearwayColors.ClearEmerald.copy(alpha = 0.55f)
                        else Color.White.copy(alpha = 0.08f),
                        animationSpec = tween(220),
                        label = "trafficBorder"
                    )
                    CircleControlButton(
                        onClick = onTrafficToggleClick,
                        borderColor = borderColor,
                        contentDescription = if (trafficOn) "Hide traffic glow" else "Show traffic glow"
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = null,
                            tint = if (trafficOn) ClearwayColors.TextPrimary else ClearwayColors.TextMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Dynamic Recenter / Compass / Route Overview FAB
                AnimatedVisibility(
                    visible = showRecenterOrCompassFab,
                    enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.82f),
                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.82f)
                ) {
                    CircleControlButton(
                        onClick = onRecenterOrOverviewClick,
                        contentDescription = "Recenter or route overview"
                    ) {
                        val iconMode = when {
                            mode == AppMode.NAVIGATING && uiState.cameraMode == CameraMode.FOLLOW_HEADING ->
                                RecenterIconMode.ROUTE_OVERVIEW
                            uiState.cameraMode == CameraMode.FREE_PAN ||
                                abs(normalizeBearing(uiState.vehicle.bearingDegrees)) > 8f ->
                                RecenterIconMode.COMPASS
                            else -> RecenterIconMode.MY_LOCATION
                        }
                        AnimatedContent(
                            targetState = iconMode,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.78f)) togetherWith
                                    (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.78f))
                            },
                            label = "recenterIconMorph"
                        ) { target ->
                            when (target) {
                                RecenterIconMode.ROUTE_OVERVIEW -> RouteOverviewCurveIcon(
                                    color = ClearwayColors.TextPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                                RecenterIconMode.COMPASS -> CompassNeedleIcon(
                                    bearingDegrees = uiState.vehicle.bearingDegrees,
                                    modifier = Modifier.size(24.dp)
                                )
                                RecenterIconMode.MY_LOCATION -> Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = ClearwayColors.TextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom-Center Iconic Blue GO Button (IDLE)
        AnimatedVisibility(
            visible = mode == AppMode.IDLE,
            enter = fadeIn(tween(260, easing = ClearwayMotion.EaseOutQuart)) +
                scaleIn(tween(300, easing = ClearwayMotion.EaseOutQuart), initialScale = 0.72f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.78f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
        ) {
            GoPrimaryButton(onClick = onGoFreeDriveClick)
        }

        // Bottom-Center Off-White Recenter / Navigate Pill (FREE_PAN during Free Drive / Nav)
        AnimatedVisibility(
            visible = showRecenterPill,
            enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = ClearwayMotion.EaseOutQuart)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
        ) {
            QuickNavigatePill(
                label = if (mode == AppMode.NAVIGATING) "Navigate" else "Recenter",
                onClick = onQuickNavigatePillClick
            )
        }
    }
}

private enum class RecenterIconMode {
    ROUTE_OVERVIEW,
    COMPASS,
    MY_LOCATION
}

@Composable
internal fun CircleControlButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    borderColor: Color = Color.White.copy(alpha = 0.08f),
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .pressScale(onClick = onClick)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.55f)
            )
            .clip(CircleShape)
            .background(ClearwayColors.ControlCircleBg.copy(alpha = 0.96f))
            .border(width = 1.dp, color = borderColor, shape = CircleShape)
    ) {
        content()
    }
}

@Composable
private fun ToastPill(message: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .widthIn(min = 120.dp, max = 280.dp)
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(10.dp),
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(RoundedCornerShape(10.dp))
            .background(ClearwayColors.ObsidianSurface.copy(alpha = 0.94f))
            .border(1.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text = message,
            color = ClearwayColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OfflineStatusPill() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(RoundedCornerShape(999.dp))
            .background(ClearwayColors.ControlCircleBg.copy(alpha = 0.96f))
            .border(
                width = 1.dp,
                color = ClearwayColors.RoadworkAmber.copy(alpha = 0.45f),
                shape = RoundedCornerShape(999.dp)
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(ClearwayColors.RoadworkAmber)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = ClearwayColors.RoadworkAmber,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "Offline · Cached",
            color = ClearwayColors.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun SpeedLimitSignCard(
    speedLimitMph: Int,
    currentSpeedMps: Float,
    unit: DistanceUnit,
    speedWarningThreshold: Int
) {
    val currentDisplaySpeed = DistanceFormatter.formatSpeed(currentSpeedMps, unit)
    val displayLimit = when (unit) {
        DistanceUnit.IMPERIAL_UK -> speedLimitMph
        DistanceUnit.METRIC -> ((speedLimitMph * 1.60934f) / 10f).roundToInt() * 10
    }
    val overBy = currentDisplaySpeed - displayLimit
    val showSpeedingCard = overBy > 0 && overBy >= speedWarningThreshold

    val slideProgress by animateFloatAsState(
        targetValue = if (showSpeedingCard) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.84f,
            stiffness = 420f
        ),
        label = "speedingCardSlide"
    )

    val density = LocalDensity.current
    val defaultLimitHeightPx = remember(density) { with(density) { 54.dp.roundToPx() } }
    val gapPx = remember(density) { with(density) { 6.dp.toPx() } }
    var limitCardHeightPx by remember { mutableIntStateOf(defaultLimitHeightPx) }

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier.padding(top = (42f * slideProgress.coerceAtLeast(0f)).dp)
    ) {
        // Sliding Red Speeding Card physically behind the limit sign (zIndex 1f)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .zIndex(1f)
                .width(48.dp)
                .height(36.dp)
                .graphicsLayer {
                    translationY = -(limitCardHeightPx + gapPx) * slideProgress
                    alpha = if (slideProgress < 0.03f) 0f else (slideProgress * 5f).coerceIn(0f, 1f)
                }
                .shadow(
                    elevation = (8f * slideProgress.coerceIn(0f, 1f)).dp,
                    shape = RoundedCornerShape(10.dp),
                    ambientColor = ClearwayColors.TrafficRed.copy(alpha = 0.55f),
                    spotColor = ClearwayColors.TrafficRed.copy(alpha = 0.55f)
                )
                .clip(RoundedCornerShape(10.dp))
                .background(ClearwayColors.TrafficRed)
        ) {
            Text(
                text = currentDisplaySpeed.toString(),
                color = Color.White,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
        }

        // Foreground Calm Obsidian Speed Limit Box (zIndex 2f, opaque so tucked card never bleeds)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .zIndex(2f)
                .widthIn(min = 58.dp)
                .onSizeChanged { size ->
                    if (size.height > 0) limitCardHeightPx = size.height
                }
                .shadow(
                    elevation = 8.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = Color.Black.copy(alpha = 0.5f),
                    spotColor = Color.Black.copy(alpha = 0.5f)
                )
                .clip(RoundedCornerShape(12.dp))
                .background(ClearwayColors.ObsidianSurface)
                .border(
                    width = 1.dp,
                    color = ClearwayColors.HairlineDivider,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            AnimatedContent(
                targetState = displayLimit,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 }) togetherWith
                        (fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 2 })
                },
                label = "speedLimitValueChange"
            ) { limit ->
                Text(
                    text = limit.toString(),
                    color = ClearwayColors.TextPrimary,
                    fontSize = 23.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
            Text(
                text = if (unit == DistanceUnit.IMPERIAL_UK) "LIMIT" else "KM/H",
                color = ClearwayColors.TextSecondary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun IncidentShieldFab(
    count: Int,
    onClick: () -> Unit
) {
    Box(contentAlignment = Alignment.TopEnd) {
        CircleControlButton(
            onClick = onClick,
            contentDescription = "Road incident shield"
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = ClearwayColors.ShieldBlue,
                modifier = Modifier.size(23.dp)
            )
        }
        AnimatedVisibility(
            visible = count > 0,
            enter = fadeIn(tween(180)) + scaleIn(tween(200)),
            exit = fadeOut(tween(150)) + scaleOut(tween(150)),
            modifier = Modifier.offset(x = 2.dp, y = (-2).dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(19.dp)
                    .clip(CircleShape)
                    .background(ClearwayColors.RoadworkAmber)
                    .border(1.5.dp, ClearwayColors.ObsidianSurface, CircleShape)
            ) {
                Text(
                    text = if (count > 9) "9+" else count.toString(),
                    color = ClearwayColors.CtaDarkText,
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
private fun GoPrimaryButton(onClick: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "goHalo")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = ClearwayMotion.EaseOutQuart),
            repeatMode = RepeatMode.Restart
        ),
        label = "goHaloScale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = ClearwayMotion.EaseOutQuart),
            repeatMode = RepeatMode.Restart
        ),
        label = "goHaloAlpha"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(102.dp)
    ) {
        // Subtle breathing radar halo ripple radiating behind the GO circle
        Box(
            modifier = Modifier
                .size(82.dp)
                .graphicsLayer {
                    scaleX = haloScale
                    scaleY = haloScale
                    alpha = haloAlpha
                }
                .clip(CircleShape)
                .background(ClearwayColors.GoBlueBright.copy(alpha = 0.55f))
        )

        // Iconic 82dp GO circle with crisp 2.5dp inner white ring
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(82.dp)
                .pressScale(onClick = onClick, heavyHaptic = true)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    ambientColor = ClearwayColors.GoBlue.copy(alpha = 0.65f),
                    spotColor = ClearwayColors.GoBlue.copy(alpha = 0.65f)
                )
                .clip(CircleShape)
                .background(ClearwayColors.GoBlue)
                .padding(5.dp)
                .clip(CircleShape)
                .border(width = 2.5.dp, color = Color.White, shape = CircleShape)
        ) {
            Text(
                text = "GO",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
        }
    }
}

@Composable
private fun QuickNavigatePill(
    label: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .height(46.dp)
            .pressScale(onClick = onClick, heavyHaptic = true)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(RoundedCornerShape(999.dp))
            .background(ClearwayColors.CtaWhiteSurface)
            .padding(horizontal = 20.dp)
    ) {
        NavigationArrowIcon(
            color = ClearwayColors.CtaDarkText,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = ClearwayColors.CtaDarkText,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Custom tapered road + plus badge matching the amber FAB in screenshots 0, 8, 9, 10.
 */
@Composable
private fun RoadPlusIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Left-leaning tapered road silhouette
        val roadPath = Path().apply {
            moveTo(w * 0.30f, h * 0.14f)
            lineTo(w * 0.58f, h * 0.14f)
            lineTo(w * 0.63f, h * 0.52f)
            lineTo(w * 0.44f, h * 0.52f)
            lineTo(w * 0.44f, h * 0.86f)
            lineTo(w * 0.10f, h * 0.86f)
            lineTo(w * 0.18f, h * 0.52f)
            close()
        }
        drawPath(path = roadPath, color = color)

        // Small crisp '+' sign at lower-right
        val stroke = w * 0.11f
        val cx = w * 0.72f
        val cy = h * 0.72f
        val arm = w * 0.18f
        drawLine(
            color = color,
            start = Offset(cx - arm, cy),
            end = Offset(cx + arm, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(cx, cy - arm),
            end = Offset(cx, cy + arm),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Custom red/white compass needle rotating opposite the vehicle bearing (screenshots 8 & 9).
 */
@Composable
private fun CompassNeedleIcon(
    bearingDegrees: Float,
    modifier: Modifier = Modifier
) {
    val animatedBearing by animateFloatAsState(
        targetValue = -normalizeBearing(bearingDegrees),
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = "compassRotation"
    )
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val tip = size.height * 0.12f
        val bottom = size.height * 0.88f
        val halfW = size.width * 0.22f

        rotate(degrees = animatedBearing, pivot = Offset(cx, cy)) {
            val northPath = Path().apply {
                moveTo(cx, tip)
                lineTo(cx + halfW, cy - size.height * 0.04f)
                lineTo(cx - halfW, cy - size.height * 0.04f)
                close()
            }
            val southPath = Path().apply {
                moveTo(cx, bottom)
                lineTo(cx + halfW, cy + size.height * 0.04f)
                lineTo(cx - halfW, cy + size.height * 0.04f)
                close()
            }
            drawPath(northPath, color = ClearwayColors.TrafficRed)
            drawPath(southPath, color = ClearwayColors.TextPrimary)
        }
    }
}

/**
 * Custom S-curve route overview icon matching screenshot 10's bottom-right FAB.
 */
@Composable
private fun RouteOverviewCurveIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.095f

        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.68f)
            lineTo(w * 0.24f, h * 0.30f)
            cubicTo(
                w * 0.24f, h * 0.12f,
                w * 0.50f, h * 0.12f,
                w * 0.50f, h * 0.30f
            )
            lineTo(w * 0.50f, h * 0.70f)
            cubicTo(
                w * 0.50f, h * 0.88f,
                w * 0.76f, h * 0.88f,
                w * 0.76f, h * 0.70f
            )
            lineTo(w * 0.76f, h * 0.32f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Start ring at bottom-left
        drawCircle(
            color = color,
            radius = w * 0.09f,
            center = Offset(w * 0.24f, h * 0.78f),
            style = Stroke(width = stroke * 0.9f)
        )
        // Destination square/node at top-right
        drawCircle(
            color = color,
            radius = w * 0.09f,
            center = Offset(w * 0.76f, h * 0.22f)
        )
    }
}

/**
 * Crisp upward-tilted navigation arrow glyph used inside the off-white Navigate/Recenter pill.
 */
@Composable
internal fun NavigationArrowIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.50f, h * 0.08f)
            lineTo(w * 0.90f, h * 0.88f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.10f, h * 0.88f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

private fun normalizeBearing(degrees: Float): Float {
    var d = degrees % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}
