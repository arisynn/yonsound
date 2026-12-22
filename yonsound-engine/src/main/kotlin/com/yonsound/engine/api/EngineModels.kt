package com.yonsound.engine.api

import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale

/**
 * Represents a playable audio track resolved from YouTube Music.
 */
data class TrackItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long,
    val thumbnailUrl: String? = null,
    val isExplicit: Boolean = false,
    val isOfficialUpload: Boolean = false,
    val localUri: String? = null,
    val audioFormat: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null
) {
    val isLocal: Boolean get() = !localUri.isNullOrBlank()
}

data class ArtistItem(
    val id: String,
    val name: String,
    val thumbnailUrl: String? = null
)

data class AlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val year: String? = null,
    val thumbnailUrl: String? = null,
    val type: String? = null
)

/**
 * Full artist discography & profile metadata parsed from YouTube Music artist browse page.
 */
data class ArtistProfile(
    val artist: ArtistItem,
    val bannerUrl: String? = null,
    val monthlyListeners: String? = null,
    val latestRelease: AlbumItem? = null,
    val popularTracks: List<TrackItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val singlesAndEps: List<AlbumItem> = emptyList()
)

data class MoodGenreChip(
    val title: String,
    val params: String? = null,
    val query: String? = null
)

enum class ChartCategory { GLOBAL, COUNTRY, GENRE, TRENDING }

enum class ChartSource(val displayName: String) {
    YOUTUBE_MUSIC("YouTube Music"),
    APPLE_MUSIC("Apple Music"),
    DEEZER("Deezer")
}

/**
 * Metadata descriptor for an entry in the official multi-category charts catalog.
 */
data class ChartCatalogEntry(
    val id: String,
    val category: ChartCategory,
    val source: ChartSource,
    val title: String,
    val shortLabel: String,
    val subtitle: String = "",
    val regionCode: String = "ZZ",
    val deezerGenreId: Int? = null
)

/**
 * Regional, Global, Genre, or Trending music chart playlist for Discover & Charts.
 */
data class ChartPlaylist(
    val id: String,
    val regionCode: String,
    val title: String,
    val subtitle: String = "",
    val tracks: List<TrackItem> = emptyList(),
    val category: ChartCategory = ChartCategory.GLOBAL,
    val source: ChartSource = ChartSource.YOUTUBE_MUSIC
)

/**
 * Hot / Trending discovery feed for the standalone Search tab when query is empty.
 */
data class DiscoverFeed(
    val hotArtists: List<ArtistItem> = emptyList(),
    val hotSongs: List<TrackItem> = emptyList(),
    val newReleases: List<AlbumItem> = emptyList(),
    val hotAlbums: List<AlbumItem> = emptyList(),
    val hotMixes: List<SmartMix> = emptyList(),
    val moodsAndGenres: List<MoodGenreChip> = emptyList(),
    val globalCharts: List<ChartPlaylist> = emptyList(),
    val preferredRegions: List<String> = emptyList()
)

enum class TopResultType { SONG, ARTIST, ALBUM }

data class SearchTopResult(
    val type: TopResultType,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String? = null,
    val track: TrackItem? = null,
    val artist: ArtistItem? = null,
    val album: AlbumItem? = null
)

data class QueueMoodChip(
    val id: String,
    val label: String,
    val params: String? = null,
    val isSelected: Boolean = false,
    val playlistId: String? = null
)

data class LocalFolderEntry(
    val treeUri: String,
    val displayName: String,
    val trackCount: Int = 0
)

data class LocalAudioState(
    val enabled: Boolean = false,
    val folders: List<LocalFolderEntry> = emptyList(),
    val tracks: List<TrackItem> = emptyList(),
    val isScanning: Boolean = false,
    val lastScannedAtEpochMs: Long? = null
)

data class PlaylistImportReport(
    val playlist: PlaylistItem,
    val totalEntries: Int,
    val matchedLocal: Int,
    val matchedStreaming: Int,
    val skippedCount: Int
)

data class LibraryRestoreReport(
    val addedPlaylists: Int,
    val addedLikedTracks: Int,
    val addedLikedArtists: Int,
    val addedSavedAlbums: Int,
    val addedFolders: Int = 0
)

/**
 * Type of library collection item referenced inside a [LibraryFolder].
 */
enum class FolderEntryType { PLAYLIST, ALBUM, ARTIST }

