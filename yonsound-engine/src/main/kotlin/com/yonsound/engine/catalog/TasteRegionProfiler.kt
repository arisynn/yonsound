package com.yonsound.engine.catalog

import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import java.util.Locale

/**
 * Pure-Kotlin dynamic user taste & region profiler for adaptive multi-region Discover & Global Charts.
 * Infers preferred music markets (`ZZ`, `US`, `GB`, `KR`, `JP`, `ID`) from search history, liked/recent
 * tracks, liked artists, and listening history — never locked to a single hardcoded country.
 *
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object TasteRegionProfiler {
    private val krCues = Regex(
        """\b(kpop|k-pop|korean|kdrama|k-drama|ost korea|bts|blackpink|newjeans|aespa|ive|twice|stray kids|seventeen|exo|jungkook|jimin|suga|le sserafim|enhypen|babymonster|illit|red velvet|bigbang|day6|taeyeon|g-idle|idle|itzy|nct|treasure|ateez|kiss of life|bibi|dean|crush|heize|zico|psy|iu)\b"""
    )
    private val jpCues = Regex(
        """\b(jpop|j-pop|japanese|anime|city pop|vocaloid|yoasobi|ado|kenshi yonezu|fujii kaze|official hige dandism|king gnu|aimyon|radwimps|mrs green apple|vaundy|yorushika|utada hikaru|creepy nuts|kessoku band|zutomayo|one ok rock|babymetal|imase|tatsuya kitani|yuuri|milet|aimer|lisa)\b"""
    )
    private val gbCues = Regex(
        """\b(uk pop|british|grime|britpop|adele|ed sheeran|coldplay|dua lipa|harry styles|arctic monkeys|radiohead|sam smith|central cee|stormzy|charli xcx|pinkpantheress|oasis|the 1975|raye|beabadoobee|bruno major|jorja smith|glass animals|gorillaz|muse|florence|queen|beatles|elton john|amy winehouse)\b"""
    )
    private val usCues = Regex(
        """\b(billboard|hip hop|hip-hop|rap|r&b|eminem|ariana grande|taylor swift|the weeknd|drake|kendrick lamar|sza|billie eilish|sabrina carpenter|olivia rodrigo|post malone|travis scott|kanye|ye|beyonce|frank ocean|lana del rey|bruno mars|doja cat|tyler the creator|chappell roan|benson boone|gracie abrams|keshi|laufey|daniel caesar|justin bieber|rihanna|lady gaga|maroon 5|imagine dragons|linkin park|playboi carti|metro boomin|future|lil uzi|21 savage|j cole|nicki minaj|cardi b|megan thee stallion|khalid|tate mcrae|sombr|alex warren)\b"""
    )
    private val idCues = Regex(
        """\b(indonesia|indo|pop indo|lagu indo|galau|koplo|dangdut|tulus|hindia|nadin amizah|mahalini|tiara andini|lyodra|pamungkas|sheila on 7|dewa 19|noah|peterpan|fiersa besari|sal priadi|feast|raim laode|bernadya|juicy luicy|for revenge|fourtwnty|payung teduh|barasuara|reality club|hivi|maliq|yura yunita|rizky febian|fabio asher|virgoun|arash buana|perunggu|lomba sihir|efek rumah kaca|febi putri|feby putri|anggi marito|keisya levronka|budi doremi|kangen band|ungu|armada|slank|iwan fals|rossa|afgan|raisa|isyana|denny caknan|happy asmara|guyon waton|ndarboy|niki)\b"""
    )

    fun detectRegionScores(
        searchHistory: List<String> = emptyList(),
        library: LibraryState = LibraryState(),
        listeningHistory: List<ListeningEvent> = emptyList()
    ): Map<String, Double> {
        val scores = LinkedHashMap<String, Double>()

        fun addSignals(text: String, weight: Double) {
            if (text.isBlank() || weight <= 0.0) return
            val detected = detectRegionsInText(text)
            for (region in detected) {
                scores[region] = (scores[region] ?: 0.0) + weight
            }
        }

        // 1. Search history (highest recency weight so new searches adapt the feed immediately)
        searchHistory.take(20).forEachIndexed { idx, query ->
            val weight = when {
                idx < 5 -> 4.0
                idx < 12 -> 2.5
                else -> 1.5
            }
            addSignals(query, weight)
        }

        // 2. Liked artists
        library.likedArtists.take(25).forEach { artist ->
            addSignals(artist.name, 3.0)
        }

        // 3. Recent & liked tracks
        library.recentTracks.take(25).forEach { track ->
            addSignals("${track.artist} ${track.title}", 2.0)
        }
        library.likedTracks.take(40).forEach { track ->
            addSignals("${track.artist} ${track.title}", 1.5)
        }

        // 4. Recent listening events
        listeningHistory.takeLast(50).forEach { ev ->
            addSignals("${ev.artist} ${ev.title}", 1.2)
        }

        return scores
    }

    /**
     * Returns all supported chart regions (`ZZ`, `US`, `GB`, `KR`, `JP`, `ID`) ordered with
     * Global (`ZZ`) plus the user's highest-affinity detected regions first, followed by
     * device region (if supported) and the remaining global markets.
     */
    fun inferPreferredRegions(
        searchHistory: List<String> = emptyList(),
        library: LibraryState = LibraryState(),
        listeningHistory: List<ListeningEvent> = emptyList(),
        deviceCountry: String = YonsoundCatalogClient.defaultGl()
    ): List<String> {
        val scores = detectRegionScores(searchHistory, library, listeningHistory)
        val detectedOrdered = scores.entries
            .filter { it.value > 0.0 && it.key in YonsoundCatalogClient.SUPPORTED_CHART_REGIONS }
            .sortedByDescending { it.value }
            .map { it.key }

        val normalizedDevice = deviceCountry.trim().uppercase(Locale.ROOT)
        val ordered = LinkedHashSet<String>()
        // Always keep Global ("ZZ") first so Global Top Songs is front and center
        ordered.add("ZZ")
        // Then user's detected taste regions in affinity order
        detectedOrdered.forEach { ordered.add(it) }
        // Then device country if it's one of the supported regions
        if (normalizedDevice in YonsoundCatalogClient.SUPPORTED_CHART_REGIONS) {
            ordered.add(normalizedDevice)
        }
        // Fill remaining supported regions in canonical order
        YonsoundCatalogClient.SUPPORTED_CHART_REGIONS.forEach { ordered.add(it) }
        return ordered.toList()
    }

    internal fun detectRegionsInText(raw: String): Set<String> {
        val hits = LinkedHashSet<String>()
        var hasHangul = false
        var hasKana = false
        for (ch in raw) {
            val code = ch.code
            if (code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F) {
                hasHangul = true
            } else if (code in 0x3040..0x309F || code in 0x30A0..0x30FF) {
                hasKana = true
            }
        }
        if (hasHangul) hits.add("KR")
        if (hasKana) hits.add("JP")

        val lower = raw.lowercase(Locale.ROOT)
        if (krCues.containsMatchIn(lower)) hits.add("KR")
        if (jpCues.containsMatchIn(lower)) hits.add("JP")
        if (gbCues.containsMatchIn(lower)) hits.add("GB")
        if (usCues.containsMatchIn(lower)) hits.add("US")
        if (idCues.containsMatchIn(lower)) hits.add("ID")
        return hits
    }
}
