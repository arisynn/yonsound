/**
 * Main screen route host ([AnimatedContent]) for [YonsoundApp].
 *
 * Role: Renders [AppRouteContentHost] transitioning between the 3 root tabs (Home, Library, Search)
 * and detail routes (Mix, Chart, Playlist, Folder, Support, Artist, Album, Settings) with
 * tab/detail directional transitions preserved via [YonsoundMotion].
 */
package com.yonsound.app.ui.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yonsound.app.share.albumShareUrl
import com.yonsound.app.share.playlistShareUrl
import com.yonsound.app.share.publishSharedPlaylistSnapshot
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import coil.imageLoader
import com.yonsound.app.YonsoundApplication
import com.yonsound.app.YonsoundWidgetProvider
import com.yonsound.app.state.AlbumCatalogState
import com.yonsound.app.state.ArtistCatalogState
import com.yonsound.app.state.CacheBreakdown
import com.yonsound.app.state.CatalogState
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.state.SearchTab
import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.detail.RedesignedAlbumDetailScreen
import com.yonsound.app.ui.detail.RedesignedArtistDetailScreen
import com.yonsound.app.ui.library.FolderDetailScreen
import com.yonsound.app.ui.library.LibraryCategory
import com.yonsound.app.ui.library.MinimalLibraryScreen
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.search.SearchDiscoverScreen
import com.yonsound.app.ui.settings.ProxySettings
import com.yonsound.app.ui.settings.SettingsScreen
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.SupportScreen
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.player.PlayerStyle
import com.yonsound.app.ui.theme.SplashStyle
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem

