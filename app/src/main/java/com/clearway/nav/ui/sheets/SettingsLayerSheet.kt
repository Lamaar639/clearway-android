package com.clearway.nav.ui.sheets

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.data.DriverRankInfo
import com.clearway.nav.domain.DistanceUnit
import com.clearway.nav.domain.DriverIconStyle
import com.clearway.nav.domain.DriverTrailStyle
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.OfflineCacheStatus
import com.clearway.nav.domain.SavedPlace
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.ui.theme.ClearwayColors
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsLayerSheet(
    visible: Boolean,
    prefs: MapLayerPrefs,
    offlineStatus: OfflineCacheStatus,
    savedPlaces: List<SavedPlace>,
    initialEditingPlaceKey: String?,
    driverRank: DriverRankInfo,
    unlockedAchievementsCount: Int,
    totalAchievementsCount: Int,
    onDismiss: () -> Unit,
    onOpenDriverProfile: () -> Unit,
    onSelectMapTheme: (MapTheme) -> Unit,
    onSelectDriverIcon: (DriverIconStyle) -> Unit,
    onImportCustomIcon: () -> Unit,
    onSelectTrailStyle: (DriverTrailStyle) -> Unit,
    onToggleMilestoneEffects: () -> Unit,
    onToggleTrafficGlow: () -> Unit,
    onToggleRoadworks: () -> Unit,
    onToggleSpeedLimit: () -> Unit,
    onSelectSpeedWarningThreshold: (Int) -> Unit,
    onToggleCalmMode: () -> Unit,
    onToggleOfflineMode: () -> Unit,
    onCacheAreaForOffline: () -> Unit,
    onClearOfflineCache: () -> Unit,
    onSelectDistanceUnit: (DistanceUnit) -> Unit,
    onSaveHomeOrWork: (String, SearchPlace) -> Unit,
    onUseCurrentLocationForPlace: (String) -> Unit,
    onClearSavedPlace: (String) -> Unit,
    onSearchAddressForSettings: suspend (String) -> List<SearchPlace>
) {
    if (!visible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingKey by remember(visible, initialEditingPlaceKey) { mutableStateOf(initialEditingPlaceKey) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Settings",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 20.sp,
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
            Spacer(modifier = Modifier.height(14.dp))

            // Saved Places (Home & Work) with inline address search + Use Current Location
            SavedPlacesSection(
                savedPlaces = savedPlaces,
                editingKey = editingKey,
                onEditToggle = { key -> editingKey = if (editingKey == key) null else key },
                onSavePlace = { key, place ->
                    onSaveHomeOrWork(key, place)
                    editingKey = null
                },
                onUseCurrentLocation = { key ->
                    onUseCurrentLocationForPlace(key)
                    editingKey = null
                },
                onClearPlace = { key ->
                    onClearSavedPlace(key)
                    if (editingKey == key) editingKey = null
                },
                onSearchAddress = onSearchAddressForSettings
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Map & Driving HUD",
                color = ClearwayColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
            )

            SettingsSwitchRow(
                title = "Ambient Traffic Glow",
                subtitle = "Soft crimson & amber heatmap beneath roads",
                checked = prefs.showTrafficGlow,
                onCheckedChange = { onToggleTrafficGlow() }
            )
            SettingsSwitchRow(
                title = "Roadworks & Closures",
                subtitle = "Show live roadworks, closures, and delay badges",
                checked = prefs.showRoadworks,
                onCheckedChange = { onToggleRoadworks() }
            )
            SettingsSwitchRow(
                title = "Speed Limit Sign",
                subtitle = "Show road speed limit when available",
                checked = prefs.showSpeedLimit,
                onCheckedChange = { onToggleSpeedLimit() }
            )

            val speedUnitSuffix = if (prefs.distanceUnit == DistanceUnit.IMPERIAL_UK) "mph" else "km/h"
            val thresholdEnabled = prefs.showSpeedLimit
            val thresholdSubtitle = if (prefs.speedWarningThreshold <= 0) {
                "Show red speed card immediately over limit"
            } else {
                "Show red speed card at +${prefs.speedWarningThreshold} $speedUnitSuffix over limit"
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
                        val chipLabel = if (threshold == 0) "Limit" else "+$threshold $speedUnitSuffix"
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

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            // Prominent Driver Garage & Achievements card + Map Theme, Icon & Trails
            MapStyleCustomizationSection(
                prefs = prefs,
                driverRank = driverRank,
                unlockedCount = unlockedAchievementsCount,
                totalCount = totalAchievementsCount,
                onOpenDriverProfile = onOpenDriverProfile,
                onSelectMapTheme = onSelectMapTheme,
                onSelectDriverIcon = onSelectDriverIcon,
                onImportCustomIcon = onImportCustomIcon,
                onSelectTrailStyle = onSelectTrailStyle,
                onToggleMilestoneEffects = onToggleMilestoneEffects
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            // Plain-English Offline Maps section
            OfflineMapsSection(
                prefs = prefs,
                offlineStatus = offlineStatus,
                onToggleOfflineMode = onToggleOfflineMode,
                onCacheAreaForOffline = onCacheAreaForOffline,
                onClearOfflineCache = onClearOfflineCache
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Map data © OpenStreetMap contributors · OpenFreeMap · OSRM",
                color = ClearwayColors.TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun SavedPlacesSection(
    savedPlaces: List<SavedPlace>,
    editingKey: String?,
    onEditToggle: (String) -> Unit,
    onSavePlace: (String, SearchPlace) -> Unit,
    onUseCurrentLocation: (String) -> Unit,
    onClearPlace: (String) -> Unit,
    onSearchAddress: suspend (String) -> List<SearchPlace>
) {
    val home = savedPlaces.firstOrNull {
        it.iconKey.equals("home", ignoreCase = true) || it.label.equals("home", ignoreCase = true)
    }
    val work = savedPlaces.firstOrNull {
        it.iconKey.equals("work", ignoreCase = true) || it.label.equals("work", ignoreCase = true)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Saved Places",
            color = ClearwayColors.TextPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold
        )

        SavedPlaceEditorCard(
            iconKey = "home",
            label = "Home",
            icon = Icons.Rounded.Home,
            currentPlace = home,
            isEditing = editingKey == "home",
            onEditToggle = { onEditToggle("home") },
            onSavePlace = { place -> onSavePlace("home", place) },
            onUseCurrentLocation = { onUseCurrentLocation("home") },
            onClear = { onClearPlace("home") },
            onSearchAddress = onSearchAddress
        )

        SavedPlaceEditorCard(
            iconKey = "work",
            label = "Work",
            icon = Icons.Rounded.Work,
            currentPlace = work,
            isEditing = editingKey == "work",
            onEditToggle = { onEditToggle("work") },
            onSavePlace = { place -> onSavePlace("work", place) },
            onUseCurrentLocation = { onUseCurrentLocation("work") },
            onClear = { onClearPlace("work") },
            onSearchAddress = onSearchAddress
        )
    }
}

@Composable
private fun SavedPlaceEditorCard(
    iconKey: String,
    label: String,
    icon: ImageVector,
    currentPlace: SavedPlace?,
    isEditing: Boolean,
    onEditToggle: () -> Unit,
    onSavePlace: (SearchPlace) -> Unit,
    onUseCurrentLocation: () -> Unit,
    onClear: () -> Unit,
    onSearchAddress: suspend (String) -> List<SearchPlace>
) {
    var query by remember(isEditing, iconKey) { mutableStateOf("") }
    var searching by remember(isEditing, iconKey) { mutableStateOf(false) }
    var results by remember(isEditing, iconKey) { mutableStateOf<List<SearchPlace>>(emptyList()) }

    LaunchedEffect(isEditing, query) {
        if (!isEditing || query.isBlank()) {
            searching = false
            results = emptyList()
            return@LaunchedEffect
        }
        searching = true
        delay(300L)
        results = runCatching { onSearchAddress(query.trim()) }.getOrDefault(emptyList())
        searching = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1A1C20))
            .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ClearwayColors.SearchFieldBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = ClearwayColors.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = currentPlace?.address ?: "Not set",
                    color = if (currentPlace != null) ClearwayColors.TextSecondary else ClearwayColors.TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (currentPlace != null && !isEditing) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear $label",
                        tint = ClearwayColors.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ClearwayColors.SearchFieldBg)
                    .clickable(onClick = onEditToggle)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (currentPlace != null && !isEditing) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = ClearwayColors.TextPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = when {
                            isEditing -> "Cancel"
                            currentPlace != null -> "Edit"
                            else -> "Set"
                        },
                        color = ClearwayColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        AnimatedVisibility(visible = isEditing) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Inline address search field
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ClearwayColors.SearchFieldBg)
                        .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = ClearwayColors.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search $label address or postcode",
                                color = ClearwayColors.TextMuted,
                                fontSize = 13.sp
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = ClearwayColors.TextPrimary,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(ClearwayColors.GoBlueBright),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = ClearwayColors.TextSecondary
                        )
                    }
                }

                // 1-tap Use Current Location pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ClearwayColors.GoBlue.copy(alpha = 0.16f))
                        .border(0.8.dp, ClearwayColors.GoBlueBright.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        .clickable(onClick = onUseCurrentLocation)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        tint = ClearwayColors.GoBlueBright,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Use Current Location",
                        color = ClearwayColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Live Nominatim results
                if (results.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF141517))
                            .border(0.7.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
                    ) {
                        results.take(4).forEachIndexed { idx, place ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSavePlace(place) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = ClearwayColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = place.name,
                                        color = ClearwayColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (place.subtitle.isNotBlank()) {
                                        Text(
                                            text = place.subtitle,
                                            color = ClearwayColors.TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (idx < results.take(4).lastIndex) {
                                HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.6.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineMapsSection(
    prefs: MapLayerPrefs,
    offlineStatus: OfflineCacheStatus,
    onToggleOfflineMode: () -> Unit,
    onCacheAreaForOffline: () -> Unit,
    onClearOfflineCache: () -> Unit
) {
    val isOffline = offlineStatus.isEffectivelyOffline
    val statusColor = if (isOffline) ClearwayColors.RoadworkAmber else ClearwayColors.ClearEmerald
    val totalCachedBytes = offlineStatus.dataCacheBytes + offlineStatus.mapDownloadedBytes
    val singleLineStatus = when {
        offlineStatus.mapDownloadProgress != null -> {
            val pct = (offlineStatus.mapDownloadProgress.coerceIn(0f, 1f) * 100f).roundToInt()
            "Downloading area… $pct%"
        }
        offlineStatus.mapRegionDownloaded -> "Offline area saved · ${formatStorageBytes(totalCachedBytes)} ready"
        totalCachedBytes > 0L -> "Auto-cached: ${formatStorageBytes(totalCachedBytes)}"
        else -> "No offline area saved yet"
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
                text = "Offline Maps",
                color = ClearwayColors.TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Download maps, detour corridors, on-device routing & speed limits around you so Clearway keeps working without signal.",
            color = ClearwayColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1A1C20))
                .border(0.8.dp, ClearwayColors.HairlineDivider, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = singleLineStatus,
                color = if (offlineStatus.mapRegionDownloaded) ClearwayColors.ClearEmerald else ClearwayColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        val rawProgress = offlineStatus.mapDownloadProgress
        if (rawProgress != null) {
            val clamped = rawProgress.coerceIn(0f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = clamped,
                label = "offline_map_progress"
            )
            Spacer(modifier = Modifier.height(10.dp))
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
                    .weight(1.25f)
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Download This Area",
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
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Clear Offline Data",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        SettingsSwitchRow(
            title = "Offline Only Mode",
            subtitle = "Use only saved maps & routes without mobile data",
            checked = prefs.offlineModeEnabled,
            onCheckedChange = { onToggleOfflineMode() }
        )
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
private fun MapStyleCustomizationSection(
    prefs: MapLayerPrefs,
    driverRank: DriverRankInfo,
    unlockedCount: Int,
    totalCount: Int,
    onOpenDriverProfile: () -> Unit,
    onSelectMapTheme: (MapTheme) -> Unit,
    onSelectDriverIcon: (DriverIconStyle) -> Unit,
    onImportCustomIcon: () -> Unit,
    onSelectTrailStyle: (DriverTrailStyle) -> Unit,
    onToggleMilestoneEffects: () -> Unit
) {
    val accent = themeAccentColor(prefs.mapTheme)

    Column(modifier = Modifier.fillMaxWidth()) {
        // Prominent Driver Garage & Achievements card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1A1D23))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenDriverProfile)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Driver Garage & Achievements",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Lv ${driverRank.level} · ${driverRank.title} · $unlockedCount/$totalCount badges",
                    color = ClearwayColors.TextSecondary,
                    fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open Driver Garage",
                tint = ClearwayColors.TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Map Theme, Icon & Trails",
            color = ClearwayColors.TextPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))

        // Map Theme chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapTheme.entries.forEach { theme ->
                CompactOptionChip(
                    label = theme.displayName,
                    selected = prefs.mapTheme == theme,
                    accent = themeAccentColor(theme),
                    onClick = { onSelectMapTheme(theme) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Driver Icon chips + Import Icon button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DriverIconStyle.entries
                .filter { it != DriverIconStyle.CUSTOM_IMAGE }
                .forEach { icon ->
                    CompactOptionChip(
                        label = icon.displayName,
                        selected = prefs.driverIconStyle == icon,
                        accent = accent,
                        onClick = { onSelectDriverIcon(icon) }
                    )
                }

            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (prefs.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) accent.copy(alpha = 0.22f)
                        else ClearwayColors.SearchFieldBg
                    )
                    .border(
                        width = 0.9.dp,
                        color = if (prefs.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) accent
                        else ClearwayColors.HairlineDivider,
                        shape = RoundedCornerShape(999.dp)
                    )
                    .clickable(onClick = onImportCustomIcon)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = if (prefs.driverIconStyle == DriverIconStyle.CUSTOM_IMAGE) accent else ClearwayColors.TextPrimary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Import Icon",
                    color = ClearwayColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Driver Trail chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DriverTrailStyle.entries.forEach { trail ->
                CompactOptionChip(
                    label = trail.displayName,
                    selected = prefs.driverTrailStyle == trail,
                    accent = trailAccentColor(trail),
                    onClick = { onSelectTrailStyle(trail) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        SettingsSwitchRow(
            title = "Milestone Effects",
            subtitle = "Play celebratory bursts when unlocking badges or new areas",
            checked = prefs.milestoneEffectsEnabled,
            onCheckedChange = { onToggleMilestoneEffects() }
        )
    }
}

@Composable
private fun CompactOptionChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else ClearwayColors.SearchFieldBg)
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (selected) accent else ClearwayColors.HairlineDivider,
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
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

private fun formatStorageBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.UK, "%.1f KB", safe / 1024.0)
        else -> String.format(Locale.UK, "%.1f MB", safe / (1024.0 * 1024.0))
    }
}
