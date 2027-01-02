package com.yonsound.engine.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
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
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.catalogMessage
import com.yonsound.engine.core.StreamOfflineException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.library.ListeningSessionTracker
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.radio.YonsoundQueueAdapter
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.queue.QueueDecision
import com.yonsound.queue.QueueOrigin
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
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Facade coordinating Media3 [MediaController] lifecycle, queue commands, and state synchronization
 * for [YonsoundEngineImpl].
 *
 * Delegates mapping to [PlaybackMediaMapper], audio DSP/timers to [PlaybackEffectsController],
 * persistence to [PlaybackSessionPersistence], and Smart Radio refill to [AutoplayQueueCoordinator].
 */
internal class YonsoundPlayback(
    private val appContext: Context,
    private val sourceProvider: MusicSourceProvider,
    private val library: YonsoundLibrary,
    private val scope: CoroutineScope,
    private val _flags: MutableStateFlow<EngineFlags>,
    private val _events: MutableSharedFlow<EngineEvent>,
    private val isReleased: () -> Boolean,
    sessionStore: PlaybackSessionStore? = null,
    private val onVerificationRequired: (trackId: String?, trackTitle: String?, reason: String) -> Unit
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

    private var lastNearEndPrefetchKey: String? = null
    private val selection = LatestPlaybackSelection()

    suspend fun select(block: suspend () -> Unit) = withContext(Dispatchers.Main.immediate) {
        selection.run(block)
    }

    private var connection: Deferred<MediaController>? = null
    private var controller: MediaController? = null
    private var positionPollJob: Job? = null
    private var trackedTrack: TrackItem? = null
    private var trackedDurationMs: Long = 0L
    private var trackedQueueItem: MediaItem? = null
    private data class QueueRemoval(
        val item: MediaItem,
        val index: Int,
        val previousOccurrence: String?,
        val followingOccurrence: String?
    )
    private var pendingQueueRemoval: QueueRemoval? = null
    private var rewindSoundtrackToken: String? = null
    private var failedPositionMs: Long? = null
    @Volatile
    private var lastOpenedStream: ResolvedStream? = null
    @Volatile
    private var pendingSelectedClient: String? = null
    private var lastRecordedOccurrence: String? = null
    private var autoRecoveryAttemptedKey: String? = null
    private var pendingShuffleTarget: Boolean? = null
    private var lastAudioMetaTrackId: String? = null
    private var snapshotTimeline: Timeline? = null
    private var snapshotQueue = emptyList<TrackItem>()
    private var snapshotOccurrences = emptyList<String?>()

    private val sessionTracker = ListeningSessionTracker { event ->
        libraryWrites.launch { library.recordListeningEvent(event) }
    }

    private fun recordPlayedAsync(track: TrackItem, occurrenceId: String?, force: Boolean = false) {
        if (!force && occurrenceId != null && occurrenceId == lastRecordedOccurrence) return
        lastRecordedOccurrence = occurrenceId
        libraryWrites.launch { library.recordPlayed(track) }
    }

    private val sessionPersistence = PlaybackSessionPersistence(
        sessionStore = sessionStore,
        flags = _flags
    )

    private val effects = PlaybackEffectsController(
        scope = scope,
        mainExecutor = mainExecutor,
        flags = _flags,
        events = _events,
        isActiveController = { controller === it },
        playerCommand = ::playerCommand,
        onPause = ::pause
    )

    private val autoplay = AutoplayQueueCoordinator(
        sourceProvider = sourceProvider,
        library = library,
        scope = scope,
        flags = _flags,
        playbackState = { _playbackState.value },
        queueEngineDelegate = lazy {
            YonsoundQueueAdapter.createQueueEngine(
                sourceProvider = sourceProvider,
                sessionProvider = { sessionProvider() },
                onResponseCookies = YonsoundSourceBridge::absorbAccountCookies
            )
        },
        localAudioManagerProvider = { localAudioManager },
        resolveHybridTrack = ::resolveHybridTrack,
        toMediaItem = { track, origin -> track.toMediaItem(queueOrigin = origin) },
        isActiveController = { controller === it },
        isReleased = isReleased,
        invalidateSnapshotTimeline = { snapshotTimeline = null },
        syncPlaybackSnapshot = ::syncPlaybackSnapshot,
        persistSession = { player, force -> persistSessionAsync(player, force) },
        playerCommand = ::playerCommand
    )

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
                sessionPersistence.restoreIfIdle(
                    player = connected,
                    resolveTrack = ::resolveHybridTrack,
                    toMediaItem = { track, origin -> track.toMediaItem(queueOrigin = origin) },
                    onRestoredContext = autoplay::restoreContext
                )
                autoplay.trimUpcomingAutoplayItemsIfDisabled(connected)
                updateFromPlayer(connected)
                effects.readSkipSilence(connected)
                effects.syncNormalizeAudio(connected, _flags.value.normalizeAudio)
                effects.readPreferredAudioDevice(connected)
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
        val effectiveArtistOnly = artistOnly || contextType == PlaybackContextType.ARTIST
        val isCollectionContext = effectiveArtistOnly || contextType == PlaybackContextType.ALBUM
        val origin = if (isCollectionContext) QueueOrigin.COLLECTION else QueueOrigin.DISPOSABLE
        val mediaItems = resolvedQueue.map { it.toMediaItem(queueOrigin = origin) }
        withContext(Dispatchers.Main.immediate) {
            val player = connectedPlayer()
            val safeIdx = startIndex.coerceIn(0, mediaItems.lastIndex)
            if (effectiveArtistOnly && !_flags.value.isPlaylistQueue && !_flags.value.isArtistQueue) {
                autoplay.preferredStandaloneAutoplay = _flags.value.autoplayEnabled
            }
            val restoreAutoplay = if (_flags.value.isPlaylistQueue || _flags.value.isArtistQueue) {
                autoplay.preferredStandaloneAutoplay
            } else {
                _flags.value.autoplayEnabled
            }
            autoplay.playlistContextTracks = if (isCollectionContext) resolvedQueue else emptyList()
            val resolvedTitle = contextTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (contextType == PlaybackContextType.RADIO) {
                    resolvedQueue.getOrNull(safeIdx)?.title?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            // Read the live timeline after connecting (including any restored session).
            val manualTail = if (contextType == PlaybackContextType.SEARCH) {
                QueueDecision.searchTail(
                    player.mediaItemCount, player.currentMediaItemIndex, mediaItems[safeIdx].mediaId,
                    originAt = { autoplay.originOf(player.getMediaItemAt(it)) },
                    idAt = { player.getMediaItemAt(it).mediaId }
                ).map { player.getMediaItemAt(it) }
            } else emptyList()
            startQueue(
                player = player,
                items = if (contextType == PlaybackContextType.SEARCH) listOf(mediaItems[safeIdx]) else mediaItems,
                manualTail = manualTail,
                startIndex = if (contextType == PlaybackContextType.SEARCH) 0 else safeIdx,
                startPositionMs = 0L,
                artistOnly = effectiveArtistOnly,
                playlistQueue = false,
                contextType = contextType,
                contextTitle = resolvedTitle,
                isRadioContinuation = false,
                autoplayOverride = if (effectiveArtistOnly) false else restoreAutoplay
            )
            resolvedQueue.getOrNull(safeIdx)?.let {
                recordPlayedAsync(it, player.currentMediaItem?.queueOccurrence)
            }
            prefetchNextTrack(state.value.queue, state.value.currentIndex)
            persistSessionAsync(player, force = true)
            autoplay.maybeExtendQueue(player, rewindSoundtrackToken)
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
        val mediaItems = resolvedQueue.map { it.toMediaItem(queueOrigin = QueueOrigin.COLLECTION) }
        withContext(Dispatchers.Main.immediate) {
            val player = connectedPlayer()
            val safeIdx = startIndex.coerceIn(0, mediaItems.lastIndex)
            if (!_flags.value.isPlaylistQueue && !_flags.value.isArtistQueue) {
                autoplay.preferredStandaloneAutoplay = _flags.value.autoplayEnabled
            }
            autoplay.playlistContextTracks = resolvedQueue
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
            resolvedQueue.getOrNull(safeIdx)?.let {
                recordPlayedAsync(it, player.currentMediaItem?.queueOccurrence)
            }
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
            recordPlayedAsync(track, player.currentMediaItem?.queueOccurrence)
        }
    }

    fun stopRewindSoundtrack(sessionId: String) {
        scope.launch {
            if (rewindSoundtrackToken != sessionId) return@launch
            rewindSoundtrackToken = null
            playerCommand {
                if (PlaybackMediaMapper.matchesRewindSoundtrack(currentMediaItem, sessionId)) {
                    autoplay.reset()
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
        autoplayOverride: Boolean? = null,
        manualTail: List<MediaItem> = emptyList()
    ) {
        failedPositionMs = null
        pendingQueueRemoval = null
        autoplay.reset()
        // Dragging a recommendation promotes just that occurrence, independent of its stored origin.
        manualTail.forEach(autoplay::markManualQueueItem)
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
        val timeline = if (manualTail.isEmpty()) items else items + manualTail
        sourceProvider.retainStreamPrefetches(
            (startIndex..startIndex + 2).mapNotNull { timeline.getOrNull(it)?.mediaId }.toSet()
        )
        player.setMediaItems(timeline, startIndex, startPositionMs)
        player.reanchorShuffleIfEnabled()
        player.prepare()
        player.play()
        updateFromPlayer(player)
    }

    private fun MediaController.reanchorShuffleIfEnabled(preserveExisting: Boolean = false) {
        if (!shuffleModeEnabled || mediaItemCount <= 1) return
        val cmd = SessionCommand(ACTION_REANCHOR_SHUFFLE, Bundle.EMPTY)
        if (availableSessionCommands.contains(cmd)) {
            val args = if (preserveExisting) {
                Bundle().apply { putBoolean(EXTRA_PRESERVE_SHUFFLE_ORDER, true) }
            } else {
                Bundle.EMPTY
            }
            sendCustomCommand(cmd, args)
        }
    }

    private fun persistSessionAsync(player: Player?, force: Boolean = false) {
        sessionPersistence.persistAsync(
            player = player,
            playbackState = _playbackState.value,
            currentFlags = _flags.value,
            originOf = autoplay::originOf,
            standaloneAutoplay = if (_flags.value.isPlaylistQueue || _flags.value.isArtistQueue) {
                autoplay.preferredStandaloneAutoplay
            } else _flags.value.autoplayEnabled,
            rewindSoundtrackToken = rewindSoundtrackToken,
            force = force
        )
    }

    private fun resolveHybridTrack(track: TrackItem): TrackItem =
        PlaybackMediaMapper.resolveHybridTrack(track, offlineDownloadManager, localAudioManager)

    private fun TrackItem.toMediaItem(
        rewindToken: String? = null,
        queueOrigin: QueueOrigin = QueueOrigin.UNKNOWN
    ): MediaItem = PlaybackMediaMapper.toMediaItem(
        this, offlineDownloadManager, localAudioManager, rewindToken, queueOrigin
    )

    private fun prefetchNextTrack(queue: List<TrackItem>, currentIndex: Int) {
        val quality = YonsoundSourceBridge.getQuality()
        for (offset in 1..2) {
            val next = queue.getOrNull(currentIndex + offset) ?: continue
            if (next.isLocal || offlineDownloadManager?.findDownloadedFile(next.id) != null) continue
            sourceProvider.prefetchStream(next.id, quality)
        }
    }

    private fun retainPlaybackWindow(player: Player) {
        val current = player.currentMediaItemIndex
        val keep = buildSet {
            player.currentMediaItem?.mediaId?.let(::add)
            val next = player.nextMediaItemIndex
            if (next in 0 until player.mediaItemCount) add(player.getMediaItemAt(next).mediaId)
            if (!player.shuffleModeEnabled && current >= 0 && current + 2 < player.mediaItemCount) {
                add(player.getMediaItemAt(current + 2).mediaId)
            }
        }
        sourceProvider.retainStreamPrefetches(keep)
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

    fun onStreamOpened(stream: ResolvedStream) {
        lastOpenedStream = stream
        pendingSelectedClient = null
        _flags.update {
            it.copy(
                routeHealth = it.routeHealth.copy(
                    lastSuccessfulClient = stream.sourceClient,
                    lastStreamUsedProxy = stream.identityId != null
                )
            )
        }
    }

    fun activeClientForTrack(trackId: String?): String? =
        pendingSelectedClient
            ?: lastOpenedStream?.takeIf { trackId == null || it.trackId == trackId }?.sourceClient
            ?: _flags.value.routeHealth.lastSuccessfulClient

    fun onNetworkChanged(online: Boolean) {
        if (!isReleased()) autoplay.onNetworkChanged(online, controller?.takeIf { it.isConnected }, rewindSoundtrackToken)
    }

    fun pause() = playerCommand(supersedeSelection = true) {
        autoplay.cancelRefill()
        pause()
        persistSessionAsync(this, force = true)
    }

    fun resume() = playerCommand {
        effects.onPlaybackResumed()
        if (_flags.value.radioRefillFailed) autoplay.cancelRefill()
        val retryPosition = failedPositionMs
        if (playerError != null || retryPosition != null) {
            performFullReload(
                preservePositionMs = retryPosition ?: currentPosition,
                forcePlay = true,
                invalidateRoute = false
            )
            autoplay.maybeExtendQueue(this, rewindSoundtrackToken)
            return@playerCommand
        } else if (mediaItemCount > 0 && playbackState == Player.STATE_IDLE) {
            prepare()
        } else if (mediaItemCount > 0 && playbackState == Player.STATE_ENDED) {
            seekTo(0L)
        }
        play()
        autoplay.maybeExtendQueue(this, rewindSoundtrackToken)
    }

    fun stop() = playerCommand(supersedeSelection = true) {
        autoplay.cancelRefill()
        sourceProvider.retainStreamPrefetches(emptySet())
        sessionTracker.flush()
        persistSessionAsync(this, force = true)
        failedPositionMs = null
        stop()
    }

    fun seekTo(positionMs: Long) = playerCommand { seekTo(positionMs.coerceAtLeast(0L)) }

    fun skipNext() = playerCommand(supersedeSelection = true) {
        val from = currentMediaItem?.queueOccurrence
        val target = nextMediaItemIndex.takeIf { it in 0 until mediaItemCount }?.let { getMediaItemAt(it).queueOccurrence }
        autoplay.pendingNext = if (from != null && target != null && playerError == null) from to target else null
        seekToNextMediaItem()
    }

    fun skipPrevious() = playerCommand(supersedeSelection = true) { seekToPreviousMediaItem() }

    private fun Player.indexOfOccurrence(id: String) =
        QueueDecision.occurrenceIndex(mediaItemCount, id) { getMediaItemAt(it).queueOccurrence }

    fun playQueueItem(occurrenceId: String) = playerCommand {
        playRow(indexOfOccurrence(occurrenceId) ?: return@playerCommand)
    }

    fun playQueueItem(index: Int, expectedTrackId: String) = playerCommand {
        if (index in 0 until mediaItemCount && getMediaItemAt(index).mediaId == expectedTrackId) playRow(index)
    }

    private fun Player.playRow(index: Int) {
        selection.cancel()
        autoplay.cancelRefill()
        autoplay.pendingNext = null
        failedPositionMs = null
        // Rebuilding with setMediaItems would lose manual promotions, mood and playlist ownership.
        seekTo(index, 0L)
        if (playbackState == Player.STATE_IDLE || playerError != null) prepare()
        play()
        syncPlaybackSnapshot(this)
        persistSessionAsync(this, force = true)
        autoplay.maybeExtendQueue(this, rewindSoundtrackToken)
    }

    fun addTracksToQueue(tracks: List<TrackItem>) = playerCommand {
        if (tracks.isEmpty()) return@playerCommand
        val items = tracks.map { resolveHybridTrack(it).toMediaItem(queueOrigin = QueueOrigin.MANUAL) }
        autoplay.cancelRefill()
        autoplay.trimUpcomingAutoplayItems(this)
        addMediaItems(items)
        afterQueueEdit()
    }

    fun playNextInQueue(track: TrackItem) = playerCommand {
        val resolved = resolveHybridTrack(track)
        val plan = QueueDecision.playNext(mediaItemCount, currentMediaItemIndex, resolved.id) {
            getMediaItemAt(it).mediaId
        }
        autoplay.cancelRefill()
        val existingIdx = plan.moveFrom
        if (existingIdx != null) {
            autoplay.markManualQueueItem(getMediaItemAt(existingIdx))
            if (existingIdx != plan.insertionIndex) moveMediaItem(existingIdx, plan.insertionIndex)
        } else {
            addMediaItem(plan.insertionIndex, resolved.toMediaItem(queueOrigin = QueueOrigin.MANUAL))
        }
        afterQueueEdit()
    }

    private fun Player.afterQueueEdit() {
        snapshotTimeline = null
        syncPlaybackSnapshot(this)
        retainPlaybackWindow(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
        autoplay.maybeExtendQueue(this, rewindSoundtrackToken)
    }

    fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) = playerCommand {
        moveRow(
            indexOfOccurrence(occurrenceId) ?: return@playerCommand,
            indexOfOccurrence(targetOccurrenceId) ?: return@playerCommand
        )
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playerCommand { moveRow(fromIndex, toIndex) }

    private fun Player.moveRow(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in 0 until mediaItemCount || toIndex !in 0 until mediaItemCount || fromIndex == toIndex) return
        autoplay.cancelRefill()
        autoplay.markManualQueueItem(getMediaItemAt(fromIndex))
        moveMediaItem(fromIndex, toIndex)
        afterQueueEdit()
    }

    fun removeFromQueue(occurrenceId: String) = playerCommand {
        removeRow(indexOfOccurrence(occurrenceId) ?: return@playerCommand)
    }

    fun removeFromQueue(index: Int) = playerCommand { removeRow(index) }

    private fun Player.removeRow(index: Int) {
        if (index !in 0 until mediaItemCount) return
        val removed = getMediaItemAt(index)
        val previous = if (index > 0) getMediaItemAt(index - 1).queueOccurrence else null
        val following = if (index + 1 < mediaItemCount) getMediaItemAt(index + 1).queueOccurrence else null
        pendingQueueRemoval = if ((index == 0 || previous != null) &&
            (index == mediaItemCount - 1 || following != null)
        ) {
            QueueRemoval(removed, index, previous, following)
        } else {
            null
        }
        val removedTrack = PlaybackMediaMapper.toTrackItemFallback(removed)
        autoplay.recordDismiss(removedTrack)
        removeMediaItem(index)
        if (mediaItemCount == 0) {
            autoplay.playlistContextTracks = emptyList()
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
        afterQueueEdit()
    }

    fun restoreQueueItem(track: TrackItem, originalIndex: Int) = playerCommand {
        val removal = pendingQueueRemoval ?: return@playerCommand
        if (removal.index == originalIndex && removal.item.mediaId == track.id) restoreRow(removal)
    }

    fun restoreQueueItem(occurrenceId: String) = playerCommand {
        val removal = pendingQueueRemoval ?: return@playerCommand
        if (removal.item.queueOccurrence == occurrenceId) restoreRow(removal)
    }

    private fun Player.restoreRow(removal: QueueRemoval) {
        pendingQueueRemoval = null
        val index = QueueDecision.undoIndex(mediaItemCount, removal.previousOccurrence, removal.followingOccurrence) {
            getMediaItemAt(it).queueOccurrence
        } ?: return
        autoplay.cancelRefill()
        autoplay.markManualQueueItem(removal.item)
        addMediaItem(index, removal.item)
        autoplay.undoDismiss(removal.item.mediaId)
        afterQueueEdit()
    }

    fun clearQueue() = playerCommand(supersedeSelection = true) {
        pendingQueueRemoval = null
        autoplay.reset()
        autoplay.playlistContextTracks = emptyList()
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
        val controller = this
        val toggleCommand = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
        executeShuffleToggle(
            enabled = enabled,
            currentEffectiveShuffle = pendingShuffleTarget ?: controller.shuffleModeEnabled,
            target = object : ShuffleToggleTarget {
                override val playWhenReady: Boolean get() = controller.playWhenReady
                override val mediaItemCount: Int get() = controller.mediaItemCount
                override val currentMediaItemIndex: Int get() = controller.currentMediaItemIndex
                override val supportsAnchoredShuffleCommand: Boolean
                    get() = controller.availableSessionCommands.contains(toggleCommand)

                override fun setShuffleMode(enabled: Boolean) {
                    pendingShuffleTarget = null
                    controller.shuffleModeEnabled = enabled
                }

                override fun sendAnchoredShuffleCommand(enabled: Boolean) {
                    pendingShuffleTarget = enabled
                    _flags.update { it.copy(isShuffleEnabled = enabled) }
                    val args = Bundle().apply { putBoolean(EXTRA_SHUFFLE_ENABLED, enabled) }
                    val future = controller.sendCustomCommand(toggleCommand, args)
                    future.addListener(
                        {
                            if (this@YonsoundPlayback.controller !== controller) return@addListener
                            val result = runCatching { future.get() }.getOrNull()
                            if (result?.resultCode != SessionResult.RESULT_SUCCESS && pendingShuffleTarget == enabled) {
                                pendingShuffleTarget = null
                                controller.shuffleModeEnabled = enabled
                                updateFromPlayer(controller)
                                prefetchUpcomingFromPlayer(controller)
                                persistSessionAsync(controller, force = true)
                            }
                        },
                        mainExecutor
                    )
                }

                override fun restorePlayWhenReady() {
                    controller.playWhenReady = true
                }

                override fun cancelAutoplayRefill() {
                    autoplay.cancelRefill()
                }

                override fun maybeExtendAutoplay() {
                    autoplay.maybeExtendQueue(controller, rewindSoundtrackToken)
                }
            }
        )
        updateFromPlayer(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun reloadCurrentTrackFull(
        preservePositionMs: Long? = null,
        forcePlay: Boolean = true,
        invalidateRoute: Boolean = false,
        preferredClient: String? = null
    ) = playerCommand {
        performFullReload(
            preservePositionMs = preservePositionMs,
            forcePlay = forcePlay,
            invalidateRoute = invalidateRoute,
            preferredClient = preferredClient,
            manualSwitch = false
        )
    }

    fun reloadIfInErrorOrStalled() = playerCommand {
        if (mediaItemCount <= 0) return@playerCommand
        val needsReload = playerError != null ||
            failedPositionMs != null ||
            _playbackState.value.status == PlaybackStatus.ERROR ||
            playbackState == Player.STATE_IDLE ||
            YonsoundSourceBridge.verificationPending
        if (!needsReload) return@playerCommand
        performFullReload(
            preservePositionMs = failedPositionMs ?: currentPosition,
            forcePlay = true,
            invalidateRoute = false
        )
    }

    fun selectStreamRoute(clientId: String) {
        val normalized = clientId.trim().uppercase()
        if (normalized.isEmpty()) return
        val trackId = _playbackState.value.currentTrack?.id
        // ROUTE-UI-01: set preferredClient, clear exclusions, evict audio cache, and reflect selection
        // synchronously BEFORE launching playerCommand so UI immediately shows the chosen route.
        pendingSelectedClient = normalized
        lastOpenedStream = null
        YonsoundSourceBridge.selectStreamRoute(trackId, normalized)
        _flags.update {
            it.copy(routeHealth = it.routeHealth.copy(lastSuccessfulClient = normalized))
        }
        playerCommand {
            performFullReload(
                preservePositionMs = null,
                forcePlay = true,
                invalidateRoute = false,
                preferredClient = normalized,
                manualSwitch = false
            )
        }
    }

    fun refreshCurrentStream(
        preservePositionMs: Long? = null,
        forcePlay: Boolean? = null,
        manualSwitch: Boolean = true
    ) = playerCommand {
        performFullReload(
            preservePositionMs = preservePositionMs,
            forcePlay = forcePlay,
            invalidateRoute = !manualSwitch,
            preferredClient = null,
            manualSwitch = manualSwitch
        )
    }

    private fun MediaController.performFullReload(
        preservePositionMs: Long? = null,
        forcePlay: Boolean? = true,
        invalidateRoute: Boolean = false,
        preferredClient: String? = null,
        manualSwitch: Boolean = false
    ) {
        val savedIdx = currentMediaItemIndex
        if (savedIdx !in 0 until mediaItemCount) return
        val currentItem = getMediaItemAt(savedIdx)
        val trackId = currentItem.mediaId
        val uriScheme = currentItem.localConfiguration?.uri?.scheme?.lowercase()
        val isLocalOrOffline = uriScheme == "content" ||
            uriScheme == "file" ||
            offlineDownloadManager?.findDownloadedFile(trackId) != null
        val savedPosMs = (preservePositionMs ?: failedPositionMs ?: currentPosition).coerceAtLeast(0L)
        val targetPlayWhenReady = forcePlay ?: playWhenReady
        if (isLocalOrOffline) {
            if (playerError != null || playbackState == Player.STATE_IDLE) {
                failedPositionMs = null
                val items = (0 until mediaItemCount).map { getMediaItemAt(it) }
                setMediaItems(items, savedIdx, savedPosMs)
                reanchorShuffleIfEnabled(preserveExisting = true)
                prepare()
                playWhenReady = targetPlayWhenReady
                if (targetPlayWhenReady) play()
                updateFromPlayer(this)
            }
            prefetchUpcomingFromPlayer(this)
            return
        }
        // Evict cached audio segments for this track to prevent audio/mp4 vs audio/webm container mismatch.
        YonsoundAudioCache.evictTrack(trackId)
        val quality = YonsoundSourceBridge.getQuality()
        when {
            preferredClient != null -> {
                YonsoundSourceBridge.selectStreamRoute(trackId, preferredClient)
                lastOpenedStream = null
            }
            manualSwitch -> {
                val activeClient = lastOpenedStream?.takeIf { it.trackId == trackId }?.sourceClient
                    ?: _flags.value.routeHealth.lastSuccessfulClient
                val switched = YonsoundSourceBridge.streamCoordinator.switchStreamRoute(trackId, activeClient)
                lastOpenedStream = null
                if (switched != null) {
                    pendingSelectedClient = switched
                    _flags.update {
                        it.copy(routeHealth = it.routeHealth.copy(lastSuccessfulClient = switched))
                    }
                }
            }
            invalidateRoute -> {
                lastOpenedStream?.takeIf { it.trackId == trackId }?.let { failing ->
                    sourceProvider.invalidateStream(quality, failing)
                    lastOpenedStream = null
                }
                sourceProvider.invalidateTrackStream(trackId)
            }
            else -> {
                sourceProvider.invalidateTrackStream(trackId)
            }
        }
        failedPositionMs = null
        val items = (0 until mediaItemCount).map { getMediaItemAt(it) }
        _flags.update {
            it.copy(
                activePlaybackBitrateKbps = null,
                activePlaybackSampleRateHz = null
            )
        }
        setMediaItems(items, savedIdx, savedPosMs)
        reanchorShuffleIfEnabled(preserveExisting = true)
        prepare()
        playWhenReady = targetPlayWhenReady
        if (targetPlayWhenReady) play()
        updateFromPlayer(this)
        prefetchUpcomingFromPlayer(this)
    }

    fun setRepeatMode(mode: RepeatMode) = playerCommand {
        val playerMode = PlaybackMediaMapper.toExoRepeatMode(mode)
        if (repeatMode != playerMode) autoplay.cancelRefill()
        repeatMode = playerMode
        updateFromPlayer(this)
        prefetchUpcomingFromPlayer(this)
        persistSessionAsync(this, force = true)
    }

    fun setAudioQuality(quality: AudioQuality, reloadCurrentTrack: Boolean = false, automatic: Boolean = false) {
        if (isReleased()) return
        YonsoundSourceBridge.setQuality(quality)
        lastNearEndPrefetchKey = null
        _flags.update { it.copy(preferredQuality = quality, automaticAudioQuality = automatic) }
        if (!reloadCurrentTrack) {
            mainHandler.post {
                val activeController = controller?.takeIf { it.isConnected }
                if (activeController != null) {
                    prefetchUpcomingFromPlayer(activeController)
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
            reanchorShuffleIfEnabled(preserveExisting = true)
            prepare()
            playWhenReady = wasPlayWhenReady
            prefetchUpcomingFromPlayer(this)
        }
    }

    fun setSkipSilence(enabled: Boolean) = playerCommand {
        effects.readSkipSilence(this, enabled)
    }

    fun setNormalizeAudio(enabled: Boolean) {
        if (isReleased()) return
        _flags.update { it.copy(normalizeAudio = enabled) }
        playerCommand {
            effects.syncNormalizeAudio(this, enabled)
        }
    }

    fun setSleepTimer(durationMinutes: Int?) = effects.setSleepTimer(durationMinutes)

    fun extendSleepTimer(addMinutes: Int = 5) = effects.extendSleepTimer(addMinutes)

    fun setSleepAtEndOfTrack(enabled: Boolean) = effects.setSleepAtEndOfTrack(enabled)

    fun setCrossfadeSeconds(seconds: Int) = effects.setCrossfadeSeconds(seconds)

    fun setEqPreset(preset: EqPreset) = effects.setEqPreset(preset)

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) = effects.setEqBandLevel(bandIndex, levelMb)

    fun setAutoplayEnabled(enabled: Boolean) {
        scope.launch {
            autoplay.setAutoplayEnabled(enabled, controller, rewindSoundtrackToken)
        }
    }

    fun setRadioMood(mood: RadioMood) =
        autoplay.setRadioMood(mood, rewindSoundtrackToken)

    fun selectQueueMoodChip(chip: QueueMoodChip) =
        autoplay.selectQueueMoodChip(chip, rewindSoundtrackToken)

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _flags.update { it.copy(playbackSpeed = clamped) }
        playerCommand {
            setPlaybackSpeed(clamped)
        }
    }

    suspend fun startRadio(seed: TrackItem, mood: RadioMood) {
        autoplay.preferredStandaloneAutoplay = true
        autoplay.playlistContextTracks = emptyList()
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

    fun setPreferredAudioDevice(deviceId: Int?) = playerCommand {
        effects.readPreferredAudioDevice(this, deviceId, apply = true)
    }

    private fun playerCommand(action: MediaController.() -> Unit) =
        playerCommand(supersedeSelection = false, action)

    private fun playerCommand(supersedeSelection: Boolean, action: MediaController.() -> Unit) {
        scope.launch {
            if (isReleased()) return@launch
            try {
                if (supersedeSelection) selection.cancel()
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
        effects.release()
        val cleanup = Runnable {
            selection.cancel()
            controller?.takeIf { it.isConnected }?.let { player ->
                syncPlaybackSnapshot(player)
                persistSessionAsync(player, force = true)
            }
            detachController()
            failedPositionMs = null
            _playbackState.value = PlaybackState()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else mainHandler.post(cleanup)
    }

    private fun detachController() {
        pendingQueueRemoval = null
        pendingShuffleTarget = null
        lastOpenedStream = null
        pendingSelectedClient = null
        autoRecoveryAttemptedKey = null
        autoplay.cancelRefill()
        sourceProvider.retainStreamPrefetches(emptySet())
        autoplay.pendingNext = null
        trackedQueueItem = null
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
        private var transitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            transitionReason = reason
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val transitioned = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
            val failed = player.playerError != null || failedPositionMs != null
            if (transitioned && player.playerError == null) {
                failedPositionMs = null
                autoRecoveryAttemptedKey = null
            } else if (player.playbackState == Player.STATE_READY && player.playerError == null) {
                autoRecoveryAttemptedKey = null
                if (player.isPlaying) {
                    YonsoundSourceBridge.verificationPending = false
                    YonsoundSourceBridge.verificationReason = null
                }
            }
            val previousTrack = trackedTrack
            val previousDurationMs = trackedDurationMs
            val previousItem = trackedQueueItem
            val previousOrigin = previousItem?.let(autoplay::originOf) ?: QueueOrigin.UNKNOWN
            val currentItem = player.currentMediaItem
            val occurrenceChanged = if (previousItem?.queueOccurrence != null || currentItem?.queueOccurrence != null) {
                previousItem?.queueOccurrence != currentItem?.queueOccurrence
            } else {
                previousItem?.mediaId != currentItem?.mediaId
            }
            // Scrubbing or restoring a late position is not a completed listen.
            val previousListenedMs = if (transitioned) sessionTracker.listenedMs(previousTrack?.id) else 0L
            val wasExplicitSkip = transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                autoplay.pendingNext?.let { (from, target) ->
                    from == previousItem?.queueOccurrence && target == currentItem?.queueOccurrence
                } == true
            updateFromPlayer(player)
            var forceSkipRefresh = false
            if (transitioned) {
                autoplay.pendingNext = null
                val snapshot = _playbackState.value
                forceSkipRefresh = autoplay.handleTrackTransitionFeedback(
                    player = player,
                    previousTrack = previousTrack,
                    currentTrack = snapshot.currentTrack,
                    previousDurationMs = previousDurationMs,
                    previousListenedMs = previousListenedMs,
                    wasExplicitSkip = wasExplicitSkip,
                    naturalEnd = transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                    failed = failed,
                    previousOrigin = previousOrigin,
                    occurrenceChanged = occurrenceChanged
                )
                trackedTrack = snapshot.currentTrack
                trackedDurationMs = snapshot.durationMs
                trackedQueueItem = player.currentMediaItem

                effects.handleSleepAtEndOfTrackOnTransition(
                    player,
                    isNaturalEnd = transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                )
                snapshot.currentTrack?.let {
                    val isRepeatOne = player.repeatMode == Player.REPEAT_MODE_ONE &&
                        transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                    if (player.repeatMode == Player.REPEAT_MODE_ONE ||
                        (occurrenceChanged && previousTrack?.id == it.id)
                    ) {
                        sessionTracker.onTrackRestarted(it, snapshot.durationMs, player.isPlaying)
                    }
                    recordPlayedAsync(
                        track = it,
                        occurrenceId = player.currentMediaItem?.queueOccurrence,
                        force = isRepeatOne
                    )
                }
                retainPlaybackWindow(player)
                if (!player.shuffleModeEnabled) prefetchNextTrack(snapshot.queue, snapshot.currentIndex)
                prefetchUpcomingFromPlayer(player)
                persistSessionAsync(player, force = true)
                _events.tryEmit(EngineEvent.TrackChanged(snapshot.currentTrack))
            } else if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                prefetchUpcomingFromPlayer(player)
                persistSessionAsync(player, force = true)
            }
            if (player.playbackState == Player.STATE_ENDED || player.playerError != null ||
                (!player.playWhenReady && events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED))
            ) {
                autoplay.cancelRefill()
            } else {
                autoplay.maybeExtendQueue(player, rewindSoundtrackToken, forceRefresh = forceSkipRefresh)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = controller ?: return
            val errorPosMs = player.currentPosition.coerceAtLeast(0L)
            failedPositionMs = errorPosMs
            val track = _playbackState.value.currentTrack
            val terminalError = generateSequence(error as Throwable?) { it.cause }
                .take(8)
                .filterIsInstance<TerminalStreamException>()
                .firstOrNull()
            val matchesCurrentTrack = terminalError == null ||
                terminalError.trackId == null ||
                track == null ||
                terminalError.trackId == track.id
            val isOfflineFailure = (matchesCurrentTrack && terminalError?.isOffline == true) ||
                hasOfflineCause(error) ||
                (_flags.value.isOffline && !YonsoundSourceBridge.isNetworkAvailable()) ||
                (terminalError == null && YonsoundSourceBridge.offlineErrorPending)
            if (isOfflineFailure) {
                YonsoundSourceBridge.offlineErrorPending = false
                YonsoundSourceBridge.verificationPending = false
                YonsoundSourceBridge.verificationReason = null
                pendingSelectedClient = null
                _events.tryEmit(
                    EngineEvent.Error(
                        "NO_INTERNET",
                        "Kamu sedang offline. Putar Musik Lokal, Unduhan Offline, atau lagu tersimpan di cache.",
                        true
                    )
                )
                return
            }
            val httpStatus = findHttpStatus(error)
            val activeClient = lastOpenedStream?.takeIf { it.trackId == track?.id }?.sourceClient
                ?: _flags.value.routeHealth.lastSuccessfulClient
            YonsoundDiagnostics.recordPlaybackDiagnostic(
                trackId = track?.id,
                trackTitle = track?.title,
                reason = httpStatus?.let { "HTTP $it" } ?: catalogMessage(error, "Pemutaran gagal"),
                httpStatus = httpStatus,
                activeClient = activeClient
            )
            pendingSelectedClient = null
            val needsVerification = (matchesCurrentTrack && terminalError?.verificationRequired == true) ||
                (terminalError == null && YonsoundSourceBridge.verificationPending)
            if (needsVerification) {
                val reason = terminalError?.verificationReason
                    ?: YonsoundSourceBridge.verificationReason
                    ?: "VERIFICATION_REQUIRED"
                YonsoundSourceBridge.verificationPending = false
                YonsoundSourceBridge.verificationReason = null
                onVerificationRequired(track?.id, track?.title, reason)
                return
            }
            // Clear stale cross-track flags if a different track errored cleanly.
            YonsoundSourceBridge.offlineErrorPending = false
            val recoveryKey = "${track?.id}:${player.currentMediaItem?.queueOccurrence}"
            val isContainerMismatch = generateSequence(error as Throwable?) { it.cause }
                .take(8)
                .any { it is StreamContainerMismatchException }
            if ((isParserException(error) || isContainerMismatch) && track != null) {
                YonsoundAudioCache.evictTrack(track.id)
                if (autoRecoveryAttemptedKey != recoveryKey) {
                    autoRecoveryAttemptedKey = recoveryKey
                    reloadCurrentTrackFull(
                        preservePositionMs = errorPosMs,
                        forcePlay = player.playWhenReady,
                        invalidateRoute = false
                    )
                    return
                }
            }
            if ((httpStatus == 403 || httpStatus == 410) && track != null && autoRecoveryAttemptedKey != recoveryKey) {
                autoRecoveryAttemptedKey = recoveryKey
                refreshCurrentStream(
                    preservePositionMs = errorPosMs,
                    forcePlay = player.playWhenReady,
                    manualSwitch = false
                )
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

    @OptIn(UnstableApi::class)
    private fun isParserException(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
        ) {
            return true
        }
        return generateSequence<Throwable>(error) { it.cause }.take(8).any { it is ParserException }
    }

    private fun hasOfflineCause(error: Throwable): Boolean =
        generateSequence(error) { it.cause }
            .take(8)
            .any { it is StreamOfflineException }

    @OptIn(UnstableApi::class)
    private fun findHttpStatus(error: Throwable): Int? =
        generateSequence(error) { it.cause }
            .take(8)
            .firstNotNullOfOrNull { (it as? HttpDataSource.InvalidResponseCodeException)?.responseCode }

    private fun updateFromPlayer(player: Player) {
        syncPlaybackSnapshot(player)
        val actualShuffle = player.shuffleModeEnabled
        if (pendingShuffleTarget == actualShuffle) pendingShuffleTarget = null
        val effectiveShuffle = pendingShuffleTarget ?: actualShuffle
        _flags.update {
            it.copy(
                isShuffleEnabled = effectiveShuffle,
                repeatMode = PlaybackMediaMapper.fromExoRepeatMode(player.repeatMode)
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
                        effects.applyCrossfadeTick(player, cfSec, dur, pos)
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
            autoplay.forgetMissingPromotions(player)
            val occurrences = ArrayList<String?>(player.mediaItemCount)
            (0 until player.mediaItemCount).map {
                val item = player.getMediaItemAt(it)
                occurrences.add(item.queueOccurrence)
                PlaybackMediaMapper.toTrackItemFallback(item)
            }.also {
                snapshotOccurrences = occurrences
                snapshotTimeline = player.currentTimeline
                snapshotQueue = it
            }
        }
        val currentIdx = player.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val currentTrack = queue.getOrNull(currentIdx)
        val resolvedDurationMs = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
            ?: (currentTrack?.durationMs?.coerceAtLeast(0L) ?: 0L)
        val posMs = player.currentPosition.coerceAtLeast(0L)
        if (currentTrack != null) {
            if (trackedTrack?.id != currentTrack.id ||
                trackedQueueItem?.queueOccurrence != player.currentMediaItem?.queueOccurrence
            ) {
                trackedTrack = currentTrack
                trackedQueueItem = player.currentMediaItem
                trackedDurationMs = resolvedDurationMs
            } else {
                if (resolvedDurationMs > 0L) trackedDurationMs = resolvedDurationMs
            }
        } else {
            trackedTrack = null
            trackedQueueItem = null
            trackedDurationMs = 0L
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
            queueOccurrenceIds = snapshotOccurrences,
            currentIndex = currentIdx,
            positionMs = posMs,
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
            durationMs = resolvedDurationMs
        )
        val isLocalNow = currentTrack?.isLocal == true
        val trackFormatNow = currentTrack?.audioFormat
        val currentFlags = _flags.value
        val isRadioContinuationNow = currentFlags.playbackContextType != PlaybackContextType.RADIO &&
            player.currentMediaItem?.let(autoplay::originOf) == QueueOrigin.AUTOPLAY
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

    private companion object {
        const val GAPLESS_PREFETCH_WINDOW_MS = 30_000L
        val libraryWrites = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}

internal interface ShuffleToggleTarget {
    val playWhenReady: Boolean
    val mediaItemCount: Int
    val currentMediaItemIndex: Int
    val supportsAnchoredShuffleCommand: Boolean
    fun setShuffleMode(enabled: Boolean)
    fun sendAnchoredShuffleCommand(enabled: Boolean)
    fun restorePlayWhenReady()
    fun cancelAutoplayRefill()
    fun maybeExtendAutoplay()
}

internal fun executeShuffleToggle(
    enabled: Boolean,
    currentEffectiveShuffle: Boolean,
    target: ShuffleToggleTarget
) {
    val wasPlayWhenReady = target.playWhenReady
    val changed = currentEffectiveShuffle != enabled
    if (enabled && changed) {
        target.cancelAutoplayRefill()
    }
    if (changed && target.supportsAnchoredShuffleCommand && (target.mediaItemCount > 1 || !enabled)) {
        target.sendAnchoredShuffleCommand(enabled)
    } else {
        target.setShuffleMode(enabled)
    }
    if (wasPlayWhenReady && !target.playWhenReady) {
        target.restorePlayWhenReady()
    }
    if (changed) {
        target.maybeExtendAutoplay()
    }
}