@Composable
internal fun AppRouteContentHost(
    innerPadding: PaddingValues,
    activeRoute: YonsoundRouteKey,
    layout: YonsoundLayoutSpec,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel,
    activeTrackId: String?,
    flags: EngineFlags,
    library: LibraryState,
    auth: AuthState,
    likedIds: Set<String>,
    listeningHistory: List<ListeningEvent>,
    exploreListState: LazyListState,
    libraryListState: LazyListState,
    searchLists: List<LazyListState>,
    discoverListState: LazyListState,
    localAudio: LocalAudioState,
    syncingPlaylistIds: Set<String>,
    backupBusy: Boolean,
    artistCatalog: ArtistCatalogState?,
    albumCatalog: AlbumCatalogState?,
    homeRecs: HomeRecommendations,
    homeLoading: Boolean,
    discoverFeed: DiscoverFeed,
    discoverLoading: Boolean,
    loadedCharts: Map<String, ChartPlaylist>,
    loadingChartId: String?,
    themeMode: ThemeMode,
    fontPreference: FontPreference,
    aodEnabled: Boolean,
    appLanguage: AppLanguage,
    splashStyle: SplashStyle = SplashStyle.Default,
    onSplashStyleChange: (SplashStyle) -> Unit = {},
    playerStyle: PlayerStyle = PlayerStyle.CLEAN,
    onPlayerStyleChange: (PlayerStyle) -> Unit = {},
    onPreviewSplash: (SplashStyle) -> Unit = {},
    offlineDownloads: OfflineDownloadState,
    openRewindStory: () -> Unit,
    onLaunchImportPlaylistFile: () -> Unit,
    onLaunchExportBackup: () -> Unit,
    onLaunchRestoreBackup: () -> Unit,
    onExportBackupToUri: (Uri) -> Unit,
    onRestoreBackupFromUri: (Uri) -> Unit,
    sessionDisplayName: String = "",
    onUpdateSessionDisplayName: (String) -> Unit = {},
    isSessionActive: Boolean = false,
    sessionParticipantCount: Int = 0,
    onOpenSession: () -> Unit = {},
    checkingUpdate: Boolean = false,
    onCheckForUpdates: () -> Unit = {},
    initialSettingsAdvancedExpanded: Boolean = false
) {
    val appContext = LocalContext.current
    val strings = LocalYonsoundStrings.current
    val layoutDirection = LocalLayoutDirection.current
    val bottomDockInset = innerPadding.calculateBottomPadding()

    val tabState = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalBottomDockInset provides bottomDockInset) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection)
                )
        ) {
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
                is YonsoundRouteKey.Mix -> MixRouteContent(
                    routeId = route.id,
                    homeRecs = homeRecs,
                    discoverFeed = discoverFeed,
                    layout = layout,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    uiState = uiState,
                    viewModel = viewModel
                )

                is YonsoundRouteKey.Chart -> ChartRouteContent(
                    routeId = route.id,
                    loadedCharts = loadedCharts,
                    layout = layout,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    uiState = uiState,
                    viewModel = viewModel
                )

                is YonsoundRouteKey.Playlist -> PlaylistRouteContent(
                    routeId = route.id,
                    library = library,
                    layout = layout,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    syncingPlaylistIds = syncingPlaylistIds,
                    offlineDownloads = offlineDownloads,
                    uiState = uiState,
                    viewModel = viewModel
                )

                is YonsoundRouteKey.Folder -> FolderRouteContent(
                    routeId = route.id,
                    library = library,
                    discoverFeed = discoverFeed,
                    layout = layout,
                    offlineDownloads = offlineDownloads,
                    uiState = uiState,
                    viewModel = viewModel
                )

                YonsoundRouteKey.Support -> {
                    SupportScreen(onBack = { uiState.showSupportScreen = false })
                }

                is YonsoundRouteKey.Artist -> ArtistRouteContent(
                    artistCatalog = artistCatalog,
                    library = library,
                    layout = layout,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    uiState = uiState,
                    viewModel = viewModel
                )

                is YonsoundRouteKey.Album -> AlbumRouteContent(
                    albumCatalog = albumCatalog,
                    library = library,
                    layout = layout,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    appContext = appContext,
                    uiState = uiState,
                    viewModel = viewModel
                )

                YonsoundRouteKey.Home -> {
                    HomeScreen(
                        listState = exploreListState,
                        layout = layout,
                        library = library,
                        homeRecs = homeRecs,
                        homeLoading = homeLoading,
                        activeTrackId = activeTrackId,
                        likedIds = likedIds,
                        onOpenSettings = { uiState.showSettingsPage = true },
                        isSessionActive = isSessionActive,
                        sessionParticipantCount = sessionParticipantCount,
                        onOpenSession = onOpenSession,
                        onOpenAlbum = viewModel::openAlbum,
                        onOpenMix = { mix -> uiState.openedMixId = mix.id },
                        onOpenPinnedPlaylist = { playlistId ->
                            uiState.currentTab = YonsoundTab.LIBRARY
                            uiState.openedPlaylistId = playlistId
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
                        onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
                        onTrackInfo = { uiState.trackInfoTarget = it }
                    )
                }

                YonsoundRouteKey.Library -> tabState.SaveableStateProvider("Library") {
                    LibraryRouteContent(
                        library = library,
                        libraryListState = libraryListState,
                        auth = auth,
                        listeningHistory = listeningHistory,
                        layout = layout,
                        activeTrackId = activeTrackId,
                        likedIds = likedIds,
                        localAudio = localAudio,
                        offlineDownloads = offlineDownloads,
                        uiState = uiState,
                        viewModel = viewModel,
                        openRewindStory = openRewindStory,
                        onLaunchImportPlaylistFile = onLaunchImportPlaylistFile,
                        onLaunchExportBackup = onLaunchExportBackup,
                        onLaunchRestoreBackup = onLaunchRestoreBackup
                    )
                }

                YonsoundRouteKey.Search -> tabState.SaveableStateProvider("Search") {
                    val query by viewModel.query.collectAsStateWithLifecycle()
                    val searchTab by viewModel.searchTab.collectAsStateWithLifecycle()
                    val results by viewModel.results.collectAsStateWithLifecycle()
                    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
                    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
                    val topResult by viewModel.topResult.collectAsStateWithLifecycle()
                    val localFuzzyTracks by viewModel.localFuzzyTracks.collectAsStateWithLifecycle()
                    LaunchedEffect(query.trim()) {
                        searchLists.forEach { it.scrollToItem(0) }
                    }
                    LaunchedEffect(Unit) {
                        viewModel.ensureDiscoverLoaded()
                    }
                    SearchDiscoverScreen(
                        query = query,
                        searchTab = searchTab,
                        results = results,
                        discoverFeed = discoverFeed,
                        discoverLoading = discoverLoading,
                        layout = layout,
                        listState = searchLists[searchTab.ordinal],
                        discoverListState = discoverListState,
                        handleBack = route == activeRoute && !uiState.hasModalBlurOverlay(activeTrackId != null),
                        activeTrackId = activeTrackId,
                        likedIds = likedIds,
                        onQueryChange = viewModel::changeQuery,
                        onSelectSearchTab = viewModel::selectSearchTab,
                        onRetrySearch = viewModel::retrySearch,
                        onRefreshDiscover = { viewModel.refreshDiscoverFeed(force = true) },
                        onOpenArtist = viewModel::openArtist,
                        onOpenAlbum = viewModel::openAlbum,
                        onPlayMix = { mix -> uiState.openedMixId = mix.id },
                        onPlaySearchResult = viewModel::playSearchResult,
                        onPlayHotSong = { track -> viewModel.play(track, discoverFeed.hotSongs) },
                        onToggleLike = viewModel::toggleLike,
                        onAddToQueue = viewModel::addToQueue,
                        onPlayNext = viewModel::playNextInQueue,
                        onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
                        chartCatalog = viewModel.chartCatalog,
                        loadedCharts = loadedCharts,
                        loadingChartId = loadingChartId,
                        onSelectChart = { chartId -> viewModel.selectChart(chartId) },
                        onOpenChartDetail = { chart -> uiState.openedChartId = chart.id },
                        onPlayChartTrack = { track, chart ->
                            viewModel.play(
                                track = track,
                                queue = chart.tracks,
                                contextType = PlaybackContextType.CHART,
                                contextTitle = chart.title
                            )
                        },
                        onTrackInfo = { uiState.trackInfoTarget = it },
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
                    val proxySettings by viewModel.proxySettings.collectAsStateWithLifecycle()
                    val proxySettingsBusy by viewModel.proxySettingsBusy.collectAsStateWithLifecycle()
                    val streamingSettings by viewModel.streamingSettings.collectAsStateWithLifecycle()
                    val streamingMetrics by viewModel.streamingMetrics.collectAsStateWithLifecycle()
                    val streamSourceHealth by viewModel.streamSourceHealth.collectAsStateWithLifecycle()
                    val isRefreshingRoutes by viewModel.isProbingStreamRoutes.collectAsStateWithLifecycle()
                    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
                    val cacheBreakdown by viewModel.cacheBreakdown.collectAsStateWithLifecycle()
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
                        splashStyle = splashStyle,
                        playerStyle = playerStyle,
                        localAudioState = localAudio,
                        backupBusy = backupBusy,
                        onBack = { uiState.showSettingsPage = false },
                        onThemeModeChange = viewModel::setThemeMode,
                        onFontPreferenceChange = viewModel::setFontPreference,
                        onAppLanguageChange = viewModel::setAppLanguage,
                        onAodEnabledChange = viewModel::setAodEnabled,
                        onSplashStyleChange = onSplashStyleChange,
                        onPlayerStyleChange = onPlayerStyleChange,
                        onPreviewSplash = onPreviewSplash,
                        onToggleLocalMusic = viewModel::setLocalMusicEnabled,
                        onAddLocalFolder = viewModel::addLocalMusicFolder,
                        onRemoveLocalFolder = viewModel::removeLocalMusicFolder,
                        onRescanLocalFolders = viewModel::rescanLocalMusicFolders,
                        onExportBackup = onExportBackupToUri,
                        onRestoreBackup = onRestoreBackupFromUri,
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
                        isRefreshingRoutes = isRefreshingRoutes,
                        onRefreshStreamingRoutes = viewModel::resetStreamingRoutes,
                        onUpdateStreamingSettings = viewModel::updateStreamingSettings,
                        onBuildDiagnosticsText = viewModel::buildSafeDiagnosticsSummary,
                        onOpenSleepTimer = { uiState.showSleepTimerDialog = true },
                        onOpenYtLogin = { uiState.showYtLoginDialog = true },
                        onSyncYtMusic = viewModel::syncYtMusic,
                        onSignOutYtMusic = viewModel::signOutYtMusic,
                        offlineDownloadState = offlineDownloads,
                        cacheSizeBytes = cacheSizeBytes,
                        cacheBreakdown = cacheBreakdown,
                        audioCacheLimitMb = streamingSettings.audioCacheLimitMb,
                        onSetAudioCacheLimitMb = viewModel::setAudioCacheLimitMb,
                        onSetDownloadQuality = viewModel::setDownloadQuality,
                        onSetDownloadWifiOnly = viewModel::setDownloadWifiOnly,
                        sessionDisplayName = sessionDisplayName,
                        onUpdateSessionDisplayName = onUpdateSessionDisplayName,
                        isSessionActive = isSessionActive,
                        sessionParticipantCount = sessionParticipantCount,
                        onOpenSession = onOpenSession,
                        checkingUpdate = checkingUpdate,
                        onCheckForUpdates = onCheckForUpdates,
                        initialAdvancedExpanded = initialSettingsAdvancedExpanded,
                        onAutoplayChange = viewModel::setAutoplayEnabled,
                        onClearCache = {
                            viewModel.clearTemporaryCache(appContext.cacheDir) {
                                YonsoundApplication.clearCoilImageCaches(appContext)
                                YonsoundWidgetProvider.clearArtworkMemoryCache()
                            }
                        },
                        onDeleteAllDownloads = viewModel::deleteAllDownloads,
                        onOpenSupportScreen = { uiState.showSupportScreen = true }
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun MixRouteContent(
    routeId: String,
    homeRecs: HomeRecommendations,
    discoverFeed: DiscoverFeed,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val mix = (homeRecs.mixes + discoverFeed.hotMixes).firstOrNull { it.id == routeId }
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
            activeTrackId = activeTrackId,
            likedIds = likedIds,
            onBack = { uiState.openedMixId = null },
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
            onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
            onTrackInfo = { uiState.trackInfoTarget = it },
            onRemoveTrack = {},
            onRename = {},
            onDelete = {}
        )
    } else {
        LaunchedEffect(routeId) { uiState.openedMixId = null }
    }
}

@Composable
private fun ChartRouteContent(
    routeId: String,
    loadedCharts: Map<String, ChartPlaylist>,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val strings = LocalYonsoundStrings.current
    val chart = loadedCharts[routeId]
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
            activeTrackId = activeTrackId,
            likedIds = likedIds,
            onBack = { uiState.openedChartId = null },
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
            onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
            onTrackInfo = { uiState.trackInfoTarget = it },
            onRemoveTrack = {},
            onRename = {},
            onDelete = {}
        )
    } else {
        LaunchedEffect(routeId) { uiState.openedChartId = null }
    }
}

