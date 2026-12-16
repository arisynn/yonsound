package com.yonsound.queue

import java.time.ZoneId
import java.util.Locale

data class RerankConfig(
    /** Minimum number of intervening tracks between two tracks by the same artist when pool permits. */
    val minArtistSpacing: Int = 3,
    /** Tracks played within this window receive a soft recency cooldown penalty (default 3 days). */
    val cooldownWindowMs: Long = 3L * 24 * 60 * 60 * 1000L,
    /** Tracks listened less than this duration are treated as fast skips. */
    val fastSkipThresholdMs: Long = 20_000L,
    /** Tracks listened above this completion ratio receive a positive taste boost. */
    val completionRateThreshold: Double = 0.75
)

enum class QueueTimeSlot {
    MORNING,   // 5..10 (Pagi)
    AFTERNOON, // 11..14 (Siang)
    EVENING,   // 15..18 (Sore)
    NIGHT;     // 19..23, 0..4 (Malam)

    companion object {
        fun fromHour(hour: Int): QueueTimeSlot = when (((hour % 24) + 24) % 24) {
            in 5..10 -> MORNING
            in 11..14 -> AFTERNOON
            in 15..18 -> EVENING
            else -> NIGHT
        }
    }
}

/**
 * 100% local post-ranking & smart-rules layer inspired by Navidrome + Feishin.
 *
 * Applies lightweight local personalization on top of Metrolist/ListenBrainz candidates:
 * - Explicit skip preference (short-lived) and dismissal exclusion (undoable)
 * - Completion rate (> 75%), Liked tracks, Liked artists, and Playlist Co-Occurrence boost
 * - Smart Cooldown ("not played in last N days" soft penalty)
 * - Artist Spacing (enforces >= 3 tracks gap between same artist when pool permits)
 * - Time-of-day preferences and directed artist transitions between consecutive listens
 */
