package com.yonsound.engine.local

import com.yonsound.engine.lyrics.LyricsClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LocalLyricsReaderTest {

    @Test
    fun `parses UTF-8 BOM sidecar LRC into synced TrackLyrics`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = """
            [ar:Tulus]
            [ti:Monokrom]
            [00:12.50]Lembaran foto hitam putih
            [00:18.00]Aku coba ingat lagi warna bajumu kala itu
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val raw = LocalLyricsReader.readSidecarLrc(ByteArrayInputStream(bom + body))
        assertNotNull(raw)
        val parsed = LyricsClient.parseRawLyrics(raw!!)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.lines.size)
        assertEquals(12_500L, parsed.lines[0].startsAtMs)
        assertEquals("Lembaran foto hitam putih", parsed.lines[0].text)
    }

    @Test
    fun `reads embedded LYRICS from FLAC VORBIS_COMMENT`() {
        val flac = buildMinimalFlacWithLyrics("[00:05.00]Halo dunia\n[00:10.00]Musik lokal")
        val raw = LocalLyricsReader.readEmbeddedLyrics(ByteArrayInputStream(flac), "FLAC")
        assertNotNull(raw)
        val parsed = LyricsClient.parseRawLyrics(raw!!)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.lines.size)
        assertEquals("Halo dunia", parsed.lines[0].text)
    }

    @Test
    fun `reads embedded USLT frame from MP3 ID3v2`() {
        val lyricsText = "[00:03.20]Baris pertama\n[00:08.50]Baris kedua"
        val mp3 = buildMinimalMp3WithUslt(lyricsText)
        val raw = LocalLyricsReader.readEmbeddedLyrics(ByteArrayInputStream(mp3), "MP3")
        assertNotNull(raw)
        val parsed = LyricsClient.parseRawLyrics(raw!!)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.lines.size)
        assertEquals(3_200L, parsed.lines[0].startsAtMs)
        assertEquals("Baris pertama", parsed.lines[0].text)
    }

    @Test
    fun `reads embedded c-lyr atom from M4A`() {
        val m4a = buildMinimalM4aWithLyrics("Baris polos satu\nBaris polos dua")
        val raw = LocalLyricsReader.readEmbeddedLyrics(ByteArrayInputStream(m4a), "M4A")
        assertNotNull(raw)
        val parsed = LyricsClient.parseRawLyrics(raw!!)
        assertNotNull(parsed)
        assertTrue(parsed!!.lines.isEmpty())
        assertEquals("Baris polos satu\nBaris polos dua", parsed.text)
    }

    @Test
    fun `strips Enhanced LRC word timestamps and v1 speaker prefixes`() {
        val enhanced = """
            [00:03.319]<00:03.319><00:03.319>into <00:03.887><00:03.887>you, <00:04.735><00:04.986>I <00:05.269>can <00:05.519>barely <00:06.37>breathe<00:07.94>
            [00:10.786]v1:<00:10.786>And <00:11.174><00:11.174>all <00:11.733>I <00:12.037>wanna <00:12.882>do <00:13.57><00:13.86>is <00:14.108>to <00:14.393>fall <00:14.809>in <00:15.292>deep<00:16.43>
        """.trimIndent()
        val parsed = LyricsClient.parseRawLyrics(enhanced)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.lines.size)
        assertEquals(3_319L, parsed.lines[0].startsAtMs)
        assertEquals("into you, I can barely breathe", parsed.lines[0].text)
        assertEquals(10_786L, parsed.lines[1].startsAtMs)
        assertEquals("And all I wanna do is to fall in deep", parsed.lines[1].text)
    }

    private fun buildMinimalFlacWithLyrics(lyrics: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        val vcOut = ByteArrayOutputStream()
        val vendor = "YonSound".toByteArray(Charsets.UTF_8)
        vcOut.write(intLE(vendor.size))
        vcOut.write(vendor)
        vcOut.write(intLE(1))
        val tag = "LYRICS=$lyrics".toByteArray(Charsets.UTF_8)
        vcOut.write(intLE(tag.size))
        vcOut.write(tag)
        val payload = vcOut.toByteArray()
        out.write(0x80 or 4) // isLast + VORBIS_COMMENT
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun buildMinimalMp3WithUslt(lyrics: String): ByteArray {
        val framePayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("ind".toByteArray(Charsets.US_ASCII))
            write(0) // empty descriptor null terminator
            write(lyrics.toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val frame = ByteArrayOutputStream().apply {
            write("USLT".toByteArray(Charsets.US_ASCII))
            write(intBE(framePayload.size))
            write(0)
            write(0)
            write(framePayload)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.US_ASCII))
            write(3) // v2.3
            write(0)
            write(0)
            write(synchsafe(frame.size))
            write(frame)
        }.toByteArray()
    }

    private fun buildMinimalM4aWithLyrics(lyrics: String): ByteArray {
        val textBytes = lyrics.toByteArray(Charsets.UTF_8)
        val dataBox = box("data", ByteArray(8) + textBytes)
        val lyrHeader = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val lyrBox = boxRaw(lyrHeader, dataBox)
        val ilstBox = box("ilst", lyrBox)
        val metaBox = box("meta", ByteArray(4) + ilstBox)
        val udtaBox = box("udta", metaBox)
        return box("moov", udtaBox)
    }

    private fun box(type: String, payload: ByteArray): ByteArray =
        boxRaw(type.toByteArray(Charsets.ISO_8859_1), payload)

    private fun boxRaw(typeBytes: ByteArray, payload: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(intBE(8 + payload.size))
            write(typeBytes)
            write(payload)
        }.toByteArray()

    private fun intLE(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun intBE(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
    private fun synchsafe(v: Int): ByteArray = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(),
        ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )
}