@Composable
private fun PlaylistRouteContent(
    routeId: String,
    library: LibraryState,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    syncingPlaylistIds: Set<String>,
    offlineDownloads: OfflineDownloadState,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val appContext = LocalContext.current
    val strings = LocalYonsoundStrings.current
    val shareScope = rememberCoroutineScope()
    val isLikedView = routeId == LIKED_PLAYLIST_ID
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
        library.playlists.firstOrNull { it.id == routeId }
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
            activeTrackId = activeTrackId,
            likedIds = likedIds,
            onBack = { uiState.openedPlaylistId = null },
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
            onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
            onTrackInfo = { uiState.trackInfoTarget = it },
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
                uiState.openedPlaylistId = null
            },
            onSharePlaylist = if (!isLikedView) {
                {
                    val remoteId = playlist.remoteId?.takeIf { it.isNotBlank() }
                    if (remoteId != null) {
                        val url = playlistShareUrl(remoteId)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${playlist.title}: $url")
                        }
                        runCatching {
                            appContext.startActivity(Intent.createChooser(sendIntent, strings.share))
                        }
                    } else {
                        shareScope.launch {
                            viewModel.emitMessage(strings.t("Menyiapkan link playlist…", "Creating playlist link…"))
                            publishSharedPlaylistSnapshot(playlist.title, playlist.tracks).fold(
                                onSuccess = { shared ->
                                    if (shared.skippedLocalCount > 0) {
                                        viewModel.emitMessage(
                                            strings.t(
                                                "${shared.skippedLocalCount} lagu lokal dilewati (hanya streaming yang dibagikan).",
                                                "${shared.skippedLocalCount} local tracks skipped (streaming only)."
                                            )
                                        )
                                    }
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${playlist.title}: ${shared.shareUrl}")
                                    }
                                    runCatching {
                                        appContext.startActivity(Intent.createChooser(sendIntent, strings.share))
                                    }
                                },
                                onFailure = { err ->
                                    viewModel.emitMessage(
                                        err.message ?: strings.t("Gagal membuat link playlist.", "Failed to create playlist link.")
                                    )
                                }
                            )
                        }
                    }
                }
            } else null,
            onExportPlaylist = if (!isLikedView) {
                { uiState.exportPlaylistTarget = playlist }
            } else null,
            offlineDownloads = offlineDownloads,
            onDownloadTracks = viewModel::downloadTracks,
            onDeleteDownloadedTracks = viewModel::deleteDownloads,
            onDownloadTrack = viewModel::downloadTrack,
            onCancelDownload = viewModel::cancelDownload,
            onDeleteDownload = viewModel::deleteDownload,
            onAddPlaylistToFolder = if (!isLikedView) {
                {
                    uiState.folderPickerEntryTarget = FolderEntryRef(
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
                    uiState.openedPlaylistId = null
                    uiState.currentTab = YonsoundTab.SEARCH
                }
            } else null
        )
    } else {
        LaunchedEffect(routeId) { uiState.openedPlaylistId = null }
    }
}

