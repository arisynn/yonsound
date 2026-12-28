/**
 * Full-screen vinyl Now Playing experience for YonSound.
 *
 * Role: Orchestrates [VinylNowPlayingScreen], coordinating per-track lyrics/touchdown state,
 * 8-second Ambient (AOD) idle dim mode, nested-scroll header collapsing, Blue Mist refraction backdrop,
 * turntable/transport responsive layout, and seamless bottom dock hosting [VinylQueuePanel],
 * [SeamlessLyricsPanel], [SelectLyricLinesOverlay], and [ShareLyricCardOverlay].
 *
 * Invariant: Keeps the `190L` ms stylus-touchdown play trigger intact when resuming from PAUSED.
 */
@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.yonsound.app.ui.player

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.mistCanvasBackground
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun VinylNowPlayingScreen(
    track: TrackItem,
    playback: PlaybackState,
    flags: EngineFlags,
    isDark: Boolean,
    isLiked: Boolean,
    allowAmbient: Boolean,
    isAudioControlsOpen: Boolean = false,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenAudioControls: () -> Unit,
    onPlayQueueRow: (String) -> Unit,
    onMoveQueueRow: (String, String) -> Unit = { _, _ -> },
    onRemoveQueueRow: (String) -> Unit,
    onPlayNextInQueue: (TrackItem) -> Unit = {},
    onAddToPlaylistTrack: (TrackItem) -> Unit = { onAddToPlaylist() },
    onOpenArtist: (String, String?) -> Unit = { _, _ -> },
    onToggleAutoplay: (Boolean) -> Unit,
    onSelectMood: (RadioMood) -> Unit,
    onSelectQueueMoodChip: (QueueMoodChip) -> Unit = {},
    onClearQueue: () -> Unit,
    onShowTrackInfo: ((TrackItem) -> Unit)? = null,
    onUndoRemoveFromQueue: (String) -> Unit = {},
    onSaveQueueToPlaylist: (() -> Unit)? = null,
    onOpenSession: () -> Unit = {},
    isSessionActive: Boolean = false,
    onRefreshStream: (() -> Unit)? = null,
    onShareTrack: (() -> Unit)? = null,
    streamRouteOptions: List<StreamRouteOption> = emptyList(),
    isProbingStreamRoutes: Boolean = false,
    onLoadStreamRoutes: ((Boolean) -> Unit)? = null,
    onSelectStreamRoute: ((String) -> Unit)? = null,
    onOpenLogin: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var localInfoTrack by remember { mutableStateOf<TrackItem?>(null) }
    var artistPickerRequest by remember { mutableStateOf<Pair<List<String>, String?>?>(null) }
    val handleShowTrackInfo: (TrackItem) -> Unit = { target ->
        if (onShowTrackInfo != null) onShowTrackInfo(target) else localInfoTrack = target
    }
    val handleArtistTap: (String, String?) -> Unit = { rawArtist, thumb ->
        val artists = splitArtistNames(rawArtist)
        when {
            artists.size > 1 -> artistPickerRequest = artists to thumb
            artists.size == 1 -> onOpenArtist(artists.first(), thumb)
            rawArtist.isNotBlank() -> onOpenArtist(rawArtist.trim(), thumb)
        }
    }

    val colors = remember(isDark) { blueMistPlayerColors(isDark) }
    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val isBuffering = flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING
    var activePanel by remember { mutableStateOf(NowPlayingPanel.NONE) }
    var trackNavForward by remember { mutableStateOf(true) }
    val dismissDragY = remember { Animatable(0f) }
    val animEnabled = remember { areSystemAnimatorsEnabled() }

    // Synchronized stylus-touchdown play trigger when manually resuming from PAUSED inside the player
    var pendingTouchdownPlay by remember(track.id) { mutableStateOf(false) }
    var touchdownPlayJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(playback.status, track.id) {
        if (playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.BUFFERING) {
            pendingTouchdownPlay = false
        }
    }
    val visualPlaying = isPlaying || pendingTouchdownPlay
    val handlePlayPauseTap: () -> Unit = {
        if (pendingTouchdownPlay) {
            touchdownPlayJob?.cancel()
            touchdownPlayJob = null
            pendingTouchdownPlay = false
        } else if (playback.status == PlaybackStatus.PAUSED && animEnabled && activePanel == NowPlayingPanel.NONE) {
            pendingTouchdownPlay = true
            touchdownPlayJob?.cancel()
            touchdownPlayJob = scope.launch {
                // Trigger audio right as the tonearm stylus lands on the vinyl groove (~190ms)
                delay(190L)
                onTogglePlay()
                delay(180L)
                pendingTouchdownPlay = false
            }
        } else {
            onTogglePlay()
        }
    }

    // Lyrics state loaded lazily when Lyrics panel is opened (cached per track.id)
    var lyrics by remember(track.id) { mutableStateOf<TrackLyrics?>(null) }
    var lyricsLoading by remember(track.id) { mutableStateOf(false) }
    var lyricsFailed by remember(track.id) { mutableStateOf(false) }
    var lyricsAttempt by remember(track.id) { mutableIntStateOf(0) }

    LaunchedEffect(track.id, activePanel, lyricsAttempt) {
        if (activePanel == NowPlayingPanel.LYRICS && lyrics == null && !lyricsLoading) {
            lyricsLoading = true
            lyricsFailed = false
            try {
                lyrics = LyricsClient.find(track)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lyricsFailed = true
            } finally {
                lyricsLoading = false
            }
        }
    }

    // Share Lyrics flow state
    var showSelectLyrics by remember(track.id) { mutableStateOf(false) }
    var showShareCard by remember(track.id) { mutableStateOf(false) }
    val selectedLyricLines = remember(track.id) { mutableStateListOf<Int>() }
    var selectedSwatchIdx by remember { mutableIntStateOf(0) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isAmbientIdle by remember { mutableStateOf(false) }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val ambientAllowed = allowAmbient && lifecycleState == Lifecycle.State.RESUMED && isPlaying &&
        activePanel == NowPlayingPanel.NONE && !showSelectLyrics && !showShareCard
    val ambientVisible = ambientAllowed && isAmbientIdle
    val ambientProgress by animateFloatAsState(
        targetValue = if (ambientVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (ambientVisible) 300 else 160),
        label = "ambient"
    )

    fun wakePlayer() {
        isAmbientIdle = false
        interactionTick++
    }

    LaunchedEffect(interactionTick, ambientAllowed) {
        if (!ambientAllowed) {
            isAmbientIdle = false
            return@LaunchedEffect
        }
        delay(8_000L)
        isAmbientIdle = true
    }

    BackHandler(enabled = ambientVisible || showShareCard || showSelectLyrics || activePanel != NowPlayingPanel.NONE) {
        when {
            ambientVisible -> wakePlayer()
            showShareCard -> showShareCard = false
            showSelectLyrics -> showSelectLyrics = false
            activePanel != NowPlayingPanel.NONE -> activePanel = NowPlayingPanel.NONE
        }
    }

    val queueListState = rememberLazyListState()
    val lyricsListState = rememberLazyListState()
    val localDensity = LocalDensity.current
    val collapseHeadroomPx = with(localDensity) { 120.dp.toPx() }
    val enterMiniOffsetPx = with(localDensity) { 48.dp.toPx() }.roundToInt().coerceAtLeast(96)
    val exitMiniOffsetPx = with(localDensity) { 10.dp.toPx() }.roundToInt().coerceAtMost(28)
    var isMiniHeader by remember { mutableStateOf(false) }
    var lastHeaderToggleAtMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(activePanel) {
        isMiniHeader = false
        lastHeaderToggleAtMs = 0L
        if (activePanel == NowPlayingPanel.QUEUE) {
            queueListState.scrollToItem(0)
        }
    }

    LaunchedEffect(activePanel, playback.queue.size) {
        if (activePanel == NowPlayingPanel.NONE || (activePanel == NowPlayingPanel.QUEUE && playback.queue.size <= 3)) {
            isMiniHeader = false
            lastHeaderToggleAtMs = SystemClock.uptimeMillis()
        }
    }

    LaunchedEffect(activePanel, queueListState.isScrollInProgress, lyricsListState.isScrollInProgress) {
        val activeState = when (activePanel) {
            NowPlayingPanel.QUEUE -> queueListState
            NowPlayingPanel.LYRICS -> lyricsListState
            NowPlayingPanel.NONE -> null
        } ?: return@LaunchedEffect
        if (!activeState.isScrollInProgress && isMiniHeader) {
            val now = SystemClock.uptimeMillis()
            if (activeState.firstVisibleItemIndex == 0 &&
                activeState.firstVisibleItemScrollOffset <= exitMiniOffsetPx &&
                now - lastHeaderToggleAtMs >= 300L
            ) {
                isMiniHeader = false
                lastHeaderToggleAtMs = now
            }
        }
    }

    val queueHeaderNestedScroll = rememberPanelHeaderNestedScroll(
        listState = queueListState,
        minIndexToCollapse = 0,
        collapseHeadroomPx = collapseHeadroomPx,
        enterMiniOffsetPx = enterMiniOffsetPx,
        exitMiniOffsetPx = exitMiniOffsetPx,
        isMiniHeaderProvider = { isMiniHeader },
        lastToggleAtProvider = { lastHeaderToggleAtMs },
        onSetMiniHeader = { mini, now ->
            isMiniHeader = mini
            lastHeaderToggleAtMs = now
        }
    )

    val lyricsHeaderNestedScroll = rememberPanelHeaderNestedScroll(
        listState = lyricsListState,
        minIndexToCollapse = 1,
        collapseHeadroomPx = collapseHeadroomPx,
        enterMiniOffsetPx = enterMiniOffsetPx,
        exitMiniOffsetPx = exitMiniOffsetPx,
        isMiniHeaderProvider = { isMiniHeader },
        lastToggleAtProvider = { lastHeaderToggleAtMs },
        onSetMiniHeader = { mini, now ->
            isMiniHeader = mini
            lastHeaderToggleAtMs = now
        }
    )

    val playbackContextLabel = remember(
        flags.playbackContextType,
        flags.playbackContextTitle,
        flags.isRadioContinuation,
        flags.radioMood,
        flags.isArtistQueue,
        track.id,
        track.artist,
        track.album,
        strings.isIndonesian
    ) {
        resolvePlaybackContextLabel(flags, track, strings)
    }

    // Seeking state
    var draggingSeek by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
    val duration = effectiveDurationMs.coerceAtLeast(1L)
    val currentSlider = if (draggingSeek) dragPos else (playback.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val bufferedSlider = (playback.bufferedPositionMs.toFloat() / duration.toFloat()).coerceIn(currentSlider, 1f)

    val likeScale by animateFloatAsState(
        targetValue = if (isLiked) 1.15f else 1.0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "like_pop"
    )

    val dismissProgress = (dismissDragY.value / 420f).coerceIn(0f, 1f)
    val playerCornerDp = (dismissProgress * 28f).dp
    val playerDragScale = 1f - dismissProgress * 0.055f
    val canSwipeDismiss = activePanel == NowPlayingPanel.NONE && !ambientVisible && !showSelectLyrics && !showShareCard

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dismissDragY.value
                scaleX = playerDragScale
                scaleY = playerDragScale
                shape = RoundedCornerShape(playerCornerDp)
                clip = dismissDragY.value > 1f
            },
        color = colors.bgBot
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .mistCanvasBackground(isDark = isDark)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            if (!isAmbientIdle) interactionTick++
                        }
                    }
                }
        ) {
            val playerInsets = WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
            val density = LocalDensity.current
            val availableHeight = with(density) {
                maxHeight - (playerInsets.getTop(density) + playerInsets.getBottom(density)).toDp()
            }
            val shortScreen = availableHeight < 590.dp
            val playerScroll = rememberScrollState()
            val panelOpen = activePanel != NowPlayingPanel.NONE
            val compactHeader = panelOpen && (shortScreen || isMiniHeader)
            val widePlayer = !panelOpen && maxWidth >= 580.dp &&
                (availableHeight < 520.dp || (maxWidth >= 740.dp && maxWidth > maxHeight))
            val scrollPlayer = !panelOpen && !widePlayer &&
                (availableHeight < 440.dp || (density.fontScale > 1.4f && availableHeight < 600.dp))
            val contentPadding = if (shortScreen || maxWidth < 340.dp) 16.dp else 22.dp

            LaunchedEffect(ambientVisible, scrollPlayer) {
                if (ambientVisible && scrollPlayer) playerScroll.scrollTo(0)
            }
            val controlsFade = Modifier.graphicsLayer { alpha = 1f - ambientProgress }

            VinylBackdropRefractionLayer(
                thumbnailUrl = track.thumbnailUrl,
                isDark = isDark,
                panelOpen = panelOpen,
                colors = colors,
                ambientProgress = ambientProgress,
                ambientContainerModifier = Modifier.matchParentSize()
            )

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (widePlayer) 960.dp else 656.dp)
                    .fillMaxSize()
                    // Keep the player geometry when the system bars hide and reappear.
                    .windowInsetsPadding(playerInsets)
                    .then(if (scrollPlayer) Modifier.verticalScroll(playerScroll) else Modifier)
                    .then(if (ambientVisible) Modifier.clearAndSetSemantics {} else Modifier)
            ) {
                val dismissHeaderModifier = if (canSwipeDismiss) {
                    Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                val next = (dismissDragY.value + dragAmount).coerceAtLeast(0f)
                                scope.launch { dismissDragY.snapTo(next) }
                            },
                            onDragEnd = {
                                if (dismissDragY.value > 150f) {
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
                } else Modifier

                val shareableTrackAction = if (!track.isLocal && !flags.activePlaybackIsLocal) onShareTrack else null
                VinylPlayerTopHeader(
                    compactHeader = compactHeader,
                    activePanel = activePanel,
                    track = track,
                    flags = flags,
                    playbackContextLabel = playbackContextLabel,
                    isPlaying = isPlaying,
                    isAudioControlsOpen = isAudioControlsOpen,
                    colors = colors,
                    modifier = controlsFade.then(dismissHeaderModifier),
                    onCollapsePanel = { activePanel = NowPlayingPanel.NONE },
                    onClose = onClose,
                    onTogglePlay = onTogglePlay,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenAudioControls = onOpenAudioControls,
                    onAddToPlaylist = onAddToPlaylist,
                    onShowTrackInfo = { handleShowTrackInfo(track) },
                    onShareTrack = shareableTrackAction,
                    onOpenSession = onOpenSession,
                    isSessionActive = isSessionActive,
                    onArtistTap = handleArtistTap
                )

                val turntable: @Composable (Modifier) -> Unit = { modifier ->
                    SleeveVinylHero(
                        track = track,
                        isPlaying = visualPlaying,
                        isBuffering = isBuffering,
                        isDark = isDark,
                        playbackSpeed = flags.playbackSpeed,
                        ambientProgress = ambientProgress,
                        modifier = modifier
                            .clipToBounds()
                            .padding(
                                horizontal = if (widePlayer) 8.dp else if (shortScreen) 10.dp else 14.dp,
                                vertical = if (widePlayer) 2.dp else if (shortScreen) 4.dp else 8.dp
                            )
                            .then(
                                if (canSwipeDismiss) {
                                    Modifier.pointerInput(track.id) {
                                        detectVerticalDragGestures(
                                            onVerticalDrag = { _, dragAmount ->
                                                val next = (dismissDragY.value + dragAmount).coerceAtLeast(0f)
                                                scope.launch { dismissDragY.snapTo(next) }
                                            },
                                            onDragEnd = {
                                                if (dismissDragY.value > 165f) {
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
                                } else Modifier
                            )
                            .graphicsLayer { alpha = 1f - 0.45f * ambientProgress },
                        onTapPlayPause = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            handlePlayPauseTap()
                        },
                        onSwipeNext = {
                            trackNavForward = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        onSwipePrevious = {
                            trackNavForward = false
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPrevious()
                        }
                    )
                }

                val actions: @Composable () -> Unit = {
                    VinylPlayerActionPills(
                        activePanel = activePanel,
                        widePlayer = widePlayer,
                        shortScreen = shortScreen,
                        isLiked = isLiked,
                        likeScale = likeScale,
                        infoSelected = localInfoTrack != null,
                        colors = colors,
                        controlsFade = controlsFade,
                        onToggleLike = onToggleLike,
                        onToggleLyricsPanel = {
                            activePanel = if (activePanel == NowPlayingPanel.LYRICS) NowPlayingPanel.NONE else NowPlayingPanel.LYRICS
                        },
                        onAddToPlaylist = onAddToPlaylist,
                        onShowTrackInfo = { handleShowTrackInfo(track) },
                        onShareTrack = shareableTrackAction
                    )
                }

                val transport: @Composable () -> Unit = {
                    VinylPlayerTransportSection(
                        track = track,
                        playback = playback,
                        flags = flags,
                        isDark = isDark,
                        isPlaying = isPlaying,
                        visualPlaying = visualPlaying,
                        animEnabled = animEnabled,
                        ambientVisible = ambientVisible,
                        ambientProgress = ambientProgress,
                        shortScreen = shortScreen,
                        widePlayer = widePlayer,
                        activePanel = activePanel,
                        contentPadding = contentPadding,
                        trackNavForward = trackNavForward,
                        draggingSeek = draggingSeek,
                        dragPos = dragPos,
                        currentSlider = currentSlider,
                        bufferedSlider = bufferedSlider,
                        duration = duration,
                        colors = colors,
                        controlsFade = controlsFade,
                        actionPillsSlot = actions,
                        onArtistTap = handleArtistTap,
                        onSeekDragChange = {
                            draggingSeek = true
                            dragPos = it
                        },
                        onSeekCommit = {
                            draggingSeek = false
                            onSeek((dragPos * duration).toLong())
                        },
                        onToggleShuffle = onToggleShuffle,
                        onPreviousClick = {
                            trackNavForward = false
                            onPrevious()
                        },
                        onPlayPauseTap = handlePlayPauseTap,
                        onNextClick = {
                            trackNavForward = true
                            onNext()
                        },
                        onCycleRepeat = onCycleRepeat,
                        onOpenAudioControls = onOpenAudioControls
                    )
                }

                var lastOpenPanel by remember { mutableStateOf(NowPlayingPanel.QUEUE) }
                LaunchedEffect(activePanel) {
                    if (activePanel != NowPlayingPanel.NONE) {
                        lastOpenPanel = activePanel
                    }
                }
                val panelExpansion by animateFloatAsState(
                    targetValue = if (!widePlayer && !scrollPlayer && panelOpen) 1f else 0f,
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "panel_expansion"
                )

                if (widePlayer) {
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            turntable(Modifier.fillMaxWidth().weight(1f))
                            actions()
                        }
                        Box(
                            modifier = Modifier.weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center
                        ) {
                            transport()
                        }
                    }
                } else {
                    if (scrollPlayer) {
                        AnimatedVisibility(
                            visible = !panelOpen,
                            enter = fadeIn(tween(240)) + expandVertically(tween(280, easing = FastOutSlowInEasing)),
                            exit = fadeOut(tween(180)) + shrinkVertically(tween(240, easing = FastOutSlowInEasing))
                        ) {
                            turntable(
                                Modifier
                                    .fillMaxWidth()
                                    .height((availableHeight * 0.65f).coerceIn(160.dp, 300.dp))
                            )
                        }
                    } else if (panelExpansion < 0.995f) {
                        val turntableWeight = (1f - panelExpansion).coerceAtLeast(0.001f)
                        val turntableAlpha = (1f - panelExpansion * 1.45f).coerceIn(0f, 1f)
                        val turntableScale = 0.88f + 0.12f * (1f - panelExpansion)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(turntableWeight)
                                .clipToBounds()
                                .graphicsLayer {
                                    alpha = turntableAlpha
                                    scaleX = turntableScale
                                    scaleY = turntableScale
                                }
                        ) {
                            turntable(Modifier.fillMaxSize())
                        }
                    }
                    AnimatedVisibility(
                        visible = !compactHeader,
                        enter = fadeIn(tween(220, delayMillis = 40)) + expandVertically(tween(280, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(160)) + shrinkVertically(tween(220, easing = FastOutSlowInEasing))
                    ) {
                        transport()
                    }
                }

                // SEAMLESS LIQUID GLASS BOTTOM DOCK (Queue peek + Expandable Queue / Lyrics)
                var dragAccum by remember { mutableFloatStateOf(0f) }
                val dockShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                val dockExpandedInColumn = !widePlayer && !scrollPlayer && panelExpansion > 0.005f
                val dockModifier = when {
                    dockExpandedInColumn -> {
                        Modifier
                            .weight(panelExpansion.coerceAtLeast(0.001f))
                            .liquidGlass(shape = dockShape, emphasized = true, borderWidth = 1.dp)
                    }
                    panelOpen -> {
                        Modifier.liquidGlass(shape = dockShape, emphasized = true, borderWidth = 1.dp)
                    }
                    else -> Modifier.clip(dockShape)
                }
                Column(
                    modifier = controlsFade
                        .fillMaxWidth()
                        .then(dockModifier)
                ) {
                    val handleInteraction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressBounceScale(handleInteraction, pressedScale = 0.985f)
                            .pointerInput(activePanel) {
                                detectVerticalDragGestures(
                                    onDragStart = { dragAccum = 0f },
                                    onVerticalDrag = { _, dragAmount -> dragAccum += dragAmount },
                                    onDragEnd = {
                                        if (dragAccum < -28f && activePanel == NowPlayingPanel.NONE) {
                                            activePanel = NowPlayingPanel.QUEUE
                                        } else if (dragAccum > 28f && activePanel != NowPlayingPanel.NONE) {
                                            activePanel = NowPlayingPanel.NONE
                                        }
                                        dragAccum = 0f
                                    }
                                )
                            }
                            .clickable(
                                indication = null,
                                interactionSource = handleInteraction
                            ) {
                                activePanel = if (activePanel == NowPlayingPanel.NONE) NowPlayingPanel.QUEUE else NowPlayingPanel.NONE
                            }
                            .heightIn(min = if (panelOpen) 26.dp else 44.dp)
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(colors.handleColor)
                        )
                        if (activePanel == NowPlayingPanel.NONE && panelExpansion < 0.15f) {
                            // Minimalist rounded Blue Mist bottom peek capsule (matching bottom peek of playingscreen.jpg)
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 24.dp, vertical = 2.dp)
                                    .clip(CircleShape)
                                    .background(colors.pillBg)
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                val likePeekInteraction = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .pressBounceScale(likePeekInteraction, pressedScale = 0.88f)
                                        .clickable(
                                            interactionSource = likePeekInteraction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = onToggleLike
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Favorite,
                                        active = isLiked,
                                        interactionSource = likePeekInteraction,
                                        contentDescription = strings.liked,
                                        tint = if (isLiked) colors.accent else colors.textSecondary,
                                        modifier = Modifier.size(18.dp).scale(likeScale)
                                    )
                                }

                                val lyricsPeekInteraction = remember { MutableInteractionSource() }
                                Row(
                                    modifier = Modifier
                                        .pressBounceScale(lyricsPeekInteraction, pressedScale = 0.92f)
                                        .clickable(
                                            interactionSource = lyricsPeekInteraction,
                                            indication = null,
                                            role = Role.Button
                                        ) {
                                            activePanel = NowPlayingPanel.LYRICS
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Lyrics,
                                        active = false,
                                        interactionSource = lyricsPeekInteraction,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.lyrics,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textSecondary
                                    )
                                }

                                val queuePeekInteraction = remember { MutableInteractionSource() }
                                Row(
                                    modifier = Modifier
                                        .pressBounceScale(queuePeekInteraction, pressedScale = 0.92f)
                                        .clickable(
                                            interactionSource = queuePeekInteraction,
                                            indication = null,
                                            role = Role.Button
                                        ) {
                                            activePanel = NowPlayingPanel.QUEUE
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.QueueMusic,
                                        active = false,
                                        interactionSource = queuePeekInteraction,
                                        contentDescription = null,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.queue,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textSecondary
                                    )
                                }

                                val shufflePeekInteraction = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .pressBounceScale(shufflePeekInteraction, pressedScale = 0.88f)
                                        .clickable(
                                            interactionSource = shufflePeekInteraction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = onToggleShuffle
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Shuffle,
                                        active = flags.isShuffleEnabled,
                                        interactionSource = shufflePeekInteraction,
                                        contentDescription = strings.shuffle,
                                        tint = if (flags.isShuffleEnabled) colors.accent else colors.textSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }

                    val displayedPanel = if (panelOpen) activePanel else lastOpenPanel
                    val showPanelContent = if (!widePlayer && !scrollPlayer) panelExpansion > 0.005f else panelOpen
                    if (showPanelContent) {
                        val panelContentAlpha = if (!widePlayer && !scrollPlayer) {
                            ((panelExpansion - 0.14f) / 0.86f).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        val panelContainerModifier = if (!widePlayer && !scrollPlayer) {
                            Modifier.weight(1f).fillMaxWidth()
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .height((availableHeight * 0.65f).coerceIn(220.dp, 420.dp))
                        }
                        Box(
                            modifier = panelContainerModifier
                                .clipToBounds()
                                .graphicsLayer { alpha = panelContentAlpha }
                        ) {
                            AnimatedContent(
                                targetState = displayedPanel,
                                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                                label = "dock_panel_content"
                            ) { panel ->
                                when (panel) {
                                    NowPlayingPanel.QUEUE -> {
                                        VinylQueuePanel(
                                            playback = playback,
                                            flags = flags,
                                            playbackContextLabel = playbackContextLabel,
                                            isPlaying = isPlaying,
                                            isDark = isDark,
                                            colors = colors,
                                            queueListState = queueListState,
                                            queueHeaderNestedScroll = queueHeaderNestedScroll,
                                            onToggleAutoplay = onToggleAutoplay,
                                            onClearQueue = onClearQueue,
                                            onSelectMood = onSelectMood,
                                            onSelectQueueMoodChip = onSelectQueueMoodChip,
                                            onPlayQueueRow = onPlayQueueRow,
                                            onMoveQueueRow = onMoveQueueRow,
                                            onRemoveQueueRow = onRemoveQueueRow,
                                            onPlayNextInQueue = onPlayNextInQueue,
                                            onAddToPlaylistTrack = onAddToPlaylistTrack,
                                            onOpenArtist = onOpenArtist,
                                            onShowTrackInfo = handleShowTrackInfo,
                                            onUndoRemoveFromQueue = onUndoRemoveFromQueue,
                                            onSaveQueueToPlaylist = onSaveQueueToPlaylist
                                        )
                                    }
                                    NowPlayingPanel.LYRICS -> {
                                        SeamlessLyricsPanel(
                                            trackId = track.id,
                                            lyrics = lyrics,
                                            loading = lyricsLoading,
                                            failed = lyricsFailed,
                                            positionMs = playback.positionMs,
                                            listState = lyricsListState,
                                            headerNestedScroll = lyricsHeaderNestedScroll,
                                            textPrimary = colors.textPrimary,
                                            textSecondary = colors.textSecondary,
                                            accent = colors.accent,
                                            bgBot = colors.bgBot,
                                            isDark = isDark,
                                            onRetry = { lyricsAttempt++ },
                                            onSeek = onSeek,
                                            onShareClick = {
                                                val rawLines = extractShareableLines(lyrics)
                                                if (rawLines.isNotEmpty()) {
                                                    selectedLyricLines.clear()
                                                    val activeIdx = lyrics?.activeLine(playback.positionMs)?.coerceIn(0, rawLines.lastIndex) ?: 0
                                                    selectedLyricLines.add(activeIdx)
                                                    if (activeIdx + 1 <= rawLines.lastIndex) selectedLyricLines.add(activeIdx + 1)
                                                    showSelectLyrics = true
                                                }
                                            }
                                        )
                                    }
                                    NowPlayingPanel.NONE -> Unit
                                }
                            }
                        }
                    }
                }
            }

            SelectLyricLinesOverlay(
                visible = showSelectLyrics,
                lyrics = lyrics,
                selectedLyricLines = selectedLyricLines,
                isDark = isDark,
                colors = colors,
                onClose = { showSelectLyrics = false },
                onNext = { showShareCard = true }
            )

            ShareLyricCardOverlay(
                visible = showShareCard,
                track = track,
                lyrics = lyrics,
                selectedLyricLines = selectedLyricLines,
                selectedSwatchIdx = selectedSwatchIdx,
                colors = colors,
                scope = scope,
                onSelectSwatch = { selectedSwatchIdx = it },
                onBack = { showShareCard = false },
                onDismissAll = {
                    showShareCard = false
                    showSelectLyrics = false
                }
            )

            if (ambientVisible) {
                AmbientWindowEffect()
                Box(
                    Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "${track.title}, ${track.artist}" }
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            onClickLabel = strings.back,
                            role = Role.Button,
                            onClick = ::wakePlayer
                        )
                )
            }

            localInfoTrack?.let { infoTrack ->
                val isCurrentTrack = infoTrack.id == track.id
                val infoIsLocal = if (isCurrentTrack) (flags.activePlaybackIsLocal || infoTrack.isLocal) else infoTrack.isLocal
                TrackInfoSheet(
                    track = infoTrack,
                    isLocal = infoIsLocal,
                    format = if (isCurrentTrack) (flags.activePlaybackFormat ?: infoTrack.audioFormat) else infoTrack.audioFormat,
                    bitrateKbps = if (isCurrentTrack) (flags.activePlaybackBitrateKbps ?: infoTrack.bitrateKbps) else infoTrack.bitrateKbps,
                    sampleRateHz = if (isCurrentTrack) (flags.activePlaybackSampleRateHz ?: infoTrack.sampleRateHz) else infoTrack.sampleRateHz,
                    streamSource = if (isCurrentTrack) {
                        if (infoIsLocal) "LOCAL" else flags.routeHealth.lastSuccessfulClient
                    } else if (infoIsLocal) "LOCAL" else null,
                    usedProxy = if (isCurrentTrack) flags.routeHealth.lastStreamUsedProxy else null,
                    onRefreshStream = if (isCurrentTrack && !infoIsLocal) onRefreshStream else null,
                    onShareTrack = if (isCurrentTrack) onShareTrack else null,
                    streamRouteOptions = if (isCurrentTrack && !infoIsLocal) streamRouteOptions else emptyList(),
                    isProbingStreamRoutes = if (isCurrentTrack && !infoIsLocal) isProbingStreamRoutes else false,
                    onLoadStreamRoutes = if (isCurrentTrack && !infoIsLocal) onLoadStreamRoutes else null,
                    onSelectStreamRoute = if (isCurrentTrack && !infoIsLocal) onSelectStreamRoute else null,
                    onOpenLogin = if (isCurrentTrack && !infoIsLocal) onOpenLogin else null,
                    onOpenArtist = { selectedArtist ->
                        localInfoTrack = null
                        handleArtistTap(selectedArtist, infoTrack.thumbnailUrl)
                    },
                    onDismiss = { localInfoTrack = null }
                )
            }

            artistPickerRequest?.let { (choices, thumb) ->
                ArtistPickerDialog(
                    artists = choices,
                    onSelectArtist = { chosen ->
                        artistPickerRequest = null
                        onOpenArtist(chosen, thumb)
                    },
                    onDismiss = { artistPickerRequest = null }
                )
            }
        }
    }
}

