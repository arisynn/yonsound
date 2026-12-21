@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.home

import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.PlaylistFileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.PlaylistAddModeHeader
import com.yonsound.app.ui.components.QuickInListFilterBar
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.matchesTrackQuickFilter
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.rememberGlassPalette

internal enum class PlaylistTrackSort { DEFAULT, RECENT, TITLE_ASC, TITLE_DESC, ARTIST, DURATION }
internal enum class PlaylistTrackLayout { STANDARD, NUMBERED, COMPACT }

@Composable
internal fun PlaylistDetailScreen(
    playlist: PlaylistItem,
    isLikedCollection: Boolean,
    isMixCollection: Boolean = false,
    mixCoverUrls: List<String> = emptyList(),
    forceNumberedDefault: Boolean = false,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onPlayAll: (List<TrackItem>) -> Unit,
    onShufflePlay: (List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit = {},
    onTogglePin: (() -> Unit)? = null,
    onReorderTrack: ((Int, Int) -> Unit)? = null,
    onReverseOrder: (() -> Unit)? = null,
    onSyncPlaylist: (() -> Unit)? = null,
    isSyncingPlaylist: Boolean = false,
    onRemoveTrack: (TrackItem) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onSharePlaylist: (() -> Unit)? = null,
    onExportPlaylist: (() -> Unit)? = null,
    offlineDownloads: OfflineDownloadState = OfflineDownloadState(),
    onDownloadTracks: (List<TrackItem>) -> Unit = {},
    onDeleteDownloadedTracks: (List<String>) -> Unit = {},
    onDownloadTrack: ((TrackItem) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    onAddPlaylistToFolder: (() -> Unit)? = null,
    onStartAddMode: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val addMode = LocalPlaylistAddMode.current
    val uiContext = LocalContext.current
    val uiPrefs = remember(uiContext) {
        uiContext.getSharedPreferences("yonsound_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showRemoveDownloadsConfirm by remember { mutableStateOf(false) }
    var showPlaylistMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showLayoutMenu by remember { mutableStateOf(false) }
    val downloadsById = remember(offlineDownloads.entries) {
        offlineDownloads.entries.associateBy { it.track.id }
    }
    val downloadableTracks = remember(playlist.tracks) {
        playlist.tracks.filter { !it.isLocal }
    }
    val completedDownloadIds = remember(downloadableTracks, downloadsById) {
        downloadableTracks
            .filter { downloadsById[it.id]?.status == OfflineDownloadStatus.COMPLETED }
            .map { it.id }
    }
    val activeDownloadEntries = remember(downloadableTracks, downloadsById) {
        downloadableTracks.mapNotNull { downloadsById[it.id] }.filter {
            it.status == OfflineDownloadStatus.DOWNLOADING || it.status == OfflineDownloadStatus.QUEUED
        }
    }
    val allTracksDownloaded = downloadableTracks.isNotEmpty() &&
        completedDownloadIds.size == downloadableTracks.size
    var sortMode by remember(playlist.id) {
        val saved = uiPrefs.getString("pl_sort_${playlist.id}", null)
        mutableStateOf(
            runCatching { saved?.let { PlaylistTrackSort.valueOf(it) } }.getOrNull()
                ?: PlaylistTrackSort.DEFAULT
        )
    }
    var trackLayout by remember(forceNumberedDefault) {
        if (forceNumberedDefault) {
            mutableStateOf(PlaylistTrackLayout.NUMBERED)
        } else {
            val saved = uiPrefs.getString("pl_track_layout", null)
            mutableStateOf(
                runCatching { saved?.let { PlaylistTrackLayout.valueOf(it) } }.getOrNull()
                    ?: PlaylistTrackLayout.STANDARD
            )
        }
    }
    var reorderMode by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var filterOpen by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var filterQuery by rememberSaveable(playlist.id) { mutableStateOf("") }
    var collapsed by rememberSaveable(playlist.id) { mutableFloatStateOf(0f) }
    val palette = rememberGlassPalette()

    BackHandler(enabled = filterOpen) {
        filterQuery = ""
        filterOpen = false
    }

    val displayedTracks = remember(playlist.tracks, sortMode, filterQuery) {
        val sorted = when (sortMode) {
            PlaylistTrackSort.DEFAULT -> playlist.tracks
            PlaylistTrackSort.RECENT -> playlist.tracks.asReversed()
            PlaylistTrackSort.TITLE_ASC -> playlist.tracks.sortedBy { it.title.lowercase() }
            PlaylistTrackSort.TITLE_DESC -> playlist.tracks.sortedByDescending { it.title.lowercase() }
            PlaylistTrackSort.ARTIST -> playlist.tracks.sortedBy { it.artist.lowercase() }
            PlaylistTrackSort.DURATION -> playlist.tracks.sortedByDescending { it.durationMs }
        }
        if (filterQuery.isBlank()) sorted else sorted.filter { matchesTrackQuickFilter(it, filterQuery) }
    }
    val canReorder = onReorderTrack != null && sortMode == PlaylistTrackSort.DEFAULT && filterQuery.isBlank() && playlist.tracks.size > 1

    val heroBlock: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val coverSize = if (layout.isCompactHeight) 116.dp else 152.dp
            if (isMixCollection && mixCoverUrls.size >= 4) {
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            TrackArtwork(url = mixCoverUrls[0], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp, decodeSizePx = 256)
                            TrackArtwork(url = mixCoverUrls[1], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp, decodeSizePx = 256)
                        }
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            TrackArtwork(url = mixCoverUrls[2], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp, decodeSizePx = 256)
                            TrackArtwork(url = mixCoverUrls[3], contentDescription = null, modifier = Modifier.weight(1f).fillMaxSize(), cornerRadius = 0.dp, decodeSizePx = 256)
                        }
                    }
                }
            } else {
                TrackArtwork(
                    url = playlist.thumbnailUrl ?: playlist.tracks.firstOrNull()?.thumbnailUrl,
                    contentDescription = playlist.title,
                    modifier = Modifier.size(coverSize),
                    cornerRadius = 20.dp,
                    smartCenterSquare = true,
                    decodeSizePx = 512
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        if (isMixCollection && !playlist.subtitle.isNullOrBlank()) {
                            append(playlist.subtitle!!)
                        } else {
                            append(strings.songCount(playlist.tracks.size))
                        }
                        if (activeDownloadEntries.isNotEmpty()) {
                            append(" · ")
                            append(strings.t("Mengunduh ${completedDownloadIds.size}/${downloadableTracks.size}", "Downloading ${completedDownloadIds.size}/${downloadableTracks.size}"))
                        } else if (allTracksDownloaded) {
                            append(" · Offline")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (playlist.tracks.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val plShuffleInteraction = remember { MutableInteractionSource() }
                    val plPlayInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { onShufflePlay(displayedTracks.ifEmpty { playlist.tracks }) },
                        interactionSource = plShuffleInteraction,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.9.dp, palette.borderColor),
                        pressedScale = 0.91f,
                        hapticOnTap = true,
                        modifier = Modifier.size(44.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Shuffle,
                            interactionSource = plShuffleInteraction,
                            contentDescription = strings.shuffle,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    PastelClickableSurface(
                        onClick = { onPlayAll(displayedTracks.ifEmpty { playlist.tracks }) },
                        interactionSource = plPlayInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.93f,
                        hapticOnTap = true,
                        modifier = Modifier.height(46.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Play,
                                active = true,
                                interactionSource = plPlayInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(strings.play, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (onTogglePin != null) {
                        val plPinInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onTogglePin,
                            interactionSource = plPinInteraction,
                            shape = CircleShape,
                            color = if (playlist.isPinned) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                            contentColor = if (playlist.isPinned) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.9.dp, palette.borderColor),
                            pressedScale = 0.91f,
                            hapticOnTap = true,
                            modifier = Modifier.size(44.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Pin,
                                active = playlist.isPinned,
                                interactionSource = plPinInteraction,
                                contentDescription = if (playlist.isPinned) strings.unpin else strings.pin,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (downloadableTracks.isNotEmpty()) {
                        val plDlInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = {
                                when {
                                    activeDownloadEntries.isNotEmpty() -> {
                                        onCancelDownload?.let { cancel ->
                                            activeDownloadEntries.forEach { cancel(it.track.id) }
                                        }
                                    }
                                    allTracksDownloaded -> {
                                        showRemoveDownloadsConfirm = true
                                    }
                                    else -> {
                                        val pending = downloadableTracks.filter {
                                            downloadsById[it.id]?.status != OfflineDownloadStatus.COMPLETED
                                        }
                                        if (pending.isNotEmpty()) onDownloadTracks(pending)
                                    }
                                }
                            },
                            interactionSource = plDlInteraction,
                            shape = CircleShape,
                            color = if (allTracksDownloaded) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                            contentColor = if (allTracksDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.9.dp, palette.borderColor),
                            pressedScale = 0.91f,
                            hapticOnTap = true,
                            modifier = Modifier.size(44.dp)
                        ) {
                            if (activeDownloadEntries.isNotEmpty()) {
                                val avgProgress = activeDownloadEntries
                                    .firstOrNull { it.status == OfflineDownloadStatus.DOWNLOADING }
                                    ?.progress ?: 0f
                                if (avgProgress > 0.01f) {
                                    CircularProgressIndicator(
                                        progress = { avgProgress.coerceIn(0.05f, 1f) },
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else if (allTracksDownloaded) {
                                Icon(
                                    imageVector = YonsoundIcons.CheckSolid,
                                    contentDescription = strings.t("Hapus unduhan", "Remove downloads"),
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.RestoreImport,
                                    interactionSource = plDlInteraction,
                                    contentDescription = strings.t("Unduh playlist", "Download playlist"),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (onSyncPlaylist != null) {
                        val plSyncInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onSyncPlaylist,
                            interactionSource = plSyncInteraction,
                            enabled = !isSyncingPlaylist,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.primary,
                            border = BorderStroke(0.9.dp, palette.borderColor),
                            pressedScale = 0.91f,
                            hapticOnTap = true,
                            modifier = Modifier.size(44.dp)
                        ) {
                            if (isSyncingPlaylist) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Sync,
                                    interactionSource = plSyncInteraction,
                                    contentDescription = strings.sync,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val listContent: @Composable (Modifier) -> Unit = { mod ->
        val density = LocalDensity.current
        val rowHeightPx = with(density) { 64.dp.toPx() }
        var draggingIdx by remember(playlist.id, reorderMode) { mutableIntStateOf(-1) }
        var dragDeltaY by remember(playlist.id, reorderMode) { mutableFloatStateOf(0f) }

        LazyColumn(
            modifier = mod,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (!layout.isTwoColumnDetail) {
                item(key = "pl_hero") {
                    Box(modifier = Modifier.padding(bottom = 12.dp)) {
                        heroBlock()
                    }
                }
            }
            if (playlist.tracks.isNotEmpty()) {
                item(key = "pl_controls_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box {
                                PastelClickableSurface(
                                    onClick = { showSortMenu = true },
                                    shape = CircleShape,
                                    color = if (sortMode != PlaylistTrackSort.DEFAULT) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                                    contentColor = if (sortMode != PlaylistTrackSort.DEFAULT) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(0.85.dp, palette.borderColor),
                                    pressedScale = 0.94f
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        AnimatedDualStateIcon(
                                            icon = YonsoundIcons.Dual.Sort,
                                            active = sortMode != PlaylistTrackSort.DEFAULT,
                                            contentDescription = strings.sort,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        val sortLabel = when (sortMode) {
                                            PlaylistTrackSort.DEFAULT -> strings.t("Kustom", "Custom")
                                            PlaylistTrackSort.RECENT -> strings.sortRecent
                                            PlaylistTrackSort.TITLE_ASC -> "${strings.sortTitle} A–Z"
                                            PlaylistTrackSort.TITLE_DESC -> "${strings.sortTitle} Z–A"
                                            PlaylistTrackSort.ARTIST -> strings.sortArtist
                                            PlaylistTrackSort.DURATION -> strings.sortDuration
                                        }
                                        Text(sortLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                if (showSortMenu) {
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false },
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    ) {
                                        listOf(
                                            PlaylistTrackSort.DEFAULT to strings.t("Urutan asli", "Original order"),
                                            PlaylistTrackSort.RECENT to strings.sortRecent,
                                            PlaylistTrackSort.TITLE_ASC to "${strings.sortTitle} (A–Z)",
                                            PlaylistTrackSort.TITLE_DESC to "${strings.sortTitle} (Z–A)",
                                            PlaylistTrackSort.ARTIST to strings.sortArtist,
                                            PlaylistTrackSort.DURATION to strings.sortDuration
                                        ).forEach { (mode, label) ->
                                            DropdownMenuItem(
                                                text = { Text(label) },
                                                trailingIcon = if (sortMode == mode) {
                                                    { Icon(YonsoundIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                                } else null,
                                                onClick = {
                                                    sortMode = mode
                                                    uiPrefs.edit().putString("pl_sort_${playlist.id}", mode.name).apply()
                                                    if (mode != PlaylistTrackSort.DEFAULT) reorderMode = false
                                                    showSortMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // Track Layout selector (Standard / Numbered / Compact)
                            Box {
                                val layoutInteraction = remember { MutableInteractionSource() }
                                PastelClickableSurface(
                                    onClick = { showLayoutMenu = true },
                                    interactionSource = layoutInteraction,
                                    shape = CircleShape,
                                    color = if (trackLayout != PlaylistTrackLayout.STANDARD) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                                    contentColor = if (trackLayout != PlaylistTrackLayout.STANDARD) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(0.85.dp, palette.borderColor),
                                    pressedScale = 0.94f
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.ViewList,
                                            active = trackLayout != PlaylistTrackLayout.STANDARD || showLayoutMenu,
                                            interactionSource = layoutInteraction,
                                            contentDescription = strings.t("Tata letak", "Layout"),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = when (trackLayout) {
                                                PlaylistTrackLayout.STANDARD -> strings.t("Standar", "Standard")
                                                PlaylistTrackLayout.NUMBERED -> strings.t("Bernomor", "Numbered")
                                                PlaylistTrackLayout.COMPACT -> strings.t("Ringkas", "Compact")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                if (showLayoutMenu) {
                                    DropdownMenu(
                                        expanded = showLayoutMenu,
                                        onDismissRequest = { showLayoutMenu = false },
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    ) {
                                        listOf(
                                            PlaylistTrackLayout.STANDARD to strings.t("Standar (Sampul)", "Standard (Artwork)"),
                                            PlaylistTrackLayout.NUMBERED to strings.t("Bernomor + Sampul", "Numbered + Artwork"),
                                            PlaylistTrackLayout.COMPACT to strings.t("Ringkas (Tanpa sampul)", "Compact (No artwork)")
                                        ).forEach { (mode, label) ->
                                            DropdownMenuItem(
                                                text = { Text(label) },
                                                trailingIcon = if (trackLayout == mode) {
                                                    { Icon(YonsoundIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                                } else null,
                                                onClick = {
                                                    trackLayout = mode
                                                    uiPrefs.edit().putString("pl_track_layout", mode.name).apply()
                                                    showLayoutMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (canReorder) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (reorderMode && onReverseOrder != null) {
                                    PastelClickableSurface(
                                        onClick = onReverseOrder,
                                        shape = CircleShape,
                                        color = palette.fillBase,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        border = BorderStroke(0.85.dp, palette.borderColor),
                                        pressedScale = 0.94f
                                    ) {
                                        Text(
                                            text = strings.t("Balik", "Reverse"),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                val reorderInteraction = remember { MutableInteractionSource() }
                                PastelClickableSurface(
                                    onClick = { reorderMode = !reorderMode },
                                    interactionSource = reorderInteraction,
                                    shape = CircleShape,
                                    color = if (reorderMode) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                                    contentColor = if (reorderMode) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(0.85.dp, palette.borderColor),
                                    pressedScale = 0.94f
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.DragHandle,
                                            active = reorderMode,
                                            interactionSource = reorderInteraction,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (reorderMode) strings.done else strings.reorder,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (displayedTracks.isEmpty()) {
                item(key = "pl_empty") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CatalogMessage(
                            if (filterQuery.isNotBlank()) {
                                strings.t(
                                    "Tidak ada lagu cocok dengan \"${filterQuery.trim()}\".",
                                    "No songs match \"${filterQuery.trim()}\"."
                                )
                            } else {
                                strings.t("Belum ada lagu.", "No songs yet.")
                            }
                        )
                        if (filterQuery.isBlank() && !isLikedCollection && !isMixCollection && onStartAddMode != null) {
                            val addSongsInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = onStartAddMode,
                                interactionSource = addSongsInteraction,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.93f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Add,
                                        interactionSource = addSongsInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = strings.t("Tambah lagu", "Add songs"),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (reorderMode && canReorder && onReorderTrack != null) {
                itemsIndexed(
                    items = displayedTracks,
                    key = { idx, track -> "pl_reord_${track.id}_$idx" },
                    contentType = { _, _ -> "playlist_reorder_row" }
                ) { idx, track ->
                    val isDragging = draggingIdx == idx
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = displayedTracks.size,
                        cornerRadius = 22.dp,
                        dividerAlpha = 0.6f,
                        modifier = Modifier
                            .zIndex(if (isDragging) 2f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragDeltaY else 0f
                                scaleX = if (isDragging) 1.015f else 1f
                                scaleY = if (isDragging) 1.015f else 1f
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .pointerInput(idx, displayedTracks.size) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingIdx = idx
                                                dragDeltaY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragDeltaY += dragAmount.y
                                                val steps = (dragDeltaY / rowHeightPx).toInt()
                                                if (steps != 0 && draggingIdx >= 0) {
                                                    val target = (draggingIdx + steps).coerceIn(0, displayedTracks.lastIndex)
                                                    if (target != draggingIdx) {
                                                        onReorderTrack(draggingIdx, target)
                                                        draggingIdx = target
                                                        dragDeltaY = 0f
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                draggingIdx = -1
                                                dragDeltaY = 0f
                                            },
                                            onDragCancel = {
                                                draggingIdx = -1
                                                dragDeltaY = 0f
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    YonsoundIcons.DragHandle,
                                    contentDescription = strings.reorder,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            TrackArtwork(
                                url = track.thumbnailUrl,
                                contentDescription = track.title,
                                modifier = Modifier.size(42.dp),
                                cornerRadius = 10.dp,
                                decodeSizePx = 160
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(
                                    onClick = { if (idx > 0) onReorderTrack(idx, idx - 1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(YonsoundIcons.ChevronUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { if (idx < displayedTracks.lastIndex) onReorderTrack(idx, idx + 1) },
                                    enabled = idx < displayedTracks.lastIndex,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(YonsoundIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = displayedTracks,
                    key = { idx, track -> "pl_trk_${track.id}_$idx" },
                    contentType = { _, _ -> "track_row" }
                ) { idx, track ->
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = displayedTracks.size,
                        cornerRadius = 22.dp,
                        dividerAlpha = 0.6f
                    ) {
                        GroupedTrackRow(
                            track = track,
                            isPlaying = track.id == activeTrackId,
                            isLiked = track.id in likedIds,
                            onClick = { onPlayTrack(track, displayedTracks) },
                            onToggleLike = { onToggleLike(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onRemoveFromCurrent = if (!isMixCollection) {
                                { onRemoveTrack(track) }
                            } else null,
                            onTrackInfo = { onTrackInfo(track) },
                            trackNumber = if (trackLayout != PlaylistTrackLayout.STANDARD) idx + 1 else null,
                            showArtwork = trackLayout != PlaylistTrackLayout.COMPACT,
                            downloadEntry = downloadsById[track.id],
                            onDownloadTrack = onDownloadTrack?.let { cb -> { cb(track) } },
                            onCancelDownload = onCancelDownload?.let { cb -> { cb(track.id) } },
                            onDeleteDownload = onDeleteDownload?.let { cb -> { cb(track.id) } }
                        )
                    }
                }
            }
        }
    }

    CollapsibleMenuContainer(collapsed, onCollapsedChange = { collapsed = it }) {
        AnimatedContent(
            targetState = addMode.isActive,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "playlist_detail_add_mode_header"
        ) { isAddMode ->
            if (isAddMode) {
                PlaylistAddModeHeader(
                    playlistName = addMode.activePlaylistName,
                    trackCount = addMode.trackCount,
                    onDone = addMode.onDone
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val plBackInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onBack,
                        interactionSource = plBackInteraction,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.9.dp, palette.borderColor),
                        pressedScale = 0.89f,
                        modifier = Modifier.size(38.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.ArrowBack,
                            interactionSource = plBackInteraction,
                            contentDescription = strings.back,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isLikedCollection && !isMixCollection && onStartAddMode != null && playlist.tracks.isNotEmpty()) {
                        val plAddSongsInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onStartAddMode,
                            interactionSource = plAddSongsInteraction,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Add,
                                interactionSource = plAddSongsInteraction,
                                contentDescription = strings.t("Tambah lagu", "Add songs"),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (playlist.tracks.isNotEmpty()) {
                        val plSearchInteraction = remember { MutableInteractionSource() }
                        val searchActive = filterOpen || filterQuery.isNotBlank()
                        PastelClickableSurface(
                            onClick = {
                                if (filterOpen) {
                                    filterQuery = ""
                                    filterOpen = false
                                } else {
                                    reorderMode = false
                                    filterOpen = true
                                }
                            },
                            interactionSource = plSearchInteraction,
                            shape = CircleShape,
                            color = if (searchActive) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                            contentColor = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Search,
                                active = searchActive,
                                interactionSource = plSearchInteraction,
                                contentDescription = strings.search,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (!isLikedCollection && !isMixCollection) {
                        Box {
                            val plMoreInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { showPlaylistMenu = true },
                                interactionSource = plMoreInteraction,
                                shape = CircleShape,
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.89f,
                                modifier = Modifier.size(36.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.MoreVert,
                                    active = showPlaylistMenu,
                                    interactionSource = plMoreInteraction,
                                    contentDescription = strings.more,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            if (showPlaylistMenu) {
                                DropdownMenu(
                                    expanded = showPlaylistMenu,
                                    onDismissRequest = { showPlaylistMenu = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    if (onSharePlaylist != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.share) },
                                            leadingIcon = { Icon(YonsoundIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onSharePlaylist()
                                            }
                                        )
                                    }
                                    if (onStartAddMode != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.t("Tambah lagu", "Add songs")) },
                                            leadingIcon = { Icon(YonsoundIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onStartAddMode()
                                            }
                                        )
                                    }
                                    if (onAddPlaylistToFolder != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.t("Tambah ke folder", "Add to folder")) },
                                            leadingIcon = { Icon(YonsoundIcons.FolderMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onAddPlaylistToFolder()
                                            }
                                        )
                                    }
                                    if (onTogglePin != null) {
                                        DropdownMenuItem(
                                            text = { Text(if (playlist.isPinned) strings.unpin else strings.pin) },
                                            leadingIcon = {
                                                AnimatedDualStateIcon(
                                                    icon = YonsoundIcons.Dual.Pin,
                                                    active = playlist.isPinned,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onTogglePin()
                                            }
                                        )
                                    }
                                    if (onExportPlaylist != null) {
                                        DropdownMenuItem(
                                            text = { Text("${strings.exportAction} (.m3u8 / .txt)") },
                                            leadingIcon = { Icon(YonsoundIcons.BackupExport, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onExportPlaylist()
                                            }
                                        )
                                    }
                                    if (playlist.source != PlaylistSource.YOUTUBE_MUSIC) {
                                        DropdownMenuItem(
                                            text = { Text(strings.rename) },
                                            leadingIcon = { Icon(YonsoundIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showPlaylistMenu = false
                                                showRenameDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = {
                                                Icon(
                                                    YonsoundIcons.Delete,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                showPlaylistMenu = false
                                                onDelete()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        QuickInListFilterBar(
            visible = filterOpen,
            query = filterQuery,
            onQueryChange = {
                filterQuery = it
                if (it.isNotBlank()) reorderMode = false
            },
            onClose = {
                filterQuery = ""
                filterOpen = false
            },
            placeholder = strings.t("Cari judul, artis, album, FLAC…", "Filter title, artist, album, FLAC…")
        )

        if (layout.isTwoColumnDetail) {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.38f)
                        .fillMaxHeight()
                        .padding(start = 20.dp, top = 8.dp, bottom = 16.dp)
                ) {
                    heroBlock()
                }
                listContent(Modifier.weight(0.62f).fillMaxHeight())
            }
        } else {
            listContent(Modifier.weight(1f).fillMaxWidth())
        }
    }

    if (showRenameDialog) {
        TextInputDialog(
            title = strings.rename,
            label = strings.t("Nama baru", "New name"),
            initialValue = playlist.title,
            confirmText = strings.save,
            onConfirm = { newName ->
                onRename(newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showRemoveDownloadsConfirm) {
        YonsoundGlassDialog(onDismissRequest = { showRemoveDownloadsConfirm = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = strings.t("Hapus unduhan playlist?", "Remove playlist downloads?"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.t(
                        "Hapus ${strings.songCount(completedDownloadIds.size)} offline dari perangkat? Lagu di dalam playlist tidak akan terhapus.",
                        "Remove ${strings.songCount(completedDownloadIds.size)} offline files from this device? Songs remain in your playlist."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    TextButton(onClick = { showRemoveDownloadsConfirm = false }) {
                        Text(strings.cancel)
                    }
                    Button(
                        onClick = {
                            showRemoveDownloadsConfirm = false
                            onDeleteDownloadedTracks(completedDownloadIds)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(strings.delete)
                    }
                }
            }
        }
    }
}

