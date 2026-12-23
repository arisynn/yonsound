package com.yonsound.engine.lyrics

import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class LyricLine(val startsAtMs: Long, val text: String)

data class TrackLyrics(val text: String, val lines: List<LyricLine>, val instrumental: Boolean = false) {
    fun activeLine(positionMs: Long): Int {
        val match = lines.binarySearch { it.startsAtMs.compareTo(positionMs) }
        return if (match >= 0) match else -match - 2
    }
}

object LyricsClient {
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private val endpoint = "https://lrclib.net/api/search".toHttpUrl()
    private val topicSuffix = Regex("""\s+-\s+Topic$""", RegexOption.IGNORE_CASE)
    private val videoSuffix = Regex(
        """\s*[\[(]\s*(?:official\s+(?:music\s+)?video|official audio|lyric video|official lyrics)\s*[\])]\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")
    private val timestamp = Regex("""\[(\d{1,4}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
    private val inlineWordTimestamp = Regex("""<\d{1,4}:[0-5]\d(?:[.:]\d{1,3})?>""")
    private val speakerPrefix = Regex("""^(?:v\d+|bg|f|m|d)\s*:\s*""", RegexOption.IGNORE_CASE)
    private val multiSpace = Regex("""\s{2,}""")
    private val offsetTag = Regex("""(?im)^\s*\[offset:\s*([+-]?\d{1,7})]""")
    private val metadataTagLine = Regex("""^\s*\[(?:ar|ti|al|au|by|length|offset|re|ve):[^]]*]\s*$""", RegexOption.IGNORE_CASE)

    @Volatile
    private var localLyricsResolver: ((TrackItem) -> TrackLyrics?)? = null

    internal fun setLocalLyricsResolver(resolver: ((TrackItem) -> TrackLyrics?)?) {
        localLyricsResolver = resolver
    }

    suspend fun find(track: TrackItem): TrackLyrics? = withContext(Dispatchers.IO) {
        runCatching { localLyricsResolver?.invoke(track) }.getOrNull()?.let { return@withContext it }
        val title = track.title.replace(videoSuffix, "").trim()
        val artist = track.artist.replace(topicSuffix, "").trim()
        if (title.isEmpty() || artist.isEmpty()) return@withContext null
        val url = endpoint.newBuilder().addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist).build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "YonSound (https://github.com/arisynn/yonsound)").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("LRCLIB HTTP ${response.code}")
            val results = JSONArray(response.body?.string() ?: "[]")
            choose(results, title, artist, track)
        }
    }

    /**
     * Parses raw LRC (synced `[mm:ss.xx]` timestamps) or plain text lyrics into [TrackLyrics].
     */
    fun parseRawLyrics(rawText: String): TrackLyrics? {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return null
        val timedLines = parseTimedLines(cleaned)
        if (timedLines.isNotEmpty()) {
            val plain = timedLines.joinToString("\n") { it.text }
            return TrackLyrics(text = plain, lines = timedLines, instrumental = false)
        }
        val plainLines = cleaned.lineSequence()
            .filterNot { metadataTagLine.matches(it) }
            .joinToString("\n")
            .trim()
        if (plainLines.isEmpty()) return null
        return TrackLyrics(text = plainLines, lines = emptyList(), instrumental = false)
    }

    internal fun choose(results: JSONArray, title: String, artist: String, track: TrackItem): TrackLyrics? {
        val expectedTitle = normalize(title)
        val expectedArtist = normalize(artist)
        val expectedAlbum = track.album?.let(::normalize)
        return (0 until results.length()).asSequence()
            .mapNotNull(results::optJSONObject)
            .filter { normalize(it.optString("trackName")) == expectedTitle &&
                normalize(it.optString("artistName")) == expectedArtist }
            .mapNotNull { row ->
                val seconds = row.optDouble("duration", 0.0)
                val difference = if (track.durationMs > 0 && seconds > 0) {
                    abs(track.durationMs / 1000.0 - seconds)
                } else 0.0
                if (difference > 12) return@mapNotNull null
                val lines = parseTimedLines(row.text("syncedLyrics").orEmpty())
                val plain = row.text("plainLyrics") ?: lines.joinToString("\n") { it.text }
                val instrumental = row.optBoolean("instrumental")
                if (plain.isBlank() && !instrumental) return@mapNotNull null
                val otherAlbum = expectedAlbum != null && expectedAlbum != normalize(row.optString("albumName"))
                val score = difference + (if (otherAlbum) 4 else 0) + (if (lines.isEmpty()) 1 else 0)
                TrackLyrics(plain, lines, instrumental) to score
            }
            .minByOrNull { it.second }?.first
    }

    internal fun parseTimedLines(lrc: String): List<LyricLine> {
        val offset = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return lrc.lineSequence().flatMap { line ->
            val tags = timestamp.findAll(line).toList()
            val rawText = tags.lastOrNull()?.let { line.substring(it.range.last + 1) }.orEmpty()
            val text = cleanLyricLineText(rawText)
            if (text.isEmpty()) emptySequence() else tags.asSequence().map { tag ->
                val (_, minutes, seconds, fraction) = tag.groupValues
                val ms = minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
                LyricLine((ms + offset).coerceAtLeast(0), text)
            }
        }.sortedBy { it.startsAtMs }.toList()
    }

    internal fun cleanLyricLineText(raw: String): String {
        val withoutInlineTs = inlineWordTimestamp.replace(raw, " ")
        val withoutSpeaker = speakerPrefix.replace(withoutInlineTs.trimStart(), "")
        return multiSpace.replace(withoutSpeaker, " ").trim()
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            .replace(punctuation, " ").trim()

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
}
