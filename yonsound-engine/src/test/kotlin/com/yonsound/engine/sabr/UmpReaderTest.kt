/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class UmpReaderTest {

    @Test
    fun `ump varint encodes and decodes all 1 to 5 byte boundaries accurately`() {
        val boundaryCases = listOf(
            0L to 1,
            1L to 1,
            127L to 1,
            128L to 2,
            16_383L to 2,
            16_384L to 3,
            2_097_151L to 3,
            2_097_152L to 4,
            268_435_455L to 4,
            268_435_456L to 5,
            0x7FFF_FFFFL to 5,
            0xFFFF_FFFFL to 5
        )

        for ((value, expectedByteLength) in boundaryCases) {
            val encoded = UmpReader.encodeUmpVarInt(value)
            assertEquals("Encoded length mismatch for $value", expectedByteLength, encoded.size)

            val decoded = UmpReader.readUmpVarInt(ByteArrayInputStream(encoded))
            assertEquals("Round-trip mismatch for $value", value, decoded)
        }
    }

    @Test
    fun `five-byte ump varint uses little-endian payload bytes after 0xF0 prefix`() {
        val value = 0x1234_5678L
        val encoded = UmpReader.encodeUmpVarInt(value)
        assertArrayEquals(
            byteArrayOf(0xF0.toByte(), 0x78, 0x56, 0x34, 0x12),
            encoded
        )
        assertEquals(value, UmpReader.readUmpVarInt(ByteArrayInputStream(encoded)))

        // Any prefix in 0xF0..0xFF decodes the 4 following little-endian bytes.
        val altPrefix = byteArrayOf(0xFF.toByte(), 0x78, 0x56, 0x34, 0x12)
        assertEquals(value, UmpReader.readUmpVarInt(ByteArrayInputStream(altPrefix)))
    }

    @Test
    fun `reader streams multiple parts across fragmented reads and returns null at clean EOF`() {
        val frameBytes = ByteArrayOutputStream().apply {
            UmpReader.writeUmpPart(this, UmpPartType.MEDIA_HEADER, byteArrayOf(1, 2, 3))
            UmpReader.writeUmpPart(this, UmpPartType.MEDIA, ByteArray(300) { (it % 251).toByte() })
            UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, byteArrayOf(0))
            UmpReader.writeUmpPart(this, UmpPartType.STREAM_PROTECTION_STATUS, byteArrayOf(0x08, 0x01))
        }.toByteArray()

        // Simulate choppy network reads delivering at most 7 bytes per read() call.
        val choppyStream = object : InputStream() {
            private var idx = 0
            override fun read(): Int = if (idx < frameBytes.size) frameBytes[idx++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (idx >= frameBytes.size) return -1
                val chunk = minOf(len, 7, frameBytes.size - idx)
                System.arraycopy(frameBytes, idx, b, off, chunk)
                idx += chunk
                return chunk
            }
        }

        val reader = UmpReader(choppyStream)
        val p1 = reader.readNextPart()
        val p2 = reader.readNextPart()
        val p3 = reader.readNextPart()
        val p4 = reader.readNextPart()
        val eof = reader.readNextPart()

        assertEquals(UmpPartType.MEDIA_HEADER, p1?.type)
        assertArrayEquals(byteArrayOf(1, 2, 3), p1?.data)

        assertEquals(UmpPartType.MEDIA, p2?.type)
        assertEquals(300, p2?.data?.size)

        assertEquals(UmpPartType.MEDIA_END, p3?.type)
        assertArrayEquals(byteArrayOf(0), p3?.data)

        assertEquals(UmpPartType.STREAM_PROTECTION_STATUS, p4?.type)
        assertArrayEquals(byteArrayOf(0x08, 0x01), p4?.data)

        assertNull(eof)
    }

    @Test
    fun `empty input stream returns null cleanly`() {
        val reader = UmpReader(ByteArrayInputStream(ByteArray(0)))
        assertNull(reader.readNextPart())
    }

    @Test
    fun `oversized part size is rejected to prevent OOM`() {
        val out = ByteArrayOutputStream().apply {
            UmpReader.writeUmpVarInt(this, UmpPartType.MEDIA.toLong())
            UmpReader.writeUmpVarInt(this, 2_048L)
        }.toByteArray()

        val reader = UmpReader(ByteArrayInputStream(out), maxPartSizeBytes = 1_024)
        try {
            reader.readNextPart()
            fail("Expected UmpFramingException for oversized UMP part")
        } catch (_: UmpFramingException) {
            // Expected
        }
    }

    @Test
    fun `truncated part payload throws UmpFramingException`() {
        val out = ByteArrayOutputStream().apply {
            UmpReader.writeUmpVarInt(this, UmpPartType.MEDIA.toLong())
            UmpReader.writeUmpVarInt(this, 10L)
            write(byteArrayOf(1, 2, 3, 4))
        }.toByteArray()

        val reader = UmpReader(ByteArrayInputStream(out))
        try {
            reader.readNextPart()
            fail("Expected UmpFramingException for truncated payload")
        } catch (_: UmpFramingException) {
            // Expected
        }
    }

    @Test
    fun `readHeaderIdPrefix decodes single and multi-byte headerIds`() {
        val singleByte = byteArrayOf(5, 0xAA.toByte(), 0xBB.toByte())
        val p1 = UmpReader.readHeaderIdPrefix(singleByte)
        assertEquals(5, p1.headerId)
        assertEquals(1, p1.payloadOffset)

        val header200 = UmpReader.encodeUmpVarInt(200L) + byteArrayOf(0x42)
        val p2 = UmpReader.readHeaderIdPrefix(header200)
        assertEquals(200, p2.headerId)
        assertEquals(2, p2.payloadOffset)
    }
}
