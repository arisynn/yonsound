/**
 * Tactile turntable volume fader and Now Playing pill action button.
 *
 * Role: Provides [TurntableVolumeFader] (STREAM_MUSIC vertical fader synced with physical buttons)
 * and [ActionPillButton] used inside [VinylNowPlayingScreen].
 */
package com.yonsound.app.ui.player

import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.exp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val FaderXFrac = 0.922f
internal const val FaderYTopFrac = 0.615f
internal const val FaderYBotFrac = 0.865f

/**
 * Interactive turntable board Volume Fader (Easter Egg!).
 * Dragging up/down controls real Android STREAM_MUSIC volume with tactile haptic ticks,
 * illuminated Blue Mist level fill, and a floating glass percentage badge.
 * Also stays in live sync with physical hardware volume buttons!
 */
@Composable
internal fun TurntableVolumeFader(
    turntableW: androidx.compose.ui.unit.Dp,
    turntableH: androidx.compose.ui.unit.Dp,
    isDark: Boolean,
    activeLight: Float,
    ambientProgress: Float
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxVol = remember(audioManager) {
        (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
    }

    fun readCurrentFraction(): Float {
        val current = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
        return (current.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    var volumeFraction by remember { mutableFloatStateOf(readCurrentFraction()) }
    var lastAppliedStep by remember { mutableIntStateOf((volumeFraction * maxVol).roundToInt()) }
    var isDragging by remember { mutableStateOf(false) }
    var isReadoutLit by remember { mutableStateOf(false) }
    var readoutPulseTick by remember { mutableIntStateOf(0) }

    // Stay synced with physical volume rocker keys
    DisposableEffect(context, audioManager, maxVol) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (!isDragging && intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    val fresh = readCurrentFraction()
                    val freshStep = (fresh * maxVol).roundToInt()
                    if (freshStep != lastAppliedStep) {
                        volumeFraction = fresh
                        lastAppliedStep = freshStep
                        isReadoutLit = true
                        readoutPulseTick++
                    }
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Illuminate the embedded deck readout while adjusting, then smoothly dim back into the plinth
    LaunchedEffect(isDragging, readoutPulseTick) {
        if (isDragging) {
            isReadoutLit = true
        } else if (isReadoutLit) {
            delay(1_150L)
            isReadoutLit = false
        }
    }

    fun applyVolumeFraction(rawFrac: Float) {
        val clamped = rawFrac.coerceIn(0f, 1f)
        volumeFraction = clamped
        isReadoutLit = true
        readoutPulseTick++
        val step = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        if (step != lastAppliedStep) {
            lastAppliedStep = step
            runCatching {
                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
            }
            if (step == 0 || step == maxVol) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    val smoothVol by animateFloatAsState(
        targetValue = volumeFraction,
        animationSpec = if (isDragging) tween(0) else spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium),
        label = "turntable_fader_vol"
    )
    val knobGrabScale by animateFloatAsState(
        targetValue = if (isDragging) 1.14f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "turntable_fader_scale"
    )
    val litProgress by animateFloatAsState(
        targetValue = if (isReadoutLit) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isReadoutLit) 150 else 560,
            easing = YonsoundMotion.EmphasizedDecelerate
        ),
        label = "turntable_fader_readout_lit"
    )

    val slotTopDp = turntableH * FaderYTopFrac
    val slotHeightDp = turntableH * (FaderYBotFrac - FaderYTopFrac)
    val faderScale = (turntableW / 320.dp).coerceIn(0.72f, 1.0f)
    val hitWidth = (40.dp * faderScale).coerceAtLeast(30.dp)
    val hitPadV = (12.dp * faderScale).coerceAtLeast(8.dp)
    val faderAccent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDark

    // Embedded silk-screen / backlit deck percentage readout.
    // Scales proportionally and shifts cleanly into the clear upper-right deck bay on compact landscape
    // so it NEVER overlaps the tonearm, vinyl disc, or fader track.
    val isCompactDeck = turntableW < 252.dp || turntableH < 216.dp
    val readoutW = if (isCompactDeck) (turntableW * 0.135f).coerceIn(28.dp, 34.dp) else 36.dp
    val readoutH = if (isCompactDeck) (turntableH * 0.078f).coerceIn(15.dp, 17.dp) else 18.dp
    val readoutX = if (isCompactDeck) {
        (turntableW - readoutW - 5.dp).coerceAtLeast(turntableW * 0.855f)
    } else {
        (turntableW * FaderXFrac - readoutW / 2f)
            .coerceAtLeast(turntableW * 0.865f)
            .coerceAtMost(turntableW - readoutW - 4.dp)
    }
    val readoutY = if (isCompactDeck) {
        (turntableH * 0.045f).coerceIn(5.dp, 12.dp)
    } else {
        (turntableH * 0.546f - readoutH / 2f)
            .coerceAtLeast(4.dp)
            .coerceAtMost((slotTopDp - readoutH - 4.dp).coerceAtLeast(4.dp))
    }
    val dimTextColor = if (isDark) {
        Color(0xFF5D768C).copy(alpha = 0.42f)
    } else {
        Color(0xFF6B8498).copy(alpha = 0.46f)
    }
    val litTextColor = if (isDark) {
        Color(0xFFE0F3FF)
    } else {
        YonsoundBrandColors.SlateDeep
    }
    val readoutTextColor = lerp(dimTextColor, litTextColor, litProgress)

    Box(
        modifier = Modifier
            .absoluteOffset(x = readoutX, y = readoutY)
            .size(width = readoutW, height = readoutH)
            .graphicsLayer { alpha = 1f - ambientProgress },
        contentAlignment = Alignment.Center
    ) {
        // Subtle recessed deck window & backlit LED aura (zero floating card/shadow)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cr = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            // Barely-there etched groove on the board
            drawRoundRect(
                color = if (isDark) {
                    Color.Black.copy(alpha = 0.16f + 0.14f * litProgress)
                } else {
                    Color(0xFF47687C).copy(alpha = 0.05f + 0.06f * litProgress)
                },
                cornerRadius = cr
            )
            drawRoundRect(
                color = if (isDark) {
                    lerp(Color.White.copy(alpha = 0.05f), faderAccent.copy(alpha = 0.34f), litProgress)
                } else {
                    lerp(Color(0xFF47687C).copy(alpha = 0.10f), faderAccent.copy(alpha = 0.38f), litProgress)
                },
                cornerRadius = cr,
                style = Stroke(width = 0.75.dp.toPx())
            )
            // Soft backlit glow bleeding softly into the etched readout when active
            if (litProgress > 0.02f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            faderAccent.copy(alpha = (if (isDark) 0.34f else 0.22f) * litProgress),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.maxDimension * 0.78f
                    ),
                    radius = size.maxDimension * 0.78f,
                    center = center
                )
            }
        }
        ProvideClampedFontScale(1.0f) {
            Text(
                text = "${(smoothVol * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (isCompactDeck) 8.sp else 9.sp,
                    lineHeight = 10.sp,
                    letterSpacing = (-0.2).sp,
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = if (litProgress > 0.4f) FontWeight.Bold else FontWeight.SemiBold,
                color = readoutTextColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }

    Box(
        modifier = Modifier
            .absoluteOffset(
                x = turntableW * FaderXFrac - hitWidth / 2f,
                y = slotTopDp - hitPadV
            )
            .size(width = hitWidth, height = slotHeightDp + hitPadV * 2f)
            .graphicsLayer { alpha = 1f - ambientProgress }
            .semantics { contentDescription = "Volume ${(smoothVol * 100).roundToInt()} persen" }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val padPx = hitPadV.toPx()
                    val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                    val frac = 1f - ((offset.y - padPx) / usableH)
                    applyVolumeFraction(frac)
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val padPx = hitPadV.toPx()
                        val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                        applyVolumeFraction(1f - ((offset.y - padPx) / usableH))
                    },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val padPx = hitPadV.toPx()
                        val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                        applyVolumeFraction(1f - ((change.position.y - padPx) / usableH))
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padPx = hitPadV.toPx()
            val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
            val cx = size.width / 2f
            val knobY = padPx + usableH * (1f - smoothVol)
            val slotBotY = padPx + usableH

            // Glowing volume fill bar inside the recessed slot (bottom -> knob)
            if (smoothVol > 0.01f) {
                val fillW = 3.2.dp.toPx()
                drawRoundRect(
                    color = faderAccent.copy(alpha = if (isDragging) 0.92f else (0.52f + 0.32f * activeLight)),
                    topLeft = Offset(cx - fillW / 2f, knobY),
                    size = Size(fillW, (slotBotY - knobY).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(fillW / 2f, fillW / 2f)
                )
            }

            // Tactile machined brushed-metal fader knob
            val knobW = 16.dp.toPx() * faderScale * knobGrabScale
            val knobH = 10.dp.toPx() * faderScale * knobGrabScale
            // Soft shadow under knob
            drawRoundRect(
                color = Color.Black.copy(alpha = if (isDark) 0.48f else 0.24f),
                topLeft = Offset(cx - knobW / 2f + 1.dp.toPx(), knobY - knobH / 2f + 1.8.dp.toPx()),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            // Metallic knob cap gradient
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF607B93), Color(0xFF2E4357))
                    } else {
                        listOf(Color(0xFFFFFFFF), Color(0xFFD5E3EE))
                    },
                    startY = knobY - knobH / 2f,
                    endY = knobY + knobH / 2f
                ),
                topLeft = Offset(cx - knobW / 2f, knobY - knobH / 2f),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            // Crisp specular rim around knob
            drawRoundRect(
                color = if (isDragging) faderAccent else Color.White.copy(alpha = if (isDark) 0.36f else 0.85f),
                topLeft = Offset(cx - knobW / 2f, knobY - knobH / 2f),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = if (isDragging) 1.3.dp.toPx() else 0.85.dp.toPx())
            )
            // Center indicator grip line on knob
            drawLine(
                color = if (isDragging) faderAccent else (if (isDark) Color(0xFFD5EAF8) else Color(0xFF435D70)),
                start = Offset(cx - knobW * 0.30f, knobY),
                end = Offset(cx + knobW * 0.30f, knobY),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
internal fun ActionPillButton(
    label: String,
    accessibleLabel: String,
    showLabel: Boolean,
    tightHorizontalPadding: Boolean,
    selected: Boolean,
    @Suppress("UNUSED_PARAMETER") pillBg: Color,
    activeBg: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: @Composable (InteractionSource) -> Unit,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val palette = rememberGlassPalette()
    val bgColor by animateColorAsState(
        targetValue = if (selected) activeBg else palette.fillBase,
        animationSpec = tween(220),
        label = "action_pill_bg_$label"
    )
    val fgColor by animateColorAsState(
        targetValue = contentColor,
        animationSpec = tween(220),
        label = "action_pill_fg_$label"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) contentColor.copy(alpha = 0.36f) else palette.borderColor,
        animationSpec = tween(220),
        label = "action_pill_border_$label"
    )
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.9.dp,
            color = borderColor
        ),
        pressedScale = 0.93f,
        modifier = modifier
            .heightIn(min = 38.dp)
            .semantics {
                if (!showLabel) contentDescription = accessibleLabel
            }
    ) {
        if (showLabel) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (tightHorizontalPadding) 6.dp else 10.dp,
                    vertical = 9.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(
                    if (tightHorizontalPadding) 4.dp else 5.dp,
                    Alignment.CenterHorizontally
                )
            ) {
                icon(interactionSource)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Box(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                icon(interactionSource)
            }
        }
    }
}

