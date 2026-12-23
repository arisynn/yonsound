@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.components

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.yonsound.app.R
import com.yonsound.app.ui.home.YonsoundTab
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.floatingGlassDock
import com.yonsound.app.ui.theme.isDarkSurface
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp

private data class MiniPlayerPalette(
    val start: Color,
    val mid: Color,
    val end: Color,
    val progressTint: Color
)

private val DefaultDarkMiniPalette = MiniPlayerPalette(
    start = Color(0xFF476C88),
    mid = Color(0xFF264057),
    end = Color(0xFF132232),
    progressTint = Color(0xFF93BCD6)
)

private val DefaultLightMiniPalette = MiniPlayerPalette(
    start = Color(0xFFF6FAFD),
    mid = Color(0xFFECF4FA),
    end = Color(0xFFE3EEF7),
    progressTint = Color(0xFF5D8AA8)
)

@Composable
private fun rememberAdaptiveMiniPalette(artworkUrl: String?, isDark: Boolean): MiniPlayerPalette {
    val context = LocalContext.current
    val fallback = if (isDark) DefaultDarkMiniPalette else DefaultLightMiniPalette
    var target by remember(isDark) { mutableStateOf(fallback) }

    LaunchedEffect(artworkUrl, isDark) {
        if (artworkUrl.isNullOrBlank()) {
            target = fallback
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .size(64)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val palette = Palette.from(bitmap).maximumColorCount(12).generate()
                val primarySwatch = palette.vibrantSwatch
                    ?: palette.mutedSwatch
                    ?: palette.dominantSwatch
                    ?: return@runCatching null
                val darkSwatch = palette.darkMutedSwatch
                    ?: palette.darkVibrantSwatch
                    ?: primarySwatch
                val lightSwatch = palette.lightVibrantSwatch
                    ?: palette.lightMutedSwatch
                    ?: primarySwatch
                val base = Color(primarySwatch.rgb)
                val dark = Color(darkSwatch.rgb)
                val light = Color(lightSwatch.rgb)

                if (isDark) {
                    MiniPlayerPalette(
                        start = lerpColor(base, Color(0xFF1F3448), 0.14f),
                        mid = lerpColor(dark, Color(0xFF122030), 0.28f),
                        end = lerpColor(dark, Color(0xFF0A121C), 0.58f),
                        progressTint = lerpColor(base, Color.White, 0.25f)
                    )
                } else {
                    // Calm Porcelain frosted pastel artwork wash so Light Mode stays bright & harmonious
                    MiniPlayerPalette(
                        start = lerpColor(light, Color(0xFFFAFDFF), 0.72f),
                        mid = lerpColor(base, Color(0xFFF1F7FB), 0.78f),
                        end = lerpColor(base, Color(0xFFE8F1F8), 0.74f),
                        progressTint = lerpColor(base, Color(0xFF3E6884), 0.28f)
                    )
                }
            }.getOrNull()
        }
        target = extracted ?: fallback
    }

    val animStart by animateColorAsState(target.start, tween(360), label = "mini_grad_start")
    val animMid by animateColorAsState(target.mid, tween(360), label = "mini_grad_mid")
    val animEnd by animateColorAsState(target.end, tween(360), label = "mini_grad_end")
    val animTint by animateColorAsState(target.progressTint, tween(360), label = "mini_prog_tint")
    return MiniPlayerPalette(animStart, animMid, animEnd, animTint)
}

/**
 * Single-timeline choreographed morphing Bottom Dock modeled after `YonSound_Bottom_Dock.html`:
 * - **Expanded mode**: Adaptive artwork Mini-Player (with continuous cover + spinning vinyl disc,
 *   2-tone background progress fill, Like ❤️, Play/Pause, Next, swipe Next/Prev) stacked above a
 *   Liquid Glass 2-tab pill (`Beranda` | `Pustaka`) + circular `Cari` orb on the right.
 * - **Collapsed mode**: Single 46dp row — slim Mini-Player (same continuous spinning vinyl disc,
 *   no reset!) on the left + active-tab circular orb on the right.
 *   Tap orb = expand dock; hold or drag left = fluidly expands 3-tab picker (`Beranda` | `Pustaka` | `Cari`)
 *   while pushing/compressing the Mini-Player smoothly to the left in exact spring lockstep!
 */
