package com.yonsound.app.ui.player

import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yonsound.engine.api.SmartMix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun areSystemAnimatorsEnabled(): Boolean =
    runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)

/**
 * Adaptive layout metrics computed from current viewport constraints (`BoxWithConstraints`).
 * Handles phone portrait (compact), phone landscape (short height + wide), and tablets cleanly.
 */
@Immutable
internal data class YonsoundLayoutSpec(
    val widthDp: Dp,
    val heightDp: Dp
) {
    val uiScale: Float get() = (widthDp.value / 384f).coerceIn(0.82f, 1.08f)
    val isNarrowWidth: Boolean get() = widthDp < 360.dp
    val isCompactHeight: Boolean get() = heightDp < 540.dp
    val isExpandedWidth: Boolean get() = widthDp >= 600.dp
    val useNavigationRail: Boolean get() = widthDp >= 600.dp
    val isTwoColumnDetail: Boolean get() = widthDp >= 680.dp
    val gridColumns: Int
        get() = when {
            widthDp >= 900.dp -> 4
            widthDp >= 600.dp -> 3
            else -> 2
        }
    val contentMaxWidth: Dp
        get() = when {
            widthDp >= 900.dp -> 1080.dp
            useNavigationRail -> 880.dp
            else -> 656.dp
        }
}

/**
 * Shared collapsible top-spacing container giving every major YonSound screen (~12% portrait
 * top breathing room including safe status bar, automatically compacting on short/landscape screens)
 * a unified calm editorial rhythm.
 */
@Composable
internal fun CollapsibleMenuContainer(
    collapsed: Float,
    onCollapsedChange: (Float) -> Unit,
    gapFraction: Float = 0.088f,
    minGap: Dp = 44.dp,
    maxGap: Dp = 84.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val latestCollapsed by rememberUpdatedState(collapsed)
    val latestOnChange by rememberUpdatedState(onCollapsedChange)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isShortViewport = maxHeight < 540.dp
        val effectiveMin = if (isShortViewport) 6.dp else minGap
        val effectiveMax = if (isShortViewport) 16.dp else maxGap
        val effectiveFrac = if (isShortViewport) 0.025f else gapFraction
        val gap = (maxHeight * effectiveFrac).coerceIn(effectiveMin, effectiveMax).coerceAtMost(maxHeight * 0.14f)
        val gapPx = with(density) { gap.toPx() }.coerceAtLeast(1f)
        val latestGapPx by rememberUpdatedState(gapPx)

        fun shiftHeader(delta: Float): Float {
            val previous = latestCollapsed
            val next = (previous - delta / latestGapPx).coerceIn(0f, 1f)
            if (next != previous) latestOnChange(next)
            return (previous - next) * latestGapPx
        }

        val headerScroll = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                    if (available.y < 0f) Offset(0f, shiftHeader(available.y)) else Offset.Zero

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                    if (available.y > 0f) Offset(0f, shiftHeader(available.y)) else Offset.Zero
            }
        }
        val drag = rememberDraggableState { shiftHeader(it) }
        val animatedCollapsed by animateFloatAsState(
            targetValue = collapsed.coerceIn(0f, 1f),
            animationSpec = if (animEnabled) {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
            } else {
                tween(0)
            },
            label = "collapsible_header_gap"
        )

        Column(Modifier.fillMaxSize().nestedScroll(headerScroll)) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(gap * (1f - animatedCollapsed))
                    .draggable(drag, Orientation.Vertical)
            )
            content()
        }
    }
}

/**
 * Multi-stop animated ambient gradient background extracted from album artwork Palette.
 * Preserves orb drift phase smoothly across Play/Pause (never snaps back to 0).
 */
