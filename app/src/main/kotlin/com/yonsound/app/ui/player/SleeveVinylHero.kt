package com.yonsound.app.ui.player

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Modern Blue Mist "Sleeve & Peeking Vinyl" Now Playing hero inspired by `playingscreen.jpg`.
 *
 * Combines a crisp rounded-square album sleeve (`28.dp` radius) floating over a soft Blue Mist
 * diffused shadow with a tactile, multi-groove 33⅓ RPM vinyl record peeking out from the right
 * edge — gliding out smoothly while playing and tucking gently inward when paused.
 */
@Composable
internal fun SleeveVinylHero(
    track: TrackItem,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isDark: Boolean,
    playbackSpeed: Float,
    ambientProgress: Float,
    modifier: Modifier = Modifier,
    onTapPlayPause: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val latestPlaying by rememberUpdatedState(isPlaying && animEnabled && ambientProgress < 0.95f)
    val latestSpeed by rememberUpdatedState(playbackSpeed.coerceIn(0.5f, 2.0f))
    val scope = rememberCoroutineScope()

    // Continuous 33⅓ RPM rotation (200 deg/sec) with zero reset across pause/resume
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastMs = SystemClock.uptimeMillis()
        while (isActive) {
            withFrameNanos {
                val now = SystemClock.uptimeMillis()
                val dtSec = ((now - lastMs).coerceIn(0L, 64L)) / 1000f
                lastMs = now
                if (latestPlaying) {
                    rotationDeg = (rotationDeg + 200f * latestSpeed * dtSec) % 360f
                }
            }
        }
    }

    // Vinyl peek factor: glides out further when actively spinning, tucks slightly when paused
    val peekFraction by animateFloatAsState(
        targetValue = if (isPlaying) 0.34f else 0.23f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessLow)
        } else {
            tween(0)
        },
        label = "vinyl_peek_fraction"
    )

    val bufferingPulse by animateFloatAsState(
        targetValue = if (isBuffering) 1f else 0f,
        animationSpec = tween(260),
        label = "vinyl_buffer_glow"
    )

    val swipeOffsetX = remember { Animatable(0f) }

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(track.id) {
                var dragTotal = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        dragTotal += dragAmount
                        scope.launch {
                            swipeOffsetX.snapTo((dragTotal * 0.45f).coerceIn(-120f, 120f))
                        }
                    },
                    onDragEnd = {
                        when {
                            dragTotal < -96f -> onSwipeNext()
                            dragTotal > 96f -> onSwipePrevious()
                        }
                        scope.launch {
                            swipeOffsetX.animateTo(
                                0f,
                                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                            )
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            swipeOffsetX.animateTo(
                                0f,
                                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                            )
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val minSide = min(maxWidth.value, maxHeight.value).dp
        // Leave generous room on the right so the peeking vinyl never clips
        val sleeveSize: Dp = (minSide * 0.74f).coerceIn(172.dp, 286.dp)
        val discSize: Dp = sleeveSize * 0.93f
        // Shift the composite slightly left so [Sleeve + Peeking Disc] feels optically centered
        val compositeShiftLeft: Dp = discSize * (peekFraction * 0.46f)
        val discRevealOffset: Dp = discSize * peekFraction

        val sleeveCorner = 28.dp
        val sleeveShape = RoundedCornerShape(sleeveCorner)
        val shadowTint = if (isDark) {
            Color.Black.copy(alpha = 0.62f)
        } else {
            YonsoundBrandColors.SlateDeep.copy(alpha = 0.28f)
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(swipeOffsetX.value.roundToInt(), 0) },
            contentAlignment = Alignment.Center
        ) {
            // Soft diffused Blue Mist ambient floor shadow under the sleeve
            Box(
                modifier = Modifier
                    .offset(x = -compositeShiftLeft, y = 18.dp)
                    .size(sleeveSize * 0.86f)
                    .graphicsLayer { alpha = if (isDark) 0.46f else 0.34f }
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                if (isDark) YonsoundBrandColors.DarkWaveMid else YonsoundBrandColors.SlateDark,
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )

            // 1. Peeking Modern Tactile Vinyl Record (behind right edge of the sleeve)
            Box(
                modifier = Modifier
                    .offset(x = -compositeShiftLeft + discRevealOffset)
                    .size(discSize)
                    .shadow(
                        elevation = if (isDark) 18.dp else 14.dp,
                        shape = CircleShape,
                        ambientColor = shadowTint,
                        spotColor = shadowTint
                    ),
                contentAlignment = Alignment.Center
            ) {
                TactileBlueMistVinylCanvas(
                    rotationDeg = rotationDeg,
                    isDark = isDark,
                    bufferingAlpha = bufferingPulse,
                    modifier = Modifier.fillMaxSize()
                )
                // Center vinyl label artwork ring
                Box(
                    modifier = Modifier
                        .size(discSize * 0.36f)
                        .graphicsLayer { rotationZ = rotationDeg }
                        .clip(CircleShape)
                        .background(
                            if (isDark) YonsoundBrandColors.DarkWaveMid else YonsoundBrandColors.MistLight
                        )
                        .border(
                            width = 2.5.dp,
                            color = if (isDark) YonsoundBrandColors.DarkWaveFront.copy(alpha = 0.55f)
                            else YonsoundBrandColors.IceTint,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = track.thumbnailUrl,
                        animationSpec = tween(280),
                        label = "vinyl_label_art"
                    ) { artUrl ->
                        TrackArtwork(
                            url = artUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = 0.86f },
                            cornerRadius = 999.dp
                        )
                    }
                    // Metallic Blue Mist spindle ring & center hole
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDark) YonsoundBrandColors.DarkBgCenter else YonsoundBrandColors.LightSurface
                            )
                            .border(
                                width = 2.dp,
                                color = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDark,
                                shape = CircleShape
                            )
                    )
                }
            }

            // 2. Foreground Rounded-Square Album Sleeve
            val tapInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .offset(x = -compositeShiftLeft)
                    .size(sleeveSize)
                    .shadow(
                        elevation = if (isDark) 24.dp else 20.dp,
                        shape = sleeveShape,
                        ambientColor = shadowTint,
                        spotColor = shadowTint
                    )
                    .clip(sleeveShape)
                    .background(
                        if (isDark) YonsoundBrandColors.PastelDarkElevated else YonsoundBrandColors.PastelLightElevated
                    )
                    .clickable(
                        interactionSource = tapInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onTapPlayPause
                    )
            ) {
                Crossfade(
                    targetState = track.thumbnailUrl,
                    animationSpec = tween(260),
                    label = "sleeve_cover_art"
                ) { artUrl ->
                    TrackArtwork(
                        url = artUrl,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = sleeveCorner
                    )
                }
                // Subtle satin sleeve sheen & fine border so dark covers stay crisp in Dark Mode
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (isDark) 0.08f else 0.14f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = if (isDark) 0.14f else 0.05f)
                                ),
                                start = Offset.Zero,
                                end = Offset(900f, 900f)
                            )
                        )
                        .border(
                            width = 0.85.dp,
                            color = if (isDark) Color.White.copy(alpha = 0.12f)
                            else YonsoundBrandColors.SlateDark.copy(alpha = 0.10f),
                            shape = sleeveShape
                        )
                )
            }
        }
    }
}

