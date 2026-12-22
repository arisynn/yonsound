package com.yonsound.engine.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.IdentityCallFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException

/**
 * Media3 data-source layer for YonSound background playback.
 *
 * Contains:
 * - [HybridLocalBypassDataSource]: routes `content://`, `file://`, and offline downloads locally.
 * - [YonsoundDataSource]: resolves `yonsound://track/<id>` streams via [YonsoundSourceBridge] with 403/410 retry.
 * - [YonsoundLoadErrorPolicy]: disables futile retries on terminal stream/HTTP 4xx errors.
 *
 * Invariant: [YonsoundDataSource] constructor signature and package are directly used by `EngineIntegrationTest`.
 */
@OptIn(UnstableApi::class)
internal class HybridLocalBypassDataSource(
    private val localSource: DataSource,
    private val streamingSource: DataSource,
    private val cachedStreamingSource: DataSource? = null
) : DataSource {
    private var activeSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        localSource.addTransferListener(transferListener)
        streamingSource.addTransferListener(transferListener)
        cachedStreamingSource?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme?.lowercase()
        if (scheme == "content" || scheme == "file") {
            activeSource = localSource
            return localSource.open(dataSpec)
        }
        val trackId = if (scheme == YonsoundSourceBridge.SCHEME && dataSpec.uri.host == YonsoundSourceBridge.HOST_TRACK) {
            dataSpec.uri.lastPathSegment
        } else {
            null
        }
        if (trackId != null) {
            val offlineUri = YonsoundSourceBridge.resolveOfflineDownloadUri(trackId)
            if (offlineUri != null) {
                try {
                    activeSource = localSource
                    return localSource.open(dataSpec.withUri(Uri.parse(offlineUri)))
                } catch (_: IOException) {
                    runCatching { localSource.close() }
                    activeSource = null
                }
            }
            if (cachedStreamingSource != null && YonsoundAudioCache.isCachingEnabled()) {
                activeSource = cachedStreamingSource
                val cacheKey = YonsoundAudioCache.cacheKey(trackId, YonsoundSourceBridge.getQuality())
                return cachedStreamingSource.open(dataSpec.buildUpon().setKey(cacheKey).build())
            }
        }
        activeSource = streamingSource
        return streamingSource.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val active = activeSource ?: return C.RESULT_END_OF_INPUT
        return active.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeSource?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            activeSource?.close()
        } finally {
            activeSource = null
        }
    }
}

