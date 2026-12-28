/**
 * Category-filtered library views for Playlists, Folders, Artists, Albums, Liked, Recent, and Local tracks.
 */
package com.yonsound.app.ui.library

import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.QuickInListFilterBar
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.components.formatStorageBytes
import com.yonsound.app.ui.components.matchesTrackQuickFilter
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

internal sealed class LibraryCollectionEntry {
    abstract val id: String
    abstract val isPinned: Boolean
    abstract val sortTitle: String
    abstract val itemCount: Int
    abstract val updatedAtEpochMs: Long

    data class FolderEntry(val folder: LibraryFolder) : LibraryCollectionEntry() {
        override val id: String get() = "fld_${folder.id}"
        override val isPinned: Boolean get() = folder.isPinned
        override val sortTitle: String get() = folder.name
        override val itemCount: Int get() = folder.items.size
        override val updatedAtEpochMs: Long get() = folder.updatedAtEpochMs
    }

    data class PlaylistEntry(val playlist: PlaylistItem) : LibraryCollectionEntry() {
        override val id: String get() = "pl_${playlist.id}"
        override val isPinned: Boolean get() = playlist.isPinned
        override val sortTitle: String get() = playlist.title
        override val itemCount: Int get() = playlist.tracks.size
        override val updatedAtEpochMs: Long get() = playlist.updatedAtEpochMs
    }
}

internal fun mergeFoldersAndPlaylists(
    folders: List<LibraryFolder>,
    playlists: List<PlaylistItem>,
    sortOption: LibrarySortOption
): List<LibraryCollectionEntry> {
    val combined = folders.map { LibraryCollectionEntry.FolderEntry(it) } +
        playlists.map { LibraryCollectionEntry.PlaylistEntry(it) }
    val comparator = when (sortOption) {
        LibrarySortOption.TITLE -> compareByDescending<LibraryCollectionEntry> { it.isPinned }
            .thenBy { it.sortTitle.lowercase() }
        LibrarySortOption.TRACK_COUNT -> compareByDescending<LibraryCollectionEntry> { it.isPinned }
            .thenByDescending { it.itemCount }
            .thenBy { it.sortTitle.lowercase() }
        else -> compareByDescending<LibraryCollectionEntry> { it.isPinned }
            .thenByDescending { it is LibraryCollectionEntry.FolderEntry }
            .thenByDescending { it.updatedAtEpochMs }
    }
    return combined.sortedWith(comparator)
}

