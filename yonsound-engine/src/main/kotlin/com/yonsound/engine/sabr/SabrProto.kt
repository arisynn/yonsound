/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Thrown when decoding malformed or truncated Protobuf wire bytes.
 */
class ProtoWireException(message: String) : IOException(message)

/**
 * Standard Protocol Buffers wire type constants.
 */
object ProtoWireType {
    const val VARINT = 0
    const val FIXED64 = 1
    const val LENGTH_DELIMITED = 2
    const val START_GROUP = 3
    const val END_GROUP = 4
    const val FIXED32 = 5
}

/**
 * Lightweight zero-dependency Protocol Buffers binary wire encoder.
 */
class ProtoWriter(initialCapacity: Int = 64) {
    private val out = ByteArrayOutputStream(initialCapacity)

    fun writeTag(fieldNumber: Int, wireType: Int) {
        require(fieldNumber > 0) { "Protobuf fieldNumber must be positive: $fieldNumber" }
        writeRawVarint64(((fieldNumber shl 3) or (wireType and 0x07)).toLong() and 0xFFFFFFFFL)
    }

    fun writeRawVarint64(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    fun writeInt32(fieldNumber: Int, value: Int) {
        writeTag(fieldNumber, ProtoWireType.VARINT)
        writeRawVarint64(value.toLong())
    }

    fun writeInt64(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, ProtoWireType.VARINT)
        writeRawVarint64(value)
    }

    fun writeBool(fieldNumber: Int, value: Boolean) {
        writeTag(fieldNumber, ProtoWireType.VARINT)
        out.write(if (value) 1 else 0)
    }

    fun writeFixed32(fieldNumber: Int, value: Int) {
        writeTag(fieldNumber, ProtoWireType.FIXED32)
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    fun writeFloat(fieldNumber: Int, value: Float) {
        writeFixed32(fieldNumber, java.lang.Float.floatToRawIntBits(value))
    }

    fun writeFixed64(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, ProtoWireType.FIXED64)
        for (shift in 0 until 64 step 8) {
            out.write(((value ushr shift) and 0xFFL).toInt())
        }
    }

    fun writeBytes(fieldNumber: Int, value: ByteArray) {
        writeTag(fieldNumber, ProtoWireType.LENGTH_DELIMITED)
        writeRawVarint64(value.size.toLong())
        out.write(value)
    }

    fun writeString(fieldNumber: Int, value: String) {
        writeBytes(fieldNumber, value.toByteArray(Charsets.UTF_8))
    }

