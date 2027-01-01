package com.clearway.nav.ui.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.MapTheme
import com.clearway.nav.domain.MilestoneCelebration
import com.clearway.nav.domain.MilestoneEffectStyle
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class BurstParticle(
    val angleRad: Float,
    val speed: Float,
    val sizeDp: Float,
    val color: Color,
    val spinDeg: Float,
    val isDiamond: Boolean,
    val driftY: Float
)

/**
 * Compact, car-safe milestone celebration banner with a deterministic non-blocking
 * background particle burst tailored to the active [MapTheme] and [MilestoneEffectStyle].
 */
@Composable
fun MilestoneCelebrationOverlay(
    celebration: MilestoneCelebration?,
    mapTheme: MapTheme,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var displayedCelebration by remember { mutableStateOf(celebration) }
    if (celebration != null) {
        displayedCelebration = celebration
    }

    val burstProgress = remember { Animatable(0f) }

    LaunchedEffect(celebration?.id) {
        if (celebration != null) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 1100,
                    easing = ClearwayMotion.EaseOutQuart
                )
            )
        }
    }

    AnimatedVisibility(
        visible = celebration != null,
        enter = scaleIn(
            initialScale = 0.85f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f)
        ) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 400f)
        ) { -it / 2 } + fadeIn(tween(180)),
        exit = fadeOut(tween(200)),
        modifier = modifier.fillMaxWidth()
    ) {
        val active = displayedCelebration ?: return@AnimatedVisibility
        val accent = remember(active.effectStyle, mapTheme) {
            accentColorFor(active.effectStyle, mapTheme)
        }
        val particles = remember(active.id, active.effectStyle) {
            generateParticles(seed = active.id.hashCode().toLong(), style = active.effectStyle)
        }
        val surfaceBg = if (mapTheme == MapTheme.LIGHT) {
            Color(0xF5141517)
        } else {
            ClearwayColors.ObsidianSurface.copy(alpha = 0.96f)
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            // Non-blocking deterministic particle burst drawn directly behind the banner
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
            ) {
                val p = burstProgress.value
                if (p <= 0f || p >= 1f) return@Canvas
                val fade = (1f - p * p).coerceIn(0f, 1f)
                val cx = size.width / 2f
                val cy = size.height / 2f

                when (active.effectStyle) {
                    MilestoneEffectStyle.DISCOVERY_WAVE -> {
                        val maxRadius = (size.width * 0.48f).coerceAtLeast(120.dp.toPx())
                        val r1 = 22.dp.toPx() + maxRadius * p
                        val r2 = (22.dp.toPx() + maxRadius * (p - 0.16f)).coerceAtLeast(0f)
                        drawCircle(
                            color = accent.copy(alpha = fade * 0.65f),
                            radius = r1,
                            center = Offset(cx, cy),
                            style = Stroke(width = (3.dp.toPx() * (1f - p * 0.6f)).coerceAtLeast(1f))
                        )
                        if (p > 0.16f) {
                            val fade2 = (1f - ((p - 0.16f) / 0.84f)).coerceIn(0f, 1f)
                            drawCircle(
                                color = Color(0xFF38BDF8).copy(alpha = fade2 * 0.45f),
                                radius = r2,
                                center = Offset(cx, cy),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }

                    MilestoneEffectStyle.PIXEL_BURST -> {
                        val maxTravel = size.width * 0.44f
                        for (i in particles.indices) {
                            val pt = particles[i]
                            val dist = maxTravel * pt.speed * p
                            val px = cx + cos(pt.angleRad) * dist
                            val py = cy + sin(pt.angleRad) * dist * 0.56f + pt.driftY * p * 18.dp.toPx()
                            val pxSize = pt.sizeDp.dp.toPx() * (1f - p * 0.35f)
                            // Snap slightly to 2px grid for crisp retro arcade feel
                            val snappedX = (px / 2f).toInt() * 2f - pxSize / 2f
                            val snappedY = (py / 2f).toInt() * 2f - pxSize / 2f
                            drawRect(
                                color = pt.color.copy(alpha = fade),
                                topLeft = Offset(snappedX, snappedY),
                                size = Size(pxSize, pxSize)
                            )
                        }
                    }

                    MilestoneEffectStyle.NEON_SPARKS -> {
                        val maxTravel = size.width * 0.48f
                        for (i in particles.indices) {
                            val pt = particles[i]
                            val dist = maxTravel * pt.speed * p
                            val headX = cx + cos(pt.angleRad) * dist
                            val headY = cy + sin(pt.angleRad) * dist * 0.54f
                            if (pt.isDiamond) {
                                val d = pt.sizeDp.dp.toPx() * (1f - p * 0.25f)
                                rotate(degrees = 45f + pt.spinDeg * p, pivot = Offset(headX, headY)) {
                                    drawRect(
                                        color = pt.color.copy(alpha = fade),
                                        topLeft = Offset(headX - d / 2f, headY - d / 2f),
                                        size = Size(d, d)
                                    )
                                }
                            } else {
                                val tailDist = (dist - 16.dp.toPx() * (1f - p * 0.5f)).coerceAtLeast(0f)
                                val tailX = cx + cos(pt.angleRad) * tailDist
                                val tailY = cy + sin(pt.angleRad) * tailDist * 0.54f
                                drawLine(
                                    color = pt.color.copy(alpha = fade),
                                    start = Offset(tailX, tailY),
                                    end = Offset(headX, headY),
                                    strokeWidth = 2.6.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }

                    MilestoneEffectStyle.CONFETTI -> {
                        val maxTravel = size.width * 0.45f
                        for (i in particles.indices) {
                            val pt = particles[i]
                            val dist = maxTravel * pt.speed * p
                            val px = cx + cos(pt.angleRad) * dist
                            val py = cy + sin(pt.angleRad) * dist * 0.52f + pt.driftY * p * p * 36.dp.toPx()
                            val w = pt.sizeDp.dp.toPx()
                            val h = w * 0.58f
                            rotate(degrees = pt.spinDeg * p, pivot = Offset(px, py)) {
                                drawRect(
                                    color = pt.color.copy(alpha = fade),
                                    topLeft = Offset(px - w / 2f, py - h / 2f),
                                    size = Size(w, h)
                                )
                            }
                        }
                    }
                }
            }

            // Compact Floating Obsidian Banner Card (tappable to dismiss early)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(onClick = onDismiss)
                    .shadow(
                        elevation = 16.dp,
                        shape = RoundedCornerShape(18.dp),
                        ambientColor = accent.copy(alpha = 0.55f),
                        spotColor = accent.copy(alpha = 0.55f)
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .background(surfaceBg)
                    .border(
                        width = 1.5.dp,
                        color = accent,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                // Rounded icon badge
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        imageVector = iconForAchievementKey(active.iconKey, active.isDiscovery),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(23.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = active.title,
                        color = ClearwayColors.TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = active.subtitle,
                        color = ClearwayColors.TextSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (active.xpReward > 0) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "+${active.xpReward} XP",
                            color = if (isLightAccent(accent)) ClearwayColors.CtaDarkText else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private fun generateParticles(
    seed: Long,
    style: MilestoneEffectStyle
): List<BurstParticle> {
    if (style == MilestoneEffectStyle.DISCOVERY_WAVE) return emptyList()
    val rng = Random(seed)
    val palette = when (style) {
        MilestoneEffectStyle.PIXEL_BURST -> listOf(
            Color(0xFFF4D35E), // retro gold
            Color(0xFF4ADE80), // emerald
            Color(0xFF22D3EE), // cyan
            Color(0xFFFFFFFF)
        )
        MilestoneEffectStyle.NEON_SPARKS -> listOf(
            Color(0xFF00F5FF), // electric cyan
            Color(0xFFFF2E93), // synthwave magenta
            Color(0xFFA855F7), // violet
            Color(0xFFF5F3FF)
        )
        MilestoneEffectStyle.CONFETTI -> listOf(
            Color(0xFFF59E0B), // gold
            Color(0xFF10B981), // emerald
            Color(0xFFEAECEF), // white fleck
            Color(0xFF38BDF8)  // crisp sky accent
        )
        MilestoneEffectStyle.DISCOVERY_WAVE -> emptyList()
    }
    val count = when (style) {
        MilestoneEffectStyle.PIXEL_BURST -> 28
        MilestoneEffectStyle.NEON_SPARKS -> 26
        MilestoneEffectStyle.CONFETTI -> 30
        MilestoneEffectStyle.DISCOVERY_WAVE -> 0
    }
    return List(count) { idx ->
        val baseAngle = (2.0 * PI * idx / count) + (rng.nextFloat() - 0.5f) * 0.28
        BurstParticle(
            angleRad = baseAngle.toFloat(),
            speed = 0.48f + rng.nextFloat() * 0.62f,
            sizeDp = when (style) {
                MilestoneEffectStyle.PIXEL_BURST -> 5f + rng.nextInt(3) * 2.5f
                MilestoneEffectStyle.NEON_SPARKS -> 4.5f + rng.nextFloat() * 4.5f
                MilestoneEffectStyle.CONFETTI -> 6f + rng.nextFloat() * 5f
                MilestoneEffectStyle.DISCOVERY_WAVE -> 0f
            },
            color = palette[rng.nextInt(palette.size)],
            spinDeg = (rng.nextFloat() - 0.5f) * 280f,
            isDiamond = idx % 3 == 0,
            driftY = 0.4f + rng.nextFloat() * 0.9f
        )
    }
}

private fun accentColorFor(style: MilestoneEffectStyle, theme: MapTheme): Color = when (style) {
    MilestoneEffectStyle.PIXEL_BURST -> Color(0xFFF4D35E)
    MilestoneEffectStyle.NEON_SPARKS -> Color(0xFF00F5FF)
    MilestoneEffectStyle.DISCOVERY_WAVE -> when (theme) {
        MapTheme.GAMER_NEON -> Color(0xFFFF2E93)
        MapTheme.RETRO_8BIT -> Color(0xFF4ADE80)
        else -> ClearwayColors.ClearEmerald
    }
    MilestoneEffectStyle.CONFETTI -> when (theme) {
        MapTheme.GAMER_NEON -> Color(0xFFFF2E93)
        MapTheme.RETRO_8BIT -> Color(0xFFF4D35E)
        else -> ClearwayColors.ClearEmerald
    }
}

private fun isLightAccent(color: Color): Boolean {
    val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return luminance > 0.62f
}

private fun iconForAchievementKey(iconKey: String, isDiscovery: Boolean): ImageVector {
    val key = iconKey.lowercase()
    return when {
        isDiscovery || key.contains("area") || key.contains("explore") || key.contains("discover") || key.contains("compass") ->
            Icons.Rounded.Explore
        key.contains("left") -> Icons.Rounded.TurnLeft
        key.contains("right") -> Icons.Rounded.TurnRight
        key.contains("dist") || key.contains("road") || key.contains("route") -> Icons.Rounded.Route
        key.contains("report") || key.contains("work") -> Icons.Rounded.Construction
        key.contains("style") || key.contains("theme") || key.contains("paint") -> Icons.Rounded.Palette
        key.contains("trip") || key.contains("flag") -> Icons.Rounded.Flag
        else -> Icons.Rounded.EmojiEvents
    }
}
