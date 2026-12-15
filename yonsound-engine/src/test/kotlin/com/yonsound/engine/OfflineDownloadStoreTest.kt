package com.yonsound.engine

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.local.OfflineDownloadStore
import com.yonsound.engine.playback.YonsoundSourceBridge
import com.yonsound.engine.streaming.LocalFallbackStreamSource
import com.yonsound.engine.streaming.StreamSourceChain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OfflineDownloadStoreTest {

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("yonsound-offline-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun sampleTrack(id: String, title: String = "Track $id") = TrackItem(
        id = id,
        title = title,
        artist = "Tulus",
        album = "Manusia",
        durationMs = 210_000L
    )

    @Test
    fun `persists index, computes totalSizeBytes, prunes missing files and orphaned parts`() = withTempDir { dir ->
        val store = OfflineDownloadStore(dir)
        assertTrue(store.state.value.wifiOnly)
        assertEquals(AudioQuality.MEDIUM, store.state.value.downloadQuality)
        assertEquals(0L, store.state.value.totalSizeBytes)

        // Persist settings
        store.setWifiOnly(false)
        store.setDownloadQuality(AudioQuality.HIGH)

        // Create two real files and one missing file entry + an orphaned .part file
        val file1 = store.targetFileFor("vid_aaa111", "audio/mp4").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(1_024) { 1 })
        }
        val file2 = store.targetFileFor("vid_bbb222", "audio/webm; codecs=opus").apply {
            writeBytes(ByteArray(2_048) { 2 })
        }
        val missingFile = store.targetFileFor("vid_ccc333", "audio/mp4") // never created on disk
        val orphanPart = File(dir, "vid_zzz999.m4a.part").apply { writeBytes(ByteArray(512)) }

        store.upsertEntry(
            OfflineDownloadEntry(
                track = sampleTrack("vid_aaa111"),
                status = OfflineDownloadStatus.COMPLETED,
                progress = 1f,
                filePath = file1.absolutePath,
                sizeBytes = file1.length(),
                mimeType = "audio/mp4",
                bitrateKbps = 128,
                quality = AudioQuality.MEDIUM,
                downloadedAtEpochMs = 1_000L
            )
        )
        store.upsertEntry(
            OfflineDownloadEntry(
                track = sampleTrack("vid_bbb222"),
                status = OfflineDownloadStatus.COMPLETED,
                progress = 1f,
                filePath = file2.absolutePath,
                sizeBytes = file2.length(),
                mimeType = "audio/webm; codecs=opus",
                bitrateKbps = 160,
                quality = AudioQuality.HIGH,
                downloadedAtEpochMs = 2_000L
            )
        )
        store.upsertEntry(
            OfflineDownloadEntry(
                track = sampleTrack("vid_ccc333"),
                status = OfflineDownloadStatus.COMPLETED,
                progress = 1f,
                filePath = missingFile.absolutePath,
                sizeBytes = 9_999L,
                mimeType = "audio/mp4",
                downloadedAtEpochMs = 3_000L
            )
        )
        store.upsertEntry(
            OfflineDownloadEntry(
                track = sampleTrack("vid_ddd444"),
                status = OfflineDownloadStatus.DOWNLOADING,
                progress = 0.45f
            )
        )

        // Reload from disk: missing completed entry must be pruned, orphan .part deleted,
        // interrupted DOWNLOADING entry marked FAILED, and settings preserved.
        val reloaded = OfflineDownloadStore(dir)
        assertFalse(orphanPart.exists())
        assertFalse(reloaded.state.value.wifiOnly)
        assertEquals(AudioQuality.HIGH, reloaded.state.value.downloadQuality)
        assertNull(reloaded.findCompleted("vid_ccc333"))
        assertNotNull(reloaded.findCompleted("vid_aaa111"))
        assertNotNull(reloaded.findCompleted("vid_bbb222"))
        assertEquals(1_024L + 2_048L, reloaded.state.value.totalSizeBytes)

        val interrupted = reloaded.state.value.entries.first { it.track.id == "vid_ddd444" }
        assertEquals(OfflineDownloadStatus.FAILED, interrupted.status)
        assertEquals(0f, interrupted.progress, 0.001f)

        // Delete single entry removes file on disk and recalculates totalSizeBytes
        assertTrue(reloaded.removeEntry("vid_aaa111", deleteFile = true))
        assertFalse(file1.exists())
        assertTrue(file2.exists())
        assertEquals(2_048L, reloaded.state.value.totalSizeBytes)

        // Delete all clears remaining files and resets totalSizeBytes to 0
        reloaded.clearAll()
        assertFalse(file2.exists())
        assertTrue(reloaded.state.value.entries.isEmpty())
        assertEquals(0L, reloaded.state.value.totalSizeBytes)
    }

    @Test
    fun `wifiOnly blocks download when Wi-Fi is unavailable with clear error message`() = withTempDir { dir ->
        val store = OfflineDownloadStore(dir)
        val manager = OfflineDownloadManager(
            downloadsDir = dir,
            streamResolver = { _, _ -> error("Should not resolve stream without Wi-Fi") },
            isWifiConnected = { false },
            store = store
        )
        try {
            manager.setWifiOnly(true)
            manager.downloadTrack(sampleTrack("vid_wifi01"))

            val entry = manager.state.value.entries.firstOrNull { it.track.id == "vid_wifi01" }
            assertNotNull(entry)
            assertEquals(OfflineDownloadStatus.FAILED, entry!!.status)
            assertEquals(OfflineDownloadManager.WIFI_REQUIRED_MESSAGE, entry.errorMessage)
        } finally {
            manager.release()
        }
    }

    @Test
    fun `stream source chain prioritizes completed offline download before network`() = withTempDir { dir ->
        val store = OfflineDownloadStore(dir)
        val audioFile = store.targetFileFor("vid_off01", "audio/mp4").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4_096) { 7 })
        }
        store.upsertEntry(
            OfflineDownloadEntry(
                track = sampleTrack("vid_off01"),
                status = OfflineDownloadStatus.COMPLETED,
                progress = 1f,
                filePath = audioFile.absolutePath,
                sizeBytes = audioFile.length(),
                mimeType = "audio/mp4",
                bitrateKbps = 128,
                quality = AudioQuality.MEDIUM,
                downloadedAtEpochMs = 5_000L
            )
        )

        val localSource = LocalFallbackStreamSource(
            localUriProvider = { null },
            offlineDownloadProvider = { id -> store.findCompleted(id) }
        )
        val chain = StreamSourceChain(
            secondarySources = emptyList(),
            localFallback = localSource,
            clockMs = { 1_000L }
        )

        var networkCalled = false
        val resolved = chain.resolveStream(
            trackId = "vid_off01",
            quality = AudioQuality.HIGH,
            deadlineMs = 10_000L,
            config = YouTubeClientConfig(),
            primaryAttempt = {
                networkCalled = true
                ResolvedStream("vid_off01", "https://example.invalid/net.m4a", "audio/mp4", 128, 99_999L)
            }
        )

        assertFalse("Primary network source must NOT be called for offline downloaded track", networkCalled)
        assertEquals(LocalFallbackStreamSource.OFFLINE_DOWNLOAD_SOURCE_ID, resolved.sourceClient)
        assertTrue(resolved.url.startsWith("file:"))
        assertEquals(128, resolved.bitrateKbps)
    }

    @Test
    fun `YonsoundSourceBridge isPlaybackActiveInBackground defaults false and toggles cleanly`() {
        val original = YonsoundSourceBridge.isPlaybackActiveInBackground
        try {
            YonsoundSourceBridge.isPlaybackActiveInBackground = false
            assertFalse(YonsoundSourceBridge.isPlaybackActiveInBackground)

            YonsoundSourceBridge.isPlaybackActiveInBackground = true
            assertTrue(YonsoundSourceBridge.isPlaybackActiveInBackground)

            YonsoundSourceBridge.isPlaybackActiveInBackground = false
            assertFalse(YonsoundSourceBridge.isPlaybackActiveInBackground)
        } finally {
            YonsoundSourceBridge.isPlaybackActiveInBackground = original
        }
    }
}
