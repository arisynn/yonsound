package com.yonsound.engine.api

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Public headless facade for the Yonsound audio streaming engine.
 * A separate UI layer only needs to observe [flags], [playbackState], [libraryState],
 * [authState], and [events], and invoke playback/catalog/library commands on this interface.
 */
interface YonsoundEngine {
    val flags: StateFlow<EngineFlags>
    val playbackState: StateFlow<PlaybackState>
    val libraryState: StateFlow<LibraryState>
    val listeningHistory: StateFlow<List<ListeningEvent>> get() = emptyListeningHistory
    val searchHistory: StateFlow<List<String>> get() = emptySearchHistory
    val localAudioState: StateFlow<LocalAudioState> get() = emptyLocalAudioState
    val offlineDownloads: StateFlow<OfflineDownloadState> get() = emptyOfflineDownloadState
    val authState: StateFlow<AuthState>
    val events: SharedFlow<EngineEvent>
    val lastPlaybackDiagnostic: StateFlow<PlaybackDiagnosticInfo?> get() = emptyPlaybackDiagnostic

    suspend fun initialize()

    suspend fun searchTracks(query: String, limit: Int = 40): Result<List<TrackItem>>
    suspend fun searchArtists(query: String, limit: Int = 16): Result<List<ArtistItem>> =
        Result.success(emptyList())
    suspend fun searchAlbums(query: String, limit: Int = 16): Result<List<AlbumItem>> =
        Result.success(emptyList())
    suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        Result.success(emptyList())
    suspend fun getSearchTopResult(query: String): Result<SearchTopResult?> =
        Result.success(null)
    fun recordSearchQuery(query: String) = Unit
    fun removeSearchHistoryItem(query: String) = Unit
    fun clearSearchHistory() = Unit
    fun searchLocalLibrary(query: String, limit: Int = 12): List<TrackItem> = emptyList()
    suspend fun getArtistTracks(artist: ArtistItem, limit: Int = 100): Result<List<TrackItem>> =
        Result.success(emptyList())
    suspend fun getArtistProfile(artist: ArtistItem, limit: Int = 50): Result<ArtistProfile> =
        getArtistTracks(artist, limit).map { tracks ->
            ArtistProfile(artist = artist, popularTracks = tracks)
        }
    suspend fun getAlbumTracks(album: AlbumItem, limit: Int = 100): Result<List<TrackItem>> =
        Result.success(emptyList())
    suspend fun getDiscoverFeed(forceRefresh: Boolean = false): Result<DiscoverFeed> =
        Result.success(DiscoverFeed())
    suspend fun getRegionChart(regionCode: String, forceRefresh: Boolean = false): Result<ChartPlaylist> =
        Result.success(ChartPlaylist(id = "chart_$regionCode", regionCode = regionCode, title = regionCode))
    fun getChartCatalog(): List<ChartCatalogEntry> = emptyList()
    suspend fun getChartById(chartId: String, forceRefresh: Boolean = false): Result<ChartPlaylist> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun getRelatedTracks(trackId: String, limit: Int = 20): Result<List<TrackItem>>

