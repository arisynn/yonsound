/**
 * Minimalist Clean Full-Bleed Now Playing layout for YonSound.
 *
 * Role: Default [PlayerStyle.CLEAN] presentation inspired by `mockup clean.jpg`, keeping
 * YonSound's Blue Mist identity, swipe gestures, sleep/audio controls, lyrics romanization,
 * and smart radio queue intact. Hosts a persistent unified footer and compact mini-header
 * when switching between Cover, Lyrics, and Queue.
 */
package com.yonsound.app.ui.player

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun CleanFullBleedPlayerLayout(
    track: TrackItem,
    playback: PlaybackState,
    flags: EngineFlags,
    isDark: Boolean,
    isLiked: Boolean,
    likeScale: Float,
    isPlaying: Boolean,
    isAudioControlsOpen: Boolean,
    activePanel: NowPlayingPanel,
    shortScreen: Boolean,
    animEnabled: Boolean,
    ambientVisible: Boolean,
    ambientProgress: Float,
    trackNavForward: Boolean,
    draggingSeek: Boolean,
    dragPos: Float,
    currentSlider: Float,
    bufferedSlider: Float,
    duration: Long,
    colors: BlueMistPlayerColors,
    dismissDragY: Animatable<Float, *>,
    controlsFade: Modifier,
    canSwipeDismiss: Boolean,
    onClose: () -> Unit,
    onActivePanelChange: (NowPlayingPanel) -> Unit,
    onTogglePlay: () -> Unit,
    onSeekDragChange: (Float) -> Unit,
    onSeekCommit: () -> Unit,
    onPreviousClick: () -> Unit,
    onNextClick: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowTrackInfo: () -> Unit,
    onShareTrack: (() -> Unit)?,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit,
    onArtistTap: (String, String?) -> Unit,
    panelContent: @Composable (NowPlayingPanel) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val panelOpen = activePanel != NowPlayingPanel.NONE
    val statusInsets = WindowInsets.statusBars
    val horizontalPad = if (shortScreen) 20.dp else 26.dp

    val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
    val safeDurationMs = if (effectiveDurationMs > 0L) effectiveDurationMs else duration.coerceAtLeast(1L)
    val audioBadgeLabel = remember(
        flags.activePlaybackIsLocal,
        flags.activePlaybackFormat,
        flags.activePlaybackBitrateKbps,
        track.isLocal,
        track.audioFormat,
        track.bitrateKbps,
        strings.isIndonesian
    ) {
        resolveCompactAudioBadgeLabel(flags, track, strings)
    }

    val backdropAlpha by animateFloatAsState(
        targetValue = when {
            panelOpen && isDark -> 0.88f
            panelOpen -> 0.92f
            isDark -> 0.78f
            else -> 0.86f
        },
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "clean_backdrop_alpha"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Subtle blurred cover tint harmonized inside Blue Mist
        AnimatedVisibility(
            visible = !track.thumbnailUrl.isNullOrBlank(),
            enter = fadeIn(tween(300)),
            exit = fadeOut(tween(220))
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Crossfade(
                    targetState = track.thumbnailUrl,
                    animationSpec = tween(420, easing = FastOutSlowInEasing),
                    label = "clean_bg_xfade"
                ) { artworkUrl ->
                    TrackArtwork(
                        url = artworkUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.38f)
                            .blur(56.dp),
                        cornerRadius = 0.dp,
                        smartCenterSquare = false,
                        decodeSizePx = 180
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to colors.bgTop.copy(alpha = backdropAlpha - 0.10f),
                                0.45f to colors.bgMid.copy(alpha = backdropAlpha),
                                1.00f to colors.bgBot.copy(alpha = (backdropAlpha + 0.09f).coerceAtMost(0.98f))
                            )
                        )
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            if (!panelOpen) {
                // Full-bleed edge-to-edge artwork smoothly dissolved downward into Blue Mist
                var horizSwipe by remember(track.id) { mutableFloatStateOf(0f) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(track.id, canSwipeDismiss) {
                            detectVerticalDragGestures(
                                onVerticalDrag = { _, dragAmount ->
                                    if (!canSwipeDismiss) return@detectVerticalDragGestures
                                    val next = (dismissDragY.value + dragAmount).coerceAtLeast(0f)
                                    scope.launch { dismissDragY.snapTo(next) }
                                },
                                onDragEnd = {
                                    if (!canSwipeDismiss) return@detectVerticalDragGestures
                                    if (dismissDragY.value > 155f) {
                                        onClose()
                                        scope.launch { dismissDragY.snapTo(0f) }
                                    } else {
                                        scope.launch {
                                            dismissDragY.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
                                            )
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        dismissDragY.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
                                        )
                                    }
                                }
                            )
                        }
                        .pointerInput(track.id) {
                            detectHorizontalDragGestures(
                                onDragStart = { horizSwipe = 0f },
                                onHorizontalDrag = { _, dragAmount -> horizSwipe += dragAmount },
                                onDragEnd = {
                                    if (abs(horizSwipe) > 110f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (horizSwipe < 0f) onNextClick() else onPreviousClick()
                                    }
                                    horizSwipe = 0f
                                },
                                onDragCancel = { horizSwipe = 0f }
                            )
                        }
                        .graphicsLayer { alpha = 1f - 0.35f * ambientProgress }
                ) {
                    AnimatedContent(
                        targetState = track.thumbnailUrl,
                        transitionSpec = {
                            if (!animEnabled) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                fadeIn(tween(340, easing = FastOutSlowInEasing)) togetherWith
                                    fadeOut(tween(240))
                            }
                        },
                        label = "clean_hero_art"
                    ) { artworkUrl ->
                        TrackArtwork(
                            url = artworkUrl,
                            contentDescription = track.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 0.dp,
                            smartCenterSquare = false,
                            decodeSizePx = 720
                        )
                    }

                    // Soft top scrim for status-bar legibility & floating dismiss/timer/audio controls
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    0.0f to colors.bgBot.copy(alpha = if (isDark) 0.56f else 0.44f),
                                    0.55f to colors.bgBot.copy(alpha = if (isDark) 0.22f else 0.14f),
                                    1.0f to Color.Transparent
                                )
                            )
                    )

                    // Seamless downward fade into the Blue Mist control area
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxSize(0.56f)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    0.32f to colors.bgBot.copy(alpha = if (isDark) 0.22f else 0.28f),
                                    0.68f to colors.bgBot.copy(alpha = if (isDark) 0.72f else 0.78f),
                                    1.00f to colors.bgBot
                                )
                            )
                    )

                    // Minimal floating top controls (dismiss left, Sleep Timer right)
                    Row(
                        modifier = controlsFade
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(statusInsets)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val closeInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onClose,
                            interactionSource = closeInteraction,
                            modifier = Modifier.pressBounceScale(closeInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.ChevronDown,
                                contentDescription = strings.close,
                                interactionSource = closeInteraction,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        val sleepActive = flags.sleepTimerEndsAtEpochMs != null || flags.sleepAtEndOfTrack
                        val timerInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onOpenSleepTimer,
                            interactionSource = timerInteraction,
                            modifier = Modifier.pressBounceScale(timerInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.SleepTimer,
                                active = sleepActive,
                                interactionSource = timerInteraction,
                                contentDescription = strings.sleepTimer,
                                tint = if (sleepActive) colors.accent else colors.textPrimary.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Clean metadata row directly below the dissolved cover edge
                CleanTrackMetadataRow(
                    track = track,
                    flags = flags,
                    isLiked = isLiked,
                    likeScale = likeScale,
                    trackNavForward = trackNavForward,
                    ambientVisible = ambientVisible,
                    ambientProgress = ambientProgress,
                    shortScreen = shortScreen,
                    colors = colors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad)
                        .padding(top = 6.dp, bottom = if (shortScreen) 10.dp else 18.dp),
                    onArtistTap = onArtistTap,
                    onToggleLike = onToggleLike,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onAddToPlaylist = onAddToPlaylist,
                    onShowTrackInfo = onShowTrackInfo,
                    onShareTrack = onShareTrack,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenAudioControls = onOpenAudioControls
                )
            } else {
                // Consistent compact Mini-Header when viewing Lyrics or Queue
                var headerDragAccum by remember { mutableFloatStateOf(0f) }
                Column(
                    modifier = controlsFade
                        .fillMaxWidth()
                        .windowInsetsPadding(statusInsets)
                        .pointerInput(activePanel) {
                            detectVerticalDragGestures(
                                onDragStart = { headerDragAccum = 0f },
                                onVerticalDrag = { _, dragAmount -> headerDragAccum += dragAmount },
                                onDragEnd = {
                                    if (headerDragAccum > 36f) {
                                        onActivePanelChange(NowPlayingPanel.NONE)
                                    }
                                    headerDragAccum = 0f
                                },
                                onDragCancel = { headerDragAccum = 0f }
                            )
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() }
                            ) { onActivePanelChange(NowPlayingPanel.NONE) }
                            .padding(top = 8.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(colors.handleColor)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier
                                .size(44.dp)
                                .clickable { onActivePanelChange(NowPlayingPanel.NONE) },
                            cornerRadius = 10.dp
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onActivePanelChange(NowPlayingPanel.NONE) }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        CleanLikeAndMoreButtons(
                            flags = flags,
                            isLiked = isLiked,
                            likeScale = likeScale,
                            colors = colors,
                            onToggleLike = onToggleLike,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onAddToPlaylist = onAddToPlaylist,
                            onShowTrackInfo = onShowTrackInfo,
                            onShareTrack = onShareTrack,
                            onOpenSleepTimer = onOpenSleepTimer,
                            onOpenAudioControls = onOpenAudioControls
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // Expanded Queue or Lyrics panel sharing the exact same Blue Mist canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    AnimatedContent(
                        targetState = activePanel,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                        label = "clean_panel_content"
                    ) { panel ->
                        if (panel != NowPlayingPanel.NONE) {
                            panelContent(panel)
                        }
                    }
                }
            }

            // Persistent unified footer locked across Cover, Lyrics, and Queue
            Column(
                modifier = controlsFade
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to if (panelOpen) colors.bgBot.copy(alpha = 0.0f) else colors.bgBot,
                            0.18f to colors.bgBot,
                            1.0f to colors.bgBot
                        )
                    )
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = horizontalPad)
                    .padding(
                        top = if (panelOpen) 8.dp else 0.dp,
                        bottom = 12.dp
                    )
            ) {
                CleanPlayerFooterControls(
                    playback = playback,
                    flags = flags,
                    isPlaying = isPlaying,
                    animEnabled = animEnabled,
                    ambientVisible = ambientVisible,
                    shortScreen = shortScreen,
                    draggingSeek = draggingSeek,
                    dragPos = dragPos,
                    currentSlider = currentSlider,
                    bufferedSlider = bufferedSlider,
                    safeDurationMs = safeDurationMs,
                    effectiveDurationMs = effectiveDurationMs,
                    audioBadgeLabel = audioBadgeLabel,
                    activePanel = activePanel,
                    isAudioControlsOpen = isAudioControlsOpen,
                    colors = colors,
                    onSeekDragChange = onSeekDragChange,
                    onSeekCommit = onSeekCommit,
                    onPreviousClick = onPreviousClick,
                    onPlayPauseTap = onTogglePlay,
                    onNextClick = onNextClick,
                    onToggleLyrics = {
                        onActivePanelChange(
                            if (activePanel == NowPlayingPanel.LYRICS) NowPlayingPanel.NONE else NowPlayingPanel.LYRICS
                        )
                    },
                    onOpenAudioControls = onOpenAudioControls,
                    onToggleQueue = {
                        onActivePanelChange(
                            if (activePanel == NowPlayingPanel.QUEUE) NowPlayingPanel.NONE else NowPlayingPanel.QUEUE
                        )
                    }
                )
            }
        }

        // Ambient (AOD) dim curtain synced with VinylNowPlayingScreen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = ambientProgress }
                .background(Color.Black)
        )
    }
}

