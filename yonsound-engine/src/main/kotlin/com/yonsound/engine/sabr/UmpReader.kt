/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * UMP (Universal Media Protocol) part type identifiers for audio-only SABR streams.
 *
 * Clean-room MPL-2.0 implementation based on the open UMP wire format specification.
 */
object UmpPartType {
    const val MEDIA_HEADER = 20
    const val MEDIA = 21
    const val MEDIA_END = 22
    const val NEXT_REQUEST_POLICY = 35
    const val FORMAT_INITIALIZATION_METADATA = 42
    const val SABR_REDIRECT = 43
    const val SABR_ERROR = 44
    const val RELOAD_PLAYER_RESPONSE = 46
    const val SABR_CONTEXT_UPDATE = 57
    const val STREAM_PROTECTION_STATUS = 58
    const val SABR_CONTEXT_SENDING_POLICY = 59
}

/**
 * Framing error thrown when a UMP stream is truncated, malformed, or exceeds safe bounds.
 */
class UmpFramingException(message: String) : IOException(message)

/**
 * Single framed UMP part consisting of a numeric [type] and raw payload [data].
 */
data class UmpPart(
    val type: Int,
    val data: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UmpPart) return false
        return type == other.type && data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = type
        result = 31 * result + data.contentHashCode()
        return result
    }
}

/**
 * Parsed leading headerId varint from a UMP `MEDIA` or `MEDIA_END` payload.
 */
data class UmpMediaHeaderPrefix(
    val headerId: Int,
    val payloadOffset: Int
)

/**
 * Streaming binary UMP (Universal Media Protocol) framing reader over an [InputStream].
 *
 * Each UMP frame is encoded as:
 *   `varint(partType) + varint(partSize) + payload[partSize]`
 *
 * Enforces [maxPartSizeBytes] (default 16 MiB) to guard against OOM on corrupted responses.
 */
