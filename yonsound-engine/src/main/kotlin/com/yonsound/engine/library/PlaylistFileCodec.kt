package com.yonsound.engine.library

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryRestoreReport
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedPlaylistEntry(
    val title: String,
    val artist: String? = null,
    val durationMs: Long = 0L,
    val rawLine: String,
    val fileNameHint: String? = null
)

data class LibraryBackupSnapshot(
    val version: Int = PlaylistFileCodec.BACKUP_SCHEMA_VERSION,
    val app: String = PlaylistFileCodec.BACKUP_APP_NAME,
    val exportedAtEpochMs: Long = 0L,
    val playlists: List<PlaylistItem> = emptyList(),
    val likedTracks: List<TrackItem> = emptyList(),
    val likedArtists: List<ArtistItem> = emptyList(),
    val savedAlbums: List<AlbumItem> = emptyList(),
    val folders: List<LibraryFolder> = emptyList()
)

/**
 * Pure-Kotlin codec for `.m3u` / `.m3u8` / `.txt` playlist import & export,
 * plus full `.json` library backup serialization and non-destructive merge restore.
 */
object PlaylistFileCodec {
    const val BACKUP_SCHEMA_VERSION = 1
    const val BACKUP_APP_NAME = "YonSound"

    private val BACKUP_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
    private val EXTINF_DURATION_REGEX = Regex("""^\s*(-?\d+(?:\.\d+)?)""")
    private val LEADING_NUMBER_OR_BULLET_REGEX = Regex("""^\s*(?:\d{1,4}\s*[.)]\s*|[-•*]\s+)""")
    private val TRACK_NUM_PREFIX_REGEX = Regex("""^\s*(?:\d{1,2}\s*-\s*)?\d{1,3}\s*[-._)]\s*""")
    private val AUDIO_EXT_REGEX = Regex("""\.(flac|mp3|m4a|aac|opus|ogg|wav|alac|aiff|aif|wma)$""", RegexOption.IGNORE_CASE)
    private val HYPHEN_SPLIT_REGEX = Regex("""\s+-\s+""")
    private val EM_EN_DASH_SPLIT_REGEX = Regex("""\s*[—–]\s*""")
    private val ANY_DASH_SPLIT_REGEX = Regex("""\s+[-–—]\s+|\s*[–—]\s*""")

    /**
     * Parses a playlist text according to its file extension (`.m3u`, `.m3u8`, or `.txt`),
     * with automatic fallback detection if `#EXTM3U` or `#EXTINF:` headers are present.
     */
    fun parsePlaylist(content: String, extension: String): List<ParsedPlaylistEntry> {
        val cleanExt = extension.trim().lowercase(Locale.ROOT).removePrefix(".")
        val trimmed = stripBom(content).trimStart()
        return when {
            cleanExt == "m3u" || cleanExt == "m3u8" -> parseM3u(content)
            trimmed.startsWith("#EXTM3U", ignoreCase = true) ||
                trimmed.lineSequence().any { it.trimStart().startsWith("#EXTINF:", ignoreCase = true) } ->
                parseM3u(content)
            else -> parseTxt(content)
        }
    }

