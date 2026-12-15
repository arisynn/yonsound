package com.yonsound.engine.catalog

import com.yonsound.engine.core.StreamRateLimitedException
import com.yonsound.engine.core.StreamUnavailableException
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.MoodGenreChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.radio.RadioFilter
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.withHighResolutionArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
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
    private fun requestSuggestions(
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

    private fun fetchMixCardTracks(mixId: String, session: YonsoundSession?): List<TrackItem> {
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
    private fun postCatalog(endpoint: String, body: JSONObject): JSONObject =
        try {
            postInnerTube(endpoint, body, session = null)
        } catch (error: YonsoundHttpException) {
            if (error.code == 429) throw StreamRateLimitedException("InnerTube rate limited ($endpoint)", endpoint)
            throw error
        }

    private fun postInnerTube(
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

        client.newCall(requestBuilder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw YonsoundHttpException(endpoint, response.code)
            }
            if (session != null) {
                runCatching { onResponseCookies(session, response.headers("Set-Cookie")) }
            }
            return JSONObject(raw)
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

        private val statsNoiseRegex = Regex(
            """(?i)\b(\d+[.,]?\d*\s*(?:k|m|b|rb|jt|juta|ribu)?\s*(?:plays?|views?|listeners?|subscribers?|monthly|ditonton|kali diputar|pendengar|pelanggan))\b"""
        )
        private val yearRegex = Regex("""^\d{4}$""")
        private val songTypeWords = setOf("song", "lagu", "video", "music video")
        private val albumTypeWords = setOf("album", "single", "singel", "ep", "single/ep")
        private val artistTypeWords = setOf("artist", "artis", "musician", "musisi")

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

        /**
         * Pure parser for InnerTube `music/get_search_suggestions` responses.
         * Extracts text from both `historySuggestionRenderer` and `searchSuggestionRenderer`.
         */
        internal fun parseSearchSuggestions(root: JSONObject): List<String> {
            val out = mutableListOf<String>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val renderer = obj.optJSONObject("searchSuggestionRenderer")
                    ?: obj.optJSONObject("historySuggestionRenderer")
                    ?: return@walkJsonObjects
                val text = extractText(renderer.optJSONObject("suggestion"))
                    ?: renderer.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("searchEndpoint")
                        ?.optString("query")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    ?: return@walkJsonObjects
                if (seen.add(text.lowercase(Locale.ROOT))) {
                    out += text
                }
            }
            return out
        }

        /**
         * Pure parser for YouTube Music `musicCardShelfRenderer` ("Top result" / "Hasil teratas"),
         * matching `ytmusicapi`'s card shelf schema for SONG, ARTIST, and ALBUM top results.
         */
        internal fun parseTopResult(root: JSONObject): SearchTopResult? {
            var card: JSONObject? = null
            walkJsonObjects(root) { obj ->
                if (card == null && obj.has("musicCardShelfRenderer")) {
                    card = obj.optJSONObject("musicCardShelfRenderer")
                }
            }
            val renderer = card ?: return null

            val titleObj = renderer.optJSONObject("title")
            val title = extractText(titleObj)?.takeIf { it.isNotBlank() } ?: return null
            val subtitleObj = renderer.optJSONObject("subtitle")
            val subtitle = extractText(subtitleObj).orEmpty()
            val thumb = extractBestThumbnail(
                renderer.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?: renderer.optJSONObject("thumbnail")
            )

            val primaryEndpoint = titleObj?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optJSONObject("navigationEndpoint")
                ?: renderer.optJSONObject("onTap")

            val primaryBrowse = primaryEndpoint?.optJSONObject("browseEndpoint")
            val browseId = primaryBrowse?.optString("browseId")?.takeIf { it.isNotBlank() }
            val pageType = primaryBrowse
                ?.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                .orEmpty()

            val primaryVideoId = primaryEndpoint?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.length in 6..64 }

            val subtitleParts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
            val firstPartLower = subtitleParts.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()

            val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                (browseId != null && browseId.startsWith("UC")) ||
                (primaryVideoId == null && firstPartLower in artistTypeWords)

            val isAlbum = !isArtist && (
                pageType == "MUSIC_PAGE_TYPE_ALBUM" ||
                    (browseId != null && (browseId.startsWith("MPREb_") || browseId.startsWith("OLAK5uy_"))) ||
                    (primaryVideoId == null && firstPartLower in albumTypeWords)
                )

            if (isArtist && browseId != null) {
                val artist = ArtistItem(
                    id = browseId,
                    name = title,
                    thumbnailUrl = thumb
                )
                return SearchTopResult(
                    type = TopResultType.ARTIST,
                    title = title,
                    subtitle = subtitle.ifBlank { "Artis" },
                    thumbnailUrl = thumb,
                    artist = artist
                )
            }

            if (isAlbum && browseId != null) {
                val artistFromRuns = extractRunTextByPageType(subtitleObj, "MUSIC_PAGE_TYPE_ARTIST")
                val year = subtitleParts.lastOrNull { yearRegex.matches(it) }
                val typeLabel = subtitleParts.firstOrNull { it.lowercase(Locale.ROOT) in albumTypeWords } ?: "Album"
                val artistFallback = subtitleParts.firstOrNull { p ->
                    val lower = p.lowercase(Locale.ROOT)
                    lower !in albumTypeWords && !yearRegex.matches(p) && !statsNoiseRegex.containsMatchIn(p)
                }.orEmpty().ifBlank { "YouTube Music" }

                val album = AlbumItem(
                    id = browseId,
                    title = title,
                    artist = artistFromRuns ?: artistFallback,
                    year = year,
                    thumbnailUrl = thumb,
                    type = typeLabel
                )
                return SearchTopResult(
                    type = TopResultType.ALBUM,
                    title = title,
                    subtitle = subtitle.ifBlank { "${album.type ?: "Album"} • ${album.artist}" },
                    thumbnailUrl = thumb,
                    album = album
                )
            }

            // SONG (or video with playable watchEndpoint)
            val resolvedVideoId = primaryVideoId ?: findPlayableVideoId(renderer) ?: return null
            val artistFromRuns = extractRunTextByPageType(subtitleObj, "MUSIC_PAGE_TYPE_ARTIST")
            val albumFromRuns = extractRunTextByPageType(subtitleObj, "MUSIC_PAGE_TYPE_ALBUM")
            val durationMs = subtitleParts
                .asReversed()
                .firstNotNullOfOrNull { part -> YonsoundCatalogClient.parseDurationToMs(part).takeIf { it > 0L } }
                ?: 0L

            val cleanedParts = subtitleParts.filter { part ->
                val lower = part.lowercase(Locale.ROOT)
                lower !in songTypeWords &&
                    YonsoundCatalogClient.parseDurationToMs(part) == 0L &&
                    !statsNoiseRegex.containsMatchIn(part) &&
                    !yearRegex.matches(part)
            }
            val artist = artistFromRuns ?: cleanedParts.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
            val album = albumFromRuns ?: cleanedParts.drop(1).firstOrNull { !it.equals(artist, ignoreCase = true) }

            val track = TrackItem(
                id = resolvedVideoId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                thumbnailUrl = thumb,
                isOfficialUpload = true
            )
            return SearchTopResult(
                type = TopResultType.SONG,
                title = title,
                subtitle = subtitle.ifBlank { artist },
                thumbnailUrl = thumb,
                track = track
            )
        }

        /**
         * Pure parser for `FEmusic_home` extracting *Listen Again*, *Quick Picks*,
         * *Mixed for You*, and featured album shelves (SimpMusic / Metrolist pattern).
         */
        internal fun parseRichHomeFeed(root: JSONObject): RichHomeFeed {
            val listenAgain = mutableListOf<TrackItem>()
            val seenListenAgain = HashSet<String>()
            val quickPicks = mutableListOf<TrackItem>()
            val seenQuickPicks = HashSet<String>()
            val mixedForYou = mutableListOf<SmartMix>()
            val seenMixIds = HashSet<String>()
            val albums = mutableListOf<AlbumItem>()
            val seenAlbumIds = HashSet<String>()

            walkJsonObjects(root.optJSONObject("contents") ?: root) { obj ->
                val carousel = obj.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val headerTitle = carousel.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")
                        ?.let(::extractText)
                        .orEmpty()
                    val headerLower = headerTitle.lowercase(Locale.ROOT).trim()
                    val contents = carousel.optJSONArray("contents") ?: return@walkJsonObjects

                    val isListenAgain = isListenAgainHeader(headerLower)
                    val isQuickPicks = isQuickPicksHeader(headerLower)
                    val isMixedForYou = isMixedForYouHeader(headerLower)

                    val shelfDirectTracks = mutableListOf<TrackItem>()
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i) ?: continue
                        val listTrack = item.optJSONObject("musicResponsiveListItemRenderer")?.let(::parseResponsiveTrack)
                        if (listTrack != null) {
                            shelfDirectTracks += listTrack
                            when {
                                isListenAgain -> if (seenListenAgain.add(listTrack.id)) listenAgain += listTrack
                                isQuickPicks -> if (seenQuickPicks.add(listTrack.id)) quickPicks += listTrack
                            }
                            continue
                        }

                        val twoRow = item.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        val twoRowTrack = parseTwoRowTrack(twoRow)
                        if (twoRowTrack != null) {
                            shelfDirectTracks += twoRowTrack
                            when {
                                isListenAgain -> if (seenListenAgain.add(twoRowTrack.id)) listenAgain += twoRowTrack
                                isQuickPicks -> if (seenQuickPicks.add(twoRowTrack.id)) quickPicks += twoRowTrack
                            }
                            continue
                        }

                        val twoRowAlbum = parseTwoRowAlbum(twoRow)
                        if (twoRowAlbum != null && seenAlbumIds.add(twoRowAlbum.id)) {
                            albums += twoRowAlbum
                            continue
                        }

                        val mixCard = parseTwoRowMixCard(twoRow, forceInclude = isMixedForYou)
                        if (mixCard != null && seenMixIds.add(mixCard.id)) {
                            mixedForYou += mixCard
                        }
                    }

                    if (isMixedForYou && shelfDirectTracks.size >= 2) {
                        val mixId = "ytm_shelf_${headerLower.replace(Regex("[^a-z0-9]+"), "_")}"
                        if (seenMixIds.add(mixId)) {
                            mixedForYou += SmartMix(
                                id = mixId,
                                title = headerTitle.ifBlank { "Mix Untukmu" },
                                subtitle = "Dari YouTube Music",
                                mood = inferMixMood(headerLower),
                                tracks = shelfDirectTracks.distinctBy { it.id },
                                coverUrls = shelfDirectTracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                            )
                        }
                    }
                }

                val shelf = obj.optJSONObject("musicShelfRenderer")
                if (shelf != null) {
                    val headerTitle = extractText(shelf.optJSONObject("title")).orEmpty()
                    val headerLower = headerTitle.lowercase(Locale.ROOT).trim()
                    val tracks = YonsoundCatalogClient.parsePlaylistTracks(shelf).map { it.copy(isOfficialUpload = true) }
                    when {
                        isListenAgainHeader(headerLower) -> {
                            tracks.forEach { if (seenListenAgain.add(it.id)) listenAgain += it }
                        }
                        isQuickPicksHeader(headerLower) -> {
                            tracks.forEach { if (seenQuickPicks.add(it.id)) quickPicks += it }
                        }
                        isMixedForYouHeader(headerLower) && tracks.size >= 2 -> {
                            val mixId = "ytm_shelf_${headerLower.replace(Regex("[^a-z0-9]+"), "_")}"
                            if (seenMixIds.add(mixId)) {
                                mixedForYou += SmartMix(
                                    id = mixId,
                                    title = headerTitle.ifBlank { "Mix Untukmu" },
                                    subtitle = "Dari YouTube Music",
                                    mood = inferMixMood(headerLower),
                                    tracks = tracks,
                                    coverUrls = tracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
                                )
                            }
                        }
                    }
                }
            }

            // Fallback: if Quick Picks header was localized differently, still populate from general home tracks
            if (quickPicks.isEmpty()) {
                YonsoundCatalogClient.parseHomeQuickPicks(root)
                    .filterNot { it.id in seenListenAgain }
                    .forEach { if (seenQuickPicks.add(it.id)) quickPicks += it }
            }

            return RichHomeFeed(
                listenAgain = listenAgain,
                quickPicks = quickPicks,
                mixedForYou = mixedForYou,
                albums = albums
            )
        }

        /**
         * Pure parser for `musicNavigationButtonRenderer` chips in `FEmusic_moods_and_genres`
         * and `FEmusic_explore`.
         */
        internal fun parseMoodsAndGenres(root: JSONObject): List<MoodGenreChip> {
            val chips = mutableListOf<MoodGenreChip>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val navBtn = obj.optJSONObject("musicNavigationButtonRenderer") ?: return@walkJsonObjects
                val title = extractText(navBtn.optJSONObject("buttonText"))
                    ?.takeIf { it.isNotBlank() }
                    ?: return@walkJsonObjects
                val lower = title.lowercase(Locale.ROOT)
                // Skip non-mood top-level explore shortcuts like "New releases", "Charts", "Podcasts"
                if (lower in setOf("new releases", "rilisan baru", "charts", "tangga lagu", "podcasts", "podcast", "moods & genres", "suasana & genre")) {
                    return@walkJsonObjects
                }
                val clickBrowse = navBtn.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")
                val params = clickBrowse?.optString("params")?.takeIf { it.isNotBlank() }
                if (seen.add(lower)) {
                    chips += MoodGenreChip(
                        title = title,
                        params = params,
                        query = title
                    )
                }
            }
            return chips
        }

        private fun isListenAgainHeader(headerLower: String): Boolean =
            headerLower.contains("listen again") ||
                headerLower.contains("dengarkan lagi") ||
                headerLower.contains("putar lagi") ||
                headerLower.contains("dengar lagi")

        private fun isQuickPicksHeader(headerLower: String): Boolean =
            headerLower.contains("quick picks") ||
                headerLower.contains("pilihan cepat") ||
                headerLower.contains("start radio") ||
                headerLower.contains("mulai radio") ||
                headerLower.contains("pilih cepat")

        private fun isMixedForYouHeader(headerLower: String): Boolean =
            headerLower.contains("mixed for you") ||
                headerLower.contains("mix untukmu") ||
                headerLower.contains("mix untuk anda") ||
                headerLower.contains("your mixes") ||
                headerLower.contains("mix kamu") ||
                headerLower.contains("campuran untuk") ||
                headerLower.contains("my mix") ||
                headerLower.contains("supermix") ||
                headerLower.contains("discover mix") ||
                headerLower.contains("replay mix")

        private fun searchRows(root: JSONObject): List<JSONObject> {
            val rows = mutableListOf<JSONObject>()
            walkJsonObjects(root) { obj ->
                obj.optJSONObject("musicResponsiveListItemRenderer")?.let { rows += it }
            }
            return rows
        }

        private fun flexText(item: JSONObject, column: Int): JSONObject? =
            item.optJSONArray("flexColumns")
                ?.optJSONObject(column)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")

        private fun rowThumbnail(item: JSONObject): String? = extractBestThumbnail(
            item.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
        )

        private fun rowBrowse(item: JSONObject): JSONObject? =
            item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")

        internal fun parseSearchTracks(root: JSONObject, catalogSongs: Boolean): List<TrackItem> =
            searchRows(root).mapNotNull { row ->
                parseCatalogItem {
                    // Baris artis/album punya browseEndpoint; bukan lagu.
                    if (rowBrowse(row) != null) return@parseCatalogItem null
                    val parsed = parseResponsiveTrack(row) ?: return@parseCatalogItem null
                    val artist = if (parsed.artist.lowercase(Locale.ROOT) in songTypeWords) {
                        extractText(flexText(row, 1)).orEmpty().split("•").map { it.trim() }
                            .getOrNull(1)?.takeIf { it.isNotEmpty() } ?: "YouTube Music"
                    } else parsed.artist
                    parsed.copy(
                        artist = artist,
                        isOfficialUpload = catalogSongs || RadioFilter.hasOfficialUploadEvidence(
                            artist = artist,
                            title = parsed.title,
                            uploaderVerified = false
                        )
                    )
                }
            }

        internal fun parseSearchArtists(root: JSONObject): List<ArtistItem> =
            searchRows(root).mapNotNull { row ->
                parseCatalogItem {
                    val id = rowBrowse(row)?.optString("browseId")?.takeIf { it.startsWith("UC") }
                        ?: return@parseCatalogItem null
                    val name = extractText(flexText(row, 0)) ?: return@parseCatalogItem null
                    ArtistItem(id = id, name = name, thumbnailUrl = rowThumbnail(row))
                }
            }

        internal fun parseSearchAlbums(root: JSONObject): List<AlbumItem> =
            searchRows(root).mapNotNull { row ->
                parseCatalogItem {
                    val id = rowBrowse(row)?.optString("browseId")?.takeIf { it.startsWith("MPREb_") }
                        ?: return@parseCatalogItem null
                    val title = extractText(flexText(row, 0)) ?: return@parseCatalogItem null
                    val meta = flexText(row, 1)
                    val parts = extractText(meta).orEmpty().split("•").map { it.trim() }.filter { it.isNotEmpty() }
                    val artist = extractRunTextByPageType(meta, "MUSIC_PAGE_TYPE_ARTIST")
                        ?: parts.firstOrNull {
                            it.lowercase(Locale.ROOT) !in albumTypeWords && !yearRegex.matches(it)
                        }
                        ?: "YouTube Music"
                    AlbumItem(
                        id = id,
                        title = title,
                        artist = artist,
                        year = parts.lastOrNull { yearRegex.matches(it) },
                        thumbnailUrl = rowThumbnail(row),
                        type = parts.firstOrNull { it.lowercase(Locale.ROOT) in albumTypeWords } ?: "Album"
                    )
                }
            }

        internal fun parseContinuation(root: JSONObject): String? {
            var token: String? = null
            walkJsonObjects(root) { obj ->
                if (token == null) {
                    token = obj.optJSONObject("nextContinuationData")
                        ?.optString("continuation")
                        ?.takeIf { it.isNotBlank() }
                }
            }
            return token
        }

        internal fun parsePlaylistTitle(root: JSONObject): String? {
            var title: String? = null
            walkJsonObjects(root) { obj ->
                if (title == null) {
                    val header = obj.optJSONObject("musicResponsiveHeaderRenderer")
                        ?: obj.optJSONObject("musicDetailHeaderRenderer")
                    title = extractText(header?.optJSONObject("title"))
                }
            }
            return title
        }

        internal fun parseRelatedBrowseId(root: JSONObject): String? {
            var found: String? = null
            walkJsonObjects(root) { obj ->
                if (found == null) {
                    found = obj.optJSONObject("tabRenderer")
                        ?.optJSONObject("endpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        ?.takeIf { it.startsWith("MPTR") }
                }
            }
            return found
        }

        internal fun parseAlbumPlaylistId(root: JSONObject): String? {
            val canonical = root.optJSONObject("microformat")
                ?.optJSONObject("microformatDataRenderer")
                ?.optString("urlCanonical")
                ?.toHttpUrlOrNull()
                ?.queryParameter("list")
                ?.takeIf { it.startsWith("OLAK5uy_") }
            if (canonical != null) return canonical

            var found: String? = null
            walkJsonObjects(root) { obj ->
                if (found == null) {
                    found = obj.optString("playlistId").takeIf { it.startsWith("OLAK5uy_") }
                }
            }
            return found
        }

        private fun inferMixMood(titleLower: String): RadioMood = when {
            titleLower.contains("chill") || titleLower.contains("santai") || titleLower.contains("relax") -> RadioMood.CHILL
            titleLower.contains("energy") || titleLower.contains("workout") || titleLower.contains("energi") -> RadioMood.UPBEAT
            titleLower.contains("discover") || titleLower.contains("penemuan") || titleLower.contains("archive") -> RadioMood.DISCOVERY
            titleLower.contains("replay") -> RadioMood.MATCH
            else -> RadioMood.TASTE_MIX
        }

        private fun parseResponsiveTrack(item: JSONObject): TrackItem? {
            val videoId = item.optJSONObject("playlistItemData")?.optString("videoId")
                ?.takeIf { it.length in 6..64 }
                ?: findPlayableVideoId(item)
                ?: return null
            val flexCols = item.optJSONArray("flexColumns") ?: return null
            val title = flexCols.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.let(::extractText)
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val metaTextObj = flexCols.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
            val metaRaw = extractText(metaTextObj).orEmpty()
            val artistFromRuns = extractRunTextByPageType(metaTextObj, "MUSIC_PAGE_TYPE_ARTIST")
            val albumFromRuns = extractRunTextByPageType(metaTextObj, "MUSIC_PAGE_TYPE_ALBUM")
            val parts = metaRaw.split("•").map { it.trim() }.filter { it.isNotEmpty() }
            val artist = artistFromRuns ?: parts.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
            val durationMs = parts.lastOrNull()?.let(YonsoundCatalogClient::parseDurationToMs) ?: 0L
            val thumb = extractBestThumbnail(
                item.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
            )
            return TrackItem(
                id = videoId,
                title = title,
                artist = artist,
                album = albumFromRuns,
                durationMs = durationMs,
                thumbnailUrl = thumb,
                isOfficialUpload = true
            )
        }

        private fun parseTwoRowTrack(twoRow: JSONObject): TrackItem? {
            val videoId = twoRow.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.length in 6..64 }
                ?: return null
            val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: return null
            val subtitleObj = twoRow.optJSONObject("subtitle")
            val subtitle = extractText(subtitleObj).orEmpty()
            val artistFromRuns = extractRunTextByPageType(subtitleObj, "MUSIC_PAGE_TYPE_ARTIST")
            val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
            val artist = artistFromRuns ?: parts.firstOrNull { p ->
                p.lowercase(Locale.ROOT) !in songTypeWords && !statsNoiseRegex.containsMatchIn(p)
            }.orEmpty().ifBlank { "YouTube Music" }
            val thumb = extractBestThumbnail(
                twoRow.optJSONObject("thumbnailRenderer")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
            )
            return TrackItem(
                id = videoId,
                title = title,
                artist = artist,
                durationMs = 0L,
                thumbnailUrl = thumb,
                isOfficialUpload = true
            )
        }

        private fun parseTwoRowAlbum(twoRow: JSONObject): AlbumItem? {
            val browse = twoRow.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
            val browseId = browse.optString("browseId").takeIf { it.isNotBlank() } ?: return null
            val pageType = browse.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                .orEmpty()
            if (!browseId.startsWith("MPREb_") && pageType != "MUSIC_PAGE_TYPE_ALBUM") return null

            val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: return null
            val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty()
            val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
            val year = parts.lastOrNull { yearRegex.matches(it) }
            val typeLabel = parts.firstOrNull { it.lowercase(Locale.ROOT) in albumTypeWords } ?: "Album"
            val artist = parts.firstOrNull { p ->
                p.lowercase(Locale.ROOT) !in albumTypeWords && !yearRegex.matches(p)
            }.orEmpty().ifBlank { "YouTube Music" }
            val thumb = extractBestThumbnail(
                twoRow.optJSONObject("thumbnailRenderer")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
            )
            return AlbumItem(
                id = browseId,
                title = title,
                artist = artist,
                year = year,
                thumbnailUrl = thumb,
                type = typeLabel
            )
        }

        private fun parseTwoRowMixCard(twoRow: JSONObject, forceInclude: Boolean): SmartMix? {
            val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: return null
            val titleLower = title.lowercase(Locale.ROOT)
            val nav = twoRow.optJSONObject("navigationEndpoint")
            val browseId = nav?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() }
            val watchPlaylistId = nav?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")?.takeIf { it.isNotBlank() }
            val watchPlId = nav?.optJSONObject("watchEndpoint")?.optString("playlistId")?.takeIf { it.isNotBlank() }
            val remoteId = browseId ?: watchPlaylistId ?: watchPlId ?: return null

            val looksLikeMix = forceInclude ||
                remoteId.startsWith("RD") ||
                titleLower.contains("mix") ||
                titleLower.contains("supermix")
            if (!looksLikeMix) return null
            if (!remoteId.startsWith("VL") && !remoteId.startsWith("RD") && !remoteId.startsWith("PL")) return null

            val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty().ifBlank { "Mix YouTube Music" }
            val thumb = extractBestThumbnail(
                twoRow.optJSONObject("thumbnailRenderer")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
            )
            return SmartMix(
                id = "ytm_mix_$remoteId",
                title = title,
                subtitle = subtitle,
                mood = inferMixMood(titleLower),
                tracks = emptyList(),
                coverUrls = listOfNotNull(thumb)
            )
        }

        private fun extractRunTextByPageType(textObj: JSONObject?, expectedPageType: String): String? {
            val runs = textObj?.optJSONArray("runs") ?: return null
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val pageType = run.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")
                if (pageType == expectedPageType) {
                    return run.optString("text").trim().takeIf { it.isNotEmpty() }
                }
            }
            return null
        }

        private fun findPlayableVideoId(obj: JSONObject): String? {
            var found: String? = null
            walkJsonObjects(obj) { child ->
                if (found != null) return@walkJsonObjects
                val watch = child.optJSONObject("watchEndpoint")
                val id = watch?.optString("videoId")?.takeIf { it.length in 6..64 }
                if (id != null) found = id
            }
            return found
        }

        private fun extractText(textObj: JSONObject?): String? {
            if (textObj == null) return null
            textObj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it.trim() }
            val runs = textObj.optJSONArray("runs") ?: return null
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
            return sb.toString().trim().takeIf { it.isNotEmpty() }
        }

        private fun extractBestThumbnail(thumbObj: JSONObject?): String? {
            val arr = thumbObj?.optJSONArray("thumbnails") ?: return null
            var bestUrl: String? = null
            var bestArea = -1L
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val url = t.optString("url").takeIf { it.startsWith("http") } ?: continue
                val area = t.optInt("width", 0).toLong() * t.optInt("height", 1).toLong()
                if (area >= bestArea) {
                    bestArea = area
                    bestUrl = url
                }
            }
            return bestUrl.withHighResolutionArtwork()
        }

        private fun walkJsonObjects(node: Any?, visitor: (JSONObject) -> Unit) {
            when (node) {
                is JSONObject -> {
                    parseCatalogItem { visitor(node) }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        walkJsonObjects(node.opt(keys.next()), visitor)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walkJsonObjects(node.opt(i), visitor)
                    }
                }
            }
        }
    }
}

