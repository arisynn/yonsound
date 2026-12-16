package com.yonsound.engine.library

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundCatalogClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/**
 * Atomic JSON-backed store for local playlists, synced YouTube Music playlists,
 * liked tracks, and recently played tracks.
 */
internal class LocalLibraryStore(
    private val storageFile: File? = null
) {
    private val _state = MutableStateFlow(loadFromDisk())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    @Synchronized
    fun createPlaylist(
        title: String,
        tracks: List<TrackItem> = emptyList(),
        source: PlaylistSource = PlaylistSource.LOCAL,
        subtitle: String? = null,
        remoteId: String? = null
    ): PlaylistItem {
        val cleanTitle = title.trim().ifBlank { "Playlist Baru" }
        val now = System.currentTimeMillis()
        val playlist = PlaylistItem(
            id = "pl_${UUID.randomUUID().toString().take(8)}",
            title = cleanTitle,
            subtitle = subtitle,
            thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl,
            tracks = tracks.distinctBy { it.id },
            source = source,
            remoteId = remoteId,
            updatedAtEpochMs = now
        )
        update { it.copy(playlists = sortPlaylistsPinnedFirst(listOf(playlist) + it.playlists)) }
        return playlist
    }

    @Synchronized
    fun upsertImportedPlaylist(
        remoteId: String?,
        title: String,
        tracks: List<TrackItem>,
        subtitle: String? = null
    ): Pair<PlaylistItem, Boolean> {
        val normalizedRemote = remoteId?.trim()?.removePrefix("VL")?.takeIf { it.isNotBlank() }
        val cleanTracks = tracks.distinctBy { it.id }
        val cleanTitle = title.trim().ifBlank { "Playlist Publik" }
        val now = System.currentTimeMillis()
        if (normalizedRemote != null) {
            var updatedItem: PlaylistItem? = null
            update { current ->
                val mapped = current.playlists.map { pl ->
                    val plRemote = pl.remoteId?.trim()?.removePrefix("VL")
                    if (pl.source == PlaylistSource.IMPORTED &&
                        plRemote != null &&
                        plRemote.equals(normalizedRemote, ignoreCase = true)
                    ) {
                        val next = pl.copy(
                            title = cleanTitle,
                            subtitle = subtitle ?: pl.subtitle,
                            thumbnailUrl = cleanTracks.firstOrNull()?.thumbnailUrl ?: pl.thumbnailUrl,
                            tracks = cleanTracks,
                            remoteId = normalizedRemote,
                            updatedAtEpochMs = now
                        )
                        updatedItem = next
                        next
                    } else pl
                }
                if (updatedItem != null) current.copy(playlists = sortPlaylistsPinnedFirst(mapped)) else current
            }
            updatedItem?.let { return it to true }
        }
        val created = createPlaylist(
            title = cleanTitle,
            tracks = cleanTracks,
            source = PlaylistSource.IMPORTED,
            subtitle = subtitle,
            remoteId = normalizedRemote
        )
        return created to false
    }

    @Synchronized
    fun updateImportedPlaylistTracks(
        playlistId: String,
        title: String?,
        tracks: List<TrackItem>
    ): PlaylistItem? {
        val cleanTracks = tracks.distinctBy { it.id }
        if (cleanTracks.isEmpty()) return null
        val now = System.currentTimeMillis()
        var result: PlaylistItem? = null
        update { current ->
            val mapped = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    val next = pl.copy(
                        title = title?.trim()?.takeIf { it.isNotEmpty() } ?: pl.title,
                        thumbnailUrl = cleanTracks.firstOrNull()?.thumbnailUrl ?: pl.thumbnailUrl,
                        tracks = cleanTracks,
                        updatedAtEpochMs = now
                    )
                    result = next
                    next
                } else pl
            }
            if (result != null) current.copy(playlists = sortPlaylistsPinnedFirst(mapped)) else current
        }
        return result
    }

    @Synchronized
    fun reversePlaylistTracks(playlistId: String): Boolean {
        var changed = false
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId && pl.tracks.size > 1) {
                    changed = true
                    val oldFirstThumb = pl.tracks.firstOrNull()?.thumbnailUrl
                    val reversed = pl.tracks.asReversed()
                    val nextThumb = if (pl.thumbnailUrl == null || pl.thumbnailUrl == oldFirstThumb) {
                        reversed.firstOrNull()?.thumbnailUrl
                    } else {
                        pl.thumbnailUrl
                    }
                    pl.copy(
                        tracks = reversed,
                        thumbnailUrl = nextThumb,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                } else pl
            }
            if (changed) current.copy(playlists = updated) else current
        }
        return changed
    }

    @Synchronized
    fun togglePinPlaylist(playlistId: String): Boolean? {
        var nextPinned: Boolean? = null
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    val toggled = !pl.isPinned
                    nextPinned = toggled
                    pl.copy(isPinned = toggled, updatedAtEpochMs = System.currentTimeMillis())
                } else pl
            }
            if (nextPinned == null) current else current.copy(playlists = sortPlaylistsPinnedFirst(updated))
        }
        return nextPinned
    }

    @Synchronized
    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int): Boolean {
        var changed = false
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    if (fromIndex !in pl.tracks.indices || toIndex !in pl.tracks.indices) {
                        pl
                    } else if (fromIndex == toIndex) {
                        changed = true
                        pl
                    } else {
                        changed = true
                        val oldFirstThumb = pl.tracks.firstOrNull()?.thumbnailUrl
                        val mutable = pl.tracks.toMutableList()
                        val moved = mutable.removeAt(fromIndex)
                        mutable.add(toIndex, moved)
                        val nextThumb = if (pl.thumbnailUrl == null || pl.thumbnailUrl == oldFirstThumb) {
                            mutable.firstOrNull()?.thumbnailUrl
                        } else {
                            pl.thumbnailUrl
                        }
                        pl.copy(
                            tracks = mutable,
                            thumbnailUrl = nextThumb,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    }
                } else pl
            }
            if (changed) current.copy(playlists = updated) else current
        }
        return changed
    }

    @Synchronized
    fun renamePlaylist(playlistId: String, newTitle: String): Boolean {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return false
        var changed = false
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    changed = true
                    pl.copy(title = clean, updatedAtEpochMs = System.currentTimeMillis())
                } else pl
            }
            current.copy(playlists = updated)
        }
        return changed
    }

    @Synchronized
    fun deletePlaylist(playlistId: String): Boolean {
        var removed = false
        update { current ->
            val filtered = current.playlists.filterNot {
                val match = it.id == playlistId
                if (match) removed = true
                match
            }
            current.copy(playlists = filtered)
        }
        return removed
    }

    @Synchronized
    fun addTrackToPlaylist(playlistId: String, track: TrackItem): Boolean {
        var changed = false
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    if (pl.tracks.any { it.id == track.id }) {
                        changed = true
                        pl
                    } else {
                        changed = true
                        val nextTracks = pl.tracks + track
                        pl.copy(
                            tracks = nextTracks,
                            thumbnailUrl = pl.thumbnailUrl ?: track.thumbnailUrl,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    }
                } else pl
            }
            current.copy(playlists = updated)
        }
        return changed
    }

    @Synchronized
    fun removeTrackFromPlaylist(playlistId: String, trackId: String): Boolean {
        var changed = false
        update { current ->
            val updated = current.playlists.map { pl ->
                if (pl.id == playlistId) {
                    val nextTracks = pl.tracks.filterNot { it.id == trackId }
                    if (nextTracks.size != pl.tracks.size) {
                        changed = true
                        pl.copy(
                            tracks = nextTracks,
                            thumbnailUrl = nextTracks.firstOrNull()?.thumbnailUrl,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    } else pl
                } else pl
            }
            current.copy(playlists = updated)
        }
        return changed
    }

    @Synchronized
    fun toggleLike(track: TrackItem): Boolean {
        var likedNow = false
        update { current ->
            val exists = current.likedTracks.any { it.id == track.id }
            val nextLiked = if (exists) {
                likedNow = false
                current.likedTracks.filterNot { it.id == track.id }
            } else {
                likedNow = true
                listOf(track) + current.likedTracks
            }
            current.copy(likedTracks = nextLiked)
        }
        return likedNow
    }

    @Synchronized
    fun toggleLikeArtist(artist: ArtistItem): Boolean {
        val targetId = artist.id.trim()
        val targetNameKey = normalizeKey(artist.name)
        var likedNow = false
        update { current ->
            fun matches(existing: ArtistItem): Boolean {
                val idMatch = targetId.isNotEmpty() && existing.id.trim() == targetId
                val nameMatch = targetNameKey.isNotEmpty() && normalizeKey(existing.name) == targetNameKey
                return idMatch || nameMatch
            }

            val exists = current.likedArtists.any(::matches)
            val nextLikedArtists = if (exists) {
                likedNow = false
                current.likedArtists.filterNot(::matches)
            } else {
                likedNow = true
                val normalizedArtist = artist.copy(
                    id = targetId.ifEmpty { "artist_$targetNameKey" },
                    name = artist.name.trim()
                )
                listOf(normalizedArtist) + current.likedArtists
            }
            current.copy(likedArtists = nextLikedArtists)
        }
        return likedNow
    }

    @Synchronized
    fun toggleSaveAlbum(album: AlbumItem): Boolean {
        val targetId = album.id.trim()
        val targetTitleKey = normalizeKey(album.title)
        val targetArtistKey = normalizeKey(album.artist)
        var savedNow = false
        update { current ->
            fun matches(existing: AlbumItem): Boolean {
                val idMatch = targetId.isNotEmpty() && existing.id.trim() == targetId
                val titleArtistMatch = targetTitleKey.isNotEmpty() &&
                    normalizeKey(existing.title) == targetTitleKey &&
                    normalizeKey(existing.artist) == targetArtistKey
                return idMatch || titleArtistMatch
            }

            val exists = current.savedAlbums.any(::matches)
            val nextSavedAlbums = if (exists) {
                savedNow = false
                current.savedAlbums.filterNot(::matches)
            } else {
                savedNow = true
                val normalizedAlbum = album.copy(
                    id = targetId.ifEmpty { "album_${targetTitleKey}_${targetArtistKey}" },
                    title = album.title.trim(),
                    artist = album.artist.trim()
                )
                listOf(normalizedAlbum) + current.savedAlbums
            }
            current.copy(savedAlbums = nextSavedAlbums)
        }
        return savedNow
    }

    @Synchronized
    fun mergeLikedTracks(remoteLikedTracks: List<TrackItem>): Int {
        if (remoteLikedTracks.isEmpty()) return 0
        var addedCount = 0
        update { current ->
            val existingIds = current.likedTracks.mapTo(HashSet()) { it.id }
            val toAdd = mutableListOf<TrackItem>()
            for (track in remoteLikedTracks) {
                if (track.id.isNotBlank() && existingIds.add(track.id)) {
                    toAdd += track
                }
            }
            addedCount = toAdd.size
            if (toAdd.isEmpty()) current else current.copy(likedTracks = current.likedTracks + toAdd)
        }
        return addedCount
    }

    @Synchronized
    fun createFolder(name: String): LibraryFolder {
        val cleanName = name.trim().ifBlank { "Folder Baru" }
        val folder = LibraryFolder(
            id = "fld_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            items = emptyList(),
            isPinned = false,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        update { it.copy(folders = sortFoldersPinnedFirst(listOf(folder) + it.folders)) }
        return folder
    }

    @Synchronized
    fun renameFolder(folderId: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty()) return false
        var changed = false
        update { current ->
            val updated = current.folders.map { folder ->
                if (folder.id == folderId) {
                    changed = true
                    folder.copy(name = clean, updatedAtEpochMs = System.currentTimeMillis())
                } else folder
            }
            if (changed) current.copy(folders = updated) else current
        }
        return changed
    }

    @Synchronized
    fun deleteFolder(folderId: String): Boolean {
        var removed = false
        update { current ->
            val filtered = current.folders.filterNot {
                val match = it.id == folderId
                if (match) removed = true
                match
            }
            if (removed) current.copy(folders = filtered) else current
        }
        return removed
    }

    @Synchronized
    fun togglePinFolder(folderId: String): Boolean? {
        var nextPinned: Boolean? = null
        update { current ->
            val updated = current.folders.map { folder ->
                if (folder.id == folderId) {
                    val toggled = !folder.isPinned
                    nextPinned = toggled
                    folder.copy(isPinned = toggled, updatedAtEpochMs = System.currentTimeMillis())
                } else folder
            }
            if (nextPinned == null) current else current.copy(folders = sortFoldersPinnedFirst(updated))
        }
        return nextPinned
    }

    @Synchronized
    fun addEntryToFolder(folderId: String, entry: FolderEntryRef): Boolean {
        val cleanId = entry.id.trim()
        if (cleanId.isEmpty()) return false
        val normalizedEntry = entry.copy(
            id = cleanId,
            title = entry.title.trim(),
            subtitle = entry.subtitle.trim(),
            artworkUrl = entry.artworkUrl.trim()
        )
        var found = false
        update { current ->
            val updated = current.folders.map { folder ->
                if (folder.id == folderId) {
                    found = true
                    val exists = folder.items.any { it.type == normalizedEntry.type && it.id == normalizedEntry.id }
                    if (exists) {
                        folder
                    } else {
                        folder.copy(
                            items = folder.items + normalizedEntry,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    }
                } else folder
            }
            if (found) current.copy(folders = updated) else current
        }
        return found
    }

    @Synchronized
    fun removeEntryFromFolder(folderId: String, type: FolderEntryType, entryId: String): Boolean {
        val cleanId = entryId.trim()
        var changed = false
        update { current ->
            val updated = current.folders.map { folder ->
                if (folder.id == folderId) {
                    val nextItems = folder.items.filterNot { it.type == type && it.id == cleanId }
                    if (nextItems.size != folder.items.size) {
                        changed = true
                        folder.copy(
                            items = nextItems,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    } else folder
                } else folder
            }
            if (changed) current.copy(folders = updated) else current
        }
        return changed
    }

    @Synchronized
    fun reorderFolderEntries(folderId: String, orderedEntries: List<FolderEntryRef>): Boolean {
        val seen = HashSet<Pair<FolderEntryType, String>>()
        val cleaned = orderedEntries.mapNotNull { ref ->
            val id = ref.id.trim()
            if (id.isEmpty()) return@mapNotNull null
            if (!seen.add(ref.type to id)) return@mapNotNull null
            ref.copy(
                id = id,
                title = ref.title.trim(),
                subtitle = ref.subtitle.trim(),
                artworkUrl = ref.artworkUrl.trim()
            )
        }
        var found = false
        update { current ->
            val updated = current.folders.map { folder ->
                if (folder.id == folderId) {
                    found = true
                    folder.copy(
                        items = cleaned,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                } else folder
            }
            if (found) current.copy(folders = updated) else current
        }
        return found
    }

    @Synchronized
    fun replaceState(nextState: LibraryState) {
        update {
            val cleanedPlaylists = nextState.playlists.filterNot { pl ->
                pl.source == PlaylistSource.YOUTUBE_MUSIC &&
                    YonsoundCatalogClient.isLikedMusicPlaylist(pl.remoteId ?: pl.id, pl.title)
            }
            nextState.copy(
                playlists = sortPlaylistsPinnedFirst(cleanedPlaylists),
                folders = sortFoldersPinnedFirst(nextState.folders)
            )
        }
    }

    @Synchronized
    fun recordPlayed(track: TrackItem) {
        update { current ->
            val nextRecent = (listOf(track) + current.recentTracks.filterNot { it.id == track.id })
                .take(MAX_RECENT_TRACKS)
            val nextCounts = current.playCounts.toMutableMap()
            nextCounts[track.id] = (nextCounts[track.id] ?: 0) + 1
            if (nextCounts.size > MAX_PLAY_COUNT_ENTRIES) {
                val keepIds = (nextRecent.map { it.id } + current.likedTracks.map { it.id }).toSet()
                val trimKeys = nextCounts.entries
                    .filter { it.key !in keepIds }
                    .sortedBy { it.value }
                    .take(nextCounts.size - MAX_PLAY_COUNT_ENTRIES)
                    .map { it.key }
                trimKeys.forEach { nextCounts.remove(it) }
            }
            current.copy(recentTracks = nextRecent, playCounts = nextCounts)
        }
    }

    @Synchronized
    fun replaceRemotePlaylists(remotePlaylists: List<PlaylistItem>) {
        update { current ->
            val pinnedKeys = HashSet<String>()
            for (existing in current.playlists) {
                if (existing.isPinned) {
                    pinnedKeys.add(existing.id)
                    existing.remoteId?.let { pinnedKeys.add(it) }
                }
            }
            val nonRemote = current.playlists.filterNot { it.source == PlaylistSource.YOUTUBE_MUSIC }
            val sanitizedRemote = remotePlaylists
                .filterNot { pl ->
                    YonsoundCatalogClient.isLikedMusicPlaylist(pl.remoteId ?: pl.id, pl.title)
                }
                .map { pl ->
                    val shouldBePinned = pl.isPinned ||
                        pl.id in pinnedKeys ||
                        (pl.remoteId != null && pl.remoteId in pinnedKeys)
                    if (shouldBePinned != pl.isPinned) pl.copy(isPinned = shouldBePinned) else pl
                }
            current.copy(playlists = sortPlaylistsPinnedFirst(nonRemote + sanitizedRemote))
        }
    }

    @Synchronized
    fun clearRemotePlaylists() {
        update { current ->
            current.copy(playlists = current.playlists.filterNot { it.source == PlaylistSource.YOUTUBE_MUSIC })
        }
    }

    private fun update(transform: (LibraryState) -> LibraryState) {
        val next = transform(_state.value)
        _state.value = next
        persistToDisk(next)
    }

    private fun persistToDisk(state: LibraryState) =
        LocalLibraryJsonCodec.persistToDisk(storageFile, state)

    private fun loadFromDisk(): LibraryState =
        LocalLibraryJsonCodec.loadFromDisk(storageFile)

    private fun normalizeKey(raw: String): String =
        LocalLibraryJsonCodec.normalizeKey(raw)

    private fun sortPlaylistsPinnedFirst(playlists: List<PlaylistItem>): List<PlaylistItem> =
        LocalLibraryJsonCodec.sortPlaylistsPinnedFirst(playlists)

    private fun sortFoldersPinnedFirst(folders: List<LibraryFolder>): List<LibraryFolder> =
        LocalLibraryJsonCodec.sortFoldersPinnedFirst(folders)

    companion object {
        private const val MAX_RECENT_TRACKS = 40
        private const val MAX_PLAY_COUNT_ENTRIES = 200
    }
}
