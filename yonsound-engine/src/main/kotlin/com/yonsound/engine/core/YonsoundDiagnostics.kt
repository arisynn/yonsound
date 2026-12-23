package com.yonsound.engine.core

import com.yonsound.engine.api.ClientMetricsSnapshot
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.PlaybackDiagnosticInfo
import com.yonsound.engine.api.YonsoundStreamLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.EnumMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal object YonsoundDiagnostics {
    @Volatile
    var logger: ((EngineDiagnostic) -> Unit)? = null
    @Volatile
    var stage = IdentityStage.DEFAULT

    private class ClientAccumulator {
        private val lock = Any()
        var successCount = 0L
        var failureCount = 0L
        var circuitSkipCount = 0L
        val failuresByReason = EnumMap<DiagnosticReason, Long>(DiagnosticReason::class.java)
        private val latencies = LongArray(LATENCY_WINDOW)
        private var latencyIndex = 0
        private var latencyFilled = 0
        private var latencySum = 0L
        private var latencySamples = 0L

        fun recordSuccess(latencyMs: Long) = synchronized(lock) {
            successCount++
            if (latencyMs >= 0L) {
                latencies[latencyIndex] = latencyMs
                latencyIndex = (latencyIndex + 1) % LATENCY_WINDOW
                if (latencyFilled < LATENCY_WINDOW) latencyFilled++
                latencySum += latencyMs
                latencySamples++
            }
        }

        fun recordFailure(reason: DiagnosticReason) = synchronized(lock) {
            failureCount++
            failuresByReason[reason] = (failuresByReason[reason] ?: 0L) + 1L
        }

        fun recordCircuitSkip() = synchronized(lock) {
            circuitSkipCount++
        }

        fun snapshot(client: String): ClientMetricsSnapshot = synchronized(lock) {
            val avg = if (latencySamples > 0L) latencySum / latencySamples else 0L
            val p95 = if (latencyFilled == 0) {
                0L
            } else {
                val sorted = latencies.copyOf(latencyFilled).also { it.sort() }
                val idx = (((sorted.size * 95) + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)
                sorted[idx]
            }
            ClientMetricsSnapshot(
                client = client,
                successCount = successCount,
                failureCount = failureCount,
                circuitSkipCount = circuitSkipCount,
                failuresByReason = LinkedHashMap(failuresByReason),
                avgLatencyMs = avg,
                p95LatencyMs = p95
            )
        }
    }

    private const val LATENCY_WINDOW = 64
    private const val MAX_ATTEMPTED_CLIENTS = 12
    private const val MAX_REASON_LENGTH = 240
    private val sensitiveUrlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val clientStats = ConcurrentHashMap<String, ClientAccumulator>()
    private val escalationCounter = AtomicLong(0L)
    private val parserDropCounter = AtomicLong(0L)
    private val attemptedLock = Any()
    private val recentAttemptedClients = ArrayList<String>(MAX_ATTEMPTED_CLIENTS)
    private val _lastPlaybackDiagnostic = MutableStateFlow<PlaybackDiagnosticInfo?>(null)
    val lastPlaybackDiagnostic: StateFlow<PlaybackDiagnosticInfo?> = _lastPlaybackDiagnostic.asStateFlow()

    fun recordAttemptedClient(rawClient: String?) {
        if (rawClient.isNullOrBlank()) return
        val label = YonsoundStreamLabels.displayName(rawClient)
        synchronized(attemptedLock) {
            if (label in recentAttemptedClients) return
            if (recentAttemptedClients.size >= MAX_ATTEMPTED_CLIENTS) {
                recentAttemptedClients.removeAt(0)
            }
            recentAttemptedClients.add(label)
        }
    }

    fun snapshotAttemptedClients(): List<String> = synchronized(attemptedLock) {
        recentAttemptedClients.toList()
    }

    fun clearAttemptedClients() = synchronized(attemptedLock) {
        recentAttemptedClients.clear()
    }

    fun recordPlaybackDiagnostic(
        trackId: String?,
        trackTitle: String?,
        reason: String,
        httpStatus: Int? = null,
        attemptedClients: List<String>? = null,
        activeClient: String? = null,
        timestampEpochMs: Long = System.currentTimeMillis()
    ) {
        val sanitizedReason = reason
            .replace(sensitiveUrlRegex, "[url]")
            .trim()
            .ifEmpty { "Pemutaran gagal" }
            .take(MAX_REASON_LENGTH)
        val brandedAttempted = attemptedClients
            ?.filter { it.isNotBlank() }
            ?.map { YonsoundStreamLabels.displayName(it) }
            ?.distinct()
            ?.takeLast(MAX_ATTEMPTED_CLIENTS)
            ?.takeIf { it.isNotEmpty() }
            ?: snapshotAttemptedClients()
        val activeLabel = activeClient
            ?.takeIf { it.isNotBlank() }
            ?.let { YonsoundStreamLabels.displayName(it) }
        _lastPlaybackDiagnostic.value = PlaybackDiagnosticInfo(
            trackId = trackId?.takeIf { it.isNotBlank() },
            trackTitle = trackTitle?.takeIf { it.isNotBlank() },
            reason = sanitizedReason,
            httpStatus = httpStatus,
            attemptedClients = brandedAttempted,
            activeClientLabel = activeLabel,
            timestampEpochMs = timestampEpochMs
        )
    }

    fun recordSuccess(client: String, latencyMs: Long) {
        if (client.isBlank()) return
        clientStats.computeIfAbsent(client) { ClientAccumulator() }.recordSuccess(latencyMs)
    }

    fun recordCircuitSkip(client: String) {
        if (client.isBlank()) return
        clientStats.computeIfAbsent(client) { ClientAccumulator() }.recordCircuitSkip()
    }

    fun recordEscalation() {
        escalationCounter.incrementAndGet()
    }

    fun recordParserDrop() {
        parserDropCounter.incrementAndGet()
    }

    fun snapshotMetrics(): EngineMetricsSnapshot = EngineMetricsSnapshot(
        clients = clientStats.entries.associate { (k, v) -> k to v.snapshot(k) },
        escalationCount = escalationCounter.get(),
        parserDropCount = parserDropCounter.get()
    )

    fun resetMetrics() {
        clientStats.clear()
        escalationCounter.set(0L)
        parserDropCounter.set(0L)
        clearAttemptedClients()
        _lastPlaybackDiagnostic.value = null
    }

    fun failure(
        operation: DiagnosticOperation,
        error: Throwable,
        client: String? = null,
        identityStage: IdentityStage = stage,
        httpStatus: Int? = (error as? YonsoundHttpException)?.code
    ) {
        if (error is CancellationException) return
        if (error is StreamOfflineException) {
            // Jangan kotori metrik kegagalan klien / circuit breaker saat perangkat sedang offline.
            report(operation, DiagnosticReason.OFFLINE, client, identityStage, httpStatus)
            return
        }
        val reason = when {
            error is StreamRateLimitedException || error is StreamSignInRequiredException ->
                DiagnosticReason.VERIFICATION_REQUIRED
            httpStatus != null -> DiagnosticReason.HTTP_ERROR
            error is SocketTimeoutException -> DiagnosticReason.TIMEOUT
            error is StreamUnavailableException -> DiagnosticReason.NO_PLAYABLE_AUDIO
            error is PlayerScriptException || error is JSONException -> DiagnosticReason.INVALID_RESPONSE
            error is IOException -> DiagnosticReason.IO_ERROR
            else -> DiagnosticReason.OTHER
        }
        client?.takeIf { it.isNotBlank() }?.let {
            clientStats.computeIfAbsent(it) { ClientAccumulator() }.recordFailure(reason)
            if (operation == DiagnosticOperation.RESOLVE_AUDIO || operation == DiagnosticOperation.OPEN_STREAM) {
                recordAttemptedClient(it)
            }
        }
        report(operation, reason, client, identityStage, httpStatus)
    }

    /** HTTP 429 berarti layanan meminta verifikasi / membatasi permintaan. */
    fun checkHttp(response: Response) {
        if (response.code == 429) {
            throw StreamRateLimitedException("Rate limited (HTTP 429)", response.request.url.toString())
        }
    }

    /** Memetakan playabilityStatus dari respons /player. */
    fun checkPlayability(playerResponse: JSONObject) {
        val playability = playerResponse.optJSONObject("playabilityStatus") ?: return
        val status = playability.optString("status")
        if (status.isEmpty() || status.equals("OK", ignoreCase = true)) return

        val reason = playability.optString("reason").ifEmpty {
            playability.optJSONArray("messages")?.optString(0).orEmpty()
        }
        val message = "$status: $reason"
        if (status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
            reason.contains("not a bot", ignoreCase = true)
        ) {
            throw StreamSignInRequiredException(message)
        }
        throw StreamUnavailableException(message)
    }

    fun report(
        operation: DiagnosticOperation,
        reason: DiagnosticReason,
        client: String? = null,
        identityStage: IdentityStage = stage,
        httpStatus: Int? = null
    ) {
        val output = logger ?: return
        runCatching { output(EngineDiagnostic(operation, reason, identityStage, client, httpStatus)) }
    }
}
