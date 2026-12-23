package com.yonsound.engine.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.LocalFolderEntry
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale

data class DiscoveredLocalFile(
    val uri: String,
    val folderTreeUri: String,
    val fileName: String,
    val mimeType: String? = null,
    val lastModifiedMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val format: String,
    val folderArtworkUri: String? = null,
    val lrcUri: String? = null
)

data class IndexedLocalFile(
    val id: String,
    val uri: String,
    val folderTreeUri: String,
    val fileName: String,
    val lastModifiedMs: Long,
    val sizeBytes: Long,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val format: String,
    val artworkUri: String? = null,
    val normalizedTitleKey: String = LocalAudioMatcher.normalizeTitle(title, artist),
    val normalizedArtistKey: String = LocalAudioMatcher.extractPrimaryArtist(artist),
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val lrcUri: String? = null
) {
    fun toTrackItem(): TrackItem = TrackItem(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = artworkUri,
        isExplicit = false,
        isOfficialUpload = false,
        localUri = uri,
        audioFormat = format,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz
    )
}

data class LocalAudioIndexSnapshot(
    val enabled: Boolean = false,
    val folders: List<LocalFolderEntry> = emptyList(),
    val entries: List<IndexedLocalFile> = emptyList(),
    val lastScannedAtEpochMs: Long? = null,
    val schemaVersion: Int = LocalAudioIndexStore.INDEX_SCHEMA_VERSION
)

data class IncrementalDiffResult(
    val reusedEntries: List<IndexedLocalFile>,
    val filesToExtract: List<DiscoveredLocalFile>
)

/**
 * Pure-Kotlin helpers for audio format detection, filename metadata fallback,
 * deterministic `local_` IDs, and incremental diffing.
 */
object LocalAudioMetadataUtils {
    const val LOCAL_ID_PREFIX = "local_"

    private val EXTENSION_FORMAT_MAP: Map<String, String> = mapOf(
        "flac" to "FLAC",
        "mp3" to "MP3",
        "m4a" to "M4A",
        "aac" to "AAC",
        "opus" to "OPUS",
        "ogg" to "OGG",
        "wav" to "WAV",
        "alac" to "ALAC",
        "aiff" to "AIFF",
        "aif" to "AIFF",
        "wma" to "WMA"
    )

    private val MIME_FORMAT_MAP: Map<String, String> = mapOf(
        "audio/flac" to "FLAC",
        "audio/x-flac" to "FLAC",
        "audio/mpeg" to "MP3",
        "audio/mp3" to "MP3",
        "audio/mp4" to "M4A",
        "audio/x-m4a" to "M4A",
        "audio/m4a" to "M4A",
        "audio/aac" to "AAC",
        "audio/aacp" to "AAC",
        "audio/x-aac" to "AAC",
        "audio/opus" to "OPUS",
        "audio/ogg" to "OGG",
        "application/ogg" to "OGG",
        "audio/vorbis" to "OGG",
        "audio/wav" to "WAV",
        "audio/x-wav" to "WAV",
        "audio/wave" to "WAV",
        "audio/vnd.wave" to "WAV",
        "audio/alac" to "ALAC",
        "audio/x-alac" to "ALAC",
        "audio/aiff" to "AIFF",
        "audio/x-aiff" to "AIFF",
        "audio/x-ms-wma" to "WMA",
        "audio/wma" to "WMA"
    )

    private val DISC_TRACK_PREFIX_REGEX = Regex("""^\s*(?:\d{1,2}\s*-\s*)?\d{1,3}\s*[-._)]\s*""")
    private val BARE_TRACK_NUM_BEFORE_ARTIST_REGEX = Regex("""^\s*\d{2,3}\s+(?=.+\s+[-–—]\s+.+)""")
    private val ARTIST_TITLE_SPLIT_REGEX = Regex("""\s+[-–—]\s+|\s*[–—]\s*""")

    /**
     * Detects one of the 10 supported audio formats from file extension (preferred) or MIME type.
     * Returns null for unsupported / non-audio files.
     */
    fun detectAudioFormat(fileName: String, mimeType: String? = null): String? {
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val dotIdx = cleanName.lastIndexOf('.')
        if (dotIdx > 0 && dotIdx < cleanName.lastIndex) {
            val ext = cleanName.substring(dotIdx + 1).lowercase(Locale.ROOT)
            EXTENSION_FORMAT_MAP[ext]?.let { return it }
            // Explicitly reject known non-audio extensions even if a misconfigured provider sets audio MIME
            if (ext in NON_AUDIO_EXTENSIONS) return null
        }
        val cleanMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (!cleanMime.isNullOrEmpty()) {
            MIME_FORMAT_MAP[cleanMime]?.let { return it }
        }
        return null
    }

