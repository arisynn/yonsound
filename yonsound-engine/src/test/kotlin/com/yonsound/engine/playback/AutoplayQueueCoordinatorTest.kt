package com.yonsound.engine.playback

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.queue.DefaultQueueRecommendationEngine
import com.yonsound.queue.QueueBatch
import com.yonsound.queue.QueueContext
import com.yonsound.queue.QueueMoodOption
import com.yonsound.queue.QueueTrack
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoplayQueueCoordinatorTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun lastSongRetriesOnceWithFreshCursorAndPreservesTheSelectedChip() = runTest {
        val seed = QueueTrack("song001", "Rain", "Band")
        val chip = QueueMoodOption("calm", "Tenang", params = "filter")
        val requested = mutableListOf<QueueContext>()
        val context = QueueContext(seed, activeMoodChip = chip, continuationToken = "stale", automixPlaylistId = "old")
        val result = loadAutoplayBatch(context, canRetry = { true }) {
            requested += it
            if (requested.size == 1) QueueBatch(availableMoodChips = listOf(chip))
            else QueueBatch(listOf(seed.copy(id = "song002")))
        }
        assertEquals(3_000L, testScheduler.currentTime)
        assertEquals(listOf(context, context.copy(continuationToken = null, automixPlaylistId = null)), requested)
        assertEquals(listOf(chip), result.availableMoodChips)
        assertEquals("song002", result.tracks.single().id)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun pausedOrReplacedPlaybackCannotRunADelayedRetry() = runTest {
        val context = QueueContext(QueueTrack("song001", "Rain", "Band"))
        var active = true
        var requests = 0
        val pending = async {
            loadAutoplayBatch(context, canRetry = { active }) {
                requests++
                QueueBatch()
            }
        }
        runCurrent()
        active = false
        pending.await()
        assertEquals(1, requests)
        loadAutoplayBatch(context, canRetry = { true }) {
            requests++
            QueueBatch()
        }
        assertEquals(3, requests)
    }

    @Test
    fun queueEngineIsCreatedOnlyOnceWhenRecommendationWorkBegins() = runTest {
        var creations = 0
        val sourceProvider = object : MusicSourceProvider {
            override fun ensureInitialized() = Unit
            override suspend fun searchTracks(query: String, limit: Int): List<TrackItem> = error("Not needed")
            override suspend fun getRelatedTracks(trackId: String, limit: Int): List<TrackItem> = error("Not needed")
            override suspend fun resolveStream(trackId: String, quality: AudioQuality): ResolvedStream = error("Not needed")
        }
        val coordinator = AutoplayQueueCoordinator(
            sourceProvider = sourceProvider,
            library = YonsoundLibrary(LocalLibraryStore(), sourceProvider, YonsoundCatalogClient()),
            scope = this,
            flags = MutableStateFlow(EngineFlags()),
            playbackState = { PlaybackState() },
            queueEngineDelegate = lazy {
                creations++
                DefaultQueueRecommendationEngine(providers = emptyList())
            },
            localAudioManagerProvider = { null },
            resolveHybridTrack = { it },
            toMediaItem = { _, _ -> error("Not needed") },
            isActiveController = { false },
            isReleased = { false },
            invalidateSnapshotTimeline = {},
            syncPlaybackSnapshot = {},
            persistSession = { _, _ -> },
            playerCommand = {}
        )

        assertEquals(0, creations)
        coordinator.restoreContext(emptyList(), null)
        assertEquals(0, creations)
        coordinator.reset()
        assertEquals(1, creations)
        coordinator.reset()
        assertEquals(1, creations)
    }
}
