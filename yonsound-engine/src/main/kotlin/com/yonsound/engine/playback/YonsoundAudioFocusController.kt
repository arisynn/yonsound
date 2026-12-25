package com.yonsound.engine.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler

/**
 * Pure, unit-testable state machine governing audio focus transitions so transient notification
 * chimes (or spurious OEM/HyperOS `AUDIOFOCUS_GAIN` callbacks) can NEVER start or resume playback
 * unless the app was actively playing and paused specifically by `AUDIOFOCUS_LOSS_TRANSIENT`.
 */
internal class AudioFocusStateMachine {
    enum class FocusChange {
        GAIN,
        LOSS,
        LOSS_TRANSIENT,
        LOSS_TRANSIENT_CAN_DUCK
    }

    enum class FocusAction {
        NONE,
        PAUSE_TRANSIENT,
        PAUSE_PERMANENT,
        DUCK,
        UNDUCK,
        RESUME
    }

    var pausedByTransientLoss: Boolean = false
        private set

    var isDucked: Boolean = false
        private set

    var hasFocus: Boolean = false
        private set

    fun onPlaybackStarted() {
        pausedByTransientLoss = false
        isDucked = false
    }

    fun onFocusRequestResult(granted: Boolean) {
        hasFocus = granted
        if (!granted) {
            pausedByTransientLoss = false
            isDucked = false
        }
    }

    fun onUserPausedOrStopped() {
        pausedByTransientLoss = false
        isDucked = false
    }

    fun onFocusAbandoned() {
        hasFocus = false
        pausedByTransientLoss = false
        isDucked = false
    }

    fun onFocusChange(
        change: FocusChange,
        isPlayingOrIntent: Boolean,
        isUserManuallyPaused: Boolean
    ): FocusAction = when (change) {
        FocusChange.LOSS -> {
            hasFocus = false
            pausedByTransientLoss = false
            isDucked = false
            FocusAction.PAUSE_PERMANENT
        }
        FocusChange.LOSS_TRANSIENT -> {
            hasFocus = false
            isDucked = false
            if (isPlayingOrIntent && !isUserManuallyPaused) {
                pausedByTransientLoss = true
                FocusAction.PAUSE_TRANSIENT
            } else {
                pausedByTransientLoss = false
                FocusAction.NONE
            }
        }
        FocusChange.LOSS_TRANSIENT_CAN_DUCK -> {
            if (isPlayingOrIntent && !isUserManuallyPaused) {
                isDucked = true
                FocusAction.DUCK
            } else {
                FocusAction.NONE
            }
        }
        FocusChange.GAIN -> {
            hasFocus = true
            when {
                pausedByTransientLoss && !isUserManuallyPaused -> {
                    pausedByTransientLoss = false
                    isDucked = false
                    FocusAction.RESUME
                }
                isDucked -> {
                    isDucked = false
                    FocusAction.UNDUCK
                }
                else -> {
                    pausedByTransientLoss = false
                    FocusAction.NONE
                }
            }
        }
    }
}

/**
 * Android [AudioManager] focus controller replacing ExoPlayer's opaque internal focus handler.
 *
 * Explicitly handles:
 * - Notification chimes / transient focus loss without resurrecting a manually paused track.
 * - Spurious `AUDIOFOCUS_GAIN` broadcasts sent by some OEM skins (including HyperOS).
 * - Android 17 (API 37) background audio hardening where `requestAudioFocus` may return
 *   [AudioManager.AUDIOFOCUS_REQUEST_FAILED] instead of throwing an exception.
 */
internal class YonsoundAudioFocusController(
    context: Context,
    private val mainHandler: Handler,
    private val isPlayingOrIntent: () -> Boolean,
    private val isUserManuallyPaused: () -> Boolean,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit,
    private val onSetDucking: (ducked: Boolean) -> Unit,
    private val onFocusDenied: () -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val stateMachine = AudioFocusStateMachine()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val mapped = when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> AudioFocusStateMachine.FocusChange.GAIN
            AudioManager.AUDIOFOCUS_LOSS -> AudioFocusStateMachine.FocusChange.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> AudioFocusStateMachine.FocusChange.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AudioFocusStateMachine.FocusChange.LOSS_TRANSIENT_CAN_DUCK
            else -> return@OnAudioFocusChangeListener
        }
        mainHandler.post {
            when (
                stateMachine.onFocusChange(
                    change = mapped,
                    isPlayingOrIntent = isPlayingOrIntent(),
                    isUserManuallyPaused = isUserManuallyPaused()
                )
            ) {
                AudioFocusStateMachine.FocusAction.PAUSE_TRANSIENT -> onPause()
                AudioFocusStateMachine.FocusAction.PAUSE_PERMANENT -> {
                    onSetDucking(false)
                    onPause()
                    abandonFocus()
                }
                AudioFocusStateMachine.FocusAction.DUCK -> onSetDucking(true)
                AudioFocusStateMachine.FocusAction.UNDUCK -> onSetDucking(false)
                AudioFocusStateMachine.FocusAction.RESUME -> {
                    onSetDucking(false)
                    onResume()
                }
                AudioFocusStateMachine.FocusAction.NONE -> Unit
            }
        }
    }

    private val focusRequest: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
            .build()
    } else {
        null
    }

    val isPausedByTransientFocusLoss: Boolean
        get() = stateMachine.pausedByTransientLoss

    fun requestFocusForPlayback(): Boolean {
        stateMachine.onPlaybackStarted()
        val mgr = audioManager ?: run {
            stateMachine.onFocusRequestResult(false)
            return false
        }
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                mgr.requestAudioFocus(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                mgr.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        stateMachine.onFocusRequestResult(granted)
        if (!granted) {
            onFocusDenied()
        }
        return granted
    }

    fun onUserPausedOrStopped() {
        stateMachine.onUserPausedOrStopped()
        onSetDucking(false)
        abandonFocus()
    }

    fun abandonFocus() {
        stateMachine.onFocusAbandoned()
        onSetDucking(false)
        val mgr = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                mgr.abandonAudioFocusRequest(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                mgr.abandonAudioFocus(focusChangeListener)
            }
        }
    }

    fun release() {
        abandonFocus()
    }
}
