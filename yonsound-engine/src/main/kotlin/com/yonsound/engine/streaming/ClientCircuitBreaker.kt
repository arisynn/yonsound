package com.yonsound.engine.streaming

/**
 * Circuit breaker per klien/sumber (Fase 1).
 *
 * State machine:
 * - CLOSED: semua panggilan diizinkan; [failureThreshold] kegagalan berturut-turut membuka circuit.
 * - OPEN: panggilan di-skip selama [openDurationMs].
 * - HALF_OPEN: setelah [openDurationMs], 1 panggilan percobaan diizinkan; bila sukses kembali
 *   CLOSED, bila gagal kembali OPEN.
 */
internal class ClientCircuitBreaker(
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val openDurationMs: Long = DEFAULT_OPEN_DURATION_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private enum class State { CLOSED, OPEN, HALF_OPEN }

    private class Entry {
        var state = State.CLOSED
        var consecutiveFailures = 0
        var openedAtMs = 0L
        var halfOpenProbeInFlight = false
        var totalSuccesses = 0L
        var totalFailures = 0L
    }

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()

    fun allowAttempt(key: String): Boolean = synchronized(lock) {
        val entry = entries[key] ?: return true
        val now = clockMs()
        when (entry.state) {
            State.CLOSED -> true
            State.OPEN -> {
                if (now - entry.openedAtMs >= openDurationMs) {
                    entry.state = State.HALF_OPEN
                    entry.halfOpenProbeInFlight = true
                    true
                } else {
                    false
                }
            }
            State.HALF_OPEN -> {
                if (!entry.halfOpenProbeInFlight) {
                    entry.halfOpenProbeInFlight = true
                    true
                } else {
                    false
                }
            }
        }
    }

    /** A cancelled prefetch is not evidence about the provider. Free its probe for real playback. */
    fun rethrowCancellation(key: String, error: Throwable) {
        if (error is InterruptedException || error is java.util.concurrent.CancellationException ||
            Thread.currentThread().isInterrupted
        ) {
            synchronized(lock) { entries[key]?.halfOpenProbeInFlight = false }
            if (error is InterruptedException || error is java.util.concurrent.CancellationException) throw error
            throw InterruptedException("Stream lookup interrupted").apply { initCause(error) }
        }
    }

    /** Release an inconclusive HALF_OPEN probe (e.g. single-track unavailable) without locking the circuit forever. */
    fun releaseProbe(key: String) = synchronized(lock) {
        val entry = entries[key] ?: return@synchronized
        if (entry.state == State.HALF_OPEN) {
            entry.halfOpenProbeInFlight = false
        }
    }

    fun recordSuccess(key: String) = synchronized(lock) {
        val entry = entries.getOrPut(key) { Entry() }
        entry.state = State.CLOSED
        entry.consecutiveFailures = 0
        entry.halfOpenProbeInFlight = false
        entry.totalSuccesses++
    }

    fun recordFailure(key: String) = synchronized(lock) {
        val entry = entries.getOrPut(key) { Entry() }
        entry.consecutiveFailures++
        entry.totalFailures++
        if (entry.state == State.HALF_OPEN || entry.consecutiveFailures >= failureThreshold) {
            entry.state = State.OPEN
            entry.openedAtMs = clockMs()
            entry.halfOpenProbeInFlight = false
        }
    }

    fun isOpen(key: String): Boolean = synchronized(lock) {
        val entry = entries[key] ?: return false
        entry.state == State.OPEN && clockMs() - entry.openedAtMs < openDurationMs
    }

    fun consecutiveFailures(key: String): Int = synchronized(lock) {
        entries[key]?.consecutiveFailures ?: 0
    }

    fun totals(key: String): Pair<Long, Long> = synchronized(lock) {
        val entry = entries[key]
        if (entry == null) 0L to 0L else entry.totalSuccesses to entry.totalFailures
    }

    fun reset(key: String? = null) = synchronized(lock) {
        if (key == null) entries.clear() else entries.remove(key)
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 3
        const val DEFAULT_OPEN_DURATION_MS = 60_000L
    }
}
