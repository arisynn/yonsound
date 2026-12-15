package com.yonsound.app.state

import com.yonsound.app.ui.settings.ProxySettings
import com.yonsound.app.ui.settings.ProxySettingsStore
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.StreamingSettingsStore
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.resolveIsIndonesian
import com.yonsound.app.ui.theme.yonsoundStringsFor
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PlayerViewModel(
    private val engine: YonsoundEngine,
    initialThemeMode: ThemeMode = ThemeMode.AUTO,
    private val onPersistThemeMode: (ThemeMode) -> Unit = {},
    initialFontPreference: FontPreference = FontPreference.YONSOUND,
    private val onPersistFontPreference: (FontPreference) -> Unit = {},
    initialAodEnabled: Boolean = true,
    private val onPersistAodEnabled: (Boolean) -> Unit = {},
    initialAppLanguage: AppLanguage = AppLanguage.SYSTEM,
    private val onPersistAppLanguage: (AppLanguage) -> Unit = {},
    private val proxyStore: ProxySettingsStore? = null,
    private val streamingStore: StreamingSettingsStore? = null
) : ViewModel() {
    val playback = engine.playbackState
    val flags = engine.flags
    val library = engine.libraryState
    val auth = engine.authState
    val listeningHistory = engine.listeningHistory
    val searchHistory = engine.searchHistory
    val localAudio = engine.localAudioState
    val offlineDownloads = engine.offlineDownloads

    private val _activeAddToPlaylistId = MutableStateFlow<String?>(null)
    val activeAddToPlaylistId = _activeAddToPlaylistId.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes = _cacheSizeBytes.asStateFlow()

    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions = _searchSuggestions.asStateFlow()
    private val _topResult = MutableStateFlow<SearchTopResult?>(null)
    val topResult = _topResult.asStateFlow()
    private val _localFuzzyTracks = MutableStateFlow<List<TrackItem>>(emptyList())
    val localFuzzyTracks = _localFuzzyTracks.asStateFlow()
    private val _playlistImportBusy = MutableStateFlow(false)
    val playlistImportBusy = _playlistImportBusy.asStateFlow()
    private val _playlistImportProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val playlistImportProgress = _playlistImportProgress.asStateFlow()
    private val _syncingPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val syncingPlaylistIds = _syncingPlaylistIds.asStateFlow()
    private val lastAutoSyncedPlaylistMs = mutableMapOf<String, Long>()
    private val _backupBusy = MutableStateFlow(false)
    val backupBusy = _backupBusy.asStateFlow()
    private var suggestionJob: Job? = null

    private val _themeMode = MutableStateFlow(initialThemeMode)
    val themeMode = _themeMode.asStateFlow()

    private val _fontPreference = MutableStateFlow(initialFontPreference)
    val fontPreference = _fontPreference.asStateFlow()

    private val _aodEnabled = MutableStateFlow(initialAodEnabled)
    val aodEnabled = _aodEnabled.asStateFlow()

    private val _appLanguage = MutableStateFlow(initialAppLanguage)
    val appLanguage = _appLanguage.asStateFlow()

    private fun s(id: String, en: String): String =
        if (resolveIsIndonesian(_appLanguage.value)) id else en

    private var searchJob: Job? = null
    private var rewindSoundtrackJob: Job? = null
    private var rewindSoundtrackSessionId: String? = null
    private var searchGeneration = 0L
    private val _proxySettings = MutableStateFlow(ProxySettings())
    val proxySettings = _proxySettings.asStateFlow()
    private val _proxySettingsBusy = MutableStateFlow(proxyStore != null)
    val proxySettingsBusy = _proxySettingsBusy.asStateFlow()
    private val _streamingSettings = MutableStateFlow(StreamingSettings())
    val streamingSettings = _streamingSettings.asStateFlow()
    private val _streamingMetrics = MutableStateFlow(EngineMetricsSnapshot())
    val streamingMetrics = _streamingMetrics.asStateFlow()
    private val _streamSourceHealth = MutableStateFlow<List<StreamSourceHealth>>(emptyList())
    val streamSourceHealth = _streamSourceHealth.asStateFlow()
    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    private val _searchTab = MutableStateFlow(SearchTab.ALL)
    val searchTab = _searchTab.asStateFlow()
    private val _results = MutableStateFlow(CatalogState())
    val results = _results.asStateFlow()
    private var artistJob: Job? = null
    private val _artistCatalog = MutableStateFlow<ArtistCatalogState?>(null)
    val artistCatalog = _artistCatalog.asStateFlow()
    private val artistCatalogCache = mutableMapOf<String, ArtistCatalogState>()
    private var albumJob: Job? = null
    private val _albumCatalog = MutableStateFlow<AlbumCatalogState?>(null)
    val albumCatalog = _albumCatalog.asStateFlow()
    private val albumCatalogCache = mutableMapOf<String, AlbumCatalogState>()

    private val _homeRecs = MutableStateFlow(HomeRecommendations())
    val homeRecs = _homeRecs.asStateFlow()
    private val _homeLoading = MutableStateFlow(false)
    val homeLoading = _homeLoading.asStateFlow()
    private val _discoverFeed = MutableStateFlow(DiscoverFeed())
    val discoverFeed = _discoverFeed.asStateFlow()
    private val _discoverLoading = MutableStateFlow(false)
    val discoverLoading = _discoverLoading.asStateFlow()
    val chartCatalog: List<ChartCatalogEntry> = engine.getChartCatalog()
    private val _loadedCharts = MutableStateFlow<Map<String, ChartPlaylist>>(emptyMap())
    val loadedCharts = _loadedCharts.asStateFlow()
    private val _loadingChartId = MutableStateFlow<String?>(null)
    val loadingChartId = _loadingChartId.asStateFlow()
    private var chartLoadJob: Job? = null
    private var moodJob: Job? = null
    private val _exploreMood = MutableStateFlow(ExploreMoodChip.ALL)
    val exploreMood = _exploreMood.asStateFlow()
    private val _exploreMoodTracks = MutableStateFlow<List<TrackItem>>(emptyList())
    val exploreMoodTracks = _exploreMoodTracks.asStateFlow()
    private val _exploreMoodLoading = MutableStateFlow(false)
    val exploreMoodLoading = _exploreMoodLoading.asStateFlow()
    private val exploreMoodCache = mutableMapOf<ExploreMoodChip, List<TrackItem>>()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    init {
        engine.setWebCookieRefreshEnabled(true)
        viewModelScope.launch {
            engine.events.collect { event ->
                when (event) {
                    is EngineEvent.Error -> {
                        if (event.code !in setOf(
                                "SEARCH_FAILED",
                                "ARTIST_SEARCH_FAILED",
                                "ARTIST_TRACKS_FAILED",
                                "ALBUM_SEARCH_FAILED",
                                "ALBUM_TRACKS_FAILED",
                                "RELATED_FAILED"
                            )
                        ) {
                            _messages.emit(event.message)
                        }
                    }
                    is EngineEvent.LibrarySynced -> {
                        _messages.emit(
                            s(
                                "${event.playlistCount} playlist & Suka disinkronkan",
                                "${event.playlistCount} playlists & Liked synced"
                            )
                        )
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            if (streamingStore != null) {
                runCatching {
                    val loaded = withContext(Dispatchers.IO) { streamingStore.load() }
                    _streamingSettings.value = loaded
                    applyStreamingSettings(loaded)
                }
            }
            if (proxyStore != null) {
                try {
                    _proxySettings.value = withContext(Dispatchers.IO) {
                        proxyStore.load().also(::applyProxySettings)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    _messages.emit("Setelan proxy gagal dimuat.")
                } finally {
                    _proxySettingsBusy.value = false
                }
            }
            try {
                engine.initialize()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A playback action can reconnect without blocking access to search.
            }
        }
        refreshHomeRecommendations(force = false)
        refreshDiscoverFeed(force = false)
        if (chartCatalog.isNotEmpty()) {
            selectChart(chartCatalog.first().id, forceRefresh = false)
        }
    }

    fun refreshDiscoverFeed(force: Boolean = true) {
        viewModelScope.launch {
            _discoverLoading.value = true
            try {
                engine.getDiscoverFeed(forceRefresh = force).onSuccess { feed ->
                    if (feed.hotSongs.isNotEmpty() || feed.hotArtists.isNotEmpty() ||
                        feed.hotAlbums.isNotEmpty() || feed.globalCharts.isNotEmpty()
                    ) {
                        _discoverFeed.value = feed
                        if (feed.globalCharts.isNotEmpty()) {
                            val merged = _loadedCharts.value.toMutableMap()
                            feed.globalCharts.forEach { chart ->
                                if (chart.tracks.isNotEmpty()) {
                                    val catalogId = if (chart.regionCode.equals("ZZ", ignoreCase = true)) {
                                        "ytm_global"
                                    } else {
                                        "country_${chart.regionCode.lowercase()}"
                                    }
                                    val entry = chartCatalog.firstOrNull { it.id == catalogId }
                                    merged[catalogId] = chart.copy(
                                        id = catalogId,
                                        title = entry?.title ?: chart.title,
                                        subtitle = entry?.subtitle ?: chart.subtitle,
                                        category = entry?.category ?: chart.category,
                                        source = entry?.source ?: chart.source
                                    )
                                }
                            }
                            _loadedCharts.value = merged
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep previous discover feed if offline.
            } finally {
                _discoverLoading.value = false
            }
        }
    }

    fun selectChart(chartId: String, forceRefresh: Boolean = false) {
        val cleanId = chartId.trim()
        if (cleanId.isEmpty()) return
        val existing = _loadedCharts.value[cleanId]
        if (!forceRefresh && existing != null && existing.tracks.isNotEmpty()) return
        chartLoadJob?.cancel()
        chartLoadJob = viewModelScope.launch {
            _loadingChartId.value = cleanId
            try {
                engine.getChartById(cleanId, forceRefresh = forceRefresh).onSuccess { chart ->
                    if (chart.tracks.isNotEmpty()) {
                        _loadedCharts.value = _loadedCharts.value + (cleanId to chart)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep previous cached chart if offline.
            } finally {
                if (_loadingChartId.value == cleanId) {
                    _loadingChartId.value = null
                }
            }
        }
    }

    fun selectChartRegion(regionCode: String) {
        val code = regionCode.trim().uppercase()
        if (code.isBlank()) return
        val existing = _discoverFeed.value.globalCharts.firstOrNull {
            it.regionCode.equals(code, ignoreCase = true)
        }
        if (existing != null && existing.tracks.isNotEmpty()) return
        viewModelScope.launch {
            try {
                engine.getRegionChart(code, forceRefresh = false).onSuccess { chart ->
                    if (chart.tracks.isNotEmpty()) {
                        val current = _discoverFeed.value
                        val updatedCharts = buildList {
                            var replaced = false
                            current.globalCharts.forEach { item ->
                                if (item.regionCode.equals(code, ignoreCase = true)) {
                                    add(chart)
                                    replaced = true
                                } else {
                                    add(item)
                                }
                            }
                            if (!replaced) add(chart)
                        }
                        _discoverFeed.value = current.copy(globalCharts = updatedCharts)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep existing charts when offline.
            }
        }
    }

    fun refreshHomeRecommendations(force: Boolean = true) {
        viewModelScope.launch {
            _homeLoading.value = true
            try {
                engine.getHomeRecommendations(forceRefresh = force).onSuccess { recs ->
                    if (recs.mixes.isNotEmpty() || recs.forYouTracks.isNotEmpty() || recs.favoriteArtistReleases.isNotEmpty()) {
                        _homeRecs.value = recs
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep previous recommendations if offline.
            } finally {
                _homeLoading.value = false
            }
        }
    }

    fun getRewindSummary(period: RewindPeriod): RewindSummary = engine.getRewindSummary(period)

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        onPersistThemeMode(mode)
    }

    fun setFontPreference(preference: FontPreference) {
        _fontPreference.value = preference
        onPersistFontPreference(preference)
        _messages.tryEmit("Font diubah ke ${preference.label}.")
    }

    fun setAodEnabled(enabled: Boolean) {
        _aodEnabled.value = enabled
        onPersistAodEnabled(enabled)
        _messages.tryEmit(
            if (enabled) s("Layar Tetap Aktif menyala", "Always-On Display on")
            else s("Layar Tetap Aktif mati", "Always-On Display off")
        )
    }

    fun setAppLanguage(language: AppLanguage) {
        _appLanguage.value = language
        onPersistAppLanguage(language)
        val label = when (language) {
            AppLanguage.SYSTEM -> s("Ikuti sistem", "Follow system")
            AppLanguage.INDONESIAN -> "Bahasa Indonesia"
            AppLanguage.ENGLISH -> "English"
        }
        _messages.tryEmit(s("Bahasa: $label", "Language: $label"))
    }

    fun selectExploreMood(mood: ExploreMoodChip) {
        if (_exploreMood.value == mood) return
        _exploreMood.value = mood
        moodJob?.cancel()
        val moodQuery = mood.query
        if (moodQuery == null) {
            _exploreMoodTracks.value = emptyList()
            _exploreMoodLoading.value = false
            return
        }
        val cached = exploreMoodCache[mood]
        if (!cached.isNullOrEmpty()) {
            _exploreMoodTracks.value = cached
            _exploreMoodLoading.value = false
            return
        }
        _exploreMoodLoading.value = true
        moodJob = viewModelScope.launch {
            val found = engine.searchTracks(moodQuery, limit = 16).getOrDefault(emptyList()).distinctBy { it.id }
            ensureActive()
            if (found.isNotEmpty()) {
                exploreMoodCache[mood] = found
            }
            _exploreMoodTracks.value = found
            _exploreMoodLoading.value = false
        }
    }

    fun selectSearchTab(tab: SearchTab) {
        _searchTab.value = tab
    }

    fun changeQuery(value: String) {
        val previous = _query.value.trim()
        _query.value = value
        val query = value.trim()
        // Instant on-device fuzzy search (zero latency, works offline)
        _localFuzzyTracks.value = if (query.isBlank()) emptyList() else engine.searchLocalLibrary(query, limit = 10)
        refreshSuggestions(query)
        if (query != previous) startSearch(query, debounce = true)
    }

    fun submitSearch(query: String) {
        val clean = query.trim()
        _query.value = clean
        _localFuzzyTracks.value = if (clean.isBlank()) emptyList() else engine.searchLocalLibrary(clean, limit = 10)
        if (clean.isNotBlank()) {
            engine.recordSearchQuery(clean)
            startSearch(clean, debounce = false)
            refreshDiscoverFeed(force = false)
        } else {
            _results.value = CatalogState()
            _topResult.value = null
            _searchSuggestions.value = emptyList()
            _searchTab.value = SearchTab.ALL
        }
    }

    fun removeSearchHistoryItem(query: String) {
        engine.removeSearchHistoryItem(query)
    }

    fun clearSearchHistory() {
        engine.clearSearchHistory()
    }

    private fun refreshSuggestions(query: String) {
        suggestionJob?.cancel()
        if (query.length < 2) {
            _searchSuggestions.value = emptyList()
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(180)
            val suggestions = engine.getSearchSuggestions(query).getOrDefault(emptyList())
            ensureActive()
            if (_query.value.trim() == query) {
                _searchSuggestions.value = suggestions
            }
        }
    }

    fun retrySearch() = startSearch(_query.value.trim(), debounce = false)

    private fun startSearch(query: String, debounce: Boolean) {
        val generation = ++searchGeneration
        searchJob?.cancel()
        if (query.isBlank()) {
            _results.value = CatalogState()
            _topResult.value = null
            _searchTab.value = SearchTab.ALL
            return
        }
        _topResult.value = null
        _results.value = _results.value.copy(
            loading = true,
            error = null,
            artists = emptyList(),
            artistSearchFailed = false,
            albums = emptyList(),
            albumSearchFailed = false
        )
        searchJob = viewModelScope.launch {
            if (debounce) delay(350)
            coroutineScope {
                launch {
                    val top = engine.getSearchTopResult(query).getOrNull()
                    if (generation == searchGeneration) {
                        _topResult.value = top
                    }
                }
                launch {
                    val result = engine.searchArtists(query, limit = 16)
                    if (generation == searchGeneration) {
                        _results.value = _results.value.copy(
                            artists = result.getOrDefault(emptyList()),
                            artistSearchFailed = result.isFailure
                        )
                    }
                }
                launch {
                    val result = engine.searchAlbums(query, limit = 16)
                    if (generation == searchGeneration) {
                        _results.value = _results.value.copy(
                            albums = result.getOrDefault(emptyList()),
                            albumSearchFailed = result.isFailure
                        )
                    }
                }
                val result = engine.searchTracks(query, limit = 40)
                if (generation == searchGeneration) {
                    _results.value = _results.value.copy(
                        tracks = result.getOrDefault(emptyList()).distinctBy { it.id },
                        error = if (result.isFailure) "Gagal mencari lagu." else null
                    )
                }
            }
            if (generation == searchGeneration) _results.value = _results.value.copy(loading = false)
        }
    }

    fun openArtist(artist: ArtistItem) {
        artistJob?.cancel()
        val idKey = artist.id.takeIf { it.isNotBlank() && !it.startsWith("lookup:") }
        val nameKey = normalizeArtistKey(artist.name)
        val cached = idKey?.let(artistCatalogCache::get) ?: artistCatalogCache[nameKey]
        if (cached != null && !cached.loading && cached.tracks.isNotEmpty()) {
            _artistCatalog.value = cached
            return
        }
        _artistCatalog.value = ArtistCatalogState(artist, loading = true)
        artistJob = viewModelScope.launch {
            val result = engine.getArtistProfile(artist)
            ensureActive()
            val profile = result.getOrNull()
            val loaded = if (profile != null) {
                ArtistCatalogState(
                    artist = profile.artist,
                    bannerUrl = profile.bannerUrl,
                    monthlyListeners = profile.monthlyListeners,
                    latestRelease = profile.latestRelease,
                    tracks = profile.popularTracks,
                    albums = profile.albums,
                    singlesAndEps = profile.singlesAndEps,
                    loading = false,
                    failed = false
                )
            } else {
                ArtistCatalogState(
                    artist = artist,
                    tracks = emptyList(),
                    loading = false,
                    failed = result.isFailure
                )
            }
            if (loaded.tracks.isNotEmpty() || loaded.albums.isNotEmpty() || loaded.singlesAndEps.isNotEmpty()) {
                idKey?.let { artistCatalogCache[it] = loaded }
                if (nameKey.isNotBlank()) artistCatalogCache[nameKey] = loaded
            }
            _artistCatalog.value = loaded
        }
    }

    fun openArtistByName(
        artistName: String,
        fallbackThumbnailUrl: String? = null,
        knownArtistId: String? = null
    ) {
        val cleanName = artistName.trim()
        if (cleanName.isBlank()) return
        val idKey = knownArtistId?.takeIf { it.isNotBlank() && !it.startsWith("lookup:") }
        val targetKey = normalizeArtistKey(cleanName)
        val cached = idKey?.let(artistCatalogCache::get) ?: artistCatalogCache[targetKey]
        if (cached != null && !cached.loading && cached.tracks.isNotEmpty()) {
            artistJob?.cancel()
            _artistCatalog.value = cached
            return
        }
        if (idKey != null) {
            openArtist(ArtistItem(id = idKey, name = cleanName, thumbnailUrl = fallbackThumbnailUrl))
            return
        }

        artistJob?.cancel()
        val placeholderArtist = ArtistItem(
            id = "lookup:$targetKey",
            name = cleanName,
            thumbnailUrl = fallbackThumbnailUrl
        )
        _artistCatalog.value = ArtistCatalogState(placeholderArtist, loading = true)
        artistJob = viewModelScope.launch {
            val exactMatchedArtist = engine.searchArtists(cleanName).getOrNull()
                ?.firstOrNull { normalizeArtistKey(it.name) == targetKey }
            ensureActive()

            val resolvedArtist = exactMatchedArtist?.let {
                if (it.thumbnailUrl.isNullOrBlank() && !fallbackThumbnailUrl.isNullOrBlank()) {
                    it.copy(thumbnailUrl = fallbackThumbnailUrl)
                } else it
            } ?: placeholderArtist

            var finalTracks: List<TrackItem> = emptyList()
            var finalProfile: ArtistProfile? = null
            var loadFailed = false

            if (exactMatchedArtist != null) {
                val profileResult = engine.getArtistProfile(exactMatchedArtist)
                ensureActive()
                finalProfile = profileResult.getOrNull()
                finalTracks = finalProfile?.popularTracks.orEmpty()
                loadFailed = profileResult.isFailure
            }

            if (finalTracks.isEmpty()) {
                val searchResult = engine.searchTracks(cleanName)
                ensureActive()
                val found = searchResult.getOrDefault(emptyList()).distinctBy { it.id }
                val strictMatches = found.filter { artistCreditMatches(it.artist, targetKey) }
                finalTracks = strictMatches
                loadFailed = searchResult.isFailure && finalTracks.isEmpty()
            }

            val finalState = ArtistCatalogState(
                artist = finalProfile?.artist ?: resolvedArtist,
                bannerUrl = finalProfile?.bannerUrl ?: resolvedArtist.thumbnailUrl,
                monthlyListeners = finalProfile?.monthlyListeners,
                latestRelease = finalProfile?.latestRelease,
                tracks = finalTracks,
                albums = finalProfile?.albums.orEmpty(),
                singlesAndEps = finalProfile?.singlesAndEps.orEmpty(),
                loading = false,
                failed = loadFailed
            )
            if (finalTracks.isNotEmpty() || finalState.albums.isNotEmpty() || finalState.singlesAndEps.isNotEmpty()) {
                if (finalState.artist.id.isNotBlank() && !finalState.artist.id.startsWith("lookup:")) {
                    artistCatalogCache[finalState.artist.id] = finalState
                }
                artistCatalogCache[targetKey] = finalState
            }
            _artistCatalog.value = finalState
        }
    }

    fun retryArtist() {
        val current = _artistCatalog.value?.artist ?: return
        val nameKey = normalizeArtistKey(current.name)
        artistCatalogCache.remove(current.id)
        artistCatalogCache.remove(nameKey)
        if (current.id.startsWith("lookup:")) {
            openArtistByName(current.name, current.thumbnailUrl)
        } else {
            openArtist(current)
        }
    }

    fun closeArtist() {
        artistJob?.cancel()
        _artistCatalog.value = null
    }

    fun openAlbum(album: AlbumItem) {
        albumJob?.cancel()
        val cached = albumCatalogCache[album.id]
        if (cached != null && !cached.loading && cached.tracks.isNotEmpty()) {
            _albumCatalog.value = cached
            return
        }
        val localMatches = if (localAudio.value.enabled) {
            localAudio.value.tracks.filter {
                it.album?.trim().equals(album.title.trim(), ignoreCase = true) &&
                    (album.artist.isBlank() || artistCreditMatches(it.artist, normalizeArtistKey(album.artist)))
            }
        } else emptyList()
        val libraryMatches = (library.value.likedTracks + library.value.recentTracks + library.value.playlists.flatMap { it.tracks })
            .filter {
                it.album?.trim().equals(album.title.trim(), ignoreCase = true) &&
                    (album.artist.isBlank() || artistCreditMatches(it.artist, normalizeArtistKey(album.artist)))
            }
        if (album.id.startsWith("local_alb_") ||
            album.id.startsWith("lib_alb_") ||
            album.id.startsWith("lib_album_")
        ) {
            val offlineTracks = (localMatches + libraryMatches).distinctBy { it.id }
            if (offlineTracks.isNotEmpty()) {
                val state = AlbumCatalogState(album = album, tracks = offlineTracks, loading = false, failed = false)
                albumCatalogCache[album.id] = state
                _albumCatalog.value = state
                return
            }
        }
        _albumCatalog.value = AlbumCatalogState(album, loading = true)
        albumJob = viewModelScope.launch {
            val result = engine.getAlbumTracks(album)
            ensureActive()
            val remoteTracks = result.getOrDefault(emptyList())
            val merged = if (remoteTracks.isNotEmpty()) {
                remoteTracks.distinctBy { it.id }
            } else {
                localMatches.distinctBy { it.id }
            }
            val loaded = AlbumCatalogState(
                album = album,
                tracks = merged,
                loading = false,
                failed = result.isFailure && merged.isEmpty()
            )
            if (loaded.tracks.isNotEmpty()) {
                albumCatalogCache[album.id] = loaded
            }
            _albumCatalog.value = loaded
        }
    }

    fun retryAlbum() {
        val current = _albumCatalog.value?.album ?: return
        albumCatalogCache.remove(current.id)
        openAlbum(current)
    }

    fun closeAlbum() {
        albumJob?.cancel()
        _albumCatalog.value = null
    }

    fun openAlbumByName(albumTitle: String, artistName: String, artworkUrl: String? = null) {
        val cleanTitle = albumTitle.trim()
        if (cleanTitle.isBlank()) return
        val cleanArtist = artistName.trim()
        val cached = library.value.savedAlbums.firstOrNull {
            it.title.equals(cleanTitle, ignoreCase = true) &&
                (cleanArtist.isBlank() || it.artist.equals(cleanArtist, ignoreCase = true))
        } ?: albumCatalogCache.values.firstOrNull {
            it.album.title.equals(cleanTitle, ignoreCase = true)
        }?.album
        if (cached != null) {
            openAlbum(cached)
            return
        }
        viewModelScope.launch {
            val queryStr = if (cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else cleanTitle
            engine.searchAlbums(queryStr, limit = 5).fold(
                onSuccess = { albums ->
                    val best = albums.firstOrNull { it.title.equals(cleanTitle, ignoreCase = true) }
                        ?: albums.firstOrNull()
                    if (best != null) {
                        openAlbum(best)
                    } else {
                        openAlbum(
                            AlbumItem(
                                id = "lookup_album:${cleanTitle.lowercase()}",
                                title = cleanTitle,
                                artist = cleanArtist,
                                thumbnailUrl = artworkUrl
                            )
                        )
                    }
                },
                onFailure = {
                    _messages.emit(s("Album tidak ditemukan", "Album not found"))
                }
            )
        }
    }

    fun updateProxySettings(settings: ProxySettings, onSaved: () -> Unit) {
        val store = proxyStore ?: return
        if (_proxySettingsBusy.value) return
        if (settings == _proxySettings.value) {
            onSaved()
            return
        }
        _proxySettingsBusy.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    store.save(settings)
                    applyProxySettings(settings)
                }
                _proxySettings.value = settings
                onSaved()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit("Setelan proxy gagal disimpan.")
            } finally {
                _proxySettingsBusy.value = false
            }
        }
    }

    private fun applyProxySettings(settings: ProxySettings) {
        engine.setIdentityConfig(
            IdentityConfig(proxies = if (settings.enabled) settings.endpoints else emptyList())
        )
    }

    fun refreshStreamingStatus() {
        _streamingMetrics.value = engine.getEngineMetrics()
        _streamSourceHealth.value = engine.getStreamSourceHealth()
    }

    fun resetStreamingRoutes() {
        engine.resetStreamingRoutes()
        refreshStreamingStatus()
        viewModelScope.launch {
            _messages.emit(s("Jalur streaming disegarkan", "Streaming routes refreshed"))
        }
    }

    fun updateStreamingSettings(settings: StreamingSettings) {
        _streamingSettings.value = settings
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                streamingStore?.save(settings)
                applyStreamingSettings(settings)
            }
            refreshStreamingStatus()
            _messages.emit(s("Setelan streaming disimpan", "Streaming settings saved"))
        }
    }

    fun buildSafeDiagnosticsSummary(): String {
        refreshStreamingStatus()
        val m = _streamingMetrics.value
        val sources = _streamSourceHealth.value
        val route = flags.value.routeHealth
        return buildString {
            appendLine("YonSound Streaming Diagnostics (No PII)")
            appendLine("stage=${route.identityStage} proxyPool=${route.proxyPoolSize} lastClient=${route.lastSuccessfulClient ?: "none"} session=${route.session}")
            appendLine("escalations=${m.escalationCount} parserDrops=${m.parserDropCount}")
            sources.forEach { s ->
                appendLine("source=${s.sourceId} enabled=${s.enabled} open=${s.circuitOpen} ok=${s.successCount} fail=${s.failureCount}")
            }
            m.clients.forEach { (k, c) ->
                appendLine("client=$k ok=${c.successCount} fail=${c.failureCount} skip=${c.circuitSkipCount} avg=${c.avgLatencyMs}ms p95=${c.p95LatencyMs}ms")
            }
        }.trim()
    }

    private fun applyStreamingSettings(settings: StreamingSettings) {
        engine.setYouTubeClientConfig(
            YouTubeClientConfig(
                primarySourceEnabled = true,
                secondarySourceUrls = settings.secondarySourceUrls,
                rotationEnabled = settings.rotationEnabled
            )
        )
    }

    fun play(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = track.title
    ) {
        viewModelScope.launch {
            try {
                engine.playTrack(
                    track = track,
                    queue = queue,
                    contextType = contextType,
                    contextTitle = contextTitle
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit("Lagu gagal diputar.")
            }
        }
    }

    fun playRewindSoundtrack(track: TrackItem) {
        rewindSoundtrackJob?.cancel()
        val sessionId = rewindSoundtrackSessionId ?: UUID.randomUUID().toString().also {
            rewindSoundtrackSessionId = it
        }
        rewindSoundtrackJob = viewModelScope.launch {
            try {
                engine.playRewindSoundtrack(track, sessionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit("Backsound Rekap Musik gagal diputar.")
            }
        }
    }

    fun stopRewindSoundtrack() {
        rewindSoundtrackJob?.cancel()
        rewindSoundtrackJob = null
        val sessionId = rewindSoundtrackSessionId ?: return
        rewindSoundtrackSessionId = null
        engine.stopRewindSoundtrack(sessionId)
    }

    override fun onCleared() {
        stopRewindSoundtrack()
        super.onCleared()
    }

    fun playSmartMix(mix: SmartMix, startIndex: Int = 0, shuffle: Boolean = false) {
        if (mix.tracks.isEmpty()) return
        viewModelScope.launch {
            try {
                val target = if (shuffle) mix.tracks.shuffled() else mix.tracks
                val idx = if (shuffle) 0 else startIndex.coerceIn(0, target.lastIndex)
                engine.setAutoplayEnabled(true)
                engine.setRadioMood(mix.mood)
                engine.playQueue(
                    queue = target,
                    startIndex = idx,
                    contextType = PlaybackContextType.MIX,
                    contextTitle = mix.title
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit(s("Mix gagal diputar", "Failed to play mix"))
            }
        }
    }

    fun playPlaylist(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        playlistTitle: String? = null,
        contextType: PlaybackContextType = PlaybackContextType.PLAYLIST
    ) {
        if (queue.isEmpty()) return
        viewModelScope.launch {
            try {
                val target = if (shuffle) queue.shuffled() else queue
                val index = if (shuffle) 0 else startIndex.coerceIn(0, target.lastIndex)
                engine.playPlaylistQueue(target, index, playlistTitle, contextType)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit(s("Playlist gagal diputar", "Failed to play playlist"))
            }
        }
    }

    fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        artistOnly: Boolean = false,
        contextType: PlaybackContextType? = null,
        contextTitle: String? = null
    ) {
        if (queue.isEmpty()) return
        viewModelScope.launch {
            try {
                val target = if (shuffle) queue.shuffled() else queue
                val index = if (shuffle) 0 else startIndex
                if (artistOnly) {
                    engine.playArtistQueue(
                        queue = target,
                        startIndex = index,
                        artistName = contextTitle ?: target.getOrNull(index)?.artist
                    )
                } else {
                    engine.playQueue(
                        queue = target,
                        startIndex = index,
                        contextType = contextType ?: flags.value.playbackContextType,
                        contextTitle = contextTitle ?: flags.value.playbackContextTitle
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit("Antrean gagal diputar.")
            }
        }
    }

    fun togglePlayPause() {
        when (playback.value.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING, PlaybackStatus.READY -> engine.pause()
            else -> engine.resume()
        }
    }

    fun seekTo(positionMs: Long) = engine.seekTo(positionMs)
    fun skipNext() = engine.skipNext()
    fun skipPrevious() = engine.skipPrevious()
    fun addToQueue(track: TrackItem) {
        engine.addToQueue(track)
        _messages.tryEmit("Ditambahkan ke antrean.")
    }
    fun addTracksToQueue(tracks: List<TrackItem>) {
        if (tracks.isEmpty()) return
        tracks.forEach { engine.addToQueue(it) }
        _messages.tryEmit("${tracks.size} lagu ditambahkan ke antrean.")
    }
    fun playNextInQueue(track: TrackItem) {
        engine.playNextInQueue(track)
        _messages.tryEmit("\"${track.title}\" akan diputar berikutnya.")
    }
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = engine.moveQueueItem(fromIndex, toIndex)
    fun removeFromQueue(index: Int) = engine.removeFromQueue(index)
    fun undoRemoveFromQueue(track: TrackItem, originalIndex: Int) {
        val beforeSize = playback.value.queue.size
        engine.addToQueue(track)
        val targetIndex = originalIndex.coerceIn(0, beforeSize)
        if (targetIndex < beforeSize) {
            engine.moveQueueItem(beforeSize, targetIndex)
        }
    }
    fun clearQueue() = engine.clearQueue()
    fun toggleShuffle() = engine.setShuffle(!flags.value.isShuffleEnabled)

    fun cycleRepeatMode() {
        val next = when (flags.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        engine.setRepeatMode(next)
    }

    fun setAudioQuality(quality: AudioQuality) {
        val current = playback.value.currentTrack
        val isOnlineCurrent = current != null && !current.isLocal && !flags.value.activePlaybackIsLocal
        engine.setAudioQuality(quality, reloadCurrentTrack = isOnlineCurrent)
        _messages.tryEmit(
            if (isOnlineCurrent) {
                s(
                    "Kualitas streaming diperbarui · memuat ulang stream",
                    "Streaming quality updated · reloading stream"
                )
            } else {
                s("Kualitas streaming diperbarui", "Streaming quality updated")
            }
        )
    }
    fun setSkipSilence(enabled: Boolean) = engine.setSkipSilence(enabled)
    fun setNormalizeAudio(enabled: Boolean) {
        engine.setNormalizeAudio(enabled)
        _messages.tryEmit(
            if (enabled) s("Normalisasi volume aktif", "Volume normalization on")
            else s("Normalisasi volume mati", "Volume normalization off")
        )
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        engine.setAutoplayEnabled(enabled)
        _messages.tryEmit(
            if (enabled) s("Autoplay aktif", "Autoplay on")
            else s("Autoplay mati", "Autoplay off")
        )
    }

    fun setRadioMood(mood: RadioMood) {
        engine.setRadioMood(mood)
        _messages.tryEmit("Mode Radio: ${mood.label}")
    }

    fun selectQueueMoodChip(chip: QueueMoodChip) {
        engine.selectQueueMoodChip(chip)
        _messages.tryEmit("Filter Antrean: ${chip.label}")
    }

    fun setPreferredAudioDevice(deviceId: Int?) {
        engine.setPreferredAudioDevice(deviceId)
    }

    fun startArtistRadio(tracks: List<TrackItem>, artistName: String? = null) {
        val seed = tracks.firstOrNull() ?: return
        val resolvedArtist = artistName?.trim()?.takeIf { it.isNotBlank() } ?: seed.artist
        viewModelScope.launch {
            try {
                val strings = yonsoundStringsFor(_appLanguage.value)
                engine.setAutoplayEnabled(true)
                engine.setRadioMood(RadioMood.MATCH)
                engine.playTrack(
                    track = seed,
                    queue = listOf(seed),
                    contextType = PlaybackContextType.RADIO,
                    contextTitle = strings.radioForArtist(resolvedArtist)
                )
                _messages.emit(s("Memulai ${strings.radioForArtist(resolvedArtist)}…", "Starting ${strings.radioForArtist(resolvedArtist)}…"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _messages.emit(s("Gagal memulai Radio Artis.", "Failed to start Artist Radio."))
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        engine.setPlaybackSpeed(speed)
    }

    fun setSleepTimer(minutes: Int?) {
        engine.setSleepTimer(minutes)
        if (minutes == null || minutes <= 0) {
            _messages.tryEmit("Timer dimatikan.")
        } else {
            _messages.tryEmit("Timer aktif · $minutes menit.")
        }
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        engine.setSleepAtEndOfTrack(enabled)
        _messages.tryEmit(if (enabled) "Berhenti otomatis setelah lagu ini selesai." else "Timer dimatikan.")
    }

    fun setCrossfadeSeconds(seconds: Int) {
        engine.setCrossfadeSeconds(seconds)
        _messages.tryEmit(if (seconds <= 0) "Transisi Gapless aktif." else "Crossfade ${seconds} detik aktif.")
    }

    fun setEqPreset(preset: EqPreset) {
        engine.setEqPreset(preset)
        _messages.tryEmit("Equalizer: ${preset.label}")
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        engine.setEqBandLevel(bandIndex, levelMb)
    }

    // -------------------------------------------------------------------------
    // Playlist & Library Actions
    // -------------------------------------------------------------------------

    fun createPlaylist(title: String) {
        viewModelScope.launch {
            engine.createPlaylist(title).fold(
                onSuccess = { _messages.emit("Playlist \"${it.title}\" dibuat") },
                onFailure = { _messages.emit("Gagal membuat playlist") }
            )
        }
    }

    fun renamePlaylist(playlistId: String, newTitle: String) {
        viewModelScope.launch {
            engine.renamePlaylist(playlistId, newTitle).fold(
                onSuccess = { _messages.emit("Nama playlist diperbarui") },
                onFailure = { _messages.emit("Gagal mengganti nama playlist") }
            )
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            engine.deletePlaylist(playlistId).fold(
                onSuccess = { _messages.emit("Playlist dihapus") },
                onFailure = { _messages.emit("Gagal menghapus playlist") }
            )
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: TrackItem) {
        viewModelScope.launch {
            engine.addTrackToPlaylist(playlistId, track).fold(
                onSuccess = { _messages.emit("\"${track.title}\" ditambahkan ke playlist") },
                onFailure = { _messages.emit("Gagal menambahkan lagu ke playlist") }
            )
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            engine.removeTrackFromPlaylist(playlistId, trackId).fold(
                onSuccess = { _messages.emit(s("Lagu dihapus dari playlist", "Removed from playlist")) },
                onFailure = { _messages.emit(s("Gagal menghapus lagu", "Failed to remove song")) }
            )
        }
    }

    fun togglePinPlaylist(playlistId: String) {
        viewModelScope.launch {
            engine.togglePinPlaylist(playlistId).fold(
                onSuccess = { pinned ->
                    _messages.emit(
                        if (pinned) s("Playlist disematkan", "Playlist pinned")
                        else s("Pin playlist dilepas", "Playlist unpinned")
                    )
                },
                onFailure = { _messages.emit(s("Gagal menyematkan playlist", "Failed to pin playlist")) }
            )
        }
    }

    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            engine.reorderPlaylistTrack(playlistId, fromIndex, toIndex)
        }
    }

    fun reversePlaylistTracks(playlistId: String) {
        viewModelScope.launch {
            engine.reversePlaylistTracks(playlistId).onSuccess {
                _messages.emit(s("Urutan lagu dibalik", "Track order reversed"))
            }
        }
    }

    fun syncImportedPlaylist(playlistId: String, silent: Boolean = false) {
        val now = System.currentTimeMillis()
        if (silent) {
            val last = lastAutoSyncedPlaylistMs[playlistId] ?: 0L
            if (now - last < 15L * 60L * 1000L) return
        }
        if (playlistId in _syncingPlaylistIds.value) return
        lastAutoSyncedPlaylistMs[playlistId] = now
        viewModelScope.launch {
            _syncingPlaylistIds.value = _syncingPlaylistIds.value + playlistId
            try {
                engine.syncImportedPlaylist(playlistId).fold(
                    onSuccess = { updated ->
                        if (!silent) {
                            _messages.emit(
                                s(
                                    "Playlist \"${updated.title}\" diperbarui (${updated.tracks.size} lagu)",
                                    "Playlist \"${updated.title}\" updated (${updated.tracks.size} songs)"
                                )
                            )
                        }
                    },
                    onFailure = { err ->
                        if (!silent) {
                            _messages.emit(err.message ?: s("Gagal menyinkronkan playlist", "Failed to sync playlist"))
                        }
                    }
                )
            } finally {
                _syncingPlaylistIds.value = _syncingPlaylistIds.value - playlistId
            }
        }
    }

    fun syncAllImportedPlaylists() {
        viewModelScope.launch {
            engine.syncAllImportedPlaylists().onSuccess { count ->
                if (count > 0) {
                    _messages.emit(
                        s(
                            "$count playlist link diperbarui",
                            "$count linked playlist(s) updated"
                        )
                    )
                }
            }
        }
    }

    fun toggleLike(track: TrackItem) {
        viewModelScope.launch {
            val liked = engine.toggleLike(track)
            _messages.emit(if (liked) s("Disimpan ke Suka", "Added to Liked") else s("Dihapus dari Suka", "Removed from Liked"))
        }
    }

    fun toggleLikeArtist(artist: ArtistItem) {
        viewModelScope.launch {
            val liked = engine.toggleLikeArtist(artist)
            _messages.emit(if (liked) "${artist.name} ditambahkan ke Artis Disukai." else "${artist.name} dihapus dari Artis Disukai.")
        }
    }

    fun toggleSaveAlbum(album: AlbumItem) {
        viewModelScope.launch {
            val saved = engine.toggleSaveAlbum(album)
            _messages.emit(if (saved) "Album \"${album.title}\" disimpan ke Pustaka." else "Album \"${album.title}\" dihapus dari Pustaka.")
        }
    }

    fun importPublicPlaylist(urlOrId: String) {
        viewModelScope.launch {
            _messages.emit(s("Mengimpor playlist…", "Importing playlist…"))
            engine.importPublicPlaylist(urlOrId).fold(
                onSuccess = {
                    _messages.emit(
                        s(
                            "Playlist \"${it.title}\" (${it.tracks.size} lagu) tersimpan",
                            "Playlist \"${it.title}\" (${it.tracks.size} songs) saved"
                        )
                    )
                },
                onFailure = { _messages.emit(it.message ?: s("Gagal mengimpor playlist publik", "Failed to import public playlist")) }
            )
        }
    }

    // -------------------------------------------------------------------------
    // Hybrid Local Music & Playlist File Import / Export / Backup
    // -------------------------------------------------------------------------

    fun setLocalMusicEnabled(enabled: Boolean) {
        viewModelScope.launch {
            engine.setLocalMusicEnabled(enabled)
            _messages.emit(if (enabled) "Musik Lokal digabungkan ke Pustaka & Pemutar." else "Musik Lokal dinonaktifkan.")
            refreshHomeRecommendations(force = true)
        }
    }

    fun addLocalMusicFolder(treeUri: String, displayName: String?) {
        viewModelScope.launch {
            _messages.emit("Memindai folder musik lokal…")
            engine.addLocalMusicFolder(treeUri, displayName).fold(
                onSuccess = { count ->
                    _messages.emit("Folder ditambahkan · $count lagu lokal terindeks.")
                    refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    _messages.emit(err.message ?: "Gagal memindai folder musik lokal.")
                }
            )
        }
    }

    fun removeLocalMusicFolder(treeUri: String) {
        viewModelScope.launch {
            engine.removeLocalMusicFolder(treeUri).fold(
                onSuccess = {
                    _messages.emit("Folder musik lokal dihapus.")
                    refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    _messages.emit(err.message ?: "Gagal menghapus folder.")
                }
            )
        }
    }

    fun rescanLocalMusicFolders() {
        viewModelScope.launch {
            engine.rescanLocalMusicFolders().fold(
                onSuccess = { count ->
                    _messages.emit("Pemindaian selesai · $count lagu lokal siap diputar.")
                    refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    _messages.emit(err.message ?: "Gagal memindai ulang folder lokal.")
                }
            )
        }
    }

    fun importPlaylistFromText(name: String, content: String, extension: String) {
        if (_playlistImportBusy.value) return
        viewModelScope.launch {
            _playlistImportBusy.value = true
            _playlistImportProgress.value = 0 to 0
            try {
                _messages.emit("Mengimpor file playlist…")
                engine.importPlaylistFromText(
                    name = name,
                    content = content,
                    extension = extension,
                    onProgress = { done, total -> _playlistImportProgress.value = done to total }
                ).fold(
                    onSuccess = { report ->
                        val summary = buildString {
                            append("Playlist \"${report.playlist.title}\" diimpor: ")
                            append("${report.playlist.tracks.size} lagu")
                            if (report.matchedLocal > 0) append(" (${report.matchedLocal} lokal)")
                            if (report.skippedCount > 0) append(", ${report.skippedCount} dilewati")
                        }
                        _messages.emit(summary)
                    },
                    onFailure = { err ->
                        _messages.emit(err.message ?: "Gagal mengimpor file playlist.")
                    }
                )
            } finally {
                _playlistImportBusy.value = false
                _playlistImportProgress.value = null
            }
        }
    }

    fun exportPlaylistToM3u8(playlistId: String): Result<String> = engine.exportPlaylistToM3u8(playlistId)

    fun exportPlaylistToTxt(playlistId: String): Result<String> = engine.exportPlaylistToTxt(playlistId)

    fun exportLibraryBackupJson(): Result<String> = engine.exportLibraryBackupJson()

    fun restoreLibraryBackupJson(json: String) {
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                engine.restoreLibraryBackupJson(json).fold(
                    onSuccess = { report ->
                        _messages.emit(
                            "Cadangan dipulihkan: +${report.addedPlaylists} playlist, " +
                                "+${report.addedLikedTracks} lagu disukai, " +
                                "+${report.addedLikedArtists} artis, +${report.addedSavedAlbums} album."
                        )
                        refreshHomeRecommendations(force = true)
                    },
                    onFailure = { err ->
                        _messages.emit(err.message ?: "Gagal memulihkan file cadangan.")
                    }
                )
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    // -------------------------------------------------------------------------
    // YouTube Music InnerTube Auth & Sync
    // -------------------------------------------------------------------------

    fun onYtMusicCookieCaptured(cookieHeader: String) {
        viewModelScope.launch {
            engine.saveYtMusicSession(cookieHeader).fold(
                onSuccess = {
                    _messages.emit(s("Menyinkronkan…", "Syncing…"))
                    engine.syncYtMusicLibrary().onFailure { err ->
                        _messages.emit(err.message ?: s("Sinkronisasi gagal", "Sync failed"))
                    }
                    refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    _messages.emit(err.message ?: s("Gagal menyimpan sesi", "Failed to save session"))
                }
            )
        }
    }

    fun syncYtMusic() {
        viewModelScope.launch {
            engine.syncYtMusicLibrary().onSuccess {
                refreshHomeRecommendations(force = true)
            }.onFailure { err ->
                _messages.emit(err.message ?: s("Sinkronisasi gagal", "Sync failed"))
            }
        }
    }

    fun signOutYtMusic() {
        viewModelScope.launch {
            engine.signOutYtMusic()
            _messages.emit(s("Keluar dari YouTube Music", "Signed out of YouTube Music"))
        }
    }

    // -------------------------------------------------------------------------
    // A.2 Library Folders (Group & Sequential Playback)
    // -------------------------------------------------------------------------

    fun createFolder(name: String) {
        viewModelScope.launch {
            engine.createFolder(name).fold(
                onSuccess = {
                    _messages.emit(
                        s("Folder \"${it.name}\" dibuat", "Folder \"${it.name}\" created")
                    )
                },
                onFailure = {
                    _messages.emit(s("Gagal membuat folder", "Failed to create folder"))
                }
            )
        }
    }

    fun renameFolder(folderId: String, newName: String) {
        viewModelScope.launch {
            engine.renameFolder(folderId, newName).fold(
                onSuccess = { _messages.emit(s("Nama folder diperbarui", "Folder renamed")) },
                onFailure = { _messages.emit(s("Gagal mengubah nama folder", "Failed to rename folder")) }
            )
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            engine.deleteFolder(folderId).fold(
                onSuccess = { _messages.emit(s("Folder dihapus", "Folder deleted")) },
                onFailure = { _messages.emit(s("Gagal menghapus folder", "Failed to delete folder")) }
            )
        }
    }

    fun togglePinFolder(folderId: String) {
        viewModelScope.launch {
            engine.togglePinFolder(folderId).fold(
                onSuccess = { pinned ->
                    _messages.emit(
                        if (pinned) s("Folder disematkan", "Folder pinned")
                        else s("Pin folder dilepas", "Folder unpinned")
                    )
                },
                onFailure = { _messages.emit(s("Gagal menyematkan folder", "Failed to pin folder")) }
            )
        }
    }

    fun addEntryToFolder(folderId: String, entry: FolderEntryRef) {
        viewModelScope.launch {
            engine.addEntryToFolder(folderId, entry).fold(
                onSuccess = {
                    val folderName = library.value.folders.firstOrNull { it.id == folderId }?.name.orEmpty()
                    _messages.emit(
                        s(
                            "Ditambahkan ke folder \"$folderName\"",
                            "Added to folder \"$folderName\""
                        )
                    )
                },
                onFailure = { _messages.emit(s("Gagal menambahkan ke folder", "Failed to add to folder")) }
            )
        }
    }

    fun removeEntryFromFolder(folderId: String, type: FolderEntryType, entryId: String) {
        viewModelScope.launch {
            engine.removeEntryFromFolder(folderId, type, entryId)
        }
    }

    fun reorderFolderEntries(folderId: String, orderedEntries: List<FolderEntryRef>) {
        viewModelScope.launch {
            engine.reorderFolderEntries(folderId, orderedEntries)
        }
    }

    private suspend fun resolveFolderTracks(folder: LibraryFolder): List<TrackItem> {
        val playlistsById = library.value.playlists.associateBy { it.id }
        val collected = mutableListOf<TrackItem>()
        for (entry in folder.items) {
            val tracksForEntry: List<TrackItem> = when (entry.type) {
                FolderEntryType.PLAYLIST -> playlistsById[entry.id]?.tracks.orEmpty()
                FolderEntryType.ALBUM -> {
                    val cached = albumCatalogCache[entry.id]?.tracks.orEmpty()
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        val album = library.value.savedAlbums.firstOrNull { it.id == entry.id }
                            ?: AlbumItem(
                                id = entry.id,
                                title = entry.title,
                                artist = entry.subtitle,
                                thumbnailUrl = entry.artworkUrl.ifBlank { null }
                            )
                        engine.getAlbumTracks(album).getOrNull().orEmpty()
                    }
                }
                FolderEntryType.ARTIST -> {
                    val key = normalizeArtistKey(entry.title)
                    val cached: List<TrackItem> = artistCatalogCache[key]?.tracks.orEmpty()
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        val artist = library.value.likedArtists.firstOrNull { it.id == entry.id }
                            ?: ArtistItem(
                                id = entry.id,
                                name = entry.title,
                                thumbnailUrl = entry.artworkUrl.ifBlank { null }
                            )
                        engine.getArtistProfile(artist).getOrNull()?.popularTracks.orEmpty()
                    }
                }
            }
            for (track in tracksForEntry) {
                if (collected.lastOrNull()?.id != track.id) {
                    collected += track
                }
            }
        }
        return collected
    }

    fun playFolderSequential(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        viewModelScope.launch {
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                _messages.emit(s("Belum ada lagu di dalam folder ini", "No songs found in this folder"))
                return@launch
            }
            playPlaylist(
                queue = tracks,
                startIndex = 0,
                shuffle = false,
                playlistTitle = folder.name,
                contextType = PlaybackContextType.PLAYLIST
            )
        }
    }

    fun playFolderShuffled(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        viewModelScope.launch {
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                _messages.emit(s("Belum ada lagu di dalam folder ini", "No songs found in this folder"))
                return@launch
            }
            playPlaylist(
                queue = tracks,
                startIndex = 0,
                shuffle = true,
                playlistTitle = folder.name,
                contextType = PlaybackContextType.PLAYLIST
            )
        }
    }

    fun downloadFolder(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        viewModelScope.launch {
            _messages.emit(s("Menyiapkan unduhan folder…", "Preparing folder download…"))
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                _messages.emit(s("Belum ada lagu untuk diunduh", "No songs to download"))
                return@launch
            }
            engine.downloadTracks(tracks)
            _messages.emit(
                s(
                    "Mengunduh ${tracks.size} lagu dari \"${folder.name}\"",
                    "Downloading ${tracks.size} songs from \"${folder.name}\""
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // A.3 & A.12 Internal Offline Downloads & Temporary Cache Management
    // -------------------------------------------------------------------------

    fun downloadTrack(track: TrackItem) {
        if (track.isLocal) return
        engine.downloadTrack(track)
        _messages.tryEmit(
            s("Mengunduh \"${track.title}\"…", "Downloading \"${track.title}\"…")
        )
    }

    fun downloadTracks(tracks: List<TrackItem>) {
        val onlineTracks = tracks.filter { !it.isLocal }
        if (onlineTracks.isEmpty()) return
        engine.downloadTracks(onlineTracks)
        _messages.tryEmit(
            s(
                "Mengunduh ${onlineTracks.size} lagu ke penyimpanan offline…",
                "Downloading ${onlineTracks.size} songs for offline playback…"
            )
        )
    }

    fun cancelDownload(trackId: String) {
        engine.cancelDownload(trackId)
    }

    fun deleteDownload(trackId: String) {
        engine.deleteDownload(trackId)
        _messages.tryEmit(s("Unduhan dihapus", "Download removed"))
    }

    fun deleteDownloads(trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        trackIds.forEach { engine.deleteDownload(it) }
        _messages.tryEmit(
            s("${trackIds.size} unduhan dihapus", "${trackIds.size} download(s) removed")
        )
    }

    fun deleteAllDownloads() {
        engine.deleteAllDownloads()
        _messages.tryEmit(s("Semua unduhan offline dihapus", "All offline downloads deleted"))
    }

    fun setDownloadWifiOnly(enabled: Boolean) {
        engine.setDownloadWifiOnly(enabled)
    }

    fun setDownloadQuality(quality: AudioQuality) {
        engine.setDownloadQuality(quality)
    }

    fun refreshCacheSize(cacheDir: File) {
        viewModelScope.launch {
            val total = withContext(Dispatchers.IO) { computeDirectorySizeBytes(cacheDir) }
            _cacheSizeBytes.value = total
        }
    }

    fun clearTemporaryCache(cacheDir: File, onClearImageMemoryCache: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    cacheDir.listFiles()?.forEach { child ->
                        child.deleteRecursively()
                    }
                }
            }
            runCatching { onClearImageMemoryCache() }
            val updated = withContext(Dispatchers.IO) { computeDirectorySizeBytes(cacheDir) }
            _cacheSizeBytes.value = updated
            _messages.emit(s("Cache sementara dibersihkan", "Temporary cache cleared"))
        }
    }

    private fun computeDirectorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    // -------------------------------------------------------------------------
    // A.14 Cross-Screen "Add to Playlist" Mode
    // -------------------------------------------------------------------------

    fun startPlaylistAddMode(playlistId: String) {
        if (playlistId.isBlank()) return
        _activeAddToPlaylistId.value = playlistId
    }

    fun finishPlaylistAddMode(): String? {
        val current = _activeAddToPlaylistId.value
        _activeAddToPlaylistId.value = null
        return current
    }

    fun toggleTrackInActivePlaylist(track: TrackItem) {
        val playlistId = _activeAddToPlaylistId.value ?: return
        val playlist = library.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val exists = playlist.tracks.any { it.id == track.id }
        viewModelScope.launch {
            if (exists) {
                engine.removeTrackFromPlaylist(playlistId, track.id)
            } else {
                engine.addTrackToPlaylist(playlistId, track)
            }
        }
    }
}