    private val NON_AUDIO_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "svg",
        "txt", "lrc", "m3u", "m3u8", "json", "xml", "pdf", "zip", "rar",
        "mp4", "mkv", "webm", "mov", "avi", "nomedia", "db", "ini"
    )

    /**
     * Parses artist and title from a filename such as:
     * - `"Tulus - Monokrom.flac"` -> `("Tulus", "Monokrom")`
     * - `"02 - Bruno Major - Easily.mp3"` -> `("Bruno Major", "Easily")`
     * - `"01. Style.m4a"` -> `(null, "Style")`
     * - `"1-03 - NIKI - Every Summertime.flac"` -> `("NIKI", "Every Summertime")`
     */
    fun parseFilenameMetadata(fileName: String): Pair<String?, String> {
        var base = fileName.replace('\\', '/').substringAfterLast('/').trim()
        val dotIdx = base.lastIndexOf('.')
        if (dotIdx > 0) {
            val ext = base.substring(dotIdx + 1).lowercase(Locale.ROOT)
            if (ext in EXTENSION_FORMAT_MAP) {
                base = base.substring(0, dotIdx).trim()
            }
        }
        if (!base.contains(' ') && base.contains('_')) {
            base = base.replace('_', ' ').trim()
        }
        base = DISC_TRACK_PREFIX_REGEX.replace(base, "").trim()
        base = BARE_TRACK_NUM_BEFORE_ARTIST_REGEX.replace(base, "").trim()

        val splitMatch = ARTIST_TITLE_SPLIT_REGEX.find(base)
        if (splitMatch != null) {
            val left = base.substring(0, splitMatch.range.first).trim()
            val right = base.substring(splitMatch.range.last + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return left to right
            }
        }
        return null to base.ifBlank { "Tanpa Judul" }
    }

    /**
     * Computes the incremental scan diff: files whose `uri`, `lastModifiedMs`, and `sizeBytes`
     * are unchanged (and whose persisted artwork is intact and not in legacy `cacheDir`) are reused
     * immediately without touching [MediaMetadataRetriever].
     */
    fun incrementalDiff(
        existingEntries: List<IndexedLocalFile>,
        discoveredFiles: List<DiscoveredLocalFile>,
        forceReextract: Boolean = false,
        artworkExists: (String?) -> Boolean = { true }
    ): IncrementalDiffResult {
        if (discoveredFiles.isEmpty()) {
            return IncrementalDiffResult(emptyList(), emptyList())
        }
        val existingByUri = existingEntries.associateBy { it.uri }
        val reused = mutableListOf<IndexedLocalFile>()
        val toExtract = mutableListOf<DiscoveredLocalFile>()

        for (file in discoveredFiles) {
            val existing = existingByUri[file.uri]
            val artworkHealthy = if (existing == null) {
                false
            } else {
                val art = existing.artworkUri
                val isLegacyCacheArt = art != null && art.contains("/cache/local_artwork/")
                val missingDiskArt = art != null && !artworkExists(art)
                val missingFolderArt = art == null && file.folderArtworkUri != null
                !isLegacyCacheArt && !missingDiskArt && !missingFolderArt
            }
            val unchanged = !forceReextract &&
                existing != null &&
                artworkHealthy &&
                existing.lastModifiedMs == file.lastModifiedMs &&
                existing.sizeBytes == file.sizeBytes &&
                existing.fileName == file.fileName
            if (unchanged) {
                val baseEntry = existing!!
                reused += if (baseEntry.folderTreeUri == file.folderTreeUri && baseEntry.lrcUri == file.lrcUri) {
                    baseEntry
                } else {
                    baseEntry.copy(folderTreeUri = file.folderTreeUri, lrcUri = file.lrcUri)
                }
            } else {
                toExtract += file
            }
        }
        return IncrementalDiffResult(reusedEntries = reused, filesToExtract = toExtract)
    }

    /**
     * Generates a deterministic, YouTube-distinct track ID (`local_<12 hex chars>`) for a local URI.
     */
    fun localTrackIdForUri(uri: String): String =
        "$LOCAL_ID_PREFIX${sha1Hex(uri.toByteArray(Charsets.UTF_8)).take(12)}"

    fun isLocalTrackId(trackId: String): Boolean = trackId.startsWith(LOCAL_ID_PREFIX)

    internal fun sha1Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}

/**
 * Pure-Kotlin atomic JSON persistence layer for `local_audio_index.json` and `local_yt_bridge.json`.
 * Loads in < 20 ms at startup without touching SAF.
 */
