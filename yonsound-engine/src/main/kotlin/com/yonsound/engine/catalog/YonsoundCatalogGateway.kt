package com.yonsound.engine.catalog

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.cipher.YonsoundPlayerCipher
import com.yonsound.engine.core.PlayerScriptException
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.core.StreamSignInRequiredException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.network.IdentityRotator
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.radio.RadioFilter
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.streaming.StreamSourceChain
import com.yonsound.engine.streaming.YonsoundStreamCache
import com.yonsound.engine.streaming.YonsoundStreamCoordinator
import com.yonsound.engine.streaming.YonsoundStreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * Gerbang katalog & media milik YonSound.
 *
 * Operasi katalog (pencarian, artis, album, discover, radio, playlist publik) ditangani di sini,
 * sedangkan resolusi audio stream didelegasikan ke [YonsoundStreamCoordinator].
 */
internal class YonsoundCatalogGateway(
    private val identities: IdentityRotator = IdentityRotator(),
    private val cache: YonsoundStreamCache = YonsoundStreamCache(),
    private val allowsMimeType: (String) -> Boolean = { true },
    private val sessionProvider: () -> YonsoundSession? = { null },
    private val onAccountCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
    private val onAccountRejected: () -> Unit = {},
    private val streamResolver: YonsoundStreamResolver = YonsoundStreamResolver(
        cipher = YonsoundPlayerCipher.shared,
        visitorData = VisitorDataStore::get,
        identities = identities,
        onResponseCookies = onAccountCookies,
        onAuthRejected = onAccountRejected
    ),
    private val sourceChain: StreamSourceChain? = null,
    private val streamCoordinator: YonsoundStreamCoordinator = YonsoundStreamCoordinator(
        identities = identities,
        cache = cache,
        allowsMimeType = allowsMimeType,
        sessionProvider = sessionProvider,
        onAccountCookies = onAccountCookies,
        onAccountRejected = onAccountRejected,
        resolver = streamResolver,
        sourceChain = sourceChain
    ),
    private val catalogClient: YonsoundCatalogClient = YonsoundCatalogClient(onResponseCookies = onAccountCookies),
    private val smartFeed: YonsoundSmartFeed = YonsoundSmartFeed(onResponseCookies = onAccountCookies)
) : MusicSourceProvider {

    override fun ensureInitialized() = Unit

    private inline fun <T> searchAttempt(block: () -> T): Result<T> =
        runCatching(block).onFailure {
            if (it is CancellationException || it is StreamRateLimitedException ||
                it is StreamSignInRequiredException ||
                (it is YonsoundHttpException && it.code in setOf(401, 403, 429))
            ) throw it
        }

    override suspend fun searchTracks(query: String, limit: Int): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || limit <= 0) return@withContext emptyList()

            val collected = LinkedHashMap<String, TrackItem>()
            searchAttempt { smartFeed.searchTracks(trimmed, YonsoundSmartFeed.SEARCH_SONGS, limit) }
                .getOrDefault(emptyList())
                .forEach { collected.putIfAbsent(it.id, it) }

            if (collected.size < minOf(limit, 14)) {
                searchAttempt {
                    smartFeed.searchTracks(trimmed, YonsoundSmartFeed.SEARCH_VIDEOS, limit - collected.size)
                }
                    .getOrDefault(emptyList())
                    .forEach { collected.putIfAbsent(it.id, it) }
            }

            if (collected.isNotEmpty()) return@withContext collected.values.take(limit)

            smartFeed.searchTracks(trimmed, null, limit)
        }

    override suspend fun searchArtists(query: String, limit: Int): List<ArtistItem> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || limit <= 0) return@withContext emptyList()
            smartFeed.searchArtists(trimmed, limit)
                .sortedByDescending { it.name.equals(trimmed, ignoreCase = true) }
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<AlbumItem> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || limit <= 0) return@withContext emptyList()
            val session = runCatching { sessionProvider() }.getOrNull()
            val primaryAlbums = searchAttempt {
                catalogClient.searchAlbums(trimmed, limit = limit, session = session)
            }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
            }.getOrDefault(emptyList())
            if (primaryAlbums.isNotEmpty()) return@withContext primaryAlbums.take(limit)

            smartFeed.searchAlbums(trimmed, limit)
        }

    override suspend fun getArtistTracks(artist: ArtistItem, limit: Int): List<TrackItem> =
        if (limit > 0) catalogClient.fetchArtistTracks(artist, limit) else emptyList()

    override suspend fun getArtistProfile(artist: ArtistItem, limit: Int): ArtistProfile =
        withContext(Dispatchers.IO) {
            val session = runCatching { sessionProvider() }.getOrNull()
            catalogClient.fetchArtistProfile(artist, trackLimit = limit.coerceAtLeast(1), session = session)
        }

    override suspend fun getDiscoverFeed(): DiscoverFeed =
        withContext(Dispatchers.IO) {
            val session = runCatching { sessionProvider() }.getOrNull()
            val raw = runCatching {
                catalogClient.fetchDiscoverFeed(session = session)
            }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
            }.getOrDefault(DiscoverFeed())

            val songs = RadioFilter.filterQuickPicks(raw.hotSongs)
                .ifEmpty { raw.hotSongs }
                .ifEmpty { runCatching { getHomeQuickPicks(20) }.getOrDefault(emptyList()) }
                .ifEmpty { runCatching { searchTracks("lagu trending pop indonesia hits", 20) }.getOrDefault(emptyList()) }
                .distinctBy { it.id }
                .take(20)

            val artists = raw.hotArtists
                .ifEmpty { runCatching { searchArtists("penyanyi populer indonesia", 12) }.getOrDefault(emptyList()) }
                .distinctBy { it.id }
                .take(14)

            val homeFallbackAlbums = if (raw.hotAlbums.size < 6 || raw.newReleases.isEmpty()) {
                runCatching { getHomeAlbums(12) }.getOrDefault(emptyList())
                    .ifEmpty { runCatching { searchAlbums("album pop populer terbaru", 10) }.getOrDefault(emptyList()) }
            } else emptyList()

            val newReleases = raw.newReleases
                .ifEmpty { homeFallbackAlbums.take(8) }
                .distinctBy { it.id }
                .take(12)

            val hotAlbums = (raw.hotAlbums + homeFallbackAlbums)
                .distinctBy { it.id }
                .filterNot { alb -> newReleases.any { it.id == alb.id } && raw.hotAlbums.isNotEmpty() }
                .ifEmpty { homeFallbackAlbums }
                .take(12)

            val hotMixes = buildList {
                if (songs.size >= 4) {
                    add(
                        SmartMix(
                            id = "hot_top_charts",
                            title = "Lagi Ramai",
                            subtitle = "Trending & banyak diputar",
                            mood = RadioMood.UPBEAT,
                            tracks = songs.take(12),
                            coverUrls = songs.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                        )
                    )
                }
                val secondSlice = songs.drop(6).take(12)
                if (secondSlice.size >= 4) {
                    add(
                        SmartMix(
                            id = "hot_hits_harian",
                            title = "Hits Pilihan",
                            subtitle = "Deretan lagu populer hari ini",
                            mood = RadioMood.MATCH,
                            tracks = secondSlice,
                            coverUrls = secondSlice.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                        )
                    )
                }
                val discoverySlice = songs.asReversed().take(12)
                if (discoverySlice.size >= 4) {
                    add(
                        SmartMix(
                            id = "hot_penemuan",
                            title = "Segar & Viral",
                            subtitle = "Temuan baru di luar rutinitas",
                            mood = RadioMood.DISCOVERY,
                            tracks = discoverySlice,
                            coverUrls = discoverySlice.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                        )
                    )
                }
            }

            DiscoverFeed(
                hotArtists = artists,
                hotSongs = songs,
                newReleases = newReleases,
                hotAlbums = hotAlbums,
                hotMixes = hotMixes
            )
        }

    override suspend fun getAlbumTracks(album: AlbumItem, limit: Int): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (limit <= 0) return@withContext emptyList()
            var lastError: Exception? = null

            fun enrichAlbumTracks(raw: List<TrackItem>): List<TrackItem> =
                raw.map {
                    it.copy(
                        artist = if (it.artist.isBlank() || it.artist == "YouTube Music") album.artist else it.artist,
                        album = it.album ?: album.title,
                        thumbnailUrl = it.thumbnailUrl ?: album.thumbnailUrl,
                        isOfficialUpload = true
                    )
                }.take(limit)

            val session = runCatching { sessionProvider() }.getOrNull()
            val primaryTracks = try {
                catalogClient.fetchAlbumTracks(album, limit = limit, session = session)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, "WEB_REMIX")
                emptyList()
            }
            if (primaryTracks.isNotEmpty()) return@withContext primaryTracks

            if (album.id.startsWith("OLAK5uy_") || album.id.startsWith("PL")) {
                val directTracks = try {
                    fetchPublicPlaylist(album.id, limit).second
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    lastError = error
                    YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, "WEB_REMIX")
                    emptyList()
                }
                if (directTracks.isNotEmpty()) return@withContext enrichAlbumTracks(directTracks)
            }

            suspend fun attempt(block: suspend () -> List<TrackItem>): List<TrackItem> =
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    lastError = error
                    YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, "WEB_REMIX")
                    emptyList()
                }

            suspend fun viaAlbumPlaylist(albumId: String): List<TrackItem> = attempt {
                val listId = smartFeed.fetchAlbumPlaylistId(albumId)
                if (listId == null) emptyList()
                else enrichAlbumTracks(smartFeed.fetchPlaylist(listId, limit).second)
            }

            if (album.id.startsWith("MPREb_")) {
                val own = viaAlbumPlaylist(album.id)
                if (own.isNotEmpty()) return@withContext own
            }

            val artistPart = album.artist
                .takeUnless { it.equals("YouTube Music", ignoreCase = true) }
                .orEmpty()
                .trim()
            val searchQuery = "${album.title.trim()} $artistPart".trim()
            if (searchQuery.isNotBlank()) {
                fun normalizeKey(value: String): String =
                    value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

                val targetTitle = normalizeKey(album.title)
                val targetArtist = normalizeKey(artistPart)

                var matchedId: String? = null
                attempt {
                    matchedId = smartFeed.searchAlbums(searchQuery, ALBUM_MATCH_CANDIDATES)
                        .map { candidate ->
                            val candTitle = normalizeKey(candidate.title)
                            val candArtist = normalizeKey(candidate.artist)
                            var score = 0
                            if (targetTitle.isNotEmpty() && candTitle == targetTitle) {
                                score += 100
                            } else if (targetTitle.length >= 2 && candTitle.isNotEmpty() &&
                                (candTitle.contains(targetTitle) || targetTitle.contains(candTitle))
                            ) {
                                score += 50
                            }
                            if (targetArtist.length >= 2 && candArtist.isNotEmpty() &&
                                (candArtist.contains(targetArtist) || targetArtist.contains(candArtist))
                            ) {
                                score += 30
                            }
                            candidate.id to score
                        }
                        .filter { it.second >= 50 }
                        .maxByOrNull { it.second }
                        ?.first
                    emptyList()
                }

                matchedId?.let { id ->
                    val viaPlaylist = if (id != album.id) viaAlbumPlaylist(id) else emptyList()
                    if (viaPlaylist.isNotEmpty()) return@withContext viaPlaylist
                    val viaBrowse = attempt {
                        enrichAlbumTracks(
                            catalogClient.fetchAlbumTracks(
                                album = album.copy(id = id),
                                limit = limit,
                                session = null,
                                gl = "US",
                                hl = "en"
                            )
                        )
                    }
                    if (viaBrowse.isNotEmpty()) return@withContext viaBrowse
                }
            }

            lastError?.let { throw it }
            emptyList()
        }

    override suspend fun getRadioTracks(trackId: String, limit: Int): List<TrackItem> =
        getRadioTracks(trackId, limit, RadioMood.MATCH)

    override suspend fun getRadioTracks(
        trackId: String,
        limit: Int,
        mood: RadioMood
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val videoId = extractVideoId(trackId) ?: return@withContext emptyList()
        val session = runCatching { sessionProvider() }.getOrNull()
        val prefixes = when (mood) {
            RadioMood.CHILL -> listOf("RDATmXv", "RDAMVM", "RD")
            RadioMood.UPBEAT -> listOf("RDATmYv", "RDAMVM", "RD")
            RadioMood.DISCOVERY -> listOf("RDATiXv", "RDAMVM", "RD")
            RadioMood.TASTE_MIX -> listOf("RDATpYv", "RDAMVM", "RD")
            RadioMood.MATCH -> listOf("RDAMVM", "RD")
        }
        val radioTracks = runCatching {
            catalogClient.fetchRadioTracks(videoId, session = session, limit = limit, playlistPrefixes = prefixes)
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
        }.getOrDefault(emptyList())
        if (radioTracks.isNotEmpty()) return@withContext radioTracks
        getRelatedTracks(videoId, limit)
    }

    override suspend fun getHomeQuickPicks(limit: Int): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (limit <= 0) return@withContext emptyList()
            val session = runCatching { sessionProvider() }.getOrNull()
            runCatching {
                catalogClient.fetchHomeQuickPicks(session = session, limit = limit)
            }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
            }.getOrDefault(emptyList())
        }

    override suspend fun getHomeAlbums(limit: Int): List<AlbumItem> =
        withContext(Dispatchers.IO) {
            if (limit <= 0) return@withContext emptyList()
            val session = runCatching { sessionProvider() }.getOrNull()
            runCatching {
                catalogClient.fetchHomeAlbums(session = session, limit = limit)
            }.onFailure {
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "WEB_REMIX")
            }.getOrDefault(emptyList())
        }

    override suspend fun getRelatedTracks(trackId: String, limit: Int): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (limit <= 0) return@withContext emptyList()
            val videoId = requireNotNull(extractVideoId(trackId)) { "Invalid video ID" }
            smartFeed.fetchRelatedTracks(videoId, limit)
        }

    override suspend fun fetchPublicPlaylist(urlOrId: String, limit: Int): Pair<String, List<TrackItem>> =
        withContext(Dispatchers.IO) {
            val listId = requireNotNull(
                normalizePlaylistUrl(urlOrId).toHttpUrlOrNull()?.queryParameter("list")?.removePrefix("VL")
            ) { "URL atau ID playlist tidak valid" }
            smartFeed.fetchPlaylist(listId, limit)
        }

    override suspend fun resolveStream(trackId: String, quality: AudioQuality): ResolvedStream =
        streamCoordinator.resolveStream(trackId, quality)

    override fun retainStreamPrefetches(trackIds: Set<String>) =
        streamCoordinator.retainPrefetches(trackIds)

    override fun prefetchStream(trackId: String, quality: AudioQuality) =
        streamCoordinator.prefetchStream(trackId, quality)

    override fun invalidateStream(quality: AudioQuality, expired: ResolvedStream) =
        invalidate(quality, expired)

    override fun invalidateTrackStream(trackId: String) =
        streamCoordinator.invalidateTrack(trackId)

    override fun streamSourceHealth(): List<StreamSourceHealth> =
        sourceChain?.healthSnapshot().orEmpty()

    internal fun invalidate(quality: AudioQuality, expired: ResolvedStream) =
        streamCoordinator.invalidate(quality, expired)

    internal fun clearFailedClients() =
        streamCoordinator.clearFailedClients()

    companion object {
        private const val ALBUM_MATCH_CANDIDATES = 20

        internal fun streamExpiryMs(expireSeconds: String?, nowMs: Long): Long =
            YonsoundStreamCoordinator.streamExpiryMs(expireSeconds, nowMs)

        internal fun watchUrl(trackId: String): String =
            YonsoundStreamCoordinator.watchUrl(trackId)

        internal fun extractVideoId(value: String?): String? =
            YonsoundStreamCoordinator.extractVideoId(value)

        internal fun normalizePlaylistUrl(urlOrId: String): String {
            val clean = urlOrId.trim()
            val parsed = clean.toHttpUrlOrNull()
            if (parsed != null) {
                val listId = parsed.queryParameter("list")
                if (!listId.isNullOrBlank()) {
                    return "https://music.youtube.com/playlist?list=$listId"
                }
                return clean
            }
            val listId = clean.removePrefix("VL")
            require(listId.matches(Regex("[A-Za-z0-9_-]{8,64}"))) { "URL atau ID playlist tidak valid" }
            return "https://music.youtube.com/playlist?list=$listId"
        }
    }
}

internal fun catalogMessage(error: Throwable, fallback: String): String {
    val causes = generateSequence(error) { it.cause }.take(12)
    return causes.firstNotNullOfOrNull {
        when (it) {
            is StreamSignInRequiredException ->
                "Layanan meminta verifikasi. Coba ganti jaringan (Wi-Fi/Data) atau buka Pengaturan → Streaming."
            is StreamRateLimitedException ->
                "Jaringan sedang dibatasi sementara. Coba ganti Wi-Fi/Data atau cek Pengaturan → Streaming."
            is PlayerScriptException ->
                "Versi pemutar belum cocok. Coba lagi nanti atau periksa pembaruan YonSound."
            is StreamUnavailableException ->
                "Lagu ini tidak tersedia dari sumber streaming saat ini."
            is java.net.UnknownHostException, is java.net.SocketTimeoutException,
            is java.net.ConnectException -> "Koneksi bermasalah. Periksa jaringan lalu coba lagi."
            else -> null
        }
    } ?: fallback
}
