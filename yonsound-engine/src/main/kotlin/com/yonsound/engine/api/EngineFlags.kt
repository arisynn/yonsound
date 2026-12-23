package com.yonsound.engine.api

/**
 * Source context from which the active playback queue originated.
 */
enum class PlaybackContextType {
    PLAYLIST,
    LIKED,
    ALBUM,
    ARTIST,
    MIX,
    CHART,
    SEARCH,
    RECENT,
    RADIO
}

/**
 * Reactive runtime flags exposed by [YonsoundEngine] for headless UI binding.
 */
data class EngineFlags(
    val isInitialized: Boolean = false,
    val isSearching: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isBackgroundServiceActive: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val preferredQuality: AudioQuality = AudioQuality.HIGH,
    val skipSilence: Boolean = false,
    val normalizeAudio: Boolean = false,
    val sleepTimerEndsAtEpochMs: Long? = null,
    val autoplayEnabled: Boolean = true,
    val radioMood: RadioMood = RadioMood.MATCH,
    val playbackSpeed: Float = 1.0f,
    val sleepAtEndOfTrack: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = EqPreset.FLAT.bandLevelsMb,
    val identityMode: IdentityMode = IdentityMode.ON_VERIFICATION,
    val identityStage: IdentityStage = IdentityStage.DEFAULT,
    val proxyPoolSize: Int = 0,
    val routeHealth: RouteHealth = RouteHealth(identityStage = identityStage, proxyPoolSize = proxyPoolSize),
    val isArtistQueue: Boolean = false,
    val isRadioRefreshing: Boolean = false,
    val preferredAudioDeviceId: Int? = null,
    val availableMoodChips: List<QueueMoodChip> = emptyList(),
    val activeMoodChipId: String? = null,
    val localMusicEnabled: Boolean = false,
    val activePlaybackIsLocal: Boolean = false,
    val activePlaybackFormat: String? = null,
    val playbackContextType: PlaybackContextType = PlaybackContextType.RADIO,
    val playbackContextTitle: String? = null,
    val isRadioContinuation: Boolean = false,
    val isPlaylistQueue: Boolean = false,
    val activePlaybackBitrateKbps: Int? = null,
    val activePlaybackSampleRateHz: Int? = null,
    /** True if preferredQuality follows the network rather than a saved manual override. */
    val automaticAudioQuality: Boolean = true,
    val radioRefillFailed: Boolean = false,
    /** Feature flag enabling anonymous SABR audio-only fallback when direct URLs fail. */
    val enableSabrFallback: Boolean = false,
    /** True when the device currently has no active internet connectivity. */
    val isOffline: Boolean = false
) {
    val isRadioActive: Boolean get() = autoplayEnabled
}

/** Account connectivity is based on the latest confirmed answer from the account server. */
enum class SessionHealth { SIGNED_OUT, UNCONFIRMED, VALID, EXPIRED }

data class RouteHealth(
    val identityStage: IdentityStage = IdentityStage.DEFAULT,
    val proxyPoolSize: Int = 0,
    val activeProxyLabel: String? = null,
    val session: SessionHealth = SessionHealth.SIGNED_OUT,
    val lastSessionCheckMs: Long? = null,
    /** Client behind the most recent stream successfully opened by the player. */
    val lastSuccessfulClient: String? = null,
    val lastStreamUsedProxy: Boolean? = null
)

enum class DiagnosticOperation {
    RESOLVE_AUDIO, OPEN_STREAM, ACCOUNT_PROBE, REFRESH_SESSION, CATALOG, LIBRARY_SYNC, LOCAL_LIBRARY,
    AUTOPLAY, PLAYER_COMMAND, CLIENT_CONFIG
}

enum class DiagnosticReason {
    HTTP_ERROR, VERIFICATION_REQUIRED, TIMEOUT, IO_ERROR, INVALID_RESPONSE, NO_PLAYABLE_AUDIO,
    COOKIES_UNCHANGED, COOKIES_REFRESHED, OFFLINE, OTHER
}

/** A redacted diagnostic. Client is a profile name, and status is an HTTP status when available. */
data class EngineDiagnostic(
    val operation: DiagnosticOperation,
    val reason: DiagnosticReason,
    val identityStage: IdentityStage,
    val client: String? = null,
    val httpStatus: Int? = null
)

enum class EqPreset(val label: String, val bandLevelsMb: List<Int>) {
    FLAT("Flat", listOf(0, 0, 0, 0, 0)),
    WARM_VINYL("Warm Vinyl", listOf(350, 200, 50, -100, -200)),
    BASS_BOOST("Bass Boost", listOf(550, 350, 0, 50, 150)),
    VOCAL("Vocal", listOf(-150, 100, 400, 350, 100)),
    CUSTOM("Kustom", listOf(0, 0, 0, 0, 0))
}

/**
 * Reactive playback snapshot synchronized with [androidx.media3.session.MediaController].
 */
data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val currentTrack: TrackItem? = null,
    val queue: List<TrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** Session-local row identities, aligned with queue. Never persisted or sent to providers. */
    val queueOccurrenceIds: List<String?> = emptyList()
)

/**
 * One-shot engine events for snackbars, diagnostics, or telemetry in the UI layer.
 */
sealed interface EngineEvent {
    data class Error(
        val code: String,
        val message: String,
        val recoverable: Boolean
    ) : EngineEvent

    data class TrackChanged(val track: TrackItem?) : EngineEvent

    data class StreamResolved(val trackId: String, val bitrateKbps: Int) : EngineEvent

    data class LibrarySynced(val playlistCount: Int) : EngineEvent

    /**
     * Jalur berubah karena YouTube meminta verifikasi (atau proxy kembali ke IP asli setelah masa
     * tahan). [proxyLabel] berisi "host:port" proxy yang dipakai, atau null bila IP asli.
     */
    data class IdentityRotated(
        val stage: IdentityStage,
        val proxyLabel: String?
    ) : EngineEvent

    /**
     * Emitted ONLY when all direct, rotation, SABR, proxy, account, and secondary backup stages
     * fail due to verification / PO-Token enforcement, requesting explicit user consent.
     */
    data class VerificationConsentRequired(
        val trackId: String?,
        val trackTitle: String?,
        val reason: String
    ) : EngineEvent
}
