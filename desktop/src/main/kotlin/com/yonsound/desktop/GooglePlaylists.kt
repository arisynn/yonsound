package com.yonsound.desktop

import com.sun.net.httpserver.HttpServer
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.withHighResolutionArtwork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

internal data class GoogleConfig(val url: String, val key: String) {
    val baseUrl: HttpUrl? get() = url.trim().toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.host.endsWith(".supabase.co") && it.encodedPath == "/" &&
            it.port == 443 && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }
    val usable: Boolean get() = baseUrl != null && key.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))
}

internal class GooglePlaylists {
    companion object {
        private const val PORT = 14832
        private const val PATH = "/oauth/callback"
        const val REDIRECT = "http://127.0.0.1:$PORT$PATH"
        private const val SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
    }

    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
    private val randomness = SecureRandom()
    private val base64 = Base64.getUrlEncoder().withoutPadding()

    suspend fun authorize(config: GoogleConfig, browse: (String) -> Unit): String {
        val base = requireNotNull(config.baseUrl)
        require(config.usable)
        val verifier = base64.encodeToString(ByteArray(48).also(randomness::nextBytes))
        val challenge = base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val authorizationUrl = base.newBuilder().addPathSegments("auth/v1/authorize")
            .addQueryParameter("provider", "google")
            .addQueryParameter("scopes", SCOPE)
            .addQueryParameter("redirect_to", REDIRECT)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "s256")
            .addQueryParameter("prompt", "select_account").build()
        val authorizationCode = CompletableDeferred<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", PORT), 0)
        server.createContext(PATH) { exchange ->
            try {
                val query = "$REDIRECT?${exchange.requestURI.rawQuery.orEmpty()}".toHttpUrlOrNull()
                val valid = exchange.requestMethod == "GET" && exchange.requestURI.path == PATH &&
                    exchange.requestHeaders.getFirst("Host") == "127.0.0.1:$PORT"
                val code = query?.queryParameter("code")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{20,160}")) }
                val declined = query?.queryParameter("error") != null
                val accepted = valid && (code != null || declined)
                val text = if (accepted) "Kembali ke YonSound untuk melanjutkan." else "Callback tidak valid."
                val bytes = text.toByteArray()
                exchange.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
                exchange.responseHeaders.set("Cache-Control", "no-store")
                exchange.responseHeaders.set("Referrer-Policy", "no-referrer")
                exchange.sendResponseHeaders(if (accepted) 200 else 400, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                if (accepted) authorizationCode.complete(code)
            } finally {
                exchange.close()
            }
        }
        val code = try {
            server.start()
            browse(authorizationUrl.toString())
            withTimeoutOrNull(180_000) { authorizationCode.await() }
                ?: error("Izin Google dibatalkan atau waktu masuk habis.")
        } finally {
            server.stop(0)
        }

        val tokenUrl = base.newBuilder().addPathSegments("auth/v1/token")
            .addQueryParameter("grant_type", "pkce").build()
        val body = JSONObject().put("auth_code", code).put("code_verifier", verifier).toString()
        val result = fetch(Request.Builder().url(tokenUrl).header("apikey", config.key)
            .post(body.toRequestBody("application/json".toMediaType())).build())
        return result.optString("provider_token", "").takeIf { it.isNotBlank() }
            ?: error("Izin YouTube belum diberikan oleh Google.")
    }

    data class Playlist(val id: String, val title: String) {
        override fun toString() = title
    }

    suspend fun list(token: String): List<Playlist> = pages("playlists", token, "mine" to "true")
        .mapNotNull { row ->
            val id = row.optString("id")
            val title = row.optJSONObject("snippet")?.optString("title").orEmpty()
            if (id.isNotBlank() && title.isNotBlank()) Playlist(id, title) else null
        }

    suspend fun importPlaylist(token: String, playlist: Playlist): PlaylistItem {
        val tracks = pages("playlistItems", token, "playlistId" to playlist.id).mapNotNull { row ->
            val snippet = row.optJSONObject("snippet") ?: return@mapNotNull null
            val videoId = snippet.optJSONObject("resourceId")?.optString("videoId").orEmpty()
            val title = snippet.optString("title")
            if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}")) || title in setOf("", "Private video", "Deleted video")) {
                return@mapNotNull null
            }
            val thumbnails = snippet.optJSONObject("thumbnails")
            val artwork = listOf("maxres", "standard", "high", "medium", "default").firstNotNullOfOrNull { size ->
                thumbnails?.optJSONObject(size)?.optString("url")?.takeIf { it.startsWith("https://") }
            }
            TrackItem(
                id = videoId,
                title = title,
                artist = snippet.optString("videoOwnerChannelTitle").ifBlank { snippet.optString("channelTitle") },
                durationMs = 0,
                thumbnailUrl = artwork.withHighResolutionArtwork()
            )
        }.distinctBy { it.id }
        return PlaylistItem(
            id = "google_${playlist.id}", title = playlist.title, tracks = tracks, remoteId = playlist.id,
            thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl, subtitle = "YouTube",
            source = PlaylistSource.YOUTUBE_MUSIC, updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    private suspend fun pages(resource: String, token: String, filter: Pair<String, String>): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val visited = mutableSetOf<String>()
        var page: String? = null
        do {
            val url = "https://www.googleapis.com/youtube/v3/".toHttpUrl().newBuilder().addPathSegment(resource)
                .addQueryParameter("part", "snippet").addQueryParameter("maxResults", "50")
                .addQueryParameter(filter.first, filter.second).apply {
                    page?.let { addQueryParameter("pageToken", it) }
                }.build()
            val body = fetch(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
            val items = body.optJSONArray("items")
            if (items != null) {
                for (index in 0 until items.length()) items.optJSONObject(index)?.let(result::add)
            }
            page = body.optString("nextPageToken").takeIf { it.isNotBlank() && visited.add(it) }
        } while (page != null)
        return result
    }

    private suspend fun fetch(request: Request): JSONObject = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Layanan akun atau YouTube menolak permintaan (HTTP ${response.code}).")
            JSONObject(response.body?.string().orEmpty())
        }
    }
}
