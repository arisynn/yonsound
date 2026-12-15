package com.yonsound.app.ui.player

import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.mistCanvasBackground
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.app.ui.theme.rememberMistTextureBrush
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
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

internal enum class NowPlayingPanel { NONE, QUEUE, LYRICS }


internal fun localizedRadioMoodLabel(mood: RadioMood, strings: YonsoundStrings): String = when (mood) {
    RadioMood.MATCH -> strings.t("Seirama", "Match")
    RadioMood.CHILL -> strings.t("Santai", "Chill")
    RadioMood.UPBEAT -> strings.t("Energi", "Upbeat")
    RadioMood.TASTE_MIX -> strings.t("Mix Selera", "Taste Mix")
    RadioMood.DISCOVERY -> strings.t("Penemuan", "Discovery")
}

internal fun resolvePlaybackContextLabel(
    flags: EngineFlags,
    currentTrack: TrackItem?,
    strings: YonsoundStrings
): String {
    val cleanTitle = flags.playbackContextTitle?.trim()?.takeIf { it.isNotBlank() }

    if (flags.isRadioContinuation && cleanTitle != null) {
        return strings.radioForCollection(cleanTitle)
    }

    return when (flags.playbackContextType) {
        PlaybackContextType.PLAYLIST -> cleanTitle ?: strings.playlists
        PlaybackContextType.LIKED -> strings.liked
        PlaybackContextType.ALBUM -> cleanTitle
            ?: currentTrack?.album?.trim()?.takeIf { it.isNotBlank() }
            ?: strings.albums
        PlaybackContextType.ARTIST -> cleanTitle
            ?: currentTrack?.artist?.trim()?.takeIf { it.isNotBlank() }
            ?: strings.artists
        PlaybackContextType.MIX -> cleanTitle ?: strings.mixForYou
        PlaybackContextType.CHART -> cleanTitle ?: strings.globalCharts
        PlaybackContextType.SEARCH -> cleanTitle ?: strings.search
        PlaybackContextType.RECENT -> strings.recent
        PlaybackContextType.RADIO -> when (flags.radioMood) {
            RadioMood.CHILL -> strings.radioMoodChill
            RadioMood.UPBEAT -> strings.radioMoodUpbeat
            RadioMood.TASTE_MIX -> strings.radioMoodTaste
            RadioMood.DISCOVERY -> strings.radioMoodDiscovery
            RadioMood.MATCH -> when {
                cleanTitle != null -> {
                    if (cleanTitle.endsWith("Radio", ignoreCase = true) ||
                        cleanTitle.startsWith("Radio ", ignoreCase = true)
                    ) {
                        cleanTitle
                    } else {
                        strings.radioForTrack(cleanTitle)
                    }
                }
                currentTrack != null && flags.isArtistQueue -> strings.radioForArtist(currentTrack.artist)
                else -> strings.radioForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueIndex: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueIndex: (Int) -> Unit,
    onPlayNextInQueue: (TrackItem) -> Unit = {},
    onAddToPlaylistTrack: (TrackItem) -> Unit = { onAddToPlaylist() },
    onOpenArtist: (String, String?) -> Unit = { _, _ -> },
    onToggleAutoplay: (Boolean) -> Unit,
    onSelectMood: (RadioMood) -> Unit,
    onSelectQueueMoodChip: (QueueMoodChip) -> Unit = {},
    onClearQueue: () -> Unit,
    onShowTrackInfo: ((TrackItem) -> Unit)? = null,
    onUndoRemoveFromQueue: ((TrackItem, Int) -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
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

    // Official YonSound Blue Mist palette (Dark Blue Mist & Light Blue Mist)
    val bgTop = if (isDark) YonsoundBrandColors.DarkBgCenter else YonsoundBrandColors.LightBgCenter
    val bgMid = if (isDark) Color(0xFF101B28) else YonsoundBrandColors.LightSurfaceVariant
    val bgBot = if (isDark) YonsoundBrandColors.DarkBg else Color(0xFFE3ECF3)
    val accent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDark
    val onAccent = if (isDark) Color(0xFF0A1622) else Color.White
    val textPrimary = if (isDark) YonsoundBrandColors.DarkWordmark else YonsoundBrandColors.LightOnBg
    val textSecondary = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted else YonsoundBrandColors.LightOnSurfaceMuted
    val pillBg = if (isDark) YonsoundBrandColors.DarkWaveFront.copy(alpha = 0.12f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.09f)
    val handleColor = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted.copy(alpha = 0.36f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.28f)
    val waveTrack = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted.copy(alpha = 0.26f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.22f)

    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val isBuffering = flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING
    var activePanel by remember { mutableStateOf(NowPlayingPanel.NONE) }
    var trackNavForward by remember { mutableStateOf(true) }
    val dismissDragY = remember { Animatable(0f) }
    val animEnabled = remember { areSystemAnimatorsEnabled() }

    // Synchronized stylus-touchdown play trigger when manually resuming from PAUSED inside the player
    var pendingTouchdownPlay by remember(track.id) { mutableStateOf(false) }
    var touchdownPlayJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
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

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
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

    val queueHeaderNestedScroll = remember(queueListState, collapseHeadroomPx, enterMiniOffsetPx, exitMiniOffsetPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val now = SystemClock.uptimeMillis()
                if (now - lastHeaderToggleAtMs < 280L) return Offset.Zero
                val idx = queueListState.firstVisibleItemIndex
                val off = queueListState.firstVisibleItemScrollOffset
                if (!isMiniHeader && available.y < -2f) {
                    val passedEnter = idx > 0 || off > enterMiniOffsetPx
                    val info = queueListState.layoutInfo
                    val visible = info.visibleItemsInfo
                    val hasHeadroom = if (visible.isNotEmpty() && info.totalItemsCount > 0) {
                        val viewportH = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                        val avgH = visible.sumOf { it.size }.toFloat() / visible.size
                        val estTotalH = info.totalItemsCount * (avgH + info.mainAxisItemSpacing)
                        queueListState.canScrollForward && (estTotalH - viewportH) > collapseHeadroomPx
                    } else {
                        false
                    }
                    if (passedEnter && hasHeadroom) {
                        isMiniHeader = true
                        lastHeaderToggleAtMs = now
                    }
                } else if (isMiniHeader && available.y > 2f) {
                    if (idx == 0 && off <= exitMiniOffsetPx) {
                        isMiniHeader = false
                        lastHeaderToggleAtMs = now
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val now = SystemClock.uptimeMillis()
                if (now - lastHeaderToggleAtMs < 240L) return Offset.Zero
                if (isMiniHeader && (consumed.y + available.y) > 4f &&
                    queueListState.firstVisibleItemIndex == 0 &&
                    queueListState.firstVisibleItemScrollOffset <= exitMiniOffsetPx
                ) {
                    isMiniHeader = false
                    lastHeaderToggleAtMs = now
                }
                return Offset.Zero
            }
        }
    }

    val lyricsHeaderNestedScroll = remember(lyricsListState, collapseHeadroomPx, enterMiniOffsetPx, exitMiniOffsetPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val now = SystemClock.uptimeMillis()
                if (now - lastHeaderToggleAtMs < 280L) return Offset.Zero
                val idx = lyricsListState.firstVisibleItemIndex
                val off = lyricsListState.firstVisibleItemScrollOffset
                if (!isMiniHeader && available.y < -2f) {
                    val passedEnter = idx > 1 || off > enterMiniOffsetPx
                    val info = lyricsListState.layoutInfo
                    val visible = info.visibleItemsInfo
                    val hasHeadroom = if (visible.isNotEmpty() && info.totalItemsCount > 0) {
                        val viewportH = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                        val avgH = visible.sumOf { it.size }.toFloat() / visible.size
                        val estTotalH = info.totalItemsCount * (avgH + info.mainAxisItemSpacing)
                        lyricsListState.canScrollForward && (estTotalH - viewportH) > collapseHeadroomPx
                    } else {
                        false
                    }
                    if (passedEnter && hasHeadroom) {
                        isMiniHeader = true
                        lastHeaderToggleAtMs = now
                    }
                } else if (isMiniHeader && available.y > 2f) {
                    if (idx == 0 && off <= exitMiniOffsetPx) {
                        isMiniHeader = false
                        lastHeaderToggleAtMs = now
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val now = SystemClock.uptimeMillis()
                if (now - lastHeaderToggleAtMs < 240L) return Offset.Zero
                if (isMiniHeader && (consumed.y + available.y) > 4f &&
                    lyricsListState.firstVisibleItemIndex == 0 &&
                    lyricsListState.firstVisibleItemScrollOffset <= exitMiniOffsetPx
                ) {
                    isMiniHeader = false
                    lastHeaderToggleAtMs = now
                }
                return Offset.Zero
            }
        }
    }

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
    val duration = playback.durationMs.coerceAtLeast(1L)
    val currentSlider = if (draggingSeek) dragPos else (playback.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val bufferedSlider = (playback.bufferedPositionMs.toFloat() / duration.toFloat()).coerceIn(currentSlider, 1f)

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
    val likeScale by animateFloatAsState(
        targetValue = if (isLiked) 1.15f else 1.0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "like_pop"
    )
    val shuffleTint by animateColorAsState(
        targetValue = if (flags.isShuffleEnabled) accent else textSecondary,
        animationSpec = tween(220),
        label = "shuffle_tint"
    )
    val shuffleScale by animateFloatAsState(
        targetValue = if (flags.isShuffleEnabled) 1.10f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "shuffle_scale"
    )
    val repeatTint by animateColorAsState(
        targetValue = if (flags.repeatMode != RepeatMode.OFF) accent else textSecondary,
        animationSpec = tween(220),
        label = "repeat_tint"
    )
    val repeatScale by animateFloatAsState(
        targetValue = if (flags.repeatMode != RepeatMode.OFF) 1.10f else 1.0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "repeat_scale"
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
        color = bgBot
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

            // Soft pastel Blue Mist veil over subtle album-cover color wash (matte, calm, mist-textured!)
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
            val playerMistBrush = rememberMistTextureBrush()
            AnimatedVisibility(
                visible = !track.thumbnailUrl.isNullOrBlank(),
                enter = fadeIn(tween(320)),
                exit = fadeOut(tween(240))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Crossfade(
                        targetState = track.thumbnailUrl,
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
                            cornerRadius = 0.dp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.00f to bgTop.copy(alpha = backdropVeilTopAlpha),
                                    0.42f to bgMid.copy(alpha = backdropVeilMidAlpha),
                                    1.00f to bgBot.copy(alpha = backdropVeilBotAlpha)
                                )
                            )
                    )
                }
            }

            // Delicate mist grain texture across the player canvas
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(brush = playerMistBrush, alpha = if (isDark) 0.048f else 0.036f)
            }

            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = ambientProgress }
                    .background(Color.Black)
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
                // TOP BAR: morphs cleanly into Mini-Player Header when scrolled deep in Queue or Lyrics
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

                AnimatedContent(
                    targetState = compactHeader,
                    modifier = controlsFade.then(dismissHeaderModifier),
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
                                    if (activePanel != NowPlayingPanel.NONE) activePanel = NowPlayingPanel.NONE
                                    else onClose()
                                },
                                interactionSource = closeTopInteraction,
                                modifier = Modifier.pressBounceScale(closeTopInteraction, pressedScale = 0.88f)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.ChevronDown,
                                    contentDescription = strings.close,
                                    interactionSource = closeTopInteraction,
                                    tint = textPrimary,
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
                                    color = textPrimary,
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
                                        color = textSecondary,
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
                                        tint = if (sleepActive) accent else textPrimary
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
                                        tint = if (isAudioControlsOpen) accent else textPrimary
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
                                    .clickable { activePanel = NowPlayingPanel.NONE }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val miniArtistInteraction = remember { MutableInteractionSource() }
                                val miniArtistPressed by miniArtistInteraction.collectIsPressedAsState()
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textSecondary.copy(alpha = if (miniArtistPressed) 0.58f else 1f),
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
                                            handleArtistTap(track.artist, track.thumbnailUrl)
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
                                    tint = textPrimary
                                )
                            }
                            IconButton(
                                onClick = { activePanel = NowPlayingPanel.NONE },
                                interactionSource = compactCloseInteraction,
                                modifier = Modifier.pressBounceScale(compactCloseInteraction, pressedScale = 0.88f)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.ChevronDown,
                                    interactionSource = compactCloseInteraction,
                                    contentDescription = strings.back,
                                    tint = textPrimary
                                )
                            }
                        }
                    }
                }

                val turntable: @Composable (Modifier) -> Unit = { modifier ->
                    VinylTurntableHero(
                        track = track,
                        isPlaying = visualPlaying,
                        isBuffering = isBuffering,
                        isDark = isDark,
                        isScrubbing = draggingSeek,
                        ambientProgress = ambientProgress,
                        playbackSpeed = flags.playbackSpeed,
                        progress = currentSlider,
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
                        onVinylOrArmTap = {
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
                                        pillBg = pillBg,
                                        activeBg = accent.copy(alpha = 0.22f),
                                        contentColor = if (isLiked) accent else textPrimary,
                                        modifier = Modifier.weight(1f),
                                        icon = { src ->
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Favorite,
                                                active = isLiked,
                                                interactionSource = src,
                                                contentDescription = if (showActionLabels) null else strings.liked,
                                                tint = if (isLiked) accent else textPrimary,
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
                                        pillBg = pillBg,
                                        activeBg = accent,
                                        contentColor = if (activePanel == NowPlayingPanel.LYRICS) onAccent else textPrimary,
                                        modifier = Modifier.weight(1f),
                                        icon = { src ->
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Lyrics,
                                                active = activePanel == NowPlayingPanel.LYRICS,
                                                interactionSource = src,
                                                contentDescription = if (showActionLabels) null else strings.lyrics,
                                                tint = if (activePanel == NowPlayingPanel.LYRICS) onAccent else textPrimary,
                                                modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                                            )
                                        },
                                        onClick = {
                                            activePanel = if (activePanel == NowPlayingPanel.LYRICS) NowPlayingPanel.NONE else NowPlayingPanel.LYRICS
                                        }
                                    )
                                    ActionPillButton(
                                        label = strings.save,
                                        accessibleLabel = strings.save,
                                        showLabel = showActionLabels,
                                        tightHorizontalPadding = tightLabelPad,
                                        selected = false,
                                        pillBg = pillBg,
                                        activeBg = accent,
                                        contentColor = textPrimary,
                                        modifier = Modifier.weight(1f),
                                        icon = { src ->
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.PlaylistAdd,
                                                active = false,
                                                interactionSource = src,
                                                contentDescription = if (showActionLabels) null else strings.save,
                                                tint = textPrimary,
                                                modifier = Modifier.size(if (showActionLabels) 17.dp else 18.dp)
                                            )
                                        },
                                        onClick = onAddToPlaylist
                                    )
                                    ActionPillButton(
                                        label = strings.t("Info", "Info"),
                                        accessibleLabel = strings.trackInfo,
                                        showLabel = showActionLabels,
                                        tightHorizontalPadding = tightLabelPad,
                                        selected = localInfoTrack != null,
                                        pillBg = pillBg,
                                        activeBg = accent.copy(alpha = 0.22f),
                                        contentColor = if (localInfoTrack != null) accent else textPrimary,
                                        modifier = Modifier.weight(1f),
                                        icon = { src ->
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Info,
                                                active = localInfoTrack != null,
                                                interactionSource = src,
                                                contentDescription = if (showActionLabels) null else strings.trackInfo,
                                                tint = if (localInfoTrack != null) accent else textPrimary,
                                                modifier = Modifier.size(if (showActionLabels) 16.dp else 18.dp)
                                            )
                                        },
                                        onClick = { handleShowTrackInfo(track) }
                                    )
                                }
                            }
                        }
                    }
                }

                val transport: @Composable () -> Unit = {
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
                                    color = lerp(textPrimary, Color(0xFF777D84), ambientProgress),
                                    maxLines = if (widePlayer) 2 else 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val mainArtistInteraction = remember { MutableInteractionSource() }
                                    val mainArtistPressed by mainArtistInteraction.collectIsPressedAsState()
                                    val artistBaseColor = lerp(textSecondary, Color(0xFF62686F), ambientProgress)
                                    Text(
                                        text = artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = artistBaseColor.copy(
                                            alpha = artistBaseColor.alpha * if (mainArtistPressed) 0.58f else 1f
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable(
                                                enabled = !ambientVisible && artist.isNotBlank(),
                                                interactionSource = mainArtistInteraction,
                                                indication = null,
                                                role = Role.Button
                                            ) {
                                                handleArtistTap(artist, track.thumbnailUrl)
                                            }
                                    )
                                    val isLocalPlaying = flags.activePlaybackIsLocal || track.isLocal
                                    if (isLocalPlaying && ambientProgress < 0.35f) {
                                        val fmt = (flags.activePlaybackFormat ?: track.audioFormat)?.uppercase()
                                        val badgeLabel = if (!fmt.isNullOrBlank()) "$fmt · ${strings.local}" else strings.local
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(accent.copy(alpha = if (isDark) 0.22f else 0.14f))
                                                .border(
                                                    width = 0.7.dp,
                                                    color = accent.copy(alpha = if (isDark) 0.42f else 0.30f),
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = badgeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = accent,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!widePlayer) actions()

                        if (activePanel != NowPlayingPanel.NONE) {
                            Spacer(Modifier.height(6.dp))
                        }

                        WavyPlaybackSlider(
                            value = currentSlider,
                            bufferedValue = bufferedSlider,
                            isPlaying = isPlaying && !draggingSeek && !ambientVisible,
                            activeColor = accent,
                            trackColor = waveTrack,
                            bufferedColor = accent.copy(alpha = 0.30f),
                            modifier = controlsFade,
                            durationMs = duration,
                            onValueChange = {
                                draggingSeek = true
                                dragPos = it
                            },
                            onValueChangeFinished = {
                                draggingSeek = false
                                onSeek((dragPos * duration).toLong())
                            }
                        )
                        Row(
                            modifier = controlsFade.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                formatDuration(if (draggingSeek) (dragPos * duration).toLong() else playback.positionMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = textSecondary
                            )
                            AnimatedVisibility(
                                visible = flags.isResolvingStream || playback.status == PlaybackStatus.BUFFERING,
                                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(180)),
                                exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f, animationSpec = tween(150))
                            ) {
                                Text(
                                    strings.t("Memuat…", "Loading…"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            }
                            Text(
                                formatDuration(playback.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = textSecondary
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
                                    trackNavForward = false
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPrevious()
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
                                    tint = textPrimary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            FilledIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    handlePlayPauseTap()
                                },
                                interactionSource = playInteraction,
                                modifier = Modifier
                                    .size(if (shortScreen) 54.dp else 68.dp)
                                    .pressBounceScale(playInteraction, pressedScale = 0.92f)
                                    .shadow(
                                        elevation = playShadowElevation,
                                        shape = RoundedCornerShape(playCorner),
                                        ambientColor = accent.copy(alpha = 0.45f),
                                        spotColor = accent.copy(alpha = 0.45f)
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
                                    containerColor = accent,
                                    contentColor = onAccent
                                )
                            ) {
                                AnimatedContent(
                                    targetState = visualPlaying,
                                    transitionSpec = {
                                        if (!animEnabled) {
                                            androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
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
                                        tint = onAccent,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    trackNavForward = true
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNext()
                                },
                                interactionSource = nextInteraction,
                                modifier = Modifier
                                    .size(48.dp)
                                    .pressBounceScale(nextInteraction, pressedScale = 0.90f)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.SkipNext,
                                    interactionSource = nextInteraction,
                                    contentDescription = strings.t("Berikutnya", "Next"),
                                    tint = textPrimary,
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
                    // Drag / Tap Handle Zone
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
                                .background(handleColor)
                        )
                        if (activePanel == NowPlayingPanel.NONE && panelExpansion < 0.15f) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.QueueMusic,
                                    active = activePanel == NowPlayingPanel.QUEUE,
                                    interactionSource = handleInteraction,
                                    contentDescription = null,
                                    tint = textSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = playbackContextLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 22.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = playbackContextLabel,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = if (flags.isRadioActive) strings.autoplayOn else strings.autoplayOff,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Switch(checked = flags.isRadioActive, onCheckedChange = onToggleAutoplay)
                                                    if (playback.queue.isNotEmpty()) {
                                                        TextButton(onClick = onClearQueue) {
                                                            Text(strings.clear, color = accent)
                                                        }
                                                    }
                                                }
                                            }

                                            AnimatedVisibility(
                                                visible = flags.isRadioActive,
                                                enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
                                                exit = shrinkVertically(tween(180, easing = YonsoundMotion.EmphasizedAccelerate)) + fadeOut(tween(150))
                                            ) {
                                                val nativeChips = remember(flags.availableMoodChips) {
                                                    flags.availableMoodChips.filterNot { chip ->
                                                        chip.playlistId?.startsWith("RDAMVM") == true ||
                                                            chip.id == "chip_semua" ||
                                                            chip.id == "chip_all"
                                                    }
                                                }
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    items(RadioMood.entries.toList(), key = { it.name }) { mood ->
                                                        val sel = flags.activeMoodChipId == null && flags.radioMood == mood
                                                        val moodInteraction = remember { MutableInteractionSource() }
                                                        val moodPalette = rememberGlassPalette()
                                                        val chipBg by animateColorAsState(
                                                            targetValue = if (sel) accent else moodPalette.fillBase,
                                                            animationSpec = tween(220),
                                                            label = "mood_bg_${mood.name}"
                                                        )
                                                        val chipFg by animateColorAsState(
                                                            targetValue = if (sel) onAccent else textPrimary,
                                                            animationSpec = tween(220),
                                                            label = "mood_fg_${mood.name}"
                                                        )
                                                        val chipBorder by animateColorAsState(
                                                            targetValue = if (sel) {
                                                                Color.White.copy(alpha = if (isDark) 0.25f else 0.55f)
                                                            } else {
                                                                moodPalette.borderColor
                                                            },
                                                            animationSpec = tween(220),
                                                            label = "mood_border_${mood.name}"
                                                        )
                                                        PastelClickableSurface(
                                                            onClick = { onSelectMood(mood) },
                                                            interactionSource = moodInteraction,
                                                            shape = RoundedCornerShape(12.dp),
                                                            color = chipBg,
                                                            contentColor = chipFg,
                                                            border = BorderStroke(
                                                                width = if (sel) 1.dp else 0.85.dp,
                                                                color = chipBorder
                                                            ),
                                                            pressedScale = 0.94f
                                                        ) {
                                                            Text(
                                                                text = localizedRadioMoodLabel(mood, strings),
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                                            )
                                                        }
                                                    }
                                                    if (nativeChips.isNotEmpty()) {
                                                        items(nativeChips, key = { "ytchip_${it.id}" }) { chip ->
                                                            val sel = flags.activeMoodChipId == chip.id
                                                            val chipInteraction = remember { MutableInteractionSource() }
                                                            val moodPalette = rememberGlassPalette()
                                                            val chipBg by animateColorAsState(
                                                                targetValue = if (sel) accent else moodPalette.fillBase,
                                                                animationSpec = tween(220),
                                                                label = "ytchip_bg_${chip.id}"
                                                            )
                                                            val chipFg by animateColorAsState(
                                                                targetValue = if (sel) onAccent else textPrimary,
                                                                animationSpec = tween(220),
                                                                label = "ytchip_fg_${chip.id}"
                                                            )
                                                            val chipBorder by animateColorAsState(
                                                                targetValue = if (sel) {
                                                                    Color.White.copy(alpha = if (isDark) 0.25f else 0.55f)
                                                                } else {
                                                                    moodPalette.borderColor
                                                                },
                                                                animationSpec = tween(220),
                                                                label = "ytchip_border_${chip.id}"
                                                            )
                                                            PastelClickableSurface(
                                                                onClick = { onSelectQueueMoodChip(chip) },
                                                                interactionSource = chipInteraction,
                                                                shape = RoundedCornerShape(12.dp),
                                                                color = chipBg,
                                                                contentColor = chipFg,
                                                                border = BorderStroke(
                                                                    width = if (sel) 1.dp else 0.85.dp,
                                                                    color = chipBorder
                                                                ),
                                                                pressedScale = 0.94f
                                                            ) {
                                                                Text(
                                                                    text = chip.label,
                                                                    style = MaterialTheme.typography.labelMedium,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            AnimatedVisibility(
                                                visible = flags.isRadioRefreshing,
                                                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                                                exit = shrinkVertically(tween(140)) + fadeOut(tween(140))
                                            ) {
                                                LinearProgressIndicator(
                                                    color = accent,
                                                    trackColor = accent.copy(alpha = 0.16f),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 20.dp, vertical = 2.dp)
                                                        .height(3.dp)
                                                        .clip(CircleShape)
                                                )
                                            }

                                            var draggingQueueIdx by remember { mutableStateOf<Int?>(null) }
                                            var dragOffsetY by remember { mutableFloatStateOf(0f) }
                                            var pendingUndoRemoval by remember { mutableStateOf<Pair<TrackItem, Int>?>(null) }
                                            LaunchedEffect(pendingUndoRemoval) {
                                                if (pendingUndoRemoval != null) {
                                                    delay(4000L)
                                                    pendingUndoRemoval = null
                                                }
                                            }
                                            val rowStepPx = with(LocalDensity.current) { 74.dp.toPx() }
                                            val latestQueue by rememberUpdatedState(playback.queue)

                                            Box(modifier = Modifier.fillMaxSize()) {
                                            LazyColumn(
                                                state = queueListState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .nestedScroll(queueHeaderNestedScroll),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    items = playback.queue,
                                                    key = { idx, item -> "q_${item.id}_${idx}" }
                                                ) { idx, item ->
                                                    val isCurrent = idx == playback.currentIndex
                                                    val isDragging = draggingQueueIdx == idx
                                                    var menuExpanded by remember { mutableStateOf(false) }
                                                    val rowShape = RoundedCornerShape(16.dp)
                                                    val titleColor by animateColorAsState(
                                                        targetValue = if (isCurrent) accent else textPrimary,
                                                        animationSpec = tween(220),
                                                        label = "q_title_col_$idx"
                                                    )
                                                    val dragScale by animateFloatAsState(
                                                        targetValue = if (isDragging) 1.025f else 1f,
                                                        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                                                        label = "q_drag_scale_$idx"
                                                    )

                                                    fun handleVerticalReorderDrag(dragDeltaY: Float) {
                                                        val activeIdx = draggingQueueIdx ?: return
                                                        dragOffsetY += dragDeltaY
                                                        val steps = (dragOffsetY / rowStepPx).toInt()
                                                        if (steps != 0) {
                                                            val targetIdx = (activeIdx + steps).coerceIn(0, latestQueue.lastIndex)
                                                            if (targetIdx != activeIdx) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                onMoveQueueIndex(activeIdx, targetIdx)
                                                                draggingQueueIdx = targetIdx
                                                                dragOffsetY -= steps * rowStepPx
                                                            }
                                                        }
                                                    }

                                                    val rowContent: @Composable () -> Unit = {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .zIndex(if (isDragging) 2f else 0f)
                                                                .graphicsLayer {
                                                                    translationY = if (isDragging) dragOffsetY else 0f
                                                                    scaleX = dragScale
                                                                    scaleY = dragScale
                                                                }
                                                                .then(
                                                                    if (isDragging) {
                                                                        Modifier.shadow(12.dp, rowShape)
                                                                    } else Modifier
                                                                )
                                                                .pointerInput(item.id, idx) {
                                                                    detectDragGesturesAfterLongPress(
                                                                        onDragStart = {
                                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                            draggingQueueIdx = idx
                                                                            dragOffsetY = 0f
                                                                        },
                                                                        onDrag = { change, dragAmount ->
                                                                            change.consume()
                                                                            handleVerticalReorderDrag(dragAmount.y)
                                                                        },
                                                                        onDragEnd = {
                                                                            draggingQueueIdx = null
                                                                            dragOffsetY = 0f
                                                                        },
                                                                        onDragCancel = {
                                                                            draggingQueueIdx = null
                                                                            dragOffsetY = 0f
                                                                        }
                                                                    )
                                                                }
                                                                .pressBounceClickable(pressedScale = 0.98f) {
                                                                    onPlayQueueIndex(idx)
                                                                }
                                                                .liquidGlass(
                                                                    shape = rowShape,
                                                                    emphasized = isCurrent || isDragging,
                                                                    tintedAccent = if (isCurrent || isDragging) accent else null,
                                                                    borderWidth = if (isCurrent || isDragging) 1.1.dp else 0.75.dp
                                                                )
                                                                .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            // Direct vertical drag handle (≡) for instant reorder without long-press wait
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(28.dp)
                                                                    .pointerInput(item.id, idx) {
                                                                        detectVerticalDragGestures(
                                                                            onDragStart = {
                                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                                draggingQueueIdx = idx
                                                                                dragOffsetY = 0f
                                                                            },
                                                                            onVerticalDrag = { change, dragAmount ->
                                                                                change.consume()
                                                                                handleVerticalReorderDrag(dragAmount)
                                                                            },
                                                                            onDragEnd = {
                                                                                draggingQueueIdx = null
                                                                                dragOffsetY = 0f
                                                                            },
                                                                            onDragCancel = {
                                                                                draggingQueueIdx = null
                                                                                dragOffsetY = 0f
                                                                            }
                                                                        )
                                                                    },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                AnimatedDualStateIcon(
                                                                    icon = YonsoundIcons.Dual.DragHandle,
                                                                    active = isDragging,
                                                                    contentDescription = "Tarik untuk ubah urutan",
                                                                    tint = textSecondary.copy(alpha = if (isDragging) 0.95f else 0.55f),
                                                                    modifier = Modifier.size(16.dp)
                                                                )
                                                            }
                                                            TrackArtwork(item.thumbnailUrl, null, Modifier.size(44.dp), 10.dp)
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                                ) {
                                                                    AnimatedVisibility(visible = isCurrent) {
                                                                        AnimatedEqualizerBars(isPlaying = isPlaying, color = accent)
                                                                    }
                                                                    Text(
                                                                        item.title,
                                                                        style = MaterialTheme.typography.bodyMedium,
                                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                                        color = titleColor,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis
                                                                    )
                                                                }
                                                                Text(
                                                                    buildString {
                                                                        append(item.artist)
                                                                        if (item.durationMs > 0L) {
                                                                            append(" · ")
                                                                            append(formatDuration(item.durationMs))
                                                                        }
                                                                    },
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = textSecondary,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                            Box {
                                                                val queueMoreInteraction = remember { MutableInteractionSource() }
                                                                IconButton(
                                                                    onClick = { menuExpanded = true },
                                                                    interactionSource = queueMoreInteraction,
                                                                    modifier = Modifier
                                                                        .size(36.dp)
                                                                        .pressBounceScale(queueMoreInteraction, pressedScale = 0.88f)
                                                                ) {
                                                                    PressableDualStateIcon(
                                                                        icon = YonsoundIcons.Dual.MoreVert,
                                                                        active = menuExpanded,
                                                                        interactionSource = queueMoreInteraction,
                                                                        contentDescription = "Opsi lagu antrean",
                                                                        tint = textSecondary.copy(alpha = 0.8f),
                                                                        modifier = Modifier.size(18.dp)
                                                                    )
                                                                }
                                                                DropdownMenu(
                                                                    expanded = menuExpanded,
                                                                    onDismissRequest = { menuExpanded = false },
                                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                                                ) {
                                                                    if (!isCurrent && idx != playback.currentIndex + 1) {
                                                                        DropdownMenuItem(
                                                                            text = { Text(strings.playNext) },
                                                                            leadingIcon = { Icon(YonsoundIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                                            onClick = {
                                                                                menuExpanded = false
                                                                                val target = if (idx < playback.currentIndex) {
                                                                                    playback.currentIndex
                                                                                } else {
                                                                                    (playback.currentIndex + 1).coerceAtMost(playback.queue.lastIndex)
                                                                                }
                                                                                if (playback.currentIndex >= 0 && target != idx) {
                                                                                    onMoveQueueIndex(idx, target)
                                                                                } else {
                                                                                    onPlayNextInQueue(item)
                                                                                }
                                                                            }
                                                                        )
                                                                    }
                                                                    DropdownMenuItem(
                                                                        text = { Text(strings.addToPlaylist) },
                                                                        leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                                        onClick = {
                                                                            menuExpanded = false
                                                                            onAddToPlaylistTrack(item)
                                                                        }
                                                                    )
                                                                    DropdownMenuItem(
                                                                        text = { Text(strings.t("Buka artis", "View artist")) },
                                                                        leadingIcon = { Icon(YonsoundIcons.Person, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                                        onClick = {
                                                                            menuExpanded = false
                                                                            onOpenArtist(item.artist, item.thumbnailUrl)
                                                                        }
                                                                    )
                                                                    DropdownMenuItem(
                                                                        text = { Text(strings.trackInfo) },
                                                                        leadingIcon = { Icon(YonsoundIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                                                        onClick = {
                                                                            menuExpanded = false
                                                                            handleShowTrackInfo(item)
                                                                        }
                                                                    )
                                                                    if (!isCurrent) {
                                                                        DropdownMenuItem(
                                                                            text = { Text(strings.remove, color = MaterialTheme.colorScheme.error) },
                                                                            leadingIcon = {
                                                                                Icon(
                                                                                    YonsoundIcons.Delete,
                                                                                    contentDescription = null,
                                                                                    tint = MaterialTheme.colorScheme.error,
                                                                                    modifier = Modifier.size(18.dp)
                                                                                )
                                                                            },
                                                                            onClick = {
                                                                                menuExpanded = false
                                                                                pendingUndoRemoval = item to idx
                                                                                onRemoveQueueIndex(idx)
                                                                            }
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }

                                                    if (isCurrent) {
                                                        Box(modifier = Modifier.animateItem()) {
                                                            rowContent()
                                                        }
                                                    } else {
                                                        val dismissState = rememberSwipeToDismissBoxState(
                                                            confirmValueChange = { target ->
                                                                if (target == SwipeToDismissBoxValue.EndToStart) {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    pendingUndoRemoval = item to idx
                                                                    onRemoveQueueIndex(idx)
                                                                    true
                                                                } else {
                                                                    false
                                                                }
                                                            },
                                                            positionalThreshold = { it * 0.62f }
                                                        )
                                                        val crossedThreshold = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                                                        LaunchedEffect(crossedThreshold) {
                                                            if (crossedThreshold) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        }
                                                        val dismissBg by animateColorAsState(
                                                            targetValue = if (crossedThreshold) {
                                                                MaterialTheme.colorScheme.error
                                                            } else {
                                                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                                                            },
                                                            animationSpec = tween(160),
                                                            label = "q_dismiss_bg_$idx"
                                                        )
                                                        val dismissIconTint by animateColorAsState(
                                                            targetValue = if (crossedThreshold) {
                                                                MaterialTheme.colorScheme.onError
                                                            } else {
                                                                MaterialTheme.colorScheme.onErrorContainer
                                                            },
                                                            animationSpec = tween(160),
                                                            label = "q_dismiss_fg_$idx"
                                                        )
                                                        val dismissIconScale by animateFloatAsState(
                                                            targetValue = if (crossedThreshold) 1.24f else 0.90f,
                                                            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
                                                            label = "q_dismiss_scale_$idx"
                                                        )
                                                        SwipeToDismissBox(
                                                            state = dismissState,
                                                            enableDismissFromStartToEnd = false,
                                                            enableDismissFromEndToStart = draggingQueueIdx == null,
                                                            modifier = Modifier.animateItem(),
                                                            backgroundContent = {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .fillMaxSize()
                                                                        .clip(rowShape)
                                                                        .background(dismissBg)
                                                                        .padding(horizontal = 20.dp),
                                                                    contentAlignment = Alignment.CenterEnd
                                                                ) {
                                                                    Icon(
                                                                        imageVector = YonsoundIcons.Delete,
                                                                        contentDescription = strings.t("Hapus dari antrean", "Remove from queue"),
                                                                        tint = dismissIconTint,
                                                                        modifier = Modifier
                                                                            .size(20.dp)
                                                                            .graphicsLayer {
                                                                                scaleX = dismissIconScale
                                                                                scaleY = dismissIconScale
                                                                            }
                                                                    )
                                                                }
                                                            },
                                                            content = { rowContent() }
                                                        )
                                                    }
                                                }
                                            }

                                            androidx.compose.animation.AnimatedVisibility(
                                                visible = pendingUndoRemoval != null,
                                                enter = slideInVertically(tween(200)) { it / 2 } + fadeIn(tween(180)),
                                                exit = slideOutVertically(tween(160)) { it / 2 } + fadeOut(tween(140)),
                                                modifier = Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                            ) {
                                                val removed = pendingUndoRemoval
                                                if (removed != null) {
                                                    val undoPalette = rememberGlassPalette(emphasized = true)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .shadow(10.dp, RoundedCornerShape(18.dp))
                                                            .clip(RoundedCornerShape(18.dp))
                                                            .background(undoPalette.fillBase)
                                                            .border(0.95.dp, undoPalette.borderColor, RoundedCornerShape(18.dp))
                                                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Text(
                                                            text = strings.t("Dihapus dari antrean", "Removed from queue"),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        TextButton(
                                                            onClick = {
                                                                val (restoredTrack, restoredIdx) = removed
                                                                pendingUndoRemoval = null
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                if (onUndoRemoveFromQueue != null) {
                                                                    onUndoRemoveFromQueue(restoredTrack, restoredIdx)
                                                                } else {
                                                                    onPlayNextInQueue(restoredTrack)
                                                                }
                                                            },
                                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                                        ) {
                                                            Text(
                                                                text = strings.t("Urungkan", "Undo"),
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = FontWeight.Bold,
                                                                color = accent
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            }
                                        }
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
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            accent = accent,
                                            bgBot = bgBot,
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

            // OVERLAY 1: PILIH LIRIK (1-5 flowing contiguous lines)
            AnimatedVisibility(
                visible = showSelectLyrics,
                enter = YonsoundMotion.sheetOverlayEnter,
                exit = YonsoundMotion.sheetOverlayExit
            ) {
                val allLines = remember(lyrics) { extractShareableLines(lyrics) }
                val selectedSet = selectedLyricLines.toSet()
                val minSel = selectedLyricLines.minOrNull() ?: -1
                val maxSel = selectedLyricLines.maxOrNull() ?: -1
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(bgTop, bgBot)))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                strings.t("Pilih Lirik", "Select Lyrics"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = textPrimary
                            )
                            Text(
                                "${selectedLyricLines.size}/5 ${strings.t("baris", "lines")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = textSecondary
                            )
                        }
                        val closeSelectInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { showSelectLyrics = false },
                            interactionSource = closeSelectInteraction,
                            modifier = Modifier.pressBounceScale(closeSelectInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Close,
                                interactionSource = closeSelectInteraction,
                                contentDescription = strings.close,
                                tint = textPrimary
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            itemsIndexed(allLines) { idx, line ->
                                val isSel = idx in selectedSet
                                val topRadius by animateDpAsState(
                                    targetValue = if (!isSel || idx == minSel) 14.dp else 4.dp,
                                    animationSpec = tween(200, easing = YonsoundMotion.EmphasizedDecelerate),
                                    label = "sel_top_r_$idx"
                                )
                                val botRadius by animateDpAsState(
                                    targetValue = if (!isSel || idx == maxSel) 14.dp else 4.dp,
                                    animationSpec = tween(200, easing = YonsoundMotion.EmphasizedDecelerate),
                                    label = "sel_bot_r_$idx"
                                )
                                val rowBg by animateColorAsState(
                                    targetValue = if (isSel) accent.copy(alpha = 0.22f) else Color.Transparent,
                                    animationSpec = tween(200),
                                    label = "sel_bg_$idx"
                                )
                                val rowTextColor by animateColorAsState(
                                    targetValue = if (isSel) textPrimary else textPrimary.copy(alpha = if (isDark) 0.74f else 0.72f),
                                    animationSpec = tween(200),
                                    label = "sel_fg_$idx"
                                )
                                val lineShape = RoundedCornerShape(
                                    topStart = topRadius,
                                    topEnd = topRadius,
                                    bottomStart = botRadius,
                                    bottomEnd = botRadius
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .pressBounceClickable(pressedScale = 0.988f) {
                                            val next = updateContiguousLyricSelection(selectedLyricLines, idx, maxLines = 5)
                                            selectedLyricLines.clear()
                                            selectedLyricLines.addAll(next)
                                        }
                                        .clip(lineShape)
                                        .background(rowBg)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AnimatedVisibility(
                                        visible = isSel,
                                        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.5f, animationSpec = tween(180)),
                                        exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.5f, animationSpec = tween(130))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(22.dp)
                                                .clip(CircleShape)
                                                .background(accent)
                                        )
                                    }
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.titleLarge.copy(lineHeight = 28.sp),
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = rowTextColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, bgBot)))
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val nextBtnInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = { showShareCard = true },
                                enabled = selectedLyricLines.isNotEmpty(),
                                interactionSource = nextBtnInteraction,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                                modifier = Modifier.pressBounceScale(nextBtnInteraction, pressedScale = 0.94f)
                            ) {
                                Text(strings.t("Berikutnya", "Next"), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // OVERLAY 2: BAGIKAN LIRIK CARD (with 12 liquid-animated gradient swatches, YonSound wordmark & PNG export)
            AnimatedVisibility(
                visible = showShareCard,
                enter = YonsoundMotion.sheetOverlayEnter,
                exit = YonsoundMotion.sheetOverlayExit
            ) {
                val allLines = remember(lyrics) { extractShareableLines(lyrics) }
                val chosenLines = selectedLyricLines.sorted().mapNotNull { allLines.getOrNull(it) }
                val swatch = ShareLyricSwatches[selectedSwatchIdx.coerceIn(0, ShareLyricSwatches.lastIndex)]

                val animPageTop by animateColorAsState(swatch.pageTop, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_page")
                val animCardBg by animateColorAsState(swatch.cardBg, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_bg1")
                val animCardBgBot by animateColorAsState(swatch.cardBgBot, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_bg2")
                val animCardFg by animateColorAsState(swatch.cardFg, tween(300), label = "sw_fg")
                val animCardAccent by animateColorAsState(swatch.accent, tween(300), label = "sw_acc")

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(animPageTop, Color(0xFF080C12))))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val backShareInteraction = remember { MutableInteractionSource() }
                        val closeShareInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { showShareCard = false },
                            interactionSource = backShareInteraction,
                            modifier = Modifier.pressBounceScale(backShareInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.ArrowBack,
                                interactionSource = backShareInteraction,
                                contentDescription = strings.back,
                                tint = Color.White
                            )
                        }
                        Text(strings.shareLyrics, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                        IconButton(
                            onClick = {
                                showShareCard = false
                                showSelectLyrics = false
                            },
                            interactionSource = closeShareInteraction,
                            modifier = Modifier.pressBounceScale(closeShareInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Close,
                                interactionSource = closeShareInteraction,
                                contentDescription = strings.close,
                                tint = Color.White
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val cardShape = RoundedCornerShape(24.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(20.dp, cardShape)
                                .clip(cardShape)
                                .background(Brush.verticalGradient(listOf(animCardBg, animCardBgBot)))
                                .border(1.dp, animCardFg.copy(alpha = 0.14f), cardShape)
                        ) {
                            // Subtle latest app monogram texture behind the lyric card
                            Image(
                                painter = painterResource(R.drawable.brand_monogram),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                colorFilter = ColorFilter.tint(animCardFg.copy(alpha = 0.06f)),
                                modifier = Modifier
                                    .matchParentSize()
                                    .graphicsLayer {
                                        scaleX = 1.2f
                                        scaleY = 1.2f
                                        translationY = 18.dp.toPx()
                                    }
                            )

                            Column(modifier = Modifier.padding(22.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TrackArtwork(
                                        url = track.thumbnailUrl,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .border(1.dp, animCardFg.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                                        cornerRadius = 10.dp
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = animCardFg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = animCardFg.copy(alpha = 0.74f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(Modifier.height(18.dp))

                                val quoteFontSize = if (chosenLines.size >= 4) 19.sp else 21.sp
                                val quoteLineHeight = if (chosenLines.size >= 4) 26.sp else 28.sp
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height((chosenLines.size * 30).coerceIn(32, 170).dp)
                                            .clip(CircleShape)
                                            .background(animCardAccent.copy(alpha = 0.85f))
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        chosenLines.forEach { line ->
                                            Text(
                                                text = line,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontSize = quoteFontSize,
                                                    lineHeight = quoteLineHeight
                                                ),
                                                fontWeight = FontWeight.ExtraBold,
                                                color = animCardFg
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(18.dp))
                                HorizontalDivider(color = animCardFg.copy(alpha = 0.14f))
                                Spacer(Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    YonsoundWordmark(
                                        width = 96.dp,
                                        tintColor = animCardFg.copy(alpha = 0.92f)
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "yonsound.my.id",
                                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                                            color = animCardFg.copy(alpha = 0.58f),
                                            maxLines = 1
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(animCardAccent.copy(alpha = 0.75f))
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShareLyricSwatches.forEachIndexed { idx, sw ->
                                val activeSw = idx == selectedSwatchIdx
                                val swSize by animateDpAsState(
                                    targetValue = if (activeSw) 37.dp else 31.dp,
                                    animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                                    label = "sw_size_$idx"
                                )
                                val swBorderWidth by animateDpAsState(
                                    targetValue = if (activeSw) 2.5.dp else 1.dp,
                                    animationSpec = tween(180),
                                    label = "sw_bw_$idx"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(swSize)
                                        .pressBounceClickable(pressedScale = 0.88f) { selectedSwatchIdx = idx }
                                        .clip(CircleShape)
                                        .background(Brush.verticalGradient(listOf(sw.cardBg, sw.cardBgBot)))
                                        .border(
                                            width = swBorderWidth,
                                            color = if (activeSw) Color.White else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val shareBtnInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                scope.launch {
                                    shareLyricCard(context, track, chosenLines, swatch)
                                    showShareCard = false
                                    showSelectLyrics = false
                                }
                            },
                            interactionSource = shareBtnInteraction,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                            modifier = Modifier.pressBounceScale(shareBtnInteraction, pressedScale = 0.94f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Share,
                                interactionSource = shareBtnInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.share, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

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
                TrackInfoSheet(
                    track = infoTrack,
                    isLocal = if (isCurrentTrack) (flags.activePlaybackIsLocal || infoTrack.isLocal) else infoTrack.isLocal,
                    format = if (isCurrentTrack) (flags.activePlaybackFormat ?: infoTrack.audioFormat) else infoTrack.audioFormat,
                    bitrateKbps = if (isCurrentTrack) (flags.activePlaybackBitrateKbps ?: infoTrack.bitrateKbps) else infoTrack.bitrateKbps,
                    sampleRateHz = if (isCurrentTrack) (flags.activePlaybackSampleRateHz ?: infoTrack.sampleRateHz) else infoTrack.sampleRateHz,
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
internal fun AmbientWindowEffect() {
    val context = LocalContext.current
    val window = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull()?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val behavior = controller.systemBarsBehavior
        val keepScreenOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val wasKeepingScreenOn = window.attributes.flags and keepScreenOn != 0
        window.addFlags(keepScreenOn)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = behavior
            if (!wasKeepingScreenOn) window.clearFlags(keepScreenOn)
        }
    }
}