@Composable
private fun FolderRouteContent(
    routeId: String,
    library: LibraryState,
    discoverFeed: DiscoverFeed,
    layout: YonsoundLayoutSpec,
    offlineDownloads: OfflineDownloadState,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val folder = library.folders.firstOrNull { it.id == routeId }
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
            onBack = { uiState.openedFolderId = null },
            onPlayInOrder = viewModel::playFolderSequential,
            onShuffleAll = viewModel::playFolderShuffled,
            onDownloadFolder = viewModel::downloadFolder,
            onRenameFolder = { newName -> viewModel.renameFolder(folder.id, newName) },
            onTogglePin = { viewModel.togglePinFolder(folder.id) },
            onDeleteFolder = {
                viewModel.deleteFolder(folder.id)
                uiState.openedFolderId = null
            },
            onAddEntry = { entry -> viewModel.addEntryToFolder(folder.id, entry) },
            onRemoveEntry = { type, entryId ->
                viewModel.removeEntryFromFolder(folder.id, type, entryId)
            },
            onReorderEntries = { ordered ->
                viewModel.reorderFolderEntries(folder.id, ordered)
            },
            onOpenPlaylist = { playlistId ->
                uiState.openedPlaylistId = playlistId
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
        LaunchedEffect(routeId) { uiState.openedFolderId = null }
    }
}

