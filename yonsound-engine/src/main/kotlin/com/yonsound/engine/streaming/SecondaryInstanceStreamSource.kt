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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapter sumber sekunder opsional (BYO / self-hosted) untuk instance milik sendiri:
 *  - **Piped** (`GET /streams/{videoId}`)
 *  - **Invidious** (`GET /api/v1/videos/{videoId}`)
 *  - **Cobalt** (`POST /` dengan JSON `url` + `downloadMode=audio` + opsional `Authorization: Api-Key`)
 *
 * Fitur ketahanan:
 *  - Circuit breaker terpisah **per `baseUrl`** sehingga satu instance mati tidak memblokir instance lain.
 *  - Cache tipe protokol (`PIPED` / `INVIDIOUS` / `COBALT`) per `baseUrl` untuk menghindari 2/3 request sia-sia.
 *  - Pemeriksaan `allowsMimeType` + deteksi MIME/ekstensi pada respons Cobalt.
 */
internal class SecondaryInstanceStreamSource(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val allowsMimeType: (String) -> Boolean = { true },
    private val circuitBreaker: ClientCircuitBreaker = ClientCircuitBreaker(clockMs = clockMs),
    private val jsonFetcher: ((String) -> JSONObject)? = null,
    private val cobaltFetcher: ((baseUrl: String, videoUrl: String) -> JSONObject)? = null,
    private val cobaltApiKeys: Map<String, String> = emptyMap()
) : StreamSource {

    override val id: String = SOURCE_ID

    private val protocolCache = ConcurrentHashMap<String, SecondaryProtocol>()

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
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"

        for (rawUrl in urls) {
            if (clockMs() >= deadlineMs) break
            val parsedEntry = parseInstanceEntry(rawUrl)
            val baseUrl = parsedEntry.baseUrl
            val breakerKey = circuitKey(baseUrl)

            if (!circuitBreaker.allowAttempt(breakerKey)) {
                YonsoundDiagnostics.recordCircuitSkip(id)
                continue
            }

            val start = clockMs()
            val cachedProtocol = protocolCache[baseUrl]
            val order = if (cachedProtocol != null) {
                listOf(cachedProtocol) + SecondaryProtocol.entries.filterNot { it == cachedProtocol }
            } else {
                SecondaryProtocol.entries
            }

            var instanceError: Throwable? = null
            for (protocol in order) {
                if (clockMs() >= deadlineMs) break
                try {
                    val resolved = when (protocol) {
                        SecondaryProtocol.PIPED -> {
                            val endpoint = "$baseUrl/streams/$videoId"
                            val root = jsonFetcher?.invoke(endpoint) ?: fetchGetJson(endpoint)
                            parseResponse(root, videoId, quality, FormatStyle.PIPED, clockMs(), allowsMimeType)
                        }
                        SecondaryProtocol.INVIDIOUS -> {
                            val endpoint = "$baseUrl/api/v1/videos/$videoId"
                            val root = jsonFetcher?.invoke(endpoint) ?: fetchGetJson(endpoint)
                            parseResponse(root, videoId, quality, FormatStyle.INVIDIOUS, clockMs(), allowsMimeType)
                        }
                        SecondaryProtocol.COBALT -> {
                            val apiKey = parsedEntry.apiKey ?: lookupApiKey(baseUrl)
                            val (root, contentTypeHint) = if (cobaltFetcher != null) {
                                cobaltFetcher.invoke(baseUrl, watchUrl) to null
                            } else {
                                fetchCobaltJson(baseUrl, watchUrl, apiKey)
                            }
                            parseCobaltResponse(
                                root = root,
                                trackId = videoId,
                                nowMs = clockMs(),
                                allowsMimeType = allowsMimeType,
                                contentTypeHint = contentTypeHint
                            )
                        }
                    }
                    if (resolved != null) {
                        protocolCache[baseUrl] = protocol
                        circuitBreaker.recordSuccess(breakerKey)
                        YonsoundDiagnostics.recordSuccess(id, (clockMs() - start).coerceAtLeast(0L))
                        return resolved
                    }
                } catch (error: Exception) {
                    circuitBreaker.rethrowCancellation(breakerKey, error)
                    instanceError = error
                    if (protocol == cachedProtocol) {
                        protocolCache.remove(baseUrl, protocol)
                    }
                    YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, error, id)
                }
            }

            if (instanceError != null) {
                circuitBreaker.recordFailure(breakerKey)
            } else {
                circuitBreaker.releaseProbe(breakerKey)
            }
        }

        return null
    }

    internal fun cachedProtocolFor(baseUrl: String): SecondaryProtocol? =
        protocolCache[parseInstanceEntry(baseUrl).baseUrl]

    internal fun isCircuitOpenFor(baseUrl: String): Boolean =
        circuitBreaker.isOpen(circuitKey(parseInstanceEntry(baseUrl).baseUrl))

    internal fun reset() {
        circuitBreaker.reset()
        protocolCache.clear()
    }

    override fun health(config: YouTubeClientConfig): StreamSourceHealth {
        val urls = config.secondarySourceUrls
        if (urls.isEmpty()) {
            return StreamSourceHealth(sourceId = id, enabled = false)
        }
        var totalOk = 0L
        var totalFail = 0L
        var maxConsecutive = 0
        var allOpen = true
        for (rawUrl in urls) {
            val key = circuitKey(parseInstanceEntry(rawUrl).baseUrl)
            val (ok, fail) = circuitBreaker.totals(key)
            totalOk += ok
            totalFail += fail
            maxConsecutive = maxOf(maxConsecutive, circuitBreaker.consecutiveFailures(key))
            if (!circuitBreaker.isOpen(key)) allOpen = false
        }
        return StreamSourceHealth(
            sourceId = id,
            enabled = true,
            circuitOpen = allOpen,
            consecutiveFailures = maxConsecutive,
            successCount = totalOk,
            failureCount = totalFail
        )
    }

    private fun lookupApiKey(baseUrl: String): String? {
        cobaltApiKeys[baseUrl]?.takeIf { it.isNotBlank() }?.let { return it }
        val host = baseUrl.toHttpUrlOrNull()?.host ?: return null
        return cobaltApiKeys[host]?.takeIf { it.isNotBlank() }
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

    private fun fetchCobaltJson(baseUrl: String, watchUrl: String, apiKey: String?): Pair<JSONObject, String?> {
        val payload = JSONObject()
            .put("url", watchUrl)
            .put("downloadMode", "audio")
            .put("audioFormat", "opus")
        val builder = Request.Builder()
            .url("$baseUrl/")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("User-Agent", YonsoundHttp.USER_AGENT)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        apiKey?.takeIf { it.isNotBlank() }?.let { key ->
            builder.header("Authorization", "Api-Key $key")
        }
        client.newCall(builder.build()).execute().use { response ->
            YonsoundDiagnostics.checkHttp(response)
            if (!response.isSuccessful) throw YonsoundHttpException("cobalt", response.code)
            val body = response.body?.string().orEmpty()
            val headerMime = response.header("X-Audio-Mime") ?: response.header("Content-Type")
                ?.substringBefore(";")
                ?.trim()
                ?.takeIf { it.startsWith("audio/", ignoreCase = true) }
            return JSONObject(body) to headerMime
        }
    }

    private data class ParsedInstance(
        val baseUrl: String,
        val apiKey: String?
    )

    internal enum class SecondaryProtocol { PIPED, INVIDIOUS, COBALT }

    private enum class FormatStyle { PIPED, INVIDIOUS }

    internal companion object {
        const val SOURCE_ID = "SECONDARY_INSTANCE"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun circuitKey(baseUrl: String): String = "$SOURCE_ID::$baseUrl"

        private fun parseInstanceEntry(rawUrl: String): ParsedInstance {
            val trimmed = rawUrl.trim()
            val parsed = trimmed.toHttpUrlOrNull() ?: return ParsedInstance(trimmed.trimEnd('/'), null)
            var apiKey: String? = null
            val fragment = parsed.fragment
            if (!fragment.isNullOrBlank()) {
                val match = Regex("""(?:^|&)apikey=([^&]+)""", RegexOption.IGNORE_CASE).find(fragment)
                if (match != null) apiKey = match.groupValues[1].trim().takeIf { it.isNotEmpty() }
            }
            if (apiKey == null) {
                apiKey = parsed.queryParameter("apiKey")
                    ?: parsed.queryParameter("apikey")
                    ?: parsed.queryParameter("key")
            }
            val cleanBuilder = parsed.newBuilder()
                .fragment(null)
                .removeAllQueryParameters("apiKey")
                .removeAllQueryParameters("apikey")
                .removeAllQueryParameters("key")
            val cleanBase = cleanBuilder.build().toString().trimEnd('/')
            return ParsedInstance(cleanBase, apiKey?.takeIf { it.isNotBlank() })
        }

        internal fun detectCobaltMimeType(
            root: JSONObject,
            url: String,
            contentTypeHint: String? = null
        ): String {
            contentTypeHint?.substringBefore(";")?.trim()
                ?.takeIf { it.startsWith("audio/", ignoreCase = true) }
                ?.let { return it.lowercase(Locale.ROOT) }
            val explicitMime = root.optString("mimeType").ifBlank { root.optString("contentType") }
                .substringBefore(";")
                .trim()
            if (explicitMime.startsWith("audio/", ignoreCase = true)) {
                return explicitMime.lowercase(Locale.ROOT)
            }
            val probe = root.optString("filename").ifBlank { url.substringBefore("?").substringBefore("#") }
                .lowercase(Locale.ROOT)
            return when {
                probe.endsWith(".m4a") || probe.endsWith(".mp4") || probe.endsWith(".aac") -> "audio/mp4"
                probe.endsWith(".mp3") -> "audio/mpeg"
                probe.endsWith(".ogg") || probe.endsWith(".opus") -> "audio/ogg"
                probe.endsWith(".flac") -> "audio/flac"
                probe.endsWith(".wav") -> "audio/wav"
                probe.endsWith(".webm") -> "audio/webm"
                else -> "audio/webm"
            }
        }

        internal fun parseCobaltResponse(
            root: JSONObject,
            trackId: String,
            nowMs: Long,
            allowsMimeType: (String) -> Boolean = { true },
            contentTypeHint: String? = null
        ): ResolvedStream? {
            val status = root.optString("status").lowercase(Locale.ROOT)
            if (status.isNotEmpty() && status !in setOf("tunnel", "redirect", "stream")) return null
            val url = root.optString("url").takeIf { it.toHttpUrlOrNull()?.isHttps == true } ?: return null
            val parsedUrl = url.toHttpUrlOrNull() ?: return null
            val mimeType = detectCobaltMimeType(root, url, contentTypeHint)
            if (!allowsMimeType(mimeType)) return null
            val bitrateKbps = root.optInt("bitrateKbps", 0).takeIf { it > 0 }
                ?: root.optInt("bitrate", 0).takeIf { it > 0 }?.let { if (it > 1000) it / 1000 else it }
                ?: 128
            return ResolvedStream(
                trackId = trackId,
                url = url,
                mimeType = mimeType,
                bitrateKbps = bitrateKbps,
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
