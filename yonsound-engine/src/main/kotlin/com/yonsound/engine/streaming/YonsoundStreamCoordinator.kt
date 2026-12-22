package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.Route
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.session.YonsoundSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Koordinator resolusi audio stream milik YonSound (Fase 1 + Fase 3).
 *
 * Fitur:
 * - Batas waktu total resolve: [interactiveBudgetMs] untuk jalur interaktif & [prefetchBudgetMs] untuk prefetch (F1).
 * - Exclusion klien dengan TTL [clientExclusionTtlMs] (default 15 menit) agar kegagalan sementara pulih otomatis (F2).
 * - Cooldown `preferAuth` dipersempit per lagu, bukan global, sehingga lagu lain tetap memakai klien anonim dulu (F4).
 * - Deduplikasi request in-flight dan pembatasan prefetch saat lagu sering dilewati.
 */
internal class YonsoundStreamCoordinator(
    private val identities: IdentityRotator = IdentityRotator(),
    private val cache: YonsoundStreamCache = YonsoundStreamCache(),
    private val allowsMimeType: (String) -> Boolean = { true },
    private val sessionProvider: () -> YonsoundSession? = { null },
    private val onAccountCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
    private val onAccountRejected: () -> Unit = {},
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val interactiveBudgetMs: Long = INTERACTIVE_BUDGET_MS,
    private val prefetchBudgetMs: Long = PREFETCH_BUDGET_MS,
    private val clientExclusionTtlMs: Long = CLIENT_EXCLUSION_TTL_MS,
    private val resolver: YonsoundStreamResolver = YonsoundStreamResolver(
        cipher = YonsoundPlayerCipher.shared,
        visitorData = VisitorDataStore::get,
        identities = identities,
        clockMs = clockMs,
        onResponseCookies = onAccountCookies,
        onAuthRejected = onAccountRejected
    ),
    private val sourceChain: StreamSourceChain? = null
) {
    private val resolutionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = mutableMapOf<Pair<String, AudioQuality>, Deferred<ResolvedStream>>()
    /** F2: trackId -> (clientName -> expiresAtEpochMs). */
    private val failedClientsByTrack = LinkedHashMap<String, MutableMap<String, Long>>(32, 0.75f, true)
    /** F4: trackId -> preferAuthUntilEpochMs (per-lagu, bukan global). */
    private val authPreferredByTrack = LinkedHashMap<String, Long>(32, 0.75f, true)
    private var streamCacheConfig: YouTubeClientConfig? = null
    private var activePrefetches = 0
    private val speculative = mutableSetOf<Deferred<ResolvedStream>>()

    /** Hanya menunda background prefetch sementara saat baru kena bot-check, tidak memaksa preferAuth global. */
    @Volatile
    private var prefetchCooldownUntilMs = 0L

    suspend fun resolveStream(
        trackId: String,
        quality: AudioQuality,
        interactive: Boolean = true
    ): ResolvedStream {
        val budgetMs = if (interactive) interactiveBudgetMs else prefetchBudgetMs
        val pending = checkNotNull(requestStream(trackId, quality, budgetMs, prefetchOnly = false))
        // The shared job may be a longer-running prefetch. Each listener has its own
        // budget and timing out one listener must not cancel another listener's work.
        if (budgetMs <= 0L) return pending.await()
        return withTimeoutOrNull(budgetMs) { pending.await() }
            ?: throw SocketTimeoutException("Stream resolution budget exceeded")
    }

    fun prefetchStream(trackId: String, quality: AudioQuality) {
        if (clockMs() < prefetchCooldownUntilMs) return
        requestStream(trackId, quality, prefetchBudgetMs, prefetchOnly = true)
    }

    private fun requestStream(
        trackId: String,
        quality: AudioQuality,
        budgetMs: Long,
        prefetchOnly: Boolean
    ): Deferred<ResolvedStream>? = synchronized(inFlight) {
        val key = trackId to quality
        val config = ClientProfileConfigs.current
        if (streamCacheConfig !== config) {
            if (streamCacheConfig != null) {
                cache.clear()
                inFlight.clear()
                synchronized(failedClientsByTrack) { failedClientsByTrack.clear() }
                synchronized(authPreferredByTrack) { authPreferredByTrack.clear() }
            }
            streamCacheConfig = config
        }
        cache.get(trackId, quality)?.let { return CompletableDeferred(it) }
        inFlight[key]?.takeUnless { it.isCompleted }?.let {
            if (!prefetchOnly) speculative.remove(it)
            return it
        }

        // Drop excess speculative work during rapid skips. Never queue a play command behind it.
        if (prefetchOnly) {
            if (activePrefetches >= MAX_PREFETCHES) return null
            activePrefetches++
        }
        val request = resolutionScope.async(start = CoroutineStart.LAZY) {
            val deadlineMs = computeDeadline(clockMs(), budgetMs)
            val stream = runInterruptible {
                if (sourceChain != null) {
                    sourceChain.resolveStream(
                        trackId = trackId,
                        quality = quality,
                        deadlineMs = deadlineMs,
                        config = config,
                        primaryAttempt = { resolvePrimaryUncached(trackId, quality, config, deadlineMs) }
                    )
                } else {
                    resolvePrimaryUncached(trackId, quality, config, deadlineMs)
                }
            }
            synchronized(inFlight) {
                // An invalidated request may finish after a new one for the same key.
                // Local paths have no URL expiry and must be checked again after file deletion.
                if (inFlight[key] === coroutineContext.job &&
                    stream.sourceClient != LocalFallbackStreamSource.OFFLINE_DOWNLOAD_SOURCE_ID &&
                    stream.sourceClient != LocalFallbackStreamSource.SOURCE_ID
                ) cache.put(quality, stream)
            }
            stream
        }
        inFlight[key] = request
        if (prefetchOnly) speculative.add(request)
        request.invokeOnCompletion {
            synchronized(inFlight) {
                if (prefetchOnly) {
                    activePrefetches--
                    speculative.remove(request)
                }
                if (inFlight[key] === request) inFlight.remove(key)
            }
        }
        request.start()
        request
    }

    internal fun retainPrefetches(trackIds: Set<String>) {
        // Detach before cancelling. A new interactive request must never inherit the cancelled job.
        val obsolete = synchronized(inFlight) {
            val removed = inFlight.filter { (key, job) -> key.first !in trackIds && job in speculative }
            removed.keys.forEach(inFlight::remove)
            removed.values
        }
        obsolete.forEach { it.cancel() }
    }

    internal fun invalidateTrack(trackId: String) {
        synchronized(inFlight) {
            inFlight.keys.removeAll { it.first == trackId }
            cache.invalidate(trackId)
        }
    }

    internal fun invalidate(quality: AudioQuality, expired: ResolvedStream) {
        cache.invalidate(quality, expired)
        sourceChain?.invalidate(quality, expired)
        val expiresAt = clockMs() + clientExclusionTtlMs
        synchronized(failedClientsByTrack) {
            val failed = failedClientsByTrack.getOrPut(expired.trackId) { LinkedHashMap() }
            failed[expired.sourceClient] = expiresAt
            if (failedClientsByTrack.size > 64) {
                val oldest = failedClientsByTrack.keys.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                }
            }
        }
    }

    internal fun clearFailedClients() {
        prefetchCooldownUntilMs = 0L
        synchronized(failedClientsByTrack) {
            failedClientsByTrack.clear()
        }
        synchronized(authPreferredByTrack) {
            authPreferredByTrack.clear()
        }
        resolver.resetCircuitBreaker()
        sourceChain?.reset()
    }

    internal fun snapshotExcludedClients(trackId: String): Set<String> {
        val now = clockMs()
        return synchronized(failedClientsByTrack) {
            val map = failedClientsByTrack[trackId] ?: return@synchronized emptySet()
            val it = map.entries.iterator()
            while (it.hasNext()) {
                if (it.next().value <= now) it.remove()
            }
            if (map.isEmpty()) {
                failedClientsByTrack.remove(trackId)
                emptySet()
            } else {
                map.keys.toSet()
            }
        }
    }

    internal fun isAuthPreferredForTrack(trackId: String): Boolean {
        val now = clockMs()
        return synchronized(authPreferredByTrack) {
            val until = authPreferredByTrack[trackId] ?: return@synchronized false
            if (until <= now) {
                authPreferredByTrack.remove(trackId)
                false
            } else {
                true
            }
        }
    }

    internal fun resolvePrimaryUncached(
        trackId: String,
        quality: AudioQuality,
        clientConfig: YouTubeClientConfig,
        deadlineMs: Long = computeDeadline(clockMs(), interactiveBudgetMs)
    ): ResolvedStream {
        val excluded = snapshotExcludedClients(trackId)
        val session = runCatching { sessionProvider() }.getOrNull()
        val preferAuth = isAuthPreferredForTrack(trackId)
        var escalations = 0
        while (true) {
            if (clockMs() >= deadlineMs) {
                throw SocketTimeoutException("Stream resolution budget exceeded")
            }
            val route = identities.currentRoute()
            try {
                return resolveOnce(trackId, quality, session, excluded, preferAuth, route, clientConfig, deadlineMs)
            } catch (error: Exception) {
                val verification =
                    error is StreamRateLimitedException || error is StreamSignInRequiredException
                val proxyFault = route.identity != null && error is IOException
                if ((verification || proxyFault) &&
                    escalations < MAX_ESCALATIONS &&
                    clockMs() < deadlineMs &&
                    identities.escalate(route)
                ) {
                    escalations++
                    // Fresh visitorData or proxy invalidates prior per-client circuit trips (e.g. VISIONOS LOGIN_REQUIRED).
                    resolver.resetCircuitBreaker()
                    YonsoundDiagnostics.recordEscalation()
                    continue
                }
                throw noteBotCheck(trackId, error)
            }
        }
    }

    private fun resolveOnce(
        trackId: String,
        quality: AudioQuality,
        session: YonsoundSession?,
        excluded: Set<String>,
        preferAuth: Boolean,
        route: Route,
        clientConfig: YouTubeClientConfig,
        deadlineMs: Long
    ): ResolvedStream {
        fun attempt(account: YonsoundSession?) = resolver.resolveAudioStream(
            trackId = trackId,
            quality = quality,
            session = account,
            excludedClients = excluded,
            allowsMimeType = allowsMimeType,
            preferAuth = preferAuth && account != null,
            identity = route.identity,
            clientConfig = clientConfig,
            identityStage = route.stage,
            deadlineMs = deadlineMs
        )

        return try {
            attempt(session)
        } catch (error: Exception) {
            val handledAbove = error is CancellationException || error is InterruptedException || error is IOException ||
                error is StreamRateLimitedException || error is StreamSignInRequiredException
            // Avoid double-sweeping all anonymous clients when attempt(session) already ran them first (!preferAuth).
            if (session == null || !preferAuth || handledAbove || clockMs() >= deadlineMs) throw error
            try {
                attempt(null)
            } catch (anonymous: Exception) {
                if (anonymous is StreamRateLimitedException ||
                    anonymous is StreamSignInRequiredException
                ) throw anonymous
                throw error
            }
        }
    }

    private fun noteBotCheck(trackId: String, error: Throwable): Throwable {
        if (error is StreamSignInRequiredException || error is StreamRateLimitedException) {
            val until = clockMs() + BOT_CHECK_COOLDOWN_MS
            prefetchCooldownUntilMs = until
            synchronized(authPreferredByTrack) {
                authPreferredByTrack[trackId] = until
                if (authPreferredByTrack.size > 64) {
                    val oldest = authPreferredByTrack.keys.iterator()
                    if (oldest.hasNext()) {
                        oldest.next()
                        oldest.remove()
                    }
                }
            }
        }
        return error
    }

    companion object {
        internal const val INTERACTIVE_BUDGET_MS = 14_000L
        internal const val PREFETCH_BUDGET_MS = 20_000L
        internal const val CLIENT_EXCLUSION_TTL_MS = 15L * 60L * 1000L

        private const val MAX_PREFETCHES = 2
        private const val DEFAULT_STREAM_TTL_MS = 15L * 60L * 1000L
        private const val EXPIRY_MARGIN_MS = 30_000L
        private const val BOT_CHECK_COOLDOWN_MS = 5L * 60L * 1000L

        /** Ganti ID, lalu proxy, lalu satu proxy cadangan: paling banyak 3 kali naik tahap per resolve. */
        private const val MAX_ESCALATIONS = 3

        private val videoIdPattern = Regex("[A-Za-z0-9_-]{6,64}")

        private fun computeDeadline(nowMs: Long, budgetMs: Long): Long =
            if (budgetMs <= 0L || nowMs > Long.MAX_VALUE - budgetMs) Long.MAX_VALUE else nowMs + budgetMs

        internal fun streamExpiryMs(expireSeconds: String?, nowMs: Long): Long {
            val seconds = expireSeconds?.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }
            return seconds?.let { it * 1000L - EXPIRY_MARGIN_MS } ?: (nowMs + DEFAULT_STREAM_TTL_MS)
        }

        internal fun watchUrl(trackId: String): String {
            val videoId = requireNotNull(extractVideoId(trackId)) { "Invalid video ID" }
            return "https://music.youtube.com/watch?v=$videoId"
        }

        internal fun extractVideoId(value: String?): String? {
            if (value.isNullOrBlank()) return null
            if (videoIdPattern.matches(value)) return value
            val url = value.toHttpUrlOrNull() ?: return null
            val id = when (url.host) {
                "youtu.be" -> url.pathSegments.singleOrNull()
                "youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com" ->
                    if (url.encodedPath == "/watch") url.queryParameter("v")
                    else url.pathSegments.takeIf { it.firstOrNull() in listOf("shorts", "live", "embed") }?.getOrNull(1)
                else -> null
            }
            return id?.takeIf(videoIdPattern::matches)
        }
    }
}