    fun writeMessage(fieldNumber: Int, block: ProtoWriter.() -> Unit) {
        val nested = ProtoWriter()
        nested.block()
        writeBytes(fieldNumber, nested.toByteArray())
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

/**
 * Lightweight zero-dependency Protocol Buffers binary wire decoder with safe unknown-field skipping.
 */
class ProtoReader(
    private val data: ByteArray,
    private var pos: Int = 0,
    private val limit: Int = data.size
) {
    fun hasRemaining(): Boolean = pos < limit

    fun readTag(): Int {
        if (pos >= limit) return 0
        val tag = readVarint64().toInt()
        if ((tag ushr 3) == 0) {
            throw ProtoWireException("Invalid protobuf tag with field number 0")
        }
        return tag
    }

    fun readVarint64(): Long {
        var shift = 0
        var result = 0L
        while (shift < 64) {
            if (pos >= limit) {
                throw ProtoWireException("Truncated protobuf varint")
            }
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) {
                return result
            }
            shift += 7
        }
        throw ProtoWireException("Malformed protobuf varint exceeding 64 bits")
    }

    fun readInt32(): Int = readVarint64().toInt()

    fun readBool(): Boolean = readVarint64() != 0L

    fun readFixed32(): Int {
        requireAvailable(4)
        val b0 = data[pos++].toInt() and 0xFF
        val b1 = data[pos++].toInt() and 0xFF
        val b2 = data[pos++].toInt() and 0xFF
        val b3 = data[pos++].toInt() and 0xFF
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    fun readFloat(): Float = java.lang.Float.intBitsToFloat(readFixed32())

    fun readFixed64(): Long {
        requireAvailable(8)
        var result = 0L
        for (shift in 0 until 64 step 8) {
            result = result or ((data[pos++].toInt() and 0xFF).toLong() shl shift)
        }
        return result
    }

    fun readBytes(): ByteArray {
        val lenLong = readVarint64()
        if (lenLong < 0L || lenLong > (limit - pos).toLong()) {
            throw ProtoWireException("Invalid length-delimited field size: $lenLong (remaining=${limit - pos})")
        }
        val len = lenLong.toInt()
        val slice = data.copyOfRange(pos, pos + len)
        pos += len
        return slice
    }

    fun readString(): String = readBytes().toString(Charsets.UTF_8)

    fun readPackedInt32List(): List<Int> {
        val sub = ProtoReader(readBytes())
        val values = mutableListOf<Int>()
        while (sub.hasRemaining()) {
            values += sub.readInt32()
        }
        return values
    }

    fun skipField(wireType: Int, depth: Int = 0) {
        if (depth > MAX_SKIP_DEPTH) {
            throw ProtoWireException("Protobuf group nesting exceeded max depth $MAX_SKIP_DEPTH")
        }
        when (wireType) {
            ProtoWireType.VARINT -> readVarint64()
            ProtoWireType.FIXED64 -> {
                requireAvailable(8)
                pos += 8
            }
            ProtoWireType.LENGTH_DELIMITED -> {
                val lenLong = readVarint64()
                if (lenLong < 0L || lenLong > (limit - pos).toLong()) {
                    throw ProtoWireException("Invalid length-delimited skip size: $lenLong")
                }
                pos += lenLong.toInt()
            }
            ProtoWireType.START_GROUP -> {
                while (hasRemaining()) {
                    val nestedTag = readTag()
                    val nestedWire = wireType(nestedTag)
                    if (nestedWire == ProtoWireType.END_GROUP) return
                    skipField(nestedWire, depth + 1)
                }
                throw ProtoWireException("Unterminated protobuf START_GROUP")
            }
            ProtoWireType.END_GROUP -> Unit
            ProtoWireType.FIXED32 -> {
                requireAvailable(4)
                pos += 4
            }
            else -> throw ProtoWireException("Unknown protobuf wire type: $wireType")
        }
    }

    private fun requireAvailable(count: Int) {
        if (pos + count > limit) {
            throw ProtoWireException("Truncated protobuf field: need $count bytes, remaining ${limit - pos}")
        }
    }

    companion object {
        private const val MAX_SKIP_DEPTH = 32

        fun fieldNumber(tag: Int): Int = tag ushr 3
        fun wireType(tag: Int): Int = tag and 0x07
    }
}

/**
 * Audio/video stream format identifier (`FormatId`).
 * Wire fields: 1=itag, 2=lastModified, 3=xtags.
 */
data class FormatId(
    val itag: Int,
    val lastModified: Long = 0L,
    val xtags: String? = null
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (itag != 0) writeInt32(1, itag)
        if (lastModified != 0L) writeInt64(2, lastModified)
        if (!xtags.isNullOrEmpty()) writeString(3, xtags)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): FormatId {
            val reader = ProtoReader(bytes)
            var itag = 0
            var lastModified = 0L
            var xtags: String? = null
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> itag = reader.readInt32()
                    2 -> lastModified = reader.readVarint64()
                    3 -> xtags = reader.readString()
                    else -> reader.skipField(wire)
                }
            }
            return FormatId(itag = itag, lastModified = lastModified, xtags = xtags)
        }
    }
}

