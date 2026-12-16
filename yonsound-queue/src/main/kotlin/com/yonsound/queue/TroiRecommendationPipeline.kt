package com.yonsound.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class ScoredTrack(
    val track: QueueTrack,
    val score: Double,
    val reasons: List<String> = emptyList()
)

fun interface CandidateCollector {
    suspend fun collect(context: QueueContext): List<QueueTrack>
}

fun interface CandidateFilter {
    fun filter(tracks: List<QueueTrack>, context: QueueContext): List<QueueTrack>
}

fun interface CandidateScorer {
    fun score(tracks: List<QueueTrack>, context: QueueContext): List<ScoredTrack>
}

fun interface CandidatePacer {
    fun pace(scored: List<ScoredTrack>, context: QueueContext): List<QueueTrack>
}

/**
 * Reusable modular patch pipeline inspired by ListenBrainz Troi (`troi-recommendation-playground`):
 * `Collect -> Filter -> Score -> Pace/Interleave`.
 *
 * Usable for both live queue refills and Daily / Weekly Exploration smart mixes.
 */
class TroiRecommendationPipeline(
    private val collectors: List<CandidateCollector>,
    private val filters: List<CandidateFilter>,
    private val scorer: CandidateScorer,
    private val pacer: CandidatePacer
) {
    suspend fun execute(context: QueueContext): List<QueueTrack> {
        val collected = coroutineScope {
            collectors.map { collector ->
                async {
                    try {
                        collector.collect(context)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        var current = collected
        for (filter in filters) {
            current = filter.filter(current, context)
            if (current.isEmpty()) return emptyList()
        }

        val scored = scorer.score(current, context)
            .sortedByDescending { it.score }

        return pacer.pace(scored, context).take(context.desiredCount.coerceAtLeast(0))
    }

    companion object {
        /**
         * Creates a standard queue pipeline backed by [providers] and [reranker].
         */
        fun forProviders(
            providers: List<QueueProvider>,
            reranker: NavidromeTasteReranker = NavidromeTasteReranker(),
            clockMs: () -> Long = { System.currentTimeMillis() }
        ): TroiRecommendationPipeline {
            val collectors = providers
                .sortedByDescending { it.priority }
                .map { provider ->
                    CandidateCollector { ctx ->
                        val request = ctx.forProvider()
                        if (provider.supports(request)) provider.fetch(request).tracks else emptyList()
                    }
                }

            val safetyFilter = CandidateFilter { tracks, ctx ->
                QueueSafetyFilter.filterCandidates(
                    seed = ctx.seedTrack,
                    candidates = tracks,
                    excludedTracks = ctx.sessionHistory + ctx.currentQueue + ctx.playlistContextTracks + ctx.currentTrack,
                    excludedIds = ctx.tasteProfile.dismissedTrackIds
                )
            }

            val scorer = CandidateScorer { tracks, ctx ->
                reranker.scoreCandidates(tracks, ctx, clockMs())
            }

            val pacer = CandidatePacer { scored, ctx ->
                reranker.applyArtistSpacing(scored.map { it.track }, ctx)
            }

            return TroiRecommendationPipeline(
                collectors = collectors,
                filters = listOf(safetyFilter),
                scorer = scorer,
                pacer = pacer
            )
        }

        /**
         * Creates an exploration mix pipeline (Daily / Weekly Exploration) that interleaves
         * familiar taste favorites with fresh discovery tracks while enforcing artist spacing.
         */
        fun forExplorationMix(
            collectors: List<CandidateCollector>,
            reranker: NavidromeTasteReranker = NavidromeTasteReranker(),
            familiarRatio: Int = 1,
            freshRatio: Int = 2,
            minArtistSpacing: Int = 3,
            clockMs: () -> Long = { System.currentTimeMillis() }
        ): TroiRecommendationPipeline {
            val safetyFilter = CandidateFilter { tracks, ctx ->
                QueueSafetyFilter.filterCandidates(
                    seed = ctx.seedTrack,
                    candidates = tracks,
                    excludedTracks = ctx.sessionHistory,
                    excludedIds = ctx.tasteProfile.dismissedTrackIds
                )
            }

            val scorer = CandidateScorer { tracks, ctx ->
                reranker.scoreCandidates(tracks, ctx, clockMs())
            }

            val pacer = CandidatePacer { scored, ctx ->
                val taste = ctx.tasteProfile
                val familiar = mutableListOf<QueueTrack>()
                val fresh = mutableListOf<QueueTrack>()
                for (item in scored) {
                    val isKnown = item.track.id in taste.likedTrackIds ||
                        (taste.playCounts[item.track.id] ?: 0) > 0
                    if (isKnown) familiar += item.track else fresh += item.track
                }

                val interleaved = mutableListOf<QueueTrack>()
                var fIdx = 0
                var dIdx = 0
                while (fIdx < familiar.size || dIdx < fresh.size) {
                    repeat(familiarRatio.coerceAtLeast(0)) {
                        if (fIdx < familiar.size) interleaved += familiar[fIdx++]
                    }
                    repeat(freshRatio.coerceAtLeast(1)) {
                        if (dIdx < fresh.size) interleaved += fresh[dIdx++]
                    }
                }
                reranker.applyArtistSpacing(interleaved, ctx, minGap = minArtistSpacing)
            }

            return TroiRecommendationPipeline(
                collectors = collectors,
                filters = listOf(safetyFilter),
                scorer = scorer,
                pacer = pacer
            )
        }
    }
}
