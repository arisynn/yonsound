package com.yonsound.app.share

import android.net.Uri
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

internal const val YONSOUND_WEB_BASE = "https://yonsound.my.id"
internal const val MAX_SHARED_PLAYLIST_TRACKS = 200

private const val SHARE_PLAYLIST_API_URL = "$YONSOUND_WEB_BASE/api/share/playlist"
private const val HTTP_CONNECT_TIMEOUT_MS = 10_000
private const val HTTP_READ_TIMEOUT_MS = 15_000
private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val SESSION_CODE_REGEX = Regex("^[A-Z0-9]{6}$")

internal fun playlistShareUrl(id: String): String =
    "$YONSOUND_WEB_BASE/p/${Uri.encode(id.trim())}"

internal fun trackShareUrl(videoId: String): String =
    "$YONSOUND_WEB_BASE/t/${Uri.encode(videoId.trim())}"

internal fun albumShareUrl(albumId: String): String =
    "$YONSOUND_WEB_BASE/a/${Uri.encode(albumId.trim())}"

internal fun artistShareUrl(artistId: String): String =
    "$YONSOUND_WEB_BASE/ar/${Uri.encode(artistId.trim())}"

internal fun sessionJoinUrl(code: String): String =
    "$YONSOUND_WEB_BASE/join/${Uri.encode(code.trim().uppercase(Locale.ROOT))}"

internal sealed interface YonsoundDeepLink {
    data class JoinSession(val code: String) : YonsoundDeepLink
    data class Playlist(val id: String) : YonsoundDeepLink
    data class Track(val id: String) : YonsoundDeepLink
    data class Album(val id: String) : YonsoundDeepLink
    data class Artist(val id: String) : YonsoundDeepLink
}

/**
 * Parses `https://yonsound.my.id/{join,p,t,a,ar}/<id>` (and `www.yonsound.my.id`) deep links.
 */
internal fun parseYonsoundDeepLink(uri: Uri?): YonsoundDeepLink? {
    if (uri == null) return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    if (scheme != "https" && scheme != "http") return null
    val host = uri.host?.lowercase(Locale.ROOT)
    if (host != "yonsound.my.id" && host != "www.yonsound.my.id") return null

    val segments = uri.pathSegments.filter { it.isNotBlank() }
    if (segments.size != 2) return null

    val kind = segments[0].lowercase(Locale.ROOT)
    val value = segments[1].trim()
    if (value.isEmpty()) return null

    return when (kind) {
        "join" -> {
            val code = value.uppercase(Locale.ROOT)
            if (SESSION_CODE_REGEX.matches(code)) YonsoundDeepLink.JoinSession(code) else null
        }
        "p" -> YonsoundDeepLink.Playlist(value)
        "t" -> YonsoundDeepLink.Track(value)
        "a" -> YonsoundDeepLink.Album(value)
        "ar" -> YonsoundDeepLink.Artist(value)
        else -> null
    }
}

internal data class SharedPlaylistResult(
    val id: String,
    val shareUrl: String,
    val sharedCount: Int,
    val skippedLocalCount: Int
)

/**
 * Publishes a streaming-only playlist snapshot (up to [MAX_SHARED_PLAYLIST_TRACKS] tracks)
 * to `https://yonsound.my.id/api/share/playlist` using [HttpURLConnection].
 * Local-only tracks are automatically excluded and counted in [SharedPlaylistResult.skippedLocalCount].
 */
