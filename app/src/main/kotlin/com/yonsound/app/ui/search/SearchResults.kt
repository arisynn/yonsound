package com.yonsound.app.ui.search

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yonsound.app.state.CatalogState
import com.yonsound.app.state.SearchTab
import com.yonsound.app.ui.components.AlbumCardItem
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.ExploreLoadingSkeleton
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem
import kotlin.math.abs

internal data class VisibleSearch(
    val top: SearchTopResult?,
    val local: List<TrackItem>,
    val tracks: List<TrackItem>,
    val artists: List<ArtistItem>,
    val albums: List<AlbumItem>
) {
    val isEmpty get() = top == null && local.isEmpty() && tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()
}

/** Keep each musical identity in one visible slot. Never mutate the full-resolution playback items. */
internal fun visibleSearch(
    tab: SearchTab,
    top: SearchTopResult?,
    local: List<TrackItem>,
    songs: List<TrackItem>,
    artists: List<ArtistItem>,
    albums: List<AlbumItem>
): VisibleSearch {
    val all = tab == SearchTab.ALL
    val hero = top?.takeIf {
        all && when (it.type) {
            TopResultType.SONG -> it.track != null
            TopResultType.ALBUM -> it.album != null
            TopResultType.ARTIST -> it.artist != null
        }
    }
    val withSongs = all || tab == SearchTab.SONGS
    val localRows = if (withSongs) local.distinctBy { it.id }.filterNot { it.id == hero?.track?.id }
        else emptyList()
    val shownLocal = if (all) localRows.take(2) else localRows
    val localIds = shownLocal.mapTo(hashSetOf()) { it.id }
    val trackRows = if (withSongs) songs.filterNot { it.id in localIds || it.id == hero?.track?.id }
        else emptyList()
    return VisibleSearch(
        hero,
        shownLocal,
        if (all) trackRows.take(5) else trackRows,
        if (all) artists.filterNot { it.id == hero?.artist?.id }.take(3)
            else if (tab == SearchTab.ARTISTS) artists else emptyList(),
        if (all) albums.filterNot { it.id == hero?.album?.id }.take(8)
            else if (tab == SearchTab.ALBUMS) albums else emptyList()
    )
}

internal fun adjacentSearchTab(tab: SearchTab, forward: Boolean): SearchTab? =
    SearchTab.entries.getOrNull(tab.ordinal + if (forward) 1 else -1)

/** Leave both system Back edges, vertical scrolls and child carousels alone. */
@Composable
private fun Modifier.searchSwipe(tab: SearchTab, select: (SearchTab) -> Unit): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentSelect by rememberUpdatedState(select)
    return pointerInput(tab, rtl) {
        val edge = 28.dp.toPx()
        val threshold = 56.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.x < edge || down.position.x > size.width - edge) return@awaitEachGesture
            var delta = 0f
            val start = awaitTouchSlopOrCancellation(down.id) { change, drag ->
                if (abs(drag.x) > abs(drag.y) * 1.5f) {
                    delta = drag.x
                    change.consume()
                }
            } ?: return@awaitEachGesture
            val done = horizontalDrag(start.id) {
                delta += it.positionChange().x
                it.consume()
            }
            if (done && abs(delta) >= threshold) {
                adjacentSearchTab(tab, forward = (delta < 0f) != rtl)?.let(currentSelect)
            }
        }
    }
}

