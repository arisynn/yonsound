package com.yonsound.engine.playback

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
    private val toMediaItem: (TrackItem) -> androidx.media3.common.MediaItem,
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
    private var autoplayAttempt: Pair<Int, String>? = null
    private var autoplayContinuationToken: String? = null
    private var autoplayAutomixPlaylistId: String? = null
    val autoplayIds = mutableSetOf<String>()
    val manualQueueIds = mutableSetOf<String>()
    var playlistContextTracks: List<TrackItem> = emptyList()
    var preferredStandaloneAutoplay: Boolean = flags.value.autoplayEnabled
    var explicitSkipRequested: Boolean = false

    fun markManualQueueItem(trackId: String) {
        if (trackId.isNotBlank()) manualQueueIds.add(trackId)
        autoplayIds.remove(trackId)
    }

    fun restoreContext(
        restoredAutoplayIds: Set<String>,
        restoredPlaylistContext: List<TrackItem>,
        restoredStandaloneAutoplay: Boolean?,
        restoredManualIds: Set<String> = emptySet()
    ) {
        autoplayIds.clear()
        autoplayIds.addAll(restoredAutoplayIds)
        manualQueueIds.clear()
        manualQueueIds.addAll(restoredManualIds)
        playlistContextTracks = restoredPlaylistContext
        if (restoredStandaloneAutoplay != null) {
            preferredStandaloneAutoplay = restoredStandaloneAutoplay
        }
    }

    /** Queue edits own the timeline. A previous request must not append or clear a new spinner. */
    fun cancelRefill() {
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
        autoplayIds.clear()
        manualQueueIds.clear()
        explicitSkipRequested = false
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
        autoplayIds.remove(track.id)
        manualQueueIds.remove(track.id)
    }

    fun handleTrackTransitionFeedback(
        player: Player,
        previousTrack: TrackItem?,
        currentTrack: TrackItem?,
        previousDurationMs: Long,
        previousListenedMs: Long,
        wasExplicitSkip: Boolean
    ): Boolean {
        var forceSkipRefresh = false
        if (previousTrack?.id != currentTrack?.id) cancelRefill()
        if (previousTrack != null && currentTrack != null && previousTrack.id != currentTrack.id) {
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
                    autoplayContinuationToken = null
                    autoplayAutomixPlaylistId = null
                    invalidateSnapshotTimeline()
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
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.shuffleModeEnabled) return false
        if (forceRefresh) return true
        val remainingUpcoming = (player.mediaItemCount - 1 - player.currentMediaItemIndex).coerceAtLeast(0)
        return player.playWhenReady &&
            remainingUpcoming <= LOOKAHEAD_REFILL_THRESHOLD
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
        val cursor = if (forceRefresh) null else autoplayContinuationToken
        val mixId = if (forceRefresh) null else autoplayAutomixPlaylistId
        if (forceRefresh) {
            flags.update { it.copy(isRadioRefreshing = true) }
        }
        // Register the owner before starting: Main.immediate may run before launch returns.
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
                if (isReleased() || autoplayJob !== coroutineContext[Job] || !isActiveController(player) ||
                    player.currentMediaItem?.mediaId != current.id ||
                    player.currentMediaItemIndex != attempt.first ||
                    flags.value.radioMood != mood || flags.value.activeMoodChipId != activeChip?.id
                ) return@launch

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
                if (!canExtendQueue(player, rewindSoundtrackToken, forceRefresh)) {
                    autoplayAttempt = null
                    return@launch
                }
                val insertAt = player.mediaItemCount
                val resume = player.playWhenReady && player.playbackState == Player.STATE_ENDED
                player.addMediaItems(next.map(toMediaItem))
                autoplayIds.addAll(next.map { it.id })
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
                if (autoplayJob === coroutineContext[Job]) {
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
        } else {
            // Preserve all remaining playlist/artist tracks intact; only append when approaching the end
            activeController?.takeIf { it.isConnected }?.let { maybeExtendQueue(it, rewindSoundtrackToken) }
        }
        persistSession(activeController, true)
    }

    fun setRadioMood(mood: RadioMood, rewindSoundtrackToken: String?) {
        if (isReleased()) return
        val inCollection = flags.value.isPlaylistQueue || flags.value.isArtistQueue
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
        val inCollection = flags.value.isPlaylistQueue || flags.value.isArtistQueue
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

    fun trimUpcomingAutoplayItems(player: Player) {
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx !in 0 until player.mediaItemCount) return
        val indices = generatedUpcomingIndices(player.mediaItemCount, currentIdx, autoplayIds) {
            player.getMediaItemAt(it).mediaId
        }
        for (idx in indices) {
            autoplayIds.remove(player.getMediaItemAt(idx).mediaId)
            player.removeMediaItem(idx)
        }
    }

    fun trimUpcomingNonManualItems(player: Player) {
        val currentIdx = player.currentMediaItemIndex
        if (currentIdx !in 0 until player.mediaItemCount) return
        val indices = replaceableUpcomingIndices(player.mediaItemCount, currentIdx, manualQueueIds) {
            player.getMediaItemAt(it).mediaId
        }
        for (idx in indices) {
            autoplayIds.remove(player.getMediaItemAt(idx).mediaId)
            player.removeMediaItem(idx)
        }
    }

    private companion object {
        const val LOOKAHEAD_REFILL_THRESHOLD = 3
        const val TARGET_LOOKAHEAD_BUFFER = 8
        const val MIN_REFILL_BATCH = 4
        const val FAST_SKIP_THRESHOLD_MS = 20_000L
    }
}

/** Reverse indices keep interleaved manual items, current track and playhead untouched. */
internal fun generatedUpcomingIndices(
    size: Int,
    current: Int,
    generated: Set<String>,
    idAt: (Int) -> String
): List<Int> {
    if (current !in 0 until size || generated.isEmpty()) return emptyList()
    return (size - 1 downTo current + 1).filter { idAt(it) in generated }
}

/** Reverse indices for replacing non-manual shelf/radio upcoming items on mood switches. */
internal fun replaceableUpcomingIndices(
    size: Int,
    current: Int,
    manual: Set<String>,
    idAt: (Int) -> String
): List<Int> {
    if (current !in 0 until size) return emptyList()
    return (size - 1 downTo current + 1).filter { idAt(it) !in manual }
}
