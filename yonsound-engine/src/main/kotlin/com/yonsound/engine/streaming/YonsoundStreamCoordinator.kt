package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.StreamRouteStatus
import com.yonsound.engine.api.YonsoundStreamLabels
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.core.StreamOfflineException
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttpException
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * Koordinator resolusi audio stream milik YonSound.
 *
 * Fitur:
 * - Batas waktu total resolve: [interactiveBudgetMs] untuk jalur interaktif & [prefetchBudgetMs] untuk prefetch.
 * - Pemisahan *soft-skip* / pemilihan jalur manual ([selectStreamRoute] & [switchStreamRoute])
 *   dari *hard-exclusion* error fatal dengan TTL [clientExclusionTtlMs] (default 3 menit).
 * - Pemulihan darurat 1x saat semua kandidat masuk *hard-exclusion*, serta pembersihan exclusion saat eskalasi berhasil.
 * - Loop-back terstruktur 1x dari `TV_AUTH` / `WEB_REMIX_AUTH` gagal kembali ke jalur anonim + `visitorId` bersih.
 * - Snapshot & probe live status jalur (🟢/🟡/🔴) untuk popup pemilih jalur.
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
    private val sourceChain: StreamSourceChain? = null,
    private val sabrFallbackEnabled: () -> Boolean = { false },
    private val isNetworkAvailable: () -> Boolean = { true }
) {
    private data class TrackRouteState(
        var cursorIndex: Int = 0,
        val softSkippedClients: LinkedHashSet<String> = LinkedHashSet(),
        val hardExcludedClients: LinkedHashMap<String, Long> = LinkedHashMap(),
        var preferredClient: String? = null,
        var authFallbackUsed: Boolean = false
    )

    private data class ProbeCacheEntry(
        val trackId: String,
        val probedAtMs: Long,
        val outcome: ClientProbeOutcome
    )

    private val resolutionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = mutableMapOf<Pair<String, AudioQuality>, Deferred<ResolvedStream>>()
    private val routeStateLock = Any()
    private val routeStatesByTrack = object : LinkedHashMap<String, TrackRouteState>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackRouteState>?): Boolean =
            size > MAX_TRACK_ROUTE_STATES
    }
    /** Pilihan rute manual lintas lagu agar klik Route Picker tetap terasa konsisten. */
    private var stickyPreferredClient: String? = null
    /** trackId -> preferAuthUntilEpochMs (per-lagu, bukan global). */
    private val authPreferredByTrack = LinkedHashMap<String, Long>(32, 0.75f, true)
    private val probeCache = ConcurrentHashMap<String, ProbeCacheEntry>()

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
                synchronized(routeStateLock) { routeStatesByTrack.clear() }
                synchronized(authPreferredByTrack) { authPreferredByTrack.clear() }
                probeCache.clear()
            }
            streamCacheConfig = config
        }
        cache.get(trackId, quality)?.let { return CompletableDeferred(it) }
        inFlight[key]?.takeUnless { it.isCompleted }?.let {
            if (!prefetchOnly) speculative.remove(it)
            return it
        }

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

    /**
     * Hard-exclusion hanya untuk error fatal nyata (HTTP 403/410, PO_TOKEN_403, UNPLAYABLE, cipher rusak)
     * dengan TTL singkat ([clientExclusionTtlMs], default 3 menit).
     */
    internal fun invalidate(quality: AudioQuality, expired: ResolvedStream) {
        cache.invalidate(quality, expired)
        sourceChain?.invalidate(quality, expired)
        val expiresAt = clockMs() + clientExclusionTtlMs
        synchronized(routeStateLock) {
            val state = routeStatesByTrack.getOrPut(expired.trackId) { TrackRouteState() }
            state.hardExcludedClients[expired.sourceClient] = expiresAt
            if (state.preferredClient.equals(expired.sourceClient, ignoreCase = true)) {
                state.preferredClient = null
            }
        }
    }

    /**
     * Dipanggil saat UMP mengirim `sps == 3` (wajib PO-Token) tanpa PO-Token aktif:
     * langsung hard-exclude jalur SABR untuk lagu ini selama 3 menit agar eskalasi segera lanjut.
     */
    internal fun markSabrProtectionRequired(trackId: String, sourceClient: String) {
        val expiresAt = clockMs() + clientExclusionTtlMs
        synchronized(routeStateLock) {
            val state = routeStatesByTrack.getOrPut(trackId) { TrackRouteState() }
            if (sourceClient.isNotBlank()) {
                state.hardExcludedClients[sourceClient] = expiresAt
            }
            state.hardExcludedClients[YonsoundStreamResolver.SABR_ALL_EXCLUDED_KEY] = expiresAt
            if (state.preferredClient?.startsWith("SABR", ignoreCase = true) == true) {
                state.preferredClient = null
            }
        }
        invalidateTrack(trackId)
    }

    internal fun isSabrProtectionBlocked(trackId: String): Boolean =
        YonsoundStreamResolver.SABR_ALL_EXCLUDED_KEY in snapshotExcludedClients(trackId)

    /**
     * Pemilihan jalur manual oleh pengguna dari Popup Pemilih Jalur.
     * Memprioritaskan [clientId] secara langsung (dan sticky lintas lagu) tanpa mem-blacklist jalur lain.
     */
    internal fun selectStreamRoute(trackId: String?, clientId: String) {
        val normalized = clientId.trim().uppercase()
        if (normalized.isEmpty()) return
        synchronized(routeStateLock) {
            stickyPreferredClient = normalized
            if (!trackId.isNullOrBlank()) {
                val state = routeStatesByTrack.getOrPut(trackId) { TrackRouteState() }
                state.preferredClient = normalized
                state.softSkippedClients.remove(normalized)
                state.hardExcludedClients.remove(normalized)
                val profile = YonsoundStreamClient.findByName(normalized)
                if (profile?.requiresAuth == true) {
                    state.authFallbackUsed = false
                }
            }
        }
        resolver.resetCircuitBreaker(normalized)
        cache.clear()
        if (!trackId.isNullOrBlank()) {
            invalidateTrack(trackId)
        }
    }

    /**
     * Soft-skip manual ("Ganti jalur" cepat) dengan wrap-around tanpa mem-blacklist klien sebelumnya.
     * Mengembalikan nama klien berikutnya yang dipilih.
     */
    internal fun switchStreamRoute(
        trackId: String,
        activeClient: String?,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current
    ): String? {
        val hasSession = runCatching { sessionProvider() }.getOrNull() != null
        val hardExcluded = snapshotExcludedClients(trackId)
        val allCandidates = YonsoundStreamResolver.clientOrder(
            hasSession = hasSession,
            excludedClients = hardExcluded,
            clientConfig = clientConfig
        ).ifEmpty {
            // Jika semua kandidat masuk hard-exclusion, bersihkan agar ganti jalur tetap bisa memutar.
            clearTrackHardExclusions(trackId)
            YonsoundStreamResolver.clientOrder(hasSession = hasSession, clientConfig = clientConfig)
        }
        if (allCandidates.isEmpty()) return null

        var wrappedAround = false
        val chosen: YonsoundStreamClient = synchronized(routeStateLock) {
            val state = routeStatesByTrack.getOrPut(trackId) { TrackRouteState() }
            val currentName = activeClient?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
                ?: state.preferredClient
                ?: stickyPreferredClient
            if (currentName != null) {
                state.softSkippedClients.add(currentName)
            }
            val unskipped = allCandidates.filter { it.name !in state.softSkippedClients }
            val next = if (unskipped.isNotEmpty()) {
                val activeIdx = currentName?.let { name -> allCandidates.indexOfFirst { it.name == name } } ?: -1
                if (activeIdx >= 0) {
                    val rotated = (1..allCandidates.size)
                        .map { offset -> allCandidates[(activeIdx + offset) % allCandidates.size] }
                        .firstOrNull { it.name !in state.softSkippedClients }
                        ?: unskipped.first()
                    state.cursorIndex = allCandidates.indexOf(rotated).coerceAtLeast(0)
                    rotated
                } else {
                    val idx = (state.cursorIndex + 1) % unskipped.size
                    state.cursorIndex = allCandidates.indexOf(unskipped[idx]).coerceAtLeast(0)
                    unskipped[idx]
                }
            } else {
                // Wrap-around ke awal daftar kandidat sehat.
                wrappedAround = true
                state.softSkippedClients.clear()
                state.cursorIndex = 0
                allCandidates.first()
            }
            state.preferredClient = next.name
            if (stickyPreferredClient != null) {
                stickyPreferredClient = next.name
            }
            next
        }

        // AUD-03: lewati identities.escalate() saat kandidat <= 1 agar kuota rotasi tidak terbuang sia-sia.
        if (wrappedAround && allCandidates.size > 1) {
            val currentRoute = identities.currentRoute()
            identities.escalate(currentRoute)
            resolver.resetCircuitBreaker()
        } else {
            resolver.resetCircuitBreaker(chosen.name)
        }
        invalidateTrack(trackId)
        return chosen.name
    }

    internal fun clearFailedClients() {
        prefetchCooldownUntilMs = 0L
        synchronized(routeStateLock) {
            routeStatesByTrack.clear()
            stickyPreferredClient = null
        }
        synchronized(authPreferredByTrack) {
            authPreferredByTrack.clear()
        }
        probeCache.clear()
        resolver.resetCircuitBreaker()
        sourceChain?.reset()
    }

    internal fun getAvailableRoutes(
        trackId: String?,
        activeClient: String?,
        hasAuthSession: Boolean,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current
    ): List<StreamRouteOption> {
        val now = clockMs()
        val hardExcluded = trackId?.let(::snapshotExcludedClients).orEmpty()
        val preferredForTrack = currentPreferredClient(trackId)
        val effectiveActive = activeClient?.trim()?.takeIf { it.isNotEmpty() } ?: preferredForTrack
        val metrics = YonsoundDiagnostics.snapshotMetrics().clients
        val profiles = YonsoundStreamClient.activeDefaults.filter { clientConfig.isClientEnabled(it.configKey) }

        return profiles.map { profile ->
            val isActive = effectiveActive != null && profile.name.equals(effectiveActive, ignoreCase = true)
            val isAuthAvailable = !profile.requiresAuth || hasAuthSession
            val probe = probeCache[profile.name]?.takeIf { entry ->
                (now - entry.probedAtMs) in 0L..PROBE_FRESH_TTL_MS &&
                    (trackId == null || entry.trackId == trackId)
            }
            val metricLatency = metrics[profile.name]?.avgLatencyMs?.takeIf { it > 0L }

            val (status, latencyMs, hint) = when {
                profile.requiresAuth && !hasAuthSession ->
                    Triple(StreamRouteStatus.RECOVERING, null, "Perlu login akun")
                probe != null ->
                    Triple(
                        probe.outcome.status,
                        probe.outcome.latencyMs ?: metricLatency,
                        if (isActive && probe.outcome.status == StreamRouteStatus.HEALTHY) "Aktif" else probe.outcome.detailHint
                    )
                profile.name in hardExcluded ->
                    Triple(StreamRouteStatus.UNAVAILABLE, metricLatency, "Gagal sementara")
                resolver.isCircuitOpen(profile) ->
                    Triple(StreamRouteStatus.RECOVERING, metricLatency, "Dalam pemulihan")
                else ->
                    Triple(StreamRouteStatus.HEALTHY, metricLatency, if (isActive) "Aktif" else "Siap pakai")
            }

            StreamRouteOption(
                clientId = profile.name,
                displayName = YonsoundStreamLabels.displayName(profile.name),
                status = status,
                isActive = isActive,
                requiresAuth = profile.requiresAuth,
                isAuthAvailable = isAuthAvailable,
                latencyMs = latencyMs,
                detailHint = hint
            )
        }
    }

    /**
     * Penyegaran jalur nyata: membersihkan exclusion & circuit breaker, lalu melakukan probe
     * paralel ringan untuk memperbarui indikator status 🟢/🟡/🔴 sesuai kondisi jaringan saat ini.
     */
    internal suspend fun probeAndRefreshRoutes(
        trackId: String?,
        activeClient: String?,
        hasAuthSession: Boolean,
        clientConfig: YouTubeClientConfig = ClientProfileConfigs.current
    ): List<StreamRouteOption> = withContext(Dispatchers.IO) {
        clearFailedClients()
        val session = runCatching { sessionProvider() }.getOrNull()
        val effectiveHasAuth = hasAuthSession && session != null
        val videoId = trackId?.let(::extractVideoId)
        if (videoId != null) {
            val route = identities.currentRoute()
            val deadlineMs = computeDeadline(clockMs(), PROBE_BUDGET_MS)
            val profiles = YonsoundStreamClient.activeDefaults.filter {
                clientConfig.isClientEnabled(it.configKey) && (!it.requiresAuth || effectiveHasAuth)
            }
            withTimeoutOrNull(PROBE_BUDGET_MS) {
                coroutineScope {
                    profiles.map { profile ->
                        async {
                            val outcome = runInterruptible {
                                resolver.probeClientAvailability(
                                    profile = profile,
                                    trackId = videoId,
                                    quality = AudioQuality.MEDIUM,
                                    session = session,
                                    allowsMimeType = allowsMimeType,
                                    identity = route.identity,
                                    clientConfig = clientConfig,
                                    deadlineMs = deadlineMs
                                )
                            }
                            probeCache[profile.name] = ProbeCacheEntry(
                                trackId = trackId,
                                probedAtMs = clockMs(),
                                outcome = outcome
                            )
                        }
                    }.awaitAll()
                }
            }
        }
        getAvailableRoutes(trackId, activeClient, hasAuthSession, clientConfig)
    }

    internal fun snapshotExcludedClients(trackId: String): Set<String> {
        val now = clockMs()
        return synchronized(routeStateLock) {
            val state = routeStatesByTrack[trackId] ?: return@synchronized emptySet()
            val it = state.hardExcludedClients.entries.iterator()
            while (it.hasNext()) {
                if (it.next().value <= now) it.remove()
            }
            state.hardExcludedClients.keys.toSet()
        }
    }

    internal fun snapshotSoftSkippedClients(trackId: String): Set<String> = synchronized(routeStateLock) {
        routeStatesByTrack[trackId]?.softSkippedClients?.toSet().orEmpty()
    }

    private fun clearTrackHardExclusions(trackId: String) {
        synchronized(routeStateLock) {
            routeStatesByTrack[trackId]?.hardExcludedClients?.clear()
        }
    }

    private fun currentPreferredClient(trackId: String?): String? = synchronized(routeStateLock) {
        val state = trackId?.let { routeStatesByTrack[it] }
        if (state != null) {
            state.preferredClient ?: stickyPreferredClient?.takeUnless { candidate ->
                state.authFallbackUsed && YonsoundStreamClient.findByName(candidate)?.requiresAuth == true
            }
        } else {
            stickyPreferredClient
        }
    }

    private fun isAuthFallbackUsed(trackId: String): Boolean = synchronized(routeStateLock) {
        routeStatesByTrack[trackId]?.authFallbackUsed == true
    }

    private fun markAuthFallbackUsed(trackId: String) {
        synchronized(routeStateLock) {
            val state = routeStatesByTrack.getOrPut(trackId) { TrackRouteState() }
            state.authFallbackUsed = true
            val preferred = YonsoundStreamClient.findByName(state.preferredClient)
            if (preferred?.requiresAuth == true) {
                state.preferredClient = null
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
        if (!isNetworkAvailable()) {
            throw StreamOfflineException()
        }
        val session = runCatching { sessionProvider() }.getOrNull()
        val preferAuth = isAuthPreferredForTrack(trackId)
        val sabrActive = sabrFallbackEnabled() || clientConfig.enableSabrFallback
        var emergencyRecoveryUsed = false
        var escalations = 0
        var sabrTriedOnGeneration = Long.MIN_VALUE

        while (true) {
            if (clockMs() >= deadlineMs) {
                throw SocketTimeoutException("Stream resolution budget exceeded")
            }
            var excluded = snapshotExcludedClients(trackId)
            val preferredClient = currentPreferredClient(trackId)
            val preferredIsAuth = YonsoundStreamClient.findByName(preferredClient)?.requiresAuth == true
            val availableCandidates = YonsoundStreamResolver.clientOrder(
                hasSession = session != null,
                excludedClients = excluded,
                preferAuth = preferAuth,
                clientConfig = clientConfig,
                preferredClient = preferredClient
            )
            // Pemulihan exhaustion 1x: jika semua kandidat masuk hard-exclusion, bersihkan & coba ulang 1x.
            if (availableCandidates.isEmpty() && !emergencyRecoveryUsed) {
                emergencyRecoveryUsed = true
                clearTrackHardExclusions(trackId)
                resolver.resetCircuitBreaker()
                identities.escalate(identities.currentRoute())
                excluded = emptySet()
            }

            val route = identities.currentRoute()
            val deferAuthUntilAfterSabrAndProxy = sabrActive && session != null && !preferAuth && !preferredIsAuth
            try {
                return resolveOnce(
                    trackId = trackId,
                    quality = quality,
                    session = if (deferAuthUntilAfterSabrAndProxy) null else session,
                    excluded = excluded,
                    preferAuth = preferAuth,
                    preferredClient = preferredClient,
                    route = route,
                    clientConfig = clientConfig,
                    deadlineMs = deadlineMs,
                    allowSabrFallback = false
                )
            } catch (error: Exception) {
                if (error is StreamOfflineException ||
                    (!isNetworkAvailable() && (error is UnknownHostException || error is ConnectException || error is java.io.IOException))
                ) {
                    throw (error as? StreamOfflineException) ?: StreamOfflineException(cause = error)
                }
                val verification =
                    error is StreamRateLimitedException || error is StreamSignInRequiredException
                val proxyFault = route.identity != null && error is java.io.IOException
                // Tahap 2: rotasi visitorId dulu sebelum masuk SABR anonim bila kena bot-check di DEFAULT.
                if ((verification || proxyFault) &&
                    escalations < MAX_ESCALATIONS &&
                    clockMs() < deadlineMs &&
                    route.stage == com.yonsound.engine.api.IdentityStage.DEFAULT &&
                    identities.escalate(route)
                ) {
                    escalations++
                    clearTrackHardExclusions(trackId)
                    resolver.resetCircuitBreaker()
                    YonsoundDiagnostics.recordEscalation()
                    continue
                }
                // Tahap 3 / 4b: SABR anonim sekali per generasi rute (jika aktif & belum diblokir sps == 3).
                if (sabrActive &&
                    sabrTriedOnGeneration != route.generation &&
                    clockMs() < deadlineMs &&
                    !isSabrProtectionBlocked(trackId)
                ) {
                    sabrTriedOnGeneration = route.generation
                    val sabrStream = resolver.resolveSabrFallbackOnly(
                        trackId = trackId,
                        quality = quality,
                        excludedClients = snapshotExcludedClients(trackId),
                        allowsMimeType = allowsMimeType,
                        identity = route.identity,
                        clientConfig = clientConfig,
                        identityStage = route.stage,
                        deadlineMs = deadlineMs
                    )
                    if (sabrStream != null) return sabrStream
                }
                // Tahap 4: eskalasi ke proxy (atau rotasi tambahan) bila tersedia.
                if ((verification || proxyFault) &&
                    escalations < MAX_ESCALATIONS &&
                    clockMs() < deadlineMs &&
                    identities.escalate(route)
                ) {
                    escalations++
                    clearTrackHardExclusions(trackId)
                    resolver.resetCircuitBreaker()
                    YonsoundDiagnostics.recordEscalation()
                    continue
                }
                // Tahap 5: Backup Akun (`TV_AUTH` / `WEB_REMIX_AUTH` + loop-back 1x) setelah anonim/SABR/proxy habis.
                if (deferAuthUntilAfterSabrAndProxy && clockMs() < deadlineMs) {
                    return try {
                        resolveOnce(
                            trackId = trackId,
                            quality = quality,
                            session = session,
                            excluded = snapshotExcludedClients(trackId),
                            preferAuth = true,
                            preferredClient = null,
                            route = identities.currentRoute(),
                            clientConfig = clientConfig,
                            deadlineMs = deadlineMs,
                            allowSabrFallback = false
                        )
                    } catch (authError: Exception) {
                        throw noteBotCheck(trackId, authError)
                    }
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
        preferredClient: String?,
        route: Route,
        clientConfig: YouTubeClientConfig,
        deadlineMs: Long,
        allowSabrFallback: Boolean = false
    ): ResolvedStream {
        fun attempt(account: YonsoundSession?, activeRoute: Route, customPreferred: String?, allowSabr: Boolean) =
            resolver.resolveAudioStream(
                trackId = trackId,
                quality = quality,
                session = account,
                excludedClients = excluded,
                allowsMimeType = allowsMimeType,
                preferAuth = preferAuth && account != null,
                identity = activeRoute.identity,
                clientConfig = clientConfig,
                identityStage = activeRoute.stage,
                deadlineMs = deadlineMs,
                preferredClient = customPreferred,
                allowSabrFallback = allowSabr
            )

        return try {
            attempt(session, route, preferredClient, allowSabrFallback)
        } catch (error: Exception) {
            if (error is CancellationException || error is InterruptedException || clockMs() >= deadlineMs) {
                throw error
            }
            val isAuthRejection = error is StreamSignInRequiredException ||
                (error is YonsoundHttpException && error.code in setOf(401, 403))

            // Loop-back terstruktur 1x: jika sesi akun gagal (TV_AUTH/WEB_REMIX_AUTH ditolak LOGIN_REQUIRED/401/403),
            // rotasi visitorId baru & kembali ke jalur anonim tanpa auto-redirect WebView.
            if (session != null && isAuthRejection && !isAuthFallbackUsed(trackId)) {
                markAuthFallbackUsed(trackId)
                runCatching { onAccountRejected() }
                val rotated = identities.rotateDirectForLoopback(bypassBackoff = true)
                if (rotated || preferAuth || YonsoundStreamClient.findByName(preferredClient)?.requiresAuth == true) {
                    resolver.resetCircuitBreaker()
                    val loopbackRoute = identities.currentRoute()
                    try {
                        return attempt(null, loopbackRoute, null, sabrFallbackEnabled() || clientConfig.enableSabrFallback)
                    } catch (anonymous: Exception) {
                        if (anonymous is StreamRateLimitedException ||
                            anonymous is StreamSignInRequiredException
                        ) throw anonymous
                        throw error
                    }
                }
            }

            val handledAbove = error is java.io.IOException ||
                error is StreamRateLimitedException || error is StreamSignInRequiredException
            if (session == null || !preferAuth || handledAbove) throw error
            try {
                attempt(null, route, null, allowSabrFallback)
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
                if (authPreferredByTrack.size > MAX_TRACK_ROUTE_STATES) {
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
        internal const val CLIENT_EXCLUSION_TTL_MS = 3L * 60L * 1000L

        private const val PROBE_BUDGET_MS = 8_000L
        private const val PROBE_FRESH_TTL_MS = 2L * 60L * 1000L
        private const val MAX_TRACK_ROUTE_STATES = 64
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
