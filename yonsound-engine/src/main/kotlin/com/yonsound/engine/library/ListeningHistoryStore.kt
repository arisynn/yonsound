package com.yonsound.engine.library

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.RewindTrackStat
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.withHighResolutionArtwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Pure-Kotlin JSON-backed store for local listening events used by Kilas Balik / YonSound Rewind.
 * Keeps zero Android framework dependencies so it runs identically on Android and Windows Desktop.
 */
internal class ListeningHistoryStore(
    private val storageFile: File? = null
) {
    private val _events = MutableStateFlow(loadFromDisk())
    val events: StateFlow<List<ListeningEvent>> = _events.asStateFlow()

    @Synchronized
    fun recordOrUpdate(event: ListeningEvent) {
        if (event.trackId.isBlank() || event.listenedMs <= 0L) return
        val current = _events.value
        val existingIdx = current.indexOfLast {
            it.trackId == event.trackId && it.timestampMs == event.timestampMs
        }
        val next = if (existingIdx >= 0) {
            current.toMutableList().apply { set(existingIdx, event) }
        } else {
            (current + event).let { list ->
                if (list.size > MAX_EVENTS) list.takeLast(MAX_EVENTS) else list
            }
        }
        _events.value = next
        persistToDisk(next)
    }

    @Synchronized
    fun snapshot(): List<ListeningEvent> = _events.value.toList()

    /**
     * Non-destructively merges restored listening events into existing history.
     * Deduplicates by `(trackId, timestampMs)` while retaining the longer `listenedMs`.
     */
    @Synchronized
    fun mergeEvents(incoming: List<ListeningEvent>): Int {
        if (incoming.isEmpty()) return 0
        val merged = LinkedHashMap<Pair<String, Long>, ListeningEvent>()
        for (existing in _events.value) {
            merged[existing.trackId to existing.timestampMs] = existing
        }
        var added = 0
        var updated = 0
        for (event in incoming) {
            if (event.trackId.isBlank() || event.title.isBlank() || event.listenedMs <= 0L || event.timestampMs <= 0L) {
                continue
            }
            val key = event.trackId to event.timestampMs
            val current = merged[key]
            if (current == null) {
                merged[key] = event.copy(thumbnailUrl = event.thumbnailUrl.withHighResolutionArtwork())
                added++
            } else if (event.listenedMs > current.listenedMs ||
                (current.thumbnailUrl.isNullOrBlank() && !event.thumbnailUrl.isNullOrBlank())
            ) {
                merged[key] = current.copy(
                    listenedMs = maxOf(current.listenedMs, event.listenedMs),
                    thumbnailUrl = current.thumbnailUrl ?: event.thumbnailUrl.withHighResolutionArtwork(),
                    trackDurationMs = maxOf(current.trackDurationMs, event.trackDurationMs)
                )
                updated++
            }
        }
        if (added == 0 && updated == 0) return 0
        val next = merged.values
            .sortedBy { it.timestampMs }
            .let { list -> if (list.size > MAX_EVENTS) list.takeLast(MAX_EVENTS) else list }
        _events.value = next
        persistToDisk(next)
        return added
    }

    @Synchronized
    fun clear() {
        _events.value = emptyList()
        persistToDisk(emptyList())
    }

    private fun persistToDisk(events: List<ListeningEvent>) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            events.forEach { ev ->
                arr.put(
                    JSONObject().apply {
                        put("trackId", ev.trackId)
                        put("title", ev.title)
                        put("artist", ev.artist)
                        ev.thumbnailUrl?.let { put("thumbnailUrl", it) }
                        put("listenedMs", ev.listenedMs)
                        put("timestampMs", ev.timestampMs)
                        if (ev.trackDurationMs > 0L) put("trackDurationMs", ev.trackDurationMs)
                    }
                )
            }
            val root = JSONObject()
                .put("version", 1)
                .put("events", arr)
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

    private fun loadFromDisk(): List<ListeningEvent> {
        val file = storageFile ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("events") ?: return emptyList()
            val loaded = ArrayList<ListeningEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val trackId = obj.optString("trackId").takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
                val listenedMs = obj.optLong("listenedMs", 0L)
                val timestampMs = obj.optLong("timestampMs", 0L)
                if (listenedMs <= 0L || timestampMs <= 0L) continue
                loaded += ListeningEvent(
                    trackId = trackId,
                    title = title,
                    artist = obj.optString("artist", "Unknown"),
                    thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() }.withHighResolutionArtwork(),
                    listenedMs = listenedMs,
                    timestampMs = timestampMs,
                    trackDurationMs = obj.optLong("trackDurationMs", 0L)
                )
            }
            if (loaded.size > MAX_EVENTS) loaded.takeLast(MAX_EVENTS) else loaded
        }.getOrElse {
            YonsoundDiagnostics.failure(DiagnosticOperation.LOCAL_LIBRARY, it)
            emptyList()
        }
    }

    companion object {
        private const val MAX_EVENTS = 5000
    }
}

