package com.yonsound.queue

import java.text.Normalizer
import java.util.Locale

/**
 * Lightweight safety & deduplication filter for `:yonsound-queue`.
 *
 * Removes nursery rhymes / kids songs, podcasts / ASMR / tutorials / non-music noise,
 * karaoke / sped-up / slowed / remix / cover leaks (unless the seed itself carries that tag),
 * and exact ID or normalized title+artist duplicates — without over-filtering genuine official music.
 */
object QueueSafetyFilter {
    private enum class VersionTag(val pattern: Regex) {
        COVER(Regex("""\b(cover(?:ed)?|tribute|parody|parodi|rendition|rework|reimagined|cvr)\b""")),
        KARAOKE(Regex("""\b(karaoke|instrumental|backing track|piano version|no vocals|minus one)\b""")),
        REMIX(
            Regex(
                """\b(remix|re-mix|mashup|mash-up|bootleg|re-edit|extended mix|dj version|reverb|sped[ -]up|slowed|nightcore|8d audio|jedag[ -]?jedug|koplo|full bass)\b"""
            )
        ),
        NON_TRACK(
            Regex(
                """\b(reaction|fanmade|fan made|full album|compilation|kompilasi|playlist|nonstop)\b"""
            )
        )
    }

    private enum class ScriptFamily { LATIN, CJK, HANGUL, CYRILLIC, ARABIC, OTHER }

    private val kidsPattern = Regex(
        """\b(lihat kebunku|kebunku|balonku|cicak[ -]?cicak|cicak di dinding|naik delman|naik kereta api|bintang kecil|pelangi[ -]?pelangi|pok ame|potong bebek|ampar[ -]?ampar|gundul[ -]?gundul pacul|anak gembala|burung kakaktua|soleram|rasa sayange|lagu anak(?:-anak)?|lagu wajib|cocomelon|pinkfong|baby shark|nursery rhymes?|kids songs?|children'?s songs?|dongeng|cerita anak|kartun|upin ?ipin|boboiboy|tayo|pororo|masha and the bear|skibidi|sholawat anak|abc song|wheels on the bus|twinkle twinkle)\b"""
    )

    private val nonMusicPattern = Regex(
        """\b(asmr|podcast|ceramah|kajian|tausiyah|khutbah|kultum|murottal|tilawah|audiobook|tutorial|cara membuat|unboxing|mukbang|gameplay|walkthrough|trailer|teaser|white noise|brown noise|pink noise|rain sounds?|suara hujan|sleep sounds?|study with me|senam|zumba|dj tiktok|jedag[ -]?jedug|breakbeat|1 jam|1 hour|2 hours|10 hours)\b"""
    )

    private val officialLabel = Regex("""(?:\(|\[|\s[-–—]\s)official (?:music video|audio|video)\b""")
    private val alternateMetadata =
        Regex("""\s*(?:\(|\[|\s[-–—]\s)\s*official (?:music video|audio|video)[)\]]?\s*$""")
    private val topicSuffix = Regex("""\s+-\s+topic$""", RegexOption.IGNORE_CASE)
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")

    private const val MAX_STANDARD_DURATION_MS = 1_200_000L // 20 minutes
    private const val MIN_STANDARD_DURATION_MS = 30_000L // 30 seconds

    fun hasOfficialUploadEvidence(artist: String, title: String, uploaderVerified: Boolean): Boolean =
        artist.contains(topicSuffix) ||
            (uploaderVerified && officialLabel.containsMatchIn(title.lowercase(Locale.ROOT)))

    fun isKidsOrNonMusic(track: QueueTrack): Boolean =
        isKidsOrNonMusic(track.title, track.artist)

    fun isKidsOrNonMusic(title: String, artist: String): Boolean {
        val text = normalize("$title $artist")
        return kidsPattern.containsMatchIn(text) || nonMusicPattern.containsMatchIn(text)
    }

    fun artistKey(track: QueueTrack): String = artistKey(track.artist)

    fun artistKey(artist: String): String = normalize(artist.replace(topicSuffix, ""))

    fun songFingerprint(track: QueueTrack): Pair<String, String> =
        normalize(track.title.lowercase(Locale.ROOT).replace(alternateMetadata, "")) to artistKey(track.artist)

    fun sameScriptFamily(first: QueueTrack, second: QueueTrack): Boolean =
        sameScriptFamily(first.title, first.artist, second.title, second.artist)

    fun sameScriptFamily(
        firstTitle: String,
        firstArtist: String,
        secondTitle: String,
        secondArtist: String
    ): Boolean {
        val s1 = dominantScript(firstTitle).takeUnless { it == ScriptFamily.OTHER }
            ?: dominantScript("$firstTitle $firstArtist")
        val s2 = dominantScript(secondTitle).takeUnless { it == ScriptFamily.OTHER }
            ?: dominantScript("$secondTitle $secondArtist")
        return s1 == s2 || s1 == ScriptFamily.OTHER || s2 == ScriptFamily.OTHER
    }

