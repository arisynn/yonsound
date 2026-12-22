package com.yonsound.app.backup

import com.yonsound.engine.api.ListeningEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal const val BACKUP_FORMAT = "yonsound-backup"
internal const val BACKUP_SCHEMA_VERSION = 1
internal const val MAX_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MB

private val SENSITIVE_KEY_PATTERN = Regex(
    "(cookie|token|sapisid|oauth|authorization|bearer|credential|password|secret|x-goog|visitor_id|account_email|account_name|account_photo|google_account)",
    RegexOption.IGNORE_CASE
)

private val LEGACY_LIBRARY_KEYS = setOf(
    "playlists",
    "likedTracks",
    "likedArtists",
    "savedAlbums",
    "folders",
    "recentTracks",
    "playCounts",
    "library"
)

internal data class YonsoundBackupEnvelope(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtEpochMs: Long,
    val libraryJson: String,
    val historyJson: String?,
    val preferencesJson: String?,
    val queueSessionJson: String?,
    val isLegacyJson: Boolean = false
)

internal data class YonsoundBackupPreview(
    val envelope: YonsoundBackupEnvelope,
    val historyEvents: List<ListeningEvent>,
    val playlistCount: Int,
    val likedTrackCount: Int,
    val folderCount: Int,
    val historyCount: Int,
    val hasPreferences: Boolean
)

/** Checks whether raw bytes begin with the standard GZIP magic header (`0x1F 0x8B`). */
internal fun isGzipBytes(bytes: ByteArray): Boolean =
    bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()

/**
 * Encodes library, listening history, sanitized preferences, and optional queue session
 * into a single self-contained `.yonsound` JSON document protected by a SHA-256 checksum.
 * Cookies, tokens, and Google auth session keys are strictly stripped before serialization.
 */
internal fun encodeBackup(
    appVersion: String,
    libraryJson: String,
    history: List<ListeningEvent>,
    preferences: JSONObject,
    queueSessionJson: String? = null,
    nowMs: Long = System.currentTimeMillis()
): String {
    val libraryObj = JSONObject(libraryJson)
    val sanitizedLibrary = sanitizeJsonObject(libraryObj)
    val sanitizedPrefs = sanitizeJsonObject(preferences)
    val historyArray = encodeListeningHistory(history)
    val queueObj = queueSessionJson
        ?.takeIf { it.isNotBlank() }
        ?.let { sanitizeJsonObject(JSONObject(it)) }

    val payload = JSONObject().apply {
        put("history", historyArray)
        put("library", sanitizedLibrary)
        put("preferences", sanitizedPrefs)
        if (queueObj != null) {
            put("queueSession", queueObj)
        }
    }

    val canonicalPayload = canonicalizeJson(payload)
    val checksumHex = sha256Hex(canonicalPayload)

    val envelope = JSONObject().apply {
        put("format", BACKUP_FORMAT)
        put("schemaVersion", BACKUP_SCHEMA_VERSION)
        put("appVersion", appVersion.trim())
        put("exportedAtEpochMs", nowMs)
        put("checksumSha256", checksumHex)
        put("payload", payload)
    }

    val encoded = envelope.toString()
    val sizeBytes = encoded.toByteArray(StandardCharsets.UTF_8).size
    require(sizeBytes <= MAX_BACKUP_BYTES) {
        "Ukuran cadangan melebihi batas aman 10 MB"
    }
    return encoded
}

/**
 * Encodes a `.yonsound` backup into lossless GZIP-compressed UTF-8 bytes (~80-90% smaller).
 */
internal fun encodeBackupBytes(
    appVersion: String,
    libraryJson: String,
    history: List<ListeningEvent>,
    preferences: JSONObject,
    queueSessionJson: String? = null,
    nowMs: Long = System.currentTimeMillis()
): ByteArray {
    val json = encodeBackup(
        appVersion = appVersion,
        libraryJson = libraryJson,
        history = history,
        preferences = preferences,
        queueSessionJson = queueSessionJson,
        nowMs = nowMs
    )
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { gzip ->
        gzip.write(json.toByteArray(StandardCharsets.UTF_8))
    }
    return out.toByteArray()
}

/**
 * Decodes `.yonsound` bytes, transparently supporting both GZIP-compressed backups (`0x1F 0x8B`)
 * with strict [MAX_BACKUP_BYTES] decompression protection (zip-bomb guard) and legacy raw UTF-8 JSON.
 */
internal fun decodeBackupBytes(bytes: ByteArray): Result<YonsoundBackupEnvelope> = runCatching {
    require(bytes.isNotEmpty()) { "File cadangan kosong" }
    require(bytes.size <= MAX_BACKUP_BYTES) {
        "Ukuran file cadangan melebihi batas 10 MB"
    }
    val rawText = if (isGzipBytes(bytes)) {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = gzip.read(buf)
                if (n < 0) break
                total += n
                require(total <= MAX_BACKUP_BYTES) {
                    "Ukuran file cadangan setelah diekstrak melebihi batas aman 10 MB"
                }
                out.write(buf, 0, n)
            }
            out.toString(StandardCharsets.UTF_8.name())
        }
    } else {
        String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
    }
    decodeBackup(rawText).getOrThrow()
}

