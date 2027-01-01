package com.clearway.nav.ui.sheets

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.OfflineCacheStatus
import com.clearway.nav.ui.theme.ClearwayColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsLayerSheet(
    visible: Boolean,
    prefs: MapLayerPrefs,
    offlineStatus: OfflineCacheStatus,
    onDismiss: () -> Unit,
    onToggleTrafficGlow: () -> Unit,
    onToggleRoadworks: () -> Unit,
    onToggleSpeedLimit: () -> Unit,
    onSelectSpeedWarningThreshold: (Int) -> Unit,
    onToggleCalmMode: () -> Unit,
    onToggleOfflineMode: () -> Unit,
    onCacheAreaForOffline: () -> Unit,
    onClearOfflineCache: () -> Unit,
    onSelectDistanceUnit: (DistanceUnit) -> Unit,
    onSelectSimulationSpeed: (Float) -> Unit,
    onSaveTomTomKey: (String) -> Unit
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var apiKeyDraft by remember(prefs.tomtomApiKey) { mutableStateOf(prefs.tomtomApiKey) }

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
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Map Layers & Settings",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close settings",
                        tint = ClearwayColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(8.dp))

            SettingsSwitchRow(
                title = "Ambient Traffic Glow",
                subtitle = "Soft crimson & amber heatmap beneath roads",
                checked = prefs.showTrafficGlow,
                onCheckedChange = { onToggleTrafficGlow() }
            )
            SettingsSwitchRow(
                title = "Roadworks & Closures Markers",
                subtitle = "Show live incidents, cones, and delay pills",
                checked = prefs.showRoadworks,
                onCheckedChange = { onToggleRoadworks() }
            )
            SettingsSwitchRow(
                title = "Speed Limit Sign",
                subtitle = "Display live speed limit card during drives",
                checked = prefs.showSpeedLimit,
                onCheckedChange = { onToggleSpeedLimit() }
            )

            val speedUnitSuffix = if (prefs.distanceUnit == DistanceUnit.IMPERIAL_UK) "mph" else "km/h"
            val thresholdEnabled = prefs.showSpeedLimit
            val thresholdSubtitle = if (prefs.speedWarningThreshold <= 0) {
                "Show red speed card immediately over limit"
            } else {
                "Show red speed card when ≥ +${prefs.speedWarningThreshold} $speedUnitSuffix over limit"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 10.dp)
            ) {
                Text(
                    text = "Speeding Alert Threshold",
                    color = if (thresholdEnabled) ClearwayColors.TextPrimary else ClearwayColors.TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = thresholdSubtitle,
                    color = if (thresholdEnabled) ClearwayColors.TextSecondary else ClearwayColors.TextMuted.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0, 3, 5, 10).forEach { threshold ->
                        val chipLabel = if (threshold == 0) {
                            "Limit"
                        } else {
                            "+$threshold $speedUnitSuffix"
                        }
                        SegmentedChip(
                            label = chipLabel,
                            selected = prefs.speedWarningThreshold == threshold,
                            enabled = thresholdEnabled,
                            onClick = { onSelectSpeedWarningThreshold(threshold) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            SettingsSwitchRow(
                title = "Calm Driving HUD",
                subtitle = "Minimal chrome, fewer floating controls",
                checked = prefs.calmHudMode,
                onCheckedChange = { onToggleCalmMode() }
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Distance Units",
                color = ClearwayColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SegmentedChip(
                    label = "UK Miles (yd / ft)",
                    selected = prefs.distanceUnit == DistanceUnit.IMPERIAL_UK,
                    onClick = { onSelectDistanceUnit(DistanceUnit.IMPERIAL_UK) },
                    modifier = Modifier.weight(1f)
                )
                SegmentedChip(
                    label = "Metric (km / m)",
                    selected = prefs.distanceUnit == DistanceUnit.METRIC,
                    onClick = { onSelectDistanceUnit(DistanceUnit.METRIC) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Simulation Speed",
                color = ClearwayColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1.0f, 1.5f, 2.5f, 4.0f).forEach { speed ->
                    val label = if (speed == 1.0f || speed == 4.0f) "${speed.toInt()}.0x" else "${speed}x"
                    SegmentedChip(
                        label = label,
                        selected = kotlin.math.abs(prefs.simulationSpeedMultiplier - speed) < 0.1f,
                        onClick = { onSelectSimulationSpeed(speed) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            OfflineCachingSection(
                prefs = prefs,
                offlineStatus = offlineStatus,
                onToggleOfflineMode = onToggleOfflineMode,
                onCacheAreaForOffline = onCacheAreaForOffline,
                onClearOfflineCache = onClearOfflineCache
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = ClearwayColors.RoadworkAmber,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = "TomTom Traffic API Key",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Optional — Clearway works out of the box with live OpenStreetMap data.",
                color = ClearwayColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ClearwayColors.SearchFieldBg)
                        .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (apiKeyDraft.isEmpty()) {
                        Text(
                            text = "Paste API key (optional)",
                            color = ClearwayColors.TextMuted,
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = ClearwayColors.TextPrimary,
                            fontSize = 13.sp
                        ),
                        cursorBrush = SolidColor(ClearwayColors.GoBlueBright),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Button(
                    onClick = { onSaveTomTomKey(apiKeyDraft.trim()) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClearwayColors.CtaWhiteSurface,
                        contentColor = ClearwayColors.CtaDarkText
                    ),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text(
                        text = "Save",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Data Sources",
                color = ClearwayColors.TextMuted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Vector tiles by OpenFreeMap · Geocoding by Nominatim (OSM) · Routing by OSRM · Roadworks by Overpass API · Optional live flow & incidents by TomTom.",
                color = ClearwayColors.TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ClearwayColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = ClearwayColors.TextSecondary,
                fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ClearwayColors.CtaDarkText,
                checkedTrackColor = ClearwayColors.CtaWhiteSurface,
                uncheckedThumbColor = ClearwayColors.TextSecondary,
                uncheckedTrackColor = ClearwayColors.SearchFieldBg,
                uncheckedBorderColor = ClearwayColors.HairlineDivider
            )
        )
    }
}

@Composable
private fun SegmentedChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val bgColor = when {
        !enabled && selected -> ClearwayColors.SearchFieldBg.copy(alpha = 0.7f)
        !enabled -> ClearwayColors.SearchFieldBg.copy(alpha = 0.45f)
        selected -> ClearwayColors.CtaWhiteSurface
        else -> ClearwayColors.SearchFieldBg
    }
    val borderColor = when {
        !enabled -> ClearwayColors.HairlineDivider.copy(alpha = 0.5f)
        selected -> ClearwayColors.CtaWhiteSurface
        else -> ClearwayColors.HairlineDivider
    }
    val textColor = when {
        !enabled -> ClearwayColors.TextMuted.copy(alpha = 0.65f)
        selected -> ClearwayColors.CtaDarkText
        else -> ClearwayColors.TextSecondary
    }
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(
                width = 0.8.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun OfflineCachingSection(
    prefs: MapLayerPrefs,
    offlineStatus: OfflineCacheStatus,
    onToggleOfflineMode: () -> Unit,
    onCacheAreaForOffline: () -> Unit,
    onClearOfflineCache: () -> Unit
) {
    val isOffline = offlineStatus.isEffectivelyOffline
    val statusColor = if (isOffline) ClearwayColors.RoadworkAmber else ClearwayColors.ClearEmerald
    val statusLabel = when {
        offlineStatus.forceOfflineMode -> "Forced Offline"
        !offlineStatus.isOnline -> "No Connection"
        else -> "Online"
    }
    val totalCachedBytes = offlineStatus.dataCacheBytes + offlineStatus.mapDownloadedBytes
    val mapStatusText = when {
        offlineStatus.mapDownloadProgress != null -> "Downloading…"
        offlineStatus.mapRegionDownloaded -> "Region Ready"
        else -> "Ambient Cache"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isOffline) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Offline Mode & Caching",
                color = ClearwayColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusLabel,
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        SettingsSwitchRow(
            title = "Offline Mode",
            subtitle = "Use cached maps, routes, places & speed limits with zero mobile data",
            checked = prefs.offlineModeEnabled,
            onCheckedChange = { onToggleOfflineMode() }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Compact dark cache summary card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1A1C20))
                .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CacheStatTile(
                    label = "Places",
                    value = offlineStatus.cachedPlacesCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                CacheStatTile(
                    label = "Routes",
                    value = offlineStatus.cachedRoutesCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                CacheStatTile(
                    label = "Limits",
                    value = offlineStatus.cachedSpeedZonesCount.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = ClearwayColors.HairlineDivider.copy(alpha = 0.7f), thickness = 0.6.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Map: $mapStatusText",
                    color = if (offlineStatus.mapRegionDownloaded) ClearwayColors.ClearEmerald else ClearwayColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Storage: ${formatStorageBytes(totalCachedBytes)}",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        val rawProgress = offlineStatus.mapDownloadProgress
        if (rawProgress != null) {
            val clamped = rawProgress.coerceIn(0f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = clamped,
                label = "offline_map_progress"
            )
            val pct = (clamped * 100f).roundToInt()
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Downloading offline map tiles… $pct%",
                color = ClearwayColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { animatedProgress },
                color = ClearwayColors.GoBlueBright,
                trackColor = ClearwayColors.SearchFieldBg,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onCacheAreaForOffline,
                enabled = offlineStatus.mapDownloadProgress == null,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClearwayColors.CtaWhiteSurface,
                    contentColor = ClearwayColors.CtaDarkText,
                    disabledContainerColor = ClearwayColors.SearchFieldBg,
                    disabledContentColor = ClearwayColors.TextMuted
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1.4f)
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Cache Area Offline",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            OutlinedButton(
                onClick = onClearOfflineCache,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ClearwayColors.HairlineDivider),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = ClearwayColors.TextSecondary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Clear Cache",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CacheStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = value,
            color = ClearwayColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = label,
            color = ClearwayColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatStorageBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.UK, "%.1f KB", safe / 1024.0)
        else -> String.format(Locale.UK, "%.1f MB", safe / (1024.0 * 1024.0))
    }
}

