package com.yonsound.engine.playback

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Restores the last active queue & position when [YonsoundPlayback] connects to an idle player,
 * and throttles periodic session persistence via [PlaybackSessionStore].
 */
internal class PlaybackSessionPersistence(
    private val sessionStore: PlaybackSessionStore?,
    private val scope: CoroutineScope,
    private val flags: MutableStateFlow<EngineFlags>
) {
    private var sessionRestored = false
    private var lastSessionSavedAtMs = 0L

    suspend fun restoreIfIdle(
        player: MediaController,
        resolveTrack: (TrackItem) -> TrackItem,
        toMediaItem: (TrackItem) -> MediaItem,
        onRestoredContext: (
            autoplayIds: Set<String>,
            playlistContextTracks: List<TrackItem>,
            preferredStandaloneAutoplay: Boolean?
        ) -> Unit
    ) {
        if (sessionRestored) return
        sessionRestored = true
        if (player.mediaItemCount > 0 || player.playbackState != Player.STATE_IDLE) return
        val store = sessionStore ?: return
        val saved = withContext(Dispatchers.IO) { store.load() } ?: return
        val validTracks = saved.queue.map(resolveTrack).filter {
            YonsoundSourceBridge.isTrackId(it.id)
        }
        if (validTracks.isEmpty()) return
        val mediaItems = validTracks.map(toMediaItem)
        val safeIdx = saved.currentIndex.coerceIn(0, mediaItems.lastIndex)
        val safePos = saved.positionMs.coerceAtLeast(0L)

        val hasCollectionContext = saved.isPlaylistQueue ||
            saved.isArtistQueue ||
            saved.playbackContextType == PlaybackContextType.ALBUM
        val restoredAutoplayIds: Set<String>
        val restoredPlaylistContext: List<TrackItem>
        if (saved.isRadioContinuation) {
            restoredAutoplayIds = validTracks.subList(safeIdx, validTracks.size).map { it.id }.toSet()
            restoredPlaylistContext = if (hasCollectionContext) validTracks.take(safeIdx) else emptyList()
        } else {
            restoredAutoplayIds = emptySet()
            restoredPlaylistContext = if (hasCollectionContext) validTracks else emptyList()
        }
        onRestoredContext(
            restoredAutoplayIds,
            restoredPlaylistContext,
            if (!saved.isPlaylistQueue) saved.autoplayEnabled else null
        )
        flags.update {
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
        player.repeatMode = PlaybackMediaMapper.toExoRepeatMode(saved.repeatMode)
        // Prepare in paused/ready state without auto-starting playback
        player.playWhenReady = false
        player.setMediaItems(mediaItems, safeIdx, safePos)
        player.prepare()
    }

    fun persistAsync(
        player: Player?,
        playbackState: PlaybackState,
        currentFlags: EngineFlags,
        rewindSoundtrackToken: String?,
        force: Boolean = false
    ) {
        val store = sessionStore ?: return
        if (player == null) return
        if (Looper.myLooper() == Looper.getMainLooper() &&
            PlaybackMediaMapper.matchesRewindSoundtrack(player.currentMediaItem, rewindSoundtrackToken)
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (!force && (now - lastSessionSavedAtMs) < SESSION_SAVE_INTERVAL_MS) return

        if (playbackState.queue.isEmpty()) {
            if (force) {
                lastSessionSavedAtMs = now
                scope.launch(Dispatchers.IO) { store.clear() }
            }
            return
        }
        val sessionSnapshot = PlaybackSessionSnapshot(
            queue = playbackState.queue,
            currentIndex = playbackState.currentIndex.coerceIn(0, playbackState.queue.lastIndex),
            positionMs = playbackState.positionMs.coerceAtLeast(0L),
            playbackContextType = currentFlags.playbackContextType,
            playbackContextTitle = currentFlags.playbackContextTitle,
            isRadioContinuation = currentFlags.isRadioContinuation,
            isPlaylistQueue = currentFlags.isPlaylistQueue,
            isArtistQueue = currentFlags.isArtistQueue,
            repeatMode = currentFlags.repeatMode,
            shuffleEnabled = currentFlags.isShuffleEnabled,
            autoplayEnabled = currentFlags.autoplayEnabled,
            savedAtEpochMs = now
        )
        lastSessionSavedAtMs = now
        scope.launch(Dispatchers.IO) {
            store.save(sessionSnapshot)
        }
    }

    private companion object {
        const val SESSION_SAVE_INTERVAL_MS = 5_000L
    }
}