/** Builds a lightweight confirmation preview summary from a decoded backup envelope. */
internal fun buildBackupPreview(envelope: YonsoundBackupEnvelope): YonsoundBackupPreview {
    val historyEvents = decodeListeningHistoryJson(envelope.historyJson)
    val libObj = runCatching { JSONObject(envelope.libraryJson) }.getOrNull()
    val playlistCount = libObj?.optJSONArray("playlists")?.length() ?: 0
    val likedTrackCount = libObj?.optJSONArray("likedTracks")?.length() ?: 0
    val folderCount = libObj?.optJSONArray("folders")?.length() ?: 0
    val hasPreferences = !envelope.preferencesJson.isNullOrBlank() &&
        runCatching { JSONObject(envelope.preferencesJson).length() > 0 }.getOrDefault(false)
    return YonsoundBackupPreview(
        envelope = envelope,
        historyEvents = historyEvents,
        playlistCount = playlistCount,
        likedTrackCount = likedTrackCount,
        folderCount = folderCount,
        historyCount = historyEvents.size,
        hasPreferences = hasPreferences
    )
}

/**
 * Decodes either a checksum-verified `.yonsound` backup envelope or a legacy `.json` library backup.
 */
internal fun decodeBackup(rawText: String): Result<YonsoundBackupEnvelope> = runCatching {
    val cleanText = rawText.removePrefix("\uFEFF")
    require(cleanText.isNotBlank()) { "File cadangan kosong" }
    val sizeBytes = cleanText.toByteArray(StandardCharsets.UTF_8).size
    require(sizeBytes <= MAX_BACKUP_BYTES) {
        "Ukuran file cadangan melebihi batas 10 MB"
    }

    val root = JSONObject(cleanText)
    if (root.has("format")) {
        val format = root.optString("format").trim()
        require(format == BACKUP_FORMAT) {
            "Format file cadangan tidak dikenali: $format"
        }

        val schemaVersion = root.optInt("schemaVersion", -1)
        require(schemaVersion in 1..BACKUP_SCHEMA_VERSION) {
            "Versi skema cadangan ($schemaVersion) tidak didukung"
        }

        val expectedChecksum = root.optString("checksumSha256").trim().lowercase(Locale.ROOT)
        require(expectedChecksum.length == 64 && expectedChecksum.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Checksum cadangan tidak valid atau hilang"
        }

        val payload = root.optJSONObject("payload")
            ?: throw IllegalArgumentException("Isi cadangan (payload) tidak ditemukan")
        val actualChecksum = sha256Hex(canonicalizeJson(payload))
        val matches = MessageDigest.isEqual(
            expectedChecksum.toByteArray(StandardCharsets.US_ASCII),
            actualChecksum.toByteArray(StandardCharsets.US_ASCII)
        )
        require(matches) {
            "Checksum cadangan tidak cocok. File mungkin rusak atau telah dimodifikasi."
        }

        val libraryJson = when (val lib = payload.opt("library")) {
            is JSONObject -> lib.toString()
            is String -> lib.takeIf { it.isNotBlank() }?.also { JSONObject(it) }
            else -> null
        } ?: throw IllegalArgumentException("Data pustaka tidak ditemukan dalam file cadangan")

        val historyJson = when (val hist = payload.opt("history")) {
            is JSONArray -> hist.toString()
            is String -> hist.takeIf { it.isNotBlank() }?.also { JSONArray(it) }
            else -> null
        }

        val preferencesJson = when (val prefs = payload.opt("preferences")) {
            is JSONObject -> sanitizeJsonObject(prefs).toString()
            is String -> prefs.takeIf { it.isNotBlank() }?.let { sanitizeJsonObject(JSONObject(it)).toString() }
            else -> null
        }

        val queueSessionJson = when (val queue = payload.opt("queueSession")) {
            is JSONObject -> sanitizeJsonObject(queue).toString()
            is String -> queue.takeIf { it.isNotBlank() }?.let { sanitizeJsonObject(JSONObject(it)).toString() }
            else -> null
        }

        YonsoundBackupEnvelope(
            schemaVersion = schemaVersion,
            appVersion = root.optString("appVersion").trim(),
            exportedAtEpochMs = root.optLong("exportedAtEpochMs", 0L),
            libraryJson = libraryJson,
            historyJson = historyJson,
            preferencesJson = preferencesJson,
            queueSessionJson = queueSessionJson,
            isLegacyJson = false
        )
    } else {
        val looksLikeLegacyLibrary = LEGACY_LIBRARY_KEYS.any { root.has(it) }
        require(looksLikeLegacyLibrary) {
            "File JSON bukan cadangan pustaka YonSound yang valid"
        }
        YonsoundBackupEnvelope(
            schemaVersion = 0,
            appVersion = "legacy",
            exportedAtEpochMs = root.optLong("exportedAtEpochMs", 0L),
            libraryJson = sanitizeJsonObject(root).toString(),
            historyJson = null,
            preferencesJson = null,
            queueSessionJson = null,
            isLegacyJson = true
        )
    }
}