internal suspend fun publishSharedPlaylistSnapshot(
    title: String,
    tracks: List<TrackItem>
): Result<SharedPlaylistResult> = withContext(Dispatchers.IO) {
    val cleanTitle = title.trim().ifBlank { "Playlist YonSound" }.take(120)
    val streamingAll = tracks.filter { !it.isLocal && VIDEO_ID_REGEX.matches(it.id.trim()) }
    val skippedLocalCount = (tracks.size - streamingAll.size).coerceAtLeast(0)
    val streamingCapped = streamingAll.take(MAX_SHARED_PLAYLIST_TRACKS)

    if (streamingCapped.isEmpty()) {
        return@withContext Result.failure(
            IllegalArgumentException("Tidak ada lagu streaming yang dapat dibagikan dari playlist ini")
        )
    }

    val tracksArray = JSONArray().apply {
        streamingCapped.forEach { track ->
            put(
                JSONObject().apply {
                    put("id", track.id.trim())
                    put("title", track.title.trim())
                    put("artist", track.artist.trim())
                    if (!track.album.isNullOrBlank()) {
                        put("album", track.album!!.trim())
                    }
                    put("durationMs", track.durationMs.coerceAtLeast(0L))
                    if (!track.thumbnailUrl.isNullOrBlank()) {
                        put("thumbnailUrl", track.thumbnailUrl!!.trim())
                    }
                }
            )
        }
    }

    val requestPayload = JSONObject().apply {
        put("title", cleanTitle)
        put("tracks", tracksArray)
    }.toString().toByteArray(StandardCharsets.UTF_8)

    runCatching {
        val conn = (URL(SHARE_PLAYLIST_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = HTTP_CONNECT_TIMEOUT_MS
            readTimeout = HTTP_READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(requestPayload.size)
        }
        try {
            conn.outputStream.use { it.write(requestPayload) }
            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()

            if (statusCode !in 200..299) {
                val message = json?.optString("error")
                    ?.ifBlank { json.optString("message") }
                    ?.takeIf { it.isNotBlank() }
                    ?: "Gagal membagikan playlist (HTTP $statusCode)"
                throw IllegalStateException(message)
            }

            val id = json?.optString("id")?.trim().orEmpty()
            val rawUrl = json?.optString("shareUrl")
                ?.ifBlank { json.optString("url") }
                ?.trim()
                .orEmpty()
            val finalUrl = rawUrl.ifBlank {
                if (id.isNotBlank()) playlistShareUrl(id) else ""
            }
            if (finalUrl.isBlank()) {
                throw IllegalStateException("Server tidak mengembalikan tautan playlist")
            }

            SharedPlaylistResult(
                id = id.ifBlank { finalUrl.substringAfterLast('/') },
                shareUrl = finalUrl,
                sharedCount = streamingCapped.size,
                skippedLocalCount = skippedLocalCount
            )
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}

/** Convenience wrapper returning only the generated share URL string. */
internal suspend fun publishSharedPlaylistUrl(
    title: String,
    tracks: List<TrackItem>
): Result<String> = publishSharedPlaylistSnapshot(title, tracks).map { it.shareUrl }

/**
 * Resolves basic title, artist, and artwork metadata for a shared `/t/<videoId>` deep link
 * via YouTube's public oEmbed endpoint when the track is not yet in local caches or search.
 */
internal suspend fun resolveSharedTrackMetadata(videoId: String): TrackItem? = withContext(Dispatchers.IO) {
    val cleanId = videoId.trim()
    if (!VIDEO_ID_REGEX.matches(cleanId)) return@withContext null
    val fallbackThumb = "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg"
    val watchUrl = Uri.encode("https://www.youtube.com/watch?v=$cleanId")
    val endpoint = "https://www.youtube.com/oembed?url=$watchUrl&format=json"
    runCatching {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 6_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val title = json.optString("title").trim()
            if (title.isBlank()) return@runCatching null
            val rawAuthor = json.optString("author_name").trim()
            val artist = rawAuthor.removeSuffix(" - Topic").trim()
            val thumb = json.optString("thumbnail_url").trim().takeIf { it.startsWith("https://") }
                ?: fallbackThumb
            TrackItem(
                id = cleanId,
                title = title,
                artist = artist,
                durationMs = 0L,
                thumbnailUrl = thumb
            )
        } finally {
            runCatching { conn.disconnect() }
        }
    }.getOrNull()
}
