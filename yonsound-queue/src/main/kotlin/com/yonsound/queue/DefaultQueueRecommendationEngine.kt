package com.yonsound.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeoutOrNull

/**
 * YonSound pluggable multi-provider recommendation engine.
 *
 * Orchestrates multiple [QueueProvider]s (e.g. [YonsoundAutomixProvider] primary + lazy secondary
 * discovery providers such as [ListenBrainzProvider]), applies [QueueSafetyFilter] and
 * [YonsoundTasteReranker], and maintains live session state:
 * - **Live Skip Adaptation**: 2 consecutive fast skips (< 20s) shift away from the skipped
 *   artist/cluster, reset continuation, and signal the playback layer to refresh remaining autoplay items.
 * - **Rolling Seed**: gently shifts the anchor seed to the latest genuinely enjoyed track
 *   (listened > 60% or > 45s) so long listening sessions evolve organically.
 * - **Continuation & Automix State**: tracks native YT Music continuation tokens, automix playlist IDs,
 *   and mood filter chips across refills.
 */
class DefaultQueueRecommendationEngine(
    private val providers: List<QueueProvider>,
    private val reranker: YonsoundTasteReranker = YonsoundTasteReranker(),
    private val safetyFilter: QueueSafetyFilter = QueueSafetyFilter,
    private val fastSkipThresholdMs: Long = 20_000L,
    private val consecutiveSkipsToShift: Int = 2,
    private val rollingSeedMinListenedMs: Long = 45_000L,
    private val rollingSeedMinRatio: Double = 0.60,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : QueueRecommendationEngine {

    private val lock = Any()
    private var activeRequest: Job? = null
    private var discardCursor = false
    private var discardCursorGeneration = 0
    private val skipped = LinkedHashMap<String, Pair<String, String>>()
    private val dismissed = LinkedHashMap<String, Pair<String, String>>()
    private var undoableDismissal: String? = null
    private val votes = ArrayDeque<SessionVote>()

    // Store only identifiers and normalized song keys. A re-upload with a different ID
    // should not restore a song the listener just removed, including via local fallback.
    private fun LinkedHashMap<String, Pair<String, String>>.remember(track: QueueTrack) {
        if (track.id.isBlank()) return
        remove(track.id)
        put(track.id, safetyFilter.songFingerprint(track))
        if (size > 512) remove(keys.first())
    }

    private fun vote(track: QueueTrack, reward: Double) {
        val artist = PlaybackPreferenceModel.knownArtist(track.artist)
        if (artist.isBlank() || track.id.isBlank() || safetyFilter.isKidsOrNonMusic(track)) return
        votes.addLast(SessionVote(artist, reward, clockMs()))
        if (votes.size > 96) votes.removeFirst()
    }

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
            if (listenedMs in 0L until fastSkipThresholdMs) {
                // The explicit command suppresses this track immediately. A rapid double tap
                // is not enough evidence about the artist, even if a refill is needed.
                skipped.remember(track)
                if (listenedMs >= 2_000L) vote(track, 0.0)
                consecutiveFastSkips++
                if (consecutiveFastSkips >= consecutiveSkipsToShift) {
                    skipRefreshPending = true
                    // Break out of the current continuation cluster so the next fetch shifts cleanly
                    storedContinuationToken = null
                    storedAutomixPlaylistId = null
                    discardCursor = true
                    discardCursorGeneration++
                }
            } else {
                consecutiveFastSkips = 0
            }
        }
    }

    override fun breakSkipStreak() {
        synchronized(lock) {
            consecutiveFastSkips = 0
        }
    }

    override fun recordDismiss(track: QueueTrack) {
        synchronized(lock) {
            // Editing the order is not a negative vote for every song by this artist.
            undoableDismissal = track.id.takeUnless { it in dismissed }
            dismissed.remember(track)
        }
    }

    override fun undoDismiss(trackId: String) {
        synchronized(lock) {
            if (trackId == undoableDismissal) {
                dismissed.remove(trackId)
                undoableDismissal = null
            }
        }
    }

    override fun recordCompletion(track: QueueTrack, listenedMs: Long, durationMs: Long) {
        synchronized(lock) {
            consecutiveFastSkips = 0
            val effectiveDuration = durationMs.takeIf { it > 0L } ?: track.durationMs
            PlaybackPreferenceModel.listenReward(listenedMs, effectiveDuration, .75)?.let { vote(track, it) }
            val enjoyedByTime = listenedMs >= rollingSeedMinListenedMs
            val enjoyedByRatio = effectiveDuration > 0L &&
                (listenedMs.toDouble() / effectiveDuration.toDouble()) >= rollingSeedMinRatio
            if ((enjoyedByTime || enjoyedByRatio) && !safetyFilter.isKidsOrNonMusic(track)) {
                if (track.localUri == null && !track.id.startsWith("local_")) rollingSeed = track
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
        val previous = synchronized(lock) {
            skipped.clear()
            dismissed.clear()
            votes.clear()
            undoableDismissal = null
            consecutiveFastSkips = 0
            skipRefreshPending = false
            rollingSeed = null
            storedContinuationToken = null
            storedAutomixPlaylistId = null
            storedMoodChips = emptyList()
            lastMoodSignature = null
            lastRequestedSeedId = null
            discardCursor = false
            discardCursorGeneration++
            activeRequest.also { activeRequest = null }
        }
        previous?.cancel()
    }

    // Give each request a child Job. Superseding a refill must not cancel its caller's scope.
    override suspend fun nextBatch(context: QueueContext): QueueBatch = coroutineScope {
        if (context.desiredCount <= 0) return@coroutineScope QueueBatch()
        val request = coroutineContext.job
        val previous = synchronized(lock) { activeRequest.also { activeRequest = request } }
        previous?.cancel()
        try {
            loadBatch(context, request)
        } finally {
            synchronized(lock) {
                if (activeRequest === request) activeRequest = null
            }
        }
    }

    private suspend fun loadBatch(context: QueueContext, request: Job): QueueBatch {
        val moodSig = "${context.activeMoodMode.name}:${context.activeMoodChip?.id.orEmpty()}:${context.activeMoodChip?.playlistId.orEmpty()}:${context.activeMoodChip?.params.orEmpty()}"

        var moodChanged = false
        var manualNewSeed = false
        var requestDiscardGen = 0
        val (effectiveContext, feedback, rejectedSongs) = synchronized(lock) {
            if (activeRequest !== request) throw CancellationException("Superseded queue")
            moodChanged = lastMoodSignature != null && lastMoodSignature != moodSig
            manualNewSeed = lastRequestedSeedId != null &&
                context.seedTrack.id != lastRequestedSeedId &&
                context.seedTrack.id != rollingSeed?.id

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
            val mergedTaste = context.tasteProfile.copy(
                skippedTrackIds = context.tasteProfile.skippedTrackIds + skipped.keys,
                dismissedTrackIds = context.tasteProfile.dismissedTrackIds + dismissed.keys
            )

            // QUE-3: keep discardCursor=true until commit succeeds so cancelled fetches never lose it.
            val startFresh = moodChanged || manualNewSeed || discardCursor
            requestDiscardGen = discardCursorGeneration
            val useContinuation = if (startFresh) null else context.continuationToken ?: storedContinuationToken
            val useAutomix = if (startFresh) null else context.automixPlaylistId ?: storedAutomixPlaylistId

            val effective = context.copy(
                seedTrack = effectiveSeed,
                continuationToken = useContinuation,
                automixPlaylistId = useAutomix,
                tasteProfile = mergedTaste
            )
            Triple(effective, votes.toList(), (skipped.values + dismissed.values).toSet())
        }

        // Do not pass listening history, library artwork/URIs, likes or model state to
        // any provider, even during capability checks. Safety exclusions remain available.
        val sourceContext = effectiveContext.forProvider()
        val orderedProviders = providers.sortedByDescending { it.priority }
        val primaryIndex = orderedProviders.indexOfFirst { it.canServe(sourceContext) }
        val primaryProvider = if (primaryIndex >= 0) orderedProviders[primaryIndex] else null
        val secondaryProviders = if (primaryIndex >= 0) orderedProviders.drop(primaryIndex + 1) else emptyList()

        // Normalize a long timeline just once, even when checking a second page or
        // combining several sources. Only the local filter sees these song keys.
        currentCoroutineContext().ensureActive()
        val taste = effectiveContext.tasteProfile
        val blocked = (taste.dismissedTrackIds + taste.skippedTrackIds).toMutableSet()
        val fingerprints = rejectedSongs.toMutableSet()
        val excluded = sequenceOf(context.seedTrack, context.currentTrack) +
            context.sessionHistory + context.currentQueue + context.playlistContextTracks
        for (track in excluded) {
            blocked.add(track.id)
            fingerprints.add(safetyFilter.songFingerprint(track))
        }
        fun filter(pool: List<QueueTrack>) = safetyFilter.filterCandidates(
            seed = effectiveContext.seedTrack,
            candidates = pool,
            excludedIds = blocked,
            excludedFingerprints = fingerprints
        )

        // Query the primary provider first; execute secondary providers (e.g. ListenBrainz)
        // and secondary playlist seeds lazily only when the primary provider returns < desiredCount.
        val (batches, secondaryBatches) = if (primaryProvider == null) {
            emptyList<QueueBatch>() to emptyList<QueueBatch>()
        } else {
            val primaryBatch = fetchBounded(primaryProvider, sourceContext, ::filter)
            if (primaryBatch.tracks.size >= effectiveContext.desiredCount) {
                listOf(primaryBatch) to emptyList()
            } else {
                val supportingSecondary = secondaryProviders.filter { it.canServe(sourceContext) }
                val secondaryPlaylistSeeds = if (
                    effectiveContext.activeMoodChip == null &&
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
                if (supportingSecondary.isEmpty() && secondaryPlaylistSeeds.isEmpty()) {
                    listOf(primaryBatch) to emptyList()
                } else {
                    coroutineScope {
                        val extraProviderJobs = supportingSecondary.map { provider ->
                            async { fetchBounded(provider, sourceContext) }
                        }
                        val secondarySeedJobs = secondaryPlaylistSeeds.map { extraSeed ->
                            async {
                                val anchor = extraSeed.providerAnchor()
                                val extraCtx = sourceContext.copy(
                                    seedTrack = anchor,
                                    currentTrack = anchor,
                                    continuationToken = null,
                                    automixPlaylistId = null
                                )
                                if (primaryProvider.canServe(extraCtx)) {
                                    fetchBounded(primaryProvider, extraCtx)
                                } else {
                                    QueueBatch()
                                }
                            }
                        }
                        (listOf(primaryBatch) + extraProviderJobs.awaitAll()) to secondarySeedJobs.awaitAll()
                    }
                }
            }
        }

        // Merge candidates in priority order, interleaving multi-seed playlist continuations
        val combinedTracks = mutableListOf<QueueTrack>()
        var nextContinuation: String? = null
        var nextAutomixId: String? = null
        var nextMoodChips: List<QueueMoodOption> = emptyList()

        val primaryPools = mutableListOf<List<QueueTrack>>()
        for (batch in batches) {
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

        currentCoroutineContext().ensureActive()
        // The primary pool was already filtered when checking page exhaustion.
        val fromProviders = if (batches.size == 1 && secondaryBatches.isEmpty()) {
            batches.single().tracks
        } else filter(combinedTracks)
        val filtered = fromProviders.ifEmpty {
            // One bounded, offline ranking pass, not another network retry. Never substitute
            // unrelated music for a user-selected mood/chip, nor replay a just-skipped track.
            if (effectiveContext.activeMoodChip == null && effectiveContext.activeMoodMode in
                setOf(QueueMoodMode.MATCH, QueueMoodMode.TASTE_MIX)
            ) filter(taste.libraryFallback) else emptyList()
        }

        // Local YonSound taste reranking + artist spacing
        val reranked = reranker.rankAutoplay(
            candidates = filtered,
            context = effectiveContext,
            nowMs = clockMs(),
            votes = feedback,
            limit = effectiveContext.desiredCount
        )

        request.ensureActive()
        return synchronized(lock) {
            if (activeRequest !== request || discardCursorGeneration != requestDiscardGen) {
                throw CancellationException("Stale queue")
            }
            discardCursor = false
            // Empty/repeated pages cannot advance this cursor. Do not retry the same page.
            storedContinuationToken = nextContinuation?.takeUnless {
                it == effectiveContext.continuationToken || fromProviders.isEmpty()
            }
            if (fromProviders.isEmpty()) {
                storedAutomixPlaylistId = null
            } else if (nextAutomixId != null) {
                storedAutomixPlaylistId = nextAutomixId
            } else if (moodChanged || manualNewSeed) {
                storedAutomixPlaylistId = null
            }
            if (nextMoodChips.isNotEmpty()) {
                storedMoodChips = nextMoodChips
            }
            QueueBatch(
                tracks = reranked,
                continuationToken = storedContinuationToken,
                automixPlaylistId = storedAutomixPlaylistId,
                availableMoodChips = storedMoodChips
            )
        }
    }

    private fun QueueProvider.canServe(context: QueueContext): Boolean = try {
        supports(context)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private suspend fun fetchBounded(
        provider: QueueProvider,
        context: QueueContext,
        filter: ((List<QueueTrack>) -> List<QueueTrack>)? = null
    ): QueueBatch = try {
        withTimeoutOrNull(8_000L) {
            val first = provider.fetch(context)
            if (filter == null) return@withTimeoutOrNull first
            val accepted = filter(first.tracks)
            val cursor = first.continuationToken
            // A page can contain only the seed, old songs or rejected versions.
            // Follow one fresh cursor within the same deadline. Never loop on a repeated token.
            if (accepted.isNotEmpty() || cursor.isNullOrBlank() || cursor == context.continuationToken) {
                return@withTimeoutOrNull first.copy(tracks = accepted)
            }

            val next = provider.fetch(context.copy(
                continuationToken = cursor,
                automixPlaylistId = first.automixPlaylistId ?: context.automixPlaylistId
            ))
            next.copy(
                tracks = filter(next.tracks),
                continuationToken = next.continuationToken?.takeUnless { it == cursor },
                automixPlaylistId = next.automixPlaylistId ?: first.automixPlaylistId,
                availableMoodChips = next.availableMoodChips.ifEmpty { first.availableMoodChips }
            )
        } ?: QueueBatch()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        QueueBatch()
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
        val ordered = candidates.asReversed().filterNot { it.id.startsWith("local_") }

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