/**
 * Reusable miniature Sleeve + Peeking Vinyl cover badge for Home Spotlight, Search Top Result,
 * and Library active collection cards — tying all 4 screens together with one signature motif.
 */
@Composable
internal fun MiniPeekingVinylCover(
    artworkUrl: String?,
    contentDescription: String?,
    isDark: Boolean,
    sleeveSize: Dp = 62.dp,
    cornerRadius: Dp = 16.dp,
    peekOffset: Dp = 17.dp,
    modifier: Modifier = Modifier
) {
    val discSize = sleeveSize * 0.90f
    Box(
        modifier = modifier.size(width = sleeveSize + peekOffset, height = sleeveSize),
        contentAlignment = Alignment.CenterStart
    ) {
        // Peeking mini vinyl disc on the right
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(discSize)
        ) {
            drawMiniBlueMistDisc(isDark = isDark)
        }
        // Foreground rounded-square cover sleeve
        Box(
            modifier = Modifier
                .size(sleeveSize)
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(cornerRadius),
                    ambientColor = YonsoundBrandColors.SlateDeep.copy(alpha = 0.22f),
                    spotColor = YonsoundBrandColors.SlateDeep.copy(alpha = 0.22f)
                )
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    if (isDark) YonsoundBrandColors.PastelDarkElevated else YonsoundBrandColors.PastelLightElevated
                )
                .border(
                    width = 0.75.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.12f)
                    else YonsoundBrandColors.SlateDark.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(cornerRadius)
                )
        ) {
            TrackArtwork(
                url = artworkUrl,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = cornerRadius
            )
        }
    }
}

