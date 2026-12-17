package com.yonsound.queue

/**
 * Pure-JVM representation of an audio track inside the `:yonsound-queue` recommendation module.
 * Decoupled from Android Media3 and streaming-engine internals so it runs identically on Android
 * and Windows Desktop.
 */
data class QueueTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val isExplicit: Boolean = false,
    val isOfficialUpload: Boolean = false,
    val localUri: String? = null,
    val audioFormat: String? = null,
    val sourceProvider: String = "unknown"
)

/**
 * Native mood / tuner filter chip exposed by YouTube Music `chipCloudRenderer` (Metrolist pattern).
 */
data class QueueMoodOption(
    val id: String,
    val label: String,
    val params: String? = null,
    val isSelected: Boolean = false,
    val playlistId: String? = null
)

/**
 * High-level radio mood modes supported across YonSound's UI and recommendation providers.
 */
enum class QueueMoodMode {
    MATCH,
    CHILL,
    UPBEAT,
    TASTE_MIX,
    DISCOVERY
}

/**
 * User interaction feedback events captured during playback.
 */
enum class QueueFeedbackEvent {
    SKIPPED_FAST,
    DISMISSED,
    COMPLETED,
    LIKED
}

/**
 * Historical or live listening signal used by local taste reranking and time-of-day profiling.
 */
data class ListeningSignal(
    val trackId: String,
    val artist: String,
    val listenedMs: Long,
    val durationMs: Long = 0L,
    val timestampMs: Long = 0L
)

/**
 * 100% local user taste profile inspired by Navidrome/Feishin smart rules & affinity signals.
 */
data class UserTasteProfile(
    val likedTrackIds: Set<String> = emptySet(),
    val likedArtists: Set<String> = emptySet(),
    val playCounts: Map<String, Int> = emptyMap(),
    val playlistCoOccurrencePairs: Map<String, Set<String>> = emptyMap(),
    val listeningSignals: List<ListeningSignal> = emptyList(),
    val skippedTrackIds: Set<String> = emptySet(),
    val skippedArtistPenalties: Map<String, Int> = emptyMap(),
    val dismissedTrackIds: Set<String> = emptySet(),
    val currentHourOfDay: Int = 12,
    val likedTrackArtists: Set<String> = emptySet(),
    val recentTrackIds: Set<String> = emptySet(),
    /** Already-known music, used locally only if all online sources are exhausted. */
    val libraryFallback: List<QueueTrack> = emptyList()
)

/**
 * Snapshot of playback, session, mood, continuation, and taste state passed to queue providers
 * and the recommendation engine.
 */
data class QueueContext(
    val seedTrack: QueueTrack,
    val currentTrack: QueueTrack = seedTrack,
    val sessionHistory: List<QueueTrack> = emptyList(),
    val currentQueue: List<QueueTrack> = emptyList(),
    val activeMoodMode: QueueMoodMode = QueueMoodMode.MATCH,
    val activeMoodChip: QueueMoodOption? = null,
    val continuationToken: String? = null,
    val automixPlaylistId: String? = null,
    val tasteProfile: UserTasteProfile = UserTasteProfile(),
    val desiredCount: Int = 8,
    val playlistContextTracks: List<QueueTrack> = emptyList(),
    /** Continuation hint so providers do not need a copy of the private playback timeline. */
    val hasPlaybackTrail: Boolean = false
)

internal fun QueueTrack.providerAnchor(): QueueTrack = copy(localUri = null, thumbnailUrl = null)

/** Only the anchors, previous opt-outs and continuation hints are needed by catalog sources. */
internal fun QueueContext.forProvider(): QueueContext = copy(
    seedTrack = seedTrack.providerAnchor(),
    currentTrack = currentTrack.providerAnchor(),
    sessionHistory = emptyList(),
    currentQueue = emptyList(),
    playlistContextTracks = emptyList(),
    hasPlaybackTrail = hasPlaybackTrail || sessionHistory.size > 1 || currentQueue.size > 1,
    tasteProfile = UserTasteProfile(
        skippedTrackIds = tasteProfile.skippedTrackIds,
        skippedArtistPenalties = tasteProfile.skippedArtistPenalties,
        dismissedTrackIds = tasteProfile.dismissedTrackIds
    )
)

/**
 * Output batch from a [QueueProvider] or [QueueRecommendationEngine].
 */
data class QueueBatch(
    val tracks: List<QueueTrack> = emptyList(),
    val continuationToken: String? = null,
    val automixPlaylistId: String? = null,
    val availableMoodChips: List<QueueMoodOption> = emptyList()
)

/**
 * Pluggable candidate source (Music Assistant pattern).
 * Providers with higher [priority] are queried first and treated as primary sources.
 */
interface QueueProvider {
    val id: String
    val priority: Int
    fun supports(context: QueueContext): Boolean
    suspend fun fetch(context: QueueContext): QueueBatch
}

/**
 * Top-level recommendation engine contract used by playback controllers.
 */
interface QueueRecommendationEngine {
    suspend fun nextBatch(context: QueueContext): QueueBatch
    fun recordSkip(track: QueueTrack, listenedMs: Long)
    fun recordDismiss(track: QueueTrack)
    fun undoDismiss(trackId: String) = Unit
    fun recordCompletion(track: QueueTrack, listenedMs: Long, durationMs: Long)
    fun resetSession()
    /** A normal listen must end a streak, without fabricating a skip or a completion. */
    fun breakSkipStreak() = Unit

    /**
     * Returns true once after consecutive fast skips cross the live skip adaptation threshold,
     * signaling the playback layer to trim remaining autoplay tracks and shift away from the cluster.
     */
    fun consumeSkipRefreshSignal(): Boolean = false

    /**
     * Non-destructive peek at whether live skip adaptation is pending.
     */
    fun isSkipRefreshPending(): Boolean = false
}