/**
 * Lightweight reference to a playlist, album, or artist grouped inside a [LibraryFolder].
 */
data class FolderEntryRef(
    val type: FolderEntryType,
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String = ""
)

/**
 * User-created folder in the Library tab that groups mixed playlists, albums, and artists
 * for organized browsing and sequential/shuffled playback.
 */
data class LibraryFolder(
    val id: String,
    val name: String,
    val items: List<FolderEntryRef> = emptyList(),
    val isPinned: Boolean = false,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

enum class OfflineDownloadStatus { QUEUED, DOWNLOADING, COMPLETED, FAILED }

data class OfflineDownloadEntry(
    val track: TrackItem,
    val status: OfflineDownloadStatus,
    val progress: Float = 0f,
    val filePath: String = "",
    val sizeBytes: Long = 0L,
    val mimeType: String = "",
    val bitrateKbps: Int? = null,
    val quality: AudioQuality = AudioQuality.MEDIUM,
    val downloadedAtEpochMs: Long = 0L,
    val errorMessage: String? = null
)

data class OfflineDownloadState(
    val entries: List<OfflineDownloadEntry> = emptyList(),
    val wifiOnly: Boolean = true,
    val downloadQuality: AudioQuality = AudioQuality.MEDIUM,
    val totalSizeBytes: Long = 0L
)

/**
 * Descriptor for a Server Adaptive Bitrate (SABR) audio-only stream fallback.
 * Pure-JVM model so `desktop/` compiles without depending on Media3 or Android.
 */
data class SabrStreamDescriptor(
    val trackId: String,
    val serverAbrStreamingUrl: String,
    val ustreamerConfigBase64: String,
    val sourceClient: String,
    val preferredItag: Int? = null,
    val mimeType: String = "audio/mp4",
    val bitrateKbps: Int = 128,
    val durationMs: Long = 0L,
    val requestHeaders: Map<String, String> = emptyMap(),
    val identityId: String? = null
)

/**
 * Proof-of-Origin (PO) token pair supplied by an optional [PoTokenProvider].
 */
data class PoTokenResult(
    val playerPoToken: String? = null,
    val gvsPoToken: String? = null,
    val expiresAtEpochMs: Long = 0L
)

/**
 * Optional provider supplying Proof-of-Origin tokens when direct & anonymous SABR streams
 * require verification. Defaults to [NoOpPoTokenProvider] (never fetches tokens automatically).
 */
interface PoTokenProvider {
    suspend fun getToken(videoId: String, visitorData: String?): PoTokenResult?
    fun invalidate() = Unit
}

object NoOpPoTokenProvider : PoTokenProvider {
    override suspend fun getToken(videoId: String, visitorData: String?): PoTokenResult? = null
}

/**
 * Resolved direct audio stream descriptor with expiration metadata.
 */
data class ResolvedStream(
    val trackId: String,
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val expiresAtEpochMs: Long,
    val sourceClient: String = "YONSOUND",
    val requestHeaders: Map<String, String> = emptyMap(),
    /** Identitas sesi (visitor ID + proxy) yang me-resolve stream ini; null = koneksi langsung. */
    val identityId: String? = null,
    /** Non-null when this resolved stream uses the SABR audio-only backup protocol. */
    val sabrDescriptor: SabrStreamDescriptor? = null
)

enum class RepeatMode { OFF, ONE, ALL }

enum class PlaybackStatus { IDLE, BUFFERING, READY, PLAYING, PAUSED, ENDED, ERROR }

enum class AudioQuality(val targetBitrateKbps: Int) {
    LOW(64),
    MEDIUM(128),
    HIGH(192),
    BEST(320)
}

enum class RadioMood(val label: String) {
    MATCH("Seirama"),
    CHILL("Santai"),
    UPBEAT("Energi"),
    TASTE_MIX("Mix Selera"),
    DISCOVERY("Penemuan")
}

enum class PlaylistSource {
    LOCAL,
    YOUTUBE_MUSIC,
    IMPORTED
}

/**
 * Represents a user playlist (local, imported from public URL, or synced from YouTube Music).
 */
data class PlaylistItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val thumbnailUrl: String? = null,
    val tracks: List<TrackItem> = emptyList(),
    val source: PlaylistSource = PlaylistSource.LOCAL,
    val remoteId: String? = null,
    val updatedAtEpochMs: Long = 0L,
    val isPinned: Boolean = false
)

/**
 * Curated smart mix card for the Explore screen.
 */
