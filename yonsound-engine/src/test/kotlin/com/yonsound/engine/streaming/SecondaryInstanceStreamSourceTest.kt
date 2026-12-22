package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.YouTubeClientConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SecondaryInstanceStreamSourceTest {

    private fun pipedJson(url: String = "https://piped-cdn.example.test/audio.m4a?expire=9000"): JSONObject =
        JSONObject().put(
            "audioStreams",
            JSONArray().put(
                JSONObject()
                    .put("url", url)
                    .put("mimeType", "audio/mp4")
                    .put("bitrate", 128000)
            )
        )

    @Test
    fun `dead instance opens circuit breaker only for that URL while healthy instance still resolves`() {
        var now = 1_000L
        val breaker = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 60_000L, clockMs = { now })
        val attemptedUrls = mutableListOf<String>()
        val source = SecondaryInstanceStreamSource(
            clockMs = { now },
            circuitBreaker = breaker,
            jsonFetcher = { endpoint ->
                attemptedUrls += endpoint
                if (endpoint.startsWith("https://dead.example.test")) {
                    throw IOException("connection refused")
                }
                if (endpoint.contains("/streams/")) pipedJson() else throw IOException("not invidious")
            },
            cobaltFetcher = { baseUrl, _ ->
                attemptedUrls += "$baseUrl/"
                throw IOException("not cobalt")
            }
        )
        val config = YouTubeClientConfig.fromJson(
            """{"secondarySourceUrls":["https://dead.example.test","https://alive.example.test"]}"""
        )

        val first = source.resolveStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, deadlineMs = 10_000L, config = config)
        assertNotNull(first)
        assertTrue(source.isCircuitOpenFor("https://dead.example.test"))
        assertFalse(source.isCircuitOpenFor("https://alive.example.test"))

        // Next resolve skips dead.example.test completely and goes straight to alive.example.test
        attemptedUrls.clear()
        val second = source.resolveStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, deadlineMs = 10_000L, config = config)
        assertNotNull(second)
        assertTrue(attemptedUrls.none { it.startsWith("https://dead.example.test") })
        assertEquals(listOf("https://alive.example.test/streams/dQw4w9WgXcQ"), attemptedUrls)
    }

    @Test
    fun `detected protocol type is cached per baseUrl avoiding wasted probes`() {
        val endpointsHit = mutableListOf<String>()
        val source = SecondaryInstanceStreamSource(
            clockMs = { 1_000L },
            jsonFetcher = { endpoint ->
                endpointsHit += endpoint
                if (endpoint.contains("/api/v1/videos/")) {
                    JSONObject().put(
                        "adaptiveFormats",
                        JSONArray().put(
                            JSONObject()
                                .put("url", "https://inv-cdn.example.test/audio.webm?expire=9000")
                                .put("type", "audio/webm; codecs=\"opus\"")
                                .put("bitrate", "128000")
                        )
                    )
                } else {
                    throw IOException("404 not piped")
                }
            }
        )
        val config = YouTubeClientConfig.fromJson("""{"secondarySourceUrls":["https://invidious.example.test"]}""")

        val first = source.resolveStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, deadlineMs = 10_000L, config = config)
        assertNotNull(first)
        assertEquals(
            SecondaryInstanceStreamSource.SecondaryProtocol.INVIDIOUS,
            source.cachedProtocolFor("https://invidious.example.test")
        )
        assertEquals(2, endpointsHit.size) // Tried Piped then Invidious

        // Second call uses cached INVIDIOUS directly (1 call, skips Piped)
        endpointsHit.clear()
        val second = source.resolveStream("eVRbaYq5Aw4", AudioQuality.MEDIUM, deadlineMs = 10_000L, config = config)
        assertNotNull(second)
        assertEquals(listOf("https://invidious.example.test/api/v1/videos/eVRbaYq5Aw4"), endpointsHit)
    }

    @Test
    fun `cobalt respects allowsMimeType, detects mime from filename, and sends Api-Key header`() {
        val seenAuthHeaders = mutableListOf<String?>()
        val seenUrls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            seenUrls += req.url.toString()
            if (req.method == "GET") {
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                    .body("".toResponseBody("application/json".toMediaType())).build()
            } else {
                seenAuthHeaders += req.header("Authorization")
                val body = """{"status":"tunnel","url":"https://cobalt-cdn.example.test/stream","filename":"track.m4a"}"""
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }
        }.build()

        val source = SecondaryInstanceStreamSource(
            client = http,
            clockMs = { 1_000L },
            allowsMimeType = { it == "audio/mp4" }
        )
        val config = YouTubeClientConfig.fromJson(
            """{"secondarySourceUrls":["https://cobalt.example.test#apikey=secret-token-123"]}"""
        )

        val stream = source.resolveStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, deadlineMs = 10_000L, config = config)
        assertNotNull(stream)
        assertEquals("audio/mp4", stream!!.mimeType)
        assertEquals("AUD-11: Cobalt fallback bitrate without metadata must be 0 (unknown)", 0, stream.bitrateKbps)
        assertEquals(listOf("Api-Key secret-token-123"), seenAuthHeaders)
        assertTrue("API key must never appear in request URL", seenUrls.none { it.contains("secret-token-123") })

        // Verify allowsMimeType rejects disallowed Cobalt MIME
        val rejected = SecondaryInstanceStreamSource.parseCobaltResponse(
            root = JSONObject()
                .put("status", "tunnel")
                .put("url", "https://cobalt-cdn.example.test/audio.ogg"),
            trackId = "dQw4w9WgXcQ",
            nowMs = 1_000L,
            allowsMimeType = { it == "audio/mp4" }
        )
        assertNull(rejected)
    }
}
