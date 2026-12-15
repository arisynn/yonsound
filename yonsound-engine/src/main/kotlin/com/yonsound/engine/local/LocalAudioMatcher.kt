package com.yonsound.engine.local

import com.yonsound.engine.api.TrackItem
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin smart matcher that maps streaming [TrackItem]s or text playlist queries
 * onto indexed local audio files with O(1) normalized-title lookup and lossless preference.
 */
object LocalAudioMatcher {
    const val DURATION_TOLERANCE_MS: Long = 8_000L

    private val AUDIO_EXT_REGEX = Regex(
        "\\.(flac|mp3|m4a|aac|opus|ogg|wav|alac|aiff|aif|wma)$",
        RegexOption.IGNORE_CASE
    )

    private val BRACKETED_NOISE_REGEX = Regex(
        """[\(\[\{]\s*([^)\]}]*)\s*[\)\]\}]"""
    )

    private val NOISE_TAG_KEYWORDS = Regex(
        """(?i)\b(official(\s+(music|lyric|lyrics|audio|video|visualizer|visualiser|mv|m/v))?|music\s+video|lyric(s)?(\s+video)?|audio(\s+only)?|visualizer|visualiser|remaster(ed)?(\s+\d{4})?|\d{4}\s+remaster(ed)?|explicit|clean(\s+version)?|hd|hq|4k|uhd|mv|m/v|video\s+clip|full\s+audio|color\s+coded|album\s+version|single\s+version|radio\s+edit|original\s+mix|bonus\s+track|sped\s+up|slowed|topic|vevo|prod\.?.*)\b"""
    )

    private val FEAT_BRACKET_REGEX = Regex(
        """(?i)[\(\[\{]\s*(?:feat\.?|ft\.?|featuring|with)\s+([^)\]}]+)\s*[\)\]\}]"""
    )

    private val FEAT_TRAILING_REGEX = Regex(
        """(?i)\s+(?:feat\.?|ft\.?|featuring)\s+(.+)$"""
    )

    private val TRAILING_NOISE_SUFFIX_REGEX = Regex(
        """(?i)\s*[-|•/]\s*(official\s+(music\s+video|lyric\s+video|video|audio|visualizer)|lyrics?|audio|music\s+video|visualizer|explicit|remastered(\s+\d{4})?)\s*$"""
    )

    private val TITLE_ARTIST_SPLIT_REGEX = Regex("""\s+[-–—]\s+|\s*[–—]\s*""")
    private val ARTIST_DELIMITER_REGEX = Regex("""(?i)\s*(?:,|&|;|\+|/|\\|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\band\b|\bwith\b|\bx\b)\s*""")
    private val TOPIC_SUFFIX_REGEX = Regex("""(?i)\s*[-–—]?\s*topic\s*$""")
    private val VEVO_SUFFIX_REGEX = Regex("""(?i)vevo$""")
    private val OFFICIAL_ARTIST_SUFFIX_REGEX = Regex("""(?i)\s+official$""")
    private val COMBINING_DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    /**
     * Format quality ranking so lossless files win when multiple local copies match the same track:
     * FLAC > WAV/ALAC/AIFF > M4A/OPUS/AAC > MP3/OGG/WMA.
     */
    fun formatPriority(audioFormat: String?): Int = when (audioFormat?.trim()?.uppercase(Locale.ROOT)) {
        "FLAC" -> 100
        "WAV" -> 90
        "ALAC" -> 90
        "AIFF", "AIF" -> 88
        "M4A" -> 72
        "OPUS" -> 72
        "AAC" -> 70
        "MP3" -> 55
        "OGG" -> 52
        "WMA" -> 45
        else -> 10
    }

    /**
     * Normalizes a track title by removing file extensions, noise tags like `(Official Music Video)`,
     * featured-artist annotations, diacritics, punctuation, and optionally a leading `"Artist - "` prefix.
     */
    fun normalizeTitle(rawTitle: String, rawArtist: String? = null): String {
        val cleaned = stripTitleNoise(rawTitle)
        val primaryArtist = rawArtist?.let(::extractPrimaryArtist).orEmpty()
        if (primaryArtist.isNotEmpty()) {
            val split = splitTitleArtist(cleaned)
            if (split != null) {
                val leftNorm = normalizePlainText(split.first)
                if (artistsMatch(leftNorm, primaryArtist)) {
                    val rightNorm = normalizePlainText(stripTitleNoise(split.second))
                    if (rightNorm.isNotEmpty()) return rightNorm
                }
            }
        }
        return normalizePlainText(cleaned)
    }