data class SmartMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val mood: RadioMood,
    val tracks: List<TrackItem>,
    val coverUrls: List<String> = emptyList()
)

/**
 * Home / Explore recommendation bundle combining personalized mixes, diverse tracks, and featured albums.
 */
data class HomeRecommendations(
    val mixes: List<SmartMix> = emptyList(),
    val forYouTracks: List<TrackItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val isPersonalized: Boolean = false,
    val favoriteArtistReleases: List<AlbumItem> = emptyList()
)

/**
 * Current YouTube Music WebView authentication & sync state.
 */
data class AuthState(
    val isSignedIn: Boolean = false,
    val accountName: String? = null,
    val accountEmail: String? = null,
    val accountPhotoUrl: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncedAtEpochMs: Long? = null,
    val lastError: String? = null,
    /** Sesi akun ditolak server (kedaluwarsa). UI menampilkan tombol masuk ulang. */
    val isSessionExpired: Boolean = false
)

/**
 * Reactive library snapshot containing playlists, liked tracks, recently played tracks,
 * and local play frequency counts for personalized mixes.
 */
data class LibraryState(
    val playlists: List<PlaylistItem> = emptyList(),
    val likedTracks: List<TrackItem> = emptyList(),
    val recentTracks: List<TrackItem> = emptyList(),
    val playCounts: Map<String, Int> = emptyMap(),
    val likedArtists: List<ArtistItem> = emptyList(),
    val savedAlbums: List<AlbumItem> = emptyList(),
    val folders: List<LibraryFolder> = emptyList()
)

data class ListeningEvent(
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val listenedMs: Long,
    val timestampMs: Long,
    val trackDurationMs: Long = 0L
)

enum class RewindPeriod(val label: String, val subtitle: String) {
    THIS_WEEK("Minggu Ini", "Jejak musikmu minggu ini"),
    THIS_MONTH("Bulan Ini", "Jejak musikmu bulan ini"),
    THIS_YEAR("Tahun Ini", "Perjalanan musikmu tahun ini"),
    ALL_TIME("Semua Waktu", "Seluruh rekaman musikmu")
}

enum class ListeningTimeSlot(
    val label: String,
    val badge: String,
    val tagline: String
) {
    MORNING("Pagi", "Teman Pagi", "Sering menemani awal harimu"),
    AFTERNOON("Siang", "Pengisi Siang", "Setia menemani aktivitas siangmu"),
    EVENING("Sore", "Penikmat Senja", "Ritme favorit menjelang malam"),
    NIGHT("Malam", "Penikmat Musik Malam", "Lagu-lagu pilihan larut malam")
}

data class RewindTrackStat(
    val track: TrackItem,
    val playCount: Int,
    val totalListenedMs: Long
)

data class RewindArtistStat(
    val artist: String,
    val playCount: Int,
    val totalListenedMs: Long,
    val thumbnailUrl: String? = null
)

data class RewindSummary(
    val period: RewindPeriod,
    val totalListenedMs: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<RewindTrackStat> = emptyList(),
    val topArtists: List<RewindArtistStat> = emptyList(),
    val favoriteTimeSlot: ListeningTimeSlot = ListeningTimeSlot.NIGHT,
    val timeSlotCounts: Map<ListeningTimeSlot, Int> = emptyMap()
) {
    val isEmpty: Boolean get() = totalPlays == 0
}

/** Request profiles owned by the engine. Each profile keeps its own defaults. */
enum class YouTubeClient {
    VISIONOS,
    IOS_PRODUCER,
    TV_SAMSUNG,
    ANDROID_VR,
    ANDROID_KIDS,
    IOS_KIDS,
    IOS,
    WEB_EMBEDDED,
    MWEB,
    TV_AUTH,
    WEB_REMIX_AUTH,
    WEB_REMIX,
    WEB,
    TV_ANON
}

data class YouTubeClientOverride(
    val clientVersion: String? = null,
    val userAgent: String? = null,
    val enabled: Boolean = true
) {
    init {
        require(clientVersion == null || clientVersion.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}"))) {
            "Invalid clientVersion"
        }
        require(userAgent == null ||
            (userAgent.isNotBlank() && userAgent.length <= 512 &&
                userAgent.trim() == userAgent && userAgent.all { it in ' '..'~' })
        ) { "Invalid userAgent" }
    }
}