@Composable
internal fun SearchResultList(
    state: LazyListState,
    layout: YonsoundLayoutSpec,
    tab: SearchTab,
    sort: SearchSortOption,
    results: CatalogState,
    top: SearchTopResult?,
    local: List<TrackItem>,
    tracks: List<TrackItem>,
    artists: List<ArtistItem>,
    albums: List<AlbumItem>,
    activeTrackId: String?,
    likedIds: Set<String>,
    onSelect: (SearchTab) -> Unit,
    onSort: (SearchSortOption) -> Unit,
    onRetry: () -> Unit,
    onPlay: (TrackItem, List<TrackItem>) -> Unit,
    onOpenArtist: (ArtistItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val motion = areSystemAnimatorsEnabled()
    val addMode = LocalPlaylistAddMode.current
    val visible = remember(tab, top, local, tracks, artists, albums, addMode.isActive) {
        visibleSearch(tab, top.takeUnless { addMode.isActive && it?.type == TopResultType.SONG },
            local, tracks, artists, albums)
    }
    val all = tab == SearchTab.ALL
    val failed = when (tab) {
        SearchTab.ALL -> results.error != null || results.artistSearchFailed || results.albumSearchFailed
        SearchTab.SONGS -> results.error != null
        SearchTab.ALBUMS -> results.albumSearchFailed
        SearchTab.ARTISTS -> results.artistSearchFailed
    }

    androidx.compose.foundation.layout.Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchTab.entries.forEach { option ->
                val selected = tab == option
                val colour by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
                    tween(if (motion) 160 else 0), label = "search_tab"
                )
                Box(
                    Modifier.weight(1f).clip(CircleShape).background(colour)
                        .selectable(selected, role = Role.Tab) { onSelect(option) }
                        .heightIn(min = 48.dp).padding(horizontal = 3.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.localizedLabel(strings),
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            SearchSortChip(sort, onSort)
        }

        // A separate item per row means Coil only sees covers near the viewport, not an entire tab.
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxWidth().searchSwipe(tab, onSelect),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
        ) {
            fun LazyListScope.title(id: String, text: String, more: SearchTab? = null) {
                item(key = "header_$id", contentType = "section") {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        if (more != null) {
                            TextButton(onClick = { onSelect(more) }) { Text(strings.t("Lihat semua", "See all")) }
                        }
                    }
                }
            }
            fun LazyListScope.songs(id: String, rows: List<TrackItem>, queue: List<TrackItem>) {
                itemsIndexed(rows, key = { _, track -> id + track.id }, contentType = { _, _ -> "song" }) { i, track ->
                    GroupedGlassRowContainer(
                        index = i,
                        totalCount = rows.size,
                        modifier = if (motion) Modifier.animateItem(
                            fadeInSpec = tween(130), placementSpec = null, fadeOutSpec = null
                        ) else Modifier
                    ) {
                        GroupedTrackRow(
                            track = track,
                            isPlaying = track.id == activeTrackId,
                            isLiked = track.id in likedIds,
                            onClick = { onPlay(track, queue) },
                            onToggleLike = { onToggleLike(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onTrackInfo = { onTrackInfo(track) },
                            useSearchCover = true
                        )
                    }
                }
            }
            if (results.loading) {
                item(key = "search_loading") {
                    if (visible.isEmpty) ExploreLoadingSkeleton(compactLayout = layout.isCompactHeight)
                    else LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
                }
            }
            visible.top?.let { hero ->
                title("top", strings.topResult)
                item(key = "top_result") {
                    SearchTopResultCard(
                        topResult = hero, palette = palette,
                        onPlayTrack = { track -> onPlay(track, listOf(track) + tracks.filterNot { it.id == track.id }) },
                        onOpenArtist = onOpenArtist, onOpenAlbum = onOpenAlbum
                    )
                }
            }
            if (visible.local.isNotEmpty()) {
                title("library", strings.t("Dari pustaka", "From library"),
                    SearchTab.SONGS.takeIf { all && local.size > visible.local.size })
                songs("local_", visible.local, local)
            }
            if (visible.tracks.isNotEmpty()) {
                title("songs", strings.songs, SearchTab.SONGS.takeIf { all && tracks.size > visible.tracks.size })
                songs("song_", visible.tracks, tracks)
            }
            if (visible.artists.isNotEmpty()) {
                title("artists", strings.artists, SearchTab.ARTISTS.takeIf { all && artists.size > visible.artists.size })
                itemsIndexed(visible.artists, key = { _, artist -> "artist_" + artist.id },
                    contentType = { _, _ -> "artist" }) { i, artist ->
                    GroupedGlassRowContainer(i, visible.artists.size) {
                        GroupedArtistRow(artist, onClick = { onOpenArtist(artist) })
                    }
                }
            }
            if (visible.albums.isNotEmpty()) {
                title("albums", strings.albums, SearchTab.ALBUMS.takeIf { all && albums.size > visible.albums.size })
                if (all) {
                    item(key = "album_carousel") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(visible.albums, key = { it.id }) { album ->
                                AlbumCardItem(album, { onOpenAlbum(album) }, Modifier.width(136.dp), useSearchCover = true)
                            }
                        }
                    }
                } else {
                    val cols = layout.gridColumns.coerceAtLeast(1)
                    items(visible.albums.chunked(cols), key = { "album_" + it.first().id }) { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { album ->
                                AlbumCardItem(album, { onOpenAlbum(album) }, Modifier.weight(1f), useSearchCover = true)
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (!results.loading && (failed || visible.isEmpty)) {
                item(key = "search_status") {
                    Spacer(Modifier.height(12.dp))
                    val message = when {
                        !failed -> strings.noResults
                        !visible.isEmpty -> strings.t("Sebagian hasil belum termuat.", "Some results could not be loaded.")
                        else -> strings.t("Pencarian gagal.", "Search failed.")
                    }
                    CatalogMessage(message, if (failed) onRetry else null)
                }
            }
        }
    }
}
