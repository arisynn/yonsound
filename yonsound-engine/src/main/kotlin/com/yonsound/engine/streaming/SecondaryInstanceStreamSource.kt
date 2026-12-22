package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.YonsoundHttpException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Adapter sumber sekunder opsional (Fase 3) untuk instance milik sendiri:
 *  - **Piped** (`GET /streams/{videoId}`)
 *  - **Invidious** (`GET /api/v1/videos/{videoId}`)
 *  - **Cobalt** (`POST /` dengan JSON `url` + `downloadMode=audio`)
 *
 * Mendukung multi-URL sekaligus; aktif hanya bila [YouTubeClientConfig.secondarySourceUrls] diisi.
 */
internal class SecondaryInstanceStreamSource(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val allowsMimeType: (String) -> Boolean = { true },
    private val circuitBreaker: ClientCircuitBreaker = ClientCircuitBreaker(clockMs = clockMs),
    private val jsonFetcher: ((String) -> JSONObject)? = null,
    private val cobaltFetcher: ((baseUrl: String, videoUrl: String) -> JSONObject)? = null
) : StreamSource {

    override val id: String = SOURCE_ID

    override fun isEnabled(config: YouTubeClientConfig): Boolean =
        config.secondarySourceUrls.isNotEmpty()

    override fun resolveStream(
        trackId: String,
        quality: AudioQuality,
        deadlineMs: Long,
        config: YouTubeClientConfig
    ): ResolvedStream? {
        val urls = config.secondarySourceUrls
        if (urls.isEmpty()) return null
        val videoId = YonsoundStreamCoordinator.extractVideoId(trackId) ?: return null
        if (!circuitBreaker.allowAttempt(id)) {
            YonsoundDiagnostics.recordCircuitSkip(id)
            return null
        }

        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var lastError: Throwable? = null

        for (baseUrl in urls) {
            if (clockMs() >= deadlineMs) break
            val start = clockMs()

            // 1. Coba Piped & Invidious (GET)
            val getEndpoints = listOf(
                "$baseUrl/streams/$videoId" to FormatStyle.PIPED,
                "$baseUrl/api/v1/videos/$videoId" to FormatStyle.INVIDIOUS
            )
            for ((endpoint, style) in getEndpoints) {
                if (clockMs() >= deadlineMs) break
                try {
                    val root = jsonFetcher?.invoke(endpoint) ?: fetchGetJson(endpoint)
                    val parsed = parseResponse(root, videoId, quality, style, clockMs(), allowsMimeType)
                    if (parsed != null) {
                        circuitBreaker.recordSuccess(id)
                        YonsoundDiagnostics.recordSuccess(id, (clockMs() - start).coerceAtLeast(0L))
                        return parsed
                    }
                } catch (error: Exception) {
                    circuitBreaker.rethrowCancellation(id, error)
                    lastError = error
                    YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, error, id)
                }
            }

            // 2. Coba Cobalt API (POST /)
            if (clockMs() < deadlineMs) {
                try {
                    val root = cobaltFetcher?.invoke(baseUrl, watchUrl) ?: fetchCobaltJson(baseUrl, watchUrl)
                    val parsed = parseCobaltResponse(root, videoId, clockMs())
                    if (parsed != null) {
                        circuitBreaker.recordSuccess(id)
                        YonsoundDiagnostics.recordSuccess(id, (clockMs() - start).coerceAtLeast(0L))
                        return parsed
                    }
                } catch (error: Exception) {
                    circuitBreaker.rethrowCancellation(id, error)
                    lastError = error
                    YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, error, id)
                }
            }
        }

        if (lastError != null) {
            circuitBreaker.recordFailure(id)
        } else {
            circuitBreaker.releaseProbe(id)
        }
        return null
    }

    internal fun reset() {
        circuitBreaker.reset()
    }

    override fun health(config: YouTubeClientConfig): StreamSourceHealth {
        val (ok, fail) = circuitBreaker.totals(id)
        return StreamSourceHealth(
            sourceId = id,
            enabled = isEnabled(config),
            circuitOpen = circuitBreaker.isOpen(id),
            consecutiveFailures = circuitBreaker.consecutiveFailures(id),
            successCount = ok,
            failureCount = fail
        )
    }

    private fun fetchGetJson(url: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", YonsoundHttp.USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            YonsoundDiagnostics.checkHttp(response)
            if (!response.isSuccessful) throw YonsoundHttpException("secondary", response.code)
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun fetchCobaltJson(baseUrl: String, watchUrl: String): JSONObject {
        val payload = JSONObject()
            .put("url", watchUrl)
            .put("downloadMode", "audio")
            .put("audioFormat", "opus")
        val request = Request.Builder()
            .url("$baseUrl/")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("User-Agent", YonsoundHttp.USER_AGENT)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(request).execute().use { response ->
            YonsoundDiagnostics.checkHttp(response)
            if (!response.isSuccessful) throw YonsoundHttpException("cobalt", response.code)
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private enum class FormatStyle { PIPED, INVIDIOUS }

    internal companion object {
        const val SOURCE_ID = "SECONDARY_INSTANCE"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun parseCobaltResponse(
            root: JSONObject,
            trackId: String,
            nowMs: Long
        ): ResolvedStream? {
            val status = root.optString("status").lowercase()
            if (status.isNotEmpty() && status !in setOf("tunnel", "redirect", "stream")) return null
            val url = root.optString("url").takeIf { it.toHttpUrlOrNull()?.isHttps == true } ?: return null
            val parsedUrl = url.toHttpUrlOrNull() ?: return null
            return ResolvedStream(
                trackId = trackId,
                url = url,
                mimeType = "audio/webm",
                bitrateKbps = 128,
                expiresAtEpochMs = YonsoundStreamCoordinator.streamExpiryMs(
                    parsedUrl.queryParameter("expire"),
                    nowMs
                ),
                sourceClient = SOURCE_ID
            )
        }

        internal fun parseResponse(
            root: JSONObject,
            trackId: String,
            quality: AudioQuality,
            nowMs: Long,
            allowsMimeType: (String) -> Boolean = { true }
        ): ResolvedStream? =
            parseResponse(root, trackId, quality, FormatStyle.PIPED, nowMs, allowsMimeType)
                ?: parseResponse(root, trackId, quality, FormatStyle.INVIDIOUS, nowMs, allowsMimeType)

        private fun parseResponse(
            root: JSONObject,
            trackId: String,
            quality: AudioQuality,
            style: FormatStyle,
            nowMs: Long,
            allowsMimeType: (String) -> Boolean
        ): ResolvedStream? {
            val array = when (style) {
                FormatStyle.PIPED -> root.optJSONArray("audioStreams")
                FormatStyle.INVIDIOUS -> root.optJSONArray("adaptiveFormats")
            } ?: return null

            val candidates = mutableListOf<AudioFormatCandidate>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val rawMime = when (style) {
                    FormatStyle.PIPED -> obj.optString("mimeType").ifBlank { "audio/mp4" }
                    FormatStyle.INVIDIOUS -> obj.optString("type")
                }
                if (!rawMime.startsWith("audio/", ignoreCase = true)) continue
                val url = obj.optString("url").takeIf { it.toHttpUrlOrNull()?.isHttps == true } ?: continue
                val mimeBase = rawMime.substringBefore(";").trim().ifBlank { "audio/mp4" }
                if (!allowsMimeType(mimeBase)) continue
                val bitrateBps = obj.optInt("bitrate", 0).takeIf { it > 0 }
                    ?: obj.optString("bitrate").toIntOrNull()
                    ?: 0
                candidates += AudioFormatCandidate(
                    url = url,
                    mimeType = mimeBase,
                    bitrateKbps = (bitrateBps / 1000).coerceAtLeast(0),
                    isCiphered = false
                )
            }

            val selected = YonsoundStreamResolver.selectAudioFormat(candidates, quality) ?: return null
            val parsedUrl = selected.url.toHttpUrlOrNull() ?: return null
            return ResolvedStream(
                trackId = trackId,
                url = selected.url,
                mimeType = selected.mimeType,
                bitrateKbps = selected.bitrateKbps,
                expiresAtEpochMs = YonsoundStreamCoordinator.streamExpiryMs(
                    parsedUrl.queryParameter("expire"),
                    nowMs
                ),
                sourceClient = SOURCE_ID
            )
        }
    }
}