@Composable
private fun ArtistRouteContent(
    artistCatalog: ArtistCatalogState?,
    library: LibraryState,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val catalog = artistCatalog ?: return
    val isArtistLiked = remember(library.likedArtists, catalog.artist) {
        val targetName = normalizeArtistKey(catalog.artist.name)
        library.likedArtists.any {
            it.id == catalog.artist.id || normalizeArtistKey(it.name) == targetName
        }
    }
    RedesignedArtistDetailScreen(
        catalog = catalog,
        layout = layout,
        activeTrackId = activeTrackId,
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
        onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
        isArtistLiked = isArtistLiked,
        onToggleLikeArtist = { viewModel.toggleLikeArtist(catalog.artist) },
        onStartArtistRadio = if (catalog.tracks.isNotEmpty()) {
            { viewModel.startArtistRadio(catalog.tracks, catalog.artist.name) }
        } else null,
        onAddArtistToFolder = {
            uiState.folderPickerEntryTarget = FolderEntryRef(
                type = FolderEntryType.ARTIST,
                id = catalog.artist.id,
                title = catalog.artist.name,
                subtitle = "",
                artworkUrl = catalog.artist.thumbnailUrl.orEmpty()
            )
        },
        onTrackInfo = { uiState.trackInfoTarget = it }
    )
}

