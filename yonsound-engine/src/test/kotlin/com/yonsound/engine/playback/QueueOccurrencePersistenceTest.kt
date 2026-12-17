package com.yonsound.engine.playback

import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.TrackItem
import com.yonsound.queue.QueueDecision
import com.yonsound.queue.QueueOrigin
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueOccurrencePersistenceTest {
    @get:Rule val folder = TemporaryFolder()

    private fun track(id: String) = TrackItem(id = id, title = id, artist = "artist", durationMs = 0L)

    @Test
    fun aNewSearchAfterRestartConsumesOneMatchingManualRowAndDropsOldRadio() {
        val file = File(folder.root, "session.json")
        val songs = listOf("selected", "manual1", "manual2", "manual1", "radio01").map(::track)
        PlaybackSessionStore(file).save(PlaybackSessionSnapshot(
            queue = songs,
            queueOrigins = listOf(
                QueueOrigin.DISPOSABLE, QueueOrigin.MANUAL, QueueOrigin.MANUAL,
                QueueOrigin.MANUAL, QueueOrigin.AUTOPLAY
            ),
            playbackContextType = PlaybackContextType.SEARCH,
            playbackContextTitle = "selected",
            currentIndex = 0,
            positionMs = 17_000L,
            autoplayEnabled = true
        ))
        val restored = requireNotNull(PlaybackSessionStore(file).load())
        assertEquals(PlaybackContextType.SEARCH, restored.playbackContextType)
        assertEquals("selected", restored.playbackContextTitle)
        assertEquals(17_000L, restored.positionMs)
        assertEquals(true, restored.autoplayEnabled)
        val tail = QueueDecision.searchTail(
            restored.queue.size, restored.currentIndex, "manual1",
            restored.queueOrigins::get, { restored.queue[it].id }
        )
        assertEquals(listOf(2, 3), tail)
    }

    @Test
    fun endOfLongPlaylistRetainsHistoryAndIndependentRadioPreference() {
        val store = PlaybackSessionStore(File(folder.root, "session.json"))
        val queue = List(2_000) { track("song$it") }
        store.save(PlaybackSessionSnapshot(
            queue = queue, currentIndex = queue.lastIndex, positionMs = 22_000,
            isPlaylistQueue = true, autoplayEnabled = false, standaloneAutoplay = true, radioMood = RadioMood.CHILL
        ))
        val saved = requireNotNull(store.load())
        assertEquals(queue.takeLast(PlaybackSessionStore.MAX_PERSISTED_QUEUE), saved.queue)
        assertEquals(saved.queue.lastIndex, saved.currentIndex)
        assertEquals(22_000L, saved.positionMs)
        assertEquals(false, saved.autoplayEnabled)
        assertEquals(true, saved.standaloneAutoplay)
        assertEquals(RadioMood.CHILL, saved.radioMood)
    }

    @Test
    fun cropKeepsDuplicateOriginsAlignedWithPlayheadAndSupportsTheMoodFixAfterRestore() {
        val manual = 203
        val radio = 205
        val current = 202
        val queue = List(340) { index -> track(if (index == manual || index == radio) "same" else "$index") }
        val origins = List(queue.size) {
            when (it) {
                current -> QueueOrigin.COLLECTION
                manual -> QueueOrigin.MANUAL
                radio -> QueueOrigin.AUTOPLAY
                else -> QueueOrigin.DISPOSABLE
            }
        }
        val store = PlaybackSessionStore(File(folder.root, "state.json"))
        store.save(PlaybackSessionSnapshot(queue = queue, currentIndex = current, positionMs = 9_651, queueOrigins = origins))
        val restored = requireNotNull(store.load())
        assertEquals(queue[current], restored.queue[restored.currentIndex])
        assertEquals(9_651L, restored.positionMs)
        val restoredDuplicates = restored.queue.indices.filter { restored.queue[it].id == "same" }
        assertEquals(listOf(QueueOrigin.MANUAL, QueueOrigin.AUTOPLAY), restoredDuplicates.map { restored.queueOrigins[it] })
        val trim = QueueDecision.trimUpcoming(restored.queue.size, restored.currentIndex, true) { restored.queueOrigins[it] }
        assertEquals(listOf(restoredDuplicates.last()), restoredDuplicates.filter { it in trim })
    }

    @Test
    fun olderFileWithNoManualLabelsNeverGuessesDuplicateOwnership() {
        val file = folder.newFile("legacy.json")
        file.writeText("""
            {"version":1,"currentIndex":1,"positionMs":1200,"queue":[
                {"id":"same","title":"same","autoplay":true},
                {"id":"same","title":"same","autoplay":true},
                {"id":"recommendation","title":"R","autoplay":true},
                {"id":"shelf","title":"S"}
            ]}
        """.trimIndent())
        val restored = requireNotNull(PlaybackSessionStore(file).load())
        assertEquals(
            listOf(QueueOrigin.UNKNOWN, QueueOrigin.UNKNOWN, QueueOrigin.AUTOPLAY, QueueOrigin.UNKNOWN),
            restored.queueOrigins
        )
        assertEquals(listOf(2), QueueDecision.trimUpcoming(restored.queue.size, 1, true) { restored.queueOrigins[it] })
        assertEquals(1_200L, restored.positionMs)
    }

    @Test
    fun corruptCurrentRowDoesNotTransferItsPositionToTheNextTrack() {
        val file = folder.newFile("corrupt.json")
        file.writeText("""
            {"version":1,"currentIndex":1,"positionMs":56789,"queue":[
                {"id":"past","title":"Past","queueOrigin":"MANUAL"},
                {"id":"","title":"Invalid"},
                {"id":"next","title":"Next","queueOrigin":"COLLECTION"}
            ]}
        """.trimIndent())
        val restored = requireNotNull(PlaybackSessionStore(file).load())
        assertEquals("next", restored.queue[restored.currentIndex].id)
        assertEquals(0L, restored.positionMs)
        assertEquals(QueueOrigin.COLLECTION, restored.queueOrigins[restored.currentIndex])
    }
}
