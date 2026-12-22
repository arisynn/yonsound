package com.yonsound.app

import com.yonsound.app.backup.MAX_BACKUP_BYTES
import com.yonsound.app.backup.buildBackupPreview
import com.yonsound.app.backup.decodeBackup
import com.yonsound.app.backup.decodeBackupBytes
import com.yonsound.app.backup.decodeListeningHistoryJson
import com.yonsound.app.backup.encodeBackup
import com.yonsound.app.backup.encodeBackupBytes
import com.yonsound.app.backup.isGzipBytes
import com.yonsound.engine.api.ListeningEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

class YonsoundBackupCodecTest {

    private fun sampleLibraryJson(): String = JSONObject().apply {
        put(
            "playlists",
            JSONArray().put(
                JSONObject().put("id", "pl1").put("title", "Favorit").put("tracks", JSONArray())
            )
        )
        put(
            "likedTracks",
            JSONArray().put(
                JSONObject().put("id", "vid01").put("title", "Rehat").put("artist", "Kunto Aji")
            )
        )
        put(
            "folders",
            JSONArray().put(
                JSONObject().put("id", "f1").put("name", "Santai").put("items", JSONArray())
            )
        )
        put("sapisid_cookie", "should-be-stripped")
    }.toString()

    private fun sampleHistory(): List<ListeningEvent> = List(20) { idx ->
        ListeningEvent(
            trackId = "track_$idx",
            title = "Song Title $idx",
            artist = "Artist $idx",
            thumbnailUrl = "https://lh3.googleusercontent.com/very-long-thumb-url-$idx=w544-h544-l90-rj",
            listenedMs = 120_000L + idx,
            timestampMs = 1_700_000_000_000L + idx * 1000L,
            trackDurationMs = 210_000L
        )
    }

    @Test
    fun gzipBackupRoundTripCompressesSignificantlyAndStripsHistoryThumbnailUrl() {
        val prefs = JSONObject().apply {
            put("themeMode", "DARK")
            put("oauth_token", "secret-must-strip")
        }
        val rawJson = encodeBackup(
            appVersion = "1.2.0-beta2",
            libraryJson = sampleLibraryJson(),
            history = sampleHistory(),
            preferences = prefs,
            nowMs = 1_735_000_000_000L
        )
        val compressed = encodeBackupBytes(
            appVersion = "1.2.0-beta2",
            libraryJson = sampleLibraryJson(),
            history = sampleHistory(),
            preferences = prefs,
            nowMs = 1_735_000_000_000L
        )

        assertTrue("Expected GZIP magic bytes 0x1F 0x8B", isGzipBytes(compressed))
        assertTrue(
            "Expected GZIP output (${compressed.size}B) to be smaller than raw JSON (${rawJson.length}B)",
            compressed.size < rawJson.toByteArray(StandardCharsets.UTF_8).size
        )

        val decoded = decodeBackupBytes(compressed).getOrThrow()
        assertEquals("1.2.0-beta2", decoded.appVersion)
        assertEquals(1_735_000_000_000L, decoded.exportedAtEpochMs)
        assertFalse(decoded.isLegacyJson)
        assertFalse(decoded.libraryJson.contains("sapisid_cookie"))
        assertFalse(decoded.preferencesJson.orEmpty().contains("oauth_token"))

        // History encoding omits thumbnailUrl to save backup space
        assertFalse(decoded.historyJson.orEmpty().contains("thumbnailUrl"))
        val decodedHistory = decodeListeningHistoryJson(decoded.historyJson)
        assertEquals(20, decodedHistory.size)
        assertNull(decodedHistory.first().thumbnailUrl)
        assertEquals("track_0", decodedHistory.first().trackId)

        val preview = buildBackupPreview(decoded)
        assertEquals(1, preview.playlistCount)
        assertEquals(1, preview.likedTrackCount)
        assertEquals(1, preview.folderCount)
        assertEquals(20, preview.historyCount)
        assertTrue(preview.hasPreferences)
    }

    @Test
    fun decodeBackupBytesSupportsLegacyUncompressedYonsoundAndRawJsonAndPreservesLegacyHistoryThumbnail() {
        val rawYonsound = encodeBackup(
            appVersion = "1.1.2",
            libraryJson = sampleLibraryJson(),
            history = sampleHistory(),
            preferences = JSONObject().put("themeMode", "LIGHT"),
            nowMs = 1_730_000_000_000L
        )
        val rawBytes = rawYonsound.toByteArray(StandardCharsets.UTF_8)
        assertFalse(isGzipBytes(rawBytes))

        val decodedV1 = decodeBackupBytes(rawBytes).getOrThrow()
        assertEquals("1.1.2", decodedV1.appVersion)
        assertFalse(decodedV1.isLegacyJson)

        // Legacy raw library .json compatibility
        val legacyBytes = sampleLibraryJson().toByteArray(StandardCharsets.UTF_8)
        val decodedLegacy = decodeBackupBytes(legacyBytes).getOrThrow()
        assertTrue(decodedLegacy.isLegacyJson)
        assertEquals("legacy", decodedLegacy.appVersion)

        // Legacy history entry containing thumbnailUrl is still decoded cleanly
        val legacyHistoryJson = JSONArray().put(
            JSONObject().apply {
                put("trackId", "old_1")
                put("title", "Old Song")
                put("artist", "Old Artist")
                put("thumbnailUrl", "https://i.ytimg.com/vi/old_1/hqdefault.jpg")
                put("listenedMs", 95_000L)
                put("timestampMs", 1_700_000_000_000L)
                put("trackDurationMs", 180_000L)
            }
        ).toString()
        val parsedLegacyHistory = decodeListeningHistoryJson(legacyHistoryJson)
        assertEquals(1, parsedLegacyHistory.size)
        assertEquals("https://i.ytimg.com/vi/old_1/hqdefault.jpg", parsedLegacyHistory.single().thumbnailUrl)
    }

    @Test
    fun decodeBackupBytesRejectsGzipZipBombExceedingMaxBackupBytes() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            val chunk = ByteArray(64 * 1024) { 'a'.code.toByte() }
            var written = 0
            while (written <= MAX_BACKUP_BYTES + 128 * 1024) {
                gzip.write(chunk)
                written += chunk.size
            }
        }
        val bombBytes = out.toByteArray()
        assertTrue(isGzipBytes(bombBytes))
        assertTrue(bombBytes.size < MAX_BACKUP_BYTES)

        val result = decodeBackupBytes(bombBytes)
        assertTrue("Expected zip-bomb backup to fail safely", result.isFailure)
    }

    @Test
    fun decodeBackupRejectsTamperedChecksum() {
        val valid = encodeBackup(
            appVersion = "1.2.0-beta2",
            libraryJson = sampleLibraryJson(),
            history = emptyList(),
            preferences = JSONObject()
        )
        val tampered = valid.replace("Favorit", "Hacked")
        assertTrue(decodeBackup(tampered).isFailure)
    }
}
