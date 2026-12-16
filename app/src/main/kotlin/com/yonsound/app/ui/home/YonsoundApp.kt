/**
 * Top-level UI shell composable for YonSound mobile & tablet layouts.
 *
 * Role: Collects reactive state from [PlayerViewModel], wires [CompositionLocalProvider]
 * (`LocalYonsoundMetrics`, `LocalPlaylistAddMode`, `LocalOfflineDownloads`), document file launchers,
 * snackbar error/auth prompts, and composes [YonsoundNavigationRail], [YonsoundBottomDockBar],
 * [AppRouteContentHost], and [YonsoundAppOverlays].
 */
package com.yonsound.app.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.ui.components.LocalOfflineDownloads
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.OfflineDownloadContext
import com.yonsound.app.ui.components.PlaylistAddModeContext
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.settings.PLAYLIST_IMPORT_MIME_TYPES
import com.yonsound.app.ui.settings.readTextFromUri
import com.yonsound.app.ui.settings.rememberPlaylistFileImportLauncher
import com.yonsound.app.ui.settings.writeTextToUri
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.mistCanvasBackground
import com.yonsound.app.ui.theme.rememberYonsoundMetrics
import com.yonsound.app.ui.theme.yonsoundBackdropBlur
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.library.PlaylistFileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val searchDiscoverListState = rememberLazyListState()
    val searchTerm = query.trim()
    var previousSearchTab by rememberSaveable { mutableStateOf(searchTab) }
    var previousSearchTerm by rememberSaveable { mutableStateOf(searchTerm) }
    LaunchedEffect(searchTerm, searchTab) {
        if (previousSearchTerm != searchTerm || previousSearchTab != searchTab) {
            previousSearchTab = searchTab
            previousSearchTerm = searchTerm
            if (searchTerm.isNotEmpty()) searchResultsListState.scrollToItem(0)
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
    val uiState = rememberYonsoundUiState(showSplashOnStart = showSplashOnStart, viewModel = viewModel)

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
                uiState.showYtLoginDialog = true
            }
        }
    }

    val appContext = LocalContext.current
    val fileIoScope = rememberCoroutineScope()
    val navigationScope = rememberCoroutineScope()
    val selectTab: (YonsoundTab) -> Unit = { tab ->
        // Keep existing detail-pop and Back behavior. A second tap at a root goes to its start.
        val root = uiState.activeRoute(artistCatalog, albumCatalog)
        val list = when {
            root == YonsoundRouteKey.Home && tab == YonsoundTab.HOME -> exploreListState
            root == YonsoundRouteKey.Search && tab == YonsoundTab.SEARCH ->
                if (searchTerm.isEmpty()) searchDiscoverListState else searchResultsListState
            else -> null
        }
        uiState.selectTab(tab)
        if (list != null) navigationScope.launch {
            if (com.yonsound.app.ui.player.areSystemAnimatorsEnabled()) list.animateScrollToItem(0)
            else list.scrollToItem(0)
        }
    }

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
    val isArtistOpen = artistCatalog != null
    val isAlbumOpen = albumCatalog != null

    YonsoundNavigationBackHandler(
        uiState = uiState,
        playback = playback,
        isArtistOpen = isArtistOpen,
        isAlbumOpen = isAlbumOpen,
        viewModel = viewModel
    )

    val hasModalBlurOverlay = uiState.hasModalBlurOverlay(hasCurrentTrack = playback.currentTrack != null)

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
                    uiState.showSupportScreen = false
                    uiState.showSettingsPage = false
                    uiState.openedMixId = null
                    uiState.openedChartId = null
                    uiState.openedFolderId = null
                    uiState.selectedLibraryCategory = null
                    if (targetId != null) {
                        uiState.currentTab = YonsoundTab.LIBRARY
                        uiState.openedPlaylistId = targetId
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
        val hasTrack = playback.currentTrack != null
        val dockState = rememberDockCollapseState(
            hasTrack = hasTrack,
            sideNavigation = sideNavigation,
            uiState = uiState,
            artistCatalog = artistCatalog,
            albumCatalog = albumCatalog
        )
        val openRewindStory: () -> Unit = {
            uiState.selectedRewindPeriod = when {
                !rewindMonthSummary.isEmpty -> RewindPeriod.THIS_MONTH
                !rewindWeekSummary.isEmpty -> RewindPeriod.THIS_WEEK
                else -> RewindPeriod.ALL_TIME
            }
            uiState.showRewind = true
        }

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
                    YonsoundNavigationRail(
                        currentTab = uiState.currentTab,
                        showSettingsPage = uiState.showSettingsPage,
                        onSelectTab = selectTab,
                        onSelectSettings = {
                            viewModel.closeAlbum()
                            viewModel.closeArtist()
                            uiState.currentTab = YonsoundTab.HOME
                            uiState.showSettingsPage = true
                        }
                    )
                }

                Scaffold(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .nestedScroll(dockState.nestedScrollConnection),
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
                        YonsoundBottomDockBar(
                            playback = playback,
                            isResolvingStream = flags.isResolvingStream,
                            hasTrack = hasTrack,
                            sideNavigation = sideNavigation,
                            currentTab = uiState.currentTab,
                            dockState = dockState,
                            onSelectTab = selectTab,
                            onOpenPlayer = { uiState.showNowPlaying = true },
                            onPrevious = viewModel::skipPrevious,
                            onTogglePlay = viewModel::togglePlayPause,
                            onNext = viewModel::skipNext
                        )
                    }
                ) { innerPadding ->
                    AppRouteContentHost(
                        innerPadding = innerPadding,
                        activeRoute = uiState.activeRoute(artistCatalog, albumCatalog),
                        layout = layout,
                        uiState = uiState,
                        viewModel = viewModel,
                        playback = playback,
                        flags = flags,
                        library = library,
                        auth = auth,
                        likedIds = likedIds,
                        listeningHistory = listeningHistory,
                        exploreListState = exploreListState,
                        searchResultsListState = searchResultsListState,
                        searchDiscoverListState = searchDiscoverListState,
                        query = query,
                        searchTab = searchTab,
                        results = results,
                        searchHistory = searchHistory,
                        searchSuggestions = searchSuggestions,
                        topResult = topResult,
                        localFuzzyTracks = localFuzzyTracks,
                        localAudio = localAudio,
                        syncingPlaylistIds = syncingPlaylistIds,
                        backupBusy = backupBusy,
                        artistCatalog = artistCatalog,
                        albumCatalog = albumCatalog,
                        homeRecs = homeRecs,
                        homeLoading = homeLoading,
                        discoverFeed = discoverFeed,
                        discoverLoading = discoverLoading,
                        loadedCharts = loadedCharts,
                        loadingChartId = loadingChartId,
                        themeMode = themeMode,
                        fontPreference = fontPreference,
                        aodEnabled = aodEnabled,
                        appLanguage = appLanguage,
                        proxySettings = proxySettings,
                        proxySettingsBusy = proxySettingsBusy,
                        streamingSettings = streamingSettings,
                        streamingMetrics = streamingMetrics,
                        streamSourceHealth = streamSourceHealth,
                        offlineDownloads = offlineDownloads,
                        cacheSizeBytes = cacheSizeBytes,
                        openRewindStory = openRewindStory,
                        onLaunchImportPlaylistFile = {
                            importPlaylistFileLauncher.launch(PLAYLIST_IMPORT_MIME_TYPES)
                        },
                        onLaunchExportBackup = {
                            libraryExportBackupLauncher.launch(PlaylistFileCodec.defaultBackupFileName())
                        },
                        onLaunchRestoreBackup = {
                            libraryRestoreBackupLauncher.launch(
                                arrayOf("application/json", "application/octet-stream", "*/*")
                            )
                        },
                        onExportBackupToUri = handleExportBackupToUri,
                        onRestoreBackupFromUri = handleRestoreBackupFromUri
                    )
                }
            }

            YonsoundAppOverlays(
                uiState = uiState,
                viewModel = viewModel,
                playback = playback,
                flags = flags,
                library = library,
                likedIds = likedIds,
                listeningHistory = listeningHistory,
                isDark = isDark,
                aodEnabled = aodEnabled,
                maxSheetHeight = maxSheetHeight,
                fileIoScope = fileIoScope
            )
        }
    }
}
