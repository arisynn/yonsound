package com.yonsound.app.ui.library

import com.yonsound.app.R
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.formatStorageBytes
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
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
import com.yonsound.app.ui.player.MiniPeekingVinylCover
import androidx.compose.ui.draw.shadow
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
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

@Composable
internal fun LibraryOverviewContent(
    library: LibraryState,
    auth: AuthState,
    hasRewindHistory: Boolean,
    layout: YonsoundLayoutSpec,
    artists: List<LibraryArtistEntry>,
    albums: List<LibraryAlbumEntry>,
    playlists: List<PlaylistItem>,
    playlistSort: LibrarySortOption,
    onSelectPlaylistSort: (LibrarySortOption) -> Unit,
    playlistGridLayout: Boolean,
    onTogglePlaylistGrid: () -> Unit,
    activeTrackId: String?,
    likedIds: Set<String>,
    onSelectCategory: (LibraryCategory?) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onPlayPlaylist: (List<TrackItem>) -> Unit,
    onTogglePinPlaylist: (PlaylistItem) -> Unit,
    onOpenArtist: (ArtistItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onOpenRewind: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenYtLogin: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit,
    folders: List<LibraryFolder> = emptyList(),
    offlineDownloads: OfflineDownloadState = OfflineDownloadState(),
    onOpenFolder: (String) -> Unit = {},
    onPlayFolder: (LibraryFolder) -> Unit = {},
    onTogglePinFolder: (LibraryFolder) -> Unit = {},
    onDownloadTrack: ((TrackItem) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState()
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val playlistsById = remember(playlists) { playlists.associateBy { it.id } }
    val unifiedCollections = remember(folders, playlists, playlistSort) {
        mergeFoldersAndPlaylists(folders, playlists, playlistSort)
    }
    val downloadsById = remember(offlineDownloads.entries) {
        offlineDownloads.entries.associateBy { it.track.id }
    }
    val completedOfflineTracks = remember(offlineDownloads.entries) {
        offlineDownloads.entries
            .filter { it.status == OfflineDownloadStatus.COMPLETED }
            .map { it.track }
    }
    val activeOfflineCount = remember(offlineDownloads.entries) {
        offlineDownloads.entries.count {
            it.status == OfflineDownloadStatus.DOWNLOADING || it.status == OfflineDownloadStatus.QUEUED
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Elevated Blue Mist Duo Cards: Disukai (Sleeve + Peeking Vinyl) & Rekap (Rewind)
        item(key = "lib_shortcuts_row") {
            val metrics = LocalYonsoundMetrics.current
            val compactShortcut = metrics.isNarrowWidth || metrics.uiScale < 0.92f || metrics.fontScale > 1.15f
            val shortcutArtSize = if (compactShortcut) 40.dp else 50.dp
            val shortcutPadH = if (compactShortcut) 12.dp else 14.dp
            val shortcutPadV = if (compactShortcut) 12.dp else 14.dp

            ProvideClampedFontScale(1.15f) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Liked Blue Mist Sleeve card
                    val likedCardInteraction = remember { MutableInteractionSource() }
                    val likedThumb = library.likedTracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                    PastelClickableSurface(
                        onClick = onOpenLiked,
                        interactionSource = likedCardInteraction,
                        shape = RoundedCornerShape(24.dp),
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, palette.borderColor.copy(alpha = 0.65f)),
                        pressedScale = 0.97f,
                        hapticOnTap = true,
                        contentAlignment = Alignment.TopStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = shortcutPadH, vertical = shortcutPadV),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (!likedThumb.isNullOrBlank() && !compactShortcut) {
                                    MiniPeekingVinylCover(
                                        artworkUrl = likedThumb,
                                        contentDescription = strings.liked,
                                        isDark = palette.isDark,
                                        sleeveSize = shortcutArtSize,
                                        cornerRadius = 14.dp,
                                        peekOffset = 14.dp
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(shortcutArtSize)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.Favorite,
                                            active = true,
                                            interactionSource = likedCardInteraction,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }

                                if (library.likedTracks.isNotEmpty()) {
                                    val likedPlayInteraction = remember { MutableInteractionSource() }
                                    PastelClickableSurface(
                                        onClick = { onPlayPlaylist(library.likedTracks) },
                                        interactionSource = likedPlayInteraction,
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        pressedScale = 0.88f,
                                        hapticOnTap = true,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .shadow(
                                                elevation = 6.dp,
                                                shape = CircleShape,
                                                ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                            )
                                    ) {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.Play,
                                            active = true,
                                            interactionSource = likedPlayInteraction,
                                            contentDescription = strings.play,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.liked,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (library.likedTracks.isEmpty()) strings.t("Belum ada lagu", "No songs yet") else strings.songCount(library.likedTracks.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Recap Blue Mist card
                    PastelClickableSurface(
                        onClick = onOpenRewind,
                        shape = RoundedCornerShape(24.dp),
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, palette.borderColor.copy(alpha = 0.65f)),
                        pressedScale = 0.97f,
                        hapticOnTap = true,
                        contentAlignment = Alignment.TopStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = shortcutPadH, vertical = shortcutPadV),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(shortcutArtSize)
                                        .clip(RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_launcher_background),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Image(
                                        painter = painterResource(R.drawable.ic_launcher_foreground),
                                        contentDescription = null,
                                        modifier = Modifier.size(if (compactShortcut) 32.dp else 40.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = YonsoundIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.recap,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (hasRewindHistory) strings.t("Kilas balik musikmu", "Your listening story") else strings.t("Mulai mendengarkan", "Start listening"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1b. Conditional Compact Offline Downloads shortcut card (0 space when empty!)
        if (offlineDownloads.entries.isNotEmpty()) {
            item(key = "lib_downloads_shortcut") {
                val dlCardInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onSelectCategory(LibraryCategory.DOWNLOADS) },
                    interactionSource = dlCardInteraction,
                    shape = RoundedCornerShape(18.dp),
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.98f,
                    hapticOnTap = true,
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            if (activeOfflineCount > 0) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(17.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.RestoreImport,
                                    active = completedOfflineTracks.isNotEmpty(),
                                    interactionSource = dlCardInteraction,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = strings.t("Unduhan", "Downloads"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dlSub = buildString {
                                append(strings.songCount(completedOfflineTracks.size))
                                if (offlineDownloads.totalSizeBytes > 0L) {
                                    append(" · ")
                                    append(formatStorageBytes(offlineDownloads.totalSizeBytes))
                                }
                                if (activeOfflineCount > 0) {
                                    append(" · ")
                                    append(strings.t("$activeOfflineCount mengunduh", "$activeOfflineCount downloading"))
                                }
                            }
                            Text(
                                text = dlSub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (completedOfflineTracks.isNotEmpty()) {
                            val playDlInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { onPlayPlaylist(completedOfflineTracks) },
                                interactionSource = playDlInteraction,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.88f,
                                hapticOnTap = true,
                                modifier = Modifier.size(30.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Play,
                                    interactionSource = playDlInteraction,
                                    contentDescription = strings.play,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Icon(
                            imageVector = YonsoundIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 2. Artists horizontal strip
        if (artists.isNotEmpty()) {
            item(key = "lib_artists_strip") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibrarySectionHeader(
                        title = strings.artists,
                        actionLabel = if (artists.size > 4) strings.t("Semua", "All") else null,
                        onAction = { onSelectCategory(LibraryCategory.ARTISTS) }
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(artists.take(12), key = { "ov_art_${it.artist.id}_${it.artist.name}" }) { entry ->
                            LibraryArtistStripTile(
                                entry = entry,
                                onClick = { onOpenArtist(entry.artist) }
                            )
                        }
                    }
                }
            }
        }

        // 3. Albums horizontal shelf
        if (albums.isNotEmpty()) {
            item(key = "lib_albums_shelf") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibrarySectionHeader(
                        title = strings.albums,
                        actionLabel = if (albums.size > 3) strings.t("Semua", "All") else null,
                        onAction = { onSelectCategory(LibraryCategory.ALBUMS) }
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(albums.take(12), key = { "ov_alb_${it.album.id}" }) { entry ->
                            LibraryAlbumCard(
                                entry = entry,
                                onClick = { onOpenAlbum(entry.album) },
                                modifier = Modifier.width(128.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. Unified Playlists & Folders (pinned ALWAYS first + compact Sort control — zero extra section)
        item(key = "lib_unified_playlists") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (folders.isNotEmpty()) {
                            strings.t("Playlist & Folder", "Playlists & Folders")
                        } else {
                            strings.playlists
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (unifiedCollections.size > 1) {
                        LibrarySortChip(
                            selected = playlistSort,
                            options = listOf(LibrarySortOption.RECENT, LibrarySortOption.TITLE, LibrarySortOption.TRACK_COUNT),
                            onSelect = onSelectPlaylistSort
                        )
                    }
                    if (unifiedCollections.isNotEmpty()) {
                        PlaylistLayoutToggleButton(
                            isGrid = playlistGridLayout,
                            onToggle = onTogglePlaylistGrid
                        )
                    }
                    if (unifiedCollections.size > 5) {
                        PastelClickableSurface(
                            onClick = { onSelectCategory(LibraryCategory.PLAYLISTS) },
                            shape = CircleShape,
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.primary,
                            pressedScale = 0.94f
                        ) {
                            Text(
                                text = strings.t("Semua", "All"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (unifiedCollections.isEmpty()) {
                    val emptyCreateInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onCreatePlaylist,
                        interactionSource = emptyCreateInteraction,
                        shape = RoundedCornerShape(18.dp),
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.9.dp, palette.borderColor),
                        pressedScale = 0.985f,
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Add,
                                    interactionSource = emptyCreateInteraction,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = strings.t("Buat playlist", "Create playlist"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    val visibleItems = unifiedCollections.take(if (layout.isExpandedWidth) 8 else 6)
                    if (playlistGridLayout) {
                        val cols = when {
                            layout.widthDp >= 900.dp -> 4
                            layout.widthDp >= 600.dp -> 3
                            else -> 2
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            visibleItems.chunked(cols).forEach { row ->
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
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                        ) {
                            visibleItems.forEachIndexed { idx, entry ->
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
                                if (idx < visibleItems.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Recent (compact 4-5 recent tracks inside one grouped pastel card)
        if (library.recentTracks.isNotEmpty()) {
            item(key = "lib_recent_preview") {
                val recentSlice = library.recentTracks.take(5)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibrarySectionHeader(
                        title = strings.recent,
                        actionLabel = if (library.recentTracks.size > 5) strings.t("Semua", "All") else null,
                        onAction = { onSelectCategory(LibraryCategory.RECENT) }
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                    ) {
                        recentSlice.forEachIndexed { idx, track ->
                            GroupedTrackRow(
                                track = track,
                                isPlaying = track.id == activeTrackId,
                                isLiked = track.id in likedIds,
                                onClick = { onPlayTrack(track, library.recentTracks) },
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
                            if (idx < recentSlice.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Subtle single-line YT Music connect link when not signed in
        if (!auth.isSignedIn) {
            item(key = "lib_yt_subtle_link") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val ytConnectInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onOpenYtLogin,
                        interactionSource = ytConnectInteraction,
                        shape = CircleShape,
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        pressedScale = 0.96f
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Sync,
                                interactionSource = ytConnectInteraction,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = strings.t("Hubungkan YouTube Music", "Connect YouTube Music"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun LibrarySectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            PastelClickableSurface(
                onClick = onAction,
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                pressedScale = 0.94f
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