@Composable
internal fun AmbientPlayerBackground(
    baseBg: Color,
    primaryTint: Color,
    secondaryTint: Color,
    isPlaying: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    var drift by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, animEnabled) {
        if (!isPlaying || !animEnabled) return@LaunchedEffect
        var lastFrameNs = 0L
        val radPerSec = (2.0 * PI / 12.0).toFloat()
        while (true) {
            withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val dt = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    drift = (drift + dt * radPerSec) % (2.0 * PI).toFloat()
                }
                lastFrameNs = frameNs
            }
        }
    }

    val topAlpha = if (isDark) 0.44f else 0.24f
    val accentAlpha = if (isDark) 0.28f else 0.16f

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = baseBg)

        val orb1Center = Offset(
            x = size.width * (0.28f + 0.14f * cos(drift)),
            y = size.height * (0.18f + 0.06f * sin(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryTint.copy(alpha = topAlpha), Color.Transparent),
                center = orb1Center,
                radius = size.maxDimension * 0.68f
            ),
            radius = size.maxDimension * 0.68f,
            center = orb1Center
        )

        val orb2Center = Offset(
            x = size.width * (0.76f - 0.12f * sin(drift)),
            y = size.height * (0.44f + 0.08f * cos(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryTint.copy(alpha = accentAlpha), Color.Transparent),
                center = orb2Center,
                radius = size.maxDimension * 0.56f
            ),
            radius = size.maxDimension * 0.56f,
            center = orb2Center
        )
    }
}

/**
 * Clean, refined playback seekbar with silky smooth tapered sine wave while playing,
 * seamless in-place flattening when paused/scrubbing, tactile capsule thumb expansion,
 * and floating time preview tooltip when dragging.
 */
