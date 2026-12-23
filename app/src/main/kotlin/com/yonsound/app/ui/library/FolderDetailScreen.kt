@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yonsound.app.ui.library

import androidx.activity.compose.BackHandler
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.engine.core.withArtworkSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.home.extractPrimaryArtistName
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus

/**
 * Detail screen for a [LibraryFolder] (A.2):
 * - Header: Back, Folder Name, Pin, Rename, Delete Folder (with non-destructive confirm dialog)
 * - Primary actions: Play in Order, Shuffle All, Download Folder, + Add Item
 * - Reorderable list of mixed Playlists, Albums, and Artists with 1-tap open & remove
 */
@Composable
internal fun FolderDetailScreen(
    folder: LibraryFolder,
    library: LibraryState,
    layout: YonsoundLayoutSpec,
    offlineDownloads: OfflineDownloadState = OfflineDownloadState(),
    knownAlbums: List<AlbumItem> = emptyList(),
    knownArtists: List<ArtistItem> = emptyList(),
    onBack: () -> Unit,
    onPlayInOrder: (LibraryFolder) -> Unit,
    onShuffleAll: (LibraryFolder) -> Unit,
    onDownloadFolder: ((LibraryFolder) -> Unit)? = null,
    onRenameFolder: (String) -> Unit,
    onTogglePin: () -> Unit,
    onDeleteFolder: () -> Unit,
    onAddEntry: (FolderEntryRef) -> Unit,
    onRemoveEntry: (FolderEntryType, String) -> Unit,
    onReorderEntries: (List<FolderEntryRef>) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onOpenArtist: (ArtistItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    var collapsed by rememberSaveable(folder.id) { mutableFloatStateOf(0f) }
    var reorderMode by rememberSaveable(folder.id) { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddPickerSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = reorderMode) {
        reorderMode = false
    }

    val playlistsById = remember(library.playlists) {
        library.playlists.associateBy { it.id }
    }
    val allAvailableAlbums = remember(library.savedAlbums, knownAlbums, library.likedTracks, library.playlists) {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<AlbumItem>()
        for (alb in library.savedAlbums + knownAlbums) {
            if (seen.add(alb.id)) result += alb
        }
        val poolTracks = library.likedTracks + library.playlists.flatMap { it.tracks }
        val grouped = LinkedHashMap<String, Pair<String, MutableList<com.yonsound.engine.api.TrackItem>>>()
        for (t in poolTracks) {
            val albumTitle = t.album?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val key = "${albumTitle.lowercase()}::${normalizeArtistKey(t.artist)}"
            grouped.getOrPut(key) { albumTitle to mutableListOf() }.second += t
        }
        val existingTitleKeys = result.mapTo(HashSet()) { "${it.title.trim().lowercase()}::${normalizeArtistKey(it.artist)}" }
        for ((key, pair) in grouped) {
            if (key in existingTitleKeys) continue
            val (title, tracks) = pair
            val first = tracks.firstOrNull() ?: continue
            val derivedId = "lib_album_${key.hashCode().toUInt()}"
            if (seen.add(derivedId)) {
                result += AlbumItem(
                    id = derivedId,
                    title = title,
                    artist = extractPrimaryArtistName(first.artist) ?: first.artist,
                    thumbnailUrl = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                    type = "Album"
                )
            }
        }
        result
    }
    val allAvailableArtists = remember(library.likedArtists, knownArtists, library.likedTracks, library.playlists) {
        val seenKeys = HashSet<String>()
        val result = mutableListOf<ArtistItem>()
        for (art in library.likedArtists + knownArtists) {
            val k = normalizeArtistKey(art.name)
            if (k.isNotBlank() && seenKeys.add(k)) {
                result += art
            }
        }
        val poolTracks = library.likedTracks + library.playlists.flatMap { it.tracks }
        for (t in poolTracks) {
            val clean = extractPrimaryArtistName(t.artist) ?: continue
            val k = normalizeArtistKey(clean)
            if (k.isNotBlank() && seenKeys.add(k)) {
                result += ArtistItem(
                    id = "lib_$k",
                    name = clean,
                    thumbnailUrl = t.thumbnailUrl
                )
            }
        }
        result
    }
    val albumsById = remember(allAvailableAlbums) { allAvailableAlbums.associateBy { it.id } }
    val artistsById = remember(allAvailableArtists) { allAvailableArtists.associateBy { it.id } }

    val collageUrls = remember(folder.items, playlistsById, albumsById, artistsById) {
        val urls = LinkedHashSet<String>()
        for (item in folder.items) {
            if (urls.size >= 4) break
            val resolved = item.artworkUrl.takeIf { it.isNotBlank() } ?: when (item.type) {
                FolderEntryType.PLAYLIST -> playlistsById[item.id]?.let { pl ->
                    pl.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: pl.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                }
                FolderEntryType.ALBUM -> albumsById[item.id]?.thumbnailUrl
                FolderEntryType.ARTIST -> artistsById[item.id]?.thumbnailUrl
            }
            if (!resolved.isNullOrBlank()) urls += resolved
        }
        urls.toList()
    }

    // Track download progress across playlists inside this folder
    val folderPlaylistTracks = remember(folder.items, playlistsById) {
        folder.items
            .filter { it.type == FolderEntryType.PLAYLIST }
            .flatMap { playlistsById[it.id]?.tracks.orEmpty() }
            .filter { !it.isLocal }
            .distinctBy { it.id }
    }
    val downloadsById = remember(offlineDownloads.entries) {
        offlineDownloads.entries.associateBy { it.track.id }
    }
    val downloadedCount = remember(folderPlaylistTracks, downloadsById) {
        folderPlaylistTracks.count { downloadsById[it.id]?.status == OfflineDownloadStatus.COMPLETED }
    }
    val activeDownloadCount = remember(folderPlaylistTracks, downloadsById) {
        folderPlaylistTracks.count {
            val st = downloadsById[it.id]?.status
            st == OfflineDownloadStatus.DOWNLOADING || st == OfflineDownloadStatus.QUEUED
        }
    }
    val allKnownDownloaded = folderPlaylistTracks.isNotEmpty() &&
        downloadedCount == folderPlaylistTracks.size &&
        folder.items.all { it.type == FolderEntryType.PLAYLIST }

    val moveEntry: (Int, Int) -> Unit = { from, to ->
        if (from in folder.items.indices && to in folder.items.indices && from != to) {
            val mutable = folder.items.toMutableList()
            val moved = mutable.removeAt(from)
            mutable.add(to, moved)
            onReorderEntries(mutable)
        }
    }

    val heroBlock: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val coverSize = if (layout.isCompactHeight) 112.dp else 144.dp
            FolderArtworkBadge(
                artworkUrls = collageUrls,
                modifier = Modifier.size(coverSize),
                cornerRadius = 22.dp,
                showFolderChip = true,
                decodeSizePx = 320
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val summary = buildString {
                    append(formatFolderSummary(folder, strings))
                    if (activeDownloadCount > 0) {
                        append(" · ")
                        append(strings.t("Mengunduh ($downloadedCount/${folderPlaylistTracks.size})", "Downloading ($downloadedCount/${folderPlaylistTracks.size})"))
                    } else if (downloadedCount > 0) {
                        append(" · ")
                        append(strings.t("$downloadedCount offline", "$downloadedCount offline"))
                    }
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Primary action row: Play in Order · Shuffle All · Download Folder · + Add Item
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (folder.items.isNotEmpty()) {
                    val shuffleInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { onShuffleAll(folder) },
                        interactionSource = shuffleInteraction,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.9.dp, palette.borderColor),
                        pressedScale = 0.91f,
                        hapticOnTap = true,
                        modifier = Modifier.size(44.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Shuffle,
                            interactionSource = shuffleInteraction,
                            contentDescription = strings.t("Acak semua", "Shuffle all"),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    val playInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { onPlayInOrder(folder) },
                        interactionSource = playInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.93f,
                        hapticOnTap = true,
                        modifier = Modifier.height(46.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Play,
                                active = true,
                                interactionSource = playInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.t("Putar Berurutan", "Play in Order"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    if (onDownloadFolder != null) {
                        val dlInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { onDownloadFolder(folder) },
                            interactionSource = dlInteraction,
                            enabled = activeDownloadCount == 0,
                            shape = CircleShape,
                            color = if (allKnownDownloaded) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                            contentColor = if (allKnownDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.9.dp, palette.borderColor),
                            pressedScale = 0.91f,
                            hapticOnTap = true,
                            modifier = Modifier.size(44.dp)
                        ) {
                            if (activeDownloadCount > 0) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else if (allKnownDownloaded) {
                                Icon(
                                    imageVector = YonsoundIcons.CheckSolid,
                                    contentDescription = strings.t("Tersedia offline", "Downloaded"),
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.RestoreImport,
                                    interactionSource = dlInteraction,
                                    contentDescription = strings.t("Unduh folder", "Download folder"),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                val addInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { showAddPickerSheet = true },
                    interactionSource = addInteraction,
                    shape = CircleShape,
                    color = if (folder.items.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (folder.items.isEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                    border = if (folder.items.isEmpty()) null else BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    pressedScale = 0.91f,
                    hapticOnTap = true,
                    modifier = if (folder.items.isEmpty()) Modifier.height(44.dp) else Modifier.size(44.dp)
                ) {
                    if (folder.items.isEmpty()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Add,
                                interactionSource = addInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.t("Tambah item", "Add items"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Add,
                            interactionSource = addInteraction,
                            contentDescription = strings.t("Tambah item", "Add item"),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }

    val listContent: @Composable (Modifier) -> Unit = { mod ->
        val density = LocalDensity.current
        val rowHeightPx = with(density) { 66.dp.toPx() }
        var draggingIdx by remember(folder.id, reorderMode) { mutableIntStateOf(-1) }
        var dragDeltaY by remember(folder.id, reorderMode) { mutableFloatStateOf(0f) }

        LazyColumn(
            modifier = mod,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp + LocalBottomDockInset.current),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (!layout.isTwoColumnDetail) {
                item(key = "folder_hero") {
                    Box(modifier = Modifier.padding(bottom = 14.dp)) {
                        heroBlock()
                    }
                }
            }

            if (folder.items.isNotEmpty()) {
                item(key = "folder_controls_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (reorderMode) {
                                strings.t("Urutan putar berurutan", "Sequential playback order")
                            } else {
                                strings.t("${folder.items.size} item", "${folder.items.size} items")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (folder.items.size > 1) {
                            val reorderInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { reorderMode = !reorderMode },
                                interactionSource = reorderInteraction,
                                shape = CircleShape,
                                color = if (reorderMode) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                                contentColor = if (reorderMode) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.94f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.DragHandle,
                                        active = reorderMode,
                                        interactionSource = reorderInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (reorderMode) strings.done else strings.reorder,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = folder.items,
                    key = { idx, item -> "fld_item_${item.type.name}_${item.id}_$idx" },
                    contentType = { _, _ -> "folder_item_row" }
                ) { idx, entry ->
                    val resolvedPlaylist = if (entry.type == FolderEntryType.PLAYLIST) playlistsById[entry.id] else null
                    val resolvedAlbum = if (entry.type == FolderEntryType.ALBUM) albumsById[entry.id] else null
                    val resolvedArtist = if (entry.type == FolderEntryType.ARTIST) artistsById[entry.id] else null

                    val displayTitle = when (entry.type) {
                        FolderEntryType.PLAYLIST -> resolvedPlaylist?.title ?: entry.title.ifBlank { strings.playlists }
                        FolderEntryType.ALBUM -> resolvedAlbum?.title ?: entry.title.ifBlank { strings.albums }
                        FolderEntryType.ARTIST -> resolvedArtist?.name ?: entry.title.ifBlank { strings.artists }
                    }
                    val typeLabel = when (entry.type) {
                        FolderEntryType.PLAYLIST -> "Playlist"
                        FolderEntryType.ALBUM -> "Album"
                        FolderEntryType.ARTIST -> strings.t("Artis", "Artist")
                    }
                    val displaySub = when (entry.type) {
                        FolderEntryType.PLAYLIST -> resolvedPlaylist?.let { strings.songCount(it.tracks.size) }
                            ?: entry.subtitle.ifBlank { typeLabel }
                        FolderEntryType.ALBUM -> resolvedAlbum?.artist?.takeIf { it.isNotBlank() }
                            ?: entry.subtitle.ifBlank { typeLabel }
                        FolderEntryType.ARTIST -> entry.subtitle.ifBlank { typeLabel }
                    }
                    val artworkUrl = when (entry.type) {
                        FolderEntryType.PLAYLIST -> resolvedPlaylist?.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: resolvedPlaylist?.tracks?.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                            ?: entry.artworkUrl.takeIf { it.isNotBlank() }
                        FolderEntryType.ALBUM -> resolvedAlbum?.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: entry.artworkUrl.takeIf { it.isNotBlank() }
                        FolderEntryType.ARTIST -> resolvedArtist?.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: entry.artworkUrl.takeIf { it.isNotBlank() }
                    }

                    val isDragging = reorderMode && draggingIdx == idx
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = folder.items.size,
                        cornerRadius = 20.dp,
                        dividerPaddingHorizontal = 14.dp,
                        modifier = Modifier
                            .zIndex(if (isDragging) 2f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragDeltaY else 0f
                                scaleX = if (isDragging) 1.015f else 1f
                                scaleY = if (isDragging) 1.015f else 1f
                            }
                    ) {
                        PastelClickableSurface(
                            onClick = {
                                if (!reorderMode) {
                                    when (entry.type) {
                                        FolderEntryType.PLAYLIST -> onOpenPlaylist(entry.id)
                                        FolderEntryType.ALBUM -> onOpenAlbum(
                                            resolvedAlbum ?: AlbumItem(
                                                id = entry.id,
                                                title = displayTitle,
                                                artist = entry.subtitle,
                                                thumbnailUrl = artworkUrl
                                            )
                                        )
                                        FolderEntryType.ARTIST -> onOpenArtist(
                                            resolvedArtist ?: ArtistItem(
                                                id = entry.id,
                                                name = displayTitle,
                                                thumbnailUrl = artworkUrl
                                            )
                                        )
                                    }
                                }
                            },
                            enabled = !reorderMode,
                            shape = RoundedCornerShape(0.dp),
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            pressedScale = 0.99f,
                            hapticOnTap = !reorderMode,
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (reorderMode) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .pointerInput(idx, folder.items.size) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        draggingIdx = idx
                                                        dragDeltaY = 0f
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragDeltaY += dragAmount.y
                                                        val steps = (dragDeltaY / rowHeightPx).toInt()
                                                        if (steps != 0 && draggingIdx >= 0) {
                                                            val target = (draggingIdx + steps).coerceIn(0, folder.items.lastIndex)
                                                            if (target != draggingIdx) {
                                                                moveEntry(draggingIdx, target)
                                                                draggingIdx = target
                                                                dragDeltaY = 0f
                                                            }
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        draggingIdx = -1
                                                        dragDeltaY = 0f
                                                    },
                                                    onDragCancel = {
                                                        draggingIdx = -1
                                                        dragDeltaY = 0f
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = YonsoundIcons.DragHandle,
                                            contentDescription = strings.reorder,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (entry.type == FolderEntryType.ARTIST) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
                                            .border(0.85.dp, palette.borderColor, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!artworkUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = artworkUrl.withArtworkSize(180),
                                                contentDescription = displayTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = YonsoundIcons.Person,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                } else {
                                    TrackArtwork(
                                        url = artworkUrl,
                                        contentDescription = displayTitle,
                                        modifier = Modifier.size(46.dp),
                                        cornerRadius = 11.dp,
                                        decodeSizePx = 160
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = displayTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                        ) {
                                            Text(
                                                text = typeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                        if (displaySub != typeLabel) {
                                            Text(
                                                text = displaySub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (reorderMode) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                        IconButton(
                                            onClick = { if (idx > 0) moveEntry(idx, idx - 1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = YonsoundIcons.ChevronUp,
                                                contentDescription = strings.t("Naik", "Move up"),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { if (idx < folder.items.lastIndex) moveEntry(idx, idx + 1) },
                                            enabled = idx < folder.items.lastIndex,
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = YonsoundIcons.ChevronDown,
                                                contentDescription = strings.t("Turun", "Move down"),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemoveEntry(entry.type, entry.id) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = YonsoundIcons.Close,
                                                contentDescription = strings.remove,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                } else {
                                    val removeInteraction = remember { MutableInteractionSource() }
                                    IconButton(
                                        onClick = { onRemoveEntry(entry.type, entry.id) },
                                        interactionSource = removeInteraction,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .pressBounceScale(removeInteraction, pressedScale = 0.86f)
                                    ) {
                                        Icon(
                                            imageVector = YonsoundIcons.Close,
                                            contentDescription = strings.t("Keluarkan dari folder", "Remove from folder"),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "folder_empty_msg") {
                    CatalogMessage(
                        strings.t(
                            "Tambahkan playlist, album, atau artis untuk diputar berurutan.",
                            "Add playlists, albums, or artists to play them in order."
                        )
                    )
                }
            }
        }
    }

    CollapsibleMenuContainer(collapsed, onCollapsedChange = { collapsed = it }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val backInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onBack,
                interactionSource = backInteraction,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.9.dp, palette.borderColor),
                pressedScale = 0.89f,
                modifier = Modifier.size(38.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.ArrowBack,
                    interactionSource = backInteraction,
                    contentDescription = strings.back,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = folder.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val pinInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onTogglePin,
                interactionSource = pinInteraction,
                shape = CircleShape,
                color = if (folder.isPinned) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                contentColor = if (folder.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.85.dp, palette.borderColor),
                pressedScale = 0.89f,
                hapticOnTap = true,
                modifier = Modifier.size(36.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Pin,
                    active = folder.isPinned,
                    interactionSource = pinInteraction,
                    contentDescription = if (folder.isPinned) strings.unpin else strings.pin,
                    modifier = Modifier.size(17.dp)
                )
            }
            Box {
                val moreInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { showMenu = true },
                    interactionSource = moreInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.85.dp, palette.borderColor),
                    pressedScale = 0.89f,
                    modifier = Modifier.size(36.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.MoreVert,
                        active = showMenu,
                        interactionSource = moreInteraction,
                        contentDescription = strings.more,
                        modifier = Modifier.size(17.dp)
                    )
                }
                if (showMenu) {
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        DropdownMenuItem(
                            text = { Text(strings.t("Tambah item", "Add items")) },
                            leadingIcon = { Icon(YonsoundIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                showAddPickerSheet = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.rename) },
                            leadingIcon = { Icon(YonsoundIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                showRenameDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (folder.isPinned) strings.unpin else strings.pin) },
                            leadingIcon = {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.Pin,
                                    active = folder.isPinned,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onTogglePin()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.t("Hapus folder", "Delete folder"), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    YonsoundIcons.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                showDeleteConfirm = true
                            }
                        )
                    }
                }
            }
        }

        if (layout.isTwoColumnDetail) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.38f)
                        .fillMaxHeight()
                        .padding(start = 20.dp, top = 8.dp, bottom = 16.dp)
                ) {
                    heroBlock()
                }
                listContent(Modifier.weight(0.62f).fillMaxHeight())
            }
        } else {
            listContent(Modifier.weight(1f).fillMaxWidth())
        }
    }

    if (showRenameDialog) {
        TextInputDialog(
            title = strings.t("Ubah nama folder", "Rename folder"),
            label = strings.t("Nama folder", "Folder name"),
            initialValue = folder.name,
            confirmText = strings.save,
            onConfirm = { newName ->
                onRenameFolder(newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showDeleteConfirm) {
        YonsoundGlassDialog(onDismissRequest = { showDeleteConfirm = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = strings.t("Hapus folder \"${folder.name}\"?", "Delete folder \"${folder.name}\"?"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.t(
                        "Menghapus folder ini hanya melepas pengelompokan. Playlist, album, dan artis di dalamnya tidak akan terhapus.",
                        "Deleting this folder only removes the grouping. Playlists, albums, and artists inside will not be deleted."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text(strings.cancel)
                    }
                    Button(
                        onClick = {
                            showDeleteConfirm = false
                            onDeleteFolder()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(strings.delete)
                    }
                }
            }
        }
    }

    if (showAddPickerSheet) {
        FolderAddItemPickerSheet(
            folder = folder,
            playlists = library.playlists,
            albums = allAvailableAlbums,
            artists = allAvailableArtists,
            onAddEntry = onAddEntry,
            onRemoveEntry = onRemoveEntry,
            onDismiss = { showAddPickerSheet = false }
        )
    }
}

@Composable
private fun FolderAddItemPickerSheet(
    folder: LibraryFolder,
    playlists: List<com.yonsound.engine.api.PlaylistItem>,
    albums: List<AlbumItem>,
    artists: List<ArtistItem>,
    onAddEntry: (FolderEntryRef) -> Unit,
    onRemoveEntry: (FolderEntryType, String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable { mutableStateOf(FolderEntryType.PLAYLIST) }
    val existingKeys = remember(folder.items) {
        folder.items.mapTo(HashSet()) { it.type to it.id }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.t("Tambah ke \"${folder.name}\"", "Add to \"${folder.name}\""),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) {
                    Text(strings.done, fontWeight = FontWeight.Bold)
                }
            }

            // 3-tab selector: Playlist · Album · Artis
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    FolderEntryType.PLAYLIST to strings.playlists,
                    FolderEntryType.ALBUM to strings.albums,
                    FolderEntryType.ARTIST to strings.artists
                ).forEach { (tab, label) ->
                    val selected = selectedTab == tab
                    val bg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
                        animationSpec = tween(180),
                        label = "picker_tab_bg_${tab.name}"
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(180),
                        label = "picker_tab_fg_${tab.name}"
                    )
                    PastelClickableSurface(
                        onClick = { selectedTab = tab },
                        shape = CircleShape,
                        color = bg,
                        contentColor = fg,
                        border = BorderStroke(0.85.dp, if (selected) MaterialTheme.colorScheme.primary else palette.borderColor),
                        pressedScale = 0.95f,
                        hapticOnTap = true,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 420.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                when (selectedTab) {
                    FolderEntryType.PLAYLIST -> {
                        if (playlists.isEmpty()) {
                            item(key = "pick_pl_empty") {
                                CatalogMessage(strings.t("Belum ada playlist.", "No playlists yet."))
                            }
                        } else {
                            itemsIndexed(playlists, key = { idx, pl -> "pick_pl_${pl.id}_$idx" }) { idx, pl ->
                                val inFolder = (FolderEntryType.PLAYLIST to pl.id) in existingKeys
                                val thumb = pl.thumbnailUrl ?: pl.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                                FolderPickerRow(
                                    title = pl.title,
                                    subtitle = strings.songCount(pl.tracks.size),
                                    artworkUrl = thumb,
                                    isCircle = false,
                                    selected = inFolder,
                                    onToggle = {
                                        if (inFolder) {
                                            onRemoveEntry(FolderEntryType.PLAYLIST, pl.id)
                                        } else {
                                            onAddEntry(
                                                FolderEntryRef(
                                                    type = FolderEntryType.PLAYLIST,
                                                    id = pl.id,
                                                    title = pl.title,
                                                    subtitle = strings.songCount(pl.tracks.size),
                                                    artworkUrl = thumb.orEmpty()
                                                )
                                            )
                                        }
                                    }
                                )
                                if (idx < playlists.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }

                    FolderEntryType.ALBUM -> {
                        if (albums.isEmpty()) {
                            item(key = "pick_alb_empty") {
                                CatalogMessage(strings.t("Belum ada album di pustaka.", "No albums in library yet."))
                            }
                        } else {
                            itemsIndexed(albums, key = { idx, alb -> "pick_alb_${alb.id}_$idx" }) { idx, alb ->
                                val inFolder = (FolderEntryType.ALBUM to alb.id) in existingKeys
                                FolderPickerRow(
                                    title = alb.title,
                                    subtitle = alb.artist,
                                    artworkUrl = alb.thumbnailUrl,
                                    isCircle = false,
                                    selected = inFolder,
                                    onToggle = {
                                        if (inFolder) {
                                            onRemoveEntry(FolderEntryType.ALBUM, alb.id)
                                        } else {
                                            onAddEntry(
                                                FolderEntryRef(
                                                    type = FolderEntryType.ALBUM,
                                                    id = alb.id,
                                                    title = alb.title,
                                                    subtitle = alb.artist,
                                                    artworkUrl = alb.thumbnailUrl.orEmpty()
                                                )
                                            )
                                        }
                                    }
                                )
                                if (idx < albums.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }

                    FolderEntryType.ARTIST -> {
                        if (artists.isEmpty()) {
                            item(key = "pick_art_empty") {
                                CatalogMessage(strings.t("Belum ada artis di pustaka.", "No artists in library yet."))
                            }
                        } else {
                            itemsIndexed(artists, key = { idx, art -> "pick_art_${art.id}_$idx" }) { idx, art ->
                                val inFolder = (FolderEntryType.ARTIST to art.id) in existingKeys
                                FolderPickerRow(
                                    title = art.name,
                                    subtitle = strings.t("Artis", "Artist"),
                                    artworkUrl = art.thumbnailUrl,
                                    isCircle = true,
                                    selected = inFolder,
                                    onToggle = {
                                        if (inFolder) {
                                            onRemoveEntry(FolderEntryType.ARTIST, art.id)
                                        } else {
                                            onAddEntry(
                                                FolderEntryRef(
                                                    type = FolderEntryType.ARTIST,
                                                    id = art.id,
                                                    title = art.name,
                                                    subtitle = strings.t("Artis", "Artist"),
                                                    artworkUrl = art.thumbnailUrl.orEmpty()
                                                )
                                            )
                                        }
                                    }
                                )
                                if (idx < artists.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderPickerRow(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    isCircle: Boolean,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val palette = rememberGlassPalette()
    val btnBg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
        animationSpec = tween(160),
        label = "picker_row_bg"
    )
    val btnFg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
        animationSpec = tween(160),
        label = "picker_row_fg"
    )

    PastelClickableSurface(
        onClick = onToggle,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        hapticOnTap = true,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isCircle) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = artworkUrl.withArtworkSize(180),
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = YonsoundIcons.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                TrackArtwork(
                    url = artworkUrl,
                    contentDescription = title,
                    modifier = Modifier.size(42.dp),
                    cornerRadius = 9.dp,
                    decodeSizePx = 144
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = CircleShape,
                color = btnBg,
                border = BorderStroke(0.9.dp, if (selected) MaterialTheme.colorScheme.primary else palette.borderColor),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (selected) YonsoundIcons.CheckSolid else YonsoundIcons.Add,
                        contentDescription = null,
                        tint = btnFg,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
