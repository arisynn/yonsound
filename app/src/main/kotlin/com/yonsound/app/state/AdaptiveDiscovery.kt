package com.yonsound.app.state

import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.rankForDiscovery

internal enum class Lane { REPLAY, FAVOURITES, EXPLORE }

internal data class ListeningLane(val kind: Lane, val tracks: List<TrackItem>)

internal data class AdaptiveDiscovery(
    val lanes: List<ListeningLane> = emptyList(),
    val quickPlay: List<TrackItem> = emptyList(),
    val searchArtists: List<String> = emptyList(),
    val searchPicks: List<TrackItem> = emptyList()
)

/**
 * A bounded, disposable view of the current library and existing provider responses.
 * Never reorder chart, playlist, recent-history or explicit search queues in place.
 */
internal fun buildDiscovery(
    library: LibraryState,
    events: List<ListeningEvent>,
    home: HomeRecommendations,
    discover: DiscoverFeed
): AdaptiveDiscovery {
    val history = events.takeLast(96)
    val liked = library.likedTracks.take(96)
    val favouriteArtists = library.likedArtists.take(48).map { it.name } + liked.map { it.artist }
    val artistKeys = favouriteArtists.mapTo(hashSetOf(), ::normalizeArtistKey)
    val likedIds = liked.mapTo(hashSetOf()) { it.id }
    val recent = library.recentTracks.asSequence().filter { it.id.isNotBlank() }.distinctBy { it.id }.take(6).toList()
    val recentIds = recent.mapTo(hashSetOf()) { it.id }
    val inputs = buildList {
        addAll(home.forYouTracks.take(48))
        home.mixes.take(6).forEach { addAll(it.tracks.take(8)) }
        addAll(discover.hotSongs.take(24))
        addAll(liked.take(24))
    }.filterNot { it.id in recentIds }
    val profile = LibraryState(
        likedTracks = liked,
        likedArtists = library.likedArtists.take(48),
        recentTracks = library.recentTracks.take(24),
        playCounts = library.playCounts
    )
    val ranked = rankForDiscovery(inputs, profile, history)
    val (familiar, other) = ranked.partition { track ->
        track.id in likedIds || normalizeArtistKey(track.artist).let { it.isNotBlank() && it in artistKeys }
    }
    val favourites = familiar.take(6)
    val exploration = other.take(6)
    val featuredIds = (favourites + exploration).mapTo(hashSetOf()) { it.id }
    val lanes = listOf(
        ListeningLane(Lane.REPLAY, recent),
        ListeningLane(Lane.FAVOURITES, favourites),
        ListeningLane(Lane.EXPLORE, exploration)
    ).filter { it.tracks.isNotEmpty() }

    // Search shortcuts reflect completed listening and likes, never an isolated short start.
    val finishedArtists = history.asReversed().filter { event ->
        event.listenedMs >= 45_000L ||
            (event.trackDurationMs > 0L && event.listenedMs >= event.trackDurationMs * 0.75)
    }.map { it.artist }
    val shortcuts = (finishedArtists.take(3) + favouriteArtists + finishedArtists)
        .map { it.trim() }
        .filter { it.length in 2..64 && normalizeArtistKey(it) !in unknownNames }
        .distinctBy(::normalizeArtistKey)
        .take(8)
    val searchPicks = if (shortcuts.isEmpty()) emptyList() else {
        // Keep the official charts and the Popular filter in provider order. The optional
        // For you filter draws on the already-fetched catalog without sending local tastes.
        val candidates = buildList {
            addAll(discover.hotSongs.take(48))
            discover.hotMixes.take(6).forEach { addAll(it.tracks.take(8)) }
            addAll(home.forYouTracks.take(32))
        }.filterNot { it.id in recentIds || it.id in likedIds }
        rankForDiscovery(candidates, profile, history, limit = 16)
    }
    return AdaptiveDiscovery(
        lanes = lanes,
        quickPlay = ranked.filterNot { it.id in featuredIds }.take(16),
        searchArtists = shortcuts,
        searchPicks = searchPicks
    )
}

private val unknownNames = setOf(
    "unknown artist", "artis tidak diketahui", "youtube music", "various artists",
    "berbagai artis", "unknown", "va", "topic"
)
