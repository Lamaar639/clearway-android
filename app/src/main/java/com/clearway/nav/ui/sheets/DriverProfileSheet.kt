package com.clearway.nav.ui.sheets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.data.DriverRankInfo
import com.clearway.nav.domain.AchievementCategory
import com.clearway.nav.domain.AchievementProgress
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.DriverTrailStyle
import com.clearway.nav.domain.DrivingStats
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.ui.theme.ClearwayColors

private val TabularNum = TextStyle(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriverProfileSheet(
    visible: Boolean,
    prefs: MapLayerPrefs,
    stats: DrivingStats,
    rank: DriverRankInfo,
    achievements: List<AchievementProgress>,
    onDismiss: () -> Unit,
    onSelectTheme: (MapTheme) -> Unit,
    onSelectDriverIcon: (DriverIconStyle) -> Unit,
    onImportCustomIcon: () -> Unit,
    onClearCustomIcon: () -> Unit,
    onSelectTrailStyle: (DriverTrailStyle) -> Unit,
    onPreviewMilestoneEffect: () -> Unit,
    onOpenTripHistory: () -> Unit = {}
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentColor = themeAccentColor(prefs.mapTheme)
    val sortedAchievements = achievements.sortedWith(
        compareByDescending<AchievementProgress> { it.isUnlocked }
            .thenByDescending { it.progressFraction }
    )
    val unlockedCount = achievements.count { it.isUnlocked }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Driver Garage & Milestones",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close garage",
                        tint = ClearwayColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Driver Rank Header Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1D2026), Color(0xFF15171B))
                        )
                    )
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.18f))
                            .border(1.5.dp, accentColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${rank.level}",
                            color = ClearwayColors.TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TabularNum
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rank.title,
                            color = ClearwayColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${rank.xpIntoLevel} / ${rank.xpForNextLevel} XP to Lv ${rank.level + 1}",
                            color = ClearwayColors.TextSecondary,
                            fontSize = 12.5.sp,
                            style = TabularNum
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accentColor.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${rank.currentXp} XP",
                            color = accentColor,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = TabularNum
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val animXp by animateFloatAsState(
                    targetValue = rank.progressFraction.coerceIn(0f, 1f),
                    label = "rank_xp_progress"
                )
                LinearProgressIndicator(
                    progress = { animXp },
                    color = accentColor,
                    trackColor = ClearwayColors.SearchFieldBg,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )

                Spacer(modifier = Modifier.height(14.dp))

                // 4 Crisp Tabular Stat Tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val distLabel = if (stats.totalDistanceMeters < 10.0) {
                        if (prefs.distanceUnit == DistanceUnit.IMPERIAL_UK) "0 mi" else "0 km"
                    } else {
                        DistanceFormatter.formatDistance(stats.totalDistanceMeters, prefs.distanceUnit)
                    }
                    GarageStatTile(label = "Distance", value = distLabel, modifier = Modifier.weight(1f))
                    GarageStatTile(label = "Left Turns", value = "${stats.leftTurnCount}", modifier = Modifier.weight(1f))
                    GarageStatTile(label = "Right Turns", value = "${stats.rightTurnCount}", modifier = Modifier.weight(1f))
                    GarageStatTile(label = "Areas", value = "${stats.exploredGridCells.size}", modifier = Modifier.weight(1f))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onOpenTripHistory,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0xFF1A1C20),
                    contentColor = ClearwayColors.TextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Route,
                    contentDescription = null,
                    tint = ClearwayColors.ClearEmerald,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "View Trip History",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Funkify Your Drive Pickers
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Funkify Your Drive",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onPreviewMilestoneEffect,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Preview Effect",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            PickerLabel("Map Theme")
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MapTheme.entries.forEach { theme ->
                    ThemePreviewCard(
                        theme = theme,
                        selected = prefs.mapTheme == theme,
                        onClick = { onSelectTheme(theme) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            PickerLabel("Driver Icon")
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DriverIconStyle.entries
                    .filter { it != DriverIconStyle.CUSTOM_IMAGE }
                    .forEach { iconStyle ->
                        StyleChip(
                            label = iconStyle.displayName,
                            selected = prefs.driverIconStyle == iconStyle,
                            accent = accentColor,
                            onClick = { onSelectDriverIcon(iconStyle) }
                        )
                    }

                Button(
                    onClick = onImportCustomIcon,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (prefs.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) {
                            accentColor
                        } else {
                            ClearwayColors.SearchFieldBg
                        },
                        contentColor = if (prefs.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) {
                            ClearwayColors.CtaDarkText
                        } else {
                            ClearwayColors.TextPrimary
                        }
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Import Icon",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                if (!prefs.customDriverIconPath.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onClearCustomIcon,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.8.dp, ClearwayColors.HairlineDivider),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ClearwayColors.TextSecondary),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear custom icon",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Clear",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            PickerLabel("Driver Trail")
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DriverTrailStyle.entries.forEach { trail ->
                    StyleChip(
                        label = trail.displayName,
                        selected = prefs.driverTrailStyle == trail,
                        accent = trailAccentColor(trail),
                        onClick = { onSelectTrailStyle(trail) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            // Achievements List
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Achievements",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$unlockedCount / ${achievements.size} unlocked",
                    color = ClearwayColors.TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    style = TabularNum
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sortedAchievements.forEach { progress ->
                    AchievementRow(item = progress, accent = accentColor)
                }
            }
        }
    }
}

@Composable
private fun GarageStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF141517))
            .border(0.7.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            color = ClearwayColors.TextPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TabularNum
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = label,
            color = ClearwayColors.TextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun PickerLabel(text: String) {
    Text(
        text = text,
        color = ClearwayColors.TextSecondary,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
}

@Composable
private fun ThemePreviewCard(
    theme: MapTheme,
    selected: Boolean,
    onClick: () -> Unit
) {
    val (bg, water, road, accent) = themeSwatches(theme)
    Column(
        modifier = Modifier
            .width(126.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF22262D) else Color(0xFF1A1C20))
            .border(
                width = if (selected) 1.6.dp else 0.8.dp,
                color = if (selected) accent else ClearwayColors.HairlineDivider,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        // Mini map palette preview swatch
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(bg)
        ) {
            // Water ribbon
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .width(42.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp))
                    .background(water)
            )
            // Stylized road line
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(road)
            )
            // Highlight accent dot
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = theme.displayName,
            color = ClearwayColors.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = theme.tagline,
            color = ClearwayColors.TextMuted,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StyleChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else ClearwayColors.SearchFieldBg)
            .border(
                width = if (selected) 1.3.dp else 0.8.dp,
                color = if (selected) accent else ClearwayColors.HairlineDivider,
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun AchievementRow(
    item: AchievementProgress,
    accent: Color
) {
    val def = item.definition
    val unlocked = item.isUnlocked
    val rowAccent = if (unlocked) accent else ClearwayColors.TextMuted

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (unlocked) Color(0xFF1D2128) else Color(0xFF17191C))
            .border(
                width = if (unlocked) 1.dp else 0.7.dp,
                color = if (unlocked) accent.copy(alpha = 0.45f) else ClearwayColors.HairlineDivider,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (unlocked) accent.copy(alpha = 0.18f) else ClearwayColors.SearchFieldBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (unlocked) achievementIcon(def.category, def.iconKey) else Icons.Rounded.Lock,
                contentDescription = null,
                tint = rowAccent,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = def.title,
                    color = if (unlocked) ClearwayColors.TextPrimary else ClearwayColors.TextSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (unlocked) accent.copy(alpha = 0.18f) else ClearwayColors.SearchFieldBg)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "+${def.xpReward} XP",
                        color = if (unlocked) accent else ClearwayColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularNum
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = def.description,
                color = ClearwayColors.TextMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!unlocked) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { item.progressFraction },
                        color = ClearwayColors.TextSecondary,
                        trackColor = ClearwayColors.SearchFieldBg,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Text(
                        text = "${item.currentValue.coerceAtMost(def.targetValue)} / ${def.targetValue}",
                        color = ClearwayColors.TextMuted,
                        fontSize = 10.5.sp,
                        style = TabularNum
                    )
                }
            }
        }
    }
}

