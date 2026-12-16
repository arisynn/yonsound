package com.yonsound.engine

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.LibraryRestoreReport
import com.yonsound.engine.api.PlaylistImportReport
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.library.PlaylistFileCodec
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates M3U8/TXT playlist import/export and JSON library backup/restore for [YonsoundEngineImpl].
 */
internal class EngineImportExportCoordinator(
    private val library: YonsoundLibrary,
    private val sourceProvider: MusicSourceProvider,
    private val localAudioManager: LocalAudioLibraryManager,
    private val isReleased: () -> Boolean,
    private val onLibraryMutated: () -> Unit
) {
    suspend fun importPlaylistFromText(
        name: String,
        content: String,
        extension: String,
        onProgress: (Int, Int) -> Unit
    ): Result<PlaylistImportReport> = withContext(Dispatchers.IO) {
        check(!isReleased()) { "Get a new engine after release" }
        try {
            val entries = PlaylistFileCodec.parsePlaylist(content, extension)
            if (entries.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Tidak ada lagu yang terbaca di file playlist"))
            }
            val total = entries.size
            val done = AtomicInteger(0)
            val localMatches = AtomicInteger(0)
            val streamMatches = AtomicInteger(0)
            val semaphore = Semaphore(4)

            val resolved: List<TrackItem?> = coroutineScope {
                entries.map { entry ->
                    async {
                        val match: TrackItem? = try {
                            // 1. Prioritize instant offline local audio match
                            val localHit = localAudioManager.resolveLocalMatchByQuery(
                                title = entry.title,
                                artist = entry.artist,
                                durationMs = entry.durationMs,
                                requireEnabled = false
                            )
                            if (localHit != null) {
                                localMatches.incrementAndGet()
                                localHit
                            } else {
                                // 2. Fallback to streaming catalog lookup with bounded concurrency
                                semaphore.withPermit {
                                    val query = buildString {
                                        if (!entry.artist.isNullOrBlank()) append(entry.artist).append(' ')
                                        append(entry.title)
                                    }.trim()
                                    val found = runCatching { sourceProvider.searchTracks(query, limit = 3) }
                                        .getOrDefault(emptyList())
                                        .firstOrNull()
                                    if (found != null) {
                                        streamMatches.incrementAndGet()
                                    }
                                    found
                                }
                            }
                        } finally {
                            onProgress(done.incrementAndGet(), total)
                        }
                        match
                    }
                }.awaitAll()
            }

            val tracks = resolved.filterNotNull().distinctBy { it.id }
            if (tracks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Tidak ada lagu yang berhasil dicocokkan"))
            }
            val cleanExt = extension.trim().trimStart('.').lowercase().ifBlank { "m3u8" }
            val playlist = library.createImportedPlaylist(
                title = name.ifBlank { "Playlist Impor" },
                tracks = tracks,
                subtitle = "Diimpor dari .$cleanExt"
            )
            Result.success(
                PlaylistImportReport(
                    playlist = playlist,
                    totalEntries = total,
                    matchedLocal = localMatches.get(),
                    matchedStreaming = streamMatches.get(),
                    skippedCount = (total - localMatches.get() - streamMatches.get()).coerceAtLeast(0)
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, error)
            Result.failure(error)
        }
    }

    fun exportPlaylistToM3u8(playlistId: String): Result<String> {
        val playlist = library.state.value.playlists.firstOrNull { it.id == playlistId }
            ?: return Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        return runCatching { PlaylistFileCodec.exportToM3u8(playlist) }
    }

    fun exportPlaylistToTxt(playlistId: String): Result<String> {
        val playlist = library.state.value.playlists.firstOrNull { it.id == playlistId }
            ?: return Result.failure(IllegalArgumentException("Playlist tidak ditemukan"))
        return runCatching { PlaylistFileCodec.exportToTxt(playlist) }
    }

    fun exportLibraryBackupJson(): Result<String> =
        runCatching { PlaylistFileCodec.exportBackupJson(library.state.value) }

    suspend fun restoreLibraryBackupJson(json: String): Result<LibraryRestoreReport> =
        withContext(Dispatchers.IO) {
            check(!isReleased()) { "Get a new engine after release" }
            val parsed = PlaylistFileCodec.parseBackupJson(json)
            if (parsed.isFailure) {
                return@withContext Result.failure(
                    parsed.exceptionOrNull() ?: IllegalArgumentException("File cadangan tidak valid")
                )
            }
            val (merged, report) = PlaylistFileCodec.mergeBackup(library.state.value, parsed.getOrThrow())
            library.applyMergedState(merged)
            onLibraryMutated()
            Result.success(report)
        }
}
