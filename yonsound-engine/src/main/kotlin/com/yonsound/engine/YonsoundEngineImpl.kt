package com.yonsound.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioCacheStats
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackDiagnosticInfo
import com.yonsound.engine.api.PoTokenProvider
import com.yonsound.engine.api.PoTokenResult
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.charts.ExternalChartClient
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.library.RewindAggregator
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.LocalAudioMetadataUtils
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.local.OfflineDownloadStore
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.network.readClientProfileConfig
import com.yonsound.engine.playback.PlaybackSessionStore
import com.yonsound.engine.playback.YonsoundAudioCache
import com.yonsound.engine.playback.YonsoundPlayback
import com.yonsound.engine.playback.YonsoundSourceBridge
import com.yonsound.engine.search.LocalFuzzySearch
import com.yonsound.engine.search.SearchHistoryStore
import com.yonsound.engine.session.YonsoundAccount
import com.yonsound.engine.session.YonsoundAuthStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Composition root and public facade implementation for [YonsoundEngine].
 *
 * Delegates catalog/charts to [EngineCatalogCoordinator], import/export to
 * [EngineImportExportCoordinator], playback to [YonsoundPlayback], library mutations to
 * [YonsoundLibrary], and account lifecycle to [YonsoundAccount].
 *
 * Invariant: Excluded from `desktop` JVM compilation in `desktop/build.gradle.kts`.
 */
