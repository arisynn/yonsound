package com.yonsound.engine.playback

import android.net.Uri
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM source precedence selector for session artwork:
 * explicit metadata URI wins, otherwise the queue item's authoritative URI beats extracted stream
 * `artworkData` (preventing embedded ID3/MP4/Vorbis tags from flashing stale or mismatched covers).
 */
internal fun resolveEffectiveArtworkUriString(
    rawArtworkUri: String?,
    currentItemArtworkUri: String?
): String? =
    rawArtworkUri?.takeIf { it.isNotBlank() }
        ?: currentItemArtworkUri?.takeIf { it.isNotBlank() }

/**
 * [ForwardingPlayer] facade exposed to [androidx.media3.session.MediaSession] that rewrites
 * notification/session artwork URIs to [YonsoundArtworkContentProvider] `content://` URIs without
 * mutating the underlying [ExoPlayer] queue via `replaceMediaItem`.
 *
 * When a cold track cover finishes caching to disk after initial metadata emission, bumps a
 * `?v=<revision>` query parameter and emits `EVENT_MEDIA_METADATA_CHANGED` so HyperOS lock screen
 * and Hyper Island re-fetch the freshly written JPEG.
 *
 * Note: Only [getMediaMetadata] and `onMediaMetadataChanged` are rewritten because Media3's
 * `MediaSessionLegacyStub` and `DefaultMediaNotificationProvider` read track metadata from there.
 * `currentMediaItem` and `onMediaItemTransition` intentionally keep the original `https://` /
 * `file://` source URIs.
 */