/**
 * Pure serializer for [ListeningEvent] lists.
 * Omits `thumbnailUrl` to save ~500-900 KB on 5,000-row histories (resolved lazily or from library).
 */
internal fun encodeListeningHistory(events: List<ListeningEvent>): JSONArray = JSONArray().apply {
    events.forEach { event ->
        put(
            JSONObject().apply {
                put("trackId", event.trackId)
                put("title", event.title)
                put("artist", event.artist)
                put("listenedMs", event.listenedMs.coerceAtLeast(0L))
                put("timestampMs", event.timestampMs.coerceAtLeast(0L))
                put("trackDurationMs", event.trackDurationMs.coerceAtLeast(0L))
            }
        )
    }
}

internal fun encodeListeningHistoryJson(events: List<ListeningEvent>): String =
    encodeListeningHistory(events).toString()

/** Pure deserializer for [ListeningEvent] arrays. Preserves `thumbnailUrl` if present in legacy backups. */
internal fun decodeListeningHistory(array: JSONArray?): List<ListeningEvent> {
    if (array == null) return emptyList()
    val result = ArrayList<ListeningEvent>(array.length())
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val trackId = obj.optString("trackId").trim()
        if (trackId.isEmpty()) continue
        result += ListeningEvent(
            trackId = trackId,
            title = obj.optString("title").trim(),
            artist = obj.optString("artist").trim(),
            thumbnailUrl = obj.optString("thumbnailUrl")
                .takeIf { it.isNotBlank() && it != "null" },
            listenedMs = obj.optLong("listenedMs", 0L).coerceAtLeast(0L),
            timestampMs = obj.optLong("timestampMs", 0L).coerceAtLeast(0L),
            trackDurationMs = obj.optLong("trackDurationMs", 0L).coerceAtLeast(0L)
        )
    }
    return result
}

internal fun decodeListeningHistoryJson(json: String?): List<ListeningEvent> {
    if (json.isNullOrBlank()) return emptyList()
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return decodeListeningHistory(array)
}

/** Recursively strips sensitive auth/cookie/token keys from JSON objects before backup. */
internal fun sanitizeJsonObject(source: JSONObject): JSONObject {
    val clean = JSONObject()
    val keys = source.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (SENSITIVE_KEY_PATTERN.containsMatchIn(key)) continue
        clean.put(key, sanitizeJsonValue(source.get(key)))
    }
    return clean
}

private fun sanitizeJsonValue(value: Any?): Any? = when (value) {
    is JSONObject -> sanitizeJsonObject(value)
    is JSONArray -> JSONArray().apply {
        for (i in 0 until value.length()) {
            put(sanitizeJsonValue(value.get(i)))
        }
    }
    else -> value
}

/** Deterministic sorted-key JSON serialization used for SHA-256 checksum calculation. */
private fun canonicalizeJson(value: Any?): String {
    val sb = StringBuilder()
    appendCanonicalJson(sb, value)
    return sb.toString()
}

private fun appendCanonicalJson(out: StringBuilder, value: Any?) {
    when (value) {
        null, JSONObject.NULL -> out.append("null")
        is JSONObject -> {
            out.append('{')
            val sortedKeys = value.keys().asSequence().toList().sorted()
            sortedKeys.forEachIndexed { index, key ->
                if (index > 0) out.append(',')
                out.append(JSONObject.quote(key))
                out.append(':')
                appendCanonicalJson(out, value.get(key))
            }
            out.append('}')
        }
        is JSONArray -> {
            out.append('[')
            for (i in 0 until value.length()) {
                if (i > 0) out.append(',')
                appendCanonicalJson(out, value.get(i))
            }
            out.append(']')
        }
        is String -> out.append(JSONObject.quote(value))
        is Boolean -> out.append(if (value) "true" else "false")
        is Number -> out.append(JSONObject.numberToString(value))
        else -> out.append(JSONObject.quote(value.toString()))
    }
}

private fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(StandardCharsets.UTF_8))
    val chars = CharArray(digest.size * 2)
    val hex = "0123456789abcdef"
    for (i in digest.indices) {
        val b = digest[i].toInt() and 0xFF
        chars[i * 2] = hex[b ushr 4]
        chars[i * 2 + 1] = hex[b and 0x0F]
    }
    return String(chars)
}
