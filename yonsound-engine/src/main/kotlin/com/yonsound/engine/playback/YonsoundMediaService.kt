package com.yonsound.engine.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.KeyEvent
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
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.network.IdentityCallFactory
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.YonsoundDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** Background playback and system media controls. */
@OptIn(UnstableApi::class)
class YonsoundMediaService : MediaSessionService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var lastEqBandsMb: IntArray = intArrayOf(0, 0, 0, 0, 0)
    private var normalizeAudioEnabled: Boolean = false
    private var currentReplayGainDb: Float? = null
    private var normalizationAppliedAttenuation: Boolean = false
    private var preferredAudioDeviceId: Int? = null
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

    override fun onCreate() {
        super.onCreate()
        YonsoundSourceBridge.configureCacheDir(applicationContext.cacheDir)
        val upstreamFactory = OkHttpDataSource.Factory(
            IdentityCallFactory(YonsoundHttp.defaultClient(), YonsoundSourceBridge.identities)
        )
        val localFactory = DefaultDataSource.Factory(this)
        val sourceFactory = DataSource.Factory {
            HybridLocalBypassDataSource(
                localSource = localFactory.createDataSource(),
                streamingSource = YonsoundDataSource(upstreamFactory.createDataSource())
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
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 600,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(1001)
                .setChannelId("yonsound_playback_channel")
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
                SessionCallback(
                    player = player,
                    onApplyEq = ::applyEqualizerBands,
                    onApplyNormalizeAudio = { enabled -> setNormalizeAudioEnabled(player, enabled) },
                    getNormalizeAudioEnabled = { normalizeAudioEnabled },
                    onApplyPreferredAudioDevice = ::applyPreferredAudioDevice,
                    getPreferredAudioDeviceId = { preferredAudioDeviceId }
                )
            )
            .setCustomLayout(buildNotificationButtons(player))
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            sessionBuilder.setSessionActivity(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        }
        val session = sessionBuilder.build()
        mediaSession = session

        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                session.setCustomLayout(buildNotificationButtons(player))
                prefetchNextForGapless(player)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                session.setCustomLayout(buildNotificationButtons(player))
                prefetchNextForGapless(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                updateBackgroundPlaybackFlag(player)
                prefetchNextForGapless(player)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attachEqualizer(audioSessionId)
                attachLoudnessEnhancer(audioSessionId, player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateBackgroundPlaybackFlag(player)
                broadcastWidgetState(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateBackgroundPlaybackFlag(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentReplayGainDb = null
                updateBackgroundPlaybackFlag(player)
                publishActiveAudioInfo(player, mediaItem)
                applyVolumeNormalization(player)
                prefetchNextForGapless(player)
                session.setCustomLayout(buildNotificationButtons(player))
                broadcastWidgetState(player)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val audioFormat = extractSelectedAudioFormat(tracks) ?: player.audioFormat
                audioFormat?.metadata?.let { meta ->
                    extractReplayGainFromMetadata(meta)?.let { gainDb ->
                        currentReplayGainDb = gainDb
                    }
                }
                publishActiveAudioInfo(player, player.currentMediaItem, audioFormat)
                applyVolumeNormalization(player)
            }

            override fun onMetadata(metadata: Metadata) {
                val gainDb = extractReplayGainFromMetadata(metadata)
                if (gainDb != null && gainDb != currentReplayGainDb) {
                    currentReplayGainDb = gainDb
                    applyVolumeNormalization(player)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateBackgroundPlaybackFlag(player)
                if (playbackState == Player.STATE_READY) {
                    publishActiveAudioInfo(player, player.currentMediaItem)
                    applyVolumeNormalization(player)
                    prefetchNextForGapless(player)
                } else if (playbackState == Player.STATE_IDLE) {
                    currentReplayGainDb = null
                    YonsoundSourceBridge.notifyActiveAudioInfoChanged(YonsoundSourceBridge.ActiveAudioInfo())
                }
                broadcastWidgetState(player)
            }
        })
        attachEqualizer(player.audioSessionId)
        attachLoudnessEnhancer(player.audioSessionId, player)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val activeId = preferredAudioDeviceId ?: return
                if (removedDevices?.any { it.id == activeId } == true) {
                    val activePlayer = mediaSession?.player as? ExoPlayer ?: return
                    applyPreferredAudioDevice(activePlayer, null)
                }
            }
        }
        audioDeviceCallback = deviceCallback
        runCatching { audioManager?.registerAudioDeviceCallback(deviceCallback, mainHandler) }
        activeInstance = this
        YonsoundSourceBridge.setLikedIdsChangedListener {
            mainHandler.post {
                mediaSession?.let { activeSession ->
                    activeSession.setCustomLayout(buildNotificationButtons(activeSession.player))
                }
            }
        }
        broadcastWidgetState(player)
    }

    private fun buildNotificationButtons(player: Player): List<CommandButton> {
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { handleWidgetCommand(it) }
        return super.onStartCommand(intent, flags, startId)
    }

    fun handleWidgetCommand(action: String) {
        mainHandler.post {
            val player = mediaSession?.player ?: return@post
            when (action) {
                YonsoundSourceBridge.WIDGET_ACTION_PLAY_PAUSE -> {
                    if (player.isPlaying) player.pause() else player.play()
                    broadcastWidgetState(player)
                }
                YonsoundSourceBridge.WIDGET_ACTION_NEXT -> {
                    if (player.mediaItemCount > 0) {
                        player.seekToNext()
                        broadcastWidgetState(player)
                    }
                }
                YonsoundSourceBridge.WIDGET_ACTION_PREV -> {
                    if (player.mediaItemCount > 0) {
                        player.seekToPrevious()
                        broadcastWidgetState(player)
                    }
                }
            }
        }
    }

    private fun attachEqualizer(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = lastEqBandsMb.any { it != 0 }
            }
            applyEqualizerBands(lastEqBandsMb)
        }
    }

    private fun applyEqualizerBands(bandsMb: IntArray) {
        if (bandsMb.size < 5) return
        lastEqBandsMb = bandsMb.copyOf(5)
        val eq = equalizer ?: return
        runCatching {
            val isFlat = lastEqBandsMb.all { it == 0 }
            eq.enabled = !isFlat
            val numBands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minMb = range.getOrElse(0) { (-1500).toShort() }.toInt()
            val maxMb = range.getOrElse(1) { 1500.toShort() }.toInt()
            for (b in 0 until numBands) {
                val mappedIdx = ((b * 4f) / (numBands - 1).coerceAtLeast(1)).toInt().coerceIn(0, 4)
                val target = lastEqBandsMb[mappedIdx].coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), target)
            }
        }
    }

    private fun attachLoudnessEnhancer(audioSessionId: Int, player: ExoPlayer) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = false
            }
            applyVolumeNormalization(player)
        }
    }

    private fun setNormalizeAudioEnabled(player: ExoPlayer, enabled: Boolean): Boolean {
        normalizeAudioEnabled = enabled
        applyVolumeNormalization(player)
        return normalizeAudioEnabled
    }

    private fun applyVolumeNormalization(player: ExoPlayer?) {
        val enhancer = loudnessEnhancer
        if (!normalizeAudioEnabled) {
            runCatching {
                enhancer?.setTargetGain(0)
                enhancer?.enabled = false
            }
            if (normalizationAppliedAttenuation) {
                normalizationAppliedAttenuation = false
                runCatching { player?.volume = 1.0f }
            }
            return
        }

        val item = player?.currentMediaItem
        val extras = item?.mediaMetadata?.extras
        val isLocal = !extras?.getString("localUri").isNullOrBlank()
        val formatLabel = extras?.getString("audioFormat")
            ?: formatLabelFromExoFormat(player?.audioFormat)
        val targetDb = computeNormalizationGainDb(
            replayGainDb = currentReplayGainDb,
            isLocal = isLocal,
            formatLabel = formatLabel
        )

        if (targetDb >= 0f) {
            if (normalizationAppliedAttenuation) {
                normalizationAppliedAttenuation = false
                runCatching { player?.volume = 1.0f }
            }
            val gainMb = (targetDb * 100f).roundToInt().coerceIn(0, 600)
            runCatching {
                enhancer?.setTargetGain(gainMb)
                enhancer?.enabled = gainMb > 0
            }
        } else {
            runCatching {
                enhancer?.setTargetGain(0)
                enhancer?.enabled = false
            }
            val linearGain = 10.0.pow(targetDb / 20.0).toFloat().coerceIn(0.45f, 1.0f)
            normalizationAppliedAttenuation = true
            runCatching { player?.volume = linearGain }
        }
    }

    private fun extractSelectedAudioFormat(tracks: Tracks): Format? {
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        return group.getTrackFormat(i)
                    }
                }
                if (group.length > 0) return group.getTrackFormat(0)
            }
        }
        return null
    }

    private fun publishActiveAudioInfo(
        player: ExoPlayer,
        mediaItem: MediaItem?,
        explicitFormat: Format? = null
    ) {
        val format = explicitFormat ?: player.audioFormat
        val extras = mediaItem?.mediaMetadata?.extras
        val formatLabel = extras?.getString("audioFormat")?.takeIf { it.isNotBlank() }
            ?: formatLabelFromExoFormat(format)
        val rawBitrate = format?.let { fmt ->
            fmt.averageBitrate.takeIf { it > 0 }
                ?: fmt.peakBitrate.takeIf { it > 0 }
                ?: fmt.bitrate.takeIf { it > 0 }
        }
        val bitrateKbps = rawBitrate?.let { (it / 1000).coerceAtLeast(1) }
            ?: extras?.getInt("bitrateKbps", 0)?.takeIf { it > 0 }
        val sampleRateHz = format?.sampleRate?.takeIf { it > 0 }
            ?: extras?.getInt("sampleRateHz", 0)?.takeIf { it > 0 }

        YonsoundSourceBridge.notifyActiveAudioInfoChanged(
            YonsoundSourceBridge.ActiveAudioInfo(
                formatLabel = formatLabel,
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRateHz
            )
        )
    }

    private fun extractReplayGainFromMetadata(metadata: Metadata): Float? {
        var albumFallback: Float? = null
        for (i in 0 until metadata.length()) {
            val raw = metadata.get(i).toString()
            val trackGain = parseReplayGainDb(raw, preferTrack = true)
            if (trackGain != null) return trackGain
            if (albumFallback == null) {
                albumFallback = parseReplayGainDb(raw, preferTrack = false)
            }
        }
        return albumFallback
    }

    private fun applyPreferredAudioDevice(player: ExoPlayer, deviceId: Int?): Pair<Boolean, Int?> {
        if (deviceId == null || deviceId == YonsoundSourceBridge.AUDIO_DEVICE_UNSET) {
            runCatching { player.setPreferredAudioDevice(null) }
            preferredAudioDeviceId = null
            YonsoundSourceBridge.notifyPreferredAudioDeviceChanged(null)
            return true to null
        }
        val mgr = audioManager ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.also {
            audioManager = it
        }
        val outputs = runCatching { mgr?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        val targetDevice = outputs?.firstOrNull { it.id == deviceId }
            ?: if (deviceId == YonsoundSourceBridge.AUDIO_DEVICE_BUILTIN_SPEAKER) {
                outputs?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            } else {
                null
            }
            ?: return false to preferredAudioDeviceId

        val applied = runCatching {
            player.setPreferredAudioDevice(targetDevice)
            true
        }.getOrDefault(false)
        if (!applied) return false to preferredAudioDeviceId

        preferredAudioDeviceId = targetDevice.id
        YonsoundSourceBridge.notifyPreferredAudioDeviceChanged(targetDevice.id)
        return true to targetDevice.id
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

    private fun broadcastWidgetState(player: Player) {
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val intent = Intent(YonsoundSourceBridge.WIDGET_STATE_BROADCAST).apply {
            setPackage(packageName)
            putExtra("title", meta?.title?.toString().orEmpty())
            putExtra("artist", meta?.artist?.toString().orEmpty())
            putExtra("artworkUrl", meta?.artworkUri?.toString().orEmpty())
            putExtra("isPlaying", player.isPlaying)
            putExtra("hasTrack", item != null)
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
        YonsoundSourceBridge.isPlaybackActiveInBackground = false
        if (activeInstance === this) activeInstance = null
        YonsoundSourceBridge.setLikedIdsChangedListener(null)
        audioDeviceCallback?.let { cb ->
            runCatching { audioManager?.unregisterAudioDeviceCallback(cb) }
        }
        audioDeviceCallback = null
        audioManager = null
        preferredAudioDeviceId = null
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        runCatching { equalizer?.release() }
        equalizer = null
        YonsoundSourceBridge.notifyActiveAudioInfoChanged(YonsoundSourceBridge.ActiveAudioInfo())
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private class SessionCallback(
        private val player: ExoPlayer,
        private val onApplyEq: (IntArray) -> Unit,
        private val onApplyNormalizeAudio: (Boolean) -> Boolean,
        private val getNormalizeAudioEnabled: () -> Boolean,
        private val onApplyPreferredAudioDevice: (ExoPlayer, Int?) -> Pair<Boolean, Int?>,
        private val getPreferredAudioDeviceId: () -> Int?
    ) : MediaSession.Callback {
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
                        .add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
                        .add(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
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
                    if (player.isPlaying) {
                        player.pause()
                    } else if (player.mediaItemCount > 0) {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (player.mediaItemCount > 0) {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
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
                KeyEvent.KEYCODE_HEADSETHOOK -> {
                    if (player.mediaItemCount > 0 && player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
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
                    player.shuffleModeEnabled = !player.shuffleModeEnabled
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
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
        }
    }

    companion object {
        @Volatile
        var activeInstance: YonsoundMediaService? = null
            private set

        val isPlaybackActiveInBackground: Boolean
            get() = YonsoundSourceBridge.isPlaybackActiveInBackground

        private val replayGainTrackRegex = Regex(
            """(?i)replaygain_track_gain\s*[=:,\]\s]*?(?:values?\s*=\s*\[)?\s*([+-]?\d+(?:\.\d+)?)\s*(?:db)?"""
        )
        private val replayGainAlbumRegex = Regex(
            """(?i)replaygain_album_gain\s*[=:,\]\s]*?(?:values?\s*=\s*\[)?\s*([+-]?\d+(?:\.\d+)?)\s*(?:db)?"""
        )
        private val r128TrackRegex = Regex(
            """(?i)r128_track_gain\s*[=:,\]\s]*?(?:values?\s*=\s*\[)?\s*([+-]?\d+)"""
        )
        private val losslessFormats = setOf("FLAC", "WAV", "ALAC", "AIFF", "PCM")

        internal fun parseReplayGainDb(rawMetadata: String, preferTrack: Boolean = true): Float? {
            if (rawMetadata.isBlank()) return null
            if (preferTrack) {
                replayGainTrackRegex.find(rawMetadata)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    ?.let { return it.coerceIn(-12f, 12f) }
                r128TrackRegex.find(rawMetadata)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?.let { rawQ78 -> return (rawQ78 / 256.0f + 5.0f).coerceIn(-12f, 12f) }
            } else {
                replayGainAlbumRegex.find(rawMetadata)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    ?.let { return it.coerceIn(-12f, 12f) }
            }
            return null
        }

        internal fun computeNormalizationGainDb(
            replayGainDb: Float?,
            isLocal: Boolean,
            formatLabel: String?
        ): Float {
            if (replayGainDb != null) {
                return replayGainDb.coerceIn(-6.0f, 6.0f)
            }
            val cleanFormat = formatLabel?.trim()?.uppercase(Locale.ROOT)
            return when {
                isLocal && cleanFormat in losslessFormats -> 2.2f
                isLocal -> 1.2f
                else -> 1.5f
            }
        }

        internal fun formatLabelFromExoFormat(format: Format?): String? {
            if (format == null) return null
            val mime = format.sampleMimeType?.lowercase(Locale.ROOT).orEmpty()
            val codec = format.codecs?.lowercase(Locale.ROOT).orEmpty()
            return when {
                mime.contains("flac") || codec.contains("flac") -> "FLAC"
                mime.contains("opus") || codec.contains("opus") -> "OPUS"
                mime.contains("mp4a") || mime.contains("aac") || codec.startsWith("mp4a") -> "M4A"
                mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
                mime.contains("vorbis") || mime.contains("ogg") -> "OGG"
                mime.contains("alac") || codec.contains("alac") -> "ALAC"
                mime.contains("wav") || mime.contains("raw") -> "WAV"
                mime.isNotBlank() -> mime.substringAfter('/').uppercase(Locale.ROOT)
                else -> null
            }
        }
    }
}

private const val ACTION_TOGGLE_LIKE = "com.yonsound.action.TOGGLE_LIKE"
private const val ACTION_TOGGLE_SHUFFLE = "com.yonsound.action.TOGGLE_SHUFFLE"
private const val ACTION_CYCLE_REPEAT = "com.yonsound.action.CYCLE_REPEAT"

private fun MediaSession.ControllerInfo.isOwnApp(): Boolean = uid == Process.myUid()

/**
 * Clean bypass router: routes `content://` and `file://` URIs directly to Android Media3's
 * ContentDataSource / FileDataSource (0 bandwidth, lossless FLAC/MP3/M4A/OPUS), while delegating
 * `yonsound://` URIs untouched to [YonsoundDataSource].
 */
@OptIn(UnstableApi::class)
private class HybridLocalBypassDataSource(
    private val localSource: DataSource,
    private val streamingSource: DataSource
) : DataSource {
    private var activeSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        localSource.addTransferListener(transferListener)
        streamingSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme?.lowercase()
        if (scheme == "content" || scheme == "file") {
            activeSource = localSource
            return localSource.open(dataSpec)
        }
        if (scheme == YonsoundSourceBridge.SCHEME && dataSpec.uri.host == YonsoundSourceBridge.HOST_TRACK) {
            val trackId = dataSpec.uri.lastPathSegment
            val offlineUri = trackId?.let { YonsoundSourceBridge.resolveOfflineDownloadUri(it) }
            if (offlineUri != null) {
                activeSource = localSource
                return localSource.open(dataSpec.withUri(Uri.parse(offlineUri)))
            }
        }
        activeSource = streamingSource
        return streamingSource.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val active = activeSource ?: return C.RESULT_END_OF_INPUT
        return active.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeSource?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            activeSource?.close()
        } finally {
            activeSource = null
        }
    }
}

@OptIn(UnstableApi::class)
internal class YonsoundDataSource(
    private val upstream: DataSource,
    private val resolveStream: suspend (String, AudioQuality) -> ResolvedStream =
        { id, quality -> YonsoundSourceBridge.provider.resolveStream(id, quality) },
    private val invalidateStream: (AudioQuality, ResolvedStream) -> Unit =
        { quality, expired -> YonsoundSourceBridge.provider.invalidate(quality, expired) }
) : DataSource by upstream {
    private var currentTrackId: String? = null
    private var currentQuality = AudioQuality.HIGH

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val trackId = uri.lastPathSegment?.takeIf {
            uri.scheme == YonsoundSourceBridge.SCHEME && uri.host == YonsoundSourceBridge.HOST_TRACK &&
                uri.pathSegments.size == 1 && YonsoundSourceBridge.isTrackId(it)
        } ?: throw TerminalStreamException("Invalid media URI")
        if (trackId != currentTrackId) {
            currentTrackId = trackId
            currentQuality = YonsoundSourceBridge.getQuality()
        }
        val quality = currentQuality
        val stream = resolve(trackId, quality)
        return try {
            openStream(dataSpec, stream)
        } catch (error: HttpDataSource.InvalidResponseCodeException) {
            if (error.responseCode != 403 && error.responseCode != 410) throw error
            upstream.close()
            invalidateStream(quality, stream)
            openStream(dataSpec, resolve(trackId, quality))
        }
    }

    private fun openStream(dataSpec: DataSpec, stream: ResolvedStream): Long {
        // Penanda internal agar IdentityCallFactory mengirim lewat proxy yang sama dengan saat resolve.
        val headers = stream.identityId
            ?.let { stream.requestHeaders + (IdentityCallFactory.IDENTITY_HEADER to it) }
            ?: stream.requestHeaders
        val targetSpec = if (headers.isEmpty()) {
            dataSpec.withUri(Uri.parse(stream.url))
        } else {
            dataSpec.buildUpon()
                .setUri(Uri.parse(stream.url))
                .setHttpRequestHeaders(dataSpec.httpRequestHeaders + headers)
                .build()
        }
        return try {
            upstream.open(targetSpec).also { YonsoundSourceBridge.notifyStreamOpened(stream) }
        } catch (error: IOException) {
            YonsoundDiagnostics.failure(
                DiagnosticOperation.OPEN_STREAM,
                error,
                stream.sourceClient,
                httpStatus = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            )
            throw error
        }
    }

    private fun resolve(trackId: String, quality: AudioQuality): ResolvedStream {
        YonsoundSourceBridge.notifyResolving(true)
        try {
            // F12: jalankan pada Dispatchers.IO dengan timeout eksplisit agar thread loader Media3 tidak tertahan tanpa batas.
            val stream = runBlocking(Dispatchers.IO) {
                withTimeout(INTERACTIVE_RESOLVE_TIMEOUT_MS) {
                    resolveStream(trackId, quality)
                }
            }
            YonsoundSourceBridge.notifyResolved(trackId, stream.bitrateKbps)
            return stream
        } catch (error: TimeoutCancellationException) {
            throw IOException("Audio stream resolution timed out", error)
        } catch (error: StreamSignInRequiredException) {
            YonsoundSourceBridge.verificationPending = true
            throw TerminalStreamException("Source requires verification", error)
        } catch (error: StreamRateLimitedException) {
            throw TerminalStreamException("Source is rate limited", error)
        } catch (error: StreamUnavailableException) {
            throw TerminalStreamException("Track unavailable", error)
        } catch (error: Exception) {
            throw IOException("Could not resolve audio stream", error)
        } finally {
            YonsoundSourceBridge.notifyResolving(false)
        }
    }

    private companion object {
        const val INTERACTIVE_RESOLVE_TIMEOUT_MS = 10_000L
    }
}

private class TerminalStreamException(message: String, cause: Throwable? = null) : IOException(message, cause)

@OptIn(UnstableApi::class)
internal class YonsoundLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(2) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val error = loadErrorInfo.exception
        if (loadErrorInfo.errorCount > 2 || error is TerminalStreamException) return C.TIME_UNSET
        if (error is HttpDataSource.InvalidResponseCodeException &&
            error.responseCode in 400..499 && error.responseCode != 408
        ) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
