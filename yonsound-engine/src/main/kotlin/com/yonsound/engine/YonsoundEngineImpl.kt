package com.yonsound.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.ChartSource
import com.yonsound.engine.charts.ExternalChartClient
import com.yonsound.engine.charts.OfficialChartCatalog
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryRestoreReport
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaylistImportReport
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.session.YonsoundAccount
import com.yonsound.engine.session.YonsoundAuthStore
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.catalog.TasteRegionProfiler
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.readClientProfileConfig
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.library.PlaylistFileCodec
import com.yonsound.engine.library.RewindAggregator
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.LocalAudioMetadataUtils
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.local.OfflineDownloadStore
import com.yonsound.engine.playback.PlaybackSessionStore
import com.yonsound.engine.playback.YonsoundPlayback
import com.yonsound.engine.playback.YonsoundSourceBridge
import com.yonsound.engine.radio.SmartMixCurator
import com.yonsound.engine.search.LocalFuzzySearch
import com.yonsound.engine.search.SearchHistoryStore
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.catalogMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
        isWifiConnected = { OfflineDownloadManager.isWifiNetworkConnected(appContext) }
    ),
    private val authStore: YonsoundAuthStore = YonsoundAuthStore(appContext),
    private val innerTubeClient: YonsoundCatalogClient = YonsoundCatalogClient(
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
                preferredQuality = selectedAudioQuality ?: if (
                    connectivity?.activeNetwork != null && connectivity.isActiveNetworkMetered
                ) AudioQuality.MEDIUM else AudioQuality.HIGH,
                normalizeAudio = savedNormalizeAudio,
                identityMode = identity.mode,
                proxyPoolSize = identity.proxies.size
            )
        }
    )
    override val flags = _flags.asStateFlow()
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 32)
    override val events = _events.asSharedFlow()

    private val released = AtomicBoolean()
    internal val isReleased: Boolean get() = released.get()

    private val library = YonsoundLibrary(libraryStore, sourceProvider, innerTubeClient, historyStore)
    private val playback = YonsoundPlayback(
        appContext = appContext,
        sourceProvider = sourceProvider,
        library = library,
        scope = scope,
        _flags = _flags,
        _events = _events,
        isReleased = { isReleased },
        sessionStore = playbackSessionStore,
        onVerificationRequired = { onPlaybackVerificationRequired() }
    )
    private val account = YonsoundAccount(
        appContext, authStore, innerTubeClient, library, scope, _events, { isReleased }, playback::resume
    ) { health, checkedAt ->
        _flags.update { it.copy(routeHealth = it.routeHealth.copy(session = health, lastSessionCheckMs = checkedAt)) }
    }

    override val libraryState = library.state
    override val listeningHistory = library.listeningHistory
    override val searchHistory = searchHistoryStore.history
    override val localAudioState = localAudioManager.state
    override val offlineDownloads = offlineDownloadManager.state
    override val playbackState = playback.state
    override val authState = account.state

    private var activeSearches = 0
    @Volatile
    private var cachedHomeRecs: Pair<Long, HomeRecommendations>? = null
    @Volatile
    private var cachedDiscoverFeed: Pair<Long, DiscoverFeed>? = null
    @Volatile
    private var cachedDiscoverRegionSignature: List<String> = emptyList()
    private val regionChartCache = ConcurrentHashMap<String, Pair<Long, ChartPlaylist>>()
    private val catalogChartCache = ConcurrentHashMap<String, Pair<Long, ChartPlaylist>>()
    private val resolvedExternalTracks = ConcurrentHashMap<String, TrackItem>()
    private val externalChartClient = ExternalChartClient()
    private val chartsDiskCacheFile: File by lazy { File(appContext.cacheDir, "yonsound_charts_cache_v2.json") }
    @Volatile
    private var chartsDiskCacheLoaded = false

    private val audioQualityNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            synchronized(audioQualityLock) {
                if (isReleased || selectedAudioQuality != null) return
                val unmetered = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                playback.setAudioQuality(if (unmetered) AudioQuality.HIGH else AudioQuality.MEDIUM)
            }
        }
    }

    init {
        YonsoundSourceBridge.setQuality(_flags.value.preferredQuality)
        connectivity?.registerDefaultNetworkCallback(audioQualityNetworkCallback)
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
                _flags.update {
                    it.copy(
                        routeHealth = it.routeHealth.copy(
                            lastSuccessfulClient = stream.sourceClient,
                            lastStreamUsedProxy = stream.identityId != null
                        )
                    )
                }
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

    private fun onPlaybackVerificationRequired() {
        account.onVerificationRequired()
    }

    override suspend fun initialize() {
        account.keepAlive()
        playback.initialize()
    }

    override suspend fun searchTracks(query: String, limit: Int): Result<List<TrackItem>> =
        withContext(Dispatchers.Main.immediate) {
            activeSearches++
            _flags.update { it.copy(isSearching = true) }
            try {
                catalogResult("SEARCH_FAILED", "Pencarian lagu gagal") {
                    sourceProvider.searchTracks(query, limit.coerceAtLeast(0))
                }
            } finally {
                activeSearches--
                _flags.update { it.copy(isSearching = activeSearches > 0 && !isReleased) }
            }
        }

    override suspend fun searchArtists(query: String, limit: Int): Result<List<ArtistItem>> =
        catalogResult("ARTIST_SEARCH_FAILED", "Pencarian artis gagal") {
            sourceProvider.searchArtists(query, limit.coerceAtLeast(0))
        }

    override suspend fun searchAlbums(query: String, limit: Int): Result<List<AlbumItem>> =
        catalogResult("ALBUM_SEARCH_FAILED", "Pencarian album gagal") {
            sourceProvider.searchAlbums(query, limit.coerceAtLeast(0))
        }

    override suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            try {
                Result.success(smartFeed.fetchSearchSuggestions(query, session = account.activeSession()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    override suspend fun getSearchTopResult(query: String): Result<SearchTopResult?> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            try {
                Result.success(smartFeed.fetchSearchTopResult(query, session = account.activeSession()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    override fun recordSearchQuery(query: String) {
        if (!isReleased) {
            searchHistoryStore.record(query)
            cachedDiscoverFeed = null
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

    override suspend fun getArtistTracks(artist: ArtistItem, limit: Int): Result<List<TrackItem>> =
        catalogResult("ARTIST_TRACKS_FAILED", "Lagu artis gagal dimuat") {
            sourceProvider.getArtistTracks(artist, limit.coerceAtLeast(0))
        }

    override suspend fun getArtistProfile(artist: ArtistItem, limit: Int): Result<ArtistProfile> {
        check(!isReleased) { "Get a new engine after release" }
        return try {
            Result.success(sourceProvider.getArtistProfile(artist, limit.coerceAtLeast(1)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
            _events.tryEmit(EngineEvent.Error("ARTIST_TRACKS_FAILED", catalogMessage(error, "Profil artis gagal dimuat"), true))
            Result.failure(error)
        }
    }

    override suspend fun getAlbumTracks(album: AlbumItem, limit: Int): Result<List<TrackItem>> =
        catalogResult("ALBUM_TRACKS_FAILED", "Lagu album gagal dimuat") {
            sourceProvider.getAlbumTracks(album, limit.coerceAtLeast(0))
        }

    override suspend fun getDiscoverFeed(forceRefresh: Boolean): Result<DiscoverFeed> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            ensureChartsDiskCacheLoaded()
            val now = System.currentTimeMillis()
            val preferredRegions = TasteRegionProfiler.inferPreferredRegions(
                searchHistory = searchHistoryStore.history.value,
                library = library.state.value,
                listeningHistory = library.listeningHistory.value
            )
            val regionSignature = preferredRegions.take(3)
            val cached = cachedDiscoverFeed
            if (!forceRefresh &&
                cached != null &&
                (now - cached.first) < HOME_CACHE_TTL_MS &&
                cachedDiscoverRegionSignature == regionSignature
            ) {
                return@withContext Result.success(cached.second)
            }
            try {
                val session = account.activeSession()
                val primaryRegions = preferredRegions.take(3)
                val primaryExploreRegion = primaryRegions.firstOrNull { it != "ZZ" } ?: "US"

                val feed = coroutineScope {
                    val regionFeedsDeferred = primaryRegions.take(2).map { region ->
                        async {
                            runCatching { innerTubeClient.fetchDiscoverFeed(session = session, gl = region) }
                                .getOrDefault(DiscoverFeed())
                        }
                    }
                    val fallbackSourceDeferred = async {
                        runCatching { sourceProvider.getDiscoverFeed() }.getOrDefault(DiscoverFeed())
                    }
                    val moodsDeferred = async {
                        runCatching { smartFeed.fetchMoodsAndGenres(session = session, gl = primaryExploreRegion) }
                            .getOrDefault(emptyList())
                    }
                    val topChartsDeferred = primaryRegions.map { region ->
                        async { loadRegionChartInternal(region, forceRefresh = forceRefresh, session = session) }
                    }

                    val regionFeeds = regionFeedsDeferred.awaitAll()
                    val fallbackFeed = fallbackSourceDeferred.await()
                    val moods = moodsDeferred.await()
                    val loadedTopCharts = topChartsDeferred.awaitAll().associateBy { it.regionCode }

                    val allFeeds = regionFeeds.filter {
                        it.hotArtists.isNotEmpty() || it.hotSongs.isNotEmpty() || it.newReleases.isNotEmpty()
                    }.ifEmpty { listOf(fallbackFeed) }

                    val mergedArtists = interleaveDistinct(allFeeds.map { it.hotArtists }, { it.id }, limit = 16)
                    val mergedSongs = interleaveDistinct(allFeeds.map { it.hotSongs }, { it.id }, limit = 24)
                        .map(::matchLocalTrackIfEnabled)
                    val mergedReleases = interleaveDistinct(allFeeds.map { it.newReleases }, { it.id }, limit = 14)
                    val mergedAlbums = interleaveDistinct(allFeeds.map { it.hotAlbums }, { it.id }, limit = 14)

                    val allCharts = preferredRegions.map { code ->
                        val loaded = loadedTopCharts[code]
                            ?: regionChartCache[code]?.second?.let { cachedChart ->
                                cachedChart.copy(tracks = cachedChart.tracks.map(::matchLocalTrackIfEnabled))
                            }
                        if (loaded != null) {
                            loaded
                        } else {
                            val (title, subtitle) = YonsoundCatalogClient.chartMetadataForRegion(code)
                            ChartPlaylist(
                                id = "chart_${code.lowercase()}",
                                regionCode = code,
                                title = title,
                                subtitle = subtitle,
                                tracks = emptyList()
                            )
                        }
                    }

                    DiscoverFeed(
                        hotArtists = mergedArtists,
                        hotSongs = mergedSongs,
                        newReleases = mergedReleases,
                        hotAlbums = mergedAlbums,
                        moodsAndGenres = moods.ifEmpty { fallbackFeed.moodsAndGenres },
                        globalCharts = allCharts,
                        preferredRegions = preferredRegions
                    )
                }
                cachedDiscoverRegionSignature = regionSignature
                cachedDiscoverFeed = now to feed
                Result.success(feed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                Result.failure(error)
            }
        }

    override fun getChartCatalog(): List<ChartCatalogEntry> = OfficialChartCatalog.entries

    override suspend fun getChartById(chartId: String, forceRefresh: Boolean): Result<ChartPlaylist> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            ensureChartsDiskCacheLoaded()
            val entry = OfficialChartCatalog.findById(chartId)
                ?: return@withContext Result.failure(IllegalArgumentException("Chart tidak ditemukan: $chartId"))
            try {
                val now = System.currentTimeMillis()
                val cached = catalogChartCache[entry.id]
                if (!forceRefresh && cached != null && (now - cached.first) < CHARTS_CACHE_TTL_MS && cached.second.tracks.isNotEmpty()) {
                    return@withContext Result.success(
                        cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled))
                    )
                }
                val session = account.activeSession()
                var resolvedSource = entry.source
                val tracks: List<TrackItem> = when {
                    entry.id == "trending_new_releases" -> {
                        val ytmNew = innerTubeClient.fetchNewReleasesSongs(session = session, gl = "US", limit = 40)
                        if (ytmNew.isNotEmpty()) {
                            ytmNew
                        } else {
                            resolvedSource = ChartSource.APPLE_MUSIC
                            externalChartClient.fetchAppleMusicTopSongs("US", limit = 40)
                        }
                    }
                    entry.source == ChartSource.APPLE_MUSIC -> {
                        externalChartClient.fetchAppleMusicTopSongs(entry.regionCode, limit = 50)
                    }
                    entry.source == ChartSource.DEEZER -> {
                        externalChartClient.fetchDeezerChartTracks(entry.deezerGenreId ?: 0, limit = 50)
                    }
                    else -> {
                        val ytmChart = innerTubeClient.fetchRegionChart(
                            regionCode = entry.regionCode,
                            session = session,
                            limit = 50
                        )
                        if (ytmChart.tracks.isNotEmpty()) {
                            ytmChart.tracks
                        } else {
                            // Clean official fallback to Apple Music RSS if YouTube Music returns empty for this country
                            resolvedSource = ChartSource.APPLE_MUSIC
                            externalChartClient.fetchAppleMusicTopSongs(entry.regionCode, limit = 50)
                        }
                    }
                }.map(::matchLocalTrackIfEnabled)

                val playlist = ChartPlaylist(
                    id = entry.id,
                    regionCode = entry.regionCode,
                    title = entry.title,
                    subtitle = entry.subtitle,
                    tracks = tracks,
                    category = entry.category,
                    source = resolvedSource
                )
                if (playlist.tracks.isNotEmpty()) {
                    catalogChartCache[entry.id] = now to playlist
                    if (entry.category == ChartCategory.COUNTRY || entry.id == "ytm_global") {
                        regionChartCache[entry.regionCode] = now to playlist
                    }
                    persistChartsDiskCache()
                    Result.success(playlist)
                } else if (cached != null && cached.second.tracks.isNotEmpty()) {
                    Result.success(cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled)))
                } else {
                    Result.success(playlist)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                val fallback = catalogChartCache[entry.id]?.second
                if (fallback != null && fallback.tracks.isNotEmpty()) {
                    Result.success(fallback.copy(tracks = fallback.tracks.map(::matchLocalTrackIfEnabled)))
                } else {
                    Result.failure(error)
                }
            }
        }

    override suspend fun getRegionChart(regionCode: String, forceRefresh: Boolean): Result<ChartPlaylist> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            ensureChartsDiskCacheLoaded()
            try {
                val chart = loadRegionChartInternal(
                    regionCode = regionCode,
                    forceRefresh = forceRefresh,
                    session = account.activeSession()
                )
                Result.success(chart)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                Result.failure(error)
            }
        }

    private suspend fun loadRegionChartInternal(
        regionCode: String,
        forceRefresh: Boolean,
        session: com.yonsound.engine.session.YonsoundSession?
    ): ChartPlaylist {
        val code = YonsoundCatalogClient.normalizeChartRegion(regionCode)
        val now = System.currentTimeMillis()
        val cached = regionChartCache[code]
        if (!forceRefresh && cached != null && (now - cached.first) < CHARTS_CACHE_TTL_MS && cached.second.tracks.isNotEmpty()) {
            return cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled))
        }
        val fetched = innerTubeClient.fetchRegionChart(regionCode = code, session = session)
        val matched = fetched.copy(tracks = fetched.tracks.map(::matchLocalTrackIfEnabled))
        if (matched.tracks.isNotEmpty()) {
            regionChartCache[code] = now to matched
            OfficialChartCatalog.findCountryEntry(code)?.let { entry ->
                catalogChartCache[entry.id] = now to matched.copy(
                    id = entry.id,
                    title = entry.title,
                    subtitle = entry.subtitle,
                    category = entry.category,
                    source = ChartSource.YOUTUBE_MUSIC
                )
            }
            persistChartsDiskCache()
        } else if (cached != null && cached.second.tracks.isNotEmpty()) {
            return cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled))
        }
        return matched
    }

    private fun matchLocalTrackIfEnabled(track: TrackItem): TrackItem {
        if (track.isLocal || !localAudioManager.state.value.enabled) return track
        val localMatch = localAudioManager.resolveLocalMatch(track) ?: return track
        return track.copy(
            localUri = localMatch.localUri,
            audioFormat = localMatch.audioFormat,
            bitrateKbps = localMatch.bitrateKbps ?: track.bitrateKbps,
            sampleRateHz = localMatch.sampleRateHz ?: track.sampleRateHz,
            thumbnailUrl = track.thumbnailUrl ?: localMatch.thumbnailUrl
        )
    }

    private fun <T> interleaveDistinct(
        lists: List<List<T>>,
        keySelector: (T) -> String,
        limit: Int
    ): List<T> {
        val out = ArrayList<T>(limit)
        val seen = HashSet<String>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            if (out.size >= limit) break
            for (list in lists) {
                if (out.size >= limit) break
                val item = list.getOrNull(i) ?: continue
                if (seen.add(keySelector(item))) out += item
            }
        }
        return out
    }

    private fun ensureChartsDiskCacheLoaded() {
        if (chartsDiskCacheLoaded) return
        chartsDiskCacheLoaded = true
        val file = chartsDiskCacheFile
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val savedAt = obj.optLong("savedAt", 0L)
                val region = obj.optString("regionCode").ifBlank { key }
                val title = obj.optString("title").ifBlank { YonsoundCatalogClient.chartMetadataForRegion(region).first }
                val subtitle = obj.optString("subtitle").ifBlank { YonsoundCatalogClient.chartMetadataForRegion(region).second }
                val category = runCatching { ChartCategory.valueOf(obj.optString("category")) }
                    .getOrDefault(ChartCategory.GLOBAL)
                val source = runCatching { ChartSource.valueOf(obj.optString("source")) }
                    .getOrDefault(ChartSource.YOUTUBE_MUSIC)
                val tracksArr = obj.optJSONArray("tracks") ?: continue
                val tracks = (0 until tracksArr.length()).mapNotNull { idx ->
                    val t = tracksArr.optJSONObject(idx) ?: return@mapNotNull null
                    val id = t.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val tTitle = t.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    TrackItem(
                        id = id,
                        title = tTitle,
                        artist = t.optString("artist", "YouTube Music"),
                        album = t.optString("album").takeIf { it.isNotBlank() },
                        durationMs = t.optLong("durationMs", 0L),
                        thumbnailUrl = t.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                        isOfficialUpload = true
                    )
                }
                if (tracks.isNotEmpty()) {
                    val chart = ChartPlaylist(
                        id = obj.optString("id").ifBlank { key },
                        regionCode = region,
                        title = title,
                        subtitle = subtitle,
                        tracks = tracks,
                        category = category,
                        source = source
                    )
                    catalogChartCache[chart.id] = savedAt to chart
                    if (category == ChartCategory.COUNTRY || chart.id == "ytm_global") {
                        regionChartCache[region] = savedAt to chart
                    }
                }
            }
        }
    }

    private fun persistChartsDiskCache() {
        runCatching {
            val root = JSONObject()
            val combined = LinkedHashMap<String, Pair<Long, ChartPlaylist>>()
            for ((region, entry) in regionChartCache) {
                val id = OfficialChartCatalog.findCountryEntry(region)?.id ?: "chart_${region.lowercase()}"
                combined[id] = entry.first to entry.second.copy(id = id)
            }
            for ((id, entry) in catalogChartCache) {
                combined[id] = entry
            }
            for ((key, entry) in combined) {
                val (savedAt, chart) = entry
                if (chart.tracks.isEmpty()) continue
                val arr = JSONArray()
                chart.tracks.take(50).forEach { track ->
                    arr.put(
                        JSONObject().apply {
                            put("id", track.id)
                            put("title", track.title)
                            put("artist", track.artist)
                            track.album?.let { put("album", it) }
                            put("durationMs", track.durationMs)
                            track.thumbnailUrl?.let { put("thumbnailUrl", it) }
                        }
                    )
                }
                root.put(
                    key,
                    JSONObject().apply {
                        put("id", chart.id)
                        put("regionCode", chart.regionCode)
                        put("savedAt", savedAt)
                        put("title", chart.title)
                        put("subtitle", chart.subtitle)
                        put("category", chart.category.name)
                        put("source", chart.source.name)
                        put("tracks", arr)
                    }
                )
            }
            val file = chartsDiskCacheFile
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    override suspend fun getRelatedTracks(trackId: String, limit: Int): Result<List<TrackItem>> =
        catalogResult("RELATED_FAILED", "Lagu terkait gagal dimuat") {
            sourceProvider.getRelatedTracks(trackId, limit.coerceAtLeast(0))
        }

    private suspend fun <T> catalogResult(
        code: String,
        message: String,
        load: suspend () -> List<T>
    ): Result<List<T>> {
        check(!isReleased) { "Get a new engine after release" }
        return try {
            Result.success(load())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
            _events.tryEmit(EngineEvent.Error(code, catalogMessage(error, message), true))
            Result.failure(error)
        }
    }

    override fun setIdentityConfig(config: IdentityConfig) {
        if (isReleased) return
        YonsoundSourceBridge.identities.configure(config)
        val applied = YonsoundSourceBridge.identities.currentConfig()
        val poolSize = applied.proxies.size
        _flags.update {
            it.copy(identityMode = applied.mode, proxyPoolSize = poolSize, routeHealth = it.routeHealth.copy(proxyPoolSize = poolSize))
        }
    }

    override fun setYouTubeClientConfig(config: YouTubeClientConfig) {
        if (!isReleased) ClientProfileConfigs.set(config)
    }

    override fun setDiagnosticsLogger(logger: ((EngineDiagnostic) -> Unit)?) {
        if (!isReleased) YonsoundDiagnostics.logger = logger
    }

    override suspend fun getHomeRecommendations(forceRefresh: Boolean): Result<HomeRecommendations> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            val now = System.currentTimeMillis()
            val cached = cachedHomeRecs
            if (!forceRefresh && cached != null && (now - cached.first) < HOME_CACHE_TTL_MS) {
                return@withContext Result.success(cached.second)
            }
            try {
                val localState = localAudioManager.state.value
                val localTracks = if (localState.enabled) localState.tracks else emptyList()
                val recs = SmartMixCurator.buildHomeRecommendations(
                    source = sourceProvider,
                    library = library.state.value,
                    listeningHistory = library.listeningHistory.value,
                    localTracks = localTracks,
                    smartFeed = smartFeed,
                    session = account.activeSession()
                )
                cachedHomeRecs = now to recs
                Result.success(recs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                Result.failure(error)
            }
        }

    override fun getRewindSummary(period: RewindPeriod): RewindSummary =
        RewindAggregator.summarize(listeningHistory.value, period)

    private suspend fun resolveExternalTrackIfNeeded(track: TrackItem): TrackItem? {
        if (!ExternalChartClient.isExternalTrackId(track.id)) return matchLocalTrackIfEnabled(track)
        resolvedExternalTracks[track.id]?.let { return matchLocalTrackIfEnabled(it) }
        return withContext(Dispatchers.IO) {
            if (localAudioManager.state.value.enabled) {
                localAudioManager.resolveLocalMatchByQuery(track.title, track.artist)?.let { localHit ->
                    val merged = localHit.copy(thumbnailUrl = localHit.thumbnailUrl ?: track.thumbnailUrl)
                    resolvedExternalTracks[track.id] = merged
                    return@withContext merged
                }
            }
            val query = "${track.title} ${track.artist}".trim()
            val candidates = runCatching { sourceProvider.searchTracks(query, limit = 4) }
                .getOrDefault(emptyList())
            val best = candidates.firstOrNull() ?: return@withContext null
            val enriched = matchLocalTrackIfEnabled(
                best.copy(
                    thumbnailUrl = best.thumbnailUrl ?: track.thumbnailUrl,
                    album = best.album ?: track.album
                )
            )
            resolvedExternalTracks[track.id] = enriched
            enriched
        }
    }

    private suspend fun resolveExternalQueueIfNeeded(
        queue: List<TrackItem>,
        startIndex: Int
    ): Pair<List<TrackItem>, Int> {
        if (queue.none { ExternalChartClient.isExternalTrackId(it.id) }) {
            return queue to startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        }
        val safeStart = startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val selectedTrack = queue.getOrNull(safeStart) ?: return emptyList<TrackItem>() to 0
        val resolvedSelected = resolveExternalTrackIfNeeded(selectedTrack) ?: return emptyList<TrackItem>() to 0
        // Resolve the immediate upcoming window (up to 7 tracks) in parallel so playback & Next are fast
        val windowIndices = ((safeStart + 1) until minOf(queue.size, safeStart + 8)).toList()
        val semaphore = Semaphore(4)
        val resolvedUpcoming = coroutineScope {
            windowIndices.map { idx ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        resolveExternalTrackIfNeeded(queue[idx])
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val finalQueue = (listOf(resolvedSelected) + resolvedUpcoming).distinctBy { it.id }
        return finalQueue to 0
    }

    override suspend fun playTrack(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType,
        contextTitle: String?
    ) {
        if (ExternalChartClient.isExternalTrackId(track.id) || queue.any { ExternalChartClient.isExternalTrackId(it.id) }) {
            val baseQueue = if (queue.any { it.id == track.id }) queue else listOf(track) + queue
            val startIdx = baseQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            val (resolvedQueue, resolvedIdx) = resolveExternalQueueIfNeeded(baseQueue, startIdx)
            val target = resolvedQueue.getOrNull(resolvedIdx) ?: return
            playback.playTrack(target, resolvedQueue, contextType, contextTitle)
        } else {
            playback.playTrack(track, queue, contextType, contextTitle)
        }
    }

    override suspend fun playRewindSoundtrack(track: TrackItem, sessionId: String) =
        playback.playRewindSoundtrack(track, sessionId)

    override fun stopRewindSoundtrack(sessionId: String) = playback.stopRewindSoundtrack(sessionId)

    override suspend fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        contextType: PlaybackContextType,
        contextTitle: String?
    ) {
        val (resolvedQueue, resolvedIdx) = resolveExternalQueueIfNeeded(queue, startIndex)
        if (resolvedQueue.isEmpty()) return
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
    ) = playback.playQueue(
        queue = queue,
        startIndex = startIndex,
        artistOnly = true,
        contextType = PlaybackContextType.ARTIST,
        contextTitle = artistName
    )

    override suspend fun playPlaylistQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        playlistTitle: String?,
        contextType: PlaybackContextType
    ) {
        val (resolvedQueue, resolvedIdx) = resolveExternalQueueIfNeeded(queue, startIndex)
        if (resolvedQueue.isEmpty()) return
        playback.playPlaylistQueue(resolvedQueue, resolvedIdx, playlistTitle, contextType)
    }
    override fun pause() = playback.pause()
    override fun resume() = playback.resume()
    override fun stop() = playback.stop()
    override fun seekTo(positionMs: Long) = playback.seekTo(positionMs)
    override fun skipNext() = playback.skipNext()
    override fun skipPrevious() = playback.skipPrevious()
    override fun addToQueue(track: TrackItem) {
        if (ExternalChartClient.isExternalTrackId(track.id)) {
            scope.launch(Dispatchers.IO) {
                resolveExternalTrackIfNeeded(track)?.let { playback.addToQueue(it) }
            }
        } else {
            playback.addToQueue(track)
        }
    }
    override fun playNextInQueue(track: TrackItem) {
        if (ExternalChartClient.isExternalTrackId(track.id)) {
            scope.launch(Dispatchers.IO) {
                resolveExternalTrackIfNeeded(track)?.let { playback.playNextInQueue(it) }
            }
        } else {
            playback.playNextInQueue(track)
        }
    }
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = playback.moveQueueItem(fromIndex, toIndex)
    override fun removeFromQueue(index: Int) = playback.removeFromQueue(index)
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
    override fun setSkipSilence(enabled: Boolean) = playback.setSkipSilence(enabled)
    override fun setNormalizeAudio(enabled: Boolean) {
        if (isReleased) return
        playbackPreferences.edit().putBoolean(NORMALIZE_AUDIO_KEY, enabled).apply()
        playback.setNormalizeAudio(enabled)
    }
    override fun setSleepTimer(durationMinutes: Int?) = playback.setSleepTimer(durationMinutes)
    override fun setSleepAtEndOfTrack(enabled: Boolean) = playback.setSleepAtEndOfTrack(enabled)
    override fun setCrossfadeSeconds(seconds: Int) = playback.setCrossfadeSeconds(seconds)
    override fun setEqPreset(preset: EqPreset) = playback.setEqPreset(preset)
    override fun setEqBandLevel(bandIndex: Int, levelMb: Int) = playback.setEqBandLevel(bandIndex, levelMb)
    override fun setAutoplayEnabled(enabled: Boolean) = playback.setAutoplayEnabled(enabled)
    override fun setRadioMood(mood: RadioMood) = playback.setRadioMood(mood)
    override fun selectQueueMoodChip(chip: QueueMoodChip) = playback.selectQueueMoodChip(chip)
    override fun setPreferredAudioDevice(deviceId: Int?) = playback.setPreferredAudioDevice(deviceId)
    override fun setPlaybackSpeed(speed: Float) = playback.setPlaybackSpeed(speed)
    override suspend fun startRadio(seed: TrackItem, mood: RadioMood) = playback.startRadio(seed, mood)

    override suspend fun createPlaylist(title: String) = library.createPlaylist(title)
    override suspend fun renamePlaylist(playlistId: String, newTitle: String) = library.renamePlaylist(playlistId, newTitle)
    override suspend fun deletePlaylist(playlistId: String) = library.deletePlaylist(playlistId)
    override suspend fun addTrackToPlaylist(playlistId: String, track: TrackItem): Result<Unit> {
        val resolved = resolveExternalTrackIfNeeded(track) ?: track
        return library.addTrackToPlaylist(playlistId, resolved, account.activeSession())
    }

    override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) =
        library.removeTrackFromPlaylist(playlistId, trackId)

    override suspend fun togglePinPlaylist(playlistId: String) =
        library.togglePinPlaylist(playlistId)

    override suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) =
        library.reorderPlaylistTrack(playlistId, fromIndex, toIndex)

    override suspend fun reversePlaylistTracks(playlistId: String) =
        library.reversePlaylistTracks(playlistId)

    override suspend fun toggleLike(track: TrackItem): Boolean {
        val resolved = resolveExternalTrackIfNeeded(track) ?: track
        val likedNow = library.toggleLike(resolved)
        val session = account.activeSession()
        if (session != null && !LocalAudioMetadataUtils.isLocalTrackId(resolved.id) && !ExternalChartClient.isExternalTrackId(resolved.id)) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    innerTubeClient.setLikeStatus(resolved.id, likedNow, session)
                }.onFailure {
                    if (it is CancellationException) throw it
                    YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, it, "WEB_REMIX")
                }
            }
        }
        return likedNow
    }
    override suspend fun toggleLikeArtist(artist: ArtistItem): Boolean =
        library.toggleLikeArtist(artist).also { cachedHomeRecs = null }

    override suspend fun toggleSaveAlbum(album: AlbumItem): Boolean =
        library.toggleSaveAlbum(album)

    override suspend fun createFolder(name: String): Result<LibraryFolder> =
        library.createFolder(name)

    override suspend fun renameFolder(folderId: String, newName: String): Result<Unit> =
        library.renameFolder(folderId, newName)

    override suspend fun deleteFolder(folderId: String): Result<Unit> =
        library.deleteFolder(folderId)

    override suspend fun togglePinFolder(folderId: String): Result<Boolean> =
        library.togglePinFolder(folderId)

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
                resolveExternalTrackIfNeeded(track)?.let { offlineDownloadManager.downloadTrack(it) }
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
                    if (ExternalChartClient.isExternalTrackId(t.id)) resolveExternalTrackIfNeeded(t) else t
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

    override suspend fun syncAllImportedPlaylists(): Result<Int> =
        runCatching { library.syncAllImportedPlaylists() }

    override suspend fun setLocalMusicEnabled(enabled: Boolean) {
        if (isReleased) return
        localAudioManager.setEnabled(enabled)
        cachedHomeRecs = null
    }

    override suspend fun addLocalMusicFolder(treeUri: String, displayName: String?): Result<Int> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.addFolder(treeUri, displayName).also {
            if (it.isSuccess) cachedHomeRecs = null
        }
    }

    override suspend fun removeLocalMusicFolder(treeUri: String): Result<Unit> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.removeFolder(treeUri).also {
            if (it.isSuccess) cachedHomeRecs = null
        }
    }

    override suspend fun rescanLocalMusicFolders(): Result<Int> {
        check(!isReleased) { "Get a new engine after release" }
        return localAudioManager.rescan().also {
            if (it.isSuccess) cachedHomeRecs = null
        }
    }

    override suspend fun importPlaylistFromText(
        name: String,
        content: String,
        extension: String,
        onProgress: (Int, Int) -> Unit
    ): Result<PlaylistImportReport> = withContext(Dispatchers.IO) {
        check(!isReleased) { "Get a new engine after release" }
        try {
            val entries = PlaylistFileCodec.parsePlaylist(content, extension)
            if (entries.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Tidak ada lagu yang terbaca di file playlist"))
            }
            val total = entries.size
            val done = AtomicInteger(0)
            val localMatches = AtomicInteger(0)
            val streamMatches = AtomicInteger(0)
            val semaphore = Semaphore(4)

            val resolved: List<TrackItem?> = coroutineScope {
                entries.map { entry ->
                    async {
                        val match: TrackItem? = try {
                            // 1. Prioritize instant offline local audio match
                            val localHit = localAudioManager.resolveLocalMatchByQuery(
                                title = entry.title,
                                artist = entry.artist,
                                durationMs = entry.durationMs,
                                requireEnabled = false
                            )
                            if (localHit != null) {
                                localMatches.incrementAndGet()
                                localHit
                            } else {
                                // 2. Fallback to streaming catalog lookup with bounded concurrency
                                semaphore.withPermit {
                                    val query = buildString {
                                        if (!entry.artist.isNullOrBlank()) append(entry.artist).append(' ')
                                        append(entry.title)
                                    }.trim()
                                    val found = runCatching { sourceProvider.searchTracks(query, limit = 3) }
                                        .getOrDefault(emptyList())
                                        .firstOrNull()
                                    if (found != null) {
                                        streamMatches.incrementAndGet()
                                    }
                                    found
                                }
                            }
                        } finally {
                            onProgress(done.incrementAndGet(), total)
                        }
                        match
                    }
                }.awaitAll()
            }

            val tracks = resolved.filterNotNull().distinctBy { it.id }
            if (tracks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Tidak ada lagu yang berhasil dicocokkan"))
            }
            val cleanExt = extension.trim().trimStart('.').lowercase().ifBlank { "m3u8" }
            val playlist = library.createImportedPlaylist(
                title = name.ifBlank { "Playlist Impor" },
                tracks = tracks,
                subtitle = "Diimpor dari .$cleanExt"
            )
            Result.success(
                PlaylistImportReport(
                    playlist = playlist,
                    totalEntries = total,
                    matchedLocal = localMatches.get(),
                    matchedStreaming = streamMatches.get(),
                    skippedCount = (total - localMatches.get() - streamMatches.get()).coerceAtLeast(0)
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, error)
            Result.failure(error)
        }
    }

    override fun exportPlaylistToM3u8(playlistId: String): Result<String> {
        val playlist = library.state.value.playlists.firstOrNull { it.id == playlistId }
            ?: return Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        return runCatching { PlaylistFileCodec.exportToM3u8(playlist) }
    }

    override fun exportPlaylistToTxt(playlistId: String): Result<String> {
        val playlist = library.state.value.playlists.firstOrNull { it.id == playlistId }
            ?: return Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        return runCatching { PlaylistFileCodec.exportToTxt(playlist) }
    }

    override fun exportLibraryBackupJson(): Result<String> =
        runCatching { PlaylistFileCodec.exportBackupJson(library.state.value) }

    override suspend fun restoreLibraryBackupJson(json: String): Result<LibraryRestoreReport> =
        withContext(Dispatchers.IO) {
            check(!isReleased) { "Get a new engine after release" }
            val parsed = PlaylistFileCodec.parseBackupJson(json)
            if (parsed.isFailure) return@withContext Result.failure(parsed.exceptionOrNull() ?: IllegalArgumentException("File cadangan tidak valid"))
            val (merged, report) = PlaylistFileCodec.mergeBackup(library.state.value, parsed.getOrThrow())
            library.applyMergedState(merged)
            cachedHomeRecs = null
            Result.success(report)
        }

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

    override fun resetStreamingRoutes() {
        if (isReleased) return
        YonsoundSourceBridge.provider.clearFailedClients()
        YonsoundSourceBridge.verificationPending = false
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        connectivity?.unregisterNetworkCallback(audioQualityNetworkCallback)
        YonsoundSourceBridge.clearCallbacks(this)
        YonsoundSourceBridge.identities.onRouteChanged = null
        YonsoundSourceBridge.webLoginHandler = null
        YonsoundSourceBridge.setSessionProvider { null }
        YonsoundSourceBridge.setAccountSignals(onCookies = { _, _ -> }, onRejected = {})
        YonsoundSourceBridge.setLikeToggleHandler(null)
        YonsoundSourceBridge.setOfflineDownloadResolver { null }
        YonsoundDiagnostics.logger = null
        scope.cancel()
        offlineDownloadManager.release()
        account.release()
        playback.release()
    }

    private companion object {
        const val AUDIO_QUALITY_KEY = "audio_quality"
        const val NORMALIZE_AUDIO_KEY = "normalize_audio"
        const val HOME_CACHE_TTL_MS = 10L * 60L * 1000L
        const val CHARTS_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    }
}
