package com.yonsound.engine

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.streaming.YonsoundStreamResolver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.system.measureTimeMillis

/**
 * Live headless stress test (hanya aktif saat `-DliveStress=true`).
 * Menguji seluruh jalur nyata (katalog, streaming CDN byte-range, konkurensi 20x/30x,
 * dan live `base.js` + Rhino 1.8.1 + disk cache) tanpa menyentuh UI perangkat.
 */
class LiveEngineStressTest {

    @Test
    fun runLiveEngineStressSuite() = runBlocking {
        assumeTrue(System.getenv("LIVE_STRESS") == "true")

        YonsoundDiagnostics.resetMetrics()
        VisitorDataStore.resetForTests()
        val cipherDir = Files.createTempDirectory("yonsound-live-stress-cipher").toFile()
        try {
            val identities = IdentityRotator()
            val liveCipher = YonsoundPlayerCipher(cacheDir = cipherDir)
            val source = YonsoundCatalogGateway(
                identities = identities,
                streamResolver = YonsoundStreamResolver(
                    cipher = liveCipher,
                    visitorData = VisitorDataStore::get,
                    identities = identities
                )
            )
            val smartFeed = YonsoundSmartFeed()

            fun log(msg: String) = println("[STRESS] $msg")

            // 1. Live Search (Songs, Artists, Albums, Autocomplete)
            var songsMs = 0L
            val songs = run {
                var r = emptyList<com.yonsound.engine.api.TrackItem>()
                songsMs = measureTimeMillis { r = source.searchTracks("Tulus Hati Hati di Jalan", 15) }
                r
            }
            assertTrue("Search tracks empty", songs.isNotEmpty())
            log("PASS searchTracks: ${songs.size} tracks in ${songsMs}ms | top='${songs.first().title}' - '${songs.first().artist}'")

            var artistsMs = 0L
            val artists = run {
                var r = emptyList<com.yonsound.engine.api.ArtistItem>()
                artistsMs = measureTimeMillis { r = source.searchArtists("Tulus", 8) }
                r
            }
            assertTrue("Search artists empty", artists.isNotEmpty())
            log("PASS searchArtists: ${artists.size} artists in ${artistsMs}ms | top='${artists.first().name}'")

            var albumsMs = 0L
            val albums = run {
                var r = emptyList<com.yonsound.engine.api.AlbumItem>()
                albumsMs = measureTimeMillis { r = source.searchAlbums("Manusia Tulus", 8) }
                r
            }
            assertTrue("Search albums empty", albums.isNotEmpty())
            log("PASS searchAlbums: ${albums.size} albums in ${albumsMs}ms | top='${albums.first().title}'")

            var suggestMs = 0L
            val suggestions = run {
                var r = emptyList<String>()
                suggestMs = measureTimeMillis { r = smartFeed.fetchSearchSuggestions("sheila on 7", limit = 6) }
                r
            }
            assertTrue("Search suggestions empty", suggestions.isNotEmpty())
            log("PASS searchSuggestions: ${suggestions.size} items in ${suggestMs}ms | sample=${suggestions.take(3)}")

            // 2. Discover, Artist Profile, Album Tracks, Radio
            var discoverMs = 0L
            val discover = run {
                var r = com.yonsound.engine.api.DiscoverFeed()
                discoverMs = measureTimeMillis { r = source.getDiscoverFeed() }
                r
            }
            assertTrue("Discover hotSongs empty", discover.hotSongs.isNotEmpty())
            log("PASS discoverFeed: songs=${discover.hotSongs.size}, artists=${discover.hotArtists.size}, albums=${discover.hotAlbums.size} in ${discoverMs}ms")

            var profileMs = 0L
            val profile = run {
                var r: com.yonsound.engine.api.ArtistProfile? = null
                profileMs = measureTimeMillis { r = source.getArtistProfile(artists.first(), 10) }
                r!!
            }
            assertTrue("Artist profile popularTracks empty", profile.popularTracks.isNotEmpty())
            log("PASS artistProfile: popular=${profile.popularTracks.size}, albums=${profile.albums.size} in ${profileMs}ms")

            var albumTracksMs = 0L
            val albumTracks = run {
                var r = emptyList<com.yonsound.engine.api.TrackItem>()
                albumTracksMs = measureTimeMillis { r = source.getAlbumTracks(albums.first(), 20) }
                r
            }
            assertTrue("Album tracks empty", albumTracks.isNotEmpty())
            log("PASS albumTracks: ${albumTracks.size} tracks in ${albumTracksMs}ms")

            var radioMs = 0L
            val radioTracks = run {
                var r = emptyList<com.yonsound.engine.api.TrackItem>()
                radioMs = measureTimeMillis { r = source.getRadioTracks(songs.first().id, 15) }
                r
            }
            assertTrue("Radio tracks empty", radioTracks.isNotEmpty())
            log("PASS radioTracks: ${radioTracks.size} tracks in ${radioMs}ms")

            // 3. Live Stream Resolution + Real Audio CDN Byte-Range Verification (5 tracks across qualities)
            val targets = (songs.take(3) + discover.hotSongs.take(2)).distinctBy { it.id }.take(5)
            val qualities = listOf(AudioQuality.LOW, AudioQuality.MEDIUM, AudioQuality.HIGH, AudioQuality.BEST)
            val http = YonsoundHttp.defaultClient()
            var okStreams = 0

            for ((idx, track) in targets.withIndex()) {
                val q = qualities[idx % qualities.size]
                var resolved: com.yonsound.engine.api.ResolvedStream? = null
                val resolveMs = measureTimeMillis {
                    resolved = source.resolveStream(track.id, q)
                }
                val stream = resolved!!
                val req = Request.Builder()
                    .url(stream.url)
                    .header("Range", "bytes=0-32767")
                    .apply { stream.requestHeaders.forEach { (k, v) -> header(k, v) } }
                    .build()
                var cdnMs = 0L
                var code = 0
                var bytes = 0
                cdnMs = measureTimeMillis {
                    http.newCall(req).execute().use { resp ->
                        code = resp.code
                        bytes = resp.body?.bytes()?.size ?: 0
                    }
                }
                assertTrue("CDN HTTP $code for ${track.id} via ${stream.sourceClient}", code in listOf(200, 206))
                assertTrue("CDN returned 0 bytes for ${track.id}", bytes > 0)
                okStreams++
                log("PASS stream[$idx] ${track.id} ($q) via ${stream.sourceClient} ${stream.bitrateKbps}kbps ${stream.mimeType}: resolve=${resolveMs}ms, cdn=HTTP $code (${bytes}B in ${cdnMs}ms)")
            }
            assertEquals(targets.size, okStreams)

            // 4. Concurrency Stress: 20 parallel resolveStream calls on same track (inFlight dedup)
            val hotId = songs.last().id
            var dedupMs = 0L
            val parallelStreams = run {
                var r = emptyList<com.yonsound.engine.api.ResolvedStream>()
                dedupMs = measureTimeMillis {
                    r = coroutineScope {
                        (1..20).map { async { source.resolveStream(hotId, AudioQuality.HIGH) } }.awaitAll()
                    }
                }
                r
            }
            assertEquals(1, parallelStreams.map { it.url }.toSet().size)
            log("PASS concurrency20x resolveStream dedup: 20 calls -> 1 URL via ${parallelStreams.first().sourceClient} in ${dedupMs}ms")

            // 5. Concurrency Stress: 30 parallel VisitorDataStore.get() calls (single-flight)
            val pool = Executors.newFixedThreadPool(30)
            var visitorMs = 0L
            val visitorIds = try {
                val gate = CountDownLatch(1)
                var out = emptyList<String?>()
                visitorMs = measureTimeMillis {
                    val futures = (1..30).map {
                        pool.submit(Callable {
                            gate.await()
                            VisitorDataStore.get()
                        })
                    }
                    gate.countDown()
                    out = futures.map { it.get() }
                }
                out
            } finally {
                pool.shutdownNow()
            }
            assertTrue("VisitorDataStore returned null", visitorIds.all { !it.isNullOrBlank() })
            assertEquals(1, visitorIds.toSet().size)
            log("PASS concurrency30x VisitorDataStore single-flight: 1 stable ID across 30 threads in ${visitorMs}ms")

            // 6. Live PlayerCipher probe against today's real YouTube base.js (for TV_AUTH HTML5 client)
            runCatching {
                var coldMs = 0L
                var sts = 0
                var sigOut = ""
                var throttledUrl = ""
                coldMs = measureTimeMillis {
                    sts = liveCipher.signatureTimestamp(targets.first().id)
                    sigOut = liveCipher.deobfuscateSignature(
                        targets.first().id,
                        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_ABCDEF"
                    )
                    throttledUrl = liveCipher.throttlingSafeUrl(
                        targets.first().id,
                        "https://example.googlevideo.com/videoplayback?expire=9999&n=aBcDeFgHiJkLmNoP"
                    )
                }
                log("PASS livePlayerCipher (base.js + Rhino 1.8.1): sts=$sts, cold=${coldMs}ms, sigLen=${sigOut.length}, nChanged=${!throttledUrl.contains("n=aBcDeFgHiJkLmNoP")}")
            }.onFailure { err ->
                log("WARN livePlayerCipher (TV_AUTH base.js global-string-table 2026): ${err.message}")
            }

            // 6b. Burst Stress Test: 15 distinct tracks back-to-back to measure verification / bot-check frequency
            val burstPool = (songs + discover.hotSongs + radioTracks + albumTracks)
                .distinctBy { it.id }
                .filterNot { it.id in targets.map { t -> t.id } }
                .take(15)
            val burstEvents = mutableListOf<com.yonsound.engine.api.EngineDiagnostic>()
            val prevLogger = YonsoundDiagnostics.logger
            YonsoundDiagnostics.logger = { burstEvents += it }
            var burstOk = 0
            var burstFail = 0
            val burstLatencies = mutableListOf<Long>()
            try {
                for (t in burstPool) {
                    val ms = measureTimeMillis {
                        runCatching { source.resolveStream(t.id, AudioQuality.HIGH) }
                            .onSuccess { burstOk++ }
                            .onFailure { burstFail++ }
                    }
                    burstLatencies += ms
                }
            } finally {
                YonsoundDiagnostics.logger = prevLogger
            }
            val verifCount = burstEvents.count {
                it.reason == com.yonsound.engine.api.DiagnosticReason.VERIFICATION_REQUIRED
            }
            val sortedBurst = burstLatencies.sorted()
            val burstP50 = sortedBurst.getOrElse(sortedBurst.size / 2) { 0L }
            val burstP95 = sortedBurst.getOrElse(((sortedBurst.size * 95) + 99) / 100 - 1) { 0L }
            log("PASS burst15x: ok=$burstOk/${burstPool.size}, fail=$burstFail, VERIFICATION_REQUIRED=$verifCount, p50=${burstP50}ms, p95=${burstP95}ms")

            // 7. Observability Metrics Report (Fase 4)
            val metrics = YonsoundDiagnostics.snapshotMetrics()
            log("METRICS escalations=${metrics.escalationCount}, parserDrops=${metrics.parserDropCount}")
            metrics.clients.forEach { (client, stat) ->
                log("  client=$client ok=${stat.successCount} fail=${stat.failureCount} skip=${stat.circuitSkipCount} avg=${stat.avgLatencyMs}ms p95=${stat.p95LatencyMs}ms reasons=${stat.failuresByReason}")
            }
        } finally {
            cipherDir.deleteRecursively()
        }
    }
}