@Composable
private fun rememberPanelHeaderNestedScroll(
    listState: LazyListState,
    minIndexToCollapse: Int,
    collapseHeadroomPx: Float,
    enterMiniOffsetPx: Int,
    exitMiniOffsetPx: Int,
    isMiniHeaderProvider: () -> Boolean,
    lastToggleAtProvider: () -> Long,
    onSetMiniHeader: (Boolean, Long) -> Unit
): NestedScrollConnection = remember(listState, minIndexToCollapse, collapseHeadroomPx, enterMiniOffsetPx, exitMiniOffsetPx) {
    object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val now = SystemClock.uptimeMillis()
            if (now - lastToggleAtProvider() < 280L) return Offset.Zero
            val idx = listState.firstVisibleItemIndex
            val off = listState.firstVisibleItemScrollOffset
            val isMini = isMiniHeaderProvider()
            if (!isMini && available.y < -2f) {
                val passedEnter = idx > minIndexToCollapse || off > enterMiniOffsetPx
                val info = listState.layoutInfo
                val visible = info.visibleItemsInfo
                val hasHeadroom = if (visible.isNotEmpty() && info.totalItemsCount > 0) {
                    val viewportH = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                    val avgH = visible.sumOf { it.size }.toFloat() / visible.size
                    val estTotalH = info.totalItemsCount * (avgH + info.mainAxisItemSpacing)
                    listState.canScrollForward && (estTotalH - viewportH) > collapseHeadroomPx
                } else {
                    false
                }
                if (passedEnter && hasHeadroom) {
                    onSetMiniHeader(true, now)
                }
            } else if (isMini && available.y > 2f) {
                if (idx == 0 && off <= exitMiniOffsetPx) {
                    onSetMiniHeader(false, now)
                }
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val now = SystemClock.uptimeMillis()
            if (now - lastToggleAtProvider() < 240L) return Offset.Zero
            if (isMiniHeaderProvider() && (consumed.y + available.y) > 4f &&
                listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset <= exitMiniOffsetPx
            ) {
                onSetMiniHeader(false, now)
            }
            return Offset.Zero
        }
    }
}

