package com.yonsound.engine.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.network.IdentityCallFactory
import java.util.Locale

/**
 * Background playback and system media controls ([MediaSessionService]).
 *
 * Delegates stream resolution to [YonsoundDataSource] / [HybridLocalBypassDataSource],
 * MediaSession callbacks to [MediaSessionCallbackHandler], and DSP/audio routing to [MediaServiceAudioEffects].
 *
 * Invariant: FQCN `com.yonsound.engine.playback.YonsoundMediaService` is registered in `AndroidManifest.xml`.
 */
@OptIn(UnstableApi::class)
class YonsoundMediaService : MediaSessionService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private lateinit var audioEffects: MediaServiceAudioEffects
    private val widgetLyricTickRunnable = object : Runnable {
        override fun run() {
            val player = mediaSession?.player ?: return
            if (!player.isPlaying || player.currentMediaItem == null) return
            broadcastWidgetState(player, positionTickOnly = true)
            mainHandler.postDelayed(this, 2_500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        YonsoundSourceBridge.initializeContext(applicationContext)
        audioEffects = MediaServiceAudioEffects(this, mainHandler)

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

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(1001)
                .setChannelId(PLAYBACK_NOTIFICATION_CHANNEL_ID)
                .build()
        )

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        // Keep gapless transitions seamless when crossfade is disabled.
        player.pauseAtEndOfMediaItems = false

        val sessionBuilder = MediaSession.Builder(this, player)
            .setCallback(
                MediaSessionCallbackHandler(
                    player = player,
                    onApplyEq = audioEffects::applyEqualizerBands,
                    onApplyNormalizeAudio = { enabled -> audioEffects.setNormalizeAudioEnabled(player, enabled) },
                    getNormalizeAudioEnabled = { audioEffects.normalizeAudioEnabled },
                    onApplyPreferredAudioDevice = audioEffects::applyPreferredAudioDevice,
                    getPreferredAudioDeviceId = { audioEffects.preferredAudioDeviceId }
                )
            )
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
                session.setCustomLayout(MediaSessionCallbackHandler.buildNotificationButtons(player))
                prefetchNextForGapless(player)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                session.setCustomLayout(MediaSessionCallbackHandler.buildNotificationButtons(player))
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
                broadcastWidgetState(player)
                mainHandler.removeCallbacks(widgetLyricTickRunnable)
                if (isPlaying && player.currentMediaItem != null) {
                    mainHandler.postDelayed(widgetLyricTickRunnable, 2_500L)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateBackgroundPlaybackFlag(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                audioEffects.resetTrackReplayGain()
                updateBackgroundPlaybackFlag(player)
                audioEffects.publishActiveAudioInfo(player, mediaItem)
                audioEffects.applyVolumeNormalization(player)
                prefetchNextForGapless(player)
                session.setCustomLayout(MediaSessionCallbackHandler.buildNotificationButtons(player))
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
                    prefetchNextForGapless(player)
                } else if (playbackState == Player.STATE_IDLE) {
                    audioEffects.resetTrackReplayGain()
                    YonsoundSourceBridge.notifyActiveAudioInfoChanged(YonsoundSourceBridge.ActiveAudioInfo())
                }
                broadcastWidgetState(player)
            }
        })
        audioEffects.attachEqualizer(player.audioSessionId)
        audioEffects.attachLoudnessEnhancer(player.audioSessionId, player)
        audioEffects.registerAudioDeviceMonitor { mediaSession?.player as? ExoPlayer }
        activeInstance = this
        YonsoundSourceBridge.setLikedIdsChangedListener {
            mainHandler.post {
                mediaSession?.let { activeSession ->
                    activeSession.setCustomLayout(
                        MediaSessionCallbackHandler.buildNotificationButtons(activeSession.player)
                    )
                    broadcastWidgetState(activeSession.player)
                }
            }
        }
        broadcastWidgetState(player)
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
            val player = mediaSession?.player ?: return@post
            when (action) {
                YonsoundSourceBridge.WIDGET_ACTION_PLAY_PAUSE -> {
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        if (player.mediaItemCount > 0 && player.playbackState == Player.STATE_IDLE) {
                            player.prepare()
                        }
                        player.play()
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
        YonsoundSourceBridge.isPlaybackActiveInBackground = player != null &&
            player.playWhenReady &&
            player.mediaItemCount > 0 &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
    }

    /**
     * Proactively resolves the upcoming track's stream URL so ExoPlayer can pre-buffer the next
     * MediaPeriod and splice audio samples gaplessly without stalling on network resolution.
     */
    private fun prefetchNextForGapless(player: Player) {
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

    private fun broadcastWidgetState(player: Player, positionTickOnly: Boolean = false) {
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
        sendBroadcast(intent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null &&
            player.playWhenReady &&
            player.mediaItemCount > 0 &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        ) {
            updateBackgroundPlaybackFlag(player)
            return
        }
        YonsoundSourceBridge.isPlaybackActiveInBackground = false
        runCatching { player?.stop() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(widgetLyricTickRunnable)
        YonsoundSourceBridge.isPlaybackActiveInBackground = false
        if (activeInstance === this) activeInstance = null
        YonsoundSourceBridge.setLikedIdsChangedListener(null)
        if (::audioEffects.isInitialized) {
            audioEffects.release()
        }
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val PLAYBACK_NOTIFICATION_CHANNEL_ID = "yonsound_playback_channel"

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
