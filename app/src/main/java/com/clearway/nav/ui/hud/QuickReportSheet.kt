package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion

/**
 * Minimalist car-safe dark modal sheet for dropping live roadworks, congestion, closure,
 * accident, or hazard reports at the current vehicle/map location.
 */
@Composable
fun QuickReportSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSubmitReport: (SituationType, Severity) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedType by remember { mutableStateOf(SituationType.ROADWORKS) }
    var selectedSeverity by remember { mutableStateOf(Severity.MODERATE) }

    LaunchedEffect(visible) {
        if (visible) {
            selectedType = SituationType.ROADWORKS
            selectedSeverity = Severity.MODERATE
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Scrim backdrop
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        // Rounded Obsidian Sheet
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(animationSpec = ClearwayMotion.SheetSpringIntOffset) { it } +
                fadeIn(tween(180)),
            exit = slideOutVertically(tween(220, easing = ClearwayMotion.EaseInOutCubic)) { it } +
                fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(ClearwayColors.ObsidianSurface)
                    .border(
                        width = 1.dp,
                        color = ClearwayColors.HairlineDivider,
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // Swallow taps inside sheet
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                // Drag pill handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF3A3D42))
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Title row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Report Road Issue",
                            color = ClearwayColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Drops a live marker at your position",
                            color = ClearwayColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }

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
                            contentDescription = "Close report sheet",
                            tint = ClearwayColors.TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Row 1: Roadworks, Congestion, Road Closure
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReportTypeTile(
                        type = SituationType.ROADWORKS,
                        label = "Roadworks",
                        selected = selectedType == SituationType.ROADWORKS,
                        accent = ClearwayColors.RoadworkAmber,
                        onClick = { selectedType = SituationType.ROADWORKS },
                        modifier = Modifier.weight(1f)
                    )
                    ReportTypeTile(
                        type = SituationType.CONGESTION,
                        label = "Congestion",
                        selected = selectedType == SituationType.CONGESTION,
                        accent = ClearwayColors.RoadworkAmber,
                        onClick = { selectedType = SituationType.CONGESTION },
                        modifier = Modifier.weight(1f)
                    )
                    ReportTypeTile(
                        type = SituationType.CLOSURE,
                        label = "Road Closure",
                        selected = selectedType == SituationType.CLOSURE,
                        accent = ClearwayColors.TrafficRed,
                        onClick = { selectedType = SituationType.CLOSURE },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Row 2: Accident, Hazard
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReportTypeTile(
                        type = SituationType.ACCIDENT,
                        label = "Accident",
                        selected = selectedType == SituationType.ACCIDENT,
                        accent = ClearwayColors.TrafficRed,
                        onClick = { selectedType = SituationType.ACCIDENT },
                        modifier = Modifier.weight(1f)
                    )
                    ReportTypeTile(
                        type = SituationType.HAZARD,
                        label = "Hazard",
                        selected = selectedType == SituationType.HAZARD,
                        accent = ClearwayColors.ShieldBlue,
                        onClick = { selectedType = SituationType.HAZARD },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Severity selector label + segmented chips
                Text(
                    text = "SEVERITY",
                    color = ClearwayColors.TextMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SeverityChip(
                        label = "Moderate",
                        color = ClearwayColors.RoadworkAmber,
                        selected = selectedSeverity == Severity.MODERATE,
                        onClick = { selectedSeverity = Severity.MODERATE },
                        modifier = Modifier.weight(1f)
                    )
                    SeverityChip(
                        label = "High",
                        color = Color(0xFFF97316),
                        selected = selectedSeverity == Severity.HIGH,
                        onClick = { selectedSeverity = Severity.HIGH },
                        modifier = Modifier.weight(1f)
                    )
                    SeverityChip(
                        label = "Critical",
                        color = ClearwayColors.TrafficRed,
                        selected = selectedSeverity == Severity.CRITICAL,
                        onClick = { selectedSeverity = Severity.CRITICAL },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Off-white primary submit CTA
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .pressScale(
                            onClick = { onSubmitReport(selectedType, selectedSeverity) },
                            heavyHaptic = true
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(ClearwayColors.CtaWhiteSurface)
                ) {
                    Text(
                        text = "Drop Report Here",
                        color = ClearwayColors.CtaDarkText,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ReportTypeTile(
    type: SituationType,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.16f) else ClearwayColors.CharcoalElevated,
        animationSpec = tween(180),
        label = "reportTileBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else ClearwayColors.HairlineDivider,
        animationSpec = tween(180),
        label = "reportTileBorder"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .height(80.dp)
            .pressScale(onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = type.toAlertIcon(),
            contentDescription = null,
            tint = if (selected) accent else ClearwayColors.TextSecondary,
            modifier = Modifier.size(26.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (selected) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SeverityChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) color.copy(alpha = 0.22f) else ClearwayColors.CharcoalElevated,
        animationSpec = tween(180),
        label = "severityBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) color else ClearwayColors.HairlineDivider,
        animationSpec = tween(180),
        label = "severityBorder"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(42.dp)
            .pressScale(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Text(
            text = label,
            color = if (selected) color else ClearwayColors.TextSecondary,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