@Composable
internal fun LibraryPlaylistsFilterContent(
    playlists: List<PlaylistItem>,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    gridLayout: Boolean,
    onToggleGridLayout: () -> Unit,
    layout: YonsoundLayoutSpec,
    onOpenPlaylist: (String) -> Unit,
    onPlayPlaylist: (List<TrackItem>) -> Unit,
    onTogglePinPlaylist: (PlaylistItem) -> Unit,
    onCreatePlaylist: () -> Unit,
    folders: List<LibraryFolder> = emptyList(),
    onOpenFolder: (String) -> Unit = {},
    onPlayFolder: (LibraryFolder) -> Unit = {},
    onTogglePinFolder: (LibraryFolder) -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val playlistsById = remember(playlists) { playlists.associateBy { it.id } }
    val entries = remember(folders, playlists, sortOption) {
        mergeFoldersAndPlaylists(folders, playlists, sortOption)
    }
    val isSingleColumnList = !gridLayout && !layout.isExpandedWidth
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
        verticalArrangement = Arrangement.spacedBy(if (isSingleColumnList && entries.isNotEmpty()) 0.dp else 10.dp)
    ) {
        if (entries.isEmpty()) {
            item(key = "pl_filter_empty") {
                CatalogMessage(strings.t("Belum ada playlist.", "No playlists yet."))
            }
            item(key = "pl_filter_create_cta") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val createCtaInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onCreatePlaylist,
                        interactionSource = createCtaInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.94f,
                        hapticOnTap = true
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Add,
                                interactionSource = createCtaInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = strings.t("Buat playlist", "Create playlist"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "pl_filter_sort_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isSingleColumnList) 10.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val countLabel = if (folders.isNotEmpty()) {
                        buildList {
                            add(strings.t("${folders.size} folder", if (folders.size == 1) "1 folder" else "${folders.size} folders"))
                            if (playlists.isNotEmpty()) add(strings.playlistCount(playlists.size))
                        }.joinToString(" · ")
                    } else {
                        strings.playlistCount(playlists.size)
                    }
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LibrarySortChip(
                            selected = sortOption,
                            options = listOf(LibrarySortOption.RECENT, LibrarySortOption.TITLE, LibrarySortOption.TRACK_COUNT),
                            onSelect = onSelectSort
                        )
                        PlaylistLayoutToggleButton(
                            isGrid = gridLayout,
                            onToggle = onToggleGridLayout
                        )
                    }
                }
            }
            if (gridLayout) {
                val cols = when {
                    layout.widthDp >= 900.dp -> 4
                    layout.widthDp >= 600.dp -> 3
                    else -> 2
                }
                val rows = entries.chunked(cols)
                items(rows, key = { row -> "pl_card_grid_${row.first().id}" }) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { entry ->
                            when (entry) {
                                is LibraryCollectionEntry.FolderEntry -> FolderGridCard(
                                    folder = entry.folder,
                                    playlistsById = playlistsById,
                                    onOpen = { onOpenFolder(entry.folder.id) },
                                    onQuickPlay = { onPlayFolder(entry.folder) },
                                    onTogglePin = { onTogglePinFolder(entry.folder) },
                                    modifier = Modifier.weight(1f)
                                )
                                is LibraryCollectionEntry.PlaylistEntry -> UnifiedPlaylistGridCard(
                                    playlist = entry.playlist,
                                    onOpen = { onOpenPlaylist(entry.playlist.id) },
                                    onQuickPlay = { onPlayPlaylist(entry.playlist.tracks) },
                                    onTogglePin = { onTogglePinPlaylist(entry.playlist) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        repeat(cols - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else if (layout.isExpandedWidth) {
                val cols = if (layout.gridColumns >= 4) 3 else 2
                val rows = entries.chunked(cols)
                items(rows, key = { row -> "pl_grid_${row.first().id}" }) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { entry ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
                            ) {
                                when (entry) {
                                    is LibraryCollectionEntry.FolderEntry -> FolderRowCard(
                                        folder = entry.folder,
                                        playlistsById = playlistsById,
                                        onOpen = { onOpenFolder(entry.folder.id) },
                                        onQuickPlay = { onPlayFolder(entry.folder) },
                                        onTogglePin = { onTogglePinFolder(entry.folder) }
                                    )
                                    is LibraryCollectionEntry.PlaylistEntry -> UnifiedPlaylistRow(
                                        playlist = entry.playlist,
                                        onOpen = { onOpenPlaylist(entry.playlist.id) },
                                        onQuickPlay = { onPlayPlaylist(entry.playlist.tracks) },
                                        onTogglePin = { onTogglePinPlaylist(entry.playlist) }
                                    )
                                }
                            }
                        }
                        repeat(cols - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = entries,
                    key = { idx, entry -> "pl_unified_${entry.id}_$idx" },
                    contentType = { _, entry ->
                        when (entry) {
                            is LibraryCollectionEntry.FolderEntry -> "folder_row"
                            is LibraryCollectionEntry.PlaylistEntry -> "playlist_row"
                        }
                    }
                ) { idx, entry ->
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = entries.size,
                        cornerRadius = 20.dp,
                        dividerPaddingHorizontal = 14.dp
                    ) {
                        when (entry) {
                            is LibraryCollectionEntry.FolderEntry -> FolderRowCard(
                                folder = entry.folder,
                                playlistsById = playlistsById,
                                onOpen = { onOpenFolder(entry.folder.id) },
                                onQuickPlay = { onPlayFolder(entry.folder) },
                                onTogglePin = { onTogglePinFolder(entry.folder) }
                            )
                            is LibraryCollectionEntry.PlaylistEntry -> UnifiedPlaylistRow(
                                playlist = entry.playlist,
                                onOpen = { onOpenPlaylist(entry.playlist.id) },
                                onQuickPlay = { onPlayPlaylist(entry.playlist.tracks) },
                                onTogglePin = { onTogglePinPlaylist(entry.playlist) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryFoldersFilterContent(
    folders: List<LibraryFolder>,
    playlistsById: Map<String, PlaylistItem>,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    gridLayout: Boolean,
    onToggleGridLayout: () -> Unit,
    layout: YonsoundLayoutSpec,
    onOpenFolder: (String) -> Unit,
    onPlayFolder: (LibraryFolder) -> Unit,
    onTogglePinFolder: (LibraryFolder) -> Unit,
    onCreateFolderClick: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val sortedFolders = remember(folders, sortOption) {
        val comparator = when (sortOption) {
            LibrarySortOption.TITLE -> compareByDescending<LibraryFolder> { it.isPinned }
                .thenBy { it.name.lowercase() }
            LibrarySortOption.TRACK_COUNT -> compareByDescending<LibraryFolder> { it.isPinned }
                .thenByDescending { it.items.size }
                .thenBy { it.name.lowercase() }
            else -> compareByDescending<LibraryFolder> { it.isPinned }
                .thenByDescending { it.updatedAtEpochMs }
        }
        folders.sortedWith(comparator)
    }
    val isSingleColumnList = !gridLayout && !layout.isExpandedWidth
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
        verticalArrangement = Arrangement.spacedBy(if (isSingleColumnList && sortedFolders.isNotEmpty()) 0.dp else 10.dp)
    ) {
        if (sortedFolders.isEmpty()) {
            item(key = "fld_filter_empty") {
                CatalogMessage(strings.t("Belum ada folder.", "No folders yet."))
            }
            if (onCreateFolderClick != null) {
                item(key = "fld_filter_create_cta") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val createInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onCreateFolderClick,
                            interactionSource = createInteraction,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            pressedScale = 0.94f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Add,
                                    interactionSource = createInteraction,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = strings.t("Buat folder", "Create folder"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item(key = "fld_filter_sort_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isSingleColumnList) 10.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.t("${sortedFolders.size} folder", if (sortedFolders.size == 1) "1 folder" else "${sortedFolders.size} folders"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LibrarySortChip(
                            selected = sortOption,
                            options = listOf(LibrarySortOption.RECENT, LibrarySortOption.TITLE, LibrarySortOption.TRACK_COUNT),
                            onSelect = onSelectSort
                        )
                        PlaylistLayoutToggleButton(
                            isGrid = gridLayout,
                            onToggle = onToggleGridLayout
                        )
                    }
                }
            }
            if (gridLayout) {
                val cols = when {
                    layout.widthDp >= 900.dp -> 4
                    layout.widthDp >= 600.dp -> 3
                    else -> 2
                }
                val rows = sortedFolders.chunked(cols)
                items(rows, key = { row -> "fld_card_grid_${row.first().id}" }) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { folder ->
                            FolderGridCard(
                                folder = folder,
                                playlistsById = playlistsById,
                                onOpen = { onOpenFolder(folder.id) },
                                onQuickPlay = { onPlayFolder(folder) },
                                onTogglePin = { onTogglePinFolder(folder) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(cols - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = sortedFolders,
                    key = { idx, folder -> "fld_row_${folder.id}_$idx" },
                    contentType = { _, _ -> "folder_row" }
                ) { idx, folder ->
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = sortedFolders.size,
                        cornerRadius = 20.dp,
                        dividerPaddingHorizontal = 14.dp
                    ) {
                        FolderRowCard(
                            folder = folder,
                            playlistsById = playlistsById,
                            onOpen = { onOpenFolder(folder.id) },
                            onQuickPlay = { onPlayFolder(folder) },
                            onTogglePin = { onTogglePinFolder(folder) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryArtistsFilterContent(
    artists: List<LibraryArtistEntry>,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    layout: YonsoundLayoutSpec,
    onOpenArtist: (ArtistItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val cols = when {
        layout.widthDp >= 900.dp -> 4
        layout.widthDp >= 600.dp -> 3
        else -> 3
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (artists.isEmpty()) {
            item(key = "art_filter_empty") {
                CatalogMessage(strings.t("Belum ada artis.", "No artists yet."))
            }
        } else {
            item(key = "art_filter_sort_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.artistCount(artists.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LibrarySortChip(
                        selected = sortOption,
                        options = listOf(LibrarySortOption.RECENT, LibrarySortOption.TITLE),
                        onSelect = onSelectSort
                    )
                }
            }
            val rows = artists.chunked(cols)
            items(rows, key = { row -> "art_row_${row.first().artist.id}_${row.first().artist.name}" }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { entry ->
                        LibraryArtistGridCard(
                            entry = entry,
                            onClick = { onOpenArtist(entry.artist) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(cols - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryAlbumsFilterContent(
    albums: List<LibraryAlbumEntry>,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    layout: YonsoundLayoutSpec,
    onOpenAlbum: (AlbumItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val cols = layout.gridColumns
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (albums.isEmpty()) {
            item(key = "alb_filter_empty") {
                CatalogMessage(strings.t("Belum ada album.", "No albums yet."))
            }
        } else {
            item(key = "alb_filter_sort_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.albumCount(albums.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LibrarySortChip(
                        selected = sortOption,
                        options = listOf(LibrarySortOption.RECENT, LibrarySortOption.TITLE, LibrarySortOption.ARTIST),
                        onSelect = onSelectSort
                    )
                }
            }
            val rows = albums.chunked(cols)
            items(rows, key = { row -> "alb_row_${row.first().album.id}" }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { entry ->
                        LibraryAlbumCard(
                            entry = entry,
                            onClick = { onOpenAlbum(entry.album) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(cols - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryTrackListFilterContent(
    tracks: List<TrackItem>,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    emptyMessage: String,
    activeTrackId: String?,
    likedIds: Set<String>,
    allLiked: Boolean,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onPlayAll: (List<TrackItem>) -> Unit,
    onShuffleAll: (List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit,
    offlineDownloads: OfflineDownloadState = OfflineDownloadState(),
    onDownloadTrack: ((TrackItem) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    listeningHistory: List<ListeningEvent> = emptyList(),
    listState: LazyListState = rememberLazyListState()
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val downloadsById = remember(offlineDownloads.entries) {
        offlineDownloads.entries.associateBy { it.track.id }
    }
    var filterOpen by rememberSaveable(allLiked) { mutableStateOf(false) }
    var filterQuery by rememberSaveable(allLiked) { mutableStateOf("") }

    BackHandler(enabled = filterOpen) {
        filterQuery = ""
        filterOpen = false
    }

    val sortedTracks = remember(tracks, sortOption, filterQuery) {
        val base = if (filterQuery.isBlank()) {
            tracks
        } else {
            tracks.filter { matchesTrackQuickFilter(it, filterQuery) }
        }
        when (sortOption) {
            LibrarySortOption.RECENT -> base
            LibrarySortOption.TITLE -> base.sortedBy { it.title.lowercase() }
            LibrarySortOption.ARTIST -> base.sortedWith(
                compareBy<TrackItem> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            LibrarySortOption.DURATION -> base.sortedByDescending { it.durationMs }
            LibrarySortOption.FORMAT -> base.sortedWith(
                compareBy<TrackItem> { it.audioFormat?.lowercase() ?: "zzz" }.thenBy { it.title.lowercase() }
            )
            LibrarySortOption.TRACK_COUNT -> base
        }
    }

    val showDateGroups = listeningHistory.isNotEmpty() &&
        sortOption == LibrarySortOption.RECENT &&
        filterQuery.isBlank()
    val dateGroups = remember(sortedTracks, listeningHistory, showDateGroups, strings.isIndonesian) {
        if (showDateGroups) {
            groupRecentTracksByDate(
                recentTracks = sortedTracks,
                listeningHistory = listeningHistory,
                isIndonesian = strings.isIndonesian
            )
        } else {
            emptyList()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (tracks.isNotEmpty()) {
            QuickInListFilterBar(
                visible = filterOpen,
                query = filterQuery,
                onQueryChange = { filterQuery = it },
                onClose = {
                    filterQuery = ""
                    filterOpen = false
                },
                placeholder = strings.t("Cari judul, artis, album, FLAC…", "Filter title, artist, album, FLAC…")
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (tracks.isEmpty()) {
                item(key = "tracks_filter_empty") {
                    CatalogMessage(emptyMessage)
                }
            } else {
                item(key = "tracks_filter_controls") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = strings.songCount(sortedTracks.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val searchInteraction = remember { MutableInteractionSource() }
                        val searchActive = filterOpen || filterQuery.isNotBlank()
                        PastelClickableSurface(
                            onClick = {
                                if (filterOpen) {
                                    filterQuery = ""
                                    filterOpen = false
                                } else {
                                    filterOpen = true
                                }
                            },
                            interactionSource = searchInteraction,
                            shape = CircleShape,
                            color = if (searchActive) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                            contentColor = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.9f,
                            hapticOnTap = true,
                            modifier = Modifier.size(32.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Search,
                                active = searchActive,
                                interactionSource = searchInteraction,
                                contentDescription = strings.search,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        LibrarySortChip(
                            selected = sortOption,
                            options = LibrarySortOption.entries,
                            onSelect = onSelectSort
                        )
                        val shuffleFilterInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { if (sortedTracks.isNotEmpty()) onShuffleAll(sortedTracks) },
                            interactionSource = shuffleFilterInteraction,
                            enabled = sortedTracks.isNotEmpty(),
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.93f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Shuffle,
                                    interactionSource = shuffleFilterInteraction,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = strings.shuffle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                        val playFilterInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { if (sortedTracks.isNotEmpty()) onPlayAll(sortedTracks) },
                            interactionSource = playFilterInteraction,
                            enabled = sortedTracks.isNotEmpty(),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            pressedScale = 0.93f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Play,
                                    interactionSource = playFilterInteraction,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = strings.play,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                if (sortedTracks.isEmpty()) {
                    item(key = "tracks_filter_no_match") {
                        CatalogMessage(
                            strings.t(
                                "Tidak ada lagu cocok dengan \"${filterQuery.trim()}\".",
                                "No songs match \"${filterQuery.trim()}\"."
                            )
                        )
                    }
                } else if (dateGroups.isNotEmpty()) {
                    dateGroups.forEach { group ->
                        item(key = "recent_hdr_${group.key}") {
                            Text(
                                text = group.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp)
                            )
                        }
                        itemsIndexed(
                            items = group.tracks,
                            key = { idx, track -> "lib_hist_${group.key}_${track.id}_$idx" },
                            contentType = { _, _ -> "track_row" }
                        ) { idx, track ->
                            GroupedGlassRowContainer(
                                index = idx,
                                totalCount = group.tracks.size,
                                cornerRadius = 20.dp
                            ) {
                                GroupedTrackRow(
                                    track = track,
                                    isPlaying = track.id == activeTrackId,
                                    isLiked = allLiked || track.id in likedIds,
                                    onClick = { onPlayTrack(track, sortedTracks) },
                                    onToggleLike = { onToggleLike(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onTrackInfo = { onTrackInfo(track) },
                                    downloadEntry = downloadsById[track.id],
                                    onDownloadTrack = onDownloadTrack?.let { cb -> { cb(track) } },
                                    onCancelDownload = onCancelDownload?.let { cb -> { cb(track.id) } },
                                    onDeleteDownload = onDeleteDownload?.let { cb -> { cb(track.id) } }
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = sortedTracks,
                        key = { idx, track -> "lib_track_${track.id}_$idx" },
                        contentType = { _, _ -> "track_row" }
                    ) { idx, track ->
                        GroupedGlassRowContainer(
                            index = idx,
                            totalCount = sortedTracks.size,
                            cornerRadius = 20.dp
                        ) {
                            GroupedTrackRow(
                                track = track,
                                isPlaying = track.id == activeTrackId,
                                isLiked = allLiked || track.id in likedIds,
                                onClick = { onPlayTrack(track, sortedTracks) },
                                onToggleLike = { onToggleLike(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onTrackInfo = { onTrackInfo(track) },
                                downloadEntry = downloadsById[track.id],
                                onDownloadTrack = onDownloadTrack?.let { cb -> { cb(track) } },
                                onCancelDownload = onCancelDownload?.let { cb -> { cb(track.id) } },
                                onDeleteDownload = onDeleteDownload?.let { cb -> { cb(track.id) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

