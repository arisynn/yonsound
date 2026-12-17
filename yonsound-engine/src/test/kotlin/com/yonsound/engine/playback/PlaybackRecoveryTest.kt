package com.yonsound.engine.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecoveryTest {
    @Test
    fun oneRetryAfterOfflineEmptyEvenIfNetworkKeepsFlapping() {
        val state = RefillRecovery()
        state.networkChanged(true)
        state.begin(isRecovery = false)
        assertFalse(state.networkChanged(false))
        assertFalse(state.finish(empty = true))
        assertTrue(state.networkChanged(true))
        assertFalse(state.networkChanged(true))
        state.begin(isRecovery = true)
        assertFalse(state.networkChanged(false))
        assertFalse(state.finish(empty = true))
        assertFalse(state.networkChanged(true))
    }

    @Test
    fun validatedBeforeTheEmptyResponseDoesNotLoseTheRetry() {
        val state = RefillRecovery()
        state.networkChanged(false)
        state.begin(isRecovery = false)
        assertFalse(state.networkChanged(true))
        assertTrue(state.finish(empty = true))
        assertFalse(state.networkChanged(true))
    }

    @Test
    fun onlineExhaustionSuccessAndCancelledSessionsNeverRetry() {
        val state = RefillRecovery()
        state.networkChanged(true)
        state.begin(isRecovery = false)
        assertFalse(state.finish(empty = true))
        state.networkChanged(false)
        assertFalse(state.networkChanged(true))
        state.networkChanged(false)
        state.begin(isRecovery = false)
        assertFalse(state.finish(empty = false))
        assertFalse(state.networkChanged(true))
        state.networkChanged(false)
        state.begin(isRecovery = false)
        state.finish(empty = true)
        state.cancel()
        assertFalse(state.networkChanged(true))
    }

    @Test
    fun rapidSelectionsCancelPendingLookupsButShareControllerInitialization() = runTest {
        val selection = LatestPlaybackSelection()
        val controller = CompletableDeferred<Unit>()
        val started = mutableListOf<Int>()
        val jobs = List(20) { index ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                selection.run {
                    controller.await()
                    delay(20L - index)
                    started += index
                }
            }
        }
        controller.complete(Unit)
        jobs.forEach { it.join() }
        assertEquals(listOf(19), started)
        assertTrue(jobs.dropLast(1).all { it.isCancelled })
        assertFalse(jobs.last().isCancelled)
    }

    @Test
    fun explicitPauseCancelsUnfinishedSelectionWithoutCancellingItsParent() = runTest {
        val selection = LatestPlaybackSelection()
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            selection.run { awaitCancellation() }
        }
        selection.cancel()
        pending.join()
        assertTrue(pending.isCancelled)
        var resumed = false
        selection.run { resumed = true }
        assertTrue(resumed)
    }
}
