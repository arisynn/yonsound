package com.yonsound.engine.api

import com.yonsound.engine.radio.YonsoundQueueAdapter
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueTrack
import com.yonsound.queue.rankDiscovery
import java.time.ZoneOffset

/**
 * Pure discovery ordering, not intended for typed queries or user-created queues.
 * Returns the original records so local URIs, sample rates and artwork remain intact.
 */
fun rankForDiscovery(
    tracks: List<TrackItem>,
    library: LibraryState,
    history: List<ListeningEvent>,
    limit: Int = tracks.size
): List<TrackItem> {
    if (tracks.isEmpty() || limit <= 0) return emptyList()
    val originals = tracks.distinctBy { it.id }.associateBy { it.id }
    val profile = YonsoundQueueAdapter.buildTasteProfile(
        library.copy(playlists = emptyList()), history, nowMs = 0L, zoneId = ZoneOffset.UTC
    )
    return rankDiscovery(originals.values.map { it.toQueueTrack() }, profile, limit)
        .map { originals.getValue(it.id) }
}