@OptIn(UnstableApi::class)
internal class YonsoundSessionPlayer(
    private val exoPlayer: ExoPlayer,
    private val packageName: String,
    private val artworkLoader: YonsoundMediaArtworkLoader,
    private val mainHandler: Handler
) : ForwardingPlayer(exoPlayer) {
    private val wrappedListeners = LinkedHashMap<Player.Listener, EnrichingListener>()

    private val revisionCounter = AtomicInteger(0)
    private var activeTrackKey: String? = null
    private var activeHash: String? = null
    private var activeRevision: Int = 0
    private var coldLoadPending: Boolean = false
    @Volatile
    private var detached: Boolean = false

    private fun nextRevision(): Int = revisionCounter.incrementAndGet()

    /**
     * Explicit forwarding wrapper for [Player.Listener].
     * Do NOT use Kotlin `by delegate` here: every method on `Player.Listener` is a Java default
     * method, so Kotlin 2.0 does not generate forwarding overrides (KT-18324) and would silently
     * drop all callbacks except `onMediaMetadataChanged`.
     */
    internal class EnrichingListener(
        private val delegate: Player.Listener,
        private val metadataEnricher: (MediaMetadata) -> MediaMetadata
    ) : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) =
            delegate.onEvents(player, events)

        override fun onTimelineChanged(timeline: Timeline, reason: Int) =
            delegate.onTimelineChanged(timeline, reason)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
            delegate.onMediaItemTransition(mediaItem, reason)

        override fun onTracksChanged(tracks: Tracks) =
            delegate.onTracksChanged(tracks)

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
            delegate.onMediaMetadataChanged(metadataEnricher(mediaMetadata))

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) =
            delegate.onPlaylistMetadataChanged(mediaMetadata)

        override fun onIsLoadingChanged(isLoading: Boolean) =
            delegate.onIsLoadingChanged(isLoading)

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun onLoadingChanged(isLoading: Boolean) =
            delegate.onLoadingChanged(isLoading)

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
            delegate.onAvailableCommandsChanged(availableCommands)

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) =
            delegate.onTrackSelectionParametersChanged(parameters)

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) =
            delegate.onPlayerStateChanged(playWhenReady, playbackState)

        override fun onPlaybackStateChanged(playbackState: Int) =
            delegate.onPlaybackStateChanged(playbackState)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) =
            delegate.onPlayWhenReadyChanged(playWhenReady, reason)

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) =
            delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)

        override fun onIsPlayingChanged(isPlaying: Boolean) =
            delegate.onIsPlayingChanged(isPlaying)

        override fun onRepeatModeChanged(repeatMode: Int) =
            delegate.onRepeatModeChanged(repeatMode)

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) =
            delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)

        override fun onPlayerError(error: PlaybackException) =
            delegate.onPlayerError(error)

        override fun onPlayerErrorChanged(error: PlaybackException?) =
            delegate.onPlayerErrorChanged(error)

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun onPositionDiscontinuity(reason: Int) =
            delegate.onPositionDiscontinuity(reason)

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) = delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
            delegate.onPlaybackParametersChanged(playbackParameters)

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) =
            delegate.onSeekBackIncrementChanged(seekBackIncrementMs)

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) =
            delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)

        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) =
            delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)

        override fun onAudioSessionIdChanged(audioSessionId: Int) =
            delegate.onAudioSessionIdChanged(audioSessionId)

        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) =
            delegate.onAudioAttributesChanged(audioAttributes)

        override fun onVolumeChanged(volume: Float) =
            delegate.onVolumeChanged(volume)

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) =
            delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) =
            delegate.onDeviceInfoChanged(deviceInfo)

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) =
            delegate.onDeviceVolumeChanged(volume, muted)

        override fun onVideoSizeChanged(videoSize: VideoSize) =
            delegate.onVideoSizeChanged(videoSize)

        override fun onSurfaceSizeChanged(width: Int, height: Int) =
            delegate.onSurfaceSizeChanged(width, height)

        override fun onRenderedFirstFrame() =
            delegate.onRenderedFirstFrame()

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun onCues(cues: List<Cue>) =
            delegate.onCues(cues)

        override fun onCues(cueGroup: CueGroup) =
            delegate.onCues(cueGroup)

        override fun onMetadata(metadata: Metadata) =
            delegate.onMetadata(metadata)
    }

    override fun addListener(listener: Player.Listener) {
        if (wrappedListeners.containsKey(listener)) return
        val wrapper = EnrichingListener(listener, ::enrichMetadata)
        wrappedListeners[listener] = wrapper
        super.addListener(wrapper)
    }

    internal var onShuffleTailAppended: ((oldCount: Int) -> Unit)? = null

    override fun addMediaItems(mediaItems: MutableList<MediaItem>) {
        val oldCount = exoPlayer.mediaItemCount
        super.addMediaItems(mediaItems)
        if (exoPlayer.shuffleModeEnabled && oldCount > 0 && mediaItems.isNotEmpty()) {
            onShuffleTailAppended?.invoke(oldCount)
        }
    }

    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {
        val oldCount = exoPlayer.mediaItemCount
        super.addMediaItems(index, mediaItems)
        if (exoPlayer.shuffleModeEnabled && index >= oldCount && oldCount > 0 && mediaItems.isNotEmpty()) {
            onShuffleTailAppended?.invoke(oldCount)
        }
    }

    override fun removeListener(listener: Player.Listener) {
        val wrapper = wrappedListeners.remove(listener)
        super.removeListener(wrapper ?: listener)
    }

    fun syncCurrentTrackArtwork(mediaItem: MediaItem?) {
        if (detached) return
        val trackKey = mediaItem?.let { "${it.mediaId}|${it.queueOccurrence.orEmpty()}" }
        val sourceUri = mediaItem?.mediaMetadata?.artworkUri
        val embeddedBytes = mediaItem?.mediaMetadata?.artworkData

        when {
            sourceUri != null -> {
                val hash = artworkLoader.registerSourceUri(sourceUri)
                artworkLoader.setActiveProtectedHash(hash)
                val sameTrack = trackKey == activeTrackKey && hash == activeHash
                val onDisk = artworkLoader.isCachedOnDisk(hash)
                if (sameTrack) {
                    if (!coldLoadPending && onDisk) return
                    if (coldLoadPending && onDisk) {
                        coldLoadPending = false
                        activeRevision = nextRevision()
                        dispatchEnrichedMetadataChanged()
                        return
                    }
                    if (!onDisk) {
                        coldLoadPending = true
                    }
                    if (artworkLoader.isInFlight(hash)) return
                    // Previous cold load failed or file was evicted; fall through to reload.
                } else {
                    activeTrackKey = trackKey
                    activeHash = hash
                    activeRevision = nextRevision()
                    coldLoadPending = !onDisk
                }
                artworkLoader.loadForActiveTrack(sourceUri) { completedHash ->
                    mainHandler.post {
                        if (!detached &&
                            activeTrackKey == trackKey &&
                            activeHash == completedHash &&
                            coldLoadPending
                        ) {
                            coldLoadPending = false
                            activeRevision = nextRevision()
                            dispatchEnrichedMetadataChanged()
                        }
                    }
                }
            }
            embeddedBytes != null && embeddedBytes.isNotEmpty() -> {
                val hash = artworkBytesCacheKey(embeddedBytes)
                artworkLoader.setActiveProtectedHash(hash)
                val sameTrack = trackKey == activeTrackKey && hash == activeHash
                val onDisk = artworkLoader.isCachedOnDisk(hash)
                if (sameTrack) {
                    if (!coldLoadPending && onDisk) return
                    if (coldLoadPending && onDisk) {
                        coldLoadPending = false
                        activeRevision = nextRevision()
                        dispatchEnrichedMetadataChanged()
                        return
                    }
                    if (!onDisk) {
                        coldLoadPending = true
                    }
                    if (artworkLoader.isInFlight(hash)) return
                    // Previous cold decode/write failed or file was evicted; fall through to retry.
                } else {
                    activeTrackKey = trackKey
                    activeHash = hash
                    activeRevision = nextRevision()
                    coldLoadPending = !onDisk
                }
                artworkLoader.ensureEmbeddedBytesCached(embeddedBytes) { completedHash ->
                    mainHandler.post {
                        if (!detached &&
                            activeTrackKey == trackKey &&
                            activeHash == completedHash &&
                            coldLoadPending
                        ) {
                            coldLoadPending = false
                            activeRevision = nextRevision()
                            dispatchEnrichedMetadataChanged()
                        }
                    }
                }
            }
            else -> {
                if (trackKey == activeTrackKey && activeHash == null) return
                activeTrackKey = trackKey
                activeHash = null
                activeRevision = nextRevision()
                coldLoadPending = false
                artworkLoader.setActiveProtectedHash(null)
            }
        }
    }

    override fun getMediaMetadata(): MediaMetadata = enrichMetadata(super.getMediaMetadata())

    internal fun enrichMetadata(raw: MediaMetadata): MediaMetadata {
        val rawEmbeddedBytes = raw.artworkData?.takeIf { it.isNotEmpty() }
        val currentItemArtworkUri = exoPlayer.currentMediaItem?.mediaMetadata?.artworkUri
        val sourceUriString = resolveEffectiveArtworkUriString(
            rawArtworkUri = raw.artworkUri?.toString(),
            currentItemArtworkUri = currentItemArtworkUri?.toString()
        )
        val sourceUri = sourceUriString?.let { Uri.parse(it) }
        if (sourceUri != null) {
            if (extractArtworkHashFromProviderUriString(sourceUri.toString(), packageName) != null) {
                return if (raw.artworkData != null) {
                    raw.buildUpon().setArtworkData(null, null).build()
                } else {
                    raw
                }
            }
            val hash = artworkLoader.registerSourceUri(sourceUri)
            val revision = if (hash == activeHash) activeRevision else 0
            val providerUri = Uri.parse(buildArtworkProviderUriString(packageName, hash, revision))
            return raw.buildUpon()
                .setArtworkUri(providerUri)
                .setArtworkData(null, null)
                .build()
        }
        if (rawEmbeddedBytes != null) {
            val hash = artworkBytesCacheKey(rawEmbeddedBytes)
            if (artworkLoader.isCachedOnDisk(hash)) {
                val revision = if (hash == activeHash) activeRevision else 0
                val providerUri = Uri.parse(buildArtworkProviderUriString(packageName, hash, revision))
                return raw.buildUpon()
                    .setArtworkUri(providerUri)
                    .setArtworkData(null, null)
                    .build()
            }
            // Keep inline artworkData fallback without emitting an uncached provider URI;
            // Media3's decodeBitmap() caches the JPEG to disk atomically.
            return raw
        }
        return raw
    }

    internal fun clearPendingCallbacks() {
        detached = true
        coldLoadPending = false
    }

    private fun dispatchEnrichedMetadataChanged() {
        if (detached) return
        val enriched = getMediaMetadata()
        val events = Player.Events(
            FlagSet.Builder().add(Player.EVENT_MEDIA_METADATA_CHANGED).build()
        )
        for (listener in wrappedListeners.keys.toList()) {
            if (!wrappedListeners.containsKey(listener)) continue
            listener.onMediaMetadataChanged(enriched)
            if (!wrappedListeners.containsKey(listener)) continue
            listener.onEvents(this, events)
        }
    }
}
