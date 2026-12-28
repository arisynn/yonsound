package com.yonsound.app.ui.library

import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.TrackItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class HistoryDateGroup(
    val key: String,
    val label: String,
    val tracks: List<TrackItem>
)

/**
 * Groups [recentTracks] by calendar day using the latest matching timestamp from [listeningHistory].
 * Tracks without any recorded timestamp are appended in an "Earlier" section so nothing is hidden.
 * Pure-JVM safe (no Android framework dependency) for unit testing.
 */
internal fun groupRecentTracksByDate(
    recentTracks: List<TrackItem>,
    listeningHistory: List<ListeningEvent>,
    isIndonesian: Boolean,
    nowEpochMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<HistoryDateGroup> {
    if (recentTracks.isEmpty() || listeningHistory.isEmpty()) return emptyList()

    val latestTimestampByTrackId = HashMap<String, Long>(listeningHistory.size)
    for (event in listeningHistory) {
        val prev = latestTimestampByTrackId[event.trackId]
        if (prev == null || event.timestampMs > prev) {
            latestTimestampByTrackId[event.trackId] = event.timestampMs
        }
    }

    val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
    val yesterday = today.minusDays(1)
    val locale = if (isIndonesian) Locale("id", "ID") else Locale.ENGLISH
    val weekdayFormatter = DateTimeFormatter.ofPattern("EEEE", locale)
    val dateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)

    val buckets = LinkedHashMap<String, Pair<String, MutableList<TrackItem>>>()
    for (track in recentTracks) {
        val ts = latestTimestampByTrackId[track.id]
        val (key, label) = if (ts == null || ts <= 0L) {
            "earlier" to if (isIndonesian) "Sebelumnya" else "Earlier"
        } else {
            val date: LocalDate = Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate()
            when {
                date == today -> "today" to if (isIndonesian) "Hari Ini" else "Today"
                date == yesterday -> "yesterday" to if (isIndonesian) "Kemarin" else "Yesterday"
                date.isAfter(today.minusDays(7)) && !date.isAfter(today) -> {
                    val dayName = date.format(weekdayFormatter)
                        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
                    date.toString() to dayName
                }
                else -> date.toString() to date.format(dateFormatter)
            }
        }
        val entry = buckets.getOrPut(key) { label to mutableListOf() }
        entry.second.add(track)
    }

    return buckets.entries.map { (key, value) ->
        HistoryDateGroup(key = key, label = value.first, tracks = value.second)
    }
}