/**
 * Client adaptive bitrate state (`ClientAbrState`).
 * Audio-only mode uses [enabledTrackTypesBitfield] = `1`.
 * Wire fields: 28=playerTimeMs, 33=playbackRate, 40=enabledTrackTypesBitfield, 46=drcEnabled.
 */
data class ClientAbrState(
    val playerTimeMs: Long = 0L,
    val enabledTrackTypesBitfield: Int = AUDIO_ONLY_TRACK_TYPE,
    val playbackRate: Float = 1.0f,
    val drcEnabled: Boolean = false
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        writeInt64(28, playerTimeMs)
        writeFloat(33, playbackRate)
        writeInt32(40, enabledTrackTypesBitfield)
        if (drcEnabled) writeBool(46, true)
    }.toByteArray()

    companion object {
        const val AUDIO_ONLY_TRACK_TYPE = 1

        fun decode(bytes: ByteArray): ClientAbrState {
            val reader = ProtoReader(bytes)
            var playerTimeMs = 0L
            var enabledTrackTypesBitfield = AUDIO_ONLY_TRACK_TYPE
            var playbackRate = 1.0f
            var drcEnabled = false
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    28 -> playerTimeMs = reader.readVarint64()
                    33 -> playbackRate = reader.readFloat()
                    40 -> enabledTrackTypesBitfield = reader.readInt32()
                    46 -> drcEnabled = reader.readBool()
                    else -> reader.skipField(wire)
                }
            }
            return ClientAbrState(
                playerTimeMs = playerTimeMs,
                enabledTrackTypesBitfield = enabledTrackTypesBitfield,
                playbackRate = playbackRate,
                drcEnabled = drcEnabled
            )
        }
    }
}

/**
 * Client-reported buffered segment range (`BufferedRange`).
 * Wire fields: 1=formatId, 2=startTimeMs, 3=durationMs, 4=startSegmentIndex, 5=endSegmentIndex.
 */
data class BufferedRange(
    val formatId: FormatId,
    val startTimeMs: Long,
    val durationMs: Long,
    val startSegmentIndex: Int,
    val endSegmentIndex: Int
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        writeBytes(1, formatId.encode())
        writeInt64(2, startTimeMs)
        writeInt64(3, durationMs)
        writeInt32(4, startSegmentIndex)
        writeInt32(5, endSegmentIndex)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): BufferedRange {
            val reader = ProtoReader(bytes)
            var formatId = FormatId(0)
            var startTimeMs = 0L
            var durationMs = 0L
            var startSegmentIndex = 0
            var endSegmentIndex = 0
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> formatId = FormatId.decode(reader.readBytes())
                    2 -> startTimeMs = reader.readVarint64()
                    3 -> durationMs = reader.readVarint64()
                    4 -> startSegmentIndex = reader.readInt32()
                    5 -> endSegmentIndex = reader.readInt32()
                    else -> reader.skipField(wire)
                }
            }
            return BufferedRange(
                formatId = formatId,
                startTimeMs = startTimeMs,
                durationMs = durationMs,
                startSegmentIndex = startSegmentIndex,
                endSegmentIndex = endSegmentIndex
            )
        }
    }
}

/**
 * Server-supplied opaque SABR context update (`SabrContextUpdate`).
 * Wire fields: 1=type, 2=scope, 3=value, 4=sendByDefault, 5=writePolicy.
 */
