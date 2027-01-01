package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.data.TripRecorder
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.TripPause
import com.clearway.nav.domain.TripSpeedColorScale
import com.clearway.nav.domain.TripTrackPoint
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val pauseClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
private val pointClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.UK)

private sealed interface InspectorSelection {
    data class Pause(val pause: TripPause) : InspectorSelection
    data class Point(val index: Int, val point: TripTrackPoint) : InspectorSelection
}

/**
 * Compact floating obsidian inspector card shown during [com.clearway.nav.domain.AppMode.TRIP_REVIEW]
 * when tapping either an amber pause marker or any point along the speed-colored route.
 */
@Composable
fun TripPointInspectorCard(
    trip: RecordedTrip,
    pointIndex: Int?,
    pause: TripPause?,
    unit: DistanceUnit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSelection: InspectorSelection? = when {
        pause != null -> InspectorSelection.Pause(pause)
        pointIndex != null && pointIndex in trip.points.indices ->
            InspectorSelection.Point(pointIndex, trip.points[pointIndex])
        else -> null
    }

    var displayedSelection by remember { mutableStateOf(activeSelection) }
    if (activeSelection != null) {
        displayedSelection = activeSelection
    }

    AnimatedVisibility(
        visible = activeSelection != null,
        enter = fadeIn(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) +
            slideInVertically(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 3 },
        modifier = modifier
    ) {
        val current = displayedSelection ?: return@AnimatedVisibility
        when (current) {
            is InspectorSelection.Pause -> PauseInspectorContent(
                pause = current.pause,
                onDismiss = onDismiss
            )
            is InspectorSelection.Point -> PointInspectorContent(
                trip = trip,
                pointIndex = current.index,
                point = current.point,
                unit = unit,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun PauseInspectorContent(
    pause: TripPause,
    onDismiss: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val startStr = remember(pause.startTimeMs) {
        Instant.ofEpochMilli(pause.startTimeMs).atZone(zone).format(pauseClockFormatter)
    }
    val endStr = remember(pause.endTimeMs) {
        Instant.ofEpochMilli(pause.endTimeMs).atZone(zone).format(pauseClockFormatter)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color.Black.copy(alpha = 0.6f),
                spotColor = Color.Black.copy(alpha = 0.6f)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(ClearwayColors.ObsidianSurface)
            .border(1.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(ClearwayColors.RoadworkAmber.copy(alpha = 0.18f))
                .border(1.dp, ClearwayColors.RoadworkAmber.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
        ) {
            Icon(
                imageVector = Icons.Rounded.Pause,
                contentDescription = null,
                tint = ClearwayColors.RoadworkAmber,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Long Pause · ${formatPauseDuration(pause.durationSeconds)}",
                color = ClearwayColors.TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(pause.roadName.ifBlank { "Stopped location" })
                    append(" · ")
                    append(startStr)
                    append(" – ")
                    append(endStr)
                },
                color = ClearwayColors.TextSecondary,
                fontSize = 12.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))
        DismissCircleButton(onClick = onDismiss, contentDescription = "Close pause inspector")
    }
}

@Composable
private fun PointInspectorContent(
    trip: RecordedTrip,
    pointIndex: Int,
    point: TripTrackPoint,
    unit: DistanceUnit,
    onDismiss: () -> Unit
) {
    val speedColor = remember(point.speedMps) {
        Color(TripSpeedColorScale.bracketForSpeedMps(point.speedMps).argbInt)
    }
    val speedValue = DistanceFormatter.formatSpeed(point.speedMps, unit)
    val unitLabel = DistanceFormatter.speedUnitLabel(unit)
    val hasLimit = point.speedLimitMph > 0
    val displayLimit = when (unit) {
        DistanceUnit.IMPERIAL_UK -> point.speedLimitMph
        DistanceUnit.METRIC -> ((point.speedLimitMph * 1.60934f) / 10f).roundToInt() * 10
    }
    val delta = speedValue - displayLimit
    val isOver = hasLimit && delta > 0

    val leg = remember(trip.id, pointIndex) {
        TripRecorder.legForPointIndex(trip, pointIndex)
    }
    val timeStr = remember(point.timestampMs) {
        Instant.ofEpochMilli(point.timestampMs)
            .atZone(ZoneId.systemDefault())
            .format(pointClockFormatter)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color.Black.copy(alpha = 0.6f),
                spotColor = Color.Black.copy(alpha = 0.6f)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(ClearwayColors.ObsidianSurface)
            .border(1.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Big bold tabular speed readout tinted with the progressive 10-mph scale
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = speedValue.toString(),
                    color = speedColor,
                    fontSize = 30.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = unitLabel,
                    color = speedColor.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Side-by-side Speed Limit badge
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(ClearwayColors.CharcoalElevated)
                    .border(1.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(9.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                if (hasLimit) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = displayLimit.toString(),
                            color = ClearwayColors.TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Text(
                            text = if (unit == DistanceUnit.IMPERIAL_UK) "LIMIT" else "KM/H",
                            color = ClearwayColors.TextSecondary,
                            fontSize = 8.5.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                    }
                } else {
                    Text(
                        text = "No limit",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            // Compliance pill when speed limit is known
            if (hasLimit) {
                Spacer(modifier = Modifier.width(8.dp))
                val pillColor = if (isOver) ClearwayColors.TrafficRed else ClearwayColors.ClearEmerald
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillColor.copy(alpha = 0.16f))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isOver) "+$delta $unitLabel over" else "Within limit",
                        color = pillColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))
            DismissCircleButton(onClick = onDismiss, contentDescription = "Close speed inspector")
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Road name + exact clock time + Leg avg readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = buildString {
                    append(point.roadName.ifBlank { "Recorded road" })
                    append(" · ")
                    append(timeStr)
                },
                color = ClearwayColors.TextSecondary,
                fontSize = 12.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (leg != null) {
                Spacer(modifier = Modifier.width(10.dp))
                val legAvg = DistanceFormatter.formatSpeed(leg.averageSpeedMps, unit)
                Text(
                    text = "Leg avg: $legAvg $unitLabel",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DismissCircleButton(
    onClick: () -> Unit,
    contentDescription: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .pressScale(onClick = onClick)
            .clip(CircleShape)
            .background(ClearwayColors.SearchFieldBg)
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = contentDescription,
            tint = ClearwayColors.TextPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun formatPauseDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
}
