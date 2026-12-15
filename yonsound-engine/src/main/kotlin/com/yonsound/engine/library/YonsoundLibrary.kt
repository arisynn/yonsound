package com.yonsound.engine.library

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.catalog.MusicSourceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class YonsoundLibrary(
    private val libraryStore: LocalLibraryStore,
    private val sourceProvider: MusicSourceProvider,
    private val innerTubeClient: YonsoundCatalogClient,
    private val historyStore: ListeningHistoryStore = ListeningHistoryStore()
) {
    val state = libraryStore.state
    val listeningHistory = historyStore.events

    fun recordPlayed(track: TrackItem) = libraryStore.recordPlayed(track)

    fun recordListeningEvent(event: ListeningEvent) = historyStore.recordOrUpdate(event)

    fun clearRemotePlaylists() = libraryStore.clearRemotePlaylists()

    suspend fun createPlaylist(title: String): Result<PlaylistItem> =
        withContext(Dispatchers.IO) {
            runCatching { libraryStore.createPlaylist(title) }
        }

    suspend fun renamePlaylist(playlistId: String, newTitle: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.renamePlaylist(playlistId, newTitle)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        }

    suspend fun deletePlaylist(playlistId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.deletePlaylist(playlistId)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        }

    suspend fun addTrackToPlaylist(playlistId: String, track: TrackItem, session: YonsoundSession?): Result<Unit> =
        withContext(Dispatchers.IO) {
            val playlist = libraryStore.state.value.playlists.firstOrNull { it.id == playlistId }
                ?: return@withContext Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
            libraryStore.addTrackToPlaylist(playlistId, track)
            // If synced from YouTube Music and user is signed in, push addition upstream best-effort
            if (playlist.source == PlaylistSource.YOUTUBE_MUSIC && playlist.remoteId != null) {
                session?.let {
                    runCatching {
                        innerTubeClient.addTrackToRemotePlaylist(session, playlist.remoteId, track.id)
                    }.onFailure {
                        if (it is CancellationException) throw it
                        YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, it, "WEB_REMIX")
                    }
                }
            }
            Result.success(Unit)
        }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.removeTrackFromPlaylist(playlistId, trackId)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Lagu tidak ditemukan di playlist"))
        }

    suspend fun togglePinPlaylist(playlistId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            val pinned = libraryStore.togglePinPlaylist(playlistId)
            if (pinned != null) Result.success(pinned)
            else Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        }

    suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.reorderPlaylistTrack(playlistId, fromIndex, toIndex)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Urutan lagu playlist tidak valid"))
        }

    suspend fun reversePlaylistTracks(playlistId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.reversePlaylistTracks(playlistId)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Playlist tidak ditemukan atau kurang dari 2 lagu"))
        }

    suspend fun toggleLike(track: TrackItem): Boolean =
        withContext(Dispatchers.IO) { libraryStore.toggleLike(track) }

    suspend fun toggleLikeArtist(artist: ArtistItem): Boolean =
        withContext(Dispatchers.IO) { libraryStore.toggleLikeArtist(artist) }

    suspend fun toggleSaveAlbum(album: AlbumItem): Boolean =
        withContext(Dispatchers.IO) { libraryStore.toggleSaveAlbum(album) }

    suspend fun createFolder(name: String): Result<LibraryFolder> =
        withContext(Dispatchers.IO) {
            runCatching { libraryStore.createFolder(name) }
        }

    suspend fun renameFolder(folderId: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.renameFolder(folderId, newName)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Folder tidak ditemukan atau nama kosong"))
        }

    suspend fun deleteFolder(folderId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.deleteFolder(folderId)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Folder tidak ditemukan"))
        }

    suspend fun togglePinFolder(folderId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            val pinned = libraryStore.togglePinFolder(folderId)
            if (pinned != null) Result.success(pinned)
            else Result.failure(IllegalArgumentException("Folder tidak ditemukan"))
        }

    suspend fun addEntryToFolder(folderId: String, entry: FolderEntryRef): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.addEntryToFolder(folderId, entry)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Folder atau item tidak valid"))
        }

    suspend fun removeEntryFromFolder(
        folderId: String,
        type: FolderEntryType,
        entryId: String
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.removeEntryFromFolder(folderId, type, entryId)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Item tidak ditemukan di folder"))
        }

    suspend fun reorderFolderEntries(
        folderId: String,
        orderedEntries: List<FolderEntryRef>
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (libraryStore.reorderFolderEntries(folderId, orderedEntries)) Result.success(Unit)
            else Result.failure(IllegalArgumentException("Folder tidak ditemukan"))
        }

    suspend fun applyMergedState(merged: LibraryState) {
        withContext(Dispatchers.IO) { libraryStore.replaceState(merged) }
    }

    suspend fun createImportedPlaylist(
        title: String,
        tracks: List<TrackItem>,
        subtitle: String? = null
    ): PlaylistItem = withContext(Dispatchers.IO) {
        libraryStore.createPlaylist(
            title = title,
            tracks = tracks,
            source = PlaylistSource.IMPORTED,
            subtitle = subtitle
        )
    }

    suspend fun importPublicPlaylist(urlOrId: String): Result<PlaylistItem> =
        withContext(Dispatchers.IO) {
            try {
                val remoteId = extractPublicPlaylistRemoteId(urlOrId)
                val (title, tracks) = sourceProvider.fetchPublicPlaylist(urlOrId)
                if (tracks.isEmpty()) {
                    return@withContext Result.failure(IllegalStateException("Playlist kosong atau bersifat privat"))
                }
                val (item, _) = libraryStore.upsertImportedPlaylist(
                    remoteId = remoteId,
                    title = title,
                    tracks = tracks,
                    subtitle = "Diimpor dari YouTube Music"
                )
                Result.success(item)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, "WEB_REMIX")
                Result.failure(error)
            }
        }

    suspend fun syncImportedPlaylist(playlistId: String): Result<PlaylistItem> =
        withContext(Dispatchers.IO) {
            try {
                val existing = libraryStore.state.value.playlists.firstOrNull { it.id == playlistId }
                    ?: return@withContext Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
                val remoteId = existing.remoteId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return@withContext Result.failure(IllegalStateException("Playlist ini tidak terhubung ke link publik"))
                val (title, tracks) = sourceProvider.fetchPublicPlaylist(remoteId)
                if (tracks.isEmpty()) {
                    return@withContext Result.failure(IllegalStateException("Gagal memuat lagu terbaru dari playlist publik"))
                }
                val updated = libraryStore.updateImportedPlaylistTracks(
                    playlistId = playlistId,
                    title = title.takeIf { it.isNotBlank() },
                    tracks = tracks
                ) ?: return@withContext Result.failure(IllegalStateException("Gagal memperbarui playlist"))
                Result.success(updated)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, "WEB_REMIX")
                Result.failure(error)
            }
        }

    suspend fun syncAllImportedPlaylists(): Int = withContext(Dispatchers.IO) {
        val linked = libraryStore.state.value.playlists.filter {
            it.source == PlaylistSource.IMPORTED && !it.remoteId.isNullOrBlank()
        }
        var updatedCount = 0
        for (pl in linked) {
            val remoteId = pl.remoteId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            runCatching {
                val (title, tracks) = sourceProvider.fetchPublicPlaylist(remoteId)
                if (tracks.isNotEmpty()) {
                    if (libraryStore.updateImportedPlaylistTracks(pl.id, title.takeIf { it.isNotBlank() }, tracks) != null) {
                        updatedCount++
                    }
                }
            }.onFailure {
                if (it is CancellationException) throw it
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
            }
        }
        updatedCount
    }

    internal companion object {
        private val LIST_PARAM_REGEX = Regex("[?&]list=([A-Za-z0-9_-]+)")
        private val RAW_PLAYLIST_ID_REGEX = Regex("^[A-Za-z0-9_-]{10,}$")

        fun extractPublicPlaylistRemoteId(urlOrId: String): String? {
            val trimmed = urlOrId.trim()
            if (trimmed.isEmpty()) return null
            LIST_PARAM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { found ->
                return found.removePrefix("VL").takeIf { it.isNotBlank() }
            }
            if (!trimmed.startsWith("http", ignoreCase = true) && RAW_PLAYLIST_ID_REGEX.matches(trimmed)) {
                return trimmed.removePrefix("VL").takeIf { it.isNotBlank() }
            }
            return trimmed
        }
    }

    suspend fun syncRemotePlaylists(session: YonsoundSession): Int {
        val rawPlaylists = innerTubeClient.fetchLibraryPlaylists(session)
        val (likedPlaylists, regularPlaylists) = rawPlaylists.partition { pl ->
            YonsoundCatalogClient.isLikedMusicPlaylist(pl.remoteId ?: pl.id, pl.title)
        }

        // Unify YouTube Music "Liked Music" (VLLM / LM / FEmusic_liked_videos) directly into likedTracks
        val likedBrowseIds = likedPlaylists.mapNotNull { it.remoteId }.ifEmpty { listOf("VLLM") }
        val remoteLikedTracks = mutableListOf<TrackItem>()
        val seenLiked = HashSet<String>()
        for (likedId in likedBrowseIds) {
            val tracks = runCatching { innerTubeClient.fetchPlaylistTracks(session, likedId) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, it, "WEB_REMIX")
                    emptyList()
                }
            for (t in tracks) {
                if (seenLiked.add(t.id)) remoteLikedTracks += t
            }
            if (remoteLikedTracks.isNotEmpty()) break
        }
        if (remoteLikedTracks.isNotEmpty()) {
            libraryStore.mergeLikedTracks(remoteLikedTracks)
        }

        val populated = regularPlaylists.map { pl ->
            val remoteId = pl.remoteId ?: return@map pl
            val tracks = runCatching { innerTubeClient.fetchPlaylistTracks(session, remoteId) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    YonsoundDiagnostics.failure(DiagnosticOperation.LIBRARY_SYNC, it, "WEB_REMIX")
                    emptyList()
                }
            pl.copy(
                tracks = tracks,
                thumbnailUrl = pl.thumbnailUrl ?: tracks.firstOrNull()?.thumbnailUrl,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
        libraryStore.replaceRemotePlaylists(populated)
        return populated.size
    }
}
