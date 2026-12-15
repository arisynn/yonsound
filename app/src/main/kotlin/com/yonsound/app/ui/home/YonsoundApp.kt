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
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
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
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.components.AddToPlaylistSheet
import com.yonsound.app.ui.components.AudioControlsSheetContent
import com.yonsound.app.ui.components.CompactUnifiedBottomDock
import com.yonsound.app.ui.components.FloatingGlassNavigationBar
import com.yonsound.app.ui.components.LocalOfflineDownloads
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.MiniPlayerBar
import com.yonsound.app.ui.components.OfflineDownloadContext
import com.yonsound.app.ui.components.PlaylistAddModeContext
import com.yonsound.app.ui.components.QueueSheetContent
import com.yonsound.app.ui.components.SleepTimerDialog
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.detail.RedesignedAlbumDetailScreen
import com.yonsound.app.ui.detail.RedesignedArtistDetailScreen
import com.yonsound.app.ui.library.FolderDetailScreen
import com.yonsound.app.ui.library.LibraryCategory
import com.yonsound.app.ui.library.MinimalLibraryScreen
import com.yonsound.app.ui.player.LyricsScreen
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.VinylNowPlayingScreen
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.rewind.RewindStoryScreen
import com.yonsound.app.ui.search.SearchDiscoverScreen
import com.yonsound.app.ui.settings.PLAYLIST_IMPORT_MIME_TYPES
import com.yonsound.app.ui.settings.PlaylistFileActionsDialog
import com.yonsound.app.ui.settings.SettingsScreen
import com.yonsound.app.ui.settings.SupportScreen
import com.yonsound.app.ui.settings.YonsoundAccountDialog
import com.yonsound.app.ui.settings.readTextFromUri
import com.yonsound.app.ui.settings.rememberPlaylistFileImportLauncher
import com.yonsound.app.ui.settings.writeTextToUri
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundSplashOverlay
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.mistCanvasBackground
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.app.ui.theme.rememberYonsoundMetrics
import com.yonsound.app.ui.theme.yonsoundBackdropBlur

internal enum class YonsoundTab(val dualIcon: DualStateIcon) {
    HOME(YonsoundIcons.Dual.Home),
    LIBRARY(YonsoundIcons.Dual.Library),
    SEARCH(YonsoundIcons.Dual.Search);

    fun label(strings: YonsoundStrings): String = when (this) {
        HOME -> strings.home
        LIBRARY -> strings.library
        SEARCH -> strings.search
    }
}

internal sealed interface YonsoundRouteKey {
    data object Home : YonsoundRouteKey
    data object Library : YonsoundRouteKey
    data object Search : YonsoundRouteKey
    data class Artist(val id: String, val ownerTab: YonsoundTab) : YonsoundRouteKey
    data class Album(val id: String, val ownerTab: YonsoundTab) : YonsoundRouteKey
    data class Playlist(val id: String) : YonsoundRouteKey
    data class Folder(val id: String) : YonsoundRouteKey
    data class Mix(val id: String) : YonsoundRouteKey
    data class Chart(val id: String) : YonsoundRouteKey
    data object Settings : YonsoundRouteKey
    data object Support : YonsoundRouteKey

    val tabOrdinal: Int
        get() = when (this) {
            Home, Settings, Support, is Mix -> YonsoundTab.HOME.ordinal
            Library, is Playlist, is Folder -> YonsoundTab.LIBRARY.ordinal
            Search, is Chart -> YonsoundTab.SEARCH.ordinal
            is Artist -> ownerTab.ordinal
            is Album -> ownerTab.ordinal
        }

    val isDetail: Boolean
        get() = this is Artist || this is Album || this is Playlist || this is Folder ||
            this is Mix || this is Chart || this is Settings || this is Support
}

internal const val LIKED_PLAYLIST_ID = "__liked_tracks__"