/**
 * Pure-Kotlin listening session tracker that accumulates real wall-clock playback duration while a
 * track is actively playing, ensuring skipped songs (<30s and <=50% duration) are never counted.
 */
internal class ListeningSessionTracker(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onQualifyOrUpdate: (ListeningEvent) -> Unit
) {
    private var activeTrack: TrackItem? = null
    private var activeDurationMs: Long = 0L
    private var sessionTimestampMs: Long = 0L
    private var accumulatedMs: Long = 0L
    private var lastTickMs: Long? = null
    private var lastReportedMs: Long = 0L
    private var committed: Boolean = false

    @Synchronized
    fun onPlaybackProgress(track: TrackItem?, durationMs: Long, isPlaying: Boolean) {
        val now = clockMs()
        if (track == null) {
            flushLocked(now)
            clearSessionLocked()
            return
        }
        val current = activeTrack
        if (current == null || current.id != track.id) {
            flushLocked(now)
            startSessionLocked(track, durationMs, now, isPlaying)
            return
        }
        if (durationMs > 0L) activeDurationMs = durationMs
        if (isPlaying) {
            advanceClockLocked(now)
            maybeEmitPeriodicLocked()
        } else {
            flushLocked(now)
            lastTickMs = null
        }
    }

    /** Snapshot actual play time, never a media position changed by a seek. */
    @Synchronized
    fun listenedMs(trackId: String?): Long {
        if (trackId == null || trackId != activeTrack?.id) return 0L
        val remainder = lastTickMs?.let { (clockMs() - it).coerceIn(0L, MAX_TICK_DELTA_MS) } ?: 0L
        return accumulatedMs + remainder
    }

    @Synchronized
    fun onTrackRestarted(track: TrackItem, durationMs: Long, isPlaying: Boolean) {
        val now = clockMs()
        flushLocked(now)
        startSessionLocked(track, durationMs, now, isPlaying)
    }

    @Synchronized
    fun flush() {
        flushLocked(clockMs())
        lastTickMs = null
    }

    private fun startSessionLocked(track: TrackItem, durationMs: Long, now: Long, isPlaying: Boolean) {
        activeTrack = track
        activeDurationMs = durationMs.takeIf { it > 0L } ?: track.durationMs
        sessionTimestampMs = now
        accumulatedMs = 0L
        lastReportedMs = 0L
        committed = false
        lastTickMs = if (isPlaying) now else null
    }

    private fun clearSessionLocked() {
        activeTrack = null
        activeDurationMs = 0L
        sessionTimestampMs = 0L
        accumulatedMs = 0L
        lastReportedMs = 0L
        lastTickMs = null
        committed = false
    }

    private fun advanceClockLocked(now: Long) {
        val prev = lastTickMs
        if (prev != null && now > prev) {
            val delta = (now - prev).coerceAtMost(MAX_TICK_DELTA_MS)
            accumulatedMs += delta
        }
        lastTickMs = now
    }

    private fun maybeEmitPeriodicLocked() {
        val track = activeTrack ?: return
        if (!RewindAggregator.qualifiesAsListen(accumulatedMs, activeDurationMs)) return
        if (!committed || (accumulatedMs - lastReportedMs) >= PERIODIC_FLUSH_MS) {
            emitCurrentLocked(track)
        }
    }

    private fun flushLocked(now: Long) {
        val track = activeTrack ?: return
        if (lastTickMs != null) advanceClockLocked(now)
        if (RewindAggregator.qualifiesAsListen(accumulatedMs, activeDurationMs) &&
            (!committed || accumulatedMs > lastReportedMs)
        ) {
            emitCurrentLocked(track)
        }
    }

    private fun emitCurrentLocked(track: TrackItem) {
        committed = true
        lastReportedMs = accumulatedMs
        onQualifyOrUpdate(
            ListeningEvent(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                listenedMs = accumulatedMs,
                timestampMs = sessionTimestampMs,
                trackDurationMs = activeDurationMs
            )
        )
    }

    companion object {
        private const val MAX_TICK_DELTA_MS = 2_500L
        private const val PERIODIC_FLUSH_MS = 10_000L
    }
}

