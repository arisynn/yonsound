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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var playlistContextTracks: List<TrackItem> = emptyList()
    var preferredStandaloneAutoplay: Boolean = flags.value.autoplayEnabled
    var explicitSkipRequested: Boolean = false

    fun restoreContext(
        restoredAutoplayIds: Set<String>,
        restoredPlaylistContext: List<TrackItem>,
        restoredStandaloneAutoplay: Boolean?
    ) {
        autoplayIds.clear()
        autoplayIds.addAll(restoredAutoplayIds)
        playlistContextTracks = restoredPlaylistContext
        if (restoredStandaloneAutoplay != null) {
            preferredStandaloneAutoplay = restoredStandaloneAutoplay
        }
    }

    fun reset(resetChips: Boolean = true) {
        autoplayJob?.cancel()
        autoplayJob = null
        autoplaySeed = null
        autoplayAttempt = null
        autoplayContinuationToken = null
        autoplayAutomixPlaylistId = null
        autoplayIds.clear()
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
        queueEngine.recordDismiss(track.toQueueTrack())
        autoplayIds.remove(track.id)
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
        if (previousTrack != null && previousTrack.id != currentTrack?.id) {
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
        if (forceRefresh) return true
        val remainingUpcoming = (player.mediaItemCount - 1 - player.currentMediaItemIndex).coerceAtLeast(0)
        return player.playWhenReady &&
            remainingUpcoming <= LOOKAHEAD_REFILL_THRESHOLD &&
            player.repeatMode == Player.REPEAT_MODE_OFF &&
            !player.shuffleModeEnabled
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
            flags.update { it.copy(isRadioRefreshing = true) }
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
                if (!isActiveController(player) ||
                    player.currentMediaItem?.mediaId != current.id ||
                    player.currentMediaItemIndex != attempt.first
                ) return@launch

                autoplayContinuationToken = batch.continuationToken
                batch.automixPlaylistId?.let { autoplayAutomixPlaylistId = it }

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
                    .filter { it.id !in existingIds }

                if (next.isEmpty()) return@launch
                if (!canExtendQueue(player, rewindSoundtrackToken, forceRefresh)) {
                    autoplayAttempt = null
                    return@launch
                }
                val insertAt = player.mediaItemCount
                val resume = player.playbackState == Player.STATE_ENDED
                player.addMediaItems(next.map(toMediaItem))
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
                    flags.update { it.copy(isRadioRefreshing = false) }
                }
            }
        }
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
        val found = withContext(Dispatchers.IO) {
            runCatching { sourceProvider.searchTracks(query, limit = 5) }.getOrDefault(emptyList())
        }.firstOrNull { !LocalAudioMetadataUtils.isLocalTrackId(it.id) }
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
            autoplayJob?.cancel()
            autoplayJob = null
        } else {
            // Preserve all remaining playlist/artist tracks intact; only append when approaching the end
            activeController?.takeIf { it.isConnected }?.let { maybeExtendQueue(it, rewindSoundtrackToken) }
        }
        persistSession(activeController, true)
    }

    fun setRadioMood(mood: RadioMood, rewindSoundtrackToken: String?) {
        if (isReleased()) return
        val wasSame = flags.value.radioMood == mood && flags.value.activeMoodChipId == null
        val inCollection = flags.value.isPlaylistQueue || flags.value.isArtistQueue
        flags.update {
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
            invalidateSnapshotTimeline()
            syncPlaybackSnapshot(this)
            if (inCollection) {
                maybeExtendQueue(this, rewindSoundtrackToken, forceRefresh = false)
            } else if (!wasSame || (currentIdx in 0 until mediaItemCount && mediaItemCount - 1 <= currentIdx)) {
                maybeExtendQueue(this, rewindSoundtrackToken, forceRefresh = true)
            }
        }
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
            invalidateSnapshotTimeline()
            syncPlaybackSnapshot(this)
            maybeExtendQueue(this, rewindSoundtrackToken, forceRefresh = !inCollection)
        }
    }

    fun trimUpcomingAutoplayItems(player: Player) {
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

    private companion object {
        const val LOOKAHEAD_REFILL_THRESHOLD = 3
        const val TARGET_LOOKAHEAD_BUFFER = 8
        const val MIN_REFILL_BATCH = 4
        const val FAST_SKIP_THRESHOLD_MS = 20_000L
    }
}
