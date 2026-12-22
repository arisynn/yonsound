package com.yonsound.engine.catalog

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.MoodGenreChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundJsonHelpers.extractBestThumbnail
import com.yonsound.engine.radio.RadioFilter
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pure-JVM YonSound catalog JSON response parsers for [YonsoundSmartFeed]:
 * search suggestions, top result card, rich home shelves, moods/genres chips,
 * filtered search tracks/artists/albums, and continuation tokens.
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object SmartFeedParsers {
    private val statsNoiseRegex = Regex(
        """(?i)\b(\d+[.,]?\d*\s*(?:k|m|b|rb|jt|juta|ribu)?\s*(?:plays?|views?|listeners?|subscribers?|monthly|ditonton|kali diputar|pendengar|pelanggan))\b"""
    )
    private val yearRegex = Regex("""^\d{4}$""")
    private val songTypeWords = setOf("song", "lagu", "video", "music video")
    private val albumTypeWords = setOf("album", "single", "singel", "ep", "single/ep")
    private val artistTypeWords = setOf("artist", "artis", "musician", "musisi")

    fun parseSearchSuggestions(root: JSONObject): List<String> {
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

    fun parseTopResult(root: JSONObject): SearchTopResult? {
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

    fun parseRichHomeFeed(root: JSONObject): RichHomeFeed {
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

    fun parseMoodsAndGenres(root: JSONObject): List<MoodGenreChip> {
        val chips = mutableListOf<MoodGenreChip>()
        val seen = HashSet<String>()
        walkJsonObjects(root) { obj ->
            val navBtn = obj.optJSONObject("musicNavigationButtonRenderer") ?: return@walkJsonObjects
            val title = extractText(navBtn.optJSONObject("buttonText"))
                ?.takeIf { it.isNotBlank() }
                ?: return@walkJsonObjects
            val lower = title.lowercase(Locale.ROOT)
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

    fun parseSearchTracks(root: JSONObject, catalogSongs: Boolean): List<TrackItem> =
        searchRows(root).mapNotNull { row ->
            parseCatalogItem {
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

    fun parseSearchArtists(root: JSONObject): List<ArtistItem> =
        searchRows(root).mapNotNull { row ->
            parseCatalogItem {
                val id = rowBrowse(row)?.optString("browseId")?.takeIf { it.startsWith("UC") }
                    ?: return@parseCatalogItem null
                val name = extractText(flexText(row, 0)) ?: return@parseCatalogItem null
                ArtistItem(id = id, name = name, thumbnailUrl = rowThumbnail(row))
            }
        }

    fun parseSearchAlbums(root: JSONObject): List<AlbumItem> =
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

    fun parseContinuation(root: JSONObject): String? {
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

    fun parsePlaylistTitle(root: JSONObject): String? {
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

    fun parseRelatedBrowseId(root: JSONObject): String? {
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

    fun parseAlbumPlaylistId(root: JSONObject): String? {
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