/**
 * Pure-Kotlin dynamic user taste & region profiler for adaptive multi-region Discover & Global Charts.
 * Infers preferred music markets (`ZZ`, `US`, `GB`, `KR`, `JP`, `ID`) from search history, liked/recent
 * tracks, liked artists, and listening history — never locked to a single hardcoded country.
 */
internal object TasteRegionProfiler {
    private val krCues = Regex(
        """\b(kpop|k-pop|korean|kdrama|k-drama|ost korea|bts|blackpink|newjeans|aespa|ive|twice|stray kids|seventeen|exo|jungkook|jimin|suga|le sserafim|enhypen|babymonster|illit|red velvet|bigbang|day6|taeyeon|g-idle|idle|itzy|nct|treasure|ateez|kiss of life|bibi|dean|crush|heize|zico|psy|iu)\b"""
    )
    private val jpCues = Regex(
        """\b(jpop|j-pop|japanese|anime|city pop|vocaloid|yoasobi|ado|kenshi yonezu|fujii kaze|official hige dandism|king gnu|aimyon|radwimps|mrs green apple|vaundy|yorushika|utada hikaru|creepy nuts|kessoku band|zutomayo|one ok rock|babymetal|imase|tatsuya kitani|yuuri|milet|aimer|lisa)\b"""
    )
    private val gbCues = Regex(
        """\b(uk pop|british|grime|britpop|adele|ed sheeran|coldplay|dua lipa|harry styles|arctic monkeys|radiohead|sam smith|central cee|stormzy|charli xcx|pinkpantheress|oasis|the 1975|raye|beabadoobee|bruno major|jorja smith|glass animals|gorillaz|muse|florence|queen|beatles|elton john|amy winehouse)\b"""
    )
    private val usCues = Regex(
        """\b(billboard|hip hop|hip-hop|rap|r&b|eminem|ariana grande|taylor swift|the weeknd|drake|kendrick lamar|sza|billie eilish|sabrina carpenter|olivia rodrigo|post malone|travis scott|kanye|ye|beyonce|frank ocean|lana del rey|bruno mars|doja cat|tyler the creator|chappell roan|benson boone|gracie abrams|keshi|laufey|daniel caesar|justin bieber|rihanna|lady gaga|maroon 5|imagine dragons|linkin park|playboi carti|metro boomin|future|lil uzi|21 savage|j cole|nicki minaj|cardi b|megan thee stallion|khalid|tate mcrae|sombr|alex warren)\b"""
    )
    private val idCues = Regex(
        """\b(indonesia|indo|pop indo|lagu indo|galau|koplo|dangdut|tulus|hindia|nadin amizah|mahalini|tiara andini|lyodra|pamungkas|sheila on 7|dewa 19|noah|peterpan|fiersa besari|sal priadi|feast|raim laode|bernadya|juicy luicy|for revenge|fourtwnty|payung teduh|barasuara|reality club|hivi|maliq|yura yunita|rizky febian|fabio asher|virgoun|arash buana|perunggu|lomba sihir|efek rumah kaca|febi putri|feby putri|anggi marito|keisya levronka|budi doremi|kangen band|ungu|armada|slank|iwan fals|rossa|afgan|raisa|isyana|denny caknan|happy asmara|guyon waton|ndarboy|niki)\b"""
    )

