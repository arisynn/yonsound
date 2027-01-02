/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import com.yonsound.engine.api.SabrStreamDescriptor
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.Locale

/**
 * Thrown immediately when the SABR server requires PO-Token attestation (`sps == 3`)
 * and no valid PO-Token is available.
 */
class SabrProtectionException(
    val status: Int,
    message: String
) : IOException(message)

/**
 * Thrown on SABR protocol errors (`SABR_ERROR`), redirect loops, disallowed redirect hosts,
 * reload requests, or non-2xx HTTP responses.
 */
class SabrProtocolException(
    val errorCode: Int,
    message: String
) : IOException(message)

/**
 * Result of a single [SabrAudioSession.fetchNextChunk] exchange.
 */
data class SabrChunkResult(
    val audioBytes: ByteArray,
    val initSegmentIncluded: Boolean,
    val isComplete: Boolean,
    val protectionStatus: Int?,
    val backoffTimeMs: Int,
    val receivedSegments: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SabrChunkResult) return false
        return audioBytes.contentEquals(other.audioBytes) &&
            initSegmentIncluded == other.initSegmentIncluded &&
            isComplete == other.isComplete &&
            protectionStatus == other.protectionStatus &&
            backoffTimeMs == other.backoffTimeMs &&
            receivedSegments == other.receivedSegments
    }

    override fun hashCode(): Int {
        var result = audioBytes.contentHashCode()
        result = 31 * result + initSegmentIncluded.hashCode()
        result = 31 * result + isComplete.hashCode()
        result = 31 * result + (protectionStatus ?: 0)
        result = 31 * result + backoffTimeMs
        result = 31 * result + receivedSegments
        return result
    }
}

/**
 * Manages per-track audio-only SABR protocol state across sequential UMP HTTP exchanges:
 * streaming URL redirects, `ustreamerConfig`, `playbackCookie`, `sabrContexts`,
 * segment tracking, protection status enforcement, and time/byte-offset seeking.
 */