data class SabrContextUpdate(
    val type: Int,
    val scope: Int = 0,
    val value: ByteArray,
    val sendByDefault: Boolean = false,
    val writePolicy: Int = 0
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (type != 0) writeInt32(1, type)
        if (scope != 0) writeInt32(2, scope)
        if (value.isNotEmpty()) writeBytes(3, value)
        if (sendByDefault) writeBool(4, true)
        if (writePolicy != 0) writeInt32(5, writePolicy)
    }.toByteArray()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SabrContextUpdate) return false
        return type == other.type &&
            scope == other.scope &&
            value.contentEquals(other.value) &&
            sendByDefault == other.sendByDefault &&
            writePolicy == other.writePolicy
    }

    override fun hashCode(): Int {
        var result = type
        result = 31 * result + scope
        result = 31 * result + value.contentHashCode()
        result = 31 * result + sendByDefault.hashCode()
        result = 31 * result + writePolicy
        return result
    }

    companion object {
        const val WRITE_POLICY_OVERWRITE = 1
        const val WRITE_POLICY_KEEP_EXISTING = 2

        fun decode(bytes: ByteArray): SabrContextUpdate {
            val reader = ProtoReader(bytes)
            var type = 0
            var scope = 0
            var value = ByteArray(0)
            var sendByDefault = false
            var writePolicy = 0
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> type = reader.readInt32()
                    2 -> scope = reader.readInt32()
                    3 -> value = reader.readBytes()
                    4 -> sendByDefault = reader.readBool()
                    5 -> writePolicy = reader.readInt32()
                    else -> reader.skipField(wire)
                }
            }
            return SabrContextUpdate(
                type = type,
                scope = scope,
                value = value,
                sendByDefault = sendByDefault,
                writePolicy = writePolicy
            )
        }
    }
}

/**
 * Outbound audio-only SABR request (`VideoPlaybackAbrRequest`).
 *
 * Wire fields:
 * - 1: clientAbrState
 * - 2: selectedFormatIds (repeated)
 * - 3: bufferedRanges (repeated)
 * - 5: videoPlaybackUstreamerConfig
 * - 16: preferredAudioFormatIds (repeated)
 * - 19: streamerContext (2=poToken, 3=playbackCookie, 5=repeated SabrContext(1=type, 2=value))
 */