@Composable
internal fun MorphingYonsoundBottomDock(
    playback: PlaybackState,
    isResolving: Boolean,
    hasTrack: Boolean,
    isLiked: Boolean,
    sideNavigation: Boolean,
    currentTab: YonsoundTab,
    isCollapsed: Boolean,
    lockCompactMode: Boolean = false,
    onSelectTab: (YonsoundTab) -> Unit,
    onExpandDock: () -> Unit,
    onOpenPlayer: () -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val density = LocalDensity.current

    val effectiveCollapsed = !sideNavigation && hasTrack && (isCollapsed || lockCompactMode)
    var isPickerOpen by remember { mutableStateOf(false) }
    var hoveredTabIndex by remember { mutableIntStateOf(currentTab.ordinal) }

    LaunchedEffect(effectiveCollapsed) {
        if (!effectiveCollapsed && isPickerOpen) {
            isPickerOpen = false
        }
    }
    LaunchedEffect(currentTab) {
        if (!isPickerOpen) {
            hoveredTabIndex = currentTab.ordinal
        }
    }

    // Single master timeline for Expanded (0f) <-> Collapsed (1f) choreography
    val collapseProgress by animateFloatAsState(
        targetValue = if (effectiveCollapsed) 1f else 0f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.80f, stiffness = 360f)
        } else {
            tween(0)
        },
        label = "dock_collapse_morph"
    )

    // Coordinated spring timeline for Collapsed Right Orb (0f) <-> 3-Tab Picker + Mini-Player Push (1f)
    val pickerProgress by animateFloatAsState(
        targetValue = if (isPickerOpen && effectiveCollapsed) 1f else 0f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.78f, stiffness = 420f)
        } else {
            tween(0)
        },
        label = "dock_picker_morph"
    )

    // Smooth entry/exit of the Mini-Player when a track starts or stops
    val trackPresence by animateFloatAsState(
        targetValue = if (hasTrack) 1f else 0f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.84f, stiffness = 340f)
        } else {
            tween(0)
        },
        label = "dock_track_presence"
    )

    var lastTrackPlayback by remember { mutableStateOf(playback) }
    if (playback.currentTrack != null) {
        lastTrackPlayback = playback
    }
    val renderPlayback = if (hasTrack) playback else lastTrackPlayback
    val renderTrack = renderPlayback.currentTrack

    val miniExpandedHeight = 54.dp
    val miniCollapsedHeight = 46.dp
    val navRowHeight = 46.dp
    val orbSize = 46.dp
    val dockGap = 6.dp
    val pickerExpandedWidth = 170.dp

    val expandedStackHeight = if (sideNavigation) {
        miniExpandedHeight * trackPresence
    } else {
        navRowHeight + (miniExpandedHeight + dockGap) * trackPresence
    }
    val stageHeight = if (!sideNavigation && hasTrack) {
        lerpDp(expandedStackHeight, miniCollapsedHeight, collapseProgress)
    } else {
        expandedStackHeight
    }.coerceAtLeast(0.dp)

    if (stageHeight <= 1.dp) return

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .height(stageHeight)
    ) {
        val totalWidth = maxWidth
        val currentRightWidth = lerpDp(orbSize, pickerExpandedWidth, pickerProgress)
        val expandedNavPillWidth = (totalWidth - orbSize - dockGap).coerceAtLeast(1.dp)

        // 1. EXPANDED NAV PILL (2 tabs: Beranda | Pustaka) — flows smoothly into the right orb as collapseProgress -> 1f
        if (!sideNavigation && collapseProgress < 0.98f) {
            val navAlpha = (1f - collapseProgress * 1.55f).coerceIn(0f, 1f)
            val navScaleX = 1f - collapseProgress * 0.24f
            val navScaleY = 1f - collapseProgress * 0.14f
            val navShiftX = with(density) { (22.dp * collapseProgress).toPx() }
            if (navAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(expandedNavPillWidth)
                        .height(navRowHeight)
                        .graphicsLayer {
                            alpha = navAlpha
                            scaleX = navScaleX
                            scaleY = navScaleY
                            translationX = navShiftX
                            transformOrigin = TransformOrigin(1f, 0.5f)
                        }
                ) {
                    TwoTabGlassPill(
                        currentTab = currentTab,
                        enabled = collapseProgress < 0.35f,
                        onSelectTab = onSelectTab
                    )
                }
            }
        }

        // 2. CONTINUOUS MORPHING MINI-PLAYER (with preserved Cover + Spinning Vinyl & fluid push-shift)
        if (renderTrack != null && trackPresence > 0.01f) {
            val baseMiniWidth = if (sideNavigation) {
                totalWidth
            } else {
                lerpDp(totalWidth, (totalWidth - orbSize - dockGap).coerceAtLeast(96.dp), collapseProgress)
            }
            val pickerExtra = (currentRightWidth - orbSize).coerceAtLeast(0.dp)
            val pushedMiniWidth = (baseMiniWidth - pickerExtra).coerceAtLeast(112.dp)
            val miniHeight = lerpDp(miniExpandedHeight, miniCollapsedHeight, collapseProgress)
            val miniCorner = lerpDp(27.dp, 23.dp, collapseProgress)
            val miniScale = (0.94f + 0.06f * trackPresence) * (1f - 0.025f * pickerProgress)
            val miniPushTranslationPx = with(density) { (-6.dp * pickerProgress).toPx() }
            val miniVerticalSlidePx = with(density) { (14.dp * (1f - trackPresence)).toPx() }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(pushedMiniWidth)
                    .height(miniHeight)
                    .zIndex(2f)
                    .graphicsLayer {
                        alpha = trackPresence * (1f - 0.16f * pickerProgress)
                        scaleX = miniScale
                        scaleY = miniScale
                        translationX = miniPushTranslationPx
                        translationY = miniVerticalSlidePx
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
            ) {
                MorphingMiniPlayerCapsule(
                    playback = renderPlayback,
                    track = renderTrack,
                    isResolving = isResolving,
                    isLiked = isLiked,
                    collapseProgress = collapseProgress,
                    pickerProgress = pickerProgress,
                    cornerRadius = miniCorner,
                    onOpen = onOpenPlayer,
                    onToggleLike = { onToggleLike(renderTrack) },
                    onPrevious = onPrevious,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext
                )
            }
        }

        // 3. RIGHT ORB (Search in Expanded <-> Active Tab Wheel & Fluid 3-Tab Picker in Collapsed)
        if (!sideNavigation) {
            val latestCurrentTab by rememberUpdatedState(currentTab)
            val latestCollapsed by rememberUpdatedState(effectiveCollapsed)
            val latestLockCompact by rememberUpdatedState(lockCompactMode)
            val latestOnSelectTab by rememberUpdatedState(onSelectTab)
            val latestOnExpandDock by rememberUpdatedState(onExpandDock)
            val pickerWidthPx = with(density) { pickerExpandedWidth.toPx() }
            val dragThresholdPx = with(density) { 8.dp.toPx() }
            val scope = rememberCoroutineScope()

            val glassPalette = rememberGlassPalette(emphasized = true)
            val isDarkGlass = glassPalette.isDark
            val isSearchExpandedActive = !effectiveCollapsed && currentTab == YonsoundTab.SEARCH
            val orbBgTarget = when {
                pickerProgress > 0.1f -> glassPalette.fillBase.copy(alpha = if (isDarkGlass) 0.90f else 0.93f)
                isSearchExpandedActive -> MaterialTheme.colorScheme.primaryContainer
                else -> glassPalette.fillBase.copy(alpha = if (isDarkGlass) 0.88f else 0.92f)
            }
            val orbBg by animateColorAsState(orbBgTarget, tween(200), label = "orb_bg")
            val orbFgTarget = if (isSearchExpandedActive && pickerProgress <= 0.1f) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val orbFg by animateColorAsState(orbFgTarget, tween(200), label = "orb_fg")
            val orbShadowColor = if (isDarkGlass) {
                Color(0xFF040A12).copy(alpha = 0.44f)
            } else {
                Color(0xFF3E607A).copy(alpha = 0.18f)
            }
            val orbBorderBrush = Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = if (isDarkGlass) 0.20f else 0.92f),
                0.5f to glassPalette.borderColor.copy(alpha = 0.82f),
                1.0f to glassPalette.borderColor.copy(alpha = 0.50f)
            )
            val orbShape = RoundedCornerShape(23.dp)
            val rightA11yLabel = if (effectiveCollapsed) {
                strings.t(
                    "Tab ${currentTab.label(strings)}. Ketuk untuk buka navigasi, tahan atau geser ke kiri untuk pindah tab.",
                    "${currentTab.label(strings)} tab. Tap to expand navigation, hold or slide left to switch tabs."
                )
            } else {
                strings.search
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .width(currentRightWidth)
                    .height(navRowHeight)
                    .zIndex(3f)
                    .semantics { contentDescription = rightA11yLabel }
                    .shadow(
                        elevation = 10.dp,
                        shape = orbShape,
                        ambientColor = orbShadowColor,
                        spotColor = orbShadowColor
                    )
                    .clip(orbShape)
                    .background(orbBg)
                    .border(BorderStroke(0.95.dp, orbBorderBrush), orbShape)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!latestCollapsed) {
                                // Expanded mode: simple tap on Search orb
                                var releasedInside = true
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        val dx = abs(change.position.x - down.position.x)
                                        val dy = abs(change.position.y - down.position.y)
                                        releasedInside = dx < 48f && dy < 48f
                                        break
                                    }
                                }
                                if (releasedInside) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelectTab(YonsoundTab.SEARCH)
                                }
                                return@awaitEachGesture
                            }

                            // Collapsed mode: tap = expand dock, hold (~200ms) or drag left = fluid 3-tab picker
                            val startX = down.position.x
                            val startWidthPx = size.width.toFloat()
                            var pickerActivated = false
                            var selectedIdx = latestCurrentTab.ordinal
                            hoveredTabIndex = selectedIdx

                            val holdJob = scope.launch {
                                delay(200L)
                                if (!pickerActivated) {
                                    pickerActivated = true
                                    isPickerOpen = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }

                            var cancelled = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        break
                                    }
                                    val dx = change.position.x - startX
                                    if (!pickerActivated && abs(dx) > dragThresholdPx) {
                                        pickerActivated = true
                                        isPickerOpen = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (pickerActivated) {
                                        change.consume()
                                        // Map pointer position relative to right edge of the expanding 3-tab picker
                                        val currentRightEdgeX = size.width.toFloat()
                                        val distFromRight = (currentRightEdgeX - change.position.x)
                                            .coerceIn(0f, pickerWidthPx)
                                        val xInsidePicker = pickerWidthPx - distFromRight
                                        val rawIdx = ((xInsidePicker / pickerWidthPx) * 3f).toInt().coerceIn(0, 2)
                                        if (rawIdx != selectedIdx) {
                                            selectedIdx = rawIdx
                                            hoveredTabIndex = rawIdx
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    } else if (startWidthPx > 0f && abs(change.position.y - down.position.y) > 72f) {
                                        cancelled = true
                                        break
                                    }
                                }
                            } finally {
                                holdJob.cancel()
                            }

                            if (pickerActivated) {
                                isPickerOpen = false
                                if (!cancelled) {
                                    val chosenTab = YonsoundTab.entries[selectedIdx.coerceIn(0, YonsoundTab.entries.lastIndex)]
                                    latestOnSelectTab(chosenTab)
                                }
                            } else if (!cancelled) {
                                if (!latestLockCompact) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnExpandDock()
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                // Collapsed/Expanded single icon (crossfades smoothly out when picker expands)
                val singleIconAlpha = (1f - pickerProgress * 2.2f).coerceIn(0f, 1f)
                if (singleIconAlpha > 0.01f) {
                    val iconTab = if (collapseProgress >= 0.45f) currentTab else YonsoundTab.SEARCH
                    val iconActive = if (collapseProgress >= 0.45f) true else (currentTab == YonsoundTab.SEARCH)
                    val orbIconTint = if (collapseProgress >= 0.45f) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        orbFg
                    }
                    Box(
                        modifier = Modifier.graphicsLayer {
                            alpha = singleIconAlpha
                            val s = 1f - 0.16f * pickerProgress
                            scaleX = s
                            scaleY = s
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = iconTab to iconActive,
                            transitionSpec = {
                                (fadeIn(tween(170)) + scaleIn(tween(170), initialScale = 0.80f)) togetherWith
                                    (fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.80f))
                            },
                            label = "orb_icon_morph"
                        ) { (tabToShow, activeFlag) ->
                            val dummyInteraction = remember { MutableInteractionSource() }
                            PressableDualStateIcon(
                                icon = tabToShow.dualIcon,
                                active = activeFlag,
                                interactionSource = dummyInteraction,
                                contentDescription = null,
                                tint = orbIconTint,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Expanding 3-Tab Liquid Glass Picker inside the same morphing capsule
                val pickerContentAlpha = ((pickerProgress - 0.18f) / 0.82f).coerceIn(0f, 1f)
                if (pickerContentAlpha > 0.01f) {
                    CollapsedThreeTabPickerContent(
                        hoveredIndex = hoveredTabIndex,
                        contentAlpha = pickerContentAlpha,
                        animEnabled = animEnabled
                    )
                }
            }
        }
    }
}

