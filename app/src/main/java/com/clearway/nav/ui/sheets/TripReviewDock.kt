package com.clearway.nav.ui.sheets

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.TripLegSummary
import com.clearway.nav.domain.TripPause
import com.clearway.nav.domain.TripSpeedColorScale
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import kotlin.math.roundToInt

private val ReviewSheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
private val TabularStyleReview = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun TripReviewDock(
    trip: RecordedTrip,
    unit: DistanceUnit,
    inspectedPointIndex: Int?,
    selectedLegIndex: Int?,
    onScrubPoint: (Int) -> Unit,
    onSelectLeg: (Int?) -> Unit,
    onSelectPause: (TripPause) -> Unit,
    onExportPdf: () -> Unit,
    onExportGpx: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember(trip.id) { mutableIntStateOf(0) } // 0 = Legs, 1 = Pauses
    val speedUnit = DistanceFormatter.speedUnitLabel(unit)
    val dateWindow = "${formatTripDate(trip.startTimeMs)} · ${formatTripClock(trip.startTimeMs)} – ${formatTripClock(trip.endTimeMs)}"
    val maxIdx = (trip.points.size - 1).coerceAtLeast(0)
    val sliderIdx = (inspectedPointIndex ?: 0).coerceIn(0, maxIdx)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = ClearwayMotion.SheetSpringIntOffset.dampingRatio,
                    stiffness = ClearwayMotion.SheetSpringIntOffset.stiffness
                )
            ),
        shape = ReviewSheetShape,
        color = ClearwayColors.ObsidianSurface,
        tonalElevation = 0.dp,
        shadowElevation = 20.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Pill handle indicator
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .width(36.dp)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF3A3D42))
            )

            // Header: date & clock window + Start -> End
            Text(
                text = dateWindow,
                color = ClearwayColors.TextSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                style = TabularStyleReview
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${trip.startLabel.ifBlank { "Start" }} → ${trip.endLabel.ifBlank { "Finish" }}",
                color = ClearwayColors.TextPrimary,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 10-mph Speed Color Legend Bar
            SpeedColorLegendBar(unit = unit)

            // Interactive Scrubber Slider synced with map taps
            if (trip.points.size >= 2) {
                Slider(
                    value = sliderIdx.toFloat(),
                    onValueChange = { onScrubPoint(it.roundToInt().coerceIn(0, maxIdx)) },
                    valueRange = 0f..maxIdx.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = ClearwayColors.CtaWhiteSurface,
                        activeTrackColor = Color(
                            TripSpeedColorScale.bracketForSpeedMps(
                                trip.points.getOrNull(sliderIdx)?.speedMps ?: 0f
                            ).argbInt
                        ),
                        inactiveTrackColor = ClearwayColors.SearchFieldBg
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Summary KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReviewKpiTile("Dist", DistanceFormatter.formatDistance(trip.totalDistanceMeters, unit), Modifier.weight(1f))
                ReviewKpiTile("Time", DistanceFormatter.formatDuration(trip.totalDurationSeconds.toDouble()), Modifier.weight(1f))
                ReviewKpiTile("Avg", "${DistanceFormatter.formatSpeed(trip.averageSpeedMps, unit)} $speedUnit", Modifier.weight(1f))
                ReviewKpiTile("Moving", "${DistanceFormatter.formatSpeed(trip.movingAverageSpeedMps, unit)}", Modifier.weight(1f))
                ReviewKpiTile("Max", "${DistanceFormatter.formatSpeed(trip.maxSpeedMps, unit)}", Modifier.weight(1f))
                ReviewKpiTile("Pause", formatCompactDuration(trip.pauseDurationSeconds), Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Export Action Row: PDF, GPX, CSV
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExportActionButton(
                    label = "Export PDF",
                    icon = Icons.Rounded.PictureAsPdf,
                    accent = ClearwayColors.TrafficRed,
                    onClick = onExportPdf,
                    modifier = Modifier.weight(1.15f)
                )
                ExportActionButton(
                    label = "Export GPX",
                    icon = Icons.Rounded.Description,
                    accent = ClearwayColors.ClearEmerald,
                    onClick = onExportGpx,
                    modifier = Modifier.weight(1.15f)
                )
                ExportActionButton(
                    label = "CSV",
                    icon = Icons.Rounded.TableChart,
                    accent = ClearwayColors.ShieldBlue,
                    onClick = onExportCsv,
                    modifier = Modifier.weight(0.75f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Legs / Pauses segmented tab bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ClearwayColors.SearchFieldBg)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DockTab(
                    label = "Legs (${trip.legs.size})",
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                DockTab(
                    label = "Pauses (${trip.pauses.size})",
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (activeTab == 0) {
                if (trip.legs.isEmpty()) {
                    EmptyTabHint("No route legs recorded for this trip.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 175.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(
                            items = trip.legs,
                            key = { _, leg -> "leg_${leg.index}" }
                        ) { _, leg ->
                            LegRow(
                                leg = leg,
                                selected = selectedLegIndex == leg.index,
                                unit = unit,
                                onClick = {
                                    onSelectLeg(if (selectedLegIndex == leg.index) null else leg.index)
                                }
                            )
                        }
                    }
                }
            } else {
                if (trip.pauses.isEmpty()) {
                    EmptyTabHint("No long stops recorded on this trip.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 175.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(
                            items = trip.pauses,
                            key = { _, pause -> pause.id }
                        ) { _, pause ->
                            PauseRow(
                                pause = pause,
                                onClick = { onSelectPause(pause) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedColorLegendBar(unit: DistanceUnit) {
    val brackets = TripSpeedColorScale.ALL_BRACKETS
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
        ) {
            brackets.forEach { bracket ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .background(Color(bracket.argbInt))
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            brackets.forEach { bracket ->
                val label = if (unit == DistanceUnit.IMPERIAL_UK) {
                    bracket.label
                } else {
                    val minKmh = ((bracket.minMph * 1.60934f) / 10f).roundToInt() * 10
                    if (bracket.maxMphExclusive == null) "$minKmh+" else "$minKmh"
                }
                Text(
                    text = label,
                    color = ClearwayColors.TextMuted,
                    fontSize = 8.5.sp,
                    maxLines = 1,
                    style = TabularStyleReview,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ReviewKpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1A1C20))
            .border(0.6.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            color = ClearwayColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = TabularStyleReview
        )
        Text(
            text = label,
            color = ClearwayColors.TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ExportActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.9.dp, accent.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = ClearwayColors.TextPrimary,
            containerColor = accent.copy(alpha = 0.1f)
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        modifier = modifier.height(38.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun DockTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) ClearwayColors.ObsidianSurface else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            style = TabularStyleReview
        )
    }
}

@Composable
private fun LegRow(
    leg: TripLegSummary,
    selected: Boolean,
    unit: DistanceUnit,
    onClick: () -> Unit
) {
    val bracketColor = Color(TripSpeedColorScale.bracketForSpeedMps(leg.averageSpeedMps).argbInt)
    val speedUnit = DistanceFormatter.speedUnitLabel(unit)
    val avgSpd = DistanceFormatter.formatSpeed(leg.averageSpeedMps, unit)
    val maxSpd = DistanceFormatter.formatSpeed(leg.maxSpeedMps, unit)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFF23272F) else Color(0xFF1A1C20))
            .border(
                width = if (selected) 1.3.dp else 0.7.dp,
                color = if (selected) bracketColor else ClearwayColors.HairlineDivider,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(bracketColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = leg.roadName.ifBlank { "Unnamed Road" },
                    color = ClearwayColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (leg.speedLimitMph > 0) {
                    val limitDisplay = if (unit == DistanceUnit.IMPERIAL_UK) {
                        "${leg.speedLimitMph}"
                    } else {
                        "${((leg.speedLimitMph * 1.60934f) / 10f).roundToInt() * 10}"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(ClearwayColors.SearchFieldBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = limitDisplay,
                            color = ClearwayColors.TextSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = TabularStyleReview
                        )
                    }
                }
            }
            Text(
                text = "${DistanceFormatter.formatDistance(leg.distanceMeters, unit)} · ${DistanceFormatter.formatDuration(leg.durationSeconds)}",
                color = ClearwayColors.TextMuted,
                fontSize = 11.sp,
                style = TabularStyleReview
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "Avg $avgSpd $speedUnit",
                color = bracketColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                style = TabularStyleReview
            )
            Text(
                text = "Max $maxSpd",
                color = ClearwayColors.TextMuted,
                fontSize = 10.5.sp,
                style = TabularStyleReview
            )
        }
    }
}

@Composable
private fun PauseRow(
    pause: TripPause,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1A1C20))
            .border(0.7.dp, ClearwayColors.RoadworkAmber.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Pause,
            contentDescription = null,
            tint = ClearwayColors.RoadworkAmber,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pause.roadName.ifBlank { "Stopped" },
                color = ClearwayColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${formatTripClock(pause.startTimeMs)} – ${formatTripClock(pause.endTimeMs)}",
                color = ClearwayColors.TextMuted,
                fontSize = 11.sp,
                style = TabularStyleReview
            )
        }
        Text(
            text = formatCompactDuration(pause.durationSeconds),
            color = ClearwayColors.RoadworkAmber,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            style = TabularStyleReview
        )
    }
}

@Composable
private fun EmptyTabHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = ClearwayColors.TextMuted,
            fontSize = 12.sp
        )
    }
}

private fun formatCompactDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return when {
        mins >= 60L -> "${mins / 60L}h ${mins % 60L}m"
        mins > 0L -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}