@Composable
private fun AlbumRouteContent(
    albumCatalog: AlbumCatalogState?,
    library: LibraryState,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    appContext: Context,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel
) {
    val strings = LocalYonsoundStrings.current
    val catalog = albumCatalog ?: return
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
        activeTrackId = activeTrackId,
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
        onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
        isAlbumSaved = isAlbumSaved,
        onToggleSaveAlbum = { viewModel.toggleSaveAlbum(catalog.album) },
        onOpenArtist = {
            viewModel.closeAlbum()
            viewModel.openArtistByName(catalog.album.artist, catalog.album.thumbnailUrl)
        },
        onShareAlbum = {
            val url = albumShareUrl(catalog.album.id)
            val text = "${catalog.album.title} — ${catalog.album.artist}: $url"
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
            uiState.folderPickerEntryTarget = FolderEntryRef(
                type = FolderEntryType.ALBUM,
                id = catalog.album.id,
                title = catalog.album.title,
                subtitle = catalog.album.artist,
                artworkUrl = catalog.album.thumbnailUrl.orEmpty()
            )
        },
        onTrackInfo = { uiState.trackInfoTarget = it }
    )
}

@Composable
private fun LibraryRouteContent(
    library: LibraryState,
    libraryListState: LazyListState,
    auth: AuthState,
    listeningHistory: List<ListeningEvent>,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    localAudio: LocalAudioState,
    offlineDownloads: OfflineDownloadState,
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel,
    openRewindStory: () -> Unit,
    onLaunchImportPlaylistFile: () -> Unit,
    onLaunchExportBackup: () -> Unit,
    onLaunchRestoreBackup: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    MinimalLibraryScreen(
        library = library,
        auth = auth,
        hasRewindHistory = listeningHistory.isNotEmpty(),
        layout = layout,
        selectedCategory = uiState.selectedLibraryCategory,
        activeTrackId = activeTrackId,
        likedIds = likedIds,
        onSelectCategory = { uiState.selectedLibraryCategory = it },
        onOpenLiked = { uiState.openedPlaylistId = LIKED_PLAYLIST_ID },
        onOpenPlaylist = { uiState.openedPlaylistId = it },
        onOpenArtistByName = { name, thumb ->
            viewModel.openArtistByName(name, thumb)
        },
        onOpenRewind = openRewindStory,
        onCreatePlaylist = { uiState.showCreatePlaylistDialog = true },
        onImportPublicUrl = { uiState.showImportUrlDialog = true },
        onOpenYtLogin = { uiState.showYtLoginDialog = true },
        onSyncYtMusic = viewModel::syncYtMusic,
        onPlayTrack = { track, queue ->
            val isRecent = queue === library.recentTracks || uiState.selectedLibraryCategory == LibraryCategory.RECENT
            val isLiked = queue === library.likedTracks || uiState.selectedLibraryCategory == LibraryCategory.LIKED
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
        onAddToPlaylist = { uiState.trackToAddToPlaylist = it },
        rootListState = libraryListState,
        listeningHistory = listeningHistory,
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
        onTrackInfo = { uiState.trackInfoTarget = it },
        onImportPlaylistFile = onLaunchImportPlaylistFile,
        onExportBackup = onLaunchExportBackup,
        onRestoreBackup = onLaunchRestoreBackup,
        offlineDownloads = offlineDownloads,
        onCreateFolder = viewModel::createFolder,
        onOpenFolder = { uiState.openedFolderId = it },
        onPlayFolder = viewModel::playFolderSequential,
        onTogglePinFolder = { folder -> viewModel.togglePinFolder(folder.id) },
        onDownloadTrack = viewModel::downloadTrack,
        onCancelDownload = viewModel::cancelDownload,
        onDeleteDownload = viewModel::deleteDownload,
        onDeleteAllDownloads = viewModel::deleteAllDownloads
    )
}
