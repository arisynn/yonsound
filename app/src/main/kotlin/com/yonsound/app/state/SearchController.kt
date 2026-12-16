package com.yonsound.app.state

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

/** One query in memory. Completed sections can be reused when switching filters, not across queries. */
internal class SearchController(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    private val onRefreshDiscoverAfterSubmit: () -> Unit
) {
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

    // Main-scope bookkeeping. ALL is the top-result request, needed only in the overview.
    private val jobs = mutableMapOf<SearchTab, Job>()
    private val completed = mutableSetOf<SearchTab>()
    private val started = mutableSetOf<SearchTab>()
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
        requestVisible(debounce = false, retry = true)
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
        _results.value = CatalogState(loading = query.isNotEmpty())
        _topResult.value = null
        _localFuzzyTracks.value = emptyList()
        if (query.isEmpty()) {
            _searchTab.value = SearchTab.ALL
            return
        }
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
            delay(180)
            val suggestions = safeRequest { engine.getSearchSuggestions(query) }.getOrDefault(emptyList())
            ensureActive()
            if (_query.value.trim() == query) _searchSuggestions.value = suggestions
        }
    }

    private fun requestVisible(debounce: Boolean, retry: Boolean = false) {
        val text = _query.value.trim()
        if (text.isEmpty()) return
        val token = generation
        val tab = _searchTab.value
        val visible = if (tab == SearchTab.ALL) SearchTab.entries else listOf(tab)
        for (section in jobs.keys.toList()) {
            // Keep relevant in-flight calls, but skip a pending debounce on submit or a direct tap.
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
            if (_topResult.value == null) completed -= SearchTab.ALL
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
                    delay(320)
                    if (section == SearchTab.ALBUMS || section == SearchTab.ARTISTS) delay(160)
                }
                started += section
                try {
                    when (section) {
                        SearchTab.ALL -> {
                            val result = safeRequest { engine.getSearchTopResult(text) }
                            ensureActive()
                            if (token == generation) _topResult.value = result.getOrNull()
                        }
                        SearchTab.SONGS -> {
                            val result = safeRequest { engine.searchTracks(text, limit = 40) }
                            ensureActive()
                            if (token == generation) _results.value = _results.value.copy(
                                tracks = result.getOrDefault(emptyList()).distinctBy { it.id },
                                error = if (result.isFailure) "Gagal mencari lagu." else null
                            )
                        }
                        SearchTab.ARTISTS -> {
                            val result = safeRequest { engine.searchArtists(text, limit = 16) }
                            ensureActive()
                            if (token == generation) _results.value = _results.value.copy(
                                artists = result.getOrDefault(emptyList()).distinctBy { it.id },
                                artistSearchFailed = result.isFailure
                            )
                        }
                        SearchTab.ALBUMS -> {
                            val result = safeRequest { engine.searchAlbums(text, limit = 16) }
                            ensureActive()
                            if (token == generation) _results.value = _results.value.copy(
                                albums = result.getOrDefault(emptyList()).distinctBy { it.id },
                                albumSearchFailed = result.isFailure
                            )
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

    private suspend fun <T> safeRequest(block: suspend () -> Result<T>): Result<T> =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
}
