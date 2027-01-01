package com.clearway.nav.ui.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.RoundaboutRight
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.StrokeCap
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
    onSelectRoute: (String) -> Unit,
    onStartNavigation: () -> Unit,
    onRetryRoute: () -> Unit,
    onEndNavigation: () -> Unit,
    driverLevel: Int = 1,
    onOpenDriverProfile: () -> Unit = {},
    onOpenTripHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = ClearwayMotion.SheetSpringIntOffset.dampingRatio,
                    stiffness = ClearwayMotion.SheetSpringIntOffset.stiffness
                )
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
                            onRetryRoute = onRetryRoute
                        )
                    }

                    AppMode.NAVIGATING -> {
                        NavigatingDockContent(
                            uiState = uiState,
                            onToggleExpand = onToggleExpand,
                            onEndNavigation = onEndNavigation,
                            onSituationClick = onSituationClick
                        )
                    }

                    else -> {
                        IdleOrFreeDriveContent(
                            uiState = uiState,
                            driverLevel = driverLevel,
                            onSettingsClick = onSettingsClick,
                            onToggleExpand = onToggleExpand,
                            onRefreshSituations = onRefreshSituations,
                            onSituationClick = onSituationClick,
                            onOpenDriverProfile = onOpenDriverProfile,
                            onOpenTripHistory = onOpenTripHistory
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
    driverLevel: Int,
    onSettingsClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onRefreshSituations: () -> Unit,
    onSituationClick: (RoadSituation) -> Unit,
    onOpenDriverProfile: () -> Unit,
    onOpenTripHistory: () -> Unit
) {
    val unit = uiState.prefs.distanceUnit
    val activeCount = uiState.situations.size
    val isOffline = uiState.offlineStatus.isEffectivelyOffline
    val statusText = when {
        isOffline -> "Offline · Using saved maps"
        activeCount == 0 -> "Roads clear"
        activeCount == 1 -> "1 roadwork nearby"
        else -> "$activeCount roadworks nearby"
    }

    val statusDotColor = when {
        isOffline -> ClearwayColors.RoadworkAmber
        uiState.situations.any { it.severity == Severity.CRITICAL } -> ClearwayColors.TrafficRed
        uiState.situations.any { it.severity == Severity.HIGH || it.severity == Severity.MODERATE } -> ClearwayColors.RoadworkAmber
        else -> ClearwayColors.ClearEmerald
    }

    Column(modifier = Modifier.fillMaxWidth()) {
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val accent = themeAccentColor(uiState.prefs.mapTheme)
                    OutlinedButton(
                        onClick = onOpenTripHistory,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ClearwayColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        modifier = Modifier.height(35.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Trip history",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Trips",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenDriverProfile,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = accent
                        ),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        modifier = Modifier.height(35.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = "Driver garage",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Garage · Lv $driverLevel",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TabularStyle
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    OutlinedButton(
                        onClick = onRefreshSituations,
                        enabled = !uiState.isRefreshingSituations,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ClearwayColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(35.dp)
                    ) {
                        if (uiState.isRefreshingSituations) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ClearwayColors.TextSecondary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh live feed",
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Refresh",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Text(
                    text = "Nearby Road Situations",
                    color = ClearwayColors.TextMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (uiState.situations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isOffline) "No saved roadworks in this area."
                        else "No active roadworks or closures nearby.",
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
    onRetryRoute: () -> Unit
) {
    val destination = uiState.selectedDestination
    val activeRoute = uiState.activeRoute
    val unit = uiState.prefs.distanceUnit
    val routeError = uiState.routeError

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

            routeError != null && activeRoute == null -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = routeError,
                        color = ClearwayColors.RoadworkAmber,
                        fontSize = 14.sp,
                        lineHeight = 19.sp
                    )
                    OutlinedButton(
                        onClick = onRetryRoute,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ClearwayColors.TextPrimary
                        ),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Retry",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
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
    onSituationClick: (RoadSituation) -> Unit
) {
    val unit = uiState.prefs.distanceUnit
    val activeRoute = uiState.activeRoute
    val etaClock = DistanceFormatter.formatEtaClock(uiState.etaEpochMs)
    val remainingDuration = DistanceFormatter.formatDuration(uiState.remainingDurationSeconds)
    val remainingDistance = DistanceFormatter.formatDistance(uiState.remainingDistanceMeters, unit)
    val delayMin = ((activeRoute?.delaySeconds ?: 0.0) / 60.0).roundToInt()

    Column(modifier = Modifier.fillMaxWidth()) {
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

        if (uiState.isBottomSheetExpanded && activeRoute != null) {
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

            val corridorProgress = uiState.offlineStatus.corridorCacheProgress
            val corridorLabel = uiState.offlineStatus.corridorCachedLabel
            if (corridorProgress != null) {
                val clamped = corridorProgress.coerceIn(0f, 1f)
                val animatedProgress by animateFloatAsState(
                    targetValue = clamped,
                    label = "corridor_progress"
                )
                val pct = (clamped * 100f).roundToInt()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Caching route & nearby services… $pct%",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularStyle
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        color = ClearwayColors.GoBlueBright,
                        trackColor = ClearwayColors.SearchFieldBg,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }
                HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            } else if (!corridorLabel.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = ClearwayColors.ClearEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = corridorLabel,
                        color = ClearwayColors.ClearEmerald,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            }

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
        DataSourceBadge.USER_REPORTED -> "Live" to ClearwayColors.RoadworkAmber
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
