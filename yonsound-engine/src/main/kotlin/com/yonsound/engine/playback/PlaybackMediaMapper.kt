package com.yonsound.engine.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.withHighResolutionArtwork
import com.yonsound.engine.local.LocalAudioLibraryManager
import com.yonsound.engine.local.LocalAudioMetadataUtils
import com.yonsound.engine.local.OfflineDownloadManager
import com.yonsound.engine.local.OfflineDownloadStore
import com.yonsound.queue.QueueOrigin
import java.io.File
import java.net.URI
import java.util.UUID

internal const val REWIND_SOUNDTRACK_TOKEN = "yonsound_rewind_soundtrack_token"

/**
 * Pure Media3 item & hybrid local/offline track mapping helpers for [YonsoundPlayback].
 */
internal object PlaybackMediaMapper {
    fun resolveHybridTrack(
        track: TrackItem,
        offlineDownloadManager: OfflineDownloadManager?,
        localAudioManager: LocalAudioLibraryManager?
    ): TrackItem {
        // 1. Prioritize internal offline downloads (0 mobile data & full Airplane Mode support).
        offlineDownloadManager?.findDownloadedFile(track.id)?.let { downloaded ->
            val fileUri = File(downloaded.filePath).toURI().toString()
            return track.copy(
                localUri = fileUri,
                audioFormat = OfflineDownloadStore.formatLabelForMimeType(downloaded.mimeType) ?: track.audioFormat,
                bitrateKbps = downloaded.bitrateKbps ?: track.bitrateKbps
            )
        }
        // 2. Fall back to local user music library match if enabled.
        val manager = localAudioManager ?: return track
        if (!manager.state.value.enabled) return track
        if (track.isLocal) return track
        val localMatch = manager.resolveLocalMatch(track) ?: return track
        val preferLocalArt = track.thumbnailUrl.isNullOrBlank() || !YonsoundSourceBridge.isNetworkAvailable()
        return track.copy(
            localUri = localMatch.localUri,
            audioFormat = localMatch.audioFormat,
            bitrateKbps = localMatch.bitrateKbps ?: track.bitrateKbps,
            sampleRateHz = localMatch.sampleRateHz ?: track.sampleRateHz,
            thumbnailUrl = if (preferLocalArt && !localMatch.thumbnailUrl.isNullOrBlank()) {
                localMatch.thumbnailUrl
            } else {
                track.thumbnailUrl ?: localMatch.thumbnailUrl
            }
        )
    }

    fun toMediaItem(
        track: TrackItem,
        offlineDownloadManager: OfflineDownloadManager?,
        localAudioManager: LocalAudioLibraryManager?,
        rewindToken: String? = null,
        queueOrigin: QueueOrigin = QueueOrigin.UNKNOWN
    ): MediaItem {
        require(YonsoundSourceBridge.isTrackId(track.id)) { "Invalid video ID" }
        val offlineFileUri = offlineDownloadManager?.findDownloadedUri(track.id)
        val usableLocalUri = offlineFileUri ?: track.localUri?.takeIf { u ->
            when {
                u.startsWith("file://") ->
                    runCatching { File(URI(u)).let { it.isFile && it.length() > 0L } }.getOrDefault(false)
                u.startsWith("content://") ->
                    localAudioManager?.state?.value?.enabled == true ||
                        LocalAudioMetadataUtils.isLocalTrackId(track.id)
                else -> false
            }
        }
        val extras = Bundle().apply {
            putString("yonsound_queue_occurrence", UUID.randomUUID().toString())
            putString("yonsound_queue_origin", queueOrigin.name)
            putLong("durationMs", track.durationMs)
            putBoolean("isExplicit", track.isExplicit)
            putBoolean("isOfficialUpload", track.isOfficialUpload)
            usableLocalUri?.let { putString("localUri", it) }
            track.audioFormat?.let { putString("audioFormat", it) }
            track.bitrateKbps?.takeIf { it > 0 }?.let { putInt("bitrateKbps", it) }
            track.sampleRateHz?.takeIf { it > 0 }?.let { putInt("sampleRateHz", it) }
            rewindToken?.let { putString(REWIND_SOUNDTRACK_TOKEN, it) }
        }
        val resolvedArtworkUrl = track.thumbnailUrl.withHighResolutionArtwork()
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(resolvedArtworkUrl?.let { Uri.parse(it) })
            .setExtras(extras)
        readLocalArtworkBytes(resolvedArtworkUrl)?.let { artBytes ->
            metadataBuilder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        val metadata = metadataBuilder.build()

        val mediaUri = if (usableLocalUri != null) {
            Uri.parse(usableLocalUri)
        } else {
            Uri.parse(YonsoundSourceBridge.buildTrackUri(track.id))
        }

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(mediaUri)
            .setMediaMetadata(metadata)
            .build()
    }

    fun toTrackItemFallback(item: MediaItem): TrackItem {
        val meta = item.mediaMetadata
        return TrackItem(
            id = item.mediaId,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString(),
            durationMs = meta.extras?.getLong("durationMs") ?: 0L,
            thumbnailUrl = meta.artworkUri?.toString(),
            isExplicit = meta.extras?.getBoolean("isExplicit") ?: false,
            isOfficialUpload = meta.extras?.getBoolean("isOfficialUpload") ?: false,
            localUri = meta.extras?.getString("localUri"),
            audioFormat = meta.extras?.getString("audioFormat"),
            bitrateKbps = meta.extras?.getInt("bitrateKbps", 0)?.takeIf { it > 0 },
            sampleRateHz = meta.extras?.getInt("sampleRateHz", 0)?.takeIf { it > 0 }
        )
    }

    fun matchesRewindSoundtrack(item: MediaItem?, token: String?): Boolean =
        token != null && item?.mediaMetadata?.extras?.getString(REWIND_SOUNDTRACK_TOKEN) == token

    fun toExoRepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
    }

    fun fromExoRepeatMode(repeatMode: Int): RepeatMode = when (repeatMode) {
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        else -> RepeatMode.OFF
    }

    private const val MAX_MEDIA_SESSION_ARTWORK_BYTES = 256 * 1024

    private fun readLocalArtworkBytes(artworkUrl: String?): ByteArray? {
        val raw = artworkUrl?.trim()?.takeIf { it.startsWith("file://", ignoreCase = true) } ?: return null
        return runCatching {
            val file = File(URI(raw))
            if (!file.isFile || file.length() <= 0L || file.length() > MAX_MEDIA_SESSION_ARTWORK_BYTES) {
                return@runCatching null
            }
            file.readBytes()
        }.getOrNull()
    }
}


internal val MediaItem.queueOccurrence: String?
    get() = mediaMetadata.extras?.getString("yonsound_queue_occurrence")

internal val MediaItem.queueOrigin: QueueOrigin
    get() = mediaMetadata.extras?.getString("yonsound_queue_origin")
        ?.let { raw -> QueueOrigin.entries.firstOrNull { it.name == raw } }
        ?: QueueOrigin.UNKNOWN