    fun detectRegionScores(
        searchHistory: List<String> = emptyList(),
        library: LibraryState = LibraryState(),
        listeningHistory: List<ListeningEvent> = emptyList()
    ): Map<String, Double> {
        val scores = LinkedHashMap<String, Double>()

        fun addSignals(text: String, weight: Double) {
            if (text.isBlank() || weight <= 0.0) return
            val detected = detectRegionsInText(text)
            for (region in detected) {
                scores[region] = (scores[region] ?: 0.0) + weight
            }
        }

        // 1. Search history (highest recency weight so new searches adapt the feed immediately)
        searchHistory.take(20).forEachIndexed { idx, query ->
            val weight = when {
                idx < 5 -> 4.0
                idx < 12 -> 2.5
                else -> 1.5
            }
            addSignals(query, weight)
        }

        // 2. Liked artists
        library.likedArtists.take(25).forEach { artist ->
            addSignals(artist.name, 3.0)
        }

        // 3. Recent & liked tracks
        library.recentTracks.take(25).forEach { track ->
            addSignals("${track.artist} ${track.title}", 2.0)
        }
        library.likedTracks.take(40).forEach { track ->
            addSignals("${track.artist} ${track.title}", 1.5)
        }

        // 4. Recent listening events
        listeningHistory.takeLast(50).forEach { ev ->
            addSignals("${ev.artist} ${ev.title}", 1.2)
        }

        return scores
    }

