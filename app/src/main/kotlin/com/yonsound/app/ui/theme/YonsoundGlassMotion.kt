package com.yonsound.app.ui.theme

import com.yonsound.app.R
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared Solid Pastel Blue Mist styling & Material 3 Emphasized / spring-physics motion primitives
 * for YonSound. Every transition respects system animator settings cleanly.
 */
internal data class YonsoundMetrics(
    val uiScale: Float = 1f,
    val isNarrowWidth: Boolean = false,
    val isCompactHeight: Boolean = false,
    val fontScale: Float = 1f
) {
    fun dp(base: Dp): Dp = base * uiScale
    fun icon(base: Dp = 20.dp): Dp = (base * uiScale).coerceAtLeast(16.dp)
    val clampedChromeFontScale: Float get() = fontScale.coerceAtMost(1.15f)
}

internal val LocalYonsoundMetrics = staticCompositionLocalOf { YonsoundMetrics() }

@Composable
internal fun rememberYonsoundMetrics(layout: YonsoundLayoutSpec): YonsoundMetrics {
    val fontScale = LocalDensity.current.fontScale
    return remember(layout.widthDp, layout.heightDp, fontScale) {
        YonsoundMetrics(
            uiScale = layout.uiScale,
            isNarrowWidth = layout.isNarrowWidth,
            isCompactHeight = layout.isCompactHeight,
            fontScale = fontScale
        )
    }
}

@Composable
internal fun ProvideClampedFontScale(
    maxScale: Float = 1.15f,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    if (density.fontScale <= maxScale) {
        content()
    } else {
        val clampedDensity = remember(density.density, maxScale) {
            Density(density = density.density, fontScale = maxScale)
        }
        CompositionLocalProvider(LocalDensity provides clampedDensity) {
            content()
        }
    }
}