/**
 * Snapshot konfigurasi profil klien & kill-switch sumber milik YonSound.
 * Field yang tidak diisi tetap memakai nilai bawaan aman.
 */
class YouTubeClientConfig(
    overrides: Map<YouTubeClient, YouTubeClientOverride> = emptyMap(),
    val primarySourceEnabled: Boolean = true,
    val secondarySourceUrls: List<String> = emptyList(),
    val rotationEnabled: Boolean = true,
    val enableSabrFallback: Boolean = false
) {
    private val overrides = overrides.toMap()

    operator fun get(client: YouTubeClient): YouTubeClientOverride? = overrides[client]

    fun isClientEnabled(client: YouTubeClient): Boolean = overrides[client]?.enabled != false

    val disabledClients: Set<YouTubeClient>
        get() = overrides.entries.filterNot { it.value.enabled }.mapTo(LinkedHashSet()) { it.key }

    companion object {
        private val META_KEYS = setOf(
            "primarySourceEnabled",
            "disabledClients",
            "secondarySourceUrls",
            "rotationEnabled",
            "enableSabrFallback"
        )

        /** Parses a JSON object keyed by [YouTubeClient] names plus optional control flags. Invalid input is rejected as a whole. */
        fun fromJson(json: String): YouTubeClientConfig {
            val tokens = JSONTokener(json)
            val root = tokens.nextValue() as? JSONObject
                ?: throw IllegalArgumentException("YouTube client configuration must be an object")
            require(tokens.nextClean() == '\u0000') { "Unexpected content after YouTube client configuration" }

            var primarySourceEnabled = true
            var rotationEnabled = true
            var enableSabrFallback = false
            val secondaryUrls = mutableListOf<String>()
            val disabledFromList = mutableSetOf<YouTubeClient>()
            val parsedOverrides = LinkedHashMap<YouTubeClient, YouTubeClientOverride>()

            for (key in root.keys()) {
                when (key) {
                    "primarySourceEnabled" -> {
                        primarySourceEnabled = (root.get(key) as? Boolean)
                            ?: throw IllegalArgumentException("primarySourceEnabled must be a boolean")
                    }
                    "rotationEnabled" -> {
                        rotationEnabled = (root.get(key) as? Boolean)
                            ?: throw IllegalArgumentException("rotationEnabled must be a boolean")
                    }
                    "enableSabrFallback" -> {
                        enableSabrFallback = (root.get(key) as? Boolean)
                            ?: throw IllegalArgumentException("enableSabrFallback must be a boolean")
                    }
                    "disabledClients" -> {
                        val arr = root.get(key) as? org.json.JSONArray
                            ?: throw IllegalArgumentException("disabledClients must be an array")
                        for (i in 0 until arr.length()) {
                            val name = arr.get(i) as? String
                                ?: throw IllegalArgumentException("disabledClients entries must be strings")
                            disabledFromList += YouTubeClient.valueOf(name)
                        }
                    }
                    "secondarySourceUrls" -> {
                        val arr = root.get(key) as? org.json.JSONArray
                            ?: throw IllegalArgumentException("secondarySourceUrls must be an array")
                        for (i in 0 until arr.length()) {
                            val raw = (arr.get(i) as? String)?.trim()
                                ?: throw IllegalArgumentException("secondarySourceUrls entries must be strings")
                            require(raw.startsWith("https://") && raw.length <= 256 && raw.all { it in '!'..'~' }) {
                                "Invalid secondarySourceUrl"
                            }
                            secondaryUrls += raw.trimEnd('/')
                        }
                    }
                    else -> {
                        val client = YouTubeClient.valueOf(key)
                        val fields = root.getJSONObject(key)
                        require(fields.keys().asSequence().all {
                            it == "clientVersion" || it == "userAgent" || it == "enabled"
                        }) {
                            "Unknown field for $client"
                        }
                        parsedOverrides[client] = YouTubeClientOverride(
                            clientVersion = fields.optionalString("clientVersion"),
                            userAgent = fields.optionalString("userAgent"),
                            enabled = fields.optionalBoolean("enabled") ?: true
                        )
                    }
                }
            }

            for (disabled in disabledFromList) {
                val existing = parsedOverrides[disabled]
                parsedOverrides[disabled] = (existing ?: YouTubeClientOverride()).copy(enabled = false)
            }

            return YouTubeClientConfig(
                overrides = parsedOverrides,
                primarySourceEnabled = primarySourceEnabled,
                secondarySourceUrls = secondaryUrls.distinct(),
                rotationEnabled = rotationEnabled,
                enableSabrFallback = enableSabrFallback
            )
        }

        private fun JSONObject.optionalString(key: String): String? {
            if (!has(key)) return null
            return (get(key) as? String) ?: throw IllegalArgumentException("$key must be a string")
        }

        private fun JSONObject.optionalBoolean(key: String): Boolean? {
            if (!has(key)) return null
            return (get(key) as? Boolean) ?: throw IllegalArgumentException("$key must be a boolean")
        }
    }
}

