package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundCipher
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.session.YonsoundSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class YonsoundStreamCoordinatorTest {

    private val fakeCipher = object : YonsoundCipher {
        override fun signatureTimestamp(videoId: String) = 1
        override fun deobfuscateSignature(videoId: String, signature: String) = signature.reversed()
        override fun throttlingSafeUrl(videoId: String, url: String) = url
    }

    private fun okJson(url: String = "https://cdn.example.test/audio?expire=999999"): JSONObject =
        JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put(
                "streamingData",
                JSONObject().put(
                    "adaptiveFormats",
                    JSONArray().put(
                        JSONObject()
                            .put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                            .put("averageBitrate", 128_000)
                            .put("url", url)
                    )
                )
            )

    @Test
    fun `late result cannot repopulate an invalidated stream or displace a fresh URL`() = runBlocking {
        val calls = AtomicInteger()
        val firstStarted = CountDownLatch(1)
        val finishFirst = CountDownLatch(1)
        val coordinator = YonsoundStreamCoordinator(
            resolver = YonsoundStreamResolver(cipher = fakeCipher, playerFetcher = { _, _, _ ->
                val call = calls.incrementAndGet()
                if (call == 1) {
                    firstStarted.countDown()
                    check(finishFirst.await(5, TimeUnit.SECONDS))
                }
                okJson("https://cdn.example.test/$call")
            })
        )
        val id = "stream12345"
        val first = async(start = CoroutineStart.UNDISPATCHED) { coordinator.resolveStream(id, AudioQuality.HIGH) }
        try {
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            coordinator.invalidateTrack(id)
            assertEquals("https://cdn.example.test/2", coordinator.resolveStream(id, AudioQuality.HIGH).url)
        } finally {
            finishFirst.countDown()
        }
        assertEquals("https://cdn.example.test/1", first.await().url)
        assertEquals("https://cdn.example.test/2", coordinator.resolveStream(id, AudioQuality.HIGH).url)
        assertEquals(2, calls.get())
    }

    @Test
    fun `interactive timeout leaves shared prefetch alive for another listener`() = runBlocking {
        val calls = AtomicInteger()
        val release = CountDownLatch(1)
        val coordinator = YonsoundStreamCoordinator(
            interactiveBudgetMs = 100L,
            resolver = YonsoundStreamResolver(cipher = fakeCipher, playerFetcher = { _, _, _ ->
                calls.incrementAndGet()
                check(release.await(5, TimeUnit.SECONDS))
                okJson("https://cdn.example.test/audio")
            })
        )
        val id = "stream12345"
        coordinator.prefetchStream(id, AudioQuality.HIGH)
        val listener = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.resolveStream(id, AudioQuality.HIGH, interactive = false)
        }
        try {
            val result = runCatching { coordinator.resolveStream(id, AudioQuality.HIGH) }
            assertTrue(result.exceptionOrNull() is SocketTimeoutException)
        } finally {
            release.countDown()
        }
        assertEquals("https://cdn.example.test/audio", listener.await().url)
        assertEquals(1, calls.get())
    }

    @Test
    fun `interrupted speculative probe can be retried without marking a provider failure`() {
        var now = 0L
        val circuit = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 10L, clockMs = { now })
        circuit.recordFailure("client")
        now = 10L
        assertTrue(circuit.allowAttempt("client"))
        assertThrows(InterruptedException::class.java) {
            circuit.rethrowCancellation("client", InterruptedException())
        }
        assertEquals(0L to 1L, circuit.totals("client"))
        assertTrue(circuit.allowAttempt("client"))
    }

    @Test
    fun `replacing the queue cancels only unclaimed speculative work`() = runBlocking {
        val started = CountDownLatch(2)
        val cancelled = CountDownLatch(1)
        val release = CountDownLatch(1)
        val coordinator = YonsoundStreamCoordinator(
            resolver = YonsoundStreamResolver(cipher = fakeCipher, playerFetcher = { _, id, _ ->
                started.countDown()
                try {
                    check(release.await(5, TimeUnit.SECONDS))
                } catch (error: InterruptedException) {
                    if (id == "obsolete") cancelled.countDown()
                    throw error
                }
                okJson("https://cdn.example.test/$id")
            })
        )
        coordinator.prefetchStream("obsolete", AudioQuality.HIGH)
        coordinator.prefetchStream("shared", AudioQuality.HIGH)
        val listener = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.resolveStream("shared", AudioQuality.HIGH)
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            coordinator.retainPrefetches(emptySet())
            assertTrue(cancelled.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
        }
        assertEquals("shared", listener.await().trackId)
        assertEquals("obsolete", coordinator.resolveStream("obsolete", AudioQuality.HIGH).trackId)
    }

    @Test
    fun `speculation is bounded without blocking explicit play`() = runBlocking {
        val calls = AtomicInteger()
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)
        val coordinator = YonsoundStreamCoordinator(
            resolver = YonsoundStreamResolver(cipher = fakeCipher, playerFetcher = { _, id, _ ->
                calls.incrementAndGet()
                if (id.startsWith("queued")) {
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
                okJson("https://cdn.example.test/$id")
            })
        )
        try {
            repeat(20) { coordinator.prefetchStream("queued$it", AudioQuality.HIGH) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals("playing", coordinator.resolveStream("playing", AudioQuality.HIGH).trackId)
        } finally {
            release.countDown()
        }
        repeat(2) { coordinator.resolveStream("queued$it", AudioQuality.HIGH) }
        assertEquals(3, calls.get())
    }

    @Test
    fun `excluded client recovers automatically after TTL expires`() = runBlocking {
        var now = 1_000_000L
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { _, _, _ -> okJson() }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            clientExclusionTtlMs = 15 * 60_000L,
            resolver = resolver
        )

        val first = coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.VISIONOS.name, first.sourceClient)

        // Invalidate VISIONOS -> excluded within TTL, so ANDROID_VR serves next call.
        coordinator.invalidate(AudioQuality.HIGH, first)
        assertTrue(YonsoundStreamClient.VISIONOS.name in coordinator.snapshotExcludedClients("dQw4w9WgXcQ"))
        val second = coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.ANDROID_VR.name, second.sourceClient)

        // Advance past 15-minute TTL -> VISIONOS is eligible again.
        now += 15 * 60_000L + 1L
        coordinator.invalidate(AudioQuality.HIGH, second)
        assertFalse(YonsoundStreamClient.VISIONOS.name in coordinator.snapshotExcludedClients("dQw4w9WgXcQ"))
        val third = coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.VISIONOS.name, third.sourceClient)
    }

    @Test
    fun `bot-check preferAuth cooldown is scoped per track, not global`() {
        val now = 2_000_000L
        val session = YonsoundSession("SAPISID=abc", "abc")
        val firstClientByTrack = mutableMapOf<String, YonsoundStreamClient>()
        var failTrackA = true

        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { profile, videoId, _ ->
                firstClientByTrack.putIfAbsent(videoId, profile)
                if (videoId == "trackA11111" && failTrackA) {
                    JSONObject().put("playabilityStatus", JSONObject().put("status", "LOGIN_REQUIRED"))
                } else {
                    okJson()
                }
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            sessionProvider = { session },
            resolver = resolver
        )

        // Track A hits LOGIN_REQUIRED -> preferAuth is recorded for Track A only.
        assertThrows(StreamSignInRequiredException::class.java) {
            runBlocking { coordinator.resolveStream("trackA11111", AudioQuality.HIGH) }
        }
        assertTrue(coordinator.isAuthPreferredForTrack("trackA11111"))
        assertFalse(coordinator.isAuthPreferredForTrack("trackB22222"))

        // Track B must still start with anonymous VISIONOS, NOT TV_AUTH!
        val trackB = runBlocking { coordinator.resolveStream("trackB22222", AudioQuality.HIGH) }
        assertEquals(YonsoundStreamClient.VISIONOS.name, trackB.sourceClient)

        // Track A now recovers and starts with TV_AUTH.
        failTrackA = false
        firstClientByTrack.clear()
        val trackA = runBlocking { coordinator.resolveStream("trackA11111", AudioQuality.HIGH) }
        assertEquals(YonsoundStreamClient.TV_AUTH.name, trackA.sourceClient)
    }

    @Test
    fun `resolveStream enforces total time budget`() {
        var now = 5_000L
        val tried = mutableListOf<YonsoundStreamClient>()
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { profile, _, _ ->
                tried += profile
                now += 5_000L
                throw IOException("slow timeout")
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            interactiveBudgetMs = 8_000L,
            resolver = resolver
        )

        assertThrows(IOException::class.java) {
            runBlocking { coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH) }
        }
        // Only 2 attempts max within 8s budget (0ms -> 5000ms -> 10000ms > 13000ms stops before 3rd)
        assertTrue("Expected at most 2 client attempts within budget, got ${tried.size}", tried.size <= 2)
    }

    @Test
    fun `streamSourceChain falls back to secondary Piped instance and local file when primary is disabled or fails`() = runBlocking {
        val secondary = SecondaryInstanceStreamSource(
            clockMs = { 1_000L },
            jsonFetcher = { url ->
                if (url.contains("/streams/pipedTrack1")) {
                    JSONObject().put(
                        "audioStreams",
                        JSONArray().put(
                            JSONObject()
                                .put("url", "https://piped-cdn.example.test/audio.m4a?expire=9000")
                                .put("mimeType", "audio/mp4")
                                .put("bitrate", 128000)
                        )
                    )
                } else {
                    throw IOException("not found")
                }
            }
        )
        val local = LocalFallbackStreamSource { trackId ->
            if (trackId == "localTrack1") "content://media/external/audio/media/42" else null
        }
        val chain = StreamSourceChain(
            secondarySources = listOf(secondary),
            localFallback = local,
            clockMs = { 1_000L }
        )

        val configWithSecondary = YouTubeClientConfig.fromJson(
            """{"primarySourceEnabled":false,"secondarySourceUrls":["https://piped.example.test"]}"""
        )
        val fromSecondary = chain.resolveStream(
            trackId = "pipedTrack1",
            quality = AudioQuality.HIGH,
            deadlineMs = 10_000L,
            config = configWithSecondary,
            primaryAttempt = { error("Primary should be disabled by kill-switch") }
        )
        assertEquals(SecondaryInstanceStreamSource.SOURCE_ID, fromSecondary.sourceClient)
        assertEquals("https://piped-cdn.example.test/audio.m4a?expire=9000", fromSecondary.url)

        val fromLocal = chain.resolveStream(
            trackId = "localTrack1",
            quality = AudioQuality.HIGH,
            deadlineMs = 10_000L,
            config = configWithSecondary,
            primaryAttempt = { error("Primary disabled") }
        )
        assertEquals(LocalFallbackStreamSource.SOURCE_ID, fromLocal.sourceClient)
        assertEquals("content://media/external/audio/media/42", fromLocal.url)

        // Verify Cobalt API adapter fallback
        val cobaltOnly = SecondaryInstanceStreamSource(
            clockMs = { 1_000L },
            jsonFetcher = { throw IOException("not piped or invidious") },
            cobaltFetcher = { _, _ ->
                JSONObject()
                    .put("status", "tunnel")
                    .put("url", "https://cobalt-cdn.example.test/tunnel?id=abc")
            }
        )
        val cobaltChain = StreamSourceChain(secondarySources = listOf(cobaltOnly), clockMs = { 1_000L })
        val fromCobalt = cobaltChain.resolveStream(
            trackId = "cobaltTrack",
            quality = AudioQuality.HIGH,
            deadlineMs = 10_000L,
            config = configWithSecondary,
            primaryAttempt = { error("Primary disabled") }
        )
        assertEquals(SecondaryInstanceStreamSource.SOURCE_ID, fromCobalt.sourceClient)
        assertEquals("https://cobalt-cdn.example.test/tunnel?id=abc", fromCobalt.url)

        val health = chain.healthSnapshot(configWithSecondary)
        assertEquals(3, health.size)
        assertFalse(health[0].enabled)
        assertTrue(health[1].enabled)
        assertEquals(1L, health[2].successCount)
    }

    @Test
    fun `diagnostics tracks per-client metrics and latency p95 without storing PII`() {
        YonsoundDiagnostics.resetMetrics()
        try {
            YonsoundDiagnostics.recordSuccess("VISIONOS", 120L)
            YonsoundDiagnostics.recordSuccess("VISIONOS", 240L)
            YonsoundDiagnostics.recordSuccess("VISIONOS", 800L)
            YonsoundDiagnostics.failure(
                com.yonsound.engine.api.DiagnosticOperation.RESOLVE_AUDIO,
                SocketTimeoutException("timeout"),
                client = "VISIONOS"
            )
            YonsoundDiagnostics.recordCircuitSkip("VISIONOS")
            YonsoundDiagnostics.recordEscalation()
            YonsoundDiagnostics.recordParserDrop()

            val snap = YonsoundDiagnostics.snapshotMetrics()
            val stats = snap.clients["VISIONOS"]!!
            assertEquals(3L, stats.successCount)
            assertEquals(1L, stats.failureCount)
            assertEquals(1L, stats.circuitSkipCount)
            assertEquals(1L, stats.failuresByReason[DiagnosticReason.TIMEOUT])
            assertEquals(800L, stats.p95LatencyMs)
            assertEquals(1L, snap.escalationCount)
            assertEquals(1L, snap.parserDropCount)
        } finally {
            YonsoundDiagnostics.resetMetrics()
        }
    }

    @Test
    fun `identity escalation resets circuit breaker so VISIONOS retries with fresh visitorData`() = runBlocking {
        var now = 10_000L
        var rotated = false
        val identities = com.yonsound.engine.network.IdentityRotator(
            clockMs = { now },
            directIdRotator = {
                rotated = true
                true
            }
        )
        val circuit = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 60_000L, clockMs = { now })
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            identities = identities,
            circuitBreaker = circuit,
            playerFetcher = { profile, _, _ ->
                if (profile == YonsoundStreamClient.VISIONOS && rotated) {
                    okJson("https://cdn.example.test/visionos-fresh")
                } else {
                    JSONObject().put(
                        "playabilityStatus",
                        JSONObject().put("status", "LOGIN_REQUIRED").put("reason", "Confirm you're not a bot")
                    )
                }
            }
        )
        // Pre-trip VISIONOS circuit breaker from stale visitorData failures.
        circuit.recordFailure(YonsoundStreamClient.VISIONOS.name)
        assertTrue(resolver.isCircuitOpen(YonsoundStreamClient.VISIONOS))

        val coordinator = YonsoundStreamCoordinator(
            identities = identities,
            clockMs = { now },
            resolver = resolver
        )

        val stream = coordinator.resolveStream("eVRbaYq5Aw4", AudioQuality.HIGH)
        assertTrue(rotated)
        assertEquals(YonsoundStreamClient.VISIONOS.name, stream.sourceClient)
        assertEquals("https://cdn.example.test/visionos-fresh", stream.url)
    }

    @Test
    fun `circuit breaker releaseProbe prevents permanent half-open deadlock`() {
        var now = 1_000L
        val circuit = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 10_000L, clockMs = { now })
        circuit.recordFailure("PRIMARY")
        assertFalse(circuit.allowAttempt("PRIMARY"))

        // Advance past cooldown -> HALF_OPEN allows exactly one probe
        now += 10_500L
        assertTrue(circuit.allowAttempt("PRIMARY"))
        assertFalse(circuit.allowAttempt("PRIMARY"))

        // Release probe on non-circuit error (e.g. StreamUnavailableException) -> next probe can proceed
        circuit.releaseProbe("PRIMARY")
        assertTrue(circuit.allowAttempt("PRIMARY"))
        circuit.recordSuccess("PRIMARY")
        assertTrue(circuit.allowAttempt("PRIMARY"))
    }
}