internal object YonsoundMotion {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    fun tabTransition(@Suppress("UNUSED_PARAMETER") forward: Boolean): ContentTransform {
        if (!areSystemAnimatorsEnabled()) {
            return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = SizeTransform(clip = false))
        }
        // Silky Material 3 Fade-Through + micro-scale (calm, effortless tab switching with zero harsh lateral jump)
        return ContentTransform(
            targetContentEnter = fadeIn(tween(240, delayMillis = 40, easing = EmphasizedDecelerate)) +
                scaleIn(initialScale = 0.985f, animationSpec = tween(260, delayMillis = 30, easing = EmphasizedDecelerate)),
            initialContentExit = fadeOut(tween(130, easing = StandardEasing)) +
                scaleOut(targetScale = 0.992f, animationSpec = tween(130, easing = StandardEasing)),
            sizeTransform = SizeTransform(clip = false)
        )
    }

    fun subpageTransition(enteringDetail: Boolean): ContentTransform {
        if (!areSystemAnimatorsEnabled()) {
            return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = SizeTransform(clip = false))
        }
        return if (enteringDetail) {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(320, easing = EmphasizedDecelerate), initialOffsetX = { (it * 0.16f).toInt() }) +
                    fadeIn(tween(240, easing = EmphasizedDecelerate)),
                initialContentExit = slideOutHorizontally(tween(220, easing = EmphasizedAccelerate), targetOffsetX = { -(it * 0.06f).toInt() }) +
                    scaleOut(targetScale = 0.96f, animationSpec = tween(220, easing = EmphasizedAccelerate)) +
                    fadeOut(tween(170, easing = EmphasizedAccelerate)),
                sizeTransform = SizeTransform(clip = false)
            )
        } else {
            ContentTransform(
                targetContentEnter = slideInHorizontally(tween(300, easing = EmphasizedDecelerate), initialOffsetX = { -(it * 0.06f).toInt() }) +
                    scaleIn(initialScale = 0.96f, animationSpec = tween(300, easing = EmphasizedDecelerate)) +
                    fadeIn(tween(230, easing = EmphasizedDecelerate)),
                initialContentExit = slideOutHorizontally(tween(210, easing = EmphasizedAccelerate), targetOffsetX = { (it * 0.16f).toInt() }) +
                    fadeOut(tween(160, easing = EmphasizedAccelerate)),
                sizeTransform = SizeTransform(clip = false)
            )
        }
    }

    fun contentStateTransition(): ContentTransform {
        if (!areSystemAnimatorsEnabled()) {
            return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = SizeTransform(clip = false))
        }
        return ContentTransform(
            targetContentEnter = fadeIn(tween(240, easing = EmphasizedDecelerate)) +
                slideInVertically(tween(260, easing = EmphasizedDecelerate)) { (it * 0.04f).toInt().coerceIn(-36, 36) },
            initialContentExit = fadeOut(tween(150, easing = EmphasizedAccelerate)),
            sizeTransform = SizeTransform(clip = false)
        )
    }

    fun directionalSlideTransition(forward: Boolean): ContentTransform {
        if (!areSystemAnimatorsEnabled()) {
            return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = SizeTransform(clip = false))
        }
        val enterX: (Int) -> Int = { if (forward) (it * 0.18f).toInt() else -(it * 0.18f).toInt() }
        val exitX: (Int) -> Int = { if (forward) -(it * 0.14f).toInt() else (it * 0.14f).toInt() }
        return ContentTransform(
            targetContentEnter = slideInHorizontally(tween(260, easing = EmphasizedDecelerate), initialOffsetX = enterX) +
                fadeIn(tween(210, easing = EmphasizedDecelerate)),
            initialContentExit = slideOutHorizontally(tween(170, easing = EmphasizedAccelerate), targetOffsetX = exitX) +
                fadeOut(tween(130, easing = EmphasizedAccelerate)),
            sizeTransform = SizeTransform(clip = false)
        )
    }

    val playerOverlayEnter: EnterTransition
        get() = if (!areSystemAnimatorsEnabled()) {
            EnterTransition.None
        } else {
            slideInVertically(
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                initialOffsetY = { (it * 0.24f).toInt() }
            ) + scaleIn(
                initialScale = 0.965f,
                animationSpec = tween(300, easing = EmphasizedDecelerate)
            ) + fadeIn(tween(220, easing = EmphasizedDecelerate))
        }

    val playerOverlayExit: ExitTransition
        get() = if (!areSystemAnimatorsEnabled()) {
            ExitTransition.None
        } else {
            slideOutVertically(
                animationSpec = tween(220, easing = EmphasizedAccelerate),
                targetOffsetY = { (it * 0.24f).toInt() }
            ) + scaleOut(
                targetScale = 0.965f,
                animationSpec = tween(200, easing = EmphasizedAccelerate)
            ) + fadeOut(tween(170, easing = EmphasizedAccelerate))
        }

    val sheetOverlayEnter: EnterTransition
        get() = if (!areSystemAnimatorsEnabled()) {
            EnterTransition.None
        } else {
            slideInVertically(
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                initialOffsetY = { (it * 0.18f).toInt() }
            ) + fadeIn(tween(220, easing = EmphasizedDecelerate))
        }

    val sheetOverlayExit: ExitTransition
        get() = if (!areSystemAnimatorsEnabled()) {
            ExitTransition.None
        } else {
            slideOutVertically(
                animationSpec = tween(190, easing = EmphasizedAccelerate),
                targetOffsetY = { (it * 0.18f).toInt() }
            ) + fadeOut(tween(160, easing = EmphasizedAccelerate))
        }
}

internal fun Color.isDarkSurface(): Boolean = luminance() < 0.45f

/**
 * Hardware-tiled subtle mist grain shader brush cached across compositions (0 per-frame cost!).
 */
@Composable
internal fun rememberMistTextureBrush(): Brush {
    val tile = ImageBitmap.imageResource(id = R.drawable.mist_grain_tile)
    return remember(tile) {
        ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
    }
}

/**
 * Adds a delicate solid pastel atmospheric mist veil + ultra-fine tiled mist grain texture
 * to full-screen app canvases (Explore, Library, Settings, Player).
 */