@Composable
private fun TwoTabGlassPill(
    currentTab: YonsoundTab,
    enabled: Boolean,
    onSelectTab: (YonsoundTab) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val density = LocalDensity.current
    val primaryTabs = remember { listOf(YonsoundTab.HOME, YonsoundTab.LIBRARY) }
    val isSearchActive = currentTab == YonsoundTab.SEARCH
    val selectedIdx = when (currentTab) {
        YonsoundTab.HOME -> 0
        YonsoundTab.LIBRARY -> 1
        YonsoundTab.SEARCH -> 0
    }
    var lastPillIdx by remember { mutableIntStateOf(0) }
    if (!isSearchActive) {
        lastPillIdx = selectedIdx
    }

    val pillIndexAnim by animateFloatAsState(
        targetValue = lastPillIdx.toFloat(),
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.78f, stiffness = 390f)
        } else {
            tween(0)
        },
        label = "two_tab_sliding_pill"
    )
    val pillAlpha by animateFloatAsState(
        targetValue = if (isSearchActive) 0f else 1f,
        animationSpec = tween(180),
        label = "two_tab_pill_alpha"
    )

    val dockShape = RoundedCornerShape(23.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .floatingGlassDock(
                shape = dockShape,
                borderWidth = 0.95.dp,
                elevation = 10.dp
            )
    ) {
        var innerWidthPx by remember { mutableIntStateOf(0) }
        val innerWidthDp = with(density) { innerWidthPx.toDp() }
        val tabWidth = if (innerWidthPx > 0) (innerWidthDp / 2f).coerceAtLeast(1.dp) else 0.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
                .onSizeChanged { innerWidthPx = it.width }
        ) {
            if (innerWidthPx > 0 && pillAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .offset(x = tabWidth * pillIndexAnim)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .graphicsLayer { alpha = pillAlpha }
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(
                            width = 0.8.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(20.dp)
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                primaryTabs.forEach { tab ->
                    val selected = currentTab == tab
                    val label = tab.label(strings)
                    val interactionSource = remember { MutableInteractionSource() }
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(190),
                        label = "two_tab_fg_${tab.name}"
                    )

                    PastelClickableSurface(
                        onClick = {
                            if (!enabled) return@PastelClickableSurface
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectTab(tab)
                        },
                        interactionSource = interactionSource,
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Transparent,
                        contentColor = contentColor,
                        pressedScale = 0.94f,
                        role = Role.Tab,
                        modifier = Modifier
                            .semantics { this.selected = selected }
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            PressableDualStateIcon(
                                icon = tab.dualIcon,
                                active = selected,
                                interactionSource = interactionSource,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(17.dp)
                            )
                            ProvideClampedFontScale(1.08f) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp
                                    ),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsedThreeTabPickerContent(
    hoveredIndex: Int,
    contentAlpha: Float,
    animEnabled: Boolean
) {
    val strings = LocalYonsoundStrings.current
    val density = LocalDensity.current
    val tabs = YonsoundTab.entries
    var innerWidthPx by remember { mutableIntStateOf(0) }
    val innerWidthDp = with(density) { innerWidthPx.toDp() }
    val slotWidth = if (innerWidthPx > 0) (innerWidthDp / tabs.size).coerceAtLeast(1.dp) else 0.dp
    val animatedIdx by animateFloatAsState(
        targetValue = hoveredIndex.coerceIn(0, tabs.lastIndex).toFloat(),
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.78f, stiffness = 460f)
        } else {
            tween(0)
        },
        label = "picker_highlight_slide"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(3.dp)
            .graphicsLayer { alpha = contentAlpha }
            .onSizeChanged { innerWidthPx = it.width }
    ) {
        if (innerWidthPx > 0) {
            Box(
                modifier = Modifier
                    .offset(x = slotWidth * animatedIdx)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(20.dp)
                    )
            )
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val isHovered = idx == hoveredIndex
                val fg by animateColorAsState(
                    targetValue = if (isHovered) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(140),
                    label = "picker_tab_fg_$idx"
                )
                val dummyInteraction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    PressableDualStateIcon(
                        icon = tab.dualIcon,
                        active = isHovered,
                        interactionSource = dummyInteraction,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(16.dp)
                    )
                    ProvideClampedFontScale(1.04f) {
                        Text(
                            text = tab.label(strings),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                lineHeight = 11.sp
                            ),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MorphingMiniPlayerCapsule(
    playback: PlaybackState,
    track: TrackItem,
    isResolving: Boolean,
    isLiked: Boolean,
    collapseProgress: Float,
    pickerProgress: Float,
    cornerRadius: Dp,
    onOpen: () -> Unit,
    onToggleLike: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    var miniNavForward by remember { mutableStateOf(true) }

    val isDarkTheme = MaterialTheme.colorScheme.background.isDarkSurface()
    val palette = rememberAdaptiveMiniPalette(track.thumbnailUrl, isDark = isDarkTheme)
    val titleColor = if (isDarkTheme) Color(0xFFF6FAFE) else Color(0xFF152532)
    val artistColor = if (isDarkTheme) Color.White.copy(alpha = 0.80f) else Color(0xFF476072)
    val iconNeutralColor = if (isDarkTheme) Color.White else Color(0xFF1E3647)
    val playBtnBgColor = if (isDarkTheme) Color.White else Color(0xFF1E3647)
    val playBtnFgColor = if (isDarkTheme) Color(0xFF0E1722) else Color(0xFFF7FBFE)
    val likedHeartColor = if (isDarkTheme) Color(0xFFFF8A9B) else Color(0xFFE04F6A)

    val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
    val targetProgress = if (effectiveDurationMs > 0L) {
        (playback.positionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 260),
        label = "morph_mini_progress"
    )

    // Continuous spinning miniature vinyl disc (NEVER resets when morphing between Expanded <-> Collapsed!)
    var miniVinylAngle by remember { mutableFloatStateOf(0f) }
    var miniAngularVel by remember { mutableFloatStateOf(0f) }
    val miniMotorActive = isPlaying || miniAngularVel > 0.4f
    LaunchedEffect(miniMotorActive, animEnabled) {
        if (!animEnabled) {
            miniAngularVel = 0f
            return@LaunchedEffect
        }
        if (!miniMotorActive) return@LaunchedEffect
        var lastFrameNs = 0L
        while (true) {
            val stop = withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    val targetVel = if (latestIsPlaying) 64f else 0f
                    val tau = if (targetVel > miniAngularVel) 0.22f else 0.30f
                    miniAngularVel += (targetVel - miniAngularVel) * (1f - exp(-dtSec / tau))
                    if (!latestIsPlaying && miniAngularVel < 0.4f) miniAngularVel = 0f
                    miniVinylAngle = (miniVinylAngle + dtSec * miniAngularVel) % 360f
                }
                lastFrameNs = frameNs
                !latestIsPlaying && miniAngularVel <= 0.4f
            }
            if (stop) break
        }
    }

    // Vinyl disc peeks smoothly out from behind album sleeve when playing, retracts 100% when paused
    val playPeekFraction by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(0)
        },
        label = "morph_vinyl_peek_fraction"
    )
    val vinylPeekAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = if (animEnabled) tween(if (isPlaying) 180 else 140) else tween(0),
        label = "morph_vinyl_alpha"
    )

    val sleeveSize = lerpDp(38.dp, 32.dp, collapseProgress)
    val vinylSize = lerpDp(32.dp, 26.dp, collapseProgress)
    val maxPeekOffset = lerpDp(18.dp, 14.dp, collapseProgress)
    val minPeekOffset = 2.dp
    val vinylPeekOffset = lerpDp(minPeekOffset, maxPeekOffset, playPeekFraction)
    val vinylPeekScale = 0.82f + 0.18f * playPeekFraction
    val sleeveContainerWidth = lerpDp(sleeveSize, sleeveSize + lerpDp(13.dp, 10.dp, collapseProgress), playPeekFraction)

    // Visual horizontal drag follow-through for swipe Next / Previous
    val swipeOffsetX = remember { Animatable(0f) }

    // Morphing play/pause corner radius (circle when paused -> rounded squircle when playing)
    val playBtnSize = lerpDp(34.dp, 32.dp, collapseProgress)
    val playBtnCorner by animateDpAsState(
        targetValue = if (isPlaying) 11.dp else 17.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "morph_play_corner"
    )

    val capsuleShape = RoundedCornerShape(cornerRadius)
    val shadowColor = if (isDarkTheme) {
        Color(0xFF030810).copy(alpha = 0.46f)
    } else {
        Color(0xFF3E607A).copy(alpha = 0.18f)
    }
    val startPadding = lerpDp(8.dp, 8.dp, collapseProgress)
    val endPadding = lerpDp(8.dp, 10.dp, collapseProgress) + (3.dp * pickerProgress)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(
                elevation = if (isDarkTheme) 12.dp else 10.dp,
                shape = capsuleShape,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(capsuleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.start, palette.mid, palette.end)
                )
            )
            .border(
                width = 0.95.dp,
                brush = if (isDarkTheme) {
                    Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = 0.24f),
                        0.5f to Color.White.copy(alpha = 0.08f),
                        1.0f to Color.Black.copy(alpha = 0.18f)
                    )
                } else {
                    Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = 0.95f),
                        0.5f to Color(0xFFB5CCDC).copy(alpha = 0.65f),
                        1.0f to Color(0xFF9AB6C9).copy(alpha = 0.45f)
                    )
                },
                shape = capsuleShape
            )
            .pressBounceClickable(pressedScale = 0.984f, onClick = onOpen)
            .pointerInput(track.id) {
                var totalDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        totalDragX += dragAmount
                        val damped = (totalDragX * 0.45f).coerceIn(-64f, 64f)
                        scope.launch { swipeOffsetX.snapTo(damped) }
                    },
                    onDragEnd = {
                        when {
                            totalDragX < -68f -> {
                                miniNavForward = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            }
                            totalDragX > 68f -> {
                                miniNavForward = false
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPrevious()
                            }
                        }
                        totalDragX = 0f
                        scope.launch {
                            swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium))
                        }
                    },
                    onDragCancel = {
                        totalDragX = 0f
                        scope.launch {
                            swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium))
                        }
                    }
                )
            }
    ) {
        // 2-Tone Background Progress Overlay (Dark Mode: cinema scrim; Light Mode: fresh frosted pastel wash)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val splitX = (size.width * smoothProgress).coerceIn(0f, size.width)
            if (isDarkTheme) {
                if (splitX > 0f) {
                    drawRect(
                        color = Color(0xFF060C14).copy(alpha = 0.36f),
                        topLeft = Offset.Zero,
                        size = Size(splitX, size.height)
                    )
                }
                if (splitX < size.width) {
                    drawRect(
                        color = Color(0xFF060C14).copy(alpha = 0.70f),
                        topLeft = Offset(splitX, 0f),
                        size = Size(size.width - splitX, size.height)
                    )
                }
                if (splitX > 2f && splitX < size.width - 2f) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.22f),
                        start = Offset(splitX, 0f),
                        end = Offset(splitX, size.height),
                        strokeWidth = 1.4f
                    )
                }
            } else {
                if (splitX > 0f) {
                    drawRect(
                        color = palette.progressTint.copy(alpha = 0.22f),
                        topLeft = Offset.Zero,
                        size = Size(splitX, size.height)
                    )
                }
                if (splitX < size.width) {
                    drawRect(
                        color = Color.White.copy(alpha = 0.42f),
                        topLeft = Offset(splitX, 0f),
                        size = Size(size.width - splitX, size.height)
                    )
                }
                if (splitX > 2f && splitX < size.width - 2f) {
                    drawLine(
                        color = palette.progressTint.copy(alpha = 0.38f),
                        start = Offset(splitX, 0f),
                        end = Offset(splitX, size.height),
                        strokeWidth = 1.4f
                    )
                }
            }
        }

        // Subtle buffering indicator at bottom edge when resolving / buffering
        if (isResolving || playback.status == PlaybackStatus.BUFFERING) {
            LinearProgressIndicator(
                color = if (isDarkTheme) Color.White.copy(alpha = 0.85f) else palette.progressTint,
                trackColor = if (isDarkTheme) Color.White.copy(alpha = 0.16f) else palette.progressTint.copy(alpha = 0.16f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = startPadding, end = endPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(lerpDp(8.dp, 6.dp, collapseProgress))
        ) {
            // Miniature sleeve + peeking spinning YonSound vinyl disc (continuous across Expanded <-> Collapsed!)
            Box(modifier = Modifier.size(width = sleeveContainerWidth, height = sleeveSize)) {
                if (vinylPeekAlpha > 0.005f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = vinylPeekOffset)
                            .size(vinylSize)
                            .graphicsLayer {
                                alpha = vinylPeekAlpha
                                scaleX = vinylPeekScale
                                scaleY = vinylPeekScale
                                rotationZ = miniVinylAngle
                            }
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(Color(0xFF284D6E), Color(0xFF14283C), Color(0xFF0A131E))
                                )
                            )
                            .border(1.1.dp, Color.White.copy(alpha = 0.42f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.brand_monogram),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = 1.48f
                                    scaleY = 1.48f
                                }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(sleeveSize)
                        .border(1.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(lerpDp(11.dp, 9.dp, collapseProgress)))
                ) {
                    TrackArtwork(
                        url = track.thumbnailUrl,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = lerpDp(11.dp, 9.dp, collapseProgress),
                        decodeSizePx = 128
                    )
                }
            }

            // Track title & artist following swipe drag
            ProvideClampedFontScale(1.12f) {
                AnimatedContent(
                    targetState = track,
                    transitionSpec = {
                        YonsoundMotion.directionalSlideTransition(forward = miniNavForward)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { translationX = swipeOffsetX.value * 0.50f },
                    label = "morph_mini_track_info"
                ) { active ->
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            AnimatedVisibility(
                                visible = isPlaying && pickerProgress < 0.35f,
                                enter = expandHorizontally(tween(180)) + fadeIn(tween(160)),
                                exit = shrinkHorizontally(tween(150)) + fadeOut(tween(120))
                            ) {
                                AnimatedEqualizerBars(isPlaying = true)
                            }
                            Text(
                                text = active.title,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 12.5.sp,
                                    lineHeight = 15.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = active.artist,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp
                            ),
                            color = artistColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Controls: Suka (❤️, collapses smoothly in slim mode) + Play/Pause + Next (fades gently when pushed by picker)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val likeReveal = (1f - collapseProgress * 1.45f).coerceIn(0f, 1f)
                if (likeReveal > 0.02f) {
                    val likeInteraction = remember { MutableInteractionSource() }
                    val likeTint by animateColorAsState(
                        targetValue = if (isLiked) likedHeartColor else iconNeutralColor.copy(alpha = 0.86f),
                        animationSpec = tween(180),
                        label = "mini_like_tint"
                    )
                    PastelClickableSurface(
                        onClick = {
                            if (likeReveal > 0.4f) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleLike()
                            }
                        },
                        interactionSource = likeInteraction,
                        shape = CircleShape,
                        color = Color.Transparent,
                        contentColor = likeTint,
                        pressedScale = 0.88f,
                        modifier = Modifier
                            .width(32.dp * likeReveal)
                            .height(34.dp)
                            .graphicsLayer {
                                alpha = likeReveal
                                scaleX = 0.72f + 0.28f * likeReveal
                                scaleY = 0.72f + 0.28f * likeReveal
                            }
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Favorite,
                            active = isLiked,
                            interactionSource = likeInteraction,
                            contentDescription = if (isLiked) {
                                strings.t("Hapus dari Suka", "Remove from Liked")
                            } else {
                                strings.t("Suka", "Like")
                            },
                            tint = likeTint,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                val playInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTogglePlay()
                    },
                    interactionSource = playInteraction,
                    shape = RoundedCornerShape(playBtnCorner),
                    color = playBtnBgColor,
                    contentColor = playBtnFgColor,
                    pressedScale = 0.90f,
                    modifier = Modifier.size(playBtnSize)
                ) {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.78f)) togetherWith
                                (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.78f))
                        },
                        label = "morph_play_icon"
                    ) { playing ->
                        PressableDualStateIcon(
                            icon = if (playing) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                            active = true,
                            interactionSource = playInteraction,
                            contentDescription = if (playing) strings.pause else strings.play,
                            tint = playBtnFgColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                val nextReveal = (1f - pickerProgress * 1.4f).coerceIn(0f, 1f)
                if (nextReveal > 0.02f) {
                    val nextInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = {
                            if (nextReveal > 0.4f) {
                                miniNavForward = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            }
                        },
                        interactionSource = nextInteraction,
                        shape = CircleShape,
                        color = Color.Transparent,
                        contentColor = iconNeutralColor,
                        pressedScale = 0.88f,
                        modifier = Modifier
                            .width(30.dp * nextReveal)
                            .height(34.dp)
                            .graphicsLayer {
                                alpha = nextReveal
                                scaleX = 0.75f + 0.25f * nextReveal
                                scaleY = 0.75f + 0.25f * nextReveal
                            }
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.SkipNext,
                            interactionSource = nextInteraction,
                            contentDescription = strings.t("Lagu berikutnya", "Next song"),
                            tint = iconNeutralColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}
