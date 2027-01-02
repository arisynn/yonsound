package com.yonsound.engine.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.IdentityCallFactory
import java.util.Locale

internal data class CustomLayoutSignature(
    val isLiked: Boolean,
    val shuffleEnabled: Boolean,
    val repeatMode: Int
)

/**
 * Background playback and system media controls ([MediaSessionService]).
 *
 * Delegates stream resolution to [YonsoundDataSource] / [HybridLocalBypassDataSource],
 * notification artwork URI rewriting to [YonsoundSessionPlayer] / [YonsoundArtworkContentProvider],
 * MediaSession callbacks to [MediaSessionCallbackHandler], and DSP/audio routing to [MediaServiceAudioEffects].
 *
 * Invariant: FQCN `com.yonsound.engine.playback.YonsoundMediaService` is registered in `AndroidManifest.xml`.
 */
@OptIn(UnstableApi::class)
class YonsoundMediaService : MediaSessionService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var sessionPlayer: YonsoundSessionPlayer? = null
    private var notificationProvider: YonsoundMediaNotificationProvider? = null
    private var lastCustomLayoutSignature: CustomLayoutSignature? = null
    private lateinit var audioEffects: MediaServiceAudioEffects
    private var artworkLoader: YonsoundMediaArtworkLoader? = null
    private var audioFocusController: YonsoundAudioFocusController? = null
    private var userManuallyPaused: Boolean = true
    private var internalFocusActionInFlight: Boolean = false
    private var hasPlacedWidgets: Boolean = false
    private var focusGrantedForPendingPlay: Boolean = false
    private var lastWidgetCheckAtMs: Long = 0L

    private fun refreshPlacedWidgetsIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastWidgetCheckAtMs < WIDGET_CHECK_MIN_INTERVAL_MS) return
        lastWidgetCheckAtMs = now
        hasPlacedWidgets = checkHasPlacedWidgets()
    }
    private val widgetLyricTickRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer ?: mediaSession?.player ?: return
            if (!player.isPlaying || player.currentMediaItem == null || !hasPlacedWidgets) return
            broadcastWidgetState(player, positionTickOnly = true)
            mainHandler.postDelayed(this, 2_500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        YonsoundSourceBridge.initializeContext(applicationContext)
        audioEffects = MediaServiceAudioEffects(this, mainHandler)
        val loader = YonsoundMediaArtworkLoader(this)
        artworkLoader = loader

        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                // Prevent uncaught ForegroundServiceStartNotAllowedException crashes on Android 12-17
                // when OEM power rules or background start restrictions deny foreground promotion.
                YonsoundSourceBridge.isPlaybackActiveInBackground = false
            }
        })

        val upstreamFactory = OkHttpDataSource.Factory(
            IdentityCallFactory(YonsoundHttp.defaultClient(), YonsoundSourceBridge.identities)
        )
        val streamingFactory = DataSource.Factory {
            YonsoundDataSource(upstreamFactory.createDataSource())
        }
        val cachedStreamingFactory = YonsoundAudioCache.createCacheDataSourceFactory(streamingFactory)
        val localFactory = DefaultDataSource.Factory(this)
        val sourceFactory = DataSource.Factory {
            HybridLocalBypassDataSource(
                localSource = localFactory.createDataSource(),
                streamingSource = streamingFactory.createDataSource(),
                cachedStreamingSource = cachedStreamingFactory?.createDataSource()
            )
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(sourceFactory)
            .setLoadErrorHandlingPolicy(YonsoundLoadErrorPolicy())

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 10_000,
                /* maxBufferMs = */ 25_000,
                /* bufferForPlaybackMs = */ 600,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500
            )
            .setBackBuffer(30_000, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        ensurePlaybackNotificationChannel()

        val notifProvider = YonsoundMediaNotificationProvider(
            context = this,
            notificationId = 1001,
            channelId = PLAYBACK_NOTIFICATION_CHANNEL_ID
        )
        notificationProvider = notifProvider
        setMediaNotificationProvider(notifProvider)

        // Manage audio focus explicitly via YonsoundAudioFocusController so notification chimes
        // and spurious OEM/HyperOS AUDIOFOCUS_GAIN events can never auto-resume a paused track.
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        // Keep gapless transitions seamless when crossfade is disabled.
        player.pauseAtEndOfMediaItems = false
        exoPlayer = player

        val forwardingPlayer = YonsoundSessionPlayer(
            exoPlayer = player,
            packageName = packageName,
            artworkLoader = loader,
            mainHandler = mainHandler
        )
        sessionPlayer = forwardingPlayer

        // Register artwork sync BEFORE MediaSession attaches its listener so activeHash and
        // disk prefetch start before MediaSession reads metadata on track transitions.
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                player.currentMediaItem?.let { forwardingPlayer.syncCurrentTrackArtwork(it) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                notificationProvider?.invalidatePendingCallbacks()
                forwardingPlayer.syncCurrentTrackArtwork(mediaItem)
            }
        })

        val focusController = YonsoundAudioFocusController(
            context = this,
            mainHandler = mainHandler,
            isPlayingOrIntent = {
                player.playWhenReady &&
                    player.mediaItemCount > 0 &&
                    player.playbackState != Player.STATE_IDLE &&
                    player.playbackState != Player.STATE_ENDED
            },
            isUserManuallyPaused = { userManuallyPaused },
            onPause = {
                internalFocusActionInFlight = true
                try {
                    player.playWhenReady = false
                } finally {
                    internalFocusActionInFlight = false
                }
            },
            onResume = {
                if (!userManuallyPaused && player.mediaItemCount > 0 && player.playbackState != Player.STATE_ENDED) {
                    internalFocusActionInFlight = true
                    try {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.playWhenReady = true
                    } finally {
                        internalFocusActionInFlight = false
                    }
                }
            },
            onSetDucking = { ducked ->
                audioEffects.setDucking(player, ducked)
            },
            onFocusDenied = {
                internalFocusActionInFlight = true
                try {
                    player.playWhenReady = false
                } finally {
                    internalFocusActionInFlight = false
                }
            }
        )
        audioFocusController = focusController

        lastCustomLayoutSignature = currentCustomLayoutSignature(player)
        val callbackHandler = MediaSessionCallbackHandler(
            player = player,
            onApplyEq = audioEffects::applyEqualizerBands,
            onApplyNormalizeAudio = { enabled -> audioEffects.setNormalizeAudioEnabled(player, enabled) },
            getNormalizeAudioEnabled = { audioEffects.normalizeAudioEnabled },
            onApplyPreferredAudioDevice = audioEffects::applyPreferredAudioDevice,
            getPreferredAudioDeviceId = { audioEffects.preferredAudioDeviceId },
            onApplyVolumeFactors = { sleepFade, crossfade ->
                audioEffects.setVolumeFactors(player, sleepFade = sleepFade, crossfade = crossfade)
            },
            onMediaButtonPlayIntent = {
                userManuallyPaused = false
                val granted = focusController.requestFocusForPlayback()
                if (granted) {
                    focusGrantedForPendingPlay = !player.playWhenReady
                } else {
                    userManuallyPaused = true
                    focusGrantedForPendingPlay = false
                }
                granted
            },
            onMediaButtonPauseIntent = {
                userManuallyPaused = true
                focusGrantedForPendingPlay = false
                focusController.onUserPausedOrStopped()
            }
        )
        forwardingPlayer.onShuffleTailAppended = callbackHandler::appendShuffledTailAtomically
        val sessionBuilder = MediaSession.Builder(this, forwardingPlayer)
            .setBitmapLoader(loader)
            .setCallback(callbackHandler)
            .setCustomLayout(MediaSessionCallbackHandler.buildNotificationButtons(player))
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            sessionBuilder.setSessionActivity(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        }
        val session = sessionBuilder.build()
        mediaSession = session

        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                syncCustomLayoutIfChanged(session, player)
                prefetchNextForGapless(player)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                syncCustomLayoutIfChanged(session, player)
                prefetchNextForGapless(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                updateBackgroundPlaybackFlag(player)
                prefetchNextForGapless(player)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                audioEffects.attachEqualizer(audioSessionId)
                audioEffects.attachLoudnessEnhancer(audioSessionId, player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateBackgroundPlaybackFlag(player)
                refreshPlacedWidgetsIfStale()
                broadcastWidgetState(player)
                mainHandler.removeCallbacks(widgetLyricTickRunnable)
                if (isPlaying && player.currentMediaItem != null && hasPlacedWidgets) {
                    mainHandler.postDelayed(widgetLyricTickRunnable, 2_500L)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!internalFocusActionInFlight) {
                    if (playWhenReady) {
                        userManuallyPaused = false
                        if (focusGrantedForPendingPlay) {
                            focusGrantedForPendingPlay = false
                        } else if (player.mediaItemCount > 0 && player.playbackState != Player.STATE_ENDED) {
                            val granted = focusController.requestFocusForPlayback()
                            if (!granted) {
                                userManuallyPaused = true
                                internalFocusActionInFlight = true
                                try {
                                    player.playWhenReady = false
                                } finally {
                                    internalFocusActionInFlight = false
                                }
                            }
                        }
                    } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
                    ) {
                        userManuallyPaused = true
                        focusGrantedForPendingPlay = false
                        focusController.onUserPausedOrStopped()
                    }
                }
                updateBackgroundPlaybackFlag(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                audioEffects.resetTrackReplayGain()
                updateBackgroundPlaybackFlag(player)
                audioEffects.publishActiveAudioInfo(player, mediaItem)
                audioEffects.applyVolumeNormalization(player)
                prefetchNextForGapless(player)
                syncCustomLayoutIfChanged(session, player)
                broadcastWidgetState(player)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val audioFormat = audioEffects.updateReplayGainFromTracks(tracks, player)
                audioEffects.publishActiveAudioInfo(player, player.currentMediaItem, audioFormat)
                audioEffects.applyVolumeNormalization(player)
            }

            override fun onMetadata(metadata: Metadata) {
                audioEffects.updateReplayGainFromMetadata(metadata, player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateBackgroundPlaybackFlag(player)
                if (playbackState == Player.STATE_READY) {
                    audioEffects.publishActiveAudioInfo(player, player.currentMediaItem)
                    audioEffects.applyVolumeNormalization(player)
                    forwardingPlayer.syncCurrentTrackArtwork(player.currentMediaItem)
                    prefetchNextForGapless(player)
                } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                    if (playbackState == Player.STATE_IDLE) {
                        audioEffects.resetTrackReplayGain()
                        YonsoundSourceBridge.notifyActiveAudioInfoChanged(YonsoundSourceBridge.ActiveAudioInfo())
                    }
                    if (!internalFocusActionInFlight && !focusController.isPausedByTransientFocusLoss) {
                        focusController.abandonFocus()
                    }
                }
                broadcastWidgetState(player)
            }
        })
        audioEffects.attachEqualizer(player.audioSessionId)
        audioEffects.attachLoudnessEnhancer(player.audioSessionId, player)
        audioEffects.registerAudioDeviceMonitor { exoPlayer }
        activeInstance = this
        YonsoundSourceBridge.setLikedIdsChangedListener {
            mainHandler.post {
                val activeSession = mediaSession ?: return@post
                val activePlayer = exoPlayer ?: activeSession.player
                syncCustomLayoutIfChanged(activeSession, activePlayer)
                broadcastWidgetState(activePlayer)
            }
        }
        hasPlacedWidgets = checkHasPlacedWidgets()
        lastWidgetCheckAtMs = System.currentTimeMillis()
        broadcastWidgetState(player)
    }

    private fun currentCustomLayoutSignature(player: Player): CustomLayoutSignature =
        CustomLayoutSignature(
            isLiked = YonsoundSourceBridge.isTrackLiked(player.currentMediaItem?.mediaId),
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = player.repeatMode
        )

    private fun syncCustomLayoutIfChanged(session: MediaSession, player: Player) {
        val sig = currentCustomLayoutSignature(player)
        if (sig == lastCustomLayoutSignature) return
        lastCustomLayoutSignature = sig
        session.setCustomLayout(MediaSessionCallbackHandler.buildNotificationButtons(player))
    }

    private fun ensurePlaybackNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            PLAYBACK_NOTIFICATION_CHANNEL_ID,
            "Pemutaran Musik",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Kontrol pemutaran media YonSound di panel notifikasi & layar kunci"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        runCatching { manager.createNotificationChannel(channel) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { handleWidgetCommand(it) }
        return super.onStartCommand(intent, flags, startId)
    }

    fun handleWidgetCommand(action: String) {
        mainHandler.post {
            hasPlacedWidgets = true
            lastWidgetCheckAtMs = System.currentTimeMillis()
            val player = exoPlayer ?: mediaSession?.player ?: return@post
            when (action) {
                YonsoundSourceBridge.WIDGET_ACTION_PLAY_PAUSE -> {
                    if (player.playWhenReady) {
                        userManuallyPaused = true
                        focusGrantedForPendingPlay = false
                        audioFocusController?.onUserPausedOrStopped()
                        player.pause()
                    } else if (player.mediaItemCount > 0) {
                        userManuallyPaused = false
                        val granted = audioFocusController?.requestFocusForPlayback() != false
                        if (granted) {
                            focusGrantedForPendingPlay = true
                            if (player.playbackState == Player.STATE_IDLE) {
                                player.prepare()
                            }
                            player.play()
                        } else {
                            userManuallyPaused = true
                            focusGrantedForPendingPlay = false
                        }
                    }
                    broadcastWidgetState(player)
                }
                YonsoundSourceBridge.WIDGET_ACTION_NEXT -> {
                    if (player.mediaItemCount > 0) {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.seekToNext()
                        broadcastWidgetState(player)
                    }
                }
                YonsoundSourceBridge.WIDGET_ACTION_PREV -> {
                    if (player.mediaItemCount > 0) {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.seekToPrevious()
                        broadcastWidgetState(player)
                    }
                }
                YonsoundSourceBridge.WIDGET_ACTION_TOGGLE_LIKE -> {
                    val trackId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
                    if (trackId != null) {
                        YonsoundSourceBridge.requestToggleLike(trackId)
                    }
                }
            }
        }
    }

    private fun updateBackgroundPlaybackFlag(player: Player?) {
        val transientPaused = audioFocusController?.isPausedByTransientFocusLoss == true
        YonsoundSourceBridge.isPlaybackActiveInBackground = player != null &&
            (player.playWhenReady || transientPaused) &&
            player.mediaItemCount > 0 &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
    }

    /**
     * Proactively resolves the upcoming track's stream URL and notification cover bitmaps
     * (previous 1 + next 3 in actual play/shuffle order) so rapid background/lock-screen
     * skipping hits synchronous RAM cache instead of flashing stale covers.
     */
    private fun prefetchNextForGapless(player: Player) {
        prefetchAdjacentArtwork(player)
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return
        val nextItem = player.getMediaItemAt(nextIndex)
        val uriScheme = nextItem.localConfiguration?.uri?.scheme?.lowercase(Locale.ROOT)
        if (uriScheme == "content" || uriScheme == "file") return
        val trackId = nextItem.mediaId
        if (!YonsoundSourceBridge.isTrackId(trackId)) return
        if (YonsoundSourceBridge.resolveOfflineDownloadUri(trackId) != null) return
        YonsoundSourceBridge.provider.prefetchStream(trackId, YonsoundSourceBridge.getQuality())
    }

    private fun prefetchAdjacentArtwork(player: Player) {
        val loader = artworkLoader ?: return
        val timeline = player.currentTimeline
        val count = player.mediaItemCount
        val currentIdx = player.currentMediaItemIndex
        if (timeline.isEmpty || count <= 0 || currentIdx !in 0 until count) return

        // Current track first (high priority)
        val visited = HashSet<Int>(6)
        visited.add(currentIdx)
        val currentItem = player.getMediaItemAt(currentIdx)
        loader.prefetchActive(currentItem.mediaMetadata.artworkUri)

        // Next 3 tracks in actual play/shuffle order
        var cursor = currentIdx
        repeat(3) {
            val next = timeline.getNextWindowIndex(cursor, player.repeatMode, player.shuffleModeEnabled)
            if (next == C.INDEX_UNSET || next !in 0 until count || !visited.add(next)) return@repeat
            loader.prefetch(player.getMediaItemAt(next).mediaMetadata.artworkUri)
            cursor = next
        }

        // Previous track in actual play/shuffle order
        val prev = timeline.getPreviousWindowIndex(currentIdx, player.repeatMode, player.shuffleModeEnabled)
        if (prev != C.INDEX_UNSET && prev in 0 until count && visited.add(prev)) {
            loader.prefetch(player.getMediaItemAt(prev).mediaMetadata.artworkUri)
        }
    }

    private fun checkHasPlacedWidgets(): Boolean = runCatching {
        val manager = AppWidgetManager.getInstance(this) ?: return@runCatching false
        val vinylIds = manager.getAppWidgetIds(ComponentName(packageName, "com.yonsound.app.YonsoundWidgetProvider"))
        val lyricsIds = manager.getAppWidgetIds(ComponentName(packageName, "com.yonsound.app.YonsoundLyricsWidgetProvider"))
        vinylIds.isNotEmpty() || lyricsIds.isNotEmpty()
    }.getOrDefault(false)

    private fun broadcastWidgetState(player: Player, positionTickOnly: Boolean = false) {
        if (positionTickOnly && !hasPlacedWidgets) return
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val intent = Intent(YonsoundSourceBridge.WIDGET_STATE_BROADCAST).apply {
            setPackage(packageName)
            putExtra("trackId", item?.mediaId.orEmpty())
            putExtra("title", meta?.title?.toString().orEmpty())
            putExtra("artist", meta?.artist?.toString().orEmpty())
            putExtra("album", meta?.albumTitle?.toString().orEmpty())
            putExtra("artworkUrl", meta?.artworkUri?.toString().orEmpty())
            putExtra("isPlaying", player.isPlaying)
            putExtra("hasTrack", item != null)
            putExtra("isLiked", YonsoundSourceBridge.isTrackLiked(item?.mediaId))
            putExtra("positionMs", player.currentPosition.coerceAtLeast(0L))
            putExtra("durationMs", player.duration.takeIf { it > 0L } ?: (meta?.extras?.getLong("durationMs") ?: 0L))
            putExtra("localUri", meta?.extras?.getString("localUri").orEmpty())
            putExtra("audioFormat", meta?.extras?.getString("audioFormat").orEmpty())
            putExtra("positionTickOnly", positionTickOnly)
        }
        runCatching { sendBroadcast(intent) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer ?: mediaSession?.player
        val keepAlive = player != null &&
            (player.playWhenReady || audioFocusController?.isPausedByTransientFocusLoss == true) &&
            player.mediaItemCount > 0 &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        if (keepAlive) {
            updateBackgroundPlaybackFlag(player)
            return
        }
        YonsoundSourceBridge.isPlaybackActiveInBackground = false
        audioFocusController?.onUserPausedOrStopped()
        runCatching { player?.stop() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(widgetLyricTickRunnable)
        YonsoundSourceBridge.isPlaybackActiveInBackground = false
        if (activeInstance === this) activeInstance = null
        YonsoundSourceBridge.setLikedIdsChangedListener(null)
        sessionPlayer?.clearPendingCallbacks()
        notificationProvider?.invalidatePendingCallbacks()
        notificationProvider = null
        audioFocusController?.release()
        audioFocusController = null
        if (::audioEffects.isInitialized) {
            audioEffects.release()
        }
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        sessionPlayer = null
        artworkLoader?.release()
        artworkLoader = null
        super.onDestroy()
    }

    companion object {
        const val PLAYBACK_NOTIFICATION_CHANNEL_ID = "yonsound_playback_channel"
        private const val WIDGET_CHECK_MIN_INTERVAL_MS = 60_000L

        @Volatile
        var activeInstance: YonsoundMediaService? = null
            private set

        val isPlaybackActiveInBackground: Boolean
            get() = YonsoundSourceBridge.isPlaybackActiveInBackground

        internal fun parseReplayGainDb(rawMetadata: String, preferTrack: Boolean = true): Float? =
            MediaServiceAudioEffects.parseReplayGainDb(rawMetadata, preferTrack)

        internal fun computeNormalizationGainDb(
            replayGainDb: Float?,
            isLocal: Boolean,
            formatLabel: String?
        ): Float = MediaServiceAudioEffects.computeNormalizationGainDb(replayGainDb, isLocal, formatLabel)

        internal fun formatLabelFromExoFormat(format: Format?): String? =
            MediaServiceAudioEffects.formatLabelFromExoFormat(format)
    }
}
