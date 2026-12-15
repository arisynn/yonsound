package com.yonsound.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Music Assistant–inspired pluggable multi-provider recommendation engine.
 *
 * Orchestrates multiple [QueueProvider]s (e.g. Metrolist primary + ListenBrainz secondary),
 * applies [QueueSafetyFilter] and [NavidromeTasteReranker], and maintains live session state:
 * - **Live Skip Adaptation**: 2 consecutive fast skips (< 20s) shift away from the skipped
 *   artist/cluster, reset continuation, and signal the playback layer to refresh remaining autoplay items.
 * - **Rolling Seed**: gently shifts the anchor seed to the latest genuinely enjoyed track
 *   (listened > 60% or > 45s) so long listening sessions evolve organically.
 * - **Continuation & Automix State**: tracks native YT Music continuation tokens, automix playlist IDs,
 *   and mood filter chips across refills.
 */
class DefaultQueueRecommendationEngine(
    private val providers: List<QueueProvider>,
    private val reranker: NavidromeTasteReranker = NavidromeTasteReranker(),
    private val safetyFilter: QueueSafetyFilter = QueueSafetyFilter,
    private val fastSkipThresholdMs: Long = 20_000L,
    private val consecutiveSkipsToShift: Int = 2,
    private val rollingSeedMinListenedMs: Long = 45_000L,
    private val rollingSeedMinRatio: Double = 0.60,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : QueueRecommendationEngine {

    private val lock = Any()
    private val sessionSkippedTrackIds = HashSet<String>()
    private val sessionDismissedTrackIds = HashSet<String>()
    private val sessionArtistSkipPenalties = HashMap<String, Int>()
    private val sessionSignals = ArrayList<ListeningSignal>()
    private val recentSkippedArtistKeys = HashSet<String>()

    private var consecutiveFastSkips: Int = 0
    private var skipRefreshPending: Boolean = false
    private var rollingSeed: QueueTrack? = null
    private var storedContinuationToken: String? = null
    private var storedAutomixPlaylistId: String? = null
    private var storedMoodChips: List<QueueMoodOption> = emptyList()
    private var lastMoodSignature: String? = null
    private var lastRequestedSeedId: String? = null

    /** Exposes current rolling seed for inspection and testing. */
    fun currentRollingSeed(): QueueTrack? = synchronized(lock) { rollingSeed }

    override fun recordSkip(track: QueueTrack, listenedMs: Long) {
        synchronized(lock) {
            if (listenedMs < fastSkipThresholdMs) {
                sessionSkippedTrackIds.add(track.id)
                val artistKey = QueueSafetyFilter.artistKey(track)
                if (artistKey.isNotBlank()) {
                    sessionArtistSkipPenalties[artistKey] = (sessionArtistSkipPenalties[artistKey] ?: 0) + 1
                    recentSkippedArtistKeys.add(artistKey)
                }
                consecutiveFastSkips++
                if (consecutiveFastSkips >= consecutiveSkipsToShift) {
                    skipRefreshPending = true
                    // Break out of the current continuation cluster so the next fetch shifts cleanly
                    storedContinuationToken = null
                    // Reinforce penalty against the skipped cluster
                    for (clusterArtist in recentSkippedArtistKeys) {
                        sessionArtistSkipPenalties[clusterArtist] =
                            (sessionArtistSkipPenalties[clusterArtist] ?: 1) + 2
                    }
                }
            } else {
                consecutiveFastSkips = 0
                recentSkippedArtistKeys.clear()
            }
        }
    }

    override fun recordDismiss(track: QueueTrack) {
        synchronized(lock) {
            sessionDismissedTrackIds.add(track.id)
            val artistKey = QueueSafetyFilter.artistKey(track)
            if (artistKey.isNotBlank()) {
                sessionArtistSkipPenalties[artistKey] = (sessionArtistSkipPenalties[artistKey] ?: 0) + 1
            }
        }
    }

    override fun recordCompletion(track: QueueTrack, listenedMs: Long, durationMs: Long) {
        synchronized(lock) {
            consecutiveFastSkips = 0
            recentSkippedArtistKeys.clear()
            val effectiveDuration = durationMs.takeIf { it > 0L } ?: track.durationMs
            sessionSignals += ListeningSignal(
                trackId = track.id,
                artist = track.artist,
                listenedMs = listenedMs,
                durationMs = effectiveDuration,
                timestampMs = clockMs()
            )
            if (sessionSignals.size > 200) {
                sessionSignals.removeAt(0)
            }
            val enjoyedByTime = listenedMs >= rollingSeedMinListenedMs
            val enjoyedByRatio = effectiveDuration > 0L &&
                (listenedMs.toDouble() / effectiveDuration.toDouble()) >= rollingSeedMinRatio
            if ((enjoyedByTime || enjoyedByRatio) && !safetyFilter.isKidsOrNonMusic(track)) {
                rollingSeed = track
            }
        }
    }

    override fun consumeSkipRefreshSignal(): Boolean = synchronized(lock) {
        val pending = skipRefreshPending
        skipRefreshPending = false
        if (pending) {
            consecutiveFastSkips = 0
        }
        pending
    }

    override fun isSkipRefreshPending(): Boolean = synchronized(lock) { skipRefreshPending }

    override fun resetSession() {
        synchronized(lock) {
            sessionSkippedTrackIds.clear()
            sessionDismissedTrackIds.clear()
            sessionArtistSkipPenalties.clear()
            sessionSignals.clear()
            recentSkippedArtistKeys.clear()
            consecutiveFastSkips = 0
            skipRefreshPending = false
            rollingSeed = null
            storedContinuationToken = null
            storedAutomixPlaylistId = null
            storedMoodChips = emptyList()
            lastMoodSignature = null
            lastRequestedSeedId = null
        }
    }

    override suspend fun nextBatch(context: QueueContext): QueueBatch {
        val moodSig = "${context.activeMoodMode.name}:${context.activeMoodChip?.id.orEmpty()}:${context.activeMoodChip?.playlistId.orEmpty()}:${context.activeMoodChip?.params.orEmpty()}"

        val effectiveContext = synchronized(lock) {
            val moodChanged = lastMoodSignature != null && lastMoodSignature != moodSig
            val manualNewSeed = lastRequestedSeedId != null &&
                context.seedTrack.id != lastRequestedSeedId &&
                context.seedTrack.id != rollingSeed?.id &&
                context.sessionHistory.none { it.id == context.seedTrack.id }

            if (moodChanged || manualNewSeed) {
                storedContinuationToken = null
                storedAutomixPlaylistId = null
                rollingSeed = null
                if (manualNewSeed) {
                    storedMoodChips = emptyList()
                }
            }
            lastMoodSignature = moodSig
            lastRequestedSeedId = context.seedTrack.id

            // Rolling seed: gently anchor to the latest genuinely enjoyed track when present
            val effectiveSeed = rollingSeed ?: context.seedTrack

            // Merge caller taste profile with live session feedback
            val mergedArtistPenalties = HashMap(context.tasteProfile.skippedArtistPenalties)
            for ((k, v) in sessionArtistSkipPenalties) {
                mergedArtistPenalties[k] = (mergedArtistPenalties[k] ?: 0) + v
            }
            val mergedTaste = context.tasteProfile.copy(
                skippedTrackIds = context.tasteProfile.skippedTrackIds + sessionSkippedTrackIds,
                dismissedTrackIds = context.tasteProfile.dismissedTrackIds + sessionDismissedTrackIds,
                skippedArtistPenalties = mergedArtistPenalties,
                listeningSignals = context.tasteProfile.listeningSignals + sessionSignals
            )

            val useContinuation = context.continuationToken ?: storedContinuationToken
            val useAutomix = context.automixPlaylistId ?: storedAutomixPlaylistId

            context.copy(
                seedTrack = effectiveSeed,
                continuationToken = useContinuation,
                automixPlaylistId = useAutomix,
                tasteProfile = mergedTaste
            )
        }

        val sortedProviders = providers
            .sortedByDescending { it.priority }
            .filter { it.supports(effectiveContext) }

        if (sortedProviders.isEmpty()) return QueueBatch()

        // Query supporting providers concurrently with graceful error isolation.
        // When continuing from a playlist context without an active continuation token,
        // also fan out across up to 2 additional distinct-artist playlist seeds so the
        // recommendation pool reflects the whole playlist vibe.
        val secondaryPlaylistSeeds = if (
            effectiveContext.playlistContextTracks.size >= 2 &&
            effectiveContext.continuationToken.isNullOrBlank()
        ) {
            selectSecondaryPlaylistSeeds(
                primarySeed = effectiveContext.seedTrack,
                playlistTracks = effectiveContext.playlistContextTracks,
                maxAdditional = 2
            )
        } else {
            emptyList()
        }

        val (batches, secondaryBatches) = coroutineScope {
            val primaryDeferred = sortedProviders.map { provider ->
                async {
                    val batch = try {
                        provider.fetch(effectiveContext)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        QueueBatch()
                    }
                    provider to batch
                }
            }
            val topProvider = sortedProviders.firstOrNull()
            val secondaryDeferred = if (topProvider != null && secondaryPlaylistSeeds.isNotEmpty()) {
                secondaryPlaylistSeeds.map { extraSeed ->
                    async {
                        val extraCtx = effectiveContext.copy(
                            seedTrack = extraSeed,
                            currentTrack = extraSeed,
                            continuationToken = null,
                            automixPlaylistId = null
                        )
                        try {
                            if (topProvider.supports(extraCtx)) topProvider.fetch(extraCtx) else QueueBatch()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            QueueBatch()
                        }
                    }
                }
            } else {
                emptyList()
            }
            primaryDeferred.awaitAll() to secondaryDeferred.awaitAll()
        }

        // Merge candidates in priority order, interleaving multi-seed playlist continuations
        val combinedTracks = mutableListOf<QueueTrack>()
        var nextContinuation: String? = null
        var nextAutomixId: String? = null
        var nextMoodChips: List<QueueMoodOption> = emptyList()

        val primaryPools = mutableListOf<List<QueueTrack>>()
        for ((_, batch) in batches) {
            if (batch.tracks.isNotEmpty()) primaryPools += batch.tracks
            if (nextContinuation == null && !batch.continuationToken.isNullOrBlank()) {
                nextContinuation = batch.continuationToken
            }
            if (nextAutomixId == null && !batch.automixPlaylistId.isNullOrBlank()) {
                nextAutomixId = batch.automixPlaylistId
            }
            if (nextMoodChips.isEmpty() && batch.availableMoodChips.isNotEmpty()) {
                nextMoodChips = batch.availableMoodChips
            }
        }

        if (secondaryBatches.isEmpty()) {
            primaryPools.forEach { combinedTracks.addAll(it) }
        } else {
            val allPools = buildList {
                if (primaryPools.isNotEmpty()) add(primaryPools.flatten())
                secondaryBatches.forEach { if (it.tracks.isNotEmpty()) add(it.tracks) }
            }
            val maxLen = allPools.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxLen) {
                for (pool in allPools) {
                    pool.getOrNull(i)?.let { combinedTracks.add(it) }
                }
            }
        }

        // Safety filter: reject kids/non-music/unwanted remixes/covers/duplicates
        val excludedTracks = buildList {
            add(context.seedTrack)
            add(context.currentTrack)
            addAll(context.sessionHistory)
            addAll(context.currentQueue)
            addAll(context.playlistContextTracks)
        }
        val filtered = safetyFilter.filterCandidates(
            seed = effectiveContext.seedTrack,
            candidates = combinedTracks,
            excludedTracks = excludedTracks,
            excludedIds = effectiveContext.tasteProfile.dismissedTrackIds
        )

        // Local Navidrome/Feishin taste reranking + artist spacing
        val reranked = reranker.rerank(
            candidates = filtered,
            context = effectiveContext,
            nowMs = clockMs()
        ).take(effectiveContext.desiredCount.coerceAtLeast(1))

        val finalMoodChips = synchronized(lock) {
            storedContinuationToken = nextContinuation
            if (nextAutomixId != null) {
                storedAutomixPlaylistId = nextAutomixId
            }
            if (nextMoodChips.isNotEmpty()) {
                storedMoodChips = nextMoodChips
            }
            storedMoodChips
        }

        return QueueBatch(
            tracks = reranked,
            continuationToken = nextContinuation,
            automixPlaylistId = nextAutomixId ?: synchronized(lock) { storedAutomixPlaylistId },
            availableMoodChips = finalMoodChips
        )
    }

    private fun selectSecondaryPlaylistSeeds(
        primarySeed: QueueTrack,
        playlistTracks: List<QueueTrack>,
        maxAdditional: Int
    ): List<QueueTrack> {
        if (maxAdditional <= 0 || playlistTracks.isEmpty()) return emptyList()
        val usedArtists = hashSetOf(QueueSafetyFilter.artistKey(primarySeed))
        val usedIds = hashSetOf(primarySeed.id)
        val candidates = playlistTracks.filter {
            it.id.isNotBlank() &&
                it.id !in usedIds &&
                !safetyFilter.isKidsOrNonMusic(it)
        }
        if (candidates.isEmpty()) return emptyList()

        // Prefer non-local tracks when available so remote providers can resolve directly
        val prioritized = candidates.sortedBy { if (it.id.startsWith("local_")) 1 else 0 }
        // Spread picks across the playlist (tail + middle/front) for balanced multi-seed coverage
        val ordered = buildList {
            addAll(prioritized.asReversed())
        }

        val picked = mutableListOf<QueueTrack>()
        for (track in ordered) {
            if (picked.size >= maxAdditional) break
            val aKey = QueueSafetyFilter.artistKey(track)
            if (aKey.isNotBlank() && aKey in usedArtists) continue
            if (usedIds.add(track.id)) {
                if (aKey.isNotBlank()) usedArtists.add(aKey)
                picked += track
            }
        }
        // Fallback if playlist is mostly a single artist
        if (picked.isEmpty()) {
            ordered.firstOrNull { usedIds.add(it.id) }?.let { picked += it }
        }
        return picked
    }
}