internal class SabrAudioSession(
    private val descriptor: SabrStreamDescriptor,
    private val okHttpClient: OkHttpClient,
    private val visitorData: String? = null,
    private val onProtectionStatus: (Int) -> Unit = {},
    private val sleeper: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) }
) {
    private var streamingUrl: String = validateStreamingUrl(descriptor.serverAbrStreamingUrl).toString()
    private val ustreamerConfigBytes: ByteArray = decodeBase64Flexible(descriptor.ustreamerConfigBase64)

    private var currentPlaybackCookie: ByteArray? = null
    private val sabrContexts = LinkedHashMap<Int, SabrContextUpdate>()
    private val startedContextTypes = LinkedHashSet<Int>()
    private val stoppedContextTypes = LinkedHashSet<Int>()

    private var requestNumber: Int = 0
    private var playerTimeMs: Long = 0L
    private var initSegmentBytes: ByteArray? = null
    private var completed: Boolean = false
    private var protectionStatusCode: Int? = null
    private var observedBitrateBps: Long = 0L
    private var knownEndSegmentNumber: Long = 0L
    private var knownEndTimeMs: Long = 0L

    private var activeAudioFormat: FormatId? = descriptor.preferredItag?.let { FormatId(itag = it) }
    private val knownAudioItagsFromMeta = LinkedHashSet<Int>()
    private val bufferedRangesList = mutableListOf<BufferedRange>()

    @Volatile
    private var activeCall: Call? = null

    val currentStreamingUrl: String get() = streamingUrl
    val playbackCookie: ByteArray? get() = currentPlaybackCookie?.copyOf()
    val activeSabrContexts: Map<Int, SabrContextUpdate> get() = sabrContexts.toMap()
    val requestCount: Int get() = requestNumber
    val currentPlayerTimeMs: Long get() = playerTimeMs
    val lastProtectionStatus: Int? get() = protectionStatusCode
    val initSegment: ByteArray? get() = initSegmentBytes?.copyOf()
    val isComplete: Boolean get() = completed
    val selectedAudioFormat: FormatId? get() = activeAudioFormat

    /**
     * Repositions the session to [playerTimeMs] for subsequent SABR chunk fetches.
     * Retains `streamingUrl`, `playbackCookie`, `sabrContexts`, and cached init segment.
     */
    fun seekToTimeMs(playerTimeMs: Long) {
        val clamped = playerTimeMs.coerceAtLeast(0L).let { target ->
            val maxDuration = effectiveDurationMs()
            if (maxDuration > 0L) target.coerceAtMost(maxDuration) else target
        }
        this.playerTimeMs = clamped
        this.bufferedRangesList.clear()
        this.completed = false
    }

    /**
     * Estimates a target `playerTimeMs` from a byte offset using observed or descriptor bitrate
     * and repositions the session via [seekToTimeMs].
     *
     * @return The estimated target timestamp in milliseconds.
     */
    fun seekToByteOffset(offsetBytes: Long): Long {
        if (offsetBytes <= 0L) {
            seekToTimeMs(0L)
            return 0L
        }
        val bytesPerSecond = when {
            observedBitrateBps > 0L -> observedBitrateBps / 8.0
            descriptor.bitrateKbps > 0 -> (descriptor.bitrateKbps * 1000.0) / 8.0
            else -> DEFAULT_AUDIO_BYTES_PER_SEC
        }
        val estimatedMs = ((offsetBytes.toDouble() / bytesPerSecond) * 1000.0).toLong()
        seekToTimeMs(estimatedMs)
        return this.playerTimeMs
    }

    /**
     * Executes the next audio-only SABR POST exchange, parses the streaming UMP response,
     * follows valid `SabrRedirect` responses (up to [MAX_REDIRECTS]), persists `playbackCookie`
     * and `sabrContexts`, enforces `sps == 3` immediate abort when no PO-Token is supplied,
     * and returns extracted audio bytes.
     */
    fun fetchNextChunk(
        seekPlayerTimeMs: Long? = null,
        poTokenBytes: ByteArray? = null
    ): SabrChunkResult {
        if (seekPlayerTimeMs != null) {
            seekToTimeMs(seekPlayerTimeMs)
        }
        if (completed) {
            return SabrChunkResult(
                audioBytes = ByteArray(0),
                initSegmentIncluded = false,
                isComplete = true,
                protectionStatus = protectionStatusCode,
                backoffTimeMs = 0,
                receivedSegments = 0
            )
        }

        var redirectsFollowed = 0
        var emptyControlRounds = 0

        while (true) {
            val requestPayload = buildAbrRequest(poTokenBytes).encode()
            val postUrl = buildRequestUrl(streamingUrl, requestNumber++)
            val request = buildHttpRequest(postUrl, requestPayload)

            val call = okHttpClient.newCall(request)
            activeCall = call
            val parsed = try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw SabrProtocolException(
                            errorCode = response.code,
                            message = "SABR request failed with HTTP ${response.code}: ${response.message}"
                        )
                    }
                    val body = response.body
                        ?: throw SabrProtocolException(502, "SABR response contained empty HTTP body")
                    parseUmpResponse(UmpReader(body.byteStream()), poTokenBytes)
                }
            } finally {
                if (activeCall === call) {
                    activeCall = null
                }
            }

            if (parsed.sabrError != null) {
                throw SabrProtocolException(
                    errorCode = parsed.sabrError.code,
                    message = "SABR server error (${parsed.sabrError.type ?: "UNKNOWN"}, code=${parsed.sabrError.code})"
                )
            }

            if (parsed.redirectUrl != null) {
                val safeUrl = validateStreamingUrl(parsed.redirectUrl).toString()
                streamingUrl = safeUrl
                redirectsFollowed++
                if (redirectsFollowed > MAX_REDIRECTS) {
                    throw SabrProtocolException(
                        errorCode = 310,
                        message = "SABR exceeded maximum redirects ($MAX_REDIRECTS)"
                    )
                }
                if (parsed.audioBytes.isEmpty()) {
                    continue
                }
            }

            if (parsed.reloadRequested && parsed.audioBytes.isEmpty()) {
                throw SabrProtocolException(
                    errorCode = 410,
                    message = "SABR server requested fresh player response reload"
                )
            }

            if (parsed.audioBytes.isEmpty() && !completed) {
                if (parsed.controlUpdated && emptyControlRounds < MAX_EMPTY_CONTROL_ROUNDS) {
                    emptyControlRounds++
                    if (parsed.backoffTimeMs > 0) {
                        sleeper(parsed.backoffTimeMs.toLong().coerceAtMost(MAX_BACKOFF_MS))
                    }
                    continue
                }
                completed = true
            }

            return SabrChunkResult(
                audioBytes = parsed.audioBytes,
                initSegmentIncluded = parsed.initSegmentIncluded,
                isComplete = completed,
                protectionStatus = parsed.protectionStatus,
                backoffTimeMs = parsed.backoffTimeMs,
                receivedSegments = parsed.receivedSegments
            )
        }
    }

    /**
     * Cancels any in-flight SABR HTTP request.
     */
    fun close() {
        activeCall?.cancel()
        activeCall = null
    }

    private fun buildAbrRequest(poTokenBytes: ByteArray?): VideoPlaybackAbrRequest {
        val selectedFormats = activeAudioFormat?.let { listOf(it) } ?: defaultPreferredFormats()
        val contextsToSend = sabrContexts.values.filter { ctx ->
            (ctx.sendByDefault || ctx.type in startedContextTypes) && ctx.type !in stoppedContextTypes
        }
        return VideoPlaybackAbrRequest(
            clientAbrState = ClientAbrState(
                playerTimeMs = playerTimeMs,
                enabledTrackTypesBitfield = ClientAbrState.AUDIO_ONLY_TRACK_TYPE,
                playbackRate = 1.0f,
                drcEnabled = false
            ),
            selectedFormatIds = selectedFormats,
            bufferedRanges = bufferedRangesList.toList(),
            videoPlaybackUstreamerConfig = ustreamerConfigBytes,
            preferredAudioFormatIds = selectedFormats,
            playbackCookie = currentPlaybackCookie,
            sabrContexts = contextsToSend,
            poToken = poTokenBytes?.takeIf { it.isNotEmpty() }
        )
    }

    private fun defaultPreferredFormats(): List<FormatId> {
        val preferred = descriptor.preferredItag
        if (preferred != null) return listOf(FormatId(itag = preferred))
        val mime = descriptor.mimeType.lowercase(Locale.ROOT)
        return if (mime.contains("webm") || mime.contains("opus")) {
            listOf(FormatId(itag = 251), FormatId(itag = 140))
        } else {
            listOf(FormatId(itag = 140), FormatId(itag = 251))
        }
    }

    private fun buildRequestUrl(baseUrl: String, rn: Int): HttpUrl {
        val parsed = validateStreamingUrl(baseUrl)
        return parsed.newBuilder()
            .setQueryParameter("rn", rn.toString())
            .build()
    }

    private fun buildHttpRequest(url: HttpUrl, payload: ByteArray): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", UMP_ACCEPT_HEADER)

        var hasVisitorHeader = false
        for ((name, value) in descriptor.requestHeaders) {
            if (name.equals("Content-Type", ignoreCase = true) ||
                name.equals("Content-Length", ignoreCase = true)
            ) {
                continue
            }
            if (name.equals(VISITOR_ID_HEADER, ignoreCase = true)) {
                hasVisitorHeader = true
            }
            builder.header(name, value)
        }
        if (!hasVisitorHeader && !visitorData.isNullOrBlank()) {
            builder.header(VISITOR_ID_HEADER, visitorData)
        }

        return builder
            .post(payload.toRequestBody(PROTOBUF_MEDIA_TYPE))
            .build()
    }

    private fun parseUmpResponse(reader: UmpReader, poTokenBytes: ByteArray?): ParsedUmpResponse {
        val headersById = LinkedHashMap<Int, MediaHeader>()
        val initAccumulators = LinkedHashMap<Int, ByteArrayOutputStream>()
        val bytesReceivedByHeader = LinkedHashMap<Int, Long>()
        val endedHeaderIds = LinkedHashSet<Int>()
        val audioOut = ByteArrayOutputStream()

        var redirectUrl: String? = null
        var sabrError: SabrError? = null
        var reloadRequested = false
        var responseProtectionStatus: Int? = null
        var backoffTimeMs = 0
        var initIncluded = false
        var controlUpdated = false
        var receivedSegments = 0

        while (true) {
            val part = reader.readNextPart() ?: break
            when (part.type) {
                UmpPartType.MEDIA_HEADER -> {
                    val header = MediaHeader.decode(part.data)
                    headersById[header.headerId] = header
                    if (isAudioHeader(header)) {
                        updateSelectedFormatFromHeader(header)
                        if (header.bitrateBps > 0L) {
                            observedBitrateBps = header.bitrateBps
                        }
                    }
                }

                UmpPartType.MEDIA -> {
                    val prefix = UmpReader.readHeaderIdPrefix(part.data)
                    val header = headersById[prefix.headerId] ?: continue
                    if (!isAudioHeader(header)) continue
                    val payloadLen = part.data.size - prefix.payloadOffset
                    if (payloadLen <= 0) continue

                    bytesReceivedByHeader[header.headerId] =
                        (bytesReceivedByHeader[header.headerId] ?: 0L) + payloadLen.toLong()

                    if (header.isInitSeg) {
                        val acc = initAccumulators.getOrPut(header.headerId) { ByteArrayOutputStream() }
                        acc.write(part.data, prefix.payloadOffset, payloadLen)
                        if (initSegmentBytes == null) {
                            audioOut.write(part.data, prefix.payloadOffset, payloadLen)
                            initIncluded = true
                        }
                    } else {
                        audioOut.write(part.data, prefix.payloadOffset, payloadLen)
                    }
                }

                UmpPartType.MEDIA_END -> {
                    val prefix = UmpReader.readHeaderIdPrefix(part.data)
                    val header = headersById[prefix.headerId] ?: continue
                    if (!isAudioHeader(header)) continue
                    endedHeaderIds += header.headerId

                    if (header.isInitSeg) {
                        if (initSegmentBytes == null) {
                            initSegmentBytes = initAccumulators[header.headerId]?.toByteArray()
                        }
                    } else {
                        receivedSegments++
                        recordCompletedSegment(header, bytesReceivedByHeader[header.headerId] ?: 0L)
                    }
                }

                UmpPartType.FORMAT_INITIALIZATION_METADATA -> {
                    val meta = FormatInitializationMetadata.decode(part.data)
                    val fmt = meta.formatId
                    val isAudioMeta = (meta.mimeType?.startsWith("audio/", ignoreCase = true) == true) ||
                        (fmt != null && isAudioItag(fmt.itag))
                    if (isAudioMeta && fmt != null) {
                        knownAudioItagsFromMeta += fmt.itag
                        if (activeAudioFormat == null || activeAudioFormat?.itag == fmt.itag) {
                            activeAudioFormat = fmt
                            if (meta.endSegmentNumber > 0L) {
                                knownEndSegmentNumber = meta.endSegmentNumber
                            }
                            val derivedEndMs = when {
                                meta.endTimeMs > 0L -> meta.endTimeMs
                                meta.durationUnits > 0L && meta.durationTimescale > 0L ->
                                    (meta.durationUnits * 1000L) / meta.durationTimescale
                                else -> 0L
                            }
                            if (derivedEndMs > 0L) {
                                knownEndTimeMs = derivedEndMs
                            }
                        }
                    }
                }

                UmpPartType.NEXT_REQUEST_POLICY -> {
                    val policy = NextRequestPolicy.decode(part.data)
                    if (policy.playbackCookie != null && policy.playbackCookie.isNotEmpty()) {
                        currentPlaybackCookie = policy.playbackCookie.copyOf()
                        controlUpdated = true
                    }
                    if (policy.backoffTimeMs > 0) {
                        backoffTimeMs = policy.backoffTimeMs
                        controlUpdated = true
                    }
                }

                UmpPartType.SABR_CONTEXT_UPDATE -> {
                    val update = SabrContextUpdate.decode(part.data)
                    val keepExisting = update.writePolicy == SabrContextUpdate.WRITE_POLICY_KEEP_EXISTING &&
                        sabrContexts.containsKey(update.type)
                    if (!keepExisting) {
                        sabrContexts[update.type] = update
                    }
                    if (update.sendByDefault) {
                        startedContextTypes += update.type
                        stoppedContextTypes -= update.type
                    }
                    controlUpdated = true
                }

                UmpPartType.SABR_CONTEXT_SENDING_POLICY -> {
                    val policy = SabrContextSendingPolicy.decode(part.data)
                    for (type in policy.startPolicy) {
                        startedContextTypes += type
                        stoppedContextTypes -= type
                    }
                    for (type in policy.stopPolicy) {
                        startedContextTypes -= type
                        stoppedContextTypes += type
                    }
                    for (type in policy.discardPolicy) {
                        sabrContexts.remove(type)
                        startedContextTypes -= type
                        stoppedContextTypes -= type
                    }
                    controlUpdated = true
                }

                UmpPartType.STREAM_PROTECTION_STATUS -> {
                    val sps = StreamProtectionStatus.decode(part.data)
                    responseProtectionStatus = sps.status
                    protectionStatusCode = sps.status
                    onProtectionStatus(sps.status)
                    if (sps.status == StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED &&
                        (poTokenBytes == null || poTokenBytes.isEmpty())
                    ) {
                        throw SabrProtectionException(
                            status = sps.status,
                            message = "SABR stream requires mandatory PO-Token attestation (sps=${sps.status})"
                        )
                    }
                }

                UmpPartType.SABR_REDIRECT -> {
                    val redirect = SabrRedirect.decode(part.data)
                    if (redirect.url.isNotBlank()) {
                        redirectUrl = redirect.url
                    }
                }

                UmpPartType.SABR_ERROR -> {
                    sabrError = SabrError.decode(part.data)
                }

                UmpPartType.RELOAD_PLAYER_RESPONSE -> {
                    reloadRequested = true
                }
            }
        }

        // Finalize any audio headers that received MEDIA bytes without a trailing MEDIA_END part.
        for ((headerId, bytesCount) in bytesReceivedByHeader) {
            if (headerId in endedHeaderIds || bytesCount <= 0L) continue
            val header = headersById[headerId] ?: continue
            if (header.isInitSeg) {
                if (initSegmentBytes == null) {
                    initSegmentBytes = initAccumulators[headerId]?.toByteArray()
                }
            } else {
                receivedSegments++
                recordCompletedSegment(header, bytesCount)
            }
        }

        // If server rejected the request with SPS 3 and delivered zero audio bytes (even when a
        // cached/expired PO-Token was attached), throw SabrProtectionException so SabrAudioDataSource
        // invalidates the stale token instead of ending silently with 0 bytes.
        if (responseProtectionStatus == StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED &&
            audioOut.size() == 0 &&
            redirectUrl == null
        ) {
            throw SabrProtectionException(
                status = responseProtectionStatus,
                message = "SABR stream rejected PO-Token with zero audio payload (sps=$responseProtectionStatus)"
            )
        }

        return ParsedUmpResponse(
            audioBytes = audioOut.toByteArray(),
            initSegmentIncluded = initIncluded,
            redirectUrl = redirectUrl,
            sabrError = sabrError,
            reloadRequested = reloadRequested,
            protectionStatus = responseProtectionStatus,
            backoffTimeMs = backoffTimeMs,
            controlUpdated = controlUpdated,
            receivedSegments = receivedSegments
        )
    }

    private fun recordCompletedSegment(header: MediaHeader, receivedBytes: Long) {
        val fmt = activeAudioFormat ?: FormatId(
            itag = header.itag,
            lastModified = header.lmt,
            xtags = header.xtags
        )
        if (header.sequenceNumber > 0 || header.durationMs > 0L) {
            val endMs = header.startMs + header.durationMs
            if (endMs > playerTimeMs) {
                playerTimeMs = endMs
            }
            val last = bufferedRangesList.lastOrNull()
            if (last != null &&
                last.formatId.itag == fmt.itag &&
                header.sequenceNumber > 0 &&
                last.endSegmentIndex + 1 == header.sequenceNumber
            ) {
                bufferedRangesList[bufferedRangesList.lastIndex] = last.copy(
                    durationMs = last.durationMs + header.durationMs,
                    endSegmentIndex = header.sequenceNumber
                )
            } else {
                bufferedRangesList += BufferedRange(
                    formatId = fmt,
                    startTimeMs = header.startMs,
                    durationMs = header.durationMs,
                    startSegmentIndex = header.sequenceNumber,
                    endSegmentIndex = header.sequenceNumber
                )
            }
        }

        val reachedEndSegment = knownEndSegmentNumber > 0L &&
            header.sequenceNumber > 0 &&
            header.sequenceNumber.toLong() >= knownEndSegmentNumber
        val durationLimit = effectiveDurationMs()
        val reachedEndTime = durationLimit > 0L &&
            header.durationMs > 0L &&
            (header.startMs + header.durationMs) >= durationLimit
        val reachedFullContentLength = header.sequenceNumber == 0 &&
            header.contentLength > 0L &&
            (header.startRange + receivedBytes) >= header.contentLength

        if (reachedEndSegment || reachedEndTime || reachedFullContentLength) {
            completed = true
        }
    }

    private fun updateSelectedFormatFromHeader(header: MediaHeader) {
        if (header.itag <= 0) return
        val existing = activeAudioFormat
        if (existing == null ||
            existing.itag != header.itag ||
            (existing.lastModified == 0L && header.lmt > 0L)
        ) {
            activeAudioFormat = FormatId(
                itag = header.itag,
                lastModified = header.lmt,
                xtags = header.xtags ?: existing?.xtags
            )
        }
    }

    private fun isAudioHeader(header: MediaHeader): Boolean {
        if (header.itag == 0) return false
        if (descriptor.preferredItag != null && header.itag == descriptor.preferredItag) return true
        if (activeAudioFormat != null && header.itag == activeAudioFormat?.itag) return true
        if (header.itag in knownAudioItagsFromMeta) return true
        return isAudioItag(header.itag)
    }

    private fun effectiveDurationMs(): Long = when {
        knownEndTimeMs > 0L -> knownEndTimeMs
        descriptor.durationMs > 0L -> descriptor.durationMs
        else -> 0L
    }

    private data class ParsedUmpResponse(
        val audioBytes: ByteArray,
        val initSegmentIncluded: Boolean,
        val redirectUrl: String?,
        val sabrError: SabrError?,
        val reloadRequested: Boolean,
        val protectionStatus: Int?,
        val backoffTimeMs: Int,
        val controlUpdated: Boolean,
        val receivedSegments: Int
    )

    companion object {
        private const val MAX_REDIRECTS = 3
        private const val MAX_EMPTY_CONTROL_ROUNDS = 2
        private const val MAX_BACKOFF_MS = 3_000L
        private const val DEFAULT_AUDIO_BYTES_PER_SEC = 16_000.0
        private const val VISITOR_ID_HEADER = "X-Goog-Visitor-Id"
        private const val UMP_ACCEPT_HEADER = "application/vnd.yt-ump"
        private val PROTOBUF_MEDIA_TYPE = "application/x-protobuf".toMediaType()

        private val ALLOWED_HOST_SUFFIXES = listOf(
            "googlevideo.com",
            "youtube.com",
            "youtube-nocookie.com",
            "ytimg.com"
        )

        private val AUDIO_ITAGS = setOf(
            139, 140, 141, 249, 250, 251, 256, 258, 327, 328, 338, 599, 600
        )

        internal fun isAudioItag(itag: Int): Boolean = itag in AUDIO_ITAGS

        /**
         * Validates that [url] is an HTTPS URL targeting an allowed YouTube / GoogleVideo host.
         */
        internal fun validateStreamingUrl(url: String): HttpUrl {
            val parsed = url.toHttpUrlOrNull()
                ?: throw SabrProtocolException(400, "Invalid SABR streaming URL")
            if (!parsed.isHttps) {
                throw SabrProtocolException(400, "SABR streaming URL must use HTTPS")
            }
            val host = parsed.host.lowercase(Locale.ROOT)
            val allowed = ALLOWED_HOST_SUFFIXES.any { suffix ->
                host == suffix || host.endsWith(".$suffix")
            }
            if (!allowed) {
                throw SabrProtocolException(403, "Rejected untrusted SABR redirect host: $host")
            }
            return parsed
        }

        /**
         * Decodes standard or URL-safe Base64 strings (with or without padding).
         */
        internal fun decodeBase64Flexible(input: String): ByteArray {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return ByteArray(0)
            val normalized = trimmed
                .replace('-', '+')
                .replace('_', '/')
            val padLen = (4 - (normalized.length % 4)) % 4
            val padded = if (padLen > 0) normalized + "=".repeat(padLen) else normalized
            return try {
                Base64.getDecoder().decode(padded)
            } catch (e: IllegalArgumentException) {
                throw SabrProtocolException(400, "Invalid Base64 ustreamerConfig: ${e.message}")
            }
        }
    }
}