@Composable
private fun VinylBackdropRefractionLayer(
    thumbnailUrl: String?,
    isDark: Boolean,
    panelOpen: Boolean,
    colors: BlueMistPlayerColors,
    ambientProgress: Float,
    ambientContainerModifier: Modifier
) {
    val backdropVeilTopAlpha by animateFloatAsState(
        targetValue = when {
            panelOpen && isDark -> 0.86f
            panelOpen -> 0.90f
            isDark -> 0.80f
            else -> 0.85f
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "backdrop_veil_top"
    )
    val backdropVeilMidAlpha by animateFloatAsState(
        targetValue = when {
            panelOpen && isDark -> 0.92f
            panelOpen -> 0.94f
            isDark -> 0.86f
            else -> 0.90f
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "backdrop_veil_mid"
    )
    val backdropVeilBotAlpha by animateFloatAsState(
        targetValue = when {
            panelOpen && isDark -> 0.97f
            panelOpen -> 0.98f
            isDark -> 0.94f
            else -> 0.96f
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "backdrop_veil_bot"
    )
    AnimatedVisibility(
        visible = !thumbnailUrl.isNullOrBlank(),
        enter = fadeIn(tween(320)),
        exit = fadeOut(tween(240))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Crossfade(
                targetState = thumbnailUrl,
                animationSpec = tween(420, easing = FastOutSlowInEasing),
                label = "cover_refraction_xfade"
            ) { artworkUrl ->
                TrackArtwork(
                    url = artworkUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.34f)
                        .blur(48.dp),
                    cornerRadius = 0.dp,
                    decodeSizePx = 180
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to colors.bgTop.copy(alpha = backdropVeilTopAlpha),
                            0.42f to colors.bgMid.copy(alpha = backdropVeilMidAlpha),
                            1.00f to colors.bgBot.copy(alpha = backdropVeilBotAlpha)
                        )
                    )
            )
        }
    }

    Box(
        ambientContainerModifier
            .graphicsLayer { alpha = ambientProgress }
            .background(Color.Black)
    )
}