    suspend fun playTrack(
        track: TrackItem,
        queue: List<TrackItem> = listOf(track),
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = null
    )
    suspend fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = null
    )
    suspend fun playArtistQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        artistName: String? = null
    ) = playQueue(queue, startIndex, PlaybackContextType.ARTIST, artistName)
    suspend fun playPlaylistQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        playlistTitle: String? = null,
        contextType: PlaybackContextType = PlaybackContextType.PLAYLIST
    ) = playQueue(queue, startIndex, contextType, playlistTitle)
    suspend fun playRewindSoundtrack(track: TrackItem, sessionId: String) = playTrack(track)
    fun stopRewindSoundtrack(sessionId: String) = Unit

    fun pause()
    fun resume()
    fun stop()
    fun seekTo(positionMs: Long)

    fun skipNext()
    fun skipPrevious()
    /** Seek within the existing timeline. Ignore taps whose row has since changed. */
    fun playQueueItem(index: Int, expectedTrackId: String)
    fun addToQueue(track: TrackItem)
    fun addTracksToQueue(tracks: List<TrackItem>) = tracks.forEach(::addToQueue)
    fun playNextInQueue(track: TrackItem) = addToQueue(track)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    fun removeFromQueue(index: Int)
    fun restoreQueueItem(track: TrackItem, originalIndex: Int) = Unit
    /** Resolve the exact occurrence against the current timeline. Stale IDs are ignored. */
    fun playQueueItem(occurrenceId: String) = Unit
    fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) = Unit
    fun removeFromQueue(occurrenceId: String) = Unit
    fun restoreQueueItem(occurrenceId: String) = Unit
    fun clearQueue()

    fun setShuffle(enabled: Boolean)
    fun setRepeatMode(mode: RepeatMode)
    fun setAudioQuality(quality: AudioQuality)
    fun setAudioQuality(quality: AudioQuality, reloadCurrentTrack: Boolean) = setAudioQuality(quality)
    /** Remove the saved audio override; never restarts the current track. */
    fun setAutomaticAudioQuality() = Unit
    fun setSkipSilence(enabled: Boolean)
    fun setNormalizeAudio(enabled: Boolean) = Unit
    fun setSleepTimer(durationMinutes: Int?)
    fun extendSleepTimer(addMinutes: Int = 5) = Unit
    fun setAutoplayEnabled(enabled: Boolean) = Unit
    fun setRadioMood(mood: RadioMood) = Unit
    fun selectQueueMoodChip(chip: QueueMoodChip) = Unit
    fun setPreferredAudioDevice(deviceId: Int?) = Unit
    fun setPlaybackSpeed(speed: Float) = Unit
    fun setSleepAtEndOfTrack(enabled: Boolean) = Unit
    fun setCrossfadeSeconds(seconds: Int) = Unit
    fun setEqPreset(preset: EqPreset) = Unit
    fun setEqBandLevel(bandIndex: Int, levelMb: Int) = Unit

    /**
     * Atur penggantian identitas saat kena verifikasi: visitor ID diganti dulu, lalu proxy sebagai
     * cadangan IP. Default-nya visitor ID stabil dan IP asli. Lagu yang sedang diputar tetap memakai
     * jalurnya agar stream tidak putus. Konfigurasi tidak disimpan engine, jadi panggil lagi saat
     * aplikasi dibuka.
     */
    fun setIdentityConfig(config: IdentityConfig) = Unit

    /**
     * Replace the process-wide YouTube client overrides for subsequent requests.
     * An empty [YouTubeClientConfig] restores the built-in values.
     */
    fun setYouTubeClientConfig(config: YouTubeClientConfig) = Unit

    /** Pass null to disable diagnostics. The logger may run on any thread and should return promptly. */
    fun setDiagnosticsLogger(logger: ((EngineDiagnostic) -> Unit)?) = Unit

    suspend fun getHomeRecommendations(forceRefresh: Boolean = false): Result<HomeRecommendations> =
        Result.success(HomeRecommendations())

    fun getRewindSummary(period: RewindPeriod): RewindSummary = RewindSummary(period = period)

    suspend fun startRadio(seed: TrackItem, mood: RadioMood = RadioMood.MATCH) = playTrack(seed)

    // Playlist & Library management
    suspend fun createPlaylist(title: String): Result<PlaylistItem>
    suspend fun renamePlaylist(playlistId: String, newTitle: String): Result<Unit>
    suspend fun deletePlaylist(playlistId: String): Result<Unit>
    suspend fun addTrackToPlaylist(playlistId: String, track: TrackItem): Result<Unit>
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String): Result<Unit>
    suspend fun togglePinPlaylist(playlistId: String): Result<Boolean> = Result.success(false)
    suspend fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int): Result<Unit> =
        Result.success(Unit)
    suspend fun reversePlaylistTracks(playlistId: String): Result<Unit> = Result.success(Unit)
    suspend fun toggleLike(track: TrackItem): Boolean
    suspend fun toggleLikeArtist(artist: ArtistItem): Boolean = false
    suspend fun toggleSaveAlbum(album: AlbumItem): Boolean = false

    // Library Folders (A.2)
    suspend fun createFolder(name: String): Result<LibraryFolder> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun renameFolder(folderId: String, newName: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun deleteFolder(folderId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun togglePinFolder(folderId: String): Result<Boolean> = Result.success(false)
    suspend fun addEntryToFolder(folderId: String, entry: FolderEntryRef): Result<Unit> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun removeEntryFromFolder(
        folderId: String,
        type: FolderEntryType,
        entryId: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun reorderFolderEntries(
        folderId: String,
        orderedEntries: List<FolderEntryRef>
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))

    // Internal Offline Downloads (A.3 — stored under filesDir/downloads/)
    fun downloadTrack(track: TrackItem) = Unit
    fun downloadTracks(tracks: List<TrackItem>) = Unit
    fun cancelDownload(trackId: String) = Unit
    fun deleteDownload(trackId: String) = Unit
    fun deleteAllDownloads() = Unit
    fun setDownloadWifiOnly(enabled: Boolean) = Unit
    fun setDownloadQuality(quality: AudioQuality) = Unit
    fun findDownloadedFile(trackId: String): OfflineDownloadEntry? =
        offlineDownloads.value.entries.firstOrNull {
            it.track.id == trackId && it.status == OfflineDownloadStatus.COMPLETED
        }

    suspend fun importPublicPlaylist(urlOrId: String): Result<PlaylistItem>
    suspend fun syncImportedPlaylist(playlistId: String): Result<PlaylistItem> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun syncAllImportedPlaylists(): Result<Int> = Result.success(0)

    // Hybrid local music & playlist file import/export/backup
    suspend fun setLocalMusicEnabled(enabled: Boolean) = Unit
    suspend fun addLocalMusicFolder(treeUri: String, displayName: String? = null): Result<Int> = Result.success(0)
    suspend fun removeLocalMusicFolder(treeUri: String): Result<Unit> = Result.success(Unit)
    suspend fun rescanLocalMusicFolders(): Result<Int> = Result.success(0)
    suspend fun importPlaylistFromText(
        name: String,
        content: String,
        extension: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Result<PlaylistImportReport> = Result.failure(UnsupportedOperationException("Not implemented"))
    fun exportPlaylistToM3u8(playlistId: String): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))
    fun exportPlaylistToTxt(playlistId: String): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))
    fun exportLibraryBackupJson(): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun restoreLibraryBackupJson(json: String): Result<LibraryRestoreReport> = Result.failure(UnsupportedOperationException("Not implemented"))

    // YouTube Music WebView Auth & Sync (no microG required)
    /** Opens the engine's own sign-in screen; the session is saved and playback retried automatically. */
    fun openYtMusicLogin() = Unit
    /** Penyegaran cookie lewat WebView tersembunyi. Mati secara default; belum diuji di perangkat. */
    fun setWebCookieRefreshEnabled(enabled: Boolean) = Unit
    suspend fun saveYtMusicSession(cookieHeader: String, visitorData: String? = null): Result<AuthState>
    suspend fun syncYtMusicLibrary(): Result<Int>
    suspend fun signOutYtMusic()

    // Observabilitas lokal (Fase 4) & pemulihan jalur streaming — tanpa cookie, visitorData, atau ID akun
    fun getEngineMetrics(): EngineMetricsSnapshot = EngineMetricsSnapshot()
    fun getStreamSourceHealth(): List<StreamSourceHealth> = emptyList()
    fun getLastPlaybackDiagnostic(): PlaybackDiagnosticInfo? = lastPlaybackDiagnostic.value
    fun refreshCurrentStream() = Unit
    fun resetStreamingRoutes() = Unit
    fun getAvailableStreamRoutes(trackId: String? = playbackState.value.currentTrack?.id): List<StreamRouteOption> =
        emptyList()
    suspend fun probeAndRefreshStreamRoutes(trackId: String? = playbackState.value.currentTrack?.id): List<StreamRouteOption> =
        getAvailableStreamRoutes(trackId)
    fun selectStreamRoute(clientId: String) = Unit
    fun setAudioCacheLimitBytes(maxBytes: Long) = Unit
    fun setSabrFallbackEnabled(enabled: Boolean) = Unit
    fun setPoTokenProvider(provider: PoTokenProvider) = Unit
    fun onVerificationConsentCompleted(poToken: PoTokenResult? = null, visitorData: String? = null) = Unit
    fun getEngineCacheStats(): AudioCacheStats = AudioCacheStats()
    suspend fun clearEngineCaches() = Unit
    fun getListeningHistorySnapshot(): List<ListeningEvent> = emptyList()
    fun restoreListeningHistory(events: List<ListeningEvent>) = Unit

    fun release()
}

private val emptyListeningHistory: StateFlow<List<ListeningEvent>> = MutableStateFlow(emptyList())
private val emptySearchHistory: StateFlow<List<String>> = MutableStateFlow(emptyList())
private val emptyLocalAudioState: StateFlow<LocalAudioState> = MutableStateFlow(LocalAudioState())
private val emptyOfflineDownloadState: StateFlow<OfflineDownloadState> = MutableStateFlow(OfflineDownloadState())
private val emptyPlaybackDiagnostic: StateFlow<PlaybackDiagnosticInfo?> = MutableStateFlow(null)
