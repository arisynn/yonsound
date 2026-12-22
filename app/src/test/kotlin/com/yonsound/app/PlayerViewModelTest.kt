package com.yonsound.app

import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.state.SearchController
import com.yonsound.app.state.SearchTab
import com.yonsound.app.state.artistCreditMatches
import com.yonsound.app.ui.components.brandStreamRouteName
import com.yonsound.app.ui.home.buildExploreArtists
import com.yonsound.app.ui.home.extractPrimaryArtistName
import com.yonsound.app.ui.player.formatYonsoundStreamLabel as formatTrackInfoStreamLabel
import com.yonsound.app.ui.player.updateContiguousLyricSelection
import com.yonsound.app.ui.settings.ANDROID_OPEN_SOURCE_LICENSES
import com.yonsound.app.ui.settings.StreamingSettings
import com.yonsound.app.ui.settings.buildSanitizedDeviceWebViewUserAgent
import com.yonsound.app.ui.settings.formatYonsoundStreamLabel as formatSettingsStreamLabel
import com.yonsound.app.ui.settings.isAllowedAuthWebViewUrl
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.YonsoundSansFontFamily
import com.yonsound.app.ui.theme.yonsoundTypographyFor
import com.yonsound.app.update.ReleaseAssetMeta
import com.yonsound.app.update.parseReleaseChangelog
import com.yonsound.app.update.parseReleaseSections
import com.yonsound.app.update.parseRequiredUpdateFromFields
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioCacheStats
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PoTokenResult
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.RouteHealth
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.StreamRouteStatus
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import com.yonsound.engine.api.YouTubeClientConfig
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertFalse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    @Test
    fun searchPlaysOnlyTheSelectedSongAndQueueNavigationDoesNotReplaceTheTimeline() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            val model = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]
            val song = TrackItem("selected", "Chosen", "Artist", durationMs = 180_000L)
            val local = song.copy(id = "local_chosen", localUri = "content://audio/123")
            val album = listOf(song, local, song)
            for (selected in listOf(song, local)) {
                model.playSearchResult(selected)
                runCurrent()
                assertEquals(listOf(selected), engine.playedQueue)
                assertEquals(PlaybackContextType.SEARCH, engine.playedContext)
            }
            model.addTracksToQueue(album)
            model.playQueueItem(2, song.id)
            runCurrent()
            assertEquals(album, engine.addedBatch)
            assertEquals(2 to song.id, engine.selectedRow)
            assertEquals(listOf(local), engine.playedQueue)
            model.playQueueItem("dup-2")
            model.moveQueueItem("dup-2", "dup-1")
            model.removeFromQueue("dup-1")
            model.restoreQueueItem("dup-1")
            assertEquals(listOf("play dup-2", "move dup-2 dup-1", "remove dup-1", "undo dup-1"), engine.rowActions)
            model.playPlaylist(album)
            runCurrent()
            assertEquals(album, engine.playedQueue)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun showsOnlyTheLatestQueryEvenIfTheOldProviderFinishesLate() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]
            viewModel.changeQuery("awal")
            advanceTimeBy(550)
            viewModel.changeQuery("lama")
            advanceTimeBy(550)
            viewModel.changeQuery("baru")
            assertTrue(viewModel.results.value.loading)
            // A prior result under the new query could be tapped and played by mistake.
            assertTrue(viewModel.results.value.tracks.isEmpty())
            advanceTimeBy(550)
            runCurrent()
            assertEquals(listOf("awal", "lama", "baru"), engine.requested)
            assertEquals(listOf("baru"), viewModel.results.value.tracks.map { it.title })
            advanceTimeBy(1_000)
            assertEquals(listOf("baru"), viewModel.results.value.tracks.map { it.title })
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun filteredSearchStartsOnlyOneProviderAndReusesCompletedSections() = runTest {
        val engine = FakeEngine()
        val controller = SearchController(engine, this, {})
        controller.changeQuery("A")
        controller.changeQuery("AB")
        controller.selectSearchTab(SearchTab.SONGS)
        advanceTimeBy(600)
        assertEquals(listOf("AB"), engine.requested)
        assertEquals(0, engine.artistCalls + engine.albumCalls)
        // Switching to ALL does not fan out artists/albums eagerly
        controller.selectSearchTab(SearchTab.ALL)
        runCurrent()
        assertEquals(0, engine.artistCalls)
        assertEquals(0, engine.albumCalls)
        // Lazily loads ARTISTS only when user opens Artists tab
        controller.selectSearchTab(SearchTab.ARTISTS)
        runCurrent()
        assertEquals(1, engine.artistCalls)
        assertEquals(0, engine.albumCalls)
        // Lazily loads ALBUMS only when user opens Albums tab
        controller.selectSearchTab(SearchTab.ALBUMS)
        runCurrent()
        assertEquals(1, engine.artistCalls)
        assertEquals(1, engine.albumCalls)
        // Re-visiting tabs and re-typing cached query hits RAM cache with 0 network calls
        controller.selectSearchTab(SearchTab.ALL)
        controller.changeQuery("")
        controller.changeQuery("AB")
        advanceTimeBy(600)
        runCurrent()
        assertEquals(1, engine.requested.size)
        assertEquals(1, engine.artistCalls)
        assertEquals(1, engine.albumCalls)
        assertTrue(!controller.results.value.loading)
    }

    @Test
    fun clearingCancelsPendingSearchAndSuggestionsEvenIfOldProviderReturnsLate() = runTest {
        val engine = FakeEngine()
        val controller = SearchController(engine, this, {})
        controller.changeQuery("lama")
        advanceTimeBy(550)
        controller.submitSearch("   ")
        advanceTimeBy(1_000)
        assertTrue(controller.results.value.tracks.isEmpty())
        assertTrue(controller.searchSuggestions.value.isEmpty())
        assertTrue(!controller.results.value.loading)
        assertEquals(SearchTab.ALL, controller.searchTab.value)
        assertEquals(0, engine.albumCalls)
        assertEquals(0, engine.artistCalls)
    }

    @Test
    fun failedArtistRetryDoesNotRestartSuccessfulSongAndAlbumCalls() = runTest {
        val engine = FakeEngine().apply { artistSearchResult = Result.failure(IllegalStateException("offline")) }
        val controller = SearchController(engine, this, {})
        controller.submitSearch("rain")
        runCurrent()
        assertEquals("rain", controller.results.value.tracks.single().id)
        controller.selectSearchTab(SearchTab.ALBUMS)
        runCurrent()
        assertEquals(1, engine.albumCalls)
        controller.selectSearchTab(SearchTab.ARTISTS)
        runCurrent()
        assertTrue(controller.results.value.artistSearchFailed)
        engine.artistSearchResult = Result.success(listOf(ArtistItem("one", "Rain"), ArtistItem("one", "Rain")))
        controller.retrySearch()
        runCurrent()
        assertEquals(2, engine.artistCalls)
        assertEquals(1, engine.albumCalls)
        assertEquals(1, engine.requested.size)
        assertEquals("one", controller.results.value.artists.single().id)
        assertTrue(!controller.results.value.loading)
    }

    @Test
    fun switchingFilterStopsAnInFlightSectionWithoutWaitingForIt() = runTest {
        val engine = FakeEngine()
        val controller = SearchController(engine, this, {})
        controller.submitSearch("slow")
        runCurrent()
        assertEquals("slow", controller.results.value.tracks.single().id)
        controller.selectSearchTab(SearchTab.ARTISTS)
        runCurrent()
        assertTrue(controller.results.value.loading)
        controller.selectSearchTab(SearchTab.SONGS)
        runCurrent()
        assertTrue(engine.artistCancelled)
        assertTrue(!controller.results.value.loading)
        assertEquals("slow", controller.results.value.tracks.single().id)
    }

    @Test
    fun createsPlaylistAndTogglesLikedTrack() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]
            val track = TrackItem("id123456", "Lagu Baru", "Artis", durationMs = 2000L)
            viewModel.createPlaylist("Favoritku")
            viewModel.toggleLike(track)
            runCurrent()
            assertEquals(listOf("Favoritku"), engine.libraryState.value.playlists.map { it.title })
            assertEquals(listOf("id123456"), engine.libraryState.value.likedTracks.map { it.id })
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun contiguousLyricSelectionFlowsWithoutGapsUpToFiveLines() {
        var sel = updateContiguousLyricSelection(listOf(2, 3), 5)
        assertEquals(listOf(2, 3, 4, 5), sel)

        sel = updateContiguousLyricSelection(sel, 6)
        assertEquals(listOf(2, 3, 4, 5, 6), sel)

        // Adding a 6th consecutive line slides the 5-line window forward
        sel = updateContiguousLyricSelection(sel, 7)
        assertEquals(listOf(3, 4, 5, 6, 7), sel)

        // Tapping a distant non-adjacent line resets cleanly so no gaps exist
        sel = updateContiguousLyricSelection(sel, 15)
        assertEquals(listOf(15), sel)

        // Tapping an interior line trims downward
        sel = updateContiguousLyricSelection(listOf(4, 5, 6, 7), 5)
        assertEquals(listOf(4, 5), sel)
    }

    @Test
    fun togglesAndPersistsAodSetting() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            var persisted = true
            val viewModel = ViewModelProvider.create(
                store,
                viewModelFactory {
                    initializer {
                        PlayerViewModel(
                            engine = engine,
                            initialAodEnabled = true,
                            onPersistAodEnabled = { persisted = it }
                        )
                    }
                }
            )[PlayerViewModel::class]
            assertTrue(viewModel.aodEnabled.value)
            viewModel.setAodEnabled(false)
            assertEquals(false, viewModel.aodEnabled.value)
            assertEquals(false, persisted)
            viewModel.setAodEnabled(true)
            assertTrue(viewModel.aodEnabled.value)
            assertTrue(persisted)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun folderKeepsPlaylistSnapshotButUsesLatestUncachedAlbumAndArtist() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val albumStarted = CompletableDeferred<Unit>()
            val releaseAlbum = CompletableDeferred<Unit>()
            fun library(version: String) = LibraryState(
                playlists = listOf(PlaylistItem(id = "playlist", title = "Playlist", tracks = listOf(
                    TrackItem("playlist-$version", "Playlist song", "Playlist artist", durationMs = 60_000)
                ))),
                savedAlbums = listOf(AlbumItem("later-album", "$version album", "$version artist")),
                likedArtists = listOf(ArtistItem("later-artist", "$version liked artist"))
            )
            val engine = FakeEngine().apply {
                libraryState.value = library("old")
                albumTracks = { album ->
                    if (album.id == "first-album") {
                        albumStarted.complete(Unit)
                        releaseAlbum.await()
                    }
                    Result.success(listOf(
                        TrackItem(album.id, "Track", album.artist, album = album.title, durationMs = 60_000)
                    ))
                }
                artistProfile = { artist ->
                    Result.success(ArtistProfile(artist, popularTracks = listOf(
                        TrackItem(artist.id, "Artist track", artist.name, durationMs = 60_000)
                    )))
                }
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]
            viewModel.playFolderSequential(LibraryFolder("folder", "Folder", listOf(
                FolderEntryRef(FolderEntryType.ALBUM, "first-album"),
                FolderEntryRef(FolderEntryType.PLAYLIST, "playlist"),
                FolderEntryRef(FolderEntryType.ALBUM, "later-album"),
                FolderEntryRef(FolderEntryType.ARTIST, "later-artist")
            )))
            runCurrent()
            assertTrue(albumStarted.isCompleted)
            assertTrue(engine.playedQueue.isEmpty())
            engine.libraryState.value = library("new")
            releaseAlbum.complete(Unit)
            runCurrent()
            val queue = engine.playedQueue
            assertEquals(listOf("first-album", "playlist-old", "later-album", "later-artist"), queue.map { it.id })
            assertEquals("new album", queue[2].album)
            assertEquals("new artist", queue[2].artist)
            assertEquals("new liked artist", queue[3].artist)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    private class FakeEngine : YonsoundEngine {
        var playedQueue = emptyList<TrackItem>()
        var playedContext: PlaybackContextType? = null
        var selectedRow: Pair<Int, String>? = null
        val rowActions = mutableListOf<String>()
        override fun playQueueItem(occurrenceId: String) { rowActions += "play $occurrenceId" }
        override fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) {
            rowActions += "move $occurrenceId $targetOccurrenceId"
        }
        override fun removeFromQueue(occurrenceId: String) { rowActions += "remove $occurrenceId" }
        override fun restoreQueueItem(occurrenceId: String) { rowActions += "undo $occurrenceId" }
        var addedBatch = emptyList<TrackItem>()
        var albumTracks: (suspend (AlbumItem) -> Result<List<TrackItem>>)? = null
        var artistProfile: (suspend (ArtistItem) -> Result<ArtistProfile>)? = null
        val requested = mutableListOf<String>()
        val movedPairs = mutableListOf<Pair<Int, Int>>()
        val playNextTracks = mutableListOf<TrackItem>()
        var artistSearchResult: Result<List<ArtistItem>> = Result.success(emptyList())
        var artistTracksResult: Result<List<TrackItem>> = Result.success(emptyList())
        var artistProfileResult: Result<ArtistProfile>? = null
        var discoverFeedResult: Result<DiscoverFeed> = Result.success(DiscoverFeed())
        override val flags = MutableStateFlow(EngineFlags())
        override val playbackState = MutableStateFlow(PlaybackState())
        override val libraryState = MutableStateFlow(LibraryState())
        override val authState = MutableStateFlow(AuthState())
        override val listeningHistory = MutableStateFlow<List<ListeningEvent>>(emptyList())
        override val events = MutableSharedFlow<EngineEvent>()

        var artistCalls = 0
        var albumCalls = 0
        var artistCancelled = false
        var availableRoutes: List<StreamRouteOption> = emptyList()
        var probedRoutes: List<StreamRouteOption> = emptyList()
        var probeCount = 0
        var resetRoutesCount = 0
        val selectedRoutes = mutableListOf<String>()
        var lastAudioCacheLimitBytes: Long? = null
        var cacheStats = AudioCacheStats()
        var clearEngineCachesCount = 0
        var sabrFallbackEnabled: Boolean = false
        var lastYouTubeClientConfig: YouTubeClientConfig? = null
        val completedVerificationVisitors = mutableListOf<String?>()

        override fun getAvailableStreamRoutes(trackId: String?): List<StreamRouteOption> = availableRoutes
        override suspend fun probeAndRefreshStreamRoutes(trackId: String?): List<StreamRouteOption> {
            probeCount++
            if (probedRoutes.isNotEmpty()) availableRoutes = probedRoutes
            return availableRoutes
        }
        override fun selectStreamRoute(clientId: String) {
            selectedRoutes += clientId
        }
        override fun resetStreamingRoutes() {
            resetRoutesCount++
        }
        override fun setYouTubeClientConfig(config: YouTubeClientConfig) {
            lastYouTubeClientConfig = config
        }
        override fun setSabrFallbackEnabled(enabled: Boolean) {
            sabrFallbackEnabled = enabled
        }
        override fun onVerificationConsentCompleted(poToken: PoTokenResult?, visitorData: String?) {
            completedVerificationVisitors += visitorData
        }
        override fun setAudioCacheLimitBytes(maxBytes: Long) {
            lastAudioCacheLimitBytes = maxBytes
        }
        override fun getEngineCacheStats(): AudioCacheStats = cacheStats
        override suspend fun clearEngineCaches() {
            clearEngineCachesCount++
            cacheStats = AudioCacheStats()
        }

        override suspend fun searchArtists(query: String, limit: Int): Result<List<ArtistItem>> {
            artistCalls++
            if (query == "slow") {
                try { delay(1_000) } finally { artistCancelled = true }
            }
            return artistSearchResult
        }

        override suspend fun searchAlbums(query: String, limit: Int): Result<List<AlbumItem>> {
            albumCalls++
            return Result.success(emptyList())
        }

        override suspend fun getSearchSuggestions(query: String): Result<List<String>> {
            if (query == "lama") withContext(NonCancellable) { delay(600) }
            return Result.success(listOf(query + " song"))
        }

        override suspend fun getArtistTracks(artist: ArtistItem, limit: Int): Result<List<TrackItem>> = artistTracksResult

        override suspend fun getArtistProfile(artist: ArtistItem, limit: Int): Result<ArtistProfile> =
            artistProfile?.invoke(artist) ?: artistProfileResult ?: super.getArtistProfile(artist, limit)

        override suspend fun getAlbumTracks(album: AlbumItem, limit: Int): Result<List<TrackItem>> =
            albumTracks?.invoke(album) ?: super.getAlbumTracks(album, limit)

        override suspend fun getDiscoverFeed(forceRefresh: Boolean): Result<DiscoverFeed> = discoverFeedResult

        override fun moveQueueItem(fromIndex: Int, toIndex: Int) {
            movedPairs += fromIndex to toIndex
        }

        override fun playNextInQueue(track: TrackItem) {
            playNextTracks += track
        }

        override suspend fun searchTracks(query: String, limit: Int): Result<List<TrackItem>> {
            requested += query
            if (query == "lama") withContext(NonCancellable) { delay(650) }
            return Result.success(listOf(TrackItem(query, query, "Artis", durationMs = 1000L)))
        }

        override suspend fun createPlaylist(title: String): Result<PlaylistItem> {
            val item = PlaylistItem(id = "pl_1", title = title)
            libraryState.value = libraryState.value.copy(playlists = libraryState.value.playlists + item)
            return Result.success(item)
        }

        override suspend fun toggleLike(track: TrackItem): Boolean {
            val current = libraryState.value.likedTracks
            val exists = current.any { it.id == track.id }
            libraryState.value = libraryState.value.copy(
                likedTracks = if (exists) current.filterNot { it.id == track.id } else current + track
            )
            return !exists
        }

        override suspend fun initialize() = Unit
        override suspend fun getRelatedTracks(trackId: String, limit: Int) = Result.success(emptyList<TrackItem>())
        override suspend fun playTrack(
            track: TrackItem,
            queue: List<TrackItem>,
            contextType: PlaybackContextType,
            contextTitle: String?
        ) {
            playedQueue = queue
            playedContext = contextType
        }
        override fun playQueueItem(index: Int, expectedTrackId: String) {
            selectedRow = index to expectedTrackId
        }
        override fun addTracksToQueue(tracks: List<TrackItem>) {
            addedBatch = tracks
        }
        override suspend fun playQueue(
            queue: List<TrackItem>,
            startIndex: Int,
            contextType: PlaybackContextType,
            contextTitle: String?
        ) {
            playedQueue = queue
        }
        override fun pause() = Unit
        override fun resume() = Unit
        override fun stop() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun skipNext() = Unit
        override fun skipPrevious() = Unit
        override fun addToQueue(track: TrackItem) = Unit
        override fun removeFromQueue(index: Int) = Unit
        override fun clearQueue() = Unit
        override fun setShuffle(enabled: Boolean) = Unit
        override fun setRepeatMode(mode: RepeatMode) = Unit
        override fun setAudioQuality(quality: AudioQuality) = Unit
        override fun setSkipSilence(enabled: Boolean) = Unit
        override fun setSleepTimer(durationMinutes: Int?) = Unit
        override suspend fun renamePlaylist(playlistId: String, newTitle: String) = Result.success(Unit)
        override suspend fun deletePlaylist(playlistId: String) = Result.success(Unit)
        override suspend fun addTrackToPlaylist(playlistId: String, track: TrackItem) = Result.success(Unit)
        override suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) = Result.success(Unit)
        override suspend fun importPublicPlaylist(urlOrId: String) = Result.failure<PlaylistItem>(UnsupportedOperationException())
        override suspend fun saveYtMusicSession(cookieHeader: String, visitorData: String?) = Result.success(AuthState(isSignedIn = true))
        override suspend fun syncYtMusicLibrary() = Result.success(0)
        override suspend fun signOutYtMusic() = Unit
        override fun getRewindSummary(period: RewindPeriod) = RewindSummary(period = period)
        override fun release() = Unit
    }

    @Test
    fun parseReleaseChangelogStripsMetadataChecksumsAndFormatsBullets() {
        val raw = """
            <!-- yonsound-min-version-code: 18 -->
            ### Apa yang Baru di v0.4.0
            - Tampilan **Liquid Glass** dengan animasi tekan
            * Piringan vinyl dengan kilau cahaya berputar
            - Perbaikan sinkronisasi `LRCLIB`

            ### SHA-256 Checksums
            ```
            abc123 Yonsound-v0.4.0.apk
            ```
        """.trimIndent()

        val parsed = parseReleaseChangelog(raw)
        assertEquals(
            "Apa yang Baru di v0.4.0\n" +
                "• Tampilan Liquid Glass dengan animasi tekan\n" +
                "• Piringan vinyl dengan kilau cahaya berputar\n" +
                "• Perbaikan sinkronisasi LRCLIB",
            parsed
        )
        assertNull(parseReleaseChangelog("<!-- yonsound-min-version-code: 18 -->"))
    }

    @Test
    fun parseRequiredUpdateExtractsChangelogAndRespectsMinimumVersion() {
        val assets = listOf(
            ReleaseAssetMeta(
                name = "Yonsound-v0.4.0.apk",
                state = "uploaded",
                size = 12_345_678L,
                digest = "sha256:" + "a".repeat(64)
            )
        )
        val body = "<!-- yonsound-min-version-code: 18 -->\n### Perubahan\n- Fitur Rekap Musik baru"

        val required = parseRequiredUpdateFromFields(
            tagName = "v0.4.0",
            body = body,
            draft = false,
            prerelease = false,
            assets = assets,
            installedVersionCode = 17
        )
        assertEquals("v0.4.0", required?.tag)
        assertEquals(18, required?.minimumVersionCode)
        assertEquals("Perubahan\n• Fitur Rekap Musik baru", required?.releaseNotes)
        assertEquals("a".repeat(64), required?.apkSha256)
        assertNull(
            parseRequiredUpdateFromFields(
                tagName = "v0.4.0",
                body = body,
                draft = false,
                prerelease = false,
                assets = assets,
                installedVersionCode = 18
            )
        )
        val richBody = """
            <!-- yonsound-min-version-code: 32 -->
            ### Fitur Baru
            - Simpan radio ke playlist
            ### Perbaikan
            - Dukungan lagu Made for Kids
            ### Unduhan
            - Android — Yonsound-v1.0.2.apk
            Full Changelog: https://github.com/arisynn/yonsound/compare/v1.0.1...v1.0.2
            ### SHA-256
            abc123
        """.trimIndent()
        val sections = parseReleaseSections(richBody)
        assertEquals(2, sections.size)
        assertEquals("Fitur Baru", sections[0].title)
        assertEquals(listOf("Simpan radio ke playlist"), sections[0].items)
        assertEquals("Perbaikan", sections[1].title)
        assertEquals(listOf("Dukungan lagu Made for Kids"), sections[1].items)
    }

    @Test
    fun buildExploreArtistsPrioritizesRewindThenRecentAndHomeTasteDeduplicated() {
        val rewindArtists = listOf(
            RewindArtistStat(artist = "Kunto Aji", playCount = 14, totalListenedMs = 3_000_000L, thumbnailUrl = "https://img/kunto.jpg"),
            RewindArtistStat(artist = "Unknown Artist", playCount = 5, totalListenedMs = 500_000L)
        )
        val recent = listOf(
            TrackItem("t1", "Rehat", "kunto aji", durationMs = 200_000L, thumbnailUrl = "https://img/rehat.jpg"),
            TrackItem("t2", "Coffee", "beabadoobee", durationMs = 180_000L, thumbnailUrl = "https://img/coffee.jpg")
        )
        val homeRecs = HomeRecommendations(
            forYouTracks = listOf(
                TrackItem("t3", "Secukupnya", "Hindia", durationMs = 210_000L, thumbnailUrl = "https://img/hindia.jpg"),
                TrackItem("t4", "Lantas", "Juicy Luicy", durationMs = 220_000L, thumbnailUrl = "https://img/juicy.jpg")
            ),
            mixes = listOf(
                com.yonsound.engine.api.SmartMix(
                    id = "m1",
                    title = "Mix",
                    subtitle = "",
                    mood = RadioMood.MATCH,
                    tracks = listOf(TrackItem("t5", "Perayaan Mati Rasa", "Nadin Amizah", durationMs = 230_000L, thumbnailUrl = "https://img/nadin.jpg"))
                )
            ),
            isPersonalized = true
        )

        val artists = buildExploreArtists(rewindArtists, recent, homeRecs, limit = 10)
        assertEquals(listOf("Kunto Aji", "beabadoobee", "Hindia", "Juicy Luicy", "Nadin Amizah"), artists.map { it.name })
        assertEquals(listOf(true, true, false, false, false), artists.map { it.fromHistory })
        assertEquals("https://img/kunto.jpg", artists.first().thumbnailUrl)
        assertTrue(artistCreditMatches("Hindia, Feast", "hindia"))
        assertTrue(!artistCreditMatches("Hindiani", "hindia"))
    }

    @Test
    fun openArtistByNameResolvesExactMatchCachesAndDoesNotTriggerWrongArtist() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeEngine().apply {
                artistSearchResult = Result.success(
                    listOf(
                        ArtistItem("UC_WRONG", "Kunto Aji Cover", null),
                        ArtistItem("UC_KUNTO", "Kunto Aji", "https://img/kunto.jpg")
                    )
                )
                artistTracksResult = Result.success(listOf(TrackItem("tr1", "Rehat", "Kunto Aji", durationMs = 200_000L)))
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]

            viewModel.openArtistByName("Kunto Aji")
            runCurrent()
            val resolved = viewModel.artistCatalog.value
            assertEquals("UC_KUNTO", resolved?.artist?.id)
            assertEquals(listOf("Rehat"), resolved?.tracks?.map { it.title })
            assertEquals(false, resolved?.loading)

            // Reopening returns immediately from cache with loading == false
            viewModel.closeArtist()
            viewModel.openArtistByName("Kunto Aji")
            val cachedState = viewModel.artistCatalog.value
            assertEquals(false, cachedState?.loading)
            assertEquals("UC_KUNTO", cachedState?.artist?.id)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun filtersInvalidArtistCreditsAndExtractsCleanPrimaryArtistName() {
        assertEquals("Hindia", extractPrimaryArtistName("Hindia - Topic"))
        assertEquals("Nadin Amizah", extractPrimaryArtistName("Nadin Amizah feat. Sal Priadi"))
        assertEquals("Feast", extractPrimaryArtistName("Feast, Hindia"))
        assertNull(extractPrimaryArtistName("Unknown Artist"))
        assertNull(extractPrimaryArtistName("YouTube Music"))
        assertNull(extractPrimaryArtistName("Various Artists"))
        assertNull(extractPrimaryArtistName("   "))
    }

    @Test
    fun opensFullArtistProfileBridgesQueueMovePlayNextAndDiscoverFeed() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val album = AlbumItem("MPREb_1", "Mantra Mantra", "Kunto Aji", "2018")
            val track = TrackItem("tr1", "Rehat", "Kunto Aji", durationMs = 200_000L)
            val artist = ArtistItem("UC_KUNTO", "Kunto Aji", "https://img/kunto.jpg")
            val engine = FakeEngine().apply {
                artistProfileResult = Result.success(
                    ArtistProfile(
                        artist = artist,
                        bannerUrl = "https://img/banner.jpg",
                        monthlyListeners = "4,1 jt pendengar bulanan",
                        latestRelease = album,
                        popularTracks = listOf(track),
                        albums = listOf(album)
                    )
                )
                discoverFeedResult = Result.success(
                    DiscoverFeed(
                        hotArtists = listOf(artist),
                        hotSongs = listOf(track),
                        hotAlbums = listOf(album)
                    )
                )
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]

            runCurrent()
            // Discover feed is lazily deferred until the user opens Search/Explore
            assertTrue(viewModel.discoverFeed.value.hotArtists.isEmpty())
            assertTrue(viewModel.discoverFeed.value.hotSongs.isEmpty())

            viewModel.ensureDiscoverLoaded()
            runCurrent()
            assertEquals(listOf("Kunto Aji"), viewModel.discoverFeed.value.hotArtists.map { it.name })
            assertEquals(listOf("Rehat"), viewModel.discoverFeed.value.hotSongs.map { it.title })

            viewModel.openArtist(artist)
            runCurrent()
            val profile = viewModel.artistCatalog.value
            assertEquals("4,1 jt pendengar bulanan", profile?.monthlyListeners)
            assertEquals("MPREb_1", profile?.latestRelease?.id)
            assertEquals(1, profile?.albums?.size)

            viewModel.moveQueueItem(3, 1)
            viewModel.playNextInQueue(track)
            assertEquals(listOf(3 to 1), engine.movedPairs)
            assertEquals(listOf(track), engine.playNextTracks)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun fontPreferenceDefaultsToYonsoundAndSwitchesToSystem() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        var persisted: FontPreference? = null
        try {
            val engine = FakeEngine()
            val viewModel = ViewModelProvider.create(
                store,
                viewModelFactory {
                    initializer {
                        PlayerViewModel(
                            engine = engine,
                            onPersistFontPreference = { persisted = it }
                        )
                    }
                }
            )[PlayerViewModel::class]

            assertEquals(FontPreference.YONSOUND, viewModel.fontPreference.value)
            assertEquals(YonsoundSansFontFamily, yonsoundTypographyFor(FontPreference.YONSOUND).bodyMedium.fontFamily)
            assertEquals(androidx.compose.ui.text.font.FontFamily.Default, yonsoundTypographyFor(FontPreference.SYSTEM).bodyMedium.fontFamily)

            viewModel.setFontPreference(FontPreference.SYSTEM)
            assertEquals(FontPreference.SYSTEM, viewModel.fontPreference.value)
            assertEquals(FontPreference.SYSTEM, persisted)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun brandedStreamLabelsMapAllV120RoutesCleanly() {
        val cases = listOf(
            "VISIONOS" to "YonSound OS",
            "IOS_PRODUCER" to "YonSound Studio",
            "TV_SAMSUNG" to "YonSound TV",
            "TV_AUTH" to "YonSound TV (Akun)",
            "WEB_REMIX_AUTH" to "YonSound Music (Akun)",
            "ANDROID_KIDS" to "YonSound Kids",
            "IOS_KIDS" to "YonSound Kids iOS",
            "WEB_EMBEDDED" to "YonSound Embed",
            "MWEB" to "YonSound Mobile",
            "LOCAL" to "YonSound Lokal",
            "LOCAL_FALLBACK" to "YonSound Lokal",
            "OFFLINE_DOWNLOAD" to "YonSound Offline",
            "SECONDARY_PIPED" to "YonSound Cadangan",
            "SABR" to "YonSound SABR",
            "SABR_IOS" to "YonSound SABR",
            "SABR_MWEB" to "YonSound SABR",
            "SABR_TVHTML5" to "YonSound SABR"
        )
        for ((raw, expected) in cases) {
            assertEquals("Settings label mismatch for $raw", expected, formatSettingsStreamLabel(raw))
            assertEquals("TrackInfo label mismatch for $raw", expected, formatTrackInfoStreamLabel(raw, isLocal = false))
            assertEquals("Diagnostic label mismatch for $raw", expected, brandStreamRouteName(raw))
        }
    }

    @Test
    fun routePickerLoadsProbesSelectsAndRealRefreshesRoutes() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val initial = listOf(
                StreamRouteOption("VISIONOS", "YonSound OS", StreamRouteStatus.HEALTHY, isActive = true),
                StreamRouteOption("IOS_PRODUCER", "YonSound Studio", StreamRouteStatus.RECOVERING)
            )
            val refreshed = listOf(
                StreamRouteOption("VISIONOS", "YonSound OS", StreamRouteStatus.HEALTHY, isActive = true, latencyMs = 110L),
                StreamRouteOption("IOS_PRODUCER", "YonSound Studio", StreamRouteStatus.HEALTHY, latencyMs = 145L),
                StreamRouteOption("TV_AUTH", "YonSound TV (Akun)", StreamRouteStatus.RECOVERING, requiresAuth = true, isAuthAvailable = false)
            )
            val engine = FakeEngine().apply {
                availableRoutes = initial
                probedRoutes = refreshed
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine) } }
            )[PlayerViewModel::class]

            viewModel.loadStreamRoutes(forceProbe = false)
            runCurrent()
            assertEquals(1, engine.probeCount)
            assertEquals(3, viewModel.streamRouteOptions.value.size)

            // Calling again within freshness window does not re-probe
            viewModel.loadStreamRoutes(forceProbe = false)
            runCurrent()
            assertEquals(1, engine.probeCount)

            // Manual selection delegates to engine
            viewModel.selectStreamRoute("IOS_PRODUCER")
            assertEquals(listOf("IOS_PRODUCER"), engine.selectedRoutes)

            // Reset routes triggers real live probe
            viewModel.resetStreamingRoutes()
            runCurrent()
            assertEquals(1, engine.resetRoutesCount)
            assertEquals(2, engine.probeCount)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun safeCacheClearUsesEngineApisAndPreservesAudioStreamAndCipherDirs() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val store = ViewModelStore()
        val tempCacheDir = createTempDirectory(prefix = "yonsound_cache_test_").toFile()
        try {
            val audioFile = File(tempCacheDir, "audio_stream/cached_content_index.exi").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(4096))
            }
            val cipherFile = File(tempCacheDir, "player-cipher/base.js").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2048))
            }
            val coilArtFile = File(tempCacheDir, "coil_art/thumb.0").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(3072))
            }
            val widgetArtFile = File(tempCacheDir, "widget_art/art1.png").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(1024))
            }
            val engine = FakeEngine().apply {
                cacheStats = AudioCacheStats(audioCacheBytes = 8192L, httpCacheBytes = 512L)
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine, ioDispatcher = testDispatcher) } }
            )[PlayerViewModel::class]

            viewModel.setAudioCacheLimitMb(300)
            runCurrent()
            assertEquals(300L * 1024L * 1024L, engine.lastAudioCacheLimitBytes)

            viewModel.refreshCacheSize(tempCacheDir)
            runCurrent()
            assertEquals(8192L, viewModel.cacheBreakdown.value.audioBytes)
            assertEquals(4096L, viewModel.cacheBreakdown.value.artworkBytes)
            assertEquals(512L, viewModel.cacheBreakdown.value.otherBytes)

            var imageClearCalled = false
            viewModel.clearTemporaryCache(tempCacheDir) {
                imageClearCalled = true
                coilArtFile.delete()
            }
            runCurrent()
            assertEquals(1, engine.clearEngineCachesCount)
            assertTrue(imageClearCalled)
            assertFalse(widgetArtFile.exists())
            assertFalse(coilArtFile.exists())
            // Critical anti-crash invariant: audio_stream/ and player-cipher/ are NEVER raw-deleted
            assertTrue(audioFile.exists())
            assertTrue(cipherFile.exists())
        } finally {
            tempCacheDir.deleteRecursively()
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sanitizedWebViewUserAgentStripsMarkersAndPreservesRealDeviceModel() {
        val samsungUa =
            "Mozilla/5.0 (Linux; Android 15; SM-S928B Build/AP3A.240905.015; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"
        val sanitized = buildSanitizedDeviceWebViewUserAgent(samsungUa)
        assertTrue(sanitized.contains("Android 15"))
        assertTrue(sanitized.contains("SM-S928B"))
        assertTrue(sanitized.contains("Chrome/131.0.6778.135"))
        assertFalse(sanitized.contains("; wv"))
        assertFalse(sanitized.contains("Version/4.0"))
        assertFalse(sanitized.contains("Pixel 8"))
    }

    @Test
    fun authWebViewAllowlistPermitsGoogleYouTubeHttpsAndBlocksUnsafeSchemesAndHosts() {
        assertTrue(isAllowedAuthWebViewUrl("https://accounts.google.com/ServiceLogin?service=youtube"))
        assertTrue(isAllowedAuthWebViewUrl("https://music.youtube.com/"))
        assertTrue(isAllowedAuthWebViewUrl("https://www.youtube.com/signin"))
        assertTrue(isAllowedAuthWebViewUrl("https://ssl.gstatic.com/accounts/ui/logo.png"))
        assertTrue(isAllowedAuthWebViewUrl("https://www.googleapis.com/oauth2/v3/certs"))
        assertTrue(isAllowedAuthWebViewUrl("https://lh3.googleusercontent.com/a/photo"))

        assertFalse(isAllowedAuthWebViewUrl("http://accounts.google.com/ServiceLogin"))
        assertFalse(isAllowedAuthWebViewUrl("file:///etc/passwd"))
        assertFalse(isAllowedAuthWebViewUrl("content://com.yonsound.app.updates/file.apk"))
        assertFalse(isAllowedAuthWebViewUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(isAllowedAuthWebViewUrl("javascript:alert(1)"))
        assertFalse(isAllowedAuthWebViewUrl("https://evil.example.com/phish"))
        assertFalse(isAllowedAuthWebViewUrl("https://evilgoogle.com/login"))
        assertFalse(isAllowedAuthWebViewUrl("https://accounts.google.com@evil.example.com/"))
        assertFalse(isAllowedAuthWebViewUrl(""))
        assertFalse(isAllowedAuthWebViewUrl(null))
    }

    @Test
    fun routePickerOptimisticallySelectsAndReactivelySyncsWhenLastSuccessfulClientUpdates() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val store = ViewModelStore()
        try {
            val engine = FakeEngine().apply {
                availableRoutes = listOf(
                    StreamRouteOption("VISIONOS", "YonSound OS", StreamRouteStatus.HEALTHY, isActive = true),
                    StreamRouteOption("IOS_PRODUCER", "YonSound Studio", StreamRouteStatus.HEALTHY, isActive = false),
                    StreamRouteOption("SABR_IOS", "YonSound SABR", StreamRouteStatus.HEALTHY, isActive = false)
                )
            }
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine, ioDispatcher = testDispatcher) } }
            )[PlayerViewModel::class]

            viewModel.loadStreamRoutes(forceProbe = false)
            runCurrent()
            assertEquals("VISIONOS", viewModel.streamRouteOptions.value.first { it.isActive }.clientId)

            // Optimistic update reflects chosen route immediately even before async engine reload finishes
            viewModel.selectStreamRoute("IOS_PRODUCER")
            assertEquals("IOS_PRODUCER", viewModel.streamRouteOptions.value.first { it.isActive }.clientId)

            // When engine finishes opening a different winning client (e.g. SABR_IOS), UI reactively reconciles
            engine.availableRoutes = listOf(
                StreamRouteOption("VISIONOS", "YonSound OS", StreamRouteStatus.RECOVERING, isActive = false),
                StreamRouteOption("IOS_PRODUCER", "YonSound Studio", StreamRouteStatus.HEALTHY, isActive = false),
                StreamRouteOption("SABR_IOS", "YonSound SABR", StreamRouteStatus.HEALTHY, isActive = true)
            )
            engine.flags.value = engine.flags.value.copy(
                routeHealth = RouteHealth(lastSuccessfulClient = "SABR_IOS")
            )
            runCurrent()
            assertEquals("SABR_IOS", viewModel.streamRouteOptions.value.first { it.isActive }.clientId)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sabrFallbackDefaultsToFalseAndPropagatesToEngineOnToggle() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine, ioDispatcher = testDispatcher) } }
            )[PlayerViewModel::class]
            runCurrent()

            assertFalse(StreamingSettings().enableSabrFallback)
            assertFalse(viewModel.streamingSettings.value.enableSabrFallback)
            assertFalse(engine.sabrFallbackEnabled)

            viewModel.updateStreamingSettings(viewModel.streamingSettings.value.copy(enableSabrFallback = true))
            runCurrent()

            assertTrue(viewModel.streamingSettings.value.enableSabrFallback)
            assertTrue(engine.sabrFallbackEnabled)
            assertEquals(true, engine.lastYouTubeClientConfig?.enableSabrFallback)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun verificationConsentFlowHandlesForegroundBackgroundAndCompletion() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val store = ViewModelStore()
        try {
            val engine = FakeEngine()
            val viewModel = ViewModelProvider.create(
                store, viewModelFactory { initializer { PlayerViewModel(engine, ioDispatcher = testDispatcher) } }
            )[PlayerViewModel::class]
            runCurrent()

            // Foreground event shows consent dialog without emitting background notification
            viewModel.setAppInForeground(true)
            engine.events.emit(
                EngineEvent.VerificationConsentRequired(
                    trackId = "vid123",
                    trackTitle = "Test Track",
                    reason = "PO_TOKEN_REQUIRED"
                )
            )
            runCurrent()
            assertEquals("vid123", viewModel.verificationConsentRequest.value?.trackId)
            assertFalse(viewModel.showVerificationWebView.value)

            // Accepting opens visible verification WebView modal
            viewModel.acceptVerificationConsent()
            assertNull(viewModel.verificationConsentRequest.value)
            assertTrue(viewModel.showVerificationWebView.value)

            // Completing passes visitorData back to engine and closes modal
            viewModel.completeVerificationConsent("Cgtsb2NhbF92aXNpdG9y")
            assertFalse(viewModel.showVerificationWebView.value)
            assertEquals(listOf("Cgtsb2NhbF92aXNpdG9y"), engine.completedVerificationVisitors)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun openSourceLicensesListContainsAllNineAndroidComponents() {
        assertEquals(9, ANDROID_OPEN_SOURCE_LICENSES.size)
        val names = ANDROID_OPEN_SOURCE_LICENSES.map { it.name }
        assertTrue(names.any { it.contains("YonSound") && it.contains("yonsound-engine") })
        assertTrue(names.any { it.contains("YonSound Sans") })
        assertTrue(names.any { it.contains("Mozilla Rhino 1.8.1") })
        assertTrue(names.any { it.contains("Jetpack Compose") })
        assertTrue(names.any { it.contains("Media3 1.5.1") })
        assertTrue(names.any { it.contains("Coil 2.7.0") })
        assertTrue(names.any { it.contains("Coroutines 1.9.0") })
        assertTrue(names.any { it.contains("OkHttp 4.12.0") })
        assertTrue(names.any { it.contains("desugar_jdk_libs_nio") })
    }
}
