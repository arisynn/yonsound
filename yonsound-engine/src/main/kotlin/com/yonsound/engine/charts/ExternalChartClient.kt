package com.yonsound.engine.charts

import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartSource
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.core.YonsoundDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Official public chart catalog (Jalur 1: 100% live official public sources —
 * YouTube Music Charts, Apple Music Official RSS API, and Deezer Public Chart API).
 */
internal object OfficialChartCatalog {
    val entries: List<ChartCatalogEntry> = listOf(
        // 1. GLOBAL MUSIC CHARTS (Official open public sources)
        ChartCatalogEntry(
            id = "ytm_global",
            category = ChartCategory.GLOBAL,
            source = ChartSource.YOUTUBE_MUSIC,
            title = "YouTube Music Global Charts",
            shortLabel = "YouTube Music",
            subtitle = "Global Top Songs",
            regionCode = "ZZ"
        ),
        ChartCatalogEntry(
            id = "apple_global",
            category = ChartCategory.GLOBAL,
            source = ChartSource.APPLE_MUSIC,
            title = "Apple Music Top 100 Global",
            shortLabel = "Apple Music",
            subtitle = "Most Played Songs",
            regionCode = "US"
        ),
        ChartCatalogEntry(
            id = "deezer_global",
            category = ChartCategory.GLOBAL,
            source = ChartSource.DEEZER,
            title = "Deezer Global Top 100",
            shortLabel = "Deezer Global",
            subtitle = "Global Chart",
            regionCode = "ZZ",
            deezerGenreId = 0
        ),

        // 2. COUNTRY MUSIC CHARTS (13 Countries — YouTube Music Official Country Charts + Apple Music RSS fallback)
        ChartCatalogEntry("country_id", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Indonesia Top 50", "Indonesia", "Indonesia", "ID"),
        ChartCatalogEntry("country_us", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "USA Top 50", "USA", "United States", "US"),
        ChartCatalogEntry("country_gb", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "UK Top 50", "UK", "United Kingdom", "GB"),
        ChartCatalogEntry("country_kr", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "South Korea Top 50", "Korea", "South Korea", "KR"),
        ChartCatalogEntry("country_jp", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Japan Top 50", "Japan", "Japan", "JP"),
        ChartCatalogEntry("country_ph", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Philippines Top 50", "Philippines", "Philippines", "PH"),
        ChartCatalogEntry("country_th", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Thailand Top 50", "Thailand", "Thailand", "TH"),
        ChartCatalogEntry("country_my", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Malaysia Top 50", "Malaysia", "Malaysia", "MY"),
        ChartCatalogEntry("country_in", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "India Top 50", "India", "India", "IN"),
        ChartCatalogEntry("country_au", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Australia Top 50", "Australia", "Australia", "AU"),
        ChartCatalogEntry("country_br", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Brazil Top 50", "Brazil", "Brazil", "BR"),
        ChartCatalogEntry("country_de", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "Germany Top 50", "Germany", "Germany", "DE"),
        ChartCatalogEntry("country_fr", ChartCategory.COUNTRY, ChartSource.YOUTUBE_MUSIC, "France Top 50", "France", "France", "FR"),

        // 3. GENRE MUSIC CHARTS (12 Genres — Deezer Official Genre Charts + YT Music for K-Pop / J-Pop)
        ChartCatalogEntry("genre_kpop", ChartCategory.GENRE, ChartSource.YOUTUBE_MUSIC, "K-Pop Top 50", "K-Pop", "Korea • K-Pop", "KR"),
        ChartCatalogEntry("genre_jpop", ChartCategory.GENRE, ChartSource.YOUTUBE_MUSIC, "J-Pop Top 50", "J-Pop", "Japan • J-Pop", "JP"),
        ChartCatalogEntry("genre_hiphop", ChartCategory.GENRE, ChartSource.DEEZER, "Hip-Hop Top 50", "Hip-Hop", "Deezer Rap/Hip-Hop", "ZZ", 116),
        ChartCatalogEntry("genre_rnb", ChartCategory.GENRE, ChartSource.DEEZER, "R&B Top 50", "R&B", "Deezer R&B", "ZZ", 165),
        ChartCatalogEntry("genre_pop", ChartCategory.GENRE, ChartSource.DEEZER, "Pop Top 50", "Pop", "Deezer Pop", "ZZ", 132),
        ChartCatalogEntry("genre_rock", ChartCategory.GENRE, ChartSource.DEEZER, "Rock Top 50", "Rock", "Deezer Rock", "ZZ", 152),
        ChartCatalogEntry("genre_edm", ChartCategory.GENRE, ChartSource.DEEZER, "EDM Top 50", "EDM", "Deezer Electro", "ZZ", 106),
        ChartCatalogEntry("genre_dance", ChartCategory.GENRE, ChartSource.DEEZER, "Dance Top 50", "Dance", "Deezer Dance", "ZZ", 113),
        ChartCatalogEntry("genre_indie", ChartCategory.GENRE, ChartSource.DEEZER, "Indie Top 50", "Indie", "Deezer Alternative", "ZZ", 85),
        ChartCatalogEntry("genre_latin", ChartCategory.GENRE, ChartSource.DEEZER, "Latin Music Top 50", "Latin", "Deezer Latino", "ZZ", 197),
        ChartCatalogEntry("genre_country", ChartCategory.GENRE, ChartSource.DEEZER, "Country Music Top 50", "Country", "Deezer Country", "ZZ", 84),
        ChartCatalogEntry("genre_classical", ChartCategory.GENRE, ChartSource.DEEZER, "Classical Top 50", "Classical", "Deezer Classical", "ZZ", 98),

        // 4. TRENDING & DISCOVERY (Official public live endpoints)
        ChartCatalogEntry(
            id = "trending_weekly",
            category = ChartCategory.TRENDING,
            source = ChartSource.YOUTUBE_MUSIC,
            title = "Weekly Top Songs",
            shortLabel = "Weekly Top",
            subtitle = "YouTube Music Global",
            regionCode = "ZZ"
        ),
        ChartCatalogEntry(
            id = "trending_new_releases",
            category = ChartCategory.TRENDING,
            source = ChartSource.YOUTUBE_MUSIC,
            title = "Trending New Releases",
            shortLabel = "New Releases",
            subtitle = "Fresh Drops",
            regionCode = "US"
        ),
        ChartCatalogEntry(
            id = "trending_apple_id",
            category = ChartCategory.TRENDING,
            source = ChartSource.APPLE_MUSIC,
            title = "Apple Music Indonesia",
            shortLabel = "Apple ID",
            subtitle = "Most Played in Indonesia",
            regionCode = "ID"
        ),
        ChartCatalogEntry(
            id = "trending_apple_kr",
            category = ChartCategory.TRENDING,
            source = ChartSource.APPLE_MUSIC,
            title = "Apple Music Korea",
            shortLabel = "Apple KR",
            subtitle = "Most Played in Korea",
            regionCode = "KR"
        ),
        ChartCatalogEntry(
            id = "trending_apple_jp",
            category = ChartCategory.TRENDING,
            source = ChartSource.APPLE_MUSIC,
            title = "Apple Music Japan",
            shortLabel = "Apple JP",
            subtitle = "Most Played in Japan",
            regionCode = "JP"
        )
    )

    fun findById(chartId: String): ChartCatalogEntry? =
        entries.firstOrNull { it.id.equals(chartId.trim(), ignoreCase = true) }

    fun findCountryEntry(regionCode: String): ChartCatalogEntry? {
        val code = regionCode.trim().uppercase(Locale.ROOT)
        if (code == "ZZ") return findById("ytm_global")
        return entries.firstOrNull {
            it.category == ChartCategory.COUNTRY && it.regionCode.equals(code, ignoreCase = true)
        }
    }
}

/**
 * Fetches official public JSON charts from Apple Music RSS API and Deezer Public Chart API.
 * Returned [TrackItem]s carry `ext_am_` or `ext_dz_` IDs and are transparently resolved
 * on-demand to playable tracks by the engine when played, queued, or saved.
 */
internal class ExternalChartClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    suspend fun fetchAppleMusicTopSongs(
        countryCode: String,
        limit: Int = 50
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val cc = countryCode.trim().lowercase(Locale.ROOT).let { if (it == "zz" || it.length != 2) "us" else it }
        val safeLimit = limit.coerceIn(10, 50)
        val url = "https://rss.marketingtools.apple.com/api/v2/$cc/music/most-played/$safeLimit/songs.json"
        val body = executeGet(url) ?: return@withContext emptyList()
        runCatching {
            val root = JSONObject(body)
            val results = root.optJSONObject("feed")?.optJSONArray("results") ?: return@runCatching emptyList()
            val out = ArrayList<TrackItem>(results.length())
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("name").trim()
                val artist = obj.optString("artistName").trim()
                if (id.isEmpty() || title.isEmpty() || artist.isEmpty()) continue
                val rawArt = obj.optString("artworkUrl100").trim()
                val hiResArt = rawArt.takeIf { it.isNotEmpty() }
                    ?.replace("100x100bb", "512x512bb")
                    ?.replace("100x100-", "512x512-")
                val explicit = obj.optString("contentAdvisoryRating").equals("Explict", ignoreCase = true) ||
                    obj.optString("contentAdvisoryRating").equals("Explicit", ignoreCase = true)
                out += TrackItem(
                    id = "${APPLE_PREFIX}$id",
                    title = title,
                    artist = artist,
                    album = null,
                    durationMs = 0L,
                    thumbnailUrl = hiResArt,
                    isExplicit = explicit,
                    isOfficialUpload = true
                )
            }
            out
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "APPLE_RSS")
        }.getOrDefault(emptyList())
    }

    suspend fun fetchDeezerChartTracks(
        genreId: Int = 0,
        limit: Int = 50
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(10, 50)
        val url = "https://api.deezer.com/chart/$genreId/tracks?limit=$safeLimit"
        val body = executeGet(url) ?: return@withContext emptyList()
        runCatching {
            val root = JSONObject(body)
            val data = root.optJSONArray("data") ?: return@runCatching emptyList()
            val out = ArrayList<TrackItem>(data.length())
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optLong("id", 0L)
                val title = obj.optString("title").trim()
                val artist = obj.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (id <= 0L || title.isEmpty() || artist.isEmpty()) continue
                val durationSec = obj.optLong("duration", 0L)
                val albumObj = obj.optJSONObject("album")
                val albumTitle = albumObj?.optString("title")?.trim()?.takeIf { it.isNotEmpty() }
                val cover = albumObj?.optString("cover_big")?.takeIf { it.isNotBlank() }
                    ?: albumObj?.optString("cover_xl")?.takeIf { it.isNotBlank() }
                    ?: albumObj?.optString("cover_medium")?.takeIf { it.isNotBlank() }
                    ?: albumObj?.optString("cover")?.takeIf { it.isNotBlank() }
                out += TrackItem(
                    id = "${DEEZER_PREFIX}$id",
                    title = title,
                    artist = artist,
                    album = albumTitle,
                    durationMs = durationSec * 1000L,
                    thumbnailUrl = cover,
                    isExplicit = obj.optBoolean("explicit_lyrics", false),
                    isOfficialUpload = true
                )
            }
            out
        }.onFailure {
            YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "DEEZER_CHART")
        }.getOrDefault(emptyList())
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "YonSound/0.7.4 (Android)")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body?.string()
        }
    }.onFailure {
        YonsoundDiagnostics.failure(DiagnosticOperation.CATALOG, it, "EXTERNAL_CHART")
    }.getOrNull()

    companion object {
        const val EXTERNAL_PREFIX = "ext_"
        const val APPLE_PREFIX = "ext_am_"
        const val DEEZER_PREFIX = "ext_dz_"

        fun isExternalTrackId(trackId: String): Boolean = trackId.startsWith(EXTERNAL_PREFIX)
    }
}
