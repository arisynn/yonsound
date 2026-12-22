/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.yonsound.engine.sabr

import com.yonsound.engine.api.SabrStreamDescriptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64

class SabrAudioSessionTest {

    private fun testDescriptor(
        url: String = "https://rr1---sn-test.googlevideo.com/videoplayback?sabr=1",
        preferredItag: Int? = 251,
        bitrateKbps: Int = 128,
        durationMs: Long = 0L
    ): SabrStreamDescriptor = SabrStreamDescriptor(
        trackId = "GtUVQei3nX4",
        serverAbrStreamingUrl = url,
        ustreamerConfigBase64 = Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(1, 2, 3, 4)),
        sourceClient = "IOS",
        preferredItag = preferredItag,
        mimeType = "audio/webm",
        bitrateKbps = bitrateKbps,
        durationMs = durationMs,
        requestHeaders = mapOf("User-Agent" to "YonSound-Test/1.2")
    )

    private fun umpPayload(block: ByteArrayOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().apply(block).toByteArray()

    private fun mediaPartBytes(headerId: Int, audio: ByteArray): ByteArray =
        UmpReader.encodeUmpVarInt(headerId.toLong()) + audio

    private fun mockHttpClient(handler: (Request, VideoPlaybackAbrRequest) -> Pair<Int, ByteArray>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                val decodedReq = VideoPlaybackAbrRequest.decode(buf.readByteArray())
                val (code, bodyBytes) = handler(req, decodedReq)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(bodyBytes.toResponseBody("application/vnd.yt-ump".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun `streams init segment and audio chunks while ignoring video parts until endSegmentNumber`() {
        val initBytes = "INIT-OPUS".toByteArray()
        val seg1Bytes = "AUDIO-SEG-1".toByteArray()
        val seg2Bytes = "AUDIO-SEG-2".toByteArray()
        val videoBytes = "IGNORED-VIDEO".toByteArray()

        val seenRequests = mutableListOf<VideoPlaybackAbrRequest>()
        val seenRn = mutableListOf<String?>()
        val seenVisitor = mutableListOf<String?>()
        var callCount = 0

        val http = mockHttpClient { req, abr ->
            seenRequests += abr
            seenRn += req.url.queryParameter("rn")
            seenVisitor += req.header("X-Goog-Visitor-Id")
            callCount++

            if (callCount == 1) {
                200 to umpPayload {
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.FORMAT_INITIALIZATION_METADATA,
                        FormatInitializationMetadata(
                            videoId = "GtUVQei3nX4",
                            formatId = FormatId(itag = 251, lastModified = 1000L),
                            endSegmentNumber = 2L,
                            mimeType = "audio/webm"
                        ).encode()
                    )
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 1, itag = 251, lmt = 1000L, isInitSeg = true).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, initBytes))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))

                    // Stray video part that must be filtered out in audio-only mode.
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 99, itag = 248, sequenceNumber = 1).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(99, videoBytes))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(99))

                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(
                            headerId = 2,
                            itag = 251,
                            lmt = 1000L,
                            sequenceNumber = 1,
                            startMs = 0L,
                            durationMs = 5_000L
                        ).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(2, seg1Bytes))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(2))
                }
            } else {
                200 to umpPayload {
                    // Server re-sends init segment; session must NOT duplicate it into output bytes.
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 3, itag = 251, lmt = 1000L, isInitSeg = true).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(3, initBytes))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(3))

                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(
                            headerId = 4,
                            itag = 251,
                            lmt = 1000L,
                            sequenceNumber = 2,
                            startMs = 5_000L,
                            durationMs = 5_000L
                        ).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(4, seg2Bytes))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(4))
                }
            }
        }

        val session = SabrAudioSession(
            descriptor = testDescriptor(),
            okHttpClient = http,
            visitorData = "CgttestVisitor123"
        )

        val chunk1 = session.fetchNextChunk()
        assertTrue(chunk1.initSegmentIncluded)
        assertFalse(chunk1.isComplete)
        assertArrayEquals(initBytes + seg1Bytes, chunk1.audioBytes)
        assertArrayEquals(initBytes, session.initSegment)
        assertEquals(5_000L, session.currentPlayerTimeMs)

        val chunk2 = session.fetchNextChunk()
        assertFalse(chunk2.initSegmentIncluded)
        assertTrue(chunk2.isComplete)
        assertArrayEquals(seg2Bytes, chunk2.audioBytes)
        assertEquals(10_000L, session.currentPlayerTimeMs)

        assertEquals(listOf("0", "1"), seenRn)
        assertEquals(listOf("CgttestVisitor123", "CgttestVisitor123"), seenVisitor)
        assertEquals(1, seenRequests[0].clientAbrState.enabledTrackTypesBitfield)
        assertEquals(5_000L, seenRequests[1].clientAbrState.playerTimeMs)
        assertEquals(1, seenRequests[1].bufferedRanges.size)
        assertEquals(1, seenRequests[1].bufferedRanges[0].endSegmentIndex)
    }

    @Test
    fun `follows valid SabrRedirect and rejects untrusted redirect hosts`() {
        val redirectTarget = "https://rr2---sn-edge.googlevideo.com/videoplayback?sabr=1&redir=1"
        val seenHosts = mutableListOf<String>()
        var count = 0

        val http = mockHttpClient { req, _ ->
            seenHosts += req.url.host
            count++
            if (count == 1) {
                200 to umpPayload {
                    UmpReader.writeUmpPart(this, UmpPartType.SABR_REDIRECT, SabrRedirect(redirectTarget).encode())
                }
            } else {
                200 to umpPayload {
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 1, itag = 251, contentLength = 4L).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, byteArrayOf(1, 2, 3, 4)))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))
                }
            }
        }

        val session = SabrAudioSession(descriptor = testDescriptor(), okHttpClient = http)
        val chunk = session.fetchNextChunk()
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), chunk.audioBytes)
        assertEquals(listOf("rr1---sn-test.googlevideo.com", "rr2---sn-edge.googlevideo.com"), seenHosts)
        assertEquals(redirectTarget, session.currentStreamingUrl)

        // Untrusted redirect host must be blocked immediately.
        val evilHttp = mockHttpClient { _, _ ->
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.SABR_REDIRECT,
                    SabrRedirect("https://evil.example.com/steal").encode()
                )
            }
        }
        val evilSession = SabrAudioSession(descriptor = testDescriptor(), okHttpClient = evilHttp)
        try {
            evilSession.fetchNextChunk()
            fail("Expected SabrProtocolException for untrusted redirect host")
        } catch (e: SabrProtocolException) {
            assertEquals(403, e.errorCode)
        }
    }

    @Test
    fun `persists SabrContextUpdate and NextRequestPolicy playbackCookie across requests`() {
        val cookie1 = byteArrayOf(0x0A, 0x0B, 0x0C)
        val ctxValue = byteArrayOf(0x41, 0x42)
        val capturedRequests = mutableListOf<VideoPlaybackAbrRequest>()
        val sleptMs = mutableListOf<Long>()
        var round = 0

        val http = mockHttpClient { _, abr ->
            capturedRequests += abr
            round++
            when (round) {
                1 -> 200 to umpPayload {
                    // Control-only handshake round with backoff, cookie, and context update.
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.NEXT_REQUEST_POLICY,
                        NextRequestPolicy(
                            targetAudioReadaheadMs = 20_000,
                            backoffTimeMs = 150,
                            playbackCookie = cookie1
                        ).encode()
                    )
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.SABR_CONTEXT_UPDATE,
                        SabrContextUpdate(type = 7, value = ctxValue, sendByDefault = true).encode()
                    )
                }
                2 -> 200 to umpPayload {
                    // Discard context 7 for future requests and deliver audio.
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.SABR_CONTEXT_SENDING_POLICY,
                        SabrContextSendingPolicy(discardPolicy = listOf(7)).encode()
                    )
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 1, itag = 251, sequenceNumber = 1, durationMs = 5_000L).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, byteArrayOf(9, 9)))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))
                }
                else -> 200 to umpPayload {
                    UmpReader.writeUmpPart(
                        this,
                        UmpPartType.MEDIA_HEADER,
                        MediaHeader(headerId = 2, itag = 251, sequenceNumber = 2, startMs = 5_000L, durationMs = 5_000L).encode()
                    )
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(2, byteArrayOf(8, 8)))
                    UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(2))
                }
            }
        }

        val session = SabrAudioSession(
            descriptor = testDescriptor(durationMs = 10_000L),
            okHttpClient = http,
            sleeper = { sleptMs += it }
        )

        val chunk1 = session.fetchNextChunk()
        assertArrayEquals(byteArrayOf(9, 9), chunk1.audioBytes)
        assertEquals(listOf(150L), sleptMs)
        assertArrayEquals(cookie1, capturedRequests[1].playbackCookie)
        assertEquals(1, capturedRequests[1].sabrContexts.size)
        assertEquals(7, capturedRequests[1].sabrContexts[0].type)
        assertArrayEquals(ctxValue, capturedRequests[1].sabrContexts[0].value)

        // Third request still carries cookie1, while discarded context 7 is gone.
        val chunk2 = session.fetchNextChunk()
        assertArrayEquals(byteArrayOf(8, 8), chunk2.audioBytes)
        assertTrue(chunk2.isComplete)
        assertArrayEquals(cookie1, capturedRequests[2].playbackCookie)
        assertTrue(capturedRequests[2].sabrContexts.isEmpty())
    }

    @Test
    fun `sps 1 and 2 succeed while sps 3 aborts immediately without poToken`() {
        val reportedStatuses = mutableListOf<Int>()

        // sps == 2 (optional attestation) still succeeds anonymously.
        val sps2Http = mockHttpClient { _, _ ->
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.STREAM_PROTECTION_STATUS,
                    StreamProtectionStatus(status = StreamProtectionStatus.STATUS_ATTESTATION_PENDING).encode()
                )
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.MEDIA_HEADER,
                    MediaHeader(headerId = 1, itag = 251, contentLength = 2L).encode()
                )
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, byteArrayOf(5, 6)))
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))
            }
        }
        val okSession = SabrAudioSession(
            descriptor = testDescriptor(),
            okHttpClient = sps2Http,
            onProtectionStatus = { reportedStatuses += it }
        )
        val okChunk = okSession.fetchNextChunk()
        assertEquals(2, okChunk.protectionStatus)
        assertArrayEquals(byteArrayOf(5, 6), okChunk.audioBytes)
        assertEquals(listOf(2), reportedStatuses)

        // sps == 3 without PO-Token throws SabrProtectionException immediately (no retry).
        var sps3Calls = 0
        val sps3Http = mockHttpClient { _, _ ->
            sps3Calls++
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.STREAM_PROTECTION_STATUS,
                    StreamProtectionStatus(status = StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED).encode()
                )
            }
        }
        reportedStatuses.clear()
        val blockedSession = SabrAudioSession(
            descriptor = testDescriptor(),
            okHttpClient = sps3Http,
            onProtectionStatus = { reportedStatuses += it }
        )
        try {
            blockedSession.fetchNextChunk(poTokenBytes = null)
            fail("Expected SabrProtectionException when sps == 3 without PO-Token")
        } catch (e: SabrProtectionException) {
            assertEquals(3, e.status)
        }
        assertEquals(1, sps3Calls)
        assertEquals(listOf(3), reportedStatuses)
        assertEquals(3, blockedSession.lastProtectionStatus)

        // sps == 3 WITH PO-Token does not abort and forwards token in request.
        var capturedToken: ByteArray? = null
        val sps3WithTokenHttp = mockHttpClient { _, abr ->
            capturedToken = abr.poToken
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.STREAM_PROTECTION_STATUS,
                    StreamProtectionStatus(status = StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED).encode()
                )
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.MEDIA_HEADER,
                    MediaHeader(headerId = 1, itag = 251, contentLength = 2L).encode()
                )
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, byteArrayOf(7, 8)))
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))
            }
        }
        val tokenBytes = byteArrayOf(0xCA.toByte(), 0xFE.toByte())
        val authedSession = SabrAudioSession(descriptor = testDescriptor(), okHttpClient = sps3WithTokenHttp)
        val authedChunk = authedSession.fetchNextChunk(poTokenBytes = tokenBytes)
        assertArrayEquals(tokenBytes, capturedToken)
        assertArrayEquals(byteArrayOf(7, 8), authedChunk.audioBytes)
    }

    @Test
    fun `seekToByteOffset estimates playerTimeMs from bitrate and sends updated playerTimeMs`() {
        val seenTimes = mutableListOf<Long>()
        val http = mockHttpClient { _, abr ->
            seenTimes += abr.clientAbrState.playerTimeMs
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.MEDIA_HEADER,
                    MediaHeader(
                        headerId = 1,
                        itag = 251,
                        sequenceNumber = 3,
                        startMs = abr.clientAbrState.playerTimeMs,
                        durationMs = 5_000L
                    ).encode()
                )
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA, mediaPartBytes(1, byteArrayOf(1, 2)))
                UmpReader.writeUmpPart(this, UmpPartType.MEDIA_END, UmpReader.encodeUmpVarInt(1))
            }
        }

        // 128 kbps = 16,000 bytes/sec -> 160,000 bytes == 10,000 ms
        val session = SabrAudioSession(
            descriptor = testDescriptor(bitrateKbps = 128, durationMs = 60_000L),
            okHttpClient = http
        )
        val estimatedMs = session.seekToByteOffset(160_000L)
        assertEquals(10_000L, estimatedMs)
        assertEquals(10_000L, session.currentPlayerTimeMs)

        session.fetchNextChunk()
        assertEquals(listOf(10_000L), seenTimes)

        // Byte offset beyond duration clamps cleanly to durationMs.
        assertEquals(60_000L, session.seekToByteOffset(5_000_000L))
    }

    @Test
    fun `SABR_ERROR frame throws SabrProtocolException with server code`() {
        val http = mockHttpClient { _, _ ->
            200 to umpPayload {
                UmpReader.writeUmpPart(
                    this,
                    UmpPartType.SABR_ERROR,
                    SabrError(type = "STREAM_EXPIRED", code = 410).encode()
                )
            }
        }
        val session = SabrAudioSession(descriptor = testDescriptor(), okHttpClient = http)
        try {
            session.fetchNextChunk()
            fail("Expected SabrProtocolException on SABR_ERROR frame")
        } catch (e: SabrProtocolException) {
            assertEquals(410, e.errorCode)
        }
    }
}
