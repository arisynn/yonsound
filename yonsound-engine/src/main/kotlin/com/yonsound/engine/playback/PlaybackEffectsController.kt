package com.yonsound.engine.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EqPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executor
import kotlin.math.abs

internal const val SLEEP_FADE_OUT_WINDOW_MS = 10_000L
private const val SLEEP_FADE_STEPS = 20

/**
 * Pure-JVM volume envelope helper for the final [fadeWindowMs] of a timed sleep timer.
 * Returns `1f` outside the window and scales smoothly down toward `0f` as [remainingMs] reaches 0.
 */
internal fun computeSleepFadeFactor(
    remainingMs: Long,
    fadeWindowMs: Long = SLEEP_FADE_OUT_WINDOW_MS
): Float {
    if (fadeWindowMs <= 0L || remainingMs >= fadeWindowMs) return 1f
    if (remainingMs <= 0L) return 0f
    return (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * Coordinates sleep timer, crossfade volume envelope, 5-band equalizer commands,
 * skip-silence, volume normalization, and preferred audio output device sync with [YonsoundMediaService].
 */
internal class PlaybackEffectsController(
    private val scope: CoroutineScope,
    private val mainExecutor: Executor,
    private val flags: MutableStateFlow<EngineFlags>,
    private val events: MutableSharedFlow<EngineEvent>,
    private val isActiveController: (MediaController) -> Boolean,
    private val playerCommand: (MediaController.() -> Unit) -> Unit,
    private val onPause: () -> Unit
) {
    private var sleepTimerJob: Job? = null
    private var sleepFadeApplied = false
    private var skipSilenceRequest = 0
    private var normalizeAudioRequest = 0
    private var audioDeviceRequest = 0
    private var crossfadeVolumeApplied = false
    private var currentSleepFadeFactor = 1.0f
    private var currentCrossfadeFactor = 1.0f

    private fun pushVolumeFactors(
        player: Player,
        sleepFade: Float? = null,
        crossfade: Float? = null
    ) {
        if (sleepFade != null) currentSleepFadeFactor = sleepFade.coerceIn(0f, 1f)
        if (crossfade != null) currentCrossfadeFactor = crossfade.coerceIn(0f, 1f)
        val cmd = YonsoundSourceBridge.setVolumeFactorsCommand()
        if (player is MediaController && player.isConnected && player.availableSessionCommands.contains(cmd)) {
            val args = Bundle().apply {
                if (sleepFade != null) putFloat(YonsoundSourceBridge.VOLUME_SLEEP_FADE_FACTOR, currentSleepFadeFactor)
                if (crossfade != null) putFloat(YonsoundSourceBridge.VOLUME_CROSSFADE_FACTOR, currentCrossfadeFactor)
            }
            player.sendCustomCommand(cmd, args)
        } else {
            runCatching { player.volume = (currentSleepFadeFactor * currentCrossfadeFactor).coerceIn(0f, 1f) }
        }
    }

    private fun restoreSleepFadeVolumeIfNeeded() {
        if (sleepFadeApplied) {
            sleepFadeApplied = false
            playerCommand { pushVolumeFactors(this, sleepFade = 1.0f) }
        }
    }

    fun setSleepTimer(durationMinutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreSleepFadeVolumeIfNeeded()
        if (durationMinutes == null || durationMinutes <= 0) {
            flags.update { it.copy(sleepTimerEndsAtEpochMs = null, sleepAtEndOfTrack = false) }
            return
        }
        scheduleSleepTimerUntil(System.currentTimeMillis() + durationMinutes.toLong() * 60_000L)
    }

    fun extendSleepTimer(addMinutes: Int = 5) {
        if (addMinutes <= 0) return
        val base = flags.value.sleepTimerEndsAtEpochMs?.takeIf { it > System.currentTimeMillis() }
            ?: System.currentTimeMillis()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreSleepFadeVolumeIfNeeded()
        scheduleSleepTimerUntil(base + addMinutes.toLong() * 60_000L)
    }

    private fun scheduleSleepTimerUntil(endsAtEpochMs: Long) {
        flags.update { it.copy(sleepTimerEndsAtEpochMs = endsAtEpochMs, sleepAtEndOfTrack = false) }
        sleepTimerJob = scope.launch {
            val totalRemaining = (endsAtEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
            val preFadeMs = (totalRemaining - SLEEP_FADE_OUT_WINDOW_MS).coerceAtLeast(0L)
            if (preFadeMs > 0L) {
                delay(preFadeMs)
            }
            val fadeStartRemaining = (endsAtEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
            val fadeDuration = fadeStartRemaining.coerceAtMost(SLEEP_FADE_OUT_WINDOW_MS)
            if (fadeDuration > 0L) {
                val stepMs = (fadeDuration / SLEEP_FADE_STEPS).coerceAtLeast(100L)
                while (true) {
                    val rem = endsAtEpochMs - System.currentTimeMillis()
                    if (rem <= 0L) break
                    val targetVolume = computeSleepFadeFactor(rem, fadeDuration).coerceAtLeast(0.02f)
                    sleepFadeApplied = true
                    playerCommand { pushVolumeFactors(this, sleepFade = targetVolume) }
                    delay(minOf(stepMs, rem))
                }
            }
            onPause()
            restoreSleepFadeVolumeIfNeeded()
            flags.update { it.copy(sleepTimerEndsAtEpochMs = null) }
        }
    }

    fun onPlaybackResumed() {
        restoreSleepFadeVolumeIfNeeded()
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreSleepFadeVolumeIfNeeded()
        flags.update {
            it.copy(
                sleepTimerEndsAtEpochMs = null,
                sleepAtEndOfTrack = enabled
            )
        }
    }

    fun handleSleepAtEndOfTrackOnTransition(player: Player, isNaturalEnd: Boolean) {
        if (isNaturalEnd && flags.value.sleepAtEndOfTrack) {
            flags.update { it.copy(sleepAtEndOfTrack = false) }
            player.pause()
            if (crossfadeVolumeApplied) {
                crossfadeVolumeApplied = false
                pushVolumeFactors(player, crossfade = 1.0f)
            }
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 5)
        flags.update { it.copy(crossfadeSeconds = clamped) }
        if (clamped == 0 && crossfadeVolumeApplied) {
            crossfadeVolumeApplied = false
            playerCommand { pushVolumeFactors(this, crossfade = 1.0f) }
        }
    }

    fun applyCrossfadeTick(player: Player, crossfadeSeconds: Int, durationMs: Long, positionMs: Long) {
        if (sleepFadeApplied) return
        if (crossfadeSeconds > 0 && player.isPlaying) {
            val cfMs = crossfadeSeconds * 1000L
            if (durationMs > cfMs * 2) {
                val remaining = (durationMs - positionMs).coerceAtLeast(0L)
                val targetVol = when {
                    remaining < cfMs -> (remaining.toFloat() / cfMs.toFloat()).coerceIn(0.08f, 1f)
                    positionMs < cfMs.coerceAtMost(2_500L) ->
                        (positionMs.toFloat() / cfMs.coerceAtMost(2_500L).toFloat()).coerceIn(0.15f, 1f)
                    else -> 1f
                }
                if (abs(currentCrossfadeFactor - targetVol) > 0.02f || (targetVol == 1f && crossfadeVolumeApplied)) {
                    pushVolumeFactors(player, crossfade = targetVol)
                    crossfadeVolumeApplied = targetVol < 0.99f
                }
            } else if (crossfadeVolumeApplied) {
                crossfadeVolumeApplied = false
                pushVolumeFactors(player, crossfade = 1f)
            }
        } else if (crossfadeVolumeApplied) {
            crossfadeVolumeApplied = false
            pushVolumeFactors(player, crossfade = 1f)
        }
    }

    fun setEqPreset(preset: EqPreset) {
        val bands = preset.bandLevelsMb
        flags.update { it.copy(eqPreset = preset, eqBandLevelsMb = bands) }
        sendEqToService(bands)
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) {
        if (bandIndex !in 0..4) return
        val clamped = levelMb.coerceIn(-600, 600)
        val updated = flags.value.eqBandLevelsMb.toMutableList().apply {
            while (size < 5) add(0)
            this[bandIndex] = clamped
        }
        val matchedPreset = EqPreset.entries.firstOrNull { it != EqPreset.CUSTOM && it.bandLevelsMb == updated }
            ?: EqPreset.CUSTOM
        flags.update { it.copy(eqPreset = matchedPreset, eqBandLevelsMb = updated) }
        sendEqToService(updated)
    }

    @OptIn(UnstableApi::class)
    private fun sendEqToService(bands: List<Int>) = playerCommand {
        val args = Bundle().apply {
            putIntArray(YonsoundSourceBridge.EQ_BANDS_MB, bands.take(5).toIntArray())
        }
        sendCustomCommand(YonsoundSourceBridge.setEqCommand(), args)
    }

    @OptIn(UnstableApi::class)
    fun syncNormalizeAudio(player: MediaController, enabled: Boolean) {
        val request = ++normalizeAudioRequest
        val args = Bundle().apply {
            putBoolean(YonsoundSourceBridge.NORMALIZE_AUDIO_ENABLED, enabled)
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.setNormalizeAudioCommand(), args)
        result.addListener({
            if (isActiveController(player) && request == normalizeAudioRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    flags.update {
                        it.copy(normalizeAudio = reply.extras.getBoolean(YonsoundSourceBridge.NORMALIZE_AUDIO_ENABLED, enabled))
                    }
                }
            }
        }, mainExecutor)
    }

    @OptIn(UnstableApi::class)
    fun readSkipSilence(player: MediaController, enabled: Boolean? = null) {
        val request = ++skipSilenceRequest
        val args = Bundle().apply {
            enabled?.let { putBoolean(YonsoundSourceBridge.SKIP_SILENCE_ENABLED, it) }
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.skipSilenceCommand(), args)
        result.addListener({
            if (isActiveController(player) && request == skipSilenceRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    flags.update {
                        it.copy(skipSilence = reply.extras.getBoolean(YonsoundSourceBridge.SKIP_SILENCE_ENABLED))
                    }
                } else if (enabled != null) {
                    events.tryEmit(EngineEvent.Error("SKIP_SILENCE_FAILED", "Gagal mengubah lewati hening", true))
                }
            }
        }, mainExecutor)
    }

    @OptIn(UnstableApi::class)
    fun readPreferredAudioDevice(
        player: MediaController,
        deviceId: Int? = null,
        apply: Boolean = false
    ) {
        val request = ++audioDeviceRequest
        val args = Bundle().apply {
            if (apply) {
                putInt(
                    YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                    deviceId ?: YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                )
            }
        }
        val result = player.sendCustomCommand(YonsoundSourceBridge.setPreferredAudioDeviceCommand(), args)
        result.addListener({
            if (isActiveController(player) && request == audioDeviceRequest) {
                val reply = runCatching { result.get() }.getOrNull()
                if (reply?.resultCode == SessionResult.RESULT_SUCCESS) {
                    val rawId = reply.extras.getInt(
                        YonsoundSourceBridge.PREFERRED_AUDIO_DEVICE_ID,
                        YonsoundSourceBridge.AUDIO_DEVICE_UNSET
                    )
                    val resolvedId = rawId.takeIf { it != YonsoundSourceBridge.AUDIO_DEVICE_UNSET }
                    flags.update { it.copy(preferredAudioDeviceId = resolvedId) }
                }
            }
        }, mainExecutor)
    }

    fun release() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreSleepFadeVolumeIfNeeded()
    }
}
