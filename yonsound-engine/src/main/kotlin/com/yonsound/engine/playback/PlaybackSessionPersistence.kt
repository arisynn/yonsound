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
import kotlinx.coroutines.SupervisorJob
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
    private val flags: MutableStateFlow<EngineFlags>
) {
    private var sessionRestored = false
    private var lastSessionSavedAtMs = 0L
    private val revision = AtomicLong()

    // Consecutive gestures may schedule several writes before IO runs. A delayed
    // older snapshot must not resurrect dismissed items or overwrite a new playhead.
    private fun persistLatest(store: PlaybackSessionStore, snapshot: PlaybackSessionSnapshot?) {
        val ticket = revision.incrementAndGet()
        writes.launch {
            if (ticket == revision.get()) {
                if (snapshot == null) store.clear() else store.save(snapshot)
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
        if (player.mediaItemCount > 0 || player.playbackState != Player.STATE_IDLE) {
            sessionRestored = true
            return
        }
        val store = sessionStore ?: run {
            sessionRestored = true
            return
        }
        val saved = withContext(sessionIo) { store.load() }
        sessionRestored = true
        if (saved == null) return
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
        val standalone = saved.standaloneAutoplay
            ?: saved.autoplayEnabled.takeUnless { saved.isPlaylistQueue || saved.isArtistQueue }
        onRestoredContext(restoredPlaylistContext, standalone)
        flags.update {
            it.copy(
                isPlaylistQueue = saved.isPlaylistQueue,
                isArtistQueue = saved.isArtistQueue,
                playbackContextType = saved.playbackContextType,
                playbackContextTitle = saved.playbackContextTitle,
                isRadioContinuation = saved.isRadioContinuation,
                autoplayEnabled = saved.autoplayEnabled,
                radioMood = saved.radioMood,
                repeatMode = saved.repeatMode,
                isShuffleEnabled = saved.shuffleEnabled
            )
        }
        player.repeatMode = PlaybackMediaMapper.toExoRepeatMode(saved.repeatMode)
        // Prepare in paused/ready state without auto-starting playback
        player.playWhenReady = false
        player.setMediaItems(mediaItems, safeIdx, safePos)
        val shuffleCmd = androidx.media3.session.SessionCommand(ACTION_TOGGLE_SHUFFLE, android.os.Bundle.EMPTY)
        if (saved.shuffleEnabled && player.availableSessionCommands.contains(shuffleCmd)) {
            val args = android.os.Bundle().apply { putBoolean(EXTRA_SHUFFLE_ENABLED, true) }
            player.sendCustomCommand(shuffleCmd, args)
        } else {
            player.shuffleModeEnabled = saved.shuffleEnabled
        }
        player.prepare()
    }

    fun persistAsync(
        player: Player?,
        playbackState: PlaybackState,
        currentFlags: EngineFlags,
        originOf: (MediaItem) -> QueueOrigin,
        standaloneAutoplay: Boolean,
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
        // Bound MediaController reads on the main thread to the rows actually saved.
        val queue = playbackState.queue
        val current = playbackState.currentIndex.coerceIn(0, queue.lastIndex)
        if (player.mediaItemCount != queue.size || player.currentMediaItemIndex != current) return
        val window = PlaybackSessionStore.queueWindow(queue.size, current)
        val queueOrigins = window.map { index ->
            val item = player.getMediaItemAt(index)
            if (queue[index].id != item.mediaId) return
            val occurrence = playbackState.queueOccurrenceIds.getOrNull(index)
            if (occurrence != null && occurrence != item.queueOccurrence) return
            originOf(item)
        }
        val sessionSnapshot = PlaybackSessionSnapshot(
            queue = queue.slice(window),
            currentIndex = current - window.first,
            positionMs = playbackState.positionMs.coerceAtLeast(0L),
            playbackContextType = currentFlags.playbackContextType,
            playbackContextTitle = currentFlags.playbackContextTitle,
            isRadioContinuation = currentFlags.isRadioContinuation,
            isPlaylistQueue = currentFlags.isPlaylistQueue,
            isArtistQueue = currentFlags.isArtistQueue,
            repeatMode = currentFlags.repeatMode,
            shuffleEnabled = currentFlags.isShuffleEnabled,
            autoplayEnabled = currentFlags.autoplayEnabled,
            standaloneAutoplay = standaloneAutoplay,
            radioMood = currentFlags.radioMood,
            savedAtEpochMs = now,
            queueOrigins = queueOrigins
        )
        lastSessionSavedAtMs = now
        persistLatest(store, sessionSnapshot)
    }

    private companion object {
        const val SESSION_SAVE_INTERVAL_MS = 5_000L
        // Release cancels the player scope before capturing its last snapshot. Serialize
        // that final write and subsequent restores independently of the player lifetime.
        val sessionIo = Dispatchers.IO.limitedParallelism(1)
        val writes = CoroutineScope(SupervisorJob() + sessionIo)
    }
}
