package com.yonsound.queue

import com.yonsound.queue.QueueSafetyFilter.artistKey

/**
 * Local evidence, rebuilt for each snapshot. Counts saturate so older favourites cannot
 * bury the current session. History arrives oldest first; no wall clock, I/O or storage.
 */
internal class LocalAffinity(
    private val profile: UserTasteProfile,
    private val sessionArtists: Set<String> = emptySet()
) {
    private val favourites = profile.likedArtists.mapTo(HashSet(), ::artistKey)
    private val savedArtists = profile.likedTrackArtists.mapTo(HashSet(), ::artistKey)
    private val heard = HashSet<String>()
    private val knownArtists = HashSet<String>()
    private val momentum = HashMap<String, Double>()
    private val discouraged = profile.skippedArtistPenalties.filterValues { it > 0 }.keys
        .mapTo(HashSet(), ::artistKey)
    private val recent = profile.recentTrackIds + profile.listeningSignals.takeLast(5).map { it.trackId }

    init {
        for ((index, event) in profile.listeningSignals.asReversed().take(64).withIndex()) {
            if (event.listenedMs <= 0L) continue
            heard += event.trackId
            val key = artistKey(event.artist)
            if (key.isEmpty()) continue
            knownArtists += key
            val ratio = if (event.durationMs > 0) event.listenedMs.toDouble() / event.durationMs else 0.0
            val evidence = when {
                ratio >= .75 -> 12.0
                ratio >= .60 || event.listenedMs >= 45_000L -> 6.0
                // A short history entry might be interrupted playback, not an explicit skip.
                event.durationMs >= 45_000L && event.listenedMs < 15_000L -> -5.0
                else -> 0.0
            }
            val weight = when (index) {
                in 0..4 -> 1.0
                in 5..15 -> .55
                else -> .2
            }
            momentum[key] = (momentum[key] ?: 0.0) + weight * evidence
        }
    }

    fun adjustment(track: QueueTrack, key: String, discovering: Boolean): Double {
        val trend = (momentum[key] ?: 0.0).coerceIn(-18.0, 18.0)
        val saved = if (key.isNotBlank() && key in savedArtists) 12.0 else 0.0
        val repeated = (profile.playCounts[track.id] ?: 0).coerceIn(0, 4) * 2.0
        val cooldown = if (track.id in recent) 14.0 else 0.0
        // Discovery still honours negative signals, but avoids amplifying familiarity.
        return if (discovering) minOf(trend, 0.0) - cooldown else trend + saved + repeated - cooldown
    }

    fun isNewArtist(track: QueueTrack, key: String): Boolean =
        key.isNotEmpty() && key !in knownArtists && key !in sessionArtists && key !in favourites && key !in savedArtists &&
            key !in discouraged && track.id !in heard && track.id !in recent &&
            track.id !in profile.likedTrackIds && (profile.playCounts[track.id] ?: 0) <= 0 &&
            track.id !in profile.skippedTrackIds

    fun discoveryScore(track: QueueTrack, index: Int): Double {
        val key = artistKey(track)
        val originalOrder = 18.0 / (1.0 + .12 * index)
        val liked = if (track.id in profile.likedTrackIds) 24.0 else 0.0
        val followed = if (key.isNotBlank() && key in favourites) 18.0 else 0.0
        return originalOrder + liked + followed + adjustment(track, key, discovering = false)
    }
}

/**
 * Shared pacing for radio and discovery. Scores are already in stable best-first order.
 * Always respect three intervening songs when possible; only relax the gap, one step at
 * a time, after alternatives run out. Reserve a discovery slot if this stretch had none.
 */
internal fun paceByAffinity(
    ordered: List<QueueTrack>,
    taste: LocalAffinity,
    tail: List<QueueTrack>,
    gap: Int,
    explorationInterval: Int,
    limit: Int,
    // Optional radio-only context score. Non-query discovery retains its original stable order.
    contextualScore: ((track: QueueTrack, from: String, to: String) -> Double)? = null
): List<QueueTrack> {
    if (ordered.isEmpty() || limit <= 0) return emptyList()
    class Pick(val track: QueueTrack) {
        val artist = artistKey(track)
        val fresh = taste.isNewArtist(track, artist)
    }
    val remaining = ordered.mapTo(ArrayList()) { Pick(it) }
    val blocked = ArrayDeque(tail.takeLast(gap).map { artistKey(it) })
    val result = ArrayList<QueueTrack>(minOf(limit, ordered.size))
    var previousArtist = tail.lastOrNull()?.let { artistKey(it) }.orEmpty()
    var familiarRun = 0
    while (remaining.isNotEmpty() && result.size < limit) {
        val explore = familiarRun >= explorationInterval - 1
        var choice = -1
        for (spacing in blocked.size downTo 0) {
            val avoid = blocked.takeLast(spacing)
            var best = Double.NEGATIVE_INFINITY
            var foundFresh = false
            for (i in remaining.indices) {
                val pick = remaining[i]
                if (pick.artist.isNotBlank() && pick.artist in avoid) continue
                val fresh = explore && pick.fresh
                if (foundFresh && !fresh) continue
                val score = contextualScore?.invoke(pick.track, previousArtist, pick.artist) ?: 0.0
                if ((fresh && !foundFresh) || score > best) {
                    best = score
                    choice = i
                    foundFresh = fresh
                }
                if (contextualScore == null && (!explore || fresh)) break
            }
            if (choice >= 0) break
        }
        val picked = remaining.removeAt(choice)
        result += picked.track
        familiarRun = if (picked.fresh) 0 else familiarRun + 1
        previousArtist = picked.artist
        blocked.addLast(picked.artist)
        if (blocked.size > gap) blocked.removeFirst()
    }
    return result
}

/** A non-query feed may reorder suggestions; explicitly typed search and library order must not. */
fun rankDiscovery(candidates: List<QueueTrack>, profile: UserTasteProfile, limit: Int): List<QueueTrack> {
    if (limit <= 0 || candidates.isEmpty()) return emptyList()
    val affinity = LocalAffinity(profile)
    val ordered = candidates.asSequence()
        .filter { it.id.isNotBlank() && it.id !in profile.dismissedTrackIds && it.id !in profile.skippedTrackIds }
        .distinctBy { it.id }
        .distinctBy(QueueSafetyFilter::songFingerprint)
        .mapIndexed { index, track -> track to affinity.discoveryScore(track, index) }
        .sortedByDescending { it.second }
        .map { it.first }
        .toList()
    return paceByAffinity(ordered, affinity, emptyList(), gap = 3, explorationInterval = 3, limit = limit)
}
