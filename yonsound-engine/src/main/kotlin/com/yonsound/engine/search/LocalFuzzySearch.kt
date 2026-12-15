package com.yonsound.engine.search

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.TrackItem
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin on-device fuzzy search engine inspired by SQLite FTS5, MiniSearch, and Fuse.js.
 *
 * Combines token-prefix matching, bounded Levenshtein edit distance (1-2 typos allowed for tokens
 * >= 4 chars), and character trigram similarity with strict field weighting:
 * Title (1.0) > Artist (0.72) > Album (0.45).
 */
internal object LocalFuzzySearch {
    const val WEIGHT_TITLE = 1.0
    const val WEIGHT_ARTIST = 0.72
    const val WEIGHT_ALBUM = 0.45

    private const val MIN_TOKEN_MATCH_QUALITY = 0.35
    private const val MIN_FINAL_SCORE = 0.28

    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val topicSuffixRegex = Regex("""\s+-\s+topic$""", RegexOption.IGNORE_CASE)
    private val nonAlphaNumRegex = Regex("""[^\p{L}\p{N}]+""")

    data class ScoredTrack(
        val track: TrackItem,
        val score: Double
    )

    /**
     * Searches across the user's combined local collection:
     * liked tracks, playlist tracks, recently played tracks, and optional on-device local audio files.
     */
    fun search(
        query: String,
        library: LibraryState,
        localAudioTracks: List<TrackItem> = emptyList(),
        limit: Int = 12
    ): List<TrackItem> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val combined = collectUniqueTracks(library, localAudioTracks)
        return searchTracks(query = query, tracks = combined, limit = limit)
    }

    /**
     * Ranks and filters an arbitrary list of [tracks] against [query].
     */
    fun searchTracks(
        query: String,
        tracks: List<TrackItem>,
        limit: Int = 12
    ): List<TrackItem> = searchTracksScored(query, tracks, limit).map { it.track }

    fun searchTracksScored(
        query: String,
        tracks: List<TrackItem>,
        limit: Int = 12
    ): List<ScoredTrack> {
        if (query.isBlank() || tracks.isEmpty() || limit <= 0) return emptyList()
        val normalizedQuery = normalizeText(query)
        val queryTokens = tokenize(normalizedQuery)
        if (queryTokens.isEmpty()) return emptyList()

        return tracks.asSequence()
            .map { track -> ScoredTrack(track, scoreTrackInternal(normalizedQuery, queryTokens, track)) }
            .filter { it.score >= MIN_FINAL_SCORE }
            .sortedWith(
                compareByDescending<ScoredTrack> { it.score }
                    .thenBy { it.track.title.length }
                    .thenBy { it.track.title.lowercase(Locale.ROOT) }
            )
            .take(limit)
            .toList()
    }

    fun scoreTrack(query: String, track: TrackItem): Double {
        val normalizedQuery = normalizeText(query)
        val queryTokens = tokenize(normalizedQuery)
        if (queryTokens.isEmpty()) return 0.0
        return scoreTrackInternal(normalizedQuery, queryTokens, track)
    }

    internal fun collectUniqueTracks(
        library: LibraryState,
        localAudioTracks: List<TrackItem> = emptyList()
    ): List<TrackItem> {
        val byId = LinkedHashMap<String, TrackItem>()

        fun putOrEnrich(track: TrackItem) {
            val existing = byId[track.id]
            if (existing == null) {
                byId[track.id] = track
            } else {
                byId[track.id] = existing.copy(
                    album = existing.album ?: track.album,
                    thumbnailUrl = existing.thumbnailUrl ?: track.thumbnailUrl,
                    durationMs = if (existing.durationMs > 0L) existing.durationMs else track.durationMs,
                    localUri = existing.localUri ?: track.localUri,
                    audioFormat = existing.audioFormat ?: track.audioFormat
                )
            }
        }

        library.likedTracks.forEach(::putOrEnrich)
        library.playlists.forEach { playlist -> playlist.tracks.forEach(::putOrEnrich) }
        library.recentTracks.forEach(::putOrEnrich)
        localAudioTracks.forEach(::putOrEnrich)
        return byId.values.toList()
    }

    private fun scoreTrackInternal(
        normalizedQuery: String,
        queryTokens: List<String>,
        track: TrackItem
    ): Double {
        val titleNorm = normalizeText(track.title)
        val artistNorm = normalizeText(track.artist.replace(topicSuffixRegex, ""))
        val albumNorm = track.album?.let(::normalizeText).orEmpty()

        val titleTokens = tokenize(titleNorm)
        val artistTokens = tokenize(artistNorm)
        val albumTokens = tokenize(albumNorm)

        var weightedSum = 0.0
        var matchedCount = 0
        var distinctFieldsMatched = 0
        var matchedTitle = false
        var matchedArtist = false
        var matchedAlbum = false

        for (qt in queryTokens) {
            val titleRaw = bestTokenScore(qt, titleTokens)
            val artistRaw = bestTokenScore(qt, artistTokens)
            val albumRaw = bestTokenScore(qt, albumTokens)

            val titleWeighted = titleRaw * WEIGHT_TITLE
            val artistWeighted = artistRaw * WEIGHT_ARTIST
            val albumWeighted = albumRaw * WEIGHT_ALBUM

            val bestWeighted = max(titleWeighted, max(artistWeighted, albumWeighted))
            val bestRaw = max(titleRaw, max(artistRaw, albumRaw))

            if (bestRaw >= MIN_TOKEN_MATCH_QUALITY) {
                matchedCount++
                weightedSum += bestWeighted
                when {
                    titleWeighted >= artistWeighted && titleWeighted >= albumWeighted && titleRaw >= MIN_TOKEN_MATCH_QUALITY ->
                        matchedTitle = true
                    artistWeighted >= albumWeighted && artistRaw >= MIN_TOKEN_MATCH_QUALITY ->
                        matchedArtist = true
                    albumRaw >= MIN_TOKEN_MATCH_QUALITY ->
                        matchedAlbum = true
                }
            }
        }

        if (matchedCount == 0) return 0.0
        if (matchedTitle) distinctFieldsMatched++
        if (matchedArtist) distinctFieldsMatched++
        if (matchedAlbum) distinctFieldsMatched++

        val avgWeighted = weightedSum / queryTokens.size.toDouble()
        val coverage = matchedCount.toDouble() / queryTokens.size.toDouble()

        // Strong FTS5-style coordination multiplier when all query tokens match
        val coverageMultiplier = when {
            matchedCount == queryTokens.size -> 1.35 + if (queryTokens.size > 1 && distinctFieldsMatched >= 2) 0.12 else 0.0
            else -> coverage * coverage * 0.85
        }

        var score = avgWeighted * coverageMultiplier

        // Phrase & whole-field trigram bonus (strictly preserves Title > Artist > Album)
        val phraseBonus = max(
            phraseMatchBonus(normalizedQuery, titleNorm) * WEIGHT_TITLE,
            max(
                phraseMatchBonus(normalizedQuery, artistNorm) * WEIGHT_ARTIST,
                phraseMatchBonus(normalizedQuery, albumNorm) * WEIGHT_ALBUM
            )
        )
        score += phraseBonus

        // For multi-token queries spanning title + artist (e.g. "tuls monokrm"), add gentle combined trigram lift
        if (queryTokens.size > 1 && matchedCount == queryTokens.size) {
            val combinedTrigram = max(
                trigramSimilarity(normalizedQuery, "$titleNorm $artistNorm"),
                trigramSimilarity(normalizedQuery, "$artistNorm $titleNorm")
            )
            score += combinedTrigram * 0.18
        }

        return score
    }

    private fun phraseMatchBonus(normalizedQuery: String, fieldNorm: String): Double {
        if (normalizedQuery.isEmpty() || fieldNorm.isEmpty()) return 0.0
        return when {
            fieldNorm == normalizedQuery -> 0.55
            fieldNorm.startsWith(normalizedQuery) -> 0.34
            normalizedQuery.length >= 3 && fieldNorm.contains(normalizedQuery) -> 0.22
            else -> trigramSimilarity(normalizedQuery, fieldNorm) * 0.20
        }
    }

    private fun bestTokenScore(queryToken: String, fieldTokens: List<String>): Double {
        if (fieldTokens.isEmpty()) return 0.0
        var best = 0.0
        for (ft in fieldTokens) {
            val s = scoreTokenPair(queryToken, ft)
            if (s > best) {
                best = s
                if (best >= 1.0) return 1.0
            }
        }
        return best
    }

    internal fun scoreTokenPair(queryToken: String, fieldToken: String): Double {
        if (queryToken == fieldToken) return 1.0

        // Exact token prefix match (highest priority after exact match)
        if (fieldToken.startsWith(queryToken)) {
            val ratio = queryToken.length.toDouble() / fieldToken.length.toDouble()
            return 0.85 + 0.12 * ratio
        }

        // Field token is a prefix of a slightly longer query token (e.g. accidental trailing char)
        if (queryToken.length >= 4 && queryToken.startsWith(fieldToken) && queryToken.length - fieldToken.length <= 2) {
            return 0.80 - 0.08 * (queryToken.length - fieldToken.length)
        }

        // Substring match inside longer token
        if (queryToken.length >= 3 && fieldToken.contains(queryToken)) {
            return 0.70 + 0.08 * (queryToken.length.toDouble() / fieldToken.length.toDouble())
        }

        var best = 0.0

        // Bounded Levenshtein distance: 1 typo for tokens >= 4 chars, up to 2 typos for tokens >= 6 chars
        if (queryToken.length >= 4 && fieldToken.length >= 3) {
            val maxAllowed = if (queryToken.length >= 6) 2 else 1
            val fullDist = boundedLevenshtein(queryToken, fieldToken, maxAllowed)
            if (fullDist in 1..maxAllowed) {
                val maxLen = max(queryToken.length, fieldToken.length).toDouble()
                val sim = (1.0 - fullDist.toDouble() / maxLen).coerceIn(0.0, 1.0)
                val editScore = when (fullDist) {
                    1 -> 0.62 + 0.24 * sim
                    else -> 0.48 + 0.22 * sim
                }
                if (editScore > best) best = editScore
            }

            // Prefix-bounded Levenshtein for typing a typo mid-word (e.g. "monok" / "monkrm" vs "monokrom")
            if (fieldToken.length > queryToken.length + 1) {
                val prefixSlice = fieldToken.substring(0, min(fieldToken.length, queryToken.length + 1))
                val prefixDist = boundedLevenshtein(queryToken, prefixSlice, maxAllowed)
                if (prefixDist in 1..maxAllowed) {
                    val editScore = if (prefixDist == 1) 0.72 else 0.54
                    if (editScore > best) best = editScore
                }
            }
        }

        // Character trigram similarity fallback (helps transpositions & partial fuzzy queries)
        if (queryToken.length >= 3 && fieldToken.length >= 3) {
            val tri = trigramSimilarity(queryToken, fieldToken)
            if (tri >= 0.30) {
                val triScore = tri * 0.72
                if (triScore > best) best = triScore
            }
        }

        return best
    }

    /**
     * Bounded Damerau-Levenshtein / Levenshtein edit distance returning `maxDistance + 1` early
     * if the two strings exceed [maxDistance].
     */
    internal fun boundedLevenshtein(a: String, b: String, maxDistance: Int): Int {
        if (maxDistance < 0) return 1
        if (a == b) return 0
        val lenA = a.length
        val lenB = b.length
        if (abs(lenA - lenB) > maxDistance) return maxDistance + 1
        if (lenA == 0) return if (lenB <= maxDistance) lenB else maxDistance + 1
        if (lenB == 0) return if (lenA <= maxDistance) lenA else maxDistance + 1

        var prevPrev = IntArray(lenB + 1)
        var prev = IntArray(lenB + 1) { it }
        var curr = IntArray(lenB + 1)
        val inf = maxDistance + 1

        for (i in 1..lenA) {
            val ca = a[i - 1]
            curr[0] = i
            val from = max(1, i - maxDistance)
            val to = min(lenB, i + maxDistance)
            for (j in 1 until from) curr[j] = inf
            var rowMin = curr[0]

            for (j in from..to) {
                val cb = b[j - 1]
                val cost = if (ca == cb) 0 else 1
                var v = min(
                    min(prev[j] + 1, curr[j - 1] + 1),
                    prev[j - 1] + cost
                )
                // Adjacent transposition counts as 1 edit (common mobile typing typo)
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    v = min(v, prevPrev[j - 2] + 1)
                }
                curr[j] = v
                if (v < rowMin) rowMin = v
            }
            for (j in (to + 1)..lenB) curr[j] = inf

            if (rowMin > maxDistance) return inf
            val tmp = prevPrev
            prevPrev = prev
            prev = curr
            curr = tmp
        }

        return if (prev[lenB] <= maxDistance) prev[lenB] else inf
    }

    /**
     * Computes Dice coefficient over padded character trigrams (`^...$`).
     */
    internal fun trigramSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        val gramsA = trigrams(a)
        val gramsB = trigrams(b)
        if (gramsA.isEmpty() || gramsB.isEmpty()) return 0.0

        var intersection = 0
        for ((gram, countA) in gramsA) {
            val countB = gramsB[gram] ?: 0
            if (countB > 0) intersection += min(countA, countB)
        }
        val totalA = gramsA.values.sum()
        val totalB = gramsB.values.sum()
        return (2.0 * intersection) / (totalA + totalB).toDouble()
    }

    private fun trigrams(value: String): Map<String, Int> {
        val padded = " $value "
        if (padded.length < 3) return emptyMap()
        val counts = HashMap<String, Int>(padded.length)
        for (i in 0..(padded.length - 3)) {
            val g = padded.substring(i, i + 3)
            counts[g] = (counts[g] ?: 0) + 1
        }
        return counts
    }

    internal fun normalizeText(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        val stripped = diacriticsRegex.replace(decomposed, "")
        return nonAlphaNumRegex.replace(stripped.lowercase(Locale.ROOT), " ").trim()
    }

    private fun tokenize(normalized: String): List<String> {
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(' ').filter { it.isNotEmpty() }
    }
}
