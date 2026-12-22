package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundCipher
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.SessionIdentity
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import kotlin.math.abs

/**
 * Profil klien player bawaan YonSound.
 *
 * Urutan enum (F7): semua klien anonim (`VISIONOS` → `ANDROID_VR` → `ANDROID_KIDS` → `IOS_KIDS` → `TV_ANON` → `IOS` → `WEB_EMBEDDED` → `MWEB`)
 * dicoba lebih dulu sebelum klien akun (`TV_AUTH`) agar sesi akun hanya dipakai sebagai cadangan terakhir.
 * Semua versi dan User-Agent diambil dari sumber tunggal [YonsoundClientVersions] (F5).
 */
internal enum class YonsoundStreamClient(
    val configKey: YouTubeClient,
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val endpointHost: String,
    val clientNameId: Int,
    /** Mengirim cookie akun (hanya TV_AUTH; selalu langsung tanpa proxy). */
    val requiresAuth: Boolean = false,
    /** Memakai deobfuskasi signature/n dari player JS via [YonsoundCipher]. */
    val usesCipher: Boolean = false,
    /** Menyertakan thirdParty.embedUrl pada konteks player (untuk klien embed). */
    val embedUrl: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val osName: String? = null,
    val osVersion: String? = null,
    val androidSdkVersion: Int? = null
) {
    VISIONOS(
        configKey = YouTubeClient.VISIONOS,
        clientName = "VISIONOS",
        clientVersion = YonsoundClientVersions.VISIONOS_VERSION,
        userAgent = YonsoundClientVersions.VISIONOS_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 101,
        deviceMake = "Apple",
        deviceModel = "RealityDevice17,1",
        osName = "visionOS",
        osVersion = "26.5.23O471"
    ),
    ANDROID_VR(
        configKey = YouTubeClient.ANDROID_VR,
        clientName = "ANDROID_VR",
        clientVersion = YonsoundClientVersions.ANDROID_VR_VERSION,
        userAgent = YonsoundClientVersions.ANDROID_VR_USER_AGENT,
        endpointHost = "https://youtubei.googleapis.com",
        clientNameId = 28,
        deviceMake = "Oculus",
        deviceModel = "Quest 3",
        osName = "Android",
        osVersion = "12L",
        androidSdkVersion = 32
    ),
    /** Klien YouTube Kids Android tanpa cookie & non-cipher (memutar lagu Made for Kids tanpa 403/PO-token). */
    ANDROID_KIDS(
        configKey = YouTubeClient.ANDROID_KIDS,
        clientName = "ANDROID_KIDS",
        clientVersion = YonsoundClientVersions.ANDROID_KIDS_VERSION,
        userAgent = YonsoundClientVersions.ANDROID_KIDS_USER_AGENT,
        endpointHost = "https://youtubei.googleapis.com",
        clientNameId = 18,
        osName = "Android",
        osVersion = "14",
        androidSdkVersion = 34
    ),
    /** Cadangan YouTube Kids iOS tanpa cookie & non-cipher. */
    IOS_KIDS(
        configKey = YouTubeClient.IOS_KIDS,
        clientName = "IOS_KIDS",
        clientVersion = YonsoundClientVersions.IOS_KIDS_VERSION,
        userAgent = YonsoundClientVersions.IOS_KIDS_USER_AGENT,
        endpointHost = "https://youtubei.googleapis.com",
        clientNameId = 19,
        deviceMake = "Apple",
        deviceModel = "iPhone16,2",
        osName = "iPhone",
        osVersion = "18.3.2.22D82"
    ),
    /** TVHTML5 tanpa cookie: cadangan anonim setelah klien non-cipher. */
    TV_ANON(
        configKey = YouTubeClient.TV_ANON,
        clientName = "TVHTML5",
        clientVersion = YonsoundClientVersions.TV_AUTH_VERSION,
        userAgent = YonsoundClientVersions.TV_AUTH_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 7,
        usesCipher = true
    ),
    IOS(
        configKey = YouTubeClient.IOS,
        clientName = "IOS",
        clientVersion = YonsoundClientVersions.IOS_VERSION,
        userAgent = YonsoundClientVersions.IOS_USER_AGENT,
        endpointHost = "https://youtubei.googleapis.com",
        clientNameId = 5,
        deviceMake = "Apple",
        deviceModel = "iPhone16,2",
        osName = "iPhone",
        osVersion = "18.3.2.22D82"
    ),
    WEB_EMBEDDED(
        configKey = YouTubeClient.WEB_EMBEDDED,
        clientName = "WEB_EMBEDDED_PLAYER",
        clientVersion = YonsoundClientVersions.WEB_EMBEDDED_VERSION,
        userAgent = YonsoundClientVersions.WEB_EMBEDDED_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 56,
        usesCipher = true,
        embedUrl = "https://www.youtube.com/"
    ),
    MWEB(
        configKey = YouTubeClient.MWEB,
        clientName = "MWEB",
        clientVersion = YonsoundClientVersions.MWEB_VERSION,
        userAgent = YonsoundClientVersions.MWEB_USER_AGENT,
        endpointHost = "https://m.youtube.com",
        clientNameId = 2,
        usesCipher = true
    ),
    TV_AUTH(
        configKey = YouTubeClient.TV_AUTH,
        clientName = "TVHTML5",
        clientVersion = YonsoundClientVersions.TV_AUTH_VERSION,
        userAgent = YonsoundClientVersions.TV_AUTH_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 7,
        requiresAuth = true,
        usesCipher = true
    )
}