@OptIn(UnstableApi::class)
internal class YonsoundDataSource(
    private val upstream: DataSource,
    private val resolveStream: suspend (String, AudioQuality) -> ResolvedStream =
        { id, quality -> YonsoundSourceBridge.provider.resolveStream(id, quality) },
    private val invalidateStream: (AudioQuality, ResolvedStream) -> Unit =
        { quality, expired -> YonsoundSourceBridge.provider.invalidate(quality, expired) }
) : DataSource by upstream {
    private var currentTrackId: String? = null
    private var currentQuality = AudioQuality.HIGH
    private var activeDataSpec: DataSpec? = null
    private var activeStream: ResolvedStream? = null
    private var bytesRead: Long = 0L
    private var remainingExpiredRetries: Int = MAX_EXPIRED_URL_RETRIES
    private val attemptedRawClients = LinkedHashSet<String>()

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val trackId = uri.lastPathSegment?.takeIf {
            uri.scheme == YonsoundSourceBridge.SCHEME && uri.host == YonsoundSourceBridge.HOST_TRACK &&
                uri.pathSegments.size == 1 && YonsoundSourceBridge.isTrackId(it)
        } ?: throw TerminalStreamException("Invalid media URI")
        if (trackId != currentTrackId) {
            currentTrackId = trackId
            currentQuality = YonsoundSourceBridge.getQuality()
            attemptedRawClients.clear()
            YonsoundDiagnostics.clearAttemptedClients()
        }
        bytesRead = 0L
        activeDataSpec = dataSpec
        activeStream = null
        remainingExpiredRetries = MAX_EXPIRED_URL_RETRIES
        return openWithFallback(dataSpec, trackId, currentQuality)
    }

    private fun openWithFallback(dataSpec: DataSpec, trackId: String, quality: AudioQuality): Long {
        while (true) {
            val stream = resolve(trackId, quality)
            recordAttempt(stream.sourceClient)
            try {
                val length = openStream(dataSpec, stream)
                activeStream = stream
                activeDataSpec = dataSpec
                return length
            } catch (error: IOException) {
                val httpStatus = findInvalidResponseCode(error)?.responseCode
                if (httpStatus != null && isRecoverableHttpStatus(httpStatus) && remainingExpiredRetries > 0) {
                    remainingExpiredRetries--
                    runCatching { upstream.close() }
                    invalidateStream(quality, stream)
                    continue
                }
                YonsoundDiagnostics.recordPlaybackDiagnostic(
                    trackId = trackId,
                    trackTitle = null,
                    reason = httpStatus?.let { "HTTP $it" } ?: error.javaClass.simpleName,
                    httpStatus = httpStatus,
                    attemptedClients = attemptedRawClients.toList(),
                    activeClient = stream.sourceClient
                )
                throw error
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        while (true) {
            try {
                val count = upstream.read(buffer, offset, length)
                if (count > 0) bytesRead += count
                return count
            } catch (error: IOException) {
                val httpStatus = findInvalidResponseCode(error)?.responseCode
                val spec = activeDataSpec
                val failed = activeStream
                val trackId = currentTrackId
                if (httpStatus == null || !isRecoverableHttpStatus(httpStatus) ||
                    remainingExpiredRetries <= 0 || spec == null || failed == null || trackId == null
                ) {
                    if (trackId != null) {
                        YonsoundDiagnostics.recordPlaybackDiagnostic(
                            trackId = trackId,
                            trackTitle = null,
                            reason = httpStatus?.let { "HTTP $it" } ?: error.javaClass.simpleName,
                            httpStatus = httpStatus,
                            attemptedClients = attemptedRawClients.toList(),
                            activeClient = failed?.sourceClient
                        )
                    }
                    throw error
                }
                val nextPosition = spec.position + bytesRead
                val nextLength = if (spec.length != C.LENGTH_UNSET.toLong()) {
                    (spec.length - bytesRead).coerceAtLeast(0L)
                } else {
                    C.LENGTH_UNSET.toLong()
                }
                if (nextLength == 0L) return C.RESULT_END_OF_INPUT
                remainingExpiredRetries--
                runCatching { upstream.close() }
                invalidateStream(currentQuality, failed)
                val resumedSpec = spec.buildUpon()
                    .setPosition(nextPosition)
                    .setLength(nextLength)
                    .build()
                bytesRead = 0L
                activeDataSpec = resumedSpec
                openWithFallback(resumedSpec, trackId, currentQuality)
            }
        }
    }

    override fun close() {
        try {
            upstream.close()
        } finally {
            activeDataSpec = null
            activeStream = null
            bytesRead = 0L
        }
    }

    private fun recordAttempt(rawClient: String) {
        if (rawClient.isBlank()) return
        if (attemptedRawClients.size >= MAX_ATTEMPTED_CLIENTS) {
            val first = attemptedRawClients.iterator()
            if (first.hasNext()) {
                first.next()
                first.remove()
            }
        }
        attemptedRawClients.add(rawClient)
        YonsoundDiagnostics.recordAttemptedClient(rawClient)
    }

    private fun isRecoverableHttpStatus(code: Int): Boolean = code == 403 || code == 410

    private fun findInvalidResponseCode(error: Throwable): HttpDataSource.InvalidResponseCodeException? =
        generateSequence(error) { it.cause }
            .take(6)
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()

    private fun openStream(dataSpec: DataSpec, stream: ResolvedStream): Long {
        // Penanda internal agar IdentityCallFactory mengirim lewat proxy yang sama dengan saat resolve.
        val headers = stream.identityId
            ?.let { stream.requestHeaders + (IdentityCallFactory.IDENTITY_HEADER to it) }
            ?: stream.requestHeaders
        val targetSpec = if (headers.isEmpty()) {
            dataSpec.withUri(Uri.parse(stream.url))
        } else {
            dataSpec.buildUpon()
                .setUri(Uri.parse(stream.url))
                .setHttpRequestHeaders(dataSpec.httpRequestHeaders + headers)
                .build()
        }
        return try {
            upstream.open(targetSpec).also { YonsoundSourceBridge.notifyStreamOpened(stream) }
        } catch (error: IOException) {
            YonsoundDiagnostics.failure(
                DiagnosticOperation.OPEN_STREAM,
                error,
                stream.sourceClient,
                httpStatus = findInvalidResponseCode(error)?.responseCode
            )
            throw error
        }
    }

    private fun resolve(trackId: String, quality: AudioQuality): ResolvedStream {
        YonsoundSourceBridge.notifyResolving(true)
        try {
            // F12: jalankan pada Dispatchers.IO dengan timeout eksplisit agar thread loader Media3 tidak tertahan tanpa batas.
            val stream = runBlocking(Dispatchers.IO) {
                withTimeout(INTERACTIVE_RESOLVE_TIMEOUT_MS) {
                    resolveStream(trackId, quality)
                }
            }
            YonsoundSourceBridge.notifyResolved(trackId, stream.bitrateKbps)
            return stream
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Audio stream resolution interrupted", error)
        } catch (error: TimeoutCancellationException) {
            throw IOException("Audio stream resolution timed out", error)
        } catch (error: StreamSignInRequiredException) {
            YonsoundSourceBridge.verificationPending = true
            throw TerminalStreamException("Source requires verification", error)
        } catch (error: StreamRateLimitedException) {
            throw TerminalStreamException("Source is rate limited", error)
        } catch (error: StreamUnavailableException) {
            throw TerminalStreamException("Track unavailable", error)
        } catch (error: Exception) {
            throw IOException("Could not resolve audio stream", error)
        } finally {
            YonsoundSourceBridge.notifyResolving(false)
        }
    }

    private companion object {
        const val INTERACTIVE_RESOLVE_TIMEOUT_MS = 15_000L
        const val MAX_EXPIRED_URL_RETRIES = 2
        const val MAX_ATTEMPTED_CLIENTS = 12
    }
}

internal class TerminalStreamException(message: String, cause: Throwable? = null) : IOException(message, cause)

@OptIn(UnstableApi::class)
internal class YonsoundLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(2) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (loadErrorInfo.errorCount > 2 || error is TerminalStreamException) return C.TIME_UNSET
        if (error is HttpDataSource.InvalidResponseCodeException &&
            error.responseCode in 400..499 && error.responseCode != 408
        ) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
