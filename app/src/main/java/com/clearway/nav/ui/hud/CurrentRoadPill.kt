package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion

/**
 * Centered floating dark pill showing the current road name and subtle live speed badge
 * (matching screenshot 10's "Poplar Grove" pill).
 */
@Composable
fun CurrentRoadPill(
    roadName: String,
    speedMps: Float,
    unit: DistanceUnit,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val cleanRoad = roadName.trim()

    AnimatedVisibility(
        visible = visible && cleanRoad.isNotEmpty(),
        enter = fadeIn(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) +
            slideInVertically(tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) { it / 2 },
        exit = fadeOut(tween(ClearwayMotion.HudTransitionMs / 2)) +
            slideOutVertically(tween(ClearwayMotion.HudTransitionMs / 2)) { it / 2 },
        modifier = modifier
    ) {
        val speedValue = DistanceFormatter.formatSpeed(speedMps, unit)
        val unitLabel = DistanceFormatter.speedUnitLabel(unit)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.55f)
                )
                .clip(RoundedCornerShape(999.dp))
                .background(ClearwayColors.ObsidianSurface.copy(alpha = 0.96f))
                .border(1.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            AnimatedContent(
                targetState = cleanRoad,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
                },
                label = "currentRoadNameCrossfade"
            ) { road ->
                Text(
                    text = road,
                    color = ClearwayColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (speedValue >= 0) {
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(ClearwayColors.HairlineDivider)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "$speedValue $unitLabel",
                    color = if (speedValue > 0) ClearwayColors.TextSecondary else ClearwayColors.TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1
                )
            }
        }
    }
}
