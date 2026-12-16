package com.yonsound.app.ui.search

import com.yonsound.app.state.CatalogState
import com.yonsound.app.state.SearchTab
import com.yonsound.app.ui.components.AlbumCardItem
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.PagerDotIndicator
import com.yonsound.app.ui.components.PlaylistAddModeHeader
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.SmartMixCard
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.ExploreLoadingSkeleton
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem

internal fun SearchTab.localizedLabel(strings: YonsoundStrings): String = when (this) {
    SearchTab.ALL -> strings.t("Semua", "All")
    SearchTab.SONGS -> strings.songs
    SearchTab.ALBUMS -> strings.albums
    SearchTab.ARTISTS -> strings.artists
}

internal enum class SearchSortOption {
    RELEVANCE,
    TITLE,
    ARTIST,
    DURATION;

    fun localizedLabel(strings: YonsoundStrings): String = when (this) {
        RELEVANCE -> strings.t("Relevan", "Relevant")
        TITLE -> strings.sortTitle
        ARTIST -> strings.sortArtist
        DURATION -> strings.sortDuration
    }
}


/**
 * Standalone Tab 3 — `Cari` (Point 8):
 * - Uniform ~12% portrait header ("Cari") + full CircleShape capsule Search Bar
 * - Empty state: Hot / Trending discovery showcase (Artis Populer, Lagu Populer 4-per-page HorizontalPager,
 *   Rilisan Baru & Mix Populer, Album Populer)
 * - Typing state: sticky filters and virtualized rows in SearchResultList.
 */