@Composable
internal fun YonsoundApp(
    viewModel: PlayerViewModel,
    isDark: Boolean,
    showSplashOnStart: Boolean
) {
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val flags by viewModel.flags.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val fontPreference by viewModel.fontPreference.collectAsStateWithLifecycle()
    val aodEnabled by viewModel.aodEnabled.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val strings = LocalYonsoundStrings.current
    val listeningHistory by viewModel.listeningHistory.collectAsStateWithLifecycle()
    val rewindWeekSummary = remember(listeningHistory) {
        viewModel.getRewindSummary(RewindPeriod.THIS_WEEK)
    }
    val rewindMonthSummary = remember(listeningHistory) {
        viewModel.getRewindSummary(RewindPeriod.THIS_MONTH)
    }
    val rewindAllTimeSummary = remember(listeningHistory) {
        viewModel.getRewindSummary(RewindPeriod.ALL_TIME)
    }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchTab by viewModel.searchTab.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
    val topResult by viewModel.topResult.collectAsStateWithLifecycle()
    val localFuzzyTracks by viewModel.localFuzzyTracks.collectAsStateWithLifecycle()
    val localAudio by viewModel.localAudio.collectAsStateWithLifecycle()
    val syncingPlaylistIds by viewModel.syncingPlaylistIds.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val artistCatalog by viewModel.artistCatalog.collectAsStateWithLifecycle()
    val albumCatalog by viewModel.albumCatalog.collectAsStateWithLifecycle()
    val exploreListState = rememberLazyListState()
    val searchResultsListState = rememberLazyListState()
    val searchTerm = query.trim()
    var previousSearchTerm by rememberSaveable { mutableStateOf(searchTerm) }
    LaunchedEffect(searchTerm, searchTab) {
        if (previousSearchTerm != searchTerm) {
            searchResultsListState.scrollToItem(0)
            previousSearchTerm = searchTerm
        }
    }
    val homeRecs by viewModel.homeRecs.collectAsStateWithLifecycle()
    val homeLoading by viewModel.homeLoading.collectAsStateWithLifecycle()
    val discoverFeed by viewModel.discoverFeed.collectAsStateWithLifecycle()
    val discoverLoading by viewModel.discoverLoading.collectAsStateWithLifecycle()
    val loadedCharts by viewModel.loadedCharts.collectAsStateWithLifecycle()
    val loadingChartId by viewModel.loadingChartId.collectAsStateWithLifecycle()
    val proxySettings by viewModel.proxySettings.collectAsStateWithLifecycle()
    val proxySettingsBusy by viewModel.proxySettingsBusy.collectAsStateWithLifecycle()
    val streamingSettings by viewModel.streamingSettings.collectAsStateWithLifecycle()
    val streamingMetrics by viewModel.streamingMetrics.collectAsStateWithLifecycle()
    val streamSourceHealth by viewModel.streamSourceHealth.collectAsStateWithLifecycle()
    val offlineDownloads by viewModel.offlineDownloads.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val activeAddToPlaylistId by viewModel.activeAddToPlaylistId.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }

    var currentTab by rememberSaveable { mutableStateOf(YonsoundTab.HOME) }
    var showSettingsPage by rememberSaveable { mutableStateOf(false) }
    var showSupportScreen by rememberSaveable { mutableStateOf(false) }
    var selectedLibraryCategory by rememberSaveable { mutableStateOf<LibraryCategory?>(null) }
    var openedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var openedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var openedMixId by rememberSaveable { mutableStateOf<String?>(null) }
    var openedChartId by rememberSaveable { mutableStateOf<String?>(null) }
    var trackInfoTarget by remember { mutableStateOf<TrackItem?>(null) }
    var showSplash by rememberSaveable { mutableStateOf(showSplashOnStart) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showRewind by rememberSaveable { mutableStateOf(false) }
    var selectedRewindPeriod by rememberSaveable { mutableStateOf(RewindPeriod.THIS_MONTH) }
    var showAudioControlsSheet by rememberSaveable { mutableStateOf(false) }
    var showYtLoginDialog by rememberSaveable { mutableStateOf(false) }

    // Safety net (Point 3): never allow Now Playing overlay or backdrop blur to get stuck when queue becomes empty
    LaunchedEffect(playback.currentTrack) {
        if (playback.currentTrack == null) {
            showNowPlaying = false
            showLyrics = false
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            val needsAuth = msg.contains("verifikasi", ignoreCase = true) ||
                msg.contains("verification", ignoreCase = true)
            val result = snackbar.showSnackbar(
                message = msg,
                actionLabel = if (needsAuth && !auth.isSignedIn) strings.signIn else null,
                duration = if (needsAuth) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && needsAuth) {
                showYtLoginDialog = true
            }
        }
    }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showImportUrlDialog by rememberSaveable { mutableStateOf(false) }
    var showSleepTimerDialog by rememberSaveable { mutableStateOf(false) }
    var trackToAddToPlaylist by remember { mutableStateOf<TrackItem?>(null) }
    var folderPickerEntryTarget by remember { mutableStateOf<FolderEntryRef?>(null) }
    var showCreateFolderForPicker by rememberSaveable { mutableStateOf(false) }
    var exportPlaylistTarget by remember { mutableStateOf<PlaylistItem?>(null) }

    val appContext = LocalContext.current
    val appUriHandler = LocalUriHandler.current
    val fileIoScope = rememberCoroutineScope()

    val importPlaylistFileLauncher = rememberPlaylistFileImportLauncher { uri, displayName, extension ->
        fileIoScope.launch {
            val textResult = withContext(Dispatchers.IO) { readTextFromUri(appContext, uri) }
            textResult.fold(
                onSuccess = { content -> viewModel.importPlaylistFromText(displayName, content, extension) },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membaca file playlist.") }
            )
        }
    }

    val handleExportBackupToUri: (Uri) -> Unit = { uri ->
        fileIoScope.launch {
            val jsonResult = viewModel.exportLibraryBackupJson()
            jsonResult.fold(
                onSuccess = { json ->
                    val writeRes = withContext(Dispatchers.IO) { writeTextToUri(appContext, uri, json) }
                    writeRes.fold(
                        onSuccess = { viewModel.emitMessage("Cadangan pustaka berhasil disimpan.") },
                        onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file cadangan.") }
                    )
                },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membuat cadangan pustaka.") }
            )
        }
    }

    val handleRestoreBackupFromUri: (Uri) -> Unit = { uri ->
        fileIoScope.launch {
            val readRes = withContext(Dispatchers.IO) { readTextFromUri(appContext, uri) }
            readRes.fold(
                onSuccess = { json -> viewModel.restoreLibraryBackupJson(json) },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membaca file cadangan.") }
            )
        }
    }

    val libraryExportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) handleExportBackupToUri(uri)
    }

    val libraryRestoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) handleRestoreBackupFromUri(uri)
    }

    val likedIds = remember(library.likedTracks) { library.likedTracks.map { it.id }.toSet() }

    fun closeRewind() {
        showRewind = false
        viewModel.stopRewindSoundtrack()
    }

    val isArtistOpen = artistCatalog != null
    val isAlbumOpen = albumCatalog != null
    BackHandler(
        enabled = showRewind || showLyrics || (showNowPlaying && playback.currentTrack != null) ||
            showSupportScreen || isAlbumOpen || isArtistOpen || openedMixId != null ||
            openedChartId != null || openedPlaylistId != null || openedFolderId != null ||
            selectedLibraryCategory != null || showSettingsPage
    ) {
        when {
            showRewind -> closeRewind()
            showLyrics -> showLyrics = false
            showNowPlaying && playback.currentTrack != null -> showNowPlaying = false
            showSupportScreen -> showSupportScreen = false
            isAlbumOpen -> viewModel.closeAlbum()
            isArtistOpen -> viewModel.closeArtist()
            openedMixId != null -> openedMixId = null
            openedChartId != null -> openedChartId = null
            openedPlaylistId != null -> openedPlaylistId = null
            openedFolderId != null -> openedFolderId = null
            selectedLibraryCategory != null -> selectedLibraryCategory = null
            showSettingsPage -> showSettingsPage = false
        }
    }

    val selectTab: (YonsoundTab) -> Unit = { tab ->
        if (tab == currentTab) {
            // Re-tapping active tab cleanly pops back to tab root
            viewModel.closeAlbum()
            viewModel.closeArtist()
            showSupportScreen = false
            showSettingsPage = false
            openedMixId = null
            openedChartId = null
            if (tab == YonsoundTab.LIBRARY) {
                openedPlaylistId = null
                openedFolderId = null
                selectedLibraryCategory = null
            }
        } else {
            currentTab = tab
            showSupportScreen = false
            showSettingsPage = false
            openedMixId = null
            openedChartId = null
            viewModel.closeAlbum()
            viewModel.closeArtist()
            if (tab != YonsoundTab.LIBRARY) {
                openedPlaylistId = null
                openedFolderId = null
                selectedLibraryCategory = null
            }
        }
    }
    val hasModalBlurOverlay = (showNowPlaying && playback.currentTrack != null) ||
        (showLyrics && playback.currentTrack != null) || showRewind || showQueueSheet ||
        showAudioControlsSheet || showCreatePlaylistDialog || showCreateFolderForPicker ||
        showImportUrlDialog || showSleepTimerDialog || trackToAddToPlaylist != null ||
        folderPickerEntryTarget != null || trackInfoTarget != null

    val activeAddPlaylist = remember(activeAddToPlaylistId, library.playlists) {
        activeAddToPlaylistId?.let { targetId ->
            library.playlists.firstOrNull { it.id == targetId }
        }
    }
    LaunchedEffect(activeAddToPlaylistId, activeAddPlaylist) {
        if (activeAddToPlaylistId != null && activeAddPlaylist == null) {
            viewModel.finishPlaylistAddMode()
        }
    }
    val addModeContext = remember(activeAddPlaylist) {
        if (activeAddPlaylist == null) {
            PlaylistAddModeContext()
        } else {
            PlaylistAddModeContext(
                activePlaylistId = activeAddPlaylist.id,
                activePlaylistName = activeAddPlaylist.title,
                activeTrackIds = activeAddPlaylist.tracks.mapTo(HashSet()) { it.id },
                trackCount = activeAddPlaylist.tracks.size,
                onToggleTrack = viewModel::toggleTrackInActivePlaylist,
                onDone = {
                    val targetId = viewModel.finishPlaylistAddMode()
                    viewModel.closeAlbum()
                    viewModel.closeArtist()
                    showSupportScreen = false
                    showSettingsPage = false
                    openedMixId = null
                    openedChartId = null
                    openedFolderId = null
                    selectedLibraryCategory = null
                    if (targetId != null) {
                        currentTab = YonsoundTab.LIBRARY
                        openedPlaylistId = targetId
                    }
                }
            )
        }
    }
    val offlineDownloadContext = remember(offlineDownloads) {
        OfflineDownloadContext(
            entriesByTrackId = offlineDownloads.entries.associateBy { it.track.id },
            onDownloadTrack = viewModel::downloadTrack,
            onCancelDownload = viewModel::cancelDownload,
            onDeleteDownload = viewModel::deleteDownload
        )
    }

    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.64f).dp.coerceIn(320.dp, 620.dp)

    BoxWithConstraints(Modifier.fillMaxSize().mistCanvasBackground(isDark = isDark)) {
        val layout = remember(maxWidth, maxHeight) { YonsoundLayoutSpec(maxWidth, maxHeight) }
        val metrics = rememberYonsoundMetrics(layout)
        val sideNavigation = layout.useNavigationRail
        CompositionLocalProvider(
            LocalYonsoundMetrics provides metrics,
            LocalPlaylistAddMode provides addModeContext,
            LocalOfflineDownloads provides offlineDownloadContext
        ) {
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = layout.contentMaxWidth)
                .fillMaxSize()
                .yonsoundBackdropBlur(enabled = hasModalBlurOverlay, radiusDp = 16.dp)
        ) {
            if (sideNavigation) {
                NavigationRail(
                    containerColor = rememberGlassPalette(emphasized = true).fillBase.copy(alpha = 0.94f),
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(Modifier.height(10.dp))
                    val colors = NavigationRailItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    YonsoundTab.entries.forEach { tab ->
                        val tabSelected = currentTab == tab && !showSettingsPage
                        val railInteraction = remember(tab) { MutableInteractionSource() }
                        NavigationRailItem(
                            selected = tabSelected,
                            onClick = { selectTab(tab) },
                            interactionSource = railInteraction,
                            icon = {
                                PressableDualStateIcon(
                                    icon = tab.dualIcon,
                                    active = tabSelected,
                                    interactionSource = railInteraction,
                                    contentDescription = tab.label(strings),
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                ProvideClampedFontScale(1.1f) {
                                    Text(tab.label(strings), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            colors = colors
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val settingsRailInteraction = remember { MutableInteractionSource() }
                    NavigationRailItem(
                        selected = showSettingsPage,
                        onClick = {
                            viewModel.closeAlbum()
                            viewModel.closeArtist()
                            currentTab = YonsoundTab.HOME
                            showSettingsPage = true
                        },
                        interactionSource = settingsRailInteraction,
                        icon = {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Settings,
                                active = showSettingsPage,
                                interactionSource = settingsRailInteraction,
                                contentDescription = strings.settings,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        label = {
                            ProvideClampedFontScale(1.1f) {
                                Text(strings.settings, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        colors = colors
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            val hasTrack = playback.currentTrack != null
            var dockCollapsed by rememberSaveable { mutableStateOf(false) }
            var scrollAccumPx by remember { mutableFloatStateOf(0f) }
            var lastDockToggleAtMs by remember { mutableStateOf(0L) }
            val dockDensity = LocalDensity.current
            val collapseThresholdPx = with(dockDensity) { 28.dp.toPx() }
            val expandThresholdPx = with(dockDensity) { 20.dp.toPx() }
            val accumCapPx = collapseThresholdPx * 2f
            LaunchedEffect(
                hasTrack,
                currentTab,
                openedPlaylistId,
                openedFolderId,
                openedMixId,
                openedChartId,
                showSettingsPage,
                showSupportScreen,
                isArtistOpen,
                isAlbumOpen,
                artistCatalog?.artist?.id,
                albumCatalog?.album?.id
            ) {
                dockCollapsed = false
                scrollAccumPx = 0f
                lastDockToggleAtMs = 0L
            }
            val dockNestedScroll = remember(hasTrack, sideNavigation, collapseThresholdPx, expandThresholdPx) {
                object : NestedScrollConnection {
                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource
                    ): Offset {
                        if (sideNavigation || !hasTrack) return Offset.Zero
                        val now = SystemClock.uptimeMillis()
                        if (now - lastDockToggleAtMs < 220L) return Offset.Zero

                        if (!dockCollapsed) {
                            // Accumulate every slow/fast downward scroll frame (UserInput + fling) ONLY from actual scrollable content (consumed.y).
                            // Slight opposite micro-jitter decays smoothly instead of wiping accumulated progress.
                            val delta = if (consumed.y < 0f) consumed.y else (consumed.y + available.y).coerceAtLeast(0f)
                            if (delta != 0f) {
                                scrollAccumPx = (scrollAccumPx + delta).coerceIn(-accumCapPx, 0f)
                                if (scrollAccumPx <= -collapseThresholdPx) {
                                    dockCollapsed = true
                                    scrollAccumPx = 0f
                                    lastDockToggleAtMs = now
                                }
                            }
                        } else {
                            // Expand on ANY upward scroll or fling (including overscroll at top of list so dock NEVER gets stuck).
                            val upDy = consumed.y + available.y
                            val delta = if (upDy > 0f) upDy else consumed.y.coerceAtMost(0f)
                            if (delta != 0f) {
                                scrollAccumPx = (scrollAccumPx + delta).coerceIn(0f, accumCapPx)
                                if (scrollAccumPx >= expandThresholdPx) {
                                    dockCollapsed = false
                                    scrollAccumPx = 0f
                                    lastDockToggleAtMs = now
                                }
                            }
                        }
                        return Offset.Zero
                    }
                }
            }
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .nestedScroll(dockNestedScroll),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(snackbar) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(16.dp)
                        )
                    }
                },
                bottomBar = {
                    var lastRenderedPlayback by remember { mutableStateOf(playback) }
                    if (playback.currentTrack != null) {
                        lastRenderedPlayback = playback
                    }
                    if (hasTrack || !sideNavigation) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                                .navigationBarsPadding()
                        ) {
                            AnimatedContent(
                                targetState = !sideNavigation && hasTrack && dockCollapsed,
                                transitionSpec = {
                                    (fadeIn(
                                        tween(220, easing = YonsoundMotion.EmphasizedDecelerate)
                                    ) + slideInVertically(
                                        spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                                    ) { fullHeight -> if (targetState) fullHeight / 3 else -fullHeight / 5 }).togetherWith(
                                        fadeOut(
                                            tween(150, easing = YonsoundMotion.EmphasizedAccelerate)
                                        ) + slideOutVertically(
                                            tween(170, easing = YonsoundMotion.EmphasizedAccelerate)
                                        ) { fullHeight -> if (targetState) -fullHeight / 5 else fullHeight / 3 }
                                    ).using(
                                        SizeTransform(
                                            clip = false,
                                            sizeAnimationSpec = { _, _ ->
                                                spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                                            }
                                        )
                                    )
                                },
                                label = "bottom_dock_mode"
                            ) { isUnifiedCompact ->
                                if (isUnifiedCompact) {
                                    CompactUnifiedBottomDock(
                                        currentTab = currentTab,
                                        playback = if (hasTrack) playback else lastRenderedPlayback,
                                        isResolving = flags.isResolvingStream,
                                        onExpandDock = {
                                            dockCollapsed = false
                                            scrollAccumPx = 0f
                                        },
                                        onQuickRightAction = {
                                            dockCollapsed = false
                                            scrollAccumPx = 0f
                                            selectTab(
                                                if (currentTab == YonsoundTab.SEARCH) YonsoundTab.HOME
                                                else YonsoundTab.SEARCH
                                            )
                                        },
                                        onOpenPlayer = { showNowPlaying = true },
                                        onPrevious = viewModel::skipPrevious,
                                        onTogglePlay = viewModel::togglePlayPause,
                                        onNext = viewModel::skipNext
                                    )
                                } else {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        AnimatedVisibility(
                                            visible = hasTrack,
                                            enter = slideInVertically(
                                                spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
                                            ) { it / 2 } + expandVertically(
                                                spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                                            ) + fadeIn(tween(220, easing = YonsoundMotion.EmphasizedDecelerate)),
                                            exit = slideOutVertically(
                                                tween(190, easing = YonsoundMotion.EmphasizedAccelerate)
                                            ) { it / 2 } + shrinkVertically(
                                                tween(200, easing = YonsoundMotion.EmphasizedAccelerate)
                                            ) + fadeOut(tween(150))
                                        ) {
                                            MiniPlayerBar(
                                                playback = if (hasTrack) playback else lastRenderedPlayback,
                                                isResolving = flags.isResolvingStream,
                                                onOpen = { showNowPlaying = true },
                                                onPrevious = viewModel::skipPrevious,
                                                onTogglePlay = viewModel::togglePlayPause,
                                                onNext = viewModel::skipNext
                                            )
                                        }
                                        if (!sideNavigation) {
                                            FloatingGlassNavigationBar(
                                                currentTab = currentTab,
                                                onSelectTab = selectTab
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                val activeRoute: YonsoundRouteKey = when {
                    showSupportScreen ->
                        YonsoundRouteKey.Support
                    isAlbumOpen && albumCatalog != null ->
                        YonsoundRouteKey.Album("album:${albumCatalog!!.album.id}", currentTab)
                    isArtistOpen && artistCatalog != null ->
                        YonsoundRouteKey.Artist("artist:${normalizeArtistKey(artistCatalog!!.artist.name)}", currentTab)
                    openedMixId != null ->
                        YonsoundRouteKey.Mix(openedMixId!!)
                    openedChartId != null ->
                        YonsoundRouteKey.Chart(openedChartId!!)
                    currentTab == YonsoundTab.LIBRARY && openedPlaylistId != null ->
                        YonsoundRouteKey.Playlist(openedPlaylistId!!)
                    currentTab == YonsoundTab.LIBRARY && openedFolderId != null ->
                        YonsoundRouteKey.Folder(openedFolderId!!)
                    showSettingsPage ->
                        YonsoundRouteKey.Settings
                    currentTab == YonsoundTab.HOME -> YonsoundRouteKey.Home
                    currentTab == YonsoundTab.LIBRARY -> YonsoundRouteKey.Library
                    else -> YonsoundRouteKey.Search
                }

                val openRewindStory: () -> Unit = {
                    selectedRewindPeriod = when {
                        !rewindMonthSummary.isEmpty -> RewindPeriod.THIS_MONTH
                        !rewindWeekSummary.isEmpty -> RewindPeriod.THIS_WEEK
                        else -> RewindPeriod.ALL_TIME
                    }
                    showRewind = true
                }

                Box(Modifier.fillMaxSize().padding(innerPadding)) {
                    AnimatedContent(
                        targetState = activeRoute,
                        transitionSpec = {
                            when {
                                targetState.tabOrdinal == initialState.tabOrdinal &&
                                    (targetState.isDetail || initialState.isDetail) -> {
                                    YonsoundMotion.subpageTransition(enteringDetail = targetState.isDetail)
                                }
                                else -> {
                                    YonsoundMotion.tabTransition(forward = targetState.tabOrdinal >= initialState.tabOrdinal)
                                }
                            }
                        },
                        label = "main_screen_route"
                    ) { route ->
                        when (route) {
                            is YonsoundRouteKey.Mix -> {
                                val mix = (homeRecs.mixes + discoverFeed.hotMixes).firstOrNull { it.id == route.id }
                                if (mix != null) {
                                    val mixAsPlaylist = remember(mix) {
                                        PlaylistItem(
                                            id = mix.id,
                                            title = mix.title,
                                            subtitle = mix.subtitle,
                                            thumbnailUrl = mix.coverUrls.firstOrNull() ?: mix.tracks.firstOrNull()?.thumbnailUrl,
                                            tracks = mix.tracks,
                                            source = PlaylistSource.LOCAL
                                        )
                                    }
                                    PlaylistDetailScreen(
                                        playlist = mixAsPlaylist,
                                        isLikedCollection = false,
                                        isMixCollection = true,
                                        mixCoverUrls = mix.coverUrls,
                                        layout = layout,
                                        activeTrackId = playback.currentTrack?.id,
                                        likedIds = likedIds,
                                        onBack = { openedMixId = null },
                                        onPlayTrack = { track, orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { mix.tracks }
                                            val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            viewModel.playSmartMix(mix.copy(tracks = queue), startIndex = idx, shuffle = false)
                                        },
                                        onPlayAll = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { mix.tracks }
                                            viewModel.playSmartMix(mix.copy(tracks = queue), startIndex = 0, shuffle = false)
                                        },
                                        onShufflePlay = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { mix.tracks }
                                            viewModel.playSmartMix(mix.copy(tracks = queue), startIndex = 0, shuffle = true)
                                        },
                                        onToggleLike = viewModel::toggleLike,
                                        onAddToQueue = viewModel::addToQueue,
                                        onPlayNext = viewModel::playNextInQueue,
                                        onAddToPlaylist = { trackToAddToPlaylist = it },
                                        onTrackInfo = { trackInfoTarget = it },
                                        onRemoveTrack = {},
                                        onRename = {},
                                        onDelete = {}
                                    )
                                } else {
                                    LaunchedEffect(route.id) { openedMixId = null }
                                }
                            }

                            is YonsoundRouteKey.Chart -> {
                                val chart = loadedCharts[route.id]
                                if (chart != null && chart.tracks.isNotEmpty()) {
                                    val chartCovers = remember(chart.tracks) {
                                        chart.tracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                                    }
                                    val chartAsPlaylist = remember(chart) {
                                        PlaylistItem(
                                            id = chart.id,
                                            title = chart.title,
                                            subtitle = "${chart.source.displayName} · ${strings.songCount(chart.tracks.size)}",
                                            thumbnailUrl = chart.tracks.firstOrNull()?.thumbnailUrl,
                                            tracks = chart.tracks,
                                            source = PlaylistSource.LOCAL
                                        )
                                    }
                                    PlaylistDetailScreen(
                                        playlist = chartAsPlaylist,
                                        isLikedCollection = false,
                                        isMixCollection = true,
                                        mixCoverUrls = chartCovers,
                                        forceNumberedDefault = true,
                                        layout = layout,
                                        activeTrackId = playback.currentTrack?.id,
                                        likedIds = likedIds,
                                        onBack = { openedChartId = null },
                                        onPlayTrack = { track, orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { chart.tracks }
                                            val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = idx,
                                                shuffle = false,
                                                playlistTitle = chart.title,
                                                contextType = PlaybackContextType.CHART
                                            )
                                        },
                                        onPlayAll = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { chart.tracks }
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = 0,
                                                shuffle = false,
                                                playlistTitle = chart.title,
                                                contextType = PlaybackContextType.CHART
                                            )
                                        },
                                        onShufflePlay = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { chart.tracks }
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = 0,
                                                shuffle = true,
                                                playlistTitle = chart.title,
                                                contextType = PlaybackContextType.CHART
                                            )
                                        },
                                        onToggleLike = viewModel::toggleLike,
                                        onAddToQueue = viewModel::addToQueue,
                                        onPlayNext = viewModel::playNextInQueue,
                                        onAddToPlaylist = { trackToAddToPlaylist = it },
                                        onTrackInfo = { trackInfoTarget = it },
                                        onRemoveTrack = {},
                                        onRename = {},
                                        onDelete = {}
                                    )
                                } else {
                                    LaunchedEffect(route.id) { openedChartId = null }
                                }
                            }

                            is YonsoundRouteKey.Playlist -> {
                                val isLikedView = route.id == LIKED_PLAYLIST_ID
                                val playlist = if (isLikedView) {
                                    PlaylistItem(
                                        id = LIKED_PLAYLIST_ID,
                                        title = strings.liked,
                                        subtitle = strings.songCount(library.likedTracks.size),
                                        thumbnailUrl = library.likedTracks.firstOrNull()?.thumbnailUrl,
                                        tracks = library.likedTracks,
                                        source = PlaylistSource.LOCAL
                                    )
                                } else {
                                    library.playlists.firstOrNull { it.id == route.id }
                                }
                                if (playlist != null) {
                                    val isLinkedPublic = !isLikedView &&
                                        playlist.source == PlaylistSource.IMPORTED &&
                                        !playlist.remoteId.isNullOrBlank()
                                    LaunchedEffect(playlist.id, isLinkedPublic) {
                                        if (isLinkedPublic) {
                                            viewModel.syncImportedPlaylist(playlist.id, silent = true)
                                        }
                                    }
                                    PlaylistDetailScreen(
                                        playlist = playlist,
                                        isLikedCollection = isLikedView,
                                        layout = layout,
                                        activeTrackId = playback.currentTrack?.id,
                                        likedIds = likedIds,
                                        onBack = { openedPlaylistId = null },
                                        onPlayTrack = { track, orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { playlist.tracks }
                                            val idx = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = idx,
                                                shuffle = false,
                                                playlistTitle = playlist.title,
                                                contextType = if (isLikedView) PlaybackContextType.LIKED else PlaybackContextType.PLAYLIST
                                            )
                                        },
                                        onPlayAll = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { playlist.tracks }
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = 0,
                                                shuffle = false,
                                                playlistTitle = playlist.title,
                                                contextType = if (isLikedView) PlaybackContextType.LIKED else PlaybackContextType.PLAYLIST
                                            )
                                        },
                                        onShufflePlay = { orderedTracks ->
                                            val queue = orderedTracks.ifEmpty { playlist.tracks }
                                            viewModel.playPlaylist(
                                                queue = queue,
                                                startIndex = 0,
                                                shuffle = true,
                                                playlistTitle = playlist.title,
                                                contextType = if (isLikedView) PlaybackContextType.LIKED else PlaybackContextType.PLAYLIST
                                            )
                                        },
                                        onToggleLike = viewModel::toggleLike,
                                        onAddToQueue = viewModel::addToQueue,
                                        onPlayNext = viewModel::playNextInQueue,
                                        onAddToPlaylist = { trackToAddToPlaylist = it },
                                        onTrackInfo = { trackInfoTarget = it },
                                        onTogglePin = if (!isLikedView) {
                                            { viewModel.togglePinPlaylist(playlist.id) }
                                        } else null,
                                        onReorderTrack = if (!isLikedView && playlist.source != PlaylistSource.YOUTUBE_MUSIC) {
                                            { from, to -> viewModel.reorderPlaylistTrack(playlist.id, from, to) }
                                        } else null,
                                        onReverseOrder = if (!isLikedView && playlist.source != PlaylistSource.YOUTUBE_MUSIC) {
                                            { viewModel.reversePlaylistTracks(playlist.id) }
                                        } else null,
                                        onSyncPlaylist = if (isLinkedPublic) {
                                            { viewModel.syncImportedPlaylist(playlist.id, silent = false) }
                                        } else null,
                                        isSyncingPlaylist = playlist.id in syncingPlaylistIds,
                                        onRemoveTrack = { track ->
                                            if (isLikedView) viewModel.toggleLike(track)
                                            else viewModel.removeTrackFromPlaylist(playlist.id, track.id)
                                        },
                                        onRename = { newName -> viewModel.renamePlaylist(playlist.id, newName) },
                                        onDelete = {
                                            viewModel.deletePlaylist(playlist.id)
                                            openedPlaylistId = null
                                        },
                                        onExportPlaylist = if (!isLikedView) {
                                            { exportPlaylistTarget = playlist }
                                        } else null,
                                        offlineDownloads = offlineDownloads,
                                        onDownloadTracks = viewModel::downloadTracks,
                                        onDeleteDownloadedTracks = viewModel::deleteDownloads,
                                        onDownloadTrack = viewModel::downloadTrack,
                                        onCancelDownload = viewModel::cancelDownload,
                                        onDeleteDownload = viewModel::deleteDownload,
                                        onAddPlaylistToFolder = if (!isLikedView) {
                                            {
                                                folderPickerEntryTarget = FolderEntryRef(
                                                    type = FolderEntryType.PLAYLIST,
                                                    id = playlist.id,
                                                    title = playlist.title,
                                                    subtitle = strings.songCount(playlist.tracks.size),
                                                    artworkUrl = playlist.thumbnailUrl
                                                        ?: playlist.tracks.firstOrNull()?.thumbnailUrl.orEmpty()
                                                )
                                            }
                                        } else null,
                                        onStartAddMode = if (!isLikedView && playlist.source != PlaylistSource.YOUTUBE_MUSIC) {
                                            {
                                                viewModel.startPlaylistAddMode(playlist.id)
                                                openedPlaylistId = null
                                                currentTab = YonsoundTab.SEARCH
                                            }
                                        } else null
                                    )
                                } else {
                                    LaunchedEffect(route.id) { openedPlaylistId = null }
                                }
                            }

                            is YonsoundRouteKey.Folder -> {
                                val folder = library.folders.firstOrNull { it.id == route.id }
                                if (folder != null) {
                                    val knownAlbums = remember(library.savedAlbums, discoverFeed.hotAlbums) {
                                        (library.savedAlbums + discoverFeed.hotAlbums).distinctBy { it.id }
                                    }
                                    val knownArtists = remember(library.likedArtists, discoverFeed.hotArtists) {
                                        (library.likedArtists + discoverFeed.hotArtists).distinctBy { it.id }
                                    }
                                    FolderDetailScreen(
                                        folder = folder,
                                        library = library,
                                        layout = layout,
                                        offlineDownloads = offlineDownloads,
                                        knownAlbums = knownAlbums,
                                        knownArtists = knownArtists,
                                        onBack = { openedFolderId = null },
                                        onPlayInOrder = viewModel::playFolderSequential,
                                        onShuffleAll = viewModel::playFolderShuffled,
                                        onDownloadFolder = viewModel::downloadFolder,
                                        onRenameFolder = { newName -> viewModel.renameFolder(folder.id, newName) },
                                        onTogglePin = { viewModel.togglePinFolder(folder.id) },
                                        onDeleteFolder = {
                                            viewModel.deleteFolder(folder.id)
                                            openedFolderId = null
                                        },
                                        onAddEntry = { entry -> viewModel.addEntryToFolder(folder.id, entry) },
                                        onRemoveEntry = { type, entryId ->
                                            viewModel.removeEntryFromFolder(folder.id, type, entryId)
                                        },
                                        onReorderEntries = { ordered ->
                                            viewModel.reorderFolderEntries(folder.id, ordered)
                                        },
                                        onOpenPlaylist = { playlistId ->
                                            openedPlaylistId = playlistId
                                        },
                                        onOpenAlbum = viewModel::openAlbum,
                                        onOpenArtist = { artist ->
                                            if (artist.id.startsWith("lib_") || artist.id.startsWith("local_") || artist.id.startsWith("lookup:")) {
                                                viewModel.openArtistByName(artist.name, artist.thumbnailUrl)
                                            } else {
                                                viewModel.openArtist(artist)
                                            }
                                        }
                                    )
                                } else {
                                    LaunchedEffect(route.id) { openedFolderId = null }
                                }
                            }

                            YonsoundRouteKey.Support -> {
                                SupportScreen(
                                    onBack = { showSupportScreen = false }
                                )
                            }

                            is YonsoundRouteKey.Artist -> {
                                artistCatalog?.let { catalog ->
                                    val isArtistLiked = remember(library.likedArtists, catalog.artist) {
                                        val targetName = normalizeArtistKey(catalog.artist.name)
                                        library.likedArtists.any {
                                            it.id == catalog.artist.id || normalizeArtistKey(it.name) == targetName
                                        }
                                    }
                                    RedesignedArtistDetailScreen(
                                        catalog = catalog,
                                        layout = layout,
                                        activeTrackId = playback.currentTrack?.id,
                                        likedIds = likedIds,
                                        onBack = viewModel::closeArtist,
                                        onRetry = viewModel::retryArtist,
                                        onPlay = { index, shuffle ->
                                            viewModel.playQueue(
                                                queue = catalog.tracks,
                                                startIndex = index,
                                                shuffle = shuffle,
                                                artistOnly = true,
                                                contextType = PlaybackContextType.ARTIST,
                                                contextTitle = catalog.artist.name
                                            )
                                        },
                                        onOpenAlbum = viewModel::openAlbum,
                                        onToggleLike = viewModel::toggleLike,
                                        onAddToQueue = viewModel::addToQueue,
                                        onPlayNext = viewModel::playNextInQueue,
                                        onAddToPlaylist = { trackToAddToPlaylist = it },
                                        isArtistLiked = isArtistLiked,
                                        onToggleLikeArtist = { viewModel.toggleLikeArtist(catalog.artist) },
                                        onStartArtistRadio = if (catalog.tracks.isNotEmpty()) {
                                            { viewModel.startArtistRadio(catalog.tracks, catalog.artist.name) }
                                        } else null,
                                        onAddArtistToFolder = {
                                            folderPickerEntryTarget = FolderEntryRef(
                                                type = FolderEntryType.ARTIST,
                                                id = catalog.artist.id,
                                                title = catalog.artist.name,
                                                subtitle = "",
                                                artworkUrl = catalog.artist.thumbnailUrl.orEmpty()
                                            )
                                        },
                                        onTrackInfo = { trackInfoTarget = it }
                                    )
                                }
                            }

                            is YonsoundRouteKey.Album -> {
                                albumCatalog?.let { catalog ->
                                    val isAlbumSaved = remember(library.savedAlbums, catalog.album) {
                                        val targetArtist = normalizeArtistKey(catalog.album.artist)
                                        library.savedAlbums.any {
                                            it.id == catalog.album.id || (
                                                it.title.equals(catalog.album.title, ignoreCase = true) &&
                                                    normalizeArtistKey(it.artist) == targetArtist
                                                )
                                        }
                                    }
                                    RedesignedAlbumDetailScreen(
                                        catalog = catalog,
                                        layout = layout,
                                        activeTrackId = playback.currentTrack?.id,
                                        likedIds = likedIds,
                                        onBack = viewModel::closeAlbum,
                                        onRetry = viewModel::retryAlbum,
                                        onPlay = { index, shuffle ->
                                            viewModel.playQueue(
                                                queue = catalog.tracks,
                                                startIndex = index,
                                                shuffle = shuffle,
                                                contextType = PlaybackContextType.ALBUM,
                                                contextTitle = catalog.album.title
                                            )
                                        },
                                        onAddAlbumToQueue = { viewModel.addTracksToQueue(catalog.tracks) },
                                        onOpenArtistByName = { name, thumb ->
                                            viewModel.closeAlbum()
                                            viewModel.openArtistByName(name, thumb)
                                        },
                                        onToggleLike = viewModel::toggleLike,
                                        onAddToQueue = viewModel::addToQueue,
                                        onPlayNext = viewModel::playNextInQueue,
                                        onAddToPlaylist = { trackToAddToPlaylist = it },
                                        isAlbumSaved = isAlbumSaved,
                                        onToggleSaveAlbum = { viewModel.toggleSaveAlbum(catalog.album) },
                                        onOpenArtist = {
                                            viewModel.closeAlbum()
                                            viewModel.openArtistByName(catalog.album.artist, catalog.album.thumbnailUrl)
                                        },
                                        onShareAlbum = {
                                            val text = "${catalog.album.title} — ${catalog.album.artist} di YonSound"
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, text)
                                            }
                                            runCatching {
                                                appContext.startActivity(Intent.createChooser(sendIntent, strings.share))
                                            }
                                        },
                                        onDownloadAlbum = if (catalog.tracks.isNotEmpty()) {
                                            { viewModel.downloadTracks(catalog.tracks) }
                                        } else null,
                                        onAddAlbumToFolder = {
                                            folderPickerEntryTarget = FolderEntryRef(
                                                type = FolderEntryType.ALBUM,
                                                id = catalog.album.id,
                                                title = catalog.album.title,
                                                subtitle = catalog.album.artist,
                                                artworkUrl = catalog.album.thumbnailUrl.orEmpty()
                                            )
                                        },
                                        onTrackInfo = { trackInfoTarget = it }
                                    )
                                }
                            }

                            YonsoundRouteKey.Home -> {
                                HomeScreen(
                                    listState = exploreListState,
                                    layout = layout,
                                    library = library,
                                    homeRecs = homeRecs,
                                    homeLoading = homeLoading,
                                    activeTrackId = playback.currentTrack?.id,
                                    likedIds = likedIds,
                                    onOpenSettings = { showSettingsPage = true },
                                    onOpenAlbum = viewModel::openAlbum,
                                    onOpenMix = { mix -> openedMixId = mix.id },
                                    onOpenPinnedPlaylist = { playlistId ->
                                        currentTab = YonsoundTab.LIBRARY
                                        openedPlaylistId = playlistId
                                    },
                                    onPlayPinnedPlaylist = { playlist ->
                                        viewModel.playPlaylist(
                                            queue = playlist.tracks,
                                            startIndex = 0,
                                            shuffle = false,
                                            playlistTitle = playlist.title
                                        )
                                    },
                                    onRefreshHome = { viewModel.refreshHomeRecommendations(force = true) },
                                    onPlayMix = { mix -> viewModel.playSmartMix(mix) },
                                    onPlayTrack = { track, queue ->
                                        val isRecent = queue === library.recentTracks
                                        viewModel.play(
                                            track = track,
                                            queue = queue,
                                            contextType = if (isRecent) PlaybackContextType.RECENT else PlaybackContextType.RADIO,
                                            contextTitle = if (isRecent) strings.recent else track.title
                                        )
                                    },
                                    onToggleLike = viewModel::toggleLike,
                                    onAddToQueue = viewModel::addToQueue,
                                    onPlayNext = viewModel::playNextInQueue,
                                    onAddToPlaylist = { trackToAddToPlaylist = it },
                                    onTrackInfo = { trackInfoTarget = it }
                                )
                            }

                            YonsoundRouteKey.Library -> {
                                MinimalLibraryScreen(
                                    library = library,
                                    auth = auth,
                                    hasRewindHistory = listeningHistory.isNotEmpty(),
                                    layout = layout,
                                    selectedCategory = selectedLibraryCategory,
                                    activeTrackId = playback.currentTrack?.id,
                                    likedIds = likedIds,
                                    onSelectCategory = { selectedLibraryCategory = it },
                                    onOpenLiked = { openedPlaylistId = LIKED_PLAYLIST_ID },
                                    onOpenPlaylist = { openedPlaylistId = it },
                                    onOpenArtistByName = { name, thumb ->
                                        viewModel.openArtistByName(name, thumb)
                                    },
                                    onOpenRewind = openRewindStory,
                                    onCreatePlaylist = { showCreatePlaylistDialog = true },
                                    onImportPublicUrl = { showImportUrlDialog = true },
                                    onOpenYtLogin = { showYtLoginDialog = true },
                                    onSyncYtMusic = viewModel::syncYtMusic,
                                    onPlayTrack = { track, queue ->
                                        val isRecent = queue === library.recentTracks || selectedLibraryCategory == LibraryCategory.RECENT
                                        val isLiked = queue === library.likedTracks || selectedLibraryCategory == LibraryCategory.LIKED
                                        val ctxType = when {
                                            isLiked -> PlaybackContextType.LIKED
                                            isRecent -> PlaybackContextType.RECENT
                                            else -> PlaybackContextType.RADIO
                                        }
                                        val ctxTitle = when (ctxType) {
                                            PlaybackContextType.LIKED -> strings.liked
                                            PlaybackContextType.RECENT -> strings.recent
                                            else -> track.title
                                        }
                                        viewModel.play(track, queue, ctxType, ctxTitle)
                                    },
                                    onToggleLike = viewModel::toggleLike,
                                    onAddToQueue = viewModel::addToQueue,
                                    onPlayNext = viewModel::playNextInQueue,
                                    onAddToPlaylist = { trackToAddToPlaylist = it },
                                    localTracks = if (localAudio.enabled) localAudio.tracks else emptyList(),
                                    localAudio = localAudio,
                                    onRescanLocalMusic = viewModel::rescanLocalMusicFolders,
                                    onOpenAlbum = viewModel::openAlbum,
                                    onOpenArtist = { artist ->
                                        if (artist.id.startsWith("lib_") || artist.id.startsWith("local_")) {
                                            viewModel.openArtistByName(artist.name, artist.thumbnailUrl)
                                        } else {
                                            viewModel.openArtist(artist)
                                        }
                                    },
                                    onPlayPlaylist = { tracks ->
                                        val match = library.playlists.firstOrNull { it.tracks == tracks }
                                        viewModel.playPlaylist(
                                            queue = tracks,
                                            startIndex = 0,
                                            shuffle = false,
                                            playlistTitle = match?.title
                                        )
                                    },
                                    onTogglePinPlaylist = { playlist -> viewModel.togglePinPlaylist(playlist.id) },
                                    onTrackInfo = { trackInfoTarget = it },
                                    onImportPlaylistFile = {
                                        importPlaylistFileLauncher.launch(PLAYLIST_IMPORT_MIME_TYPES)
                                    },
                                    onExportBackup = {
                                        libraryExportBackupLauncher.launch(PlaylistFileCodec.defaultBackupFileName())
                                    },
                                    onRestoreBackup = {
                                        libraryRestoreBackupLauncher.launch(
                                            arrayOf("application/json", "application/octet-stream", "*/*")
                                        )
                                    },
                                    offlineDownloads = offlineDownloads,
                                    onCreateFolder = viewModel::createFolder,
                                    onOpenFolder = { openedFolderId = it },
                                    onPlayFolder = viewModel::playFolderSequential,
                                    onTogglePinFolder = { folder -> viewModel.togglePinFolder(folder.id) },
                                    onDownloadTrack = viewModel::downloadTrack,
                                    onCancelDownload = viewModel::cancelDownload,
                                    onDeleteDownload = viewModel::deleteDownload,
                                    onDeleteAllDownloads = viewModel::deleteAllDownloads
                                )
                            }

                            YonsoundRouteKey.Search -> {
                                SearchDiscoverScreen(
                                    query = query,
                                    searchTab = searchTab,
                                    results = results,
                                    discoverFeed = discoverFeed,
                                    discoverLoading = discoverLoading,
                                    layout = layout,
                                    listState = searchResultsListState,
                                    activeTrackId = playback.currentTrack?.id,
                                    likedIds = likedIds,
                                    onQueryChange = viewModel::changeQuery,
                                    onSelectSearchTab = viewModel::selectSearchTab,
                                    onRetrySearch = viewModel::retrySearch,
                                    onRefreshDiscover = { viewModel.refreshDiscoverFeed(force = true) },
                                    onOpenArtist = viewModel::openArtist,
                                    onOpenAlbum = viewModel::openAlbum,
                                    onPlayMix = { mix -> openedMixId = mix.id },
                                    onPlayTrack = { track, queue ->
                                        val chartMatch = discoverFeed.globalCharts.firstOrNull {
                                            it.tracks === queue || (it.tracks.isNotEmpty() && it.tracks == queue)
                                        }
                                        if (chartMatch != null) {
                                            viewModel.play(
                                                track = track,
                                                queue = queue,
                                                contextType = PlaybackContextType.CHART,
                                                contextTitle = chartMatch.title
                                            )
                                        } else {
                                            viewModel.play(
                                                track = track,
                                                queue = queue,
                                                contextType = PlaybackContextType.RADIO,
                                                contextTitle = track.title
                                            )
                                        }
                                    },
                                    onToggleLike = viewModel::toggleLike,
                                    onAddToQueue = viewModel::addToQueue,
                                    onPlayNext = viewModel::playNextInQueue,
                                    onAddToPlaylist = { trackToAddToPlaylist = it },
                                    chartCatalog = viewModel.chartCatalog,
                                    loadedCharts = loadedCharts,
                                    loadingChartId = loadingChartId,
                                    onSelectChart = { chartId -> viewModel.selectChart(chartId) },
                                    onOpenChartDetail = { chart -> openedChartId = chart.id },
                                    onPlayChartTrack = { track, chart ->
                                        viewModel.play(
                                            track = track,
                                            queue = chart.tracks,
                                            contextType = PlaybackContextType.CHART,
                                            contextTitle = chart.title
                                        )
                                    },
                                    onTrackInfo = { trackInfoTarget = it },
                                    searchSuggestions = searchSuggestions,
                                    searchHistory = searchHistory,
                                    topResult = topResult,
                                    localFuzzyTracks = localFuzzyTracks,
                                    onSubmitSearch = viewModel::submitSearch,
                                    onSelectSuggestion = viewModel::submitSearch,
                                    onRemoveSearchHistory = viewModel::removeSearchHistoryItem,
                                    onClearSearchHistory = viewModel::clearSearchHistory
                                )
                            }

                            YonsoundRouteKey.Settings -> {
                                LaunchedEffect(Unit) {
                                    viewModel.refreshStreamingStatus()
                                    viewModel.refreshCacheSize(appContext.cacheDir)
                                }
                                SettingsScreen(
                                    flags = flags,
                                    auth = auth,
                                    themeMode = themeMode,
                                    fontPreference = fontPreference,
                                    appLanguage = appLanguage,
                                    aodEnabled = aodEnabled,
                                    localAudioState = localAudio,
                                    backupBusy = backupBusy,
                                    onBack = { showSettingsPage = false },
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onFontPreferenceChange = viewModel::setFontPreference,
                                    onAppLanguageChange = viewModel::setAppLanguage,
                                    onAodEnabledChange = viewModel::setAodEnabled,
                                    onToggleLocalMusic = viewModel::setLocalMusicEnabled,
                                    onAddLocalFolder = viewModel::addLocalMusicFolder,
                                    onRemoveLocalFolder = viewModel::removeLocalMusicFolder,
                                    onRescanLocalFolders = viewModel::rescanLocalMusicFolders,
                                    onExportBackup = handleExportBackupToUri,
                                    onRestoreBackup = handleRestoreBackupFromUri,
                                    onQualityChange = viewModel::setAudioQuality,
                                    onNormalizeAudioChange = viewModel::setNormalizeAudio,
                                    onPlaybackSpeedChange = viewModel::setPlaybackSpeed,
                                    onCrossfadeChange = viewModel::setCrossfadeSeconds,
                                    onSkipSilenceChange = viewModel::setSkipSilence,
                                    onSelectEqPreset = viewModel::setEqPreset,
                                    onChangeEqBand = viewModel::setEqBandLevel,
                                    proxySettings = proxySettings,
                                    proxySettingsBusy = proxySettingsBusy,
                                    onProxySettingsChange = viewModel::updateProxySettings,
                                    streamingSettings = streamingSettings,
                                    streamingMetrics = streamingMetrics,
                                    streamSourceHealth = streamSourceHealth,
                                    onRefreshStreamingRoutes = viewModel::resetStreamingRoutes,
                                    onUpdateStreamingSettings = viewModel::updateStreamingSettings,
                                    onBuildDiagnosticsText = viewModel::buildSafeDiagnosticsSummary,
                                    onOpenSleepTimer = { showSleepTimerDialog = true },
                                    onOpenYtLogin = { showYtLoginDialog = true },
                                    onSyncYtMusic = viewModel::syncYtMusic,
                                    onSignOutYtMusic = viewModel::signOutYtMusic,
                                    offlineDownloadState = offlineDownloads,
                                    cacheSizeBytes = cacheSizeBytes,
                                    onSetDownloadQuality = viewModel::setDownloadQuality,
                                    onSetDownloadWifiOnly = viewModel::setDownloadWifiOnly,
                                    onClearCache = {
                                        viewModel.clearTemporaryCache(appContext.cacheDir) {
                                            appContext.imageLoader.memoryCache?.clear()
                                        }
                                    },
                                    onDeleteAllDownloads = viewModel::deleteAllDownloads,
                                    onOpenSupportScreen = { showSupportScreen = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Full-screen Now Playing Overlay
        AnimatedVisibility(
            visible = showNowPlaying && playback.currentTrack != null,
            enter = YonsoundMotion.playerOverlayEnter,
            exit = YonsoundMotion.playerOverlayExit
        ) {
            playback.currentTrack?.let { track ->
                VinylNowPlayingScreen(
                    track = track,
                    playback = playback,
                    flags = flags,
                    isDark = isDark,
                    isLiked = track.id in likedIds,
                    allowAmbient = aodEnabled && showNowPlaying && !showQueueSheet && !showAudioControlsSheet &&
                        !showSleepTimerDialog && !showYtLoginDialog && trackToAddToPlaylist == null,
                    isAudioControlsOpen = showAudioControlsSheet,
                    onClose = { showNowPlaying = false },
                    onTogglePlay = viewModel::togglePlayPause,
                    onSeek = viewModel::seekTo,
                    onNext = viewModel::skipNext,
                    onPrevious = viewModel::skipPrevious,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleLike = { viewModel.toggleLike(track) },
                    onAddToPlaylist = { trackToAddToPlaylist = track },
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    onOpenAudioControls = { showAudioControlsSheet = true },
                    onPlayQueueIndex = { idx ->
                        viewModel.playQueue(
                            queue = playback.queue,
                            startIndex = idx,
                            artistOnly = flags.isArtistQueue,
                            contextType = flags.playbackContextType,
                            contextTitle = flags.playbackContextTitle
                        )
                    },
                    onMoveQueueIndex = viewModel::moveQueueItem,
                    onRemoveQueueIndex = viewModel::removeFromQueue,
                    onUndoRemoveFromQueue = viewModel::undoRemoveFromQueue,
                    onPlayNextInQueue = viewModel::playNextInQueue,
                    onAddToPlaylistTrack = { target -> trackToAddToPlaylist = target },
                    onOpenArtist = { artistName, thumb ->
                        showNowPlaying = false
                        viewModel.openArtistByName(artistName, thumb)
                    },
                    onToggleAutoplay = viewModel::setAutoplayEnabled,
                    onSelectMood = viewModel::setRadioMood,
                    onSelectQueueMoodChip = viewModel::selectQueueMoodChip,
                    onClearQueue = viewModel::clearQueue,
                    onShowTrackInfo = { trackInfoTarget = it }
                )
            }
        }

        // Queue & Smart Radio Bottom Sheet (capped height & width for clean framing)
        val glassSheetColor = rememberGlassPalette(emphasized = true).containerColor
        if (showQueueSheet) {
            val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQueueSheet = false },
                sheetState = queueSheetState,
                sheetMaxWidth = 520.dp,
                containerColor = glassSheetColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
            ) {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                    QueueSheetContent(
                        playback = playback,
                        flags = flags,
                        onPlayIndex = { idx ->
                            viewModel.playQueue(
                                queue = playback.queue,
                                startIndex = idx,
                                artistOnly = flags.isArtistQueue,
                                contextType = flags.playbackContextType,
                                contextTitle = flags.playbackContextTitle
                            )
                        },
                        onRemoveIndex = viewModel::removeFromQueue,
                        onToggleAutoplay = viewModel::setAutoplayEnabled,
                        onSelectMood = viewModel::setRadioMood,
                        onSelectQueueMoodChip = viewModel::selectQueueMoodChip,
                        onClear = {
                            viewModel.clearQueue()
                            showQueueSheet = false
                        }
                    )
                }
            }
        }

        // Quick Audio Controls Bottom Sheet (Point 4: max ~64% screen height, compact & glanceable)
        if (showAudioControlsSheet) {
            val audioSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showAudioControlsSheet = false },
                sheetState = audioSheetState,
                sheetMaxWidth = 520.dp,
                containerColor = glassSheetColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
            ) {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                    AudioControlsSheetContent(
                        currentTrack = playback.currentTrack,
                        flags = flags,
                        onSelectQuality = viewModel::setAudioQuality,
                        onToggleNormalizeAudio = viewModel::setNormalizeAudio,
                        onSelectEqPreset = viewModel::setEqPreset,
                        onChangeEqBand = viewModel::setEqBandLevel,
                        onSelectPreferredAudioDevice = viewModel::setPreferredAudioDevice
                    )
                }
            }
        }

        exportPlaylistTarget?.let { targetPlaylist ->
            PlaylistFileActionsDialog(
                playlistTitle = targetPlaylist.title,
                onDismiss = { exportPlaylistTarget = null },
                onExportM3u8 = { targetUri ->
                    fileIoScope.launch {
                        viewModel.exportPlaylistToM3u8(targetPlaylist.id).fold(
                            onSuccess = { m3u8 ->
                                val res = withContext(Dispatchers.IO) { writeTextToUri(appContext, targetUri, m3u8) }
                                res.fold(
                                    onSuccess = { viewModel.emitMessage("Playlist diekspor ke .m3u8") },
                                    onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file .m3u8") }
                                )
                            },
                            onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal mengekspor playlist") }
                        )
                    }
                },
                onExportTxt = { targetUri ->
                    fileIoScope.launch {
                        viewModel.exportPlaylistToTxt(targetPlaylist.id).fold(
                            onSuccess = { txt ->
                                val res = withContext(Dispatchers.IO) { writeTextToUri(appContext, targetUri, txt) }
                                res.fold(
                                    onSuccess = { viewModel.emitMessage("Playlist diekspor ke .txt") },
                                    onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file .txt") }
                                )
                            },
                            onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal mengekspor playlist") }
                        )
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = showLyrics && playback.currentTrack != null,
            enter = YonsoundMotion.sheetOverlayEnter,
            exit = YonsoundMotion.sheetOverlayExit
        ) {
            playback.currentTrack?.let { track ->
                LyricsScreen(
                    track = track,
                    playback = playback,
                    onBack = { showLyrics = false },
                    onSeek = viewModel::seekTo,
                    onTogglePlay = viewModel::togglePlayPause
                )
            }
        }

        LaunchedEffect(showRewind) {
            if (!showRewind) viewModel.stopRewindSoundtrack()
        }
        AnimatedVisibility(
            visible = showRewind,
            enter = YonsoundMotion.sheetOverlayEnter,
            exit = YonsoundMotion.sheetOverlayExit
        ) {
            key(selectedRewindPeriod) {
                RewindStoryScreen(
                    initialPeriod = selectedRewindPeriod,
                    listeningHistory = listeningHistory,
                    isDark = isDark,
                    getSummary = viewModel::getRewindSummary,
                    playback = playback,
                    onPlayTopTrack = { topTrack ->
                        if (showRewind) viewModel.playRewindSoundtrack(topTrack)
                    },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onClose = ::closeRewind
                )
            }
        }

        // Add Track to Playlist Bottom Sheet (capped height & width)
        trackToAddToPlaylist?.let { targetTrack ->
            val addPlSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { trackToAddToPlaylist = null },
                sheetState = addPlSheetState,
                sheetMaxWidth = 520.dp,
                containerColor = glassSheetColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
            ) {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                    AddToPlaylistSheet(
                        track = targetTrack,
                        playlists = library.playlists,
                        onSelectPlaylist = { plId ->
                            viewModel.addTrackToPlaylist(plId, targetTrack)
                            trackToAddToPlaylist = null
                        },
                        onCreateNew = {
                            trackToAddToPlaylist = null
                            showCreatePlaylistDialog = true
                        }
                    )
                }
            }
        }

        // Track Info Dialog
        trackInfoTarget?.let { infoTrack ->
            val isCurrent = infoTrack.id == playback.currentTrack?.id
            TrackInfoSheet(
                track = infoTrack,
                isLocal = if (isCurrent) flags.activePlaybackIsLocal || infoTrack.isLocal else infoTrack.isLocal,
                format = if (isCurrent) flags.activePlaybackFormat ?: infoTrack.audioFormat else infoTrack.audioFormat,
                bitrateKbps = if (isCurrent) flags.activePlaybackBitrateKbps ?: infoTrack.bitrateKbps else infoTrack.bitrateKbps,
                sampleRateHz = if (isCurrent) flags.activePlaybackSampleRateHz ?: infoTrack.sampleRateHz else infoTrack.sampleRateHz,
                onDismiss = { trackInfoTarget = null },
                onOpenArtist = { artistName ->
                    trackInfoTarget = null
                    showNowPlaying = false
                    viewModel.openArtistByName(artistName, infoTrack.thumbnailUrl)
                },
                onOpenAlbum = infoTrack.album?.takeIf { it.isNotBlank() }?.let { albumName ->
                    {
                        trackInfoTarget = null
                        showNowPlaying = false
                        viewModel.openAlbumByName(albumName, infoTrack.artist, infoTrack.thumbnailUrl)
                    }
                }
            )
        }

        // Add Playlist / Album / Artist to Folder Bottom Sheet (A.2)
        folderPickerEntryTarget?.let { entry ->
            val folderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { folderPickerEntryTarget = null },
                sheetState = folderSheetState,
                sheetMaxWidth = 520.dp,
                containerColor = glassSheetColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.t("Tambah ke folder", "Add to folder"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    FilledTonalButton(
                        onClick = { showCreateFolderForPicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(YonsoundIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.t("Buat folder baru", "Create new folder"))
                    }
                    if (library.folders.isEmpty()) {
                        Text(
                            text = strings.t(
                                "Belum ada folder. Buat folder baru untuk mengelompokkan playlist, album, dan artis.",
                                "No folders yet. Create one to group playlists, albums, and artists."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            items(library.folders, key = { "pick_folder_${it.id}" }) { folder ->
                                val alreadyIn = folder.items.any { it.type == entry.type && it.id == entry.id }
                                Surface(
                                    onClick = {
                                        if (!alreadyIn) {
                                            viewModel.addEntryToFolder(folder.id, entry)
                                        }
                                        folderPickerEntryTarget = null
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = YonsoundIcons.FolderMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = folder.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = strings.t("${folder.items.size} item", "${folder.items.size} items"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (alreadyIn) {
                                            Icon(
                                                imageVector = YonsoundIcons.CheckSolid,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (showCreateFolderForPicker) {
            TextInputDialog(
                title = strings.t("Buat folder baru", "New folder"),
                label = strings.t("Nama folder", "Folder name"),
                confirmText = strings.create,
                onConfirm = { name ->
                    viewModel.createFolder(name)
                    showCreateFolderForPicker = false
                },
                onDismiss = { showCreateFolderForPicker = false }
            )
        }

        // Create Playlist Dialog
        if (showCreatePlaylistDialog) {
            TextInputDialog(
                title = strings.t("Buat playlist", "New playlist"),
                label = strings.t("Nama playlist", "Playlist name"),
                confirmText = strings.create,
                onConfirm = { name ->
                    viewModel.createPlaylist(name)
                    showCreatePlaylistDialog = false
                },
                onDismiss = { showCreatePlaylistDialog = false }
            )
        }

        // Import Public Playlist URL Dialog
        if (showImportUrlDialog) {
            TextInputDialog(
                title = strings.t("Impor Playlist", "Import Playlist"),
                label = strings.t("URL atau ID YouTube Music", "YouTube Music URL or ID"),
                confirmText = strings.importAction,
                onConfirm = { url ->
                    viewModel.importPublicPlaylist(url)
                    showImportUrlDialog = false
                },
                onDismiss = { showImportUrlDialog = false }
            )
        }

        // Timer tidur Dialog
        if (showSleepTimerDialog) {
            SleepTimerDialog(
                activeEndsAtMs = flags.sleepTimerEndsAtEpochMs,
                sleepAtEndOfTrack = flags.sleepAtEndOfTrack,
                onSelectMinutes = { mins ->
                    viewModel.setSleepTimer(mins)
                    showSleepTimerDialog = false
                },
                onSelectEndOfTrack = {
                    viewModel.setSleepAtEndOfTrack(true)
                    showSleepTimerDialog = false
                },
                onDismiss = { showSleepTimerDialog = false }
            )
        }

        // YouTube Music WebView Sign-In Dialog (Option A - no microG)
        if (showYtLoginDialog) {
            YonsoundAccountDialog(
                onCookieCaptured = { cookie ->
                    showYtLoginDialog = false
                    viewModel.onYtMusicCookieCaptured(cookie)
                },
                onDismiss = { showYtLoginDialog = false }
            )
        }

        if (showSplash) {
            YonsoundSplashOverlay(
                isDark = isDark,
                onFinished = { showSplash = false }
            )
        }
        }
    }
}

