package com.yonsound.app.ui.library

import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.PlaylistAddModeHeader
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.home.extractPrimaryArtistName
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.search.localizedLabel
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundStrings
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
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

internal enum class LibraryCategory(
    val label: String,
    val chipLabel: String,
    val icon: ImageVector
) {
    LIKED("Suka", "Suka", YonsoundIcons.FavoriteOutline),
    FOLDERS("Folder", "Folder", YonsoundIcons.FolderMusic),
    PLAYLISTS("Playlist", "Playlist", YonsoundIcons.QueueMusic),
    DOWNLOADS("Unduhan", "Unduhan", YonsoundIcons.RestoreImport),
    ARTISTS("Artis", "Artis", YonsoundIcons.Person),
    ALBUMS("Album", "Album", YonsoundIcons.Album),
    RECENT("Riwayat", "Riwayat", YonsoundIcons.History);

    fun localizedChipLabel(strings: YonsoundStrings): String = when (this) {
        LIKED -> strings.liked
        FOLDERS -> strings.t("Folder", "Folders")
        PLAYLISTS -> strings.playlists
        DOWNLOADS -> strings.t("Unduhan", "Downloads")
        ARTISTS -> strings.artists
        ALBUMS -> strings.albums
        RECENT -> strings.recent
    }

    fun dualIcon(): DualStateIcon = when (this) {
        LIKED -> YonsoundIcons.Dual.Favorite
        FOLDERS -> YonsoundIcons.Dual.FolderMusic
        PLAYLISTS -> YonsoundIcons.Dual.QueueMusic
        DOWNLOADS -> YonsoundIcons.Dual.RestoreImport
        ARTISTS -> YonsoundIcons.Dual.Person
        ALBUMS -> YonsoundIcons.Dual.Album
        RECENT -> YonsoundIcons.Dual.History
    }
}

internal enum class LibrarySortOption {
    RECENT,
    TITLE,
    ARTIST,
    DURATION,
    TRACK_COUNT,
    FORMAT;

    fun localizedLabel(strings: YonsoundStrings): String = when (this) {
        RECENT -> strings.sortRecent
        TITLE -> strings.sortTitle
        ARTIST -> strings.sortArtist
        DURATION -> strings.sortDuration
        TRACK_COUNT -> strings.t("Jumlah lagu", "Song count")
        FORMAT -> strings.t("Format", "Format")
    }
}

internal data class LibraryAlbumSummary(
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val tracks: List<TrackItem>
)

internal data class LibraryArtistEntry(
    val artist: ArtistItem,
    val isLiked: Boolean,
    val trackCount: Int
)

internal data class LibraryAlbumEntry(
    val album: AlbumItem,
    val isSaved: Boolean,
    val tracks: List<TrackItem>
)

internal val FilterChipOrder = listOf(
    null,
    LibraryCategory.PLAYLISTS,
    LibraryCategory.ARTISTS,
    LibraryCategory.ALBUMS,
    LibraryCategory.LIKED,
    LibraryCategory.RECENT
)

/**
 * Redesigned Tab 2 — `Pustaka` (Solid Pastel Blue Mist, compact, alive, zero dead empty space):
 * - Uniform ~12% portrait header ("Pustaka") + compact round action buttons (Sync YT Music when signed in, Import/Backup, + Buat)
 * - In-place Blue Mist capsule quick filter chips: Semua · Playlist · Artis · Album · Disukai · Riwayat
 * - Mode `Semua`: 2-column shortcut row (Lagu Disukai + Rekap Musik), Artis Favorit strip, Album Tersimpan shelf,
 *   UNIFIED Playlist list (local, imported & YT Music in one clean list), and Baru Diputar grouped card
 * - Dedicated filter modes with adaptive 2-4 column grids on tablet / landscape
 */
