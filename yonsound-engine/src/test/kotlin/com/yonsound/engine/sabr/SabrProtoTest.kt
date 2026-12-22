/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SabrProtoTest {

    @Test
    fun `VideoPlaybackAbrRequest round-trips audio-only fields and streamer context`() {
        val format = FormatId(itag = 251, lastModified = 1712345678901234L, xtags = "acont=original")
        val buffered = BufferedRange(
            formatId = format,
            startTimeMs = 0L,
            durationMs = 10_000L,
            startSegmentIndex = 1,
            endSegmentIndex = 2
        )
        val request = VideoPlaybackAbrRequest(
            clientAbrState = ClientAbrState(
                playerTimeMs = 10_000L,
                enabledTrackTypesBitfield = ClientAbrState.AUDIO_ONLY_TRACK_TYPE,
                playbackRate = 1.25f,
                drcEnabled = true
            ),
            selectedFormatIds = listOf(format),
            bufferedRanges = listOf(buffered),
            videoPlaybackUstreamerConfig = byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D),
            preferredAudioFormatIds = listOf(format),
            playbackCookie = byteArrayOf(0x11, 0x22, 0x33),
            sabrContexts = listOf(
                SabrContextUpdate(type = 4, value = byteArrayOf(0x55, 0x66)),
                SabrContextUpdate(type = 9, value = byteArrayOf(0x77))
            ),
            poToken = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        )

        val encoded = request.encode()
        val decoded = VideoPlaybackAbrRequest.decode(encoded)

        assertEquals(request, decoded)
        assertEquals(1, decoded.clientAbrState.enabledTrackTypesBitfield)
        assertEquals(10_000L, decoded.clientAbrState.playerTimeMs)
        assertEquals(1.25f, decoded.clientAbrState.playbackRate, 0.0001f)
        assertEquals(true, decoded.clientAbrState.drcEnabled)
    }

    @Test
    fun `MediaHeader round-trips all fields and supports fallback formatId and timeRange`() {
        val original = MediaHeader(
            headerId = 7,
            videoId = "GtUVQei3nX4",
            itag = 140,
            lmt = 1700000000000000L,
            xtags = "lang=en",
            startRange = 4096L,
            isInitSeg = false,
            sequenceNumber = 3,
            bitrateBps = 128_000L,
            startMs = 20_000L,
            durationMs = 10_000L,
            contentLength = 160_000L
        )
        assertEquals(original, MediaHeader.decode(original.encode()))

        // Verify fallback decoding when server sends field 13 (FormatId) & field 15 (TimeRange)
        val wireWithFallbacks = ProtoWriter().apply {
            writeInt32(1, 12)
            writeString(2, "eVRbaYq5Aw4")
            writeBytes(13, FormatId(itag = 251, lastModified = 987654321L, xtags = "drc=1").encode())
            writeMessage(15) {
                writeInt64(1, 480_000L) // start_ticks
                writeInt64(2, 240_000L) // duration_ticks
                writeInt64(3, 48_000L)  // timescale (48 kHz -> 10s start, 5s duration)
            }
        }.toByteArray()

        val parsed = MediaHeader.decode(wireWithFallbacks)
        assertEquals(12, parsed.headerId)
        assertEquals("eVRbaYq5Aw4", parsed.videoId)
        assertEquals(251, parsed.itag)
        assertEquals(987654321L, parsed.lmt)
        assertEquals("drc=1", parsed.xtags)
        assertEquals(10_000L, parsed.startMs)
        assertEquals(5_000L, parsed.durationMs)
    }

    @Test
    fun `control messages round-trip cleanly`() {
        val redirect = SabrRedirect("https://rr1---sn-test.googlevideo.com/videoplayback?sabr=1")
        assertEquals(redirect, SabrRedirect.decode(redirect.encode()))

        val error = SabrError(type = "SABR_SESSION_EXPIRED", code = 410)
        assertEquals(error, SabrError.decode(error.encode()))

        val ctxUpdate = SabrContextUpdate(
            type = 5,
            scope = 2,
            value = byteArrayOf(1, 2, 3, 4),
            sendByDefault = true,
            writePolicy = SabrContextUpdate.WRITE_POLICY_KEEP_EXISTING
        )
        assertEquals(ctxUpdate, SabrContextUpdate.decode(ctxUpdate.encode()))

        val sps = StreamProtectionStatus(
            status = StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED,
            maxRetries = 2
        )
        assertEquals(sps, StreamProtectionStatus.decode(sps.encode()))

        val policy = NextRequestPolicy(
            targetAudioReadaheadMs = 25_000,
            backoffTimeMs = 500,
            playbackCookie = byteArrayOf(0x01, 0x02, 0x03)
        )
        assertEquals(policy, NextRequestPolicy.decode(policy.encode()))

        val meta = FormatInitializationMetadata(
            videoId = "GtUVQei3nX4",
            formatId = FormatId(itag = 140, lastModified = 12345L),
            endTimeMs = 210_000L,
            endSegmentNumber = 21L,
            mimeType = "audio/mp4",
            durationUnits = 210_000L,
            durationTimescale = 1_000L
        )
        assertEquals(meta, FormatInitializationMetadata.decode(meta.encode()))

        val sendingPolicy = SabrContextSendingPolicy(
            startPolicy = listOf(1, 2),
            stopPolicy = listOf(3),
            discardPolicy = listOf(4, 5)
        )
        assertEquals(sendingPolicy, SabrContextSendingPolicy.decode(sendingPolicy.encode()))
    }

    @Test
    fun `decoder cleanly skips unknown fields across all protobuf wire types`() {
        val wire = ProtoWriter().apply {
            writeInt64(99, 123456789L)               // unknown varint (wire 0)
            writeFixed64(100, 0x1122334455667788L)   // unknown fixed64 (wire 1)
            writeInt32(1, 15_000)                    // known NextRequestPolicy.targetAudioReadaheadMs
            writeString(101, "ignored-future-field") // unknown length-delimited (wire 2)
            writeFixed32(102, 0xAABBCCDD.toInt())    // unknown fixed32 (wire 5)
            writeInt32(4, 750)                       // known NextRequestPolicy.backoffTimeMs
            writeBytes(7, byteArrayOf(9, 8, 7))      // known NextRequestPolicy.playbackCookie
        }.toByteArray()

        val decoded = NextRequestPolicy.decode(wire)
        assertEquals(15_000, decoded.targetAudioReadaheadMs)
        assertEquals(750, decoded.backoffTimeMs)
        assertArrayEquals(byteArrayOf(9, 8, 7), decoded.playbackCookie)
    }
}