data class VideoPlaybackAbrRequest(
    val clientAbrState: ClientAbrState,
    val selectedFormatIds: List<FormatId>,
    val bufferedRanges: List<BufferedRange> = emptyList(),
    val videoPlaybackUstreamerConfig: ByteArray,
    val preferredAudioFormatIds: List<FormatId> = selectedFormatIds,
    val playbackCookie: ByteArray? = null,
    val sabrContexts: List<SabrContextUpdate> = emptyList(),
    val poToken: ByteArray? = null
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        writeBytes(1, clientAbrState.encode())
        for (format in selectedFormatIds) {
            writeBytes(2, format.encode())
        }
        for (range in bufferedRanges) {
            writeBytes(3, range.encode())
        }
        if (videoPlaybackUstreamerConfig.isNotEmpty()) {
            writeBytes(5, videoPlaybackUstreamerConfig)
        }
        for (preferred in preferredAudioFormatIds) {
            writeBytes(16, preferred.encode())
        }
        val hasStreamerContext = (poToken != null && poToken.isNotEmpty()) ||
            (playbackCookie != null && playbackCookie.isNotEmpty()) ||
            sabrContexts.isNotEmpty()
        if (hasStreamerContext) {
            writeMessage(19) {
                if (poToken != null && poToken.isNotEmpty()) {
                    writeBytes(2, poToken)
                }
                if (playbackCookie != null && playbackCookie.isNotEmpty()) {
                    writeBytes(3, playbackCookie)
                }
                for (ctx in sabrContexts) {
                    writeMessage(5) {
                        writeInt32(1, ctx.type)
                        writeBytes(2, ctx.value)
                    }
                }
            }
        }
    }.toByteArray()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VideoPlaybackAbrRequest) return false
        return clientAbrState == other.clientAbrState &&
            selectedFormatIds == other.selectedFormatIds &&
            bufferedRanges == other.bufferedRanges &&
            videoPlaybackUstreamerConfig.contentEquals(other.videoPlaybackUstreamerConfig) &&
            preferredAudioFormatIds == other.preferredAudioFormatIds &&
            playbackCookie.contentEqualsNullable(other.playbackCookie) &&
            sabrContexts == other.sabrContexts &&
            poToken.contentEqualsNullable(other.poToken)
    }

    override fun hashCode(): Int {
        var result = clientAbrState.hashCode()
        result = 31 * result + selectedFormatIds.hashCode()
        result = 31 * result + bufferedRanges.hashCode()
        result = 31 * result + videoPlaybackUstreamerConfig.contentHashCode()
        result = 31 * result + preferredAudioFormatIds.hashCode()
        result = 31 * result + (playbackCookie?.contentHashCode() ?: 0)
        result = 31 * result + sabrContexts.hashCode()
        result = 31 * result + (poToken?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        fun decode(bytes: ByteArray): VideoPlaybackAbrRequest {
            val reader = ProtoReader(bytes)
            var clientAbrState = ClientAbrState()
            val selectedFormatIds = mutableListOf<FormatId>()
            val bufferedRanges = mutableListOf<BufferedRange>()
            var ustreamerConfig = ByteArray(0)
            val preferredAudioFormatIds = mutableListOf<FormatId>()
            var playbackCookie: ByteArray? = null
            val sabrContexts = mutableListOf<SabrContextUpdate>()
            var poToken: ByteArray? = null

            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> clientAbrState = ClientAbrState.decode(reader.readBytes())
                    2 -> selectedFormatIds += FormatId.decode(reader.readBytes())
                    3 -> bufferedRanges += BufferedRange.decode(reader.readBytes())
                    5 -> ustreamerConfig = reader.readBytes()
                    16 -> preferredAudioFormatIds += FormatId.decode(reader.readBytes())
                    19 -> {
                        val ctxReader = ProtoReader(reader.readBytes())
                        while (ctxReader.hasRemaining()) {
                            val ctxTag = ctxReader.readTag()
                            val ctxWire = ProtoReader.wireType(ctxTag)
                            when (ProtoReader.fieldNumber(ctxTag)) {
                                2 -> poToken = ctxReader.readBytes()
                                3 -> playbackCookie = ctxReader.readBytes()
                                5 -> {
                                    val entryReader = ProtoReader(ctxReader.readBytes())
                                    var ctxType = 0
                                    var ctxValue = ByteArray(0)
                                    while (entryReader.hasRemaining()) {
                                        val entryTag = entryReader.readTag()
                                        val entryWire = ProtoReader.wireType(entryTag)
                                        when (ProtoReader.fieldNumber(entryTag)) {
                                            1 -> ctxType = entryReader.readInt32()
                                            2 -> ctxValue = entryReader.readBytes()
                                            else -> entryReader.skipField(entryWire)
                                        }
                                    }
                                    sabrContexts += SabrContextUpdate(type = ctxType, value = ctxValue)
                                }
                                else -> ctxReader.skipField(ctxWire)
                            }
                        }
                    }
                    else -> reader.skipField(wire)
                }
            }

            return VideoPlaybackAbrRequest(
                clientAbrState = clientAbrState,
                selectedFormatIds = selectedFormatIds,
                bufferedRanges = bufferedRanges,
                videoPlaybackUstreamerConfig = ustreamerConfig,
                preferredAudioFormatIds = preferredAudioFormatIds,
                playbackCookie = playbackCookie,
                sabrContexts = sabrContexts,
                poToken = poToken
            )
        }
    }
}

/**
 * Segment header metadata preceding UMP `MEDIA` chunks (`MediaHeader`).
 * Wire fields: 1=headerId, 2=videoId, 3=itag, 4=lmt, 5=xtags, 6=startRange,
 * 8=isInitSeg, 9=sequenceNumber, 10=bitrateBps, 11=startMs, 12=durationMs,
 * 13=formatId (fallback), 14=contentLength, 15=timeRange (fallback).
 */
