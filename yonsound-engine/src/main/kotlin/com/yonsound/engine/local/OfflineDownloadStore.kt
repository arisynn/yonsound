package com.yonsound.engine.local

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.withHighResolutionArtwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Atomic JSON-backed store for internal offline downloads (`filesDir/downloads/`).
 *
 * Audio files are stored strictly inside [downloadsDir] (never public `Music/`) so Android 11-15
 * storage permissions are unnecessary and system galleries remain clean.
 */
internal class OfflineDownloadStore(
    val downloadsDir: File
) {
    private val indexFile: File = File(downloadsDir, INDEX_FILE_NAME)

    private val _state = MutableStateFlow(loadAndVerifyFromDisk())
    val state: StateFlow<OfflineDownloadState> = _state.asStateFlow()

    @Volatile
    private var completedByTrackId: Map<String, OfflineDownloadEntry> = buildCompletedIndex(_state.value)

    private fun buildCompletedIndex(state: OfflineDownloadState): Map<String, OfflineDownloadEntry> {
        val map = HashMap<String, OfflineDownloadEntry>(state.entries.size)
        for (entry in state.entries) {
            if (entry.status == OfflineDownloadStatus.COMPLETED && entry.filePath.isNotBlank()) {
                map[entry.track.id] = entry
            }
        }
        return map
    }

    private fun isOnMainThread(): Boolean = runCatching {
        val main = android.os.Looper.getMainLooper()
        main != null && android.os.Looper.myLooper() == main
    }.getOrDefault(false)

    @Synchronized
    fun upsertEntry(entry: OfflineDownloadEntry) {
        update(persist = true) { current ->
            val filtered = current.entries.filterNot { it.track.id == entry.track.id }
            val nextEntries = listOf(entry) + filtered
            current.copy(
                entries = nextEntries,
                totalSizeBytes = computeTotalSize(nextEntries)
            )
        }
    }

    @Synchronized
    fun updateProgress(trackId: String, progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        val current = _state.value
        val idx = current.entries.indexOfFirst { it.track.id == trackId }
        if (idx < 0) return
        val existing = current.entries[idx]
        if (existing.status != OfflineDownloadStatus.DOWNLOADING) return
        if (kotlin.math.abs(existing.progress - clamped) < 0.005f) return
        val mutable = current.entries.toMutableList()
        mutable[idx] = existing.copy(progress = clamped)
        _state.value = current.copy(entries = mutable)
    }

    @Synchronized
    fun removeEntry(trackId: String, deleteFile: Boolean = true): Boolean {
        val current = _state.value
        val existing = current.entries.firstOrNull { it.track.id == trackId }
        if (deleteFile) {
            existing?.filePath?.takeIf { it.isNotBlank() }?.let { path ->
                val f = File(path)
                runCatching { f.delete() }
                runCatching { partFileFor(f).delete() }
            }
            cleanupMatchingFiles(trackId)
        }
        if (existing == null) return false
        update(persist = true) { state ->
            val nextEntries = state.entries.filterNot { it.track.id == trackId }
            state.copy(
                entries = nextEntries,
                totalSizeBytes = computeTotalSize(nextEntries)
            )
        }
        return true
    }

    @Synchronized
    fun clearAll(): Int {
        val current = _state.value
        val removedCount = current.entries.size
        for (entry in current.entries) {
            entry.filePath.takeIf { it.isNotBlank() }?.let { path ->
                val f = File(path)
                runCatching { f.delete() }
                runCatching { partFileFor(f).delete() }
            }
        }
        if (downloadsDir.isDirectory) {
            downloadsDir.listFiles()?.forEach { child ->
                if (child.isFile && child.name != INDEX_FILE_NAME && child.name != "$INDEX_FILE_NAME.tmp") {
                    runCatching { child.delete() }
                }
            }
        }
        update(persist = true) { state ->
            state.copy(entries = emptyList(), totalSizeBytes = 0L)
        }
        return removedCount
    }

    @Synchronized
    fun setWifiOnly(enabled: Boolean) {
        if (_state.value.wifiOnly == enabled) return
        update(persist = true) { it.copy(wifiOnly = enabled) }
    }

    @Synchronized
    fun setDownloadQuality(quality: AudioQuality) {
        if (_state.value.downloadQuality == quality) return
        update(persist = true) { it.copy(downloadQuality = quality) }
    }

    fun findCompleted(trackId: String): OfflineDownloadEntry? {
        val entry = completedByTrackId[trackId] ?: return null
        // Avoid synchronous disk I/O and JSON rewrites on the UI/main thread; disk verification
        // happens at startup and on IO loader threads.
        if (isOnMainThread()) return entry
        val file = entry.filePath.takeIf { it.isNotBlank() }?.let(::File)
        if (file == null || !file.isFile || file.length() <= 0L) {
            // File disappeared from disk; prune stale entry off main thread.
            removeEntry(trackId, deleteFile = false)
            return null
        }
        return entry
    }

    fun targetFileFor(trackId: String, mimeType: String): File {
        val safeId = sanitizeTrackId(trackId)
        val ext = extensionForMimeType(mimeType)
        return File(downloadsDir, "$safeId.$ext")
    }

    fun partFileFor(targetFile: File): File =
        File(targetFile.parentFile ?: downloadsDir, "${targetFile.name}$PART_SUFFIX")

    private fun cleanupMatchingFiles(trackId: String) {
        if (!downloadsDir.isDirectory) return
        val prefix = "${sanitizeTrackId(trackId)}."
        downloadsDir.listFiles()?.forEach { child ->
            if (child.isFile && child.name.startsWith(prefix)) {
                runCatching { child.delete() }
            }
        }
    }

    private fun update(persist: Boolean, transform: (OfflineDownloadState) -> OfflineDownloadState) {
        val next = transform(_state.value)
        completedByTrackId = buildCompletedIndex(next)
        _state.value = next
        if (persist) persistToDisk(next)
    }

    private fun persistToDisk(state: OfflineDownloadState) {
        runCatching {
            downloadsDir.mkdirs()
            val root = JSONObject().apply {
                put("version", SCHEMA_VERSION)
                put("wifiOnly", state.wifiOnly)
                put("downloadQuality", state.downloadQuality.name)
                put("entries", JSONArray().apply {
                    state.entries.forEach { put(it.toJson()) }
                })
            }
            val tmp = File(downloadsDir, "$INDEX_FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
        }
    }

    private fun loadAndVerifyFromDisk(): OfflineDownloadState {
        // Always clean orphaned partial files left by a killed download process.
        if (downloadsDir.isDirectory) {
            downloadsDir.listFiles()?.forEach { child ->
                if (child.isFile && child.name.endsWith(PART_SUFFIX)) {
                    runCatching { child.delete() }
                }
            }
        }
        if (!indexFile.isFile) return OfflineDownloadState()

        var dirty = false
        val loaded = runCatching {
            val root = JSONObject(indexFile.readText())
            val wifiOnly = root.optBoolean("wifiOnly", true)
            val downloadQuality = runCatching {
                AudioQuality.valueOf(root.optString("downloadQuality", AudioQuality.MEDIUM.name))
            }.getOrDefault(AudioQuality.MEDIUM)

            val rawArr = root.optJSONArray("entries")
            val verifiedEntries = mutableListOf<OfflineDownloadEntry>()
            val seenIds = HashSet<String>()
            if (rawArr != null) {
                for (i in 0 until rawArr.length()) {
                    val parsed = rawArr.optJSONObject(i)?.toEntry()
                    if (parsed == null) {
                        dirty = true
                        continue
                    }
                    if (!seenIds.add(parsed.track.id)) {
                        dirty = true
                        continue
                    }
                    when (parsed.status) {
                        OfflineDownloadStatus.COMPLETED -> {
                            val file = parsed.filePath.takeIf { it.isNotBlank() }?.let(::File)
                            if (file != null && file.isFile && file.length() > 0L) {
                                val actualSize = file.length()
                                if (actualSize != parsed.sizeBytes) {
                                    dirty = true
                                    verifiedEntries += parsed.copy(sizeBytes = actualSize, progress = 1f)
                                } else {
                                    verifiedEntries += parsed
                                }
                            } else {
                                // Missing or empty file: prune stale entry.
                                dirty = true
                            }
                        }
                        OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING -> {
                            // Interrupted by process restart.
                            dirty = true
                            verifiedEntries += parsed.copy(
                                status = OfflineDownloadStatus.FAILED,
                                progress = 0f,
                                errorMessage = parsed.errorMessage ?: "Unduhan terhenti"
                            )
                        }
                        OfflineDownloadStatus.FAILED -> {
                            verifiedEntries += parsed
                        }
                    }
                }
            }
            OfflineDownloadState(
                entries = verifiedEntries,
                wifiOnly = wifiOnly,
                downloadQuality = downloadQuality,
                totalSizeBytes = computeTotalSize(verifiedEntries)
            )
        }.getOrElse {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
            OfflineDownloadState()
        }

        if (dirty) {
            persistToDisk(loaded)
        }
        return loaded
    }

    private fun computeTotalSize(entries: List<OfflineDownloadEntry>): Long =
        entries.asSequence()
            .filter { it.status == OfflineDownloadStatus.COMPLETED }
            .sumOf { it.sizeBytes.coerceAtLeast(0L) }

    private fun OfflineDownloadEntry.toJson(): JSONObject = JSONObject().apply {
        put("track", track.toJson())
        put("status", status.name)
        put("progress", progress.toDouble())
        if (filePath.isNotEmpty()) put("filePath", filePath)
        put("sizeBytes", sizeBytes)
        if (mimeType.isNotEmpty()) put("mimeType", mimeType)
        bitrateKbps?.takeIf { it > 0 }?.let { put("bitrateKbps", it) }
        put("quality", quality.name)
        put("downloadedAtEpochMs", downloadedAtEpochMs)
        errorMessage?.takeIf { it.isNotBlank() }?.let { put("errorMessage", it) }
    }

    private fun JSONObject.toEntry(): OfflineDownloadEntry? {
        val track = optJSONObject("track")?.toTrackItem() ?: return null
        val status = runCatching { OfflineDownloadStatus.valueOf(optString("status")) }
            .getOrDefault(OfflineDownloadStatus.FAILED)
        val quality = runCatching { AudioQuality.valueOf(optString("quality", AudioQuality.MEDIUM.name)) }
            .getOrDefault(AudioQuality.MEDIUM)
        return OfflineDownloadEntry(
            track = track,
            status = status,
            progress = optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
            filePath = optString("filePath", ""),
            sizeBytes = optLong("sizeBytes", 0L).coerceAtLeast(0L),
            mimeType = optString("mimeType", ""),
            bitrateKbps = optInt("bitrateKbps", 0).takeIf { it > 0 },
            quality = quality,
            downloadedAtEpochMs = optLong("downloadedAtEpochMs", 0L),
            errorMessage = optString("errorMessage").takeIf { it.isNotBlank() }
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
            audioFormat = optString("audioFormat").takeIf { it.isNotBlank() },
            bitrateKbps = optInt("bitrateKbps", 0).takeIf { it > 0 },
            sampleRateHz = optInt("sampleRateHz", 0).takeIf { it > 0 }
        )
    }

    companion object {
        const val DEFAULT_DIR_NAME = "downloads"
        const val INDEX_FILE_NAME = "downloads_index.json"
        const val PART_SUFFIX = ".part"
        private const val SCHEMA_VERSION = 1

        private val SAFE_ID_REGEX = Regex("[^A-Za-z0-9_-]")

        fun sanitizeTrackId(trackId: String): String {
            val cleaned = SAFE_ID_REGEX.replace(trackId.trim(), "_").take(80)
            return cleaned.ifBlank { "track_${trackId.hashCode().toUInt()}" }
        }

        fun extensionForMimeType(mimeType: String): String {
            val lower = mimeType.lowercase(Locale.ROOT)
            return when {
                lower.contains("webm") -> "webm"
                lower.contains("opus") -> "opus"
                lower.contains("ogg") || lower.contains("vorbis") -> "ogg"
                lower.contains("flac") -> "flac"
                lower.contains("mpeg") || lower.contains("mp3") -> "mp3"
                lower.contains("wav") -> "wav"
                lower.contains("aac") && !lower.contains("mp4") -> "aac"
                else -> "m4a"
            }
        }

        fun formatLabelForMimeType(mimeType: String): String? {
            val lower = mimeType.lowercase(Locale.ROOT)
            return when {
                lower.contains("opus") || lower.contains("webm") -> "OPUS"
                lower.contains("mp4") || lower.contains("m4a") || lower.contains("aac") -> "M4A"
                lower.contains("flac") -> "FLAC"
                lower.contains("mpeg") || lower.contains("mp3") -> "MP3"
                lower.contains("ogg") || lower.contains("vorbis") -> "OGG"
                lower.contains("wav") -> "WAV"
                else -> null
            }
        }
    }
}