@Composable
internal fun WavyPlaybackSlider(
    value: Float,
    bufferedValue: Float,
    isPlaying: Boolean,
    activeColor: Color,
    trackColor: Color,
    bufferedColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    durationMs: Long = 0L
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val clampedValue = value.coerceIn(0f, 1f)
    val clampedBuffered = bufferedValue.coerceIn(clampedValue, 1f)
    var isScrubbing by remember { mutableStateOf(false) }

    val smoothValue by animateFloatAsState(
        targetValue = clampedValue,
        animationSpec = if (isScrubbing || !animEnabled) tween(0) else tween(180, easing = FastOutSlowInEasing),
        label = "slider_smooth_val"
    )
    val displayValue = if (isScrubbing) clampedValue else smoothValue

    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying && !isScrubbing && animEnabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessLow),
        label = "wave_amp"
    )
    val thumbExpand by animateFloatAsState(
        targetValue = if (isScrubbing && animEnabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "wave_thumb_expand"
    )

    // Continuous phase that slows smoothly to rest as amplitude decays (zero phase jump on pause!)
    var phase by remember { mutableFloatStateOf(0f) }
    val shouldAdvancePhase = animEnabled && (isPlaying || amplitude > 0.015f)
    LaunchedEffect(shouldAdvancePhase) {
        if (!shouldAdvancePhase) return@LaunchedEffect
        var lastFrameNs = 0L
        val baseRadPerSec = (2.0 * PI / 1.75).toFloat()
        while (true) {
            withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val dt = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    val speedFactor = if (isPlaying) 1f else amplitude.coerceIn(0f, 1f)
                    phase = (phase + dt * baseRadPerSec * speedFactor) % (2.0 * PI).toFloat()
                }
                lastFrameNs = frameNs
            }
        }
    }

    var dragWidthPx by remember { mutableFloatStateOf(1f) }
    val wavePath = remember { Path() }

    Box(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange(fraction)
                        onValueChangeFinished()
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isScrubbing = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            dragWidthPx = size.width.toFloat().coerceAtLeast(1f)
                            onValueChange((offset.x / dragWidthPx).coerceIn(0f, 1f))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragWidthPx = size.width.toFloat().coerceAtLeast(1f)
                            onValueChange((change.position.x / dragWidthPx).coerceIn(0f, 1f))
                        },
                        onDragEnd = {
                            isScrubbing = false
                            onValueChangeFinished()
                        },
                        onDragCancel = {
                            isScrubbing = false
                            onValueChangeFinished()
                        }
                    )
                }
        ) {
            dragWidthPx = size.width.coerceAtLeast(1f)
            val centerY = size.height / 2f
            val thumbMargin = 8.dp.toPx()
            val usableWidth = (size.width - thumbMargin * 2f).coerceAtLeast(1f)
            val startX = thumbMargin
            val activeEndX = startX + usableWidth * displayValue
            val bufferedEndX = startX + usableWidth * clampedBuffered
            val endX = startX + usableWidth

            val inactiveStroke = (3.0f + 0.6f * thumbExpand).dp.toPx()
            val activeStroke = (3.4f + 0.9f * thumbExpand).dp.toPx()

            // Base inactive track
            drawLine(
                color = trackColor,
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = inactiveStroke,
                cap = StrokeCap.Round
            )

            // Buffered segment
            if (bufferedEndX > activeEndX) {
                drawLine(
                    color = bufferedColor,
                    start = Offset(activeEndX, centerY),
                    end = Offset(bufferedEndX, centerY),
                    strokeWidth = inactiveStroke,
                    cap = StrokeCap.Round
                )
            }

            // Active played wave (smooth double-ended S-curve taper + soft ambient glow when playing)
            val waveLen = 26.dp.toPx()
            val maxAmp = 2.8.dp.toPx() * amplitude
            if (activeEndX > startX) {
                if (maxAmp < 0.2f) {
                    if (thumbExpand > 0.05f) {
                        drawLine(
                            color = activeColor.copy(alpha = 0.22f * thumbExpand),
                            start = Offset(startX, centerY),
                            end = Offset(activeEndX, centerY),
                            strokeWidth = activeStroke + 4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    drawLine(
                        color = activeColor,
                        start = Offset(startX, centerY),
                        end = Offset(activeEndX, centerY),
                        strokeWidth = activeStroke,
                        cap = StrokeCap.Round
                    )
                } else {
                    wavePath.reset()
                    val step = 2.5.dp.toPx()
                    val startTaperSpan = 10.dp.toPx()
                    val endTaperSpan = 16.dp.toPx()
                    var x = startX
                    var first = true
                    while (x <= activeEndX) {
                        val t = ((x - startX) / waveLen) * (2.0 * PI).toFloat()
                        val s0 = ((x - startX) / startTaperSpan).coerceIn(0f, 1f)
                        val s1 = ((activeEndX - x) / endTaperSpan).coerceIn(0f, 1f)
                        val env0 = s0 * s0 * (3f - 2f * s0)
                        val env1 = s1 * s1 * (3f - 2f * s1)
                        val y = centerY + sin(t - phase) * maxAmp * env0 * env1
                        if (first) {
                            wavePath.moveTo(x, y)
                            first = false
                        } else {
                            wavePath.lineTo(x, y)
                        }
                        x += step
                    }
                    wavePath.lineTo(activeEndX, centerY)
                    // Subtle soft luminous glow under active wave
                    drawPath(
                        path = wavePath,
                        color = activeColor.copy(alpha = 0.16f * amplitude),
                        style = Stroke(width = activeStroke + 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = wavePath,
                        color = activeColor,
                        style = Stroke(width = activeStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            // Sleek minimalist pill thumb with crisp specular center & soft scrub halo
            val pillW = (4.5f + 2.0f * thumbExpand).dp.toPx()
            val pillH = (15.5f + 6.5f * thumbExpand).dp.toPx()
            val haloR = (10.dp.toPx() + 6.dp.toPx() * thumbExpand)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeColor.copy(alpha = 0.14f + 0.18f * thumbExpand),
                        Color.Transparent
                    ),
                    center = Offset(activeEndX, centerY),
                    radius = haloR
                ),
                radius = haloR,
                center = Offset(activeEndX, centerY)
            )
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(activeEndX - pillW / 2f, centerY - pillH / 2f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillW / 2f, pillW / 2f)
            )
            // Subtle inner gloss highlight on thumb
            drawRoundRect(
                color = Color.White.copy(alpha = 0.30f + 0.18f * thumbExpand),
                topLeft = Offset(activeEndX - pillW * 0.18f, centerY - pillH * 0.30f),
                size = Size(pillW * 0.36f, pillH * 0.60f),
                cornerRadius = CornerRadius(pillW * 0.18f, pillW * 0.18f)
            )
        }

        // Crisp floating time tooltip above thumb while scrubbing
        if (durationMs > 0L) {
            val bubbleW = with(density) { 54.dp.toPx() }
            val thumbMarginPx = with(density) { 8.dp.toPx() }
            val usablePx = (dragWidthPx - thumbMarginPx * 2f).coerceAtLeast(1f)
            val rawX = thumbMarginPx + usablePx * displayValue - bubbleW / 2f
            val clampedX = rawX.coerceIn(0f, (dragWidthPx - bubbleW).coerceAtLeast(0f))
            val liftY = with(density) { (-32).dp.roundToPx() }

            Box(
                modifier = Modifier.offset { IntOffset(clampedX.toInt(), liftY) }
            ) {
                AnimatedVisibility(
                    visible = isScrubbing,
                    enter = scaleIn(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium), initialScale = 0.76f) + fadeIn(tween(130)),
                    exit = scaleOut(tween(120), targetScale = 0.80f) + fadeOut(tween(120))
                ) {
                    Surface(
                        shape = CircleShape,
                        color = activeColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = formatDuration((displayValue * durationMs).toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3-bar animated equalizer visualizer that settles smoothly to resting heights when paused.
 */
@Composable
internal fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val activeMix by animateFloatAsState(
        targetValue = if (isPlaying && animEnabled) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "eq_active_mix"
    )

    val osc1: Float
    val osc2: Float
    val osc3: Float
    if (activeMix > 0.01f && animEnabled) {
        val infinite = rememberInfiniteTransition(label = "eq_bars")
        osc1 = infinite.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "b1"
        ).value
        osc2 = infinite.animateFloat(
            initialValue = 0.85f,
            targetValue = 0.22f,
            animationSpec = infiniteRepeatable(tween(540, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "b2"
        ).value
        osc3 = infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "b3"
        ).value
    } else {
        osc1 = 0.32f
        osc2 = 0.56f
        osc3 = 0.28f
    }

    val h1 = 0.32f + (osc1 - 0.32f) * activeMix
    val h2 = 0.56f + (osc2 - 0.56f) * activeMix
    val h3 = 0.28f + (osc3 - 0.28f) * activeMix

    Canvas(modifier = modifier.size(width = 16.dp, height = 14.dp)) {
        val barW = size.width / 5f
        val gap = barW
        listOf(h1, h2, h3).forEachIndexed { i, frac ->
            val bh = size.height * frac.coerceIn(0.2f, 1f)
            val x = i * (barW + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/**
 * Rich Smart Mix card for the Explore screen ("Mix Untukmu").
 * Modifier order fixed: pressBounceClickable BEFORE liquidGlass so the whole glass card bounces!
 */
@Composable
internal fun SmartMixCard(
    mix: SmartMix,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onQuickPlay: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .pressBounceClickable(pressedScale = 0.968f, hapticOnTap = true, onClick = onClick)
            .liquidGlass(shape = cardShape, emphasized = false, borderWidth = 1.dp, elevation = 3.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (compact) 1.55f else 1.22f)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
            ) {
                val covers = mix.coverUrls
                if (covers.size >= 4) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            TrackArtwork(url = covers[0], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp)
                            TrackArtwork(url = covers[1], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp)
                        }
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            TrackArtwork(url = covers[2], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp)
                            TrackArtwork(url = covers[3], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp)
                        }
                    }
                } else {
                    TrackArtwork(
                        url = covers.firstOrNull() ?: mix.tracks.firstOrNull()?.thumbnailUrl,
                        contentDescription = mix.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 0.dp
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.34f))
                            )
                        )
                )

                val playGlow = MaterialTheme.colorScheme.primary
                val quickPlayInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = onQuickPlay ?: onClick,
                    interactionSource = quickPlayInteraction,
                    shape = CircleShape,
                    color = playGlow,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(9.dp)
                        .size(34.dp)
                        .pressBounceScale(quickPlayInteraction, pressedScale = 0.88f)
                        .border(1.2.dp, Color.White.copy(alpha = 0.58f), CircleShape)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Play,
                            contentDescription = mix.title,
                            interactionSource = quickPlayInteraction,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            ProvideClampedFontScale(1.15f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                ) {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = mix.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
