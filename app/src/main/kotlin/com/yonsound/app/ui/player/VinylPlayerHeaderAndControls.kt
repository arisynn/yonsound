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
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onAddToPlaylist: () -> Unit = {},
    onShowTrackInfo: () -> Unit = {},
    onShareTrack: (() -> Unit)? = null,
    onOpenSession: (() -> Unit)? = null,
    isSessionActive: Boolean = false,
    onArtistTap: (String, String?) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var menuExpanded by remember { mutableStateOf(false) }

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
                    .padding(end = 14.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left edge-hugging curved Blue Mist pill tab (matching playingscreen.jpg)
                val closeTopInteraction = remember { MutableInteractionSource() }
                val tabPillShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
                Box(
                    modifier = Modifier
                        .pressBounceScale(closeTopInteraction, pressedScale = 0.92f)
                        .clip(tabPillShape)
                        .background(colors.pillBg)
                        .clickable(
                            interactionSource = closeTopInteraction,
                            indication = null,
                            role = Role.Button
                        ) {
                            if (activePanel != NowPlayingPanel.NONE) onCollapsePanel()
                            else onClose()
                        }
                        .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .shadow(
                                elevation = 6.dp,
                                shape = CircleShape,
                                ambientColor = colors.accent.copy(alpha = 0.35f),
                                spotColor = colors.accent.copy(alpha = 0.35f)
                            )
                            .clip(CircleShape)
                            .background(colors.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.MusicNote,
                            active = true,
                            contentDescription = strings.close,
                            interactionSource = closeTopInteraction,
                            tint = colors.onAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Centered airy context title (e.g. "Favorite music" / Playlist / Radio)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = playbackContextLabel.ifBlank { strings.nowPlaying },
                        style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    val metaBadge = buildString {
                        if (flags.playbackSpeed != 1.0f) append("${flags.playbackSpeed}x")
                        if (flags.sleepAtEndOfTrack) {
                            if (isNotEmpty()) append(" · ")
                            append(strings.endOfTrack)
                        } else if (flags.sleepTimerEndsAtEpochMs != null) {
                            if (isNotEmpty()) append(" · ")
                            append(strings.sleepTimer)
                        }
                    }
                    if (metaBadge.isNotEmpty()) {
                        Text(
                            text = metaBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right minimalist staggered 2-bar menu button (matching playingscreen.jpg)
                Box {
                    val menuInteraction = remember { MutableInteractionSource() }
                    val sleepActive = flags.sleepTimerEndsAtEpochMs != null || flags.sleepAtEndOfTrack
                    IconButton(
                        onClick = { menuExpanded = true },
                        interactionSource = menuInteraction,
                        modifier = Modifier
                            .size(44.dp)
                            .pressBounceScale(menuInteraction, pressedScale = 0.88f)
                    ) {
                        val barColor = if (isAudioControlsOpen || sleepActive || isSessionActive) {
                            colors.accent
                        } else {
                            colors.textPrimary
                        }
                        Canvas(modifier = Modifier.size(22.dp)) {
                            val strokeH = 3.1.dp.toPx()
                            val corner = CornerRadius(strokeH / 2f, strokeH / 2f)
                            // Shorter upper bar + longer lower bar (exact playingscreen.jpg glyph)
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(0f, size.height * 0.28f),
                                size = Size(size.width * 0.62f, strokeH),
                                cornerRadius = corner
                            )
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(0f, size.height * 0.62f),
                                size = Size(size.width, strokeH),
                                cornerRadius = corner
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(strings.audioControls) },
                            leadingIcon = {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.AudioControls,
                                    active = isAudioControlsOpen,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenAudioControls()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.sleepTimer) },
                            leadingIcon = {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.SleepTimer,
                                    active = sleepActive,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenSleepTimer()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.addToPlaylist) },
                            leadingIcon = {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.PlaylistAdd,
                                    active = false,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        if (onOpenSession != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (isSessionActive) {
                                            strings.t("Sesi (Aktif)", "Session (Active)")
                                        } else {
                                            strings.t("Sesi Dengar Bareng", "Listen Together")
                                        }
                                    )
                                },
                                leadingIcon = {
                                    AnimatedDualStateIcon(
                                        icon = YonsoundIcons.Dual.Session,
                                        active = isSessionActive,
                                        contentDescription = null,
                                        tint = if (isSessionActive) colors.accent else colors.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onOpenSession()
                                }
                            )
                        }
                        if (onShareTrack != null) {
                            DropdownMenuItem(
                                text = { Text(strings.share) },
                                leadingIcon = {
                                    AnimatedDualStateIcon(
                                        icon = YonsoundIcons.Dual.Share,
                                        active = false,
                                        contentDescription = null,
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onShareTrack()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(strings.t("Info Lagu", "Track Info")) },
                            leadingIcon = {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.Info,
                                    active = false,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onShowTrackInfo()
                            }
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
    onCycleRepeat: () -> Unit,
    onOpenAudioControls: () -> Unit = {}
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
            .padding(horizontal = contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Centered modern tracked title & Artist - Album subtitle (matching playingscreen.jpg)
        AnimatedContent(
            targetState = Triple(track.title, track.artist, track.album),
            transitionSpec = { YonsoundMotion.directionalSlideTransition(forward = trackNavForward) },
            label = "meta_switch"
        ) { (title, artist, album) ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title.uppercase(),
                    style = (if (shortScreen) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleLarge).copy(letterSpacing = 1.6.sp),
                    fontWeight = FontWeight.Medium,
                    color = lerp(colors.textPrimary, Color(0xFF777D84), ambientProgress),
                    maxLines = if (widePlayer) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(5.dp))
                val mainArtistInteraction = remember { MutableInteractionSource() }
                val mainArtistPressed by mainArtistInteraction.collectIsPressedAsState()
                val artistBaseColor = lerp(colors.textSecondary, Color(0xFF62686F), ambientProgress)
                val subtitleLine = remember(artist, album) {
                    val cleanAlbum = album?.trim()?.takeIf { it.isNotBlank() && !it.equals(artist, ignoreCase = true) }
                    if (cleanAlbum != null && artist.isNotBlank()) "$artist · $cleanAlbum" else artist
                }
                Text(
                    text = subtitleLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = artistBaseColor.copy(
                        alpha = artistBaseColor.alpha * if (mainArtistPressed) 0.58f else 1f
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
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

        Spacer(Modifier.height(if (shortScreen) 8.dp else 16.dp))

        val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
        val safeDurationMs = if (effectiveDurationMs > 0L) effectiveDurationMs else duration.coerceAtLeast(1L)
        SweepingWaveSeekBar(
            value = currentSlider,
            bufferedValue = bufferedSlider,
            activeColor = colors.accent,
            trackColor = colors.waveTrack,
            bufferedColor = colors.accent.copy(alpha = 0.30f),
            thumbInnerColor = colors.bgTop,
            modifier = controlsFade,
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

        Spacer(Modifier.height(if (shortScreen) 10.dp else 18.dp))

        // Spacious 5-icon transport row matching playingscreen.jpg:
        // [Repeat]   [Prev]   ( Large Soft-Halo Circular Blue Mist Play/Pause )   [Next]   [Equalizer Bars]
        Row(
            modifier = controlsFade
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val repeatInteraction = remember { MutableInteractionSource() }
            val prevInteraction = remember { MutableInteractionSource() }
            val playInteraction = remember { MutableInteractionSource() }
            val nextInteraction = remember { MutableInteractionSource() }
            val eqInteraction = remember { MutableInteractionSource() }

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
                    modifier = Modifier.size(30.dp)
                )
            }
            val playSize = if (shortScreen) 60.dp else 72.dp
            Box(contentAlignment = Alignment.Center) {
                // Soft diffused Blue Mist halo glow behind circular Play button (matching playingscreen.jpg)
                Box(
                    modifier = Modifier
                        .size(playSize + 18.dp)
                        .offset(y = 6.dp)
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    colors.accent.copy(alpha = if (isDark) 0.42f else 0.34f),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )
                FilledIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPlayPauseTap()
                    },
                    interactionSource = playInteraction,
                    modifier = Modifier
                        .size(playSize)
                        .pressBounceScale(playInteraction, pressedScale = 0.92f)
                        .shadow(
                            elevation = playShadowElevation,
                            shape = CircleShape,
                            ambientColor = colors.accent.copy(alpha = 0.48f),
                            spotColor = colors.accent.copy(alpha = 0.48f)
                        ),
                    shape = CircleShape,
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
                            modifier = Modifier.size(32.dp)
                        )
                    }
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
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(
                onClick = onOpenAudioControls,
                interactionSource = eqInteraction,
                modifier = Modifier.pressBounceScale(eqInteraction, pressedScale = 0.90f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Equalizer,
                    active = flags.eqPreset != com.yonsound.engine.api.EqPreset.FLAT,
                    interactionSource = eqInteraction,
                    contentDescription = strings.audioControls,
                    tint = if (flags.eqPreset != com.yonsound.engine.api.EqPreset.FLAT) colors.accent else colors.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