internal fun themeAccentColor(theme: MapTheme): Color = when (theme) {
    MapTheme.SERIOUS -> ClearwayColors.ClearEmerald
    MapTheme.LIGHT -> ClearwayColors.GoBlueBright
    MapTheme.DARK -> Color(0xFF38BDF8)
    MapTheme.RETRO_8BIT -> Color(0xFFF4D35E)
    MapTheme.GAMER_NEON -> Color(0xFF00F5FF)
}

internal fun trailAccentColor(trail: DriverTrailStyle): Color = when (trail) {
    DriverTrailStyle.NONE -> ClearwayColors.TextSecondary
    DriverTrailStyle.NEON_PULSE -> Color(0xFFFF2E93)
    DriverTrailStyle.PIXEL_BLOCKS -> Color(0xFFF4D35E)
    DriverTrailStyle.RAINBOW_RIBBON -> Color(0xFFAF52DE)
    DriverTrailStyle.EMBER_SPARK -> Color(0xFFF59E0B)
    DriverTrailStyle.ICE_COMET -> Color(0xFF38BDF8)
}

private data class ThemeSwatchColors(
    val bg: Color,
    val water: Color,
    val road: Color,
    val accent: Color
)

private fun themeSwatches(theme: MapTheme): ThemeSwatchColors = when (theme) {
    MapTheme.SERIOUS -> ThemeSwatchColors(Color(0xFF343A42), Color(0xFF4B6478), Color(0xFF191E24), Color(0xFFEAECEF))
    MapTheme.LIGHT -> ThemeSwatchColors(Color(0xFFF1F4F8), Color(0xFF9BC4E2), Color(0xFFFFFFFF), Color(0xFF1B6CE5))
    MapTheme.DARK -> ThemeSwatchColors(Color(0xFF090D16), Color(0xFF13263E), Color(0xFF283854), Color(0xFF38BDF8))
    MapTheme.RETRO_8BIT -> ThemeSwatchColors(Color(0xFF1A2B26), Color(0xFF2D6CDF), Color(0xFFE8B84B), Color(0xFF4ADE80))
    MapTheme.GAMER_NEON -> ThemeSwatchColors(Color(0xFF0E0A1F), Color(0xFF11224D), Color(0xFFFF2E93), Color(0xFF00F5FF))
}

private fun achievementIcon(category: AchievementCategory, iconKey: String): ImageVector = when (category) {
    AchievementCategory.DISTANCE -> Icons.Rounded.Route
    AchievementCategory.TURNS -> if (iconKey.contains("left", ignoreCase = true)) Icons.Rounded.TurnLeft else Icons.Rounded.TurnRight
    AchievementCategory.DISCOVERY -> Icons.Rounded.Explore
    AchievementCategory.COMMUNITY -> when {
        iconKey.contains("style", ignoreCase = true) -> Icons.Rounded.Palette
        iconKey.contains("report", ignoreCase = true) -> Icons.Rounded.WarningAmber
        iconKey.contains("trip", ignoreCase = true) -> Icons.Rounded.Flag
        iconKey.contains("car", ignoreCase = true) -> Icons.Rounded.DirectionsCar
        else -> Icons.Rounded.Navigation
    }
}