internal fun Modifier.mistCanvasBackground(isDark: Boolean): Modifier = composed {
    val mistBrush = rememberMistTextureBrush()
    val bgTop = if (isDark) YonsoundBrandColors.DarkBgCenter else YonsoundBrandColors.LightBgCenter
    val bgBot = if (isDark) YonsoundBrandColors.DarkBg else YonsoundBrandColors.LightBgEdge
    val mistCloudTop = if (isDark) Color(0xFF253E56).copy(alpha = 0.34f) else Color(0xFFD6E7F5).copy(alpha = 0.52f)
    val mistCloudBot = if (isDark) Color(0xFF1A2E42).copy(alpha = 0.24f) else Color(0xFFCEE1F0).copy(alpha = 0.38f)
    val grainAlpha = if (isDark) 0.055f else 0.042f

    this.drawBehind {
        // Solid pastel Blue Mist base gradient
        drawRect(brush = Brush.verticalGradient(listOf(bgTop, bgBot)))

        // Soft organic atmospheric mist clouds (non-glossy, calm editorial depth)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mistCloudTop, Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.12f),
                radius = size.maxDimension * 0.62f
            ),
            radius = size.maxDimension * 0.62f,
            center = Offset(size.width * 0.18f, size.height * 0.12f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mistCloudBot, Color.Transparent),
                center = Offset(size.width * 0.86f, size.height * 0.78f),
                radius = size.maxDimension * 0.56f
            ),
            radius = size.maxDimension * 0.56f,
            center = Offset(size.width * 0.86f, size.height * 0.78f)
        )

        // Subtle tiled mist grain texture
        drawRect(brush = mistBrush, alpha = grainAlpha)
    }
}

/**
 * Computes Solid Pastel Blue Mist surface tokens (fill, clean hairline tonal border, containerColor).
 * Replaces glossy translucent glassmorphism with crisp, matte, readable pastel surfaces.
 */
@Composable
internal fun rememberGlassPalette(
    emphasized: Boolean = false,
    tintedAccent: Color? = null
): LiquidGlassTokens {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.isDarkSurface()

    val baseFill = remember(isDark, emphasized, tintedAccent, scheme.surface, scheme.surfaceContainerHigh) {
        val base = if (isDark) {
            if (emphasized) YonsoundBrandColors.PastelDarkElevated else YonsoundBrandColors.PastelDarkCard
        } else {
            if (emphasized) YonsoundBrandColors.PastelLightElevated else YonsoundBrandColors.PastelLightCard
        }
        if (tintedAccent != null) {
            lerp(base, tintedAccent, if (isDark) 0.15f else 0.12f)
        } else {
            base
        }
    }

    val fillBrush = remember(baseFill, isDark) {
        val bottomTint = if (isDark) {
            lerp(baseFill, Color(0xFF0E1722), 0.14f)
        } else {
            lerp(baseFill, YonsoundBrandColors.LightBgEdge, 0.24f)
        }
        Brush.verticalGradient(listOf(baseFill, bottomTint))
    }

    val borderColor = remember(isDark, emphasized, tintedAccent) {
        when {
            tintedAccent != null -> tintedAccent.copy(alpha = if (isDark) 0.42f else 0.34f)
            isDark -> if (emphasized) Color(0xFF334C66) else YonsoundBrandColors.PastelDarkBorder
            else -> if (emphasized) Color(0xFFC6D8E6) else YonsoundBrandColors.PastelLightBorder
        }
    }

    val borderBrush = remember(borderColor) {
        Brush.verticalGradient(listOf(borderColor, borderColor))
    }

    return LiquidGlassTokens(
        fillBrush = fillBrush,
        borderBrush = borderBrush,
        containerColor = baseFill,
        borderColor = borderColor,
        isDark = isDark
    )
}

internal data class LiquidGlassTokens(
    val fillBrush: Brush,
    val borderBrush: Brush,
    val containerColor: Color,
    val borderColor: Color,
    val isDark: Boolean
) {
    val fillBase: Color get() = containerColor
}

/**
 * Applies a Solid Pastel Blue Mist matte surface with delicate mist micro-texture
 * and clean tonal hairline border (no harsh glass glares or translucent artifacts).
 */
internal fun Modifier.liquidGlass(
    shape: Shape,
    emphasized: Boolean = false,
    tintedAccent: Color? = null,
    borderWidth: Dp = 1.dp,
    @Suppress("UNUSED_PARAMETER") elevation: Dp = 0.dp
): Modifier = composed {
    val tokens = rememberGlassPalette(emphasized = emphasized, tintedAccent = tintedAccent)
    val mistBrush = rememberMistTextureBrush()
    val grainAlpha = if (tokens.isDark) 0.036f else 0.026f
    this
        .clip(shape)
        .background(brush = tokens.fillBrush, shape = shape)
        .drawBehind {
            drawRect(brush = mistBrush, alpha = grainAlpha)
        }
        .border(BorderStroke(borderWidth, tokens.borderBrush), shape)
}

