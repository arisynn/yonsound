package com.yonsound.app

import com.yonsound.app.ui.settings.SupportPromptPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportPromptPolicyTest {
    private val dayMs = 24L * 60L * 60L * 1000L

    @Test
    fun `blocks prompt before minimum days or launch count`() {
        val t0 = 1_700_000_000_000L
        assertFalse(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 10,
                promptCount = 0,
                lastPromptMs = 0L,
                optedOut = false,
                nowMs = t0 + 2 * dayMs
            )
        )
        assertFalse(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 4,
                promptCount = 0,
                lastPromptMs = 0L,
                optedOut = false,
                nowMs = t0 + 5 * dayMs
            )
        )
    }

    @Test
    fun `allows prompt after threshold and respects cooldown, max count, and opt-out`() {
        val t0 = 1_700_000_000_000L
        val eligibleAt = t0 + 3 * dayMs
        assertTrue(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 5,
                promptCount = 0,
                lastPromptMs = 0L,
                optedOut = false,
                nowMs = eligibleAt
            )
        )
        // Blocked during 30-day cooldown
        assertFalse(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 12,
                promptCount = 1,
                lastPromptMs = eligibleAt,
                optedOut = false,
                nowMs = eligibleAt + 15 * dayMs
            )
        )
        // Allowed once more after 30-day cooldown
        assertTrue(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 20,
                promptCount = 1,
                lastPromptMs = eligibleAt,
                optedOut = false,
                nowMs = eligibleAt + 31 * dayMs
            )
        )
        // Permanently blocked after 2 lifetime prompts
        assertFalse(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 50,
                promptCount = 2,
                lastPromptMs = eligibleAt + 31 * dayMs,
                optedOut = false,
                nowMs = eligibleAt + 90 * dayMs
            )
        )
        // Permanently blocked when opted out
        assertFalse(
            SupportPromptPolicy.isEligible(
                firstSeenMs = t0,
                launchCount = 50,
                promptCount = 0,
                lastPromptMs = 0L,
                optedOut = true,
                nowMs = eligibleAt + 90 * dayMs
            )
        )
    }
}
