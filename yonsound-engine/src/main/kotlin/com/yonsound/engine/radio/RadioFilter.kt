package com.yonsound.engine.radio

import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.radio.YonsoundQueueAdapter.toQueueTrack
import com.yonsound.engine.radio.YonsoundQueueAdapter.toTrackItem
import com.yonsound.queue.QueueSafetyFilter

/**
 * Thin compatibility shim delegating safety & normalization utilities to `:yonsound-queue`'s
 * [QueueSafetyFilter] so existing callers (such as `YonsoundCatalogGateway`) require zero edits.
 */
internal object RadioFilter {

    fun hasOfficialUploadEvidence(artist: String, title: String, uploaderVerified: Boolean): Boolean =
        QueueSafetyFilter.hasOfficialUploadEvidence(artist, title, uploaderVerified)

    internal fun isKidsOrNonMusic(track: TrackItem): Boolean =
        QueueSafetyFilter.isKidsOrNonMusic(track.title, track.artist)

    internal fun sameScriptFamily(first: TrackItem, second: TrackItem): Boolean =
        QueueSafetyFilter.sameScriptFamily(first.title, first.artist, second.title, second.artist)

    fun filterQuickPicks(picks: List<TrackItem>): List<TrackItem> =
        QueueSafetyFilter.filterQuickPicks(picks.map { it.toQueueTrack() }).map { it.toTrackItem() }

    internal fun artistKey(track: TrackItem): String =
        QueueSafetyFilter.artistKey(track.artist)

    internal fun songFingerprint(track: TrackItem): Pair<String, String> =
        QueueSafetyFilter.songFingerprint(track.toQueueTrack())
}
