package com.yonsound.engine.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Manages Android audio DSP & routing for [YonsoundMediaService]:
 * 5-band [Equalizer], ReplayGain / LoudnessEnhancer volume normalization,
 * preferred output [AudioDeviceInfo] routing, and active audio metadata reporting.
 */
@OptIn(UnstableApi::class)
internal class MediaServiceAudioEffects(
    private val context: Context,
    private val mainHandler: Handler
) {
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var lastEqBandsMb: IntArray = intArrayOf(0, 0, 0, 0, 0)
    var normalizeAudioEnabled: Boolean = false
        private set
    private var currentReplayGainDb: Float? = null
    private var normalizationAppliedAttenuation: Boolean = false
    var preferredAudioDeviceId: Int? = null
        private set
    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

    fun registerAudioDeviceMonitor(playerProvider: () -> ExoPlayer?) {
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val activeId = preferredAudioDeviceId ?: return
                if (removedDevices?.any { it.id == activeId } == true) {
                    val activePlayer = playerProvider() ?: return
                    applyPreferredAudioDevice(activePlayer, null)
                }
            }
        }
        audioDeviceCallback = deviceCallback
        runCatching { audioManager?.registerAudioDeviceCallback(deviceCallback, mainHandler) }
    }

    fun attachEqualizer(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = lastEqBandsMb.any { it != 0 }
            }
            applyEqualizerBands(lastEqBandsMb)
        }
    }

    fun applyEqualizerBands(bandsMb: IntArray) {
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

    fun attachLoudnessEnhancer(audioSessionId: Int, player: ExoPlayer) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = false
            }
            applyVolumeNormalization(player)
        }
    }

    fun setNormalizeAudioEnabled(player: ExoPlayer, enabled: Boolean): Boolean {
        normalizeAudioEnabled = enabled
        applyVolumeNormalization(player)
        return normalizeAudioEnabled
    }

    fun resetTrackReplayGain() {
        currentReplayGainDb = null
    }

    fun updateReplayGainFromTracks(tracks: Tracks, player: ExoPlayer): Format? {
        val audioFormat = extractSelectedAudioFormat(tracks) ?: player.audioFormat
        audioFormat?.metadata?.let { meta ->
            extractReplayGainFromMetadata(meta)?.let { gainDb ->
                currentReplayGainDb = gainDb
            }
        }
        return audioFormat
    }

    fun updateReplayGainFromMetadata(metadata: Metadata, player: ExoPlayer) {
        val gainDb = extractReplayGainFromMetadata(metadata)
        if (gainDb != null && gainDb != currentReplayGainDb) {
            currentReplayGainDb = gainDb
            applyVolumeNormalization(player)
        }
    }

    private var isDucked: Boolean = false
    private var normalizationLinearGain: Float = 1.0f
    private var sleepFadeFactor: Float = 1.0f
    private var crossfadeFactor: Float = 1.0f

    fun setDucking(player: ExoPlayer?, ducked: Boolean) {
        if (isDucked == ducked) return
        isDucked = ducked
        applyEffectiveVolume(player)
    }

    fun setVolumeFactors(
        player: ExoPlayer?,
        sleepFade: Float? = null,
        crossfade: Float? = null
    ) {
        var changed = false
        if (sleepFade != null) {
            val clamped = sleepFade.coerceIn(0f, 1f)
            if (clamped != sleepFadeFactor) {
                sleepFadeFactor = clamped
                changed = true
            }
        }
        if (crossfade != null) {
            val clamped = crossfade.coerceIn(0f, 1f)
            if (clamped != crossfadeFactor) {
                crossfadeFactor = clamped
                changed = true
            }
        }
        if (changed) {
            applyEffectiveVolume(player)
        }
    }

    private fun applyEffectiveVolume(player: ExoPlayer?) {
        val target = computeEffectiveVolume(
            normalizationLinearGain = normalizationLinearGain,
            isDucked = isDucked,
            sleepFadeFactor = sleepFadeFactor,
            crossfadeFactor = crossfadeFactor
        )
        runCatching { player?.volume = target }
    }

    fun applyVolumeNormalization(player: ExoPlayer?) {
        val enhancer = loudnessEnhancer
        if (!normalizeAudioEnabled) {
            runCatching {
                enhancer?.setTargetGain(0)
                enhancer?.enabled = false
            }
            if (normalizationAppliedAttenuation) {
                normalizationAppliedAttenuation = false
                normalizationLinearGain = 1.0f
                applyEffectiveVolume(player)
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
                normalizationLinearGain = 1.0f
                applyEffectiveVolume(player)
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
            normalizationLinearGain = linearGain
            applyEffectiveVolume(player)
        }
    }

    fun publishActiveAudioInfo(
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

    fun applyPreferredAudioDevice(player: ExoPlayer, deviceId: Int?): Pair<Boolean, Int?> {
        if (deviceId == null || deviceId == YonsoundSourceBridge.AUDIO_DEVICE_UNSET) {
            runCatching { player.setPreferredAudioDevice(null) }
            preferredAudioDeviceId = null
            YonsoundSourceBridge.notifyPreferredAudioDeviceChanged(null)
            return true to null
        }
        val mgr = audioManager ?: (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.also {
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

    fun release() {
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

    companion object {
        private const val DUCK_VOLUME_FACTOR = 0.25f

        internal fun computeEffectiveVolume(
            normalizationLinearGain: Float,
            isDucked: Boolean,
            sleepFadeFactor: Float = 1.0f,
            crossfadeFactor: Float = 1.0f
        ): Float {
            val baseGain = normalizationLinearGain.coerceIn(0f, 1f)
            val duckedBase = if (isDucked) {
                (baseGain * DUCK_VOLUME_FACTOR).coerceIn(0.1f, 1.0f)
            } else {
                baseGain
            }
            return (duckedBase * sleepFadeFactor.coerceIn(0f, 1f) * crossfadeFactor.coerceIn(0f, 1f))
                .coerceIn(0f, 1f)
        }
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
