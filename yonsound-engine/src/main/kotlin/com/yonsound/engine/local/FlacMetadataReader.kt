package com.yonsound.engine.local

import java.io.EOFException
import java.io.InputStream
import java.util.Locale

internal data class FlacMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L,
    val sampleRateHz: Int? = null,
    val artworkBytes: ByteArray? = null,
    val lyrics: String? = null
)

/**
 * Lightweight, zero-dependency, 100% offline pure-Kotlin FLAC header parser (MPL-2.0).
 * Reads `STREAMINFO` (block 0), `VORBIS_COMMENT` (block 4), and `PICTURE` (block 6)
 * so FLAC files indexed via Android SAF retain full tags and embedded album art even when
 * [android.media.MediaMetadataRetriever] fails on `content://` URIs.
 */
internal object FlacMetadataReader {
    private const val BLOCK_STREAMINFO = 0
    private const val BLOCK_VORBIS_COMMENT = 4
    private const val BLOCK_PICTURE = 6
    private const val PICTURE_TYPE_FRONT_COVER = 3
    private const val MAX_VORBIS_BLOCK_BYTES = 2 * 1024 * 1024
    private const val MAX_PICTURE_BLOCK_BYTES = 12 * 1024 * 1024
    private const val MAX_METADATA_BLOCKS = 128

    fun read(input: InputStream): FlacMetadata? = runCatching {
        val header = ByteArray(4)
        if (!readFully(input, header, 0, 4)) return null

        // Some FLAC files carry a leading ID3v2 tag before the `fLaC` marker.
        if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
            val id3Rest = ByteArray(6)
            if (!readFully(input, id3Rest, 0, 6)) return null
            val synchsafeSize =
                ((id3Rest[2].toInt() and 0x7F) shl 21) or
                    ((id3Rest[3].toInt() and 0x7F) shl 14) or
                    ((id3Rest[4].toInt() and 0x7F) shl 7) or
                    (id3Rest[5].toInt() and 0x7F)
            val hasFooter = (id3Rest[1].toInt() and 0x10) != 0
            val totalSkip = synchsafeSize.toLong() + if (hasFooter) 10L else 0L
            if (!skipFully(input, totalSkip)) return null
            if (!readFully(input, header, 0, 4)) return null
        }

        if (header[0] != 'f'.code.toByte() ||
            header[1] != 'L'.code.toByte() ||
            header[2] != 'a'.code.toByte() ||
            header[3] != 'C'.code.toByte()
        ) {
            return null
        }

        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var durationMs = 0L
        var sampleRateHz: Int? = null
        var artworkBytes: ByteArray? = null
        var hasFrontCover = false
        var syncedLyrics: String? = null
        var lyrics: String? = null
        var unsyncedLyrics: String? = null

        val blockHeader = ByteArray(4)
        var blocksRead = 0
        while (blocksRead < MAX_METADATA_BLOCKS) {
            blocksRead++
            if (!readFully(input, blockHeader, 0, 4)) break
            val firstByte = blockHeader[0].toInt() and 0xFF
            val isLast = (firstByte and 0x80) != 0
            val blockType = firstByte and 0x7F
            val blockLength =
                ((blockHeader[1].toInt() and 0xFF) shl 16) or
                    ((blockHeader[2].toInt() and 0xFF) shl 8) or
                    (blockHeader[3].toInt() and 0xFF)

            if (blockLength < 0) break

            when (blockType) {
                BLOCK_STREAMINFO -> {
                    if (blockLength >= 34) {
                        val buf = ByteArray(34)
                        if (!readFully(input, buf, 0, 34)) break
                        if (blockLength > 34 && !skipFully(input, (blockLength - 34).toLong())) break
                        val sr = ((buf[10].toInt() and 0xFF) shl 12) or
                            ((buf[11].toInt() and 0xFF) shl 4) or
                            ((buf[12].toInt() and 0xF0) ushr 4)
                        val totalSamples =
                            ((buf[13].toLong() and 0x0F) shl 32) or
                                ((buf[14].toLong() and 0xFF) shl 24) or
                                ((buf[15].toLong() and 0xFF) shl 16) or
                                ((buf[16].toLong() and 0xFF) shl 8) or
                                (buf[17].toLong() and 0xFF)
                        if (sr > 0) {
                            sampleRateHz = sr
                            if (totalSamples > 0L) {
                                durationMs = (totalSamples * 1000L) / sr.toLong()
                            }
                        }
                    } else if (!skipFully(input, blockLength.toLong())) {
                        break
                    }
                }

                BLOCK_VORBIS_COMMENT -> {
                    if (blockLength in 8..MAX_VORBIS_BLOCK_BYTES) {
                        val buf = ByteArray(blockLength)
                        if (!readFully(input, buf, 0, blockLength)) break
                        parseVorbisComments(buf) { key, value ->
                            when (key) {
                                "TITLE" -> if (title == null) title = value
                                "ARTIST" -> if (artist == null) artist = value
                                "ALBUMARTIST", "ALBUM ARTIST" -> if (albumArtist == null) albumArtist = value
                                "ALBUM" -> if (album == null) album = value
                                "SYNCEDLYRICS" -> if (syncedLyrics == null) syncedLyrics = value
                                "LYRICS" -> if (lyrics == null) lyrics = value
                                "UNSYNCEDLYRICS" -> if (unsyncedLyrics == null) unsyncedLyrics = value
                            }
                        }
                    } else if (!skipFully(input, blockLength.toLong())) {
                        break
                    }
                }

                BLOCK_PICTURE -> {
                    if (!hasFrontCover && blockLength in 32..MAX_PICTURE_BLOCK_BYTES) {
                        val buf = ByteArray(blockLength)
                        if (!readFully(input, buf, 0, blockLength)) break
                        val parsed = parsePictureBlock(buf)
                        if (parsed != null) {
                            val (picType, bytes) = parsed
                            if (picType == PICTURE_TYPE_FRONT_COVER) {
                                artworkBytes = bytes
                                hasFrontCover = true
                            } else if (artworkBytes == null) {
                                artworkBytes = bytes
                            }
                        }
                    } else if (!skipFully(input, blockLength.toLong())) {
                        break
                    }
                }

                else -> {
                    if (!skipFully(input, blockLength.toLong())) break
                }
            }

            if (isLast) break
        }

