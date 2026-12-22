package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.NoOpPoTokenProvider
import com.yonsound.engine.api.PoTokenProvider
import com.yonsound.engine.api.PoTokenResult
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.SabrStreamDescriptor
import com.yonsound.engine.api.StreamRouteStatus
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
 * Profil klien player bawaan YonSound (sistem 2 peringkat: Anonim → Akun).
 *
 * Urutan aktif default:
 *   `VISIONOS` → `IOS_PRODUCER` → `TV_SAMSUNG` → `WEB_EMBEDDED` → `MWEB` →
 *   `ANDROID_KIDS` → `IOS_KIDS` → `TV_AUTH` → `WEB_REMIX_AUTH`
 *
 * Aturan keamanan akun mutlak:
 *   Semua klien akun (`requiresAuth == true`: `TV_AUTH`, `WEB_REMIX_AUTH`) selalu berada di belakang
 *   seluruh klien anonim, selalu lewat koneksi langsung (tidak pernah lewat proxy), dan tidak pernah
 *   menerima `X-Goog-Visitor-Id` anonim saat `auth.visitorData == null`.
 */
internal enum class YonsoundStreamClient(
    val configKey: YouTubeClient,
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val endpointHost: String,
    val clientNameId: Int,
    /** Mengirim cookie akun (`TV_AUTH`, `WEB_REMIX_AUTH`); selalu koneksi langsung tanpa proxy. */
    val requiresAuth: Boolean = false,
    /** Memakai deobfuskasi signature/n dari player JS via [YonsoundCipher]. */
    val usesCipher: Boolean = false,
    /** Menyertakan thirdParty.embedUrl pada konteks player (untuk klien embed). */
    val embedUrl: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val osName: String? = null,
    val osVersion: String? = null,
    val androidSdkVersion: Int? = null,
    /** Origin untuk penandatanganan SAPISIDHASH saat [requiresAuth] aktif. */
    val authOrigin: String? = null,
    /** False untuk profil lama yang dideprioritaskan (SABR-only / butuh PO-Token). */
    val activeByDefault: Boolean = true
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
    /** Klien iOS Producer tanpa cipher & tanpa PO-Token; mendukung reguler & Made for Kids (AAC 128k). */
    IOS_PRODUCER(
        configKey = YouTubeClient.IOS_PRODUCER,
        clientName = "IOS_PRODUCER",
        clientVersion = YonsoundClientVersions.IOS_PRODUCER_VERSION,
        userAgent = YonsoundClientVersions.IOS_PRODUCER_USER_AGENT,
        endpointHost = "https://youtubei.googleapis.com",
        clientNameId = 92,
        deviceMake = "Apple",
        deviceModel = "iPhone16,2",
        osName = "iOS",
        osVersion = "18.3.2.22D82"
    ),
    /** TVHTML5 versi 5.x (Samsung Tizen) tanpa cookie: menggantikan TV_ANON 7.x yang SABR-only. */
    TV_SAMSUNG(
        configKey = YouTubeClient.TV_SAMSUNG,
        clientName = "TVHTML5",
        clientVersion = YonsoundClientVersions.TV_DOWNGRADED_VERSION,
        userAgent = YonsoundClientVersions.TV_SAMSUNG_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 7,
        usesCipher = true,
        deviceMake = "Samsung",
        deviceModel = "UKS9800",
        osName = "Tizen",
        osVersion = "2.4.0"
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
    /** Cadangan khusus Made for Kids Android tanpa cookie & non-cipher. */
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
    /** Cadangan khusus Made for Kids iOS tanpa cookie & non-cipher. */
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
    /** Klien akun #1: TVHTML5 5.20260707 (Cobalt), koneksi langsung saja. */
    TV_AUTH(
        configKey = YouTubeClient.TV_AUTH,
        clientName = "TVHTML5",
        clientVersion = YonsoundClientVersions.TV_AUTH_VERSION,
        userAgent = YonsoundClientVersions.TV_AUTH_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 7,
        requiresAuth = true,
        usesCipher = true,
        authOrigin = "https://www.youtube.com"
    ),
    /** Klien akun #2: WEB_REMIX (music.youtube.com + SAPISIDHASH/1P/3P), koneksi langsung saja. */
    WEB_REMIX_AUTH(
        configKey = YouTubeClient.WEB_REMIX_AUTH,
        clientName = "WEB_REMIX",
        clientVersion = YonsoundClientVersions.WEB_REMIX_AUTH_VERSION,
        userAgent = YonsoundClientVersions.WEB_REMIX_AUTH_USER_AGENT,
        endpointHost = "https://music.youtube.com",
        clientNameId = 67,
        requiresAuth = true,
        usesCipher = true,
        authOrigin = YonsoundAuthSigner.YTM_ORIGIN
    ),
    /** Dideprioritaskan (butuh GVS PO-Token); dipertahankan untuk kompatibilitas konfigurasi. */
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
        androidSdkVersion = 32,
        activeByDefault = false
    ),
    /** Dideprioritaskan (SABR-only pada anonim); dipertahankan untuk kompatibilitas konfigurasi. */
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
        osVersion = "18.3.2.22D82",
        activeByDefault = false
    ),
    /** Dideprioritaskan (digantikan TV_SAMSUNG); dipertahankan untuk kompatibilitas konfigurasi. */
    TV_ANON(
        configKey = YouTubeClient.TV_ANON,
        clientName = "TVHTML5",
        clientVersion = YonsoundClientVersions.TV_AUTH_VERSION,
        userAgent = YonsoundClientVersions.TV_AUTH_USER_AGENT,
        endpointHost = "https://www.youtube.com",
        clientNameId = 7,
        usesCipher = true,
        activeByDefault = false
    );

    companion object {
        val activeDefaults: List<YonsoundStreamClient> = entries.filter { it.activeByDefault }

        fun findByName(raw: String?): YonsoundStreamClient? {
            val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.name == normalized }
        }
    }
}

