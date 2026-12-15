package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.network.ClientProfileConfigs

/**
 * Kontrak sumber resolusi stream audio milik YonSound (Fase 3).
 *
 * Setiap sumber (primer, sekunder self-hosted Piped/Invidious, atau cadangan lokal) memakai
 * interface yang sama sehingga [StreamSourceChain] dapat mengatur urutan, batas waktu,
 * kill-switch, dan circuit breaker secara seragam.
 */
internal interface StreamSource {
    val id: String

    fun isEnabled(config: YouTubeClientConfig): Boolean

    fun resolveStream(
        trackId: String,
        quality: AudioQuality,
        deadlineMs: Long,
        config: YouTubeClientConfig
    ): ResolvedStream?

    fun invalidate(quality: AudioQuality, expired: ResolvedStream) = Unit

    fun health(config: YouTubeClientConfig = ClientProfileConfigs.current): StreamSourceHealth
}
