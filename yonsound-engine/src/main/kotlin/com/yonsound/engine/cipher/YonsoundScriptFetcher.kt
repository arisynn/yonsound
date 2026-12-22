package com.yonsound.engine.cipher

import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.core.YonsoundHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** [YonsoundScriptTextFetcher] berbasis OkHttp untuk mengunduh iframe_api dan base.js. */
internal class YonsoundScriptFetcher(
    private val client: OkHttpClient = YonsoundHttp.defaultClient()
) : YonsoundScriptTextFetcher {

    override fun get(url: String, maxBytes: Long): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 429) throw StreamRateLimitedException("YouTube rate limited player script request", url)
            if (!response.isSuccessful) throw YonsoundHttpException("player-js", response.code)
            val body = response.body ?: throw IOException("Empty player script response")
            if (body.contentLength() > maxBytes) throw IOException("Player script response too large")
            val source = body.source()
            if (source.request(maxBytes + 1L)) {
                throw IOException("Player script response too large")
            }
            val bytes = source.readByteArray()
            if (bytes.size.toLong() > maxBytes) throw IOException("Player script response too large")
            return String(bytes, Charsets.UTF_8)
        }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