/**
 * Elevated frosted glass surface for floating navigation & mini player docks.
 * Keeps foreground content razor-sharp (never blurs child text/icons) while adding a
 * translucent layered fill, soft elevation shadow, mist grain, and top specular hairline.
 */
internal fun Modifier.floatingGlassDock(
    shape: Shape,
    tintedAccent: Color? = null,
    borderWidth: Dp = 0.95.dp,
    elevation: Dp = 10.dp
): Modifier = composed {
    val tokens = rememberGlassPalette(emphasized = true, tintedAccent = tintedAccent)
    val mistBrush = rememberMistTextureBrush()
    val isDark = tokens.isDark
    val supportsRichFrost = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val topAlpha = if (supportsRichFrost) (if (isDark) 0.86f else 0.89f) else (if (isDark) 0.93f else 0.95f)
    val botAlpha = if (supportsRichFrost) (if (isDark) 0.91f else 0.93f) else (if (isDark) 0.96f else 0.97f)
    val fillTop = tokens.containerColor.copy(alpha = topAlpha)
    val fillBot = lerp(
        tokens.containerColor,
        if (isDark) Color(0xFF0C1520) else YonsoundBrandColors.LightBgEdge,
        0.18f
    ).copy(alpha = botAlpha)
    val sheenColor = Color.White.copy(alpha = if (isDark) 0.16f else 0.72f)
    val specularBorder = Brush.verticalGradient(
        0.0f to sheenColor,
        0.35f to tokens.borderColor.copy(alpha = if (isDark) 0.85f else 0.90f),
        1.0f to tokens.borderColor.copy(alpha = if (isDark) 0.55f else 0.65f)
    )
    val shadowTint = if (isDark) Color(0xFF060E18).copy(alpha = 0.42f) else Color(0xFF537596).copy(alpha = 0.18f)
    val grainAlpha = if (isDark) 0.042f else 0.028f
    val topHighlightBrush = Brush.verticalGradient(
        0.0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.34f),
        0.42f to Color.Transparent
    )
    this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = shadowTint,
            spotColor = shadowTint
        )
        .clip(shape)
        .background(brush = Brush.verticalGradient(listOf(fillTop, fillBot)), shape = shape)
        .drawBehind {
            drawRect(brush = topHighlightBrush)
            drawRect(brush = mistBrush, alpha = grainAlpha)
        }
        .border(BorderStroke(borderWidth, specularBorder), shape)
}

/**
 * Smooth Android 12+ backdrop blur behind modal/player overlays; lightweight no-op on API < 31.
 */
internal fun Modifier.yonsoundBackdropBlur(enabled: Boolean, radiusDp: Dp = 12.dp): Modifier = composed {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@composed this
    val density = LocalDensity.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val blurPx by animateFloatAsState(
        targetValue = if (enabled) with(density) { radiusDp.toPx() } else 0f,
        animationSpec = if (animEnabled) {
            tween(if (enabled) 240 else 180, easing = YonsoundMotion.EmphasizedDecelerate)
        } else {
            tween(0)
        },
        label = "pastel_backdrop_blur"
    )
    this.graphicsLayer {
        renderEffect = if (blurPx > 0.5f) {
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
        } else {
            null
        }
    }
}

/**
 * Tactile spring-scale press animation synced to a [MutableInteractionSource].
 */
internal fun Modifier.pressBounceScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && animEnabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press_bounce_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Full-vector clickable Solid Pastel container where fill, border, spring bounce, AND press ripple
 * share the exact same clipped [shape] (zero Material 3 Surface 48dp half-height ripple mismatch!).
 */
@Composable
internal fun PastelClickableSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = null,
    enabled: Boolean = true,
    pressedScale: Float = 0.95f,
    hapticOnTap: Boolean = false,
    role: Role = Role.Button,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .pressBounceScale(interactionSource = interactionSource, pressedScale = pressedScale)
            .clip(shape)
            .background(color = color, shape = shape)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                enabled = enabled,
                role = role,
                onClick = {
                    if (hapticOnTap) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                }
            ),
        contentAlignment = contentAlignment
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Clickable modifier with spring press-bounce physics and optional light haptic feedback.
 * Always place BEFORE `.liquidGlass(...)` so the entire pastel card scales cohesively!
 */