data class MediaHeader(
    val headerId: Int,
    val videoId: String? = null,
    val itag: Int = 0,
    val lmt: Long = 0L,
    val xtags: String? = null,
    val startRange: Long = 0L,
    val isInitSeg: Boolean = false,
    val sequenceNumber: Int = 0,
    val bitrateBps: Long = 0L,
    val startMs: Long = 0L,
    val durationMs: Long = 0L,
    val contentLength: Long = 0L
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        writeInt32(1, headerId)
        if (!videoId.isNullOrEmpty()) writeString(2, videoId)
        if (itag != 0) writeInt32(3, itag)
        if (lmt != 0L) writeInt64(4, lmt)
        if (!xtags.isNullOrEmpty()) writeString(5, xtags)
        if (startRange != 0L) writeInt64(6, startRange)
        if (isInitSeg) writeBool(8, true)
        if (sequenceNumber != 0) writeInt32(9, sequenceNumber)
        if (bitrateBps != 0L) writeInt64(10, bitrateBps)
        if (startMs != 0L) writeInt64(11, startMs)
        if (durationMs != 0L) writeInt64(12, durationMs)
        if (contentLength != 0L) writeInt64(14, contentLength)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): MediaHeader {
            val reader = ProtoReader(bytes)
            var headerId = 0
            var videoId: String? = null
            var itag = 0
            var lmt = 0L
            var xtags: String? = null
            var startRange = 0L
            var isInitSeg = false
            var sequenceNumber = 0
            var bitrateBps = 0L
            var startMs = 0L
            var durationMs = 0L
            var contentLength = 0L
            var fallbackFormatId: FormatId? = null
            var trStartTicks = 0L
            var trDurationTicks = 0L
            var trTimescale = 0L

            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> headerId = reader.readInt32()
                    2 -> videoId = reader.readString()
                    3 -> itag = reader.readInt32()
                    4 -> lmt = reader.readVarint64()
                    5 -> xtags = reader.readString()
                    6 -> startRange = reader.readVarint64()
                    8 -> isInitSeg = reader.readBool()
                    9 -> sequenceNumber = reader.readInt32()
                    10 -> bitrateBps = reader.readVarint64()
                    11 -> startMs = reader.readVarint64()
                    12 -> durationMs = reader.readVarint64()
                    13 -> fallbackFormatId = FormatId.decode(reader.readBytes())
                    14 -> contentLength = reader.readVarint64()
                    15 -> {
                        val trReader = ProtoReader(reader.readBytes())
                        while (trReader.hasRemaining()) {
                            val trTag = trReader.readTag()
                            val trWire = ProtoReader.wireType(trTag)
                            when (ProtoReader.fieldNumber(trTag)) {
                                1 -> trStartTicks = trReader.readVarint64()
                                2 -> trDurationTicks = trReader.readVarint64()
                                3 -> trTimescale = trReader.readVarint64()
                                else -> trReader.skipField(trWire)
                            }
                        }
                    }
                    else -> reader.skipField(wire)
                }
            }

            if (itag == 0 && fallbackFormatId != null) {
                itag = fallbackFormatId.itag
            }
            if (lmt == 0L && fallbackFormatId != null) {
                lmt = fallbackFormatId.lastModified
            }
            if (xtags == null && fallbackFormatId != null) {
                xtags = fallbackFormatId.xtags
            }
            if (trTimescale > 0L) {
                if (startMs == 0L && trStartTicks > 0L) {
                    startMs = (trStartTicks * 1000L) / trTimescale
                }
                if (durationMs == 0L && trDurationTicks > 0L) {
                    durationMs = (trDurationTicks * 1000L) / trTimescale
                }
            }

            return MediaHeader(
                headerId = headerId,
                videoId = videoId,
                itag = itag,
                lmt = lmt,
                xtags = xtags,
                startRange = startRange,
                isInitSeg = isInitSeg,
                sequenceNumber = sequenceNumber,
                bitrateBps = bitrateBps,
                startMs = startMs,
                durationMs = durationMs,
                contentLength = contentLength
            )
        }
    }
}

/**
 * Server redirect instruction (`SabrRedirect`).
 * Wire fields: 1=url.
 */
