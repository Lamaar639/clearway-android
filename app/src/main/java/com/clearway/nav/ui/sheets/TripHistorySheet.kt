package com.clearway.nav.ui.sheets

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.ui.theme.ClearwayColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TabularStyleTrip = TextStyle(fontFeatureSettings = "tnum")
private val DateHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val TimeClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripHistorySheet(
    visible: Boolean,
    isRecordingTrip: Boolean,
    trips: List<RecordedTrip>,
    unit: DistanceUnit,
    onDismiss: () -> Unit,
    onSaveTripNow: () -> Unit,
    onSelectTrip: (RecordedTrip) -> Unit,
    onDeleteTrip: (String) -> Unit
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ClearwayColors.ObsidianSurface,
        contentColor = ClearwayColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .width(36.dp)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF3A3D42))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Route,
                    contentDescription = null,
                    tint = ClearwayColors.ClearEmerald,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Trip History",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close trip history",
                        tint = ClearwayColors.TextSecondary
                    )
                }
            }

            if (isRecordingTrip) {
                Spacer(modifier = Modifier.height(6.dp))
                RecordingJourneyBanner(onSaveTripNow = onSaveTripNow)
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

            if (trips.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(ClearwayColors.SearchFieldBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Route,
                            contentDescription = null,
                            tint = ClearwayColors.TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = "No saved trips yet",
                        color = ClearwayColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Drive with Clearway on your phone or Android Auto — every journey saves automatically.",
                        color = ClearwayColors.TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = trips,
                        key = { _, trip -> trip.id }
                    ) { _, trip ->
                        SavedTripCard(
                            trip = trip,
                            unit = unit,
                            onClick = { onSelectTrip(trip) },
                            onDelete = { onDeleteTrip(trip.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingJourneyBanner(
    onSaveTripNow: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ClearwayColors.TrafficRed.copy(alpha = 0.12f))
            .border(1.dp, ClearwayColors.TrafficRed.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.FiberManualRecord,
            contentDescription = null,
            tint = ClearwayColors.TrafficRed,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Recording Journey…",
            color = ClearwayColors.TextPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = onSaveTripNow,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ClearwayColors.CtaWhiteSurface,
                contentColor = ClearwayColors.CtaDarkText
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.height(34.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Save,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = "Save Trip Now",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SavedTripCard(
    trip: RecordedTrip,
    unit: DistanceUnit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val speedLabel = DistanceFormatter.speedUnitLabel(unit)
    val dateLabel = formatTripDate(trip.startTimeMs)
    val timeWindow = "${formatTripClock(trip.startTimeMs)} – ${formatTripClock(trip.endTimeMs)}"
    val distText = DistanceFormatter.formatDistance(trip.totalDistanceMeters, unit)
    val durText = DistanceFormatter.formatDuration(trip.totalDurationSeconds.toDouble())
    val avgSpeed = DistanceFormatter.formatSpeed(trip.averageSpeedMps, unit)
    val maxSpeed = DistanceFormatter.formatSpeed(trip.maxSpeedMps, unit)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1A1C20))
            .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$dateLabel · $timeWindow",
                    color = ClearwayColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = TabularStyleTrip
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${trip.startLabel.ifBlank { "Start" }} → ${trip.endLabel.ifBlank { "Finish" }}",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete trip",
                    tint = ClearwayColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TripChip(text = distText)
            TripChip(text = durText)
            TripChip(text = "Avg $avgSpeed $speedLabel")
            TripChip(text = "Max $maxSpeed")
            if (trip.pauses.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ClearwayColors.RoadworkAmber.copy(alpha = 0.16f))
                        .border(BorderStroke(0.6.dp, ClearwayColors.RoadworkAmber.copy(alpha = 0.4f)), RoundedCornerShape(999.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = ClearwayColors.RoadworkAmber,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "${trip.pauses.size}",
                        color = ClearwayColors.RoadworkAmber,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularStyleTrip
                    )
                }
            }
        }
    }
}

@Composable
private fun TripChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ClearwayColors.SearchFieldBg)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = ClearwayColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            style = TabularStyleTrip
        )
    }
}

internal fun formatTripDate(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epochMs).atZone(zoneId).format(DateHeaderFormatter)

internal fun formatTripClock(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epochMs).atZone(zoneId).format(TimeClockFormatter)
