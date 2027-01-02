package com.yonsound.engine.local

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale

/**
 * Pure-Kotlin, zero-dependency, 100% offline local lyrics reader (MPL-2.0).
 *
 * Supports:
 * 1. Sidecar `.lrc` text files (UTF-8, UTF-8 BOM, UTF-16LE/BE BOM).
 * 2. Embedded `.flac` lyrics (`VORBIS_COMMENT` `SYNCEDLYRICS` / `LYRICS` / `UNSYNCEDLYRICS`).
 * 3. Embedded `.mp3` ID3v2 lyrics (`USLT` & `SYLT` frames, v2.3 & v2.4).
 * 4. Embedded `.m4a` / `.mp4` lyrics (`moov -> udta -> meta -> ilst -> ©lyr -> data`).
 */
internal object LocalLyricsReader {
    private const val MAX_LRC_BYTES = 512 * 1024
    private const val MAX_ID3_TAG_BYTES = 4 * 1024 * 1024
    private const val MAX_MP4_BOX_READ_BYTES = 2 * 1024 * 1024

    fun readSidecarLrc(input: InputStream): String? = runCatching {
        val bytes = readBoundedBytes(input, MAX_LRC_BYTES) ?: return null
        if (bytes.isEmpty()) return null
        decodeTextWithBom(bytes).trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun readEmbeddedLyrics(input: InputStream, format: String?): String? = runCatching {
        val fmt = format?.trim()?.uppercase(Locale.ROOT).orEmpty()
        when (fmt) {
            "FLAC" -> FlacMetadataReader.read(input)?.lyrics?.trim()?.takeIf { it.isNotEmpty() }
            "MP3" -> readMp3Id3Lyrics(input)?.trim()?.takeIf { it.isNotEmpty() }
            "M4A", "AAC", "ALAC", "MP4" -> readMp4Lyrics(input)?.trim()?.takeIf { it.isNotEmpty() }
            else -> {
                // Auto-detect magic header for unknown formats
                val buffered = input.buffered()
                buffered.mark(16)
                val magic = ByteArray(12)
                val n = buffered.read(magic)
                buffered.reset()
                if (n < 4) return null
                when {
                    magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                        magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte() ->
                        FlacMetadataReader.read(buffered)?.lyrics?.trim()?.takeIf { it.isNotEmpty() }
                    magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() &&
                        magic[2] == '3'.code.toByte() ->
                        readMp3Id3Lyrics(buffered)?.trim()?.takeIf { it.isNotEmpty() }
                    n >= 8 && magic[4] == 'f'.code.toByte() && magic[5] == 't'.code.toByte() &&
                        magic[6] == 'y'.code.toByte() && magic[7] == 'p'.code.toByte() ->
                        readMp4Lyrics(buffered)?.trim()?.takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
        }
    }.getOrNull()

    /**
     * Parses ID3v2.3 / ID3v2.4 `USLT` and `SYLT` frames from an MP3 stream.
     */
    internal fun readMp3Id3Lyrics(input: InputStream): String? {
        val header = ByteArray(10)
        if (!readFully(input, header, 0, 10)) return null
        if (header[0] != 'I'.code.toByte() ||
            header[1] != 'D'.code.toByte() ||
            header[2] != '3'.code.toByte()
        ) {
            return null
        }
        val majorVersion = header[3].toInt() and 0xFF
        if (majorVersion !in 3..4) return null
        val flags = header[5].toInt() and 0xFF
        val hasExtendedHeader = (flags and 0x40) != 0
        val tagSize = readSynchsafeInt(header, 6)
        if (tagSize <= 0 || tagSize > MAX_ID3_TAG_BYTES) return null

        val tagData = ByteArray(tagSize)
        if (!readFully(input, tagData, 0, tagSize)) return null

        var pos = 0
        if (hasExtendedHeader && pos + 4 <= tagData.size) {
            val extSize = if (majorVersion == 4) readSynchsafeInt(tagData, pos) else readIntBE(tagData, pos) + 4
            if (extSize > 0 && pos + extSize <= tagData.size) {
                pos += extSize
            }
        }

        var usltText: String? = null
        var syltLrc: String? = null

        while (pos + 10 <= tagData.size) {
            if (tagData[pos].toInt() == 0) break // Padding reached
            val frameId = String(tagData, pos, 4, Charsets.US_ASCII)
            val frameSize = if (majorVersion == 4) {
                readSynchsafeInt(tagData, pos + 4)
            } else {
                readIntBE(tagData, pos + 4)
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagData.size) break

            when (frameId) {
                "USLT" -> {
                    if (usltText == null) {
                        usltText = parseUsltFrame(tagData, pos, frameSize)
                    }
                }
                "SYLT" -> {
                    if (syltLrc == null) {
                        syltLrc = parseSyltFrame(tagData, pos, frameSize)
                    }
                }
            }
            pos += frameSize
        }

        return syltLrc ?: usltText
    }

    private fun parseUsltFrame(buf: ByteArray, offset: Int, length: Int): String? {
        if (length <= 5) return null
        val encoding = buf[offset].toInt() and 0xFF
        // Skip encoding (1 byte) + language (3 bytes)
        var pos = offset + 4
        val end = offset + length
        // Skip null-terminated content descriptor
        pos = skipNullTerminatedString(buf, pos, end, encoding)
        if (pos >= end) return null
        return decodeId3Text(buf, pos, end - pos, encoding).trim().takeIf { it.isNotEmpty() }
    }

    private fun parseSyltFrame(buf: ByteArray, offset: Int, length: Int): String? {
        if (length <= 8) return null
        val encoding = buf[offset].toInt() and 0xFF
        val timestampFormat = buf[offset + 4].toInt() and 0xFF
        // Only format 2 = milliseconds is reliably convertible to LRC without frame-rate info
        if (timestampFormat != 2) return null
        // Skip encoding(1) + language(3) + timestampFormat(1) + contentType(1)
        var pos = offset + 6
        val end = offset + length
        pos = skipNullTerminatedString(buf, pos, end, encoding)
        val lines = StringBuilder()
        while (pos < end) {
            val textEnd = findNullTerminator(buf, pos, end, encoding)
            val termSize = if (encoding == 1 || encoding == 2) 2 else 1
            val tsPos = textEnd + termSize
            if (tsPos + 4 > end) break
            val lineText = decodeId3Text(buf, pos, textEnd - pos, encoding)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
            val ms = readIntBE(buf, tsPos).toLong() and 0xFFFFFFFFL
            pos = tsPos + 4
            if (lineText.isNotEmpty()) {
                val mins = ms / 60_000L
                val secs = (ms % 60_000L) / 1_000L
                val millis = ms % 1_000L
                lines.append(String.format(Locale.US, "[%02d:%02d.%03d]%s\n", mins, secs, millis, lineText))
            }
        }
        return lines.toString().trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Walks MP4/M4A boxes (`moov -> udta -> meta -> ilst -> ©lyr -> data`) to extract embedded lyrics.
     */
    internal fun readMp4Lyrics(input: InputStream): String? {
        val header = ByteArray(8)
        var boxesVisited = 0
        while (boxesVisited < 64) {
            boxesVisited++
            if (!readFully(input, header, 0, 8)) return null
            var boxSize = readIntBE(header, 0).toLong() and 0xFFFFFFFFL
            val boxType = String(header, 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8L
            if (boxSize == 1L) {
                val ext = ByteArray(8)
                if (!readFully(input, ext, 0, 8)) return null
                boxSize = readLongBE(ext, 0)
                headerLen = 16L
            } else if (boxSize == 0L) {
                return null
            }
            val payloadSize = boxSize - headerLen
            if (payloadSize < 0L) return null

            if (boxType == "moov") {
                if (payloadSize <= MAX_MP4_BOX_READ_BYTES) {
                    val moovBuf = ByteArray(payloadSize.toInt())
                    if (!readFully(input, moovBuf, 0, moovBuf.size)) return null
                    return extractMp4LyricsFromContainer(moovBuf, 0, moovBuf.size, depth = 0)
                }
                return scanMp4StreamForContainer(input, payloadSize, depth = 0)
            } else {
                if (!skipFully(input, payloadSize)) return null
            }
        }
        return null
    }

    private fun scanMp4StreamForContainer(input: InputStream, containerRemaining: Long, depth: Int): String? {
        if (depth > 4) return null
        var remaining = containerRemaining
        val header = ByteArray(8)
        while (remaining >= 8L) {
            if (!readFully(input, header, 0, 8)) return null
            var boxSize = readIntBE(header, 0).toLong() and 0xFFFFFFFFL
            val boxType = String(header, 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8L
            if (boxSize == 1L && remaining >= 16L) {
                val ext = ByteArray(8)
                if (!readFully(input, ext, 0, 8)) return null
                boxSize = readLongBE(ext, 0)
                headerLen = 16L
            }
            if (boxSize < headerLen || boxSize > remaining) return null
            val payloadSize = boxSize - headerLen
            remaining -= boxSize

            if (boxType == "udta") {
                if (payloadSize <= MAX_MP4_BOX_READ_BYTES) {
                    val buf = ByteArray(payloadSize.toInt())
                    if (!readFully(input, buf, 0, buf.size)) return null
                    return extractMp4LyricsFromContainer(buf, 0, buf.size, depth + 1)
                }
            }
            if (!skipFully(input, payloadSize)) return null
        }
        return null
    }

    private fun extractMp4LyricsFromContainer(buf: ByteArray, start: Int, end: Int, depth: Int): String? {
        if (depth > 6) return null
        var pos = start
        while (pos + 8 <= end) {
            val boxSize = readIntBE(buf, pos)
            if (boxSize < 8 || pos + boxSize > end) break
            val b0 = buf[pos + 4].toInt() and 0xFF
            val b1 = buf[pos + 5].toInt() and 0xFF
            val b2 = buf[pos + 6].toInt() and 0xFF
            val b3 = buf[pos + 7].toInt() and 0xFF
            val boxType = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            val payloadStart = pos + 8
            val boxEnd = pos + boxSize

            when {
                boxType == "udta" || boxType == "ilst" -> {
                    extractMp4LyricsFromContainer(buf, payloadStart, boxEnd, depth + 1)?.let { return it }
                }
                boxType == "meta" -> {
                    // `meta` is a FullBox with 4 bytes of version/flags before child boxes
                    if (payloadStart + 4 < boxEnd) {
                        extractMp4LyricsFromContainer(buf, payloadStart + 4, boxEnd, depth + 1)?.let { return it }
                    }
                }
                b0 == 0xA9 && b1 == 'l'.code && b2 == 'y'.code && b3 == 'r'.code -> {
                    // `©lyr` atom contains a `data` child box: 8 byte header + 4 byte type + 4 byte locale + UTF-8 text
                    var childPos = payloadStart
                    while (childPos + 16 <= boxEnd) {
                        val childSize = readIntBE(buf, childPos)
                        if (childSize < 16 || childPos + childSize > boxEnd) break
                        val childType = String(buf, childPos + 4, 4, Charsets.ISO_8859_1)
                        if (childType == "data") {
                            val dataType = readIntBE(buf, childPos + 8)
                            val charset = if (dataType == 2) Charsets.UTF_16BE else Charsets.UTF_8
                            val textStart = childPos + 16
                            val textLen = (childPos + childSize) - textStart
                            if (textLen > 0) {
                                return String(buf, textStart, textLen, charset)
                                    .trim()
                                    .takeIf { it.isNotEmpty() }
                            }
                        }
                        childPos += childSize
                    }
                }
            }
            pos = boxEnd
        }
        return null
    }

    private fun skipNullTerminatedString(buf: ByteArray, start: Int, end: Int, encoding: Int): Int {
        val nullPos = findNullTerminator(buf, start, end, encoding)
        val termSize = if (encoding == 1 || encoding == 2) 2 else 1
        return (nullPos + termSize).coerceAtMost(end)
    }

    private fun findNullTerminator(buf: ByteArray, start: Int, end: Int, encoding: Int): Int {
        if (encoding == 1 || encoding == 2) {
            var p = start
            while (p + 1 < end) {
                if (buf[p].toInt() == 0 && buf[p + 1].toInt() == 0) return p
                p += 2
            }
            return end
        }
        var p = start
        while (p < end) {
            if (buf[p].toInt() == 0) return p
            p++
        }
        return end
    }

    private fun decodeId3Text(buf: ByteArray, offset: Int, length: Int, encoding: Int): String {
        if (length <= 0) return ""
        return when (encoding) {
            0 -> String(buf, offset, length, Charsets.ISO_8859_1)
            1 -> decodeUtf16WithBom(buf, offset, length)
            2 -> String(buf, offset, length, Charsets.UTF_16BE)
            3 -> String(buf, offset, length, Charsets.UTF_8)
            else -> String(buf, offset, length, Charsets.UTF_8)
        }.trimEnd('\u0000')
    }

    private fun decodeUtf16WithBom(buf: ByteArray, offset: Int, length: Int): String {
        if (length >= 2) {
            val b0 = buf[offset].toInt() and 0xFF
            val b1 = buf[offset + 1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return String(buf, offset + 2, length - 2, Charsets.UTF_16LE)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return String(buf, offset + 2, length - 2, Charsets.UTF_16BE)
            }
        }
        return String(buf, offset, length, Charsets.UTF_16)
    }

    private fun decodeTextWithBom(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xEF &&
            (bytes[1].toInt() and 0xFF) == 0xBB &&
            (bytes[2].toInt() and 0xFF) == 0xBF
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
        }
        return String(bytes, Charset.forName("UTF-8"))
    }

    private fun readSynchsafeInt(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)

    private fun readIntBE(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    private fun readLongBE(buf: ByteArray, offset: Int): Long =
        ((readIntBE(buf, offset).toLong() and 0xFFFFFFFFL) shl 32) or
            (readIntBE(buf, offset + 4).toLong() and 0xFFFFFFFFL)

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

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
