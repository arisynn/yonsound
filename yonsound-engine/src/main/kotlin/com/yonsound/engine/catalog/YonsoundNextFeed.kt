package com.yonsound.engine.catalog

import com.yonsound.queue.awaitCatalogResponse
import com.yonsound.engine.core.YonsoundHttpException
import com.yonsound.engine.network.ClientProfileConfigs
import com.yonsound.engine.network.YonsoundClientVersions
import com.yonsound.engine.network.VisitorDataStore
import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.session.YonsoundAuthSigner
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.withHighResolutionArtwork
import com.yonsound.queue.MetrolistAutomixProvider
import com.yonsound.queue.MetrolistNextGateway
import com.yonsound.queue.NextPanelResponse
import com.yonsound.queue.QueueMoodOption
import com.yonsound.queue.QueueTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Metrolist-pattern YouTube Music InnerTube (`WEB_REMIX`) `next` client.
 *
 * Fetches watch-panel recommendations (`playlistPanelRenderer`), native `automixPreviewVideoRenderer`
 * chaining IDs, official `continuation` tokens (`nextRadioContinuationData` / `nextContinuationData`),
 * and native `chipCloudRenderer` mood/tuner chips.
 */
internal class YonsoundNextFeed(
    private val client: OkHttpClient = YonsoundHttp.defaultClient(),
    private val sessionProvider: () -> YonsoundSession? = { null },
    private val onResponseCookies: (YonsoundSession, List<String>) -> Unit = { _, _ -> },
    private val visitorDataSupplier: () -> String? = { runCatching { VisitorDataStore.get() }.getOrNull() }
) : MetrolistNextGateway {

    override suspend fun fetchNext(
        videoId: String?,
        playlistId: String?,
        continuation: String?,
        params: String?,
        tunerSetting: String?
    ): NextPanelResponse = withContext(Dispatchers.IO) {
        val session = sessionProvider()
        val overrides = ClientProfileConfigs.current[YouTubeClient.WEB_REMIX]
        val hl = YonsoundCatalogClient.defaultHl()
        val gl = YonsoundCatalogClient.defaultGl()

        val clientCtx = JSONObject()
            .put("clientName", CLIENT_NAME)
            .put("clientVersion", overrides?.clientVersion ?: CLIENT_VERSION)
            .put("hl", hl)
            .put("gl", gl)

        val visitorData = session?.visitorData?.takeIf { it.isNotBlank() }
            ?: visitorDataSupplier()?.takeIf { it.isNotBlank() }
        if (visitorData != null) {
            clientCtx.put("visitorData", visitorData)
        }

        val body = JSONObject()
            .put("context", JSONObject().put("client", clientCtx))
            .put("isAudioOnly", true)
            .put("enablePersistentPlaylistPanel", true)

        val effectiveContinuation = when {
            !continuation.isNullOrBlank() -> continuation
            params != null && params.startsWith(CONTINUATION_PARAM_PREFIX) ->
                params.removePrefix(CONTINUATION_PARAM_PREFIX).takeIf { it.isNotBlank() }
            else -> null
        }

        if (effectiveContinuation != null) {
            body.put("continuation", effectiveContinuation)
        } else {
            videoId?.takeIf { it.isNotBlank() }?.let { body.put("videoId", it) }
            playlistId?.takeIf { it.isNotBlank() }?.let { body.put("playlistId", it) }
            params?.takeIf { it.isNotBlank() }?.let { body.put("params", it) }
            tunerSetting?.takeIf { it.isNotBlank() }?.let { body.put("tunerSettingValue", it) }
        }

        val requestBuilder = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .header("User-Agent", overrides?.userAgent ?: USER_AGENT)
            .header("Origin", YonsoundAuthSigner.YTM_ORIGIN)
            .header("Referer", "${YonsoundAuthSigner.YTM_ORIGIN}/")
            .header("X-Origin", YonsoundAuthSigner.YTM_ORIGIN)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (visitorData != null) {
            requestBuilder.header("X-Goog-Visitor-Id", visitorData)
        }
        if (session != null) {
            requestBuilder
                .header("X-Goog-AuthUser", "0")
                .header("Cookie", session.cookieHeader)
                .header("Authorization", YonsoundAuthSigner.computeSapisidHash(session.sapisid))
        }

        client.newCall(requestBuilder.build()).awaitCatalogResponse { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw YonsoundHttpException("next", response.code)
            }
            if (session != null) {
                runCatching { onResponseCookies(session, response.headers("Set-Cookie")) }
            }
            parseNextResponse(JSONObject(raw))
        }
    }

    companion object {
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = YonsoundClientVersions.WEB_REMIX_VERSION
        private const val USER_AGENT = YonsoundClientVersions.WEB_REMIX_USER_AGENT
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        internal const val CONTINUATION_PARAM_PREFIX = "continuation:"
        private val rawVideoStatsPattern =
            Regex("""\b(views?|ditonton|x ditonton|subscribers?|penayangan|ago|yang lalu)\b""")
        private val slugInvalidChars = Regex("""[^a-z0-9]+""")

        /**
         * Pure deterministic parser for YouTube Music `next` responses.
         * Extracts:
         * - `playlistPanelVideoRenderer` (and `playlistPanelVideoWrapperRenderer`) tracks
         * - `automixPreviewVideoRenderer` (`playlistId`, `videoId`, `params`)
         * - `continuation` token (`nextRadioContinuationData` / `nextContinuationData` / `automixContinuationData`)
         * - `chipCloudRenderer` native mood/tuner chips (`chipCloudChipRenderer`)
         */
        fun parseNextResponse(root: JSONObject): NextPanelResponse {
            val tracks = mutableListOf<QueueTrack>()
            val seenTrackIds = HashSet<String>()
            var automixPlaylistId: String? = null
            var automixVideoId: String? = null
            var automixParams: String? = null
            var continuationToken: String? = null
            val moodChips = mutableListOf<QueueMoodOption>()
            val seenChipIds = HashSet<String>()

            walkJsonObjects(root) { obj ->
                // 1. Track entries (direct or wrapped)
                val panelItem = obj.optJSONObject("playlistPanelVideoRenderer")
                    ?: obj.optJSONObject("playlistPanelVideoWrapperRenderer")
                        ?.optJSONObject("primaryRenderer")
                        ?.optJSONObject("playlistPanelVideoRenderer")

                if (panelItem != null) {
                    parsePanelVideo(panelItem)?.let { track ->
                        if (seenTrackIds.add(track.id)) {
                            tracks += track
                        }
                    }
                }

                // 2. Automix chaining renderer (automixPreviewVideoRenderer)
                val automixPreview = obj.optJSONObject("automixPreviewVideoRenderer")
                if (automixPreview != null && automixPlaylistId == null) {
                    val contentNav = automixPreview.optJSONObject("content")
                        ?.optJSONObject("automixPlaylistVideoRenderer")
                        ?.optJSONObject("navigationEndpoint")
                        ?: automixPreview.optJSONObject("navigationEndpoint")
                    val watchPlaylist = contentNav?.optJSONObject("watchPlaylistEndpoint")
                    val watchEndpoint = contentNav?.optJSONObject("watchEndpoint")

                    val parsedPlaylistId = watchPlaylist?.optString("playlistId")?.takeIf { it.isNotBlank() }
                        ?: watchEndpoint?.optString("playlistId")?.takeIf { it.isNotBlank() }
                    val parsedVideoId = watchEndpoint?.optString("videoId")?.takeIf { it.isNotBlank() }
                        ?: watchPlaylist?.optString("videoId")?.takeIf { it.isNotBlank() }
                    val parsedParams = watchPlaylist?.optString("params")?.takeIf { it.isNotBlank() }
                        ?: watchEndpoint?.optString("params")?.takeIf { it.isNotBlank() }

                    if (parsedPlaylistId != null) {
                        automixPlaylistId = parsedPlaylistId
                        automixVideoId = parsedVideoId
                        automixParams = parsedParams
                    }
                }

                // 3. Continuation token (nextRadioContinuationData / nextContinuationData / automixContinuationData)
                if (continuationToken == null) {
                    val token = obj.optJSONObject("nextRadioContinuationData")?.optString("continuation")
                        ?.takeIf { it.isNotBlank() }
                        ?: obj.optJSONObject("nextContinuationData")?.optString("continuation")
                            ?.takeIf { it.isNotBlank() }
                        ?: obj.optJSONObject("automixContinuationData")?.optString("continuation")
                            ?.takeIf { it.isNotBlank() }
                    if (token != null) {
                        continuationToken = token
                    }
                }

                // 4. Native mood / tuner chips (chipCloudRenderer)
                val chipCloud = obj.optJSONObject("chipCloudRenderer")
                if (chipCloud != null) {
                    val chipsArr = chipCloud.optJSONArray("chips")
                    if (chipsArr != null) {
                        for (i in 0 until chipsArr.length()) {
                            val chip = chipsArr.optJSONObject(i)?.optJSONObject("chipCloudChipRenderer")
                                ?: continue
                            parseMoodChip(chip)?.let { parsedChip ->
                                if (seenChipIds.add(parsedChip.id)) {
                                    moodChips += parsedChip
                                }
                            }
                        }
                    }
                }
            }

            return NextPanelResponse(
                tracks = tracks,
                automixPlaylistId = automixPlaylistId,
                automixVideoId = automixVideoId,
                automixParams = automixParams,
                continuationToken = continuationToken,
                moodChips = moodChips
            )
        }

        private fun parsePanelVideo(item: JSONObject): QueueTrack? = parseCatalogItem {
            val videoId = item.optString("videoId").takeIf { it.length in 6..64 }
                ?: findFirstVideoId(item)
                ?: return@parseCatalogItem null
            val title = extractText(item.optJSONObject("title"))?.takeIf { it.isNotBlank() }
                ?: return@parseCatalogItem null
            val bylineObj = item.optJSONObject("shortBylineText")
                ?: item.optJSONObject("longBylineText")
            val byline = extractText(bylineObj).orEmpty()
            val artist = byline.split("•").firstOrNull()?.trim().orEmpty().ifBlank { "YouTube Music" }
            val album = extractMusicAlbum(item.optJSONObject("longBylineText"))
            val durationMs = parseDurationToMs(extractText(item.optJSONObject("lengthText")))
            val thumb = extractBestThumbnail(item.optJSONObject("thumbnail"))
            val explicit = hasExplicitBadge(item.optJSONArray("badges"))
            val officialMusic = isMusicPanelItem(item, byline)

            QueueTrack(
                id = videoId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                thumbnailUrl = thumb,
                isExplicit = explicit,
                isOfficialUpload = officialMusic,
                sourceProvider = MetrolistAutomixProvider.PROVIDER_ID
            )
        }

        private fun parseMoodChip(chip: JSONObject): QueueMoodOption? = parseCatalogItem {
            val label = extractText(chip.optJSONObject("text"))?.trim()?.takeIf { it.isNotBlank() }
                ?: return@parseCatalogItem null
            val isSelected = chip.optBoolean("isSelected", false)

            val nav = chip.optJSONObject("navigationEndpoint")
            val onTapped = chip.optJSONObject("onTapped")
            // Skip non-filter action chips like "Simpan" / "Save" (modalEndpoint / saveQueueToPlaylistCommand)
            if (isNonFilterActionEndpoint(nav) && isNonFilterActionEndpoint(onTapped)) {
                return@parseCatalogItem null
            }
            val params = extractChipParams(nav) ?: extractChipParams(onTapped)
            val playlistId = extractChipPlaylistId(nav) ?: extractChipPlaylistId(onTapped)
            if (params == null && playlistId == null) {
                return@parseCatalogItem null
            }

            val slug = label.lowercase(Locale.ROOT)
                .replace(slugInvalidChars, "_")
                .trim('_')
                .ifBlank { "mood" }
            val id = "chip_$slug"

            QueueMoodOption(
                id = id,
                label = label,
                params = params,
                isSelected = isSelected,
                playlistId = playlistId
            )
        }

        private fun isNonFilterActionEndpoint(endpoint: JSONObject?): Boolean {
            if (endpoint == null) return true
            return endpoint.has("modalEndpoint") || endpoint.has("saveQueueToPlaylistCommand")
        }

        private fun extractChipPlaylistId(endpoint: JSONObject?): String? {
            if (endpoint == null) return null
            val queueUpdate = endpoint.optJSONObject("queueUpdateCommand")
            if (queueUpdate != null) {
                val fetchCmd = queueUpdate.optJSONObject("fetchContentsCommand")
                fetchCmd?.optJSONObject("watchEndpoint")?.optString("playlistId")
                    ?.takeIf { it.isNotBlank() }?.let { return it }
                fetchCmd?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
                    ?.takeIf { it.isNotBlank() }?.let { return it }
            }
            endpoint.optJSONObject("watchEndpoint")?.optString("playlistId")
                ?.takeIf { it.isNotBlank() }?.let { return it }
            endpoint.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
                ?.takeIf { it.isNotBlank() }?.let { return it }
            var found: String? = null
            walkJsonObjects(endpoint) { nested ->
                if (found != null) return@walkJsonObjects
                nested.optJSONObject("watchEndpoint")?.optString("playlistId")
                    ?.takeIf { it.isNotBlank() }?.let { found = it; return@walkJsonObjects }
                nested.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
                    ?.takeIf { it.isNotBlank() }?.let { found = it }
            }
            return found
        }

        private fun extractChipParams(endpoint: JSONObject?): String? {
            if (endpoint == null) return null

            // queueUpdateCommand -> fetchContentsCommand -> watchEndpoint / watchPlaylistEndpoint -> params
            val queueUpdate = endpoint.optJSONObject("queueUpdateCommand")
            if (queueUpdate != null) {
                val fetchCmd = queueUpdate.optJSONObject("fetchContentsCommand")
                fetchCmd?.optJSONObject("watchEndpoint")?.optString("params")
                    ?.takeIf { it.isNotBlank() }?.let { return it }
                fetchCmd?.optJSONObject("watchPlaylistEndpoint")?.optString("params")
                    ?.takeIf { it.isNotBlank() }?.let { return it }
                fetchCmd?.optJSONObject("continuationCommand")?.optString("token")
                    ?.takeIf { it.isNotBlank() }?.let { return "$CONTINUATION_PARAM_PREFIX$it" }
            }

            // Direct watchEndpoint.params
            endpoint.optJSONObject("watchEndpoint")?.optString("params")
                ?.takeIf { it.isNotBlank() }?.let { return it }

            // Direct watchPlaylistEndpoint.params
            endpoint.optJSONObject("watchPlaylistEndpoint")?.optString("params")
                ?.takeIf { it.isNotBlank() }?.let { return it }

            // reloadContinuationData.continuation
            endpoint.optJSONObject("reloadContinuationData")?.optString("continuation")
                ?.takeIf { it.isNotBlank() }?.let { return "$CONTINUATION_PARAM_PREFIX$it" }

            // continuationCommand.token
            endpoint.optJSONObject("continuationCommand")?.optString("token")
                ?.takeIf { it.isNotBlank() }?.let { return "$CONTINUATION_PARAM_PREFIX$it" }

            // browseEndpoint.params
            endpoint.optJSONObject("browseEndpoint")?.optString("params")
                ?.takeIf { it.isNotBlank() }?.let { return it }

            // Deep scan for reloadContinuationData / queueUpdateCommand inside command wrappers
            var found: String? = null
            walkJsonObjects(endpoint) { nested ->
                if (found != null) return@walkJsonObjects
                nested.optJSONObject("watchEndpoint")?.optString("params")
                    ?.takeIf { it.isNotBlank() }?.let { found = it; return@walkJsonObjects }
                nested.optJSONObject("reloadContinuationData")?.optString("continuation")
                    ?.takeIf { it.isNotBlank() }?.let { found = "$CONTINUATION_PARAM_PREFIX$it"; return@walkJsonObjects }
                nested.optJSONObject("continuationCommand")?.optString("token")
                    ?.takeIf { it.isNotBlank() }?.let { found = "$CONTINUATION_PARAM_PREFIX$it" }
            }
            return found
        }

        private fun hasExplicitBadge(badges: JSONArray?): Boolean {
            if (badges == null) return false
            for (i in 0 until badges.length()) {
                val iconType = badges.optJSONObject(i)
                    ?.optJSONObject("musicInlineBadgeRenderer")
                    ?.optJSONObject("icon")
                    ?.optString("iconType")
                if (iconType == "MUSIC_EXPLICIT_BADGE") return true
            }
            return false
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
                        return true
                    }
                }
            }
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

        private fun extractText(obj: JSONObject?): String? {
            if (obj == null) return null
            obj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
            val runs = obj.optJSONArray("runs") ?: return null
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
            return sb.toString().takeIf { it.isNotBlank() }
        }

        private fun extractBestThumbnail(thumbObj: JSONObject?): String? {
            val arr = thumbObj?.optJSONArray("thumbnails") ?: return null
            var bestUrl: String? = null
            var bestWidth = -1
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val url = t.optString("url").takeIf { it.isNotBlank() } ?: continue
                val w = t.optInt("width", 0)
                if (w >= bestWidth) {
                    bestWidth = w
                    bestUrl = url
                }
            }
            return bestUrl.withHighResolutionArtwork()
        }

        private fun parseDurationToMs(text: String?): Long {
            if (text.isNullOrBlank()) return 0L
            val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
            return when (parts.size) {
                2 -> (parts[0] * 60 + parts[1]) * 1000L
                3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
                else -> 0L
            }
        }

        private fun findFirstVideoId(obj: JSONObject): String? {
            var found: String? = null
            walkJsonObjects(obj) { current ->
                if (found != null) return@walkJsonObjects
                val id = current.optString("videoId")
                if (id.length in 6..64 && !id.contains(' ')) {
                    found = id
                }
            }
            return found
        }

        private fun walkJsonObjects(node: Any?, visitor: (JSONObject) -> Unit) {
            when (node) {
                is JSONObject -> {
                    visitor(node)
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
