package com.yonsound.engine.playback

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job

/** Main-thread owner for a selection, including catalog lookup and waiting for MediaController.
 * Only the child scope belongs to this request. The caller and the shared controller stay alive.
 */
internal class LatestPlaybackSelection {
    private var pending: Job? = null

    suspend fun run(block: suspend () -> Unit) = coroutineScope {
        val current = coroutineContext.job
        val previous = pending
        pending = current
        previous?.cancel()
        try {
            block()
        } finally {
            if (pending === current) pending = null
        }
    }

    fun cancel() {
        val previous = pending
        pending = null
        previous?.cancel()
    }
}