internal data class AudioFormatCandidate(
    /** Direct URL, or the raw `signatureCipher` query when [isCiphered]. */
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val isCiphered: Boolean = false
)

/**
 * Multi-client audio stream resolver dengan fallback otomatis, kill-switch per klien (F10),
 * batas waktu total (F1), circuit breaker per klien, dan cipher terinjeksi (F13).
 */
internal class YonsoundStreamResolver(
    private val cipher: YonsoundCipher,
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val playerFetcher: ((YonsoundStreamClient, String, YonsoundSession?) -> JSONObject)? = null,
    private val visitorData: () -> String? = { null },
    private val identities: IdentityRotator? = null,
    private val circuitBreaker: ClientCircuitBreaker = ClientCircuitBreaker(clockMs = clockMs),
    /** Set-Cookie dari respons klien akun (TV_AUTH); diserap ke sesi tersimpan. */
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
    /** Dipanggil saat klien akun ditolak LOGIN_REQUIRED, untuk mengecek apakah sesinya masih hidup. */
    private val onAuthRejected: () -> Unit = {}
) {

    fun resolveAudioStream(
        trackId: String,
        quality: AudioQuality,
        session: YonsoundSession? = null,
        excludedClients: Set<String> = emptySet(),
        allowsMimeType: (String) -> Boolean = { true },
        preferAuth: Boolean = false,
        identity: SessionIdentity? = null,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current,
        identityStage: IdentityStage = if (identity == null) IdentityStage.DEFAULT else IdentityStage.PROXY,
        deadlineMs: Long = Long.MAX_VALUE
    ): ResolvedStream {
        val videoId = requireNotNull(YonsoundStreamCoordinator.extractVideoId(trackId)) { "Invalid video ID" }
        val candidates = clientOrder(
            hasSession = session != null,
            excludedClients = excludedClients,
            preferAuth = preferAuth,
            clientConfig = clientConfig
        )
        var lastError: Throwable? = null
        var deadlineExceeded = false

        for (profile in candidates) {
            if (clockMs() >= deadlineMs) {
                deadlineExceeded = true
                break
            }
            if (!circuitBreaker.allowAttempt(profile.name)) {
                YonsoundDiagnostics.recordCircuitSkip(profile.name)
                continue
            }

            val attemptStart = clockMs()
            try {
                val overrides = clientConfig[profile.configKey]
                val version = overrides?.clientVersion ?: profile.clientVersion
                val userAgent = overrides?.userAgent ?: profile.userAgent
                val response = playerFetcher?.invoke(profile, videoId, session)
                    ?: fetchPlayerJson(profile, videoId, session, identity, version, userAgent)
                val stream = parsePlayerResponse(
                    root = response,
                    trackId = videoId,
                    quality = quality,
                    profile = profile,
                    nowMs = clockMs(),
                    allowsMimeType = allowsMimeType,
                    cipher = cipher.takeIf { profile.usesCipher },
                    userAgent = userAgent
                )
                if (stream != null) {
                    circuitBreaker.recordSuccess(profile.name)
                    YonsoundDiagnostics.recordSuccess(profile.name, (clockMs() - attemptStart).coerceAtLeast(0L))
                    // Klien akun selalu lewat koneksi langsung; hanya klien anonim yang ikut jalur proxy.
                    return stream.copy(identityId = if (profile.requiresAuth) null else identity?.id)
                }
                circuitBreaker.recordFailure(profile.name)
                YonsoundDiagnostics.failure(
                    DiagnosticOperation.RESOLVE_AUDIO, StreamUnavailableException("No playable audio"),
                    profile.name, identityStage
                )
            } catch (error: Throwable) {
                circuitBreaker.rethrowCancellation(profile.name, error)
                if (shouldTripCircuit(error)) {
                    circuitBreaker.recordFailure(profile.name)
                } else {
                    circuitBreaker.releaseProbe(profile.name)
                }
                YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, error, profile.name, identityStage)
                val isAuthHttpRejection = error is YonsoundHttpException && error.code in setOf(302, 401, 403)
                if (profile.requiresAuth && (error is StreamSignInRequiredException || isAuthHttpRejection)) {
                    runCatching { onAuthRejected() }
                }
                lastError = pickMoreSpecificError(lastError, error)
            }
        }

        if (deadlineExceeded) {
            throw lastError ?: SocketTimeoutException("Stream resolution deadline exceeded")
        }
        throw lastError ?: StreamUnavailableException("No playable audio stream from active clients")
    }

    internal fun resetCircuitBreaker(clientName: String? = null) {
        circuitBreaker.reset(clientName)
    }

    internal fun isCircuitOpen(profile: YonsoundStreamClient): Boolean =
        circuitBreaker.isOpen(profile.name)

    private fun shouldTripCircuit(error: Throwable): Boolean = when (error) {
        // Konten tunggal yang memang UNPLAYABLE tidak berarti kliennya rusak.
        is StreamSignInRequiredException -> true
        is StreamUnavailableException -> false
        else -> true
    }

    private fun fetchPlayerJson(
        profile: YonsoundStreamClient,
        videoId: String,
        session: YonsoundSession?,
        identity: SessionIdentity?,
        version: String,
        userAgent: String
    ): JSONObject {
        val auth = session?.takeIf { profile.requiresAuth }
        val anonymousIdentity = identity.takeIf { auth == null }
        val visitor = when {
            auth != null -> auth.visitorData ?: visitorData()
            anonymousIdentity != null -> anonymousIdentity.visitorData
            else -> visitorData()
        }
        val payload = buildPlayerPayload(
            profile = profile,
            videoId = videoId,
            visitorData = visitor,
            signatureTimestamp = if (profile.usesCipher) cipher.signatureTimestamp(videoId) else null,
            version = version,
            userAgent = userAgent
        )
        val requestBuilder = Request.Builder()
            .url("${profile.endpointHost}/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId.toString())
            .header("X-YouTube-Client-Version", version)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        visitor?.let { requestBuilder.header("X-Goog-Visitor-Id", it) }

        if (auth != null) {
            val origin = "https://www.youtube.com"
            requestBuilder
                .header("Origin", origin)
                .header("X-Origin", origin)
                .header("X-Goog-AuthUser", "0")
                .header("Cookie", auth.cookieHeader)
                .header("Authorization", YonsoundAuthSigner.computeAuthorization(auth.cookieHeader, auth.sapisid, origin))
        }

        val routed = anonymousIdentity?.let { identities?.clientFor(it.proxy) } ?: client
        val http = if (auth != null) routed.newBuilder().followRedirects(false).build() else routed
        val proxy = anonymousIdentity?.proxy
        val response = try {
            http.newCall(requestBuilder.build()).execute()
        } catch (error: IOException) {
            if (proxy != null && !Thread.currentThread().isInterrupted) identities?.reportProxyFailure(proxy)
            throw error
        }
        response.use {
            if (auth != null && response.isSuccessful) {
                runCatching { onResponseCookies(auth, response.headers("Set-Cookie")) }
            }
            if (response.code == 407 && proxy != null) {
                identities?.reportProxyFailure(proxy)
                throw YonsoundHttpException("player", 407)
            }
            if (response.code == 429) {
                if (proxy != null) identities?.reportProxyFailure(proxy)
                throw StreamRateLimitedException("Rate limited (${profile.name})", response.request.url.toString())
            }
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw YonsoundHttpException("player", response.code)
            }
            return JSONObject(raw)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun clientOrder(
            hasSession: Boolean,
            excludedClients: Set<String> = emptySet(),
            preferAuth: Boolean = false,
            clientConfig: YouTubeClientConfig = YouTubeClientConfig()
        ): List<YonsoundStreamClient> {
            // F7: semua klien anonim dulu (VISIONOS -> ANDROID_VR -> ANDROID_KIDS -> IOS_KIDS -> TV_ANON -> IOS), baru klien akun (TV_AUTH)
            // kecuali preferAuth=true untuk lagu yang sedang gagal di jalur anonim.
            val ordered = if (preferAuth) {
                YonsoundStreamClient.entries.sortedByDescending { it.requiresAuth }
            } else {
                YonsoundStreamClient.entries.sortedBy { it.requiresAuth }
            }
            return ordered.filter {
                it.name !in excludedClients &&
                    (!it.requiresAuth || hasSession) &&
                    clientConfig.isClientEnabled(it.configKey)
            }
        }

        internal fun buildPlayerPayload(
            profile: YonsoundStreamClient,
            videoId: String,
            visitorData: String? = null,
            signatureTimestamp: Int? = null,
            version: String = profile.clientVersion,
            userAgent: String = profile.userAgent
        ): JSONObject {
            val clientObj = JSONObject()
                .put("clientName", profile.clientName)
                .put("clientVersion", version)
                .put("userAgent", userAgent)
                .put("hl", Locale.getDefault().language.ifBlank { "id" })
                .put("gl", Locale.getDefault().country.ifBlank { "ID" })
            profile.deviceMake?.let { clientObj.put("deviceMake", it) }
            profile.deviceModel?.let { clientObj.put("deviceModel", it) }
            profile.osName?.let { clientObj.put("osName", it) }
            profile.osVersion?.let { clientObj.put("osVersion", it) }
            profile.androidSdkVersion?.let { clientObj.put("androidSdkVersion", it) }
            visitorData?.let { clientObj.put("visitorData", it) }

            val contextObj = JSONObject().put("client", clientObj)
            profile.embedUrl?.let {
                contextObj.put("thirdParty", JSONObject().put("embedUrl", it))
            }

            val payload = JSONObject()
                .put("videoId", videoId)
                .put("context", contextObj)
                .put("contentCheckOk", true)
                .put("racyCheckOk", true)
            signatureTimestamp?.let {
                payload.put(
                    "playbackContext",
                    JSONObject().put("contentPlaybackContext", JSONObject().put("signatureTimestamp", it))
                )
            }
            return payload
        }

        internal fun parsePlayerResponse(
            root: JSONObject,
            trackId: String,
            quality: AudioQuality,
            profile: YonsoundStreamClient,
            nowMs: Long,
            allowsMimeType: (String) -> Boolean = { true },
            cipher: YonsoundCipher? = null,
            userAgent: String = profile.userAgent
        ): ResolvedStream? {
            val playability = root.optJSONObject("playabilityStatus")
            val status = playability?.optString("status").orEmpty()
            val reason = playability?.optString("reason").orEmpty().ifBlank { "Stream unavailable ($status)" }
            when (status) {
                "LOGIN_REQUIRED" -> throw StreamSignInRequiredException(reason)
                "UNPLAYABLE", "ERROR", "LIVE_STREAM_OFFLINE" -> throw StreamUnavailableException(reason)
            }

            val streamingData = root.optJSONObject("streamingData") ?: return null
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
            val candidates = mutableListOf<AudioFormatCandidate>()

            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val rawMime = fmt.optString("mimeType")
                if (!rawMime.startsWith("audio/", ignoreCase = true)) continue
                if (fmt.has("drmFamilies")) continue
                val directUrl = fmt.optString("url").takeIf { it.toHttpUrlOrNull()?.isHttps == true }
                val ciphered = if (directUrl == null && cipher != null) {
                    fmt.optString("signatureCipher").takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val source = directUrl ?: ciphered ?: continue

                val bitrateBps = fmt.optInt("averageBitrate", 0).takeIf { it > 0 }
                    ?: fmt.optInt("bitrate", 0)
                val mimeBase = rawMime.substringBefore(";").trim().ifBlank { "audio/mp4" }
                if (!allowsMimeType(mimeBase)) continue
                candidates += AudioFormatCandidate(
                    url = source,
                    mimeType = mimeBase,
                    bitrateKbps = (bitrateBps / 1000).coerceAtLeast(0),
                    isCiphered = ciphered != null
                )
            }

            val selected = selectAudioFormat(candidates, quality)
                ?: progressiveFallback(streamingData, allowsMimeType)
                ?: return null
            val finalUrl = if (cipher == null) {
                selected.url
            } else {
                val plain = if (selected.isCiphered) {
                    decipher(cipher, trackId, selected.url)
                } else {
                    selected.url
                }
                cipher.throttlingSafeUrl(trackId, plain)
            }
            val parsedUrl = finalUrl.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null

            return ResolvedStream(
                trackId = trackId,
                url = finalUrl,
                mimeType = selected.mimeType,
                bitrateKbps = selected.bitrateKbps,
                expiresAtEpochMs = YonsoundStreamCoordinator.streamExpiryMs(parsedUrl.queryParameter("expire"), nowMs),
                sourceClient = profile.name,
                requestHeaders = mapOf("User-Agent" to userAgent)
            )
        }

        /**
         * Cadangan bila `adaptiveFormats` tidak punya audio: entri `formats` (audio saja, atau
         * progresif video+audio) yang punya URL langsung. Dipilih yang terkecil agar hemat data;
         * bitrate 0 karena angka dari server mencakup video.
         */
        private fun progressiveFallback(
            streamingData: JSONObject,
            allowsMimeType: (String) -> Boolean
        ): AudioFormatCandidate? {
            val formats = streamingData.optJSONArray("formats") ?: return null
            return (0 until formats.length())
                .mapNotNull { formats.optJSONObject(it) }
                .filter { fmt ->
                    val mime = fmt.optString("mimeType")
                    val hasAudio = mime.startsWith("audio/", ignoreCase = true) ||
                        fmt.has("audioQuality") || fmt.has("audioChannels")
                    hasAudio && !fmt.has("drmFamilies") &&
                        fmt.optString("url").toHttpUrlOrNull()?.isHttps == true &&
                        allowsMimeType(mime.substringBefore(";").trim())
                }
                .minByOrNull { it.optInt("bitrate", Int.MAX_VALUE) }
                ?.let {
                    AudioFormatCandidate(
                        url = it.optString("url"),
                        mimeType = it.optString("mimeType").substringBefore(";").trim(),
                        bitrateKbps = 0
                    )
                }
        }

        private fun decipher(cipher: YonsoundCipher, videoId: String, signatureCipher: String): String {
            val params = "https://cipher.invalid/?$signatureCipher".toHttpUrlOrNull()
            val base = params?.queryParameter("url")?.toHttpUrlOrNull()
            val scrambled = params?.queryParameter("s")
            if (base == null || scrambled == null) throw IOException("Malformed signatureCipher")
            return base.newBuilder()
                .addQueryParameter(
                    params.queryParameter("sp") ?: "signature",
                    cipher.deobfuscateSignature(videoId, scrambled)
                )
                .build()
                .toString()
        }

        internal fun selectAudioFormat(
            candidates: List<AudioFormatCandidate>,
            quality: AudioQuality
        ): AudioFormatCandidate? {
            if (candidates.isEmpty()) return null
            if (quality == AudioQuality.BEST) {
                return candidates.maxWithOrNull(
                    compareBy<AudioFormatCandidate> { it.bitrateKbps }
                        .thenBy { if (it.mimeType.equals("audio/mp4", ignoreCase = true)) 1 else 0 }
                )
            }
            return candidates.minWithOrNull(
                compareBy<AudioFormatCandidate> { abs(it.bitrateKbps - quality.targetBitrateKbps) }
                    .thenByDescending { if (it.mimeType.equals("audio/mp4", ignoreCase = true)) 1 else 0 }
                    .thenByDescending { it.bitrateKbps }
            )
        }

        private fun pickMoreSpecificError(current: Throwable?, incoming: Throwable): Throwable {
            if (current == null) return incoming
            return if (errorPriority(incoming) > errorPriority(current)) incoming else current
        }

        private fun errorPriority(error: Throwable): Int = when (error) {
            is StreamRateLimitedException -> 4
            is StreamSignInRequiredException -> 3
            is StreamUnavailableException -> 2
            else -> 1
        }
    }
}