@Composable
private fun CleanTrackMetadataRow(
    track: TrackItem,
    flags: EngineFlags,
    isLiked: Boolean,
    likeScale: Float,
    trackNavForward: Boolean,
    ambientVisible: Boolean,
    ambientProgress: Float,
    shortScreen: Boolean,
    colors: BlueMistPlayerColors,
    modifier: Modifier = Modifier,
    onArtistTap: (String, String?) -> Unit,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowTrackInfo: () -> Unit,
    onShareTrack: (() -> Unit)?,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedContent(
            targetState = track.title to track.artist,
            transitionSpec = { YonsoundMotion.directionalSlideTransition(forward = trackNavForward) },
            modifier = Modifier.weight(1f),
            label = "clean_meta_switch"
        ) { (title, artist) ->
            Column {
                Text(
                    text = title,
                    style = if (shortScreen) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = lerp(colors.textPrimary, Color(0xFF777D84), ambientProgress),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val artistInteraction = remember { MutableInteractionSource() }
                val artistPressed by artistInteraction.collectIsPressedAsState()
                val artistBase = lerp(colors.textSecondary, Color(0xFF62686F), ambientProgress)
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = artistBase.copy(alpha = artistBase.alpha * if (artistPressed) 0.58f else 1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            enabled = !ambientVisible && artist.isNotBlank(),
                            interactionSource = artistInteraction,
                            indication = null,
                            role = Role.Button
                        ) { onArtistTap(artist, track.thumbnailUrl) }
                )
            }
        }
        CleanLikeAndMoreButtons(
            flags = flags,
            isLiked = isLiked,
            likeScale = likeScale,
            colors = colors,
            onToggleLike = onToggleLike,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onAddToPlaylist = onAddToPlaylist,
            onShowTrackInfo = onShowTrackInfo,
            onShareTrack = onShareTrack,
            onOpenSleepTimer = onOpenSleepTimer,
            onOpenAudioControls = onOpenAudioControls,
            modifier = Modifier.graphicsLayer { alpha = 1f - ambientProgress }
        )
    }
}

