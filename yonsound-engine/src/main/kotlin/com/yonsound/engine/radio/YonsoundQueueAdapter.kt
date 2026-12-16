package com.yonsound.engine.radio

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.catalog.YonsoundNextFeed
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.queue.DefaultQueueRecommendationEngine
import com.yonsound.queue.ListenBrainzProvider
import com.yonsound.queue.ListeningSignal
import com.yonsound.queue.MetrolistAutomixProvider
import com.yonsound.queue.MetrolistNextGateway
import com.yonsound.queue.NavidromeTasteReranker
import com.yonsound.queue.NextPanelResponse
import com.yonsound.queue.QueueMoodMode
import com.yonsound.queue.QueueMoodOption
import com.yonsound.queue.QueueRecommendationEngine
import com.yonsound.queue.QueueTrack
import com.yonsound.queue.UserTasteProfile
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId

/**
 * Adapter bridging `:yonsound-engine` domain models & providers with the pure-JVM `:yonsound-queue`
 * modular recommendation engine.
 */
internal object YonsoundQueueAdapter {

    fun TrackItem.toQueueTrack(sourceProvider: String = "yonsound"): QueueTrack = QueueTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isExplicit = isExplicit,
        isOfficialUpload = isOfficialUpload,
        localUri = localUri,
        audioFormat = audioFormat,
        sourceProvider = sourceProvider
    )

    fun QueueTrack.toTrackItem(): TrackItem = TrackItem(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        thumbnailUrl = thumbnailUrl,
        isExplicit = isExplicit,
        isOfficialUpload = isOfficialUpload,
        localUri = localUri,
        audioFormat = audioFormat
    )

    fun RadioMood.toQueueMoodMode(): QueueMoodMode = when (this) {
        RadioMood.MATCH -> QueueMoodMode.MATCH
        RadioMood.CHILL -> QueueMoodMode.CHILL
        RadioMood.UPBEAT -> QueueMoodMode.UPBEAT
        RadioMood.TASTE_MIX -> QueueMoodMode.TASTE_MIX
        RadioMood.DISCOVERY -> QueueMoodMode.DISCOVERY
    }

    fun QueueMoodMode.toRadioMood(): RadioMood = when (this) {
        QueueMoodMode.MATCH -> RadioMood.MATCH
        QueueMoodMode.CHILL -> RadioMood.CHILL
        QueueMoodMode.UPBEAT -> RadioMood.UPBEAT
        QueueMoodMode.TASTE_MIX -> RadioMood.TASTE_MIX
        QueueMoodMode.DISCOVERY -> RadioMood.DISCOVERY
    }

    fun QueueMoodOption.toQueueMoodChip(): QueueMoodChip = QueueMoodChip(
        id = id,
        label = label,
        params = params,
        isSelected = isSelected,
        playlistId = playlistId
    )

    fun QueueMoodChip.toQueueMoodOption(): QueueMoodOption = QueueMoodOption(
        id = id,
        label = label,
        params = params,
        isSelected = isSelected,
        playlistId = playlistId
    )

    /**
     * Builds a 100% local [UserTasteProfile] from [LibraryState] (liked tracks, liked artists,
     * playlist co-occurrence pairs, play counts) and [ListeningEvent] history.
     */
    fun buildTasteProfile(
        library: LibraryState,
        history: List<ListeningEvent>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        anchors: Set<String>? = null
    ): UserTasteProfile {
        val likedTrackIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val likedArtists = library.likedArtists.mapTo(HashSet()) { it.name }

        // Radio only needs neighbours of seed, current and playlist/session anchors.
        // Avoid building a full 80 x 80 graph per playlist on every refill.
        val coOccurrence = HashMap<String, MutableSet<String>>()
        for (playlist in library.playlists) {
            val ids = playlist.tracks.asSequence()
                .map { it.id }
                .filter { it.isNotBlank() }
                .distinct()
                .take(80)
                .toList()
            if (ids.size < 2) continue
            for (target in ids) {
                if (anchors != null && target !in anchors) continue
                val neighbors = coOccurrence.getOrPut(target) { HashSet() }
                ids.filterTo(neighbors) { it != target }
            }
        }

        // History is chronological. Cap work per refresh, not the stored history.
        val signals = history.takeLast(512).map { ev ->
            ListeningSignal(
                trackId = ev.trackId,
                artist = ev.artist,
                listenedMs = ev.listenedMs,
                durationMs = ev.trackDurationMs,
                timestampMs = ev.timestampMs
            )
        }

        val currentHour = Instant.ofEpochMilli(nowMs).atZone(zoneId).hour

        return UserTasteProfile(
            likedTrackIds = likedTrackIds,
            likedArtists = likedArtists,
            playCounts = library.playCounts,
            playlistCoOccurrencePairs = coOccurrence,
            listeningSignals = signals,
            currentHourOfDay = currentHour,
            likedTrackArtists = library.likedTracks.mapTo(HashSet()) { it.artist },
            recentTrackIds = library.recentTracks.take(8).mapTo(HashSet()) { it.id },
            libraryFallback = (library.likedTracks.take(48) + library.recentTracks.take(64))
                .distinctBy { it.id }
                .map { it.toQueueTrack("library_fallback") }
        )
    }

    /**
     * Wires the default `:yonsound-queue` engine:
     * 1. [MetrolistAutomixProvider] backed by [YonsoundNextFeed] (primary, priority 100)
     * 2. [ListenBrainzProvider] backed by [MusicSourceProvider.searchTracks] (discovery, priority 50)
     * 3. Fallback [MusicSourceProvider.getRadioTracks] provider (priority 10) for graceful resilience
     * 4. [NavidromeTasteReranker] local post-ranking layer
     */
    fun createQueueEngine(
        sourceProvider: MusicSourceProvider,
        sessionProvider: () -> YonsoundSession? = { null },
        onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
        nextClient: YonsoundNextFeed = YonsoundNextFeed(
            sessionProvider = sessionProvider,
            onResponseCookies = onResponseCookies
        )
    ): QueueRecommendationEngine {
        val resilientGateway = object : MetrolistNextGateway {
            override suspend fun fetchNext(
                videoId: String?,
                playlistId: String?,
                continuation: String?,
                params: String?,
                tunerSetting: String?
            ): NextPanelResponse {
                val primary = try {
                    nextClient.fetchNext(videoId, playlistId, continuation, params, tunerSetting)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    NextPanelResponse()
                }
                if (primary.tracks.isNotEmpty() || !primary.automixPlaylistId.isNullOrBlank() || videoId.isNullOrBlank()) {
                    return primary
                }
                // Only fall back to sourceProvider.getRadioTracks when primary InnerTube `next` yields nothing
                val fallbackTracks = try {
                    sourceProvider.getRadioTracks(videoId, limit = 24)
                        .map { it.toQueueTrack("source_radio_fallback") }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                return primary.copy(tracks = fallbackTracks)
            }
        }

        val metrolistProvider = MetrolistAutomixProvider(resilientGateway)

        val listenBrainzProvider = ListenBrainzProvider(
            trackResolver = { query, limit ->
                sourceProvider.searchTracks(query, limit).map {
                    it.toQueueTrack(ListenBrainzProvider.PROVIDER_ID)
                }
            }
        )

        return DefaultQueueRecommendationEngine(
            providers = listOf(metrolistProvider, listenBrainzProvider),
            reranker = NavidromeTasteReranker()
        )
    }
}