data class SabrRedirect(
    val url: String
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (url.isNotEmpty()) writeString(1, url)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): SabrRedirect {
            val reader = ProtoReader(bytes)
            var url = ""
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> url = reader.readString()
                    else -> reader.skipField(wire)
                }
            }
            return SabrRedirect(url = url)
        }
    }
}

/**
 * Server protocol error frame (`SabrError`).
 * Wire fields: 1=type, 2=code.
 */
data class SabrError(
    val type: String? = null,
    val code: Int = 0
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (!type.isNullOrEmpty()) writeString(1, type)
        if (code != 0) writeInt32(2, code)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): SabrError {
            val reader = ProtoReader(bytes)
            var type: String? = null
            var code = 0
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> type = reader.readString()
                    2 -> code = reader.readInt32()
                    else -> reader.skipField(wire)
                }
            }
            return SabrError(type = type, code = code)
        }
    }
}

/**
 * Server PO-Token / attestation requirement status (`StreamProtectionStatus`).
 * Wire fields: 1=status (1=OK, 2=ATTESTATION_PENDING, 3=ATTESTATION_REQUIRED), 2=maxRetries.
 */
data class StreamProtectionStatus(
    val status: Int,
    val maxRetries: Int = 0
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (status != 0) writeInt32(1, status)
        if (maxRetries != 0) writeInt32(2, maxRetries)
    }.toByteArray()

    companion object {
        const val STATUS_OK = 1
        const val STATUS_ATTESTATION_PENDING = 2
        const val STATUS_ATTESTATION_REQUIRED = 3

        fun decode(bytes: ByteArray): StreamProtectionStatus {
            val reader = ProtoReader(bytes)
            var status = 0
            var maxRetries = 0
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> status = reader.readInt32()
                    2 -> maxRetries = reader.readInt32()
                    else -> reader.skipField(wire)
                }
            }
            return StreamProtectionStatus(status = status, maxRetries = maxRetries)
        }
    }
}

/**
 * Server pacing and cookie update for subsequent SABR requests (`NextRequestPolicy`).
 * Wire fields: 1=targetAudioReadaheadMs, 4=backoffTimeMs, 7=playbackCookie.
 */
data class NextRequestPolicy(
    val targetAudioReadaheadMs: Int = 0,
    val backoffTimeMs: Int = 0,
    val playbackCookie: ByteArray? = null
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (targetAudioReadaheadMs != 0) writeInt32(1, targetAudioReadaheadMs)
        if (backoffTimeMs != 0) writeInt32(4, backoffTimeMs)
        if (playbackCookie != null && playbackCookie.isNotEmpty()) {
            writeBytes(7, playbackCookie)
        }
    }.toByteArray()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NextRequestPolicy) return false
        return targetAudioReadaheadMs == other.targetAudioReadaheadMs &&
            backoffTimeMs == other.backoffTimeMs &&
            playbackCookie.contentEqualsNullable(other.playbackCookie)
    }

    override fun hashCode(): Int {
        var result = targetAudioReadaheadMs
        result = 31 * result + backoffTimeMs
        result = 31 * result + (playbackCookie?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        fun decode(bytes: ByteArray): NextRequestPolicy {
            val reader = ProtoReader(bytes)
            var targetAudioReadaheadMs = 0
            var backoffTimeMs = 0
            var playbackCookie: ByteArray? = null
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> targetAudioReadaheadMs = reader.readInt32()
                    4 -> backoffTimeMs = reader.readInt32()
                    7 -> playbackCookie = reader.readBytes()
                    else -> reader.skipField(wire)
                }
            }
            return NextRequestPolicy(
                targetAudioReadaheadMs = targetAudioReadaheadMs,
                backoffTimeMs = backoffTimeMs,
                playbackCookie = playbackCookie
            )
        }
    }
}

