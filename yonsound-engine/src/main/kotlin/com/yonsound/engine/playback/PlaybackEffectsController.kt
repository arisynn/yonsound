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
    private var skipSilenceRequest = 0
    private var normalizeAudioRequest = 0
    private var audioDeviceRequest = 0
    private var crossfadeVolumeApplied = false

    fun setSleepTimer(durationMinutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (durationMinutes == null || durationMinutes <= 0) {
            flags.update { it.copy(sleepTimerEndsAtEpochMs = null, sleepAtEndOfTrack = false) }
            return
        }
        val durationMs = durationMinutes.toLong() * 60_000L
        val endsAt = System.currentTimeMillis() + durationMs
        flags.update { it.copy(sleepTimerEndsAtEpochMs = endsAt, sleepAtEndOfTrack = false) }
        sleepTimerJob = scope.launch {
            delay(durationMs)
            onPause()
            flags.update { it.copy(sleepTimerEndsAtEpochMs = null) }
        }
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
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
                player.volume = 1.0f
            }
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 5)
        flags.update { it.copy(crossfadeSeconds = clamped) }
        if (clamped == 0 && crossfadeVolumeApplied) {
            crossfadeVolumeApplied = false
            playerCommand { volume = 1.0f }
        }
    }

    fun applyCrossfadeTick(player: Player, crossfadeSeconds: Int, durationMs: Long, positionMs: Long) {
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
                if (abs(player.volume - targetVol) > 0.02f) {
                    player.volume = targetVol
                    crossfadeVolumeApplied = targetVol < 0.99f
                }
            } else if (crossfadeVolumeApplied) {
                crossfadeVolumeApplied = false
                player.volume = 1f
            }
        } else if (crossfadeVolumeApplied) {
            crossfadeVolumeApplied = false
            player.volume = 1f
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
    }
}
