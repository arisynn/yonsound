package com.yonsound.engine.catalog

import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.core.PlayerScriptException
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.playback.YonsoundSourceBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class YonsoundCatalogGatewayUtilsTest {

    @Test
    fun `extractVideoId parses standard, music, and short urls`() {
        assertEquals(
            "dQw4w9WgXcQ",
            YonsoundCatalogGateway.extractVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=xyz")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            YonsoundCatalogGateway.extractVideoId("https://youtu.be/dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            YonsoundCatalogGateway.extractVideoId("dQw4w9WgXcQ")
        )
    }

    @Test
    fun `source bridge builds expected yonsound track uri`() {
        assertEquals(
            "yonsound://track/abcXYZ123",
            YonsoundSourceBridge.buildTrackUri("abcXYZ123")
        )
    }

    @Test
    fun `default engine flags start in clean idle state`() {
        val flags = EngineFlags()
        assertFalse(flags.isInitialized)
        assertFalse(flags.isSearching)
        assertFalse(flags.isResolvingStream)
        assertFalse(flags.isBackgroundServiceActive)
        assertEquals(RepeatMode.OFF, flags.repeatMode)
        assertEquals(AudioQuality.HIGH, flags.preferredQuality)
        assertEquals(PlaybackStatus.IDLE, com.yonsound.engine.api.PlaybackState().status)
    }

    @Test
    fun `foreign URLs do not resolve as YouTube IDs`() {
        assertEquals(null, YonsoundCatalogGateway.extractVideoId("https://example.test/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `signed expiration uses the URL timestamp and short fallback`() {
        assertEquals(1_970_000L, YonsoundCatalogGateway.streamExpiryMs("2000", 1_000_000L))
        assertEquals(1_900_000L, YonsoundCatalogGateway.streamExpiryMs(null, 1_000_000L))
    }

    @Test
    fun `sign-in challenge has an actionable playback message`() {
        val error = IOException("Stream failed", StreamSignInRequiredException("LOGIN_REQUIRED"))
        val msg = catalogMessage(error, "Pemutaran gagal")
        assertTrue(msg.contains("verifikasi", ignoreCase = true))
        assertTrue(msg.contains("Streaming", ignoreCase = true))
    }

    @Test
    fun `unified stream exceptions map to distinct messages and diagnostics`() {
        val rateMsg = catalogMessage(StreamRateLimitedException("429"), "fallback")
        assertTrue(rateMsg.contains("dibatasi", ignoreCase = true))
        val unavailMsg = catalogMessage(StreamUnavailableException("UNPLAYABLE"), "fallback")
        assertTrue(unavailMsg.contains("tidak tersedia", ignoreCase = true))

        val captured = mutableListOf<EngineDiagnostic>()
        val prev = YonsoundDiagnostics.logger
        try {
            YonsoundDiagnostics.logger = { captured += it }
            YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, StreamRateLimitedException("429"))
            YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, StreamSignInRequiredException("bot"))
            YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, StreamUnavailableException("gone"))
            YonsoundDiagnostics.failure(DiagnosticOperation.RESOLVE_AUDIO, PlayerScriptException("parse fail"))
            assertEquals(
                listOf(
                    DiagnosticReason.VERIFICATION_REQUIRED,
                    DiagnosticReason.VERIFICATION_REQUIRED,
                    DiagnosticReason.NO_PLAYABLE_AUDIO,
                    DiagnosticReason.INVALID_RESPONSE
                ),
                captured.map { it.reason }
            )
        } finally {
            YonsoundDiagnostics.logger = prev
        }
    }
}
