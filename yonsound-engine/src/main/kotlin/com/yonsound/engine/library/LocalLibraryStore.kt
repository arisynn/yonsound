package com.yonsound.engine.library

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.core.YonsoundDiagnostics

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
import com.yonsound.engine.core.withHighResolutionArtwork
import org.json.JSONArray
import org.json.JSONObject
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

    private fun persistToDisk(state: LibraryState) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val root = JSONObject().apply {
                put("version", 1)
                put("playlists", JSONArray().apply {
                    state.playlists.forEach { put(it.toJson()) }
                })
                put("pinnedPlaylistIds", JSONArray().apply {
                    state.playlists.filter { it.isPinned }.forEach { put(it.id) }
                })
                put("likedTracks", JSONArray().apply {
                    state.likedTracks.forEach { put(it.toJson()) }
                })
                put("recentTracks", JSONArray().apply {
                    state.recentTracks.forEach { put(it.toJson()) }
                })
                put("playCounts", JSONObject().apply {
                    state.playCounts.forEach { (id, count) -> put(id, count) }
                })
                put("likedArtists", JSONArray().apply {
                    state.likedArtists.forEach { put(it.toJson()) }
                })
                put("savedAlbums", JSONArray().apply {
                    state.savedAlbums.forEach { put(it.toJson()) }
                })
                put("folders", JSONArray().apply {
                    state.folders.forEach { put(it.toJson()) }
                })
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
        }
    }

    private fun loadFromDisk(): LibraryState {
        val file = storageFile ?: return LibraryState()
        if (!file.exists()) return LibraryState()
        return runCatching {
            val root = JSONObject(file.readText())
            val pinnedIds = root.optJSONArray("pinnedPlaylistIds")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }.toSet()
            }.orEmpty()
            val rawPlaylists = root.optJSONArray("playlists")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toPlaylistItem(pinnedIds) }
            }.orEmpty()
            val rawLiked = root.optJSONArray("likedTracks")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toTrackItem() }
            }.orEmpty()
            // Clean up any stale synced YT Music "Liked Music" (VLLM/LM) playlist and rescue its tracks
            val (staleLikedPlaylists, cleanedPlaylists) = rawPlaylists.partition { pl ->
                pl.source == PlaylistSource.YOUTUBE_MUSIC &&
                    YonsoundCatalogClient.isLikedMusicPlaylist(pl.remoteId ?: pl.id, pl.title)
            }
            val liked = if (staleLikedPlaylists.isEmpty()) {
                rawLiked
            } else {
                val seenLiked = rawLiked.mapTo(HashSet()) { it.id }
                val rescued = staleLikedPlaylists.flatMap { it.tracks }.filter { seenLiked.add(it.id) }
                rawLiked + rescued
            }
            val playlists = sortPlaylistsPinnedFirst(cleanedPlaylists)
            val recent = root.optJSONArray("recentTracks")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toTrackItem() }
            }.orEmpty()
            val playCountsObj = root.optJSONObject("playCounts")
            val playCounts = buildMap {
                if (playCountsObj != null) {
                    val keys = playCountsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val count = playCountsObj.optInt(key, 0)
                        if (key.isNotBlank() && count > 0) put(key, count)
                    }
                }
            }
            val likedArtists = root.optJSONArray("likedArtists")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toArtistItem() }
            }.orEmpty()
            val savedAlbums = root.optJSONArray("savedAlbums")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toAlbumItem() }
            }.orEmpty()
            val folders = root.optJSONArray("folders")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toLibraryFolder() }
            }.orEmpty().let(::sortFoldersPinnedFirst)
            LibraryState(
                playlists = playlists,
                likedTracks = liked,
                recentTracks = recent,
                playCounts = playCounts,
                likedArtists = likedArtists,
                savedAlbums = savedAlbums,
                folders = folders
            )
        }.getOrElse {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
            LibraryState()
        }
    }

    private fun PlaylistItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        subtitle?.let { put("subtitle", it) }
        thumbnailUrl?.let { put("thumbnailUrl", it) }
        put("source", source.name)
        remoteId?.let { put("remoteId", it) }
        put("updatedAtEpochMs", updatedAtEpochMs)
        if (isPinned) put("isPinned", true)
        put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } })
    }

    private fun JSONObject.toPlaylistItem(pinnedIds: Set<String> = emptySet()): PlaylistItem? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        val src = runCatching { PlaylistSource.valueOf(optString("source")) }
            .getOrDefault(PlaylistSource.LOCAL)
        val tracksArr = optJSONArray("tracks")
        val tracks = if (tracksArr != null) {
            (0 until tracksArr.length()).mapNotNull { tracksArr.optJSONObject(it)?.toTrackItem() }
        } else emptyList()
        val remoteId = optString("remoteId").takeIf { it.isNotBlank() }
        val isPinned = optBoolean("isPinned", false) || id in pinnedIds || (remoteId != null && remoteId in pinnedIds)
        return PlaylistItem(
            id = id,
            title = title,
            subtitle = optString("subtitle").takeIf { it.isNotBlank() },
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() }.withHighResolutionArtwork(),
            tracks = tracks,
            source = src,
            remoteId = remoteId,
            updatedAtEpochMs = optLong("updatedAtEpochMs", 0L),
            isPinned = isPinned
        )
    }

    private fun TrackItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        album?.let { put("album", it) }
        put("durationMs", durationMs)
        thumbnailUrl?.let { put("thumbnailUrl", it) }
        put("isExplicit", isExplicit)
        if (isOfficialUpload) put("isOfficialUpload", true)
        localUri?.takeIf { it.isNotBlank() }?.let { put("localUri", it) }
        audioFormat?.takeIf { it.isNotBlank() }?.let { put("audioFormat", it) }
        bitrateKbps?.takeIf { it > 0 }?.let { put("bitrateKbps", it) }
        sampleRateHz?.takeIf { it > 0 }?.let { put("sampleRateHz", it) }
    }

    private fun JSONObject.toTrackItem(): TrackItem? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        return TrackItem(
            id = id,
            title = title,
            artist = optString("artist", "Unknown"),
            album = optString("album").takeIf { it.isNotBlank() },
            durationMs = optLong("durationMs", 0L),
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() }.withHighResolutionArtwork(),
            isExplicit = optBoolean("isExplicit", false),
            isOfficialUpload = optBoolean("isOfficialUpload", false),
            localUri = optString("localUri").takeIf { it.isNotBlank() },
            audioFormat = optString("audioFormat").takeIf { it.isNotBlank() },
            bitrateKbps = optInt("bitrateKbps", 0).takeIf { it > 0 },
            sampleRateHz = optInt("sampleRateHz", 0).takeIf { it > 0 }
        )
    }

    private fun ArtistItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        thumbnailUrl?.let { put("thumbnailUrl", it) }
    }

    private fun JSONObject.toArtistItem(): ArtistItem? {
        val name = optString("name").takeIf { it.isNotBlank() } ?: return null
        val id = optString("id").takeIf { it.isNotBlank() } ?: "artist_${normalizeKey(name)}"
        return ArtistItem(
            id = id,
            name = name,
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() }.withHighResolutionArtwork()
        )
    }

    private fun AlbumItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        year?.let { put("year", it) }
        thumbnailUrl?.let { put("thumbnailUrl", it) }
        type?.let { put("type", it) }
    }

    private fun JSONObject.toAlbumItem(): AlbumItem? {
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        val artist = optString("artist").takeIf { it.isNotBlank() } ?: "Unknown"
        val id = optString("id").takeIf { it.isNotBlank() }
            ?: "album_${normalizeKey(title)}_${normalizeKey(artist)}"
        return AlbumItem(
            id = id,
            title = title,
            artist = artist,
            year = optString("year").takeIf { it.isNotBlank() },
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() }.withHighResolutionArtwork(),
            type = optString("type").takeIf { it.isNotBlank() }
        )
    }

    private fun FolderEntryRef.toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("id", id)
        if (title.isNotEmpty()) put("title", title)
        if (subtitle.isNotEmpty()) put("subtitle", subtitle)
        if (artworkUrl.isNotEmpty()) put("artworkUrl", artworkUrl)
    }

    private fun JSONObject.toFolderEntryRef(): FolderEntryRef? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val type = runCatching { FolderEntryType.valueOf(optString("type")) }.getOrNull() ?: return null
        return FolderEntryRef(
            type = type,
            id = id,
            title = optString("title", ""),
            subtitle = optString("subtitle", ""),
            artworkUrl = optString("artworkUrl", "").takeIf { it.isNotBlank() }.withHighResolutionArtwork().orEmpty()
        )
    }

    private fun LibraryFolder.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        if (isPinned) put("isPinned", true)
        put("updatedAtEpochMs", updatedAtEpochMs)
        put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
    }

    private fun JSONObject.toLibraryFolder(): LibraryFolder? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val name = optString("name").takeIf { it.isNotBlank() } ?: return null
        val itemsArr = optJSONArray("items")
        val seen = HashSet<Pair<FolderEntryType, String>>()
        val items = if (itemsArr != null) {
            (0 until itemsArr.length()).mapNotNull { idx ->
                itemsArr.optJSONObject(idx)?.toFolderEntryRef()?.takeIf { seen.add(it.type to it.id) }
            }
        } else emptyList()
        return LibraryFolder(
            id = id,
            name = name,
            items = items,
            isPinned = optBoolean("isPinned", false),
            updatedAtEpochMs = optLong("updatedAtEpochMs", 0L)
        )
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun sortPlaylistsPinnedFirst(playlists: List<PlaylistItem>): List<PlaylistItem> {
        val (pinned, unpinned) = playlists.partition { it.isPinned }
        return pinned + unpinned
    }

    private fun sortFoldersPinnedFirst(folders: List<LibraryFolder>): List<LibraryFolder> {
        val (pinned, unpinned) = folders.partition { it.isPinned }
        return pinned + unpinned
    }

    companion object {
        private const val MAX_RECENT_TRACKS = 40
        private const val MAX_PLAY_COUNT_ENTRIES = 200
    }
}
