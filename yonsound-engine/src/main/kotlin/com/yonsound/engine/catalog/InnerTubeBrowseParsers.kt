package com.yonsound.engine.catalog

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.artistAlbumShelfTitles
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.artistSingleShelfTitles
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.artistSongShelfTitles
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.extractBestThumbnail
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.extractText
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.findFirstVideoId
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.olakIdRegex
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.parseDurationToMs
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.rawVideoStatsPattern
import com.yonsound.engine.catalog.InnerTubeJsonHelpers.walkJsonObjects
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pure-JVM InnerTube JSON response parsers for [YonsoundCatalogClient]:
 * account menu, library playlists, playlist tracks, `next` radio panels,
 * artist profiles, album browse, discover/charts, and home quick picks.
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object InnerTubeBrowseParsers {

    fun extractBrowseContinuationToken(root: JSONObject): String? {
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

    fun extractChartSongPlaylistId(root: JSONObject): String? {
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

    fun parseArtistProfile(root: JSONObject, fallbackArtist: ArtistItem): ArtistProfile {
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

    fun parseDiscoverFeed(root: JSONObject): DiscoverFeed {
        val hotArtists = mutableListOf<ArtistItem>()
        val seenArtists = HashSet<String>()
        val newReleases = mutableListOf<AlbumItem>()
        val hotAlbums = mutableListOf<AlbumItem>()
        val seenReleaseIds = HashSet<String>()
        val seenAlbumIds = HashSet<String>()

        val hotSongs = parseHomeQuickPicks(root)

        walkJsonObjects(root.optJSONObject("contents") ?: root) { obj ->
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

    fun findArtistSongShelf(root: JSONObject): JSONObject? {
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

    fun artistSongPlaylistId(shelf: JSONObject): String? {
        val titleEndpoint = shelf.optJSONObject("title")?.optJSONArray("runs")
            ?.optJSONObject(0)?.optJSONObject("navigationEndpoint")
        return sequenceOf(titleEndpoint, shelf.optJSONObject("bottomEndpoint"))
            .mapNotNull { it?.optJSONObject("browseEndpoint")?.optString("browseId") }
            .firstOrNull { it.startsWith("VL") }
    }

    fun parseAccountProfile(root: JSONObject): YonsoundAccountProfile {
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

    fun parseLibraryPlaylists(root: JSONObject): List<PlaylistItem> {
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

    fun parsePlaylistTracks(root: JSONObject, availableOnly: Boolean = false): List<TrackItem> {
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

    fun parseNextRadioTracks(root: JSONObject): List<TrackItem> {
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
        return !rawVideoStatsPattern.containsMatchIn(lower)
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

    fun parseSearchAlbums(root: JSONObject): List<AlbumItem> {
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

    fun parseHomeAlbums(root: JSONObject): List<AlbumItem> {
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

    fun extractAlbumOlakPlaylistId(root: JSONObject): String? {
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

        root.optJSONObject("header")?.let { header ->
            findInNode(header, skipCarousels = true)?.let { return it }
        }

        var headerCandidate: String? = null
        walkJsonObjects(root) { obj ->
            if (headerCandidate != null) return@walkJsonObjects
            val header = obj.optJSONObject("musicResponsiveHeaderRenderer")
                ?: obj.optJSONObject("musicDetailHeaderRenderer")
                ?: return@walkJsonObjects
            headerCandidate = findInNode(header, skipCarousels = true)
        }
        if (headerCandidate != null) return headerCandidate

        root.optJSONObject("microformat")?.let { microformat ->
            findInNode(microformat, skipCarousels = true)?.let { return it }
        }

        return findInNode(root, skipCarousels = true)
    }

    fun extractHeaderThumbnail(root: JSONObject): String? {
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

    fun parseHomeQuickPicks(root: JSONObject): List<TrackItem> {
        val tracks = mutableListOf<TrackItem>()
        val seen = HashSet<String>()
        for (track in parsePlaylistTracks(root)) {
            if (seen.add(track.id)) {
                tracks += track.copy(isOfficialUpload = true)
            }
        }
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
}
