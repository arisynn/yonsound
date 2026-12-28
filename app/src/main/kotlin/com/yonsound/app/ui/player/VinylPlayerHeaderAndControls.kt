/**
 * Header morph bar, quick action pill row, and transport controls for [VinylNowPlayingScreen].
 *
 * Role: Renders [VinylPlayerTopHeader] (full header <-> compact mini-header when panel scrolled),
 * [VinylPlayerActionPills] (Like / Lyrics / Save / Session), and [VinylPlayerTransportSection]
 * (track title/artist animation, wavy seek slider, and morphing play/skip/repeat row).
 */
package com.yonsound.app.ui.player

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem

@Composable
internal fun VinylPlayerTopHeader(
    compactHeader: Boolean,
    activePanel: NowPlayingPanel,
    track: TrackItem,
    flags: EngineFlags,
    playbackContextLabel: String,
    isPlaying: Boolean,
    isAudioControlsOpen: Boolean,
    colors: BlueMistPlayerColors,
    modifier: Modifier = Modifier,
    onCollapsePanel: () -> Unit,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit,
    onArtistTap: (String, String?) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    AnimatedContent(
        targetState = compactHeader,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
        label = "top_header_morph"
    ) { compact ->
        if (!compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val closeTopInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        if (activePanel != NowPlayingPanel.NONE) onCollapsePanel()
                        else onClose()
                    },
                    interactionSource = closeTopInteraction,
                    modifier = Modifier.pressBounceScale(closeTopInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.ChevronDown,
                        contentDescription = strings.close,
                        interactionSource = closeTopInteraction,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        strings.nowPlaying,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = buildString {
                        append(playbackContextLabel)
                        if (flags.playbackSpeed != 1.0f) {
                            if (isNotEmpty()) append(" · ")
                            append("${flags.playbackSpeed}x")
                        }
                        if (flags.sleepAtEndOfTrack) {
                            if (isNotEmpty()) append(" · ")
                            append(strings.endOfTrack)
                        } else if (flags.sleepTimerEndsAtEpochMs != null) {
                            if (isNotEmpty()) append(" · ")
                            append(strings.sleepTimer)
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val timerTopInteraction = remember { MutableInteractionSource() }
                    val audioTopInteraction = remember { MutableInteractionSource() }
                    val sleepActive = flags.sleepTimerEndsAtEpochMs != null || flags.sleepAtEndOfTrack
                    IconButton(
                        onClick = onOpenSleepTimer,
                        interactionSource = timerTopInteraction,
                        modifier = Modifier.pressBounceScale(timerTopInteraction, pressedScale = 0.88f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.SleepTimer,
                            active = sleepActive,
                            interactionSource = timerTopInteraction,
                            contentDescription = strings.sleepTimer,
                            tint = if (sleepActive) colors.accent else colors.textPrimary
                        )
                    }
                    IconButton(
                        onClick = onOpenAudioControls,
                        interactionSource = audioTopInteraction,
                        modifier = Modifier.pressBounceScale(audioTopInteraction, pressedScale = 0.88f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.AudioControls,
                            active = isAudioControlsOpen,
                            interactionSource = audioTopInteraction,
                            contentDescription = strings.audioControls,
                            tint = if (isAudioControlsOpen) colors.accent else colors.textPrimary
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TrackArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.size(40.dp),
                    cornerRadius = 8.dp
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCollapsePanel() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val miniArtistInteraction = remember { MutableInteractionSource() }
                    val miniArtistPressed by miniArtistInteraction.collectIsPressedAsState()
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary.copy(alpha = if (miniArtistPressed) 0.58f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                enabled = track.artist.isNotBlank(),
                                interactionSource = miniArtistInteraction,
                                indication = null,
                                role = Role.Button
                            ) {
                                onArtistTap(track.artist, track.thumbnailUrl)
                            }
                    )
                }
                val compactPlayInteraction = remember { MutableInteractionSource() }
                val compactCloseInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onTogglePlay,
                    interactionSource = compactPlayInteraction,
                    modifier = Modifier.pressBounceScale(compactPlayInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = if (isPlaying) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                        active = isPlaying,
                        interactionSource = compactPlayInteraction,
                        contentDescription = if (isPlaying) strings.pause else strings.play,
                        tint = colors.textPrimary
                    )
                }
                IconButton(
                    onClick = onCollapsePanel,
                    interactionSource = compactCloseInteraction,
                    modifier = Modifier.pressBounceScale(compactCloseInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.ChevronDown,
                        interactionSource = compactCloseInteraction,
                        contentDescription = strings.back,
                        tint = colors.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
internal fun VinylPlayerActionPills(
    activePanel: NowPlayingPanel,
    widePlayer: Boolean,
    shortScreen: Boolean,
    isLiked: Boolean,
    likeScale: Float,
    infoSelected: Boolean,
    colors: BlueMistPlayerColors,
    controlsFade: Modifier,
    onToggleLike: () -> Unit,
    onToggleLyricsPanel: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowTrackInfo: () -> Unit = {},
    onShareTrack: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    AnimatedVisibility(
        visible = activePanel == NowPlayingPanel.NONE,
        modifier = controlsFade
    ) {
        val metrics = LocalYonsoundMetrics.current
        val actionDensity = LocalDensity.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (widePlayer) 8.dp else 0.dp,
                    vertical = if (shortScreen || widePlayer) 4.dp else 10.dp
                )
        ) {
            val showActionLabels = maxWidth >= 332.dp &&
                actionDensity.fontScale <= 1.2f &&
                !metrics.isCompactHeight &&
                !widePlayer
            val itemGap = if (showActionLabels) 6.dp else 8.dp
            val tightLabelPad = maxWidth < 372.dp
            ProvideClampedFontScale(1.12f) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(itemGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionPillButton(
                        label = strings.liked,
                        accessibleLabel = strings.liked,
                        showLabel = showActionLabels,
                        tightHorizontalPadding = tightLabelPad,
                        selected = isLiked,
                        pillBg = colors.pillBg,
                        activeBg = colors.accent.copy(alpha = 0.22f),
                        contentColor = if (isLiked) colors.accent else colors.textPrimary,
                        modifier = Modifier.weight(1f),
                        icon = { src ->
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Favorite,
                                active = isLiked,
                                interactionSource = src,
                                contentDescription = if (showActionLabels) null else strings.liked,
                                tint = if (isLiked) colors.accent else colors.textPrimary,
                                modifier = Modifier
                                    .size(if (showActionLabels) 16.dp else 18.dp)
                                    .scale(likeScale)
                            )
                        },
                        onClick = onToggleLike
                    )
                    ActionPillButton(
                        label = strings.lyrics,
                        accessibleLabel = strings.lyrics,
                        showLabel = showActionLabels,
                        tightHorizontalPadding = tightLabelPad,
                        selected = activePanel == NowPlayingPanel.LYRICS,
                        pillBg = colors.pillBg,
                        activeBg = colors.accent,
                        contentColor = if (activePanel == NowPlayingPanel.LYRICS) colors.onAccent else colors.textPrimary,
                        modifier = Modifier.weight(1f),
                        icon = { src ->
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Lyrics,
                                active = activePanel == NowPlayingPanel.LYRICS,
                                interactionSource = src,
                                contentDescription = if (showActionLabels) null else strings.lyrics,
                                tint = if (activePanel == NowPlayingPanel.LYRICS) colors.onAccent else colors.textPrimary,
                                modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                            )
                        },
                        onClick = onToggleLyricsPanel
                    )
                    ActionPillButton(
                        label = strings.save,
                        accessibleLabel = strings.save,
                        showLabel = showActionLabels,
                        tightHorizontalPadding = tightLabelPad,
                        selected = false,
                        pillBg = colors.pillBg,
                        activeBg = colors.accent,
                        contentColor = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                        icon = { src ->
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.PlaylistAdd,
                                active = false,
                                interactionSource = src,
                                contentDescription = if (showActionLabels) null else strings.save,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                            )
                        },
                        onClick = onAddToPlaylist
                    )
                    if (onShareTrack != null) {
                        ActionPillButton(
                            label = strings.share,
                            accessibleLabel = strings.share,
                            showLabel = showActionLabels,
                            tightHorizontalPadding = tightLabelPad,
                            selected = false,
                            pillBg = colors.pillBg,
                            activeBg = colors.accent.copy(alpha = 0.22f),
                            contentColor = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                            icon = { src ->
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Share,
                                    active = false,
                                    interactionSource = src,
                                    contentDescription = if (showActionLabels) null else strings.share,
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                                )
                            },
                            onClick = onShareTrack
                        )
                    } else {
                        ActionPillButton(
                            label = strings.t("Info", "Info"),
                            accessibleLabel = strings.t("Info Lagu", "Track Info"),
                            showLabel = showActionLabels,
                            tightHorizontalPadding = tightLabelPad,
                            selected = infoSelected,
                            pillBg = colors.pillBg,
                            activeBg = colors.accent.copy(alpha = 0.22f),
                            contentColor = if (infoSelected) colors.accent else colors.textPrimary,
                            modifier = Modifier.weight(1f),
                            icon = { src ->
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Info,
                                    active = infoSelected,
                                    interactionSource = src,
                                    contentDescription = if (showActionLabels) null else strings.t("Info", "Info"),
                                    tint = if (infoSelected) colors.accent else colors.textPrimary,
                                    modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                                )
                            },
                            onClick = onShowTrackInfo
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VinylPlayerTransportSection(
    track: TrackItem,
    playback: PlaybackState,
    flags: EngineFlags,
    isDark: Boolean,
    isPlaying: Boolean,
    visualPlaying: Boolean,
    animEnabled: Boolean,
    ambientVisible: Boolean,
    ambientProgress: Float,
    shortScreen: Boolean,
    widePlayer: Boolean,
    activePanel: NowPlayingPanel,
    contentPadding: Dp,
    trackNavForward: Boolean,
    draggingSeek: Boolean,
    dragPos: Float,
    currentSlider: Float,
    bufferedSlider: Float,
    duration: Long,
    colors: BlueMistPlayerColors,
    controlsFade: Modifier,
    actionPillsSlot: @Composable () -> Unit,
    onArtistTap: (String, String?) -> Unit,
    onSeekDragChange: (Float) -> Unit,
    onSeekCommit: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPreviousClick: () -> Unit,
    onPlayPauseTap: () -> Unit,
    onNextClick: () -> Unit,
    onCycleRepeat: () -> Unit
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
        mutableStateOf(uiPrefs.getBoolean("show_remaining_time", false))
    }
    val nextBumpOffsetPx = remember { Animatable(0f) }
    val isAtHardQueueEnd = flags.repeatMode == RepeatMode.OFF &&
        !flags.autoplayEnabled &&
        playback.queue.isNotEmpty() &&
        playback.currentIndex >= playback.queue.lastIndex

    val playCorner by animateDpAsState(
        targetValue = if (visualPlaying) 22.dp else 36.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "play_morph"
    )
    val playShadowElevation by animateDpAsState(
        targetValue = if (visualPlaying) 14.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "play_shadow"
    )
    val shuffleTint by animateColorAsState(
        targetValue = if (flags.isShuffleEnabled) colors.accent else colors.textSecondary,
        animationSpec = tween(220),
        label = "shuffle_tint"
    )
    val shuffleScale by animateFloatAsState(
        targetValue = if (flags.isShuffleEnabled) 1.10f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "shuffle_scale"
    )
    val repeatTint by animateColorAsState(
        targetValue = if (flags.repeatMode != RepeatMode.OFF) colors.accent else colors.textSecondary,
        animationSpec = tween(220),
        label = "repeat_tint"
    )
    val repeatScale by animateFloatAsState(
        targetValue = if (flags.repeatMode != RepeatMode.OFF) 1.10f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "repeat_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = contentPadding)
    ) {
        AnimatedContent(
            targetState = track.title to track.artist,
            transitionSpec = { YonsoundMotion.directionalSlideTransition(forward = trackNavForward) },
            label = "meta_switch"
        ) { (title, artist) ->
            Column {
                Text(
                    text = title,
                    style = if (shortScreen) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = lerp(colors.textPrimary, Color(0xFF777D84), ambientProgress),
                    maxLines = if (widePlayer) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val mainArtistInteraction = remember { MutableInteractionSource() }
                val mainArtistPressed by mainArtistInteraction.collectIsPressedAsState()
                val artistBaseColor = lerp(colors.textSecondary, Color(0xFF62686F), ambientProgress)
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = artistBaseColor.copy(
                        alpha = artistBaseColor.alpha * if (mainArtistPressed) 0.58f else 1f
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            enabled = !ambientVisible && artist.isNotBlank(),
                            interactionSource = mainArtistInteraction,
                            indication = null,
                            role = Role.Button
                        ) {
                            onArtistTap(artist, track.thumbnailUrl)
                        }
                )
            }
        }

        if (!widePlayer) actionPillsSlot()

        if (activePanel != NowPlayingPanel.NONE) {
            Spacer(Modifier.height(6.dp))
        }

        val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
        val safeDurationMs = if (effectiveDurationMs > 0L) effectiveDurationMs else duration.coerceAtLeast(1L)
        WavyPlaybackSlider(
            value = currentSlider,
            bufferedValue = bufferedSlider,
            isPlaying = isPlaying && !draggingSeek && !ambientVisible,
            activeColor = colors.accent,
            trackColor = colors.waveTrack,
            bufferedColor = colors.accent.copy(alpha = 0.30f),
            modifier = controlsFade,
            durationMs = safeDurationMs,
            onValueChange = onSeekDragChange,
            onValueChangeFinished = onSeekCommit
        )
        Row(
            modifier = controlsFade.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val displayedPosMs = if (draggingSeek) (dragPos * safeDurationMs).toLong() else playback.positionMs
            val remainingMs = (effectiveDurationMs - displayedPosMs).coerceAtLeast(0L)
            Text(
                formatDuration(displayedPosMs),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            AnimatedVisibility(
                visible = flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(180)),
                exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f, animationSpec = tween(150))
            ) {
                Text(
                    strings.t("Memuat…", "Loading…"),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent
                )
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

        Spacer(Modifier.height(if (shortScreen) 4.dp else 10.dp))

        Row(
            modifier = controlsFade
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val shuffleInteraction = remember { MutableInteractionSource() }
            val prevInteraction = remember { MutableInteractionSource() }
            val playInteraction = remember { MutableInteractionSource() }
            val nextInteraction = remember { MutableInteractionSource() }
            val repeatInteraction = remember { MutableInteractionSource() }

            IconButton(
                onClick = onToggleShuffle,
                interactionSource = shuffleInteraction,
                modifier = Modifier.pressBounceScale(shuffleInteraction, pressedScale = 0.90f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Shuffle,
                    active = flags.isShuffleEnabled,
                    interactionSource = shuffleInteraction,
                    contentDescription = strings.shuffle,
                    tint = shuffleTint,
                    modifier = Modifier.scale(shuffleScale)
                )
            }
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreviousClick()
                },
                interactionSource = prevInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressBounceScale(prevInteraction, pressedScale = 0.90f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.SkipPrevious,
                    interactionSource = prevInteraction,
                    contentDescription = strings.t("Sebelumnya", "Previous"),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(32.dp)
                )
            }
            FilledIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPlayPauseTap()
                },
                interactionSource = playInteraction,
                modifier = Modifier
                    .size(if (shortScreen) 54.dp else 68.dp)
                    .pressBounceScale(playInteraction, pressedScale = 0.92f)
                    .shadow(
                        elevation = playShadowElevation,
                        shape = RoundedCornerShape(playCorner),
                        ambientColor = colors.accent.copy(alpha = 0.45f),
                        spotColor = colors.accent.copy(alpha = 0.45f)
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (isDark) 0.34f else 0.72f),
                                Color.Transparent
                            )
                        ),
                        shape = RoundedCornerShape(playCorner)
                    ),
                shape = RoundedCornerShape(playCorner),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent
                )
            ) {
                AnimatedContent(
                    targetState = visualPlaying,
                    transitionSpec = {
                        if (!animEnabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(tween(150)) + scaleIn(tween(170, easing = YonsoundMotion.EmphasizedDecelerate), initialScale = 0.72f)) togetherWith
                                (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.72f))
                        }
                    },
                    label = "main_play_icon"
                ) { activelyPlaying ->
                    AnimatedDualStateIcon(
                        icon = if (activelyPlaying) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                        active = true,
                        contentDescription = if (activelyPlaying) strings.pause else strings.play,
                        tint = colors.onAccent,
                        modifier = Modifier.size(34.dp)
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
                    .size(48.dp)
                    .offset { IntOffset(nextBumpOffsetPx.value.roundToInt(), 0) }
                    .pressBounceScale(nextInteraction, pressedScale = 0.90f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.SkipNext,
                    interactionSource = nextInteraction,
                    contentDescription = strings.t("Berikutnya", "Next"),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(32.dp)
                )
            }
            IconButton(
                onClick = onCycleRepeat,
                interactionSource = repeatInteraction,
                modifier = Modifier.pressBounceScale(repeatInteraction, pressedScale = 0.90f)
            ) {
                AnimatedContent(
                    targetState = flags.repeatMode,
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.82f)) togetherWith
                            (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.82f))
                    },
                    label = "repeat_mode_icon"
                ) { mode ->
                    PressableDualStateIcon(
                        icon = if (mode == RepeatMode.ONE) YonsoundIcons.Dual.RepeatOne else YonsoundIcons.Dual.Repeat,
                        active = mode != RepeatMode.OFF,
                        interactionSource = repeatInteraction,
                        contentDescription = strings.t("Ulangi", "Repeat"),
                        tint = repeatTint,
                        modifier = Modifier.scale(repeatScale)
                    )
                }
            }
        }
    }
}
