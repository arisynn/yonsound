package com.yonsound.engine.catalog

import com.yonsound.queue.awaitCatalogResponse
import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.MoodGenreChip
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.core.YonsoundHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale

internal data class RichHomeFeed(
    val listenAgain: List<TrackItem> = emptyList(),
    val quickPicks: List<TrackItem> = emptyList(),
    val mixedForYou: List<SmartMix> = emptyList(),
    val albums: List<AlbumItem> = emptyList()
) {
    val isEmpty: Boolean
        get() = listenAgain.isEmpty() && quickPicks.isEmpty() && mixedForYou.isEmpty() && albums.isEmpty()
}

/**
 * Standalone InnerTube (`WEB_REMIX`) smart catalog & search feed client modeled on
 * `ytmusicapi`, `SimpMusic`, and `Metrolist`.
 *
 * Also serves catalog search and playlists for `YonsoundCatalogGateway`; separate from stream resolving.
 */
internal class YonsoundSmartFeed(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val visitorDataProvider: () -> String? = { VisitorDataStore.get() },
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> }
) {
    /**
     * Live search autocomplete via InnerTube `music/get_search_suggestions` (`WEB_REMIX`, ID/id).
     * Cadangan berlapis bila kosong/gagal: InnerTube anonim US/en, lalu nama artis dan judul
     * dari pencarian katalog. HTTP 429 menghentikan percobaan.
     */
    suspend fun fetchSearchSuggestions(
        query: String,
        session: YonsoundSession? = null,
        limit: Int = 8,
        gl: String = YonsoundCatalogClient.defaultGl(),
        hl: String = YonsoundCatalogClient.defaultHl()
    ): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return@withContext emptyList()

        val primary = requestSuggestions(trimmed, session, gl, hl) ?: return@withContext emptyList()
        if (primary.isNotEmpty()) return@withContext primary.take(limit)

        val global = requestSuggestions(trimmed, null, "US", "en") ?: return@withContext emptyList()
        if (global.isNotEmpty()) return@withContext global.take(limit)

        suggestionsFromCatalog(trimmed, limit)
    }

    /** null berarti dibatasi (429), jangan mencoba lagi. */
    private suspend fun requestSuggestions(
        query: String,
        session: YonsoundSession?,
        gl: String,
        hl: String
    ): List<String>? = try {
        val body = JSONObject().put("input", query)
        parseSearchSuggestions(postInnerTube("music/get_search_suggestions", body, session, gl = gl, hl = hl))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: YonsoundHttpException) {
        if (error.code == 429) null else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun suggestionsFromCatalog(query: String, limit: Int): List<String> =
        try {
            val artists = searchArtists(query, 3).map { it.name }
            val titles = searchTracks(query, SEARCH_SONGS, limit).map { it.title }
            (artists + titles).distinctBy { it.lowercase(Locale.ROOT) }.take(limit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }

    /**
     * Fetches the unfiltered YouTube Music search response and parses `musicCardShelfRenderer`
     * into a high-confidence [SearchTopResult] (SONG, ARTIST, or ALBUM).
     */
    suspend fun fetchSearchTopResult(
        query: String,
        session: YonsoundSession? = null,
        gl: String = YonsoundCatalogClient.defaultGl(),
        hl: String = YonsoundCatalogClient.defaultHl()
    ): SearchTopResult? = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext null
        try {
            val body = JSONObject().put("query", trimmed)
            val root = postInnerTube("search", body, session, gl = gl, hl = hl)
            parseTopResult(root)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses `FEmusic_home` into structured *Listen Again*, *Quick Picks*, *Mixed for You*,
     * and featured albums shelves (works both signed-in and signed-out).
     */
    suspend fun fetchRichHomeFeed(
        session: YonsoundSession? = null,
        gl: String = YonsoundCatalogClient.defaultGl(),
        hl: String = YonsoundCatalogClient.defaultHl()
    ): RichHomeFeed = withContext(Dispatchers.IO) {
        val root = try {
            postInnerTube("browse", JSONObject().put("browseId", "FEmusic_home"), session, gl = gl, hl = hl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withContext RichHomeFeed()
        }

        val parsed = parseRichHomeFeed(root)
        if (parsed.mixedForYou.none { it.tracks.isEmpty() }) {
            return@withContext parsed
        }

        // Hydrate up to 2 remote YT Music mix cards so they are immediately playable
        val hydratedMixes = coroutineScope {
            val needHydration = parsed.mixedForYou.filter { it.tracks.isEmpty() }.take(2)
            val resolvedMap = needHydration.map { mix ->
                async {
                    val tracks = fetchMixCardTracks(mix.id, session)
                    mix.id to tracks
                }
            }.awaitAll().toMap()

            parsed.mixedForYou.mapNotNull { mix ->
                if (mix.tracks.isNotEmpty()) {
                    mix
                } else {
                    val fetched = resolvedMap[mix.id].orEmpty()
                    if (fetched.isNotEmpty()) {
                        mix.copy(
                            tracks = fetched,
                            coverUrls = mix.coverUrls.ifEmpty {
                                fetched.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                            }
                        )
                    } else {
                        null
                    }
                }
            }
        }

        parsed.copy(mixedForYou = hydratedMixes)
    }

    /**
     * Extracts Moods & Genres navigation chips from `FEmusic_moods_and_genres` / `FEmusic_explore`
     * with curated Indonesian/global fallback chips when offline or empty.
     */
    suspend fun fetchMoodsAndGenres(
        session: YonsoundSession? = null,
        limit: Int = 16,
        gl: String = YonsoundCatalogClient.defaultGl(),
        hl: String = YonsoundCatalogClient.defaultHl()
    ): List<MoodGenreChip> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val effectiveGl = if (gl.equals("ZZ", ignoreCase = true)) "US" else gl
        val browseIds = listOf("FEmusic_moods_and_genres", "FEmusic_explore")
        for (browseId in browseIds) {
            val chips = try {
                val root = postInnerTube("browse", JSONObject().put("browseId", browseId), session, gl = effectiveGl, hl = hl)
                parseMoodsAndGenres(root)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            if (chips.isNotEmpty()) return@withContext chips.take(limit)
        }
        DEFAULT_MOOD_GENRE_CHIPS.take(limit)
    }

    private suspend fun fetchMixCardTracks(mixId: String, session: YonsoundSession?): List<TrackItem> {
        val rawId = mixId.removePrefix("ytm_mix_")
        if (rawId.isBlank()) return emptyList()
        return try {
            if (rawId.startsWith("RD")) {
                val body = JSONObject()
                    .put("playlistId", rawId)
                    .put("isAudioOnly", true)
                    .put("enablePersistentPlaylistPanel", true)
                val nextRoot = postInnerTube("next", body, session)
                YonsoundCatalogClient.parseNextRadioTracks(nextRoot).take(15)
            } else {
                val browseId = if (rawId.startsWith("VL")) rawId else "VL$rawId"
                val browseRoot = postInnerTube("browse", JSONObject().put("browseId", browseId), session)
                YonsoundCatalogClient.parsePlaylistTracks(browseRoot, availableOnly = true).take(15)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Pencarian lagu. [params] salah satu SEARCH_*; null berarti tanpa filter. Error diteruskan ke pemanggil. */
    suspend fun searchTracks(query: String, params: String?, limit: Int): List<TrackItem> =
        searchPages(query, params, limit, { it.id }) { parseSearchTracks(it, params == SEARCH_SONGS) }

    suspend fun searchArtists(query: String, limit: Int): List<ArtistItem> =
        searchPages(query, SEARCH_ARTISTS, limit, { it.id }) { parseSearchArtists(it) }

    suspend fun searchAlbums(query: String, limit: Int): List<AlbumItem> =
        searchPages(query, SEARCH_ALBUMS, limit, { it.id }) { parseSearchAlbums(it) }

    /** Judul dan lagu playlist publik (anonim, halaman pertama). */
    suspend fun fetchPlaylist(playlistId: String, limit: Int): Pair<String, List<TrackItem>> =
        withContext(Dispatchers.IO) {
            val isMix = playlistId.startsWith("RD")
            val root = if (isMix) {
                postCatalog("next", nextBody(playlistId))
            } else {
                postCatalog("browse", JSONObject().put("browseId", "VL$playlistId"))
            }
            val tracks = if (isMix) {
                YonsoundCatalogClient.parseNextRadioTracks(root)
            } else {
                YonsoundCatalogClient.parsePlaylistTracks(root, availableOnly = true)
            }
            val title = parsePlaylistTitle(root)
            if (title == null && tracks.isEmpty()) {
                throw StreamUnavailableException("Playlist tidak tersedia")
            }
            (title ?: "Playlist Impor") to tracks.take(limit.coerceAtLeast(1))
        }

    /** Lagu terkait: tab "Related" digabung berselang-seling dengan antrean automix. */
    suspend fun fetchRelatedTracks(videoId: String, limit: Int): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val body = nextBody("RDAMVM$videoId").put("videoId", videoId)
            val root = postCatalog("next", body)
            val queue = YonsoundCatalogClient.parseNextRadioTracks(root)
            val related = parseRelatedBrowseId(root)?.let { browseId ->
                try {
                    val page = postCatalog("browse", JSONObject().put("browseId", browseId))
                    parseSearchTracks(page, catalogSongs = false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }.orEmpty()

            (0 until maxOf(related.size, queue.size))
                .flatMap { listOfNotNull(related.getOrNull(it), queue.getOrNull(it)) }
                .filterNot { it.id == videoId }
                .distinctBy { it.id }
                .take(limit)
        }

    /** ID playlist `OLAK5uy_` milik halaman album `MPREb_`, bila ada. */
    suspend fun fetchAlbumPlaylistId(browseId: String): String? =
        withContext(Dispatchers.IO) {
            parseAlbumPlaylistId(postCatalog("browse", JSONObject().put("browseId", browseId)))
        }

    private fun nextBody(playlistId: String): JSONObject = JSONObject()
        .put("playlistId", playlistId)
        .put("isAudioOnly", true)
        .put("enablePersistentPlaylistPanel", true)

    private suspend fun <T> searchPages(
        query: String,
        params: String?,
        limit: Int,
        key: (T) -> String,
        parse: (JSONObject) -> List<T>
    ): List<T> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("query", query)
        if (params != null) body.put("params", params)
        val root = postCatalog("search", body)
        val collected = LinkedHashMap<String, T>()
        parse(root).forEach { collected.putIfAbsent(key(it), it) }

        // Satu halaman lanjutan bila hasil masih kurang.
        val token = if (collected.size < limit) parseContinuation(root) else null
        if (token != null) {
            try {
                val next = postCatalog("search", JSONObject().put("continuation", token))
                parse(next).forEach { collected.putIfAbsent(key(it), it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Halaman pertama tetap dipakai.
            }
        }
        collected.values.take(limit)
    }

    /** Request katalog anonim. HTTP 429 dilaporkan sebagai verifikasi (VERIFICATION_REQUIRED). */
    private suspend fun postCatalog(endpoint: String, body: JSONObject): JSONObject =
        try {
            postInnerTube(endpoint, body, session = null)
        } catch (error: YonsoundHttpException) {
            if (error.code == 429) throw StreamRateLimitedException("InnerTube rate limited ($endpoint)", endpoint)
            throw error
        }

    private suspend fun postInnerTube(
        endpoint: String,
        extraBody: JSONObject,
        session: YonsoundSession?,
        gl: String = YonsoundCatalogClient.defaultGl(),
        hl: String = YonsoundCatalogClient.defaultHl()
    ): JSONObject {
        val overrides = ClientProfileConfigs.current[YouTubeClient.WEB_REMIX]
        val visitor = session?.visitorData?.takeIf { it.isNotBlank() } ?: runCatching { visitorDataProvider() }.getOrNull()
        val clientCtx = JSONObject()
            .put("clientName", CLIENT_NAME)
            .put("clientVersion", overrides?.clientVersion ?: CLIENT_VERSION)
            .put("hl", hl)
            .put("gl", gl)
        if (!visitor.isNullOrBlank()) {
            clientCtx.put("visitorData", visitor)
        }

        val payload = JSONObject(extraBody.toString())
            .put("context", JSONObject().put("client", clientCtx))

        val requestBuilder = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", overrides?.userAgent ?: USER_AGENT)
            .header("Origin", YonsoundAuthSigner.YTM_ORIGIN)
            .header("Referer", "${YonsoundAuthSigner.YTM_ORIGIN}/")
            .header("X-Origin", YonsoundAuthSigner.YTM_ORIGIN)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (!visitor.isNullOrBlank()) {
            requestBuilder.header("X-Goog-Visitor-Id", visitor)
        }
        if (session != null) {
            requestBuilder
                .header("X-Goog-AuthUser", "0")
                .header("Cookie", session.cookieHeader)
                .header("Authorization", YonsoundAuthSigner.computeSapisidHash(session.sapisid))
        }

        return client.newCall(requestBuilder.build()).awaitCatalogResponse { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw YonsoundHttpException(endpoint, response.code)
            }
            if (session != null) {
                runCatching { onResponseCookies(session, response.headers("Set-Cookie")) }
            }
            JSONObject(raw)
        }
    }

    companion object {
        const val SEARCH_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
        const val SEARCH_VIDEOS = "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"
        private const val SEARCH_ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
        private const val SEARCH_ARTISTS = "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"

        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = YonsoundClientVersions.WEB_REMIX_VERSION
        private const val USER_AGENT = YonsoundClientVersions.WEB_REMIX_USER_AGENT
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal val DEFAULT_MOOD_GENRE_CHIPS: List<MoodGenreChip> = listOf(
            MoodGenreChip(title = "Pop", query = "global pop hits"),
            MoodGenreChip(title = "Chill", query = "chill acoustic vibes"),
            MoodGenreChip(title = "Hip-Hop", query = "hip hop rap hits"),
            MoodGenreChip(title = "K-Pop", query = "k-pop hits"),
            MoodGenreChip(title = "J-Pop", query = "j-pop hits"),
            MoodGenreChip(title = "R&B & Soul", query = "r&b soul chill"),
            MoodGenreChip(title = "Indie", query = "indie alternative hits"),
            MoodGenreChip(title = "Focus", query = "lofi study focus beats"),
            MoodGenreChip(title = "Workout", query = "upbeat workout energy"),
            MoodGenreChip(title = "Rock", query = "modern rock hits"),
            MoodGenreChip(title = "Jazz", query = "smooth jazz lounge"),
            MoodGenreChip(title = "Pop Indonesia", query = "pop indonesia hits")
        )

        internal fun parseSearchSuggestions(root: JSONObject): List<String> =
            SmartFeedParsers.parseSearchSuggestions(root)

        internal fun parseTopResult(root: JSONObject): SearchTopResult? =
            SmartFeedParsers.parseTopResult(root)

        internal fun parseRichHomeFeed(root: JSONObject): RichHomeFeed =
            SmartFeedParsers.parseRichHomeFeed(root)

        internal fun parseMoodsAndGenres(root: JSONObject): List<MoodGenreChip> =
            SmartFeedParsers.parseMoodsAndGenres(root)

        internal fun parseSearchTracks(root: JSONObject, catalogSongs: Boolean): List<TrackItem> =
            SmartFeedParsers.parseSearchTracks(root, catalogSongs)

        internal fun parseSearchArtists(root: JSONObject): List<ArtistItem> =
            SmartFeedParsers.parseSearchArtists(root)

        internal fun parseSearchAlbums(root: JSONObject): List<AlbumItem> =
            SmartFeedParsers.parseSearchAlbums(root)

        internal fun parseContinuation(root: JSONObject): String? =
            SmartFeedParsers.parseContinuation(root)

        internal fun parsePlaylistTitle(root: JSONObject): String? =
            SmartFeedParsers.parsePlaylistTitle(root)

        internal fun parseRelatedBrowseId(root: JSONObject): String? =
            SmartFeedParsers.parseRelatedBrowseId(root)

        internal fun parseAlbumPlaylistId(root: JSONObject): String? =
            SmartFeedParsers.parseAlbumPlaylistId(root)
    }
}
