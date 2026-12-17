package com.yonsound.queue

import kotlinx.coroutines.CancellationException

/**
 * Parsed YouTube Music `next` watch-panel response (Metrolist pattern).
 */
data class NextPanelResponse(
    val tracks: List<QueueTrack> = emptyList(),
    val automixPlaylistId: String? = null,
    val automixVideoId: String? = null,
    val automixParams: String? = null,
    val continuationToken: String? = null,
    val moodChips: List<QueueMoodOption> = emptyList()
)

/**
 * Abstract gateway for YouTube Music `next` calls, implemented in `:yonsound-engine` via
 * `InnerTubeNextClient` (keeps `:yonsound-queue` 100% pure Kotlin/JVM and testable).
 */
interface MetrolistNextGateway {
    suspend fun fetchNext(
        videoId: String?,
        playlistId: String?,
        continuation: String? = null,
        params: String? = null,
        tunerSetting: String? = null
    ): NextPanelResponse
}

/**
 * Core Queue Provider adopting the Metrolist (`mostafaalagamy/Metrolist`) native YouTube Music
 * `next` (`RDAMVM<videoId>`) architecture:
 * - Uses native `continuation` tokens when available to paginate seamlessly through YT Music's graph.
 * - Follows `automixPreviewVideoRenderer` (`automixPlaylistId`) for endless seamless chaining.
 * - Passes native `chipCloudRenderer` `params` directly to `next` when a mood chip is selected.
 */
