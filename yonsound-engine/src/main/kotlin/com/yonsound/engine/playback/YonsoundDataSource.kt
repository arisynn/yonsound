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
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.SabrStreamDescriptor
import com.yonsound.engine.core.StreamOfflineException
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.IdentityCallFactory
import com.yonsound.engine.sabr.SabrAudioDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
                } catch (_: SecurityException) {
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

internal data class StreamFormatFingerprint(
    val containerMime: String,
    val itag: String?,
    val isSabr: Boolean
) {
    companion object {
        private val itagRegex = Regex("""(?:[?&]|%3F|%26)itag(?:=|%3D)(\d+)""", RegexOption.IGNORE_CASE)

        fun from(stream: ResolvedStream): StreamFormatFingerprint {
            val container = stream.mimeType.substringBefore(';').trim().lowercase()
            val itag = stream.sabrDescriptor?.preferredItag?.toString()
                ?: itagRegex.find(stream.url)?.groupValues?.getOrNull(1)
            return StreamFormatFingerprint(
                containerMime = container,
                itag = itag,
                isSabr = stream.sabrDescriptor != null
            )
        }
    }
}

@OptIn(UnstableApi::class)
internal class YonsoundDataSource(
    private val upstream: DataSource,
    private val resolveStream: suspend (String, AudioQuality) -> ResolvedStream =
        { id, quality -> YonsoundSourceBridge.provider.resolveStream(id, quality) },
    private val invalidateStream: (AudioQuality, ResolvedStream) -> Unit =
        { quality, expired -> YonsoundSourceBridge.provider.invalidate(quality, expired) },
    private val sabrDataSourceFactory: (
        descriptor: SabrStreamDescriptor,
        onProtectionStatus: (Int) -> Unit,
        onSabrError: (Throwable) -> Unit
    ) -> DataSource = { descriptor, onProtectionStatus, onSabrError ->
        val routedClient = descriptor.identityId
            ?.let { YonsoundSourceBridge.identities.clientForId(it) }
            ?: YonsoundHttp.defaultClient()
        SabrAudioDataSource(
            descriptor = descriptor,
            okHttpClient = routedClient,
            poTokenProvider = YonsoundSourceBridge::getPoTokenProvider,
            visitorDataProvider = YonsoundSourceBridge::resolveVisitorData,
            onProtectionStatus = onProtectionStatus,
            onSabrError = onSabrError
        )
    },
    private val onSabrProtectionRequired: (trackId: String, sourceClient: String) -> Unit =
        YonsoundSourceBridge::markSabrProtectionRequired
) : DataSource {
    private val transferListeners = mutableListOf<TransferListener>()
    private var activeDelegate: DataSource = upstream
    private var currentTrackId: String? = null
    private var currentQuality = AudioQuality.HIGH
    private var activeDataSpec: DataSpec? = null
    private var activeStream: ResolvedStream? = null
    private var activeStreamFingerprint: StreamFormatFingerprint? = null
    private var bytesRead: Long = 0L
    private var remainingExpiredRetries: Int = MAX_EXPIRED_URL_RETRIES
    private val attemptedRawClients = LinkedHashSet<String>()
    private val sabrProtectionRequired = AtomicBoolean(false)
    private val lastSabrError = AtomicReference<Throwable?>(null)
    private var poToken403Encountered: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners += transferListener
        upstream.addTransferListener(transferListener)
        if (activeDelegate !== upstream) {
            activeDelegate.addTransferListener(transferListener)
        }
    }

    override fun getUri(): Uri? = activeDelegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = activeDelegate.responseHeaders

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
        poToken403Encountered = false
        bytesRead = 0L
        activeDataSpec = dataSpec
        activeStream = null
        activeStreamFingerprint = null
        sabrProtectionRequired.set(false)
        lastSabrError.set(null)
        remainingExpiredRetries = MAX_EXPIRED_URL_RETRIES
        return openWithFallback(dataSpec, trackId, currentQuality, expectedFingerprint = null)
    }

    private fun openWithFallback(
        dataSpec: DataSpec,
        trackId: String,
        quality: AudioQuality,
        expectedFingerprint: StreamFormatFingerprint?
    ): Long {
        if (!YonsoundSourceBridge.isNetworkAvailable()) {
            YonsoundSourceBridge.offlineErrorPending = true
            throw TerminalStreamException(
                message = "Device is offline",
                cause = StreamOfflineException(),
                trackId = trackId,
                isOffline = true
            )
        }
        val deadlineMs = System.currentTimeMillis() + TOTAL_OPEN_DEADLINE_MS
        while (true) {
            val remainingDeadlineMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1_500L)
            val stream = resolve(trackId, quality, timeoutMs = minOf(INTERACTIVE_RESOLVE_TIMEOUT_MS, remainingDeadlineMs))
            recordAttempt(stream.sourceClient)
            val fingerprint = StreamFormatFingerprint.from(stream)
            if (expectedFingerprint != null && dataSpec.position > 0L && fingerprint != expectedFingerprint) {
                throw StreamContainerMismatchException(
                    "Mid-stream recovery switched format from $expectedFingerprint to $fingerprint"
                )
            }
            sabrProtectionRequired.set(false)
            lastSabrError.set(null)
            try {
                val length = openStream(dataSpec, stream, trackId)
                activeStream = stream
                activeStreamFingerprint = fingerprint
                activeDataSpec = dataSpec
                return length
            } catch (error: IOException) {
                if (isOfflineNetworkError(error)) {
                    YonsoundSourceBridge.offlineErrorPending = true
                    throw TerminalStreamException(
                        message = "Device is offline",
                        cause = StreamOfflineException(cause = error),
                        trackId = trackId,
                        isOffline = true
                    )
                }
                val httpStatus = findInvalidResponseCode(error)?.responseCode
                val isPoToken403 = isPoToken403Signal(httpStatus, bytesRead = 0L)
                val isSabrSps3 = error is SabrProtectionRequiredException || sabrProtectionRequired.get()
                if (isPoToken403) {
                    poToken403Encountered = true
                    reportPoToken403(stream.sourceClient, bytesRead = 0L)
                }
                val isSabrFailure = stream.sabrDescriptor != null
                val withinDeadline = System.currentTimeMillis() < deadlineMs
                if (withinDeadline &&
                    (isSabrSps3 || isSabrFailure || (httpStatus != null && isRecoverableHttpStatus(httpStatus))) &&
                    remainingExpiredRetries > 0
                ) {
                    remainingExpiredRetries--
                    closeActiveDelegate()
                    invalidateStream(quality, stream)
                    continue
                }
                val reason = when {
                    isSabrSps3 -> "SABR_SPS_3"
                    isPoToken403 -> "PO_TOKEN_403 (HTTP 403)"
                    httpStatus != null -> "HTTP $httpStatus"
                    else -> error.javaClass.simpleName
                }
                YonsoundDiagnostics.recordPlaybackDiagnostic(
                    trackId = trackId,
                    trackTitle = null,
                    reason = reason,
                    httpStatus = httpStatus,
                    attemptedClients = attemptedRawClients.toList(),
                    activeClient = stream.sourceClient
                )
                if (isSabrSps3 || poToken403Encountered) {
                    YonsoundSourceBridge.verificationPending = true
                    YonsoundSourceBridge.verificationReason = reason
                    throw TerminalStreamException(
                        message = "Verification required ($reason)",
                        cause = error,
                        trackId = trackId,
                        verificationRequired = true,
                        verificationReason = reason
                    )
                }
                throw error
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        while (true) {
            try {
                val count = activeDelegate.read(buffer, offset, length)
                if (sabrProtectionRequired.get()) {
                    throw SabrProtectionRequiredException("SABR stream protection status 3 (PO-Token required)")
                }
                if (count > 0) bytesRead += count
                return count
            } catch (error: IOException) {
                val safeTrackId = currentTrackId
                if (isOfflineNetworkError(error)) {
                    YonsoundSourceBridge.offlineErrorPending = true
                    throw TerminalStreamException(
                        message = "Device is offline",
                        cause = StreamOfflineException(cause = error),
                        trackId = safeTrackId,
                        isOffline = true
                    )
                }
                val httpStatus = findInvalidResponseCode(error)?.responseCode
                val safeSpec = activeDataSpec
                val safeFailed = activeStream
                val isPoToken403 = isPoToken403Signal(httpStatus, bytesRead)
                val isSabrSps3 = error is SabrProtectionRequiredException || sabrProtectionRequired.get()
                if (isPoToken403 && safeFailed != null) {
                    poToken403Encountered = true
                    reportPoToken403(safeFailed.sourceClient, bytesRead)
                }
                val canRecover = (isSabrSps3 || (safeFailed?.sabrDescriptor != null) ||
                    (httpStatus != null && isRecoverableHttpStatus(httpStatus))) &&
                    remainingExpiredRetries > 0
                if (!canRecover || safeSpec == null || safeFailed == null || safeTrackId == null) {
                    val reason = when {
                        isSabrSps3 -> "SABR_SPS_3"
                        isPoToken403 -> "PO_TOKEN_403 (HTTP 403)"
                        httpStatus != null -> "HTTP $httpStatus"
                        else -> error.javaClass.simpleName
                    }
                    if (safeTrackId != null) {
                        YonsoundDiagnostics.recordPlaybackDiagnostic(
                            trackId = safeTrackId,
                            trackTitle = null,
                            reason = reason,
                            httpStatus = httpStatus,
                            attemptedClients = attemptedRawClients.toList(),
                            activeClient = safeFailed?.sourceClient
                        )
                    }
                    if (isSabrSps3 || poToken403Encountered) {
                        YonsoundSourceBridge.verificationPending = true
                        YonsoundSourceBridge.verificationReason = reason
                        throw TerminalStreamException(
                            message = "Verification required ($reason)",
                            cause = error,
                            trackId = safeTrackId,
                            verificationRequired = true,
                            verificationReason = reason
                        )
                    }
                    throw error
                }
                val nextPosition = safeSpec.position + bytesRead
                val nextLength = if (safeSpec.length != C.LENGTH_UNSET.toLong()) {
                    (safeSpec.length - bytesRead).coerceAtLeast(0L)
                } else {
                    C.LENGTH_UNSET.toLong()
                }
                if (nextLength == 0L) return C.RESULT_END_OF_INPUT
                val expectedFingerprint = activeStreamFingerprint ?: StreamFormatFingerprint.from(safeFailed)
                remainingExpiredRetries--
                closeActiveDelegate()
                invalidateStream(currentQuality, safeFailed)
                val resumedSpec = safeSpec.buildUpon()
                    .setPosition(nextPosition)
                    .setLength(nextLength)
                    .build()
                bytesRead = 0L
                activeDataSpec = resumedSpec
                openWithFallback(resumedSpec, safeTrackId, currentQuality, expectedFingerprint = expectedFingerprint)
            }
        }
    }

    override fun close() {
        try {
            closeActiveDelegate()
        } finally {
            activeDelegate = upstream
            activeDataSpec = null
            activeStream = null
            activeStreamFingerprint = null
            bytesRead = 0L
            sabrProtectionRequired.set(false)
            lastSabrError.set(null)
        }
    }

    private fun closeActiveDelegate() {
        runCatching { activeDelegate.close() }
        if (activeDelegate !== upstream) {
            activeDelegate = upstream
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

    private fun reportPoToken403(sourceClient: String, bytesRead: Long) {
        val tag = if (bytesRead == 0L) "PO_TOKEN_403_START" else "PO_TOKEN_403_MIDSTREAM"
        YonsoundDiagnostics.report(
            operation = DiagnosticOperation.OPEN_STREAM,
            reason = DiagnosticReason.VERIFICATION_REQUIRED,
            client = "${sourceClient}:$tag",
            httpStatus = 403
        )
    }

    private fun findInvalidResponseCode(error: Throwable): HttpDataSource.InvalidResponseCodeException? =
        generateSequence(error) { it.cause }
            .take(6)
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()

    private fun openStream(dataSpec: DataSpec, stream: ResolvedStream, trackId: String): Long {
        val descriptor = stream.sabrDescriptor
        if (descriptor != null) {
            val sabrSource = sabrDataSourceFactory(
                descriptor,
                { sps ->
                    when (sps) {
                        2 -> YonsoundDiagnostics.report(
                            operation = DiagnosticOperation.OPEN_STREAM,
                            reason = DiagnosticReason.OTHER,
                            client = "${descriptor.sourceClient}:SABR_SPS_2"
                        )
                        3 -> {
                            sabrProtectionRequired.set(true)
                            YonsoundDiagnostics.report(
                                operation = DiagnosticOperation.OPEN_STREAM,
                                reason = DiagnosticReason.VERIFICATION_REQUIRED,
                                client = "${descriptor.sourceClient}:SABR_SPS_3"
                            )
                            onSabrProtectionRequired(trackId, descriptor.sourceClient)
                        }
                    }
                },
                { err ->
                    lastSabrError.set(err)
                    YonsoundDiagnostics.failure(DiagnosticOperation.OPEN_STREAM, err, descriptor.sourceClient)
                }
            )
            transferListeners.forEach { sabrSource.addTransferListener(it) }
            activeDelegate = sabrSource
            return try {
                val len = sabrSource.open(dataSpec)
                if (sabrProtectionRequired.get()) {
                    throw SabrProtectionRequiredException("SABR stream protection status 3 (PO-Token required)")
                }
                YonsoundSourceBridge.notifyStreamOpened(stream)
                len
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

        activeDelegate = upstream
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

    private fun resolve(
        trackId: String,
        quality: AudioQuality,
        timeoutMs: Long = INTERACTIVE_RESOLVE_TIMEOUT_MS
    ): ResolvedStream {
        YonsoundSourceBridge.notifyResolving(true)
        try {
            // F12: jalankan pada Dispatchers.IO dengan timeout eksplisit agar thread loader Media3 tidak tertahan tanpa batas.
            val stream = runBlocking(Dispatchers.IO) {
                withTimeout(timeoutMs) {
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
        } catch (error: StreamOfflineException) {
            YonsoundSourceBridge.offlineErrorPending = true
            throw TerminalStreamException(
                message = "Device is offline",
                cause = error,
                trackId = trackId,
                isOffline = true
            )
        } catch (error: StreamSignInRequiredException) {
            YonsoundSourceBridge.verificationPending = true
            YonsoundSourceBridge.verificationReason = "LOGIN_REQUIRED"
            throw TerminalStreamException(
                message = "Source requires verification",
                cause = error,
                trackId = trackId,
                verificationRequired = true,
                verificationReason = "LOGIN_REQUIRED"
            )
        } catch (error: StreamRateLimitedException) {
            YonsoundSourceBridge.verificationPending = true
            YonsoundSourceBridge.verificationReason = "HTTP_429"
            throw TerminalStreamException(
                message = "Source is rate limited",
                cause = error,
                trackId = trackId,
                verificationRequired = true,
                verificationReason = "HTTP_429"
            )
        } catch (error: StreamUnavailableException) {
            throw TerminalStreamException("Track unavailable", error, trackId = trackId)
        } catch (error: Exception) {
            if (isOfflineNetworkError(error)) {
                YonsoundSourceBridge.offlineErrorPending = true
                throw TerminalStreamException(
                    message = "Device is offline",
                    cause = StreamOfflineException(cause = error),
                    trackId = trackId,
                    isOffline = true
                )
            }
            throw IOException("Could not resolve audio stream", error)
        } finally {
            YonsoundSourceBridge.notifyResolving(false)
        }
    }

    private fun isOfflineNetworkError(error: Throwable): Boolean {
        val hasOfflineCause = generateSequence(error) { it.cause }
            .take(6)
            .any { it is StreamOfflineException }
        if (hasOfflineCause) return true
        if (YonsoundSourceBridge.isNetworkAvailable()) return false
        return generateSequence(error) { it.cause }
            .take(6)
            .any { it is UnknownHostException || it is ConnectException || it is IOException }
    }

    internal companion object {
        const val INTERACTIVE_RESOLVE_TIMEOUT_MS = 15_000L
        const val TOTAL_OPEN_DEADLINE_MS = 25_000L
        const val MAX_EXPIRED_URL_RETRIES = 2
        const val MAX_ATTEMPTED_CLIENTS = 12
        const val PO_TOKEN_MIDSTREAM_CUTOFF_MAX_BYTES = 2L * 1024L * 1024L

        internal fun isPoToken403Signal(httpStatus: Int?, bytesRead: Long): Boolean {
            if (httpStatus != 403) return false
            // Byte 0 rejection or mid-stream cutoff (~1-1.5 MB) signals PO-Token enforcement (distinct from HTTP 410 expiry).
            return bytesRead == 0L || bytesRead <= PO_TOKEN_MIDSTREAM_CUTOFF_MAX_BYTES
        }
    }
}

internal class SabrProtectionRequiredException(message: String) : IOException(message)

internal class StreamContainerMismatchException(message: String) : IOException(message)

internal class TerminalStreamException(
    message: String,
    cause: Throwable? = null,
    val trackId: String? = null,
    val isOffline: Boolean = false,
    val verificationRequired: Boolean = false,
    val verificationReason: String? = null
) : IOException(message, cause)

@OptIn(UnstableApi::class)
internal class YonsoundLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(2) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (loadErrorInfo.errorCount > 2 || error is TerminalStreamException || error is StreamContainerMismatchException) {
            return C.TIME_UNSET
        }
        if (error is HttpDataSource.InvalidResponseCodeException &&
            error.responseCode in 400..499 && error.responseCode != 408
        ) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
