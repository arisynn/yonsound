package com.yonsound.engine.radio

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.RewindAggregator
import com.yonsound.engine.radio.SmartMixTextUtils.artistKey
import com.yonsound.engine.radio.SmartMixTextUtils.buildKnownTrackCatalog
import com.yonsound.engine.radio.SmartMixTextUtils.chillCuePattern
import com.yonsound.engine.radio.SmartMixTextUtils.computeCompletionRate
import com.yonsound.engine.radio.SmartMixTextUtils.filterCleanTracks
import com.yonsound.engine.radio.SmartMixTextUtils.hasTopicSuffix
import com.yonsound.engine.radio.SmartMixTextUtils.isKidsOrNonMusic
import com.yonsound.engine.radio.SmartMixTextUtils.normalizeArtist
import com.yonsound.engine.radio.SmartMixTextUtils.paceInterleave
import com.yonsound.engine.radio.SmartMixTextUtils.slotVibeScore
import com.yonsound.engine.radio.SmartMixTextUtils.upbeatCuePattern
import java.time.ZoneId
import java.util.Locale
import kotlin.math.min

/**
 * Local YonSound smart mix builders (`Favorit Lama`, `Sedang Sering Diputar`,
 * `Koleksi Mendalam`) and the 4-stage YonSound exploration mix pipeline for [SmartMixCurator].
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object SmartMixLocalBuilders {
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun buildForgottenFavorites(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        minDaysUnplayed: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        val cutoffMs = nowMs - minDaysUnplayed.coerceAtLeast(1) * DAY_MS
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        if (catalog.isEmpty()) return null

        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val recentIds = library.recentTracks.take(10).mapTo(HashSet()) { it.id }

        val lastPlayedById = HashMap<String, Long>()
        val historyPlaysById = HashMap<String, Int>()
        for (ev in listeningHistory) {
            if (ev.timestampMs > nowMs + 60_000L) continue
            val prev = lastPlayedById[ev.trackId]
            if (prev == null || ev.timestampMs > prev) {
                lastPlayedById[ev.trackId] = ev.timestampMs
            }
            if (RewindAggregator.qualifiesAsListen(ev.listenedMs, ev.trackDurationMs)) {
                historyPlaysById[ev.trackId] = (historyPlaysById[ev.trackId] ?: 0) + 1
            }
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, track) in catalog) {
            if (isKidsOrNonMusic(track)) continue
            val isLiked = trackId in likedIds
            val totalPlays = maxOf(library.playCounts[trackId] ?: 0, historyPlaysById[trackId] ?: 0)
            if (!isLiked && totalPlays < 2) continue

            val lastPlayed = lastPlayedById[trackId]
            val isStale = when {
                lastPlayed != null -> lastPlayed <= cutoffMs
                isLiked && listeningHistory.isNotEmpty() && trackId !in recentIds -> true
                else -> false
            }
            if (!isStale) continue

            val daysAgo = if (lastPlayed != null) {
                ((nowMs - lastPlayed).coerceAtLeast(0L) / DAY_MS.toDouble()).coerceAtMost(120.0)
            } else {
                30.0
            }
            val score = (if (isLiked) 14.0 else 0.0) +
                totalPlays * 3.2 +
                min(daysAgo, 90.0) * 0.35
            scored += track to score
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        return SmartMix(
            id = "mix_favorit_lama",
            title = "Favorit Lama",
            subtitle = "Lagu favorit yang lama tak kamu putar",
            mood = RadioMood.TASTE_MIX,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    fun buildOnRepeatMix(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        windowDays: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        if (listeningHistory.isEmpty()) return null
        val windowStartMs = nowMs - windowDays.coerceAtLeast(1) * DAY_MS
        val recent7DayStartMs = nowMs - 7L * DAY_MS
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }

        class RepeatAcc(
            var plays: Int = 0,
            var recent7DayPlays: Int = 0,
            var completionSum: Double = 0.0,
            var latestTs: Long = 0L
        )

        val stats = LinkedHashMap<String, RepeatAcc>()
        for (ev in listeningHistory) {
            if (ev.timestampMs < windowStartMs || ev.timestampMs > nowMs + 60_000L) continue
            if (ev.listenedMs <= 0L) continue
            val completion = computeCompletionRate(ev)
            val acc = stats.getOrPut(ev.trackId) { RepeatAcc() }
            acc.plays++
            if (ev.timestampMs >= recent7DayStartMs) acc.recent7DayPlays++
            acc.completionSum += completion
            if (ev.timestampMs > acc.latestTs) acc.latestTs = ev.timestampMs
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, acc) in stats) {
            val track = catalog[trackId] ?: continue
            if (isKidsOrNonMusic(track)) continue
            val avgCompletion = acc.completionSum / acc.plays.toDouble()
            if (avgCompletion < 0.30) continue
            val score = acc.plays * (0.5 + 1.6 * avgCompletion) +
                acc.recent7DayPlays * 0.75 +
                avgCompletion * 2.5 +
                if (trackId in likedIds) 0.6 else 0.0
            scored += track to score
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        return SmartMix(
            id = "mix_sering_diputar",
            title = "Sedang Sering Diputar",
            subtitle = "Lagu dengan putaran tuntas tertinggi",
            mood = RadioMood.MATCH,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    fun buildDeepCatalogGems(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        val currentSlot = RewindAggregator.classifyTimeSlot(nowMs, zoneId)
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        if (catalog.size < minTracks) return null

        val playlistTrackIds = library.playlists.flatMapTo(HashSet()) { pl -> pl.tracks.map { it.id } }
        val localTrackIds = localTracks.mapTo(HashSet()) { it.id }
        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val topRecentIds = library.recentTracks.take(3).mapTo(HashSet()) { it.id }

        val slotTrackCounts = HashMap<String, Int>()
        val slotArtistCounts = HashMap<String, Int>()
        val totalTrackCounts = HashMap<String, Int>()

        for (ev in listeningHistory) {
            if (!RewindAggregator.qualifiesAsListen(ev.listenedMs, ev.trackDurationMs)) continue
            totalTrackCounts[ev.trackId] = (totalTrackCounts[ev.trackId] ?: 0) + 1
            val evSlot = RewindAggregator.classifyTimeSlot(ev.timestampMs, zoneId)
            if (evSlot == currentSlot) {
                slotTrackCounts[ev.trackId] = (slotTrackCounts[ev.trackId] ?: 0) + 1
                val aKey = normalizeArtist(ev.artist)
                if (aKey.isNotEmpty()) {
                    slotArtistCounts[aKey] = (slotArtistCounts[aKey] ?: 0) + 1
                }
            }
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, track) in catalog) {
            if (isKidsOrNonMusic(track)) continue
            val inDeepCatalog = trackId in playlistTrackIds ||
                trackId in localTrackIds ||
                trackId in totalTrackCounts ||
                trackId in likedIds
            if (!inDeepCatalog) continue

            val slotPlays = slotTrackCounts[trackId] ?: 0
            val totalPlays = maxOf(totalTrackCounts[trackId] ?: 0, library.playCounts[trackId] ?: 0)
            val slotRatio = if (totalPlays > 0) slotPlays.toDouble() / totalPlays.toDouble() else 0.0
            val artistSlotPlays = slotArtistCounts[artistKey(track)] ?: 0
            val vibeBoost = slotVibeScore(track, currentSlot)

            var score = slotPlays * 6.0 +
                slotRatio * 8.0 +
                min(artistSlotPlays, 5) * 1.6 +
                vibeBoost

            if (trackId in playlistTrackIds) score += 2.2
            if (trackId in localTrackIds) score += 2.5
            if (trackId in likedIds) score += 1.0
            if (trackId in topRecentIds && slotPlays == 0) score -= 2.5

            if (score > 0.5) {
                scored += track to score
            }
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        val slotMood = when (currentSlot) {
            ListeningTimeSlot.MORNING -> RadioMood.UPBEAT
            ListeningTimeSlot.AFTERNOON -> RadioMood.MATCH
            ListeningTimeSlot.EVENING -> RadioMood.CHILL
            ListeningTimeSlot.NIGHT -> RadioMood.CHILL
        }

        return SmartMix(
            id = "mix_koleksi_mendalam",
            title = "Koleksi Mendalam",
            subtitle = "Pilihan koleksi untuk suasana ${currentSlot.label.lowercase(Locale.ROOT)}",
            mood = slotMood,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    fun buildDailyExplorationMix(
        candidates: List<TrackItem>,
        library: LibraryState,
        topSeeds: List<TrackItem>,
        radioIds: Set<String> = emptySet(),
        homeIds: Set<String> = emptySet(),
        limit: Int = 14
    ): SmartMix? {
        val likedArtistKeys = library.likedArtists.mapTo(HashSet()) { normalizeArtist(it.name) }
            .filterTo(HashSet()) { it.isNotEmpty() }
        val tastePool = (library.likedTracks + library.recentTracks).distinctBy { it.id }
        val recentIds = library.recentTracks.take(15).mapTo(HashSet()) { it.id }

        val tracks = runMixPipeline(
            candidates = candidates,
            context = SmartMixCurator.YonsoundMixContext(
                seeds = topSeeds,
                tasteTracks = tastePool,
                likedArtistKeys = likedArtistKeys,
                recentTrackIds = recentIds,
                radioCandidateIds = radioIds,
                homeCandidateIds = homeIds,
                mood = RadioMood.DISCOVERY
            ),
            maxPerArtist = 1,
            limit = limit
        )
        if (tracks.size < 3) return null

        return SmartMix(
            id = "mix_eksplorasi_harian",
            title = "Eksplorasi Harian",
            subtitle = "Temuan segar sesuai selera musikmu",
            mood = RadioMood.DISCOVERY,
            tracks = tracks,
            coverUrls = tracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    fun runMixPipeline(
        candidates: List<TrackItem>,
        context: SmartMixCurator.YonsoundMixContext,
        maxPerArtist: Int = 2,
        limit: Int = 12
    ): List<TrackItem> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val filtered = filterCleanTracks(candidates)
            .filterNot { it.id in context.recentTrackIds && context.mood == RadioMood.DISCOVERY }
        if (filtered.isEmpty()) return emptyList()

        val seedIds = context.seeds.mapTo(HashSet()) { it.id }
        val seedArtists = context.seeds.mapTo(HashSet()) { artistKey(it) }
        val tasteArtists = context.tasteTracks.mapTo(HashSet()) { artistKey(it) }

        val scored = filtered.mapIndexed { index, track ->
            val rankScore = (1.0 - (index.toDouble() / (filtered.size + 4))).coerceAtLeast(0.1) * 28.0
            val aKey = artistKey(track)
            val text = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
            val fromRadio = track.id in context.radioCandidateIds
            val fromHome = track.id in context.homeCandidateIds

            var score = rankScore
            if (fromRadio) score += 18.0
            if (fromHome) score += 12.0
            if (track.isOfficialUpload || hasTopicSuffix(track.artist)) score += 8.0
            if (aKey in context.likedArtistKeys) score += 16.0
            if (track.id in context.recentTrackIds) score -= 10.0

            val isChill = chillCuePattern.containsMatchIn(text)
            val isUpbeat = upbeatCuePattern.containsMatchIn(text)

            when (context.mood) {
                RadioMood.MATCH -> {
                    if (aKey in seedArtists) score += 8.0
                    if (aKey in tasteArtists) score += 6.0
                }
                RadioMood.TASTE_MIX -> {
                    if (aKey in tasteArtists) score += 14.0
                    if (aKey in seedArtists) score += 6.0
                }
                RadioMood.CHILL -> {
                    if (isChill) score += 20.0
                    if (isUpbeat) score -= 14.0
                    if (track.durationMs in 150_000L..340_000L) score += 4.0
                }
                RadioMood.UPBEAT -> {
                    if (isUpbeat) score += 20.0
                    if (isChill) score -= 14.0
                    if (track.durationMs in 140_000L..250_000L) score += 4.0
                }
                RadioMood.DISCOVERY -> {
                    if (track.id in seedIds) score -= 24.0
                    if (aKey in context.likedArtistKeys && track.id !in context.recentTrackIds) {
                        score += 10.0
                    } else if (aKey in seedArtists) {
                        score -= 12.0
                    } else if (aKey !in tasteArtists) {
                        score += 14.0
                    }
                }
            }

            track to score
        }.sortedByDescending { it.second }.map { it.first }

        return paceInterleave(scored, maxPerArtist = maxPerArtist, limit = limit)
    }
}