@Composable
internal fun MinimalLibraryScreen(
    library: LibraryState,
    auth: AuthState,
    hasRewindHistory: Boolean,
    layout: YonsoundLayoutSpec,
    selectedCategory: LibraryCategory?,
    activeTrackId: String?,
    likedIds: Set<String>,
    onSelectCategory: (LibraryCategory?) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtistByName: (String, String?) -> Unit,
    onOpenRewind: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportPublicUrl: () -> Unit,
    onOpenYtLogin: () -> Unit,
    onSyncYtMusic: () -> Unit,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    localTracks: List<TrackItem> = emptyList(),
    localAudio: LocalAudioState = LocalAudioState(),
    onRescanLocalMusic: () -> Unit = {},
    onOpenAlbum: (AlbumItem) -> Unit = {},
    onOpenArtist: (ArtistItem) -> Unit = { onOpenArtistByName(it.name, it.thumbnailUrl) },
    onPlayPlaylist: (List<TrackItem>) -> Unit = { if (it.isNotEmpty()) onPlayTrack(it.first(), it) },
    onImportPlaylistFile: (() -> Unit)? = null,
    onExportBackup: (() -> Unit)? = null,
    onRestoreBackup: (() -> Unit)? = null,
    onTogglePinPlaylist: (PlaylistItem) -> Unit = {},
    onTrackInfo: ((TrackItem) -> Unit)? = null,
    offlineDownloads: OfflineDownloadState = OfflineDownloadState(),
    onCreateFolder: ((String) -> Unit)? = null,
    onOpenFolder: (String) -> Unit = {},
    onPlayFolder: (LibraryFolder) -> Unit = {},
    onTogglePinFolder: (LibraryFolder) -> Unit = {},
    onDownloadTrack: ((TrackItem) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    onDeleteAllDownloads: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val addMode = LocalPlaylistAddMode.current
    val uiContext = LocalContext.current
    val uiPrefs = remember(uiContext) {
        uiContext.getSharedPreferences("yonsound_ui_prefs", Context.MODE_PRIVATE)
    }
    var collapsed by rememberSaveable { mutableFloatStateOf(0f) }
    var importMenuExpanded by remember { mutableStateOf(false) }
    var createMenuExpanded by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showLocalMusicView by rememberSaveable { mutableStateOf(false) }
    var playlistGridLayout by remember { mutableStateOf(uiPrefs.getBoolean("lib_playlist_grid", false)) }
    var playlistSort by rememberSaveable { mutableStateOf(LibrarySortOption.RECENT) }
    var artistSort by rememberSaveable { mutableStateOf(LibrarySortOption.RECENT) }
    var albumSort by rememberSaveable { mutableStateOf(LibrarySortOption.RECENT) }
    var trackSort by rememberSaveable { mutableStateOf(LibrarySortOption.RECENT) }
    var localInfoTrack by remember { mutableStateOf<TrackItem?>(null) }
    val hasLocalMusicReady = localAudio.enabled && localAudio.tracks.isNotEmpty()
    val hasFolders = library.folders.isNotEmpty()
    val hasDownloads = offlineDownloads.entries.isNotEmpty()
    val visibleCategories = remember(hasFolders, hasDownloads) {
        buildList<LibraryCategory?> {
            add(null)
            if (hasFolders) add(LibraryCategory.FOLDERS)
            add(LibraryCategory.PLAYLISTS)
            if (hasDownloads) add(LibraryCategory.DOWNLOADS)
            add(LibraryCategory.ARTISTS)
            add(LibraryCategory.ALBUMS)
            add(LibraryCategory.LIKED)
            add(LibraryCategory.RECENT)
        }
    }
    LaunchedEffect(hasLocalMusicReady) {
        if (!hasLocalMusicReady && showLocalMusicView) {
            showLocalMusicView = false
        }
    }
    LaunchedEffect(selectedCategory, hasFolders, hasDownloads) {
        if ((selectedCategory == LibraryCategory.FOLDERS && !hasFolders) ||
            (selectedCategory == LibraryCategory.DOWNLOADS && !hasDownloads)
        ) {
            onSelectCategory(null)
        }
    }
    BackHandler(enabled = showLocalMusicView) {
        showLocalMusicView = false
    }
    val handleTrackInfo: (TrackItem) -> Unit = { track ->
        if (onTrackInfo != null) onTrackInfo(track) else localInfoTrack = track
    }
    val onTogglePlaylistGrid: () -> Unit = {
        val next = !playlistGridLayout
        playlistGridLayout = next
        uiPrefs.edit().putBoolean("lib_playlist_grid", next).apply()
    }

    val hasExtendedImportMenu = onImportPlaylistFile != null || onExportBackup != null || onRestoreBackup != null

    val unifiedTrackPool = remember(library.likedTracks, library.recentTracks, library.playlists, localTracks) {
        (library.likedTracks + library.recentTracks + library.playlists.flatMap { it.tracks } + localTracks)
            .distinctBy { it.id }
    }

    val mergedArtists = remember(library.likedArtists, unifiedTrackPool, library.playCounts) {
        val tracksByArtistKey = LinkedHashMap<String, Pair<String, MutableList<TrackItem>>>()
        for (track in unifiedTrackPool) {
            val clean = extractPrimaryArtistName(track.artist) ?: continue
            val key = normalizeArtistKey(clean)
            if (key.isBlank()) continue
            val bucket = tracksByArtistKey.getOrPut(key) { clean to mutableListOf() }
            if (bucket.second.none { it.id == track.id }) bucket.second += track
        }

        val result = mutableListOf<LibraryArtistEntry>()
        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>()

        // 1. Explicitly liked artists come FIRST
        for (liked in library.likedArtists) {
            val nameKey = normalizeArtistKey(liked.name)
            val idKey = liked.id.trim()
            if (nameKey.isNotBlank()) seenKeys += nameKey
            if (idKey.isNotBlank()) seenIds += idKey
            val poolTracks = tracksByArtistKey[nameKey]?.second.orEmpty()
            val resolvedThumb = liked.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: poolTracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            result += LibraryArtistEntry(
                artist = liked.copy(thumbnailUrl = resolvedThumb),
                isLiked = true,
                trackCount = poolTracks.size
            )
        }

        // 2. Frequently played / library / local artists
        val derived = tracksByArtistKey.entries
            .filter { (key, _) -> key !in seenKeys }
            .map { (key, pair) ->
                val (displayName, tracks) = pair
                val playWeight = tracks.sumOf { (library.playCounts[it.id] ?: 0) + 1 }
                val artistItem = ArtistItem(
                    id = "lib_$key",
                    name = displayName,
                    thumbnailUrl = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                )
                Triple(artistItem, tracks.size, playWeight)
            }
            .filter { (artist, _, _) -> artist.id !in seenIds }
            .sortedWith(compareByDescending<Triple<ArtistItem, Int, Int>> { it.third }.thenByDescending { it.second })

        for ((artist, count, _) in derived) {
            result += LibraryArtistEntry(
                artist = artist,
                isLiked = false,
                trackCount = count
            )
        }
        result
    }

    val mergedAlbums = remember(library.savedAlbums, unifiedTrackPool) {
        val groupedByAlbumKey = LinkedHashMap<String, MutableList<TrackItem>>()
        for (track in unifiedTrackPool) {
            val albumName = track.album?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val key = "${albumName.lowercase()}::${normalizeArtistKey(track.artist)}"
            groupedByAlbumKey.getOrPut(key) { mutableListOf() }.add(track)
        }

        val result = mutableListOf<LibraryAlbumEntry>()
        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>()

        // 1. Explicitly saved albums come FIRST
        for (saved in library.savedAlbums) {
            val key = "${saved.title.trim().lowercase()}::${normalizeArtistKey(saved.artist)}"
            val idKey = saved.id.trim()
            seenKeys += key
            if (idKey.isNotBlank()) seenIds += idKey
            val matchingTracks = groupedByAlbumKey[key].orEmpty()
            val resolvedThumb = saved.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: matchingTracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            result += LibraryAlbumEntry(
                album = saved.copy(thumbnailUrl = resolvedThumb),
                isSaved = true,
                tracks = matchingTracks
            )
        }

        // 2. Albums inferred from library + local tracks
        for ((key, tracks) in groupedByAlbumKey) {
            if (key in seenKeys || tracks.isEmpty()) continue
            val first = tracks.first()
            val albumTitle = first.album?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val derivedId = "lib_album_${key.hashCode().toUInt()}"
            if (derivedId in seenIds) continue
            val thumb = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            result += LibraryAlbumEntry(
                album = AlbumItem(
                    id = derivedId,
                    title = albumTitle,
                    artist = extractPrimaryArtistName(first.artist) ?: first.artist,
                    thumbnailUrl = thumb,
                    type = "Album"
                ),
                isSaved = false,
                tracks = tracks
            )
        }
        result
    }

    // Pinned playlists ALWAYS remain at the top regardless of sort selection
    val sortedPlaylists = remember(library.playlists, playlistSort) {
        val comparator = when (playlistSort) {
            LibrarySortOption.TITLE -> compareByDescending<PlaylistItem> { it.isPinned }
                .thenBy { it.title.lowercase() }
            LibrarySortOption.TRACK_COUNT -> compareByDescending<PlaylistItem> { it.isPinned }
                .thenByDescending { it.tracks.size }
                .thenBy { it.title.lowercase() }
            else -> compareByDescending<PlaylistItem> { it.isPinned }
                .thenByDescending { it.updatedAtEpochMs }
        }
        library.playlists.sortedWith(comparator)
    }

    val sortedArtists = remember(mergedArtists, artistSort) {
        when (artistSort) {
            LibrarySortOption.TITLE -> mergedArtists.sortedBy { it.artist.name.lowercase() }
            else -> mergedArtists
        }
    }

    val sortedAlbums = remember(mergedAlbums, albumSort) {
        when (albumSort) {
            LibrarySortOption.TITLE -> mergedAlbums.sortedBy { it.album.title.lowercase() }
            LibrarySortOption.ARTIST -> mergedAlbums.sortedWith(
                compareBy<LibraryAlbumEntry> { it.album.artist.lowercase() }
                    .thenBy { it.album.title.lowercase() }
            )
            else -> mergedAlbums
        }
    }

    val playlistsById = remember(library.playlists) {
        library.playlists.associateBy { it.id }
    }

    if (showLocalMusicView && hasLocalMusicReady) {
        LocalMusicLibraryView(
            localAudio = localAudio,
            activeTrackId = activeTrackId,
            likedIds = likedIds,
            onBack = { showLocalMusicView = false },
            onRescan = onRescanLocalMusic,
            onPlayTrack = onPlayTrack,
            onPlayAll = { tracks -> onPlayPlaylist(tracks) },
            onShuffleAll = { tracks ->
                if (tracks.isNotEmpty()) {
                    val shuffled = tracks.shuffled()
                    onPlayTrack(shuffled.first(), shuffled)
                }
            },
            onToggleLike = onToggleLike,
            onAddToQueue = onAddToQueue,
            onPlayNext = onPlayNext,
            onAddToPlaylist = onAddToPlaylist,
            onTrackInfo = handleTrackInfo
        )
        localInfoTrack?.let { infoTrack ->
            TrackInfoSheet(
                track = infoTrack,
                onDismiss = { localInfoTrack = null }
            )
        }
        return
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        // Uniform compact header (seamlessly morphs into PlaylistAddModeHeader when A.14 Add Mode is active)
        AnimatedContent(
            targetState = addMode.isActive,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "library_header_add_mode"
        ) { isAddMode ->
            if (isAddMode) {
                PlaylistAddModeHeader(
                    playlistName = addMode.activePlaylistName,
                    trackCount = addMode.trackCount,
                    onDone = addMode.onDone
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.library,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    // Compact YT Music Sync icon button (ONLY when signed in)
                    if (auth.isSignedIn) {
                        val syncInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = onSyncYtMusic,
                            interactionSource = syncInteraction,
                            enabled = !auth.isSyncing,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.primary,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            if (auth.isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Sync,
                                    active = auth.isSyncing,
                                    interactionSource = syncInteraction,
                                    contentDescription = strings.sync,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Conditional Local Music Folder round button (ONLY when local music is enabled & has local tracks)
                    if (hasLocalMusicReady) {
                        val folderInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { showLocalMusicView = true },
                            interactionSource = folderInteraction,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.FolderMusic,
                                active = showLocalMusicView,
                                interactionSource = folderInteraction,
                                contentDescription = strings.t("Musik Lokal", "Local Music"),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // Import / Backup round button
                    Box {
                        val importInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = {
                                if (hasExtendedImportMenu) {
                                    importMenuExpanded = true
                                } else {
                                    onImportPublicUrl()
                                }
                            },
                            interactionSource = importInteraction,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, palette.borderColor),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Link,
                                active = importMenuExpanded,
                                interactionSource = importInteraction,
                                contentDescription = strings.importAction,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        if (hasExtendedImportMenu && importMenuExpanded) {
                            DropdownMenu(
                                expanded = importMenuExpanded,
                                onDismissRequest = { importMenuExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                DropdownMenuItem(
                                    text = { Text(strings.t("Impor URL", "Import URL")) },
                                    leadingIcon = {
                                        Icon(YonsoundIcons.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        importMenuExpanded = false
                                        onImportPublicUrl()
                                    }
                                )
                                if (onImportPlaylistFile != null) {
                                    DropdownMenuItem(
                                        text = { Text(strings.t("Impor file (.m3u8 / .txt)", "Import file (.m3u8 / .txt)")) },
                                        leadingIcon = {
                                            Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            importMenuExpanded = false
                                            onImportPlaylistFile()
                                        }
                                    )
                                }
                                if (onExportBackup != null || onRestoreBackup != null) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                                if (onExportBackup != null) {
                                    DropdownMenuItem(
                                        text = { Text(strings.t("Cadangkan (.json)", "Backup (.json)")) },
                                        leadingIcon = {
                                            Icon(YonsoundIcons.BackupExport, contentDescription = null, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            importMenuExpanded = false
                                            onExportBackup()
                                        }
                                    )
                                }
                                if (onRestoreBackup != null) {
                                    DropdownMenuItem(
                                        text = { Text(strings.t("Pulihkan (.json)", "Restore (.json)")) },
                                        leadingIcon = {
                                            Icon(YonsoundIcons.RestoreImport, contentDescription = null, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            importMenuExpanded = false
                                            onRestoreBackup()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Combined + Create Playlist / Create Folder button (0 extra space when no folders)
                    Box {
                        val createInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = {
                                if (onCreateFolder != null) {
                                    createMenuExpanded = true
                                } else {
                                    onCreatePlaylist()
                                }
                            },
                            interactionSource = createInteraction,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            pressedScale = 0.89f,
                            hapticOnTap = true,
                            modifier = Modifier.size(36.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Add,
                                active = createMenuExpanded,
                                interactionSource = createInteraction,
                                contentDescription = strings.create,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (onCreateFolder != null && createMenuExpanded) {
                            DropdownMenu(
                                expanded = createMenuExpanded,
                                onDismissRequest = { createMenuExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                DropdownMenuItem(
                                    text = { Text(strings.t("Buat playlist", "Create playlist")) },
                                    leadingIcon = {
                                        Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        createMenuExpanded = false
                                        onCreatePlaylist()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.t("Buat folder", "Create folder")) },
                                    leadingIcon = {
                                        Icon(YonsoundIcons.FolderMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        createMenuExpanded = false
                                        showCreateFolderDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Filter Chips (Blue Mist capsules; Folder & Downloads chips appear automatically when non-empty)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(visibleCategories, key = { it?.name ?: "ALL" }) { category ->
                val isSelected = selectedCategory == category
                val chipBg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else palette.fillBase,
                    animationSpec = tween(180),
                    label = "lib_chip_bg"
                )
                val chipFg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    animationSpec = tween(180),
                    label = "lib_chip_fg"
                )
                val chipBorder by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else palette.borderColor,
                    animationSpec = tween(180),
                    label = "lib_chip_border"
                )
                val chipInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onSelectCategory(category) },
                    interactionSource = chipInteraction,
                    shape = CircleShape,
                    color = chipBg,
                    contentColor = chipFg,
                    border = BorderStroke(0.85.dp, chipBorder),
                    pressedScale = 0.94f,
                    hapticOnTap = true
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (category != null) {
                            PressableDualStateIcon(
                                icon = category.dualIcon(),
                                active = isSelected,
                                interactionSource = chipInteraction,
                                contentDescription = null,
                                tint = chipFg,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = category?.localizedChipLabel(strings) ?: strings.t("Semua", "All"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Smooth in-place content switching between All & dedicated filter modes
        AnimatedContent(
            targetState = selectedCategory,
            transitionSpec = { YonsoundMotion.contentStateTransition() },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            label = "library_filter_content"
        ) { activeFilter ->
            when (activeFilter) {
                null -> LibraryOverviewContent(
                    library = library,
                    auth = auth,
                    hasRewindHistory = hasRewindHistory,
                    layout = layout,
                    artists = mergedArtists,
                    albums = mergedAlbums,
                    playlists = sortedPlaylists,
                    playlistSort = playlistSort,
                    onSelectPlaylistSort = { playlistSort = it },
                    playlistGridLayout = playlistGridLayout,
                    onTogglePlaylistGrid = onTogglePlaylistGrid,
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    onSelectCategory = onSelectCategory,
                    onOpenLiked = onOpenLiked,
                    onOpenPlaylist = onOpenPlaylist,
                    onPlayPlaylist = onPlayPlaylist,
                    onTogglePinPlaylist = onTogglePinPlaylist,
                    onOpenArtist = onOpenArtist,
                    onOpenAlbum = onOpenAlbum,
                    onOpenRewind = onOpenRewind,
                    onCreatePlaylist = onCreatePlaylist,
                    onOpenYtLogin = onOpenYtLogin,
                    onPlayTrack = onPlayTrack,
                    onToggleLike = onToggleLike,
                    onAddToQueue = onAddToQueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onTrackInfo = handleTrackInfo,
                    folders = library.folders,
                    offlineDownloads = offlineDownloads,
                    onOpenFolder = onOpenFolder,
                    onPlayFolder = onPlayFolder,
                    onTogglePinFolder = onTogglePinFolder,
                    onDownloadTrack = onDownloadTrack,
                    onCancelDownload = onCancelDownload,
                    onDeleteDownload = onDeleteDownload
                )

                LibraryCategory.FOLDERS -> LibraryFoldersFilterContent(
                    folders = library.folders,
                    playlistsById = playlistsById,
                    sortOption = playlistSort,
                    onSelectSort = { playlistSort = it },
                    gridLayout = playlistGridLayout,
                    onToggleGridLayout = onTogglePlaylistGrid,
                    layout = layout,
                    onOpenFolder = onOpenFolder,
                    onPlayFolder = onPlayFolder,
                    onTogglePinFolder = onTogglePinFolder,
                    onCreateFolderClick = onCreateFolder?.let { { showCreateFolderDialog = true } }
                )

                LibraryCategory.PLAYLISTS -> LibraryPlaylistsFilterContent(
                    playlists = sortedPlaylists,
                    sortOption = playlistSort,
                    onSelectSort = { playlistSort = it },
                    gridLayout = playlistGridLayout,
                    onToggleGridLayout = onTogglePlaylistGrid,
                    layout = layout,
                    onOpenPlaylist = onOpenPlaylist,
                    onPlayPlaylist = onPlayPlaylist,
                    onTogglePinPlaylist = onTogglePinPlaylist,
                    onCreatePlaylist = onCreatePlaylist,
                    folders = library.folders,
                    onOpenFolder = onOpenFolder,
                    onPlayFolder = onPlayFolder,
                    onTogglePinFolder = onTogglePinFolder
                )

                LibraryCategory.DOWNLOADS -> DownloadsLibraryView(
                    offlineDownloads = offlineDownloads,
                    sortOption = trackSort,
                    onSelectSort = { trackSort = it },
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    onPlayTrack = onPlayTrack,
                    onPlayAll = { tracks -> onPlayPlaylist(tracks) },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onPlayTrack(shuffled.first(), shuffled)
                        }
                    },
                    onToggleLike = onToggleLike,
                    onAddToQueue = onAddToQueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onTrackInfo = handleTrackInfo,
                    onDownloadTrack = onDownloadTrack,
                    onCancelDownload = onCancelDownload,
                    onDeleteDownload = onDeleteDownload,
                    onDeleteAllDownloads = onDeleteAllDownloads
                )

                LibraryCategory.ARTISTS -> LibraryArtistsFilterContent(
                    artists = sortedArtists,
                    sortOption = artistSort,
                    onSelectSort = { artistSort = it },
                    layout = layout,
                    onOpenArtist = onOpenArtist
                )

                LibraryCategory.ALBUMS -> LibraryAlbumsFilterContent(
                    albums = sortedAlbums,
                    sortOption = albumSort,
                    onSelectSort = { albumSort = it },
                    layout = layout,
                    onOpenAlbum = onOpenAlbum
                )

                LibraryCategory.LIKED -> LibraryTrackListFilterContent(
                    tracks = library.likedTracks,
                    sortOption = trackSort,
                    onSelectSort = { trackSort = it },
                    emptyMessage = strings.t("Belum ada lagu disukai.", "No liked songs yet."),
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    allLiked = true,
                    onPlayTrack = onPlayTrack,
                    onPlayAll = { tracks -> onPlayPlaylist(tracks) },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onPlayTrack(shuffled.first(), shuffled)
                        }
                    },
                    onToggleLike = onToggleLike,
                    onAddToQueue = onAddToQueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onTrackInfo = handleTrackInfo,
                    offlineDownloads = offlineDownloads,
                    onDownloadTrack = onDownloadTrack,
                    onCancelDownload = onCancelDownload,
                    onDeleteDownload = onDeleteDownload
                )

                LibraryCategory.RECENT -> LibraryTrackListFilterContent(
                    tracks = library.recentTracks,
                    sortOption = trackSort,
                    onSelectSort = { trackSort = it },
                    emptyMessage = strings.t("Belum ada riwayat.", "No recent plays."),
                    activeTrackId = activeTrackId,
                    likedIds = likedIds,
                    allLiked = false,
                    onPlayTrack = onPlayTrack,
                    onPlayAll = { tracks -> onPlayPlaylist(tracks) },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onPlayTrack(shuffled.first(), shuffled)
                        }
                    },
                    onToggleLike = onToggleLike,
                    onAddToQueue = onAddToQueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onTrackInfo = handleTrackInfo,
                    offlineDownloads = offlineDownloads,
                    onDownloadTrack = onDownloadTrack,
                    onCancelDownload = onCancelDownload,
                    onDeleteDownload = onDeleteDownload
                )
            }
        }
    }

    if (showCreateFolderDialog && onCreateFolder != null) {
        TextInputDialog(
            title = strings.t("Buat folder", "Create folder"),
            label = strings.t("Nama folder", "Folder name"),
            confirmText = strings.create,
            onConfirm = { name ->
                onCreateFolder(name)
                showCreateFolderDialog = false
            },
            onDismiss = { showCreateFolderDialog = false }
        )
    }

    localInfoTrack?.let { infoTrack ->
        TrackInfoSheet(
            track = infoTrack,
            onDismiss = { localInfoTrack = null }
        )
    }
}

@Composable
internal fun LibrarySortChip(
    selected: LibrarySortOption,
    options: List<LibrarySortOption>,
    onSelect: (LibrarySortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    var expanded by remember { mutableStateOf(false) }
    val isActive = selected != LibrarySortOption.RECENT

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
            pressedScale = 0.93f,
            hapticOnTap = true
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Sort,
                    active = isActive || expanded,
                    interactionSource = sortInteraction,
                    contentDescription = strings.sort,
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = selected.localizedLabel(strings),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
        if (expanded) {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                options.forEach { option ->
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
}