        FlacMetadata(
            title = title,
            artist = artist ?: albumArtist,
            album = album,
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            artworkBytes = artworkBytes,
            lyrics = syncedLyrics ?: lyrics ?: unsyncedLyrics
        )
    }.getOrNull()

    private fun parseVorbisComments(buf: ByteArray, onTag: (key: String, value: String) -> Unit) {
        var pos = 0
        if (pos + 4 > buf.size) return
        val vendorLen = readIntLE(buf, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen > buf.size) return
        pos += vendorLen
        if (pos + 4 > buf.size) return
        val commentCount = readIntLE(buf, pos)
        pos += 4
        if (commentCount <= 0) return

        val safeCount = commentCount.coerceAtMost(512)
        for (i in 0 until safeCount) {
            if (pos + 4 > buf.size) break
            val entryLen = readIntLE(buf, pos)
            pos += 4
            if (entryLen < 0 || pos + entryLen > buf.size) break
            val raw = String(buf, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eqIdx = raw.indexOf('=')
            if (eqIdx > 0 && eqIdx < raw.length - 1) {
                val key = raw.substring(0, eqIdx).trim().uppercase(Locale.ROOT)
                val value = raw.substring(eqIdx + 1).trim()
                if (value.isNotEmpty()) {
                    onTag(key, value)
                }
            }
        }
    }

    private fun parsePictureBlock(buf: ByteArray): Pair<Int, ByteArray>? {
        var pos = 0
        if (pos + 8 > buf.size) return null
        val pictureType = readIntBE(buf, pos)
        pos += 4
        val mimeLen = readIntBE(buf, pos)
        pos += 4
        if (mimeLen < 0 || pos + mimeLen + 4 > buf.size) return null
        val mime = String(buf, pos, mimeLen, Charsets.US_ASCII).lowercase(Locale.ROOT)
        pos += mimeLen
        val descLen = readIntBE(buf, pos)
        pos += 4
        if (descLen < 0 || pos + descLen + 20 > buf.size) return null
        pos += descLen
        // width (4) + height (4) + colorDepth (4) + indexedColors (4) = 16 bytes
        pos += 16
        val dataLen = readIntBE(buf, pos)
        pos += 4
        if (dataLen <= 0 || pos + dataLen > buf.size) return null
        // Ignore URI-only picture blocks ("-->") which don't hold embedded image bytes.
        if (mime == "-->") return null
        return pictureType to buf.copyOfRange(pos, pos + dataLen)
    }

    private fun readIntLE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun readIntBE(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    private fun readFully(input: InputStream, dest: ByteArray, offset: Int, length: Int): Boolean {
        var readTotal = 0
        while (readTotal < length) {
            val n = input.read(dest, offset + readTotal, length - readTotal)
            if (n < 0) return false
            readTotal += n
        }
        return true
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long): Boolean {
        if (bytesToSkip <= 0L) return true
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = input.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n < 0) return false
                remaining -= n.toLong()
            }
        }
        return true
    }
}
