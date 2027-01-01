package com.clearway.nav.ui.hud

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CarCrash
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.RerouteOffer
import com.clearway.nav.domain.SituationType
import com.clearway.nav.ui.theme.ClearwayColors
import kotlin.math.abs

/**
 * Luminous floating reroute / situation alert card inspired by screenshot 11,
 * featuring an accent glow border and animated countdown sweep CTA bar.
 */
@Composable
fun SituationAlertCard(
    offer: RerouteOffer,
    onAcceptReroute: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val savesTime = offer.timeSavedMinutes > 0
    val accent = if (savesTime) ClearwayColors.ClearEmerald else ClearwayColors.RoadworkAmber
    val depletedTrack = if (savesTime) Color(0xFF0A4D38) else Color(0xFF5A3B06)
    val ctaTextColor = if (savesTime) Color.White else ClearwayColors.CtaDarkText

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val remainingFraction = remember(offer.id) { Animatable(1f) }

    LaunchedEffect(offer.id, offer.expiresInSeconds) {
        remainingFraction.snapTo(1f)
        val durationMs = (offer.expiresInSeconds.coerceAtLeast(3) * 1000)
        remainingFraction.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
        )
        currentOnDismiss()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(20.dp),
                ambientColor = accent.copy(alpha = 0.55f),
                spotColor = accent.copy(alpha = 0.55f)
            )
            .clip(RoundedCornerShape(20.dp))
            .background(ClearwayColors.ObsidianSurface)
            .border(
                width = 1.5.dp,
                color = accent,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(16.dp)
    ) {
        // Top row: category pill + secondary badge + dismiss button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Solid/tinted category pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.92f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = offer.badgeType.toAlertIcon(),
                    contentDescription = null,
                    tint = if (savesTime) Color.White else ClearwayColors.CtaDarkText,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = offer.badgeType.toAlertLabel(),
                    color = if (savesTime) Color.White else ClearwayColors.CtaDarkText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Secondary chip ("Live" / "Alert" / badgeText)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = offer.badgeText.ifBlank { if (savesTime) "Faster" else "Alert" },
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Dismiss × circular button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(ClearwayColors.SearchFieldBg)
                    .pressScale(onClick = onDismiss)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss reroute alert",
                    tint = ClearwayColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Hero metric ("Save 4 min")
        Text(
            text = if (savesTime && offer.headline.isBlank()) {
                "Save ${offer.timeSavedMinutes} min"
            } else {
                offer.headline.ifBlank { "Faster route available" }
            },
            color = ClearwayColors.TextPrimary,
            fontSize = 34.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = ClearwayColors.HairlineDivider)
        Spacer(modifier = Modifier.height(12.dp))

        // Affected road & distance delta row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                contentDescription = null,
                tint = ClearwayColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Via ${offer.alternateRoute.label} · avoids ${offer.affectedRoad}",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val deltaText = formatDistanceDelta(offer.distanceDeltaMeters)
                Text(
                    text = "${DistanceFormatter.formatDuration(offer.alternateRoute.durationSeconds)} total ($deltaText)",
                    color = ClearwayColors.TextSecondary,
                    fontSize = 13.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Full-width CTA button with right-to-left animated countdown sweep fill
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .pressScale(onClick = onAcceptReroute, heavyHaptic = true)
                .clip(RoundedCornerShape(12.dp))
                .background(depletedTrack)
        ) {
            // Remaining countdown bar shrinking from right to left
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(fraction = remainingFraction.value.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(accent)
            )

            Text(
                text = "Reroute Now",
                color = ctaTextColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun formatDistanceDelta(deltaMeters: Double): String {
    if (abs(deltaMeters) < 50.0) return "same distance"
    val formatted = DistanceFormatter.formatDistance(abs(deltaMeters), DistanceUnit.IMPERIAL_UK)
    return if (deltaMeters > 0) "+$formatted" else "-$formatted"
}

internal fun SituationType.toAlertIcon(): ImageVector = when (this) {
    SituationType.ROADWORKS -> Icons.Rounded.Construction
    SituationType.CONGESTION -> Icons.Rounded.Traffic
    SituationType.CLOSURE -> Icons.Rounded.Block
    SituationType.ACCIDENT -> Icons.Rounded.CarCrash
    SituationType.HAZARD -> Icons.Rounded.ReportProblem
}

internal fun SituationType.toAlertLabel(): String = when (this) {
    SituationType.ROADWORKS -> "Roadworks"
    SituationType.CONGESTION -> "Congestion"
    SituationType.CLOSURE -> "Closure"
    SituationType.ACCIDENT -> "Accident"
    SituationType.HAZARD -> "Hazard"
}
