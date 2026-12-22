package com.yonsound.app.state

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages playlists, likes, saved artists/albums, library folders, local music scanning,
 * offline downloads, playlist import/export/backup, and YouTube Music auth sync for [PlayerViewModel].
 */
internal class LibraryAndFoldersController(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    private val explore: ExploreCatalogController,
    private val playback: PlaybackControlDelegate,
    private val emitMessage: suspend (String) -> Unit,
    private val tryEmitMessage: (String) -> Unit,
    private val s: (id: String, en: String) -> String
) {
    private val _activeAddToPlaylistId = MutableStateFlow<String?>(null)
    val activeAddToPlaylistId = _activeAddToPlaylistId.asStateFlow()

    private val _playlistImportBusy = MutableStateFlow(false)
    val playlistImportBusy = _playlistImportBusy.asStateFlow()
    private val _playlistImportProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val playlistImportProgress = _playlistImportProgress.asStateFlow()

    private val _syncingPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val syncingPlaylistIds = _syncingPlaylistIds.asStateFlow()
    private val lastAutoSyncedPlaylistMs = mutableMapOf<String, Long>()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy = _backupBusy.asStateFlow()

    fun createPlaylist(title: String) {
        scope.launch {
            engine.createPlaylist(title).fold(
                onSuccess = { emitMessage("Playlist \"${it.title}\" dibuat") },
                onFailure = { emitMessage("Gagal membuat playlist") }
            )
        }
    }

    fun saveTracksAsPlaylist(title: String, tracks: List<TrackItem>) {
        val uniqueTracks = tracks.distinctBy { it.id }
        if (uniqueTracks.isEmpty()) {
            tryEmitMessage(s("Antrean masih kosong", "Queue is empty"))
            return
        }
        scope.launch {
            engine.createPlaylist(title).fold(
                onSuccess = { playlist ->
                    var savedCount = 0
                    for (track in uniqueTracks) {
                        if (engine.addTrackToPlaylist(playlist.id, track).isSuccess) {
                            savedCount++
                        }
                    }
                    emitMessage(
                        s(
                            "\"${playlist.title}\" disimpan ($savedCount lagu)",
                            "\"${playlist.title}\" saved ($savedCount songs)"
                        )
                    )
                },
                onFailure = {
                    emitMessage(s("Gagal menyimpan antrean ke playlist", "Failed to save queue to playlist"))
                }
            )
        }
    }

    fun renamePlaylist(playlistId: String, newTitle: String) {
        scope.launch {
            engine.renamePlaylist(playlistId, newTitle).fold(
                onSuccess = { emitMessage("Nama playlist diperbarui") },
                onFailure = { emitMessage("Gagal mengganti nama playlist") }
            )
        }
    }

    fun deletePlaylist(playlistId: String) {
        scope.launch {
            engine.deletePlaylist(playlistId).fold(
                onSuccess = { emitMessage("Playlist dihapus") },
                onFailure = { emitMessage("Gagal menghapus playlist") }
            )
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: TrackItem) {
        scope.launch {
            engine.addTrackToPlaylist(playlistId, track).fold(
                onSuccess = { emitMessage("\"${track.title}\" ditambahkan ke playlist") },
                onFailure = { emitMessage("Gagal menambahkan lagu ke playlist") }
            )
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        scope.launch {
            engine.removeTrackFromPlaylist(playlistId, trackId).fold(
                onSuccess = { emitMessage(s("Lagu dihapus dari playlist", "Removed from playlist")) },
                onFailure = { emitMessage(s("Gagal menghapus lagu", "Failed to remove song")) }
            )
        }
    }

    fun togglePinPlaylist(playlistId: String) {
        scope.launch {
            engine.togglePinPlaylist(playlistId).fold(
                onSuccess = { pinned ->
                    emitMessage(
                        if (pinned) s("Playlist disematkan", "Playlist pinned")
                        else s("Pin playlist dilepas", "Playlist unpinned")
                    )
                },
                onFailure = { emitMessage(s("Gagal menyematkan playlist", "Failed to pin playlist")) }
            )
        }
    }

    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        scope.launch {
            engine.reorderPlaylistTrack(playlistId, fromIndex, toIndex)
        }
    }

    fun reversePlaylistTracks(playlistId: String) {
        scope.launch {
            engine.reversePlaylistTracks(playlistId).onSuccess {
                emitMessage(s("Urutan lagu dibalik", "Track order reversed"))
            }
        }
    }

    fun syncImportedPlaylist(playlistId: String, silent: Boolean = false) {
        val now = System.currentTimeMillis()
        if (silent) {
            val last = lastAutoSyncedPlaylistMs[playlistId] ?: 0L
            if (now - last < 15L * 60L * 1000L) return
        }
        if (playlistId in _syncingPlaylistIds.value) return
        lastAutoSyncedPlaylistMs[playlistId] = now
        scope.launch {
            _syncingPlaylistIds.value = _syncingPlaylistIds.value + playlistId
            try {
                engine.syncImportedPlaylist(playlistId).fold(
                    onSuccess = { updated ->
                        if (!silent) {
                            emitMessage(
                                s(
                                    "Playlist \"${updated.title}\" diperbarui (${updated.tracks.size} lagu)",
                                    "Playlist \"${updated.title}\" updated (${updated.tracks.size} songs)"
                                )
                            )
                        }
                    },
                    onFailure = { err ->
                        if (!silent) {
                            emitMessage(err.message ?: s("Gagal menyinkronkan playlist", "Failed to sync playlist"))
                        }
                    }
                )
            } finally {
                _syncingPlaylistIds.value = _syncingPlaylistIds.value - playlistId
            }
        }
    }

    fun syncAllImportedPlaylists() {
        scope.launch {
            engine.syncAllImportedPlaylists().onSuccess { count ->
                if (count > 0) {
                    emitMessage(
                        s(
                            "$count playlist link diperbarui",
                            "$count linked playlist(s) updated"
                        )
                    )
                }
            }
        }
    }

    fun toggleLike(track: TrackItem) {
        scope.launch {
            val liked = engine.toggleLike(track)
            emitMessage(if (liked) s("Disimpan ke Suka", "Added to Liked") else s("Dihapus dari Suka", "Removed from Liked"))
        }
    }

    fun toggleLikeArtist(artist: ArtistItem) {
        scope.launch {
            val liked = engine.toggleLikeArtist(artist)
            emitMessage(if (liked) "${artist.name} ditambahkan ke Artis Disukai." else "${artist.name} dihapus dari Artis Disukai.")
        }
    }

    fun toggleSaveAlbum(album: AlbumItem) {
        scope.launch {
            val saved = engine.toggleSaveAlbum(album)
            emitMessage(if (saved) "Album \"${album.title}\" disimpan ke Pustaka." else "Album \"${album.title}\" dihapus dari Pustaka.")
        }
    }

    fun importPublicPlaylist(urlOrId: String) {
        scope.launch {
            emitMessage(s("Mengimpor playlist…", "Importing playlist…"))
            engine.importPublicPlaylist(urlOrId).fold(
                onSuccess = {
                    emitMessage(
                        s(
                            "Playlist \"${it.title}\" (${it.tracks.size} lagu) tersimpan",
                            "Playlist \"${it.title}\" (${it.tracks.size} songs) saved"
                        )
                    )
                },
                onFailure = { emitMessage(it.message ?: s("Gagal mengimpor playlist publik", "Failed to import public playlist")) }
            )
        }
    }

    fun setLocalMusicEnabled(enabled: Boolean) {
        scope.launch {
            engine.setLocalMusicEnabled(enabled)
            emitMessage(if (enabled) "Musik Lokal digabungkan ke Pustaka & Pemutar." else "Musik Lokal dinonaktifkan.")
            explore.refreshHomeRecommendations(force = true)
        }
    }

    fun addLocalMusicFolder(treeUri: String, displayName: String?) {
        scope.launch {
            emitMessage("Memindai folder musik lokal…")
            engine.addLocalMusicFolder(treeUri, displayName).fold(
                onSuccess = { count ->
                    emitMessage("Folder ditambahkan · $count lagu lokal terindeks.")
                    explore.refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    emitMessage(err.message ?: "Gagal memindai folder musik lokal.")
                }
            )
        }
    }

    fun removeLocalMusicFolder(treeUri: String) {
        scope.launch {
            engine.removeLocalMusicFolder(treeUri).fold(
                onSuccess = {
                    emitMessage("Folder musik lokal dihapus.")
                    explore.refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    emitMessage(err.message ?: "Gagal menghapus folder.")
                }
            )
        }
    }

    fun rescanLocalMusicFolders() {
        scope.launch {
            engine.rescanLocalMusicFolders().fold(
                onSuccess = { count ->
                    emitMessage("Pemindaian selesai · $count lagu lokal siap diputar.")
                    explore.refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    emitMessage(err.message ?: "Gagal memindai ulang folder lokal.")
                }
            )
        }
    }

    fun importPlaylistFromText(name: String, content: String, extension: String) {
        if (_playlistImportBusy.value) return
        scope.launch {
            _playlistImportBusy.value = true
            _playlistImportProgress.value = 0 to 0
            try {
                emitMessage("Mengimpor file playlist…")
                engine.importPlaylistFromText(
                    name = name,
                    content = content,
                    extension = extension,
                    onProgress = { done, total -> _playlistImportProgress.value = done to total }
                ).fold(
                    onSuccess = { report ->
                        val summary = buildString {
                            append("Playlist \"${report.playlist.title}\" diimpor: ")
                            append("${report.playlist.tracks.size} lagu")
                            if (report.matchedLocal > 0) append(" (${report.matchedLocal} lokal)")
                            if (report.skippedCount > 0) append(", ${report.skippedCount} dilewati")
                        }
                        emitMessage(summary)
                    },
                    onFailure = { err ->
                        emitMessage(err.message ?: "Gagal mengimpor file playlist.")
                    }
                )
            } finally {
                _playlistImportBusy.value = false
                _playlistImportProgress.value = null
            }
        }
    }

    fun exportPlaylistToM3u8(playlistId: String): Result<String> = engine.exportPlaylistToM3u8(playlistId)
    fun exportPlaylistToTxt(playlistId: String): Result<String> = engine.exportPlaylistToTxt(playlistId)
    fun exportLibraryBackupJson(): Result<String> = engine.exportLibraryBackupJson()

    fun restoreLibraryBackupJson(json: String) {
        restoreFullBackup(libraryJson = json, historyEvents = emptyList(), restoredPrefsNote = null)
    }

    fun restoreFullBackup(
        libraryJson: String,
        historyEvents: List<ListeningEvent> = emptyList(),
        restoredPrefsNote: String? = null,
        onLibraryRestored: (() -> String?)? = null
    ) {
        if (_backupBusy.value) return
        scope.launch {
            _backupBusy.value = true
            try {
                engine.restoreLibraryBackupJson(libraryJson).fold(
                    onSuccess = { report ->
                        if (historyEvents.isNotEmpty()) {
                            engine.restoreListeningHistory(historyEvents)
                        }
                        val appliedPrefsNote = onLibraryRestored?.invoke() ?: restoredPrefsNote
                        val historySuffix = if (historyEvents.isNotEmpty()) {
                            s(", +${historyEvents.size} riwayat", ", +${historyEvents.size} history")
                        } else ""
                        val prefsSuffix = appliedPrefsNote?.let { " · $it" }.orEmpty()
                        emitMessage(
                            s(
                                "Cadangan dipulihkan: +${report.addedPlaylists} playlist, " +
                                    "+${report.addedLikedTracks} lagu disukai, " +
                                    "+${report.addedLikedArtists} artis, +${report.addedSavedAlbums} album" +
                                    "$historySuffix$prefsSuffix.",
                                "Backup restored: +${report.addedPlaylists} playlists, " +
                                    "+${report.addedLikedTracks} liked songs, " +
                                    "+${report.addedLikedArtists} artists, +${report.addedSavedAlbums} albums" +
                                    "$historySuffix$prefsSuffix."
                            )
                        )
                        explore.refreshHomeRecommendations(force = true)
                    },
                    onFailure = { err ->
                        emitMessage(err.message ?: s("Gagal memulihkan file cadangan.", "Failed to restore backup file."))
                    }
                )
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun onYtMusicCookieCaptured(cookieHeader: String) {
        scope.launch {
            engine.saveYtMusicSession(cookieHeader).fold(
                onSuccess = {
                    emitMessage(s("Menyinkronkan…", "Syncing…"))
                    engine.syncYtMusicLibrary().onFailure { err ->
                        emitMessage(err.message ?: s("Sinkronisasi gagal", "Sync failed"))
                    }
                    explore.refreshHomeRecommendations(force = true)
                },
                onFailure = { err ->
                    emitMessage(err.message ?: s("Gagal menyimpan sesi", "Failed to save session"))
                }
            )
        }
    }

    fun syncYtMusic() {
        scope.launch {
            engine.syncYtMusicLibrary().onSuccess {
                explore.refreshHomeRecommendations(force = true)
            }.onFailure { err ->
                emitMessage(err.message ?: s("Sinkronisasi gagal", "Sync failed"))
            }
        }
    }

    fun signOutYtMusic() {
        scope.launch {
            engine.signOutYtMusic()
            emitMessage(s("Keluar dari YouTube Music", "Signed out of YouTube Music"))
        }
    }

    fun createFolder(name: String) {
        scope.launch {
            engine.createFolder(name).fold(
                onSuccess = {
                    emitMessage(s("Folder \"${it.name}\" dibuat", "Folder \"${it.name}\" created"))
                },
                onFailure = {
                    emitMessage(s("Gagal membuat folder", "Failed to create folder"))
                }
            )
        }
    }

    fun renameFolder(folderId: String, newName: String) {
        scope.launch {
            engine.renameFolder(folderId, newName).fold(
                onSuccess = { emitMessage(s("Nama folder diperbarui", "Folder renamed")) },
                onFailure = { emitMessage(s("Gagal mengubah nama folder", "Failed to rename folder")) }
            )
        }
    }

    fun deleteFolder(folderId: String) {
        scope.launch {
            engine.deleteFolder(folderId).fold(
                onSuccess = { emitMessage(s("Folder dihapus", "Folder deleted")) },
                onFailure = { emitMessage(s("Gagal menghapus folder", "Failed to delete folder")) }
            )
        }
    }

    fun togglePinFolder(folderId: String) {
        scope.launch {
            engine.togglePinFolder(folderId).fold(
                onSuccess = { pinned ->
                    emitMessage(
                        if (pinned) s("Folder disematkan", "Folder pinned")
                        else s("Pin folder dilepas", "Folder unpinned")
                    )
                },
                onFailure = { emitMessage(s("Gagal menyematkan folder", "Failed to pin folder")) }
            )
        }
    }

    fun addEntryToFolder(folderId: String, entry: FolderEntryRef) {
        scope.launch {
            engine.addEntryToFolder(folderId, entry).fold(
                onSuccess = {
                    val folderName = engine.libraryState.value.folders.firstOrNull { it.id == folderId }?.name.orEmpty()
                    emitMessage(s("Ditambahkan ke folder \"$folderName\"", "Added to folder \"$folderName\""))
                },
                onFailure = { emitMessage(s("Gagal menambahkan ke folder", "Failed to add to folder")) }
            )
        }
    }

    fun removeEntryFromFolder(folderId: String, type: FolderEntryType, entryId: String) {
        scope.launch {
            engine.removeEntryFromFolder(folderId, type, entryId)
        }
    }

    fun reorderFolderEntries(folderId: String, orderedEntries: List<FolderEntryRef>) {
        scope.launch {
            engine.reorderFolderEntries(folderId, orderedEntries)
        }
    }

    private suspend fun resolveFolderTracks(folder: LibraryFolder): List<TrackItem> {
        val playlistsById = engine.libraryState.value.playlists.associateBy { it.id }
        val collected = mutableListOf<TrackItem>()
        for (entry in folder.items) {
            val tracksForEntry: List<TrackItem> = when (entry.type) {
                FolderEntryType.PLAYLIST -> playlistsById[entry.id]?.tracks.orEmpty()
                FolderEntryType.ALBUM -> {
                    val cached = explore.cachedAlbumTracks(entry.id)
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        val album = engine.libraryState.value.savedAlbums.firstOrNull { it.id == entry.id }
                            ?: AlbumItem(
                                id = entry.id,
                                title = entry.title,
                                artist = entry.subtitle,
                                thumbnailUrl = entry.artworkUrl.ifBlank { null }
                            )
                        engine.getAlbumTracks(album).getOrNull().orEmpty()
                    }
                }
                FolderEntryType.ARTIST -> {
                    val key = normalizeArtistKey(entry.title)
                    val cached = explore.cachedArtistTracks(key)
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        val artist = engine.libraryState.value.likedArtists.firstOrNull { it.id == entry.id }
                            ?: ArtistItem(
                                id = entry.id,
                                name = entry.title,
                                thumbnailUrl = entry.artworkUrl.ifBlank { null }
                            )
                        engine.getArtistProfile(artist).getOrNull()?.popularTracks.orEmpty()
                    }
                }
            }
            for (track in tracksForEntry) {
                if (collected.lastOrNull()?.id != track.id) {
                    collected += track
                }
            }
        }
        return collected
    }

    fun playFolderSequential(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        scope.launch {
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                emitMessage(s("Belum ada lagu di dalam folder ini", "No songs found in this folder"))
                return@launch
            }
            playback.playPlaylist(
                queue = tracks,
                startIndex = 0,
                shuffle = false,
                playlistTitle = folder.name,
                contextType = PlaybackContextType.PLAYLIST
            )
        }
    }

    fun playFolderShuffled(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        scope.launch {
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                emitMessage(s("Belum ada lagu di dalam folder ini", "No songs found in this folder"))
                return@launch
            }
            playback.playPlaylist(
                queue = tracks,
                startIndex = 0,
                shuffle = true,
                playlistTitle = folder.name,
                contextType = PlaybackContextType.PLAYLIST
            )
        }
    }

    fun downloadFolder(folder: LibraryFolder) {
        if (folder.items.isEmpty()) return
        scope.launch {
            emitMessage(s("Menyiapkan unduhan folder…", "Preparing folder download…"))
            val tracks = resolveFolderTracks(folder)
            if (tracks.isEmpty()) {
                emitMessage(s("Belum ada lagu untuk diunduh", "No songs to download"))
                return@launch
            }
            engine.downloadTracks(tracks)
            emitMessage(
                s(
                    "Mengunduh ${tracks.size} lagu dari \"${folder.name}\"",
                    "Downloading ${tracks.size} songs from \"${folder.name}\""
                )
            )
        }
    }

    fun downloadTrack(track: TrackItem) {
        if (track.isLocal) return
        engine.downloadTrack(track)
        tryEmitMessage(s("Mengunduh \"${track.title}\"…", "Downloading \"${track.title}\"…"))
    }

    fun downloadTracks(tracks: List<TrackItem>) {
        val onlineTracks = tracks.filter { !it.isLocal }
        if (onlineTracks.isEmpty()) return
        engine.downloadTracks(onlineTracks)
        tryEmitMessage(
            s(
                "Mengunduh ${onlineTracks.size} lagu ke penyimpanan offline…",
                "Downloading ${onlineTracks.size} songs for offline playback…"
            )
        )
    }

    fun cancelDownload(trackId: String) = engine.cancelDownload(trackId)

    fun deleteDownload(trackId: String) {
        engine.deleteDownload(trackId)
        tryEmitMessage(s("Unduhan dihapus", "Download removed"))
    }

    fun deleteDownloads(trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        trackIds.forEach { engine.deleteDownload(it) }
        tryEmitMessage(s("${trackIds.size} unduhan dihapus", "${trackIds.size} download(s) removed"))
    }

    fun deleteAllDownloads() {
        engine.deleteAllDownloads()
        tryEmitMessage(s("Semua unduhan offline dihapus", "All offline downloads deleted"))
    }

    fun setDownloadWifiOnly(enabled: Boolean) = engine.setDownloadWifiOnly(enabled)
    fun setDownloadQuality(quality: AudioQuality) = engine.setDownloadQuality(quality)

    fun startPlaylistAddMode(playlistId: String) {
        if (playlistId.isBlank()) return
        _activeAddToPlaylistId.value = playlistId
    }

    fun finishPlaylistAddMode(): String? {
        val current = _activeAddToPlaylistId.value
        _activeAddToPlaylistId.value = null
        return current
    }

    fun toggleTrackInActivePlaylist(track: TrackItem) {
        val playlistId = _activeAddToPlaylistId.value ?: return
        val playlist = engine.libraryState.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val exists = playlist.tracks.any { it.id == track.id }
        scope.launch {
            if (exists) {
                engine.removeTrackFromPlaylist(playlistId, track.id)
            } else {
                engine.addTrackToPlaylist(playlistId, track)
            }
        }
    }
}