class UmpReader(
    private val input: InputStream,
    private val maxPartSizeBytes: Int = DEFAULT_MAX_PART_SIZE_BYTES
) {
    init {
        require(maxPartSizeBytes > 0) { "maxPartSizeBytes must be positive" }
    }

    /**
     * Reads the next framed [UmpPart], or returns `null` cleanly at EOF between parts.
     *
     * @throws UmpFramingException on truncated frames, invalid varints, or oversized parts.
     */
    fun readNextPart(): UmpPart? {
        val partType = readUmpVarInt(input)
        if (partType == EOF) return null

        val partSize = readUmpVarInt(input)
        if (partSize == EOF) {
            throw UmpFramingException("Unexpected EOF while reading UMP part size for type=$partType")
        }
        if (partSize < 0L || partSize > maxPartSizeBytes.toLong()) {
            throw UmpFramingException(
                "UMP part size $partSize exceeds maximum allowed $maxPartSizeBytes bytes (type=$partType)"
            )
        }

        val payload = readExactBytes(input, partSize.toInt(), partType.toInt())
        return UmpPart(type = partType.toInt(), data = payload)
    }

    /**
     * Reads all remaining UMP parts until clean EOF.
     */
    fun readAllParts(): List<UmpPart> {
        val parts = mutableListOf<UmpPart>()
        while (true) {
            val part = readNextPart() ?: break
            parts += part
        }
        return parts
    }

    companion object {
        const val DEFAULT_MAX_PART_SIZE_BYTES: Int = 16 * 1024 * 1024
        const val EOF: Long = -1L

        private const val MAX_VARINT_1_BYTE: Long = 0x7FL
        private const val MAX_VARINT_2_BYTE: Long = 0x3FFFL
        private const val MAX_VARINT_3_BYTE: Long = 0x1FFFFFL
        private const val MAX_VARINT_4_BYTE: Long = 0x0FFFFFFFL
        private const val MAX_VARINT_5_BYTE: Long = 0xFFFFFFFFL

        /**
         * Decodes a UMP prefix-coded variable-length unsigned integer from [input].
         *
         * Prefix rules:
         * - `< 0x80`: 1 byte (7 payload bits)
         * - `0x80..0xBF`: 2 bytes (6 low bits in byte 0 + 8 high bits in byte 1)
         * - `0xC0..0xDF`: 3 bytes (5 low bits in byte 0 + 16 high bits little-endian)
         * - `0xE0..0xEF`: 4 bytes (4 low bits in byte 0 + 24 high bits little-endian)
         * - `0xF0..0xFF`: 5 bytes (4 little-endian bytes following prefix)
         *
         * Returns [EOF] (`-1L`) if EOF is reached before the first byte; throws
         * [UmpFramingException] if EOF occurs mid-varint.
         */
        fun readUmpVarInt(input: InputStream): Long {
            val b0 = input.read()
            if (b0 == -1) return EOF

            val size = varIntLengthFromPrefix(b0)
            if (size == 1) return b0.toLong()

            if (size == 5) {
                var result = 0L
                for (i in 0 until 4) {
                    val b = input.read()
                    if (b == -1) {
                        throw UmpFramingException("Unexpected EOF in 5-byte UMP varint at byte ${i + 1}")
                    }
                    result = result or (b.toLong() shl (i * 8))
                }
                return result
            }

            var shift = 8 - size
            val mask = (1 shl shift) - 1
            var result = (b0 and mask).toLong()
            for (i in 1 until size) {
                val b = input.read()
                if (b == -1) {
                    throw UmpFramingException("Unexpected EOF in $size-byte UMP varint at byte $i")
                }
                result = result or (b.toLong() shl shift)
                shift += 8
            }
            return result
        }

        /**
         * Encodes an unsigned 32-bit integer [value] (`0..0xFFFFFFFF`) as a UMP varint.
         */
        fun writeUmpVarInt(output: OutputStream, value: Long) {
            require(value in 0L..MAX_VARINT_5_BYTE) {
                "UMP varint value out of unsigned 32-bit range: $value"
            }
            when {
                value <= MAX_VARINT_1_BYTE -> {
                    output.write(value.toInt())
                }
                value <= MAX_VARINT_2_BYTE -> {
                    output.write(0x80 or (value.toInt() and 0x3F))
                    output.write((value ushr 6).toInt() and 0xFF)
                }
                value <= MAX_VARINT_3_BYTE -> {
                    output.write(0xC0 or (value.toInt() and 0x1F))
                    output.write((value ushr 5).toInt() and 0xFF)
                    output.write((value ushr 13).toInt() and 0xFF)
                }
                value <= MAX_VARINT_4_BYTE -> {
                    output.write(0xE0 or (value.toInt() and 0x0F))
                    output.write((value ushr 4).toInt() and 0xFF)
                    output.write((value ushr 12).toInt() and 0xFF)
                    output.write((value ushr 20).toInt() and 0xFF)
                }
                else -> {
                    output.write(0xF0)
                    output.write((value and 0xFF).toInt())
                    output.write(((value ushr 8) and 0xFF).toInt())
                    output.write(((value ushr 16) and 0xFF).toInt())
                    output.write(((value ushr 24) and 0xFF).toInt())
                }
            }
        }

        /**
         * Encodes [value] as a UMP varint byte array.
         */
        fun encodeUmpVarInt(value: Long): ByteArray {
            val out = ByteArrayOutputStream(5)
            writeUmpVarInt(out, value)
            return out.toByteArray()
        }

        /**
         * Writes a single framed UMP part (`partType`, `payload.size`, `payload`) to [output].
         */
        fun writeUmpPart(output: OutputStream, partType: Int, payload: ByteArray) {
            require(partType >= 0) { "UMP partType must be non-negative: $partType" }
            writeUmpVarInt(output, partType.toLong())
            writeUmpVarInt(output, payload.size.toLong())
            output.write(payload)
        }

        /**
         * Parses the leading UMP varint `headerId` from a `MEDIA` or `MEDIA_END` part payload.
         */
        fun readHeaderIdPrefix(data: ByteArray): UmpMediaHeaderPrefix {
            if (data.isEmpty()) {
                throw UmpFramingException("Empty UMP MEDIA/MEDIA_END part payload")
            }
            val b0 = data[0].toInt() and 0xFF
            val size = varIntLengthFromPrefix(b0)
            if (data.size < size) {
                throw UmpFramingException(
                    "Truncated UMP headerId prefix: expected $size bytes, got ${data.size}"
                )
            }
            val value: Long = when (size) {
                1 -> b0.toLong()
                5 -> {
                    ((data[1].toInt() and 0xFF).toLong()) or
                        ((data[2].toInt() and 0xFF).toLong() shl 8) or
                        ((data[3].toInt() and 0xFF).toLong() shl 16) or
                        ((data[4].toInt() and 0xFF).toLong() shl 24)
                }
                else -> {
                    var shift = 8 - size
                    val mask = (1 shl shift) - 1
                    var acc = (b0 and mask).toLong()
                    for (i in 1 until size) {
                        acc = acc or ((data[i].toInt() and 0xFF).toLong() shl shift)
                        shift += 8
                    }
                    acc
                }
            }
            return UmpMediaHeaderPrefix(headerId = value.toInt(), payloadOffset = size)
        }

        internal fun varIntLengthFromPrefix(prefixByte: Int): Int = when {
            prefixByte < 0x80 -> 1
            prefixByte < 0xC0 -> 2
            prefixByte < 0xE0 -> 3
            prefixByte < 0xF0 -> 4
            else -> 5
        }

        private fun readExactBytes(input: InputStream, size: Int, partType: Int): ByteArray {
            if (size == 0) return ByteArray(0)
            val buffer = ByteArray(size)
            var offset = 0
            while (offset < size) {
                val read = input.read(buffer, offset, size - offset)
                if (read == -1) {
                    throw UmpFramingException(
                        "Truncated UMP part payload (type=$partType): expected $size bytes, got $offset"
                    )
                }
                offset += read
            }
            return buffer
        }
    }
}