/**
 * Pure-Kotlin aggregator for Kilas Balik / YonSound Rewind statistics.
 */
internal object RewindAggregator {
    const val MIN_QUALIFYING_LISTEN_MS = 30_000L
    private const val MIN_SHORT_TRACK_DURATION_MS = 10_000L
    private val topicSuffix = Regex("""\s+-\s+topic$""", RegexOption.IGNORE_CASE)

    fun qualifiesAsListen(listenedMs: Long, trackDurationMs: Long = 0L): Boolean {
        if (listenedMs <= 0L) return false
        if (listenedMs >= MIN_QUALIFYING_LISTEN_MS) return true
        return trackDurationMs >= MIN_SHORT_TRACK_DURATION_MS && listenedMs * 2L > trackDurationMs
    }

    fun summarize(
        events: List<ListeningEvent>,
        period: RewindPeriod,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RewindSummary {
        val periodStartMs = periodStartEpochMs(period, nowMs, zoneId)
        val filtered = events.filter { ev ->
            ev.timestampMs >= periodStartMs &&
                ev.timestampMs <= nowMs + 60_000L &&
                qualifiesAsListen(ev.listenedMs, ev.trackDurationMs)
        }

        if (filtered.isEmpty()) {
            return RewindSummary(period = period)
        }

        val totalListenedMs = filtered.sumOf { it.listenedMs }
        val totalPlays = filtered.size

        // Group by trackId for Top 5 Tracks
        class TrackAcc(var latestEvent: ListeningEvent, var count: Int, var totalMs: Long)
        val trackMap = LinkedHashMap<String, TrackAcc>()
        for (ev in filtered) {
            val acc = trackMap[ev.trackId]
            if (acc == null) {
                trackMap[ev.trackId] = TrackAcc(ev, 1, ev.listenedMs)
            } else {
                acc.count += 1
                acc.totalMs += ev.listenedMs
                if (ev.timestampMs >= acc.latestEvent.timestampMs) {
                    val keepThumb = ev.thumbnailUrl ?: acc.latestEvent.thumbnailUrl
                    acc.latestEvent = ev.copy(thumbnailUrl = keepThumb)
                }
            }
        }

        val topTracks = trackMap.values
            .sortedWith(
                compareByDescending<TrackAcc> { it.count }
                    .thenByDescending { it.totalMs }
                    .thenByDescending { it.latestEvent.timestampMs }
            )
            .take(5)
            .map { acc ->
                val ev = acc.latestEvent
                RewindTrackStat(
                    track = TrackItem(
                        id = ev.trackId,
                        title = ev.title,
                        artist = ev.artist,
                        durationMs = ev.trackDurationMs,
                        thumbnailUrl = ev.thumbnailUrl
                    ),
                    playCount = acc.count,
                    totalListenedMs = acc.totalMs
                )
            }

        // Group by cleaned normalized artist for Top 5 Artists
        class ArtistAcc(var displayName: String, var count: Int, var totalMs: Long, var thumb: String?)
        val artistMap = LinkedHashMap<String, ArtistAcc>()
        for (ev in filtered) {
            val clean = cleanArtistName(ev.artist)
            val key = clean.lowercase(Locale.ROOT)
            val acc = artistMap[key]
            if (acc == null) {
                artistMap[key] = ArtistAcc(clean, 1, ev.listenedMs, ev.thumbnailUrl)
            } else {
                acc.count += 1
                acc.totalMs += ev.listenedMs
                if (acc.thumb == null && ev.thumbnailUrl != null) acc.thumb = ev.thumbnailUrl
            }
        }

        val topArtists = artistMap.values
            .sortedWith(
                compareByDescending<ArtistAcc> { it.count }
                    .thenByDescending { it.totalMs }
            )
            .take(5)
            .map { acc ->
                RewindArtistStat(
                    artist = acc.displayName,
                    playCount = acc.count,
                    totalListenedMs = acc.totalMs,
                    thumbnailUrl = acc.thumb
                )
            }

        // Time of day distribution
        val slotCounts = ListeningTimeSlot.entries.associateWith { 0 }.toMutableMap()
        val slotDuration = ListeningTimeSlot.entries.associateWith { 0L }.toMutableMap()
        for (ev in filtered) {
            val slot = classifyTimeSlot(ev.timestampMs, zoneId)
            slotCounts[slot] = (slotCounts[slot] ?: 0) + 1
            slotDuration[slot] = (slotDuration[slot] ?: 0L) + ev.listenedMs
        }

        val favoriteSlot = ListeningTimeSlot.entries.maxWithOrNull(
            compareBy<ListeningTimeSlot> { slotCounts[it] ?: 0 }
                .thenBy { slotDuration[it] ?: 0L }
        ) ?: ListeningTimeSlot.NIGHT

        return RewindSummary(
            period = period,
            totalListenedMs = totalListenedMs,
            totalPlays = totalPlays,
            uniqueTracks = trackMap.size,
            uniqueArtists = artistMap.size,
            topTracks = topTracks,
            topArtists = topArtists,
            favoriteTimeSlot = favoriteSlot,
            timeSlotCounts = slotCounts
        )
    }

    internal fun periodStartEpochMs(
        period: RewindPeriod,
        nowMs: Long,
        zoneId: ZoneId
    ): Long {
        if (period == RewindPeriod.ALL_TIME) return Long.MIN_VALUE
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val start = when (period) {
            RewindPeriod.THIS_WEEK -> zdt.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toLocalDate().atStartOfDay(zoneId)
            RewindPeriod.THIS_MONTH -> zdt.withDayOfMonth(1).toLocalDate().atStartOfDay(zoneId)
            RewindPeriod.THIS_YEAR -> zdt.withDayOfYear(1).toLocalDate().atStartOfDay(zoneId)
            RewindPeriod.ALL_TIME -> zdt
        }
        return start.toInstant().toEpochMilli()
    }

    internal fun classifyTimeSlot(timestampMs: Long, zoneId: ZoneId): ListeningTimeSlot {
        val hour = Instant.ofEpochMilli(timestampMs).atZone(zoneId).hour
        return when (hour) {
            in 5..10 -> ListeningTimeSlot.MORNING
            in 11..14 -> ListeningTimeSlot.AFTERNOON
            in 15..18 -> ListeningTimeSlot.EVENING
            else -> ListeningTimeSlot.NIGHT
        }
    }

    private fun cleanArtistName(raw: String): String =
        raw.replace(topicSuffix, "").trim().ifBlank { "Artis Tidak Diketahui" }
}