class NavidromeTasteReranker(
    private val config: RerankConfig = RerankConfig(),
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val chillCuePattern =
        Regex("""\b(acoustic|akustik|chill|lofi|lo-fi|ballad|slow|mellow|soft|indie|soul|jazz|piano|senja|tenang|santai)\b""")
    private val upbeatCuePattern =
        Regex("""\b(dance|party|club|upbeat|funk|disco|pop|rock|groove|summer|anthem|energy|hype|electro|house|edm|synth|drive)\b""")

    /**
     * Scores and orders [candidates] using local taste signals, then applies artist spacing.
     */
    fun rerank(
        candidates: List<QueueTrack>,
        context: QueueContext,
        nowMs: Long = System.currentTimeMillis()
    ): List<QueueTrack> = rankAutoplay(candidates, context, nowMs, emptyList(), candidates.size)

    internal fun rankAutoplay(
        candidates: List<QueueTrack>,
        context: QueueContext,
        nowMs: Long,
        votes: List<SessionVote>,
        limit: Int
    ): List<QueueTrack> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val model = PlaybackPreferenceModel(context.tasteProfile, nowMs, config, votes, zoneId)
        val scored = score(candidates, context, nowMs, model).sortedByDescending { it.score }
        val ordered = scored.map { it.track }
        if (!model.hasTransitions() || context.activeMoodChip != null) {
            return pace(ordered, context, config.minArtistSpacing, limit, model.sessionArtists())
        }
        val scores = scored.associate { it.track.id to it.score }
        return pace(ordered, context, config.minArtistSpacing, limit, model.sessionArtists()) { track, from, to ->
            scores.getValue(track.id) + model.transitionBoost(from, to)
        }
    }

    /**
     * Produces individual scored tracks with human-readable scoring reasons (used by
     * [TroiRecommendationPipeline] and unit tests).
     */
    fun scoreCandidates(
        candidates: List<QueueTrack>,
        context: QueueContext,
        nowMs: Long = System.currentTimeMillis()
    ): List<ScoredTrack> {
        if (candidates.isEmpty()) return emptyList()
        return score(candidates, context, nowMs, PlaybackPreferenceModel(
            context.tasteProfile, nowMs, config, emptyList(), zoneId
        ))
    }

    private fun score(
        candidates: List<QueueTrack>,
        context: QueueContext,
        nowMs: Long,
        model: PlaybackPreferenceModel
    ): List<ScoredTrack> {
        val taste = context.tasteProfile
        val savedArtists = taste.likedTrackArtists.mapTo(HashSet()) { QueueSafetyFilter.artistKey(it) }
        val recent = taste.recentTrackIds + taste.listeningSignals.takeLast(5)
            .filter { it.timestampMs == 0L }.map { it.trackId }
        val normalizedLikedArtists = taste.likedArtists.mapTo(HashSet()) { QueueSafetyFilter.artistKey(it) }
        val normalizedSkippedArtists = HashMap<String, Int>()
        for ((artist, count) in taste.skippedArtistPenalties) {
            val key = QueueSafetyFilter.artistKey(artist)
            if (key.isNotBlank()) {
                normalizedSkippedArtists[key] = (normalizedSkippedArtists[key] ?: 0) + count
            }
        }

        val seedArtist = QueueSafetyFilter.artistKey(context.seedTrack)
        val currentArtist = QueueSafetyFilter.artistKey(context.currentTrack)

        // Playlist co-occurrence neighbors of seed, current, recent session tracks, and active playlist context
        val coOccurrenceSet = HashSet<String>()
        val anchorIds = buildList {
            add(context.seedTrack.id)
            add(context.currentTrack.id)
            context.sessionHistory.takeLast(3).forEach { add(it.id) }
            context.playlistContextTracks.take(40).forEach { add(it.id) }
        }
        for (anchorId in anchorIds) {
            taste.playlistCoOccurrencePairs[anchorId]?.let { coOccurrenceSet.addAll(it) }
        }
        val playlistArtistKeys = if (context.playlistContextTracks.isNotEmpty()) {
            context.playlistContextTracks
                .mapTo(HashSet()) { QueueSafetyFilter.artistKey(it) }
                .apply { remove("") }
        } else {
            emptySet()
        }

        val hasNativeChip = context.activeMoodChip?.params != null
        val size = candidates.size

        return candidates.mapIndexedNotNull { index, track ->
            // Dismissed tracks are strictly excluded
            if (track.id in taste.dismissedTrackIds) return@mapIndexedNotNull null

            val reasons = mutableListOf<String>()
            val aKey = QueueSafetyFilter.artistKey(track)

            // 1. Preserve provider ordering smoothly (Metrolist neural order)
            var score = (1.0 - (index.toDouble() / (size + 4.0))).coerceAtLeast(0.1) * 28.0
            if (track.isOfficialUpload) score += 3.0

            // 2. Skip & artist cluster cooldown learning
            if (track.id in taste.skippedTrackIds) {
                score -= 65.0
                reasons += "skipped_track_penalty"
            }
            val artistSkipCount = normalizedSkippedArtists[aKey] ?: 0
            if (artistSkipCount > 0) {
                score -= (22.0 * artistSkipCount).coerceAtMost(90.0)
                reasons += "skipped_artist_cooldown($artistSkipCount)"
            }

            // 3. Local online reward and explicit library signals are separate.
            val isDiscovery = context.activeMoodMode == QueueMoodMode.DISCOVERY
            score += model.score(track.id, aKey, isDiscovery, reasons)
            val plays = taste.playCounts[track.id] ?: 0
            if (!isDiscovery) {
                if (aKey.isNotBlank() && aKey in savedArtists) score += 12.0
                score += plays.coerceIn(0, 4) * 2.0
            }
            if (track.id in recent) score -= 14.0

            // 4. Liked tracks and artists.
            if (track.id in taste.likedTrackIds) {
                score += if (isDiscovery) -4.0 else 13.0
                reasons += "liked_track"
            }
            if (aKey.isNotBlank() && aKey in normalizedLikedArtists) {
                score += if (isDiscovery) -6.0 else 15.0
                reasons += "liked_artist"
            }

            // 5. Playlist co-occurrence & active playlist-context vibe boost
            if (track.id in coOccurrenceSet) {
                score += 16.0
                reasons += "playlist_co_occurrence"
            }
            if (aKey.isNotBlank() && aKey in playlistArtistKeys) {
                score += if (isDiscovery) 2.0 else 10.0
                reasons += "playlist_context_artist"
            }

            // 6. Smart Cooldown ("not played in last N days" soft penalty)
            val lastPlayed = model.lastPlayedMs(track.id)
            if (lastPlayed != null && nowMs > lastPlayed) {
                val ageMs = nowMs - lastPlayed
                when {
                    ageMs < 6L * 3_600_000L -> {
                        score -= 22.0
                        reasons += "recent_6h_cooldown"
                    }
                    ageMs < 24L * 3_600_000L -> {
                        score -= 13.0
                        reasons += "recent_24h_cooldown"
                    }
                    ageMs < config.cooldownWindowMs -> {
                        score -= 7.0
                        reasons += "recent_window_cooldown"
                    }
                    ageMs >= 14L * 24L * 3_600_000L && (plays >= 2 || track.id in taste.likedTrackIds) -> {
                        score += 5.0
                        reasons += "forgotten_favorite_bonus"
                    }
                }
            }

            // 7. Mood mode refinements (only subtle when native YT mood chip isn't overriding)
            when (context.activeMoodMode) {
                QueueMoodMode.DISCOVERY -> {
                    if (aKey == seedArtist || aKey == currentArtist) {
                        score -= 20.0
                        reasons += "discovery_same_artist_penalty"
                    }
                    if (plays > 0) {
                        score -= 12.0
                        reasons += "discovery_heard_before_penalty"
                    } else {
                        score += 10.0
                    }
                    if (track.sourceProvider == ListenBrainzProvider.PROVIDER_ID) {
                        score += 12.0
                        reasons += "listenbrainz_discovery_boost"
                    }
                }
                QueueMoodMode.TASTE_MIX -> {
                    if (plays >= 2) score += 5.0
                }
                QueueMoodMode.CHILL -> if (!hasNativeChip) {
                    val lower = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
                    if (chillCuePattern.containsMatchIn(lower)) score += 8.0
                    if (upbeatCuePattern.containsMatchIn(lower)) score -= 6.0
                }
                QueueMoodMode.UPBEAT -> if (!hasNativeChip) {
                    val lower = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
                    if (upbeatCuePattern.containsMatchIn(lower)) score += 8.0
                    if (chillCuePattern.containsMatchIn(lower)) score -= 6.0
                }
                QueueMoodMode.MATCH -> Unit
            }

            ScoredTrack(track = track, score = score, reasons = reasons)
        }
    }

    /**
     * Enforces minimum [minGap] intervening tracks between tracks by the same artist whenever the
     * remaining candidate pool permits, smoothly relaxing only if artist diversity is exhausted.
     */
    fun applyArtistSpacing(
        scored: List<QueueTrack>,
        context: QueueContext,
        minGap: Int = config.minArtistSpacing
    ): List<QueueTrack> = pace(scored, context, minGap, scored.size)

    private fun pace(
        scored: List<QueueTrack>,
        context: QueueContext,
        minGap: Int,
        limit: Int,
        sessionArtists: Set<String> = emptySet(),
        contextualScore: ((QueueTrack, String, String) -> Double)? = null
    ): List<QueueTrack> {
        val explorationInterval = when (context.activeMoodMode) {
            QueueMoodMode.DISCOVERY -> 2
            QueueMoodMode.TASTE_MIX -> 4
            QueueMoodMode.MATCH -> 3
            // Native mood filters take priority over extra exploratory slots.
            QueueMoodMode.CHILL, QueueMoodMode.UPBEAT -> Int.MAX_VALUE
        }
        return paceByAffinity(
            ordered = scored,
            taste = LocalAffinity(context.tasteProfile, sessionArtists),
            tail = context.currentQueue.ifEmpty { listOf(context.currentTrack) },
            gap = minGap.coerceAtLeast(0),
            explorationInterval = if (context.activeMoodChip != null) Int.MAX_VALUE else explorationInterval,
            limit = limit,
            contextualScore = contextualScore
        )
    }
}