    /**
     * Lightweight cleanup for Home / Quick Picks lists.
     */
    fun filterQuickPicks(picks: List<QueueTrack>): List<QueueTrack> =
        picks.asSequence()
            .filter { track ->
                track.title.isNotBlank() &&
                    track.artist.isNotBlank() &&
                    !isKidsOrNonMusic(track) &&
                    versionTags(track).none {
                        it == VersionTag.KARAOKE || it == VersionTag.REMIX || it == VersionTag.NON_TRACK
                    }
            }
            .distinctBy { it.id }
            .distinctBy(::songFingerprint)
            .toList()

    /**
     * Lightweight safety gate for queue candidates anchored to [seed].
     * Preserves genuine official and YouTube Music radio tracks while rejecting obvious junk,
     * kids/non-music leaks, unwanted cover/remix/karaoke variants, and duplicates.
     */
    fun filterCandidates(
        seed: QueueTrack,
        candidates: List<QueueTrack>,
        excludedTracks: List<QueueTrack> = emptyList(),
        excludedIds: Set<String> = emptySet(),
        excludedFingerprints: Set<Pair<String, String>> = emptySet()
    ): List<QueueTrack> {
        val seedText = normalize("${seed.title} ${seed.artist}")
        val seedAllowsKids = kidsPattern.containsMatchIn(seedText)
        val seedAllowsNonMusic = nonMusicPattern.containsMatchIn(seedText)
        val seedTags = versionTags(seed)
        val maxDuration = if (seed.durationMs > MAX_STANDARD_DURATION_MS) seed.durationMs * 2L else MAX_STANDARD_DURATION_MS
        val minDuration = if (seed.durationMs in 1L until MIN_STANDARD_DURATION_MS) 10_000L else MIN_STANDARD_DURATION_MS

        val blockedIds = HashSet<String>(excludedIds.size + excludedTracks.size + 1).apply {
            addAll(excludedIds)
            add(seed.id)
            excludedTracks.forEach { add(it.id) }
        }
        val blockedFingerprints = HashSet<Pair<String, String>>(excludedTracks.size + 1).apply {
            addAll(excludedFingerprints)
            add(songFingerprint(seed))
            excludedTracks.forEach { add(songFingerprint(it)) }
        }

        val out = ArrayList<QueueTrack>(candidates.size)
        for (candidate in candidates) {
            if (candidate.id.isBlank() || candidate.title.isBlank() || candidate.artist.isBlank()) continue
            if (candidate.id in blockedIds) continue
            val fp = songFingerprint(candidate)
            if (fp in blockedFingerprints) continue

            val candText = normalize("${candidate.title} ${candidate.artist}")
            if (!seedAllowsKids && kidsPattern.containsMatchIn(candText)) continue
            if (!seedAllowsNonMusic && nonMusicPattern.containsMatchIn(candText)) continue

            if (candidate.durationMs > 0L && (candidate.durationMs < minDuration || candidate.durationMs > maxDuration)) {
                continue
            }

            val candTags = versionTags(candidate)
            if (VersionTag.NON_TRACK in candTags && VersionTag.NON_TRACK !in seedTags) continue
            val unwantedVariant = candTags.any { tag -> tag !in seedTags }
            if (unwantedVariant) continue

            blockedIds.add(candidate.id)
            blockedFingerprints.add(fp)
            out += candidate
        }
        return out
    }

    private fun versionTags(track: QueueTrack): Set<VersionTag> {
        val text = "${track.title} ${artistKey(track)}".lowercase(Locale.ROOT)
        return VersionTag.entries.filterTo(mutableSetOf()) { it.pattern.containsMatchIn(text) }
    }

    private fun dominantScript(text: String): ScriptFamily {
        var latin = 0
        var cjk = 0
        var hangul = 0
        var cyrillic = 0
        var arabic = 0
        for (ch in text) {
            if (!ch.isLetter()) continue
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.LATIN -> latin++
                Character.UnicodeScript.HAN,
                Character.UnicodeScript.HIRAGANA,
                Character.UnicodeScript.KATAKANA -> cjk++
                Character.UnicodeScript.HANGUL -> hangul++
                Character.UnicodeScript.CYRILLIC -> cyrillic++
                Character.UnicodeScript.ARABIC -> arabic++
                else -> Unit
            }
        }
        val counts = listOf(
            ScriptFamily.LATIN to latin,
            ScriptFamily.CJK to cjk,
            ScriptFamily.HANGUL to hangul,
            ScriptFamily.CYRILLIC to cyrillic,
            ScriptFamily.ARABIC to arabic
        )
        val top = counts.maxByOrNull { it.second }
        return if (top == null || top.second == 0) ScriptFamily.OTHER else top.first
    }

    internal fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(punctuation, " ")
            .trim()
}