    /**
     * Returns all supported chart regions (`ZZ`, `US`, `GB`, `KR`, `JP`, `ID`) ordered with
     * Global (`ZZ`) plus the user's highest-affinity detected regions first, followed by
     * device region (if supported) and the remaining global markets.
     */
    fun inferPreferredRegions(
        searchHistory: List<String> = emptyList(),
        library: LibraryState = LibraryState(),
        listeningHistory: List<ListeningEvent> = emptyList(),
        deviceCountry: String = YonsoundCatalogClient.defaultGl()
    ): List<String> {
        val scores = detectRegionScores(searchHistory, library, listeningHistory)
        val detectedOrdered = scores.entries
            .filter { it.value > 0.0 && it.key in YonsoundCatalogClient.SUPPORTED_CHART_REGIONS }
            .sortedByDescending { it.value }
            .map { it.key }

        val normalizedDevice = deviceCountry.trim().uppercase(Locale.ROOT)
        val ordered = LinkedHashSet<String>()
        // Always keep Global ("ZZ") first so Global Top Songs is front and center
        ordered.add("ZZ")
        // Then user's detected taste regions in affinity order
        detectedOrdered.forEach { ordered.add(it) }
        // Then device country if it's one of the supported regions
        if (normalizedDevice in YonsoundCatalogClient.SUPPORTED_CHART_REGIONS) {
            ordered.add(normalizedDevice)
        }
        // Fill remaining supported regions in canonical order
        YonsoundCatalogClient.SUPPORTED_CHART_REGIONS.forEach { ordered.add(it) }
        return ordered.toList()
    }

    internal fun detectRegionsInText(raw: String): Set<String> {
        val hits = LinkedHashSet<String>()
        var hasHangul = false
        var hasKana = false
        for (ch in raw) {
            val code = ch.code
            if (code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F) {
                hasHangul = true
            } else if (code in 0x3040..0x309F || code in 0x30A0..0x30FF) {
                hasKana = true
            }
        }
        if (hasHangul) hits.add("KR")
        if (hasKana) hits.add("JP")

        val lower = raw.lowercase(Locale.ROOT)
        if (krCues.containsMatchIn(lower)) hits.add("KR")
        if (jpCues.containsMatchIn(lower)) hits.add("JP")
        if (gbCues.containsMatchIn(lower)) hits.add("GB")
        if (usCues.containsMatchIn(lower)) hits.add("US")
        if (idCues.containsMatchIn(lower)) hits.add("ID")
        return hits
    }
}
