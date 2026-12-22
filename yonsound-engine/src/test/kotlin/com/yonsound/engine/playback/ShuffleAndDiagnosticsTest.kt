package com.yonsound.engine.playback

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.YonsoundStreamLabels
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.library.ListeningHistoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.random.Random

class ShuffleAndDiagnosticsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun anchoredShuffleOrderAlwaysKeepsCurrentTrackFirstAsValidPermutation() {
        val random = Random(42L)
        for (size in 2..12) {
            for (current in 0 until size) {
                val order = buildAnchoredShuffleOrder(size, current, random)
                assertEquals(size, order.size)
                assertEquals(current, order[0])
                assertEquals((0 until size).toSet(), order.toSet())
            }
        }
        assertEquals(0, buildAnchoredShuffleOrder(0, 0, random).size)
        assertEquals(listOf(0), buildAnchoredShuffleOrder(1, 0, random).toList())
        assertEquals((0 until 5).toSet(), buildAnchoredShuffleOrder(5, -1, random).toSet())
    }

    @Test
    fun togglingShuffleOnAndOffWhilePlayingNeverStopsPlayback() {
        val target = FakeShuffleTarget(mediaItemCount = 6, currentMediaItemIndex = 2, initiallyPlaying = true)

        executeShuffleToggle(enabled = true, currentEffectiveShuffle = false, target = target)
        assertTrue(target.playWhenReady)
        assertEquals(listOf(true), target.anchoredCommands)
        assertTrue(target.directModes.isEmpty())
        assertEquals(1, target.cancelRefillCount)
        assertEquals(0, target.extendAutoplayCount)

        // Rapid toggle OFF while session has not yet reflected ON still dispatches OFF cleanly.
        executeShuffleToggle(enabled = false, currentEffectiveShuffle = true, target = target)
        assertTrue(target.playWhenReady)
        assertEquals(listOf(true, false), target.anchoredCommands)
        assertEquals(1, target.cancelRefillCount)
        assertEquals(1, target.extendAutoplayCount)
    }

    @Test
    fun shuffleToggleRestoresPlaybackIntentIfPlayerDropsItAndHandlesSingleItemQueue() {
        val droppingTarget = FakeShuffleTarget(
            mediaItemCount = 4,
            currentMediaItemIndex = 1,
            initiallyPlaying = true,
            dropPlayWhenReadyOnShuffle = true
        )
        executeShuffleToggle(enabled = true, currentEffectiveShuffle = false, target = droppingTarget)
        assertTrue(droppingTarget.playWhenReady)
        assertEquals(1, droppingTarget.restoreCount)

        val singleItemTarget = FakeShuffleTarget(mediaItemCount = 1, currentMediaItemIndex = 0, initiallyPlaying = true)
        executeShuffleToggle(enabled = true, currentEffectiveShuffle = false, target = singleItemTarget)
        assertTrue(singleItemTarget.playWhenReady)
        assertEquals(listOf(true), singleItemTarget.directModes)
        assertTrue(singleItemTarget.anchoredCommands.isEmpty())
    }

    @Test
    fun streamLabelsBrandEveryInternalClientAndNeverLeakRawNames() {
        val expected = mapOf(
            "VISIONOS" to "YonSound OS",
            "IOS_PRODUCER" to "YonSound Studio",
            "TV_SAMSUNG" to "YonSound TV",
            "ANDROID_VR" to "YonSound VR",
            "ANDROID_KIDS" to "YonSound Kids",
            "IOS_KIDS" to "YonSound Kids iOS",
            "TV_ANON" to "YonSound TV",
            "TV_AUTH" to "YonSound TV (Akun)",
            "WEB_REMIX_AUTH" to "YonSound Music (Akun)",
            "IOS" to "YonSound iOS",
            "WEB_EMBEDDED" to "YonSound Embed",
            "MWEB" to "YonSound Mobile",
            "LOCAL" to "YonSound Lokal",
            "LOCAL_FALLBACK" to "YonSound Lokal",
            "OFFLINE_DOWNLOAD" to "YonSound Offline",
            "SABR_IOS" to "YonSound SABR",
            "SABR_TV_ANON" to "YonSound SABR",
            "SABR_MWEB" to "YonSound SABR",
            "SECONDARY_INSTANCE" to "YonSound Cadangan",
            "secondary_mirror" to "YonSound Cadangan",
            " visionos " to "YonSound OS",
            "TVHTML5" to "YonSound Stream",
            "UNKNOWN_INTERNAL" to "YonSound Stream",
            "" to "YonSound Stream",
            "   " to "YonSound Stream"
        )
        expected.forEach { (raw, label) ->
            assertEquals("Mapping mismatch for '$raw'", label, YonsoundStreamLabels.displayName(raw))
        }
        assertEquals("YonSound Stream", YonsoundStreamLabels.displayName(null))
    }

    @Test
    fun diagnosticsRecordBrandedClientsAndSanitizeSensitiveUrls() {
        YonsoundDiagnostics.resetMetrics()
        YonsoundDiagnostics.failure(DiagnosticOperation.OPEN_STREAM, IOException("boom"), client = "VISIONOS", httpStatus = 403)
        YonsoundDiagnostics.failure(DiagnosticOperation.OPEN_STREAM, IOException("boom"), client = "ANDROID_VR", httpStatus = 410)
        YonsoundDiagnostics.recordPlaybackDiagnostic(
            trackId = "track123",
            trackTitle = "Test Song",
            reason = "Gagal membuka https://rr1.example.test/videoplayback?sig=SECRET&token=ABC",
            httpStatus = 403,
            activeClient = "TVHTML5",
            timestampEpochMs = 1_700_000_000_000L
        )

        val snapshot = YonsoundDiagnostics.lastPlaybackDiagnostic.value
        assertNotNull(snapshot)
        assertEquals("track123", snapshot!!.trackId)
        assertEquals("Test Song", snapshot.trackTitle)
        assertEquals(403, snapshot.httpStatus)
        assertFalse(snapshot.reason.contains("SECRET"))
        assertFalse(snapshot.reason.contains("https://"))
        assertEquals(listOf("YonSound OS", "YonSound VR"), snapshot.attemptedClients)
        assertEquals("YonSound Stream", snapshot.activeClientLabel)

        YonsoundDiagnostics.resetMetrics()
        assertNull(YonsoundDiagnostics.lastPlaybackDiagnostic.value)
        assertTrue(YonsoundDiagnostics.snapshotAttemptedClients().isEmpty())
    }

    @Test
    fun listeningHistoryMergeDeduplicatesAndRetainsRicherEntries() {
        val file = File(folder.root, "history.json")
        val store = ListeningHistoryStore(file)
        val initial = ListeningEvent(
            trackId = "t1",
            title = "Song 1",
            artist = "Artist 1",
            thumbnailUrl = "https://img.example.test/1.jpg",
            listenedMs = 45_000L,
            timestampMs = 1000L,
            trackDurationMs = 180_000L
        )
        store.recordOrUpdate(initial)

        val added = store.mergeEvents(
            listOf(
                initial.copy(listenedMs = 90_000L, thumbnailUrl = null),
                initial.copy(listenedMs = 20_000L),
                ListeningEvent(
                    trackId = "t2",
                    title = "Song 2",
                    artist = "Artist 2",
                    listenedMs = 60_000L,
                    timestampMs = 500L,
                    trackDurationMs = 200_000L
                ),
                ListeningEvent(trackId = "", title = "Bad", artist = "X", listenedMs = 10_000L, timestampMs = 2000L)
            )
        )

        assertEquals(1, added)
        val restored = ListeningHistoryStore(file).snapshot()
        assertEquals(listOf("t2", "t1"), restored.map { it.trackId })
        assertEquals(90_000L, restored[1].listenedMs)
        assertEquals("https://img.example.test/1.jpg", restored[1].thumbnailUrl)
    }

    private class FakeShuffleTarget(
        override val mediaItemCount: Int,
        override val currentMediaItemIndex: Int,
        initiallyPlaying: Boolean,
        override val supportsAnchoredShuffleCommand: Boolean = true,
        private val dropPlayWhenReadyOnShuffle: Boolean = false
    ) : ShuffleToggleTarget {
        override var playWhenReady: Boolean = initiallyPlaying
        val anchoredCommands = mutableListOf<Boolean>()
        val directModes = mutableListOf<Boolean>()
        var cancelRefillCount = 0
        var extendAutoplayCount = 0
        var restoreCount = 0

        override fun setShuffleMode(enabled: Boolean) {
            directModes += enabled
            if (dropPlayWhenReadyOnShuffle) playWhenReady = false
        }

        override fun sendAnchoredShuffleCommand(enabled: Boolean) {
            anchoredCommands += enabled
            if (dropPlayWhenReadyOnShuffle) playWhenReady = false
        }

        override fun restorePlayWhenReady() {
            restoreCount++
            playWhenReady = true
        }

        override fun cancelAutoplayRefill() {
            cancelRefillCount++
        }

        override fun maybeExtendAutoplay() {
            extendAutoplayCount++
        }
    }
}
