package com.yonsound.app.state

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages Home recommendations, Discover feed, official Charts, mood chips,
 * and Artist/Album detail catalog state & caching for [PlayerViewModel].
 */
internal class ExploreCatalogController(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    private val emitMessage: suspend (String) -> Unit,
    private val s: (id: String, en: String) -> String
) {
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
    private var discoverJob: Job? = null
    private var homeJob: Job? = null
    private var chartLoadJob: Job? = null

    private var moodJob: Job? = null
    private val _exploreMood = MutableStateFlow(ExploreMoodChip.ALL)
    val exploreMood = _exploreMood.asStateFlow()
    private val _exploreMoodTracks = MutableStateFlow<List<TrackItem>>(emptyList())
    val exploreMoodTracks = _exploreMoodTracks.asStateFlow()
    private val _exploreMoodLoading = MutableStateFlow(false)
    val exploreMoodLoading = _exploreMoodLoading.asStateFlow()
    private val exploreMoodCache = mutableMapOf<ExploreMoodChip, List<TrackItem>>()

    private var artistJob: Job? = null
    private val _artistCatalog = MutableStateFlow<ArtistCatalogState?>(null)
    val artistCatalog = _artistCatalog.asStateFlow()
    private val artistCatalogCache = mutableMapOf<String, ArtistCatalogState>()

    private var albumJob: Job? = null
    private val _albumCatalog = MutableStateFlow<AlbumCatalogState?>(null)
    val albumCatalog = _albumCatalog.asStateFlow()
    private val albumCatalogCache = mutableMapOf<String, AlbumCatalogState>()

    fun cachedAlbumTracks(albumId: String): List<TrackItem> =
        albumCatalogCache[albumId]?.tracks.orEmpty()

    fun cachedArtistTracks(artistKey: String): List<TrackItem> =
        artistCatalogCache[artistKey]?.tracks.orEmpty()

    fun refreshDiscoverFeed(force: Boolean = true) {
        if (discoverJob?.isActive == true) return
        discoverJob = scope.launch {
            _discoverLoading.value = true
            try {
                engine.getDiscoverFeed(forceRefresh = force).onSuccess { feed ->
                    if (feed.hotSongs.isNotEmpty() || feed.hotArtists.isNotEmpty() ||
                        feed.hotAlbums.isNotEmpty() || feed.globalCharts.isNotEmpty() ||
                        feed.moodsAndGenres.isNotEmpty() || feed.hotMixes.isNotEmpty() || feed.newReleases.isNotEmpty()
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
        chartLoadJob = scope.launch {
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
        scope.launch {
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
        if (homeJob?.isActive == true) return
        homeJob = scope.launch {
            _homeLoading.value = true
            try {
                engine.getHomeRecommendations(forceRefresh = force).onSuccess { recs ->
                    if (recs.mixes.isNotEmpty() || recs.forYouTracks.isNotEmpty() || recs.favoriteArtistReleases.isNotEmpty() || recs.albums.isNotEmpty()) {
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
        moodJob = scope.launch {
            val found = engine.searchTracks(moodQuery, limit = 16).getOrDefault(emptyList()).distinctBy { it.id }
            ensureActive()
            if (found.isNotEmpty()) {
                exploreMoodCache[mood] = found
            }
            _exploreMoodTracks.value = found
            _exploreMoodLoading.value = false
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
        artistJob = scope.launch {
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
        artistJob = scope.launch {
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
        val localAudio = engine.localAudioState.value
        val library = engine.libraryState.value
        val localMatches = if (localAudio.enabled) {
            localAudio.tracks.filter {
                it.album?.trim().equals(album.title.trim(), ignoreCase = true) &&
                    (album.artist.isBlank() || artistCreditMatches(it.artist, normalizeArtistKey(album.artist)))
            }
        } else emptyList()
        val libraryMatches = (library.likedTracks + library.recentTracks + library.playlists.flatMap { it.tracks })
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
        albumJob = scope.launch {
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
        val cached = engine.libraryState.value.savedAlbums.firstOrNull {
            it.title.equals(cleanTitle, ignoreCase = true) &&
                (cleanArtist.isBlank() || it.artist.equals(cleanArtist, ignoreCase = true))
        } ?: albumCatalogCache.values.firstOrNull {
            it.album.title.equals(cleanTitle, ignoreCase = true)
        }?.album
        if (cached != null) {
            openAlbum(cached)
            return
        }
        scope.launch {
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
                    emitMessage(s("Album tidak ditemukan", "Album not found"))
                }
            )
        }
    }
}
