package com.yonsound.app.ui.library

import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.PlaylistAddModeHeader
import com.yonsound.app.ui.components.QuickInListFilterBar
import com.yonsound.app.ui.components.matchesTrackQuickFilter
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

@Composable
internal fun LocalMusicLibraryView(
    localAudio: LocalAudioState,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onRescan: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onPlayAll: (List<TrackItem>) -> Unit,
    onShuffleAll: (List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val addMode = LocalPlaylistAddMode.current
    var sortOption by rememberSaveable { mutableStateOf(LibrarySortOption.RECENT) }
    var selectedFolderUri by rememberSaveable { mutableStateOf<String?>(null) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var collapsed by rememberSaveable { mutableFloatStateOf(0f) }

    BackHandler(enabled = filterOpen) {
        filterQuery = ""
        filterOpen = false
    }

    val filteredTracks = remember(localAudio.tracks, selectedFolderUri, sortOption, filterQuery) {
        val folderFiltered = if (selectedFolderUri.isNullOrBlank()) {
            localAudio.tracks
        } else {
            val prefix = selectedFolderUri!!
            localAudio.tracks.filter { it.localUri?.startsWith(prefix) == true }
        }
        val base = if (filterQuery.isBlank()) {
            folderFiltered
        } else {
            folderFiltered.filter { matchesTrackQuickFilter(it, filterQuery) }
        }
        when (sortOption) {
            LibrarySortOption.TITLE -> base.sortedBy { it.title.lowercase() }
            LibrarySortOption.ARTIST -> base.sortedWith(
                compareBy<TrackItem> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            LibrarySortOption.FORMAT -> base.sortedWith(
                compareBy<TrackItem> { it.audioFormat?.lowercase() ?: "zzz" }.thenBy { it.title.lowercase() }
            )
            else -> base
        }
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        AnimatedContent(
            targetState = addMode.isActive,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "local_header_add_mode"
        ) { inAddMode ->
            if (inAddMode) {
                PlaylistAddModeHeader(
                    playlistName = addMode.activePlaylistName,
                    trackCount = addMode.trackCount,
                    onDone = addMode.onDone
                )
            } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.t("Musik Lokal", "Local Music"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = strings.songCount(filteredTracks.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (localAudio.tracks.isNotEmpty()) {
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
                    pressedScale = 0.89f,
                    hapticOnTap = true,
                    modifier = Modifier.size(36.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Search,
                        active = searchActive,
                        interactionSource = searchInteraction,
                        contentDescription = strings.search,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            val rescanInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onRescan,
                interactionSource = rescanInteraction,
                enabled = !localAudio.isScanning,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.primary,
                border = BorderStroke(0.85.dp, palette.borderColor),
                pressedScale = 0.89f,
                hapticOnTap = true,
                modifier = Modifier.size(36.dp)
            ) {
                if (localAudio.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Sync,
                        interactionSource = rescanInteraction,
                        contentDescription = strings.t("Pindai ulang", "Rescan"),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
            }
        }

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

        if (localAudio.folders.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 6.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "local_folder_all") {
                    val selected = selectedFolderUri == null
                    PastelClickableSurface(
                        onClick = { selectedFolderUri = null },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, if (selected) Color.Transparent else palette.borderColor),
                        pressedScale = 0.93f
                    ) {
                        Text(
                            text = strings.t("Semua", "All"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                        )
                    }
                }
                items(localAudio.folders, key = { it.treeUri }) { folder ->
                    val selected = selectedFolderUri == folder.treeUri
                    PastelClickableSurface(
                        onClick = { selectedFolderUri = if (selected) null else folder.treeUri },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, if (selected) Color.Transparent else palette.borderColor),
                        pressedScale = 0.93f
                    ) {
                        Text(
                            text = folder.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (filteredTracks.isNotEmpty()) {
                item(key = "local_music_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val playInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { onPlayAll(filteredTracks) },
                                interactionSource = playInteraction,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.93f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Play,
                                        active = true,
                                        interactionSource = playInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = strings.play,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            val shuffleInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { onShuffleAll(filteredTracks) },
                                interactionSource = shuffleInteraction,
                                shape = CircleShape,
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.93f,
                                hapticOnTap = true,
                                modifier = Modifier.size(34.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Shuffle,
                                    interactionSource = shuffleInteraction,
                                    contentDescription = strings.shuffle,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        LibrarySortChip(
                            selected = sortOption,
                            options = listOf(
                                LibrarySortOption.RECENT,
                                LibrarySortOption.TITLE,
                                LibrarySortOption.ARTIST,
                                LibrarySortOption.FORMAT
                            ),
                            onSelect = { sortOption = it }
                        )
                    }
                }
                itemsIndexed(
                    items = filteredTracks,
                    key = { idx, track -> "local_${track.id}_$idx" },
                    contentType = { _, _ -> "track_row" }
                ) { idx, track ->
                    GroupedGlassRowContainer(
                        index = idx,
                        totalCount = filteredTracks.size,
                        cornerRadius = 20.dp
                    ) {
                        GroupedTrackRow(
                            track = track,
                            isPlaying = track.id == activeTrackId,
                            isLiked = track.id in likedIds,
                            onClick = { onPlayTrack(track, filteredTracks) },
                            onToggleLike = { onToggleLike(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onTrackInfo = { onTrackInfo(track) }
                        )
                    }
                }
            } else {
                item(key = "local_music_empty") {
                    CatalogMessage(
                        if (filterQuery.isNotBlank()) {
                            strings.t(
                                "Tidak ada lagu cocok dengan \"${filterQuery.trim()}\".",
                                "No songs match \"${filterQuery.trim()}\"."
                            )
                        } else {
                            strings.t("Tidak ada lagu di folder ini.", "No songs in this folder.")
                        }
                    )
                }
            }
        }
    }
}