class MetrolistAutomixProvider(
    private val gateway: MetrolistNextGateway,
    private val radioFallback: (suspend (String, QueueMoodMode) -> List<QueueTrack>)? = null
) : QueueProvider {
    override val id: String = PROVIDER_ID
    override val priority: Int = 100

    override fun supports(context: QueueContext): Boolean =
        (!context.seedTrack.id.startsWith("local_") && context.seedTrack.id.isNotBlank()) ||
            !context.continuationToken.isNullOrBlank()

    override suspend fun fetch(context: QueueContext): QueueBatch {
        val anchor = context.seedTrack.takeIf { it.id.isNotBlank() } ?: context.currentTrack
        val chipParams = context.activeMoodChip?.params?.takeIf { it.isNotBlank() }
        val chipPlaylistId = context.activeMoodChip?.playlistId?.takeIf { it.isNotBlank() }

        // 1. Continuation token takes priority when available (seamless pagination)
        if (!context.continuationToken.isNullOrBlank()) {
            val contResp = safeNext {
                gateway.fetchNext(
                    videoId = null,
                    playlistId = null,
                    continuation = context.continuationToken,
                    params = null,
                    tunerSetting = null
                )
            }
            if (contResp.tracks.isNotEmpty()) {
                return contResp.toBatch(fallbackAutomixId = context.automixPlaylistId)
            }
            // Continuation exhausted: seamlessly chain into automix playlist if we have one
            if (chipParams == null && chipPlaylistId == null && !context.automixPlaylistId.isNullOrBlank()) {
                val automixResp = safeNext {
                    gateway.fetchNext(
                        videoId = anchor.id.takeIf { it.isNotBlank() },
                        playlistId = context.automixPlaylistId,
                        continuation = null,
                        params = chipParams,
                        tunerSetting = null
                    )
                }
                if (automixResp.tracks.isNotEmpty()) {
                    return automixResp.toBatch(fallbackAutomixId = context.automixPlaylistId)
                }
            }
        }

        // 2. If user selected a native mood chip, query `next` with its exact playlistId & params
        //    (omit tunerSettingValue so YT Music honors the native chip playlist filter)
        if ((chipParams != null || chipPlaylistId != null) && anchor.id.isNotBlank()) {
            val playlistId = chipPlaylistId
                ?: context.automixPlaylistId?.takeIf { it.isNotBlank() }
                ?: "RDAMVM${anchor.id}"
            val chipResp = safeNext {
                gateway.fetchNext(
                    videoId = anchor.id,
                    playlistId = playlistId,
                    continuation = null,
                    params = chipParams,
                    tunerSetting = null
                )
            }
            // An unavailable chip must not silently switch to unrestricted radio.
            return followAutomixIfSparse(chipResp, anchor.id, tunerSetting = null)
        }

        // 3. Follow existing automixPlaylistId for endless chaining when no continuation token exists
        if (context.continuationToken.isNullOrBlank() && !context.automixPlaylistId.isNullOrBlank() &&
            (context.hasPlaybackTrail || context.sessionHistory.size > 1 || context.currentQueue.size > 1)
        ) {
            val automixResp = safeNext {
                gateway.fetchNext(
                    videoId = anchor.id.takeIf { it.isNotBlank() },
                    playlistId = context.automixPlaylistId,
                    continuation = null,
                    params = null,
                    tunerSetting = null
                )
            }
            if (automixResp.tracks.isNotEmpty()) {
                return automixResp.toBatch(fallbackAutomixId = context.automixPlaylistId)
            }
        }

        // 4. Native YouTube Music mood-aware radio fetch using live RDAT* prefixes,
        //    falling back gracefully to RDAMVM<videoId> and RD<videoId>.
        if (anchor.id.isBlank()) return QueueBatch()
        for (prefix in playlistPrefixesFor(context.activeMoodMode)) {
            val resp = safeNext {
                gateway.fetchNext(
                    videoId = anchor.id,
                    playlistId = "$prefix${anchor.id}",
                    continuation = null,
                    params = chipParams,
                    tunerSetting = null
                )
            }
            val hasNonSeedTracks = resp.tracks.any { it.id != anchor.id }
            if (hasNonSeedTracks || !resp.automixPlaylistId.isNullOrBlank()) {
                return followAutomixIfSparse(resp, anchor.id, tunerSetting = null)
            }
        }

        // Only one generic fallback, after exhausting the native mood endpoints.
        return QueueBatch(tracks = radioFallback?.invoke(anchor.id, context.activeMoodMode).orEmpty())
    }

    /**
     * Metrolist pattern: when the initial `next` response only contains the seed track (<= 2 items)
     * plus an `automixPreviewVideoRenderer`, immediately expand the automix playlist once.
     */
    private suspend fun followAutomixIfSparse(
        initial: NextPanelResponse,
        anchorId: String,
        tunerSetting: String?
    ): QueueBatch {
        val nonAnchorCount = initial.tracks.count { it.id != anchorId }
        val automixId = initial.automixPlaylistId
        if (nonAnchorCount >= 3 || automixId.isNullOrBlank()) {
            return initial.toBatch()
        }
        val chained = safeNext {
            gateway.fetchNext(
                videoId = initial.automixVideoId ?: anchorId,
                playlistId = automixId,
                continuation = null,
                params = initial.automixParams,
                tunerSetting = tunerSetting
            )
        }
        val mergedTracks = (initial.tracks + chained.tracks).distinctBy { it.id }
        val mergedChips = chained.moodChips.ifEmpty { initial.moodChips }
        return QueueBatch(
            tracks = mergedTracks.map { it.withProvider() },
            continuationToken = chained.continuationToken ?: initial.continuationToken,
            automixPlaylistId = chained.automixPlaylistId ?: automixId,
            availableMoodChips = mergedChips
        )
    }

    private fun NextPanelResponse.toBatch(fallbackAutomixId: String? = null): QueueBatch = QueueBatch(
        tracks = tracks.map { it.withProvider() },
        continuationToken = continuationToken,
        automixPlaylistId = automixPlaylistId ?: fallbackAutomixId,
        availableMoodChips = moodChips
    )

    private fun QueueTrack.withProvider(): QueueTrack =
        if (sourceProvider == "unknown" || sourceProvider.isBlank()) copy(sourceProvider = PROVIDER_ID) else this

    private suspend inline fun safeNext(block: () -> NextPanelResponse): NextPanelResponse = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        NextPanelResponse()
    }

    companion object {
        const val PROVIDER_ID = "metrolist_automix"

        /**
         * Native YouTube Music radio playlist prefixes by mood.
         * Live `next` endpoint uses `RDAT*` playlists (sending deprecated `AUTOMIX_SETTING_CHILL` /
         * `UPBEAT` / `DISCOVER` in `tunerSettingValue` returns HTTP 400).
         */
        fun playlistPrefixesFor(mode: QueueMoodMode): List<String> = when (mode) {
            QueueMoodMode.CHILL -> listOf("RDATmXv", "RDAMVM", "RD")
            QueueMoodMode.UPBEAT -> listOf("RDATmYv", "RDAMVM", "RD")
            QueueMoodMode.DISCOVERY -> listOf("RDATiXv", "RDAMVM", "RD")
            QueueMoodMode.TASTE_MIX -> listOf("RDATpYv", "RDAMVM", "RD")
            QueueMoodMode.MATCH -> listOf("RDAMVM", "RD")
        }

        fun tunerSettingFor(mode: QueueMoodMode): String? = when (mode) {
            QueueMoodMode.MATCH, QueueMoodMode.TASTE_MIX -> "AUTOMIX_SETTING_NORMAL"
            QueueMoodMode.CHILL, QueueMoodMode.UPBEAT, QueueMoodMode.DISCOVERY -> null
        }
    }
}
