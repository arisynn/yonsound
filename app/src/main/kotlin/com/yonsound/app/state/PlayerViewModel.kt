package com.yonsound.app.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yonsound.app.ui.components.PlaybackDiagnosticInfo as UiPlaybackDiagnosticInfo
import com.yonsound.app.ui.components.brandStreamRouteName
import com.yonsound.app.ui.settings.ProxySettings
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Presentation-layer ViewModel facade bound by `MainActivity` and `YonsoundApp`.
 *
 * Delegates business state & orchestration to domain controllers:
 * - [SettingsAndPreferencesController]
 * - [ExploreCatalogController]
 * - [SearchController]
 * - [PlaybackControlDelegate]
 * - [LibraryAndFoldersController]
 *
 * Invariant: Public/internal flow names and method signatures are preserved 1:1 for UI & tests.
 */
internal data class VerificationPromptState(
    val isSessionExpired: Boolean,
    val message: String
)

internal data class VerificationConsentRequest(
    val trackId: String?,
    val trackTitle: String?,
    val reason: String
)

internal fun shouldClearVerificationPromptsOnStatus(status: com.yonsound.engine.api.PlaybackStatus): Boolean =
    status == com.yonsound.engine.api.PlaybackStatus.PLAYING

internal class PlayerViewModel(
    private val engine: YonsoundEngine,
    initialThemeMode: ThemeMode = ThemeMode.AUTO,
    onPersistThemeMode: (ThemeMode) -> Unit = {},
    initialFontPreference: FontPreference = FontPreference.YONSOUND,
    onPersistFontPreference: (FontPreference) -> Unit = {},
    initialAodEnabled: Boolean = true,
    onPersistAodEnabled: (Boolean) -> Unit = {},
    initialAppLanguage: AppLanguage = AppLanguage.SYSTEM,
    onPersistAppLanguage: (AppLanguage) -> Unit = {},
    proxyStore: ProxySettingsStore? = null,
    streamingStore: StreamingSettingsStore? = null,
    initialSessionDisplayName: String = "",
    private val onPersistSessionDisplayName: (String) -> Unit = {},
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    val playback = engine.playbackState
    val flags = engine.flags
    val library = engine.libraryState
    val auth = engine.authState
    val listeningHistory = engine.listeningHistory
    val searchHistory = engine.searchHistory
    val localAudio = engine.localAudioState
    val offlineDownloads = engine.offlineDownloads

    private val _sessionDisplayName = MutableStateFlow(initialSessionDisplayName)
    val sessionDisplayName = _sessionDisplayName.asStateFlow()

    private val _diagnosticDialogTarget = MutableStateFlow<UiPlaybackDiagnosticInfo?>(null)
    val diagnosticDialogTarget = _diagnosticDialogTarget.asStateFlow()

    private val _verificationPrompt = MutableStateFlow<VerificationPromptState?>(null)
    val verificationPrompt = _verificationPrompt.asStateFlow()

    private val _verificationConsentRequest = MutableStateFlow<VerificationConsentRequest?>(null)
    val verificationConsentRequest = _verificationConsentRequest.asStateFlow()

    private val _showVerificationWebView = MutableStateFlow(false)
    val showVerificationWebView = _showVerificationWebView.asStateFlow()

    private val _showOfflineSheet = MutableStateFlow(false)
    val showOfflineSheet = _showOfflineSheet.asStateFlow()

    private val _backgroundVerificationEvents = MutableSharedFlow<VerificationConsentRequest>(extraBufferCapacity = 4)
    val backgroundVerificationEvents = _backgroundVerificationEvents.asSharedFlow()

    @Volatile
    private var isAppInForeground: Boolean = true

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val settingsController = SettingsAndPreferencesController(
        engine = engine,
        scope = viewModelScope,
        initialThemeMode = initialThemeMode,
        onPersistThemeMode = onPersistThemeMode,
        initialFontPreference = initialFontPreference,
        onPersistFontPreference = onPersistFontPreference,
        initialAodEnabled = initialAodEnabled,
        onPersistAodEnabled = onPersistAodEnabled,
        initialAppLanguage = initialAppLanguage,
        onPersistAppLanguage = onPersistAppLanguage,
        proxyStore = proxyStore,
        streamingStore = streamingStore,
        emitMessage = { _messages.emit(it) },
        tryEmitMessage = { _messages.tryEmit(it) },
        ioDispatcher = ioDispatcher
    )

    private val exploreController = ExploreCatalogController(
        engine = engine,
        scope = viewModelScope,
        emitMessage = { _messages.emit(it) },
        s = settingsController::s
    )

    private val searchController = SearchController(
        engine = engine,
        scope = viewModelScope,
        onRefreshDiscoverAfterSubmit = {
            if (exploreController.discoverFeed.value == DiscoverFeed() && !exploreController.discoverLoading.value) {
                exploreController.refreshDiscoverFeed(force = false)
            }
        }
    )

    private val playbackController = PlaybackControlDelegate(
        engine = engine,
        scope = viewModelScope,
        emitMessage = { _messages.emit(it) },
        tryEmitMessage = { _messages.tryEmit(it) },
        currentLanguage = { settingsController.appLanguage.value },
        s = settingsController::s
    )

    private val libraryController = LibraryAndFoldersController(
        engine = engine,
        scope = viewModelScope,
        explore = exploreController,
        playback = playbackController,
        emitMessage = { _messages.emit(it) },
        tryEmitMessage = { _messages.tryEmit(it) },
        s = settingsController::s
    )

    val activeAddToPlaylistId = libraryController.activeAddToPlaylistId
    val cacheSizeBytes = settingsController.cacheSizeBytes
    val cacheBreakdown = settingsController.cacheBreakdown
    val searchSuggestions = searchController.searchSuggestions
    val topResult = searchController.topResult
    val localFuzzyTracks = searchController.localFuzzyTracks
    val playlistImportBusy = libraryController.playlistImportBusy
    val playlistImportProgress = libraryController.playlistImportProgress
    val syncingPlaylistIds = libraryController.syncingPlaylistIds
    val backupBusy = libraryController.backupBusy
    val themeMode = settingsController.themeMode
    val fontPreference = settingsController.fontPreference
    val aodEnabled = settingsController.aodEnabled
    val appLanguage = settingsController.appLanguage
    val proxySettings = settingsController.proxySettings
    val proxySettingsBusy = settingsController.proxySettingsBusy
    val streamingSettings = settingsController.streamingSettings
    val streamingMetrics = settingsController.streamingMetrics
    val streamSourceHealth = settingsController.streamSourceHealth
    val streamRouteOptions = settingsController.streamRouteOptions
    val isProbingStreamRoutes = settingsController.isProbingStreamRoutes
    private var discoverInitialized = false
    val query = searchController.query
    val searchTab = searchController.searchTab
    val results = searchController.results
    val artistCatalog = exploreController.artistCatalog
    val albumCatalog = exploreController.albumCatalog
    val homeRecs = exploreController.homeRecs
    val homeLoading = exploreController.homeLoading
    val discoverFeed = exploreController.discoverFeed
    val discoverLoading = exploreController.discoverLoading
    val discovery = combine(library, listeningHistory, homeRecs, discoverFeed, ::buildDiscovery)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AdaptiveDiscovery())
    val chartCatalog = exploreController.chartCatalog
    val loadedCharts = exploreController.loadedCharts
    val loadingChartId = exploreController.loadingChartId
    val exploreMood = exploreController.exploreMood
    val exploreMoodTracks = exploreController.exploreMoodTracks
    val exploreMoodLoading = exploreController.exploreMoodLoading

    init {
        engine.setWebCookieRefreshEnabled(true)
        viewModelScope.launch {
            engine.events.collect { event ->
                when (event) {
                    is EngineEvent.Error -> {
                        if (event.code == "NO_INTERNET") {
                            _diagnosticDialogTarget.value = null
                            _showOfflineSheet.value = true
                        } else if (event.code !in setOf(
                                "SEARCH_FAILED",
                                "ARTIST_SEARCH_FAILED",
                                "ARTIST_TRACKS_FAILED",
                                "ALBUM_SEARCH_FAILED",
                                "ALBUM_TRACKS_FAILED",
                                "RELATED_FAILED"
                            )
                        ) {
                            if (event.code == "VERIFICATION_REQUIRED" || event.code == "SESSION_EXPIRED") {
                                _verificationPrompt.value = VerificationPromptState(
                                    isSessionExpired = event.code == "SESSION_EXPIRED",
                                    message = event.message
                                )
                            } else if (flags.value.isOffline) {
                                _diagnosticDialogTarget.value = null
                                _showOfflineSheet.value = true
                            } else {
                                val isPlaybackErr = event.code.contains("PLAY", ignoreCase = true) ||
                                    event.code.contains("STREAM", ignoreCase = true) ||
                                    event.code.contains("UNAVAILABLE", ignoreCase = true) ||
                                    event.message.contains("tidak tersedia", ignoreCase = true) ||
                                    event.message.contains("gagal diputar", ignoreCase = true) ||
                                    event.message.contains("unavailable", ignoreCase = true)
                                if (isPlaybackErr) {
                                    showPlaybackDiagnostic(event.message)
                                } else {
                                    _messages.emit(event.message)
                                }
                            }
                        }
                    }
                    is EngineEvent.LibrarySynced -> {
                        _messages.emit(
                            settingsController.s(
                                "${event.playlistCount} playlist & Suka disinkronkan",
                                "${event.playlistCount} playlists & Liked synced"
                            )
                        )
                    }
                    is EngineEvent.VerificationConsentRequired -> {
                        val req = VerificationConsentRequest(
                            trackId = event.trackId,
                            trackTitle = event.trackTitle,
                            reason = event.reason
                        )
                        _verificationConsentRequest.value = req
                        if (!isAppInForeground) {
                            _backgroundVerificationEvents.tryEmit(req)
                        }
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            flags.collect { currentFlags ->
                if (!currentFlags.isOffline && _showOfflineSheet.value) {
                    _showOfflineSheet.value = false
                }
            }
        }
        viewModelScope.launch {
            playback.collect { state ->
                if (shouldClearVerificationPromptsOnStatus(state.status)) {
                    if (_verificationPrompt.value != null) {
                        _verificationPrompt.value = null
                    }
                    if (_verificationConsentRequest.value != null) {
                        _verificationConsentRequest.value = null
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsController.loadPersistedSettings()
            try {
                engine.initialize()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A playback action can reconnect without blocking access to search.
            }
        }
        refreshHomeRecommendations(force = false)
    }

    fun ensureDiscoverLoaded() {
        if (discoverInitialized) return
        discoverInitialized = true
        if (discoverFeed.value == DiscoverFeed() && !discoverLoading.value) {
            exploreController.refreshDiscoverFeed(force = false)
        }
        if (chartCatalog.isNotEmpty()) {
            val firstId = chartCatalog.first().id
            if (loadedCharts.value[firstId] == null && loadingChartId.value != firstId) {
                exploreController.selectChart(firstId, forceRefresh = false)
            }
        }
    }

    fun refreshDiscoverFeed(force: Boolean = true) = exploreController.refreshDiscoverFeed(force)
    fun selectChart(chartId: String, forceRefresh: Boolean = false) = exploreController.selectChart(chartId, forceRefresh)
    fun selectChartRegion(regionCode: String) = exploreController.selectChartRegion(regionCode)
    fun refreshHomeRecommendations(force: Boolean = true) = exploreController.refreshHomeRecommendations(force)
    fun getRewindSummary(period: RewindPeriod): RewindSummary = engine.getRewindSummary(period)

    fun setThemeMode(mode: ThemeMode) = settingsController.setThemeMode(mode)
    fun setFontPreference(preference: FontPreference) = settingsController.setFontPreference(preference)
    fun setAodEnabled(enabled: Boolean) = settingsController.setAodEnabled(enabled)
    fun setAppLanguage(language: AppLanguage) = settingsController.setAppLanguage(language)

    fun updateSessionDisplayName(name: String) {
        val clean = name.trim().take(32)
        _sessionDisplayName.value = clean
        onPersistSessionDisplayName(clean)
    }

    fun dismissPlaybackDiagnostic() {
        _diagnosticDialogTarget.value = null
    }

    fun dismissOfflineSheet() {
        _showOfflineSheet.value = false
    }

    fun dismissVerificationPrompt() {
        _verificationPrompt.value = null
    }

    fun setAppInForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
    }

    fun requestVerificationConsentFromNotification(
        trackId: String?,
        trackTitle: String?,
        reason: String?
    ) {
        _verificationConsentRequest.value = VerificationConsentRequest(
            trackId = trackId,
            trackTitle = trackTitle,
            reason = reason.orEmpty()
        )
    }

    fun acceptVerificationConsent() {
        _verificationPrompt.value = null
        _verificationConsentRequest.value = null
        _showVerificationWebView.value = true
    }

    fun dismissVerificationConsent() {
        _verificationConsentRequest.value = null
        _showVerificationWebView.value = false
    }

    fun completeVerificationConsent(visitorData: String? = null) {
        _verificationPrompt.value = null
        _verificationConsentRequest.value = null
        _showVerificationWebView.value = false
        val cleanVisitor = visitorData?.trim()?.takeIf { it.isNotEmpty() }
        engine.onVerificationConsentCompleted(visitorData = cleanVisitor)
        _messages.tryEmit(
            settingsController.s(
                "Verifikasi selesai, melanjutkan pemutaran…",
                "Verification complete, resuming playback…"
            )
        )
    }

    fun showPlaybackDiagnostic(fallbackMessage: String? = null) {
        val engineDiag = engine.getLastPlaybackDiagnostic()
        val currentTrack = playback.value.currentTrack
        val routes = engineDiag?.attemptedClients
            ?.map(::brandStreamRouteName)
            ?.distinct()
            .orEmpty()
        _diagnosticDialogTarget.value = UiPlaybackDiagnosticInfo(
            trackTitle = engineDiag?.trackTitle ?: currentTrack?.title,
            trackArtist = currentTrack?.artist,
            trackId = engineDiag?.trackId ?: currentTrack?.id,
            errorReason = fallbackMessage?.takeIf { it.isNotBlank() }
                ?: engineDiag?.reason
                ?: settingsController.s(
                    "Lagu ini tidak tersedia dari sumber streaming saat ini.",
                    "This track is currently unavailable from streaming sources."
                ),
            httpStatus = engineDiag?.httpStatus,
            routesTried = routes,
            timestampEpochMs = engineDiag?.timestampEpochMs ?: System.currentTimeMillis()
        )
    }

    fun refreshCurrentStream() {
        engine.refreshCurrentStream()
        _messages.tryEmit(
            settingsController.s(
                "Menyegarkan & mencoba jalur stream lain…",
                "Refreshing & trying another stream route…"
            )
        )
    }

    fun getListeningHistorySnapshot(): List<ListeningEvent> = engine.getListeningHistorySnapshot()
    fun restoreListeningHistory(events: List<ListeningEvent>) = engine.restoreListeningHistory(events)
    fun restoreFullBackup(
        libraryJson: String,
        historyEvents: List<ListeningEvent>,
        restoredPrefsNote: String? = null,
        onLibraryRestored: (() -> String?)? = null
    ) = libraryController.restoreFullBackup(libraryJson, historyEvents, restoredPrefsNote, onLibraryRestored)

    suspend fun resolveSharedTrack(trackId: String): TrackItem? {
        val cleanId = trackId.trim()
        if (cleanId.isBlank()) return null
        return engine.searchTracks(cleanId, limit = 5)
            .getOrNull()
            ?.firstOrNull { it.id == cleanId }
    }

    fun selectExploreMood(mood: ExploreMoodChip) = exploreController.selectExploreMood(mood)
    fun selectSearchTab(tab: SearchTab) = searchController.selectSearchTab(tab)
    fun changeQuery(value: String) = searchController.changeQuery(value)
    fun submitSearch(query: String) = searchController.submitSearch(query)
    fun removeSearchHistoryItem(query: String) = searchController.removeSearchHistoryItem(query)
    fun clearSearchHistory() = searchController.clearSearchHistory()
    fun retrySearch() = searchController.retrySearch()

    fun openArtist(artist: ArtistItem) = exploreController.openArtist(artist)
    fun openArtistByName(
        artistName: String,
        fallbackThumbnailUrl: String? = null,
        knownArtistId: String? = null
    ) = exploreController.openArtistByName(artistName, fallbackThumbnailUrl, knownArtistId)
    fun retryArtist() = exploreController.retryArtist()
    fun closeArtist() = exploreController.closeArtist()
    fun openAlbum(album: AlbumItem) = exploreController.openAlbum(album)
    fun retryAlbum() = exploreController.retryAlbum()
    fun closeAlbum() = exploreController.closeAlbum()
    fun openAlbumByName(albumTitle: String, artistName: String, artworkUrl: String? = null) =
        exploreController.openAlbumByName(albumTitle, artistName, artworkUrl)

    fun updateProxySettings(settings: ProxySettings, onSaved: () -> Unit) =
        settingsController.updateProxySettings(settings, onSaved)
    fun refreshStreamingStatus() = settingsController.refreshStreamingStatus()
    fun loadStreamRoutes(forceProbe: Boolean = false) = settingsController.loadStreamRoutes(forceProbe)
    fun selectStreamRoute(clientId: String) = settingsController.selectStreamRoute(clientId)
    fun resetStreamingRoutes() = settingsController.resetStreamingRoutes()
    fun updateStreamingSettings(settings: StreamingSettings) = settingsController.updateStreamingSettings(settings)
    fun setAudioCacheLimitMb(mb: Int) = settingsController.setAudioCacheLimitMb(mb)
    fun buildSafeDiagnosticsSummary(): String = settingsController.buildSafeDiagnosticsSummary()

    fun play(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = track.title
    ) = playbackController.play(track, queue, contextType, contextTitle)
    // A search result is a single selection, independent of the visible sort and filter.
    fun playSearchResult(track: TrackItem) =
        playbackController.play(track, listOf(track), PlaybackContextType.SEARCH, track.title)

    fun playRewindSoundtrack(track: TrackItem) = playbackController.playRewindSoundtrack(track)
    fun stopRewindSoundtrack() = playbackController.stopRewindSoundtrack()

    override fun onCleared() {
        stopRewindSoundtrack()
        super.onCleared()
    }

    fun playSmartMix(mix: SmartMix, startIndex: Int = 0, shuffle: Boolean = false) =
        playbackController.playSmartMix(mix, startIndex, shuffle)
    fun playPlaylist(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        playlistTitle: String? = null,
        contextType: PlaybackContextType = PlaybackContextType.PLAYLIST
    ) = playbackController.playPlaylist(queue, startIndex, shuffle, playlistTitle, contextType)
    fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        artistOnly: Boolean = false,
        contextType: PlaybackContextType? = null,
        contextTitle: String? = null
    ) = playbackController.playQueue(queue, startIndex, shuffle, artistOnly, contextType, contextTitle)
    fun togglePlayPause() = playbackController.togglePlayPause()
    fun pause() = playbackController.pause()
    fun resume() = playbackController.resume()
    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)
    fun playQueueItem(index: Int, expectedTrackId: String) = playbackController.playQueueItem(index, expectedTrackId)
    fun skipNext() = playbackController.skipNext()
    fun skipPrevious() = playbackController.skipPrevious()
    fun addToQueue(track: TrackItem) = playbackController.addToQueue(track)
    fun addTracksToQueue(tracks: List<TrackItem>) = playbackController.addTracksToQueue(tracks)
    fun playNextInQueue(track: TrackItem) = playbackController.playNextInQueue(track)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playbackController.moveQueueItem(fromIndex, toIndex)
    fun removeFromQueue(index: Int) = playbackController.removeFromQueue(index)
    fun undoRemoveFromQueue(track: TrackItem, originalIndex: Int) =
        playbackController.undoRemoveFromQueue(track, originalIndex)
    fun playQueueItem(occurrenceId: String) = playbackController.playQueueItem(occurrenceId)
    fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) =
        playbackController.moveQueueItem(occurrenceId, targetOccurrenceId)
    fun removeFromQueue(occurrenceId: String) = playbackController.removeFromQueue(occurrenceId)
    fun restoreQueueItem(occurrenceId: String) = playbackController.restoreQueueItem(occurrenceId)
    fun clearQueue() = playbackController.clearQueue()
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeatMode() = playbackController.cycleRepeatMode()
    fun setAutomaticAudioQuality() = engine.setAutomaticAudioQuality()
    fun setAudioQuality(quality: AudioQuality) = playbackController.setAudioQuality(quality)
    fun setSkipSilence(enabled: Boolean) = playbackController.setSkipSilence(enabled)
    fun setNormalizeAudio(enabled: Boolean) = playbackController.setNormalizeAudio(enabled)
    fun setAutoplayEnabled(enabled: Boolean) = playbackController.setAutoplayEnabled(enabled)
    fun setRadioMood(mood: RadioMood) = playbackController.setRadioMood(mood)
    fun selectQueueMoodChip(chip: QueueMoodChip) = playbackController.selectQueueMoodChip(chip)
    fun setPreferredAudioDevice(deviceId: Int?) = playbackController.setPreferredAudioDevice(deviceId)
    fun startArtistRadio(tracks: List<TrackItem>, artistName: String? = null) =
        playbackController.startArtistRadio(tracks, artistName)
    fun setPlaybackSpeed(speed: Float) = playbackController.setPlaybackSpeed(speed)
    fun setSleepTimer(minutes: Int?) = playbackController.setSleepTimer(minutes)
    fun extendSleepTimer(addMinutes: Int = 5) = playbackController.extendSleepTimer(addMinutes)
    fun setSleepAtEndOfTrack(enabled: Boolean) = playbackController.setSleepAtEndOfTrack(enabled)
    fun setCrossfadeSeconds(seconds: Int) = playbackController.setCrossfadeSeconds(seconds)
    fun setEqPreset(preset: EqPreset) = playbackController.setEqPreset(preset)
    fun setEqBandLevel(bandIndex: Int, levelMb: Int) = playbackController.setEqBandLevel(bandIndex, levelMb)

    fun createPlaylist(title: String) = libraryController.createPlaylist(title)
    fun saveTracksAsPlaylist(title: String, tracks: List<TrackItem>) =
        libraryController.saveTracksAsPlaylist(title, tracks)
    fun renamePlaylist(playlistId: String, newTitle: String) = libraryController.renamePlaylist(playlistId, newTitle)
    fun deletePlaylist(playlistId: String) = libraryController.deletePlaylist(playlistId)
    fun addTrackToPlaylist(playlistId: String, track: TrackItem) = libraryController.addTrackToPlaylist(playlistId, track)
    fun removeTrackFromPlaylist(playlistId: String, trackId: String) =
        libraryController.removeTrackFromPlaylist(playlistId, trackId)
    fun togglePinPlaylist(playlistId: String) = libraryController.togglePinPlaylist(playlistId)
    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) =
        libraryController.reorderPlaylistTrack(playlistId, fromIndex, toIndex)
    fun reversePlaylistTracks(playlistId: String) = libraryController.reversePlaylistTracks(playlistId)
    fun syncImportedPlaylist(playlistId: String, silent: Boolean = false) =
        libraryController.syncImportedPlaylist(playlistId, silent)
    fun syncAllImportedPlaylists() = libraryController.syncAllImportedPlaylists()
    fun toggleLike(track: TrackItem) = libraryController.toggleLike(track)
    fun toggleLikeArtist(artist: ArtistItem) = libraryController.toggleLikeArtist(artist)
    fun toggleSaveAlbum(album: AlbumItem) = libraryController.toggleSaveAlbum(album)
    fun importPublicPlaylist(urlOrId: String) = libraryController.importPublicPlaylist(urlOrId)
    fun setLocalMusicEnabled(enabled: Boolean) = libraryController.setLocalMusicEnabled(enabled)
    fun addLocalMusicFolder(treeUri: String, displayName: String?) =
        libraryController.addLocalMusicFolder(treeUri, displayName)
    fun removeLocalMusicFolder(treeUri: String) = libraryController.removeLocalMusicFolder(treeUri)
    fun rescanLocalMusicFolders() = libraryController.rescanLocalMusicFolders()
    fun importPlaylistFromText(name: String, content: String, extension: String) =
        libraryController.importPlaylistFromText(name, content, extension)
    fun exportPlaylistToM3u8(playlistId: String): Result<String> = libraryController.exportPlaylistToM3u8(playlistId)
    fun exportPlaylistToTxt(playlistId: String): Result<String> = libraryController.exportPlaylistToTxt(playlistId)
    fun exportLibraryBackupJson(): Result<String> = libraryController.exportLibraryBackupJson()
    fun restoreLibraryBackupJson(json: String) = libraryController.restoreLibraryBackupJson(json)
    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun onYtMusicCookieCaptured(cookieHeader: String) {
        _verificationPrompt.value = null
        settingsController.invalidateRouteProbeFreshness()
        libraryController.onYtMusicCookieCaptured(cookieHeader)
    }
    fun syncYtMusic() = libraryController.syncYtMusic()
    fun signOutYtMusic() = libraryController.signOutYtMusic()

    fun createFolder(name: String) = libraryController.createFolder(name)
    fun renameFolder(folderId: String, newName: String) = libraryController.renameFolder(folderId, newName)
    fun deleteFolder(folderId: String) = libraryController.deleteFolder(folderId)
    fun togglePinFolder(folderId: String) = libraryController.togglePinFolder(folderId)
    fun addEntryToFolder(folderId: String, entry: FolderEntryRef) = libraryController.addEntryToFolder(folderId, entry)
    fun removeEntryFromFolder(folderId: String, type: FolderEntryType, entryId: String) =
        libraryController.removeEntryFromFolder(folderId, type, entryId)
    fun reorderFolderEntries(folderId: String, orderedEntries: List<FolderEntryRef>) =
        libraryController.reorderFolderEntries(folderId, orderedEntries)
    fun playFolderSequential(folder: LibraryFolder) = libraryController.playFolderSequential(folder)
    fun playFolderShuffled(folder: LibraryFolder) = libraryController.playFolderShuffled(folder)
    fun downloadFolder(folder: LibraryFolder) = libraryController.downloadFolder(folder)

    fun downloadTrack(track: TrackItem) = libraryController.downloadTrack(track)
    fun downloadTracks(tracks: List<TrackItem>) = libraryController.downloadTracks(tracks)
    fun cancelDownload(trackId: String) = libraryController.cancelDownload(trackId)
    fun deleteDownload(trackId: String) = libraryController.deleteDownload(trackId)
    fun deleteDownloads(trackIds: List<String>) = libraryController.deleteDownloads(trackIds)
    fun deleteAllDownloads() = libraryController.deleteAllDownloads()
    fun setDownloadWifiOnly(enabled: Boolean) = libraryController.setDownloadWifiOnly(enabled)
    fun setDownloadQuality(quality: AudioQuality) = libraryController.setDownloadQuality(quality)

    fun refreshCacheSize(cacheDir: File) = settingsController.refreshCacheSize(cacheDir)
    fun clearTemporaryCache(cacheDir: File, onClearImageMemoryCache: () -> Unit = {}) =
        settingsController.clearTemporaryCache(cacheDir, onClearImageMemoryCache)

    fun startPlaylistAddMode(playlistId: String) = libraryController.startPlaylistAddMode(playlistId)
    fun finishPlaylistAddMode(): String? = libraryController.finishPlaylistAddMode()
    fun toggleTrackInActivePlaylist(track: TrackItem) = libraryController.toggleTrackInActivePlaylist(track)
}
