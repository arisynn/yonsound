package com.yonsound.queue

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueResilienceTest {
    private fun song(id: String, artist: String = id) = QueueTrack(id, "Song $id", artist)
    private val seed = song("seed")
    private fun provider(priority: Int = 100, fetch: suspend (QueueContext) -> QueueBatch) =
        object : QueueProvider {
            override val id = "test_$priority"
            override val priority = priority
            override fun supports(context: QueueContext) = true
            override suspend fun fetch(context: QueueContext) = fetch.invoke(context)
        }

    @Test
    fun duplicatePageFollowsOneCursorWithoutLosingChipsOrExposingTheQueue() = runTest {
        val calls = mutableListOf<String?>()
        val chip = QueueMoodOption("relax", "Santai")
        val radio = DefaultQueueRecommendationEngine(listOf(provider { request ->
            calls += request.continuationToken
            assertTrue(request.currentQueue.isEmpty())
            assertNull(request.seedTrack.thumbnailUrl)
            assertNull(request.seedTrack.localUri)
            if (request.continuationToken == null) {
                QueueBatch(listOf(seed, song("pinned")), "page2", "mix", listOf(chip))
            } else {
                assertEquals("mix", request.automixPlaylistId)
                QueueBatch(listOf(song("fresh")), "page2")
            }
        }))
        val result = radio.nextBatch(QueueContext(
            seed.copy(localUri = "file:///music", thumbnailUrl = "content://media/artwork"),
            currentQueue = listOf(song("pinned"))
        ))
        assertEquals(listOf(null, "page2"), calls)
        assertEquals(listOf(song("fresh")), result.tracks)
        assertEquals(listOf(chip), result.availableMoodChips)
        assertNull(result.continuationToken)
    }

    @Test
    fun recoveryNeverLoopsOrRestartsTheProviderTimeout() = runTest {
        var calls = 0
        val radio = DefaultQueueRecommendationEngine(listOf(provider {
            calls++
            delay(5_000)
            QueueBatch(listOf(seed), "page$calls")
        }))
        val local = song("saved")
        val result = radio.nextBatch(QueueContext(seed, tasteProfile = UserTasteProfile(libraryFallback = listOf(local))))
        assertEquals(listOf(local), result.tracks)
        assertEquals(2, calls)
        assertEquals(8_000L, testScheduler.currentTime)
    }

    @Test
    fun completePageSkipsSlowSecondaryButFilteredPageStillWaitsForUsefulSongs() = runTest {
        var slowCalls = 0
        val slow = provider(1) {
            slowCalls++
            awaitCancellation()
        }
        val useful = provider { QueueBatch(listOf(song("one"), song("two"))) }
        val context = QueueContext(seed, desiredCount = 2)
        val full = DefaultQueueRecommendationEngine(listOf(slow, useful)).nextBatch(context)
        assertEquals(2, full.tracks.size)
        assertEquals(0, slowCalls)
        assertEquals(0L, testScheduler.currentTime)
        val duplicate = provider { QueueBatch(listOf(seed, seed)) }
        val late = provider(50) { delay(1_500); QueueBatch(listOf(song("late"))) }
        val partial = DefaultQueueRecommendationEngine(listOf(duplicate, late)).nextBatch(context)
        assertEquals(listOf(song("late")), partial.tracks)
    }

    @Test
    fun rejectionAlsoCoversOtherUploadsAndLocalFallbackUntilUndoOrReset() = runTest {
        val skipped = song("skip", "Band")
        val removed = song("removed", "Band")
        val alternate = removed.copy(id = "upload", title = "Song removed (Official Audio)", artist = "Band - Topic")
        val other = song("other", "Band")
        val radio = DefaultQueueRecommendationEngine(listOf(provider {
            QueueBatch(listOf(alternate, skipped.copy(id = "alternate")))
        }))
        val context = QueueContext(seed, tasteProfile = UserTasteProfile(libraryFallback = listOf(alternate, other)))
        radio.recordDismiss(removed)
        radio.recordSkip(skipped, 4_000)
        assertEquals(listOf(other), radio.nextBatch(context).tracks)
        radio.undoDismiss(removed.id)
        assertEquals(listOf(alternate), radio.nextBatch(context).tracks)
        radio.resetSession()
        assertEquals(2, radio.nextBatch(context).tracks.size)
    }

    @Test
    fun nativeChipNeverFallsThroughToGenericRadioOrUnfilteredArtistSearch() = runTest {
        val requests = mutableListOf<String?>()
        val gateway = object : YonsoundNextGateway {
            override suspend fun fetchNext(
                videoId: String?, playlistId: String?, continuation: String?, params: String?, tunerSetting: String?
            ): NextPanelResponse {
                requests += playlistId
                return NextPanelResponse()
            }
        }
        val fallbackMoods = mutableListOf<QueueMoodMode>()
        val source = YonsoundAutomixProvider(gateway) { _, mood ->
            fallbackMoods += mood
            listOf(song("generic"))
        }
        val context = QueueContext(
            seed, activeMoodMode = QueueMoodMode.DISCOVERY,
            activeMoodChip = QueueMoodOption("chill", "Chill", playlistId = "selected"),
            playlistContextTracks = listOf(seed, song("extra"))
        )
        val radio = DefaultQueueRecommendationEngine(listOf(source))
        assertTrue(radio.nextBatch(context).tracks.isEmpty())
        assertEquals(listOf("selected"), requests)
        assertTrue(fallbackMoods.isEmpty())
        assertFalse(ListenBrainzProvider(trackResolver = { _, _ -> emptyList() }).supports(context))
        assertEquals(listOf(song("generic")), source.fetch(context.copy(activeMoodChip = null)).tracks)
        assertEquals(listOf(QueueMoodMode.DISCOVERY), fallbackMoods)
    }

    @Test
    fun `QUE-3 cancelled refill after fast skips preserves discardCursor for next fetch`() = runTest {
        val seenTokens = mutableListOf<String?>()
        var callIndex = 0
        val radio = DefaultQueueRecommendationEngine(listOf(provider { request ->
            seenTokens += request.continuationToken
            callIndex++
            if (callIndex == 1) {
                QueueBatch(listOf(song("first")), continuationToken = "cursor-1")
            } else if (callIndex == 2) {
                awaitCancellation()
            } else {
                QueueBatch(listOf(song("fresh-after-skip")), continuationToken = "cursor-2")
            }
        }))

        // 1. First fetch stores cursor-1
        val initial = radio.nextBatch(QueueContext(seed))
        assertEquals("cursor-1", initial.continuationToken)

        // 2. Two consecutive fast skips set discardCursor = true
        radio.recordSkip(song("s1"), 3_000L)
        radio.recordSkip(song("s2"), 3_000L)

        // 3. Second fetch starts and is cancelled mid-flight BEFORE commit
        val cancelledJob = async {
            radio.nextBatch(QueueContext(seed, continuationToken = "stale-external-cursor"))
        }
        testScheduler.runCurrent()
        cancelledJob.cancel()
        testScheduler.runCurrent()

        // 4. Third fetch must STILL discard stale cursor because commit never happened on call #2
        val recovered = radio.nextBatch(QueueContext(seed, continuationToken = "stale-external-cursor"))
        assertEquals(listOf(song("fresh-after-skip")), recovered.tracks)
        assertEquals(listOf(null, null, null), seenTokens)
    }

    @Test
    fun `QUE-1 ListenBrainzProvider sends updated YonSound 1_2_0 User-Agent`() = runTest {
        val seenAgents = mutableListOf<String?>()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            seenAgents += req.header("User-Agent")
            okhttp3.Response.Builder()
                .request(req)
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"artists":[{"id":"mbid-1"}]}""".toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val provider = ListenBrainzProvider(trackResolver = { _, _ -> emptyList() }, client = http)
        assertEquals("mbid-1", provider.lookupArtistMbid("Tulus"))
        assertTrue(
            "Expected YonSound/1.2.0 User-Agent, got $seenAgents",
            seenAgents.firstOrNull()?.startsWith("YonSound/1.2.0 ") == true
        )
    }
}
