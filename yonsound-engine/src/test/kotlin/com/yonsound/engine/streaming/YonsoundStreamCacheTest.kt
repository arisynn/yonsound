package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class YonsoundStreamCacheTest {

    @Test
    fun `cache returns entry before expiration and evicts after expiration`() {
        var now = 1_000L
        val cache = YonsoundStreamCache(clockMs = { now })
        val stream = ResolvedStream(
            trackId = "abc123",
            url = "https://example.com/audio.webm",
            mimeType = "audio/webm",
            bitrateKbps = 128,
            expiresAtEpochMs = 5_000L
        )

        cache.put(AudioQuality.HIGH, stream)
        assertNotNull(cache.get("abc123", AudioQuality.HIGH))
        assertNull(cache.get("abc123", AudioQuality.LOW))

        now = 5_000L
        assertNull(cache.get("abc123", AudioQuality.HIGH))
    }

    @Test
    fun `invalidate removes all qualities for trackId`() {
        val cache = YonsoundStreamCache(clockMs = { 0L })
        cache.put(
            AudioQuality.HIGH,
            ResolvedStream("t1", "https://a", "audio/mp4", 192, 10_000L)
        )
        cache.put(
            AudioQuality.LOW,
            ResolvedStream("t1", "https://b", "audio/mp4", 64, 10_000L)
        )

        cache.invalidate("t1")
        assertNull(cache.get("t1", AudioQuality.HIGH))
        assertNull(cache.get("t1", AudioQuality.LOW))
    }

    @Test
    fun `evicting a stale signed URL preserves a newer one`() {
        val cache = YonsoundStreamCache { 50L }
        val stale = ResolvedStream("track", "https://example.test/old", "audio/mp4", 128, 100L)
        val fresh = stale.copy(url = "https://example.test/new", expiresAtEpochMs = 200L)
        cache.put(AudioQuality.HIGH, stale)
        cache.put(AudioQuality.HIGH, fresh)
        cache.invalidate(AudioQuality.HIGH, stale)
        assertEquals(fresh, cache.get("track", AudioQuality.HIGH))
    }

    @Test
    fun `least recently used entries are bounded`() {
        val cache = YonsoundStreamCache { 0L }
        repeat(128) { index ->
            cache.put(AudioQuality.LOW, ResolvedStream("track" + index, "https://example.test", "audio/mp4", 64, 100L))
        }
        cache.get("track0", AudioQuality.LOW)
        cache.put(AudioQuality.LOW, ResolvedStream("latest", "https://example.test", "audio/mp4", 64, 100L))
        org.junit.Assert.assertNotNull(cache.get("track0", AudioQuality.LOW))
        assertNull(cache.get("track1", AudioQuality.LOW))
    }
}
