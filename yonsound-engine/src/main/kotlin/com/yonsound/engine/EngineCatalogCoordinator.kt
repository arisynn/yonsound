package com.yonsound.engine

import android.content.Context
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.ChartSource
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.TasteRegionProfiler
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.charts.ExternalChartClient
import com.yonsound.engine.charts.OfficialChartCatalog
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.radio.SmartMixCurator
import com.yonsound.engine.search.SearchHistoryStore
import com.yonsound.engine.session.YonsoundSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates catalog search, artist/album lookup, home recommendations, multi-region discover
 * feeds, official charts caching (memory + disk), and external chart track resolution for [YonsoundEngineImpl].
 */
internal class EngineCatalogCoordinator(
    private val appContext: Context,
    private val sourceProvider: MusicSourceProvider,
    private val catalogClient: YonsoundCatalogClient,
    private val smartFeed: YonsoundSmartFeed,
    private val library: YonsoundLibrary,
    private val searchHistoryStore: SearchHistoryStore,
    private val localAudioManager: LocalAudioLibraryManager,
    private val activeSession: () -> YonsoundSession?,
    private val flags: MutableStateFlow<EngineFlags>,
    private val events: MutableSharedFlow<EngineEvent>,
    private val isReleased: () -> Boolean
) {
    private var activeSearches = 0

    @Volatile
    private var cachedHomeRecs: Pair<Long, HomeRecommendations>? = null

    @Volatile
    private var cachedDiscoverFeed: Pair<Long, DiscoverFeed>? = null

    @Volatile
    private var cachedDiscoverRegionSignature: List<String> = emptyList()

    private val fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val regionChartCache = ConcurrentHashMap<String, Pair<Long, ChartPlaylist>>()
    private val catalogChartCache = ConcurrentHashMap<String, Pair<Long, ChartPlaylist>>()
    private val regionChartFlight = CatalogSingleFlight<String, ChartPlaylist>(fetchScope)
    private val discoverFeedFlight = CatalogSingleFlight<String, DiscoverFeed>(fetchScope)
    private val resolvedExternalTracks = ConcurrentHashMap<String, TrackItem>()
    private val externalChartClient = ExternalChartClient()
    private val chartsDiskCacheFile: File by lazy { File(appContext.cacheDir, "yonsound_charts_cache_v2.json") }
    private val chartsDiskLock = Any()

    @Volatile
    private var chartsDiskCacheLoaded = false

    fun release() {
        fetchScope.cancel()
    }

    fun invalidateHomeCache() {
        cachedHomeRecs = null
    }

    fun invalidateDiscoverCache() {
        cachedDiscoverFeed = null
    }

    suspend fun searchTracks(query: String, limit: Int): Result<List<TrackItem>> =
        withContext(Dispatchers.Main.immediate) {
            activeSearches++
            flags.update { it.copy(isSearching = true) }
            try {
                catalogResult("SEARCH_FAILED", "Pencarian lagu gagal") {
                    sourceProvider.searchTracks(query, limit.coerceAtLeast(0))
                }
            } finally {
                activeSearches--
                flags.update { it.copy(isSearching = activeSearches > 0 && !isReleased()) }
            }
        }

    suspend fun searchArtists(query: String, limit: Int): Result<List<ArtistItem>> =
        catalogResult("ARTIST_SEARCH_FAILED", "Pencarian artis gagal") {
            sourceProvider.searchArtists(query, limit.coerceAtLeast(0))
        }

    suspend fun searchAlbums(query: String, limit: Int): Result<List<AlbumItem>> =
        catalogResult("ALBUM_SEARCH_FAILED", "Pencarian album gagal") {
            sourceProvider.searchAlbums(query, limit.coerceAtLeast(0))
        }

    suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
            try {
                Result.success(smartFeed.fetchSearchSuggestions(query, session = activeSession()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    suspend fun getSearchTopResult(query: String): Result<SearchTopResult?> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
            try {
                Result.success(smartFeed.fetchSearchTopResult(query, session = activeSession()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    suspend fun getArtistTracks(artist: ArtistItem, limit: Int): Result<List<TrackItem>> =
        catalogResult("ARTIST_TRACKS_FAILED", "Lagu artis gagal dimuat") {
            sourceProvider.getArtistTracks(artist, limit.coerceAtLeast(0))
        }

    suspend fun getArtistProfile(artist: ArtistItem, limit: Int): Result<ArtistProfile> {
        check(!isReleased()) { "Get a new engine after release" }
        return try {
            Result.success(sourceProvider.getArtistProfile(artist, limit.coerceAtLeast(1)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
            events.tryEmit(EngineEvent.Error("ARTIST_TRACKS_FAILED", catalogMessage(error, "Profil artis gagal dimuat"), true))
            Result.failure(error)
        }
    }

    suspend fun getAlbumTracks(album: AlbumItem, limit: Int): Result<List<TrackItem>> =
        catalogResult("ALBUM_TRACKS_FAILED", "Lagu album gagal dimuat") {
            sourceProvider.getAlbumTracks(album, limit.coerceAtLeast(0))
        }

    suspend fun getRelatedTracks(trackId: String, limit: Int): Result<List<TrackItem>> =
        catalogResult("RELATED_FAILED", "Lagu terkait gagal dimuat") {
            sourceProvider.getRelatedTracks(trackId, limit.coerceAtLeast(0))
        }

    private suspend fun <T> catalogResult(
        code: String,
        message: String,
        load: suspend () -> List<T>
    ): Result<List<T>> {
        check(!isReleased()) { "Get a new engine after release" }
        return try {
            Result.success(load())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
            events.tryEmit(EngineEvent.Error(code, catalogMessage(error, message), true))
            Result.failure(error)
        }
    }

    suspend fun getHomeRecommendations(forceRefresh: Boolean): Result<HomeRecommendations> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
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
                    session = activeSession()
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

    suspend fun getDiscoverFeed(forceRefresh: Boolean): Result<DiscoverFeed> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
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
            val dedupKey = regionSignature.joinToString(",")
            try {
                val feed = discoverFeedFlight.run(key = dedupKey, forceRefresh = forceRefresh) {
                    val session = activeSession()
                    val primaryRegions = preferredRegions.take(3)
                    val primaryExploreRegion = primaryRegions.firstOrNull { it != "ZZ" } ?: "US"

                    val built = coroutineScope {
                        // ECC-2: fetch FEmusic_explore only (never FEmusic_charts) so charts are not fetched twice.
                        val regionFeedsDeferred = primaryRegions.take(2).distinct().map { region ->
                            async {
                                try {
                                    catalogClient.fetchExploreFeed(session = session, gl = region)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    DiscoverFeed()
                                }
                            }
                        }
                        val moodsDeferred = async {
                            try {
                                smartFeed.fetchMoodsAndGenres(session = session, gl = primaryExploreRegion)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                        val topChartsDeferred = primaryRegions.distinct().map { region ->
                            async {
                                try {
                                    loadRegionChartInternal(region, forceRefresh = forceRefresh, session = session)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        }

                        val regionFeeds = regionFeedsDeferred.awaitAll()
                        val moods = moodsDeferred.await()
                        val loadedTopCharts = topChartsDeferred.awaitAll().filterNotNull().associateBy { it.regionCode }

                        val nonEmptyRegionFeeds = regionFeeds.filter {
                            it.hotArtists.isNotEmpty() || it.hotSongs.isNotEmpty() || it.newReleases.isNotEmpty()
                        }
                        // Hindari panggilan FEmusic_explore ganda: hanya jalankan fallback bila region feed kosong.
                        val fallbackFeed = if (nonEmptyRegionFeeds.isEmpty()) {
                            try {
                                sourceProvider.getDiscoverFeed()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                DiscoverFeed()
                            }
                        } else {
                            DiscoverFeed()
                        }
                        val allFeeds = nonEmptyRegionFeeds.ifEmpty { listOf(fallbackFeed) }

                        val mergedArtists = interleaveDistinct(allFeeds.map { it.hotArtists }, { it.id }, limit = 16)
                        val chartTrackLists = primaryRegions.mapNotNull { code ->
                            loadedTopCharts[code]?.tracks?.takeIf { it.isNotEmpty() }
                        }
                        val mergedSongs = interleaveDistinct(
                            chartTrackLists + allFeeds.map { it.hotSongs },
                            { it.id },
                            limit = 24
                        ).map(::matchLocalTrackIfEnabled)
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
                    cachedDiscoverFeed = System.currentTimeMillis() to built
                    built
                }
                Result.success(feed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                Result.failure(error)
            }
        }

    fun getChartCatalog(): List<ChartCatalogEntry> = OfficialChartCatalog.entries

    suspend fun getChartById(chartId: String, forceRefresh: Boolean): Result<ChartPlaylist> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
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
                val session = activeSession()
                var resolvedSource = entry.source
                val tracks: List<TrackItem> = when {
                    entry.id == "trending_new_releases" -> {
                        val ytmNew = catalogClient.fetchNewReleasesSongs(session = session, gl = "US", limit = 40)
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
                        val ytmChart = loadRegionChartInternal(
                            regionCode = entry.regionCode,
                            forceRefresh = forceRefresh,
                            session = session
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

    suspend fun getRegionChart(regionCode: String, forceRefresh: Boolean): Result<ChartPlaylist> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
            ensureChartsDiskCacheLoaded()
            try {
                val chart = loadRegionChartInternal(
                    regionCode = regionCode,
                    forceRefresh = forceRefresh,
                    session = activeSession()
                )
                Result.success(chart)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error)
                Result.failure(error)
            }
        }

    suspend fun resolveExternalTrackIfNeeded(track: TrackItem): TrackItem? {
        if (!ExternalChartClient.isExternalTrackId(track.id)) return matchLocalTrackIfEnabled(track)
        resolvedExternalTracks[track.id]?.let { return matchLocalTrackIfEnabled(it) }
        return withContext(Dispatchers.IO) {
            if (localAudioManager.state.value.enabled) {
                localAudioManager.resolveLocalMatchByQuery(track.title, track.artist)?.let { localHit ->
                    // Do not cache local hits into resolvedExternalTracks so disabling local music cleanly falls back to online.
                    return@withContext localHit.copy(thumbnailUrl = localHit.thumbnailUrl ?: track.thumbnailUrl)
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

    suspend fun resolveExternalQueueIfNeeded(
        queue: List<TrackItem>,
        startIndex: Int
    ): Pair<List<TrackItem>, Int> {
        if (queue.none { ExternalChartClient.isExternalTrackId(it.id) }) {
            return queue to startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        }
        val safeStart = startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val selectedTrack = queue.getOrNull(safeStart) ?: return emptyList<TrackItem>() to 0
        val resolvedSelected = resolveExternalTrackIfNeeded(selectedTrack) ?: return emptyList<TrackItem>() to 0
        // Keep all non-external items intact and resolve a bounded window of external tracks around safeStart
        // (up to 3 preceding + 12 upcoming) so Previous/Next and mixed playlists are not truncated.
        val externalIndicesToResolve = buildSet {
            var before = 0
            for (idx in safeStart - 1 downTo 0) {
                if (ExternalChartClient.isExternalTrackId(queue[idx].id)) {
                    add(idx)
                    if (++before >= 3) break
                }
            }
            var after = 0
            for (idx in safeStart + 1 until queue.size) {
                if (ExternalChartClient.isExternalTrackId(queue[idx].id)) {
                    add(idx)
                    if (++after >= 12) break
                }
            }
        }
        val semaphore = Semaphore(4)
        val resolvedByIndex = coroutineScope {
            externalIndicesToResolve.map { idx ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        idx to resolveExternalTrackIfNeeded(queue[idx])
                    }
                }
            }.awaitAll().toMap()
        }
        val finalQueue = ArrayList<TrackItem>(queue.size)
        val seenIds = HashSet<String>()
        var resolvedStartIndex = 0
        for (idx in queue.indices) {
            val item = when {
                idx == safeStart -> resolvedSelected
                !ExternalChartClient.isExternalTrackId(queue[idx].id) -> matchLocalTrackIfEnabled(queue[idx])
                else -> resolvedByIndex[idx]
            } ?: continue
            if (idx == safeStart) {
                val existingIdx = finalQueue.indexOfFirst { it.id == item.id }
                if (existingIdx >= 0) {
                    resolvedStartIndex = existingIdx
                } else {
                    seenIds.add(item.id)
                    resolvedStartIndex = finalQueue.size
                    finalQueue.add(item)
                }
            } else if (seenIds.add(item.id)) {
                finalQueue.add(item)
            }
        }
        return finalQueue to resolvedStartIndex
    }

    private suspend fun loadRegionChartInternal(
        regionCode: String,
        forceRefresh: Boolean,
        session: YonsoundSession?
    ): ChartPlaylist {
        val code = YonsoundCatalogClient.normalizeChartRegion(regionCode)
        val now = System.currentTimeMillis()
        val cached = regionChartCache[code]
        if (!forceRefresh && cached != null && (now - cached.first) < CHARTS_CACHE_TTL_MS && cached.second.tracks.isNotEmpty()) {
            return cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled))
        }
        val shared = regionChartFlight.run(key = code, forceRefresh = forceRefresh) {
            val fetched = catalogClient.fetchRegionChart(regionCode = code, session = session)
            val matched = fetched.copy(tracks = fetched.tracks.map(::matchLocalTrackIfEnabled))
            val fetchedAt = System.currentTimeMillis()
            if (matched.tracks.isNotEmpty()) {
                regionChartCache[code] = fetchedAt to matched
                OfficialChartCatalog.findCountryEntry(code)?.let { entry ->
                    catalogChartCache[entry.id] = fetchedAt to matched.copy(
                        id = entry.id,
                        title = entry.title,
                        subtitle = entry.subtitle,
                        category = entry.category,
                        source = ChartSource.YOUTUBE_MUSIC
                    )
                }
                persistChartsDiskCache()
                matched
            } else if (cached != null && cached.second.tracks.isNotEmpty()) {
                cached.second.copy(tracks = cached.second.tracks.map(::matchLocalTrackIfEnabled))
            } else {
                matched
            }
        }
        return shared.copy(tracks = shared.tracks.map(::matchLocalTrackIfEnabled))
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
        synchronized(chartsDiskLock) {
            if (chartsDiskCacheLoaded) return
            val file = chartsDiskCacheFile
            if (!file.exists()) {
                chartsDiskCacheLoaded = true
                return
            }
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
            chartsDiskCacheLoaded = true
        }
    }

    private fun persistChartsDiskCache() {
        synchronized(chartsDiskLock) {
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
    }

    private companion object {
        const val HOME_CACHE_TTL_MS = 10L * 60L * 1000L
        const val CHARTS_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    }
}

/**
 * Cancellation-safe single-flight deduplicator (ECC-1).
 * Runs each shared fetch on [scope] (decoupled from individual callers) so cancelling one caller
 * never aborts in-flight work awaited by other callers, and CancellationException is never swallowed.
 */
internal class CatalogSingleFlight<K : Any, V>(
    private val scope: CoroutineScope
) {
    private val inFlight = ConcurrentHashMap<K, CompletableDeferred<V>>()

    suspend fun run(
        key: K,
        forceRefresh: Boolean = false,
        block: suspend () -> V
    ): V {
        if (forceRefresh) {
            return block()
        }
        inFlight[key]?.let { existing ->
            return existing.await()
        }
        val created = CompletableDeferred<V>()
        val existing = inFlight.putIfAbsent(key, created)
        if (existing != null) {
            return existing.await()
        }
        scope.launch {
            try {
                created.complete(block())
            } catch (cancelled: CancellationException) {
                created.completeExceptionally(cancelled)
                throw cancelled
            } catch (error: Throwable) {
                created.completeExceptionally(error)
            } finally {
                inFlight.remove(key, created)
            }
        }
        return created.await()
    }
}
