package com.yonsound.app.state

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val SEARCH_DEBOUNCE_MS = 500L
private const val SUGGESTION_DEBOUNCE_MS = 250L
private const val QUERY_CACHE_MAX_ENTRIES = 12
private const val QUERY_CACHE_TTL_MS = 3 * 60_000L

/**
 * Manages search queries with 500 ms debounce, active-tab-first lazy fetching
 * (no 5-way parallel fan-out), and a short in-memory LRU cache across tabs and recent queries.
 */
internal class SearchController(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    private val onRefreshDiscoverAfterSubmit: () -> Unit,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private data class CachedQueryEntry(
        var updatedAtMs: Long,
        var tracks: List<TrackItem>? = null,
        var artists: List<ArtistItem>? = null,
        var albums: List<AlbumItem>? = null,
        var topResult: SearchTopResult? = null,
        var topResultLoaded: Boolean = false
    )

    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    private val _searchTab = MutableStateFlow(SearchTab.ALL)
    val searchTab = _searchTab.asStateFlow()
    private val _results = MutableStateFlow(CatalogState())
    val results = _results.asStateFlow()
    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions = _searchSuggestions.asStateFlow()
    private val _topResult = MutableStateFlow<SearchTopResult?>(null)
    val topResult = _topResult.asStateFlow()
    private val _localFuzzyTracks = MutableStateFlow<List<TrackItem>>(emptyList())
    val localFuzzyTracks = _localFuzzyTracks.asStateFlow()

    // Main-scope bookkeeping. Only the active tab is fetched; other tabs load lazily on switch.
    private val jobs = mutableMapOf<SearchTab, Job>()
    private val completed = mutableSetOf<SearchTab>()
    private val started = mutableSetOf<SearchTab>()
    private val queryCache = LinkedHashMap<String, CachedQueryEntry>(QUERY_CACHE_MAX_ENTRIES + 1, 0.75f, true)
    private var localJob: Job? = null
    private var suggestionJob: Job? = null
    private var generation = 0L

    fun selectSearchTab(tab: SearchTab) {
        if (_searchTab.value == tab || _query.value.isBlank()) return
        _searchTab.value = tab
        refreshSuggestions("")
        requestVisible(debounce = false)
    }

    fun changeQuery(value: String) {
        val changed = value.trim() != _query.value.trim()
        _query.value = value
        if (!changed) return
        resetQuery(value.trim())
        refreshSuggestions(value.trim())
        requestVisible(debounce = true)
    }

    fun submitSearch(query: String) {
        val clean = query.trim()
        val changed = clean != _query.value.trim()
        _query.value = clean
        refreshSuggestions("")
        if (changed || clean.isEmpty()) resetQuery(clean)
        if (clean.isEmpty()) return
        engine.recordSearchQuery(clean)
        requestVisible(debounce = false, retry = true, includeTopResult = _searchTab.value == SearchTab.ALL)
        onRefreshDiscoverAfterSubmit()
    }

    fun removeSearchHistoryItem(query: String) = engine.removeSearchHistoryItem(query)
    fun clearSearchHistory() = engine.clearSearchHistory()
    fun retrySearch() = requestVisible(debounce = false, retry = true)

    private fun resetQuery(query: String) {
        val token = ++generation
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        started.clear()
        completed.clear()
        localJob?.cancel()
        if (query.isEmpty()) {
            _results.value = CatalogState(loading = false)
            _topResult.value = null
            _localFuzzyTracks.value = emptyList()
            _searchTab.value = SearchTab.ALL
            return
        }

        val cached = getFreshCacheEntry(query)
        if (cached != null) {
            if (cached.tracks != null) completed += SearchTab.SONGS
            if (cached.artists != null) completed += SearchTab.ARTISTS
            if (cached.albums != null) completed += SearchTab.ALBUMS
            if (cached.topResultLoaded) completed += SearchTab.ALL
            _results.value = CatalogState(
                loading = false,
                tracks = cached.tracks.orEmpty(),
                artists = cached.artists.orEmpty(),
                albums = cached.albums.orEmpty()
            )
            _topResult.value = cached.topResult
        } else {
            _results.value = CatalogState(loading = true)
            _topResult.value = null
        }

        _localFuzzyTracks.value = emptyList()
        localJob = scope.launch {
            val matches = withContext(Dispatchers.Default) { engine.searchLocalLibrary(query, limit = 10) }
            ensureActive()
            if (token == generation) _localFuzzyTracks.value = matches.distinctBy { it.id }
        }
    }

    private fun refreshSuggestions(query: String) {
        suggestionJob?.cancel()
        _searchSuggestions.value = emptyList()
        if (query.length < 2) return
        suggestionJob = scope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            val suggestions = safeRequest { engine.getSearchSuggestions(query) }.getOrDefault(emptyList())
            ensureActive()
            if (_query.value.trim() == query) _searchSuggestions.value = suggestions
        }
    }

    private fun requestVisible(
        debounce: Boolean,
        retry: Boolean = false,
        includeTopResult: Boolean = false
    ) {
        val text = _query.value.trim()
        if (text.isEmpty()) return
        val token = generation
        val tab = _searchTab.value
        val visible = when (tab) {
            SearchTab.ALL -> if (includeTopResult) listOf(SearchTab.SONGS, SearchTab.ALL) else listOf(SearchTab.SONGS)
            SearchTab.SONGS -> listOf(SearchTab.SONGS)
            SearchTab.ARTISTS -> listOf(SearchTab.ARTISTS)
            SearchTab.ALBUMS -> listOf(SearchTab.ALBUMS)
        }
        for (section in jobs.keys.toList()) {
            // Keep relevant in-flight calls, but cancel non-visible tabs or pending debounce on direct submit/tap.
            if (section !in visible || (!debounce && section !in started)) {
                jobs.remove(section)?.cancel()
                started -= section
            }
        }
        val state = _results.value
        if (retry) {
            if (state.error != null) completed -= SearchTab.SONGS
            if (state.albumSearchFailed) completed -= SearchTab.ALBUMS
            if (state.artistSearchFailed) completed -= SearchTab.ARTISTS
            if (_topResult.value == null && SearchTab.ALL in visible) completed -= SearchTab.ALL
        }
        val pending = visible.filter { it !in completed && it !in jobs }
        _results.value = state.copy(
            loading = pending.isNotEmpty() || jobs.isNotEmpty(),
            error = if (SearchTab.SONGS in pending) null else state.error,
            artistSearchFailed = state.artistSearchFailed && SearchTab.ARTISTS !in pending,
            albumSearchFailed = state.albumSearchFailed && SearchTab.ALBUMS !in pending
        )
        // Install all handles before starting: a cache hit may complete synchronously on Main.immediate.
        val scheduled = pending.map { section ->
            scope.launch(start = CoroutineStart.LAZY) {
                if (debounce) {
                    delay(SEARCH_DEBOUNCE_MS)
                }
                started += section
                try {
                    when (section) {
                        SearchTab.ALL -> {
                            val result = safeRequest { engine.getSearchTopResult(text) }
                            ensureActive()
                            if (token == generation) {
                                val top = result.getOrNull()
                                _topResult.value = top
                                if (result.isSuccess) {
                                    updateCacheEntry(text) {
                                        topResult = top
                                        topResultLoaded = true
                                    }
                                }
                            }
                        }
                        SearchTab.SONGS -> {
                            val result = safeRequest { engine.searchTracks(text, limit = 40) }
                            ensureActive()
                            if (token == generation) {
                                val distinctTracks = result.getOrDefault(emptyList()).distinctBy { it.id }
                                _results.value = _results.value.copy(
                                    tracks = distinctTracks,
                                    error = if (result.isFailure) "Gagal mencari lagu." else null
                                )
                                if (result.isSuccess) {
                                    updateCacheEntry(text) { tracks = distinctTracks }
                                }
                            }
                        }
                        SearchTab.ARTISTS -> {
                            val result = safeRequest { engine.searchArtists(text, limit = 16) }
                            ensureActive()
                            if (token == generation) {
                                val distinctArtists = result.getOrDefault(emptyList()).distinctBy { it.id }
                                _results.value = _results.value.copy(
                                    artists = distinctArtists,
                                    artistSearchFailed = result.isFailure
                                )
                                if (result.isSuccess) {
                                    updateCacheEntry(text) { artists = distinctArtists }
                                }
                            }
                        }
                        SearchTab.ALBUMS -> {
                            val result = safeRequest { engine.searchAlbums(text, limit = 16) }
                            ensureActive()
                            if (token == generation) {
                                val distinctAlbums = result.getOrDefault(emptyList()).distinctBy { it.id }
                                _results.value = _results.value.copy(
                                    albums = distinctAlbums,
                                    albumSearchFailed = result.isFailure
                                )
                                if (result.isSuccess) {
                                    updateCacheEntry(text) { albums = distinctAlbums }
                                }
                            }
                        }
                    }
                    completed += section
                } finally {
                    if (jobs[section] === coroutineContext[Job]) {
                        jobs.remove(section)
                        started -= section
                        _results.value = _results.value.copy(loading = jobs.isNotEmpty())
                    }
                }
            }.also { jobs[section] = it }
        }
        scheduled.forEach { it.start() }
    }

    private fun cacheKey(rawQuery: String): String = rawQuery.trim().lowercase(Locale.ROOT)

    private fun getFreshCacheEntry(rawQuery: String): CachedQueryEntry? {
        val key = cacheKey(rawQuery)
        val entry = queryCache[key] ?: return null
        if (clockMs() - entry.updatedAtMs > QUERY_CACHE_TTL_MS) {
            queryCache.remove(key)
            return null
        }
        return entry
    }

    private fun updateCacheEntry(rawQuery: String, mutate: CachedQueryEntry.() -> Unit) {
        val key = cacheKey(rawQuery)
        val now = clockMs()
        val entry = queryCache.getOrPut(key) { CachedQueryEntry(updatedAtMs = now) }
        entry.updatedAtMs = now
        entry.mutate()
        while (queryCache.size > QUERY_CACHE_MAX_ENTRIES) {
            val eldestKey = queryCache.entries.firstOrNull()?.key ?: break
            queryCache.remove(eldestKey)
        }
    }

    private suspend fun <T> safeRequest(block: suspend () -> Result<T>): Result<T> =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
}
