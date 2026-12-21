package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundCipher
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.SessionIdentity
import com.yonsound.engine.session.YonsoundSession
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class YonsoundStreamResolverTest {

    private fun samplePlayerJson(vararg formats: JSONObject, status: String = "OK"): JSONObject {
        val adaptive = JSONArray()
        formats.forEach { adaptive.put(it) }
        return JSONObject()
            .put("playabilityStatus", JSONObject().put("status", status))
            .put("streamingData", JSONObject().put("adaptiveFormats", adaptive))
    }

    private fun audioFormat(
        url: String? = "https://rr1---sn-example.googlevideo.com/videoplayback?expire=2000",
        mimeType: String = "audio/mp4; codecs=\"mp4a.40.2\"",
        averageBitrate: Int = 128_000,
        signatureCipher: String? = null
    ): JSONObject = JSONObject().apply {
        put("mimeType", mimeType)
        put("averageBitrate", averageBitrate)
        if (url != null) put("url", url)
        if (signatureCipher != null) put("signatureCipher", signatureCipher)
    }

    private val fakeCipher = object : YonsoundCipher {
        override fun signatureTimestamp(videoId: String) = 1
        override fun deobfuscateSignature(videoId: String, signature: String) = signature.reversed()
        override fun throttlingSafeUrl(videoId: String, url: String) = url
    }

    @Test
    fun `clientOrder places all anonymous clients before TV_AUTH unless preferAuth is set`() {
        assertFalse(YonsoundStreamClient.TV_AUTH in YonsoundStreamResolver.clientOrder(hasSession = false))
        assertEquals(
            listOf(
                YonsoundStreamClient.VISIONOS,
                YonsoundStreamClient.ANDROID_VR,
                YonsoundStreamClient.ANDROID_KIDS,
                YonsoundStreamClient.IOS_KIDS,
                YonsoundStreamClient.TV_ANON,
                YonsoundStreamClient.IOS,
                YonsoundStreamClient.WEB_EMBEDDED,
                YonsoundStreamClient.MWEB,
                YonsoundStreamClient.TV_AUTH
            ),
            YonsoundStreamResolver.clientOrder(hasSession = true)
        )
        assertEquals(
            YonsoundStreamClient.TV_AUTH,
            YonsoundStreamResolver.clientOrder(hasSession = true, preferAuth = true).first()
        )
    }

    @Test
    fun `clientOrder skips excluded clients and disabled kill-switch clients`() {
        val config = YouTubeClientConfig.fromJson("""{"disabledClients":["ANDROID_VR"]}""")
        val filtered = YonsoundStreamResolver.clientOrder(
            hasSession = true,
            excludedClients = setOf(YonsoundStreamClient.VISIONOS.name),
            clientConfig = config
        )
        assertEquals(
            listOf(
                YonsoundStreamClient.ANDROID_KIDS,
                YonsoundStreamClient.IOS_KIDS,
                YonsoundStreamClient.TV_ANON,
                YonsoundStreamClient.IOS,
                YonsoundStreamClient.WEB_EMBEDDED,
                YonsoundStreamClient.MWEB,
                YonsoundStreamClient.TV_AUTH
            ),
            filtered
        )
    }

    @Test
    fun `resolveAudioStream stops trying clients once deadline expires`() {
        var now = 10_000L
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { client, _, _ ->
                tried += client
                now += 6_000L
                throw IOException("slow client")
            }
        )
        assertThrows(IOException::class.java) {
            resolver.resolveAudioStream(
                trackId = "dQw4w9WgXcQ",
                quality = AudioQuality.HIGH,
                deadlineMs = 15_000L
            )
        }
        assertEquals(listOf(YonsoundStreamClient.VISIONOS), tried)

        // Already-expired deadline should throw SocketTimeoutException immediately without calling any client.
        tried.clear()
        assertThrows(SocketTimeoutException::class.java) {
            resolver.resolveAudioStream(
                trackId = "dQw4w9WgXcQ",
                quality = AudioQuality.HIGH,
                deadlineMs = now
            )
        }
        assertTrue(tried.isEmpty())
    }

    @Test
    fun `circuit breaker opens after consecutive failures and half-opens after cooldown`() {
        var now = 1_000L
        val breaker = ClientCircuitBreaker(
            failureThreshold = 2,
            openDurationMs = 30_000L,
            clockMs = { now }
        )
        var visionosFails = true
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            circuitBreaker = breaker,
            playerFetcher = { client, _, _ ->
                tried += client
                if (client == YonsoundStreamClient.VISIONOS && visionosFails) {
                    throw IOException("network down")
                }
                samplePlayerJson(audioFormat())
            }
        )

        // Two failures trip VISIONOS circuit open (ANDROID_VR serves both calls).
        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertTrue(resolver.isCircuitOpen(YonsoundStreamClient.VISIONOS))

        // While open, VISIONOS is skipped completely.
        tried.clear()
        val third = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.ANDROID_VR.name, third.sourceClient)
        assertEquals(listOf(YonsoundStreamClient.ANDROID_VR), tried)

        // Advance past openDurationMs -> half-open probe succeeds and closes circuit.
        now += 31_000L
        visionosFails = false
        tried.clear()
        val fourth = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.VISIONOS.name, fourth.sourceClient)
        assertFalse(resolver.isCircuitOpen(YonsoundStreamClient.VISIONOS))
    }

    @Test
    fun `client failure reports its profile and stage without leaking the exception message`() {
        val diagnostics = mutableListOf<EngineDiagnostic>()
        val previous = YonsoundDiagnostics.logger
        try {
            YonsoundDiagnostics.logger = { diagnostics.add(it) }
            val resolver = YonsoundStreamResolver(
                cipher = fakeCipher,
                playerFetcher = { client, _, _ ->
                    if (client == YonsoundStreamClient.VISIONOS) throw IOException("sensitive request details")
                    samplePlayerJson(audioFormat())
                }
            )

            resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH, identityStage = IdentityStage.NEW_ID)

            assertEquals(
                listOf(EngineDiagnostic(
                    DiagnosticOperation.RESOLVE_AUDIO, DiagnosticReason.IO_ERROR, IdentityStage.NEW_ID, "VISIONOS"
                )),
                diagnostics
            )
            assertFalse(diagnostics.toString().contains("sensitive request details"))
        } finally {
            YonsoundDiagnostics.logger = previous
        }
    }

    @Test
    fun `signed in TV client deciphers signatureCipher`() {
        val session = YonsoundSession(cookieHeader = "SAPISID=abc", sapisid = "abc")
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                if (profile != YonsoundStreamClient.TV_AUTH) samplePlayerJson(status = "LOGIN_REQUIRED")
                else samplePlayerJson(
                    audioFormat(
                        url = null,
                        averageBitrate = 130_000,
                        signatureCipher = "s=cba&sp=sig&url=https%3A%2F%2Fa.googlevideo.com%2Fv%3Fexpire%3D3000"
                    )
                )
            }
        )

        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH, session = session)
        assertEquals("https://a.googlevideo.com/v?expire=3000&sig=abc", stream.url)
        assertFalse(stream.requestHeaders.containsKey("Cookie"))
    }

    @Test
    fun `anonymous WEB_EMBEDDED and MWEB clients decipher signatureCipher without login`() {
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                if (profile != YonsoundStreamClient.WEB_EMBEDDED) samplePlayerJson(status = "LOGIN_REQUIRED")
                else samplePlayerJson(
                    audioFormat(
                        url = null,
                        averageBitrate = 128_000,
                        signatureCipher = "s=zyx&sp=sig&url=https%3A%2F%2Fembed.googlevideo.com%2Fv%3Fexpire%3D4000"
                    )
                )
            }
        )
        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH, session = null)
        assertEquals(YonsoundStreamClient.WEB_EMBEDDED.name, stream.sourceClient)
        assertEquals("https://embed.googlevideo.com/v?expire=4000&sig=xyz", stream.url)
        assertTrue(YonsoundStreamClient.WEB_EMBEDDED.usesCipher)
        assertFalse(YonsoundStreamClient.WEB_EMBEDDED.requiresAuth)
        assertTrue(YonsoundStreamClient.MWEB.usesCipher)
        assertFalse(YonsoundStreamClient.MWEB.requiresAuth)

        val payload = YonsoundStreamResolver.buildPlayerPayload(YonsoundStreamClient.WEB_EMBEDDED, "dQw4w9WgXcQ")
        assertEquals(
            "https://www.youtube.com/",
            payload.getJSONObject("context").getJSONObject("thirdParty").getString("embedUrl")
        )
    }

    @Test
    fun `anonymous client stream is tagged with the proxy identity`() {
        val identity = SessionIdentity(
            id = "a1b2c3", visitorData = "visitor-x", proxy = ProxyEndpoint("proxy.example.test", 8080)
        )
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ -> samplePlayerJson(audioFormat()) }
        )
        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH, identity = identity)
        assertEquals("a1b2c3", stream.identityId)
    }

    @Test
    fun `default route stream has no identity`() {
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ -> samplePlayerJson(audioFormat()) }
        )
        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(null, stream.identityId)
    }

    @Test
    fun `account client stream is never tied to a proxy identity`() {
        val identity = SessionIdentity(
            id = "a1b2c3", visitorData = "visitor-x", proxy = ProxyEndpoint("proxy.example.test", 8080)
        )
        val session = YonsoundSession(cookieHeader = "SAPISID=abc", sapisid = "abc")
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                if (profile != YonsoundStreamClient.TV_AUTH) samplePlayerJson(status = "LOGIN_REQUIRED")
                else samplePlayerJson(audioFormat())
            }
        )
        val stream = resolver.resolveAudioStream(
            "dQw4w9WgXcQ", AudioQuality.HIGH, session = session, identity = identity
        )
        assertEquals(YonsoundStreamClient.TV_AUTH.name, stream.sourceClient)
        assertEquals(null, stream.identityId)
    }

    @Test
    fun `parsePlayerResponse selects closest bitrate and skips video or ciphered formats`() {
        val json = samplePlayerJson(
            audioFormat(url = "https://example.googlevideo.com/v?expire=2000", mimeType = "video/mp4", averageBitrate = 256_000),
            audioFormat(url = null, signatureCipher = "s=abc&url=https%3A%2F%2Fexample.com", averageBitrate = 192_000),
            audioFormat(url = "https://example.googlevideo.com/low?expire=2000", mimeType = "audio/webm; codecs=\"opus\"", averageBitrate = 64_000),
            audioFormat(url = "https://example.googlevideo.com/mid?expire=2000", mimeType = "audio/mp4; codecs=\"mp4a.40.2\"", averageBitrate = 130_000),
            audioFormat(url = "https://example.googlevideo.com/high?expire=2000", mimeType = "audio/webm; codecs=\"opus\"", averageBitrate = 256_000)
        )

        val low = YonsoundStreamResolver.parsePlayerResponse(json, "dQw4w9WgXcQ", AudioQuality.LOW, YonsoundStreamClient.ANDROID_VR, 1_000_000L)
        assertNotNull(low)
        assertEquals(64, low!!.bitrateKbps)
        assertEquals("audio/webm", low.mimeType)
        assertEquals(1_970_000L, low.expiresAtEpochMs)
        assertEquals(YonsoundStreamClient.ANDROID_VR.name, low.sourceClient)

        val medium = YonsoundStreamResolver.parsePlayerResponse(json, "dQw4w9WgXcQ", AudioQuality.MEDIUM, YonsoundStreamClient.IOS, 1_000_000L)
        assertNotNull(medium)
        assertEquals(130, medium!!.bitrateKbps)
        assertEquals("audio/mp4", medium.mimeType)
        assertTrue(medium.requestHeaders["User-Agent"]?.contains("iPhone") == true)

        val best = YonsoundStreamResolver.parsePlayerResponse(json, "dQw4w9WgXcQ", AudioQuality.BEST, YonsoundStreamClient.ANDROID_VR, 1_000_000L)
        assertNotNull(best)
        assertEquals(256, best!!.bitrateKbps)
    }

    @Test(expected = StreamSignInRequiredException::class)
    fun `resolveAudioStream surfaces LOGIN_REQUIRED when all clients require login`() {
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ ->
                samplePlayerJson(status = "LOGIN_REQUIRED")
            }
        )
        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH, session = null)
    }

    @Test(expected = StreamUnavailableException::class)
    fun `parsePlayerResponse maps UNPLAYABLE to StreamUnavailableException`() {
        YonsoundStreamResolver.parsePlayerResponse(
            root = samplePlayerJson(status = "UNPLAYABLE"),
            trackId = "dQw4w9WgXcQ",
            quality = AudioQuality.HIGH,
            profile = YonsoundStreamClient.IOS,
            nowMs = 1_000_000L
        )
    }

    @Test
    fun `progressive format is used when adaptive formats have no audio`() {
        val json = org.json.JSONObject(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"formats":[
            {"mimeType":"video/mp4; codecs=\"avc1, mp4a\"","audioQuality":"AUDIO_QUALITY_LOW",
             "bitrate":500000,"url":"https://a.googlevideo.com/v?expire=3000"}]}}"""
        )
        val stream = YonsoundStreamResolver.parsePlayerResponse(
            json, "dQw4w9WgXcQ", AudioQuality.HIGH, YonsoundStreamClient.IOS, 1_000_000L
        )
        assertEquals("video/mp4", stream!!.mimeType)
        assertEquals(0, stream.bitrateKbps)
    }

    @Test
    fun `made for kids fallback resolves via ANDROID_KIDS without hitting TV_ANON`() {
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                tried += profile
                when (profile) {
                    YonsoundStreamClient.VISIONOS,
                    YonsoundStreamClient.ANDROID_VR -> samplePlayerJson(status = "UNPLAYABLE")
                    YonsoundStreamClient.ANDROID_KIDS -> samplePlayerJson(audioFormat(averageBitrate = 129_000))
                    else -> samplePlayerJson(status = "LOGIN_REQUIRED")
                }
            }
        )
        val stream = resolver.resolveAudioStream("XqZsoesa55w", AudioQuality.HIGH, session = null)
        assertEquals(YonsoundStreamClient.ANDROID_KIDS.name, stream.sourceClient)
        assertFalse(YonsoundStreamClient.ANDROID_KIDS.usesCipher)
        assertFalse(YonsoundStreamClient.TV_ANON in tried)
        assertEquals(
            listOf(YonsoundStreamClient.VISIONOS, YonsoundStreamClient.ANDROID_VR, YonsoundStreamClient.ANDROID_KIDS),
            tried
        )
    }

    @Test
    fun `falls back to IOS_KIDS when ANDROID_KIDS is unavailable`() {
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                tried += profile
                if (profile == YonsoundStreamClient.IOS_KIDS) samplePlayerJson(audioFormat(averageBitrate = 129_000))
                else samplePlayerJson(status = "UNPLAYABLE")
            }
        )
        val stream = resolver.resolveAudioStream("e_04ZrNroTo", AudioQuality.HIGH, session = null)
        assertEquals(YonsoundStreamClient.IOS_KIDS.name, stream.sourceClient)
        assertFalse(YonsoundStreamClient.IOS_KIDS.usesCipher)
        assertFalse(YonsoundStreamClient.TV_ANON in tried)
    }
}
