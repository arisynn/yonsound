package com.yonsound.engine.playback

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