class LocalAudioIndexStore(
    private val indexFile: File? = null,
    private val bridgeFile: File? = null
) {
    @Synchronized
    fun loadSnapshot(): LocalAudioIndexSnapshot {
        val file = indexFile ?: return LocalAudioIndexSnapshot()
        if (!file.exists()) return LocalAudioIndexSnapshot()
        return runCatching {
            val root = JSONObject(file.readText())
            val enabled = root.optBoolean("enabled", false)
            val lastScanned = if (root.has("lastScannedAtEpochMs") && !root.isNull("lastScannedAtEpochMs")) {
                root.optLong("lastScannedAtEpochMs", 0L).takeIf { it > 0L }
            } else null

            val folders = root.optJSONArray("folders")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toLocalFolderEntry() }
            }.orEmpty()

            val entries = root.optJSONArray("entries")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toIndexedLocalFile() }
            }.orEmpty()

            LocalAudioIndexSnapshot(
                enabled = enabled,
                folders = folders,
                entries = entries,
                lastScannedAtEpochMs = lastScanned,
                schemaVersion = root.optInt("version", 1)
            )
        }.getOrElse {
            LocalAudioIndexSnapshot()
        }
    }

    @Synchronized
    fun saveSnapshot(snapshot: LocalAudioIndexSnapshot) {
        val file = indexFile ?: return
        runCatching {
            val root = JSONObject().apply {
                put("version", INDEX_SCHEMA_VERSION)
                put("enabled", snapshot.enabled)
                if (snapshot.lastScannedAtEpochMs != null) {
                    put("lastScannedAtEpochMs", snapshot.lastScannedAtEpochMs)
                }
                put("folders", JSONArray().apply {
                    snapshot.folders.forEach { put(it.toJson()) }
                })
                put("entries", JSONArray().apply {
                    snapshot.entries.forEach { put(it.toJson()) }
                })
            }
            writeAtomically(file, root.toString())
        }
    }

    @Synchronized
    fun loadBridgeMap(): Map<String, String> {
        val file = bridgeFile ?: return emptyMap()
        if (!file.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(file.readText())
            buildMap {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = root.optString(key).takeIf { it.isNotBlank() }
                    if (key.isNotBlank() && value != null) put(key, value)
                }
            }
        }.getOrElse { emptyMap() }
    }

    @Synchronized
    fun saveBridgeMap(map: Map<String, String>) {
        val file = bridgeFile ?: return
        runCatching {
            val root = JSONObject().apply {
                map.forEach { (localId, ytId) ->
                    if (localId.isNotBlank() && ytId.isNotBlank()) put(localId, ytId)
                }
            }
            writeAtomically(file, root.toString())
        }
    }

    private fun writeAtomically(file: File, payload: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(payload)
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
    }

    private fun LocalFolderEntry.toJson(): JSONObject = JSONObject().apply {
        put("treeUri", treeUri)
        put("displayName", displayName)
        put("trackCount", trackCount)
    }

    private fun JSONObject.toLocalFolderEntry(): LocalFolderEntry? {
        val treeUri = optString("treeUri").takeIf { it.isNotBlank() } ?: return null
        val displayName = optString("displayName").ifBlank { treeUri.substringAfterLast('/') }
        return LocalFolderEntry(
            treeUri = treeUri,
            displayName = displayName,
            trackCount = optInt("trackCount", 0).coerceAtLeast(0)
        )
    }

    private fun IndexedLocalFile.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("uri", uri)
        put("folderTreeUri", folderTreeUri)
        put("fileName", fileName)
        put("lastModifiedMs", lastModifiedMs)
        put("sizeBytes", sizeBytes)
        put("title", title)
        put("artist", artist)
        album?.let { put("album", it) }
        put("durationMs", durationMs)
        put("format", format)
        artworkUri?.let { put("artworkUri", it) }
        put("normalizedTitleKey", normalizedTitleKey)
        put("normalizedArtistKey", normalizedArtistKey)
        bitrateKbps?.takeIf { it > 0 }?.let { put("bitrateKbps", it) }
        sampleRateHz?.takeIf { it > 0 }?.let { put("sampleRateHz", it) }
        lrcUri?.takeIf { it.isNotBlank() }?.let { put("lrcUri", it) }
    }

    private fun JSONObject.toIndexedLocalFile(): IndexedLocalFile? {
        val uri = optString("uri").takeIf { it.isNotBlank() } ?: return null
        val fileName = optString("fileName").takeIf { it.isNotBlank() } ?: return null
        val format = optString("format").takeIf { it.isNotBlank() }
            ?: LocalAudioMetadataUtils.detectAudioFormat(fileName)
            ?: return null
        val title = optString("title").takeIf { it.isNotBlank() }
            ?: LocalAudioMetadataUtils.parseFilenameMetadata(fileName).second
        val artist = optString("artist").takeIf { it.isNotBlank() } ?: DEFAULT_ARTIST_NAME
        val id = optString("id").takeIf { it.isNotBlank() } ?: LocalAudioMetadataUtils.localTrackIdForUri(uri)
        return IndexedLocalFile(
            id = id,
            uri = uri,
            folderTreeUri = optString("folderTreeUri"),
            fileName = fileName,
            lastModifiedMs = optLong("lastModifiedMs", 0L),
            sizeBytes = optLong("sizeBytes", 0L),
            title = title,
            artist = artist,
            album = optString("album").takeIf { it.isNotBlank() },
            durationMs = optLong("durationMs", 0L).coerceAtLeast(0L),
            format = format,
            artworkUri = optString("artworkUri").takeIf { it.isNotBlank() },
            normalizedTitleKey = optString("normalizedTitleKey").takeIf { it.isNotBlank() }
                ?: LocalAudioMatcher.normalizeTitle(title, artist),
            normalizedArtistKey = optString("normalizedArtistKey").takeIf { it.isNotBlank() }
                ?: LocalAudioMatcher.extractPrimaryArtist(artist),
            bitrateKbps = optInt("bitrateKbps", 0).takeIf { it > 0 },
            sampleRateHz = optInt("sampleRateHz", 0).takeIf { it > 0 },
            lrcUri = optString("lrcUri").takeIf { it.isNotBlank() }
        )
    }

    companion object {
        const val INDEX_SCHEMA_VERSION = 2
        const val DEFAULT_ARTIST_NAME = "Artis Tidak Dikenal"
    }
}

