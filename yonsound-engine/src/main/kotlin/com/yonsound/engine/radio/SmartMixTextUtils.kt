package com.yonsound.engine.radio

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import java.text.Normalizer
import java.util.Locale

/**
 * Pure-JVM text normalization, content-safety filtering, artist-pacing, and fallback mix
 * helpers for [SmartMixCurator].
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object SmartMixTextUtils {
    private val topicSuffix = Regex("""\s+-\s+topic$""", RegexOption.IGNORE_CASE)
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")
    private val alternateMetadata = Regex("""\s*(?:\(|\[|\s[-–—]\s)\s*official (?:music video|audio|video)[)\]]?\s*$""")

    private val kidsPattern = Regex(
        """\b(lihat kebunku|kebunku|balonku|cicak[ -]?cicak|cicak di dinding|naik delman|naik kereta api|bintang kecil|pelangi[ -]?pelangi|pok ame|potong bebek|ampar[ -]?ampar|gundul[ -]?gundul pacul|anak gembala|burung kakaktua|soleram|rasa sayange|lagu anak(?:-anak)?|lagu wajib|cocomelon|pinkfong|baby shark|nursery rhymes?|kids songs?|children'?s songs?|dongeng|cerita anak|kartun|upin ?ipin|boboiboy|tayo|pororo|masha and the bear|skibidi|sholawat anak|abc song|wheels on the bus|twinkle twinkle)\b"""
    )
    private val nonMusicPattern = Regex(
        """\b(asmr|podcast|ceramah|kajian|tausiyah|khutbah|kultum|murottal|tilawah|audiobook|tutorial|cara membuat|unboxing|mukbang|gameplay|walkthrough|trailer|teaser|white noise|brown noise|pink noise|rain sounds?|suara hujan|sleep sounds?|study with me|senam|zumba|dj tiktok|jedag[ -]?jedug|breakbeat|1 jam|1 hour|2 hours|10 hours)\b"""
    )
    private val noisyVersionPattern = Regex(
        """\b(karaoke|minus one|backing track|no vocals|sped[ -]up|slowed|nightcore|8d audio|full album|compilation|kompilasi|nonstop|parody|parodi|reaction)\b"""
    )
    val chillCuePattern = Regex(
        """\b(acoustic|akustik|chill|lofi|lo-fi|ballad|slow|mellow|soft|indie|soul|jazz|r&b|piano|rain|midnight|senja|tenang|galau|santai|stripped|lullaby|malam|rindu)\b"""
    )
    val upbeatCuePattern = Regex(
        """\b(dance|party|club|upbeat|funk|disco|pop|rock|groove|summer|anthem|energy|hype|electro|house|edm|synth|drive|beat|bop|fast|semangat|pagi)\b"""
    )
    private val eveningCuePattern = Regex(
        """\b(senja|sore|indie|soul|jazz|r&b|warm|sunset|akustik|acoustic|smooth|breeze|langit|kopi)\b"""
    )

    fun filterCleanTracks(tracks: List<TrackItem>): List<TrackItem> =
        tracks.asSequence()
            .filter { track ->
                track.id.isNotBlank() &&
                    track.title.isNotBlank() &&
                    track.artist.isNotBlank() &&
                    !isKidsOrNonMusic(track) &&
                    !noisyVersionPattern.containsMatchIn(normalizedText(track))
            }
            .distinctBy { it.id }
            .distinctBy(::songFingerprint)
            .toList()

    fun paceInterleave(
        tracks: List<TrackItem>,
        maxPerArtist: Int,
        limit: Int
    ): List<TrackItem> {
        if (tracks.isEmpty() || limit <= 0) return emptyList()
        val selected = mutableListOf<TrackItem>()
        val seenIds = HashSet<String>()
        val artistCounts = HashMap<String, Int>()
        val deferred = mutableListOf<TrackItem>()
        var lastArtist = ""

        for (track in tracks) {
            if (selected.size >= limit) break
            if (track.id in seenIds) continue
            val key = artistKey(track)
            val count = artistCounts[key] ?: 0
            if (key.isNotEmpty() && count >= maxPerArtist) continue
            if (key.isNotEmpty() && key == lastArtist) {
                deferred += track
                continue
            }
            selected += track
            seenIds += track.id
            if (key.isNotEmpty()) artistCounts[key] = count + 1
            lastArtist = key
        }

        for (track in deferred) {
            if (selected.size >= limit) break
            if (track.id in seenIds) continue
            val key = artistKey(track)
            val count = artistCounts[key] ?: 0
            if (key.isNotEmpty() && count >= maxPerArtist) continue
            if (key.isNotEmpty() && key == lastArtist) continue
            selected += track
            seenIds += track.id
            if (key.isNotEmpty()) artistCounts[key] = count + 1
            lastArtist = key
        }

        return selected
    }

    fun collectInterleavedCandidates(pools: List<List<TrackItem>>): List<TrackItem> {
        val out = mutableListOf<TrackItem>()
        val seenIds = HashSet<String>()
        val maxPoolSize = pools.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxPoolSize) {
            for (pool in pools) {
                val track = pool.getOrNull(i) ?: continue
                if (seenIds.add(track.id)) out += track
            }
        }
        return out
    }

    fun buildKnownTrackCatalog(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem>
    ): Map<String, TrackItem> {
        val map = LinkedHashMap<String, TrackItem>()

        fun putOrMerge(track: TrackItem) {
            val existing = map[track.id]
            if (existing == null) {
                map[track.id] = track
            } else {
                map[track.id] = existing.copy(
                    album = existing.album ?: track.album,
                    thumbnailUrl = existing.thumbnailUrl ?: track.thumbnailUrl,
                    durationMs = if (existing.durationMs > 0L) existing.durationMs else track.durationMs,
                    localUri = existing.localUri ?: track.localUri,
                    audioFormat = existing.audioFormat ?: track.audioFormat
                )
            }
        }

        library.likedTracks.forEach(::putOrMerge)
        library.playlists.forEach { playlist -> playlist.tracks.forEach(::putOrMerge) }
        localTracks.forEach(::putOrMerge)
        library.recentTracks.forEach(::putOrMerge)
        for (ev in listeningHistory) {
            if (ev.trackId.isBlank() || ev.title.isBlank()) continue
            putOrMerge(
                TrackItem(
                    id = ev.trackId,
                    title = ev.title,
                    artist = ev.artist,
                    durationMs = ev.trackDurationMs,
                    thumbnailUrl = ev.thumbnailUrl
                )
            )
        }
        return map
    }

    fun computeCompletionRate(event: ListeningEvent): Double =
        when {
            event.trackDurationMs > 0L -> (event.listenedMs.toDouble() / event.trackDurationMs.toDouble()).coerceIn(0.0, 1.0)
            event.listenedMs >= 120_000L -> 0.90
            event.listenedMs >= 60_000L -> 0.72
            event.listenedMs >= 30_000L -> 0.50
            else -> 0.20
        }

    fun slotVibeScore(track: TrackItem, slot: ListeningTimeSlot): Double {
        val text = "${track.title} ${track.artist} ${track.album.orEmpty()}".lowercase(Locale.ROOT)
        return when (slot) {
            ListeningTimeSlot.MORNING -> if (upbeatCuePattern.containsMatchIn(text)) 3.0 else if (chillCuePattern.containsMatchIn(text)) 1.5 else 0.5
            ListeningTimeSlot.AFTERNOON -> if (upbeatCuePattern.containsMatchIn(text)) 3.5 else 0.8
            ListeningTimeSlot.EVENING -> if (eveningCuePattern.containsMatchIn(text)) 3.5 else if (chillCuePattern.containsMatchIn(text)) 2.0 else 0.5
            ListeningTimeSlot.NIGHT -> if (chillCuePattern.containsMatchIn(text)) 3.8 else if (upbeatCuePattern.containsMatchIn(text)) -0.5 else 0.5
        }
    }

    fun interleaveFavoritesAndFresh(
        favorites: List<TrackItem>,
        fresh: List<TrackItem>,
        limit: Int
    ): List<TrackItem> {
        val out = mutableListOf<TrackItem>()
        val seen = HashSet<String>()
        var fIdx = 0
        var rIdx = 0
        while (out.size < limit && (fIdx < favorites.size || rIdx < fresh.size)) {
            if (fIdx < favorites.size) {
                val fav = favorites[fIdx++]
                if (seen.add(fav.id)) out += fav
            }
            repeat(2) {
                if (out.size < limit && rIdx < fresh.size) {
                    val rec = fresh[rIdx++]
                    if (seen.add(rec.id)) out += rec
                }
            }
        }
        return out
    }

    fun buildDefaultIndonesianMixes(
        picks: List<TrackItem>,
        indiePicks: List<TrackItem> = emptyList()
    ): List<SmartMix> {
        if (picks.isEmpty() && indiePicks.isEmpty()) return emptyList()
        val mixes = mutableListOf<SmartMix>()
        if (picks.isNotEmpty()) {
            mixes += SmartMix(
                id = "mix_pilihan_id",
                title = "Pilihan Indonesia",
                subtitle = "Populer & siap diputar",
                mood = RadioMood.MATCH,
                tracks = picks.take(12),
                coverUrls = picks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }
        val secondHalf = picks.drop(6).take(12)
        if (secondHalf.size >= 3) {
            mixes += SmartMix(
                id = "mix_santai_id",
                title = "Santai Harian",
                subtitle = "Rekomendasi segar hari ini",
                mood = RadioMood.CHILL,
                tracks = secondHalf,
                coverUrls = secondHalf.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }
        if (indiePicks.size >= 3) {
            mixes += SmartMix(
                id = "mix_indie_id",
                title = "Indie & Akustik",
                subtitle = "Nuansa tenang & hangat",
                mood = RadioMood.DISCOVERY,
                tracks = indiePicks.take(12),
                coverUrls = indiePicks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }
        val upbeatSlice = picks.drop(12).take(12)
        if (upbeatSlice.size >= 3) {
            mixes += SmartMix(
                id = "mix_energi_id",
                title = "Energi & Ritme",
                subtitle = "Semangat untuk aktivitasmu",
                mood = RadioMood.UPBEAT,
                tracks = upbeatSlice,
                coverUrls = upbeatSlice.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }
        return mixes
    }

    fun hasTopicSuffix(artist: String): Boolean = artist.contains(topicSuffix)

    fun isKidsOrNonMusic(track: TrackItem): Boolean {
        val text = normalizedText(track)
        return kidsPattern.containsMatchIn(text) || nonMusicPattern.containsMatchIn(text)
    }

    fun artistKey(track: TrackItem): String = normalizeArtist(track.artist)

    fun normalizeArtist(artist: String): String =
        normalize(artist.replace(topicSuffix, ""))

    fun cleanArtist(artist: String): String =
        artist.replace(topicSuffix, "").trim()

    private fun songFingerprint(track: TrackItem): Pair<String, String> =
        normalize(track.title.lowercase(Locale.ROOT).replace(alternateMetadata, "")) to artistKey(track)

    private fun normalizedText(track: TrackItem): String =
        normalize("${track.title} ${track.artist}")

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(punctuation, " ")
            .trim()
}
