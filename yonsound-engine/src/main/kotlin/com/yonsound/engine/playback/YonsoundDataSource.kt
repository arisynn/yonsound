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
    private val streamingSource: DataSource
) : DataSource {
    private var activeSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        localSource.addTransferListener(transferListener)
        streamingSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme?.lowercase()
        if (scheme == "content" || scheme == "file") {
            activeSource = localSource
            return localSource.open(dataSpec)
        }
        if (scheme == YonsoundSourceBridge.SCHEME && dataSpec.uri.host == YonsoundSourceBridge.HOST_TRACK) {
            val trackId = dataSpec.uri.lastPathSegment
            val offlineUri = trackId?.let { YonsoundSourceBridge.resolveOfflineDownloadUri(it) }
            if (offlineUri != null) {
                activeSource = localSource
                return localSource.open(dataSpec.withUri(Uri.parse(offlineUri)))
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

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val trackId = uri.lastPathSegment?.takeIf {
            uri.scheme == YonsoundSourceBridge.SCHEME && uri.host == YonsoundSourceBridge.HOST_TRACK &&
                uri.pathSegments.size == 1 && YonsoundSourceBridge.isTrackId(it)
        } ?: throw TerminalStreamException("Invalid media URI")
        if (trackId != currentTrackId) {
            currentTrackId = trackId
            currentQuality = YonsoundSourceBridge.getQuality()
        }
        val quality = currentQuality
        val stream = resolve(trackId, quality)
        return try {
            openStream(dataSpec, stream)
        } catch (error: HttpDataSource.InvalidResponseCodeException) {
            if (error.responseCode != 403 && error.responseCode != 410) throw error
            upstream.close()
            invalidateStream(quality, stream)
            openStream(dataSpec, resolve(trackId, quality))
        }
    }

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
                httpStatus = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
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
        const val INTERACTIVE_RESOLVE_TIMEOUT_MS = 10_000L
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
