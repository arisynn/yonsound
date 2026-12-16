package com.yonsound.queue

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AdaptiveQueueTest {
    private fun song(id: String, artist: String = id, title: String = "Title $id") =
        QueueTrack(id, title, artist, durationMs = 180_000)
    private val seed = song("seed")
    private fun source(priority: Int = 50, fetcher: suspend (QueueContext) -> QueueBatch) =
        object : QueueProvider {
            override val id = "source_$priority"
            override val priority = priority
            override fun supports(context: QueueContext) = true
            override suspend fun fetch(context: QueueContext) = fetcher(context)
        }

    @Test
    fun completionAndSavedArtistPromoteNewSongsButReserveDiscoverySlots() = runTest {
        val pool = listOf(song("unknown"), song("a"), song("b"), song("c"), song("d"), song("e"), song("f"))
        val profile = UserTasteProfile(
            likedTrackArtists = setOf("a - Topic", "b", "c", "d", "e"),
            listeningSignals = listOf(ListeningSignal("different", "b", 176_000, 180_000))
        )
        val engine = DefaultQueueRecommendationEngine(listOf(source { QueueBatch(pool) }))
        val context = QueueContext(seed, tasteProfile = profile, desiredCount = 6)
        val ids = engine.nextBatch(context).tracks.map { it.id }
        assertEquals(listOf("b", "a", "unknown", "c", "d", "f"), ids)
        assertEquals(ids, engine.nextBatch(context).tracks.map { it.id })
        assertEquals("unknown", engine.nextBatch(context.copy(tasteProfile = UserTasteProfile())).tracks.first().id)
    }

    @Test
    fun curationPreservesSharedManualQueueAndExcludesRejectedTracksEvenInSmallPools() = runTest {
        val current = song("current")
        val manual = listOf(seed, current, song("pinned"), song("next"))
        val duplicate = song("other", "pinned - Topic", "Title pinned (Official Audio)")
        val pool = manual + duplicate + listOf(song("skip"), song("removed"), song("fresh"))
        val engine = DefaultQueueRecommendationEngine(listOf(source { QueueBatch(pool) }))
        engine.recordSkip(song("skip"), 1_000L)
        engine.recordDismiss(song("removed"))
        val batch = engine.nextBatch(QueueContext(seed, current, currentQueue = manual))
        assertEquals(listOf("fresh"), batch.tracks.map { it.id })
        assertEquals(listOf("seed", "current", "pinned", "next"), manual.map { it.id })
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun slowAndFailingProvidersUseOneFilteredLocalPassWithoutSendingFavourites() = runTest {
        var calls = 0
        val slow = source(100) {
            calls++
            assertTrue(it.tasteProfile.libraryFallback.isEmpty())
            delay(90_000L)
            QueueBatch(listOf(song("late")))
        }
        val broken = source {
            calls++
            throw IOException("offline")
        }
        val profile = UserTasteProfile(
            libraryFallback = listOf(seed, song("manual"), song("skip"), song("liked"), song("liked")),
            likedTrackIds = setOf("liked"),
            skippedTrackIds = setOf("skip")
        )
        val ctx = QueueContext(seed, currentQueue = listOf(song("manual")), tasteProfile = profile)
        val engine = DefaultQueueRecommendationEngine(listOf(slow, broken))
        assertEquals(listOf("liked"), engine.nextBatch(ctx).tracks.map { it.id })
        assertEquals(2, calls)
        assertTrue(testScheduler.currentTime <= 8_000L)
        assertTrue(engine.nextBatch(ctx.copy(activeMoodMode = QueueMoodMode.UPBEAT)).tracks.isEmpty())
        assertTrue(engine.nextBatch(ctx.copy(desiredCount = 0)).tracks.isEmpty())
        assertEquals(4, calls)
    }

    @Test
    fun newSeedCancelsPendingWorkAndNeverConsumesOldCursors() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val seen = mutableListOf<Pair<String?, String?>>()
        val engine = DefaultQueueRecommendationEngine(listOf(source { context ->
            seen += context.continuationToken to context.automixPlaylistId
            if (context.seedTrack == seed) {
                started.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
            QueueBatch(listOf(song("new")), continuationToken = "next", automixPlaylistId = "mix")
        }))
        val stale = async { engine.nextBatch(QueueContext(seed)) }
        started.await()
        val changed = QueueContext(song("newSeed"), continuationToken = "stale", automixPlaylistId = "old")
        assertEquals("new", engine.nextBatch(changed).tracks.single().id)
        stopped.await()
        stale.join()
        assertTrue(stale.isCancelled)
        assertEquals(null to null, seen.last())
        val more = engine.nextBatch(changed.copy(continuationToken = null, automixPlaylistId = null))
        assertEquals("next" to "mix", seen.last())
        assertEquals(null, more.continuationToken)
    }

    @Test
    fun skipShiftDiscardsCallerCursorAndResetStartsClean() = runTest {
        val observed = mutableListOf<QueueContext>()
        val engine = DefaultQueueRecommendationEngine(listOf(source { context ->
            observed += context
            QueueBatch(listOf(song("safe"), song("skip")), "cursor", "radio")
        }))
        val context = QueueContext(seed)
        engine.nextBatch(context)
        engine.recordSkip(song("skip"), 1_000L)
        engine.recordSkip(song("skip2"), 2_000L)
        assertTrue(engine.consumeSkipRefreshSignal())
        assertFalse(engine.consumeSkipRefreshSignal())
        engine.nextBatch(context.copy(continuationToken = "cursor", automixPlaylistId = "radio"))
        assertEquals(null, observed.last().continuationToken)
        assertEquals(null, observed.last().automixPlaylistId)
        val old = observed.last()
        assertTrue("skip" in old.tasteProfile.skippedTrackIds)
        engine.resetSession()
        assertTrue(engine.nextBatch(context).tracks.any { it.id == "skip" })
        assertTrue(observed.last().tasteProfile.skippedTrackIds.isEmpty())
    }

    @Test
    fun providerOrderIsStableAcrossCompletionOrderAndMoodChanges() = runTest {
        val first = source(100) { ctx ->
            delay(100)
            QueueBatch(listOf(song("a"), song("b")), "cursor", "mix",
                availableMoodChips = listOf(QueueMoodOption("test", ctx.activeMoodMode.name)))
        }
        val second = source { QueueBatch(listOf(song("z"), song("a"))) }
        val engine = DefaultQueueRecommendationEngine(listOf(second, first))
        repeat(5) {
            val batch = engine.nextBatch(QueueContext(seed))
            assertEquals(listOf("a", "b", "z"), batch.tracks.map { it.id })
        }
        val mood = engine.nextBatch(QueueContext(seed, activeMoodMode = QueueMoodMode.CHILL))
        assertEquals("CHILL", mood.availableMoodChips.single().label)
    }
}
