package com.yonsound.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class SimilarArtistCandidate(
    val name: String,
    val mbid: String? = null,
    val score: Double = 0.0
)

/**
 * Secondary Discovery Provider powered by the public open-source ListenBrainz Labs API
 * (`https://labs.api.listenbrainz.org/similar-artists/json`) + MusicBrainz artist MBID lookup.
 *
 * Zero API key, zero self-hosting, short timeouts, bounded concurrency, and graceful empty fallback
 * on any network failure.
 */
class ListenBrainzProvider(
    private val trackResolver: suspend (query: String, limit: Int) -> List<QueueTrack>,
    private val client: OkHttpClient = defaultHttpClient(),
    private val maxSimilarArtistsToResolve: Int = 4,
    private val maxConcurrency: Int = 3,
    private val enableInAllModes: Boolean = false
) : QueueProvider {
    override val id: String = PROVIDER_ID
    override val priority: Int = 50

    private val cacheLock = Any()
    private val mbidCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_MBID_CACHE_ENTRIES
    }
    private val similarCache = object : LinkedHashMap<String, List<SimilarArtistCandidate>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SimilarArtistCandidate>>?): Boolean =
            size > MAX_SIMILAR_CACHE_ENTRIES
    }

    override fun supports(context: QueueContext): Boolean {
        // Similar-artist search cannot apply a native playlist filter.
        if (context.activeMoodChip != null) return false
        val artist = cleanArtistName(context.currentTrack.artist.ifBlank { context.seedTrack.artist })
        if (artist.isBlank() || artist.equals("YouTube Music", ignoreCase = true)) return false
        return enableInAllModes ||
            context.activeMoodMode == QueueMoodMode.DISCOVERY ||
            context.activeMoodMode == QueueMoodMode.TASTE_MIX
    }

    override suspend fun fetch(context: QueueContext): QueueBatch {
        val seedArtist = cleanArtistName(context.currentTrack.artist.ifBlank { context.seedTrack.artist })
        if (seedArtist.isBlank()) return QueueBatch()

        val similarArtists = runCatching {
            val mbid = lookupArtistMbid(seedArtist) ?: return QueueBatch()
            fetchSimilarArtists(mbid)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            emptyList()
        }

        if (similarArtists.isEmpty()) return QueueBatch()

        val excludedArtists = buildSet {
            add(QueueSafetyFilter.artistKey(seedArtist))
            context.tasteProfile.skippedArtistPenalties
                .filterValues { it >= 2 }
                .keys
                .forEach { add(QueueSafetyFilter.artistKey(it)) }
        }

        val chosenArtists = similarArtists
            .filter { QueueSafetyFilter.artistKey(it.name) !in excludedArtists }
            .sortedByDescending { it.score }
            .take(maxSimilarArtistsToResolve)

        if (chosenArtists.isEmpty()) return QueueBatch()

        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        val resolvedTracks = coroutineScope {
            chosenArtists.map { candidate ->
                async {
                    semaphore.withPermit {
                        try {
                            trackResolver(candidate.name, 3)
                                .filter { !QueueSafetyFilter.isKidsOrNonMusic(it) }
                                .take(2)
                                .map { it.copy(sourceProvider = PROVIDER_ID) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }

        return QueueBatch(tracks = resolvedTracks.distinctBy { it.id })
    }

    internal suspend fun lookupArtistMbid(artistName: String): String? {
        val key = QueueSafetyFilter.artistKey(artistName)
        synchronized(cacheLock) {
            mbidCache[key]
        }?.let { cached -> return cached.takeIf { it.isNotEmpty() } }

        val (resolved, cacheable) = withContext(Dispatchers.IO) {
            val escaped = escapeLuceneTerm(artistName)
            val encoded = URLEncoder.encode("\"$escaped\"", StandardCharsets.UTF_8.name())
            val url = "https://musicbrainz.org/ws/2/artist/?query=artist:$encoded&fmt=json&limit=1"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).awaitCatalogResponse { resp ->
                if (!resp.isSuccessful) {
                    // Never negative-cache rate-limit (429) or transient 5xx failures.
                    return@awaitCatalogResponse null to false
                }
                parseArtistMbid(resp.body?.string().orEmpty()) to true
            }
        }
        if (cacheable) {
            synchronized(cacheLock) {
                mbidCache[key] = resolved.orEmpty()
            }
        }
        return resolved
    }

    internal suspend fun fetchSimilarArtists(artistMbid: String): List<SimilarArtistCandidate> {
        synchronized(cacheLock) {
            similarCache[artistMbid]
        }?.let { return it }

        val fetched = withContext(Dispatchers.IO) {
            val payload = JSONArray().put(
                JSONObject()
                    .put("artist_mbids", JSONArray().put(artistMbid))
                    .put("algorithm", SIMILAR_ARTISTS_ALGORITHM)
            )
            val req = Request.Builder()
                .url(SIMILAR_ARTISTS_ENDPOINT)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(req).awaitCatalogResponse { resp ->
                if (!resp.isSuccessful) return@awaitCatalogResponse emptyList()
                parseSimilarArtists(resp.body?.string().orEmpty())
            }
        }
        if (fetched.isNotEmpty()) {
            synchronized(cacheLock) {
                similarCache[artistMbid] = fetched
            }
        }
        return fetched
    }

    companion object {
        const val PROVIDER_ID = "listenbrainz_discovery"
        private const val SIMILAR_ARTISTS_ENDPOINT =
            "https://labs.api.listenbrainz.org/similar-artists/json"
        private const val SIMILAR_ARTISTS_ALGORITHM =
            "session_based_days_7500_session_300_contribution_5_threshold_10_limit_100_filter_true_skip_30"
        private const val USER_AGENT = "YonSound/1.1.2 (https://github.com/arisynn/yonsound)"
        private const val MAX_MBID_CACHE_ENTRIES = 200
        private const val MAX_SIMILAR_CACHE_ENTRIES = 100
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val topicSuffix = Regex("""\s+-\s+topic$""", RegexOption.IGNORE_CASE)
        private val luceneSpecialChars = Regex("""([+\-!(){}\[\]^"~*?:\\/]|&&|\|\|)""")

        internal fun escapeLuceneTerm(raw: String): String =
            luceneSpecialChars.replace(raw.trim()) { "\\${it.value}" }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        internal fun cleanArtistName(raw: String): String =
            raw.replace(topicSuffix, "").trim()

        /**
         * Pure JSON parser for MusicBrainz `/ws/2/artist/` lookup response.
         */
        fun parseArtistMbid(json: String): String? {
            if (json.isBlank()) return null
            return runCatching {
                val root = JSONObject(json)
                val artists = root.optJSONArray("artists") ?: return null
                for (i in 0 until artists.length()) {
                    val obj = artists.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() }
                    if (id != null) return id
                }
                null
            }.getOrNull()
        }

        /**
         * Pure JSON parser for ListenBrainz Labs `/similar-artists/json` response.
         * Supports both flat array of artist objects and wrapped `[ { "name": ..., "score": ... } ]`.
         */
        fun parseSimilarArtists(json: String): List<SimilarArtistCandidate> {
            if (json.isBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                val out = mutableListOf<SimilarArtistCandidate>()
                val seen = HashSet<String>()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val name = item.optString("name").ifBlank { item.optString("artist_name") }.trim()
                    if (name.isBlank()) continue
                    val mbid = item.optString("artist_mbid")
                        .ifBlank { item.optString("mbid") }
                        .takeIf { it.isNotBlank() }
                    val score = item.optDouble("score", 0.0).let { if (it.isNaN()) 0.0 else it }
                    val key = QueueSafetyFilter.artistKey(name)
                    if (key.isNotBlank() && seen.add(key)) {
                        out += SimilarArtistCandidate(name = name, mbid = mbid, score = score)
                    }
                }
                out.sortedByDescending { it.score }
            }.getOrDefault(emptyList())
        }
    }
}