internal fun Modifier.pressBounceClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    hapticOnTap: Boolean = false,
    role: Role? = null,
    onClickLabel: String? = null,
    shape: Shape? = null,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit
): Modifier = composed {
    val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    this
        .pressBounceScale(interactionSource = resolvedInteraction, pressedScale = pressedScale)
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(
            interactionSource = resolvedInteraction,
            indication = if (shape != null) ripple(bounded = true) else null,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = {
                if (hapticOnTap) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        )
}

/**
 * Reusable Solid Pastel Blue Mist dialog wrapper with synchronized spring pop-in AND smooth exit animation.
 */
@Composable
internal fun YonsoundGlassDialog(
    onDismissRequest: () -> Unit,
    widthFraction: Float = 0.92f,
    content: @Composable BoxScope.() -> Unit
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { visible = true }

    fun triggerAnimatedDismiss() {
        if (dismissing) return
        if (!animEnabled) {
            onDismissRequest()
            return
        }
        dismissing = true
        visible = false
        scope.launch {
            delay(165L)
            onDismissRequest()
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (visible || !animEnabled) 1f else 0.91f,
        animationSpec = if (visible) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(155, easing = YonsoundMotion.EmphasizedAccelerate)
        },
        label = "dialog_pop"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible || !animEnabled) 1f else 0f,
        animationSpec = tween(if (visible) 200 else 150, easing = YonsoundMotion.StandardEasing),
        label = "dialog_alpha"
    )
    val offsetYDp by animateFloatAsState(
        targetValue = if (visible || !animEnabled) 0f else 18f,
        animationSpec = if (visible) {
            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(155, easing = YonsoundMotion.EmphasizedAccelerate)
        },
        label = "dialog_rise"
    )

    Dialog(
        onDismissRequest = ::triggerAnimatedDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogShape = RoundedCornerShape(28.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth(widthFraction)
                .widthIn(max = 520.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                    translationY = offsetYDp * density
                }
                .liquidGlass(
                    shape = dialogShape,
                    emphasized = true,
                    borderWidth = 1.dp
                )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    }
}

/**
 * Soft pastel mist shimmer effect for loading states in Explore / Search.
 */
internal fun Modifier.glassShimmer(): Modifier = composed {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val isDark = MaterialTheme.colorScheme.background.isDarkSurface()
    val base = if (isDark) Color(0xFF1F3246) else Color(0xFFDFECF5)
    val gleam = if (isDark) Color(0xFF2C455E) else Color(0xFFF3F8FC)

    if (!animEnabled) return@composed this.background(base)

    val infinite = rememberInfiniteTransition(label = "mist_shimmer")
    val shift by infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_shift"
    )
    this.drawWithContent {
        val width = size.width.coerceAtLeast(1f)
        val height = size.height.coerceAtLeast(1f)
        val startX = width * shift
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(base, gleam, base),
                start = Offset(startX - width * 0.45f, 0f),
                end = Offset(startX + width * 0.45f, height)
            )
        )
    }
}

/**
 * Clean Solid Pastel Mist skeleton cards while Explore / search content is fetching.
 */
@Composable
internal fun ExploreLoadingSkeleton(
    compactLayout: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .width(132.dp)
                .height(20.dp)
                .clip(CircleShape)
                .glassShimmer()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(2) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .liquidGlass(shape = RoundedCornerShape(20.dp))
                        .padding(bottom = 12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (compactLayout) 1.7f else 1.26f)
                                .glassShimmer()
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(14.dp)
                                    .clip(CircleShape)
                                    .glassShimmer()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.92f)
                                    .height(11.dp)
                                    .clip(CircleShape)
                                    .glassShimmer()
                            )
                        }
                    }
                }
            }
        }
        repeat(4) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .glassShimmer()
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(14.dp)
                            .clip(CircleShape)
                            .glassShimmer()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.42f)
                            .height(11.dp)
                            .clip(CircleShape)
                            .glassShimmer()
                    )
                }
            }
        }
    }
}
