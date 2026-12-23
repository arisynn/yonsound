package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.core.StreamOfflineException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.ClientProfileConfigs
import java.net.SocketTimeoutException

/**
 * Rantai sumber resolusi audio (Fase 3):
 *   1. Primer (klien streaming utama YonSound — dapat dimatikan lewat kill-switch [YouTubeClientConfig.primarySourceEnabled])
 *   2. Sekunder (opsional: instance Piped/Invidious yang dikonfigurasi pengguna)
 *   3. Lokal (cadangan terakhir: file lokal di perangkat bila tersedia)
 */
internal class StreamSourceChain(
    private val secondarySources: List<StreamSource> = emptyList(),
    private val localFallback: StreamSource? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val primaryCircuit: ClientCircuitBreaker = ClientCircuitBreaker(
        failureThreshold = 4,
        openDurationMs = 45_000L,
        clockMs = clockMs
    )
) {
    fun resolveStream(
        trackId: String,
        quality: AudioQuality,
        deadlineMs: Long,
        config: YouTubeClientConfig,
        primaryAttempt: () -> ResolvedStream
    ): ResolvedStream {
        var primaryError: Throwable? = null

        // 0. Prioritas utama: berkas unduhan offline internal (0 kuota & jalan saat Mode Pesawat)
        (localFallback as? LocalFallbackStreamSource)
            ?.takeIf { it.isEnabled(config) }
            ?.let { local ->
                runCatching { local.resolveOfflineDownload(trackId) }.getOrNull()?.let { return it }
            }

        // 1. Sumber primer (patuhi kill-switch & circuit breaker)
        if (config.primarySourceEnabled && clockMs() < deadlineMs) {
            if (primaryCircuit.allowAttempt(PRIMARY_SOURCE_ID)) {
                try {
                    val resolved = primaryAttempt()
                    primaryCircuit.recordSuccess(PRIMARY_SOURCE_ID)
                    return resolved
                } catch (error: Throwable) {
                    primaryCircuit.rethrowCancellation(PRIMARY_SOURCE_ID, error)
                    primaryError = error
                    if (error is StreamOfflineException) {
                        primaryCircuit.releaseProbe(PRIMARY_SOURCE_ID)
                    } else if (error !is StreamUnavailableException || error is com.yonsound.engine.core.StreamSignInRequiredException) {
                        primaryCircuit.recordFailure(PRIMARY_SOURCE_ID)
                    } else {
                        primaryCircuit.releaseProbe(PRIMARY_SOURCE_ID)
                    }
                }
            } else {
                YonsoundDiagnostics.recordCircuitSkip(PRIMARY_SOURCE_ID)
            }
        }

        // 2. Sumber sekunder (mis. instance Piped/Invidious milik sendiri) — lewati bila offline
        if (primaryError !is StreamOfflineException) {
            for (source in secondarySources) {
                if (clockMs() >= deadlineMs) break
                if (!source.isEnabled(config)) continue
                val resolved = runCatching {
                    source.resolveStream(trackId, quality, deadlineMs, config)
                }.getOrNull()
                if (resolved != null) return resolved
            }
        }

        // 3. Cadangan terakhir: file lokal di perangkat (tetap dicek walau jaringan gagal/deadline habis)
        localFallback?.takeIf { it.isEnabled(config) }?.let { local ->
            val resolved = runCatching {
                local.resolveStream(trackId, quality, Long.MAX_VALUE, config)
            }.getOrNull()
            if (resolved != null) return resolved
        }

        if (primaryError != null) throw primaryError
        if (clockMs() >= deadlineMs) throw SocketTimeoutException("Stream resolution deadline exceeded")
        throw StreamUnavailableException("No enabled stream source could resolve audio")
    }

    fun invalidate(quality: AudioQuality, expired: ResolvedStream) {
        secondarySources.forEach { it.invalidate(quality, expired) }
        localFallback?.invalidate(quality, expired)
    }

    fun reset() {
        primaryCircuit.reset()
        secondarySources.forEach { (it as? SecondaryInstanceStreamSource)?.reset() }
    }

    fun healthSnapshot(config: YouTubeClientConfig = ClientProfileConfigs.current): List<StreamSourceHealth> {
        val (pOk, pFail) = primaryCircuit.totals(PRIMARY_SOURCE_ID)
        val primary = StreamSourceHealth(
            sourceId = PRIMARY_SOURCE_ID,
            enabled = config.primarySourceEnabled,
            circuitOpen = primaryCircuit.isOpen(PRIMARY_SOURCE_ID),
            consecutiveFailures = primaryCircuit.consecutiveFailures(PRIMARY_SOURCE_ID),
            successCount = pOk,
            failureCount = pFail
        )
        return buildList {
            add(primary)
            secondarySources.forEach { add(it.health(config)) }
            localFallback?.let { add(it.health(config)) }
        }
    }

    companion object {
        const val PRIMARY_SOURCE_ID = "PRIMARY_STREAM"
    }
}
