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
import com.yonsound.queue.QueueBatch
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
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
    private val recovery = RefillRecovery()

    fun onNetworkChanged(online: Boolean, player: Player?, rewindToken: String?) {
        if (recovery.networkChanged(online) && player != null) retryAfterReconnect(player, rewindToken)
    }

    private fun retryAfterReconnect(player: Player, rewindToken: String?) {
        if (isReleased() || !isActiveController(player) || autoplayAttempt != refillAnchor(player) ||
            !canExtendQueue(player, rewindToken)
        ) return
        maybeExtendQueue(player, rewindToken, reconnect = true)
    }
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
        recovery.cancel()
        val previous = autoplayJob
        autoplayJob = null
        autoplayAttempt = null
        previous?.cancel()
        flags.update { it.copy(isRadioRefreshing = false, radioRefillFailed = false) }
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

    private fun remainingUpcomingInPlayOrder(player: Player): Int {
        if (!player.shuffleModeEnabled) {
            return (player.mediaItemCount - 1 - player.currentMediaItemIndex).coerceAtLeast(0)
        }
        val timeline = player.currentTimeline
        var idx = player.currentMediaItemIndex
        if (idx !in 0 until player.mediaItemCount || timeline.isEmpty) return 0
        var count = 0
        val maxCheck = LOOKAHEAD_REFILL_THRESHOLD + 2
        val visited = HashSet<Int>(maxCheck + 1)
        visited.add(idx)
        while (count < maxCheck) {
            val next = timeline.getNextWindowIndex(idx, player.repeatMode, /* shuffleModeEnabled = */ true)
            if (next == androidx.media3.common.C.INDEX_UNSET || !visited.add(next)) break
            count++
            idx = next
        }
        return count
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
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) return false
        return QueueDecision.refillAllowed(
            size = player.mediaItemCount,
            current = player.currentMediaItemIndex,
            playingIntent = player.playWhenReady,
            looping = player.repeatMode != Player.REPEAT_MODE_OFF,
            shuffled = player.shuffleModeEnabled,
            forced = forceRefresh,
            lookaheadThreshold = LOOKAHEAD_REFILL_THRESHOLD,
            remainingInOrder = remainingUpcomingInPlayOrder(player),
            allowShuffled = true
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
        forceRefresh: Boolean = false,
        reconnect: Boolean = false
    ) {
        if (!canExtendQueue(player, rewindSoundtrackToken, forceRefresh) || autoplayJob?.isActive == true) return
        val snapshot = playbackState()
        val current = snapshot.currentTrack ?: return
        val currentFlags = flags.value
        val mood = currentFlags.radioMood
        val activeChip = currentFlags.activeMoodChipId?.let { activeId ->
            currentFlags.availableMoodChips.firstOrNull { it.id == activeId }
        }
        val remainingUpcoming = remainingUpcomingInPlayOrder(player)
        val desiredCount = if (forceRefresh) {
            TARGET_LOOKAHEAD_BUFFER
        } else {
            (TARGET_LOOKAHEAD_BUFFER - remainingUpcoming).coerceIn(MIN_REFILL_BATCH, TARGET_LOOKAHEAD_BUFFER)
        }
        val attempt = refillAnchor(player) ?: return
        if (attempt.index != snapshot.currentIndex || player.currentMediaItem?.mediaId != current.id) return
        if (!forceRefresh && !reconnect && autoplayAttempt == attempt) return

        val seed = if (forceRefresh) {
            current
        } else {
            val origin = player.currentMediaItem?.let(::originOf)
            val search = currentFlags.playbackContextType == PlaybackContextType.SEARCH
            // Manual choices following a search should not silently replace its radio seed.
            val selected = snapshot.queue.firstOrNull()?.takeIf {
                search && player.getMediaItemAt(0).queueOrigin == QueueOrigin.DISPOSABLE
            }
            selected ?: autoplaySeed?.takeIf { origin == QueueOrigin.AUTOPLAY || current.id == it.id } ?: current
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
        val cursor = if (forceRefresh || reconnect) null else autoplayContinuationToken
        val mixId = if (forceRefresh || reconnect) null else autoplayAutomixPlaylistId
        recovery.begin(isRecovery = reconnect)
        flags.update { it.copy(isRadioRefreshing = true, radioRefillFailed = false) }
        // Register the owner before starting: Main.immediate may run before launch returns.
        val ticket = refillGate.start(attempt)
        val request = scope.launch(start = CoroutineStart.LAZY) {
            var empty = false
            try {
                val context = withContext(Dispatchers.Default) {
                    // Resolve each local anchor once. One slow search no longer delays the other
                    // anchors, and no more than three lookups run for an entire refill.
                    val bridged = (sequenceOf(seed, current) + activePlaylistContext.asSequence())
                        .filter { LocalAudioMetadataUtils.isLocalTrackId(it.id) }
                        .distinctBy { it.id }
                        .take(3)
                        .map { track -> async { track.id to resolveSeedForAutoplay(track) } }
                        .toList().awaitAll().toMap()
                    if (bridged.isNotEmpty()) withContext(Dispatchers.IO) {
                        val manager = localAudioManagerProvider()
                        for ((localId, track) in bridged) {
                            if (localId != track.id) manager?.saveBridgedYtId(localId, track.id)
                        }
                    }
                    val bridgedSeed = bridged[seed.id] ?: seed
                    val bridgedCurrent = bridged[current.id] ?: current
                    val bridgedPlaylistContext = activePlaylistContext.map { bridged[it.id] ?: it }
                    QueueContext(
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
                }
                val batch = loadAutoplayBatch(
                    context = context,
                    canRetry = {
                        !reconnect && remainingUpcoming == 0 && !isReleased() && isActiveController(player) &&
                            refillGate.permits(ticket, refillAnchor(player)) &&
                            canExtendQueue(player, rewindSoundtrackToken)
                    },
                    fetch = { withContext(Dispatchers.Default) { queueEngine.nextBatch(it) } }
                )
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
                    // Continuation pages may omit the active filter. Retain its parameters
                    // until the listener explicitly selects something else.
                    val chips = if (activeChip != null && mappedChips.none { it.id == activeChip.id }) {
                        mappedChips + activeChip.copy(isSelected = true)
                    } else mappedChips
                    flags.update { it.copy(availableMoodChips = chips) }
                }

                val existingIds = snapshot.queue.mapTo(HashSet()) { it.id }
                val next = batch.tracks
                    .filter { YonsoundSourceBridge.isTrackId(it.id) && existingIds.add(it.id) }
                    .map { resolveHybridTrack(it.toTrackItem()) }

                if (next.isEmpty()) {
                    empty = true
                    return@launch
                }
                val oldCount = player.mediaItemCount
                player.addMediaItems(next.map { toMediaItem(it, QueueOrigin.AUTOPLAY) })
                if (player.shuffleModeEnabled && player is MediaController) {
                    val appendCmd = androidx.media3.session.SessionCommand(
                        ACTION_APPEND_SHUFFLED_TAIL,
                        android.os.Bundle.EMPTY
                    )
                    if (player.availableSessionCommands.contains(appendCmd)) {
                        val args = android.os.Bundle().apply { putInt(EXTRA_OLD_QUEUE_SIZE, oldCount) }
                        player.sendCustomCommand(appendCmd, args)
                    }
                }
                syncPlaybackSnapshot(player)
                persistSession(player, true)
                val quality = YonsoundSourceBridge.getQuality()
                // Do not warm distant generated songs in front of the manual upcoming queue.
                next.take((2 - remainingUpcoming).coerceAtLeast(0)).filterNot { it.isLocal }
                    .forEach { sourceProvider.prefetchStream(it.id, quality) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                empty = true
                YonsoundDiagnostics.failure(DiagnosticOperation.AUTOPLAY, error)
            } finally {
                if (refillGate.finish(ticket)) {
                    autoplayJob = null
                    val failed = empty && !isReleased() && isActiveController(player) &&
                        attempt == refillAnchor(player) && canExtendQueue(player, rewindSoundtrackToken, forceRefresh)
                    flags.update { it.copy(isRadioRefreshing = false, radioRefillFailed = failed) }
                    if (recovery.finish(failed)) retryAfterReconnect(player, rewindSoundtrackToken)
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
        return if (found == null) track else track.copy(id = found.id)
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
            // Disabling autoplay also removes recommendations already buffered in Media3.
            // The playhead, history, collection and manually promoted items retain their slots.
            activeController?.takeIf { it.isConnected }?.let { player ->
                trimUpcomingAutoplayItems(player)
                invalidateSnapshotTimeline()
                syncPlaybackSnapshot(player)
            }
        } else {
            // Preserve all remaining playlist/artist tracks intact; only append when approaching the end
            activeController?.takeIf { it.isConnected }?.let { maybeExtendQueue(it, rewindSoundtrackToken) }
        }
        persistSession(activeController, true)
    }

    fun trimUpcomingAutoplayItemsIfDisabled(player: MediaController) {
        if (isReleased() || flags.value.autoplayEnabled) return
        trimUpcomingAutoplayItems(player)
        invalidateSnapshotTimeline()
        syncPlaybackSnapshot(player)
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
        val removals = QueueDecision.trimUpcoming(player.mediaItemCount, player.currentMediaItemIndex, replaceDisposable) {
            originOf(player.getMediaItemAt(it))
        }
        // One Media3 command per contiguous run, working backwards to preserve indices.
        var i = 0
        while (i < removals.size) {
            val end = removals[i] + 1
            while (i < removals.lastIndex && removals[i + 1] == removals[i] - 1) i++
            player.removeMediaItems(removals[i], end)
            i++
        }
    }

    private companion object {
        const val LOOKAHEAD_REFILL_THRESHOLD = 3
        const val TARGET_LOOKAHEAD_BUFFER = 8
        const val MIN_REFILL_BATCH = 4
    }
}

private fun EngineFlags.hasCollectionQueue(): Boolean =
    isPlaylistQueue || isArtistQueue || playbackContextType == PlaybackContextType.ALBUM

/** A final song has no next transition to trigger another refill after a transient outage. */
internal suspend fun loadAutoplayBatch(
    context: QueueContext,
    canRetry: () -> Boolean,
    fetch: suspend (QueueContext) -> QueueBatch
): QueueBatch {
    val first = fetch(context)
    if (first.tracks.isNotEmpty() || !canRetry()) return first
    delay(3_000L)
    if (!canRetry()) return first
    val retry = fetch(context.copy(continuationToken = null, automixPlaylistId = null))
    return retry.copy(availableMoodChips = retry.availableMoodChips.ifEmpty { first.availableMoodChips })
}
