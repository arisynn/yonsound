package com.yonsound.engine.library

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.withHighResolutionArtwork
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomic JSON persistence codec for [LocalLibraryStore].
 *
 * Invariant: Pure JVM (compiled by both Android and `desktop` modules). Do not alter JSON field
 * names, version number, or Liked Music cleanup semantics.
 */
internal object LocalLibraryJsonCodec {
    fun persistToDisk(file: File?, state: LibraryState) {
        if (file == null) return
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

    fun loadFromDisk(file: File?): LibraryState {
        if (file == null || !file.exists()) return LibraryState()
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

    fun sortPlaylistsPinnedFirst(playlists: List<PlaylistItem>): List<PlaylistItem> {
        val (pinned, unpinned) = playlists.partition { it.isPinned }
        return pinned + unpinned
    }

    fun sortFoldersPinnedFirst(folders: List<LibraryFolder>): List<LibraryFolder> {
        val (pinned, unpinned) = folders.partition { it.isPinned }
        return pinned + unpinned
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

    internal fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")
}