/**
 * Scanner abstraction so [LocalAudioLibraryManager] can use Android SAF in production
 * and deterministic fakes in JVM tests.
 */
interface LocalAudioScanner {
    fun discoverFiles(treeUri: String): List<DiscoveredLocalFile>
    fun extractMetadata(file: DiscoveredLocalFile): IndexedLocalFile
    fun pruneOrphanArtwork(activeArtworkUris: Set<String>) = Unit
}

/**
 * Android SAF scanner that traverses ONLY user-selected `treeUri` folders recursively
 * (never scans whole device storage), extracts tags via [MediaMetadataRetriever] + [FlacMetadataReader]
 * with folder cover & filename fallbacks, and persists embedded album art thumbnails in
 * `filesDir/local_artwork/` (surviving cache clears).
 */
class SafLocalAudioScanner(
    private val context: Context
) : LocalAudioScanner {

    private val artworkDir: File by lazy {
        File(context.filesDir, "local_artwork").apply { mkdirs() }
    }

    override fun discoverFiles(treeUri: String): List<DiscoveredLocalFile> {
        val parsedTreeUri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return emptyList()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(parsedTreeUri) }.getOrNull()
            ?: return emptyList()

        val discovered = mutableListOf<DiscoveredLocalFile>()
        val visitedDirs = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)
        visitedDirs.add(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        while (queue.isNotEmpty()) {
            val (currentDocId, depth) = queue.removeFirst()
            if (depth > MAX_RECURSION_DEPTH) continue

            val childrenUri = runCatching {
                DocumentsContract.buildChildDocumentsUriUsingTree(parsedTreeUri, currentDocId)
            }.getOrNull() ?: continue

            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                    val dirAudioFiles = mutableListOf<DiscoveredLocalFile>()
                    val dirLrcByStem = HashMap<String, String>()
                    var bestFolderCoverUri: String? = null
                    var bestFolderCoverPriority = Int.MAX_VALUE

                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                        val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        val mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                        val lastModified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L

                        if (docId.isNullOrBlank() || displayName.isNullOrBlank()) continue
                        if (displayName.startsWith(".")) continue

                        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (visitedDirs.add(docId)) {
                                queue.addLast(docId to (depth + 1))
                            }
                            continue
                        }

                        if (displayName.endsWith(".lrc", ignoreCase = true) && displayName.length > 4) {
                            val stem = displayName.substring(0, displayName.length - 4).trim().lowercase(Locale.ROOT)
                            if (stem.isNotEmpty()) {
                                dirLrcByStem.putIfAbsent(
                                    stem,
                                    DocumentsContract.buildDocumentUriUsingTree(parsedTreeUri, docId).toString()
                                )
                            }
                            continue
                        }

                        val coverPriority = folderCoverPriority(displayName)
                        if (coverPriority != null && coverPriority < bestFolderCoverPriority) {
                            bestFolderCoverPriority = coverPriority
                            bestFolderCoverUri = DocumentsContract.buildDocumentUriUsingTree(parsedTreeUri, docId).toString()
                            continue
                        }

                        val format = LocalAudioMetadataUtils.detectAudioFormat(displayName, mimeType) ?: continue
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(parsedTreeUri, docId).toString()
                        dirAudioFiles += DiscoveredLocalFile(
                            uri = docUri,
                            folderTreeUri = treeUri,
                            fileName = displayName,
                            mimeType = mimeType,
                            lastModifiedMs = lastModified,
                            sizeBytes = sizeBytes,
                            format = format
                        )
                    }

                    dirAudioFiles.forEach { audio ->
                        val stem = audio.fileName.substringBeforeLast('.', audio.fileName)
                            .trim()
                            .lowercase(Locale.ROOT)
                        val matchedLrc = dirLrcByStem[stem]
                        discovered += if (bestFolderCoverUri != null || matchedLrc != null) {
                            audio.copy(folderArtworkUri = bestFolderCoverUri, lrcUri = matchedLrc)
                        } else {
                            audio
                        }
                    }
                }
            }
        }

        return discovered
    }

    override fun extractMetadata(file: DiscoveredLocalFile): IndexedLocalFile {
        val (fallbackArtist, fallbackTitle) = LocalAudioMetadataUtils.parseFilenameMetadata(file.fileName)
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var durationMs = 0L
        var artworkUri: String? = null
        var embeddedPic: ByteArray? = null
        var bitrateKbps: Int? = null
        var sampleRateHz: Int? = null
        val parsedUri = Uri.parse(file.uri)

        val retriever = MediaMetadataRetriever()
        try {
            val fdSet = runCatching {
                context.contentResolver.openFileDescriptor(parsedUri, "r")?.use { pfd ->
                    retriever.setDataSource(pfd.fileDescriptor)
                    true
                } ?: false
            }.getOrDefault(false)
            if (!fdSet) {
                retriever.setDataSource(context, parsedUri)
            }
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
            artist = (
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                )?.trim()?.takeIf { it.isNotEmpty() }
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotEmpty() }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.trim()
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?.let { (it / 1000L).toInt().coerceAtLeast(1) }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    ?.trim()
                    ?.toIntOrNull()
                    ?.takeIf { it > 0 }
            }
            embeddedPic = runCatching { retriever.embeddedPicture }.getOrNull()?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            // Gracefully fall back to FLAC parser / folder cover / filename metadata
        } finally {
            runCatching { retriever.release() }
        }

        // Pure-Kotlin FLAC header fallback when MediaMetadataRetriever misses tags/picture on SAF content://
        if (file.format.equals("FLAC", ignoreCase = true) &&
            (title == null || artist == null || album == null || durationMs <= 0L || sampleRateHz == null || embeddedPic == null)
        ) {
            val flacMeta = runCatching {
                context.contentResolver.openInputStream(parsedUri)?.buffered()?.use { stream ->
                    FlacMetadataReader.read(stream)
                }
            }.getOrNull()
            if (flacMeta != null) {
                if (title == null) title = flacMeta.title
                if (artist == null) artist = flacMeta.artist
                if (album == null) album = flacMeta.album
                if (durationMs <= 0L && flacMeta.durationMs > 0L) durationMs = flacMeta.durationMs
                if (sampleRateHz == null && flacMeta.sampleRateHz != null) sampleRateHz = flacMeta.sampleRateHz
                if (embeddedPic == null && flacMeta.artworkBytes != null && flacMeta.artworkBytes.isNotEmpty()) {
                    embeddedPic = flacMeta.artworkBytes
                }
            }
        }

        if (embeddedPic != null) {
            artworkUri = persistArtworkThumbnail(embeddedPic)
        } else if (!file.folderArtworkUri.isNullOrBlank()) {
            val folderCoverBytes = readBoundedUriBytes(Uri.parse(file.folderArtworkUri), MAX_FOLDER_ARTWORK_BYTES)
            if (folderCoverBytes != null && folderCoverBytes.isNotEmpty()) {
                artworkUri = persistArtworkThumbnail(folderCoverBytes)
            }
        }

        val resolvedTitle = title ?: fallbackTitle
        val resolvedArtist = artist ?: fallbackArtist ?: LocalAudioIndexStore.DEFAULT_ARTIST_NAME

        return IndexedLocalFile(
            id = LocalAudioMetadataUtils.localTrackIdForUri(file.uri),
            uri = file.uri,
            folderTreeUri = file.folderTreeUri,
            fileName = file.fileName,
            lastModifiedMs = file.lastModifiedMs,
            sizeBytes = file.sizeBytes,
            title = resolvedTitle,
            artist = resolvedArtist,
            album = album,
            durationMs = durationMs,
            format = file.format,
            artworkUri = artworkUri,
            normalizedTitleKey = LocalAudioMatcher.normalizeTitle(resolvedTitle, resolvedArtist),
            normalizedArtistKey = LocalAudioMatcher.extractPrimaryArtist(resolvedArtist),
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            lrcUri = file.lrcUri
        )
    }

    override fun pruneOrphanArtwork(activeArtworkUris: Set<String>) {
        runCatching {
            val activeNames = activeArtworkUris.mapNotNull { raw ->
                runCatching {
                    val path = Uri.parse(raw).path ?: return@runCatching null
                    File(path).name
                }.getOrNull()
            }.toSet()
            artworkDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".tmp") || file.name !in activeNames)) {
                    runCatching { file.delete() }
                }
            }
            // Clean up legacy cacheDir/local_artwork after migrating to persistent filesDir/local_artwork
            val legacyDir = File(context.cacheDir, "local_artwork")
            if (legacyDir.isDirectory) {
                legacyDir.listFiles()?.forEach { runCatching { it.delete() } }
                runCatching { legacyDir.delete() }
            }
        }
    }

    private fun readBoundedUriBytes(uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return@runCatching null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun folderCoverPriority(displayName: String): Int? {
        val clean = displayName.trim().lowercase(Locale.ROOT)
        val dot = clean.lastIndexOf('.')
        if (dot <= 0 || dot >= clean.lastIndex) return null
        val base = clean.substring(0, dot)
        val ext = clean.substring(dot + 1)
        if (ext !in FOLDER_ARTWORK_EXTENSIONS) return null
        return FOLDER_ARTWORK_PRIORITY[base]
    }

    private fun persistArtworkThumbnail(rawBytes: ByteArray): String? = runCatching {
        val hash = LocalAudioMetadataUtils.sha1Hex(rawBytes).take(16)
        val outFile = File(artworkDir, "$hash.jpg")
        if (outFile.exists() && outFile.length() > 0L) {
            return@runCatching Uri.fromFile(outFile).toString()
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > MAX_ARTWORK_DIM_PX * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return@runCatching null
        val scaled = if (decoded.width > MAX_ARTWORK_DIM_PX || decoded.height > MAX_ARTWORK_DIM_PX) {
            val scale = MAX_ARTWORK_DIM_PX.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
            val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val tmp = File(artworkDir, "$hash.jpg.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, ARTWORK_JPEG_QUALITY, fos)
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
        } finally {
            scaled.recycle()
        }
        Uri.fromFile(outFile).toString()
    }.getOrNull()

    companion object {
        private const val MAX_RECURSION_DEPTH = 16
        private const val MAX_ARTWORK_DIM_PX = 512
        private const val ARTWORK_JPEG_QUALITY = 84
        private const val MAX_FOLDER_ARTWORK_BYTES = 8 * 1024 * 1024
        private val FOLDER_ARTWORK_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val FOLDER_ARTWORK_PRIORITY = mapOf(
            "cover" to 0,
            "front" to 1,
            "folder" to 2,
            "album" to 3,
            "artwork" to 4
        )
    }
}

/**
 * Reactive controller owning opt-in hybrid local audio indexing, incremental SAF rescans,
 * O(1) [LocalMatchIndex] matching, and `localTrackId -> ytVideoId` autoplay bridge cache.
 */
class LocalAudioLibraryManager(
    appContext: Context,
    indexFile: File,
    bridgeFile: File,
    private val scanner: LocalAudioScanner = SafLocalAudioScanner(appContext.applicationContext)
) {
    private val appCtx = appContext.applicationContext
    private val store = LocalAudioIndexStore(indexFile = indexFile, bridgeFile = bridgeFile)
    private val scanMutex = Mutex()
    private val bridgeLock = Any()

    @Volatile
    private var snapshot: LocalAudioIndexSnapshot = store.loadSnapshot()

    private val bridgeCache: MutableMap<String, String> = store.loadBridgeMap().toMutableMap()

    @Volatile
    private var _matchIndex: LocalMatchIndex = rebuildIndex(snapshot)

    private val _state = MutableStateFlow(buildUiState(snapshot, isScanning = false))
    val state: StateFlow<LocalAudioState> = _state.asStateFlow()

    /**
     * Active O(1) lookup index. Empty when hybrid local audio is disabled.
     */
    val matchIndex: LocalMatchIndex
        get() = _matchIndex

    suspend fun setEnabled(enabled: Boolean) {
        val needsInitialScan = scanMutex.withLock {
            val updated = snapshot.copy(enabled = enabled)
            snapshot = updated
            _matchIndex = rebuildIndex(updated)
            _state.value = buildUiState(updated, isScanning = false)
            withContext(Dispatchers.IO) { store.saveSnapshot(updated) }
            enabled && updated.folders.isNotEmpty() && updated.entries.isEmpty() && updated.lastScannedAtEpochMs == null
        }
        if (needsInitialScan) {
            rescan()
        }
    }

    suspend fun addFolder(treeUri: String, displayName: String? = null): Result<Int> {
        val cleanUri = treeUri.trim()
        if (cleanUri.isEmpty()) return Result.failure(IllegalArgumentException("Folder URI kosong"))
        val cleanName = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: defaultFolderLabel(cleanUri)

        scanMutex.withLock {
            val current = snapshot
            val existingIdx = current.folders.indexOfFirst { it.treeUri == cleanUri }
            val nextFolders = if (existingIdx >= 0) {
                current.folders.toMutableList().apply {
                    this[existingIdx] = this[existingIdx].copy(displayName = cleanName)
                }
            } else {
                current.folders + LocalFolderEntry(treeUri = cleanUri, displayName = cleanName, trackCount = 0)
            }
            val updated = current.copy(folders = nextFolders)
            snapshot = updated
            _state.value = buildUiState(updated, isScanning = false)
            withContext(Dispatchers.IO) { store.saveSnapshot(updated) }
        }
        return rescan()
    }

    fun needsSchemaMigrationScan(): Boolean {
        val current = snapshot
        return current.enabled &&
            current.folders.isNotEmpty() &&
            current.schemaVersion < LocalAudioIndexStore.INDEX_SCHEMA_VERSION
    }

    suspend fun removeFolder(treeUri: String): Result<Unit> = runCatching {
        scanMutex.withLock {
            val current = snapshot
            val nextFolders = current.folders.filterNot { it.treeUri == treeUri }
            val nextEntries = current.entries.filterNot { it.folderTreeUri == treeUri }
            val updated = current.copy(
                folders = recountFolders(nextFolders, nextEntries),
                entries = nextEntries,
                schemaVersion = LocalAudioIndexStore.INDEX_SCHEMA_VERSION
            )
            snapshot = updated
            _matchIndex = rebuildIndex(updated)
            _state.value = buildUiState(updated, isScanning = false)
            withContext(Dispatchers.IO) {
                store.saveSnapshot(updated)
                scanner.pruneOrphanArtwork(nextEntries.mapNotNull { it.artworkUri }.toSet())
            }
        }
    }

    suspend fun rescan(): Result<Int> = scanMutex.withLock {
        val current = snapshot
        if (current.folders.isEmpty()) {
            val cleared = current.copy(
                entries = emptyList(),
                lastScannedAtEpochMs = System.currentTimeMillis(),
                schemaVersion = LocalAudioIndexStore.INDEX_SCHEMA_VERSION
            )
            snapshot = cleared
            _matchIndex = rebuildIndex(cleared)
            _state.value = buildUiState(cleared, isScanning = false)
            withContext(Dispatchers.IO) {
                store.saveSnapshot(cleared)
                scanner.pruneOrphanArtwork(emptySet())
            }
            return@withLock Result.success(0)
        }

        _state.value = buildUiState(current, isScanning = true)
        return@withLock runCatching {
            val forceReextract = current.schemaVersion < LocalAudioIndexStore.INDEX_SCHEMA_VERSION
            val nextEntries = withContext(Dispatchers.IO) {
                val allDiscovered = mutableListOf<DiscoveredLocalFile>()
                val seenUris = HashSet<String>()
                for (folder in current.folders) {
                    val files = scanner.discoverFiles(folder.treeUri)
                    for (file in files) {
                        if (seenUris.add(file.uri)) {
                            allDiscovered += file
                        }
                    }
                }

                val diff = LocalAudioMetadataUtils.incrementalDiff(
                    existingEntries = current.entries,
                    discoveredFiles = allDiscovered,
                    forceReextract = forceReextract,
                    artworkExists = ::isArtworkFilePresent
                )
                val extracted = diff.filesToExtract.map { scanner.extractMetadata(it) }
                (diff.reusedEntries + extracted)
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            }

            val now = System.currentTimeMillis()
            val updated = current.copy(
                folders = recountFolders(current.folders, nextEntries),
                entries = nextEntries,
                lastScannedAtEpochMs = now,
                schemaVersion = LocalAudioIndexStore.INDEX_SCHEMA_VERSION
            )
            snapshot = updated
            _matchIndex = rebuildIndex(updated)
            _state.value = buildUiState(updated, isScanning = false)
            withContext(Dispatchers.IO) {
                store.saveSnapshot(updated)
                scanner.pruneOrphanArtwork(nextEntries.mapNotNull { it.artworkUri }.toSet())
            }
            nextEntries.size
        }.onFailure {
            _state.value = buildUiState(snapshot, isScanning = false)
        }
    }

    private fun isArtworkFilePresent(artworkUri: String?): Boolean {
        val raw = artworkUri?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (!raw.startsWith("file://", ignoreCase = true)) return true
        return runCatching {
            val file = File(java.net.URI(raw))
            file.isFile && file.length() > 0L
        }.getOrDefault(false)
    }

    /**
     * Resolves a streaming [TrackItem] to its matching local [TrackItem] when hybrid mode is enabled.
     * Returns `null` if disabled or no local match exists.
     */
    fun resolveLocalMatch(track: TrackItem): TrackItem? {
        if (!snapshot.enabled) return null
        if (track.isLocal) return track
        return _matchIndex.match(track)
    }

    /**
     * Resolves 100% offline local lyrics for [track]:
     * 1. Sidecar `.lrc` file in the same folder (`entry.lrcUri`)
     * 2. Embedded lyrics inside `.flac` / `.mp3` / `.m4a` (`entry.uri` / `track.localUri`)
     */
    fun resolveLocalLyrics(track: TrackItem): TrackLyrics? {
        val currentSnap = snapshot
        val entry = currentSnap.entries.firstOrNull { it.id == track.id }
            ?: track.localUri?.let { uri -> currentSnap.entries.firstOrNull { it.uri == uri } }
            ?: resolveLocalMatch(track)?.let { matched ->
                currentSnap.entries.firstOrNull { it.id == matched.id }
            }

        // Priority 1: Sidecar .lrc file in the same folder
        val lrcUri = entry?.lrcUri
        if (!lrcUri.isNullOrBlank()) {
            val rawSidecar = openInputStreamForUri(lrcUri)?.use { LocalLyricsReader.readSidecarLrc(it) }
            if (!rawSidecar.isNullOrBlank()) {
                LyricsClient.parseRawLyrics(rawSidecar)?.let { return it }
            }
        }

        // Priority 2: Embedded lyrics inside the audio file (.flac / .mp3 / .m4a)
        val audioUri = entry?.uri ?: track.localUri
        val audioFormat = entry?.format ?: track.audioFormat
        if (!audioUri.isNullOrBlank()) {
            val rawEmbedded = openInputStreamForUri(audioUri)?.use {
                LocalLyricsReader.readEmbeddedLyrics(it, audioFormat)
            }
            if (!rawEmbedded.isNullOrBlank()) {
                LyricsClient.parseRawLyrics(rawEmbedded)?.let { return it }
            }
        }
        return null
    }

    private fun openInputStreamForUri(rawUri: String): java.io.InputStream? = runCatching {
        if (rawUri.startsWith("file://", ignoreCase = true)) {
            val file = File(java.net.URI(rawUri))
            if (file.isFile && file.length() > 0L) file.inputStream().buffered() else null
        } else {
            appCtx.contentResolver.openInputStream(Uri.parse(rawUri))?.buffered()
        }
    }.getOrNull()

    /**
     * Matches a playlist query `(title, artist, durationMs)` against indexed local tracks.
     */
    fun resolveLocalMatchByQuery(
        title: String,
        artist: String? = null,
        durationMs: Long = 0L,
        requireEnabled: Boolean = true
    ): TrackItem? {
        if (requireEnabled && !snapshot.enabled) return null
        val index = if (snapshot.enabled) _matchIndex else LocalMatchIndex.build(snapshot.entries.map { it.toTrackItem() })
        return index.matchByQuery(title = title, artist = artist, durationMs = durationMs)
    }

    fun getBridgedYtId(localTrackId: String): String? = synchronized(bridgeLock) {
        bridgeCache[localTrackId]
    }

    /**
     * Cadangan terakhir Fase 3: mencari URI file lokal (`content://` atau `file://`) untuk
     * [trackId] langsung maupun lewat peta bridge lokal-streaming.
     */
    fun resolveLocalUriForTrackId(trackId: String): String? {
        if (trackId.isBlank()) return null
        val direct = snapshot.entries.firstOrNull { it.id == trackId }?.uri
        if (direct != null) return direct
        val bridgedLocalId = synchronized(bridgeLock) {
            bridgeCache.entries.firstOrNull { it.value == trackId }?.key
        } ?: return null
        return snapshot.entries.firstOrNull { it.id == bridgedLocalId }?.uri
    }

    fun saveBridgedYtId(localTrackId: String, ytVideoId: String) {
        if (localTrackId.isBlank() || ytVideoId.isBlank()) return
        val copyToPersist = synchronized(bridgeLock) {
            if (bridgeCache[localTrackId] == ytVideoId) return
            bridgeCache[localTrackId] = ytVideoId
            bridgeCache.toMap()
        }
        store.saveBridgeMap(copyToPersist)
    }

    private fun rebuildIndex(snap: LocalAudioIndexSnapshot): LocalMatchIndex {
        if (!snap.enabled || snap.entries.isEmpty()) return LocalMatchIndex.EMPTY
        return LocalMatchIndex.build(snap.entries.map { it.toTrackItem() })
    }

    private fun buildUiState(snap: LocalAudioIndexSnapshot, isScanning: Boolean): LocalAudioState {
        val countedFolders = recountFolders(snap.folders, snap.entries)
        val tracks = if (snap.enabled) snap.entries.map { it.toTrackItem() } else emptyList()
        return LocalAudioState(
            enabled = snap.enabled,
            folders = countedFolders,
            tracks = tracks,
            isScanning = isScanning,
            lastScannedAtEpochMs = snap.lastScannedAtEpochMs
        )
    }

    private fun recountFolders(
        folders: List<LocalFolderEntry>,
        entries: List<IndexedLocalFile>
    ): List<LocalFolderEntry> {
        val counts = entries.groupingBy { it.folderTreeUri }.eachCount()
        return folders.map { folder ->
            folder.copy(trackCount = counts[folder.treeUri] ?: 0)
        }
    }

    private fun defaultFolderLabel(treeUri: String): String {
        val decoded = Uri.decode(treeUri)
        val afterColon = decoded.substringAfterLast(':', decoded)
        return afterColon.trim('/').ifBlank { "Folder Musik" }
    }
}
