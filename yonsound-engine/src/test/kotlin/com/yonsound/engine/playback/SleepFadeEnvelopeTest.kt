package com.yonsound.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepFadeEnvelopeTest {
    @Test
    fun computeSleepFadeFactorStaysFullOutsideWindowAndRampsDownToZero() {
        assertEquals(1f, computeSleepFadeFactor(remainingMs = 15_000L, fadeWindowMs = 10_000L), 0.001f)
        assertEquals(1f, computeSleepFadeFactor(remainingMs = 10_000L, fadeWindowMs = 10_000L), 0.001f)
        assertEquals(0.5f, computeSleepFadeFactor(remainingMs = 5_000L, fadeWindowMs = 10_000L), 0.001f)
        assertEquals(0.1f, computeSleepFadeFactor(remainingMs = 1_000L, fadeWindowMs = 10_000L), 0.001f)
        assertEquals(0f, computeSleepFadeFactor(remainingMs = 0L, fadeWindowMs = 10_000L), 0.001f)
        assertEquals(0f, computeSleepFadeFactor(remainingMs = -500L, fadeWindowMs = 10_000L), 0.001f)
        assertTrue(computeSleepFadeFactor(remainingMs = 2_000L, fadeWindowMs = 10_000L) <
            computeSleepFadeFactor(remainingMs = 6_000L, fadeWindowMs = 10_000L))
    }
}
