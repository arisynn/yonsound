package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.EngineDiagnostic
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.PoTokenProvider
import com.yonsound.engine.api.PoTokenResult
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundCipher
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.SessionIdentity
import com.yonsound.engine.session.YonsoundSession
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
    fun `clientOrder places all anonymous clients before TV_AUTH and WEB_REMIX_AUTH unless preferAuth is set`() {
        assertFalse(YonsoundStreamClient.TV_AUTH in YonsoundStreamResolver.clientOrder(hasSession = false))
        assertFalse(YonsoundStreamClient.WEB_REMIX_AUTH in YonsoundStreamResolver.clientOrder(hasSession = false))
        assertEquals(
            listOf(
                YonsoundStreamClient.VISIONOS,
                YonsoundStreamClient.IOS_PRODUCER,
                YonsoundStreamClient.TV_SAMSUNG,
                YonsoundStreamClient.WEB_EMBEDDED,
                YonsoundStreamClient.MWEB,
                YonsoundStreamClient.ANDROID_KIDS,
                YonsoundStreamClient.IOS_KIDS,
                YonsoundStreamClient.TV_AUTH,
                YonsoundStreamClient.WEB_REMIX_AUTH
            ),
            YonsoundStreamResolver.clientOrder(hasSession = true)
        )
        assertEquals(
            YonsoundStreamClient.TV_AUTH,
            YonsoundStreamResolver.clientOrder(hasSession = true, preferAuth = true).first()
        )
        // Deprecated SABR/PO-token clients are excluded from active defaults
        val defaults = YonsoundStreamResolver.clientOrder(hasSession = true)
        assertFalse(YonsoundStreamClient.ANDROID_VR in defaults)
        assertFalse(YonsoundStreamClient.IOS in defaults)
        assertFalse(YonsoundStreamClient.TV_ANON in defaults)
    }

    @Test
    fun `clientOrder skips excluded clients and disabled kill-switch clients`() {
        val config = YouTubeClientConfig.fromJson("""{"disabledClients":["IOS_PRODUCER"]}""")
        val filtered = YonsoundStreamResolver.clientOrder(
            hasSession = true,
            excludedClients = setOf(YonsoundStreamClient.VISIONOS.name),
            clientConfig = config
        )
        assertEquals(
            listOf(
                YonsoundStreamClient.TV_SAMSUNG,
                YonsoundStreamClient.WEB_EMBEDDED,
                YonsoundStreamClient.MWEB,
                YonsoundStreamClient.ANDROID_KIDS,
                YonsoundStreamClient.IOS_KIDS,
                YonsoundStreamClient.TV_AUTH,
                YonsoundStreamClient.WEB_REMIX_AUTH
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

        // Two failures trip VISIONOS circuit open (IOS_PRODUCER serves both calls).
        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertTrue(resolver.isCircuitOpen(YonsoundStreamClient.VISIONOS))

        // While open, VISIONOS is skipped completely.
        tried.clear()
        val third = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.IOS_PRODUCER.name, third.sourceClient)
        assertEquals(listOf(YonsoundStreamClient.IOS_PRODUCER), tried)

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
    fun `progressive format is used when adaptive formats have no audio and computes real bitrate`() {
        val diagnostics = mutableListOf<EngineDiagnostic>()
        val previous = YonsoundDiagnostics.logger
        try {
            YonsoundDiagnostics.logger = { diagnostics += it }
            val json = org.json.JSONObject(
                """{"playabilityStatus":{"status":"OK"},"streamingData":{"formats":[
                {"mimeType":"video/mp4; codecs=\"avc1, mp4a\"","audioQuality":"AUDIO_QUALITY_LOW",
                 "bitrate":500000,"url":"https://a.googlevideo.com/v?expire=3000"}]}}"""
            )
            val stream = YonsoundStreamResolver.parsePlayerResponse(
                json, "dQw4w9WgXcQ", AudioQuality.HIGH, YonsoundStreamClient.IOS, 1_000_000L
            )
            assertEquals("video/mp4", stream!!.mimeType)
            assertEquals(500, stream.bitrateKbps)
            assertTrue(diagnostics.any { it.client == "IOS_PROGRESSIVE_VIDEO_WIFI" })
        } finally {
            YonsoundDiagnostics.logger = previous
        }
    }

    @Test
    fun `made for kids fallback prioritizes IOS_PRODUCER and ANDROID_KIDS ahead of ciphered clients`() {
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { profile, _, _ ->
                tried += profile
                when (profile) {
                    YonsoundStreamClient.VISIONOS,
                    YonsoundStreamClient.IOS_PRODUCER -> samplePlayerJson(status = "UNPLAYABLE")
                    YonsoundStreamClient.ANDROID_KIDS -> samplePlayerJson(audioFormat(averageBitrate = 129_000))
                    else -> samplePlayerJson(status = "LOGIN_REQUIRED")
                }
            }
        )
        val stream = resolver.resolveAudioStream("XqZsoesa55w", AudioQuality.HIGH, session = null)
        assertEquals(YonsoundStreamClient.ANDROID_KIDS.name, stream.sourceClient)
        assertFalse(YonsoundStreamClient.ANDROID_KIDS.usesCipher)
        assertFalse(YonsoundStreamClient.TV_SAMSUNG in tried)
        assertEquals(
            listOf(YonsoundStreamClient.VISIONOS, YonsoundStreamClient.IOS_PRODUCER, YonsoundStreamClient.ANDROID_KIDS),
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
        assertFalse(YonsoundStreamClient.TV_SAMSUNG in tried)
    }

    @Test
    fun `WEB_EMBEDDED, MWEB, TV_AUTH, and WEB_REMIX_AUTH send proper Origin, Referer, and isolate visitorId`() {
        val recorded = mutableListOf<okhttp3.Request>()
        val okBody = samplePlayerJson(audioFormat()).toString()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            recorded += req
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(okBody.toResponseBody("application/json".toMediaType())).build()
        }.build()

        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            client = http,
            clockMs = { 1_000_000L },
            visitorData = { "anon-visitor-999" }
        )
        val sessionNoVisitor = YonsoundSession(
            cookieHeader = "SAPISID=s1; __Secure-1PAPISID=s2; __Secure-3PAPISID=s3",
            sapisid = "s1",
            visitorData = null
        )

        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, preferredClient = YonsoundStreamClient.WEB_EMBEDDED.name)
        val embedReq = recorded.last()
        assertEquals("https://www.youtube.com", embedReq.header("Origin"))
        assertEquals("https://www.youtube.com/embed/dQw4w9WgXcQ", embedReq.header("Referer"))
        assertEquals("anon-visitor-999", embedReq.header("X-Goog-Visitor-Id"))

        resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM, preferredClient = YonsoundStreamClient.MWEB.name)
        val mwebReq = recorded.last()
        assertEquals("https://m.youtube.com", mwebReq.header("Origin"))
        assertEquals("https://m.youtube.com/watch?v=dQw4w9WgXcQ", mwebReq.header("Referer"))

        resolver.resolveAudioStream(
            "dQw4w9WgXcQ",
            AudioQuality.MEDIUM,
            session = sessionNoVisitor,
            preferredClient = YonsoundStreamClient.TV_AUTH.name
        )
        val tvAuthReq = recorded.last()
        assertNull("TV_AUTH must NOT receive anonymous visitorData", tvAuthReq.header("X-Goog-Visitor-Id"))
        assertEquals("https://www.youtube.com", tvAuthReq.header("Origin"))
        assertTrue(tvAuthReq.header("Authorization")?.contains("SAPISIDHASH") == true)
        assertTrue(tvAuthReq.header("Authorization")?.contains("SAPISID1PHASH") == true)
        assertTrue(tvAuthReq.header("Authorization")?.contains("SAPISID3PHASH") == true)

        val stream = resolver.resolveAudioStream(
            "dQw4w9WgXcQ",
            AudioQuality.MEDIUM,
            session = sessionNoVisitor,
            identity = SessionIdentity("p1", "proxy-visitor", ProxyEndpoint("proxy.example.test", 8080)),
            preferredClient = YonsoundStreamClient.WEB_REMIX_AUTH.name
        )
        val remixAuthReq = recorded.last()
        assertNull("WEB_REMIX_AUTH must NOT receive anonymous visitorData", remixAuthReq.header("X-Goog-Visitor-Id"))
        assertNull("WEB_REMIX_AUTH must NEVER be tied to a proxy identity", stream.identityId)
        assertEquals("https://music.youtube.com", remixAuthReq.header("Origin"))
        assertEquals("https://music.youtube.com/", remixAuthReq.header("Referer"))
        assertTrue(remixAuthReq.header("Authorization")?.contains("SAPISID3PHASH") == true)
    }

    @Test
    fun `bitrate tie-breaker prefers 128 kbps over 256 kbps to save mobile data`() {
        val candidates = listOf(
            AudioFormatCandidate("https://cdn.example.test/256", "audio/mp4", bitrateKbps = 256),
            AudioFormatCandidate("https://cdn.example.test/128", "audio/mp4", bitrateKbps = 128)
        )
        // AudioQuality.HIGH target is 192 kbps: |128 - 192| == 64 and |256 - 192| == 64 -> tie must pick 128 kbps
        val chosen = YonsoundStreamResolver.selectAudioFormat(candidates, AudioQuality.HIGH)
        assertNotNull(chosen)
        assertEquals(128, chosen!!.bitrateKbps)
    }

    @Test
    fun `progressive video fallback is blocked on metered networks while audio-only progressive still works`() {
        val videoProgressive = JSONObject(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"formats":[
            {"mimeType":"video/mp4; codecs=\"avc1, mp4a\"","audioQuality":"AUDIO_QUALITY_LOW",
             "bitrate":500000,"url":"https://a.googlevideo.com/v?expire=3000"}]}}"""
        )
        val meteredResolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ -> videoProgressive },
            isMeteredNetwork = { true }
        )
        assertThrows(StreamUnavailableException::class.java) {
            meteredResolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM)
        }

        // Pure audio/ progressive format is still allowed even on metered networks
        val audioProgressive = JSONObject(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{"formats":[
            {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","audioQuality":"AUDIO_QUALITY_MEDIUM",
             "bitrate":128000,"url":"https://a.googlevideo.com/a?expire=3000"}]}}"""
        )
        val stream = YonsoundStreamResolver.parsePlayerResponse(
            root = audioProgressive,
            trackId = "dQw4w9WgXcQ",
            quality = AudioQuality.MEDIUM,
            profile = YonsoundStreamClient.VISIONOS,
            nowMs = 1_000_000L,
            allowVideoProgressiveFallback = false
        )
        assertNotNull(stream)
        assertEquals("audio/mp4", stream!!.mimeType)
    }

    @Test
    fun `conditional n-param transform runs even when usesCipher is false and fails gracefully`() {
        val nCipher = object : YonsoundCipher {
            override fun signatureTimestamp(videoId: String) = 1
            override fun deobfuscateSignature(videoId: String, signature: String) = signature
            override fun throttlingSafeUrl(videoId: String, url: String) = url.replace("n=rawN", "n=fixedN")
        }
        val resolver = YonsoundStreamResolver(
            cipher = nCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ ->
                samplePlayerJson(audioFormat(url = "https://cdn.example.test/v?expire=3000&n=rawN"))
            }
        )
        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.VISIONOS.name, stream.sourceClient)
        assertFalse(YonsoundStreamClient.VISIONOS.usesCipher)
        assertEquals("https://cdn.example.test/v?expire=3000&n=fixedN", stream.url)

        // Broken throttling cipher must fail gracefully and return original URL
        val brokenCipher = object : YonsoundCipher {
            override fun signatureTimestamp(videoId: String) = 1
            override fun deobfuscateSignature(videoId: String, signature: String) = signature
            override fun throttlingSafeUrl(videoId: String, url: String): String = error("cipher broken")
        }
        val safeResolver = YonsoundStreamResolver(
            cipher = brokenCipher,
            clockMs = { 1_000_000L },
            playerFetcher = { _, _, _ ->
                samplePlayerJson(audioFormat(url = "https://cdn.example.test/v?expire=3000&n=rawN"))
            }
        )
        assertEquals(
            "https://cdn.example.test/v?expire=3000&n=rawN",
            safeResolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM).url
        )
    }

    @Test
    fun `AUD-05 HIGH quality prefers 128k Opus over 256k AAC on equal distance from 192k`() {
        val candidates = listOf(
            AudioFormatCandidate("https://cdn.example.test/aac256", "audio/mp4", bitrateKbps = 256),
            AudioFormatCandidate("https://cdn.example.test/opus128", "audio/webm", bitrateKbps = 128)
        )
        val chosen = YonsoundStreamResolver.selectAudioFormat(candidates, AudioQuality.HIGH)
        assertNotNull(chosen)
        assertEquals(128, chosen!!.bitrateKbps)
        assertEquals("audio/webm", chosen.mimeType)

        // When bitrates are equal, audio/mp4 is still preferred as secondary tie-breaker.
        val equalBitrate = listOf(
            AudioFormatCandidate("https://cdn.example.test/opus128", "audio/webm", bitrateKbps = 128),
            AudioFormatCandidate("https://cdn.example.test/aac128", "audio/mp4", bitrateKbps = 128)
        )
        val chosenEqual = YonsoundStreamResolver.selectAudioFormat(equalBitrate, AudioQuality.MEDIUM)
        assertEquals("audio/mp4", chosenEqual?.mimeType)
    }

    @Test
    fun `SABR_ONLY response is captured without tripping circuit breaker and activates only when flag enabled`() {
        val sabrOnlyJson = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put("videoDetails", JSONObject().put("lengthSeconds", "215"))
            .put(
                "streamingData",
                JSONObject()
                    .put("serverAbrStreamingUrl", "https://rr1---sn-example.googlevideo.com/videoplayback?expire=5000")
                    .put(
                        "adaptiveFormats",
                        JSONArray().put(
                            JSONObject()
                                .put("itag", 140)
                                .put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                .put("averageBitrate", 128_000)
                                .put("approxDurationMs", "215000")
                        )
                    )
            )
            .put(
                "playerConfig",
                JSONObject().put(
                    "mediaCommonConfig",
                    JSONObject().put(
                        "mediaUstreamerRequestConfig",
                        JSONObject().put("videoPlaybackUstreamerConfig", "CgZ1c3RyZWFt")
                    )
                )
            )

        val breaker = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 60_000L)
        val diagnostics = mutableListOf<EngineDiagnostic>()
        val previous = YonsoundDiagnostics.logger
        try {
            YonsoundDiagnostics.logger = { diagnostics += it }
            val disabledResolver = YonsoundStreamResolver(
                cipher = fakeCipher,
                clockMs = { 1_000_000L },
                circuitBreaker = breaker,
                playerFetcher = { _, _, _ -> sabrOnlyJson },
                sabrFallbackEnabled = { false }
            )
            assertThrows(StreamUnavailableException::class.java) {
                disabledResolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM)
            }
            assertFalse("SABR_ONLY must not trip VISIONOS circuit breaker", disabledResolver.isCircuitOpen(YonsoundStreamClient.VISIONOS))
            assertTrue(diagnostics.any { it.client == "SABR_ONLY_VISIONOS" })

            // With enableSabrFallback = true, captured SABR_ONLY descriptor is returned cleanly.
            val enabledResolver = YonsoundStreamResolver(
                cipher = fakeCipher,
                clockMs = { 1_000_000L },
                playerFetcher = { _, _, _ -> sabrOnlyJson },
                sabrFallbackEnabled = { true }
            )
            val stream = enabledResolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM)
            assertEquals("SABR_VISIONOS", stream.sourceClient)
            assertNotNull(stream.sabrDescriptor)
            assertEquals("CgZ1c3RyZWFt", stream.sabrDescriptor!!.ustreamerConfigBase64)
            assertEquals(140, stream.sabrDescriptor!!.preferredItag)
            assertEquals(215_000L, stream.sabrDescriptor!!.durationMs)
        } finally {
            YonsoundDiagnostics.logger = previous
        }
    }

    @Test
    fun `PoTokenProvider attaches playerPoToken to payload and gvsPoToken as pot query parameter`() {
        val capturedPayloads = mutableListOf<JSONObject>()
        val okBody = samplePlayerJson(
            audioFormat(url = "https://rr1---sn-example.googlevideo.com/videoplayback?expire=4000")
        ).toString()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val buf = okio.Buffer()
            req.body!!.writeTo(buf)
            capturedPayloads += JSONObject(buf.readUtf8())
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(okBody.toResponseBody("application/json".toMediaType())).build()
        }.build()

        val provider = object : PoTokenProvider {
            override suspend fun getToken(videoId: String, visitorData: String?): PoTokenResult =
                PoTokenResult(
                    playerPoToken = "player-po-token-xyz",
                    gvsPoToken = "gvs-po-token-abc",
                    expiresAtEpochMs = 9_999_999L
                )
        }
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            client = http,
            clockMs = { 1_000_000L },
            visitorData = { "visitor-123" },
            poTokenProvider = { provider }
        )

        val stream = resolver.resolveAudioStream("dQw4w9WgXcQ", AudioQuality.MEDIUM)
        assertEquals(
            "player-po-token-xyz",
            capturedPayloads.first().getJSONObject("serviceIntegrityDimensions").getString("poToken")
        )
        assertTrue(
            "Expected &pot=gvs-po-token-abc in ${stream.url}",
            stream.url.contains("pot=gvs-po-token-abc")
        )
    }
}
