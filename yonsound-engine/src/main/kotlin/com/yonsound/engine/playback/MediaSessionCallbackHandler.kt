package com.yonsound.engine.playback

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.random.Random

internal const val ACTION_TOGGLE_LIKE = "com.yonsound.action.TOGGLE_LIKE"
internal const val ACTION_TOGGLE_SHUFFLE = "com.yonsound.action.TOGGLE_SHUFFLE"
internal const val EXTRA_SHUFFLE_ENABLED = "shuffle_enabled"
internal const val ACTION_REANCHOR_SHUFFLE = "com.yonsound.action.REANCHOR_SHUFFLE"
internal const val EXTRA_PRESERVE_SHUFFLE_ORDER = "preserve_shuffle_order"
internal const val ACTION_APPEND_SHUFFLED_TAIL = "com.yonsound.action.APPEND_SHUFFLED_TAIL"
internal const val EXTRA_OLD_QUEUE_SIZE = "old_queue_size"
internal const val ACTION_CYCLE_REPEAT = "com.yonsound.action.CYCLE_REPEAT"

/**
 * Builds a shuffle permutation that anchors [currentIndex] at slot 0 so turning shuffle ON
 * while playing never places the active track at the end of the shuffle order.
 */
internal fun buildAnchoredShuffleOrder(
    itemCount: Int,
    currentIndex: Int,
    random: Random = Random.Default
): IntArray {
    if (itemCount <= 0) return IntArray(0)
    val result = IntArray(itemCount) { it }
    fun shuffleFrom(startInclusive: Int) {
        for (i in result.lastIndex downTo startInclusive + 1) {
            val j = startInclusive + random.nextInt(i - startInclusive + 1)
            val tmp = result[i]
            result[i] = result[j]
            result[j] = tmp
        }
    }
    if (currentIndex in 0 until itemCount) {
        result[0] = currentIndex
        result[currentIndex] = 0
        shuffleFrom(1)
    } else {
        shuffleFrom(0)
    }
    return result
}

/**
 * Preserves the played history prefix and unplayed existing tracks while appending newly added
 * indices (`oldCount until itemCount`) strictly AFTER [currentIndex] in shuffled order.
 * Prevents newly fetched Radio/Autoplay items from landing behind the playhead and causing playback to stop.
 */
internal fun buildAppendedShuffleOrder(
    previousOrder: IntArray?,
    itemCount: Int,
    currentIndex: Int,
    oldCount: Int,
    random: Random = Random.Default
): IntArray {
    if (itemCount <= 0) return IntArray(0)
    val safeOldCount = oldCount.coerceIn(0, itemCount)
    if (safeOldCount <= 0 || safeOldCount >= itemCount) {
        return buildAnchoredShuffleOrder(itemCount, currentIndex, random)
    }
    val seen = BooleanArray(safeOldCount)
    val existing = ArrayList<Int>(safeOldCount)
    if (previousOrder != null) {
        for (idx in previousOrder) {
            if (idx in 0 until safeOldCount && !seen[idx]) {
                seen[idx] = true
                existing.add(idx)
            }
        }
    }
    for (idx in 0 until safeOldCount) {
        if (!seen[idx]) existing.add(idx)
    }
    val currentSlot = if (currentIndex in 0 until safeOldCount) existing.indexOf(currentIndex) else -1
    val prefix = if (currentSlot >= 0) existing.subList(0, currentSlot + 1) else emptyList()
    val upcomingExisting = if (currentSlot >= 0) existing.subList(currentSlot + 1, existing.size) else existing
    val appended = IntArray(itemCount - safeOldCount) { safeOldCount + it }
    for (i in appended.lastIndex downTo 1) {
        val j = random.nextInt(i + 1)
        val tmp = appended[i]
        appended[i] = appended[j]
        appended[j] = tmp
    }
    val result = IntArray(itemCount)
    var cursor = 0
    for (idx in prefix) result[cursor++] = idx
    for (idx in upcomingExisting) result[cursor++] = idx
    for (idx in appended) result[cursor++] = idx
    return result
}

