package com.yonsound.engine.catalog

import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.withHighResolutionArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

internal data class YonsoundAccountProfile(
    val name: String?,
    val email: String?,
    val photoUrl: String?
)

/**
 * Authenticated YonSound catalog client using SAPISIDHASH cookies.
 * Syncs user playlists and Liked Music without requiring Google Play Services or microG.
 */
internal class YonsoundCatalogClient(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    /** Set-Cookie dari respons yang memakai sesi akun; diserap agar salinan cookie tetap segar. */
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> }
) {
    suspend fun fetchAccountProfile(session: YonsoundSession): YonsoundAccountProfile =
        withContext(Dispatchers.IO) {
            val responseJson = postInnerTube("account/account_menu", JSONObject(), session)
            parseAccountProfile(responseJson)
        }

    /** Cek sesi secara sinkron (dipanggil dari jalur resolve). Melempar [YonsoundHttpException] bila ditolak. */
    internal fun probeAccount(session: YonsoundSession): YonsoundAccountProfile =
        parseAccountProfile(postInnerTube("account/account_menu", JSONObject(), session))

    suspend fun fetchLibraryPlaylists(session: YonsoundSession): List<PlaylistItem> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("browseId", "FEmusic_liked_playlists")
            val responseJson = postInnerTube("browse", body, session)
            parseLibraryPlaylists(responseJson)
        }

    suspend fun fetchPlaylistTracks(
        session: YonsoundSession,
        browseId: String,
        maxPages: Int = 10
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val normalizedBrowseId = if (browseId.startsWith("VL") || browseId == "FEmusic_liked_videos") {
            browseId
        } else {
            "VL$browseId"
        }
        val collected = mutableListOf<TrackItem>()
        val seenIds = HashSet<String>()
        val seenTokens = HashSet<String>()
        var responseJson = postInnerTube("browse", JSONObject().put("browseId", normalizedBrowseId), session)
        var page = 0
        val maxPageCount = maxPages.coerceAtLeast(1)
        while (page < maxPageCount) {
            for (track in parsePlaylistTracks(responseJson)) {
                if (seenIds.add(track.id)) {
                    collected += track
                }
            }
            val nextToken = extractBrowseContinuationToken(responseJson)
                ?.takeIf { it.isNotBlank() && seenTokens.add(it) }
                ?: break
            responseJson = try {
                postInnerTube("browse", JSONObject().put("continuation", nextToken), session)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                break
            }
            page++
        }
        collected
    }

    /**
     * Best-effort YouTube Music like / unlike sync via InnerTube `like/like` or `like/removelike`.
     */
    suspend fun setLikeStatus(
        videoId: String,
        liked: Boolean,
        session: YonsoundSession
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return@withContext false
        val endpoint = if (liked) "like/like" else "like/removelike"
        val body = JSONObject().put("target", JSONObject().put("videoId", cleanId))
        postInnerTube(endpoint, body, session)
        true
    }

    suspend fun addTrackToRemotePlaylist(
        session: YonsoundSession,
        remotePlaylistId: String,
        videoId: String
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanPlaylistId = remotePlaylistId.removePrefix("VL")
        val action = JSONObject()
            .put("action", "ACTION_ADD_VIDEO")
            .put("addedVideoId", videoId)
        val body = JSONObject()
            .put("playlistId", cleanPlaylistId)
            .put("actions", JSONArray().put(action))
        val responseJson = postInnerTube("browse/edit_playlist", body, session)
        responseJson.optString("status") == "STATUS_SUCCEEDED"
    }

    suspend fun fetchRadioTracks(
        videoId: String,
        session: YonsoundSession? = null,
        limit: Int = 30,
        playlistPrefixes: List<String> = listOf("RDAMVM", "RD")
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val bounded = limit.coerceAtLeast(1)
        for (prefix in playlistPrefixes) {
            val body = JSONObject()
                .put("videoId", videoId)
                .put("playlistId", "$prefix$videoId")
                .put("isAudioOnly", true)
                .put("enablePersistentPlaylistPanel", true)
            val responseJson = runCatching { postInnerTube("next", body, session) }.getOrNull() ?: continue
            val tracks = parseNextRadioTracks(responseJson).take(bounded)
            if (tracks.any { it.id != videoId }) return@withContext tracks
        }
        emptyList()
    }

    suspend fun fetchHomeQuickPicks(
        session: YonsoundSession? = null,
        limit: Int = 24,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", "FEmusic_home")
        val responseJson = postInnerTube("browse", body, session, defaultGl = gl, defaultHl = hl)
        parseHomeQuickPicks(responseJson).take(limit.coerceAtLeast(1))
    }

    suspend fun fetchHomeAlbums(
        session: YonsoundSession? = null,
        limit: Int = 12,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<AlbumItem> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", "FEmusic_home")
        val responseJson = postInnerTube("browse", body, session, defaultGl = gl, defaultHl = hl)
        parseHomeAlbums(responseJson).take(limit.coerceAtLeast(1))
    }

    suspend fun searchAlbums(
        query: String,
        limit: Int = 16,
        session: YonsoundSession? = null,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<AlbumItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return@withContext emptyList()
        val body = JSONObject()
            .put("query", trimmed)
            .put("params", SEARCH_PARAMS_ALBUMS)
        val responseJson = postInnerTube("search", body, session, defaultGl = gl, defaultHl = hl)
        parseSearchAlbums(responseJson).take(limit)
    }

    suspend fun fetchAlbumTracks(
        album: AlbumItem,
        limit: Int = 100,
        session: YonsoundSession? = null,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (limit <= 0 || album.id.isBlank()) return@withContext emptyList()
        val browseId = when {
            album.id.startsWith("MPREb_") || album.id.startsWith("VL") -> album.id
            album.id.startsWith("OLAK5uy_") || album.id.startsWith("PL") -> "VL${album.id}"
            else -> album.id
        }

        var lastError: Exception? = null
        var anyCleanResponse = false

        fun normalizeAlbumTracks(raw: List<TrackItem>, albumCover: String?): List<TrackItem> =
            raw.map { track ->
                track.copy(
                    artist = if (track.artist.isBlank() || track.artist == "YouTube Music") album.artist else track.artist,
                    album = track.album ?: album.title,
                    thumbnailUrl = track.thumbnailUrl ?: albumCover,
                    isOfficialUpload = true
                )
            }.take(limit)

        fun attemptBrowse(
            targetBrowseId: String,
            attemptSession: YonsoundSession?,
            attemptGl: String,
            attemptHl: String
        ): Pair<List<TrackItem>, String?> {
            val root = postInnerTube(
                "browse",
                JSONObject().put("browseId", targetBrowseId),
                attemptSession,
                defaultGl = attemptGl,
                defaultHl = attemptHl
            )
            val albumCover = extractHeaderThumbnail(root) ?: album.thumbnailUrl
            val parsed = parsePlaylistTracks(root, availableOnly = true)
                .ifEmpty { parsePlaylistTracks(root, availableOnly = false) }
            if (parsed.isNotEmpty()) {
                anyCleanResponse = true
                return normalizeAlbumTracks(parsed, albumCover) to null
            }

            // Fallback: extract OLAK5uy_ audioPlaylistId / playlistId from MPREb_ response and browse VL<olakId>
            val olakId = extractAlbumOlakPlaylistId(root)
            if (olakId.isNullOrBlank()) {
                anyCleanResponse = true
                return emptyList<TrackItem>() to null
            }

            var subAttemptFailed = false
            val vlBrowseId = if (olakId.startsWith("VL")) olakId else "VL$olakId"
            if (vlBrowseId != targetBrowseId) {
                val olakTracks = try {
                    val olakRoot = postInnerTube(
                        "browse",
                        JSONObject().put("browseId", vlBrowseId),
                        attemptSession,
                        defaultGl = attemptGl,
                        defaultHl = attemptHl
                    )
                    val olakCover = extractHeaderThumbnail(olakRoot) ?: albumCover
                    val rawOlak = parsePlaylistTracks(olakRoot, availableOnly = true)
                        .ifEmpty { parsePlaylistTracks(olakRoot, availableOnly = false) }
                    normalizeAlbumTracks(rawOlak, olakCover)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    subAttemptFailed = true
                    lastError = error
                    emptyList()
                }
                if (olakTracks.isNotEmpty()) {
                    anyCleanResponse = true
                    return olakTracks to olakId
                }
            }

            // Secondary InnerTube fallback: `next` endpoint for the extracted OLAK5uy_ playlist
            val nextTracks = try {
                val nextBody = JSONObject()
                    .put("playlistId", olakId.removePrefix("VL"))
                    .put("isAudioOnly", true)
                    .put("enablePersistentPlaylistPanel", true)
                val nextRoot = postInnerTube(
                    "next",
                    nextBody,
                    attemptSession,
                    defaultGl = attemptGl,
                    defaultHl = attemptHl
                )
                normalizeAlbumTracks(parseNextRadioTracks(nextRoot), albumCover)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                subAttemptFailed = true
                lastError = error
                emptyList()
            }
            if (nextTracks.isNotEmpty()) {
                anyCleanResponse = true
                return nextTracks to olakId
            }

            if (!subAttemptFailed) {
                anyCleanResponse = true
            }
            return emptyList<TrackItem>() to olakId
        }

        // Attempt 1: with caller's session & locale
        var discoveredOlakId: String? = null
        val primaryTracks = try {
            val (tracks, olak) = attemptBrowse(browseId, session, gl, hl)
            if (!olak.isNullOrBlank()) discoveredOlakId = olak
            tracks
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            lastError = error
            emptyList()
        }
        if (primaryTracks.isNotEmpty()) return@withContext primaryTracks

        // Attempt 2: automatic anonymous retry (US/en) when authenticated attempt failed/empty
        // or when a localized anonymous browse yielded empty/failed.
        val shouldRetryAnonymous = session != null ||
            !gl.equals("US", ignoreCase = true) ||
            !hl.equals("en", ignoreCase = true)
        if (shouldRetryAnonymous) {
            val anonymousTracks = try {
                val (tracks, olak) = attemptBrowse(browseId, null, "US", "en")
                if (!olak.isNullOrBlank() && discoveredOlakId == null) discoveredOlakId = olak
                tracks
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                emptyList()
            }
            if (anonymousTracks.isNotEmpty()) return@withContext anonymousTracks

            // If Attempt 1 uncovered an OLAK5uy_ id that Attempt 2 did not see, try browsing it anonymously
            val olak = discoveredOlakId
            if (!olak.isNullOrBlank()) {
                val vlId = if (olak.startsWith("VL")) olak else "VL$olak"
                if (vlId != browseId) {
                    val olakFallback = try {
                        val (tracks, _) = attemptBrowse(vlId, null, "US", "en")
                        tracks
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        lastError = error
                        emptyList()
                    }
                    if (olakFallback.isNotEmpty()) return@withContext olakFallback
                }
            }
        }

        if (!anyCleanResponse && lastError != null) {
            throw lastError!!
        }
        emptyList()
    }

    suspend fun fetchArtistTracks(artist: ArtistItem, limit: Int): List<TrackItem> =
        fetchArtistProfile(artist, trackLimit = limit).popularTracks.take(limit.coerceAtLeast(0))

    suspend fun fetchArtistProfile(
        artist: ArtistItem,
        trackLimit: Int = 50,
        session: YonsoundSession? = null
    ): ArtistProfile = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", artist.id)
        val root = postInnerTube("browse", body, session = session, defaultHl = "en")
        val parsed = parseArtistProfile(root, fallbackArtist = artist)
        val shelf = findArtistSongShelf(root)
        val playlistId = shelf?.let(::artistSongPlaylistId)
        val fullTracks = if (playlistId != null && parsed.popularTracks.size < trackLimit) {
            val expanded = try {
                val playlist = postInnerTube("browse", JSONObject().put("browseId", playlistId), session = session)
                var tracks = emptyList<TrackItem>()
                walkJsonObjects(playlist) { obj ->
                    val playlistShelf = obj.optJSONObject("musicPlaylistShelfRenderer")
                    if (tracks.isEmpty() && playlistShelf != null) {
                        tracks = parsePlaylistTracks(playlistShelf, availableOnly = true)
                    }
                }
                tracks
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (parsed.popularTracks.isEmpty()) throw error
                YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, error, CLIENT_NAME)
                emptyList()
            }
            (parsed.popularTracks + expanded).distinctBy { it.id }.take(trackLimit.coerceAtLeast(1))
        } else {
            parsed.popularTracks.take(trackLimit.coerceAtLeast(1))
        }
        parsed.copy(popularTracks = fullTracks)
    }

    suspend fun fetchDiscoverFeed(
        session: YonsoundSession? = null,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): DiscoverFeed = withContext(Dispatchers.IO) {
        val effectiveGl = if (gl.equals("ZZ", ignoreCase = true)) "US" else gl.uppercase(Locale.ROOT)
        val exploreJson = runCatching {
            postInnerTube("browse", JSONObject().put("browseId", "FEmusic_explore"), session, defaultGl = effectiveGl, defaultHl = hl)
        }.getOrNull()
        val chartsJson = runCatching {
            postChartsBrowse(gl.uppercase(Locale.ROOT), session, hl)
        }.getOrNull()

        val exploreFeed = exploreJson?.let(::parseDiscoverFeed) ?: DiscoverFeed()
        val chartsFeed = chartsJson?.let(::parseDiscoverFeed) ?: DiscoverFeed()

        DiscoverFeed(
            hotArtists = (chartsFeed.hotArtists + exploreFeed.hotArtists).distinctBy { it.id }.take(16),
            hotSongs = (chartsFeed.hotSongs + exploreFeed.hotSongs).distinctBy { it.id }.take(24),
            newReleases = (exploreFeed.newReleases + chartsFeed.newReleases).distinctBy { it.id }.take(14),
            hotAlbums = (exploreFeed.hotAlbums + chartsFeed.hotAlbums).distinctBy { it.id }.take(14)
        )
    }

    /**
     * Fetches Top Songs chart for a specific region code (`ZZ` Global, `US`, `GB`, `KR`, `JP`, `ID`).
     */
    suspend fun fetchRegionChart(
        regionCode: String,
        session: YonsoundSession? = null,
        hl: String = defaultHl(),
        limit: Int = 50
    ): ChartPlaylist = withContext(Dispatchers.IO) {
        val code = normalizeChartRegion(regionCode)
        val (title, subtitle) = chartMetadataForRegion(code)
        val effectiveGl = if (code == "ZZ") "US" else code
        val chartsJson = runCatching { postChartsBrowse(code, session, hl) }.getOrNull()
        var tracks = chartsJson?.let(::parseDiscoverFeed)?.hotSongs.orEmpty()

        // If the charts overview only linked to a chart playlist (common on WEB_REMIX), expand it.
        if (tracks.size < 8 && chartsJson != null) {
            val chartPlaylistId = extractChartSongPlaylistId(chartsJson)
            if (!chartPlaylistId.isNullOrBlank()) {
                val expanded = runCatching {
                    val plJson = postInnerTube(
                        "browse",
                        JSONObject().put("browseId", chartPlaylistId),
                        session,
                        defaultGl = effectiveGl,
                        defaultHl = hl
                    )
                    parsePlaylistTracks(plJson, availableOnly = true)
                        .map { it.copy(isOfficialUpload = true) }
                }.getOrDefault(emptyList())
                if (expanded.isNotEmpty()) {
                    tracks = (tracks + expanded).distinctBy { it.id }
                }
            }
        }

        ChartPlaylist(
            id = "chart_${code.lowercase(Locale.ROOT)}",
            regionCode = code,
            title = title,
            subtitle = subtitle,
            tracks = tracks.distinctBy { it.id }.take(limit.coerceAtLeast(1))
        )
    }

    suspend fun fetchNewReleasesSongs(
        session: YonsoundSession? = null,
        hl: String = defaultHl(),
        gl: String = "US",
        limit: Int = 35
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val json = runCatching {
            postInnerTube(
                "browse",
                JSONObject().put("browseId", "FEmusic_new_releases"),
                session,
                defaultGl = gl,
                defaultHl = hl
            )
        }.getOrNull() ?: return@withContext emptyList()
        val parsed = parseDiscoverFeed(json)
        parsed.hotSongs.distinctBy { it.id }.take(limit.coerceAtLeast(1))
    }

    private fun postChartsBrowse(
        regionCode: String,
        session: YonsoundSession?,
        hl: String
    ): JSONObject {
        val effectiveGl = if (regionCode == "ZZ") "US" else regionCode
        val body = JSONObject()
            .put("browseId", "FEmusic_charts")
            .put("formData", JSONObject().put("selectedValues", JSONArray().put(regionCode)))
        return runCatching {
            postInnerTube("browse", body, session, defaultGl = effectiveGl, defaultHl = hl)
        }.getOrElse {
            postInnerTube(
                "browse",
                JSONObject().put("browseId", "FEmusic_charts"),
                session,
                defaultGl = effectiveGl,
                defaultHl = hl
            )
        }
    }

    private fun postInnerTube(
        endpoint: String,
        extraBody: JSONObject,
        session: YonsoundSession?,
        defaultHl: String = defaultHl(),
        defaultGl: String = defaultGl()
    ): JSONObject {
        val overrides = ClientProfileConfigs.current[YouTubeClient.WEB_REMIX]
        val clientCtx = JSONObject()
            .put("clientName", CLIENT_NAME)
            .put("clientVersion", overrides?.clientVersion ?: CLIENT_VERSION)
            .put("hl", defaultHl)
            .put("gl", defaultGl)
        session?.visitorData?.let { clientCtx.put("visitorData", it) }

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
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = YonsoundClientVersions.WEB_REMIX_VERSION
        private const val SEARCH_PARAMS_ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
        private const val USER_AGENT = YonsoundClientVersions.WEB_REMIX_USER_AGENT
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val artistSongShelfTitles = setOf("songs", "top songs", "top tracks", "popular songs", "lagu", "lagu populer")
        private val artistAlbumShelfTitles = setOf("albums", "album")
        private val artistSingleShelfTitles = setOf("singles", "singles & eps", "singles and eps", "single & ep", "singel")

        internal val SUPPORTED_CHART_REGIONS = listOf(
            "ZZ", "ID", "US", "GB", "KR", "JP", "PH", "TH", "MY", "IN", "AU", "BR", "DE", "FR"
        )

        internal fun defaultHl(): String {
            val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
            return when {
                lang.isBlank() -> "en"
                lang == "in" -> "id"
                else -> lang
            }
        }

        internal fun defaultGl(): String {
            val country = Locale.getDefault().country.uppercase(Locale.ROOT)
            return if (country.length == 2 && country.all { it in 'A'..'Z' }) country else "US"
        }

        internal fun normalizeChartRegion(regionCode: String): String {
            val code = regionCode.trim().uppercase(Locale.ROOT)
            return if (code in SUPPORTED_CHART_REGIONS) code else "ZZ"
        }

        internal fun chartMetadataForRegion(regionCode: String): Pair<String, String> = when (normalizeChartRegion(regionCode)) {
            "ZZ" -> "YouTube Music Global Charts" to "Global"
            "ID" -> "Indonesia Top 50" to "Indonesia"
            "US" -> "USA Top 50" to "United States"
            "GB" -> "UK Top 50" to "United Kingdom"
            "KR" -> "South Korea Top 50" to "K-Pop • Korea"
            "JP" -> "Japan Top 50" to "J-Pop • Japan"
            "PH" -> "Philippines Top 50" to "Philippines"
            "TH" -> "Thailand Top 50" to "Thailand"
            "MY" -> "Malaysia Top 50" to "Malaysia"
            "IN" -> "India Top 50" to "India"
            "AU" -> "Australia Top 50" to "Australia"
            "BR" -> "Brazil Top 50" to "Brazil"
            "DE" -> "Germany Top 50" to "Germany"
            "FR" -> "France Top 50" to "France"
            else -> "YouTube Music Global Charts" to "Global"
        }

        /**
         * Detects YouTube Music's auto-generated "Liked Music" / "Musik yang Disukai" playlist IDs
         * (`VLLM`, `LM`, `FEmusic_liked_videos`, `VL` + `LM`, or matching title with `LM`/`VLLM` prefix).
         */
        internal fun isLikedMusicPlaylist(browseId: String?, title: String? = null): Boolean {
            val raw = browseId?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                val clean = raw.removePrefix("ytm_").trim()
                val stripped = clean.removePrefix("VL")
                if (clean.equals("VLLM", ignoreCase = true) ||
                    clean.equals("LM", ignoreCase = true) ||
                    clean.equals("FEmusic_liked_videos", ignoreCase = true) ||
                    stripped.equals("LM", ignoreCase = true) ||
                    stripped.equals("FEmusic_liked_videos", ignoreCase = true)
                ) {
                    return true
                }
                if ((clean.startsWith("LM", ignoreCase = true) || clean.startsWith("VLLM", ignoreCase = true)) &&
                    !title.isNullOrBlank()
                ) {
                    val lowerTitle = title.trim().lowercase(Locale.ROOT)
                    if (lowerTitle == "liked music" || lowerTitle == "musik yang disukai" || lowerTitle == "liked videos") {
                        return true
                    }
                }
            }
            return false
        }

        /**
         * Extracts the next browse continuation token for paginated playlists (>100 tracks).
         */
        internal fun extractBrowseContinuationToken(root: JSONObject): String? {
            var token: String? = null
            walkJsonObjects(root) { obj ->
                if (token != null) return@walkJsonObjects
                obj.optJSONObject("nextContinuationData")
                    ?.optString("continuation")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { token = it; return@walkJsonObjects }
                obj.optJSONObject("continuationItemRenderer")
                    ?.optJSONObject("continuationEndpoint")
                    ?.optJSONObject("continuationCommand")
                    ?.optString("token")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { token = it }
            }
            return token
        }

        /**
         * Finds the Top Songs / Top Chart playlist `browseId` inside a `FEmusic_charts` response.
         */
        internal fun extractChartSongPlaylistId(root: JSONObject): String? {
            var bestSongPlaylistId: String? = null
            var fallbackPlaylistId: String? = null
            walkJsonObjects(root) { obj ->
                val twoRow = obj.optJSONObject("musicTwoRowItemRenderer")
                if (twoRow != null) {
                    val browseId = twoRow.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        ?.takeIf { it.startsWith("VLPL") || it.startsWith("VLOLAK") }
                    if (browseId != null) {
                        val title = extractText(twoRow.optJSONObject("title")).orEmpty().lowercase(Locale.ROOT)
                        if (bestSongPlaylistId == null &&
                            (title.contains("top songs") || title.contains("lagu teratas") || title.contains("top 100") || title.contains("music videos"))
                        ) {
                            bestSongPlaylistId = browseId
                        }
                        if (fallbackPlaylistId == null) {
                            fallbackPlaylistId = browseId
                        }
                    }
                }
                val carousel = obj.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null && bestSongPlaylistId == null) {
                    val header = carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    val headerTitle = extractText(header?.optJSONObject("title")).orEmpty().lowercase(Locale.ROOT)
                    val moreId = header?.optJSONObject("moreContentButton")
                        ?.optJSONObject("buttonRenderer")
                        ?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        ?.takeIf { it.startsWith("VLPL") || it.startsWith("VLOLAK") }
                    if (moreId != null &&
                        (headerTitle.contains("top songs") || headerTitle.contains("lagu teratas") || headerTitle.contains("trending"))
                    ) {
                        bestSongPlaylistId = moreId
                    }
                }
            }
            return bestSongPlaylistId ?: fallbackPlaylistId
        }

        internal fun parseArtistProfile(root: JSONObject, fallbackArtist: ArtistItem): ArtistProfile {
            var resolvedName = fallbackArtist.name
            var bannerUrl: String? = null
            var monthlyListeners: String? = null

            val headerObj = root.optJSONObject("header")
            if (headerObj != null) {
                val header = headerObj.optJSONObject("musicImmersiveHeaderRenderer")
                    ?: headerObj.optJSONObject("musicVisualHeaderRenderer")
                    ?: headerObj.optJSONObject("musicHeaderRenderer")
                if (header != null) {
                    extractText(header.optJSONObject("title"))?.takeIf { it.isNotBlank() }?.let { resolvedName = it }
                    bannerUrl = extractBestThumbnail(
                        header.optJSONObject("thumbnail")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                            ?: header.optJSONObject("foregroundThumbnail")
                                ?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")
                    )
                    monthlyListeners = extractText(header.optJSONObject("monthlyListenerCount"))
                        ?: header.optJSONObject("subscriptionButton")
                            ?.optJSONObject("subscribeButtonRenderer")
                            ?.let { btn ->
                                extractText(btn.optJSONObject("longSubscriberCountText"))
                                    ?: extractText(btn.optJSONObject("subscriberCountText"))
                                    ?: extractText(btn.optJSONObject("shortSubscriberCountText"))
                            }
                }
            }

            val songShelf = findArtistSongShelf(root)
            val popularTracks = if (songShelf != null) {
                parsePlaylistTracks(songShelf, availableOnly = true).map { t ->
                    if (t.artist.isBlank() || t.artist == "YouTube Music") t.copy(artist = resolvedName) else t
                }
            } else {
                emptyList()
            }

            val albums = mutableListOf<AlbumItem>()
            val singles = mutableListOf<AlbumItem>()
            val seenAlbumIds = HashSet<String>()
            var explicitLatest: AlbumItem? = null

            walkJsonObjects(root.optJSONObject("contents")) { obj ->
                val carousel = obj.optJSONObject("musicCarouselShelfRenderer") ?: return@walkJsonObjects
                val headerTitle = carousel.optJSONObject("header")
                    ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    ?.optJSONObject("title")
                    ?.let(::extractText)
                    ?.lowercase(Locale.ROOT)
                    ?.trim()
                    .orEmpty()

                val isAlbums = headerTitle in artistAlbumShelfTitles
                val isSingles = headerTitle in artistSingleShelfTitles
                val isLatest = headerTitle.contains("latest") || headerTitle.contains("terbaru")
                if (!isAlbums && !isSingles && !isLatest) return@walkJsonObjects

                val contentsArr = carousel.optJSONArray("contents") ?: return@walkJsonObjects
                for (i in 0 until contentsArr.length()) {
                    val twoRow = contentsArr.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                    val browseId = twoRow.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        ?.takeIf { it.isNotBlank() }
                        ?: continue
                    val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: continue
                    val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty()
                    val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                    val year = parts.lastOrNull { it.matches(Regex("\\d{4}")) }
                    val inferredType = when {
                        parts.any { it.equals("EP", ignoreCase = true) } -> "EP"
                        parts.any { it.equals("Single", ignoreCase = true) || it.equals("Singel", ignoreCase = true) } -> "Single"
                        parts.any { it.equals("Album", ignoreCase = true) } -> "Album"
                        isSingles -> "Single"
                        else -> "Album"
                    }
                    val thumb = extractBestThumbnail(
                        twoRow.optJSONObject("thumbnailRenderer")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                    )
                    val item = AlbumItem(
                        id = browseId,
                        title = title,
                        artist = resolvedName,
                        year = year,
                        thumbnailUrl = thumb,
                        type = inferredType
                    )
                    if (isLatest && explicitLatest == null) {
                        explicitLatest = item
                    } else if (seenAlbumIds.add(browseId)) {
                        if (isSingles) singles += item else albums += item
                    }
                }
            }

            val latestRelease = explicitLatest ?: (albums + singles).maxWithOrNull(
                compareBy<AlbumItem> { it.year?.toIntOrNull() ?: 0 }
                    .thenByDescending { if (it.type == "Album") 1 else 0 }
            )

            val resolvedArtist = fallbackArtist.copy(
                name = resolvedName,
                thumbnailUrl = fallbackArtist.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: bannerUrl
                    ?: popularTracks.firstOrNull()?.thumbnailUrl
            )

            return ArtistProfile(
                artist = resolvedArtist,
                bannerUrl = bannerUrl ?: resolvedArtist.thumbnailUrl,
                monthlyListeners = monthlyListeners,
                latestRelease = latestRelease,
                popularTracks = popularTracks,
                albums = albums,
                singlesAndEps = singles
            )
        }

        internal fun parseDiscoverFeed(root: JSONObject): DiscoverFeed {
            val hotArtists = mutableListOf<ArtistItem>()
            val seenArtists = HashSet<String>()
            val newReleases = mutableListOf<AlbumItem>()
            val hotAlbums = mutableListOf<AlbumItem>()
            val seenReleaseIds = HashSet<String>()
            val seenAlbumIds = HashSet<String>()

            // Parse tracks across explore / charts shelves
            val hotSongs = parseHomeQuickPicks(root)

            // Parse shelves for artists, new releases, and hot albums
            walkJsonObjects(root.optJSONObject("contents") ?: root) { obj ->
                // 1. Carousel shelves
                val carousel = obj.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val shelfTitle = carousel.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")
                        ?.let(::extractText)
                        ?.lowercase(Locale.ROOT)
                        .orEmpty()
                    val isNewReleaseShelf = shelfTitle.contains("new") ||
                        shelfTitle.contains("baru") ||
                        shelfTitle.contains("rilis") ||
                        shelfTitle.contains("release")
                    val itemsArr = carousel.optJSONArray("contents")
                    if (itemsArr != null) {
                        for (i in 0 until itemsArr.length()) {
                            val itemObj = itemsArr.optJSONObject(i) ?: continue
                            val twoRow = itemObj.optJSONObject("musicTwoRowItemRenderer")
                            if (twoRow != null) {
                                val browse = twoRow.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                                val browseId = browse?.optString("browseId").orEmpty()
                                val pageType = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
                                    ?.optJSONObject("browseEndpointContextMusicConfig")
                                    ?.optString("pageType")
                                    .orEmpty()
                                val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: continue
                                val thumb = extractBestThumbnail(
                                    twoRow.optJSONObject("thumbnailRenderer")
                                        ?.optJSONObject("musicThumbnailRenderer")
                                        ?.optJSONObject("thumbnail")
                                )
                                if (browseId.startsWith("UC") || pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                                    if (browseId.isNotBlank() && seenArtists.add(browseId)) {
                                        hotArtists += ArtistItem(id = browseId, name = title, thumbnailUrl = thumb)
                                    }
                                } else if (browseId.startsWith("MPREb_") || pageType == "MUSIC_PAGE_TYPE_ALBUM") {
                                    val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty()
                                    val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                                    val year = parts.lastOrNull { it.matches(Regex("\\d{4}")) }
                                    val typeWords = setOf("album", "single", "ep", "single/ep", "singel")
                                    val typeLabel = parts.firstOrNull { it.lowercase(Locale.ROOT) in typeWords }
                                    val artistName = parts.firstOrNull { p ->
                                        p.lowercase(Locale.ROOT) !in typeWords && !p.matches(Regex("\\d{4}"))
                                    }.orEmpty().ifBlank { "YouTube Music" }
                                    val album = AlbumItem(
                                        id = browseId,
                                        title = title,
                                        artist = artistName,
                                        year = year,
                                        thumbnailUrl = thumb,
                                        type = typeLabel ?: "Album"
                                    )
                                    if (isNewReleaseShelf) {
                                        if (seenReleaseIds.add(browseId)) newReleases += album
                                    } else {
                                        if (seenAlbumIds.add(browseId)) hotAlbums += album
                                    }
                                }
                            }
                            // Responsive list artist rows (e.g., Top Artists chart!)
                            val listRow = itemObj.optJSONObject("musicResponsiveListItemRenderer")
                            if (listRow != null) {
                                val browse = listRow.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                                val browseId = browse?.optString("browseId").orEmpty()
                                val pageType = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
                                    ?.optJSONObject("browseEndpointContextMusicConfig")
                                    ?.optString("pageType")
                                    .orEmpty()
                                if (browseId.startsWith("UC") || pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                                    val flexCols = listRow.optJSONArray("flexColumns")
                                    val name = flexCols?.optJSONObject(0)
                                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                        ?.optJSONObject("text")
                                        ?.let(::extractText)
                                        ?.takeIf { it.isNotBlank() }
                                    val thumb = extractBestThumbnail(
                                        listRow.optJSONObject("thumbnail")
                                            ?.optJSONObject("musicThumbnailRenderer")
                                            ?.optJSONObject("thumbnail")
                                    )
                                    if (name != null && browseId.isNotBlank() && seenArtists.add(browseId)) {
                                        hotArtists += ArtistItem(id = browseId, name = name, thumbnailUrl = thumb)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ensure hotAlbums also has fallback from newReleases or parseHomeAlbums
            val mergedAlbums = if (hotAlbums.isNotEmpty()) hotAlbums else {
                parseHomeAlbums(root).filterNot { it.id in seenReleaseIds }
            }

            return DiscoverFeed(
                hotArtists = hotArtists,
                hotSongs = hotSongs,
                newReleases = newReleases,
                hotAlbums = mergedAlbums
            )
        }

        internal fun findArtistSongShelf(root: JSONObject): JSONObject? {
            var songs: JSONObject? = null
            walkJsonObjects(root.optJSONObject("contents")) { obj ->
                val shelf = obj.optJSONObject("musicShelfRenderer") ?: return@walkJsonObjects
                val title = extractText(shelf.optJSONObject("title"))?.lowercase(Locale.ROOT)
                if (songs == null && title != null && title in artistSongShelfTitles) {
                    songs = shelf
                }
            }
            return songs
        }

        internal fun artistSongPlaylistId(shelf: JSONObject): String? {
            val titleEndpoint = shelf.optJSONObject("title")?.optJSONArray("runs")
                ?.optJSONObject(0)?.optJSONObject("navigationEndpoint")
            return sequenceOf(titleEndpoint, shelf.optJSONObject("bottomEndpoint"))
                .mapNotNull { it?.optJSONObject("browseEndpoint")?.optString("browseId") }
                .firstOrNull { it.startsWith("VL") }
        }

        internal fun parseAccountProfile(root: JSONObject): YonsoundAccountProfile {
            var name: String? = null
            var email: String? = null
            var photo: String? = null
            walkJsonObjects(root) { obj ->
                if (obj.has("activeAccountHeaderRenderer")) {
                    val header = obj.optJSONObject("activeAccountHeaderRenderer") ?: return@walkJsonObjects
                    name = extractText(header.optJSONObject("accountName")) ?: name
                    email = extractText(header.optJSONObject("email"))
                        ?: extractText(header.optJSONObject("channelHandle"))
                        ?: email
                    photo = extractBestThumbnail(header.optJSONObject("accountPhoto")) ?: photo
                }
            }
            return YonsoundAccountProfile(name = name, email = email, photoUrl = photo)
        }

        internal fun parseLibraryPlaylists(root: JSONObject): List<PlaylistItem> {
            val found = LinkedHashMap<String, PlaylistItem>()
            val now = System.currentTimeMillis()
            walkJsonObjects(root) { obj ->
                val twoRow = obj.optJSONObject("musicTwoRowItemRenderer")
                if (twoRow != null) {
                    val browseId = twoRow.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optString("browseId")
                        .orEmpty()
                    if (browseId.startsWith("VL") || browseId == "FEmusic_liked_videos") {
                        val title = extractText(twoRow.optJSONObject("title")).orEmpty()
                        if (title.isNotBlank() && !found.containsKey(browseId)) {
                            val subtitle = extractText(twoRow.optJSONObject("subtitle"))
                            val thumb = extractBestThumbnail(
                                twoRow.optJSONObject("thumbnailRenderer")
                                    ?.optJSONObject("musicThumbnailRenderer")
                                    ?.optJSONObject("thumbnail")
                            )
                            found[browseId] = PlaylistItem(
                                id = "ytm_$browseId",
                                title = title,
                                subtitle = subtitle,
                                thumbnailUrl = thumb,
                                tracks = emptyList(),
                                source = PlaylistSource.YOUTUBE_MUSIC,
                                remoteId = browseId,
                                updatedAtEpochMs = now
                            )
                        }
                    }
                }
            }
            return found.values.toList()
        }

        internal fun parsePlaylistTracks(root: JSONObject, availableOnly: Boolean = false): List<TrackItem> {
            val tracks = mutableListOf<TrackItem>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val item = obj.optJSONObject("musicResponsiveListItemRenderer") ?: return@walkJsonObjects
                if (availableOnly &&
                    item.optString("musicItemRendererDisplayPolicy") == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"
                ) {
                    return@walkJsonObjects
                }
                val videoId = item.optJSONObject("playlistItemData")?.optString("videoId")
                    ?.takeIf { it.isNotBlank() }
                    ?: findFirstVideoId(item)
                    ?: return@walkJsonObjects
                if (!seen.add(videoId)) return@walkJsonObjects

                val flexCols = item.optJSONArray("flexColumns") ?: return@walkJsonObjects
                val title = flexCols.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.let(::extractText)
                    ?.takeIf { it.isNotBlank() }
                    ?: return@walkJsonObjects

                val artistRaw = flexCols.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.let(::extractText)
                    .orEmpty()
                val artist = artistRaw.split("•").firstOrNull()?.trim().orEmpty().ifBlank { "YouTube Music" }

                var durationMs = 0L
                val fixedCols = item.optJSONArray("fixedColumns")
                if (fixedCols != null) {
                    for (i in 0 until fixedCols.length()) {
                        val text = fixedCols.optJSONObject(i)
                            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                            ?.optJSONObject("text")
                            ?.let(::extractText)
                        val parsed = parseDurationToMs(text)
                        if (parsed > 0L) {
                            durationMs = parsed
                            break
                        }
                    }
                }
                if (durationMs == 0L && artistRaw.contains("•")) {
                    durationMs = parseDurationToMs(artistRaw.substringAfterLast("•").trim())
                }
                if (durationMs == 0L) {
                    for (i in 1 until flexCols.length()) {
                        val colText = flexCols.optJSONObject(i)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")
                            ?.let(::extractText)
                            ?: continue
                        val parts = colText.split("•")
                        for (part in parts) {
                            val parsed = parseDurationToMs(part.trim())
                            if (parsed > 0L) {
                                durationMs = parsed
                                break
                            }
                        }
                        if (durationMs > 0L) break
                    }
                }

                val thumb = extractBestThumbnail(
                    item.optJSONObject("thumbnail")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                )

                tracks += TrackItem(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    thumbnailUrl = thumb
                )
            }
            return tracks
        }

        internal fun parseNextRadioTracks(root: JSONObject): List<TrackItem> {
            val tracks = mutableListOf<TrackItem>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val item = obj.optJSONObject("playlistPanelVideoRenderer") ?: return@walkJsonObjects
                val videoId = item.optString("videoId").takeIf { it.length in 6..64 }
                    ?: findFirstVideoId(item)
                    ?: return@walkJsonObjects
                if (!seen.add(videoId)) return@walkJsonObjects

                val title = extractText(item.optJSONObject("title"))
                    ?.takeIf { it.isNotBlank() }
                    ?: return@walkJsonObjects
                val bylineObj = item.optJSONObject("shortBylineText")
                    ?: item.optJSONObject("longBylineText")
                val byline = extractText(bylineObj).orEmpty()
                val artist = byline.split("•").firstOrNull()?.trim().orEmpty().ifBlank { "YouTube Music" }
                val album = extractMusicAlbum(item.optJSONObject("longBylineText"))
                val durationMs = parseDurationToMs(extractText(item.optJSONObject("lengthText")))
                val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
                val officialMusic = isMusicPanelItem(item, byline)

                tracks += TrackItem(
                    id = videoId,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    thumbnailUrl = thumb,
                    isOfficialUpload = officialMusic
                )
            }
            return tracks
        }

        private fun isMusicPanelItem(item: JSONObject, byline: String): Boolean {
            val videoType = item.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optJSONObject("watchEndpointMusicSupportedConfigs")
                ?.optJSONObject("watchEndpointMusicConfig")
                ?.optString("musicVideoType")
                .orEmpty()
            if (videoType == "MUSIC_VIDEO_TYPE_ATV" || videoType == "MUSIC_VIDEO_TYPE_OMV") {
                return true
            }
            var hasMusicPage = false
            for (key in listOf("shortBylineText", "longBylineText")) {
                val runs = item.optJSONObject(key)?.optJSONArray("runs") ?: continue
                for (i in 0 until runs.length()) {
                    val pageType = runs.optJSONObject(i)
                        ?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?.optJSONObject("browseEndpointContextSupportedConfigs")
                        ?.optJSONObject("browseEndpointContextMusicConfig")
                        ?.optString("pageType")
                    if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_ALBUM") {
                        hasMusicPage = true
                        break
                    }
                }
                if (hasMusicPage) break
            }
            if (hasMusicPage) return true
            val lower = byline.lowercase(Locale.ROOT)
            val looksLikeRawVideoStats = rawVideoStatsPattern.containsMatchIn(lower)
            return !looksLikeRawVideoStats
        }

        private fun extractMusicAlbum(longByline: JSONObject?): String? {
            val runs = longByline?.optJSONArray("runs") ?: return null
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val pageType = run.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")
                if (pageType == "MUSIC_PAGE_TYPE_ALBUM") {
                    return run.optString("text").takeIf { it.isNotBlank() }
                }
            }
            return null
        }

        private val rawVideoStatsPattern = Regex("""\b(views?|ditonton|x ditonton|subscribers?|penayangan|ago|yang lalu)\b""")

        internal fun parseSearchAlbums(root: JSONObject): List<AlbumItem> {
            val albums = mutableListOf<AlbumItem>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val item = obj.optJSONObject("musicResponsiveListItemRenderer") ?: return@walkJsonObjects
                val browseId = item.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")
                    ?.takeIf { it.startsWith("MPREb_") || it.startsWith("OLAK5uy_") }
                    ?: return@walkJsonObjects
                if (!seen.add(browseId)) return@walkJsonObjects

                val flexCols = item.optJSONArray("flexColumns") ?: return@walkJsonObjects
                val title = flexCols.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.let(::extractText)
                    ?.takeIf { it.isNotBlank() }
                    ?: return@walkJsonObjects

                val metaText = flexCols.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.let(::extractText)
                    .orEmpty()
                val parts = metaText.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                val year = parts.lastOrNull { it.matches(Regex("\\d{4}")) }
                val typeWords = setOf("album", "single", "ep", "single/ep", "singel")
                val artist = parts.firstOrNull { part ->
                    part.lowercase(Locale.ROOT) !in typeWords && !part.matches(Regex("\\d{4}"))
                }.orEmpty().ifBlank { "YouTube Music" }

                val thumb = extractBestThumbnail(
                    item.optJSONObject("thumbnail")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                )
                albums += AlbumItem(
                    id = browseId,
                    title = title,
                    artist = artist,
                    year = year,
                    thumbnailUrl = thumb
                )
            }
            return albums
        }

        internal fun parseHomeAlbums(root: JSONObject): List<AlbumItem> {
            val albums = mutableListOf<AlbumItem>()
            val seen = HashSet<String>()
            walkJsonObjects(root) { obj ->
                val twoRow = obj.optJSONObject("musicTwoRowItemRenderer") ?: return@walkJsonObjects
                val browse = twoRow.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    ?: return@walkJsonObjects
                val browseId = browse.optString("browseId")
                val pageType = browse.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")
                    .orEmpty()
                if (!browseId.startsWith("MPREb_") && pageType != "MUSIC_PAGE_TYPE_ALBUM") return@walkJsonObjects
                if (browseId.isBlank() || !seen.add(browseId)) return@walkJsonObjects

                val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: return@walkJsonObjects
                val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty()
                val parts = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                val year = parts.lastOrNull { it.matches(Regex("\\d{4}")) }
                val typeWords = setOf("album", "single", "ep", "single/ep", "singel")
                val artist = parts.firstOrNull { part ->
                    part.lowercase(Locale.ROOT) !in typeWords && !part.matches(Regex("\\d{4}"))
                }.orEmpty().ifBlank { "YouTube Music" }

                val thumb = extractBestThumbnail(
                    twoRow.optJSONObject("thumbnailRenderer")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                )
                albums += AlbumItem(
                    id = browseId,
                    title = title,
                    artist = artist,
                    year = year,
                    thumbnailUrl = thumb
                )
            }
            return albums
        }

        private val olakIdRegex = Regex("""OLAK5uy_[A-Za-z0-9_-]{8,}""")

        /**
         * Recursively extracts the album's `OLAK5uy_...` audioPlaylistId / playlistId from an
         * `MPREb_` browse response, prioritizing the album header/playButton/microformat and
         * skipping related-album carousel shelves.
         */
        internal fun extractAlbumOlakPlaylistId(root: JSONObject): String? {
            fun findInNode(node: Any?, skipCarousels: Boolean): String? {
                var audioPlaylistId: String? = null
                var playlistId: String? = null
                var browseOlakId: String? = null
                var urlOlakId: String? = null

                fun visit(current: Any?) {
                    when (current) {
                        is JSONObject -> {
                            if (audioPlaylistId == null) {
                                current.optString("audioPlaylistId").trim()
                                    .takeIf { it.startsWith("OLAK5uy_") }
                                    ?.let { audioPlaylistId = it }
                            }
                            if (playlistId == null) {
                                current.optString("playlistId").trim()
                                    .takeIf { it.startsWith("OLAK5uy_") }
                                    ?.let { playlistId = it }
                            }
                            if (browseOlakId == null) {
                                val rawBrowse = current.optString("browseId").trim()
                                when {
                                    rawBrowse.startsWith("VLOLAK5uy_") -> browseOlakId = rawBrowse.removePrefix("VL")
                                    rawBrowse.startsWith("OLAK5uy_") -> browseOlakId = rawBrowse
                                }
                            }
                            if (urlOlakId == null) {
                                val canonical = current.optString("urlCanonical").ifBlank { current.optString("url") }
                                if (canonical.contains("OLAK5uy_")) {
                                    urlOlakId = olakIdRegex.find(canonical)?.value
                                }
                            }
                            val keys = current.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                if (skipCarousels && key == "musicCarouselShelfRenderer") continue
                                visit(current.opt(key))
                            }
                        }
                        is JSONArray -> {
                            for (i in 0 until current.length()) {
                                visit(current.opt(i))
                            }
                        }
                    }
                }

                visit(node)
                return audioPlaylistId ?: playlistId ?: browseOlakId ?: urlOlakId
            }

            // 1. Top-level header (legacy musicDetailHeaderRenderer)
            root.optJSONObject("header")?.let { header ->
                findInNode(header, skipCarousels = true)?.let { return it }
            }

            // 2. Two-column responsive album header (modern WEB_REMIX layout)
            var headerCandidate: String? = null
            walkJsonObjects(root) { obj ->
                if (headerCandidate != null) return@walkJsonObjects
                val header = obj.optJSONObject("musicResponsiveHeaderRenderer")
                    ?: obj.optJSONObject("musicDetailHeaderRenderer")
                    ?: return@walkJsonObjects
                headerCandidate = findInNode(header, skipCarousels = true)
            }
            if (headerCandidate != null) return headerCandidate

            // 3. Microformat canonical URL
            root.optJSONObject("microformat")?.let { microformat ->
                findInNode(microformat, skipCarousels = true)?.let { return it }
            }

            // 4. General browse body excluding related-album carousel shelves
            return findInNode(root, skipCarousels = true)
        }

        private fun extractHeaderThumbnail(root: JSONObject): String? {
            var best: String? = null
            walkJsonObjects(root.optJSONObject("header") ?: root) { obj ->
                if (best != null) return@walkJsonObjects
                val header = obj.optJSONObject("musicDetailHeaderRenderer")
                    ?: obj.optJSONObject("musicResponsiveHeaderRenderer")
                    ?: return@walkJsonObjects
                best = extractBestThumbnail(
                    header.optJSONObject("thumbnail")
                        ?.optJSONObject("croppedSquareThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                        ?: header.optJSONObject("thumbnail")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                )
            }
            return best
        }

        internal fun parseHomeQuickPicks(root: JSONObject): List<TrackItem> {
            val tracks = mutableListOf<TrackItem>()
            val seen = HashSet<String>()
            // 1. Standard musicResponsiveListItemRenderer entries (Quick Picks shelf)
            for (track in parsePlaylistTracks(root)) {
                if (seen.add(track.id)) {
                    tracks += track.copy(isOfficialUpload = true)
                }
            }
            // 2. Fallback: musicTwoRowItemRenderer entries that point directly to a watchEndpoint
            walkJsonObjects(root) { obj ->
                val twoRow = obj.optJSONObject("musicTwoRowItemRenderer") ?: return@walkJsonObjects
                val videoId = twoRow.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")
                    ?.takeIf { it.length in 6..64 }
                    ?: return@walkJsonObjects
                if (!seen.add(videoId)) return@walkJsonObjects
                val title = extractText(twoRow.optJSONObject("title"))?.takeIf { it.isNotBlank() } ?: return@walkJsonObjects
                val subtitle = extractText(twoRow.optJSONObject("subtitle")).orEmpty()
                val artist = subtitle.split("•").firstOrNull()?.trim().orEmpty().ifBlank { "YouTube Music" }
                val thumb = extractBestThumbnail(
                    twoRow.optJSONObject("thumbnailRenderer")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                )
                tracks += TrackItem(
                    id = videoId,
                    title = title,
                    artist = artist,
                    durationMs = 0L,
                    thumbnailUrl = thumb,
                    isOfficialUpload = true
                )
            }
            return tracks
        }

        internal fun parseDurationToMs(text: String?): Long {
            if (text.isNullOrBlank()) return 0L
            val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
            return when (parts.size) {
                2 -> (parts[0] * 60L + parts[1]) * 1000L
                3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
                else -> 0L
            }
        }

        private fun findFirstVideoId(obj: JSONObject): String? {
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
            textObj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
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
                val width = t.optInt("width", 0)
                val area = width.toLong() * t.optInt("height", 1)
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
