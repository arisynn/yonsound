package com.yonsound.queue

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueDecisionTest {
    private data class Row(val key: String, val song: String, val origin: QueueOrigin)

    @Test
    fun moodRefreshKeepsCurrentAndOnlyTheManualCopyOfTheSameSong() {
        val queue = listOf(
            Row("history", "same", QueueOrigin.DISPOSABLE),
            Row("playing", "current", QueueOrigin.AUTOPLAY),
            Row("manual1", "same", QueueOrigin.MANUAL),
            Row("shelf", "shelf", QueueOrigin.DISPOSABLE),
            Row("manual2", "same", QueueOrigin.MANUAL),
            Row("radio", "same", QueueOrigin.AUTOPLAY),
            Row("album", "album", QueueOrigin.COLLECTION)
        ).toMutableList()
        // Removing one occurrence is not a song-wide ownership edit.
        queue.removeAt(2)
        val remove = QueueDecision.trimUpcoming(queue.size, 1, replaceDisposable = true) { queue[it].origin }
        remove.forEach { queue.removeAt(it) }
        assertEquals(listOf("history", "playing", "manual2", "album"), queue.map { it.key })
    }

    @Test
    fun playNextUsesFutureDuplicateButNeverMovesHistoryOrCurrent() {
        val ids = listOf("X", "A", "playlist", "X", "radio", "X")
        assertEquals(QueueDecision.PlayNext(2, 3), QueueDecision.playNext(ids.size, 1, "X", ids::get))
        assertEquals(QueueDecision.PlayNext(2, null), QueueDecision.playNext(ids.size, 1, "A", ids::get))
        assertEquals(QueueDecision.PlayNext(2, null), QueueDecision.playNext(2, 1, "X", ids::get))
        assertEquals(QueueDecision.PlayNext(0, null), QueueDecision.playNext(0, -1, "X", ids::get))
    }

    @Test
    fun undoRestoresOnlyTheMatchingGapAndNeverStealsAnAutoItem() {
        var keys = listOf("now", "r1", "r2")
        assertEquals(1, QueueDecision.undoIndex(keys.size, "now", "r1", keys::get))
        // A request for the old tail land before radio inserted during the snackbar.
        assertEquals(1, QueueDecision.undoIndex(keys.size, "now", null, keys::get))
        keys = listOf("now", "other", "r1")
        assertNull(QueueDecision.undoIndex(keys.size, "now", "r1", keys::get))
        assertNull(QueueDecision.undoIndex(keys.size, "old-now", "r1", keys::get))
        assertNull(QueueDecision.undoIndex(keys.size, null, null, keys::get))
        assertEquals(0, QueueDecision.undoIndex(0, null, null) { error("empty gap must not be indexed") })
    }

    @Test
    fun abaSameSongSameIndexCannotPublishAStaleBatchOrClearNewSpinner() {
        val gate = QueueDecision.RefillGate()
        val anchor = QueueDecision.RefillAnchor("occurrence-A", 2, 5, "MATCH", null)
        val first = gate.start(anchor)
        gate.cancel() // playlist replacement or manual edit; screen eventually looks identical
        val fresh = gate.start(anchor)
        assertFalse(gate.permits(first, anchor))
        assertFalse(gate.finish(first))
        assertTrue(gate.permits(fresh, anchor))
        assertFalse(gate.permits(fresh, anchor.copy(occurrence = "another-A")))
        assertFalse(gate.permits(fresh, anchor.copy(size = anchor.size + 1)))
        assertFalse(gate.permits(fresh, anchor.copy(chip = "new-mood")))
        assertTrue(gate.finish(fresh))
        assertFalse(gate.permits(fresh, anchor))
    }

    @Test
    fun passiveAndForcedRefillRespectRepeatAndShuffle() {
        fun allowed(size: Int, current: Int, playing: Boolean, repeat: Boolean, shuffle: Boolean, forced: Boolean) =
            QueueDecision.refillAllowed(size, current, playing, repeat, shuffle, forced, 3)
        assertFalse(allowed(12, 0, true, false, false, false))
        assertTrue(allowed(12, 8, true, false, false, false))
        assertFalse(allowed(12, 8, false, false, false, false))
        assertTrue(allowed(12, 8, false, false, false, true))
        assertFalse(allowed(12, 8, true, true, false, true))
        assertFalse(allowed(12, 8, true, false, true, true))
        assertFalse(allowed(0, -1, true, false, false, true))
    }

    @Test
    fun seededFuzzKeepsReferencePlayheadAndUserOrder() {
        val random = Random(0x50A9)
        repeat(1_000) {
            val size = random.nextInt(1, 100)
            val current = random.nextInt(size)
            val replaceDisposable = random.nextBoolean()
            val original = List(size) { index ->
                Row("row-$index", "song-${random.nextInt(8)}", QueueOrigin.entries.random(random))
            }
            val remaining = original.toMutableList()
            QueueDecision.trimUpcoming(size, current, replaceDisposable) { original[it].origin }
                .forEach { remaining.removeAt(it) }
            assertSame(original[current], remaining[current])
            assertEquals(
                original.filterIndexed { index, row ->
                    index <= current || (row.origin != QueueOrigin.AUTOPLAY &&
                        !(replaceDisposable && row.origin == QueueOrigin.DISPOSABLE))
                },
                remaining
            )
            val request = "song-${random.nextInt(8)}"
            val plan = QueueDecision.playNext(size, current, request) { original[it].song }
            assertEquals(current + 1, plan.insertionIndex)
            plan.moveFrom?.let { assertTrue(it > current) }
        }
    }
}