@Composable
private fun CleanLikeAndMoreButtons(
    flags: EngineFlags,
    isLiked: Boolean,
    likeScale: Float,
    colors: BlueMistPlayerColors,
    onToggleLike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowTrackInfo: () -> Unit,
    onShareTrack: (() -> Unit)?,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val likeInteraction = remember { MutableInteractionSource() }
        IconButton(
            onClick = onToggleLike,
            interactionSource = likeInteraction,
            modifier = Modifier
                .size(40.dp)
                .pressBounceScale(likeInteraction, pressedScale = 0.88f)
        ) {
            PressableDualStateIcon(
                icon = YonsoundIcons.Dual.Favorite,
                active = isLiked,
                interactionSource = likeInteraction,
                contentDescription = strings.liked,
                tint = if (isLiked) colors.accent else colors.textPrimary.copy(alpha = 0.88f),
                modifier = Modifier
                    .size(22.dp)
                    .scale(likeScale)
            )
        }
        Box {
            val moreInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = { menuExpanded = true },
                interactionSource = moreInteraction,
                modifier = Modifier
                    .size(40.dp)
                    .pressBounceScale(moreInteraction, pressedScale = 0.88f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.MoreVert,
                    active = menuExpanded,
                    interactionSource = moreInteraction,
                    contentDescription = strings.t("Opsi lainnya", "More options"),
                    tint = colors.textPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.size(22.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                DropdownMenuItem(
                    text = { Text(strings.addToPlaylist) },
                    leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            if (flags.isShuffleEnabled) {
                                strings.t("Acak: Aktif", "Shuffle: On")
                            } else {
                                strings.t("Acak: Nonaktif", "Shuffle: Off")
                            }
                        )
                    },
                    leadingIcon = {
                        Icon(
                            YonsoundIcons.Shuffle,
                            contentDescription = null,
                            tint = if (flags.isShuffleEnabled) colors.accent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleShuffle()
                    }
                )
                val repeatLabel = when (flags.repeatMode) {
                    RepeatMode.OFF -> strings.t("Ulangi: Nonaktif", "Repeat: Off")
                    RepeatMode.ALL -> strings.t("Ulangi: Semua", "Repeat: All")
                    RepeatMode.ONE -> strings.t("Ulangi: 1 Lagu", "Repeat: One")
                }
                DropdownMenuItem(
                    text = { Text(repeatLabel) },
                    leadingIcon = {
                        Icon(
                            if (flags.repeatMode == RepeatMode.ONE) YonsoundIcons.RepeatOne else YonsoundIcons.Repeat,
                            contentDescription = null,
                            tint = if (flags.repeatMode != RepeatMode.OFF) colors.accent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onCycleRepeat()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                DropdownMenuItem(
                    text = { Text(strings.sleepTimer) },
                    leadingIcon = { Icon(YonsoundIcons.SleepTimer, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        onOpenSleepTimer()
                    }
                )
                DropdownMenuItem(
                    text = { Text(strings.audioControls) },
                    leadingIcon = { Icon(YonsoundIcons.AudioControls, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        onOpenAudioControls()
                    }
                )
                DropdownMenuItem(
                    text = { Text(strings.trackInfo) },
                    leadingIcon = { Icon(YonsoundIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        onShowTrackInfo()
                    }
                )
                if (onShareTrack != null) {
                    DropdownMenuItem(
                        text = { Text(strings.share) },
                        leadingIcon = { Icon(YonsoundIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onShareTrack()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CleanPlayerFooterControls(
    playback: PlaybackState,
    flags: EngineFlags,
    isPlaying: Boolean,
    animEnabled: Boolean,
    ambientVisible: Boolean,
    shortScreen: Boolean,
    draggingSeek: Boolean,
    dragPos: Float,
    currentSlider: Float,
    bufferedSlider: Float,
    safeDurationMs: Long,
    effectiveDurationMs: Long,
    audioBadgeLabel: String?,
    activePanel: NowPlayingPanel,
    isAudioControlsOpen: Boolean,
    colors: BlueMistPlayerColors,
    onSeekDragChange: (Float) -> Unit,
    onSeekCommit: () -> Unit,
    onPreviousClick: () -> Unit,
    onPlayPauseTap: () -> Unit,
    onNextClick: () -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenAudioControls: () -> Unit,
    onToggleQueue: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val uiPrefs = remember(context) {
        context.getSharedPreferences("yonsound_ui_prefs", Context.MODE_PRIVATE)
    }
    var showRemainingTime by remember {
        mutableStateOf(uiPrefs.getBoolean("show_remaining_time", true))
    }
    val nextBumpOffsetPx = remember { Animatable(0f) }
    val isAtHardQueueEnd = flags.repeatMode == RepeatMode.OFF &&
        !flags.autoplayEnabled &&
        playback.queue.isNotEmpty() &&
        playback.currentIndex >= playback.queue.lastIndex
    val isBuffering = flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING

    CleanCapsuleSeekBar(
        value = currentSlider,
        bufferedValue = bufferedSlider,
        isDragging = draggingSeek,
        activeColor = colors.textPrimary,
        bufferedColor = colors.textPrimary.copy(alpha = 0.24f),
        trackColor = colors.waveTrack,
        onValueChange = onSeekDragChange,
        onValueChangeFinished = onSeekCommit,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(6.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val displayedPosMs = if (draggingSeek) (dragPos * safeDurationMs).toLong() else playback.positionMs
        val remainingMs = (effectiveDurationMs - displayedPosMs).coerceAtLeast(0L)
        Text(
            text = formatDuration(displayedPosMs),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        if (isBuffering) {
            Text(
                text = strings.t("Memuat…", "Loading…"),
                style = MaterialTheme.typography.labelSmall,
                color = colors.accent
            )
        } else if (audioBadgeLabel != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.pillBg)
                    .clickable(role = Role.Button, onClick = onOpenAudioControls)
                    .padding(horizontal = 9.dp, vertical = 2.dp)
            ) {
                Text(
                    text = audioBadgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }
        }
        Text(
            text = if (showRemainingTime && effectiveDurationMs > 0L) {
                "-${formatDuration(remainingMs)}"
            } else {
                formatDuration(effectiveDurationMs)
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button) {
                    val next = !showRemainingTime
                    showRemainingTime = next
                    uiPrefs.edit().putBoolean("show_remaining_time", next).apply()
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                .padding(horizontal = 2.dp)
        )
    }

    Spacer(Modifier.height(if (shortScreen) 10.dp else 18.dp))

    // Unbordered minimalist transport icons (Prev / Play-Pause / Next)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        val prevInteraction = remember { MutableInteractionSource() }
        val playInteraction = remember { MutableInteractionSource() }
        val nextInteraction = remember { MutableInteractionSource() }

        IconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPreviousClick()
            },
            interactionSource = prevInteraction,
            modifier = Modifier
                .size(56.dp)
                .pressBounceScale(prevInteraction, pressedScale = 0.88f)
        ) {
            PressableDualStateIcon(
                icon = YonsoundIcons.Dual.SkipPrevious,
                active = true,
                interactionSource = prevInteraction,
                contentDescription = strings.t("Sebelumnya", "Previous"),
                tint = colors.textPrimary,
                modifier = Modifier.size(34.dp)
            )
        }

        IconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onPlayPauseTap()
            },
            interactionSource = playInteraction,
            modifier = Modifier
                .size(68.dp)
                .pressBounceScale(playInteraction, pressedScale = 0.88f)
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    if (!animEnabled || ambientVisible) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(140)) + scaleIn(tween(160, easing = YonsoundMotion.EmphasizedDecelerate), initialScale = 0.78f)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.78f))
                    }
                },
                label = "clean_play_icon"
            ) { activelyPlaying ->
                AnimatedDualStateIcon(
                    icon = if (activelyPlaying) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                    active = true,
                    contentDescription = if (activelyPlaying) strings.pause else strings.play,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(46.dp)
                )
            }
        }

        IconButton(
            onClick = {
                if (isAtHardQueueEnd) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch {
                        val bumpPx = with(density) { 6.dp.toPx() }
                        nextBumpOffsetPx.snapTo(bumpPx)
                        nextBumpOffsetPx.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessHigh)
                        )
                    }
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onNextClick()
            },
            interactionSource = nextInteraction,
            modifier = Modifier
                .size(56.dp)
                .offset { IntOffset(nextBumpOffsetPx.value.roundToInt(), 0) }
                .pressBounceScale(nextInteraction, pressedScale = 0.88f)
        ) {
            PressableDualStateIcon(
                icon = YonsoundIcons.Dual.SkipNext,
                active = true,
                interactionSource = nextInteraction,
                contentDescription = strings.t("Berikutnya", "Next"),
                tint = colors.textPrimary,
                modifier = Modifier.size(34.dp)
            )
        }
    }

    Spacer(Modifier.height(if (shortScreen) 10.dp else 18.dp))

    // Minimalist bottom switcher: Lyrics · Audio Controls · Queue
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val lyricsActive = activePanel == NowPlayingPanel.LYRICS
        val queueActive = activePanel == NowPlayingPanel.QUEUE
        val audioActive = isAudioControlsOpen

        CleanBottomSwitchIcon(
            active = lyricsActive,
            icon = YonsoundIcons.Dual.Lyrics,
            contentDescription = strings.lyrics,
            colors = colors,
            onClick = onToggleLyrics
        )
        CleanBottomSwitchIcon(
            active = audioActive,
            icon = YonsoundIcons.Dual.AudioControls,
            contentDescription = strings.audioControls,
            colors = colors,
            onClick = onOpenAudioControls
        )
        CleanBottomSwitchIcon(
            active = queueActive,
            icon = YonsoundIcons.Dual.QueueMusic,
            contentDescription = strings.t("Antrean", "Queue"),
            colors = colors,
            onClick = onToggleQueue
        )
    }
}

@Composable
private fun CleanBottomSwitchIcon(
    active: Boolean,
    icon: com.yonsound.app.ui.theme.DualStateIcon,
    contentDescription: String,
    colors: BlueMistPlayerColors,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (active) colors.pillBg.copy(alpha = (colors.pillBg.alpha * 1.9f).coerceAtMost(0.32f)) else Color.Transparent,
        animationSpec = tween(180),
        label = "clean_switch_bg"
    )
    val tint by animateColorAsState(
        targetValue = if (active) colors.accent else colors.textSecondary,
        animationSpec = tween(180),
        label = "clean_switch_tint"
    )
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressBounceScale(interaction, pressedScale = 0.88f)
            .clip(CircleShape)
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        PressableDualStateIcon(
            icon = icon,
            active = active,
            interactionSource = interaction,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun CleanCapsuleSeekBar(
    value: Float,
    bufferedValue: Float,
    isDragging: Boolean,
    activeColor: Color,
    bufferedColor: Color,
    trackColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trackHeight: Dp by animateDpAsState(
        targetValue = if (isDragging) 11.dp else 7.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "clean_seek_h"
    )
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val shownValue = value.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(28.dp)
            .semantics { contentDescription = "Playback seek bar" }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val fraction = (offset.x / w).coerceIn(0f, 1f)
                    latestOnValueChange(fraction)
                    latestOnValueChangeFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        latestOnValueChange((offset.x / w).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        latestOnValueChange((change.position.x / w).coerceIn(0f, 1f))
                    },
                    onDragEnd = { latestOnValueChangeFinished() },
                    onDragCancel = { latestOnValueChangeFinished() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = radius
            )
            val bufW = (size.width * bufferedValue.coerceIn(0f, 1f))
            if (bufW > 0f) {
                drawRoundRect(
                    color = bufferedColor,
                    topLeft = Offset.Zero,
                    size = Size(bufW, size.height),
                    cornerRadius = radius
                )
            }
            val fillW = (size.width * shownValue.coerceIn(0f, 1f))
            if (fillW > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW.coerceAtLeast(size.height), size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}
