package com.yonsound.engine.playback

import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.SabrStreamDescriptor
import com.yonsound.engine.local.FlacMetadataReader
import com.yonsound.engine.local.LocalLyricsReader
import com.yonsound.engine.sabr.SabrAudioSession
import com.yonsound.engine.sabr.SabrProtectionException
import com.yonsound.engine.sabr.StreamProtectionStatus
import com.yonsound.engine.sabr.UmpPartType
import com.yonsound.engine.sabr.UmpReader
import com.yonsound.engine.session.isAllowedGoogleAuthHost
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Beta2AuditFixesTest {

    @Test
    fun `computeEffectiveVolume multiplies normalization, ducking, sleep fade, and crossfade without clobbering`() {
        // Normal playback
        assertEquals(1.0f, MediaServiceAudioEffects.computeEffectiveVolume(1.0f, isDucked = false), 0.001f)
        // ReplayGain attenuation + ducking keeps attenuated duck floor
        assertEquals(0.20f, MediaServiceAudioEffects.computeEffectiveVolume(0.8f, isDucked = true), 0.001f)
        // Sleep fade restores to 1.0f while ducked -> ducking stays intact!
        assertEquals(
            0.20f,
            MediaServiceAudioEffects.computeEffectiveVolume(0.8f, isDucked = true, sleepFadeFactor = 1.0f),
            0.001f
        )
        // Crossfade 0.5f while ducked + normalized -> all three combine cleanly
        assertEquals(
            0.10f,
            MediaServiceAudioEffects.computeEffectiveVolume(0.8f, isDucked = true, sleepFadeFactor = 1.0f, crossfadeFactor = 0.5f),
            0.001f
        )
        // Sleep fade reaches 0f cleanly even while ducked
        assertEquals(
            0.0f,
            MediaServiceAudioEffects.computeEffectiveVolume(0.8f, isDucked = true, sleepFadeFactor = 0.0f),
            0.001f
        )
    }

    @Test
    fun `isValidShufflePermutation validates permutations strictly`() {
        assertTrue(isValidShufflePermutation(intArrayOf(2, 0, 1), 3))
        assertFalse(isValidShufflePermutation(intArrayOf(0, 0, 1), 3))
        assertFalse(isValidShufflePermutation(intArrayOf(0, 1), 3))
        assertFalse(isValidShufflePermutation(intArrayOf(0, 1, 3), 3))
    }

    @Test
    fun `StreamFormatFingerprint detects container and itag changes during mid-stream recovery`() {
        val opusA = ResolvedStream(
            trackId = "track123456",
            url = "https://rr1---sn-a.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm",
            mimeType = "audio/webm; codecs=\"opus\"",
            bitrateKbps = 128,
            expiresAtEpochMs = System.currentTimeMillis() + 60_000L,
            sourceClient = "ANDROID"
        )
        val opusB = opusA.copy(
            url = "https://rr2---sn-b.googlevideo.com/videoplayback?itag=251&expire=9999999"
        )
        val aac = opusA.copy(
            url = "https://rr3---sn-c.googlevideo.com/videoplayback?itag=140&mime=audio%2Fmp4",
            mimeType = "audio/mp4; codecs=\"mp4a.40.2\""
        )
        assertEquals(StreamFormatFingerprint.from(opusA), StreamFormatFingerprint.from(opusB))
        assertNotEquals(StreamFormatFingerprint.from(opusA), StreamFormatFingerprint.from(aac))
    }

    @Test
    fun `SabrAudioSession throws SabrProtectionException when sps 3 returns zero audio even with non-empty expired token`() {
        val umpBytes = ByteArrayOutputStream().apply {
            UmpReader.writeUmpPart(
                this,
                UmpPartType.STREAM_PROTECTION_STATUS,
                StreamProtectionStatus(status = StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED).encode()
            )
        }.toByteArray()

        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(umpBytes.toResponseBody("application/vnd.yt-ump".toMediaType()))
                    .build()
            }
            .build()

        val descriptor = SabrStreamDescriptor(
            trackId = "dQw4w9WgXcQ",
            serverAbrStreamingUrl = "https://rr1---sn-test.googlevideo.com/videoplayback?sabr=1",
            ustreamerConfigBase64 = "CgR0ZXN0",
            sourceClient = "WEB_REMIX",
            preferredItag = 251,
            mimeType = "audio/webm; codecs=\"opus\"",
            bitrateKbps = 128,
            durationMs = 10_000L
        )

        val session = SabrAudioSession(
            descriptor = descriptor,
            okHttpClient = http
        )

        try {
            session.fetchNextChunk(poTokenBytes = byteArrayOf(0x01, 0x02, 0x03)) // Non-empty expired token!
            fail("Expected SabrProtectionException so expired PO-Token gets invalidated")
        } catch (ex: SabrProtectionException) {
            assertEquals(StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED, ex.status)
        }
    }

    @Test
    fun `FlacMetadataReader skips ID3v2_4 footer (+10 bytes) before fLaC marker`() {
        val out = ByteArrayOutputStream()
        // ID3v2.4 header with footer flag (0x10) and 4 bytes of tag body + 10 bytes footer
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0x10, 0, 0, 0, 4))
        out.write(ByteArray(4)) // ID3 body
        out.write(ByteArray(10)) // ID3v2.4 footer
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        // Minimal STREAMINFO (last block = 0x80 | 0, length = 34)
        out.write(byteArrayOf(0x80.toByte(), 0, 0, 34))
        val streamInfo = ByteArray(34)
        val sr = 48_000
        streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
        streamInfo[12] = ((sr and 0x0F) shl 4).toByte()
        out.write(streamInfo)

        val meta = FlacMetadataReader.read(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(meta)
        assertEquals(48_000, meta!!.sampleRateHz)
    }

    @Test
    fun `LocalLyricsReader decodes MP4 ©lyr UTF-16BE when dataType is 2`() {
        val text = "Halo Dunia 🎵"
        val utf16Bytes = text.toByteArray(Charsets.UTF_16BE)

        fun box(type: ByteArray, payload: ByteArray): ByteArray {
            val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
            buf.putInt(8 + payload.size)
            buf.put(type)
            buf.put(payload)
            return buf.array()
        }

        val dataPayload = ByteBuffer.allocate(8 + utf16Bytes.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(2) // dataType == 2 (UTF-16BE)
            putInt(0) // locale
            put(utf16Bytes)
        }.array()
        val dataBox = box("data".toByteArray(Charsets.ISO_8859_1), dataPayload)
        val lyrBox = box(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), dataBox)
        val ilstBox = box("ilst".toByteArray(Charsets.ISO_8859_1), lyrBox)
        val metaPayload = ByteArray(4) + ilstBox
        val metaBox = box("meta".toByteArray(Charsets.ISO_8859_1), metaPayload)
        val udtaBox = box("udta".toByteArray(Charsets.ISO_8859_1), metaBox)
        val moovBox = box("moov".toByteArray(Charsets.ISO_8859_1), udtaBox)

        val extracted = LocalLyricsReader.readEmbeddedLyrics(ByteArrayInputStream(moovBox), "MP4")
        assertEquals(text, extracted)
    }

    @Test
    fun `isAllowedGoogleAuthHost allows Google and YouTube hosts and rejects untrusted domains`() {
        assertTrue(isAllowedGoogleAuthHost("accounts.google.com"))
        assertTrue(isAllowedGoogleAuthHost("music.youtube.com"))
        assertTrue(isAllowedGoogleAuthHost("www.youtube.com"))
        assertTrue(isAllowedGoogleAuthHost("accounts.google.co.id"))
        assertTrue(isAllowedGoogleAuthHost("ssl.gstatic.com"))

        assertFalse(isAllowedGoogleAuthHost("evil.example.com"))
        assertFalse(isAllowedGoogleAuthHost("google.com.evil.net"))
        assertFalse(isAllowedGoogleAuthHost("notyoutube.com"))
        assertFalse(isAllowedGoogleAuthHost(""))
        assertFalse(isAllowedGoogleAuthHost(null))
    }
}