/** Ringkasan kesehatan satu sumber stream (primer / sekunder / lokal). */
data class StreamSourceHealth(
    val sourceId: String,
    val enabled: Boolean,
    val circuitOpen: Boolean = false,
    val consecutiveFailures: Int = 0,
    val successCount: Long = 0L,
    val failureCount: Long = 0L
)

/** Metrik performa per klien atau jalur; bebas cookie, visitorData, dan ID akun. */
data class ClientMetricsSnapshot(
    val client: String,
    val successCount: Long = 0L,
    val failureCount: Long = 0L,
    val circuitSkipCount: Long = 0L,
    val failuresByReason: Map<DiagnosticReason, Long> = emptyMap(),
    val avgLatencyMs: Long = 0L,
    val p95LatencyMs: Long = 0L
)

/** Snapshot observabilitas lokal engine (Fase 4). */
data class EngineMetricsSnapshot(
    val clients: Map<String, ClientMetricsSnapshot> = emptyMap(),
    val escalationCount: Long = 0L,
    val parserDropCount: Long = 0L
)

enum class StreamRouteStatus { HEALTHY, RECOVERING, UNAVAILABLE }

data class StreamRouteOption(
    val clientId: String,
    val displayName: String,
    val status: StreamRouteStatus,
    val isActive: Boolean = false,
    val requiresAuth: Boolean = false,
    val isAuthAvailable: Boolean = true,
    val latencyMs: Long? = null,
    val detailHint: String? = null
)

data class AudioCacheStats(
    val audioCacheBytes: Long = 0L,
    val maxAudioCacheBytes: Long = DEFAULT_MAX_BYTES,
    val effectiveMaxAudioCacheBytes: Long = DEFAULT_MAX_BYTES,
    val httpCacheBytes: Long = 0L
) {
    companion object {
        const val DEFAULT_MAX_BYTES = 150L * 1024L * 1024L
    }
}

/**
 * Pure-Kotlin mapper turning internal stream source identifiers into branded YonSound labels.
 * Never exposes raw internal client names (such as VISIONOS, ANDROID_VR, or TVHTML5) to users.
 */
object YonsoundStreamLabels {
    fun displayName(rawClient: String?): String {
        val key = rawClient?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (key.isEmpty()) return "YonSound Stream"
        return when {
            key == "VISIONOS" -> "YonSound OS"
            key == "IOS_PRODUCER" -> "YonSound Studio"
            key == "TV_SAMSUNG" -> "YonSound TV"
            key == "TV_AUTH" -> "YonSound TV (Akun)"
            key == "WEB_REMIX_AUTH" -> "YonSound Music (Akun)"
            key == "ANDROID_KIDS" -> "YonSound Kids"
            key == "IOS_KIDS" -> "YonSound Kids iOS"
            key == "WEB_EMBEDDED" -> "YonSound Embed"
            key == "MWEB" -> "YonSound Mobile"
            key == "ANDROID_VR" -> "YonSound VR"
            key == "IOS" -> "YonSound iOS"
            key == "TV_ANON" -> "YonSound TV"
            key == "LOCAL" || key == "LOCAL_FALLBACK" -> "YonSound Lokal"
            key == "OFFLINE_DOWNLOAD" -> "YonSound Offline"
            key.startsWith("SABR") -> "YonSound SABR"
            key.startsWith("SECONDARY") -> "YonSound Cadangan"
            else -> "YonSound Stream"
        }
    }
}

/**
 * Sanitized diagnostic snapshot describing the latest playback failure for UI reporting.
 * Free of cookies, tokens, signed URLs, and personal identifiers.
 */
data class PlaybackDiagnosticInfo(
    val trackId: String?,
    val trackTitle: String?,
    val reason: String,
    val httpStatus: Int?,
    val attemptedClients: List<String>,
    val activeClientLabel: String?,
    val timestampEpochMs: Long
)