    /**
     * Parses Extended M3U / M3U8 UTF-8 playlists.
     * Supports UTF-8 BOM, `#EXTINF:<seconds>,<Artist> - <Title>`, title-only `#EXTINF`,
     * and path/filename-only fallback when `#EXTINF` is missing.
     */
    fun parseM3u(content: String): List<ParsedPlaylistEntry> {
        val cleaned = stripBom(content)
        val entries = mutableListOf<ParsedPlaylistEntry>()
        var pendingExtInf: PendingExtInf? = null

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    // Flush an unconsumed previous #EXTINF if malformed file omitted its URI line
                    pendingExtInf?.let { prev ->
                        entries += ParsedPlaylistEntry(
                            title = prev.title,
                            artist = prev.artist,
                            durationMs = prev.durationMs,
                            rawLine = prev.rawLine,
                            fileNameHint = null
                        )
                    }
                    pendingExtInf = parseExtInfLine(line)
                }
                // Ignore #EXTM3U, #EXT-X-*, #PLAYLIST:, and other comments
                continue
            }

            val fileNameHint = extractFileNameHint(line)
            val extInf = pendingExtInf
            pendingExtInf = null

            if (extInf != null) {
                entries += ParsedPlaylistEntry(
                    title = extInf.title,
                    artist = extInf.artist,
                    durationMs = extInf.durationMs,
                    rawLine = line,
                    fileNameHint = fileNameHint
                )
            } else {
                val (artist, title) = parsePathOrFilenameEntry(fileNameHint ?: line)
                if (title.isNotBlank()) {
                    entries += ParsedPlaylistEntry(
                        title = title,
                        artist = artist,
                        durationMs = 0L,
                        rawLine = line,
                        fileNameHint = fileNameHint
                    )
                }
            }
        }

        // Flush trailing #EXTINF without path line if present
        pendingExtInf?.let { dangling ->
            entries += ParsedPlaylistEntry(
                title = dangling.title,
                artist = dangling.artist,
                durationMs = dangling.durationMs,
                rawLine = dangling.rawLine,
                fileNameHint = null
            )
        }

        return entries
    }

    /**
     * Parses plain-text `.txt` track lists.
     * Ignores blank lines and `#` comments. Supports:
     * - `Artis - Judul`
     * - `1. Artis - Judul`
     * - `Judul — Artis` (em/en dash)
     * - single title per line
     */
    fun parseTxt(content: String): List<ParsedPlaylistEntry> {
        val cleaned = stripBom(content)
        val entries = mutableListOf<ParsedPlaylistEntry>()

        for (rawLine in cleaned.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val stripped = LEADING_NUMBER_OR_BULLET_REGEX.replace(trimmed, "").trim()
            if (stripped.isEmpty()) continue

            val hyphenMatch = HYPHEN_SPLIT_REGEX.find(stripped)
            val emEnMatch = if (hyphenMatch == null) EM_EN_DASH_SPLIT_REGEX.find(stripped) else null

            val entry = when {
                hyphenMatch != null -> {
                    val left = stripped.substring(0, hyphenMatch.range.first).trim()
                    val right = stripped.substring(hyphenMatch.range.last + 1).trim()
                    if (left.isNotEmpty() && right.isNotEmpty()) {
                        ParsedPlaylistEntry(
                            title = right,
                            artist = left,
                            durationMs = 0L,
                            rawLine = trimmed
                        )
                    } else {
                        ParsedPlaylistEntry(title = stripped, artist = null, durationMs = 0L, rawLine = trimmed)
                    }
                }
                emEnMatch != null -> {
                    val left = stripped.substring(0, emEnMatch.range.first).trim()
                    val right = stripped.substring(emEnMatch.range.last + 1).trim()
                    if (left.isNotEmpty() && right.isNotEmpty()) {
                        // Em/en dash format: "Judul — Artis"
                        ParsedPlaylistEntry(
                            title = left,
                            artist = right,
                            durationMs = 0L,
                            rawLine = trimmed
                        )
                    } else {
                        ParsedPlaylistEntry(title = stripped, artist = null, durationMs = 0L, rawLine = trimmed)
                    }
                }
                else -> {
                    ParsedPlaylistEntry(
                        title = stripped,
                        artist = null,
                        durationMs = 0L,
                        rawLine = trimmed
                    )
                }
            }

            if (entry.title.isNotBlank()) {
                entries += entry
            }
        }

        return entries
    }

    /**
     * Exports a [PlaylistItem] to standard Extended M3U8 UTF-8 format.
     */
    fun exportToM3u8(playlist: PlaylistItem): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:${sanitizeSingleLine(playlist.title)}")
        for (track in playlist.tracks) {
            val durationSec = if (track.durationMs > 0L) track.durationMs / 1000L else -1L
            val artist = sanitizeSingleLine(track.artist)
            val title = sanitizeSingleLine(track.title)
            val label = if (artist.isNotBlank()) "$artist - $title" else title
            appendLine("#EXTINF:$durationSec,$label")
            val uri = track.localUri?.takeIf { it.isNotBlank() }
                ?: "https://music.youtube.com/watch?v=${track.id}"
            appendLine(uri)
        }
    }

    /**
     * Exports a [PlaylistItem] to clean UTF-8 plain text (`# <title>` followed by `<artist> - <title>`).
     */
    fun exportToTxt(playlist: PlaylistItem): String = buildString {
        appendLine("# ${sanitizeSingleLine(playlist.title)}")
        for (track in playlist.tracks) {
            val artist = sanitizeSingleLine(track.artist)
            val title = sanitizeSingleLine(track.title)
            if (artist.isNotBlank()) {
                appendLine("$artist - $title")
            } else {
                appendLine(title)
            }
        }
    }

    /**
     * Generates a structured JSON backup string for the full user library.
     */
    fun exportBackupJson(
        libraryState: LibraryState,
        exportedAtEpochMs: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("version", BACKUP_SCHEMA_VERSION)
            put("app", BACKUP_APP_NAME)
            put("exportedAtEpochMs", exportedAtEpochMs)
            put("playlists", JSONArray().apply {
                libraryState.playlists.forEach { put(it.toJson()) }
            })
            put("likedTracks", JSONArray().apply {
                libraryState.likedTracks.forEach { put(it.toJson()) }
            })
            put("likedArtists", JSONArray().apply {
                libraryState.likedArtists.forEach { put(it.toJson()) }
            })
            put("savedAlbums", JSONArray().apply {
                libraryState.savedAlbums.forEach { put(it.toJson()) }
            })
            put("folders", JSONArray().apply {
                libraryState.folders.forEach { put(it.toJson()) }
            })
        }
        return root.toString(2)
    }

    /**
     * Returns the default backup filename `"yonsound-backup-YYYYMMDD.json"`.
     */
    fun defaultBackupFileName(epochMs: Long = System.currentTimeMillis()): String {
        val dateStr = Instant.ofEpochMilli(epochMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(BACKUP_DATE_FORMATTER)
        return "yonsound-backup-$dateStr.json"
    }

    /**
     * Parses a YonSound `.json` backup file into a [LibraryBackupSnapshot].
     */
    fun parseBackupJson(json: String): Result<LibraryBackupSnapshot> = runCatching {
        val cleaned = stripBom(json).trim()
        require(cleaned.isNotEmpty()) { "File cadangan kosong." }
        val root = JSONObject(cleaned)
        val hasLibraryKey = root.has("playlists") || root.has("likedTracks") ||
            root.has("likedArtists") || root.has("savedAlbums") || root.has("folders")
        require(hasLibraryKey) { "Format file cadangan YonSound tidak dikenali." }

        val version = root.optInt("version", BACKUP_SCHEMA_VERSION)
        val app = root.optString("app", BACKUP_APP_NAME).ifBlank { BACKUP_APP_NAME }
        val exportedAt = root.optLong("exportedAtEpochMs", 0L)

        val playlists = root.optJSONArray("playlists")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toPlaylistItem() }
        }.orEmpty()
        val likedTracks = root.optJSONArray("likedTracks")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toTrackItem() }
        }.orEmpty()
        val likedArtists = root.optJSONArray("likedArtists")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toArtistItem() }
        }.orEmpty()
        val savedAlbums = root.optJSONArray("savedAlbums")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toAlbumItem() }
        }.orEmpty()
        val folders = root.optJSONArray("folders")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.toLibraryFolder() }
        }.orEmpty()

        LibraryBackupSnapshot(
            version = version,
            app = app,
            exportedAtEpochMs = exportedAt,
            playlists = playlists,
            likedTracks = likedTracks,
            likedArtists = likedArtists,
            savedAlbums = savedAlbums,
            folders = folders
        )
    }

    /**
     * Non-destructively merges [backup] into [current] library state:
     * - Preserves all existing playlists, liked tracks, liked artists, saved albums, recent tracks, and play counts.
     * - Deduplicates playlists by ID or normalized title (merging missing tracks into same-title playlists).
     * - Deduplicates likedTracks by ID, likedArtists by ID or normalized name, savedAlbums by ID or normalized (title, artist).
     */
    fun mergeBackup(
        current: LibraryState,
        backup: LibraryBackupSnapshot
    ): Pair<LibraryState, LibraryRestoreReport> {
        val mergedPlaylists = current.playlists.toMutableList()
        var addedPlaylists = 0

        for (incoming in backup.playlists) {
            val normalizedIncomingTitle = normalizeKey(incoming.title)
            val existingIdx = mergedPlaylists.indexOfFirst { existing ->
                existing.id == incoming.id ||
                    (normalizedIncomingTitle.isNotEmpty() && normalizeKey(existing.title) == normalizedIncomingTitle)
            }
            if (existingIdx >= 0) {
                val existing = mergedPlaylists[existingIdx]
                val existingTrackIds = existing.tracks.map { it.id }.toHashSet()
                val missingTracks = incoming.tracks.filter { it.id !in existingTrackIds }.distinctBy { it.id }
                val mergedPinned = existing.isPinned || incoming.isPinned
                if (missingTracks.isNotEmpty() || mergedPinned != existing.isPinned) {
                    val combinedTracks = existing.tracks + missingTracks
                    mergedPlaylists[existingIdx] = existing.copy(
                        tracks = combinedTracks,
                        thumbnailUrl = existing.thumbnailUrl ?: incoming.thumbnailUrl ?: combinedTracks.firstOrNull()?.thumbnailUrl,
                        updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, incoming.updatedAtEpochMs),
                        isPinned = mergedPinned
                    )
                }
            } else {
                val cleanIncoming = incoming.copy(tracks = incoming.tracks.distinctBy { it.id })
                mergedPlaylists.add(cleanIncoming)
                addedPlaylists++
            }
        }

        val existingLikedIds = current.likedTracks.map { it.id }.toHashSet()
        val newLikedTracks = mutableListOf<TrackItem>()
        for (track in backup.likedTracks) {
            if (existingLikedIds.add(track.id)) {
                newLikedTracks.add(track)
            }
        }

        val existingArtistIds = current.likedArtists.map { it.id }.toHashSet()
        val existingArtistNames = current.likedArtists.map { normalizeKey(it.name) }.filter { it.isNotEmpty() }.toHashSet()
        val newLikedArtists = mutableListOf<ArtistItem>()
        for (artist in backup.likedArtists) {
            val nameKey = normalizeKey(artist.name)
            val duplicateById = artist.id in existingArtistIds
            val duplicateByName = nameKey.isNotEmpty() && nameKey in existingArtistNames
            if (!duplicateById && !duplicateByName) {
                existingArtistIds.add(artist.id)
                if (nameKey.isNotEmpty()) existingArtistNames.add(nameKey)
                newLikedArtists.add(artist)
            }
        }

        val existingAlbumIds = current.savedAlbums.map { it.id }.toHashSet()
        val existingAlbumKeys = current.savedAlbums.map { normalizeAlbumKey(it.title, it.artist) }.toHashSet()
        val newSavedAlbums = mutableListOf<AlbumItem>()
        for (album in backup.savedAlbums) {
            val albumKey = normalizeAlbumKey(album.title, album.artist)
            val duplicateById = album.id in existingAlbumIds
            val duplicateByKey = albumKey.first.isNotEmpty() && albumKey in existingAlbumKeys
            if (!duplicateById && !duplicateByKey) {
                existingAlbumIds.add(album.id)
                if (albumKey.first.isNotEmpty()) existingAlbumKeys.add(albumKey)
                newSavedAlbums.add(album)
            }
        }

        val mergedFolders = current.folders.toMutableList()
        var addedFolders = 0
        for (incoming in backup.folders) {
            val normalizedName = normalizeKey(incoming.name)
            val existingIdx = mergedFolders.indexOfFirst { existing ->
                existing.id == incoming.id ||
                    (normalizedName.isNotEmpty() && normalizeKey(existing.name) == normalizedName)
            }
            if (existingIdx >= 0) {
                val existing = mergedFolders[existingIdx]
                val existingKeys = existing.items.mapTo(HashSet()) { it.type to it.id }
                val missingItems = incoming.items.filter { existingKeys.add(it.type to it.id) }
                val mergedPinned = existing.isPinned || incoming.isPinned
                if (missingItems.isNotEmpty() || mergedPinned != existing.isPinned) {
                    mergedFolders[existingIdx] = existing.copy(
                        items = existing.items + missingItems,
                        isPinned = mergedPinned,
                        updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, incoming.updatedAtEpochMs)
                    )
                }
            } else {
                val seen = HashSet<Pair<FolderEntryType, String>>()
                val cleanIncoming = incoming.copy(
                    items = incoming.items.filter { seen.add(it.type to it.id) }
                )
                mergedFolders.add(cleanIncoming)
                addedFolders++
            }
        }

        val (pinnedMerged, unpinnedMerged) = mergedPlaylists.partition { it.isPinned }
        val (pinnedFolders, unpinnedFolders) = mergedFolders.partition { it.isPinned }
        val mergedState = current.copy(
            playlists = pinnedMerged + unpinnedMerged,
            likedTracks = current.likedTracks + newLikedTracks,
            likedArtists = current.likedArtists + newLikedArtists,
            savedAlbums = current.savedAlbums + newSavedAlbums,
            folders = pinnedFolders + unpinnedFolders
        )

        val report = LibraryRestoreReport(
            addedPlaylists = addedPlaylists,
            addedLikedTracks = newLikedTracks.size,
            addedLikedArtists = newLikedArtists.size,
            addedSavedAlbums = newSavedAlbums.size,
            addedFolders = addedFolders
        )

        return mergedState to report
    }

    private data class PendingExtInf(
        val title: String,
        val artist: String?,
        val durationMs: Long,
        val rawLine: String
    )

    private fun parseExtInfLine(line: String): PendingExtInf? {
        val afterTag = line.substringAfter(":", "")
        val commaIdx = afterTag.indexOf(',')
        val metaPart = if (commaIdx >= 0) afterTag.substring(0, commaIdx) else afterTag
        val displayPart = if (commaIdx >= 0) afterTag.substring(commaIdx + 1).trim() else ""
        if (displayPart.isEmpty()) return null

        val durationSec = EXTINF_DURATION_REGEX.find(metaPart)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val durationMs = if (durationSec != null && durationSec > 0.0) (durationSec * 1000.0).toLong() else 0L

        val (artist, title) = splitArtistTitleDash(displayPart)
        return PendingExtInf(
            title = title,
            artist = artist,
            durationMs = durationMs,
            rawLine = line
        )
    }

    private fun splitArtistTitleDash(display: String): Pair<String?, String> {
        val match = ANY_DASH_SPLIT_REGEX.find(display) ?: return null to display.trim()
        val left = display.substring(0, match.range.first).trim()
        val right = display.substring(match.range.last + 1).trim()
        return if (left.isNotEmpty() && right.isNotEmpty()) left to right else null to display.trim()
    }

    private fun extractFileNameHint(line: String): String? {
        val lower = line.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) return null
        val decoded = runCatching {
            URLDecoder.decode(line, StandardCharsets.UTF_8.name())
        }.getOrDefault(line)
        val normalizedSlashes = decoded.replace('\\', '/')
        val tail = normalizedSlashes.substringAfterLast('/').substringAfterLast(':').trim()
        return tail.takeIf { it.isNotEmpty() }
    }

    private fun parsePathOrFilenameEntry(fileNameOrPath: String): Pair<String?, String> {
        var name = fileNameOrPath.replace('\\', '/').substringAfterLast('/').trim()
        name = AUDIO_EXT_REGEX.replace(name, "").trim()
        if (!name.contains(' ') && name.contains('_')) {
            name = name.replace('_', ' ')
        }
        name = TRACK_NUM_PREFIX_REGEX.replace(name, "").trim()
        return splitArtistTitleDash(name)
    }

    private fun stripBom(text: String): String =
        if (text.startsWith("\uFEFF")) text.substring(1) else text

    private fun sanitizeSingleLine(value: String): String =
        value.replace("\r", " ").replace("\n", " ").trim()

    private fun normalizeKey(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun normalizeAlbumKey(title: String, artist: String): Pair<String, String> =
        normalizeKey(title) to normalizeKey(artist)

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

    private fun JSONObject.toPlaylistItem(): PlaylistItem? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        val src = runCatching { PlaylistSource.valueOf(optString("source")) }
            .getOrDefault(PlaylistSource.LOCAL)
        val tracksArr = optJSONArray("tracks")
        val tracks = if (tracksArr != null) {
            (0 until tracksArr.length()).mapNotNull { tracksArr.optJSONObject(it)?.toTrackItem() }
        } else emptyList()
        return PlaylistItem(
            id = id,
            title = title,
            subtitle = optString("subtitle").takeIf { it.isNotBlank() },
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() },
            tracks = tracks,
            source = src,
            remoteId = optString("remoteId").takeIf { it.isNotBlank() },
            updatedAtEpochMs = optLong("updatedAtEpochMs", 0L),
            isPinned = optBoolean("isPinned", false)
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
        localUri?.let { put("localUri", it) }
        audioFormat?.let { put("audioFormat", it) }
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
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() },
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
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val name = optString("name").takeIf { it.isNotBlank() } ?: return null
        return ArtistItem(
            id = id,
            name = name,
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() }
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
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        return AlbumItem(
            id = id,
            title = title,
            artist = optString("artist", "Unknown"),
            year = optString("year").takeIf { it.isNotBlank() },
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() },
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
            artworkUrl = optString("artworkUrl", "")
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
}
