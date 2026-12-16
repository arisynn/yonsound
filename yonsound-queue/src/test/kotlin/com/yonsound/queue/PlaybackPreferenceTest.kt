package com.yonsound.queue

import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PlaybackPreferenceTest {
    private val now = 1_740_000_000_000L
    private val seed = track("seed", "seed band")
    private fun track(id: String, artist: String) = QueueTrack(id, "Song $id", artist, durationMs = 180_000)
    private fun signal(id: String, artist: String, time: Long) = ListeningSignal(id, artist, 175_000, 180_000, time)

    private class Catalog(val pool: List<QueueTrack>) : QueueProvider {
        override val id = "fixture"
        override val priority = 100
        val requests = mutableListOf<QueueContext>()
        override fun supports(context: QueueContext): Boolean {
            requests += context
            return true
        }
        override suspend fun fetch(context: QueueContext): QueueBatch {
            requests += context
            return QueueBatch(pool)
        }
    }

    private fun engine(source: Catalog, clock: () -> Long = { now }) = DefaultQueueRecommendationEngine(
        listOf(source), reranker = NavidromeTasteReranker(zoneId = ZoneOffset.UTC), clockMs = clock
    )

    @Test
    fun balancedSyntheticHoldoutLearnsOrderNotPopularity() = runTest {
        // Four equally frequent successors. Each has a new unseen ID at test time.
        // Rotate provider order and playback anchor independently to avoid first-position bias.
        val history = buildList {
            repeat(8) { cycle ->
                repeat(4) { i ->
                    val time = now - 40_000_000 + (cycle * 4 + i) * 600_000L
                    add(signal("from$cycle-$i", "From $i", time))
                    add(signal("to$cycle-$i", "To $i", time + 180_000))
                }
            }
        }
        var coldHits = 0
        var learnedHits = 0
        repeat(4) { rotation ->
            val pool = List(4) { (it + rotation) % 4 }.map { track("unseen$it", "To $it") }
            val radio = engine(Catalog(pool))
            repeat(4) { i ->
                val anchor = track("anchor$i", "From $i")
                // The last user-queued song, not necessarily the current playhead, is the anchor.
                val context = QueueContext(seed, currentQueue = listOf(seed, anchor), desiredCount = 1)
                val trained = context.copy(tasteProfile = UserTasteProfile(listeningSignals = history))
                if (radio.nextBatch(context).tracks.single().id == "unseen$i") coldHits++
                val predicted = radio.nextBatch(trained).tracks.single()
                if (predicted.id == "unseen$i") learnedHits++
                assertEquals(predicted, radio.nextBatch(trained).tracks.single())
            }
        }
        assertEquals(4, coldHits)
        assertEquals(16, learnedHits)
    }

    @Test
    fun recomputesNextArtistAfterEachPickAndNeverEditsPinnedQueue() = runTest {
        val history = buildList {
            repeat(7) { cycle ->
                val start = now - 30_000_000 + cycle * 1_000_000L
                listOf("Alpha", "Beta", "Gamma").forEachIndexed { index, artist ->
                    add(signal("old$artist$cycle", artist, start + 180_000 * index))
                }
            }
        }
        val pinned = listOf(seed, track("user", "User"))
        val pool = listOf(track("a", "Alpha"), track("g", "Gamma"), track("b", "Beta"))
        val radio = engine(Catalog(pinned + pool))
        val context = QueueContext(seed, currentQueue = pinned, tasteProfile = UserTasteProfile(
            listeningSignals = history, likedTrackIds = setOf("a")
        ))
        assertEquals(listOf("a", "b", "g"), radio.nextBatch(context).tracks.map { it.id })
        assertEquals(listOf("seed", "user"), pinned.map { it.id })
        val chip = QueueMoodOption("native", "Native", params = "selection")
        assertEquals(listOf("a", "g", "b"), radio.nextBatch(context.copy(activeMoodChip = chip)).tracks.map { it.id })
    }

    @Test
    fun oppositeFeedbackReversesIdenticalCatalogAndSessionCanRecover() = runTest {
        var clock = now
        val pool = listOf(track("a", "Alpha"), track("b", "Beta"))
        val radio = engine(Catalog(pool)) { clock }
        suspend fun first() = radio.nextBatch(QueueContext(seed)).tracks.first().id
        assertEquals("a", first())
        radio.recordCompletion(track("other", "Beta - Topic"), 176_000, 180_000)
        assertEquals("b", first())
        radio.recordSkip(track("skipBeta", "Beta"), 7_000)
        assertEquals("a", first())
        repeat(3) { radio.recordCompletion(track("love$it", "Beta"), 175_000, 180_000) }
        assertEquals("b", first())
        clock += 4 * 60 * 60_000L
        assertEquals("a", first())
        radio.recordSkip(track("skipAlpha", "Alpha"), 6_000)
        assertEquals("b", first())
        radio.resetSession()
        assertEquals("a", first())
    }

    @Test
    fun aSkippedArtistCannotHijackAnExplorationSlot() = runTest {
        val pool = listOf(track("a", "Alpha"), track("b", "Beta"), track("c", "Gamma"), track("d", "Delta"))
        val radio = engine(Catalog(pool))
        radio.recordSkip(track("other", "Delta"), 4_000)
        val profile = UserTasteProfile(likedArtists = setOf("Alpha", "Beta", "Gamma"))
        val ctx = QueueContext(seed, tasteProfile = profile, desiredCount = 3)
        assertEquals(listOf("a", "b", "c"), radio.nextBatch(ctx).tracks.map { it.id })
        radio.resetSession()
        assertEquals(listOf("a", "b", "d"), radio.nextBatch(ctx).tracks.map { it.id })
    }

    @Test
    fun dismissalIsNotArtistRejectionAndUndoReleasesOnlyTheLatestRemoval() = runTest {
        val a = track("a", "Alpha")
        val b = track("b", "Alpha")
        val radio = engine(Catalog(listOf(a, b, track("c", "Beta"))))
        radio.recordDismiss(a)
        assertEquals("b", radio.nextBatch(QueueContext(seed)).tracks.first().id)
        radio.recordDismiss(b)
        radio.undoDismiss(a.id)
        assertEquals(listOf("c"), radio.nextBatch(QueueContext(seed)).tracks.map { it.id })
        radio.undoDismiss(b.id)
        assertEquals("b", radio.nextBatch(QueueContext(seed)).tracks.first().id)
    }

    @Test
    fun ignoresDuplicateFlushFutureHistoryAndUnlabelledInterruptions() {
        val ranker = NavidromeTasteReranker(zoneId = ZoneOffset.UTC)
        val candidate = track("new", "Alpha")
        fun score(vararg history: ListeningSignal): Double = ranker.scoreCandidates(
            listOf(candidate), QueueContext(seed, tasteProfile = UserTasteProfile(listeningSignals = history.toList())), now
        ).single().score
        val play = signal("past", "Alpha", now - 300_000L)
        assertEquals(score(play), score(play.copy(listenedMs = 30_000), play, play), 0.0)
        assertEquals(score(), score(play.copy(listenedMs = 4_000), play.copy(timestampMs = now + 1000)), 0.0)
        assertTrue(score(play) > score(play.copy(timestampMs = now - 300L * 86_400_000)))
        val tail = Array(512) { signal("t$it", "Other", now - 512L + it) }
        assertEquals(score(*tail), score(play, *tail), 0.0)
    }

    @Test
    fun noRawHistoryOrLocalFilesCrossProviderBoundaryIncludingSecondarySeeds() = runTest {
        val privateSong = track("private", "Hidden").copy(localUri = "file:///private/song.mp3")
        val catalog = Catalog(listOf(track("candidate", "Beta")))
        val radio = engine(catalog)
        radio.recordCompletion(privateSong, 165_000, 180_000)
        val ctx = QueueContext(
            seed, sessionHistory = listOf(seed, privateSong),
            currentQueue = listOf(privateSong, seed),
            playlistContextTracks = listOf(seed, track("mix", "Mix").copy(localUri = "file:///private/mix.mp3")),
            tasteProfile = UserTasteProfile(
                likedTrackIds = setOf(privateSong.id),
                listeningSignals = listOf(signal("private", "Hidden", now - 30_000)),
                libraryFallback = listOf(privateSong)
            )
        )
        assertEquals("candidate", radio.nextBatch(ctx).tracks.single().id)
        assertTrue(catalog.requests.size >= 4)
        for (request in catalog.requests) {
            assertEquals(UserTasteProfile(), request.tasteProfile)
            assertTrue(request.hasPlaybackTrail)
            assertTrue(request.sessionHistory.isEmpty() && request.currentQueue.isEmpty())
            assertTrue(request.playlistContextTracks.isEmpty())
            assertNull(request.seedTrack.localUri)
            assertNull(request.currentTrack.localUri)
            assertNotEquals(privateSong.id, request.seedTrack.id)
        }
    }

    @Test
    fun transitionNeedsAnExplicitIntentAndRealAudibleTime() {
        fun feedback(
            origin: QueueOrigin = QueueOrigin.AUTOPLAY,
            listened: Long = 7_000,
            duration: Long = 180_000,
            next: Boolean = true,
            natural: Boolean = false,
            enabled: Boolean = true,
            failed: Boolean = false
        ) = QueueDecision.feedback(origin, listened, duration, next, natural, enabled, failed)
        assertEquals(QueueFeedbackEvent.SKIPPED_FAST, feedback())
        assertEquals(QueueFeedbackEvent.COMPLETED, feedback(duration = 10_000))
        assertEquals(QueueFeedbackEvent.COMPLETED, feedback(listened = 160_000, next = false, natural = true))
        for (origin in QueueOrigin.entries.filterNot { it == QueueOrigin.AUTOPLAY }) assertNull(feedback(origin))
        assertNull(feedback(next = false, natural = true))
        assertNull(feedback(next = false, listened = 90_000))
        assertNull(feedback(failed = true))
        assertNull(feedback(enabled = false))
        assertNull(feedback(listened = 1_000))
        assertNull(feedback(listened = 20_000))
    }
}
