package com.yonsound.engine.catalog

import com.yonsound.queue.awaitCatalogResponse
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.core.YonsoundDiagnostics
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class YonsoundAccountProfile(
    val name: String?,
    val email: String?,
    val photoUrl: String?
)

/**
 * Authenticated YonSound catalog client using SAPISIDHASH cookies.
 * Syncs user playlists and Liked Music without requiring Google Play Services or microG.
 *
 * Delegates pure JSON parsing to [YonsoundBrowseParsers] and [YonsoundJsonHelpers].
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal class YonsoundCatalogClient(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    /** Set-Cookie dari respons yang memakai sesi akun; diserap agar salinan cookie tetap segar. */
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> }
) {
    suspend fun fetchAccountProfile(session: YonsoundSession): YonsoundAccountProfile =
        withContext(Dispatchers.IO) {
            val responseJson = postCatalogRequest("account/account_menu", JSONObject(), session)
            parseAccountProfile(responseJson)
        }

    /** Cek sesi secara sinkron (dipanggil dari jalur resolve). Melempar [YonsoundHttpException] bila ditolak. */
    internal fun probeAccount(session: YonsoundSession): YonsoundAccountProfile {
        val endpoint = "account/account_menu"
        val call = catalogRequestCall(endpoint, JSONObject(), session, defaultHl(), defaultGl())
        return call.execute().use { parseAccountProfile(parseResponse(it, endpoint, session)) }
    }

    suspend fun fetchLibraryPlaylists(session: YonsoundSession): List<PlaylistItem> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("browseId", "FEmusic_liked_playlists")
            val responseJson = postCatalogRequest("browse", body, session)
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
        var responseJson = postCatalogRequest("browse", JSONObject().put("browseId", normalizedBrowseId), session)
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
                postCatalogRequest("browse", JSONObject().put("continuation", nextToken), session)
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
     * Best-effort YouTube Music like / unlike sync via catalog `like/like` or `like/removelike`.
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
        postCatalogRequest(endpoint, body, session)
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
        val responseJson = postCatalogRequest("browse/edit_playlist", body, session)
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
            val responseJson = runCatching { postCatalogRequest("next", body, session) }.getOrNull() ?: continue
            val tracks = parseNextRadioTracks(responseJson).take(bounded)
            if (tracks.any { it.id != videoId }) return@withContext tracks
        }
        emptyList()
    }

    suspend fun fetchHomeFeedBundle(
        session: YonsoundSession? = null,
        quickPicksLimit: Int = 24,
        albumsLimit: Int = 12,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): Pair<List<TrackItem>, List<AlbumItem>> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", "FEmusic_home")
        val responseJson = postCatalogRequest("browse", body, session, defaultGl = gl, defaultHl = hl)
        val picks = parseHomeQuickPicks(responseJson).take(quickPicksLimit.coerceAtLeast(1))
        val albums = parseHomeAlbums(responseJson).take(albumsLimit.coerceAtLeast(1))
        picks to albums
    }

    suspend fun fetchHomeQuickPicks(
        session: YonsoundSession? = null,
        limit: Int = 24,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", "FEmusic_home")
        val responseJson = postCatalogRequest("browse", body, session, defaultGl = gl, defaultHl = hl)
        parseHomeQuickPicks(responseJson).take(limit.coerceAtLeast(1))
    }

    suspend fun fetchHomeAlbums(
        session: YonsoundSession? = null,
        limit: Int = 12,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): List<AlbumItem> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", "FEmusic_home")
        val responseJson = postCatalogRequest("browse", body, session, defaultGl = gl, defaultHl = hl)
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
        val responseJson = postCatalogRequest("search", body, session, defaultGl = gl, defaultHl = hl)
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

        suspend fun attemptBrowse(
            targetBrowseId: String,
            attemptSession: YonsoundSession?,
            attemptGl: String,
            attemptHl: String
        ): Pair<List<TrackItem>, String?> {
            val root = postCatalogRequest(
                "browse",
                JSONObject().put("browseId", targetBrowseId),
                attemptSession,
                defaultGl = attemptGl,
                defaultHl = attemptHl
            )
            val albumCover = YonsoundBrowseParsers.extractHeaderThumbnail(root) ?: album.thumbnailUrl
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
                    val olakRoot = postCatalogRequest(
                        "browse",
                        JSONObject().put("browseId", vlBrowseId),
                        attemptSession,
                        defaultGl = attemptGl,
                        defaultHl = attemptHl
                    )
                    val olakCover = YonsoundBrowseParsers.extractHeaderThumbnail(olakRoot) ?: albumCover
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

            // Secondary catalog fallback: `next` endpoint for the extracted OLAK5uy_ playlist
            val nextTracks = try {
                val nextBody = JSONObject()
                    .put("playlistId", olakId.removePrefix("VL"))
                    .put("isAudioOnly", true)
                    .put("enablePersistentPlaylistPanel", true)
                val nextRoot = postCatalogRequest(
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
        val root = postCatalogRequest("browse", body, session = session, defaultHl = "en")
        val parsed = parseArtistProfile(root, fallbackArtist = artist)
        val shelf = findArtistSongShelf(root)
        val playlistId = shelf?.let(::artistSongPlaylistId)
        val fullTracks = if (playlistId != null && parsed.popularTracks.size < trackLimit) {
            val expanded = try {
                val playlist = postCatalogRequest("browse", JSONObject().put("browseId", playlistId), session = session)
                var tracks = emptyList<TrackItem>()
                YonsoundJsonHelpers.walkJsonObjects(playlist) { obj ->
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

    /**
     * Fetches ONLY `FEmusic_explore` (hot artists, new releases, hot albums, explore songs)
     * without duplicating `FEmusic_charts` requests (ECC-2).
     */
    suspend fun fetchExploreFeed(
        session: YonsoundSession? = null,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): DiscoverFeed = withContext(Dispatchers.IO) {
        val effectiveGl = if (gl.equals("ZZ", ignoreCase = true)) "US" else gl.uppercase(Locale.ROOT)
        val exploreJson = try {
            postCatalogRequest(
                "browse",
                JSONObject().put("browseId", "FEmusic_explore"),
                session,
                defaultGl = effectiveGl,
                defaultHl = hl
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val exploreFeed = exploreJson?.let(::parseDiscoverFeed) ?: DiscoverFeed()
        DiscoverFeed(
            hotArtists = exploreFeed.hotArtists.distinctBy { it.id }.take(16),
            hotSongs = exploreFeed.hotSongs.distinctBy { it.id }.take(24),
            newReleases = exploreFeed.newReleases.distinctBy { it.id }.take(14),
            hotAlbums = exploreFeed.hotAlbums.distinctBy { it.id }.take(14)
        )
    }

    suspend fun fetchDiscoverFeed(
        session: YonsoundSession? = null,
        gl: String = defaultGl(),
        hl: String = defaultHl()
    ): DiscoverFeed = withContext(Dispatchers.IO) {
        val exploreFeed = fetchExploreFeed(session = session, gl = gl, hl = hl)
        val chartsJson = try {
            postChartsBrowse(gl.uppercase(Locale.ROOT), session, hl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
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
                    val plJson = postCatalogRequest(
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
            postCatalogRequest(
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

    private suspend fun postChartsBrowse(
        regionCode: String,
        session: YonsoundSession?,
        hl: String
    ): JSONObject {
        val effectiveGl = if (regionCode == "ZZ") "US" else regionCode
        val body = JSONObject()
            .put("browseId", "FEmusic_charts")
            .put("formData", JSONObject().put("selectedValues", JSONArray().put(regionCode)))
        return runCatching {
            postCatalogRequest("browse", body, session, defaultGl = effectiveGl, defaultHl = hl)
        }.getOrElse {
            postCatalogRequest(
                "browse",
                JSONObject().put("browseId", "FEmusic_charts"),
                session,
                defaultGl = effectiveGl,
                defaultHl = hl
            )
        }
    }

    private suspend fun postCatalogRequest(
        endpoint: String,
        extraBody: JSONObject,
        session: YonsoundSession?,
        defaultHl: String = defaultHl(),
        defaultGl: String = defaultGl()
    ): JSONObject {
        val call = catalogRequestCall(endpoint, extraBody, session, defaultHl, defaultGl)
        return when (endpoint) {
            "search", "next" -> call.awaitCatalogResponse { parseResponse(it, endpoint, session) }
            else -> call.execute().use { parseResponse(it, endpoint, session) }
        }
    }

    private fun catalogRequestCall(
        endpoint: String,
        extraBody: JSONObject,
        session: YonsoundSession?,
        defaultHl: String,
        defaultGl: String
    ): okhttp3.Call {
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

        return client.newCall(requestBuilder.build())
    }

    private fun parseResponse(response: okhttp3.Response, endpoint: String, session: YonsoundSession?): JSONObject {
        val raw = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw YonsoundHttpException(endpoint, response.code)
        if (session != null) {
            runCatching { onResponseCookies(session, response.headers("Set-Cookie")) }
        }
        return JSONObject(raw)
    }

    companion object {
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = YonsoundClientVersions.WEB_REMIX_VERSION
        private const val SEARCH_PARAMS_ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
        private const val USER_AGENT = YonsoundClientVersions.WEB_REMIX_USER_AGENT
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal val SUPPORTED_CHART_REGIONS = YonsoundJsonHelpers.SUPPORTED_CHART_REGIONS

        internal fun defaultHl(): String = YonsoundJsonHelpers.defaultHl()
        internal fun defaultGl(): String = YonsoundJsonHelpers.defaultGl()
        internal fun normalizeChartRegion(regionCode: String): String =
            YonsoundJsonHelpers.normalizeChartRegion(regionCode)

        internal fun chartMetadataForRegion(regionCode: String): Pair<String, String> =
            YonsoundJsonHelpers.chartMetadataForRegion(regionCode)

        internal fun isLikedMusicPlaylist(browseId: String?, title: String? = null): Boolean =
            YonsoundJsonHelpers.isLikedMusicPlaylist(browseId, title)

        internal fun extractBrowseContinuationToken(root: JSONObject): String? =
            YonsoundBrowseParsers.extractBrowseContinuationToken(root)

        internal fun extractChartSongPlaylistId(root: JSONObject): String? =
            YonsoundBrowseParsers.extractChartSongPlaylistId(root)

        internal fun parseArtistProfile(root: JSONObject, fallbackArtist: ArtistItem): ArtistProfile =
            YonsoundBrowseParsers.parseArtistProfile(root, fallbackArtist)

        internal fun parseDiscoverFeed(root: JSONObject): DiscoverFeed =
            YonsoundBrowseParsers.parseDiscoverFeed(root)

        internal fun findArtistSongShelf(root: JSONObject): JSONObject? =
            YonsoundBrowseParsers.findArtistSongShelf(root)

        internal fun artistSongPlaylistId(shelf: JSONObject): String? =
            YonsoundBrowseParsers.artistSongPlaylistId(shelf)

        internal fun parseAccountProfile(root: JSONObject): YonsoundAccountProfile =
            YonsoundBrowseParsers.parseAccountProfile(root)

        internal fun parseLibraryPlaylists(root: JSONObject): List<PlaylistItem> =
            YonsoundBrowseParsers.parseLibraryPlaylists(root)

        internal fun parsePlaylistTracks(root: JSONObject, availableOnly: Boolean = false): List<TrackItem> =
            YonsoundBrowseParsers.parsePlaylistTracks(root, availableOnly)

        internal fun parseNextRadioTracks(root: JSONObject): List<TrackItem> =
            YonsoundBrowseParsers.parseNextRadioTracks(root)

        internal fun parseSearchAlbums(root: JSONObject): List<AlbumItem> =
            YonsoundBrowseParsers.parseSearchAlbums(root)

        internal fun parseHomeAlbums(root: JSONObject): List<AlbumItem> =
            YonsoundBrowseParsers.parseHomeAlbums(root)

        internal fun extractAlbumOlakPlaylistId(root: JSONObject): String? =
            YonsoundBrowseParsers.extractAlbumOlakPlaylistId(root)

        internal fun parseHomeQuickPicks(root: JSONObject): List<TrackItem> =
            YonsoundBrowseParsers.parseHomeQuickPicks(root)

        internal fun parseDurationToMs(text: String?): Long =
            YonsoundJsonHelpers.parseDurationToMs(text)
    }
}