    /**
     * Normalizes an artist string (removes `- Topic`, `VEVO`, diacritics, punctuation, extra whitespace).
     */
    fun normalizeArtist(rawArtist: String): String {
        var text = stripDiacritics(rawArtist).trim()
        text = TOPIC_SUFFIX_REGEX.replace(text, "").trim()
        text = OFFICIAL_ARTIST_SUFFIX_REGEX.replace(text, "").trim()
        val compactCheck = text.replace(" ", "")
        if (compactCheck.length > 5 && VEVO_SUFFIX_REGEX.containsMatchIn(compactCheck)) {
            text = VEVO_SUFFIX_REGEX.replace(text, "").trim()
        }
        return normalizePlainText(text)
    }

    /**
     * Extracts the primary (first) normalized artist from multi-artist strings such as
     * `"Taylor Swift feat. Kendrick Lamar"` or `"Post Malone, Swae Lee"`.
     */
    fun extractPrimaryArtist(rawArtist: String): String {
        val tokens = extractArtistTokens(rawArtist)
        return tokens.firstOrNull().orEmpty()
    }

    /**
     * Extracts all normalized individual artist names from a raw artist credit.
     */
    fun extractArtistTokens(rawArtist: String): List<String> {
        val base = stripDiacritics(rawArtist).trim()
        if (base.isEmpty()) return emptyList()
        val withoutTopic = TOPIC_SUFFIX_REGEX.replace(base, "").trim()
        return ARTIST_DELIMITER_REGEX
            .split(withoutTopic)
            .map { normalizeArtist(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * Builds an O(1) lookup index keyed by normalized track title.
     */
    fun buildIndex(localTracks: List<TrackItem>): LocalMatchIndex = LocalMatchIndex.build(localTracks)

    /**
     * Finds the best matching local [TrackItem] for a streaming [TrackItem].
     */
    fun match(streamingTrack: TrackItem, localTracks: List<TrackItem>): TrackItem? {
        if (localTracks.isEmpty()) return null
        return match(streamingTrack, buildIndex(localTracks))
    }

    /**
     * Finds the best matching local [TrackItem] using a prebuilt O(1) [LocalMatchIndex].
     */
    fun match(streamingTrack: TrackItem, index: LocalMatchIndex): TrackItem? {
        if (index.isEmpty) return null
        return index.match(streamingTrack)
    }

    /**
     * Matches a free-form `(title, artist, durationMs)` entry (e.g. from `.m3u8` / `.txt` import)
     * against a list of local tracks.
     */
    fun matchByQuery(
        title: String,
        artist: String? = null,
        durationMs: Long = 0L,
        localTracks: List<TrackItem>
    ): TrackItem? {
        if (localTracks.isEmpty()) return null
        return matchByQuery(title, artist, durationMs, buildIndex(localTracks))
    }

    /**
     * Matches a free-form `(title, artist, durationMs)` entry using a prebuilt [LocalMatchIndex].
     */
    fun matchByQuery(
        title: String,
        artist: String? = null,
        durationMs: Long = 0L,
        index: LocalMatchIndex
    ): TrackItem? {
        if (index.isEmpty) return null
        return index.matchByQuery(title, artist, durationMs)
    }

    internal fun stripTitleNoise(rawTitle: String): String {
        var text = rawTitle.trim()
        text = AUDIO_EXT_REGEX.replace(text, "").trim()
        text = FEAT_BRACKET_REGEX.replace(text, " ").trim()
        text = BRACKETED_NOISE_REGEX.replace(text) { match ->
            val inner = match.groupValues.getOrNull(1).orEmpty().trim()
            if (inner.isEmpty() || NOISE_TAG_KEYWORDS.containsMatchIn(inner)) " " else match.value
        }.trim()
        text = FEAT_TRAILING_REGEX.replace(text, "").trim()
        var prev: String
        do {
            prev = text
            text = TRAILING_NOISE_SUFFIX_REGEX.replace(text, "").trim()
        } while (text != prev)
        return MULTI_SPACE_REGEX.replace(text, " ").trim()
    }

    internal fun extractFeaturedArtistsFromTitle(rawTitle: String): List<String> {
        val found = mutableListOf<String>()
        FEAT_BRACKET_REGEX.findAll(rawTitle).forEach { m ->
            found += extractArtistTokens(m.groupValues.getOrNull(1).orEmpty())
        }
        FEAT_TRAILING_REGEX.find(rawTitle)?.let { m ->
            found += extractArtistTokens(m.groupValues.getOrNull(1).orEmpty())
        }
        return found.distinct()
    }

    internal fun splitTitleArtist(cleanedTitle: String): Pair<String, String>? {
        val match = TITLE_ARTIST_SPLIT_REGEX.find(cleanedTitle) ?: return null
        val left = cleanedTitle.substring(0, match.range.first).trim()
        val right = cleanedTitle.substring(match.range.last + 1).trim()
        if (left.isEmpty() || right.isEmpty()) return null
        return left to right
    }

    internal fun normalizePlainText(raw: String): String {
        val noDiacritics = stripDiacritics(raw).lowercase(Locale.ROOT)
        val alnum = NON_ALNUM_REGEX.replace(noDiacritics, " ")
        return MULTI_SPACE_REGEX.replace(alnum, " ").trim()
    }

    internal fun stripDiacritics(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFKD)
        return COMBINING_DIACRITICS_REGEX.replace(decomposed, "")
    }

    internal fun artistsMatch(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val compactA = a.replace(" ", "")
        val compactB = b.replace(" ", "")
        if (compactA == compactB) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length >= 3 && (longer.contains(shorter) || compactMatchContains(compactA, compactB))) {
            return true
        }
        return false
    }

    private fun compactMatchContains(a: String, b: String): Boolean {
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        return shorter.length >= 4 && longer.contains(shorter)
    }

    internal fun artistListMatches(queryArtists: List<String>, candidatePrimary: String, candidateAll: List<String>): Int {
        if (queryArtists.isEmpty()) return 0
        val queryPrimary = queryArtists.first()
        if (candidatePrimary.isNotEmpty() && queryPrimary == candidatePrimary) return 3
        if (candidatePrimary.isNotEmpty() && artistsMatch(queryPrimary, candidatePrimary)) return 2
        for (q in queryArtists) {
            for (c in candidateAll) {
                if (artistsMatch(q, c)) return 1
            }
        }
        return 0
    }
}

/**
 * Immutable O(1) normalized-title lookup index over local [TrackItem]s.
 */
class LocalMatchIndex private constructor(
    private val byNormalizedTitle: Map<String, List<IndexedCandidate>>,
    val size: Int
) {
    val isEmpty: Boolean get() = size == 0

    internal data class IndexedCandidate(
        val track: TrackItem,
        val normalizedTitle: String,
        val primaryArtist: String,
        val allArtists: List<String>,
        val formatScore: Int
    )

    fun match(streamingTrack: TrackItem): TrackItem? {
        if (isEmpty) return null
        return matchByQuery(
            title = streamingTrack.title,
            artist = streamingTrack.artist,
            durationMs = streamingTrack.durationMs
        )
    }

    fun matchByQuery(
        title: String,
        artist: String? = null,
        durationMs: Long = 0L
    ): TrackItem? {
        if (isEmpty || title.isBlank()) return null

        findBestMatch(title, artist, durationMs)?.let { return it }

        if (!artist.isNullOrBlank()) {
            findBestMatch(rawTitle = artist, rawArtist = title, durationMs = durationMs)?.let { return it }
        }
        return null
    }

    private fun findBestMatch(
        rawTitle: String,
        rawArtist: String?,
        durationMs: Long
    ): TrackItem? {
        val cleanedTitle = LocalAudioMatcher.stripTitleNoise(rawTitle)
        val split = LocalAudioMatcher.splitTitleArtist(cleanedTitle)

        val titleKeys = LinkedHashSet<String>()
        val artistCandidates = LinkedHashSet<String>()

        if (!rawArtist.isNullOrBlank()) {
            artistCandidates += LocalAudioMatcher.extractArtistTokens(rawArtist)
        }
        artistCandidates += LocalAudioMatcher.extractFeaturedArtistsFromTitle(rawTitle)

        val normalizedWithArtist = LocalAudioMatcher.normalizeTitle(rawTitle, rawArtist)
        if (normalizedWithArtist.isNotEmpty()) titleKeys += normalizedWithArtist

        val fullNormalized = LocalAudioMatcher.normalizePlainText(cleanedTitle)
        if (fullNormalized.isNotEmpty()) titleKeys += fullNormalized

        if (split != null) {
            val rightNorm = LocalAudioMatcher.normalizePlainText(LocalAudioMatcher.stripTitleNoise(split.second))
            val leftArtists = LocalAudioMatcher.extractArtistTokens(split.first)
            if (rightNorm.isNotEmpty()) {
                titleKeys += rightNorm
                artistCandidates += leftArtists
            }
        }

        val queryArtists = artistCandidates.toList()
        var bestCandidate: IndexedCandidate? = null
        var bestArtistScore = -1
        var bestDurationDelta = Long.MAX_VALUE

        for (key in titleKeys) {
            val bucket = byNormalizedTitle[key] ?: continue
            for (candidate in bucket) {
                val durationDelta = if (durationMs > 0L && candidate.track.durationMs > 0L) {
                    val delta = abs(durationMs - candidate.track.durationMs)
                    if (delta > LocalAudioMatcher.DURATION_TOLERANCE_MS) continue
                    delta
                } else {
                    0L
                }

                val artistScore = if (queryArtists.isEmpty()) {
                    1
                } else {
                    val score = LocalAudioMatcher.artistListMatches(
                        queryArtists = queryArtists,
                        candidatePrimary = candidate.primaryArtist,
                        candidateAll = candidate.allArtists
                    )
                    if (score == 0) continue
                    score
                }

                if (isBetterCandidate(
                        candidate = candidate,
                        artistScore = artistScore,
                        durationDelta = durationDelta,
                        currentBest = bestCandidate,
                        currentBestArtistScore = bestArtistScore,
                        currentBestDurationDelta = bestDurationDelta
                    )
                ) {
                    bestCandidate = candidate
                    bestArtistScore = artistScore
                    bestDurationDelta = durationDelta
                }
            }
        }

        return bestCandidate?.track
    }

    private fun isBetterCandidate(
        candidate: IndexedCandidate,
        artistScore: Int,
        durationDelta: Long,
        currentBest: IndexedCandidate?,
        currentBestArtistScore: Int,
        currentBestDurationDelta: Long
    ): Boolean {
        if (currentBest == null) return true
        if (candidate.formatScore != currentBest.formatScore) {
            return candidate.formatScore > currentBest.formatScore
        }
        if (artistScore != currentBestArtistScore) {
            return artistScore > currentBestArtistScore
        }
        return durationDelta < currentBestDurationDelta
    }

    companion object {
        val EMPTY = LocalMatchIndex(emptyMap(), 0)

        fun build(localTracks: List<TrackItem>): LocalMatchIndex {
            if (localTracks.isEmpty()) return EMPTY
            val buckets = HashMap<String, MutableList<IndexedCandidate>>(localTracks.size * 2)
            for (track in localTracks) {
                val primaryArtist = LocalAudioMatcher.extractPrimaryArtist(track.artist)
                val allArtists = (LocalAudioMatcher.extractArtistTokens(track.artist) +
                    LocalAudioMatcher.extractFeaturedArtistsFromTitle(track.title)).distinct()
                val normalizedTitle = LocalAudioMatcher.normalizeTitle(track.title, track.artist)
                val candidate = IndexedCandidate(
                    track = track,
                    normalizedTitle = normalizedTitle,
                    primaryArtist = primaryArtist,
                    allArtists = allArtists,
                    formatScore = LocalAudioMatcher.formatPriority(track.audioFormat)
                )

                val keys = LinkedHashSet<String>()
                if (normalizedTitle.isNotEmpty()) keys += normalizedTitle
                val cleaned = LocalAudioMatcher.stripTitleNoise(track.title)
                val plain = LocalAudioMatcher.normalizePlainText(cleaned)
                if (plain.isNotEmpty()) keys += plain
                LocalAudioMatcher.splitTitleArtist(cleaned)?.let { (_, right) ->
                    val rightNorm = LocalAudioMatcher.normalizePlainText(LocalAudioMatcher.stripTitleNoise(right))
                    if (rightNorm.isNotEmpty()) keys += rightNorm
                }

                for (key in keys) {
                    buckets.getOrPut(key) { mutableListOf() }.add(candidate)
                }
            }
            return LocalMatchIndex(buckets, localTracks.size)
        }
    }
}
