package com.yonsound.engine.local

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FlacMetadataReaderTest {

    @Test
    fun `parses STREAMINFO, VORBIS_COMMENT, and Front Cover PICTURE blocks`() {
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val flacBytes = buildSyntheticFlac(
            sampleRateHz = 44_100,
            totalSamples = 44_100L * 185L,
            comments = listOf(
                "TITLE=Monokrom",
                "ARTIST=Tulus",
                "ALBUM=Monokrom (2016)"
            ),
            pictureType = 3,
            pictureBytes = fakeCover
        )

        val meta = FlacMetadataReader.read(ByteArrayInputStream(flacBytes))
        assertNotNull(meta)
        assertEquals("Monokrom", meta!!.title)
        assertEquals("Tulus", meta.artist)
        assertEquals("Monokrom (2016)", meta.album)
        assertEquals(44_100, meta.sampleRateHz)
        assertEquals(185_000L, meta.durationMs)
        assertArrayEquals(fakeCover, meta.artworkBytes)
    }

    @Test
    fun `returns null for non-FLAC stream`() {
        val notFlac = "RIFF....WAVEfmt ".toByteArray()
        assertNull(FlacMetadataReader.read(ByteArrayInputStream(notFlac)))
    }

    @Test
    fun `incrementalDiff re-extracts legacy cache artwork and missing disk artwork`() {
        val file = DiscoveredLocalFile(
            uri = "content://tree/1/song.flac",
            folderTreeUri = "content://tree/1",
            fileName = "song.flac",
            lastModifiedMs = 1000L,
            sizeBytes = 5000L,
            format = "FLAC"
        )
        val legacyCacheEntry = IndexedLocalFile(
            id = "local_123",
            uri = file.uri,
            folderTreeUri = file.folderTreeUri,
            fileName = file.fileName,
            lastModifiedMs = file.lastModifiedMs,
            sizeBytes = file.sizeBytes,
            title = "Song",
            artist = "Artist",
            format = "FLAC",
            artworkUri = "file:///data/user/0/com.yonsound.app/cache/local_artwork/abc.jpg"
        )
        val diffLegacy = LocalAudioMetadataUtils.incrementalDiff(listOf(legacyCacheEntry), listOf(file))
        assertEquals(1, diffLegacy.filesToExtract.size)
        assertEquals(0, diffLegacy.reusedEntries.size)

        val persistentEntry = legacyCacheEntry.copy(
            artworkUri = "file:///data/user/0/com.yonsound.app/files/local_artwork/abc.jpg"
        )
        val diffMissingDisk = LocalAudioMetadataUtils.incrementalDiff(
            existingEntries = listOf(persistentEntry),
            discoveredFiles = listOf(file),
            artworkExists = { false }
        )
        assertEquals(1, diffMissingDisk.filesToExtract.size)

        val diffHealthy = LocalAudioMetadataUtils.incrementalDiff(
            existingEntries = listOf(persistentEntry),
            discoveredFiles = listOf(file),
            artworkExists = { true }
        )
        assertEquals(0, diffHealthy.filesToExtract.size)
        assertEquals(1, diffHealthy.reusedEntries.size)
    }

    private fun buildSyntheticFlac(
        sampleRateHz: Int,
        totalSamples: Long,
        comments: List<String>,
        pictureType: Int,
        pictureBytes: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))

        // 1. STREAMINFO (34 bytes, not last)
        val streamInfo = ByteArray(34)
        streamInfo[10] = ((sampleRateHz ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sampleRateHz ushr 4) and 0xFF).toByte()
        streamInfo[12] = ((sampleRateHz and 0x0F) shl 4).toByte()
        streamInfo[13] = ((totalSamples ushr 32) and 0x0F).toByte()
        streamInfo[14] = ((totalSamples ushr 24) and 0xFF).toByte()
        streamInfo[15] = ((totalSamples ushr 16) and 0xFF).toByte()
        streamInfo[16] = ((totalSamples ushr 8) and 0xFF).toByte()
        streamInfo[17] = (totalSamples and 0xFF).toByte()
        writeBlock(out, blockType = 0, isLast = false, payload = streamInfo)

        // 2. VORBIS_COMMENT (not last)
        val vcOut = ByteArrayOutputStream()
        val vendor = "YonSoundTest".toByteArray(Charsets.UTF_8)
        vcOut.write(intLE(vendor.size))
        vcOut.write(vendor)
        vcOut.write(intLE(comments.size))
        for (c in comments) {
            val b = c.toByteArray(Charsets.UTF_8)
            vcOut.write(intLE(b.size))
            vcOut.write(b)
        }
        writeBlock(out, blockType = 4, isLast = false, payload = vcOut.toByteArray())

        // 3. PICTURE (last)
        val picOut = ByteArrayOutputStream()
        val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
        picOut.write(intBE(pictureType))
        picOut.write(intBE(mime.size))
        picOut.write(mime)
        picOut.write(intBE(0)) // description length
        picOut.write(intBE(500)) // width
        picOut.write(intBE(500)) // height
        picOut.write(intBE(24)) // depth
        picOut.write(intBE(0)) // colors
        picOut.write(intBE(pictureBytes.size))
        picOut.write(pictureBytes)
        writeBlock(out, blockType = 6, isLast = true, payload = picOut.toByteArray())

        return out.toByteArray()
    }

    private fun writeBlock(out: ByteArrayOutputStream, blockType: Int, isLast: Boolean, payload: ByteArray) {
        val header0 = (if (isLast) 0x80 else 0x00) or (blockType and 0x7F)
        out.write(header0)
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
    }

    private fun intLE(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun intBE(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
}
