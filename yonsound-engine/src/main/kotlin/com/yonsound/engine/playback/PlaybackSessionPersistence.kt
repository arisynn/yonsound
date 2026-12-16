package com.yonsound.engine.playback

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.TrackItem
import com.yonsound.queue.QueueOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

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
    private val revision = AtomicLong()

    // Consecutive gestures may schedule several writes before IO runs. A delayed
    // older snapshot must not resurrect dismissed items or overwrite a new playhead.
    private fun persistLatest(store: PlaybackSessionStore, snapshot: PlaybackSessionSnapshot?) {
        val ticket = revision.incrementAndGet()
        scope.launch(Dispatchers.IO) {
            synchronized(store) {
                if (ticket == revision.get()) {
                    if (snapshot == null) store.clear() else store.save(snapshot)
                }
            }
        }
    }

    suspend fun restoreIfIdle(
        player: MediaController,
        resolveTrack: (TrackItem) -> TrackItem,
        toMediaItem: (TrackItem, QueueOrigin) -> MediaItem,
        onRestoredContext: (playlistContextTracks: List<TrackItem>, preferredStandaloneAutoplay: Boolean?) -> Unit
    ) {
        if (sessionRestored) return
        sessionRestored = true
        if (player.mediaItemCount > 0 || player.playbackState != Player.STATE_IDLE) return
        val store = sessionStore ?: return
        val saved = withContext(Dispatchers.IO) { store.load() } ?: return
        // A new request may have arrived during disk I/O. Never overwrite live playback.
        if (player.mediaItemCount > 0 || player.playbackState != Player.STATE_IDLE) return
        val valid = saved.queue.mapIndexedNotNull { index, track ->
            resolveTrack(track).takeIf { YonsoundSourceBridge.isTrackId(it.id) }?.let { index to it }
        }
        if (valid.isEmpty()) return
        fun originAt(index: Int) = saved.queueOrigins.getOrElse(index) { QueueOrigin.UNKNOWN }
        val mediaItems = valid.map { (index, track) -> toMediaItem(track, originAt(index)) }
        val safeIdx = valid.indexOfFirst { it.first >= saved.currentIndex }.takeIf { it >= 0 } ?: valid.lastIndex
        val safePos = if (valid[safeIdx].first == saved.currentIndex) saved.positionMs.coerceAtLeast(0L) else 0L

        val hasCollectionContext = saved.isPlaylistQueue ||
            saved.isArtistQueue ||
            saved.playbackContextType == PlaybackContextType.ALBUM
        val restoredPlaylistContext = if (hasCollectionContext) {
            valid.filter { (index, _) ->
                val origin = originAt(index)
                origin == QueueOrigin.COLLECTION || origin == QueueOrigin.UNKNOWN
            }.map { it.second }
        } else {
            emptyList()
        }
        onRestoredContext(restoredPlaylistContext, if (!saved.isPlaylistQueue) saved.autoplayEnabled else null)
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
        originOf: (MediaItem) -> QueueOrigin,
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
                persistLatest(store, null)
            }
            return
        }
        val queueOrigins = if (player.mediaItemCount == playbackState.queue.size) {
            playbackState.queue.mapIndexed { index, track ->
                val item = player.getMediaItemAt(index)
                if (track.id == item.mediaId) originOf(item) else QueueOrigin.UNKNOWN
            }
        } else {
            emptyList()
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
            savedAtEpochMs = now,
            queueOrigins = queueOrigins
        )
        lastSessionSavedAtMs = now
        persistLatest(store, sessionSnapshot)
    }

    private companion object {
        const val SESSION_SAVE_INTERVAL_MS = 5_000L
    }
}
