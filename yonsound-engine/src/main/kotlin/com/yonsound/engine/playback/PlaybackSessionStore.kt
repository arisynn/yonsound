package com.yonsound.engine.playback

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.queue.QueueOrigin
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lightweight snapshot of the last active playback session persisted in `last_playback_session.json`.
 */
data class PlaybackSessionSnapshot(
    val queue: List<TrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val playbackContextType: PlaybackContextType = PlaybackContextType.RADIO,
    val playbackContextTitle: String? = null,
    val isRadioContinuation: Boolean = false,
    val isPlaylistQueue: Boolean = false,
    val isArtistQueue: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val savedAtEpochMs: Long = 0L,
    /** Optional version-1 extension. Legacy queues have no proven automatic ownership. */
    val autoplayIds: Set<String> = emptySet(),
    /** Optional version-1 provenance by queue occurrence, rather than song ID. */
    val queueOrigins: List<QueueOrigin> = emptyList(),
    val standaloneAutoplay: Boolean? = null,
    val radioMood: RadioMood = RadioMood.MATCH
)

/**
 * Atomic JSON-backed store for persisting and restoring the last playback session across app restarts.
 * Kept pure-Kotlin so it can be exercised directly in JVM unit tests.
 */
internal class PlaybackSessionStore(
    private val storageFile: File? = null
) {
    @Synchronized
    fun save(snapshot: PlaybackSessionSnapshot) {
        val file = storageFile ?: return
        if (snapshot.queue.isEmpty()) {
            clear()
            return
        }
        val safeCenter = snapshot.currentIndex.coerceIn(0, snapshot.queue.lastIndex)
        val window = queueWindow(snapshot.queue.size, safeCenter)
        val adjustedIndex = safeCenter - window.first

        runCatching {
            file.parentFile?.mkdirs()
            val root = JSONObject().apply {
                put("version", SCHEMA_VERSION)
                put("currentIndex", adjustedIndex)
                put("positionMs", snapshot.positionMs.coerceAtLeast(0L))
                put("playbackContextType", snapshot.playbackContextType.name)
                snapshot.playbackContextTitle?.takeIf { it.isNotBlank() }?.let {
                    put("playbackContextTitle", it)
                }
                put("isRadioContinuation", snapshot.isRadioContinuation)
                put("isPlaylistQueue", snapshot.isPlaylistQueue)
                put("isArtistQueue", snapshot.isArtistQueue)
                put("repeatMode", snapshot.repeatMode.name)
                put("shuffleEnabled", snapshot.shuffleEnabled)
                put("autoplayEnabled", snapshot.autoplayEnabled)
                snapshot.standaloneAutoplay?.let { put("standaloneAutoplay", it) }
                put("radioMood", snapshot.radioMood.name)
                put("savedAtEpochMs", snapshot.savedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis())
                put("queue", JSONArray().apply {
                    for (index in window) {
                        val track = snapshot.queue[index]
                        val origin = snapshot.queueOrigins.getOrNull(index) ?: if (track.id in snapshot.autoplayIds) {
                            QueueOrigin.AUTOPLAY
                        } else {
                            QueueOrigin.UNKNOWN
                        }
                        val item = track.toJson().put("queueOrigin", origin.name)
                        if (origin == QueueOrigin.AUTOPLAY) item.put("autoplay", true)
                        put(item)
                    }
                })
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
        }
    }

    @Synchronized
    fun load(): PlaybackSessionSnapshot? {
        val file = storageFile ?: return null
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText())
            val queueArr = root.optJSONArray("queue") ?: return@runCatching null
            val rows = (0 until queueArr.length()).mapNotNull { index ->
                val item = queueArr.optJSONObject(index) ?: return@mapNotNull null
                val track = item.toTrackItem() ?: return@mapNotNull null
                Triple(index, track, item)
            }
            if (rows.isEmpty()) return@runCatching null
            val counts = rows.groupingBy { it.second.id }.eachCount()
            val queue = rows.map { it.second }
            val queueOrigins = rows.map { (_, track, row) ->
                if (row.has("queueOrigin")) {
                    QueueOrigin.entries.firstOrNull { it.name == row.optString("queueOrigin") } ?: QueueOrigin.UNKNOWN
                } else if (row.optBoolean("autoplay") && counts[track.id] == 1) {
                    QueueOrigin.AUTOPLAY
                } else {
                    // Old snapshots tagged by ID; a duplicate may have been a manual copy.
                    QueueOrigin.UNKNOWN
                }
            }
            val rawIndex = root.optInt("currentIndex", 0).coerceIn(0, queueArr.length() - 1)
            val safeIndex = rows.indexOfFirst { it.first >= rawIndex }.takeIf { it >= 0 } ?: rows.lastIndex
            val exactPlayhead = rows[safeIndex].first == rawIndex
            val repeat = runCatching { RepeatMode.valueOf(root.optString("repeatMode")) }
                .getOrDefault(RepeatMode.OFF)
            val contextType = runCatching { PlaybackContextType.valueOf(root.optString("playbackContextType")) }
                .getOrDefault(PlaybackContextType.RADIO)
            PlaybackSessionSnapshot(
                queue = queue,
                currentIndex = safeIndex,
                positionMs = if (exactPlayhead) root.optLong("positionMs", 0L).coerceAtLeast(0L) else 0L,
                playbackContextType = contextType,
                playbackContextTitle = root.optString("playbackContextTitle").takeIf { it.isNotBlank() },
                isRadioContinuation = root.optBoolean("isRadioContinuation", false),
                isPlaylistQueue = root.optBoolean("isPlaylistQueue", false),
                isArtistQueue = root.optBoolean("isArtistQueue", false),
                repeatMode = repeat,
                shuffleEnabled = root.optBoolean("shuffleEnabled", false),
                autoplayEnabled = root.optBoolean("autoplayEnabled", true),
                savedAtEpochMs = root.optLong("savedAtEpochMs", 0L),
                autoplayIds = queue.indices.filter { queueOrigins[it] == QueueOrigin.AUTOPLAY }
                    .mapTo(HashSet()) { queue[it].id },
                queueOrigins = queueOrigins,
                standaloneAutoplay = root.opt("standaloneAutoplay") as? Boolean,
                radioMood = RadioMood.entries.firstOrNull { it.name == root.optString("radioMood") } ?: RadioMood.MATCH
            )
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
        }.getOrNull()
    }

    @Synchronized
    fun clear() {
        val file = storageFile ?: return
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    private fun TrackItem.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        album?.let { put("album", it) }
        put("durationMs", durationMs)
        thumbnailUrl?.let { put("thumbnailUrl", it) }
        put("isExplicit", isExplicit)
        if (isOfficialUpload) put("isOfficialUpload", true)
        localUri?.takeIf { it.isNotBlank() }?.let { put("localUri", it) }
        audioFormat?.takeIf { it.isNotBlank() }?.let { put("audioFormat", it) }
        bitrateKbps?.takeIf { it > 0 }?.let { put("bitrateKbps", it) }
        sampleRateHz?.takeIf { it > 0 }?.let { put("sampleRateHz", it) }
    }

    private fun JSONObject.toTrackItem(): TrackItem? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").takeIf { it.isNotBlank() } ?: return null
        return TrackItem(
            id = id,
            title = title,
            artist = optString("artist", "Unknown"),
            album = optString("album").takeIf { it.isNotBlank() },
            durationMs = optLong("durationMs", 0L).coerceAtLeast(0L),
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() },
            isExplicit = optBoolean("isExplicit", false),
            isOfficialUpload = optBoolean("isOfficialUpload", false),
            localUri = optString("localUri").takeIf { it.isNotBlank() },
            audioFormat = optString("audioFormat").takeIf { it.isNotBlank() },
            bitrateKbps = optInt("bitrateKbps", 0).takeIf { it > 0 },
            sampleRateHz = optInt("sampleRateHz", 0).takeIf { it > 0 }
        )
    }

    companion object {
        const val DEFAULT_FILE_NAME = "last_playback_session.json"
        const val SCHEMA_VERSION = 1
        const val MAX_PERSISTED_QUEUE = 300

        /** Prefer upcoming songs. Near the end, use the spare capacity for playback history. */
        fun queueWindow(size: Int, current: Int): IntRange {
            if (size <= MAX_PERSISTED_QUEUE) return 0 until size
            val start = (current - MAX_PERSISTED_QUEUE / 4).coerceIn(0, size - MAX_PERSISTED_QUEUE)
            return start until start + MAX_PERSISTED_QUEUE
        }
    }
}
