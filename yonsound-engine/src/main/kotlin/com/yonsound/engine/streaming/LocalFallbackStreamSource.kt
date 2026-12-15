package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.core.YonsoundDiagnostics
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Resolusi audio lokal di perangkat (`content://` atau `file://`) (Fase 3 + Offline Download A.3).
 *
 * Mendukung dua peran:
 * 1. Prioritas utama sebelum jaringan via [resolveOfflineDownload] untuk berkas unduhan internal (`filesDir/downloads/`).
 * 2. Cadangan terakhir via [resolveStream] bila jaringan gagal tetapi lagu tersedia di pustaka lokal.
 */
internal class LocalFallbackStreamSource(
    private val localUriProvider: (trackId: String) -> String?,
    private val offlineDownloadProvider: (trackId: String) -> OfflineDownloadEntry?
) : StreamSource {

    constructor(localUriProvider: (trackId: String) -> String?) : this(
        localUriProvider = localUriProvider,
        offlineDownloadProvider = { null }
    )

    override val id: String = SOURCE_ID

    private val successes = AtomicLong(0L)

    override fun isEnabled(config: YouTubeClientConfig): Boolean = true

    /**
     * Checks whether [trackId] has a completed, non-empty internal offline download file on disk.
     * Invoked BEFORE network streaming so downloaded tracks use 0 mobile data and work in Airplane Mode.
     */
    fun resolveOfflineDownload(trackId: String): ResolvedStream? {
        val entry = runCatching { offlineDownloadProvider(trackId) }.getOrNull() ?: return null
        if (entry.status != OfflineDownloadStatus.COMPLETED) return null
        val path = entry.filePath.trim()
        if (path.isEmpty()) return null
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        successes.incrementAndGet()
        YonsoundDiagnostics.recordSuccess(OFFLINE_DOWNLOAD_SOURCE_ID, 0L)
        return ResolvedStream(
            trackId = trackId,
            url = file.toURI().toString(),
            mimeType = entry.mimeType.ifBlank { "audio/*" },
            bitrateKbps = entry.bitrateKbps ?: 0,
            expiresAtEpochMs = Long.MAX_VALUE,
            sourceClient = OFFLINE_DOWNLOAD_SOURCE_ID
        )
    }

    override fun resolveStream(
        trackId: String,
        quality: AudioQuality,
        deadlineMs: Long,
        config: YouTubeClientConfig
    ): ResolvedStream? {
        resolveOfflineDownload(trackId)?.let { return it }
        val uri = runCatching { localUriProvider(trackId) }.getOrNull()?.trim() ?: return null
        if (!uri.startsWith("content://") && !uri.startsWith("file://")) return null
        successes.incrementAndGet()
        YonsoundDiagnostics.recordSuccess(id, 0L)
        return ResolvedStream(
            trackId = trackId,
            url = uri,
            mimeType = "audio/*",
            bitrateKbps = 0,
            expiresAtEpochMs = Long.MAX_VALUE,
            sourceClient = SOURCE_ID
        )
    }

    override fun health(config: YouTubeClientConfig): StreamSourceHealth =
        StreamSourceHealth(
            sourceId = id,
            enabled = true,
            circuitOpen = false,
            consecutiveFailures = 0,
            successCount = successes.get(),
            failureCount = 0L
        )

    companion object {
        const val SOURCE_ID = "LOCAL_FALLBACK"
        const val OFFLINE_DOWNLOAD_SOURCE_ID = "OFFLINE_DOWNLOAD"
    }
}
