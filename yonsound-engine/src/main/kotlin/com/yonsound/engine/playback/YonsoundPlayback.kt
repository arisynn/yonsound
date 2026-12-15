package com.yonsound.engine.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.library.ListeningSessionTracker
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.LocalAudioMetadataUtils
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.local.OfflineDownloadStore
import com.yonsound.engine.radio.YonsoundQueueAdapter
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodChip
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodMode
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodOption
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueTrack
import com.yonsound.engine.radio.YonsoundQueueAdapter.toTrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.core.withHighResolutionArtwork
import com.yonsound.queue.QueueContext
import com.yonsound.queue.QueueRecommendationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class YonsoundPlayback(
    private val appContext: Context,
    private val sourceProvider: MusicSourceProvider,
    private val library: YonsoundLibrary,
    private val scope: CoroutineScope,
    private val _flags: MutableStateFlow<EngineFlags>,
    private val _events: MutableSharedFlow<EngineEvent>,
    private val isReleased: () -> Boolean,
    private val sessionStore: PlaybackSessionStore? = null,
    private val onVerificationRequired: () -> Unit
) {
    private val _playbackState = MutableStateFlow(PlaybackState())
    val state = _playbackState.asStateFlow()

    suspend fun initialize() {
        withContext(Dispatchers.Main.immediate) { connectedPlayer() }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { mainHandler.post(it) }

    @Volatile
    var sessionProvider: () -> YonsoundSession? = { null }

    @Volatile
    var localAudioManager: LocalAudioLibraryManager? = null

    @Volatile
    var offlineDownloadManager: OfflineDownloadManager? = null

    private var audioDeviceRequest = 0
    private var normalizeAudioRequest = 0
    private var playlistContextTracks: List<TrackItem> = emptyList()
    private var preferredStandaloneAutoplay: Boolean = _flags.value.autoplayEnabled
    private var sessionRestored: Boolean = false
    private var lastSessionSavedAtMs: Long = 0L
    private var lastNearEndPrefetchKey: String? = null
    private var crossfadeVolumeApplied: Boolean = false

    init {
        YonsoundSourceBridge.setPreferredAudioDeviceChangedListener { deviceId ->
            _flags.update { it.copy(preferredAudioDeviceId = deviceId) }
        }
        YonsoundSourceBridge.setActiveAudioInfoListener { info ->
            _flags.update { current ->
                current.copy(
                    activePlaybackFormat = info.formatLabel ?: current.activePlaybackFormat,
                    activePlaybackBitrateKbps = info.bitrateKbps ?: current.activePlaybackBitrateKbps,
                    activePlaybackSampleRateHz = info.sampleRateHz ?: current.activePlaybackSampleRateHz
                )
            }
        }
    }

    private val queueEngine: QueueRecommendationEngine by lazy {
        YonsoundQueueAdapter.createQueueEngine(
            sourceProvider = sourceProvider,
            sessionProvider = { sessionProvider() },
            onResponseCookies = YonsoundSourceBridge::absorbAccountCookies
        )
    }

    private var connection: Deferred<MediaController>? = null
    private var controller: MediaController? = null
    private var positionPollJob: Job? = null
    private var autoplayJob: Job? = null
    private var autoplaySeed: TrackItem? = null
    private var autoplayAttempt: Pair<Int, String>? = null
    private var autoplayContinuationToken: String? = null
    private var autoplayAutomixPlaylistId: String? = null
    private val autoplayIds = mutableSetOf<String>()
    private var trackedTrack: TrackItem? = null
    private var trackedDurationMs: Long = 0L
    private var trackedMaxPositionMs: Long = 0L
    private var explicitSkipRequested: Boolean = false
    private var rewindSoundtrackToken: String? = null
    private var sleepTimerJob: Job? = null
    private var skipSilenceRequest = 0
    private var failedPositionMs: Long? = null
    private val sessionTracker = ListeningSessionTracker { event ->
        library.recordListeningEvent(event)
    }

    private suspend fun connectedPlayer(): MediaController {
        check(!isReleased()) { "Get a new engine after release" }
        controller?.takeIf { it.isConnected }?.let { return it }
        val pending = connection?.takeUnless { it.isCompleted }
            ?: scope.async(start = CoroutineStart.LAZY) {
                withContext(Dispatchers.IO) { sourceProvider.ensureInitialized() }
                val connected = connectMediaController()
                if (!connected.isConnected) {
                    connected.release()
                    error("Media session disconnected during connection")
                }
                controller = connected
                connected.addListener(playerListener)
                _flags.update {
                    it.copy(isInitialized = true, isBackgroundServiceActive = true)
                }
                restoreSavedSessionIfIdle(connected)
                updateFromPlayer(connected)
                readSkipSilence(connected)
                syncNormalizeAudio(connected, _flags.value.normalizeAudio)
                readPreferredAudioDevice(connected)
                connected
            }.also { connection = it }
        return pending.await()
    }

    @OptIn(UnstableApi::class)
    private suspend fun connectMediaController(): MediaController =
        suspendCancellableCoroutine { continuation ->
            val token = SessionToken(
                appContext,
                ComponentName(appContext, YonsoundMediaService::class.java)
            )
            val future = MediaController.Builder(appContext, token)
                .setApplicationLooper(Looper.getMainLooper())
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(disconnected: MediaController) {
                        if (controller === disconnected) detachController()
                    }
                })
                .buildAsync()
            continuation.invokeOnCancellation {
                mainExecutor.execute { MediaController.releaseFuture(future) }
            }
            future.addListener(
                {
                    if (continuation.isActive) {
                        try {
                            continuation.resume(future.get())
                        } catch (error: Exception) {
                            continuation.resumeWithException(error)
                        }
                    }
                },
                mainExecutor
            )
        }

    suspend fun playTrack(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = null
    ) {
        val normalizedQueue = if (queue.any { it.id == track.id }) queue else listOf(track) + queue
        val startIndex = normalizedQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playQueue(
            queue = normalizedQueue,
            startIndex = startIndex,
            artistOnly = contextType == PlaybackContextType.ARTIST,
            contextType = contextType,
            contextTitle = contextTitle
        )
    }

    suspend fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int,
        artistOnly: Boolean = false,
        contextType: PlaybackContextType = if (artistOnly) PlaybackContextType.ARTIST else PlaybackContextType.RADIO,
        contextTitle: String? = null
    ) {
        if (queue.isEmpty()) return
        val resolvedQueue = queue.map(::resolveHybridTrack)
        val mediaItems = resolvedQueue.map { it.toMediaItem() }
        withContext(Dispatchers.Main.immediate) {
            val player = connectedPlayer()
            val safeIdx = startIndex.coerceIn(0, mediaItems.lastIndex)
            val effectiveArtistOnly = artistOnly || contextType == PlaybackContextType.ARTIST
            val isCollectionContext = effectiveArtistOnly || contextType == PlaybackContextType.ALBUM
            if (effectiveArtistOnly && !_flags.value.isPlaylistQueue && !_flags.value.isArtistQueue) {
                preferredStandaloneAutoplay = _flags.value.autoplayEnabled
            }
            val restoreAutoplay = if (_flags.value.isPlaylistQueue || _flags.value.isArtistQueue) {
                preferredStandaloneAutoplay
            } else {
                _flags.value.autoplayEnabled
            }
            playlistContextTracks = if (isCollectionContext) resolvedQueue else emptyList()
            val resolvedTitle = contextTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (contextType == PlaybackContextType.RADIO) {
                    resolvedQueue.getOrNull(safeIdx)?.title?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            startQueue(
                player = player,
                items = mediaItems,
                startIndex = safeIdx,
                startPositionMs = 0L,
                artistOnly = effectiveArtistOnly,
                playlistQueue = false,
                contextType = contextType,
                contextTitle = resolvedTitle,
                isRadioContinuation = false,
                autoplayOverride = if (effectiveArtistOnly) false else restoreAutoplay
            )
            resolvedQueue.getOrNull(safeIdx)?.let { library.recordPlayed(it) }
            prefetchNextTrack(resolvedQueue, safeIdx)
            persistSessionAsync(player, force = true)
            maybeExtendQueue(player)
        }
    }

    suspend fun playPlaylistQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        playlistTitle: String? = null,
        contextType: PlaybackContextType = PlaybackContextType.PLAYLIST
    ) {
        if (queue.isEmpty()) return
        val resolvedQueue = queue.map(::resolveHybridTrack)
        val mediaItems = resolvedQueue.map { it.toMediaItem() }
        withContext(Dispatchers.Main.immediate) {
            val player = connectedPlayer()
            val safeIdx = startIndex.coerceIn(0, mediaItems.lastIndex)
            if (!_flags.value.isPlaylistQueue) {
                preferredStandaloneAutoplay = _flags.value.autoplayEnabled
            }
            playlistContextTracks = resolvedQueue
            startQueue(
                player = player,
                items = mediaItems,
                startIndex = safeIdx,
                startPositionMs = 0L,
                artistOnly = false,
                playlistQueue = true,
                contextType = contextType,
                contextTitle = playlistTitle?.trim()?.takeIf { it.isNotEmpty() },
                isRadioContinuation = false,
                autoplayOverride = false
            )
            resolvedQueue.getOrNull(safeIdx)?.let { library.recordPlayed(it) }
            prefetchNextTrack(resolvedQueue, safeIdx)
            persistSessionAsync(player, force = true)
        }
    }

    suspend fun playRewindSoundtrack(track: TrackItem, sessionId: String) {
        withContext(Dispatchers.Main.immediate) {
            val player = connectedPlayer()
            val sameTrack = player.currentMediaItem?.mediaId == track.id
            if (sameTrack && player.playWhenReady &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            ) return@withContext

            val startPositionMs = if (sameTrack && player.playbackState != Player.STATE_ENDED) {
                player.currentPosition.coerceAtLeast(0L)
            } else {
                0L
            }
            val item = track.toMediaItem(rewindToken = sessionId)
            rewindSoundtrackToken = sessionId
            startQueue(player, listOf(item), 0, startPositionMs, artistOnly = false)
            library.recordPlayed(track)
        }
    }

    fun stopRewindSoundtrack(sessionId: String) {
        scope.launch {
            if (rewindSoundtrackToken != sessionId) return@launch
            rewindSoundtrackToken = null
            playerCommand {
                if (currentMediaItem.matchesRewindSoundtrack(sessionId)) {
                    resetAutoplay()
                    pause()
                    sessionTracker.flush()
                    failedPositionMs = null
                    stop()
                }
            }
        }
    }

    private fun startQueue(
        player: MediaController,
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
        artistOnly: Boolean,
        playlistQueue: Boolean = false,
        contextType: PlaybackContextType = if (artistOnly) PlaybackContextType.ARTIST else PlaybackContextType.RADIO,
        contextTitle: String? = null,
        isRadioContinuation: Boolean = false,
        autoplayOverride: Boolean? = null
    ) {
        failedPositionMs = null
        resetAutoplay()
        _flags.update {
            it.copy(
                isArtistQueue = artistOnly,
                isPlaylistQueue = playlistQueue,
                playbackContextType = contextType,
                playbackContextTitle = contextTitle,
                isRadioContinuation = isRadioContinuation,
                autoplayEnabled = autoplayOverride ?: it.autoplayEnabled,
                activePlaybackBitrateKbps = null,
                activePlaybackSampleRateHz = null
            )
        }
        player.setMediaItems(items, startIndex, startPositionMs)
        player.prepare()
        player.play()
        updateFromPlayer(player)
    }

    private suspend fun restoreSavedSessionIfIdle(player: MediaController) {
        if (sessionRestored) return
        sessionRestored = true
        if (player.mediaItemCount > 0 || player.playbackState != Player.STATE_IDLE) return
        val store = sessionStore ?: return
        val saved = withContext(Dispatchers.IO) { store.load() } ?: return
        val validTracks = saved.queue.map(::resolveHybridTrack).filter {
            YonsoundSourceBridge.isTrackId(it.id)
        }
        if (validTracks.isEmpty()) return
        val mediaItems = validTracks.map { it.toMediaItem() }
        val safeIdx = saved.currentIndex.coerceIn(0, mediaItems.lastIndex)
        val safePos = saved.positionMs.coerceAtLeast(0L)

        val hasCollectionContext = saved.isPlaylistQueue ||
            saved.isArtistQueue ||
            saved.playbackContextType == PlaybackContextType.ALBUM
        if (saved.isRadioContinuation) {
            autoplayIds.clear()
            autoplayIds.addAll(validTracks.subList(safeIdx, validTracks.size).map { it.id })
            playlistContextTracks = if (hasCollectionContext) validTracks.take(safeIdx) else emptyList()
        } else {
            playlistContextTracks = if (hasCollectionContext) validTracks else emptyList()
        }
        if (!saved.isPlaylistQueue) {
            preferredStandaloneAutoplay = saved.autoplayEnabled
        }
        _flags.update {
            it.copy(
                isPlaylistQueue = saved.isPlaylistQueue,
                isArtistQueue = saved.isArtistQueue,
                playbackContextType = saved.playbackContextType,
                playbackContextTitle = saved.playbackContextTitle,
                isRadioContinuation = saved.isRadioContinuation,
                autoplayEnabled = saved.autoplayEnabled,
                repeatMode = saved.repeatMode,
                isShuffleEnabled = saved.shuffleEnabled
            )
        }
        player.shuffleModeEnabled = saved.shuffleEnabled
        player.repeatMode = when (saved.repeatMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        }
        // Prepare in paused/ready state without auto-starting playback
        player.playWhenReady = false
        player.setMediaItems(mediaItems, safeIdx, safePos)
        player.prepare()
    }

    private fun persistSessionAsync(player: Player?, force: Boolean = false) {
        val store = sessionStore ?: return
        if (player == null) return
        if (Looper.myLooper() == Looper.getMainLooper() &&
            player.currentMediaItem.matchesRewindSoundtrack(rewindSoundtrackToken)
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (!force && (now - lastSessionSavedAtMs) < SESSION_SAVE_INTERVAL_MS) return

        val snap = _playbackState.value
        val flags = _flags.value
        if (snap.queue.isEmpty()) {
            if (force) {
                lastSessionSavedAtMs = now
                scope.launch(Dispatchers.IO) { store.clear() }
            }
            return
        }
        val sessionSnapshot = PlaybackSessionSnapshot(
            queue = snap.queue,
            currentIndex = snap.currentIndex.coerceIn(0, snap.queue.lastIndex),
            positionMs = snap.positionMs.coerceAtLeast(0L),
            playbackContextType = flags.playbackContextType,
            playbackContextTitle = flags.playbackContextTitle,
            isRadioContinuation = flags.isRadioContinuation,
            isPlaylistQueue = flags.isPlaylistQueue,
            isArtistQueue = flags.isArtistQueue,
            repeatMode = flags.repeatMode,
            shuffleEnabled = flags.isShuffleEnabled,
            autoplayEnabled = flags.autoplayEnabled,
            savedAtEpochMs = now
        )
        lastSessionSavedAtMs = now
        scope.launch(Dispatchers.IO) {
            store.save(sessionSnapshot)
        }
    }

    private fun resetAutoplay(resetChips: Boolean = true) {
        autoplayJob?.cancel()
        autoplayJob = null
        autoplaySeed = null
        autoplayAttempt = null
        autoplayContinuationToken = null
        autoplayAutomixPlaylistId = null
        autoplayIds.clear()
        explicitSkipRequested = false
        queueEngine.resetSession()
        _flags.update {
            if (resetChips) {
                it.copy(
                    isRadioRefreshing = false,
                    isRadioContinuation = false,
                    availableMoodChips = emptyList(),
                    activeMoodChipId = null
                )
            } else {
                it.copy(isRadioRefreshing = false, isRadioContinuation = false)
            }
        }
    }

    private fun canExtendQueue(player: Player, forceRefresh: Boolean = false): Boolean {
        if (!_flags.value.isRadioActive ||
            player.currentMediaItem.matchesRewindSoundtrack(rewindSoundtrackToken) ||
            player.playerError != null ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_IDLE
        ) return false
        if (forceRefresh) return true
        val remainingUpcoming = (player.mediaItemCount - 1 - player.currentMediaItemIndex).coerceAtLeast(0)
        return player.playWhenReady &&
            remainingUpcoming <= LOOKAHEAD_REFILL_THRESHOLD &&
            player.repeatMode == Player.REPEAT_MODE_OFF &&
            !player.shuffleModeEnabled
    }

    private fun maybeExtendQueue(player: Player, forceRefresh: Boolean = false) {
        if (!canExtendQueue(player, forceRefresh) || autoplayJob?.isActive == true) return
        val snapshot = _playbackState.value
        val current = snapshot.currentTrack ?: return
        val currentFlags = _flags.value
        val mood = currentFlags.radioMood
        val activeChip = currentFlags.activeMoodChipId?.let { activeId ->
            currentFlags.availableMoodChips.firstOrNull { it.id == activeId }
        }
        val remainingUpcoming = (player.mediaItemCount - 1 - player.currentMediaItemIndex).coerceAtLeast(0)
        val desiredCount = if (forceRefresh) {
            TARGET_LOOKAHEAD_BUFFER
        } else {
            (TARGET_LOOKAHEAD_BUFFER - remainingUpcoming).coerceIn(MIN_REFILL_BATCH, TARGET_LOOKAHEAD_BUFFER)
        }
        val attempt = snapshot.currentIndex to
            "${current.id}:${mood.name}:${activeChip?.id.orEmpty()}:${player.mediaItemCount}"
        if (!forceRefresh && autoplayAttempt == attempt) return

        val seed = if (forceRefresh) {
            current
        } else {
            autoplaySeed?.takeIf { current.id in autoplayIds || current.id == it.id } ?: current
        }
        autoplaySeed = seed
        autoplayAttempt = attempt

        val lib = library.state.value
        val history = library.listeningHistory.value
        val tasteProfile = YonsoundQueueAdapter.buildTasteProfile(lib, history)
        val sessionHistory = if (forceRefresh) {
            lib.recentTracks.take(6)
        } else {
            lib.recentTracks.take(20)
        }
        val activePlaylistContext = if (
            currentFlags.isPlaylistQueue ||
            currentFlags.isArtistQueue ||
            currentFlags.playbackContextType == PlaybackContextType.ALBUM
        ) {
            playlistContextTracks
        } else {
            emptyList()
        }
        val context = QueueContext(
            seedTrack = seed.toQueueTrack(),
            currentTrack = current.toQueueTrack(),
            sessionHistory = sessionHistory.map { it.toQueueTrack() },
            currentQueue = snapshot.queue.map { it.toQueueTrack() },
            activeMoodMode = mood.toQueueMoodMode(),
            activeMoodChip = activeChip?.toQueueMoodOption(),
            continuationToken = if (forceRefresh) null else autoplayContinuationToken,
            automixPlaylistId = autoplayAutomixPlaylistId,
            tasteProfile = tasteProfile,
            desiredCount = desiredCount,
            playlistContextTracks = activePlaylistContext.map { it.toQueueTrack() }
        )

        if (forceRefresh) {
            _flags.update { it.copy(isRadioRefreshing = true) }
        }
        autoplayJob = scope.launch {
            try {
                // Lazy bridge lookup when starting autoplay from a local audio file:
                // resolves 1x to YouTube video ID and caches locally so Metrolist/ListenBrainz work seamlessly!
                val bridgedSeed = resolveSeedForAutoplay(seed)
                val bridgedCurrent = if (current.id == seed.id) bridgedSeed else resolveSeedForAutoplay(current)
                val bridgedPlaylistContext = if (activePlaylistContext.isEmpty()) {
                    emptyList()
                } else {
                    var bridgedCount = 0
                    activePlaylistContext.map { track ->
                        if (LocalAudioMetadataUtils.isLocalTrackId(track.id) && bridgedCount < 3) {
                            bridgedCount++
                            resolveSeedForAutoplay(track)
                        } else {
                            track
                        }
                    }
                }
                val bridgedContext = context.copy(
                    seedTrack = bridgedSeed.toQueueTrack(),
                    currentTrack = bridgedCurrent.toQueueTrack(),
                    playlistContextTracks = bridgedPlaylistContext.map { it.toQueueTrack() }
                )

                val batch = queueEngine.nextBatch(bridgedContext)
                if (controller !== player ||
                    player.currentMediaItem?.mediaId != current.id ||
                    player.currentMediaItemIndex != attempt.first
                ) return@launch

                autoplayContinuationToken = batch.continuationToken
                batch.automixPlaylistId?.let { autoplayAutomixPlaylistId = it }

                if (batch.availableMoodChips.isNotEmpty()) {
                    val selectedId = _flags.value.activeMoodChipId
                    // Never let YT Music's default `isSelected = true` ("Semua"/"All") hijack
                    // activeMoodChipId back when the user is using a RadioMood (e.g. Seirama/Santai/Energi).
                    val mappedChips = batch.availableMoodChips.map { option ->
                        option.toQueueMoodChip().copy(isSelected = selectedId != null && option.id == selectedId)
                    }
                    val resolvedActiveId = selectedId?.takeIf { id -> mappedChips.any { it.id == id } }
                    _flags.update {
                        it.copy(
                            availableMoodChips = mappedChips,
                            activeMoodChipId = resolvedActiveId
                        )
                    }
                }

                val existingIds = (0 until player.mediaItemCount).mapTo(HashSet()) {
                    player.getMediaItemAt(it).mediaId
                }
                val next = batch.tracks
                    .map { resolveHybridTrack(it.toTrackItem()) }
                    .filter { it.id !in existingIds }

                if (next.isEmpty()) return@launch
                if (!canExtendQueue(player, forceRefresh)) {
                    autoplayAttempt = null
                    return@launch
                }
                val insertAt = player.mediaItemCount
                val resume = player.playbackState == Player.STATE_ENDED
                player.addMediaItems(next.map { it.toMediaItem() })
                autoplayIds.addAll(next.map { it.id })
                syncPlaybackSnapshot(player)
                val quality = YonsoundSourceBridge.getQuality()
                next.filterNot { it.isLocal }.take(2).forEach { sourceProvider.prefetchStream(it.id, quality) }
                if (resume) {
                    player.seekTo(insertAt, 0L)
                    player.play()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.AUTOPLAY, error)
            } finally {
                if (forceRefresh) {
                    _flags.update { it.copy(isRadioRefreshing = false) }
                }
            }
        }
    }

    private suspend fun resolveSeedForAutoplay(track: TrackItem): TrackItem {
        if (!LocalAudioMetadataUtils.isLocalTrackId(track.id)) return track
        val manager = localAudioManager
        val cachedId = manager?.getBridgedYtId(track.id)
        if (!cachedId.isNullOrBlank()) {
            return track.copy(id = cachedId)
        }
        val query = buildString {
            if (track.artist.isNotBlank() && !track.artist.equals("Unknown", ignoreCase = true)) {
                append(track.artist).append(' ')
            }
            append(track.title)
        }.trim()
        if (query.isBlank()) return track
        val found = withContext(Dispatchers.IO) {
            runCatching { sourceProvider.searchTracks(query, limit = 5) }.getOrDefault(emptyList())
        }.firstOrNull { !LocalAudioMetadataUtils.isLocalTrackId(it.id) }
        if (found != null) {
            manager?.saveBridgedYtId(track.id, found.id)
            return track.copy(id = found.id)
        }
        return track
    }

    private fun resolveHybridTrack(track: TrackItem): TrackItem {
        // 1. Prioritize internal offline downloads (0 mobile data & full Airplane Mode support).
        offlineDownloadManager?.findDownloadedFile(track.id)?.let { downloaded ->
            val fileUri = File(downloaded.filePath).toURI().toString()
            return track.copy(
                localUri = fileUri,
                audioFormat = OfflineDownloadStore.formatLabelForMimeType(downloaded.mimeType) ?: track.audioFormat,
                bitrateKbps = downloaded.bitrateKbps ?: track.bitrateKbps
            )
        }
        // 2. Fall back to local user music library match if enabled.
        val manager = localAudioManager ?: return track
        if (!manager.state.value.enabled) return track
        if (track.isLocal) return track
        val localMatch = manager.resolveLocalMatch(track) ?: return track
        return track.copy(
            localUri = localMatch.localUri,
            audioFormat = localMatch.audioFormat,
            bitrateKbps = localMatch.bitrateKbps ?: track.bitrateKbps,
            sampleRateHz = localMatch.sampleRateHz ?: track.sampleRateHz,
            thumbnailUrl = track.thumbnailUrl ?: localMatch.thumbnailUrl
        )
    }

    private fun prefetchNextTrack(queue: List<TrackItem>, currentIndex: Int) {
        val quality = YonsoundSourceBridge.getQuality()
        for (offset in 1..2) {
            val next = queue.getOrNull(currentIndex + offset) ?: continue
            if (next.isLocal || offlineDownloadManager?.findDownloadedFile(next.id) != null) continue
            sourceProvider.prefetchStream(next.id, quality)
        }
    }

    private fun prefetchUpcomingFromPlayer(player: Player) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return
        val nextItem = player.getMediaItemAt(nextIndex)
        val uriScheme = nextItem.localConfiguration?.uri?.scheme?.lowercase()
        if (uriScheme == "content" || uriScheme == "file") return
        val trackId = nextItem.mediaId
        if (!YonsoundSourceBridge.isTrackId(trackId)) return
        if (offlineDownloadManager?.findDownloadedFile(trackId) != null) return
        sourceProvider.prefetchStream(trackId, YonsoundSourceBridge.getQuality())
    }

    fun pause() = playerCommand {
        pause()
        persistSessionAsync(this, force = true)
    }

    fun resume() = playerCommand {
        val retryPosition = failedPositionMs
        if (playerError != null || retryPosition != null) {
            failedPositionMs = null
            seekTo(retryPosition ?: currentPosition)
            prepare()
        } else if (mediaItemCount > 0 && playbackState == Player.STATE_IDLE) {
            prepare()
        }
        play()
    }

    fun stop() = playerCommand {
        sessionTracker.flush()
        persistSessionAsync(this, force = true)
        failedPositionMs = null
        stop()
    }

    fun seekTo(positionMs: Long) = playerCommand { seekTo(positionMs.coerceAtLeast(0L)) }

    fun skipNext() = playerCommand {
        explicitSkipRequested = true
        seekToNextMediaItem()
    }

    fun skipPrevious() = playerCommand { seekToPreviousMediaItem() }

    fun addToQueue(track: TrackItem) = playerCommand {
        val nextAutoplay = ((currentMediaItemIndex + 1).coerceAtLeast(0) until mediaItemCount).firstOrNull {
            getMediaItemAt(it).mediaId in autoplayIds
        }
        if (nextAutoplay != null) removeMediaItems(nextAutoplay, mediaItemCount)
        resetAutoplay()
        addMediaItem(resolveHybridTrack(track).toMediaItem())
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun playNextInQueue(track: TrackItem) = playerCommand {
        val resolved = resolveHybridTrack(track)
        val currentIdx = currentMediaItemIndex
        val insertAt = if (currentIdx >= 0) (currentIdx + 1).coerceAtMost(mediaItemCount) else mediaItemCount
        val existingIdx = (0 until mediaItemCount).firstOrNull {
            it != currentIdx && getMediaItemAt(it).mediaId == resolved.id
        }
        if (existingIdx != null) {
            val target = if (existingIdx < insertAt) (insertAt - 1).coerceAtLeast(0) else insertAt
            if (existingIdx != target) {
                moveMediaItem(existingIdx, target)
            }
        } else {
            addMediaItem(insertAt, resolved.toMediaItem())
        }
        autoplayIds.remove(resolved.id)
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playerCommand {
        if (fromIndex !in 0 until mediaItemCount || toIndex !in 0 until mediaItemCount || fromIndex == toIndex) {
            return@playerCommand
        }
        moveMediaItem(fromIndex, toIndex)
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun removeFromQueue(index: Int) = playerCommand {
        if (index !in 0 until mediaItemCount) return@playerCommand
        val removedTrack = getMediaItemAt(index).toTrackItemFallback()
        queueEngine.recordDismiss(removedTrack.toQueueTrack())
        autoplayIds.remove(removedTrack.id)
        removeMediaItem(index)
        if (mediaItemCount == 0) {
            playlistContextTracks = emptyList()
            _flags.update {
                it.copy(
                    isArtistQueue = false,
                    isPlaylistQueue = false,
                    playbackContextType = PlaybackContextType.RADIO,
                    playbackContextTitle = null,
                    isRadioContinuation = false
                )
            }
        }
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun clearQueue() = playerCommand {
        resetAutoplay()
        playlistContextTracks = emptyList()
        val currentIdx = currentMediaItemIndex
        if (mediaItemCount > 0 && currentIdx in 0 until mediaItemCount) {
            // Keep the actively playing track intact; only clear items after and before it.
            if (currentIdx + 1 < mediaItemCount) {
                removeMediaItems(currentIdx + 1, mediaItemCount)
            }
            if (currentIdx > 0) {
                removeMediaItems(0, currentIdx)
            }
            _flags.update {
                it.copy(
                    autoplayEnabled = false,
                    isArtistQueue = false,
                    isPlaylistQueue = false,
                    playbackContextType = PlaybackContextType.RADIO,
                    playbackContextTitle = null,
                    isRadioContinuation = false,
                    isRadioRefreshing = false
                )
            }
        } else {
            failedPositionMs = null
            clearMediaItems()
            _flags.update {
                it.copy(
                    isArtistQueue = false,
                    isPlaylistQueue = false,
                    playbackContextType = PlaybackContextType.RADIO,
                    playbackContextTitle = null,
                    isRadioContinuation = false,
                    isRadioRefreshing = false
                )
            }
        }
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        persistSessionAsync(this, force = true)
    }

    fun setShuffle(enabled: Boolean) = playerCommand {
        shuffleModeEnabled = enabled
        updateFromPlayer(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun setRepeatMode(mode: RepeatMode) = playerCommand {
        repeatMode = when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        }
        updateFromPlayer(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun setAudioQuality(quality: AudioQuality, reloadCurrentTrack: Boolean = false) {
        if (isReleased()) return
        YonsoundSourceBridge.setQuality(quality)
        lastNearEndPrefetchKey = null
        _flags.update { it.copy(preferredQuality = quality) }
        val activeController = controller?.takeIf { it.isConnected }
        if (!reloadCurrentTrack) {
            if (activeController != null) {
                mainHandler.post {
                    if (controller === activeController && activeController.isConnected) {
                        prefetchUpcomingFromPlayer(activeController)
                    }
                }
            }
            return
        }
        playerCommand {
            val savedIdx = currentMediaItemIndex
            if (savedIdx !in 0 until mediaItemCount) return@playerCommand
            val currentItem = getMediaItemAt(savedIdx)
            val trackId = currentItem.mediaId
            val uriScheme = currentItem.localConfiguration?.uri?.scheme?.lowercase()
            val isLocalOrOffline = uriScheme == "content" ||
                uriScheme == "file" ||
                offlineDownloadManager?.findDownloadedFile(trackId) != null
            if (isLocalOrOffline) {
                prefetchUpcomingFromPlayer(this)
                return@playerCommand
            }
            sourceProvider.invalidateTrackStream(trackId)
            val savedPosMs = currentPosition.coerceAtLeast(0L)
            val wasPlayWhenReady = playWhenReady
            val items = (0 until mediaItemCount).map { getMediaItemAt(it) }
            _flags.update {
                it.copy(
                    activePlaybackBitrateKbps = null,
                    activePlaybackSampleRateHz = null
                )
            }
            setMediaItems(items, savedIdx, savedPosMs)
            prepare()
            playWhenReady = wasPlayWhenReady
            prefetchUpcomingFromPlayer(this)
        }
    }

    fun setSkipSilence(enabled: Boolean) = playerCommand {
        readSkipSilence(this, enabled)
    }

    fun setNormalizeAudio(enabled: Boolean) {
        if (isReleased()) return
        _flags.update { it.copy(normalizeAudio = enabled) }
        playerCommand {
            syncNormalizeAudio(this, enabled)
        }
    }

    fun setSleepTimer(durationMinutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (durationMinutes == null || durationMinutes <= 0) {
            _flags.update { it.copy(sleepTimerEndsAtEpochMs = null, sleepAtEndOfTrack = false) }
            return
        }
        val durationMs = durationMinutes.toLong() * 60_000L
        val endsAt = System.currentTimeMillis() + durationMs
        _flags.update { it.copy(sleepTimerEndsAtEpochMs = endsAt, sleepAtEndOfTrack = false) }
        sleepTimerJob = scope.launch {
            delay(durationMs)
            pause()
            _flags.update { it.copy(sleepTimerEndsAtEpochMs = null) }
        }
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _flags.update {
            it.copy(
                sleepTimerEndsAtEpochMs = null,
                sleepAtEndOfTrack = enabled
            )
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 5)
        _flags.update { it.copy(crossfadeSeconds = clamped) }
        if (clamped == 0 && crossfadeVolumeApplied) {
            crossfadeVolumeApplied = false
            playerCommand { volume = 1.0f }
        }
    }

    fun setEqPreset(preset: EqPreset) {
        val bands = preset.bandLevelsMb
        _flags.update { it.copy(eqPreset = preset, eqBandLevelsMb = bands) }
        sendEqToService(bands)
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        if (bandIndex !in 0..4) return
        val clamped = levelMb.coerceIn(-600, 600)
        val updated = _flags.value.eqBandLevelsMb.toMutableList().apply {
            while (size < 5) add(0)
            this[bandIndex] = clamped
        }
        val matchedPreset = EqPreset.entries.firstOrNull { it != EqPreset.CUSTOM && it.bandLevelsMb == updated }
            ?: EqPreset.CUSTOM
        _flags.update { it.copy(eqPreset = matchedPreset, eqBandLevelsMb = updated) }
        sendEqToService(updated)
    }

    private fun sendEqToService(bands: List<Int>) = playerCommand {
        val args = Bundle().apply {
            putIntArray(YonsoundSourceBridge.EQ_BANDS_MB, bands.take(5).toIntArray())
        }
        sendCustomCommand(YonsoundSourceBridge.setEqCommand(), args)
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        if (isReleased()) return
        if (!_flags.value.isPlaylistQueue && !_flags.value.isArtistQueue) {
            preferredStandaloneAutoplay = enabled
        }
        _flags.update { it.copy(autoplayEnabled = enabled) }
        if (!enabled) {
            autoplayJob?.cancel()
            autoplayJob = null
        } else {
            // Preserve all remaining playlist/artist tracks intact; only append when approaching the end
            controller?.takeIf { it.isConnected }?.let { maybeExtendQueue(it) }
        }
        persistSessionAsync(controller, force = true)
    }

    fun setRadioMood(mood: RadioMood) {
        if (isReleased()) return
        val wasSame = _flags.value.radioMood == mood && _flags.value.activeMoodChipId == null
        val inCollection = _flags.value.isPlaylistQueue || _flags.value.isArtistQueue
        _flags.update {
            it.copy(
                radioMood = mood,
                autoplayEnabled = true,
                activeMoodChipId = null,
                availableMoodChips = it.availableMoodChips.map { chip -> chip.copy(isSelected = false) }
            )
        }
        playerCommand {
            val currentIdx = currentMediaItemIndex
            if (inCollection) {
                // Keep remaining playlist/artist tracks untouched; only trim previously appended autoplay items
                trimUpcomingAutoplayItems(this)
            } else if (currentIdx in 0 until mediaItemCount) {
                val removeFrom = currentIdx + 1
                if (removeFrom < mediaItemCount) {
                    removeMediaItems(removeFrom, mediaItemCount)
                }
            }
            autoplayJob?.cancel()
            autoplayJob = null
            autoplayAttempt = null
            autoplayContinuationToken = null
            autoplayAutomixPlaylistId = null
            if (!inCollection) autoplayIds.clear()
            snapshotTimeline = null
            syncPlaybackSnapshot(this)
            if (inCollection) {
                maybeExtendQueue(this, forceRefresh = false)
            } else if (!wasSame || (currentIdx in 0 until mediaItemCount && mediaItemCount - 1 <= currentIdx)) {
                maybeExtendQueue(this, forceRefresh = true)
            }
        }
    }

    fun selectQueueMoodChip(chip: QueueMoodChip) {
        if (isReleased()) return
        val toggleOff = _flags.value.activeMoodChipId == chip.id
        val targetChipId = if (toggleOff) null else chip.id
        val inCollection = _flags.value.isPlaylistQueue || _flags.value.isArtistQueue
        _flags.update { flags ->
            val updatedChips = if (flags.availableMoodChips.any { it.id == chip.id }) {
                flags.availableMoodChips.map { item ->
                    item.copy(isSelected = item.id == targetChipId)
                }
            } else if (targetChipId != null) {
                flags.availableMoodChips.map { it.copy(isSelected = false) } + chip.copy(isSelected = true)
            } else {
                flags.availableMoodChips.map { it.copy(isSelected = false) }
            }
            flags.copy(
                autoplayEnabled = true,
                activeMoodChipId = targetChipId,
                availableMoodChips = updatedChips
            )
        }
        playerCommand {
            val currentIdx = currentMediaItemIndex
            if (inCollection) {
                trimUpcomingAutoplayItems(this)
            } else if (currentIdx in 0 until mediaItemCount) {
                val removeFrom = currentIdx + 1
                if (removeFrom < mediaItemCount) {
                    removeMediaItems(removeFrom, mediaItemCount)
                }
            }
            autoplayJob?.cancel()
            autoplayJob = null
            autoplayAttempt = null
            autoplayContinuationToken = null
            autoplayAutomixPlaylistId = null
            if (!inCollection) autoplayIds.clear()
            snapshotTimeline = null
            syncPlaybackSnapshot(this)
            maybeExtendQueue(this, forceRefresh = !inCollection)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _flags.update { it.copy(playbackSpeed = clamped) }
        playerCommand {
            setPlaybackSpeed(clamped)
        }
    }

    suspend fun startRadio(seed: TrackItem, mood: RadioMood) {
        preferredStandaloneAutoplay = true
        playlistContextTracks = emptyList()
        val radioTitle = seed.title.trim().takeIf { it.isNotEmpty() }
        _flags.update {
            it.copy(
                autoplayEnabled = true,
                radioMood = mood,
                isPlaylistQueue = false,
                isArtistQueue = false,
                playbackContextType = PlaybackContextType.RADIO,
                playbackContextTitle = radioTitle,
                isRadioContinuation = false
            )
        }
        playTrack(
            track = seed,
            queue = listOf(seed),
            contextType = PlaybackContextType.RADIO,
            contextTitle = radioTitle
        )
    }

    @OptIn(UnstableApi::class)
    private fun syncNormalizeAudio(player: MediaController, enabled: Boolean) {
        val request = ++normalizeAudioRequest
        val args = Bundle().apply {
            putBoolean(YonsoundSourceBridge.NORMALIZE_AUDIO_ENABLED, enabled)
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.setNormalizeAudioCommand(), args)
        result.addListener({
            if (controller === player && request == normalizeAudioRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    _flags.update {
                        it.copy(normalizeAudio = reply.extras.getBoolean(YonsoundSourceBridge.NORMALIZE_AUDIO_ENABLED, enabled))
                    }
                }
            }
        }, mainExecutor)
    }

    @OptIn(UnstableApi::class)
    private fun readSkipSilence(player: MediaController, enabled: Boolean? = null) {
        val request = ++skipSilenceRequest
        val args = Bundle().apply {
            enabled?.let { putBoolean(YonsoundSourceBridge.SKIP_SILENCE_ENABLED, it) }
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.skipSilenceCommand(), args)
        result.addListener({
            if (controller === player && request == skipSilenceRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    _flags.update {
                        it.copy(skipSilence = reply.extras.getBoolean(YonsoundSourceBridge.SKIP_SILENCE_ENABLED))
                    }
                } else if (enabled != null) {
                    _events.tryEmit(EngineEvent.Error("SKIP_SILENCE_FAILED", "Gagal mengubah lewati hening", true))
                }
            }
        }, mainExecutor)
    }

    fun setPreferredAudioDevice(deviceId: Int?) = playerCommand {
        readPreferredAudioDevice(this, deviceId, apply = true)
    }

    @OptIn(UnstableApi::class)
    private fun readPreferredAudioDevice(
        player: MediaController,
        deviceId: Int? = null,
        apply: Boolean = false
    ) {
        val request = ++audioDeviceRequest
        val args = Bundle().apply {
            if (apply) {
                putInt(
                    YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                    deviceId ?: YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                )
            }
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.setPreferredAudioDeviceCommand(), args)
        result.addListener({
            if (controller === player && request == audioDeviceRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    val rawId = reply.extras.getInt(
                        YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                        YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                    )
                    val resolvedId = rawId.takeIf { it != YonsoundSourceBridge.AUDIO_DEVICE_UNSET }
                    _flags.update { it.copy(preferredAudioDeviceId = resolvedId) }
                }
            }
        }, mainExecutor)
    }

    private fun playerCommand(action: MediaController.() -> Unit) {
        scope.launch {
            if (isReleased()) return@launch
            try {
                val player = connectedPlayer()
                player.action()
                updateFromPlayer(player)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.PLAYER_COMMAND, error)
                _events.tryEmit(EngineEvent.Error("PLAYER_COMMAND_FAILED", "Perintah pemutar gagal", true))
            }
        }
    }

    fun release() {
        YonsoundSourceBridge.setPreferredAudioDeviceChangedListener(null)
        YonsoundSourceBridge.setActiveAudioInfoListener(null)
        sessionTracker.flush()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        val cleanup = Runnable {
            persistSessionAsync(controller, force = true)
            detachController()
            failedPositionMs = null
            _playbackState.value = PlaybackState()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else mainHandler.post(cleanup)
    }

    private fun detachController() {
        sessionTracker.flush()
        val previous = controller
        controller = null
        positionPollJob?.cancel()
        positionPollJob = null
        previous?.removeListener(playerListener)
        previous?.release()
        _flags.update {
            it.copy(isInitialized = false, isBackgroundServiceActive = false, isResolvingStream = false, isSearching = false)
        }
        _playbackState.update { it.copy(status = PlaybackStatus.IDLE) }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val transitioned = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
            if (transitioned && player.playerError == null) failedPositionMs = null
            val previousTrack = trackedTrack
            val previousDurationMs = trackedDurationMs
            val previousListenedMs = trackedMaxPositionMs
            val wasExplicitSkip = explicitSkipRequested
            updateFromPlayer(player)
            var forceSkipRefresh = false
            if (transitioned) {
                explicitSkipRequested = false
                val snapshot = _playbackState.value
                if (previousTrack != null && previousTrack.id != snapshot.currentTrack?.id) {
                    val isShortCompletedTrack = previousDurationMs in 1L..25_000L &&
                        previousListenedMs >= (previousDurationMs * 0.75).toLong()
                    val isAutoplayTrack = previousTrack.id in autoplayIds
                    val isFastSkip = !isShortCompletedTrack &&
                        previousListenedMs < FAST_SKIP_THRESHOLD_MS &&
                        (isAutoplayTrack || wasExplicitSkip)
                    if (isFastSkip) {
                        queueEngine.recordSkip(previousTrack.toQueueTrack(), previousListenedMs)
                        if (queueEngine.consumeSkipRefreshSignal()) {
                            trimUpcomingAutoplayItems(player)
                            autoplayJob?.cancel()
                            autoplayJob = null
                            autoplayAttempt = null
                            autoplayContinuationToken = null
                            snapshotTimeline = null
                            syncPlaybackSnapshot(player)
                            forceSkipRefresh = true
                        }
                    } else if (previousListenedMs >= 45_000L ||
                        (previousDurationMs > 0L && previousListenedMs.toDouble() / previousDurationMs >= 0.60)
                    ) {
                        queueEngine.recordCompletion(
                            previousTrack.toQueueTrack(),
                            previousListenedMs,
                            previousDurationMs
                        )
                    }
                }
                trackedTrack = snapshot.currentTrack
                trackedDurationMs = snapshot.durationMs
                trackedMaxPositionMs = player.currentPosition.coerceAtLeast(0L)

                if (_flags.value.sleepAtEndOfTrack) {
                    _flags.update { it.copy(sleepAtEndOfTrack = false) }
                    player.pause()
                    player.volume = 1.0f
                }
                snapshot.currentTrack?.let {
                    if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                        sessionTracker.onTrackRestarted(it, snapshot.durationMs, player.isPlaying)
                    }
                    library.recordPlayed(it)
                }
                prefetchNextTrack(snapshot.queue, snapshot.currentIndex)
                prefetchUpcomingFromPlayer(player)
                persistSessionAsync(player, force = true)
                _events.tryEmit(EngineEvent.TrackChanged(snapshot.currentTrack))
            }
            maybeExtendQueue(player, forceRefresh = forceSkipRefresh)
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = controller ?: return
            failedPositionMs = player.currentPosition.coerceAtLeast(0L)
            if (YonsoundSourceBridge.verificationPending) {
                YonsoundSourceBridge.verificationPending = false
                onVerificationRequired()
                return
            }
            _events.tryEmit(
                EngineEvent.Error(
                    "PLAYER_${error.errorCode}",
                    catalogMessage(error, "Pemutaran gagal"),
                    true
                )
            )
        }
    }

    private fun updateFromPlayer(player: Player) {
        syncPlaybackSnapshot(player)
        _flags.update {
            it.copy(
                isShuffleEnabled = player.shuffleModeEnabled,
                repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
            )
        }
        val status = _playbackState.value.status
        val shouldPoll = status == PlaybackStatus.PLAYING || status == PlaybackStatus.BUFFERING
        if (shouldPoll && positionPollJob?.isActive != true) {
            positionPollJob = scope.launch {
                while (isActive) {
                    val cfSec = _flags.value.crossfadeSeconds
                    delay(if (cfSec > 0) 200L else 500L)
                    if (controller === player) {
                        syncPlaybackSnapshot(player)
                        persistSessionAsync(player, force = false)
                        val dur = player.duration
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        // Ensure upcoming stream URL is warm before ExoPlayer transitions for gapless playback.
                        if (dur > 0L && (dur - pos) in 1L..GAPLESS_PREFETCH_WINDOW_MS) {
                            val nextIdx = player.nextMediaItemIndex
                            if (nextIdx != C.INDEX_UNSET && nextIdx in 0 until player.mediaItemCount) {
                                val nextId = player.getMediaItemAt(nextIdx).mediaId
                                val prefetchKey = "$nextId:${YonsoundSourceBridge.getQuality().name}"
                                if (lastNearEndPrefetchKey != prefetchKey) {
                                    lastNearEndPrefetchKey = prefetchKey
                                    prefetchUpcomingFromPlayer(player)
                                }
                            }
                        }
                        if (cfSec > 0 && player.isPlaying) {
                            val cfMs = cfSec * 1000L
                            if (dur > cfMs * 2) {
                                val remaining = (dur - pos).coerceAtLeast(0L)
                                val targetVol = when {
                                    remaining < cfMs -> (remaining.toFloat() / cfMs.toFloat()).coerceIn(0.08f, 1f)
                                    pos < cfMs.coerceAtMost(2_500L) -> (pos.toFloat() / cfMs.coerceAtMost(2_500L).toFloat()).coerceIn(0.15f, 1f)
                                    else -> 1f
                                }
                                if (kotlin.math.abs(player.volume - targetVol) > 0.02f) {
                                    player.volume = targetVol
                                    crossfadeVolumeApplied = targetVol < 0.99f
                                }
                            } else if (crossfadeVolumeApplied) {
                                crossfadeVolumeApplied = false
                                player.volume = 1f
                            }
                        } else if (crossfadeVolumeApplied) {
                            crossfadeVolumeApplied = false
                            player.volume = 1f
                        }
                    }
                }
            }
        } else if (!shouldPoll) {
            positionPollJob?.cancel()
            positionPollJob = null
        }
    }

    private fun syncPlaybackSnapshot(player: Player) {
        val status = when {
            player.mediaItemCount == 0 -> PlaybackStatus.IDLE
            player.playerError != null -> PlaybackStatus.ERROR
            player.playbackState == Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
            player.playbackState == Player.STATE_ENDED -> PlaybackStatus.ENDED
            player.isPlaying -> PlaybackStatus.PLAYING
            player.playbackState == Player.STATE_READY && player.playWhenReady -> PlaybackStatus.READY
            player.playbackState == Player.STATE_READY -> PlaybackStatus.PAUSED
            else -> PlaybackStatus.IDLE
        }
        val queue = if (player.currentTimeline === snapshotTimeline) snapshotQueue else {
            (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toTrackItemFallback() }.also {
                snapshotTimeline = player.currentTimeline
                snapshotQueue = it
            }
        }
        val currentIdx = player.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val currentTrack = queue.getOrNull(currentIdx)
        val resolvedDurationMs = player.duration.takeIf { it > 0L } ?: (currentTrack?.durationMs ?: 0L)
        val posMs = player.currentPosition.coerceAtLeast(0L)
        if (currentTrack != null) {
            if (trackedTrack?.id != currentTrack.id) {
                trackedTrack = currentTrack
                trackedDurationMs = resolvedDurationMs
                trackedMaxPositionMs = posMs
            } else {
                if (resolvedDurationMs > 0L) trackedDurationMs = resolvedDurationMs
                if (posMs > trackedMaxPositionMs) trackedMaxPositionMs = posMs
            }
        } else {
            trackedTrack = null
            trackedDurationMs = 0L
            trackedMaxPositionMs = 0L
        }
        sessionTracker.onPlaybackProgress(
            track = currentTrack,
            durationMs = resolvedDurationMs,
            isPlaying = status == PlaybackStatus.PLAYING
        )
        _playbackState.value = PlaybackState(
            status = status,
            currentTrack = currentTrack,
            queue = queue,
            currentIndex = currentIdx,
            positionMs = posMs,
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
            durationMs = resolvedDurationMs
        )
        val isLocalNow = currentTrack?.isLocal == true
        val trackFormatNow = currentTrack?.audioFormat
        val currentFlags = _flags.value
        val isRadioContinuationNow = if (currentTrack != null && currentFlags.playbackContextType != PlaybackContextType.RADIO) {
            if (autoplayIds.isNotEmpty()) {
                currentTrack.id in autoplayIds &&
                    (playlistContextTracks.isEmpty() || playlistContextTracks.none { it.id == currentTrack.id })
            } else {
                currentFlags.isRadioContinuation &&
                    (playlistContextTracks.isEmpty() || playlistContextTracks.none { it.id == currentTrack.id })
            }
        } else {
            false
        }
        val trackChangedForAudioMeta = currentTrack?.id != lastAudioMetaTrackId
        if (trackChangedForAudioMeta) {
            lastAudioMetaTrackId = currentTrack?.id
            _flags.update {
                it.copy(
                    activePlaybackIsLocal = isLocalNow,
                    activePlaybackFormat = trackFormatNow,
                    activePlaybackBitrateKbps = currentTrack?.bitrateKbps,
                    activePlaybackSampleRateHz = currentTrack?.sampleRateHz,
                    isRadioContinuation = isRadioContinuationNow
                )
            }
        } else if (currentFlags.activePlaybackIsLocal != isLocalNow ||
            (trackFormatNow != null && currentFlags.activePlaybackFormat != trackFormatNow) ||
            currentFlags.isRadioContinuation != isRadioContinuationNow
        ) {
            _flags.update {
                it.copy(
                    activePlaybackIsLocal = isLocalNow,
                    activePlaybackFormat = trackFormatNow ?: it.activePlaybackFormat,
                    isRadioContinuation = isRadioContinuationNow
                )
            }
        }
    }

    private var lastAudioMetaTrackId: String? = null
    private var snapshotTimeline: androidx.media3.common.Timeline? = null
    private var snapshotQueue = emptyList<TrackItem>()

    private fun TrackItem.toMediaItem(rewindToken: String? = null): MediaItem {
        require(YonsoundSourceBridge.isTrackId(id)) { "Invalid video ID" }
        val offlineFileUri = offlineDownloadManager?.findDownloadedUri(id)
        val usableLocalUri = offlineFileUri ?: localUri?.takeIf { u ->
            (u.startsWith("content://") || u.startsWith("file://")) &&
                (localAudioManager?.state?.value?.enabled == true ||
                    LocalAudioMetadataUtils.isLocalTrackId(id) ||
                    u.startsWith("file://"))
        }
        val extras = Bundle().apply {
            putLong("durationMs", durationMs)
            putBoolean("isExplicit", isExplicit)
            putBoolean("isOfficialUpload", isOfficialUpload)
            usableLocalUri?.let { putString("localUri", it) }
            audioFormat?.let { putString("audioFormat", it) }
            bitrateKbps?.takeIf { it > 0 }?.let { putInt("bitrateKbps", it) }
            sampleRateHz?.takeIf { it > 0 }?.let { putInt("sampleRateHz", it) }
            rewindToken?.let { putString(REWIND_SOUNDTRACK_TOKEN, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(thumbnailUrl.withHighResolutionArtwork()?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        val mediaUri = if (usableLocalUri != null) {
            Uri.parse(usableLocalUri)
        } else {
            Uri.parse(YonsoundSourceBridge.buildTrackUri(id))
        }

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(mediaUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrackItemFallback(): TrackItem {
        val meta = mediaMetadata
        return TrackItem(
            id = mediaId,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString(),
            durationMs = meta.extras?.getLong("durationMs") ?: 0L,
            thumbnailUrl = meta.artworkUri?.toString(),
            isExplicit = meta.extras?.getBoolean("isExplicit") ?: false,
            isOfficialUpload = meta.extras?.getBoolean("isOfficialUpload") ?: false,
            localUri = meta.extras?.getString("localUri"),
            audioFormat = meta.extras?.getString("audioFormat"),
            bitrateKbps = meta.extras?.getInt("bitrateKbps", 0)?.takeIf { it > 0 },
            sampleRateHz = meta.extras?.getInt("sampleRateHz", 0)?.takeIf { it > 0 }
        )
    }

    private fun trimUpcomingAutoplayItems(player: Player) {
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx !in 0 until player.mediaItemCount) return
        for (idx in (player.mediaItemCount - 1) downTo (currentIdx + 1)) {
            val id = player.getMediaItemAt(idx).mediaId
            if (id in autoplayIds) {
                player.removeMediaItem(idx)
                autoplayIds.remove(id)
            }
        }
    }

    private fun MediaItem?.matchesRewindSoundtrack(token: String?): Boolean =
        token != null && this?.mediaMetadata?.extras?.getString(REWIND_SOUNDTRACK_TOKEN) == token

    private companion object {
        const val REWIND_SOUNDTRACK_TOKEN = "yonsound_rewind_soundtrack_token"
        const val LOOKAHEAD_REFILL_THRESHOLD = 3
        const val TARGET_LOOKAHEAD_BUFFER = 8
        const val MIN_REFILL_BATCH = 4
        const val FAST_SKIP_THRESHOLD_MS = 20_000L
        const val SESSION_SAVE_INTERVAL_MS = 5_000L
        const val GAPLESS_PREFETCH_WINDOW_MS = 30_000L
    }
}
