package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.StreamRouteStatus
import com.yonsound.engine.api.YouTubeClientConfig
import com.yonsound.engine.cipher.YonsoundCipher
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.IdentityRotator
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
    fun `excluded client recovers automatically after 3-minute TTL expires`() = runBlocking {
        var now = 1_000_000L
        assertEquals(3L * 60L * 1000L, YonsoundStreamCoordinator.CLIENT_EXCLUSION_TTL_MS)
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { _, _, _ -> okJson() }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            resolver = resolver
        )

        val first = coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.VISIONOS.name, first.sourceClient)

        // Invalidate VISIONOS -> excluded within 3m TTL, so IOS_PRODUCER serves next call.
        coordinator.invalidate(AudioQuality.HIGH, first)
        assertTrue(YonsoundStreamClient.VISIONOS.name in coordinator.snapshotExcludedClients("dQw4w9WgXcQ"))
        val second = coordinator.resolveStream("dQw4w9WgXcQ", AudioQuality.HIGH)
        assertEquals(YonsoundStreamClient.IOS_PRODUCER.name, second.sourceClient)

        // Advance past 3-minute TTL -> VISIONOS is eligible again.
        now += YonsoundStreamCoordinator.CLIENT_EXCLUSION_TTL_MS + 1L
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

    @Test
    fun `soft-skip switchStreamRoute wraps around without populating hardExcludedClients and selectStreamRoute picks directly`() = runBlocking {
        val now = 10_000L
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { _, _, _ -> okJson() }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            resolver = resolver
        )
        val trackId = "dQw4w9WgXcQ"
        val first = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.VISIONOS.name, first.sourceClient)

        // Soft-skip across all anonymous routes and wrap back around to VISIONOS
        val visited = mutableListOf(first.sourceClient)
        var active = first.sourceClient
        repeat(7) {
            coordinator.switchStreamRoute(trackId, active)
            val next = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
            visited += next.sourceClient
            active = next.sourceClient
            assertTrue("Manual switch must NOT hard-exclude clients", coordinator.snapshotExcludedClients(trackId).isEmpty())
        }
        assertEquals(YonsoundStreamClient.VISIONOS.name, visited.last())

        // Manual selectStreamRoute picks requested client directly
        coordinator.selectStreamRoute(trackId, YonsoundStreamClient.TV_SAMSUNG.name)
        val picked = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.TV_SAMSUNG.name, picked.sourceClient)
        assertTrue(coordinator.snapshotExcludedClients(trackId).isEmpty())
    }

    @Test
    fun `exhaustion of all hard-excluded clients triggers 1x emergency recovery`() = runBlocking {
        val now = 20_000L
        var rotated = false
        val identities = IdentityRotator(
            clockMs = { now },
            directIdRotator = { rotated = true; true }
        )
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            identities = identities,
            playerFetcher = { _, _, _ -> okJson("https://cdn.example.test/recovered") }
        )
        val coordinator = YonsoundStreamCoordinator(
            identities = identities,
            clockMs = { now },
            resolver = resolver
        )
        val trackId = "exhausted11"
        // Hard-exclude every anonymous active client
        for (client in YonsoundStreamClient.activeDefaults.filterNot { it.requiresAuth }) {
            coordinator.invalidate(
                AudioQuality.MEDIUM,
                com.yonsound.engine.api.ResolvedStream(trackId, "https://cdn.example.test/old", "audio/mp4", 128, now + 60_000L, client.name)
            )
        }
        assertTrue(coordinator.snapshotExcludedClients(trackId).size >= 7)

        val recovered = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
        assertTrue(rotated)
        assertEquals(YonsoundStreamClient.VISIONOS.name, recovered.sourceClient)
        assertEquals("https://cdn.example.test/recovered", recovered.url)
    }

    @Test
    fun `TV_AUTH failure performs 1x structured loop-back to anonymous with fresh visitorId`() = runBlocking {
        val now = 30_000L
        var rotated = false
        var authRejectedCount = 0
        val identities = IdentityRotator(
            clockMs = { now },
            directIdRotator = { rotated = true; true }
        )
        val session = YonsoundSession("SAPISID=abc", "abc")
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            identities = identities,
            playerFetcher = { profile, _, _ ->
                if (profile.requiresAuth) {
                    JSONObject().put("playabilityStatus", JSONObject().put("status", "LOGIN_REQUIRED"))
                } else if (rotated && profile == YonsoundStreamClient.VISIONOS) {
                    okJson("https://cdn.example.test/anon-loopback")
                } else {
                    JSONObject().put("playabilityStatus", JSONObject().put("status", "LOGIN_REQUIRED"))
                }
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            identities = identities,
            clockMs = { now },
            sessionProvider = { session },
            onAccountRejected = { authRejectedCount++ },
            resolver = resolver
        )
        // Simulate user explicitly choosing TV_AUTH (or preferAuth) and TV_AUTH failing
        coordinator.selectStreamRoute("loopback111", YonsoundStreamClient.TV_AUTH.name)
        val stream = coordinator.resolveStream("loopback111", AudioQuality.MEDIUM)
        assertTrue(rotated)
        assertTrue(authRejectedCount >= 1)
        assertEquals(YonsoundStreamClient.VISIONOS.name, stream.sourceClient)
        assertEquals("https://cdn.example.test/anon-loopback", stream.url)
    }

    @Test
    fun `getAvailableRoutes and probeAndRefreshRoutes report accurate HEALTHY, RECOVERING, and UNAVAILABLE states`() = runBlocking {
        val now = 40_000L
        val circuit = ClientCircuitBreaker(failureThreshold = 1, openDurationMs = 60_000L, clockMs = { now })
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            circuitBreaker = circuit,
            playerFetcher = { profile, _, _ ->
                when (profile) {
                    YonsoundStreamClient.VISIONOS -> okJson()
                    YonsoundStreamClient.IOS_PRODUCER -> JSONObject().put("playabilityStatus", JSONObject().put("status", "LOGIN_REQUIRED"))
                    else -> JSONObject().put("playabilityStatus", JSONObject().put("status", "UNPLAYABLE"))
                }
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            resolver = resolver
        )
        val trackId = "probeTrack1"
        // Hard-exclude TV_SAMSUNG and trip circuit for MWEB
        coordinator.invalidate(
            AudioQuality.MEDIUM,
            com.yonsound.engine.api.ResolvedStream(trackId, "https://cdn.example.test/x", "audio/mp4", 128, now + 60_000L, YonsoundStreamClient.TV_SAMSUNG.name)
        )
        circuit.recordFailure(YonsoundStreamClient.MWEB.name)

        val snapshot = coordinator.getAvailableRoutes(trackId, activeClient = YonsoundStreamClient.VISIONOS.name, hasAuthSession = false)
        val byId = snapshot.associateBy { it.clientId }
        assertEquals(StreamRouteStatus.HEALTHY, byId[YonsoundStreamClient.VISIONOS.name]?.status)
        assertTrue(byId[YonsoundStreamClient.VISIONOS.name]?.isActive == true)
        assertEquals(StreamRouteStatus.UNAVAILABLE, byId[YonsoundStreamClient.TV_SAMSUNG.name]?.status)
        assertEquals(StreamRouteStatus.RECOVERING, byId[YonsoundStreamClient.MWEB.name]?.status)
        assertEquals(StreamRouteStatus.RECOVERING, byId[YonsoundStreamClient.TV_AUTH.name]?.status)
        assertFalse(byId[YonsoundStreamClient.TV_AUTH.name]?.isAuthAvailable == true)

        // Live probe clears exclusions & refreshes live statuses
        val probed = coordinator.probeAndRefreshRoutes(trackId, activeClient = YonsoundStreamClient.VISIONOS.name, hasAuthSession = false)
        val probedById = probed.associateBy { it.clientId }
        assertEquals(StreamRouteStatus.HEALTHY, probedById[YonsoundStreamClient.VISIONOS.name]?.status)
        assertEquals(StreamRouteStatus.RECOVERING, probedById[YonsoundStreamClient.IOS_PRODUCER.name]?.status)
        assertEquals(StreamRouteStatus.UNAVAILABLE, probedById[YonsoundStreamClient.TV_SAMSUNG.name]?.status)
    }

    @Test
    fun `ROUTE-UI-01 selectStreamRoute immediately updates getAvailableRoutes and avoids stale cached stream`() = runBlocking {
        val now = 50_000L
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            playerFetcher = { profile, _, _ -> okJson("https://cdn.example.test/${profile.name}") }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            resolver = resolver
        )
        val trackId = "routeUiTrack"
        val first = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.VISIONOS.name, first.sourceClient)

        // Immediately after selecting IOS_PRODUCER, getAvailableRoutes must mark IOS_PRODUCER active (even with null activeClient)
        coordinator.selectStreamRoute(trackId, YonsoundStreamClient.IOS_PRODUCER.name)
        val routes = coordinator.getAvailableRoutes(trackId, activeClient = null, hasAuthSession = false)
        val byId = routes.associateBy { it.clientId }
        assertTrue(byId[YonsoundStreamClient.IOS_PRODUCER.name]?.isActive == true)
        assertFalse(byId[YonsoundStreamClient.VISIONOS.name]?.isActive == true)

        // Next resolve must serve IOS_PRODUCER (never stale cached VISIONOS)
        val switched = coordinator.resolveStream(trackId, AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.IOS_PRODUCER.name, switched.sourceClient)
        assertEquals("https://cdn.example.test/IOS_PRODUCER", switched.url)

        // Sticky route also applies to the next track
        val nextTrack = coordinator.resolveStream("nextTrack22", AudioQuality.MEDIUM)
        assertEquals(YonsoundStreamClient.IOS_PRODUCER.name, nextTrack.sourceClient)
    }

    @Test
    fun `AUD-03 switchStreamRoute skips identities escalate when only one candidate is enabled`() {
        val now = 60_000L
        var escalations = 0
        val identities = IdentityRotator(
            clockMs = { now },
            directIdRotator = {
                escalations++
                true
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            identities = identities,
            clockMs = { now },
            resolver = YonsoundStreamResolver(cipher = fakeCipher, clockMs = { now }, playerFetcher = { _, _, _ -> okJson() })
        )
        val singleClientConfig = YouTubeClientConfig.fromJson(
            """{"disabledClients":["IOS_PRODUCER","TV_SAMSUNG","WEB_EMBEDDED","MWEB","ANDROID_KIDS","IOS_KIDS","TV_AUTH","WEB_REMIX_AUTH"]}"""
        )

        repeat(3) {
            val chosen = coordinator.switchStreamRoute("singleCand1", YonsoundStreamClient.VISIONOS.name, singleClientConfig)
            assertEquals(YonsoundStreamClient.VISIONOS.name, chosen)
        }
        assertEquals("Must NOT burn identity escalations when allCandidates.size <= 1", 0, escalations)
    }

    @Test
    fun `Stage 3 SABR anon fallback activates when direct clients fail and sps 3 excludes SABR for track`() = runBlocking {
        val now = 70_000L
        val sabrJson = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put(
                "streamingData",
                JSONObject()
                    .put("serverAbrStreamingUrl", "https://rr1---sn-example.googlevideo.com/videoplayback?expire=9000")
                    .put(
                        "adaptiveFormats",
                        JSONArray().put(
                            JSONObject()
                                .put("itag", 140)
                                .put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                .put("averageBitrate", 128_000)
                        )
                    )
            )
            .put(
                "playerConfig",
                JSONObject().put(
                    "mediaCommonConfig",
                    JSONObject().put(
                        "mediaUstreamerRequestConfig",
                        JSONObject().put("videoPlaybackUstreamerConfig", "dXN0cmVhbWVy")
                    )
                )
            )
        val resolver = YonsoundStreamResolver(
            cipher = fakeCipher,
            clockMs = { now },
            sabrFallbackEnabled = { true },
            playerFetcher = { profile, _, _ ->
                if (profile == YonsoundStreamClient.IOS) sabrJson
                else JSONObject().put("playabilityStatus", JSONObject().put("status", "UNPLAYABLE"))
            }
        )
        val coordinator = YonsoundStreamCoordinator(
            clockMs = { now },
            resolver = resolver,
            sabrFallbackEnabled = { true }
        )

        val stream = coordinator.resolveStream("sabrTrack11", AudioQuality.MEDIUM)
        assertEquals("SABR_IOS", stream.sourceClient)
        assertTrue(stream.sabrDescriptor != null)

        // Marking sps == 3 blocks SABR for this track so SABR without token is not retried
        coordinator.markSabrProtectionRequired("sabrTrack11", stream.sourceClient)
        assertTrue(coordinator.isSabrProtectionBlocked("sabrTrack11"))
    }
}
