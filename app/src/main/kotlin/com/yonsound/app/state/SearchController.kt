package com.yonsound.app.state

import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages debounced multi-tab catalog search, live autocomplete suggestions,
 * offline local fuzzy matches, and search history actions for [PlayerViewModel].
 */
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

    private var searchJob: Job? = null
    private var suggestionJob: Job? = null
    private var searchGeneration = 0L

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
            onRefreshDiscoverAfterSubmit()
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

    fun retrySearch() = startSearch(_query.value.trim(), debounce = false)

    private fun refreshSuggestions(query: String) {
        suggestionJob?.cancel()
        if (query.length < 2) {
            _searchSuggestions.value = emptyList()
            return
        }
        suggestionJob = scope.launch {
            delay(180)
            val suggestions = engine.getSearchSuggestions(query).getOrDefault(emptyList())
            ensureActive()
            if (_query.value.trim() == query) {
                _searchSuggestions.value = suggestions
            }
        }
    }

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
        searchJob = scope.launch {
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
}