internal data class AudioFormatCandidate(
    /** Direct URL, or the raw `signatureCipher` query when [isCiphered]. */
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val isCiphered: Boolean = false
)

internal data class ClientProbeOutcome(
    val status: StreamRouteStatus,
    val latencyMs: Long? = null,
    val detailHint: String? = null
)

/**
 * Multi-client audio stream resolver dengan fallback otomatis, kill-switch per klien,
 * batas waktu total, circuit breaker per klien, transformasi `n`-param kondisional,
 * proteksi kuota jaringan seluler/metered, dan cipher terinjeksi.
 */
internal class YonsoundStreamResolver(
    private val cipher: YonsoundCipher,
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val playerFetcher: ((YonsoundStreamClient, String, YonsoundSession?) -> JSONObject)? = null,
    private val visitorData: () -> String? = { null },
    private val identities: IdentityRotator? = null,
    private val circuitBreaker: ClientCircuitBreaker = ClientCircuitBreaker(clockMs = clockMs),
    /** Set-Cookie dari respons klien akun (`TV_AUTH`, `WEB_REMIX_AUTH`); diserap ke sesi tersimpan. */
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
    /** Dipanggil saat klien akun ditolak LOGIN_REQUIRED/401/403, untuk mengecek apakah sesinya masih hidup. */
    private val onAuthRejected: () -> Unit = {},
    /** Pure-JVM lambda untuk mengecek jaringan berbayar/seluler agar video fallback (`itag 18`) diblokir. */
    private val isMeteredNetwork: () -> Boolean = { false },
    /** Penyedia PO-Token opsional (default no-op). */
    private val poTokenProvider: () -> PoTokenProvider = { NoOpPoTokenProvider },
    /** Feature flag SABR audio-only backup (default mati). */
    private val sabrFallbackEnabled: () -> Boolean = { false }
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
        deadlineMs: Long = Long.MAX_VALUE,
        preferredClient: String? = null,
        allowSabrFallback: Boolean = sabrFallbackEnabled() || clientConfig.enableSabrFallback,
        includeAuthClients: Boolean = true
    ): ResolvedStream {
        val videoId = requireNotNull(YonsoundStreamCoordinator.extractVideoId(trackId)) { "Invalid video ID" }
        val remaining = clientOrder(
            hasSession = session != null && includeAuthClients,
            excludedClients = excludedClients,
            preferAuth = preferAuth,
            clientConfig = clientConfig,
            preferredClient = preferredClient
        ).toMutableList()

        var lastError: Throwable? = null
        var deadlineExceeded = false
        var kidsPrioritized = false
        val allowVideoFallback = !runCatching { isMeteredNetwork() }.getOrDefault(false)
        val capturedSabrCandidates = mutableListOf<SabrStreamDescriptor>()
        var poTokenLoaded = false
        var cachedPoToken: PoTokenResult? = null

        fun resolvePoTokenFor(visitor: String?): PoTokenResult? {
            if (!poTokenLoaded) {
                poTokenLoaded = true
                cachedPoToken = fetchPoTokenSafe(videoId, visitor)
            }
            return cachedPoToken
        }

        while (remaining.isNotEmpty()) {
            val profile = remaining.removeAt(0)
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
                val activeVisitor = if (profile.requiresAuth) {
                    session?.visitorData
                } else {
                    identity?.visitorData ?: visitorData()
                }
                val poToken = if (profile.requiresAuth) null else resolvePoTokenFor(activeVisitor)
                val response = playerFetcher?.invoke(profile, videoId, session)
                    ?: fetchPlayerJson(
                        profile = profile,
                        videoId = videoId,
                        session = session,
                        identity = identity,
                        version = version,
                        userAgent = userAgent,
                        playerPoToken = poToken?.playerPoToken
                    )
                val stream = parsePlayerResponse(
                    root = response,
                    trackId = videoId,
                    quality = quality,
                    profile = profile,
                    nowMs = clockMs(),
                    allowsMimeType = allowsMimeType,
                    cipher = cipher.takeIf { profile.usesCipher },
                    userAgent = userAgent,
                    throttlingCipher = cipher,
                    allowVideoProgressiveFallback = allowVideoFallback,
                    gvsPoToken = poToken?.gvsPoToken
                )
                if (stream != null) {
                    circuitBreaker.recordSuccess(profile.name)
                    YonsoundDiagnostics.recordSuccess(profile.name, (clockMs() - attemptStart).coerceAtLeast(0L))
                    // Invariant keamanan: klien akun selalu lewat koneksi langsung; hanya klien anonim yang ikut proxy.
                    return stream.copy(identityId = if (profile.requiresAuth) null else identity?.id)
                }
                // Deteksi SABR_ONLY: status OK dengan 0 URL langsung tetapi tersedia serverAbrStreamingUrl.
                val sabrCandidate = extractSabrDescriptor(
                    root = response,
                    trackId = videoId,
                    quality = quality,
                    profile = profile,
                    userAgent = userAgent,
                    allowsMimeType = allowsMimeType,
                    identityId = if (profile.requiresAuth) null else identity?.id,
                    gvsPoToken = poToken?.gvsPoToken
                )
                if (sabrCandidate != null) {
                    // Jangan anggap klien mati bila hanya SABR_ONLY; simpan sebagai kandidat Tahap 3.
                    circuitBreaker.releaseProbe(profile.name)
                    YonsoundDiagnostics.report(
                        operation = DiagnosticOperation.RESOLVE_AUDIO,
                        reason = DiagnosticReason.NO_PLAYABLE_AUDIO,
                        client = "SABR_ONLY_${profile.name}",
                        identityStage = identityStage
                    )
                    capturedSabrCandidates += sabrCandidate
                } else {
                    circuitBreaker.recordFailure(profile.name)
                    YonsoundDiagnostics.failure(
                        DiagnosticOperation.RESOLVE_AUDIO, StreamUnavailableException("No playable audio"),
                        profile.name, identityStage
                    )
                }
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
                if (!kidsPrioritized &&
                    preferredClient == null &&
                    !profile.requiresAuth &&
                    profile !in KIDS_CLIENTS &&
                    error is StreamUnavailableException &&
                    error !is StreamSignInRequiredException &&
                    isKidsOrEmbedRestrictedCue(error.message)
                ) {
                    kidsPrioritized = true
                    prioritizeKidsClients(remaining)
                }
                lastError = pickMoreSpecificError(lastError, error)
            }
        }

        // Tahap 3 (Backup Protokol SABR Anonim): hanya aktif bila direct URL gagal & flag aktif.
        if (allowSabrFallback && !deadlineExceeded && clockMs() < deadlineMs && SABR_ALL_EXCLUDED_KEY !in excludedClients) {
            val reusable = capturedSabrCandidates.firstOrNull { candidate ->
                candidate.sourceClient !in excludedClients
            }
            if (reusable != null) {
                circuitBreaker.recordSuccess(reusable.sourceClient)
                return sabrDescriptorToStream(reusable, clockMs())
            }
            val fromBackup = resolveSabrBackupClients(
                videoId = videoId,
                quality = quality,
                excludedClients = excludedClients,
                allowsMimeType = allowsMimeType,
                identity = identity,
                clientConfig = clientConfig,
                identityStage = identityStage,
                deadlineMs = deadlineMs,
                allowVideoFallback = allowVideoFallback
            )
            if (fromBackup != null) return fromBackup
        }

        if (deadlineExceeded) {
            throw lastError ?: SocketTimeoutException("Stream resolution deadline exceeded")
        }
        throw lastError ?: StreamUnavailableException("No playable audio stream from active clients")
    }

    /**
     * Tahap 3 eksplisit: coba klien backup SABR anonim (`IOS`, `TV_ANON`, `MWEB`) tanpa menyentuh klien akun.
     */
    internal fun resolveSabrFallbackOnly(
        trackId: String,
        quality: AudioQuality,
        excludedClients: Set<String> = emptySet(),
        allowsMimeType: (String) -> Boolean = { true },
        identity: SessionIdentity? = null,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current,
        identityStage: IdentityStage = if (identity == null) IdentityStage.DEFAULT else IdentityStage.PROXY,
        deadlineMs: Long = Long.MAX_VALUE
    ): ResolvedStream? {
        if (SABR_ALL_EXCLUDED_KEY in excludedClients || clockMs() >= deadlineMs) return null
        val videoId = YonsoundStreamCoordinator.extractVideoId(trackId) ?: return null
        val allowVideoFallback = !runCatching { isMeteredNetwork() }.getOrDefault(false)
        return resolveSabrBackupClients(
            videoId = videoId,
            quality = quality,
            excludedClients = excludedClients,
            allowsMimeType = allowsMimeType,
            identity = identity,
            clientConfig = clientConfig,
            identityStage = identityStage,
            deadlineMs = deadlineMs,
            allowVideoFallback = allowVideoFallback
        )
    }

    private fun resolveSabrBackupClients(
        videoId: String,
        quality: AudioQuality,
        excludedClients: Set<String>,
        allowsMimeType: (String) -> Boolean,
        identity: SessionIdentity?,
        clientConfig: YouTubeClientConfig,
        identityStage: IdentityStage,
        deadlineMs: Long,
        allowVideoFallback: Boolean
    ): ResolvedStream? {
        val activeVisitor = identity?.visitorData ?: visitorData()
        val poToken = fetchPoTokenSafe(videoId, activeVisitor)
        for (profile in SABR_BACKUP_CLIENTS) {
            if (clockMs() >= deadlineMs) break
            val sabrKey = sabrClientKey(profile)
            if (sabrKey in excludedClients || profile.name in excludedClients) continue
            if (!clientConfig.isClientEnabled(profile.configKey)) continue
            if (!circuitBreaker.allowAttempt(sabrKey)) {
                YonsoundDiagnostics.recordCircuitSkip(sabrKey)
                continue
            }
            val attemptStart = clockMs()
            try {
                val overrides = clientConfig[profile.configKey]
                val defaultVersion = if (profile == YonsoundStreamClient.TV_ANON) {
                    SABR_TV_ANON_VERSION
                } else {
                    profile.clientVersion
                }
                val version = overrides?.clientVersion ?: defaultVersion
                val userAgent = overrides?.userAgent ?: profile.userAgent
                val response = playerFetcher?.invoke(profile, videoId, null)
                    ?: fetchPlayerJson(
                        profile = profile,
                        videoId = videoId,
                        session = null,
                        identity = identity,
                        version = version,
                        userAgent = userAgent,
                        playerPoToken = poToken?.playerPoToken
                    )
                // Prefer SABR descriptor on SABR backup pass; fall back to direct URL if returned.
                val descriptor = extractSabrDescriptor(
                    root = response,
                    trackId = videoId,
                    quality = quality,
                    profile = profile,
                    userAgent = userAgent,
                    allowsMimeType = allowsMimeType,
                    identityId = identity?.id,
                    gvsPoToken = poToken?.gvsPoToken
                )
                if (descriptor != null) {
                    circuitBreaker.recordSuccess(sabrKey)
                    YonsoundDiagnostics.recordSuccess(sabrKey, (clockMs() - attemptStart).coerceAtLeast(0L))
                    return sabrDescriptorToStream(descriptor, clockMs())
                }
                val direct = parsePlayerResponse(
                    root = response,
                    trackId = videoId,
                    quality = quality,
                    profile = profile,
                    nowMs = clockMs(),
                    allowsMimeType = allowsMimeType,
                    cipher = cipher.takeIf { profile.usesCipher },
                    userAgent = userAgent,
                    throttlingCipher = cipher,
                    allowVideoProgressiveFallback = allowVideoFallback,
                    gvsPoToken = poToken?.gvsPoToken
                )
                if (direct != null) {
                    circuitBreaker.recordSuccess(sabrKey)
                    YonsoundDiagnostics.recordSuccess(sabrKey, (clockMs() - attemptStart).coerceAtLeast(0L))
                    return direct.copy(identityId = identity?.id)
                }
                circuitBreaker.recordFailure(sabrKey)
            } catch (error: Throwable) {
                circuitBreaker.rethrowCancellation(sabrKey, error)
                if (shouldTripCircuit(error)) {
                    circuitBreaker.recordFailure(sabrKey)
                } else {
                    circuitBreaker.releaseProbe(sabrKey)
                }
                YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, error, sabrKey, identityStage)
            }
        }
        return null
    }

    private fun fetchPoTokenSafe(videoId: String, visitor: String?): PoTokenResult? {
        val provider = runCatching { poTokenProvider() }.getOrNull() ?: return null
        if (provider === NoOpPoTokenProvider) return null
        val token = runCatching {
            runBlocking {
                withTimeoutOrNull(PO_TOKEN_TIMEOUT_MS) {
                    provider.getToken(videoId, visitor)
                }
            }
        }.getOrNull() ?: return null
        if (token.expiresAtEpochMs > 0L && token.expiresAtEpochMs <= clockMs()) return null
        if (token.playerPoToken.isNullOrBlank() && token.gvsPoToken.isNullOrBlank()) return null
        return token
    }

    /**
     * Pengecekan ringan ketersediaan satu klien untuk fitur "Segarkan jalur" pada popup pemilih jalur.
     */
    internal fun probeClientAvailability(
        profile: YonsoundStreamClient,
        trackId: String,
        quality: AudioQuality = AudioQuality.MEDIUM,
        session: YonsoundSession? = null,
        allowsMimeType: (String) -> Boolean = { true },
        identity: SessionIdentity? = null,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current,
        deadlineMs: Long = Long.MAX_VALUE
    ): ClientProbeOutcome {
        if (profile.requiresAuth && session == null) {
            return ClientProbeOutcome(StreamRouteStatus.RECOVERING, detailHint = "Perlu login akun")
        }
        if (clockMs() >= deadlineMs) {
            return ClientProbeOutcome(StreamRouteStatus.RECOVERING, detailHint = "Batas waktu habis")
        }
        val videoId = YonsoundStreamCoordinator.extractVideoId(trackId)
            ?: return ClientProbeOutcome(StreamRouteStatus.UNAVAILABLE, detailHint = "ID lagu tidak valid")
        val overrides = clientConfig[profile.configKey]
        val version = overrides?.clientVersion ?: profile.clientVersion
        val userAgent = overrides?.userAgent ?: profile.userAgent
        val allowVideoFallback = !runCatching { isMeteredNetwork() }.getOrDefault(false)
        val start = clockMs()
        return try {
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
                userAgent = userAgent,
                throttlingCipher = cipher,
                allowVideoProgressiveFallback = allowVideoFallback
            )
            val elapsed = (clockMs() - start).coerceAtLeast(0L)
            if (stream != null) {
                circuitBreaker.recordSuccess(profile.name)
                YonsoundDiagnostics.recordSuccess(profile.name, elapsed)
                ClientProbeOutcome(StreamRouteStatus.HEALTHY, latencyMs = elapsed, detailHint = "Siap pakai")
            } else {
                ClientProbeOutcome(StreamRouteStatus.UNAVAILABLE, latencyMs = elapsed, detailHint = "Tidak ada audio")
            }
        } catch (error: Throwable) {
            circuitBreaker.rethrowCancellation(profile.name, error)
            val elapsed = (clockMs() - start).coerceAtLeast(0L)
            when (error) {
                is StreamSignInRequiredException ->
                    ClientProbeOutcome(StreamRouteStatus.RECOVERING, latencyMs = elapsed, detailHint = "Perlu verifikasi")
                is StreamRateLimitedException ->
                    ClientProbeOutcome(StreamRouteStatus.RECOVERING, latencyMs = elapsed, detailHint = "Dibatasi sementara")
                is SocketTimeoutException ->
                    ClientProbeOutcome(StreamRouteStatus.RECOVERING, latencyMs = elapsed, detailHint = "Waktu habis")
                else ->
                    ClientProbeOutcome(StreamRouteStatus.UNAVAILABLE, latencyMs = elapsed, detailHint = "Tidak tersedia")
            }
        }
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
        userAgent: String,
        playerPoToken: String? = null
    ): JSONObject {
        val auth = session?.takeIf { profile.requiresAuth }
        // Invariant keamanan: klien akun TIDAK PERNAH melalui proxy.
        val anonymousIdentity = identity.takeIf { !profile.requiresAuth }
        // Isolasi X-Goog-Visitor-Id: jangan kirim visitorData anonim pada klien akun saat auth.visitorData == null.
        val visitor = when {
            profile.requiresAuth -> auth?.visitorData
            anonymousIdentity != null -> anonymousIdentity.visitorData
            else -> visitorData()
        }
        val payload = buildPlayerPayload(
            profile = profile,
            videoId = videoId,
            visitorData = visitor,
            signatureTimestamp = if (profile.usesCipher) cipher.signatureTimestamp(videoId) else null,
            version = version,
            userAgent = userAgent,
            poToken = if (profile.requiresAuth) null else playerPoToken
        )
        val requestBuilder = Request.Builder()
            .url("${profile.endpointHost}/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId.toString())
            .header("X-YouTube-Client-Version", version)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        visitor?.let { requestBuilder.header("X-Goog-Visitor-Id", it) }

        when (profile) {
            YonsoundStreamClient.WEB_EMBEDDED -> {
                requestBuilder
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/embed/$videoId")
            }
            YonsoundStreamClient.MWEB -> {
                requestBuilder
                    .header("Origin", "https://m.youtube.com")
                    .header("Referer", "https://m.youtube.com/watch?v=$videoId")
            }
            YonsoundStreamClient.WEB_REMIX_AUTH -> {
                requestBuilder
                    .header("Origin", YonsoundAuthSigner.YTM_ORIGIN)
                    .header("Referer", "${YonsoundAuthSigner.YTM_ORIGIN}/")
            }
            else -> Unit
        }

        if (auth != null) {
            val origin = profile.authOrigin ?: "https://www.youtube.com"
            requestBuilder
                .header("Origin", origin)
                .header("X-Origin", origin)
                .header("X-Goog-AuthUser", "0")
                .header("Cookie", auth.cookieHeader)
                .header("Authorization", YonsoundAuthSigner.computeAuthorization(auth.cookieHeader, auth.sapisid, origin))
        }

        val routed = if (profile.requiresAuth) {
            client
        } else {
            anonymousIdentity?.let { identities?.clientFor(it.proxy) } ?: client
        }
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
        internal const val SABR_ALL_EXCLUDED_KEY = "SABR_ALL"
        internal const val SABR_TV_ANON_VERSION = "7.20260707.07.00"
        private const val PO_TOKEN_TIMEOUT_MS = 2_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val KIDS_CLIENTS = listOf(
            YonsoundStreamClient.IOS_PRODUCER,
            YonsoundStreamClient.ANDROID_KIDS,
            YonsoundStreamClient.IOS_KIDS
        )
        internal val SABR_BACKUP_CLIENTS = listOf(
            YonsoundStreamClient.IOS,
            YonsoundStreamClient.TV_ANON,
            YonsoundStreamClient.MWEB
        )

        private data class SabrAudioCandidate(
            val itag: Int,
            val mimeType: String,
            val bitrateKbps: Int,
            val durationMs: Long
        )

        internal fun sabrClientKey(profile: YonsoundStreamClient): String = "SABR_${profile.name}"

        private fun sabrDescriptorToStream(descriptor: SabrStreamDescriptor, nowMs: Long): ResolvedStream {
            val parsedUrl = descriptor.serverAbrStreamingUrl.toHttpUrlOrNull()
            return ResolvedStream(
                trackId = descriptor.trackId,
                url = descriptor.serverAbrStreamingUrl,
                mimeType = descriptor.mimeType,
                bitrateKbps = descriptor.bitrateKbps,
                expiresAtEpochMs = YonsoundStreamCoordinator.streamExpiryMs(
                    parsedUrl?.queryParameter("expire"),
                    nowMs
                ),
                sourceClient = descriptor.sourceClient,
                requestHeaders = descriptor.requestHeaders,
                identityId = descriptor.identityId,
                sabrDescriptor = descriptor
            )
        }

        private fun isKidsOrEmbedRestrictedCue(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            val lower = message.lowercase(Locale.ROOT)
            return lower.contains("kids") ||
                lower.contains("child") ||
                lower.contains("embed") ||
                lower.contains("playback on other") ||
                lower.contains("unplayable") ||
                lower.contains("not available")
        }

        private fun prioritizeKidsClients(remaining: MutableList<YonsoundStreamClient>) {
            val promoted = KIDS_CLIENTS.filter { it in remaining }
            if (promoted.isEmpty()) return
            remaining.removeAll(promoted.toSet())
            remaining.addAll(0, promoted)
        }

        internal fun clientOrder(
            hasSession: Boolean,
            excludedClients: Set<String> = emptySet(),
            preferAuth: Boolean = false,
            clientConfig: YouTubeClientConfig = YouTubeClientConfig(),
            preferredClient: String? = null
        ): List<YonsoundStreamClient> {
            // Sistem 2 peringkat: semua klien anonim dulu (VISIONOS -> IOS_PRODUCER -> TV_SAMSUNG ->
            // WEB_EMBEDDED -> MWEB -> ANDROID_KIDS -> IOS_KIDS), baru klien akun (TV_AUTH -> WEB_REMIX_AUTH),
            // kecuali preferAuth=true atau pengguna memilih jalur manual lewat preferredClient.
            val base = YonsoundStreamClient.activeDefaults
            val ordered = if (preferAuth) {
                base.sortedByDescending { it.requiresAuth }
            } else {
                base.sortedBy { it.requiresAuth }
            }
            val filtered = ordered.filter {
                it.name !in excludedClients &&
                    (!it.requiresAuth || hasSession) &&
                    clientConfig.isClientEnabled(it.configKey)
            }.toMutableList()

            val preferred = YonsoundStreamClient.findByName(preferredClient)
            if (preferred != null &&
                preferred.name !in excludedClients &&
                (!preferred.requiresAuth || hasSession) &&
                clientConfig.isClientEnabled(preferred.configKey)
            ) {
                filtered.remove(preferred)
                filtered.add(0, preferred)
            }
            return filtered
        }

        internal fun buildPlayerPayload(
            profile: YonsoundStreamClient,
            videoId: String,
            visitorData: String? = null,
            signatureTimestamp: Int? = null,
            version: String = profile.clientVersion,
            userAgent: String = profile.userAgent,
            poToken: String? = null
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
            poToken?.takeIf { it.isNotBlank() }?.let { token ->
                payload.put(
                    "serviceIntegrityDimensions",
                    JSONObject().put("poToken", token)
                )
            }
            return payload
        }

        internal fun extractSabrDescriptor(
            root: JSONObject,
            trackId: String,
            quality: AudioQuality,
            profile: YonsoundStreamClient,
            userAgent: String = profile.userAgent,
            allowsMimeType: (String) -> Boolean = { true },
            identityId: String? = null,
            gvsPoToken: String? = null
        ): SabrStreamDescriptor? {
            val playability = root.optJSONObject("playabilityStatus")
            val status = playability?.optString("status").orEmpty()
            if (status.isNotEmpty() && !status.equals("OK", ignoreCase = true)) return null

            val streamingData = root.optJSONObject("streamingData") ?: return null
            val rawAbrUrl = streamingData.optString("serverAbrStreamingUrl")
                .takeIf { it.toHttpUrlOrNull()?.isHttps == true }
                ?: return null
            val ustreamerConfig = root.optJSONObject("playerConfig")
                ?.optJSONObject("mediaCommonConfig")
                ?.optJSONObject("mediaUstreamerRequestConfig")
                ?.optString("videoPlaybackUstreamerConfig")
                ?.takeIf { it.isNotBlank() }
                ?: return null

            val abrUrl = appendGvsPoToken(rawAbrUrl, gvsPoToken)
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
            val sabrCandidates = mutableListOf<SabrAudioCandidate>()
            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val rawMime = fmt.optString("mimeType")
                if (!rawMime.startsWith("audio/", ignoreCase = true)) continue
                if (fmt.has("drmFamilies")) continue
                val itag = fmt.optInt("itag", 0)
                if (itag <= 0) continue
                val mimeBase = rawMime.substringBefore(";").trim().ifBlank { "audio/mp4" }
                if (!allowsMimeType(mimeBase)) continue
                val bitrateBps = fmt.optInt("averageBitrate", 0).takeIf { it > 0 }
                    ?: fmt.optInt("bitrate", 0)
                val approxDurationMs = fmt.optString("approxDurationMs").toLongOrNull()
                    ?: fmt.optLong("approxDurationMs", 0L)
                sabrCandidates += SabrAudioCandidate(
                    itag = itag,
                    mimeType = mimeBase,
                    bitrateKbps = (bitrateBps / 1000).coerceAtLeast(0),
                    durationMs = approxDurationMs.coerceAtLeast(0L)
                )
            }

            val chosen = if (sabrCandidates.isEmpty()) {
                null
            } else if (quality == AudioQuality.BEST) {
                sabrCandidates.maxWithOrNull(
                    compareBy<SabrAudioCandidate> { it.bitrateKbps }
                        .thenBy { if (it.mimeType.startsWith("audio/mp4", ignoreCase = true)) 1 else 0 }
                )
            } else {
                sabrCandidates.minWithOrNull(
                    compareBy<SabrAudioCandidate> { abs(it.bitrateKbps - quality.targetBitrateKbps) }
                        .thenBy { it.bitrateKbps }
                        .thenByDescending { if (it.mimeType.startsWith("audio/mp4", ignoreCase = true)) 1 else 0 }
                )
            }

            val fallbackDurationMs = root.optJSONObject("videoDetails")
                ?.optString("lengthSeconds")
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?.times(1000L)
                ?: 0L

            return SabrStreamDescriptor(
                trackId = trackId,
                serverAbrStreamingUrl = abrUrl,
                ustreamerConfigBase64 = ustreamerConfig,
                sourceClient = sabrClientKey(profile),
                preferredItag = chosen?.itag,
                mimeType = chosen?.mimeType ?: "audio/mp4",
                bitrateKbps = chosen?.bitrateKbps?.takeIf { it > 0 } ?: 128,
                durationMs = chosen?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs,
                requestHeaders = mapOf("User-Agent" to userAgent),
                identityId = if (profile.requiresAuth) null else identityId
            )
        }

        private fun appendGvsPoToken(url: String, gvsPoToken: String?): String {
            if (gvsPoToken.isNullOrBlank()) return url
            val parsed = url.toHttpUrlOrNull() ?: return url
            if (!parsed.queryParameter("pot").isNullOrBlank()) return url
            return parsed.newBuilder()
                .addQueryParameter("pot", gvsPoToken)
                .build()
                .toString()
        }

        internal fun parsePlayerResponse(
            root: JSONObject,
            trackId: String,
            quality: AudioQuality,
            profile: YonsoundStreamClient,
            nowMs: Long,
            allowsMimeType: (String) -> Boolean = { true },
            cipher: YonsoundCipher? = null,
            userAgent: String = profile.userAgent,
            throttlingCipher: YonsoundCipher? = cipher,
            allowVideoProgressiveFallback: Boolean = true,
            gvsPoToken: String? = null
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
                ?: progressiveFallback(streamingData, allowsMimeType, allowVideoProgressiveFallback, profile.name)
                ?: return null
            val rawFinalUrl = when {
                selected.isCiphered -> {
                    val activeCipher = cipher ?: return null
                    val plain = decipher(activeCipher, trackId, selected.url)
                    activeCipher.throttlingSafeUrl(trackId, plain)
                }
                cipher != null -> {
                    cipher.throttlingSafeUrl(trackId, selected.url)
                }
                else -> {
                    // Transformasi n-param kondisional meskipun usesCipher == false; gagal secara halus bila cipher tidak tersedia.
                    val hasNParam = selected.url.toHttpUrlOrNull()?.queryParameter("n") != null
                    if (hasNParam && throttlingCipher != null) {
                        runCatching { throttlingCipher.throttlingSafeUrl(trackId, selected.url) }
                            .getOrDefault(selected.url)
                    } else {
                        selected.url
                    }
                }
            }
            val finalUrl = appendGvsPoToken(rawFinalUrl, gvsPoToken)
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
         * Cadangan bila `adaptiveFormats` tidak punya audio: entri `formats` yang punya URL langsung.
         * Pada jaringan seluler/metered (`allowVideoFallback == false`), hanya format `audio/` murni
         * yang diizinkan untuk memblokir pemborosan kuota video+audio progresif (`itag 18`).
         */
        private fun progressiveFallback(
            streamingData: JSONObject,
            allowsMimeType: (String) -> Boolean,
            allowVideoFallback: Boolean = true,
            profileName: String = "YONSOUND"
        ): AudioFormatCandidate? {
            val formats = streamingData.optJSONArray("formats") ?: return null
            return (0 until formats.length())
                .mapNotNull { formats.optJSONObject(it) }
                .filter { fmt ->
                    val mime = fmt.optString("mimeType")
                    val isPureAudio = mime.startsWith("audio/", ignoreCase = true)
                    val hasAudio = if (allowVideoFallback) {
                        isPureAudio || fmt.has("audioQuality") || fmt.has("audioChannels")
                    } else {
                        isPureAudio
                    }
                    hasAudio && !fmt.has("drmFamilies") &&
                        fmt.optString("url").toHttpUrlOrNull()?.isHttps == true &&
                        allowsMimeType(mime.substringBefore(";").trim())
                }
                .minByOrNull { it.optInt("bitrate", Int.MAX_VALUE) }
                ?.let { fmt ->
                    val mime = fmt.optString("mimeType").substringBefore(";").trim()
                    val bitrateBps = fmt.optInt("averageBitrate", 0).takeIf { it > 0 }
                        ?: fmt.optInt("bitrate", 0)
                    if (allowVideoFallback && mime.startsWith("video/", ignoreCase = true)) {
                        YonsoundDiagnostics.report(
                            operation = DiagnosticOperation.RESOLVE_AUDIO,
                            reason = DiagnosticReason.OTHER,
                            client = "${profileName}_PROGRESSIVE_VIDEO_WIFI"
                        )
                    }
                    AudioFormatCandidate(
                        url = fmt.optString("url"),
                        mimeType = mime,
                        bitrateKbps = (bitrateBps / 1000).coerceAtLeast(0)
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
                    .thenBy { it.bitrateKbps }
                    .thenByDescending { if (it.mimeType.startsWith("audio/mp4", ignoreCase = true)) 1 else 0 }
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