internal fun MediaSession.ControllerInfo.isOwnApp(): Boolean = uid == Process.myUid()

internal fun isValidShufflePermutation(order: IntArray, itemCount: Int): Boolean {
    if (order.size != itemCount) return false
    val seen = BooleanArray(itemCount)
    for (idx in order) {
        if (idx !in 0 until itemCount || seen[idx]) return false
        seen[idx] = true
    }
    return true
}

/**
 * Handles Media3 [MediaSession.Callback] access control, media button key events,
 * media item URI resolution, custom notification layout buttons, and own-app custom commands.
 */
@OptIn(UnstableApi::class)
internal class MediaSessionCallbackHandler(
    private val player: ExoPlayer,
    private val onApplyEq: (IntArray) -> Unit,
    private val onApplyNormalizeAudio: (Boolean) -> Boolean,
    private val getNormalizeAudioEnabled: () -> Boolean,
    private val onApplyPreferredAudioDevice: (ExoPlayer, Int?) -> Pair<Boolean, Int?>,
    private val getPreferredAudioDeviceId: () -> Int?,
    private val onApplyVolumeFactors: (sleepFade: Float?, crossfade: Float?) -> Unit = { _, _ -> },
    private val onMediaButtonPlayIntent: () -> Boolean = { true },
    private val onMediaButtonPauseIntent: () -> Unit = {}
) : MediaSession.Callback {
    private var lastShuffleOrder: IntArray? = null

    fun clearShuffleOrderCache() {
        lastShuffleOrder = null
    }

    /**
     * Synchronously updates [ExoPlayer]'s shuffle order on the service main thread immediately
     * after items are appended to the tail of the queue, eliminating the IPC race window where
     * `DefaultShuffleOrder` could insert autoplay tracks ahead of `currentIndex`.
     */
    fun appendShuffledTailAtomically(oldCount: Int) {
        if (!player.shuffleModeEnabled || player.mediaItemCount <= 1) return
        if (oldCount !in 1 until player.mediaItemCount) return
        val wasPlayWhenReady = player.playWhenReady
        val order = buildAppendedShuffleOrder(
            previousOrder = lastShuffleOrder,
            itemCount = player.mediaItemCount,
            currentIndex = player.currentMediaItemIndex,
            oldCount = oldCount
        )
        lastShuffleOrder = order
        player.setShuffleOrder(DefaultShuffleOrder(order, System.nanoTime()))
        if (wasPlayWhenReady && !player.playWhenReady) {
            player.playWhenReady = true
        }
    }

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult = when {
        controller.isOwnApp() -> MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(YonsoundSourceBridge.skipSilenceCommand())
                    .add(YonsoundSourceBridge.setNormalizeAudioCommand())
                    .add(YonsoundSourceBridge.setEqCommand())
                    .add(YonsoundSourceBridge.setPreferredAudioDeviceCommand())
                    .add(YonsoundSourceBridge.setVolumeFactorsCommand())
                    .add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_REANCHOR_SHUFFLE, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_APPEND_SHUFFLED_TAIL, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
                    .build()
            )
            .build()
        else -> MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                SessionCommands.Builder()
                    .add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
                    .build()
            )
            .setAvailablePlayerCommands(
                Player.Commands.Builder().addAll(
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_SET_REPEAT_MODE,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_RELEASE
                ).build()
            )
            .build()
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent
    ): Boolean {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) {
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
        @Suppress("DEPRECATION")
        val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }
        if (keyEvent == null) {
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
        val directlyHandledKey = keyEvent.keyCode in setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND
        )
        if (directlyHandledKey && (keyEvent.action != KeyEvent.ACTION_DOWN || keyEvent.repeatCount > 0)) {
            return true
        }
        if (keyEvent.action != KeyEvent.ACTION_DOWN) {
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
        when (keyEvent.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (player.playWhenReady) {
                    onMediaButtonPauseIntent()
                    player.pause()
                } else if (player.mediaItemCount > 0 && onMediaButtonPlayIntent()) {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (player.mediaItemCount > 0 && onMediaButtonPlayIntent()) {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                onMediaButtonPauseIntent()
                player.pause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (player.mediaItemCount > 0) {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.seekToNext()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (player.mediaItemCount > 0) {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.seekToPrevious()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                player.seekForward()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                player.seekBack()
                return true
            }
            // Let Media3's built-in multi-click detector handle wired HEADSETHOOK
            // (1x click = Play/Pause, 2x click = Next, 3x click = Previous).
            // Audio focus & userManuallyPaused state are enforced in YonsoundMediaService.onPlayWhenReadyChanged.
            KeyEvent.KEYCODE_HEADSETHOOK -> {
                return super.onMediaButtonEvent(session, controllerInfo, intent)
            }
            else -> return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
    }

    override fun onAddMediaItems(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        if (!controller.isOwnApp() || mediaItems.any { !YonsoundSourceBridge.isTrackId(it.mediaId) }) {
            return Futures.immediateFailedFuture(IllegalArgumentException("Media items must have valid video IDs"))
        }
        return Futures.immediateFuture(
            mediaItems.map {
                val offlineUri = YonsoundSourceBridge.resolveOfflineDownloadUri(it.mediaId)
                val localUri = it.mediaMetadata.extras?.getString("localUri")
                    ?.takeIf { u -> u.startsWith("content://") || u.startsWith("file://") }
                val resolvedUri = when {
                    offlineUri != null -> Uri.parse(offlineUri)
                    localUri != null -> Uri.parse(localUri)
                    else -> Uri.parse(YonsoundSourceBridge.buildTrackUri(it.mediaId))
                }
                MediaItem.Builder()
                    .setMediaId(it.mediaId)
                    .setMediaMetadata(it.mediaMetadata)
                    .setUri(resolvedUri)
                    .build()
            }
        )
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {
            ACTION_TOGGLE_LIKE -> {
                player.currentMediaItem?.mediaId?.let { trackId ->
                    YonsoundSourceBridge.requestToggleLike(trackId)
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_TOGGLE_SHUFFLE -> {
                val target = if (controller.isOwnApp() && args.containsKey(EXTRA_SHUFFLE_ENABLED)) {
                    args.getBoolean(EXTRA_SHUFFLE_ENABLED)
                } else {
                    !player.shuffleModeEnabled
                }
                val wasPlayWhenReady = player.playWhenReady
                if (target && (!player.shuffleModeEnabled || lastShuffleOrder == null) && player.mediaItemCount > 1) {
                    val order = buildAnchoredShuffleOrder(player.mediaItemCount, player.currentMediaItemIndex)
                    lastShuffleOrder = order
                    player.setShuffleOrder(DefaultShuffleOrder(order, System.nanoTime()))
                } else if (!target) {
                    lastShuffleOrder = null
                }
                player.shuffleModeEnabled = target
                // Defensive invariant: toggling shuffle must never clear active playback intent.
                if (wasPlayWhenReady && !player.playWhenReady) {
                    player.playWhenReady = true
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_REANCHOR_SHUFFLE -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                if (player.shuffleModeEnabled && player.mediaItemCount > 1) {
                    val wasPlayWhenReady = player.playWhenReady
                    val preserveExisting = args.getBoolean(EXTRA_PRESERVE_SHUFFLE_ORDER, false)
                    val existing = lastShuffleOrder
                    val order = if (preserveExisting && existing != null && isValidShufflePermutation(existing, player.mediaItemCount)) {
                        existing
                    } else {
                        buildAnchoredShuffleOrder(player.mediaItemCount, player.currentMediaItemIndex)
                    }
                    lastShuffleOrder = order
                    player.setShuffleOrder(DefaultShuffleOrder(order, System.nanoTime()))
                    if (wasPlayWhenReady && !player.playWhenReady) {
                        player.playWhenReady = true
                    }
                } else if (!player.shuffleModeEnabled) {
                    lastShuffleOrder = null
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_APPEND_SHUFFLED_TAIL -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val oldCount = args.getInt(EXTRA_OLD_QUEUE_SIZE, -1)
                // If YonsoundSessionPlayer already updated lastShuffleOrder atomically during addMediaItems, skip duplicate reshuffle.
                if (lastShuffleOrder?.size != player.mediaItemCount) {
                    appendShuffledTailAtomically(oldCount)
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            ACTION_CYCLE_REPEAT -> {
                player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            YonsoundSourceBridge.SKIP_SILENCE_ACTION -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val key = YonsoundSourceBridge.SKIP_SILENCE_ENABLED
                if (args.containsKey(key)) player.skipSilenceEnabled = args.getBoolean(key)
                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply { putBoolean(key, player.skipSilenceEnabled) })
                )
            }
            YonsoundSourceBridge.SET_NORMALIZE_AUDIO_ACTION -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val key = YonsoundSourceBridge.NORMALIZE_AUDIO_ENABLED
                val effective = if (args.containsKey(key)) {
                    onApplyNormalizeAudio(args.getBoolean(key))
                } else {
                    getNormalizeAudioEnabled()
                }
                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply { putBoolean(key, effective) })
                )
            }
            YonsoundSourceBridge.SET_EQ_ACTION -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val bands = args.getIntArray(YonsoundSourceBridge.EQ_BANDS_MB)
                if (bands != null && bands.size >= 5) {
                    onApplyEq(bands)
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            YonsoundSourceBridge.SET_PREFERRED_AUDIO_DEVICE_ACTION -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val (applied, activeId) = if (args.containsKey(YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID)) {
                    val rawId = args.getInt(
                        YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                        YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                    )
                    val targetId = if (rawId == YonsoundSourceBridge.AUDIO_DEVICE_UNSET) null else rawId
                    onApplyPreferredAudioDevice(player, targetId)
                } else {
                    true to getPreferredAudioDeviceId()
                }
                return Futures.immediateFuture(
                    SessionResult(
                        SessionResult.RESULT_SUCCESS,
                        Bundle().apply {
                            putInt(
                                YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                                activeId ?: YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                            )
                            putBoolean(YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_APPLIED, applied)
                        }
                    )
                )
            }
            YonsoundSourceBridge.SET_VOLUME_FACTORS_ACTION -> {
                if (!controller.isOwnApp()) {
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
                }
                val sleepFade = if (args.containsKey(YonsoundSourceBridge.VOLUME_SLEEP_FADE_FACTOR)) {
                    args.getFloat(YonsoundSourceBridge.VOLUME_SLEEP_FADE_FACTOR, 1.0f)
                } else {
                    null
                }
                val crossfade = if (args.containsKey(YonsoundSourceBridge.VOLUME_CROSSFADE_FACTOR)) {
                    args.getFloat(YonsoundSourceBridge.VOLUME_CROSSFADE_FACTOR, 1.0f)
                } else {
                    null
                }
                onApplyVolumeFactors(sleepFade, crossfade)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
        }
    }

    companion object {
        fun buildNotificationButtons(player: Player): List<CommandButton> {
            val currentId = player.currentMediaItem?.mediaId
            val isLiked = YonsoundSourceBridge.isTrackLiked(currentId)
            val likeBtn = CommandButton.Builder(
                if (isLiked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
            )
                .setDisplayName(if (isLiked) "Disukai" else "Sukai")
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                .build()

            val shuffleBtn = CommandButton.Builder(
                if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
            )
                .setDisplayName(if (player.shuffleModeEnabled) "Acak aktif" else "Acak")
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .build()

            val (repeatIcon, repeatLabel) = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE to "Ulangi satu"
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL to "Ulangi semua"
                else -> CommandButton.ICON_REPEAT_OFF to "Ulangi mati"
            }
            val repeatBtn = CommandButton.Builder(repeatIcon)
                .setDisplayName(repeatLabel)
                .setSessionCommand(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
                .build()

            return listOf(likeBtn, shuffleBtn, repeatBtn)
        }
    }
}
