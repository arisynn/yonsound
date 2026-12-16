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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoplayQueueCoordinatorTest {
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
            toMediaItem = { error("Not needed") },
            isActiveController = { false },
            isReleased = { false },
            invalidateSnapshotTimeline = {},
            syncPlaybackSnapshot = {},
            persistSession = { _, _ -> },
            playerCommand = {}
        )

        assertEquals(0, creations)
        coordinator.restoreContext(emptySet(), emptyList(), null)
        assertEquals(0, creations)
        coordinator.reset()
        assertEquals(1, creations)
        coordinator.reset()
        assertEquals(1, creations)
    }
}
