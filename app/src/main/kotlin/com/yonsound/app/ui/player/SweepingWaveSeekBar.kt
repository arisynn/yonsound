package com.yonsound.app.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Minimalist sweeping single-arc sine-wave seek bar inspired by `playingscreen.jpg`,
 * styled strictly in YonSound's Blue Mist palette:
 * - Soft left fade-in along a graceful S-curve
 * - Crisp active Blue Mist stroke up to the circular thumb orb
 * - Subtle buffered and remaining curve to the right
 */
@Composable
internal fun SweepingWaveSeekBar(
    value: Float,
    bufferedValue: Float,
    activeColor: Color,
    trackColor: Color,
    bufferedColor: Color,
    thumbInnerColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clamped = value.coerceIn(0f, 1f)
    val clampedBuffered = bufferedValue.coerceIn(clamped, 1f)
    val haptics = LocalHapticFeedback.current
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinish by rememberUpdatedState(onValueChangeFinished)
    var isDragging by remember { mutableStateOf(false) }

    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.28f else 1.0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "sweep_wave_thumb_scale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
                setProgress { target ->
                    latestOnChange(target.coerceIn(0f, 1f))
                    latestOnFinish()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val pad = 10.dp.toPx()
                    val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                    val fraction = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnChange(fraction)
                    latestOnFinish()
                }
            }
            .pointerInput(Unit) {
                var lastTickBucket = -1
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        isDragging = true
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val fraction = ((start.x - pad) / usable).coerceIn(0f, 1f)
                        lastTickBucket = (fraction * 20f).toInt()
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnChange(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                        val fraction = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                        val bucket = (fraction * 20f).toInt()
                        if (abs(bucket - lastTickBucket) >= 1) {
                            lastTickBucket = bucket
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestOnChange(fraction)
                    },
                    onDragEnd = {
                        isDragging = false
                        latestOnFinish()
                    },
                    onDragCancel = {
                        isDragging = false
                        latestOnFinish()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padX = 10.dp.toPx()
            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
            val centerY = size.height * 0.52f
            val amplitude = (size.height * 0.27f).coerceAtMost(14.dp.toPx())

            // Graceful single S-wave matching playingscreen.jpg: dips gently left, crests right, tapers down
            fun waveY(t: Float): Float {
                val angle = (t * 1.82f * PI + 0.16f * PI).toFloat()
                return centerY + sin(angle) * amplitude
            }

            val samples = 72
            fun buildSegmentPath(startT: Float, endT: Float): Path? {
                if (endT <= startT + 0.002f) return null
                val path = Path()
                val steps = ((endT - startT) * samples).toInt().coerceAtLeast(2)
                for (i in 0..steps) {
                    val t = startT + (endT - startT) * (i.toFloat() / steps.toFloat())
                    val x = padX + usableW * t
                    val y = waveY(t)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                return path
            }

            val strokePx = 2.8.dp.toPx()

            // 1. Remaining unplayed wave segment
            buildSegmentPath(clamped, 1f)?.let { remPath ->
                drawPath(
                    path = remPath,
                    color = trackColor,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            // 2. Buffered segment ahead of playhead
            if (clampedBuffered > clamped + 0.01f) {
                buildSegmentPath(clamped, clampedBuffered)?.let { bufPath ->
                    drawPath(
                        path = bufPath,
                        color = bufferedColor,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            // 3. Active played wave segment with soft left fade-in (matching playingscreen.jpg)
            buildSegmentPath(0f, clamped)?.let { activePath ->
                val endX = (padX + usableW * clamped).coerceAtLeast(padX + 8f)
                drawPath(
                    path = activePath,
                    brush = Brush.horizontalGradient(
                        0.00f to activeColor.copy(alpha = 0.05f),
                        0.22f to activeColor.copy(alpha = 0.55f),
                        1.00f to activeColor,
                        startX = padX,
                        endX = endX
                    ),
                    style = Stroke(width = strokePx * 1.08f, cap = StrokeCap.Round)
                )
            }

            // 4. Tactile Blue Mist circular thumb dot on the wave
            val thumbX = padX + usableW * clamped
            val thumbY = waveY(clamped)
            val baseThumbRadius = 6.2.dp.toPx() * thumbScale

            if (isDragging) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.20f),
                    radius = baseThumbRadius * 2.1f,
                    center = Offset(thumbX, thumbY)
                )
            }
            drawCircle(
                color = thumbInnerColor,
                radius = baseThumbRadius + 2.dp.toPx(),
                center = Offset(thumbX, thumbY)
            )
            drawCircle(
                color = activeColor,
                radius = baseThumbRadius,
                center = Offset(thumbX, thumbY)
            )
        }
    }
}
