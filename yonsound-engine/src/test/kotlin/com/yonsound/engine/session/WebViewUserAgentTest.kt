package com.yonsound.engine.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewUserAgentTest {

    @Test
    fun `sanitizeWebViewUserAgent strips wv and Version markers while preserving real device model and Chrome version`() {
        val raw = "Mozilla/5.0 (Linux; Android 15; SM-S928B Build/AP3A.240905.015.A2; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Mobile Safari/537.36"
        val sanitized = sanitizeWebViewUserAgent(raw)
        assertEquals(
            "Mozilla/5.0 (Linux; Android 15; SM-S928B Build/AP3A.240905.015.A2) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.200 Mobile Safari/537.36",
            sanitized
        )
        assertTrue(sanitized!!.contains("SM-S928B"))
        assertTrue(sanitized.contains("Chrome/131.0.6778.200"))
        assertFalse(sanitized.contains("; wv"))
        assertFalse(sanitized.contains("Version/4.0"))
        assertFalse(sanitized.contains("Pixel 8"))
        assertNull(sanitizeWebViewUserAgent("   "))
        assertNull(sanitizeWebViewUserAgent(null))
    }
}