@Composable
internal fun SearchDiscoverScreen(
    query: String,
    artistShortcuts: List<String>,
    searchPicks: List<TrackItem>,
    searchTab: SearchTab,
    results: CatalogState,
    discoverFeed: DiscoverFeed,
    discoverLoading: Boolean,
    layout: YonsoundLayoutSpec,
    listState: LazyListState,
    discoverState: LazyListState,
    activeTrackId: String?,
    likedIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onSelectSearchTab: (SearchTab) -> Unit,
    onRetrySearch: () -> Unit,
    onRefreshDiscover: () -> Unit,
    onOpenArtist: (ArtistItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onPlayMix: (SmartMix) -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    searchSuggestions: List<String> = emptyList(),
    searchHistory: List<String> = emptyList(),
    topResult: SearchTopResult? = null,
    localFuzzyTracks: List<TrackItem> = emptyList(),
    onSubmitSearch: (String) -> Unit = onQueryChange,
    onSelectSuggestion: (String) -> Unit = onQueryChange,
    onRemoveSearchHistory: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    chartCatalog: List<ChartCatalogEntry> = emptyList(),
    loadedCharts: Map<String, ChartPlaylist> = emptyMap(),
    loadingChartId: String? = null,
    onSelectChart: (String) -> Unit = {},
    onOpenChartDetail: (ChartPlaylist) -> Unit = {},
    onPlayChartTrack: (TrackItem, ChartPlaylist) -> Unit = { track, chart -> onPlayTrack(track, chart.tracks) },
    onTrackInfo: ((TrackItem) -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val palette = rememberGlassPalette()
    var collapsed by rememberSaveable { mutableFloatStateOf(if (query.isBlank()) 0f else 1f) }
    var searchFocused by remember { mutableStateOf(false) }
    var suggestionsDismissed by remember { mutableStateOf(false) }
    var searchSort by rememberSaveable { mutableStateOf(SearchSortOption.RELEVANCE) }
    var previousSort by rememberSaveable { mutableStateOf(searchSort) }
    LaunchedEffect(searchSort) {
        if (previousSort != searchSort) {
            previousSort = searchSort
            if (query.isNotBlank()) listState.scrollToItem(0)
        }
    }
    var localInfoTrack by remember { mutableStateOf<TrackItem?>(null) }
    val handleTrackInfo: (TrackItem) -> Unit = { track ->
        if (onTrackInfo != null) onTrackInfo(track) else localInfoTrack = track
    }
    val isSearchingMode = query.isNotBlank()
    val trimmedQuery = query.trim()

    var selectedChartCategory by rememberSaveable { mutableStateOf(ChartCategory.GLOBAL) }
    val categoryCharts = remember(chartCatalog, selectedChartCategory) {
        chartCatalog.filter { it.category == selectedChartCategory }
    }
    var selectedChartId by rememberSaveable {
        mutableStateOf(chartCatalog.firstOrNull()?.id ?: "ytm_global")
    }
    LaunchedEffect(selectedChartCategory, categoryCharts) {
        if (categoryCharts.isNotEmpty() && categoryCharts.none { it.id == selectedChartId }) {
            selectedChartId = categoryCharts.first().id
        }
    }
    LaunchedEffect(selectedChartId, isSearchingMode) {
        if (!isSearchingMode && selectedChartId.isNotBlank()) {
            onSelectChart(selectedChartId)
        }
    }

    val sortedResultTracks = remember(results.tracks, searchSort, trimmedQuery, likedIds) {
        when (searchSort) {
            SearchSortOption.RELEVANCE -> results.tracks.sortedBy { track ->
                // Preserve provider order outside exact-title matches; use a like only to break ties.
                when {
                    !track.title.equals(trimmedQuery, ignoreCase = true) -> 2
                    track.id in likedIds -> 0
                    else -> 1
                }
            }
            SearchSortOption.TITLE -> results.tracks.sortedBy { it.title.lowercase() }
            SearchSortOption.ARTIST -> results.tracks.sortedWith(
                compareBy<TrackItem> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            SearchSortOption.DURATION -> results.tracks.sortedByDescending { it.durationMs }
        }
    }
    val sortedResultAlbums = remember(results.albums, searchSort) {
        when (searchSort) {
            SearchSortOption.TITLE -> results.albums.sortedBy { it.title.lowercase() }
            SearchSortOption.ARTIST -> results.albums.sortedWith(
                compareBy<AlbumItem> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            else -> results.albums
        }
    }
    val sortedResultArtists = remember(results.artists, searchSort) {
        when (searchSort) {
            SearchSortOption.TITLE, SearchSortOption.ARTIST -> results.artists.sortedBy { it.name.lowercase() }
            else -> results.artists
        }
    }

    val matchingHistory = remember(searchHistory, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            searchHistory.take(6)
        } else {
            searchHistory
                .filter { it.contains(trimmedQuery, ignoreCase = true) }
                .take(3)
        }
    }
    val filteredSuggestions = remember(searchSuggestions, matchingHistory, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            val historyLower = matchingHistory.mapTo(HashSet()) { it.lowercase() }
            searchSuggestions
                .filter { s ->
                    s.isNotBlank() &&
                        s.lowercase() !in historyLower &&
                        !s.equals(trimmedQuery, ignoreCase = true)
                }
                .take((6 - matchingHistory.size).coerceAtLeast(0))
        }
    }
    val showAutocompleteCard = searchFocused &&
        !suggestionsDismissed &&
        (matchingHistory.isNotEmpty() || filteredSuggestions.isNotEmpty())

    val addMode = LocalPlaylistAddMode.current

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        AnimatedContent(
            targetState = addMode.isActive,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "search_header_add_mode"
        ) { inAddMode ->
            if (inAddMode) {
                PlaylistAddModeHeader(
                    playlistName = addMode.activePlaylistName,
                    trackCount = addMode.trackCount,
                    onDone = addMode.onDone
                )
            } else {
                // Header "Cari" + Refresh button in discovery mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.search,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isSearchingMode) {
                        val refreshInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onRefreshDiscover,
                            interactionSource = refreshInteraction,
                            enabled = !discoverLoading,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.89f,
                            modifier = Modifier.size(48.dp)
                        ) {
                            if (discoverLoading) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Refresh,
                                    interactionSource = refreshInteraction,
                                    contentDescription = strings.refresh,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Full CircleShape Capsule Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp)
                .height(48.dp)
                .liquidGlass(shape = CircleShape, emphasized = true, borderWidth = 1.dp)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.Search,
                active = searchFocused || isSearchingMode,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = strings.searchHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { next ->
                        suggestionsDismissed = false
                        onQueryChange(next)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        suggestionsDismissed = true
                        focusManager.clearFocus()
                        keyboard?.hide()
                        if (query.isNotBlank()) {
                            onSubmitSearch(query.trim())
                        }
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            searchFocused = focusState.isFocused
                            if (focusState.isFocused) {
                                collapsed = 1f
                                suggestionsDismissed = false
                            }
                        }
                )
            }
            AnimatedVisibility(
                visible = results.loading && isSearchingMode,
                enter = scaleIn(tween(160), initialScale = 0.7f) + fadeIn(tween(160)),
                exit = scaleOut(tween(120), targetScale = 0.7f) + fadeOut(tween(120))
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = scaleIn(tween(160), initialScale = 0.75f) + fadeIn(tween(160)),
                exit = scaleOut(tween(120), targetScale = 0.75f) + fadeOut(tween(120))
            ) {
                val clearInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        suggestionsDismissed = false
                        onQueryChange("")
                    },
                    interactionSource = clearInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .pressBounceScale(clearInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Close,
                        interactionSource = clearInteraction,
                        contentDescription = strings.clear,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Solid Pastel Blue Mist Autocomplete & Search History Card
        AnimatedVisibility(
            visible = showAutocompleteCard,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(110)) + shrinkVertically(tween(140))
        ) {
            SearchAutocompleteCard(
                isEmptyQuery = trimmedQuery.isEmpty(),
                historyItems = matchingHistory,
                suggestionItems = filteredSuggestions,
                onSelect = { selected ->
                    suggestionsDismissed = true
                    focusManager.clearFocus()
                    keyboard?.hide()
                    onSelectSuggestion(selected)
                },
                onRemoveHistory = onRemoveSearchHistory,
                onClearHistory = onClearSearchHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(6.dp))

        AnimatedContent(
            targetState = isSearchingMode,
            transitionSpec = { YonsoundMotion.contentStateTransition() },
            modifier = Modifier.weight(1f),
            label = "search_discover_mode"
        ) { searching ->
            if (!searching) {
                // =============================================================
                // EMPTY MODE: HOT / TRENDING DISCOVERY SHOWCASE
                // =============================================================
                val hasDiscoverContent = searchPicks.isNotEmpty() ||
                    chartCatalog.isNotEmpty() ||
                    discoverFeed.globalCharts.isNotEmpty() ||
                    discoverFeed.hotArtists.isNotEmpty() ||
                    discoverFeed.hotSongs.isNotEmpty() ||
                    discoverFeed.hotAlbums.isNotEmpty() ||
                    discoverFeed.hotMixes.isNotEmpty() ||
                    discoverFeed.newReleases.isNotEmpty() ||
                    discoverFeed.moodsAndGenres.isNotEmpty()

                LazyColumn(
                    state = discoverState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (artistShortcuts.isNotEmpty()) {
                        item(key = "discover_personal") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = strings.t("Artis pilihanmu", "Your artists"),
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(artistShortcuts, key = { it }) { name ->
                                        androidx.compose.material3.FilledTonalButton(
                                            onClick = {
                                                suggestionsDismissed = true
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                                onSelectSuggestion(name)
                                            },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(YonsoundIcons.Search, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!hasDiscoverContent && discoverLoading) {
                        item(key = "discover_loading_skel") {
                            ExploreLoadingSkeleton(compactLayout = layout.isCompactHeight)
                        }
                    } else {
                        if (!hasDiscoverContent) {
                            item(key = "discover_empty") {
                                CatalogMessage(strings.t("Belum ada pilihan. Cari lagu atau coba lagi.",
                                    "No picks yet. Search for a song or try again."), onRefreshDiscover)
                            }
                        }
                        // Compact Mood & Genre quick discovery chips
                        if (discoverFeed.moodsAndGenres.isNotEmpty()) {
                            item(key = "discover_moods_genres") {
                                MoodGenreChipRow(
                                    chips = discoverFeed.moodsAndGenres,
                                    palette = palette,
                                    onSelectChip = { chip ->
                                        suggestionsDismissed = true
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                        onSelectSuggestion(chip.query?.takeIf { it.isNotBlank() } ?: chip.title)
                                    }
                                )
                            }
                        }

                        // This is a view on the catalog, not a change to any official chart.
                        if (searchPicks.isNotEmpty() || discoverFeed.hotSongs.isNotEmpty()) {
                            item(key = "hot_songs_pager_section") {
                                var preferPopular by rememberSaveable { mutableStateOf(false) }
                                val canChoose = searchPicks.isNotEmpty() && discoverFeed.hotSongs.isNotEmpty()
                                val personal = searchPicks.isNotEmpty() && (!preferPopular || !canChoose)
                                val queue = if (personal) searchPicks else discoverFeed.hotSongs
                                val pages = remember(queue) { queue.take(16).chunked(4) }
                                val label = strings.t("Untukmu", "For you")
                                val popular = strings.t("Populer", "Popular")
                                val pagerState = rememberPagerState(pageCount = { pages.size })
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (canChoose) {
                                        com.yonsound.app.ui.components.SegmentedOptionBar(
                                            options = listOf(false to label, true to popular),
                                            selected = preferPopular,
                                            onSelect = { preferPopular = it },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        Text(if (personal) label else popular,
                                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                    LaunchedEffect(personal) { pagerState.scrollToPage(0) }
                                    HorizontalPager(
                                        state = pagerState,
                                        pageSpacing = 12.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { pageIdx ->
                                        val pageSongs = pages.getOrNull(pageIdx).orEmpty()
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                                        ) {
                                            pageSongs.forEachIndexed { localIdx, track ->
                                                GroupedTrackRow(
                                                    useSearchCover = true,
                                                    track = track,
                                                    isPlaying = track.id == activeTrackId,
                                                    isLiked = track.id in likedIds,
                                                    onClick = { onPlayTrack(track, queue) },
                                                    onToggleLike = { onToggleLike(track) },
                                                    onAddToQueue = { onAddToQueue(track) },
                                                    onPlayNext = { onPlayNext(track) },
                                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                                    onTrackInfo = { handleTrackInfo(track) }
                                                )
                                                if (localIdx < pageSongs.lastIndex) {
                                                    HorizontalDivider(
                                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                                        modifier = Modifier.padding(horizontal = 12.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (pages.size > 1) {
                                        PagerDotIndicator(
                                            pageCount = pages.size,
                                            currentPage = pagerState.currentPage,
                                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // 0. Official Multi-Category Music Charts (Global · Country · Genre · Trending)
                        if (chartCatalog.isNotEmpty()) {
                            item(key = "discover_global_charts") {
                                GlobalChartsShowcaseSection(
                                    catalog = chartCatalog,
                                    selectedCategory = selectedChartCategory,
                                    selectedChartId = selectedChartId,
                                    loadedCharts = loadedCharts,
                                    loadingChartId = loadingChartId,
                                    activeTrackId = activeTrackId,
                                    likedIds = likedIds,
                                    palette = palette,
                                    onSelectCategory = { cat ->
                                        selectedChartCategory = cat
                                        val firstInCat = chartCatalog.firstOrNull { it.category == cat }
                                        if (firstInCat != null) {
                                            selectedChartId = firstInCat.id
                                        }
                                    },
                                    onSelectChart = { chartId ->
                                        if (chartId == selectedChartId) onSelectChart(chartId)
                                        else selectedChartId = chartId
                                    },
                                    onOpenChartDetail = onOpenChartDetail,
                                    onPlayChartTrack = onPlayChartTrack,
                                    onToggleLike = onToggleLike,
                                    onAddToQueue = onAddToQueue,
                                    onPlayNext = onPlayNext,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onTrackInfo = handleTrackInfo
                                )
                            }
                        }

                        // 1. Popular Artists (clean circular portraits)
                        if (discoverFeed.hotArtists.isNotEmpty()) {
                            item(key = "hot_artists_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.t("Artis populer", "Popular artists"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(vertical = 2.dp)
                                    ) {
                                        items(discoverFeed.hotArtists, key = { "hot_art_${it.id}" }) { artist ->
                                            Column(
                                                modifier = Modifier
                                                    .width(72.dp)
                                                    .pressBounceClickable(pressedScale = 0.92f, hapticOnTap = true) {
                                                        onOpenArtist(artist)
                                                    },
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(64.dp)
                                                        .border(1.4.dp, palette.borderColor, CircleShape)
                                                        .padding(3.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            Brush.radialGradient(
                                                                listOf(
                                                                    MaterialTheme.colorScheme.primaryContainer,
                                                                    MaterialTheme.colorScheme.surfaceVariant
                                                                )
                                                            )
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = artist.name.firstOrNull()?.uppercase() ?: "?",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    if (!artist.thumbnailUrl.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = searchCover(artist.thumbnailUrl, 58.dp),
                                                            contentDescription = artist.name,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = artist.name,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. New Releases & Mixes
                        if (discoverFeed.hotMixes.isNotEmpty() || discoverFeed.newReleases.isNotEmpty()) {
                            item(key = "hot_mixes_releases_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.t("Rilisan & mix", "Releases & mixes"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val cardWidth = if (layout.isExpandedWidth) 150.dp else (maxWidth * 0.42f).coerceIn(126.dp, 162.dp)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(discoverFeed.hotMixes, key = { "hot_mix_${it.id}" }) { mix ->
                                                SmartMixCard(
                                                    mix = mix,
                                                    onClick = { onPlayMix(mix) },
                                                    modifier = Modifier.width(cardWidth),
                                                    compact = layout.isCompactHeight
                                                )
                                            }
                                            items(discoverFeed.newReleases, key = { "new_rel_${it.id}" }) { alb ->
                                                AlbumCardItem(
                                                    useSearchCover = true,
                                                    album = alb,
                                                    onClick = { onOpenAlbum(alb) },
                                                    modifier = Modifier.width(cardWidth)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Popular Albums
                        if (discoverFeed.hotAlbums.isNotEmpty()) {
                            item(key = "hot_albums_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.t("Album populer", "Popular albums"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val albWidth = if (layout.isExpandedWidth) 144.dp else (maxWidth * 0.39f).coerceIn(124.dp, 152.dp)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(discoverFeed.hotAlbums, key = { "hot_alb_${it.id}" }) { album ->
                                                AlbumCardItem(
                                                    useSearchCover = true,
                                                    album = album,
                                                    onClick = { onOpenAlbum(album) },
                                                    modifier = Modifier.width(albWidth)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                fun finishTyping() {
                    suggestionsDismissed = true
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
                SearchResultList(
                    state = listState,
                    layout = layout,
                    tab = searchTab,
                    sort = searchSort,
                    results = results,
                    top = topResult,
                    local = localFuzzyTracks,
                    tracks = sortedResultTracks,
                    artists = sortedResultArtists,
                    albums = sortedResultAlbums,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    onSelect = { finishTyping(); onSelectSearchTab(it) },
                    onSort = { searchSort = it },
                    onRetry = onRetrySearch,
                    onPlay = { track, queue -> finishTyping(); onPlayTrack(track, queue) },
                    onOpenArtist = { finishTyping(); onOpenArtist(it) },
                    onOpenAlbum = { finishTyping(); onOpenAlbum(it) },
                    onToggleLike = onToggleLike,
                    onAddToQueue = onAddToQueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onTrackInfo = handleTrackInfo
                )
            }
        }
    }

    localInfoTrack?.let { infoTrack ->
        TrackInfoSheet(
            track = infoTrack,
            onDismiss = { localInfoTrack = null }
        )
    }
}


@Composable
internal fun SearchSortChip(
    selected: SearchSortOption,
    onSelect: (SearchSortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    var expanded by remember { mutableStateOf(false) }
    val isActive = selected != SearchSortOption.RELEVANCE

    Box(modifier = modifier) {
        val sortInteraction = remember { MutableInteractionSource() }
        PastelClickableSurface(
            onClick = { expanded = true },
            interactionSource = sortInteraction,
            shape = CircleShape,
            color = if (isActive) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
            contentColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            border = BorderStroke(
                0.85.dp,
                if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else palette.borderColor
            ),
            pressedScale = 0.92f,
            hapticOnTap = true
        ) {
            Row(
                modifier = Modifier.size(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Sort,
                    active = isActive || expanded,
                    interactionSource = sortInteraction,
                    contentDescription = strings.sort + " · " + selected.localizedLabel(strings),
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            SearchSortOption.entries.forEach { option ->
                val checked = option == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.localizedLabel(strings),
                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    trailingIcon = if (checked) {
                        {
                            Icon(
                                imageVector = YonsoundIcons.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