@Composable
private fun TactileBlueMistVinylCanvas(
    rotationDeg: Float,
    isDark: Boolean,
    bufferingAlpha: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        // Base deep obsidian-slate vinyl body
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF232F3D),
                    Color(0xFF151D26),
                    Color(0xFF10161E),
                    Color(0xFF1B2633)
                ),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )

        // Static anisotropic light sheen across the vinyl surface (stays anchored to top-left light)
        drawArc(
            brush = Brush.sweepGradient(
                0.00f to Color.Transparent,
                0.08f to Color.White.copy(alpha = 0.11f),
                0.16f to Color.Transparent,
                0.50f to Color.Transparent,
                0.58f to YonsoundBrandColors.MistLight.copy(alpha = 0.13f),
                0.66f to Color.Transparent,
                1.00f to Color.Transparent,
                center = center
            ),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = true,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f)
        )

        // Concentric vinyl micro-grooves + rotating groove light ticks so rotation is visibly alive
        val grooveFractions = floatArrayOf(0.46f, 0.52f, 0.58f, 0.64f, 0.70f, 0.76f, 0.82f, 0.88f, 0.93f)
        for (i in grooveFractions.indices) {
            val r = radius * grooveFractions[i]
            val alpha = if (i % 2 == 0) 0.11f else 0.06f
            drawCircle(
                color = YonsoundBrandColors.IceTint.copy(alpha = alpha),
                radius = r,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        rotate(degrees = rotationDeg, pivot = center) {
            val arcRadius = radius * 0.78f
            val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
            drawArc(
                color = YonsoundBrandColors.IceTint.copy(alpha = 0.22f),
                startAngle = -34f,
                sweepAngle = 42f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = YonsoundBrandColors.MistLight.copy(alpha = 0.18f),
                startAngle = 146f,
                sweepAngle = 38f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.62f, center.y - radius * 0.62f),
                size = Size(radius * 1.24f, radius * 1.24f),
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Outer satin rim highlight (+ subtle Blue Mist pulse while buffering)
        val rimColor = if (bufferingAlpha > 0.02f) {
            (if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.MistLight)
                .copy(alpha = 0.25f + 0.45f * bufferingAlpha)
        } else {
            Color.White.copy(alpha = 0.14f)
        }
        drawCircle(
            color = rimColor,
            radius = radius - 0.8.dp.toPx(),
            center = center,
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
}

private fun DrawScope.drawMiniBlueMistDisc(isDark: Boolean) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    drawCircle(color = Color(0xFF17202B), radius = r, center = c)
    drawCircle(
        color = YonsoundBrandColors.IceTint.copy(alpha = 0.14f),
        radius = r * 0.78f,
        center = c,
        style = Stroke(width = 0.9.dp.toPx())
    )
    drawCircle(
        color = YonsoundBrandColors.IceTint.copy(alpha = 0.10f),
        radius = r * 0.60f,
        center = c,
        style = Stroke(width = 0.8.dp.toPx())
    )
    drawCircle(
        color = if (isDark) YonsoundBrandColors.DarkWaveMid else YonsoundBrandColors.MistLight,
        radius = r * 0.36f,
        center = c
    )
    drawCircle(
        color = Color(0xFF17202B),
        radius = r * 0.10f,
        center = c
    )
}
