package com.yonsound.queue

/** How an occurrence entered the timeline, independent of its catalog track ID. */
enum class QueueOrigin {
    /** Playback restored from an older session with no reliable provenance. */
    UNKNOWN,
    COLLECTION,
    DISPOSABLE,
    AUTOPLAY,
    MANUAL
}

/** Pure timeline policy. A caller applies only the returned edits, never replaces the playlist. */
object QueueDecision {
    /**
     * A track change alone is never negative evidence. The controller must establish
     * explicit forward navigation, correct occurrence, actual play time and clean playback.
     * In particular, advancing a user-curated list is not voting against its artist.
     */
    fun feedback(
        origin: QueueOrigin,
        listenedMs: Long,
        durationMs: Long,
        explicitNext: Boolean,
        naturalEnd: Boolean,
        enabled: Boolean,
        failed: Boolean
    ): QueueFeedbackEvent? {
        if (!enabled || failed || listenedMs < 0L || (!explicitNext && !naturalEnd)) return null
        if (listenedMs >= 45_000L ||
            (listenedMs >= 5_000L && durationMs > 0 && listenedMs.toDouble() / durationMs >= .60)
        ) return QueueFeedbackEvent.COMPLETED
        return if (explicitNext && !naturalEnd && origin == QueueOrigin.AUTOPLAY &&
            listenedMs in 2_000L until 20_000L
        ) QueueFeedbackEvent.SKIPPED_FAST else null
    }

    /** Descending indices are safe to remove without touching the playhead or history. */
    fun trimUpcoming(
        size: Int,
        current: Int,
        replaceDisposable: Boolean,
        originAt: (Int) -> QueueOrigin
    ): List<Int> {
        if (current !in 0 until size) return emptyList()
        return (size - 1 downTo current + 1).filter { index ->
            when (originAt(index)) {
                QueueOrigin.AUTOPLAY -> true
                QueueOrigin.DISPOSABLE -> replaceDisposable
                else -> false
            }
        }
    }

    /** Only explicit future choices survive a new search. Consume a matching row exactly once. */
    fun searchTail(
        size: Int,
        current: Int,
        selectedId: String,
        originAt: (Int) -> QueueOrigin,
        idAt: (Int) -> String
    ): List<Int> {
        if (current !in 0 until size) return emptyList()
        var consumed = false
        return (current + 1 until size).filter { index ->
            if (originAt(index) != QueueOrigin.MANUAL) return@filter false
            if (!consumed && idAt(index) == selectedId) {
                consumed = true
                return@filter false
            }
            true
        }
    }

    /** Look up the live position at command execution, even if the UI still displays an older order. */
    fun occurrenceIndex(size: Int, key: String, keyAt: (Int) -> String?): Int? =
        (0 until size).firstOrNull { keyAt(it) == key }

    data class PlayNext(val insertionIndex: Int, val moveFrom: Int?)

    /** Reuse the nearest future occurrence only. Never extract a duplicate from playback history. */
    fun playNext(size: Int, current: Int, trackId: String, idAt: (Int) -> String): PlayNext {
        if (current !in 0 until size) return PlayNext(size, null)
        val next = current + 1
        return PlayNext(next, (next until size).firstOrNull { idAt(it) == trackId })
    }

    /** Restore only into the same gap. Appended radio items cannot steal an old tail slot. */
    fun undoIndex(size: Int, previous: String?, following: String?, keyAt: (Int) -> String?): Int? {
        if (previous == null && following == null) return 0.takeIf { size == 0 }
        val insertAt = if (previous == null) 0 else {
            ((0 until size).firstOrNull { keyAt(it) == previous } ?: return null) + 1
        }
        return insertAt.takeIf { following == null || (it < size && keyAt(it) == following) }
    }

    fun refillAllowed(
        size: Int,
        current: Int,
        playingIntent: Boolean,
        looping: Boolean,
        shuffled: Boolean,
        forced: Boolean,
        lookaheadThreshold: Int,
        remainingInOrder: Int? = null,
        allowShuffled: Boolean = false
    ): Boolean {
        val remaining = remainingInOrder ?: (size - current - 1)
        return current in 0 until size && !looping && (!shuffled || allowShuffled) &&
            (forced || (playingIntent && remaining <= lookaheadThreshold))
    }

    /** Current identity and user intent must still match when a suspended refill returns. */
    data class RefillAnchor(
        val occurrence: String,
        val index: Int,
        val size: Int,
        val mood: String,
        val chip: String?
    )

    class RefillGate {
        // Tickets are opaque identities. Even A → B → A cannot revive the first A.
        class Ticket internal constructor(internal val anchor: RefillAnchor)
        private var pending: Ticket? = null

        fun start(anchor: RefillAnchor): Ticket = Ticket(anchor).also { pending = it }

        fun cancel() {
            pending = null
        }

        fun permits(ticket: Ticket, current: RefillAnchor?): Boolean =
            pending === ticket && ticket.anchor == current

        fun finish(ticket: Ticket): Boolean {
            if (pending !== ticket) return false
            pending = null
            return true
        }
    }
}