/**
 * Format boundary metadata sent by the server (`FormatInitializationMetadata`).
 * Wire fields: 1=videoId, 2=formatId, 3=endTimeMs, 4=endSegmentNumber, 5=mimeType,
 * 9=durationUnits, 10=durationTimescale.
 */
data class FormatInitializationMetadata(
    val videoId: String? = null,
    val formatId: FormatId? = null,
    val endTimeMs: Long = 0L,
    val endSegmentNumber: Long = 0L,
    val mimeType: String? = null,
    val durationUnits: Long = 0L,
    val durationTimescale: Long = 0L
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        if (!videoId.isNullOrEmpty()) writeString(1, videoId)
        if (formatId != null) writeBytes(2, formatId.encode())
        if (endTimeMs != 0L) writeInt64(3, endTimeMs)
        if (endSegmentNumber != 0L) writeInt64(4, endSegmentNumber)
        if (!mimeType.isNullOrEmpty()) writeString(5, mimeType)
        if (durationUnits != 0L) writeInt64(9, durationUnits)
        if (durationTimescale != 0L) writeInt64(10, durationTimescale)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): FormatInitializationMetadata {
            val reader = ProtoReader(bytes)
            var videoId: String? = null
            var formatId: FormatId? = null
            var endTimeMs = 0L
            var endSegmentNumber = 0L
            var mimeType: String? = null
            var durationUnits = 0L
            var durationTimescale = 0L
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> videoId = reader.readString()
                    2 -> formatId = FormatId.decode(reader.readBytes())
                    3 -> endTimeMs = reader.readVarint64()
                    4 -> endSegmentNumber = reader.readVarint64()
                    5 -> mimeType = reader.readString()
                    9 -> durationUnits = reader.readVarint64()
                    10 -> durationTimescale = reader.readVarint64()
                    else -> reader.skipField(wire)
                }
            }
            return FormatInitializationMetadata(
                videoId = videoId,
                formatId = formatId,
                endTimeMs = endTimeMs,
                endSegmentNumber = endSegmentNumber,
                mimeType = mimeType,
                durationUnits = durationUnits,
                durationTimescale = durationTimescale
            )
        }
    }
}

/**
 * Policy controlling which SABR contexts should be started, stopped, or discarded (`SabrContextSendingPolicy`).
 * Wire fields: 1=startPolicy, 2=stopPolicy, 3=discardPolicy.
 */
data class SabrContextSendingPolicy(
    val startPolicy: List<Int> = emptyList(),
    val stopPolicy: List<Int> = emptyList(),
    val discardPolicy: List<Int> = emptyList()
) {
    fun encode(): ByteArray = ProtoWriter().apply {
        for (id in startPolicy) writeInt32(1, id)
        for (id in stopPolicy) writeInt32(2, id)
        for (id in discardPolicy) writeInt32(3, id)
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): SabrContextSendingPolicy {
            val reader = ProtoReader(bytes)
            val start = mutableListOf<Int>()
            val stop = mutableListOf<Int>()
            val discard = mutableListOf<Int>()
            while (reader.hasRemaining()) {
                val tag = reader.readTag()
                val wire = ProtoReader.wireType(tag)
                when (ProtoReader.fieldNumber(tag)) {
                    1 -> if (wire == ProtoWireType.LENGTH_DELIMITED) start += reader.readPackedInt32List() else start += reader.readInt32()
                    2 -> if (wire == ProtoWireType.LENGTH_DELIMITED) stop += reader.readPackedInt32List() else stop += reader.readInt32()
                    3 -> if (wire == ProtoWireType.LENGTH_DELIMITED) discard += reader.readPackedInt32List() else discard += reader.readInt32()
                    else -> reader.skipField(wire)
                }
            }
            return SabrContextSendingPolicy(startPolicy = start, stopPolicy = stop, discardPolicy = discard)
        }
    }
}

private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean =
    if (this == null) other == null else other != null && this.contentEquals(other)
