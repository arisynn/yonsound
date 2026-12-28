package com.yonsound.app

import com.yonsound.app.state.shouldClearVerificationPromptsOnStatus
import com.yonsound.engine.api.PlaybackStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationPromptClearTest {
    @Test
    fun clearsVerificationPromptsOnlyWhenTrackActuallyPlays() {
        assertTrue(shouldClearVerificationPromptsOnStatus(PlaybackStatus.PLAYING))

        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.IDLE))
        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.BUFFERING))
        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.READY))
        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.PAUSED))
        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.ENDED))
        assertFalse(shouldClearVerificationPromptsOnStatus(PlaybackStatus.ERROR))
    }
}