internal class YonsoundEngineImpl(
    private val appContext: Context,
    private val sourceProvider: MusicSourceProvider,
    private val libraryStore: LocalLibraryStore = LocalLibraryStore(File(appContext.filesDir, "yonsound_library.json")),
    private val historyStore: ListeningHistoryStore = ListeningHistoryStore(File(appContext.filesDir, "yonsound_rewind_history.json")),
    private val searchHistoryStore: SearchHistoryStore = SearchHistoryStore(File(appContext.filesDir, "yonsound_search_history.json")),
    private val playbackSessionStore: PlaybackSessionStore = PlaybackSessionStore(File(appContext.filesDir, PlaybackSessionStore.DEFAULT_FILE_NAME)),
    private val localAudioManager: LocalAudioLibraryManager = LocalAudioLibraryManager(
        appContext = appContext,
        indexFile = File(appContext.filesDir, "local_audio_index.json"),
        bridgeFile = File(appContext.filesDir, "local_yt_bridge.json")
    ),
    private val offlineDownloadManager: OfflineDownloadManager = OfflineDownloadManager(
        downloadsDir = File(appContext.filesDir, OfflineDownloadStore.DEFAULT_DIR_NAME),
        streamResolver = { trackId, quality -> sourceProvider.resolveStream(trackId, quality) },
        isWifiConnected = { OfflineDownloadManager.isWifiNetworkConnected(appContext) },
        invalidateStream = { quality, stream -> sourceProvider.invalidateStream(quality, stream) }
    ),
    private val authStore: YonsoundAuthStore = YonsoundAuthStore(appContext),
    private val catalogClient: YonsoundCatalogClient = YonsoundCatalogClient(
        onResponseCookies = YonsoundSourceBridge::absorbAccountCookies
    ),
    private val smartFeed: YonsoundSmartFeed = YonsoundSmartFeed(
        onResponseCookies = YonsoundSourceBridge::absorbAccountCookies
    )
) : YonsoundEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val playbackPreferences = appContext.getSharedPreferences("yonsound_playback", Context.MODE_PRIVATE)
    private val audioQualityLock = Any()
    private var selectedAudioQuality = playbackPreferences.getString(AUDIO_QUALITY_KEY, null)?.let { name ->
        AudioQuality.entries.firstOrNull { it.name == name }
    }
    private val savedNormalizeAudio = playbackPreferences.getBoolean(NORMALIZE_AUDIO_KEY, false)

    private val _flags = MutableStateFlow(
        YonsoundSourceBridge.identities.currentConfig().let { identity ->
            EngineFlags(
                preferredQuality = networkAudioQuality(),
                automaticAudioQuality = selectedAudioQuality == null,
                normalizeAudio = savedNormalizeAudio,
                identityMode = identity.mode,
                proxyPoolSize = identity.proxies.size,
                isOffline = !checkConnectivityOnline()
            )
        }
    )
    override val flags = _flags.asStateFlow()
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 32)
    override val events = _events.asSharedFlow()

    private val released = AtomicBoolean()
    internal val isReleased: Boolean get() = released.get()

    private val library = YonsoundLibrary(libraryStore, sourceProvider, catalogClient, historyStore)
    private val playback = YonsoundPlayback(
        appContext = appContext,
        sourceProvider = sourceProvider,
        library = library,
        scope = scope,
        _flags = _flags,
        _events = _events,
        isReleased = { isReleased },
        sessionStore = playbackSessionStore,
        onVerificationRequired = { trackId, trackTitle, reason ->
            onPlaybackVerificationRequired(trackId, trackTitle, reason)
        }
    )
    private val account = YonsoundAccount(
        appContext = appContext,
        authStore = authStore,
        catalogClient = catalogClient,
        library = library,
        scope = scope,
        _events = _events,
        isReleased = { isReleased },
        onAuthRecoveryReload = { force ->
            if (force) playback.reloadCurrentTrackFull(forcePlay = true)
            else playback.reloadIfInErrorOrStalled()
        }
    ) { health, checkedAt ->
        _flags.update { it.copy(routeHealth = it.routeHealth.copy(session = health, lastSessionCheckMs = checkedAt)) }
    }
    private val catalog = EngineCatalogCoordinator(
        appContext = appContext,
        sourceProvider = sourceProvider,
        catalogClient = catalogClient,
        smartFeed = smartFeed,
        library = library,
        searchHistoryStore = searchHistoryStore,
        localAudioManager = localAudioManager,
        activeSession = account::activeSession,
        flags = _flags,
        events = _events,
        isReleased = { isReleased }
    )
    private val importExport = EngineImportExportCoordinator(
        library = library,
        sourceProvider = sourceProvider,
        localAudioManager = localAudioManager,
        isReleased = { isReleased },
        onLibraryMutated = catalog::invalidateHomeCache
    )

    override val libraryState = library.state
    override val listeningHistory = library.listeningHistory
    override val searchHistory = searchHistoryStore.history
    override val localAudioState = localAudioManager.state
    override val offlineDownloads = offlineDownloadManager.state
    override val playbackState = playback.state
    override val authState = account.state
    override val lastPlaybackDiagnostic = YonsoundDiagnostics.lastPlaybackDiagnostic

    private fun checkConnectivityOnline(): Boolean = runCatching {
        val active = connectivity?.activeNetwork ?: return@runCatching false
        val caps = connectivity.getNetworkCapabilities(active) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private fun networkAudioQuality(): AudioQuality =
        effectiveAudioQuality(selectedAudioQuality, connectivity?.activeNetwork != null && connectivity.isActiveNetworkMetered)

    private val playbackNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        private var active: Network? = null

        override fun onAvailable(network: Network) {
            if (active != null && active != network) {
                YonsoundSourceBridge.identities.onNetworkChanged()
            }
            active = network
            _flags.update { if (it.isOffline) it.copy(isOffline = false) else it }
        }

        override fun onLost(network: Network) {
            if (active != network) return
            active = null
            val stillOnline = checkConnectivityOnline()
            _flags.update { it.copy(isOffline = !stillOnline) }
            scope.launch { playback.onNetworkChanged(stillOnline) }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (active != network) return
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            _flags.update { it.copy(isOffline = !hasInternet) }
            scope.launch { playback.onNetworkChanged(validated) }
            synchronized(audioQualityLock) {
                if (isReleased || selectedAudioQuality != null) return
                val unmetered = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                val quality = effectiveAudioQuality(selectedAudioQuality, metered = !unmetered)
                if (quality != _flags.value.preferredQuality) {
                    playback.setAudioQuality(quality, automatic = true)
                }
            }
        }
    }

    init {
        YonsoundSourceBridge.initializeContext(appContext)
        LyricsClient.setLocalLyricsResolver(localAudioManager::resolveLocalLyrics)
        YonsoundSourceBridge.setQuality(_flags.value.preferredQuality)
        connectivity?.registerDefaultNetworkCallback(playbackNetworkCallback)
        ClientProfileConfigs.loadOnFirstUse {
            try {
                val file = appContext.getExternalFilesDir(null)?.let { File(it, "youtube-clients.json") }
                if (file?.isFile == true) readClientProfileConfig(file) else YouTubeClientConfig()
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CLIENT_CONFIG, error)
                YouTubeClientConfig()
            }
        }
        YonsoundSourceBridge.setSessionProvider(account::activeSession)
        YonsoundSourceBridge.setAccountSignals(account::absorbCookies, account::onAccountRejected)
        val visitorPrefs = appContext.getSharedPreferences("yonsound_visitor", Context.MODE_PRIVATE)
        VisitorDataStore.attachStorage(
            load = {
                val id = visitorPrefs.getString("id", null)
                if (id != null) id to visitorPrefs.getLong("at", 0L) else null
            },
            save = { id, at ->
                visitorPrefs.edit().putString("id", id).putLong("at", at).apply()
            }
        )
        YonsoundSourceBridge.webLoginHandler = { cookies, visitor ->
            saveYtMusicSession(cookies, visitor).isSuccess
        }
        YonsoundSourceBridge.setCallbacks(
            owner = this,
            onResolving = { resolving ->
                _flags.update { it.copy(isResolvingStream = resolving) }
            },
            onResolved = { trackId, bitrate ->
                _events.tryEmit(EngineEvent.StreamResolved(trackId, bitrate))
                if (bitrate > 0 && playbackState.value.currentTrack?.id == trackId && _flags.value.activePlaybackBitrateKbps == null) {
                    _flags.update { it.copy(activePlaybackBitrateKbps = bitrate) }
                }
            },
            onStreamOpened = { stream ->
                playback.onStreamOpened(stream)
            }
        )
        var initialRoute = true
        YonsoundSourceBridge.identities.observeRoutes { stage, identity ->
            if (isReleased) return@observeRoutes
            YonsoundDiagnostics.stage = stage
            val proxyLabel = identity?.proxy?.label
            val config = YonsoundSourceBridge.identities.currentConfig()
            _flags.update {
                it.copy(
                    identityMode = config.mode,
                    identityStage = stage,
                    proxyPoolSize = config.proxies.size,
                    routeHealth = it.routeHealth.copy(
                        identityStage = stage, activeProxyLabel = proxyLabel, proxyPoolSize = config.proxies.size
                    )
                )
            }
            if (!initialRoute) _events.tryEmit(EngineEvent.IdentityRotated(stage, proxyLabel))
            initialRoute = false
        }
        YonsoundSourceBridge.updateLikedIds(library.state.value.likedTracks.map { it.id }.toSet())
        playback.sessionProvider = account::activeSession
        playback.localAudioManager = localAudioManager
        playback.offlineDownloadManager = offlineDownloadManager
        YonsoundSourceBridge.setLocalTrackUriResolver(localAudioManager::resolveLocalUriForTrackId)
        YonsoundSourceBridge.setOfflineDownloadResolver(offlineDownloadManager::findDownloadedFile)
        _flags.update { it.copy(localMusicEnabled = localAudioManager.state.value.enabled) }
        scope.launch {
            localAudioManager.state.collect { localState ->
                _flags.update { it.copy(localMusicEnabled = localState.enabled) }
            }
        }
        scope.launch {
            library.state.collect { lib ->
                YonsoundSourceBridge.updateLikedIds(lib.likedTracks.map { it.id }.toSet())
            }
        }
        YonsoundSourceBridge.setLikeToggleHandler { trackId ->
            scope.launch(Dispatchers.IO) {
                val track = playbackState.value.currentTrack?.takeIf { it.id == trackId }
                    ?: playbackState.value.queue.firstOrNull { it.id == trackId }
                    ?: library.state.value.likedTracks.firstOrNull { it.id == trackId }
                if (track != null) {
                    toggleLike(track)
                }
            }
        }
    }

    private fun onPlaybackVerificationRequired(trackId: String?, trackTitle: String?, reason: String) {
        account.markVerificationPending()
        _events.tryEmit(
            EngineEvent.VerificationConsentRequired(
                trackId = trackId,
                trackTitle = trackTitle,
                reason = reason
            )
        )
    }

    override suspend fun initialize() {
        account.keepAlive()
        playback.initialize()
        if (localAudioManager.needsSchemaMigrationScan()) {
            scope.launch { localAudioManager.rescan() }
        }
    }

    override suspend fun searchTracks(query: String, limit: Int) = catalog.searchTracks(query, limit)
    override suspend fun searchArtists(query: String, limit: Int) = catalog.searchArtists(query, limit)
    override suspend fun searchAlbums(query: String, limit: Int) = catalog.searchAlbums(query, limit)
    override suspend fun getSearchSuggestions(query: String) = catalog.getSearchSuggestions(query)
    override suspend fun getSearchTopResult(query: String) = catalog.getSearchTopResult(query)

    override fun recordSearchQuery(query: String) {
        if (!isReleased) {
            searchHistoryStore.record(query)
            catalog.invalidateDiscoverCache()
        }
    }

    override fun removeSearchHistoryItem(query: String) {
        if (!isReleased) searchHistoryStore.remove(query)
    }

    override fun clearSearchHistory() {
        if (!isReleased) searchHistoryStore.clear()
    }

    override fun searchLocalLibrary(query: String, limit: Int): List<TrackItem> {
        if (isReleased || query.isBlank()) return emptyList()
        val localState = localAudioManager.state.value
        val localTracks = if (localState.enabled) localState.tracks else emptyList()
        return LocalFuzzySearch.search(
            query = query,
            library = library.state.value,
            localAudioTracks = localTracks,
            limit = limit
        )
    }

    override suspend fun getArtistTracks(artist: ArtistItem, limit: Int) = catalog.getArtistTracks(artist, limit)
    override suspend fun getArtistProfile(artist: ArtistItem, limit: Int) = catalog.getArtistProfile(artist, limit)
    override suspend fun getAlbumTracks(album: AlbumItem, limit: Int) = catalog.getAlbumTracks(album, limit)
    override suspend fun getDiscoverFeed(forceRefresh: Boolean) = catalog.getDiscoverFeed(forceRefresh)
    override fun getChartCatalog(): List<ChartCatalogEntry> = catalog.getChartCatalog()
    override suspend fun getChartById(chartId: String, forceRefresh: Boolean) = catalog.getChartById(chartId, forceRefresh)
    override suspend fun getRegionChart(regionCode: String, forceRefresh: Boolean) = catalog.getRegionChart(regionCode, forceRefresh)
    override suspend fun getRelatedTracks(trackId: String, limit: Int) = catalog.getRelatedTracks(trackId, limit)
    override suspend fun getHomeRecommendations(forceRefresh: Boolean) = catalog.getHomeRecommendations(forceRefresh)

    override fun setIdentityConfig(config: IdentityConfig) {
        if (isReleased) return
        YonsoundSourceBridge.identities.configure(config)
        YonsoundSourceBridge.identities.onNetworkChanged()
        YonsoundSourceBridge.provider.clearFailedClients()
        YonsoundSourceBridge.verificationPending = false
        val applied = YonsoundSourceBridge.identities.currentConfig()
        val poolSize = applied.proxies.size
        _flags.update {
            it.copy(identityMode = applied.mode, proxyPoolSize = poolSize, routeHealth = it.routeHealth.copy(proxyPoolSize = poolSize))
        }
        playback.reloadIfInErrorOrStalled()
    }

    override fun setYouTubeClientConfig(config: YouTubeClientConfig) {
        if (!isReleased) {
            ClientProfileConfigs.set(config)
            _flags.update { it.copy(enableSabrFallback = YonsoundSourceBridge.isSabrFallbackEnabled()) }
        }
    }

    override fun setDiagnosticsLogger(logger: ((EngineDiagnostic) -> Unit)?) {
        if (!isReleased) YonsoundDiagnostics.logger = logger
    }

    override fun getRewindSummary(period: RewindPeriod): RewindSummary =
        RewindAggregator.summarize(listeningHistory.value, period)

    override suspend fun playTrack(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType,
        contextTitle: String?
    ) = playback.select {
        // Never resolve a screenful of search hits, even for clients passing the entire list.
        if (contextType == PlaybackContextType.SEARCH) {
            val selected = catalog.resolveExternalTrackIfNeeded(track) ?: return@select
            playback.playTrack(selected, listOf(selected), contextType, contextTitle)
        } else if (ExternalChartClient.isExternalTrackId(track.id) || queue.any { ExternalChartClient.isExternalTrackId(it.id) }) {
            val baseQueue = if (queue.any { it.id == track.id }) queue else listOf(track) + queue
            val startIdx = baseQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            val (resolvedQueue, resolvedIdx) = catalog.resolveExternalQueueIfNeeded(baseQueue, startIdx)
            val target = resolvedQueue.getOrNull(resolvedIdx) ?: return@select
            playback.playTrack(target, resolvedQueue, contextType, contextTitle)
        } else {
            playback.playTrack(track, queue, contextType, contextTitle)
        }
    }

    override suspend fun playRewindSoundtrack(track: TrackItem, sessionId: String) =
        playback.select { playback.playRewindSoundtrack(track, sessionId) }

    override fun stopRewindSoundtrack(sessionId: String) = playback.stopRewindSoundtrack(sessionId)

    override suspend fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        contextType: PlaybackContextType,
        contextTitle: String?
    ) = playback.select {
        val (resolvedQueue, resolvedIdx) = catalog.resolveExternalQueueIfNeeded(queue, startIndex)
        if (resolvedQueue.isEmpty()) return@select
        playback.playQueue(
            queue = resolvedQueue,
            startIndex = resolvedIdx,
            artistOnly = contextType == PlaybackContextType.ARTIST,
            contextType = contextType,
            contextTitle = contextTitle
        )
    }

    override suspend fun playArtistQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        artistName: String?
    ) = playback.select {
        playback.playQueue(
            queue = queue,
            startIndex = startIndex,
            artistOnly = true,
            contextType = PlaybackContextType.ARTIST,
            contextTitle = artistName
        )
    }

    override suspend fun playPlaylistQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        playlistTitle: String?,
        contextType: PlaybackContextType
    ) = playback.select {
        val (resolvedQueue, resolvedIdx) = catalog.resolveExternalQueueIfNeeded(queue, startIndex)
        if (resolvedQueue.isEmpty()) return@select
        playback.playPlaylistQueue(resolvedQueue, resolvedIdx, playlistTitle, contextType)
    }

    override fun pause() = playback.pause()
    override fun resume() = playback.resume()
    override fun stop() = playback.stop()
    override fun seekTo(positionMs: Long) = playback.seekTo(positionMs)
    override fun skipNext() = playback.skipNext()
    override fun skipPrevious() = playback.skipPrevious()

    override fun playQueueItem(index: Int, expectedTrackId: String) =
        playback.playQueueItem(index, expectedTrackId)

    override fun addToQueue(track: TrackItem) = addTracksToQueue(listOf(track))

    override fun addTracksToQueue(tracks: List<TrackItem>) {
        if (tracks.any { ExternalChartClient.isExternalTrackId(it.id) }) {
            scope.launch(Dispatchers.IO) {
                // Resolve in selection order, without the playback window cap or ID deduplication.
                playback.addTracksToQueue(tracks.mapNotNull { catalog.resolveExternalTrackIfNeeded(it) })
            }
        } else {
            playback.addTracksToQueue(tracks)
        }
    }

    override fun playNextInQueue(track: TrackItem) {
        if (ExternalChartClient.isExternalTrackId(track.id)) {
            scope.launch(Dispatchers.IO) {
                catalog.resolveExternalTrackIfNeeded(track)?.let { playback.playNextInQueue(it) }
            }
        } else {
            playback.playNextInQueue(track)
        }
    }

    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = playback.moveQueueItem(fromIndex, toIndex)
    override fun removeFromQueue(index: Int) = playback.removeFromQueue(index)
    override fun restoreQueueItem(track: TrackItem, originalIndex: Int) =
        playback.restoreQueueItem(track, originalIndex)
    override fun playQueueItem(occurrenceId: String) = playback.playQueueItem(occurrenceId)
    override fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) =
        playback.moveQueueItem(occurrenceId, targetOccurrenceId)
    override fun removeFromQueue(occurrenceId: String) = playback.removeFromQueue(occurrenceId)
    override fun restoreQueueItem(occurrenceId: String) = playback.restoreQueueItem(occurrenceId)
    override fun clearQueue() = playback.clearQueue()
    override fun setShuffle(enabled: Boolean) = playback.setShuffle(enabled)
    override fun setRepeatMode(mode: RepeatMode) = playback.setRepeatMode(mode)
    override fun setAudioQuality(quality: AudioQuality) =
        setAudioQuality(quality, reloadCurrentTrack = false)

    override fun setAudioQuality(quality: AudioQuality, reloadCurrentTrack: Boolean) {
        synchronized(audioQualityLock) {
            if (isReleased) return
            selectedAudioQuality = quality
            playbackPreferences.edit().putString(AUDIO_QUALITY_KEY, quality.name).apply()
            playback.setAudioQuality(quality, reloadCurrentTrack)
        }
    }

    override fun setAutomaticAudioQuality() {
        synchronized(audioQualityLock) {
            if (isReleased) return
            selectedAudioQuality = null
            playbackPreferences.edit().remove(AUDIO_QUALITY_KEY).apply()
            playback.setAudioQuality(networkAudioQuality(), automatic = true)
        }
    }

    override fun setSkipSilence(enabled: Boolean) = playback.setSkipSilence(enabled)
    override fun setNormalizeAudio(enabled: Boolean) {
        if (isReleased) return
        playbackPreferences.edit().putBoolean(NORMALIZE_AUDIO_KEY, enabled).apply()
        playback.setNormalizeAudio(enabled)
    }

    override fun setSleepTimer(durationMinutes: Int?) = playback.setSleepTimer(durationMinutes)
    override fun extendSleepTimer(addMinutes: Int) = playback.extendSleepTimer(addMinutes)
    override fun setSleepAtEndOfTrack(enabled: Boolean) = playback.setSleepAtEndOfTrack(enabled)
    override fun setCrossfadeSeconds(seconds: Int) = playback.setCrossfadeSeconds(seconds)
    override fun setEqPreset(preset: EqPreset) = playback.setEqPreset(preset)
    override fun setEqBandLevel(bandIndex: Int, levelMb: Int) = playback.setEqBandLevel(bandIndex, levelMb)
    override fun setAutoplayEnabled(enabled: Boolean) = playback.setAutoplayEnabled(enabled)
    override fun setRadioMood(mood: RadioMood) = playback.setRadioMood(mood)
    override fun selectQueueMoodChip(chip: QueueMoodChip) = playback.selectQueueMoodChip(chip)
    override fun setPreferredAudioDevice(deviceId: Int?) = playback.setPreferredAudioDevice(deviceId)
    override fun setPlaybackSpeed(speed: Float) = playback.setPlaybackSpeed(speed)
    override suspend fun startRadio(seed: TrackItem, mood: RadioMood) =
        playback.select { playback.startRadio(seed, mood) }

    override suspend fun createPlaylist(title: String) = library.createPlaylist(title)
    override suspend fun renamePlaylist(playlistId: String, newTitle: String) = library.renamePlaylist(playlistId, newTitle)
    override suspend fun deletePlaylist(playlistId: String) = library.deletePlaylist(playlistId)
    override suspend fun addTrackToPlaylist(playlistId: String, track: TrackItem): Result<Unit> {
        val resolved = catalog.resolveExternalTrackIfNeeded(track) ?: track
        return library.addTrackToPlaylist(playlistId, resolved, account.activeSession())
    }

    override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) =
        library.removeTrackFromPlaylist(playlistId, trackId)

    override suspend fun togglePinPlaylist(playlistId: String) = library.togglePinPlaylist(playlistId)
    override suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) =
        library.reorderPlaylistTrack(playlistId, fromIndex, toIndex)

    override suspend fun reversePlaylistTracks(playlistId: String) = library.reversePlaylistTracks(playlistId)

    override suspend fun toggleLike(track: TrackItem): Boolean {
        val resolved = catalog.resolveExternalTrackIfNeeded(track) ?: track
        val likedNow = library.toggleLike(resolved)
        val session = account.activeSession()
        if (session != null && !LocalAudioMetadataUtils.isLocalTrackId(resolved.id) && !ExternalChartClient.isExternalTrackId(resolved.id)) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    catalogClient.setLikeStatus(resolved.id, likedNow, session)
                }.onFailure {
                    if (it is CancellationException) throw it
                    YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, it, "WEB_REMIX")
                }
            }
        }
        return likedNow
    }

    override suspend fun toggleLikeArtist(artist: ArtistItem): Boolean =
        library.toggleLikeArtist(artist).also { catalog.invalidateHomeCache() }

    override suspend fun toggleSaveAlbum(album: AlbumItem): Boolean = library.toggleSaveAlbum(album)
    override suspend fun createFolder(name: String): Result<LibraryFolder> = library.createFolder(name)
    override suspend fun renameFolder(folderId: String, newName: String): Result<Unit> = library.renameFolder(folderId, newName)
    override suspend fun deleteFolder(folderId: String): Result<Unit> = library.deleteFolder(folderId)
    override suspend fun togglePinFolder(folderId: String): Result<Boolean> = library.togglePinFolder(folderId)
    override suspend fun addEntryToFolder(folderId: String, entry: FolderEntryRef): Result<Unit> =
        library.addEntryToFolder(folderId, entry)

    override suspend fun removeEntryFromFolder(
        folderId: String,
        type: FolderEntryType,
        entryId: String
    ): Result<Unit> = library.removeEntryFromFolder(folderId, type, entryId)

    override suspend fun reorderFolderEntries(
        folderId: String,
        orderedEntries: List<FolderEntryRef>
    ): Result<Unit> = library.reorderFolderEntries(folderId, orderedEntries)

    override fun downloadTrack(track: TrackItem) {
        if (isReleased) return
        if (ExternalChartClient.isExternalTrackId(track.id)) {
            scope.launch(Dispatchers.IO) {
                catalog.resolveExternalTrackIfNeeded(track)?.let { offlineDownloadManager.downloadTrack(it) }
            }
        } else {
            offlineDownloadManager.downloadTrack(track)
        }
    }

    override fun downloadTracks(tracks: List<TrackItem>) {
        if (isReleased || tracks.isEmpty()) return
        val distinct = tracks.distinctBy { it.id }
        if (distinct.any { ExternalChartClient.isExternalTrackId(it.id) }) {
            scope.launch(Dispatchers.IO) {
                val resolved = distinct.mapNotNull { t ->
                    if (ExternalChartClient.isExternalTrackId(t.id)) catalog.resolveExternalTrackIfNeeded(t) else t
                }
                offlineDownloadManager.downloadTracks(resolved)
            }
        } else {
            offlineDownloadManager.downloadTracks(distinct)
        }
    }

    override fun cancelDownload(trackId: String) {
        if (!isReleased) offlineDownloadManager.cancelDownload(trackId)
    }

    override fun deleteDownload(trackId: String) {
        if (!isReleased) offlineDownloadManager.deleteDownload(trackId)
    }

    override fun deleteAllDownloads() {
        if (!isReleased) offlineDownloadManager.deleteAllDownloads()
    }

    override fun setDownloadWifiOnly(enabled: Boolean) {
        if (!isReleased) offlineDownloadManager.setWifiOnly(enabled)
    }

    override fun setDownloadQuality(quality: AudioQuality) {
        if (!isReleased) offlineDownloadManager.setDownloadQuality(quality)
    }

    override fun findDownloadedFile(trackId: String): OfflineDownloadEntry? =
        if (isReleased) null else offlineDownloadManager.findDownloadedFile(trackId)

    override suspend fun importPublicPlaylist(urlOrId: String) = library.importPublicPlaylist(urlOrId)
    override suspend fun syncImportedPlaylist(playlistId: String) = library.syncImportedPlaylist(playlistId)
    override suspend fun syncAllImportedPlaylists(): Result<Int> = runCatching { library.syncAllImportedPlaylists() }

    override suspend fun setLocalMusicEnabled(enabled: Boolean) {
        if (isReleased) return
        localAudioManager.setEnabled(enabled)
        catalog.invalidateHomeCache()
    }

    override suspend fun addLocalMusicFolder(treeUri: String, displayName: String?): Result<Int> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.addFolder(treeUri, displayName).also {
            if (it.isSuccess) catalog.invalidateHomeCache()
        }
    }

    override suspend fun removeLocalMusicFolder(treeUri: String): Result<Unit> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.removeFolder(treeUri).also {
            if (it.isSuccess) catalog.invalidateHomeCache()
        }
    }

    override suspend fun rescanLocalMusicFolders(): Result<Int> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.rescan().also {
            if (it.isSuccess) catalog.invalidateHomeCache()
        }
    }

    override suspend fun importPlaylistFromText(
        name: String,
        content: String,
        extension: String,
        onProgress: (Int, Int) -> Unit
    ) = importExport.importPlaylistFromText(name, content, extension, onProgress)

    override fun exportPlaylistToM3u8(playlistId: String) = importExport.exportPlaylistToM3u8(playlistId)
    override fun exportPlaylistToTxt(playlistId: String) = importExport.exportPlaylistToTxt(playlistId)
    override fun exportLibraryBackupJson() = importExport.exportLibraryBackupJson()
    override suspend fun restoreLibraryBackupJson(json: String) = importExport.restoreLibraryBackupJson(json)

    override suspend fun saveYtMusicSession(cookieHeader: String, visitorData: String?) =
        account.saveYtMusicSession(cookieHeader, visitorData)

    override suspend fun syncYtMusicLibrary(): Result<Int> {
        val remoteRes = account.syncYtMusicLibrary()
        runCatching { library.syncAllImportedPlaylists() }
        return remoteRes
    }

    override suspend fun signOutYtMusic() = account.signOutYtMusic()
    override fun setWebCookieRefreshEnabled(enabled: Boolean) = account.setWebCookieRefreshEnabled(enabled)
    override fun openYtMusicLogin() = account.openYtMusicLogin()

    override fun getEngineMetrics(): EngineMetricsSnapshot = YonsoundDiagnostics.snapshotMetrics()
    override fun getStreamSourceHealth(): List<StreamSourceHealth> = sourceProvider.streamSourceHealth()
    override fun getLastPlaybackDiagnostic(): PlaybackDiagnosticInfo? = YonsoundDiagnostics.lastPlaybackDiagnostic.value
    override fun refreshCurrentStream() {
        if (!isReleased) playback.refreshCurrentStream()
    }

    override fun resetStreamingRoutes() {
        if (isReleased) return
        YonsoundSourceBridge.identities.resetToDefault()
        YonsoundSourceBridge.provider.clearFailedClients()
        YonsoundSourceBridge.verificationPending = false
        playback.reloadIfInErrorOrStalled()
    }

    override fun getAvailableStreamRoutes(trackId: String?): List<StreamRouteOption> {
        if (isReleased) return emptyList()
        val targetTrack = trackId ?: playbackState.value.currentTrack?.id
        return YonsoundSourceBridge.streamCoordinator.getAvailableRoutes(
            trackId = targetTrack,
            activeClient = playback.activeClientForTrack(targetTrack),
            hasAuthSession = account.activeSession() != null
        )
    }

    override suspend fun probeAndRefreshStreamRoutes(trackId: String?): List<StreamRouteOption> {
        if (isReleased) return emptyList()
        val targetTrack = trackId ?: playbackState.value.currentTrack?.id
        return YonsoundSourceBridge.streamCoordinator.probeAndRefreshRoutes(
            trackId = targetTrack,
            activeClient = playback.activeClientForTrack(targetTrack),
            hasAuthSession = account.activeSession() != null
        )
    }

    override fun selectStreamRoute(clientId: String) {
        if (!isReleased && clientId.isNotBlank()) {
            playback.selectStreamRoute(clientId)
        }
    }

    override fun setAudioCacheLimitBytes(maxBytes: Long) {
        if (!isReleased) {
            YonsoundAudioCache.setMaxSizeBytes(maxBytes)
        }
    }

    override fun setSabrFallbackEnabled(enabled: Boolean) {
        if (isReleased) return
        YonsoundSourceBridge.setSabrFallbackEnabled(enabled)
        _flags.update { it.copy(enableSabrFallback = YonsoundSourceBridge.isSabrFallbackEnabled()) }
        YonsoundSourceBridge.provider.clearFailedClients()
    }

    override fun setPoTokenProvider(provider: PoTokenProvider) {
        if (isReleased) return
        YonsoundSourceBridge.setPoTokenProvider(provider)
    }

    override fun onVerificationConsentCompleted(poToken: PoTokenResult?, visitorData: String?) {
        if (isReleased) return
        YonsoundSourceBridge.applyVerificationConsent(poToken, visitorData)
        YonsoundSourceBridge.verificationPending = false
        YonsoundSourceBridge.verificationReason = null
        YonsoundSourceBridge.provider.clearFailedClients()
        playback.reloadIfInErrorOrStalled()
    }

    override fun getEngineCacheStats(): AudioCacheStats = AudioCacheStats(
        audioCacheBytes = YonsoundAudioCache.currentSizeBytes(),
        maxAudioCacheBytes = YonsoundAudioCache.configuredMaxBytes(),
        effectiveMaxAudioCacheBytes = YonsoundAudioCache.effectiveMaxBytes(),
        httpCacheBytes = YonsoundHttp.httpCacheSizeBytes()
    )

    override suspend fun clearEngineCaches() {
        if (isReleased) return
        withContext(Dispatchers.IO) {
            YonsoundAudioCache.clear()
            YonsoundHttp.clearHttpCache()
        }
    }

    override fun getListeningHistorySnapshot(): List<ListeningEvent> = historyStore.snapshot()

    override fun restoreListeningHistory(events: List<ListeningEvent>) {
        if (!isReleased && events.isNotEmpty()) historyStore.mergeEvents(events)
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        connectivity?.unregisterNetworkCallback(playbackNetworkCallback)
        YonsoundSourceBridge.clearCallbacks(this)
        YonsoundSourceBridge.identities.onRouteChanged = null
        YonsoundSourceBridge.webLoginHandler = null
        YonsoundSourceBridge.setSessionProvider { null }
        YonsoundSourceBridge.setAccountSignals(onCookies = { _, _ -> }, onRejected = {})
        YonsoundSourceBridge.setLikeToggleHandler(null)
        YonsoundSourceBridge.setLocalTrackUriResolver { null }
        YonsoundSourceBridge.setOfflineDownloadResolver { null }
        YonsoundDiagnostics.logger = null
        scope.cancel()
        catalog.release()
        offlineDownloadManager.release()
        account.release()
        playback.release()
    }

    private companion object {
        const val AUDIO_QUALITY_KEY = "audio_quality"
        const val NORMALIZE_AUDIO_KEY = "normalize_audio"
    }
}

internal fun effectiveAudioQuality(manual: AudioQuality?, metered: Boolean): AudioQuality =
    manual ?: if (metered) AudioQuality.MEDIUM else AudioQuality.HIGH
