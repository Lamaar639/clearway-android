package com.clearway.nav.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ClearwayDarkColorScheme = darkColorScheme(
    primary = ClearwayColors.GoBlue,
    onPrimary = ClearwayColors.TextPrimary,
    primaryContainer = ClearwayColors.GoBlueBright,
    onPrimaryContainer = ClearwayColors.TextPrimary,
    secondary = ClearwayColors.CtaWhiteSurface,
    onSecondary = ClearwayColors.CtaDarkText,
    secondaryContainer = ClearwayColors.BannerSecondaryBg,
    onSecondaryContainer = ClearwayColors.TextPrimary,
    tertiary = ClearwayColors.ClearEmerald,
    onTertiary = ClearwayColors.CtaDarkText,
    background = ClearwayColors.ObsidianSurface,
    onBackground = ClearwayColors.TextPrimary,
    surface = ClearwayColors.ObsidianSurface,
    onSurface = ClearwayColors.TextPrimary,
    surfaceVariant = ClearwayColors.CharcoalElevated,
    onSurfaceVariant = ClearwayColors.TextSecondary,
    surfaceContainerLowest = ClearwayColors.BannerPrimaryBg,
    surfaceContainerLow = ClearwayColors.ObsidianSurface,
    surfaceContainer = ClearwayColors.CharcoalElevated,
    surfaceContainerHigh = ClearwayColors.BannerSecondaryBg,
    surfaceContainerHighest = ClearwayColors.SearchFieldBg,
    outline = ClearwayColors.HairlineDivider,
    outlineVariant = ClearwayColors.ControlCircleBg,
    error = ClearwayColors.TrafficRed,
    onError = ClearwayColors.TextPrimary
)

@Composable
fun ClearwayTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ClearwayDarkColorScheme,
        typography = ClearwayTypography,
        content = content
    )
}
