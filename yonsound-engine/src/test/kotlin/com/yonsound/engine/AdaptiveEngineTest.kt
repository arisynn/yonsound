package com.yonsound.engine

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.rankForDiscovery
import com.yonsound.engine.api.searchArtworkUrl
import com.yonsound.engine.catalog.InnerTubeJsonHelpers
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.library.ListeningSessionTracker
import com.yonsound.engine.playback.PlaybackSessionSnapshot
import com.yonsound.engine.playback.PlaybackSessionStore
import com.yonsound.queue.QueueDecision
import com.yonsound.queue.QueueOrigin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AdaptiveEngineTest {
    private fun song(id: String, artist: String = id) = TrackItem(
        id, "Song $id", artist, durationMs = 180_000L, bitrateKbps = 320, sampleRateHz = 48_000
    )

    @Test
    fun nonQueryRankingKeepsMetadataDeduplicatesAndFollowsLocalChanges() {
        val songs = listOf(song("first"), song("familiar"), song("second"), song("third"), song("first"))
        assertEquals(songs.take(4), rankForDiscovery(songs, LibraryState(), emptyList()))
        val liked = LibraryState(likedTracks = listOf(song("favourite", "familiar - Topic")))
        assertSame(songs[1], rankForDiscovery(songs, liked, emptyList(), 2).first())
        val listened = listOf(ListeningEvent("x", "History", "third", listenedMs = 170_000L,
            timestampMs = 1234L, trackDurationMs = 180_000L))
        assertSame(songs[3], rankForDiscovery(songs, LibraryState(), listened, 1).single())
        assertEquals(emptyList<TrackItem>(), rankForDiscovery(songs, liked, listened, 0))
        assertEquals(5, songs.size)
    }

    @Test
    fun selectsSmallestAdequateCatalogThumbnailWithoutReplacingOriginal() {
        val thumbs = JSONObject("""{"thumbnails":[
            {"url":"https://img.example.test/large","width":1000,"height":1000},
            {"url":"https://img.example.test/card","width":192,"height":192},
            {"url":"https://img.example.test/row","width":144,"height":144},
            {"url":"https://img.example.test/tiny","width":44,"height":44},
            {"url":"https://other.example.test/wrong","width":132,"height":132}
        ]}""")
        val original = InnerTubeJsonHelpers.extractBestThumbnail(thumbs)
        assertEquals("https://img.example.test/large", original)
        assertEquals("https://img.example.test/row", searchArtworkUrl(original, 132))
        assertEquals("https://img.example.test/card", searchArtworkUrl(original, 186))
        assertEquals(original, searchArtworkUrl(original, 768))
    }

    @Test
    fun artworkUsesStableCdnSizesAndLeavesSignedLocalOrUnknownUrlsAlone() {
        val full = "https://lh3.googleusercontent.com/cover=w768-h768-l90"
        assertEquals(full.replace("768", "144"), searchArtworkUrl(full, 132))
        assertEquals(full.replace("768", "192"), searchArtworkUrl(full, 186))
        assertEquals(full.replace("768", "256"), searchArtworkUrl(full, 216))
        val wide = "https://lh3.googleusercontent.com/wide=w768-h384-l90"
        assertEquals(wide.replace("768-h384", "288-h144"), searchArtworkUrl(wide, 132))
        listOf(null, "content://art/local", "file:///art/local.jpg", "https://unknown.example/a=w768-h768",
            "$full?auth=fake", "https://lh3.googleusercontent.com/no-dimensions").forEach {
            assertEquals(it, searchArtworkUrl(it, 132))
        }
    }

    @Test
    fun cancellingSupersededSearchCancelsOkHttpCallAndDoesNotFetchAnotherPage() = runBlocking {
        val started = CompletableDeferred<Call>()
        val finish = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(chain.call())
            finish.await(3, TimeUnit.SECONDS)
            throw IOException("fixture never reaches the network")
        }.build()
        try {
            val feed = YonsoundSmartFeed(client = client, visitorDataProvider = { null })
            val job = launch(Dispatchers.IO) { feed.searchTracks("old", null, 10) }
            val request = withTimeout(3_000L) { started.await() }
            withTimeout(2_000L) { job.cancelAndJoin() }
            assertTrue(request.isCanceled())
        } finally {
            finish.countDown()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun ownershipRoundTripKeepsManualItemsAfterGeneratedOnesAndOriginalPlayhead() {
        val file = Files.createTempFile("yon-session", ".json").toFile()
        try {
            val store = PlaybackSessionStore(file)
            val queue = listOf("past", "current", "autoA", "manual", "autoB", "manual2").map { song(it) }
            val snapshot = PlaybackSessionSnapshot(
                queue = queue, currentIndex = 1, positionMs = 59_000L, isRadioContinuation = true,
                autoplayIds = setOf("past", "current", "autoA", "autoB")
            )
            store.save(snapshot)
            val restored = requireNotNull(store.load())
            assertEquals(snapshot.autoplayIds, restored.autoplayIds)
            val kept = restored.queue.toMutableList()
            val indices = QueueDecision.trimUpcoming(kept.size, restored.currentIndex, false) { restored.queueOrigins[it] }
            assertEquals(listOf(4, 2), indices)
            indices.forEach { kept.removeAt(it) }
            assertEquals(listOf("past", "current", "manual", "manual2"), kept.map { it.id })
            assertEquals(59_000L, restored.positionMs)
            store.save(snapshot.copy(autoplayIds = emptySet()))
            assertTrue(requireNotNull(store.load()).autoplayIds.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test
    fun seekingAndPausedTimeDoNotInflateTasteSignals() {
        var clock = 0L
        val tracker = ListeningSessionTracker({ clock }) { error("too short") }
        val song = song("seek")
        tracker.onPlaybackProgress(song, song.durationMs, true)
        clock += 1_500L
        tracker.onPlaybackProgress(song, song.durationMs, false)
        clock += 100_000L
        assertEquals(1_500L, tracker.listenedMs(song.id))
        assertEquals(0L, tracker.listenedMs("different"))
    }

    @Test
    fun automaticQualityWorksAgainOnceManualSelectionIsCleared() {
        assertEquals(AudioQuality.HIGH, effectiveAudioQuality(AudioQuality.HIGH, metered = true))
        assertEquals(AudioQuality.MEDIUM, effectiveAudioQuality(AudioQuality.MEDIUM, metered = false))
        assertEquals(AudioQuality.MEDIUM, effectiveAudioQuality(null, metered = true))
        assertEquals(AudioQuality.HIGH, effectiveAudioQuality(null, metered = false))
    }

    @Test
    fun moodSwitchReplacesDisposableShelfAndAutoplayWhileKeepingManualItems() {
        val queue = listOf("past", "current", "shelf1", "manual", "autoA", "shelf2", "manual2")
        val manual = setOf("manual", "manual2")
        val indices = QueueDecision.trimUpcoming(queue.size, current = 1, replaceDisposable = true) {
            if (queue[it] in manual) QueueOrigin.MANUAL else QueueOrigin.DISPOSABLE
        }
        assertEquals(listOf(5, 4, 2), indices)
        val kept = queue.toMutableList()
        indices.forEach { kept.removeAt(it) }
        assertEquals(listOf("past", "current", "manual", "manual2"), kept)
    }
}
