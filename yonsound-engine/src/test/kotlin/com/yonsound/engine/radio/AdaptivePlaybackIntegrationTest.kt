package com.yonsound.engine.radio

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.ListeningHistoryStore
import com.yonsound.engine.library.ListeningSessionTracker
import com.yonsound.queue.DefaultQueueRecommendationEngine
import com.yonsound.queue.QueueBatch
import com.yonsound.queue.QueueContext
import com.yonsound.queue.QueueProvider
import com.yonsound.queue.QueueTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptivePlaybackIntegrationTest {
    @Test
    fun realPlayTimeThroughHistoryAndAdapterChangesChoiceThenForgetsAfterClear() = runTest {
        var now = 1_740_000_000_000L
        val history = ListeningHistoryStore()
        val tracker = ListeningSessionTracker({ now }, history::recordOrUpdate)
        val played = TrackItem("old", "Dulu", "Sore - Topic", durationMs = 180_000)
        val catalog = object : QueueProvider {
            override val id = "offline"
            override val priority = 1
            override fun supports(context: QueueContext) = true
            override suspend fun fetch(context: QueueContext) = QueueBatch(
                listOf(QueueTrack("cold", "Pagi", "Pagi"), QueueTrack("learned", "Senja", "Sore"))
            )
        }
        suspend fun firstWithNewEngine(): String {
            val radio = DefaultQueueRecommendationEngine(listOf(catalog), clockMs = { now })
            val profile = YonsoundQueueAdapter.buildTasteProfile(LibraryState(), history.events.value, now)
            val context = QueueContext(QueueTrack("seed", "Malam", "Malam"), tasteProfile = profile)
            return radio.nextBatch(context).tracks.first().id
        }
        tracker.onPlaybackProgress(played, played.durationMs, true)
        now += 1_000L
        tracker.onPlaybackProgress(played, played.durationMs, false)
        now += 180_000L
        assertEquals(1_000L, tracker.listenedMs(played.id))
        assertEquals("cold", firstWithNewEngine())
        tracker.onPlaybackProgress(played, played.durationMs, true)
        repeat(80) {
            now += 2_000L
            tracker.onPlaybackProgress(played, played.durationMs, true)
        }
        tracker.flush()
        assertEquals(1, history.events.value.size)
        assertEquals(161_000L, history.events.value.single().listenedMs)
        assertEquals("learned", firstWithNewEngine())
        history.clear()
        assertEquals("cold", firstWithNewEngine())
    }
}
