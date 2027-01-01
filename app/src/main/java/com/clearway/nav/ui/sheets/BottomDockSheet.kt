package com.clearway.nav.ui.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.NavUiState
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import kotlin.math.roundToInt

private val SheetTopShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
private val HandleColor = Color(0xFF3A3D42)
private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun BottomDockSheet(
    uiState: NavUiState,
    onSettingsClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onSetExpanded: (Boolean) -> Unit,
    onRefreshSituations: () -> Unit,
    onSituationClick: (RoadSituation) -> Unit,
    onToggleSimulateFreeDrive: () -> Unit,
    onSelectRoute: (String) -> Unit,
    onStartNavigation: () -> Unit,
    onSimulateRouteNavigation: () -> Unit,
    onEndNavigation: () -> Unit,
    onToggleSimPause: () -> Unit,
    onCycleSimSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = ClearwayMotion.SheetSpringIntOffset.let {
                    androidx.compose.animation.core.spring(
                        dampingRatio = it.dampingRatio,
                        stiffness = it.stiffness
                    )
                }
            ),
        shape = SheetTopShape,
        color = ClearwayColors.ObsidianSurface,
        tonalElevation = 0.dp,
        shadowElevation = 18.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Draggable / tappable pill handle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(uiState.isBottomSheetExpanded) {
                        var dragTotal = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onVerticalDrag = { _, dragAmount -> dragTotal += dragAmount },
                            onDragEnd = {
                                if (dragTotal < -28f) onSetExpanded(true)
                                else if (dragTotal > 28f) onSetExpanded(false)
                            }
                        )
                    }
                    .clickable(onClick = onToggleExpand)
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(HandleColor)
                )
            }

            AnimatedContent(
                targetState = uiState.mode,
                transitionSpec = {
                    fadeIn(tween(200, easing = ClearwayMotion.EaseOutQuart)) togetherWith
                        fadeOut(tween(140))
                },
                label = "bottom_dock_mode"
            ) { mode ->
                when (mode) {
                    AppMode.ROUTE_PREVIEW -> {
                        RoutePreviewContent(
                            uiState = uiState,
                            onSelectRoute = onSelectRoute,
                            onStartNavigation = onStartNavigation,
                            onSimulateRouteNavigation = onSimulateRouteNavigation
                        )
                    }

                    AppMode.NAVIGATING -> {
                        NavigatingDockContent(
                            uiState = uiState,
                            onToggleExpand = onToggleExpand,
                            onEndNavigation = onEndNavigation,
                            onToggleSimPause = onToggleSimPause,
                            onCycleSimSpeed = onCycleSimSpeed,
                            onSituationClick = onSituationClick
                        )
                    }

                    else -> {
                        IdleOrFreeDriveContent(
                            uiState = uiState,
                            onSettingsClick = onSettingsClick,
                            onToggleExpand = onToggleExpand,
                            onRefreshSituations = onRefreshSituations,
                            onSituationClick = onSituationClick,
                            onToggleSimulateFreeDrive = onToggleSimulateFreeDrive
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IdleOrFreeDriveContent(
    uiState: NavUiState,
    onSettingsClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onRefreshSituations: () -> Unit,
    onSituationClick: (RoadSituation) -> Unit,
    onToggleSimulateFreeDrive: () -> Unit
) {
    val unit = uiState.prefs.distanceUnit
    val activeCount = uiState.situations.size
    val isOffline = uiState.offlineStatus.isEffectivelyOffline
    val statusText = when {
        uiState.mode == AppMode.FREE_DRIVE && uiState.isSimulating -> {
            val speed = DistanceFormatter.formatSpeed(uiState.vehicle.speedMps, unit)
            val unitLabel = if (unit == DistanceUnit.IMPERIAL_UK) "mph" else "km/h"
            if (isOffline) "Offline · Sim Drive · $speed $unitLabel"
            else "Simulated Drive · $speed $unitLabel"
        }

        uiState.mode == AppMode.FREE_DRIVE -> {
            val speed = DistanceFormatter.formatSpeed(uiState.vehicle.speedMps, unit)
            val unitLabel = if (unit == DistanceUnit.IMPERIAL_UK) "mph" else "km/h"
            if (isOffline) "Offline · Free Drive · $speed $unitLabel"
            else "Free Drive · $speed $unitLabel"
        }

        isOffline -> "Offline · Cached roads ready"
        activeCount == 0 -> "Roads clear · Ready"
        activeCount == 1 -> "1 road situation nearby"
        else -> "$activeCount road situations nearby"
    }

    val statusDotColor = when {
        isOffline -> ClearwayColors.RoadworkAmber
        uiState.situations.any { it.severity == Severity.CRITICAL } -> ClearwayColors.TrafficRed
        uiState.situations.any { it.severity == Severity.HIGH || it.severity == Severity.MODERATE } -> ClearwayColors.RoadworkAmber
        else -> ClearwayColors.ClearEmerald
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Collapsed header row matching Uber screenshots 0–3, 8
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onSettingsClick) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Settings and layers",
                    tint = ClearwayColors.TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusDotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    color = ClearwayColors.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TabularStyle
                )
            }

            IconButton(onClick = onToggleExpand) {
                Icon(
                    imageVector = if (uiState.isBottomSheetExpanded) {
                        Icons.Rounded.KeyboardArrowDown
                    } else {
                        Icons.AutoMirrored.Rounded.FormatListBulleted
                    },
                    contentDescription = if (uiState.isBottomSheetExpanded) "Collapse" else "Live road situations",
                    tint = ClearwayColors.TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (uiState.isBottomSheetExpanded) {
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

            // Action strip: Simulate Free Drive + Refresh Live Feed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleSimulateFreeDrive,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isSimulating && uiState.mode == AppMode.FREE_DRIVE) {
                            ClearwayColors.TrafficRed.copy(alpha = 0.18f)
                        } else {
                            ClearwayColors.CtaWhiteSurface
                        },
                        contentColor = if (uiState.isSimulating && uiState.mode == AppMode.FREE_DRIVE) {
                            ClearwayColors.TrafficRed
                        } else {
                            ClearwayColors.CtaDarkText
                        }
                    ),
                    border = if (uiState.isSimulating && uiState.mode == AppMode.FREE_DRIVE) {
                        BorderStroke(1.dp, ClearwayColors.TrafficRed.copy(alpha = 0.5f))
                    } else {
                        null
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = if (uiState.isSimulating && uiState.mode == AppMode.FREE_DRIVE) {
                            Icons.Rounded.Stop
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (uiState.isSimulating && uiState.mode == AppMode.FREE_DRIVE) {
                            "Stop Simulation"
                        } else {
                            "Simulate Free Drive"
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onRefreshSituations,
                    enabled = !uiState.isRefreshingSituations,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = ClearwayColors.TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    if (uiState.isRefreshingSituations) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = ClearwayColors.TextSecondary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh live feed",
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Refresh",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (uiState.situations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No active roadworks or closures reported nearby.",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 13.5.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    itemsIndexed(
                        items = uiState.situations,
                        key = { idx, s -> "sit_${idx}_${s.id}" }
                    ) { index, situation ->
                        val distanceMeters = GeoMath.distanceMeters(
                            uiState.vehicle.location,
                            situation.location
                        )
                        SituationRow(
                            situation = situation,
                            distanceText = DistanceFormatter.formatDistance(distanceMeters, unit),
                            onClick = { onSituationClick(situation) }
                        )
                        if (index < uiState.situations.lastIndex) {
                            HorizontalDivider(
                                color = ClearwayColors.HairlineDivider,
                                thickness = 0.75.dp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun RoutePreviewContent(
    uiState: NavUiState,
    onSelectRoute: (String) -> Unit,
    onStartNavigation: () -> Unit,
    onSimulateRouteNavigation: () -> Unit
) {
    val destination = uiState.selectedDestination
    val activeRoute = uiState.activeRoute
    val unit = uiState.prefs.distanceUnit

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Text(
            text = destination?.name ?: "Destination",
            color = ClearwayColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(6.dp))

        when {
            uiState.isRouting -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = ClearwayColors.TextSecondary
                    )
                    Text(
                        text = "Calculating fastest routes…",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }

            uiState.routeError != null && activeRoute == null -> {
                Text(
                    text = uiState.routeError ?: "Unable to calculate route",
                    color = ClearwayColors.TrafficRed,
                    fontSize = 14.sp
                )
            }

            activeRoute != null -> {
                val delayMin = (activeRoute.delaySeconds / 60.0).roundToInt()
                val durationLabel = DistanceFormatter.formatDuration(activeRoute.durationSeconds)
                val distLabel = DistanceFormatter.formatDistance(activeRoute.distanceMeters, unit)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$durationLabel away · $distLabel",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularStyle
                    )

                    val (pillBg, pillFg, pillText) = when {
                        delayMin >= 4 -> Triple(
                            ClearwayColors.TrafficRed.copy(alpha = 0.16f),
                            ClearwayColors.TrafficRed,
                            "+$delayMin min delays"
                        )

                        delayMin >= 1 -> Triple(
                            ClearwayColors.RoadworkAmber.copy(alpha = 0.16f),
                            ClearwayColors.RoadworkAmber,
                            "+$delayMin min roadworks"
                        )

                        else -> Triple(
                            ClearwayColors.ClearEmerald.copy(alpha = 0.16f),
                            ClearwayColors.ClearEmerald,
                            "Clear"
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = pillText,
                            color = pillFg,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TabularStyle
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

        if (uiState.routes.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.routes.forEach { route ->
                    RouteOptionRow(
                        route = route,
                        selected = route.id == activeRoute?.id,
                        unit = unit,
                        onClick = { onSelectRoute(route.id) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Primary off-white Start Navigation CTA
        Button(
            onClick = onStartNavigation,
            enabled = activeRoute != null && !uiState.isRouting,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ClearwayColors.CtaWhiteSurface,
                contentColor = ClearwayColors.CtaDarkText,
                disabledContainerColor = ClearwayColors.SearchFieldBg,
                disabledContentColor = ClearwayColors.TextMuted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = null,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Start Navigation",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Secondary dark outlined Simulate Drive CTA
        OutlinedButton(
            onClick = onSimulateRouteNavigation,
            enabled = activeRoute != null && !uiState.isRouting,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = ClearwayColors.TextPrimary,
                disabledContentColor = ClearwayColors.TextMuted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Simulate Drive",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun RouteOptionRow(
    route: NavRoute,
    selected: Boolean,
    unit: DistanceUnit,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) Color(0xFF22252A) else Color(0xFF191B1F),
        animationSpec = tween(180),
        label = "route_opt_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) ClearwayColors.CtaWhiteSurface.copy(alpha = 0.72f) else ClearwayColors.HairlineDivider,
        animationSpec = tween(180),
        label = "route_opt_border"
    )

    val delayMin = (route.delaySeconds / 60.0).roundToInt()
    val durationLabel = DistanceFormatter.formatDuration(route.durationSeconds)
    val distanceLabel = DistanceFormatter.formatDistance(route.distanceMeters, unit)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(width = if (selected) 1.3.dp else 0.8.dp, color = borderColor, shape = RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = route.label,
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (route.tag.isNotBlank()) {
                    val tagColor = when {
                        route.tag.contains("Avoid", ignoreCase = true) ||
                            route.tag.contains("Clear", ignoreCase = true) -> ClearwayColors.ClearEmerald
                        route.tag.contains("Delay", ignoreCase = true) ||
                            route.tag.contains("Roadwork", ignoreCase = true) -> ClearwayColors.RoadworkAmber
                        else -> ClearwayColors.TextSecondary
                    }
                    Text(
                        text = route.tag,
                        color = tagColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (delayMin >= 1) "$distanceLabel · +$delayMin min delay" else "$distanceLabel · No major delays",
                color = if (delayMin >= 4) ClearwayColors.TrafficRed else ClearwayColors.TextSecondary,
                fontSize = 12.sp,
                style = TabularStyle
            )
        }

        Text(
            text = durationLabel,
            color = if (selected) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = TabularStyle
        )
    }
}

@Composable
private fun NavigatingDockContent(
    uiState: NavUiState,
    onToggleExpand: () -> Unit,
    onEndNavigation: () -> Unit,
    onToggleSimPause: () -> Unit,
    onCycleSimSpeed: (Float) -> Unit,
    onSituationClick: (RoadSituation) -> Unit
) {
    val unit = uiState.prefs.distanceUnit
    val activeRoute = uiState.activeRoute
    val etaClock = DistanceFormatter.formatEtaClock(uiState.etaEpochMs)
    val remainingDuration = DistanceFormatter.formatDuration(uiState.remainingDurationSeconds)
    val remainingDistance = DistanceFormatter.formatDistance(uiState.remainingDistanceMeters, unit)
    val delayMin = ((activeRoute?.delaySeconds ?: 0.0) / 60.0).roundToInt()

    Column(modifier = Modifier.fillMaxWidth()) {
        // High-contrast compact ETA bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleExpand)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = etaClock,
                        color = ClearwayColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularStyle
                    )
                    if (delayMin >= 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    (if (delayMin >= 4) ClearwayColors.TrafficRed else ClearwayColors.RoadworkAmber)
                                        .copy(alpha = 0.18f)
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "+$delayMin min",
                                color = if (delayMin >= 4) ClearwayColors.TrafficRed else ClearwayColors.RoadworkAmber,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                style = TabularStyle
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "$remainingDuration · $remainingDistance",
                    color = ClearwayColors.TextSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = TabularStyle
                )
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (uiState.isBottomSheetExpanded) {
                        Icons.Rounded.KeyboardArrowDown
                    } else {
                        Icons.Rounded.KeyboardArrowUp
                    },
                    contentDescription = "Route steps",
                    tint = ClearwayColors.TextSecondary
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Button(
                onClick = onEndNavigation,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClearwayColors.TrafficRed.copy(alpha = 0.18f),
                    contentColor = ClearwayColors.TrafficRed
                ),
                border = BorderStroke(1.dp, ClearwayColors.TrafficRed.copy(alpha = 0.45f)),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp)
            ) {
                Text(
                    text = "End",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Inline simulation speed & pause controls when simulating
        if (uiState.isSimulating) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(ClearwayColors.SearchFieldBg)
                        .clickable(onClick = onToggleSimPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isSimPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (uiState.isSimPaused) "Resume simulation" else "Pause simulation",
                        tint = ClearwayColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Text(
                    text = if (uiState.isSimPaused) "Paused" else "Sim",
                    color = ClearwayColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.weight(1f))

                listOf(1f, 2f, 4f).forEach { speed ->
                    val active = kotlin.math.abs(uiState.prefs.simulationSpeedMultiplier - speed) < 0.2f
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) ClearwayColors.CtaWhiteSurface else ClearwayColors.SearchFieldBg)
                            .clickable { onCycleSimSpeed(speed) }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${speed.toInt()}x",
                            color = if (active) ClearwayColors.CtaDarkText else ClearwayColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            style = TabularStyle
                        )
                    }
                }
            }
        }

        // Expanded turn-by-turn step list + intersecting roadworks
        if (uiState.isBottomSheetExpanded && activeRoute != null) {
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
            ) {
                if (activeRoute.intersectingSituations.isNotEmpty()) {
                    item(key = "nav_sit_header") {
                        Text(
                            text = "On this route",
                            color = ClearwayColors.RoadworkAmber,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
                    itemsIndexed(
                        items = activeRoute.intersectingSituations,
                        key = { idx, s -> "nav_sit_${idx}_${s.id}" }
                    ) { _, situation ->
                        val dist = GeoMath.distanceMeters(uiState.vehicle.location, situation.location)
                        SituationRow(
                            situation = situation,
                            distanceText = DistanceFormatter.formatDistance(dist, unit),
                            onClick = { onSituationClick(situation) }
                        )
                    }
                    item(key = "nav_sit_div") {
                        HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
                    }
                }

                item(key = "steps_header") {
                    Text(
                        text = "Upcoming turns",
                        color = ClearwayColors.TextMuted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }

                val remainingSteps = activeRoute.steps.drop(uiState.currentStepIndex.coerceAtLeast(0))
                itemsIndexed(
                    items = remainingSteps,
                    key = { idx, step -> "step_${idx}_${step.index}" }
                ) { idx, step ->
                    StepRow(
                        step = step,
                        isCurrent = idx == 0,
                        unit = unit
                    )
                    if (idx < remainingSteps.lastIndex) {
                        HorizontalDivider(
                            color = ClearwayColors.HairlineDivider,
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(start = 58.dp, end = 18.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SituationRow(
    situation: RoadSituation,
    distanceText: String,
    onClick: () -> Unit
) {
    val accent = when (situation.severity) {
        Severity.CRITICAL -> ClearwayColors.TrafficRed
        Severity.HIGH -> ClearwayColors.TrafficRed
        Severity.MODERATE -> ClearwayColors.RoadworkAmber
        Severity.LOW -> ClearwayColors.ClearEmerald
    }

    val icon = when (situation.type) {
        SituationType.ROADWORKS -> Icons.Rounded.Construction
        SituationType.CONGESTION -> Icons.Rounded.Traffic
        SituationType.CLOSURE -> Icons.Rounded.Block
        SituationType.ACCIDENT -> Icons.Rounded.ReportProblem
        SituationType.HAZARD -> Icons.Rounded.WarningAmber
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = situation.roadName.ifBlank { situation.title },
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                SourceBadgeChip(source = situation.source)
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = situation.title,
                color = ClearwayColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.End) {
            if (situation.delayMinutes > 0) {
                Text(
                    text = "+${situation.delayMinutes} min",
                    color = accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = TabularStyle
                )
            }
            Text(
                text = distanceText,
                color = ClearwayColors.TextMuted,
                fontSize = 11.5.sp,
                style = TabularStyle
            )
        }
    }
}

@Composable
private fun SourceBadgeChip(source: DataSourceBadge) {
    val (label, tint) = when (source) {
        DataSourceBadge.LIVE_OSM -> "OSM" to ClearwayColors.ClearEmerald
        DataSourceBadge.LIVE_TOMTOM -> "TomTom" to ClearwayColors.ShieldBlue
        DataSourceBadge.USER_REPORTED -> "Live" to ClearwayColors.RoadworkAmber
        DataSourceBadge.SIMULATED -> "Demo" to ClearwayColors.TextMuted
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun StepRow(
    step: RouteStep,
    isCurrent: Boolean,
    unit: DistanceUnit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) Color(0xFF1D2025) else Color.Transparent)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = maneuverIcon(step.maneuver),
            contentDescription = null,
            tint = if (isCurrent) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = step.instruction,
                color = if (isCurrent) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
                fontSize = 13.5.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (step.roadName.isNotBlank()) {
                Text(
                    text = step.roadName,
                    color = ClearwayColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = DistanceFormatter.formatDistance(step.distanceMeters, unit),
            color = if (isCurrent) ClearwayColors.TextPrimary else ClearwayColors.TextMuted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            style = TabularStyle
        )
    }
}

private fun maneuverIcon(type: ManeuverType): ImageVector = when (type) {
    ManeuverType.STRAIGHT, ManeuverType.DEPART -> Icons.Rounded.Straight
    ManeuverType.SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
    ManeuverType.RIGHT -> Icons.Rounded.TurnRight
    ManeuverType.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    ManeuverType.SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
    ManeuverType.LEFT -> Icons.Rounded.TurnLeft
    ManeuverType.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    ManeuverType.UTURN -> Icons.Rounded.UTurnLeft
    ManeuverType.ROUNDABOUT -> Icons.Rounded.RoundaboutRight
    ManeuverType.MERGE -> Icons.Rounded.Merge
    ManeuverType.ARRIVE -> Icons.Rounded.Flag
}
