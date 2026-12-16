package com.yonsound.engine.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.library.YonsoundLibrary
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.LocalAudioMetadataUtils
import com.yonsound.engine.radio.YonsoundQueueAdapter
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodChip
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodMode
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueMoodOption
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueTrack
import com.yonsound.engine.radio.YonsoundQueueAdapter.toTrackItem
import com.yonsound.queue.QueueContext
import com.yonsound.queue.QueueDecision
import com.yonsound.queue.QueueFeedbackEvent
import com.yonsound.queue.QueueOrigin
import com.yonsound.queue.QueueRecommendationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates Smart Radio / Autoplay lookahead queue extension, mood chips,
 * fast-skip / completion telemetry to [QueueRecommendationEngine], and local-to-YT seed bridging.
 */
internal class AutoplayQueueCoordinator(
    private val sourceProvider: MusicSourceProvider,
    private val library: YonsoundLibrary,
    private val scope: CoroutineScope,
    private val flags: MutableStateFlow<EngineFlags>,
    private val playbackState: () -> PlaybackState,
    queueEngineDelegate: Lazy<QueueRecommendationEngine>,
    private val localAudioManagerProvider: () -> LocalAudioLibraryManager?,
    private val resolveHybridTrack: (TrackItem) -> TrackItem,
    private val toMediaItem: (TrackItem, QueueOrigin) -> MediaItem,
    private val isActiveController: (Player) -> Boolean,
    private val isReleased: () -> Boolean,
    private val invalidateSnapshotTimeline: () -> Unit,
    private val syncPlaybackSnapshot: (Player) -> Unit,
    private val persistSession: (Player?, Boolean) -> Unit,
    private val playerCommand: (MediaController.() -> Unit) -> Unit
) {
    private val queueEngine by queueEngineDelegate
    private var autoplayJob: Job? = null
    private var autoplaySeed: TrackItem? = null
    private var autoplayAttempt: QueueDecision.RefillAnchor? = null
    private val refillGate = QueueDecision.RefillGate()
    private var autoplayContinuationToken: String? = null
    private var autoplayAutomixPlaylistId: String? = null
    // An explicit UI edit can promote a single occurrence without replacing/restarting its MediaItem.
    private val manualOccurrences = mutableSetOf<String>()
    var playlistContextTracks: List<TrackItem> = emptyList()
    var preferredStandaloneAutoplay: Boolean = flags.value.autoplayEnabled
    var pendingNext: Pair<String, String>? = null

    fun markManualQueueItem(item: MediaItem) {
        item.queueOccurrence?.let { manualOccurrences.add(it) }
    }

    fun originOf(item: MediaItem): QueueOrigin =
        if (item.queueOccurrence in manualOccurrences) QueueOrigin.MANUAL else item.queueOrigin

    fun forgetMissingPromotions(player: Player) {
        if (manualOccurrences.isEmpty()) return
        val liveKeys = (0 until player.mediaItemCount).mapNotNullTo(HashSet()) {
            player.getMediaItemAt(it).queueOccurrence
        }
        manualOccurrences.retainAll(liveKeys)
    }

    fun restoreContext(restoredPlaylistContext: List<TrackItem>, restoredStandaloneAutoplay: Boolean?) {
        playlistContextTracks = restoredPlaylistContext
        if (restoredStandaloneAutoplay != null) {
            preferredStandaloneAutoplay = restoredStandaloneAutoplay
        }
    }

    /** Queue edits own the timeline. A previous request must not append or clear a new spinner. */
    fun cancelRefill() {
        refillGate.cancel()
        val previous = autoplayJob
        autoplayJob = null
        autoplayAttempt = null
        previous?.cancel()
        if (flags.value.isRadioRefreshing) flags.update { it.copy(isRadioRefreshing = false) }
    }

    fun reset(resetChips: Boolean = true) {
        cancelRefill()
        autoplaySeed = null
        autoplayContinuationToken = null
        autoplayAutomixPlaylistId = null
        manualOccurrences.clear()
        pendingNext = null
        queueEngine.resetSession()
        flags.update {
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

    fun recordDismiss(track: TrackItem) {
        cancelRefill()
        queueEngine.recordDismiss(track.toQueueTrack())
    }

    fun undoDismiss(trackId: String) = queueEngine.undoDismiss(trackId)

    fun handleTrackTransitionFeedback(
        player: Player,
        previousTrack: TrackItem?,
        currentTrack: TrackItem?,
        previousDurationMs: Long,
        previousListenedMs: Long,
        wasExplicitSkip: Boolean,
        naturalEnd: Boolean,
        failed: Boolean,
        previousOrigin: QueueOrigin,
        occurrenceChanged: Boolean
    ): Boolean {
        var forceSkipRefresh = false
        if (occurrenceChanged) cancelRefill()
        if (occurrenceChanged && previousTrack != null && currentTrack != null) {
            val feedback = QueueDecision.feedback(
                origin = previousOrigin,
                listenedMs = previousListenedMs,
                durationMs = previousDurationMs,
                explicitNext = wasExplicitSkip,
                naturalEnd = naturalEnd,
                enabled = flags.value.autoplayEnabled,
                failed = failed
            )
            if (feedback == QueueFeedbackEvent.SKIPPED_FAST) {
                queueEngine.recordSkip(previousTrack.toQueueTrack(), previousListenedMs)
                if (queueEngine.consumeSkipRefreshSignal() &&
                    player.repeatMode == Player.REPEAT_MODE_OFF && !player.shuffleModeEnabled
                ) {
                    trimUpcomingAutoplayItems(player)
                    autoplayContinuationToken = null
                    autoplayAutomixPlaylistId = null
                    invalidateSnapshotTimeline()
                    syncPlaybackSnapshot(player)
                    forceSkipRefresh = true
                }
            } else if (feedback == QueueFeedbackEvent.COMPLETED) {
                queueEngine.recordCompletion(
                    previousTrack.toQueueTrack(),
                    previousListenedMs,
                    previousDurationMs
                )
            } else {
                // A normal listen between quick skips breaks the consecutive-skip streak.
                queueEngine.breakSkipStreak()
            }
        }
        return forceSkipRefresh
    }

    fun canExtendQueue(
        player: Player,
        rewindSoundtrackToken: String?,
        forceRefresh: Boolean = false
    ): Boolean {
        if (!flags.value.isRadioActive ||
            PlaybackMediaMapper.matchesRewindSoundtrack(player.currentMediaItem, rewindSoundtrackToken) ||
            player.playerError != null ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_IDLE
        ) return false
        return QueueDecision.refillAllowed(
            size = player.mediaItemCount,
            current = player.currentMediaItemIndex,
            playingIntent = player.playWhenReady,
            looping = player.repeatMode != Player.REPEAT_MODE_OFF,
            shuffled = player.shuffleModeEnabled,
            forced = forceRefresh,
            lookaheadThreshold = LOOKAHEAD_REFILL_THRESHOLD
        )
    }

    private fun refillAnchor(player: Player): QueueDecision.RefillAnchor? {
        val item = player.currentMediaItem ?: return null
        val currentFlags = flags.value
        return QueueDecision.RefillAnchor(
            occurrence = item.queueOccurrence ?: item.mediaId,
            index = player.currentMediaItemIndex,
            size = player.mediaItemCount,
            mood = currentFlags.radioMood.name,
            chip = currentFlags.activeMoodChipId
        )
    }

    fun maybeExtendQueue(
        player: Player,
        rewindSoundtrackToken: String?,
        forceRefresh: Boolean = false
    ) {
        if (!canExtendQueue(player, rewindSoundtrackToken, forceRefresh) || autoplayJob?.isActive == true) return
        val snapshot = playbackState()
        val current = snapshot.currentTrack ?: return
        val currentFlags = flags.value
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
        val attempt = refillAnchor(player) ?: return
        if (attempt.index != snapshot.currentIndex || player.currentMediaItem?.mediaId != current.id) return
        if (!forceRefresh && autoplayAttempt == attempt) return

        val seed = if (forceRefresh) {
            current
        } else {
            val generated = player.currentMediaItem?.let(::originOf) == QueueOrigin.AUTOPLAY
            autoplaySeed?.takeIf { generated || current.id == it.id } ?: current
        }
        autoplaySeed = seed
        autoplayAttempt = attempt

        val lib = library.state.value
        val history = library.listeningHistory.value
        val sessionHistory = if (forceRefresh) {
            lib.recentTracks.take(6)
        } else {
            lib.recentTracks.take(20)
        }
        val activePlaylistContext = if (currentFlags.hasCollectionQueue()) {
            playlistContextTracks
        } else {
            emptyList()
        }
        val cursor = if (forceRefresh) null else autoplayContinuationToken
        val mixId = if (forceRefresh) null else autoplayAutomixPlaylistId
        if (forceRefresh) {
            flags.update { it.copy(isRadioRefreshing = true) }
        }
        // Register the owner before starting: Main.immediate may run before launch returns.
        val ticket = refillGate.start(attempt)
        val request = scope.launch(start = CoroutineStart.LAZY) {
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
                val batch = withContext(Dispatchers.Default) {
                    val context = QueueContext(
                        seedTrack = bridgedSeed.toQueueTrack(),
                        currentTrack = bridgedCurrent.toQueueTrack(),
                        sessionHistory = sessionHistory.asReversed().map { it.toQueueTrack() },
                        currentQueue = snapshot.queue.map { it.toQueueTrack() },
                        activeMoodMode = mood.toQueueMoodMode(),
                        activeMoodChip = activeChip?.toQueueMoodOption(),
                        continuationToken = cursor,
                        automixPlaylistId = mixId,
                        tasteProfile = YonsoundQueueAdapter.buildTasteProfile(lib, history, anchors = buildSet {
                            add(bridgedSeed.id)
                            add(bridgedCurrent.id)
                            sessionHistory.take(3).forEach { add(it.id) }
                            bridgedPlaylistContext.take(40).forEach { add(it.id) }
                        }),
                        desiredCount = desiredCount,
                        playlistContextTracks = bridgedPlaylistContext.map { it.toQueueTrack() }
                    )
                    queueEngine.nextBatch(context)
                }
                ensureActive()
                if (isReleased() || !isActiveController(player) ||
                    !refillGate.permits(ticket, refillAnchor(player))
                ) return@launch
                if (!canExtendQueue(player, rewindSoundtrackToken, forceRefresh)) {
                    autoplayAttempt = null
                    return@launch
                }

                autoplayContinuationToken = batch.continuationToken
                autoplayAutomixPlaylistId = batch.automixPlaylistId

                if (batch.availableMoodChips.isNotEmpty()) {
                    val selectedId = flags.value.activeMoodChipId
                    // Never let YT Music's default `isSelected = true` ("Semua"/"All") hijack
                    // activeMoodChipId back when the user is using a RadioMood (e.g. Seirama/Santai/Energi).
                    val mappedChips = batch.availableMoodChips.map { option ->
                        option.toQueueMoodChip().copy(isSelected = selectedId != null && option.id == selectedId)
                    }
                    val resolvedActiveId = selectedId?.takeIf { id -> mappedChips.any { it.id == id } }
                    flags.update {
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
                    .filter { existingIds.add(it.id) }

                if (next.isEmpty()) return@launch
                val insertAt = player.mediaItemCount
                val resume = player.playWhenReady && player.playbackState == Player.STATE_ENDED
                player.addMediaItems(next.map { toMediaItem(it, QueueOrigin.AUTOPLAY) })
                syncPlaybackSnapshot(player)
                persistSession(player, true)
                val quality = YonsoundSourceBridge.getQuality()
                // Do not warm distant generated songs in front of the manual upcoming queue.
                next.take((2 - remainingUpcoming).coerceAtLeast(0)).filterNot { it.isLocal }
                    .forEach { sourceProvider.prefetchStream(it.id, quality) }
                if (resume) {
                    player.seekTo(insertAt, 0L)
                    player.play()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                YonsoundDiagnostics.failure(DiagnosticOperation.AUTOPLAY, error)
            } finally {
                if (refillGate.finish(ticket)) {
                    autoplayJob = null
                    if (forceRefresh) flags.update { it.copy(isRadioRefreshing = false) }
                }
            }
        }
        autoplayJob = request
        request.start()
    }

    private suspend fun resolveSeedForAutoplay(track: TrackItem): TrackItem {
        if (!LocalAudioMetadataUtils.isLocalTrackId(track.id)) return track
        val manager = localAudioManagerProvider()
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
        val found = withTimeoutOrNull(2_000L) {
            withContext(Dispatchers.IO) {
                try {
                    sourceProvider.searchTracks(query, limit = 5)
                        .firstOrNull { !LocalAudioMetadataUtils.isLocalTrackId(it.id) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
        if (found != null) {
            manager?.saveBridgedYtId(track.id, found.id)
            return track.copy(id = found.id)
        }
        return track
    }

    fun setAutoplayEnabled(
        enabled: Boolean,
        activeController: MediaController?,
        rewindSoundtrackToken: String?
    ) {
        if (isReleased()) return
        if (!flags.value.isPlaylistQueue && !flags.value.isArtistQueue) {
            preferredStandaloneAutoplay = enabled
        }
        flags.update { it.copy(autoplayEnabled = enabled) }
        if (!enabled) {
            cancelRefill()
            pendingNext = null
            autoplaySeed = null
            autoplayContinuationToken = null
            autoplayAutomixPlaylistId = null
            queueEngine.resetSession()
        } else {
            // Preserve all remaining playlist/artist tracks intact; only append when approaching the end
            activeController?.takeIf { it.isConnected }?.let { maybeExtendQueue(it, rewindSoundtrackToken) }
        }
        persistSession(activeController, true)
    }

    fun setRadioMood(mood: RadioMood, rewindSoundtrackToken: String?) {
        if (isReleased()) return
        val inCollection = flags.value.hasCollectionQueue()
        flags.update {
            it.copy(
                radioMood = mood,
                autoplayEnabled = true,
                activeMoodChipId = null,
                availableMoodChips = it.availableMoodChips.map { chip -> chip.copy(isSelected = false) }
            )
        }
        refreshMood(inCollection, rewindSoundtrackToken)
    }

    fun selectQueueMoodChip(chip: QueueMoodChip, rewindSoundtrackToken: String?) {
        if (isReleased()) return
        val toggleOff = flags.value.activeMoodChipId == chip.id
        val targetChipId = if (toggleOff) null else chip.id
        val inCollection = flags.value.hasCollectionQueue()
        flags.update { current ->
            val updatedChips = if (current.availableMoodChips.any { it.id == chip.id }) {
                current.availableMoodChips.map { item ->
                    item.copy(isSelected = item.id == targetChipId)
                }
            } else if (targetChipId != null) {
                current.availableMoodChips.map { it.copy(isSelected = false) } + chip.copy(isSelected = true)
            } else {
                current.availableMoodChips.map { it.copy(isSelected = false) }
            }
            current.copy(
                autoplayEnabled = true,
                activeMoodChipId = targetChipId,
                availableMoodChips = updatedChips
            )
        }
        refreshMood(inCollection, rewindSoundtrackToken)
    }

    private fun refreshMood(inCollection: Boolean, rewindSoundtrackToken: String?) {
        cancelRefill()
        autoplayContinuationToken = null
        autoplayAutomixPlaylistId = null
        playerCommand {
            cancelRefill()
            if (inCollection) {
                // Keep remaining playlist/artist tracks intact; only trim appended autoplay items.
                trimUpcomingAutoplayItems(this)
            } else {
                // Replace disposable shelf/search/mix/radio upcoming items while keeping any
                // manually queued ("Play Next" / "Add to Queue" / dragged) items intact.
                if (repeatMode != Player.REPEAT_MODE_OFF) repeatMode = Player.REPEAT_MODE_OFF
                if (shuffleModeEnabled) shuffleModeEnabled = false
                trimUpcomingNonManualItems(this)
            }
            invalidateSnapshotTimeline()
            syncPlaybackSnapshot(this)
            persistSession(this, true)
            maybeExtendQueue(this, rewindSoundtrackToken, forceRefresh = true)
        }
    }

    fun trimUpcomingAutoplayItems(player: Player) = trimUpcoming(player, replaceDisposable = false)

    private fun trimUpcomingNonManualItems(player: Player) = trimUpcoming(player, replaceDisposable = true)

    private fun trimUpcoming(player: Player, replaceDisposable: Boolean) {
        QueueDecision.trimUpcoming(player.mediaItemCount, player.currentMediaItemIndex, replaceDisposable) {
            originOf(player.getMediaItemAt(it))
        }.forEach { player.removeMediaItem(it) }
    }

    private companion object {
        const val LOOKAHEAD_REFILL_THRESHOLD = 3
        const val TARGET_LOOKAHEAD_BUFFER = 8
        const val MIN_REFILL_BATCH = 4
    }
}

private fun EngineFlags.hasCollectionQueue(): Boolean =
    isPlaylistQueue || isArtistQueue || playbackContextType == PlaybackContextType.ALBUM
