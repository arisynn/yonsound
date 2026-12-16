package com.yonsound.engine.catalog

import com.yonsound.engine.api.ThumbnailVariants
import com.yonsound.engine.core.withHighResolutionArtwork
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Low-level pure-JVM InnerTube JSON traversal & metadata helpers shared by catalog parsers.
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object InnerTubeJsonHelpers {
    val SUPPORTED_CHART_REGIONS = listOf(
        "ZZ", "ID", "US", "GB", "KR", "JP", "PH", "TH", "MY", "IN", "AU", "BR", "DE", "FR"
    )

    val artistSongShelfTitles = setOf("songs", "top songs", "top tracks", "popular songs", "lagu", "lagu populer")
    val artistAlbumShelfTitles = setOf("albums", "album")
    val artistSingleShelfTitles = setOf("singles", "singles & eps", "singles and eps", "single & ep", "singel")
    val rawVideoStatsPattern = Regex("""\b(views?|ditonton|x ditonton|subscribers?|penayangan|ago|yang lalu)\b""")
    val olakIdRegex = Regex("""OLAK5uy_[A-Za-z0-9_-]{8,}""")

    fun defaultHl(): String {
        val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return when {
            lang.isBlank() -> "en"
            lang == "in" -> "id"
            else -> lang
        }
    }

    fun defaultGl(): String {
        val country = Locale.getDefault().country.uppercase(Locale.ROOT)
        return if (country.length == 2 && country.all { it in 'A'..'Z' }) country else "US"
    }

    fun normalizeChartRegion(regionCode: String): String {
        val code = regionCode.trim().uppercase(Locale.ROOT)
        return if (code in SUPPORTED_CHART_REGIONS) code else "ZZ"
    }

    fun chartMetadataForRegion(regionCode: String): Pair<String, String> = when (normalizeChartRegion(regionCode)) {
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

    fun isLikedMusicPlaylist(browseId: String?, title: String? = null): Boolean {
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

    fun parseDurationToMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    fun findFirstVideoId(obj: JSONObject): String? {
        var found: String? = null
        walkJsonObjects(obj) { child ->
            if (found != null) return@walkJsonObjects
            val watch = child.optJSONObject("watchEndpoint")
            val id = watch?.optString("videoId")?.takeIf { it.length in 6..64 }
            if (id != null) found = id
        }
        return found
    }

    fun extractText(textObj: JSONObject?): String? {
        if (textObj == null) return null
        textObj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = textObj.optJSONArray("runs") ?: return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    fun extractBestThumbnail(thumbObj: JSONObject?): String? {
        val arr = thumbObj?.optJSONArray("thumbnails") ?: return null
        var bestUrl: String? = null
        val variants = ArrayList<Pair<Int, String>>()
        var bestArea = -1L
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val url = t.optString("url").takeIf { it.startsWith("http") } ?: continue
            val width = t.optInt("width", 0)
            val height = t.optInt("height", 1)
            if (width > 0 && height > 1) variants += minOf(width, height) to url
            val area = width.toLong() * height.toLong()
            if (area >= bestArea) {
                bestArea = area
                bestUrl = url
            }
        }
        return bestUrl.withHighResolutionArtwork()?.also { ThumbnailVariants.remember(it, variants) }
    }

    fun walkJsonObjects(node: Any?, visitor: (JSONObject) -> Unit) {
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
