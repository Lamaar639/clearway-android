package com.clearway.nav.ui.hud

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
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.ui.theme.ClearwayColors

/**
 * Compact floating obsidian card displayed when tapping a roadworks/delay pin on the map.
 */
@Composable
fun SituationDetailPill(
    situation: RoadSituation,
    unit: DistanceUnit,
    onDismiss: () -> Unit,
    onAvoidOrNavigate: (RoadSituation) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = situation.severity.toAccentColor(situation.type)
    val sourceLabel = situation.source.toBadgeLabel()
    val sourceColor = situation.source.toBadgeColor()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(
                elevation = 16.dp,
                shape = RoundedCornerShape(18.dp),
                ambientColor = Color.Black.copy(alpha = 0.65f),
                spotColor = Color.Black.copy(alpha = 0.65f)
            )
            .clip(RoundedCornerShape(18.dp))
            .background(ClearwayColors.ObsidianSurface)
            .border(
                width = 1.dp,
                color = accent.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(14.dp)
    ) {
        // Header: icon circle + title + DataSourceBadge + dismiss ×
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
            ) {
                Icon(
                    imageVector = situation.type.toAlertIcon(),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = situation.title.ifBlank { situation.type.toAlertLabel() },
                        color = ClearwayColors.TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    // DataSourceBadge pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(sourceColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = sourceLabel,
                            color = sourceColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = buildString {
                        append(situation.roadName.ifBlank { "Nearby road" })
                        if (situation.radiusMeters > 0.0) {
                            append(" · ")
                            append(DistanceFormatter.formatDistance(situation.radiusMeters, unit))
                            append(" zone")
                        }
                    },
                    color = ClearwayColors.TextSecondary,
                    fontSize = 12.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(ClearwayColors.SearchFieldBg)
                    .pressScale(onClick = onDismiss)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close details",
                    tint = ClearwayColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (situation.description.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = situation.description,
                color = ClearwayColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Footer: delay readout + Avoid/Info pill button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (situation.delayMinutes > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "+${situation.delayMinutes} min",
                            color = accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
                Text(
                    text = situation.type.toAlertLabel(),
                    color = ClearwayColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressScale(onClick = { onAvoidOrNavigate(situation) })
                    .clip(RoundedCornerShape(999.dp))
                    .background(ClearwayColors.CtaWhiteSurface)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                    contentDescription = null,
                    tint = ClearwayColors.CtaDarkText,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Avoid",
                    color = ClearwayColors.CtaDarkText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

internal fun Severity.toAccentColor(type: SituationType): Color = when (this) {
    Severity.CRITICAL -> ClearwayColors.TrafficRed
    Severity.HIGH -> if (type == SituationType.ROADWORKS) ClearwayColors.RoadworkAmber else ClearwayColors.TrafficRed
    Severity.MODERATE -> ClearwayColors.RoadworkAmber
    Severity.LOW -> ClearwayColors.ShieldBlue
}

private fun DataSourceBadge.toBadgeLabel(): String = when (this) {
    DataSourceBadge.LIVE_OSM -> "Live OSM"
    DataSourceBadge.LIVE_TOMTOM -> "TomTom"
    DataSourceBadge.USER_REPORTED -> "Reported"
    DataSourceBadge.SIMULATED -> "Demo"
}

private fun DataSourceBadge.toBadgeColor(): Color = when (this) {
    DataSourceBadge.LIVE_OSM -> ClearwayColors.ClearEmerald
    DataSourceBadge.LIVE_TOMTOM -> ClearwayColors.ShieldBlue
    DataSourceBadge.USER_REPORTED -> ClearwayColors.RoadworkAmber
    DataSourceBadge.SIMULATED -> ClearwayColors.TextSecondary
}
