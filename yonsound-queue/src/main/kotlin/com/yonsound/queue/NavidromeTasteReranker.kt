package com.yonsound.queue

import java.time.Instant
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
 * - Skip (< 20s) & Dismiss learning (track & artist cluster cooldown)
 * - Completion rate (> 75%), Liked tracks, Liked artists, and Playlist Co-Occurrence boost
 * - Smart Cooldown ("not played in last N days" soft penalty)
 * - Artist Spacing (enforces >= 3 tracks gap between same artist when pool permits)
 * - Time-of-Day context boost (Pagi 5-10, Siang 11-14, Sore 15-18, Malam 19-4)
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
    ): List<QueueTrack> {
        if (candidates.isEmpty()) return emptyList()
        val scored = scoreCandidates(candidates, context, nowMs)
            .sortedByDescending { it.score }
        return applyArtistSpacing(
            scored = scored.map { it.track },
            context = context,
            minGap = config.minArtistSpacing
        )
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
        val taste = context.tasteProfile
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
        val currentSlot = QueueTimeSlot.fromHour(taste.currentHourOfDay)

        // Aggregate listening signals per track and per artist
        val trackCompletionSum = HashMap<String, Double>()
        val trackCompletionCount = HashMap<String, Int>()
        val artistCompletionSum = HashMap<String, Double>()
        val artistCompletionCount = HashMap<String, Int>()
        val trackLastPlayedMs = HashMap<String, Long>()
        val artistSlotCount = HashMap<String, Int>()
        val artistTotalSlotCount = HashMap<String, Int>()

        for (signal in taste.listeningSignals) {
            if (signal.timestampMs > 0L) {
                val prev = trackLastPlayedMs[signal.trackId] ?: 0L
                if (signal.timestampMs > prev) trackLastPlayedMs[signal.trackId] = signal.timestampMs
            }

            val aKey = QueueSafetyFilter.artistKey(signal.artist)
            if (signal.durationMs > 0L && signal.listenedMs > 0L) {
                val ratio = (signal.listenedMs.toDouble() / signal.durationMs.toDouble()).coerceIn(0.0, 1.0)
                trackCompletionSum[signal.trackId] = (trackCompletionSum[signal.trackId] ?: 0.0) + ratio
                trackCompletionCount[signal.trackId] = (trackCompletionCount[signal.trackId] ?: 0) + 1
                if (aKey.isNotBlank()) {
                    artistCompletionSum[aKey] = (artistCompletionSum[aKey] ?: 0.0) + ratio
                    artistCompletionCount[aKey] = (artistCompletionCount[aKey] ?: 0) + 1
                }
            }

            if (aKey.isNotBlank() && signal.timestampMs > 0L && signal.listenedMs >= config.fastSkipThresholdMs) {
                val hour = Instant.ofEpochMilli(signal.timestampMs).atZone(zoneId).hour
                val slot = QueueTimeSlot.fromHour(hour)
                artistTotalSlotCount[aKey] = (artistTotalSlotCount[aKey] ?: 0) + 1
                if (slot == currentSlot) {
                    artistSlotCount[aKey] = (artistSlotCount[aKey] ?: 0) + 1
                }
            }
        }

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

            // 3. Completion rate (> 75%) boost
            val tCount = trackCompletionCount[track.id] ?: 0
            if (tCount > 0) {
                val avgRatio = (trackCompletionSum[track.id] ?: 0.0) / tCount
                if (avgRatio >= config.completionRateThreshold) {
                    score += 14.0
                    reasons += "high_track_completion"
                } else if (avgRatio < 0.25) {
                    score -= 10.0
                    reasons += "low_track_completion"
                }
            }
            val aCount = artistCompletionCount[aKey] ?: 0
            if (aCount > 0) {
                val avgArtistRatio = (artistCompletionSum[aKey] ?: 0.0) / aCount
                if (avgArtistRatio >= config.completionRateThreshold) {
                    score += 10.0
                    reasons += "high_artist_completion"
                }
            }

            // 4. Liked tracks & Liked artists boost
            val isDiscovery = context.activeMoodMode == QueueMoodMode.DISCOVERY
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
            val lastPlayed = trackLastPlayedMs[track.id]
            val plays = taste.playCounts[track.id] ?: 0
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

            // 7. Time-of-Day context boost (Pagi / Siang / Sore / Malam)
            val totalForArtist = artistTotalSlotCount[aKey] ?: 0
            val inCurrentSlot = artistSlotCount[aKey] ?: 0
            if (totalForArtist > 0 && inCurrentSlot > 0) {
                val slotShare = inCurrentSlot.toDouble() / totalForArtist.toDouble()
                val slotBoost = (slotShare * 10.0).coerceAtMost(10.0)
                score += slotBoost
                reasons += "time_of_day_${currentSlot.name.lowercase(Locale.ROOT)}"
            }

            // 8. Mood mode refinements (only subtle when native YT mood chip isn't overriding)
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
    ): List<QueueTrack> {
        if (scored.isEmpty()) return emptyList()
        val effectiveGap = minGap.coerceAtLeast(0)
        val remaining = scored.toMutableList()
        val result = ArrayList<QueueTrack>(scored.size)

        // Seed recent artist history from the tail of the current queue (or currentTrack)
        val recentArtists = ArrayDeque<String>()
        val tail = if (context.currentQueue.isNotEmpty()) {
            context.currentQueue.takeLast(effectiveGap)
        } else {
            listOf(context.currentTrack)
        }
        for (t in tail) {
            val key = QueueSafetyFilter.artistKey(t)
            if (key.isNotBlank()) recentArtists.addLast(key)
        }
        while (recentArtists.size > effectiveGap) recentArtists.removeFirst()

        while (remaining.isNotEmpty()) {
            var pickedIndex = -1

            // Try strict minGap first, then progressively relax only if pool lacks other artists
            for (gap in effectiveGap downTo 0) {
                val blocked = if (gap == 0) {
                    emptySet()
                } else {
                    recentArtists.takeLast(gap).toSet()
                }
                val idx = remaining.indexOfFirst { cand ->
                    val aKey = QueueSafetyFilter.artistKey(cand)
                    aKey.isBlank() || aKey !in blocked
                }
                if (idx >= 0) {
                    pickedIndex = idx
                    break
                }
            }

            if (pickedIndex < 0) pickedIndex = 0
            val chosen = remaining.removeAt(pickedIndex)
            result += chosen
            val key = QueueSafetyFilter.artistKey(chosen)
            if (key.isNotBlank() && effectiveGap > 0) {
                recentArtists.addLast(key)
                while (recentArtists.size > effectiveGap) recentArtists.removeFirst()
            }
        }

        return result
    }
}
