package com.yonsound.app.state

import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.yonsoundStringsFor
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Coordinates playback, queue mutations, smart radio mood, audio DSP controls,
 * sleep timer, and Rewind soundtrack lifecycle for [PlayerViewModel].
 */
internal class PlaybackControlDelegate(
    private val engine: YonsoundEngine,
    private val scope: CoroutineScope,
    private val emitMessage: suspend (String) -> Unit,
    private val tryEmitMessage: (String) -> Unit,
    private val currentLanguage: () -> AppLanguage,
    private val s: (id: String, en: String) -> String
) {
    private var rewindSoundtrackJob: Job? = null
    private var rewindSoundtrackSessionId: String? = null

    fun play(
        track: TrackItem,
        queue: List<TrackItem>,
        contextType: PlaybackContextType = PlaybackContextType.RADIO,
        contextTitle: String? = track.title
    ) {
        scope.launch {
            try {
                engine.playTrack(
                    track = track,
                    queue = queue,
                    contextType = contextType,
                    contextTitle = contextTitle
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage("Lagu gagal diputar.")
            }
        }
    }

    fun playRewindSoundtrack(track: TrackItem) {
        rewindSoundtrackJob?.cancel()
        val sessionId = rewindSoundtrackSessionId ?: UUID.randomUUID().toString().also {
            rewindSoundtrackSessionId = it
        }
        rewindSoundtrackJob = scope.launch {
            try {
                engine.playRewindSoundtrack(track, sessionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage("Backsound Rekap Musik gagal diputar.")
            }
        }
    }

    fun stopRewindSoundtrack() {
        rewindSoundtrackJob?.cancel()
        rewindSoundtrackJob = null
        val sessionId = rewindSoundtrackSessionId ?: return
        rewindSoundtrackSessionId = null
        engine.stopRewindSoundtrack(sessionId)
    }

    fun playSmartMix(mix: SmartMix, startIndex: Int = 0, shuffle: Boolean = false) {
        if (mix.tracks.isEmpty()) return
        scope.launch {
            try {
                val target = if (shuffle) mix.tracks.shuffled() else mix.tracks
                val idx = if (shuffle) 0 else startIndex.coerceIn(0, target.lastIndex)
                engine.setAutoplayEnabled(true)
                engine.setRadioMood(mix.mood)
                engine.playQueue(
                    queue = target,
                    startIndex = idx,
                    contextType = PlaybackContextType.MIX,
                    contextTitle = mix.title
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage(s("Mix gagal diputar", "Failed to play mix"))
            }
        }
    }

    fun playPlaylist(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        playlistTitle: String? = null,
        contextType: PlaybackContextType = PlaybackContextType.PLAYLIST
    ) {
        if (queue.isEmpty()) return
        scope.launch {
            try {
                val target = if (shuffle) queue.shuffled() else queue
                val index = if (shuffle) 0 else startIndex.coerceIn(0, target.lastIndex)
                engine.playPlaylistQueue(target, index, playlistTitle, contextType)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage(s("Playlist gagal diputar", "Failed to play playlist"))
            }
        }
    }

    fun playQueue(
        queue: List<TrackItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        artistOnly: Boolean = false,
        contextType: PlaybackContextType? = null,
        contextTitle: String? = null
    ) {
        if (queue.isEmpty()) return
        scope.launch {
            try {
                val target = if (shuffle) queue.shuffled() else queue
                val index = if (shuffle) 0 else startIndex
                if (artistOnly) {
                    engine.playArtistQueue(
                        queue = target,
                        startIndex = index,
                        artistName = contextTitle ?: target.getOrNull(index)?.artist
                    )
                } else {
                    val flags = engine.flags.value
                    engine.playQueue(
                        queue = target,
                        startIndex = index,
                        contextType = contextType ?: flags.playbackContextType,
                        contextTitle = contextTitle ?: flags.playbackContextTitle
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage("Antrean gagal diputar.")
            }
        }
    }

    fun togglePlayPause() {
        when (engine.playbackState.value.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING, PlaybackStatus.READY -> engine.pause()
            else -> engine.resume()
        }
    }

    fun pause() = engine.pause()
    fun resume() = engine.resume()

    fun seekTo(positionMs: Long) = engine.seekTo(positionMs)
    fun playQueueItem(index: Int, expectedTrackId: String) = engine.playQueueItem(index, expectedTrackId)
    fun skipNext() = engine.skipNext()
    fun skipPrevious() = engine.skipPrevious()

    fun addToQueue(track: TrackItem) {
        engine.addToQueue(track)
        tryEmitMessage("Ditambahkan ke antrean.")
    }

    fun addTracksToQueue(tracks: List<TrackItem>) {
        if (tracks.isEmpty()) return
        engine.addTracksToQueue(tracks)
        tryEmitMessage("${tracks.size} lagu ditambahkan ke antrean.")
    }

    fun playNextInQueue(track: TrackItem) {
        engine.playNextInQueue(track)
        tryEmitMessage("\"${track.title}\" akan diputar berikutnya.")
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = engine.moveQueueItem(fromIndex, toIndex)
    fun removeFromQueue(index: Int) = engine.removeFromQueue(index)

    fun undoRemoveFromQueue(track: TrackItem, originalIndex: Int) = engine.restoreQueueItem(track, originalIndex)

    fun playQueueItem(occurrenceId: String) = engine.playQueueItem(occurrenceId)
    fun moveQueueItem(occurrenceId: String, targetOccurrenceId: String) =
        engine.moveQueueItem(occurrenceId, targetOccurrenceId)
    fun removeFromQueue(occurrenceId: String) = engine.removeFromQueue(occurrenceId)
    fun restoreQueueItem(occurrenceId: String) = engine.restoreQueueItem(occurrenceId)
    fun clearQueue() = engine.clearQueue()
    fun toggleShuffle() = engine.setShuffle(!engine.flags.value.isShuffleEnabled)

    fun cycleRepeatMode() {
        val next = when (engine.flags.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        engine.setRepeatMode(next)
    }

    fun setAudioQuality(quality: AudioQuality) {
        val current = engine.playbackState.value.currentTrack
        val flags = engine.flags.value
        // Leaving automatic mode locks the effective quality without restarting the stream.
        val isOnlineCurrent = current != null && !current.isLocal && !flags.activePlaybackIsLocal &&
            quality != flags.preferredQuality
        engine.setAudioQuality(quality, reloadCurrentTrack = isOnlineCurrent)
        tryEmitMessage(
            if (isOnlineCurrent) {
                s(
                    "Kualitas streaming diperbarui · memuat ulang stream",
                    "Streaming quality updated · reloading stream"
                )
            } else {
                s("Kualitas streaming diperbarui", "Streaming quality updated")
            }
        )
    }

    fun setSkipSilence(enabled: Boolean) = engine.setSkipSilence(enabled)

    fun setNormalizeAudio(enabled: Boolean) {
        engine.setNormalizeAudio(enabled)
        tryEmitMessage(
            if (enabled) s("Normalisasi volume aktif", "Volume normalization on")
            else s("Normalisasi volume mati", "Volume normalization off")
        )
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        engine.setAutoplayEnabled(enabled)
        tryEmitMessage(
            if (enabled) s("Autoplay aktif", "Autoplay on")
            else s("Autoplay mati", "Autoplay off")
        )
    }

    fun setRadioMood(mood: RadioMood) {
        engine.setRadioMood(mood)
        tryEmitMessage("Mode Radio: ${mood.label}")
    }

    fun selectQueueMoodChip(chip: QueueMoodChip) {
        engine.selectQueueMoodChip(chip)
        tryEmitMessage("Filter Antrean: ${chip.label}")
    }

    fun setPreferredAudioDevice(deviceId: Int?) {
        engine.setPreferredAudioDevice(deviceId)
    }

    fun startArtistRadio(tracks: List<TrackItem>, artistName: String? = null) {
        val seed = tracks.firstOrNull() ?: return
        val resolvedArtist = artistName?.trim()?.takeIf { it.isNotBlank() } ?: seed.artist
        scope.launch {
            try {
                val strings = yonsoundStringsFor(currentLanguage())
                engine.setAutoplayEnabled(true)
                engine.setRadioMood(RadioMood.MATCH)
                engine.playTrack(
                    track = seed,
                    queue = listOf(seed),
                    contextType = PlaybackContextType.RADIO,
                    contextTitle = strings.radioForArtist(resolvedArtist)
                )
                emitMessage(s("Memulai ${strings.radioForArtist(resolvedArtist)}…", "Starting ${strings.radioForArtist(resolvedArtist)}…"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitMessage(s("Gagal memulai Radio Artis.", "Failed to start Artist Radio."))
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) = engine.setPlaybackSpeed(speed)

    fun setSleepTimer(minutes: Int?) {
        engine.setSleepTimer(minutes)
        if (minutes == null || minutes <= 0) {
            tryEmitMessage("Timer dimatikan.")
        } else {
            tryEmitMessage("Timer aktif · $minutes menit.")
        }
    }

    fun extendSleepTimer(addMinutes: Int = 5) {
        engine.extendSleepTimer(addMinutes)
        tryEmitMessage("Timer ditambah +$addMinutes menit.")
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        engine.setSleepAtEndOfTrack(enabled)
        tryEmitMessage(if (enabled) "Berhenti otomatis setelah lagu ini selesai." else "Timer dimatikan.")
    }

    fun setCrossfadeSeconds(seconds: Int) {
        engine.setCrossfadeSeconds(seconds)
        tryEmitMessage(if (seconds <= 0) "Transisi Gapless aktif." else "Crossfade ${seconds} detik aktif.")
    }

    fun setEqPreset(preset: EqPreset) {
        engine.setEqPreset(preset)
        tryEmitMessage("Equalizer: ${preset.label}")
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Int) = engine.setEqBandLevel(bandIndex, levelMb)
}
