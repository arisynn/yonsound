package com.yonsound.engine.radio

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.session.YonsoundSession
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.catalog.RichHomeFeed
import com.yonsound.engine.library.RewindAggregator
import com.yonsound.engine.catalog.MusicSourceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.text.Normalizer
import java.time.ZoneId
import java.util.Locale
import kotlin.math.min

/**
 * Curates personalized Home recommendations ("Mix Untukmu", Overtone local mixes, Troi-style
 * Daily Exploration, and "Lagu Untukmu") by combining on-device listening history, local library,
 * YouTube Music `RDAMVM` radio graphs, and rich `FEmusic_home` shelves.
 *
 * Self-contained with zero dependency on legacy `RadioFilter.choose`.
 */
internal object SmartMixCurator {
    private const val DAY_MS = 24L * 60L * 60L * 1000L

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
    private val chillCuePattern = Regex(
        """\b(acoustic|akustik|chill|lofi|lo-fi|ballad|slow|mellow|soft|indie|soul|jazz|r&b|piano|rain|midnight|senja|tenang|galau|santai|stripped|lullaby|malam|rindu)\b"""
    )
    private val upbeatCuePattern = Regex(
        """\b(dance|party|club|upbeat|funk|disco|pop|rock|groove|summer|anthem|energy|hype|electro|house|edm|synth|drive|beat|bop|fast|semangat|pagi)\b"""
    )
    private val eveningCuePattern = Regex(
        """\b(senja|sore|indie|soul|jazz|r&b|warm|sunset|akustik|acoustic|smooth|breeze|langit|kopi)\b"""
    )

    internal data class TroiContext(
        val seeds: List<TrackItem>,
        val tasteTracks: List<TrackItem>,
        val likedArtistKeys: Set<String>,
        val recentTrackIds: Set<String>,
        val radioCandidateIds: Set<String>,
        val homeCandidateIds: Set<String>,
        val mood: RadioMood
    )

    suspend fun buildHomeRecommendations(
        source: MusicSourceProvider,
        library: LibraryState,
        listeningHistory: List<ListeningEvent> = emptyList(),
        localTracks: List<TrackItem> = emptyList(),
        smartFeed: YonsoundSmartFeed? = null,
        session: YonsoundSession? = null,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): HomeRecommendations = coroutineScope {
        val topSeeds = rankUserSeeds(library, maxSeeds = 3)
        val richHomeDeferred = async {
            if (smartFeed != null) {
                try {
                    smartFeed.fetchRichHomeFeed(session)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    RichHomeFeed()
                }
            } else {
                RichHomeFeed()
            }
        }
        val homeAlbumsDeferred = async { safeCall { source.getHomeAlbums(12) } }
        val favoriteReleasesDeferred = async {
            fetchFavoriteArtistReleases(
                source = source,
                library = library,
                listeningHistory = listeningHistory
            )
        }

        // Overtone-inspired 100% local on-device mixes (computed immediately with zero network cost)
        val onRepeatMix = buildOnRepeatMix(library, listeningHistory, localTracks, nowMs)
        val forgottenMix = buildForgottenFavorites(library, listeningHistory, localTracks, nowMs)
        val deepCatalogMix = buildDeepCatalogGems(library, listeningHistory, localTracks, nowMs, zoneId)
        val localOvertoneMixes = listOfNotNull(onRepeatMix, forgottenMix, deepCatalogMix)

        if (topSeeds.isEmpty() && library.likedArtists.isEmpty()) {
            val quickPicksDeferred = async {
                safeCall { source.getHomeQuickPicks(28) }
                    .ifEmpty { safeCall { source.searchTracks("lagu pop indonesia hits terbaru", 20) } }
            }
            val indieChillDeferred = async {
                safeCall { source.searchTracks("indie akustik santai indonesia", 12) }
            }
            val richHome = richHomeDeferred.await()
            val rawQuickPicks = (richHome.quickPicks + richHome.listenAgain + quickPicksDeferred.await())
                .distinctBy { it.id }
            val indiePicks = indieChillDeferred.await()
            val quickPicks = filterCleanTracks(rawQuickPicks).ifEmpty { rawQuickPicks }
            val diverseForYou = paceInterleave(
                tracks = (quickPicks + indiePicks + localTracks).distinctBy { it.id },
                maxPerArtist = 2,
                limit = 16
            )
            val remoteHomeMixes = richHome.mixedForYou.filter { it.tracks.size >= 3 }.take(2)
            val defaultMixes = buildDefaultIndonesianMixes(quickPicks, indiePicks)
            val combinedMixes = (localOvertoneMixes + remoteHomeMixes + defaultMixes)
                .distinctBy { it.id }
                .take(6)
            val albums = (richHome.albums + homeAlbumsDeferred.await())
                .distinctBy { it.id }
                .ifEmpty { safeCall { source.searchAlbums("top pop albums", 8) } }
            val favoriteReleases = favoriteReleasesDeferred.await()

            return@coroutineScope HomeRecommendations(
                mixes = combinedMixes,
                forYouTracks = diverseForYou,
                albums = albums.take(10),
                isPersonalized = localOvertoneMixes.isNotEmpty() || richHome.listenAgain.isNotEmpty(),
                favoriteArtistReleases = favoriteReleases
            )
        }

        // Fetch RDAMVM radio graphs + liked artist tracks + home Quick Picks in parallel
        val quickPicksDeferred = async { safeCall { source.getHomeQuickPicks(16) } }
        val radioPools = topSeeds.map { seed ->
            async { seed to safeCall { source.getRadioTracks(seed.id, 24) } }
        }.awaitAll()
        val likedArtistPools = library.likedArtists.take(2).map { artist ->
            async { safeCall { source.getArtistTracks(artist, 8) } }
        }.awaitAll()

        val richHome = richHomeDeferred.await()
        val rawHomeQuickPicks = filterCleanTracks(
            (richHome.quickPicks + richHome.listenAgain + quickPicksDeferred.await()).distinctBy { it.id }
        )

        // Stage 1: Collect candidates across radio graphs, liked artists, rich FEmusic_home, and local library
        val allCandidates = collectInterleavedCandidates(
            radioPools.map { it.second } + likedArtistPools + listOf(richHome.listenAgain, richHome.quickPicks)
        )
        val allPoolIds = radioPools.flatMapTo(HashSet()) { (_, pool) -> pool.map { it.id } }
        val homeIds = (richHome.listenAgain + richHome.quickPicks).mapTo(HashSet()) { it.id }
        val tastePool = (library.likedTracks + library.recentTracks + localTracks).distinctBy { it.id }
        val likedArtistKeys = library.likedArtists.mapTo(HashSet()) { normalizeArtist(it.name) }
            .filterTo(HashSet()) { it.isNotEmpty() }
        val recentIds = library.recentTracks.take(15).mapTo(HashSet()) { it.id }

        val mixes = mutableListOf<SmartMix>()

        // 1. Mix Untukmu (anchor taste mix blending top seeds & Troi-scored pool)
        val mainMixFresh = runTroiPipeline(
            candidates = allCandidates,
            context = TroiContext(
                seeds = topSeeds,
                tasteTracks = tastePool,
                likedArtistKeys = likedArtistKeys,
                recentTrackIds = emptySet(),
                radioCandidateIds = allPoolIds,
                homeCandidateIds = homeIds,
                mood = RadioMood.TASTE_MIX
            ),
            maxPerArtist = 2,
            limit = 12
        )
        val mainMixTracks = interleaveFavoritesAndFresh(topSeeds, mainMixFresh, limit = 15)
        if (mainMixTracks.isNotEmpty()) {
            val artistNames = (topSeeds.map { cleanArtist(it.artist) } + library.likedArtists.map { cleanArtist(it.name) })
                .distinct()
                .take(2)
                .joinToString(", ")
            mixes += SmartMix(
                id = "mix_utama",
                title = "Mix Untukmu",
                subtitle = if (artistNames.isNotBlank()) "Berdasarkan $artistNames & lainnya" else "Racikan dari lagu favoritmu",
                mood = RadioMood.TASTE_MIX,
                tracks = mainMixTracks,
                coverUrls = mainMixTracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }

        // 2. Overtone 100% Local Smart Mixes (On Repeat, Forgotten Favorites, Deep Catalog Gems)
        localOvertoneMixes.forEach { mixes += it }

        // 3. Troi-style Daily Exploration (blends likedArtists, radio pools & rich FEmusic_home shelves)
        val dailyExploration = buildDailyExplorationMix(
            candidates = allCandidates + rawHomeQuickPicks,
            library = library,
            topSeeds = topSeeds,
            radioIds = allPoolIds,
            homeIds = homeIds,
            limit = 14
        )
        if (dailyExploration != null) {
            mixes += dailyExploration
        }

        // 4. Rich FEmusic_home "Mixed for You" remote cards (when signed in & hydrated)
        richHome.mixedForYou
            .filter { it.tracks.size >= 3 }
            .take(2)
            .forEach { mixes += it }

        // 5. Mood-focused mixes (Santai & Energi) via Troi pipeline
        val chillTracks = runTroiPipeline(
            candidates = allCandidates,
            context = TroiContext(
                seeds = topSeeds,
                tasteTracks = tastePool,
                likedArtistKeys = likedArtistKeys,
                recentTrackIds = emptySet(),
                radioCandidateIds = allPoolIds,
                homeCandidateIds = homeIds,
                mood = RadioMood.CHILL
            ),
            maxPerArtist = 2,
            limit = 12
        )
        if (chillTracks.size >= 3 && mixes.size < 6) {
            mixes += SmartMix(
                id = "mix_santai",
                title = "Mix Santai",
                subtitle = "Vibe tenang & seirama",
                mood = RadioMood.CHILL,
                tracks = chillTracks,
                coverUrls = chillTracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }

        val upbeatTracks = runTroiPipeline(
            candidates = allCandidates,
            context = TroiContext(
                seeds = topSeeds,
                tasteTracks = tastePool,
                likedArtistKeys = likedArtistKeys,
                recentTrackIds = emptySet(),
                radioCandidateIds = allPoolIds,
                homeCandidateIds = homeIds,
                mood = RadioMood.UPBEAT
            ),
            maxPerArtist = 2,
            limit = 12
        )
        if (upbeatTracks.size >= 3 && mixes.size < 6) {
            mixes += SmartMix(
                id = "mix_energi",
                title = "Energi & Ritme",
                subtitle = "Tempo segar penambah semangat",
                mood = RadioMood.UPBEAT,
                tracks = upbeatTracks,
                coverUrls = upbeatTracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
            )
        }

        val discoveryTracks = dailyExploration?.tracks.orEmpty().ifEmpty {
            runTroiPipeline(
                candidates = allCandidates,
                context = TroiContext(
                    seeds = topSeeds,
                    tasteTracks = tastePool,
                    likedArtistKeys = likedArtistKeys,
                    recentTrackIds = recentIds,
                    radioCandidateIds = allPoolIds,
                    homeCandidateIds = homeIds,
                    mood = RadioMood.DISCOVERY
                ),
                maxPerArtist = 1,
                limit = 12
            )
        }

        // "Putar Cepat / Lagu Untukmu": blend personalized favorites, discovery & rich home picks (max 2/artist)
        val forYou = paceInterleave(
            tracks = interleaveFavoritesAndFresh(
                favorites = (richHome.listenAgain.take(4) + topSeeds).distinctBy { it.id },
                fresh = (mainMixFresh + discoveryTracks + rawHomeQuickPicks).distinctBy { it.id },
                limit = 24
            ),
            maxPerArtist = 2,
            limit = 16
        )

        val primarySeed = topSeeds.firstOrNull()
        val albums = (richHome.albums + homeAlbumsDeferred.await())
            .distinctBy { it.id }
            .ifEmpty {
                val seedArtist = primarySeed?.artist?.let(::cleanArtist)
                    ?: library.likedArtists.firstOrNull()?.name?.let(::cleanArtist).orEmpty()
                if (seedArtist.isNotBlank()) safeCall { source.searchAlbums(seedArtist, 8) } else emptyList()
            }

        val favoriteReleases = favoriteReleasesDeferred.await()

        HomeRecommendations(
            mixes = mixes.distinctBy { it.id },
            forYouTracks = forYou,
            albums = albums.take(10),
            isPersonalized = true,
            favoriteArtistReleases = favoriteReleases
        )
    }

    /**
     * Best-effort fetch of recent releases (albums / singles / EPs) from the user's liked
     * and most frequently played artists, executed concurrently with bounded fan-out.
     */
    internal suspend fun fetchFavoriteArtistReleases(
        source: MusicSourceProvider,
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        maxArtists: Int = 4,
        limit: Int = 10
    ): List<AlbumItem> = coroutineScope {
        val candidates = selectTopFavoriteArtists(library, listeningHistory, maxArtists)
        if (candidates.isEmpty()) return@coroutineScope emptyList()

        val perArtistAlbums = candidates.map { artist ->
            async {
                if (artist.id.startsWith("UC")) {
                    val profile = try {
                        source.getArtistProfile(artist, limit = 6)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    if (profile != null) {
                        val releases = buildList {
                            profile.latestRelease?.let { add(it) }
                            addAll(profile.albums.take(2))
                            addAll(profile.singlesAndEps.take(2))
                        }
                        if (releases.isNotEmpty()) return@async releases
                    }
                }
                val cleanName = cleanArtist(artist.name)
                if (cleanName.isBlank()) return@async emptyList<AlbumItem>()
                val searched = safeCall { source.searchAlbums(cleanName, 4) }
                val targetKey = normalizeArtist(cleanName)
                val matched = searched.filter { album ->
                    val albumArtistKey = normalizeArtist(album.artist)
                    albumArtistKey == targetKey ||
                        albumArtistKey.contains(targetKey) ||
                        targetKey.contains(albumArtistKey)
                }
                (matched.ifEmpty { searched }).take(3)
            }
        }.awaitAll().flatten()

        perArtistAlbums
            .distinctBy { it.id }
            .sortedByDescending { it.year?.toIntOrNull() ?: 0 }
            .take(limit.coerceAtLeast(1))
    }

    private fun selectTopFavoriteArtists(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        maxArtists: Int
    ): List<ArtistItem> {
        val selected = mutableListOf<ArtistItem>()
        val seenKeys = HashSet<String>()

        fun tryAdd(artist: ArtistItem) {
            if (selected.size >= maxArtists) return
            val clean = cleanArtist(artist.name)
            val key = normalizeArtist(clean)
            if (key.isBlank() || key == "unknown" || key == "youtube music" || key == "artis tidak dikenal") return
            if (seenKeys.add(key)) {
                selected += artist.copy(name = clean)
            }
        }

        // 1. Explicitly liked artists first (they often have UC... IDs for direct profile lookup)
        library.likedArtists.forEach(::tryAdd)

        // 2. Top played artists from listening history & library tracks
        if (selected.size < maxArtists) {
            val artistScores = LinkedHashMap<String, Pair<String, Double>>()
            fun bump(rawArtist: String, weight: Double) {
                val clean = cleanArtist(rawArtist)
                val key = normalizeArtist(clean)
                if (key.isBlank() || key == "unknown" || key == "youtube music" || key == "artis tidak dikenal") return
                val prev = artistScores[key]
                artistScores[key] = (prev?.first ?: clean) to ((prev?.second ?: 0.0) + weight)
            }

            listeningHistory.takeLast(80).forEach { ev -> bump(ev.artist, 2.0) }
            library.likedTracks.take(40).forEach { t -> bump(t.artist, 2.5) }
            library.recentTracks.take(25).forEach { t -> bump(t.artist, 1.8) }

            artistScores.entries
                .sortedByDescending { it.value.second }
                .forEach { (key, nameAndScore) ->
                    tryAdd(ArtistItem(id = "artist_$key", name = nameAndScore.first))
                }
        }

        return selected
    }

    /**
     * Ranks the user's top seed tracks by play count, likes, and recency with artist diversity.
     * Kept compatible with existing tests.
     */
    internal fun rankUserSeeds(library: LibraryState, maxSeeds: Int = 3): List<TrackItem> {
        val knownById = LinkedHashMap<String, TrackItem>()
        library.likedTracks.forEach { knownById.putIfAbsent(it.id, it) }
        library.recentTracks.forEach { knownById.putIfAbsent(it.id, it) }
        if (knownById.isEmpty()) return emptyList()

        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val likedArtistKeys = library.likedArtists.mapTo(HashSet()) { normalizeArtist(it.name) }
        val recentRank = library.recentTracks.withIndex().associate { it.value.id to it.index }

        val cleanSeeds = knownById.values.filterNot(::isKidsOrNonMusic)
        val pool = cleanSeeds.ifEmpty { knownById.values.toList() }

        return pool
            .sortedByDescending { track ->
                val plays = library.playCounts[track.id] ?: 0
                val likeBoost = if (track.id in likedIds) 3.0 else 0.0
                val artistBoost = if (artistKey(track) in likedArtistKeys) 1.5 else 0.0
                val recencyBoost = recentRank[track.id]?.let { idx -> (10.0 - idx * 0.4).coerceAtLeast(0.0) } ?: 0.0
                plays * 2.5 + likeBoost + artistBoost + recencyBoost
            }
            .distinctBy(::artistKey)
            .take(maxSeeds)
    }

    // =========================================================================
    // OVERTONE-INSPIRED 100% LOCAL ON-DEVICE SMART MIXES
    // =========================================================================

    /**
     * **Favorit Lama (Forgotten Favorites)**:
     * Liked tracks or high play-count tracks NOT played in the last 14–30+ days.
     */
    internal fun buildForgottenFavorites(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        minDaysUnplayed: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        val cutoffMs = nowMs - minDaysUnplayed.coerceAtLeast(1) * DAY_MS
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        if (catalog.isEmpty()) return null

        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val recentIds = library.recentTracks.take(10).mapTo(HashSet()) { it.id }

        val lastPlayedById = HashMap<String, Long>()
        val historyPlaysById = HashMap<String, Int>()
        for (ev in listeningHistory) {
            if (ev.timestampMs > nowMs + 60_000L) continue
            val prev = lastPlayedById[ev.trackId]
            if (prev == null || ev.timestampMs > prev) {
                lastPlayedById[ev.trackId] = ev.timestampMs
            }
            if (RewindAggregator.qualifiesAsListen(ev.listenedMs, ev.trackDurationMs)) {
                historyPlaysById[ev.trackId] = (historyPlaysById[ev.trackId] ?: 0) + 1
            }
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, track) in catalog) {
            if (isKidsOrNonMusic(track)) continue
            val isLiked = trackId in likedIds
            val totalPlays = maxOf(library.playCounts[trackId] ?: 0, historyPlaysById[trackId] ?: 0)
            if (!isLiked && totalPlays < 2) continue

            val lastPlayed = lastPlayedById[trackId]
            val isStale = when {
                lastPlayed != null -> lastPlayed <= cutoffMs
                // Liked track with zero recorded plays in history, while user does have listening history
                isLiked && listeningHistory.isNotEmpty() && trackId !in recentIds -> true
                else -> false
            }
            if (!isStale) continue

            val daysAgo = if (lastPlayed != null) {
                ((nowMs - lastPlayed).coerceAtLeast(0L) / DAY_MS.toDouble()).coerceAtMost(120.0)
            } else {
                30.0
            }
            val score = (if (isLiked) 14.0 else 0.0) +
                totalPlays * 3.2 +
                min(daysAgo, 90.0) * 0.35
            scored += track to score
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        return SmartMix(
            id = "mix_favorit_lama",
            title = "Favorit Lama",
            subtitle = "Lagu favorit yang lama tak kamu putar",
            mood = RadioMood.TASTE_MIX,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    /**
     * **Sedang Sering Diputar (On Repeat)**:
     * Tracks with the highest completion rate (`listenedMs / trackDurationMs`) and play frequency
     * in the last 7–14 days.
     */
    internal fun buildOnRepeatMix(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        windowDays: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        if (listeningHistory.isEmpty()) return null
        val windowStartMs = nowMs - windowDays.coerceAtLeast(1) * DAY_MS
        val recent7DayStartMs = nowMs - 7L * DAY_MS
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }

        class RepeatAcc(
            var plays: Int = 0,
            var recent7DayPlays: Int = 0,
            var completionSum: Double = 0.0,
            var latestTs: Long = 0L
        )

        val stats = LinkedHashMap<String, RepeatAcc>()
        for (ev in listeningHistory) {
            if (ev.timestampMs < windowStartMs || ev.timestampMs > nowMs + 60_000L) continue
            if (ev.listenedMs <= 0L) continue
            val completion = computeCompletionRate(ev)
            val acc = stats.getOrPut(ev.trackId) { RepeatAcc() }
            acc.plays++
            if (ev.timestampMs >= recent7DayStartMs) acc.recent7DayPlays++
            acc.completionSum += completion
            if (ev.timestampMs > acc.latestTs) acc.latestTs = ev.timestampMs
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, acc) in stats) {
            val track = catalog[trackId] ?: continue
            if (isKidsOrNonMusic(track)) continue
            val avgCompletion = acc.completionSum / acc.plays.toDouble()
            // Exclude tracks that were consistently skipped early
            if (avgCompletion < 0.30) continue
            val score = acc.plays * (0.5 + 1.6 * avgCompletion) +
                acc.recent7DayPlays * 0.75 +
                avgCompletion * 2.5 +
                if (trackId in likedIds) 0.6 else 0.0
            scored += track to score
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        return SmartMix(
            id = "mix_sering_diputar",
            title = "Sedang Sering Diputar",
            subtitle = "Lagu dengan putaran tuntas tertinggi",
            mood = RadioMood.MATCH,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    /**
     * **Koleksi Mendalam (Deep Catalog Gems)**:
     * Tracks from user playlists, listening history, and local audio matching the current
     * listening time slot (*Pagi / Siang / Sore / Malam*).
     */
    internal fun buildDeepCatalogGems(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? {
        val currentSlot = RewindAggregator.classifyTimeSlot(nowMs, zoneId)
        val catalog = buildKnownTrackCatalog(library, listeningHistory, localTracks)
        if (catalog.size < minTracks) return null

        val playlistTrackIds = library.playlists.flatMapTo(HashSet()) { pl -> pl.tracks.map { it.id } }
        val localTrackIds = localTracks.mapTo(HashSet()) { it.id }
        val likedIds = library.likedTracks.mapTo(HashSet()) { it.id }
        val topRecentIds = library.recentTracks.take(3).mapTo(HashSet()) { it.id }

        val slotTrackCounts = HashMap<String, Int>()
        val slotArtistCounts = HashMap<String, Int>()
        val totalTrackCounts = HashMap<String, Int>()

        for (ev in listeningHistory) {
            if (!RewindAggregator.qualifiesAsListen(ev.listenedMs, ev.trackDurationMs)) continue
            totalTrackCounts[ev.trackId] = (totalTrackCounts[ev.trackId] ?: 0) + 1
            val evSlot = RewindAggregator.classifyTimeSlot(ev.timestampMs, zoneId)
            if (evSlot == currentSlot) {
                slotTrackCounts[ev.trackId] = (slotTrackCounts[ev.trackId] ?: 0) + 1
                val aKey = normalizeArtist(ev.artist)
                if (aKey.isNotEmpty()) {
                    slotArtistCounts[aKey] = (slotArtistCounts[aKey] ?: 0) + 1
                }
            }
        }

        val scored = mutableListOf<Pair<TrackItem, Double>>()
        for ((trackId, track) in catalog) {
            if (isKidsOrNonMusic(track)) continue
            val inDeepCatalog = trackId in playlistTrackIds ||
                trackId in localTrackIds ||
                trackId in totalTrackCounts ||
                trackId in likedIds
            if (!inDeepCatalog) continue

            val slotPlays = slotTrackCounts[trackId] ?: 0
            val totalPlays = maxOf(totalTrackCounts[trackId] ?: 0, library.playCounts[trackId] ?: 0)
            val slotRatio = if (totalPlays > 0) slotPlays.toDouble() / totalPlays.toDouble() else 0.0
            val artistSlotPlays = slotArtistCounts[artistKey(track)] ?: 0
            val vibeBoost = slotVibeScore(track, currentSlot)

            var score = slotPlays * 6.0 +
                slotRatio * 8.0 +
                min(artistSlotPlays, 5) * 1.6 +
                vibeBoost

            if (trackId in playlistTrackIds) score += 2.2
            if (trackId in localTrackIds) score += 2.5
            if (trackId in likedIds) score += 1.0
            // Slight nudge away from the top-3 just-played songs so deeper gems shine
            if (trackId in topRecentIds && slotPlays == 0) score -= 2.5

            if (score > 0.5) {
                scored += track to score
            }
        }

        if (scored.size < minTracks) return null
        val ordered = paceInterleave(
            tracks = scored.sortedByDescending { it.second }.map { it.first },
            maxPerArtist = 2,
            limit = limit
        )
        if (ordered.size < minTracks) return null

        val slotMood = when (currentSlot) {
            ListeningTimeSlot.MORNING -> RadioMood.UPBEAT
            ListeningTimeSlot.AFTERNOON -> RadioMood.MATCH
            ListeningTimeSlot.EVENING -> RadioMood.CHILL
            ListeningTimeSlot.NIGHT -> RadioMood.CHILL
        }

        return SmartMix(
            id = "mix_koleksi_mendalam",
            title = "Koleksi Mendalam",
            subtitle = "Pilihan koleksi untuk suasana ${currentSlot.label.lowercase(Locale.ROOT)}",
            mood = slotMood,
            tracks = ordered,
            coverUrls = ordered.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    // =========================================================================
    // TROI-STYLE EXPLORATION PIPELINE (Collect -> Filter -> Score -> Pace)
    // =========================================================================

    /**
     * **Eksplorasi Harian (Daily Exploration)**:
     * Troi-style modular pipeline (`Collect -> Filter -> Score -> Pace Interleave`)
     * blending `likedArtists`, radio pools, and rich `FEmusic_home` shelves.
     */
    internal fun buildDailyExplorationMix(
        candidates: List<TrackItem>,
        library: LibraryState,
        topSeeds: List<TrackItem> = rankUserSeeds(library, maxSeeds = 3),
        radioIds: Set<String> = emptySet(),
        homeIds: Set<String> = emptySet(),
        limit: Int = 14
    ): SmartMix? {
        val likedArtistKeys = library.likedArtists.mapTo(HashSet()) { normalizeArtist(it.name) }
            .filterTo(HashSet()) { it.isNotEmpty() }
        val tastePool = (library.likedTracks + library.recentTracks).distinctBy { it.id }
        val recentIds = library.recentTracks.take(15).mapTo(HashSet()) { it.id }

        val tracks = runTroiPipeline(
            candidates = candidates,
            context = TroiContext(
                seeds = topSeeds,
                tasteTracks = tastePool,
                likedArtistKeys = likedArtistKeys,
                recentTrackIds = recentIds,
                radioCandidateIds = radioIds,
                homeCandidateIds = homeIds,
                mood = RadioMood.DISCOVERY
            ),
            maxPerArtist = 1,
            limit = limit
        )
        if (tracks.size < 3) return null

        return SmartMix(
            id = "mix_eksplorasi_harian",
            title = "Eksplorasi Harian",
            subtitle = "Temuan segar sesuai selera musikmu",
            mood = RadioMood.DISCOVERY,
            tracks = tracks,
            coverUrls = tracks.mapNotNull { it.thumbnailUrl }.distinct().take(4)
        )
    }

    /**
     * Self-contained 4-stage Troi recommendation pipeline:
     * 1. Collect & deduplicate
     * 2. Filter non-music, kids songs, and noisy versions
     * 3. Score by taste affinity (`likedArtists`, seeds), provenance, mood, and recency
     * 4. Pace-interleave with strict artist spacing (no back-to-back same artist)
     */
    internal fun runTroiPipeline(
        candidates: List<TrackItem>,
        context: TroiContext,
        maxPerArtist: Int = 2,
        limit: Int = 12
    ): List<TrackItem> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        // Stage 2: Filter non-music/kids/noise and deduplicate by ID & normalized song fingerprint
        val filtered = filterCleanTracks(candidates)
            .filterNot { it.id in context.recentTrackIds && context.mood == RadioMood.DISCOVERY }
        if (filtered.isEmpty()) return emptyList()

        val seedIds = context.seeds.mapTo(HashSet()) { it.id }
        val seedArtists = context.seeds.mapTo(HashSet()) { artistKey(it) }
        val tasteArtists = context.tasteTracks.mapTo(HashSet()) { artistKey(it) }

        // Stage 3: Score by taste, likedArtists, provenance, mood, and recency/novelty
        val scored = filtered.mapIndexed { index, track ->
            val rankScore = (1.0 - (index.toDouble() / (filtered.size + 4))).coerceAtLeast(0.1) * 28.0
            val aKey = artistKey(track)
            val text = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
            val fromRadio = track.id in context.radioCandidateIds
            val fromHome = track.id in context.homeCandidateIds

            var score = rankScore
            if (fromRadio) score += 18.0
            if (fromHome) score += 12.0
            if (track.isOfficialUpload || track.artist.contains(topicSuffix)) score += 8.0
            if (aKey in context.likedArtistKeys) score += 16.0
            if (track.id in context.recentTrackIds) score -= 10.0

            val isChill = chillCuePattern.containsMatchIn(text)
            val isUpbeat = upbeatCuePattern.containsMatchIn(text)

            when (context.mood) {
                RadioMood.MATCH -> {
                    if (aKey in seedArtists) score += 8.0
                    if (aKey in tasteArtists) score += 6.0
                }
                RadioMood.TASTE_MIX -> {
                    if (aKey in tasteArtists) score += 14.0
                    if (aKey in seedArtists) score += 6.0
                }
                RadioMood.CHILL -> {
                    if (isChill) score += 20.0
                    if (isUpbeat) score -= 14.0
                    if (track.durationMs in 150_000L..340_000L) score += 4.0
                }
                RadioMood.UPBEAT -> {
                    if (isUpbeat) score += 20.0
                    if (isChill) score -= 14.0
                    if (track.durationMs in 140_000L..250_000L) score += 4.0
                }
                RadioMood.DISCOVERY -> {
                    if (track.id in seedIds) score -= 24.0
                    if (aKey in context.likedArtistKeys && track.id !in context.recentTrackIds) {
                        score += 10.0
                    } else if (aKey in seedArtists) {
                        score -= 12.0
                    } else if (aKey !in tasteArtists) {
                        score += 14.0
                    }
                }
            }

            track to score
        }.sortedByDescending { it.second }.map { it.first }

        // Stage 4: Pace-interleave with artist spacing
        return paceInterleave(scored, maxPerArtist = maxPerArtist, limit = limit)
    }

    internal fun filterCleanTracks(tracks: List<TrackItem>): List<TrackItem> =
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

    /**
     * Paces a ranked track list so the same artist never appears back-to-back and never exceeds
     * [maxPerArtist] entries in the resulting mix.
     */
    internal fun paceInterleave(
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

        // Fill remaining slots from deferred tracks if they don't repeat the last artist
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

    private fun collectInterleavedCandidates(pools: List<List<TrackItem>>): List<TrackItem> {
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

    private fun buildKnownTrackCatalog(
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

    private fun computeCompletionRate(event: ListeningEvent): Double =
        when {
            event.trackDurationMs > 0L -> (event.listenedMs.toDouble() / event.trackDurationMs.toDouble()).coerceIn(0.0, 1.0)
            event.listenedMs >= 120_000L -> 0.90
            event.listenedMs >= 60_000L -> 0.72
            event.listenedMs >= 30_000L -> 0.50
            else -> 0.20
        }

    private fun slotVibeScore(track: TrackItem, slot: ListeningTimeSlot): Double {
        val text = "${track.title} ${track.artist} ${track.album.orEmpty()}".lowercase(Locale.ROOT)
        return when (slot) {
            ListeningTimeSlot.MORNING -> if (upbeatCuePattern.containsMatchIn(text)) 3.0 else if (chillCuePattern.containsMatchIn(text)) 1.5 else 0.5
            ListeningTimeSlot.AFTERNOON -> if (upbeatCuePattern.containsMatchIn(text)) 3.5 else 0.8
            ListeningTimeSlot.EVENING -> if (eveningCuePattern.containsMatchIn(text)) 3.5 else if (chillCuePattern.containsMatchIn(text)) 2.0 else 0.5
            ListeningTimeSlot.NIGHT -> if (chillCuePattern.containsMatchIn(text)) 3.8 else if (upbeatCuePattern.containsMatchIn(text)) -0.5 else 0.5
        }
    }

    private fun interleaveFavoritesAndFresh(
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

    private fun buildDefaultIndonesianMixes(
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

    internal fun isKidsOrNonMusic(track: TrackItem): Boolean {
        val text = normalizedText(track)
        return kidsPattern.containsMatchIn(text) || nonMusicPattern.containsMatchIn(text)
    }

    internal fun artistKey(track: TrackItem): String = normalizeArtist(track.artist)

    private fun normalizeArtist(artist: String): String =
        normalize(artist.replace(topicSuffix, ""))

    private fun cleanArtist(artist: String): String =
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

    private suspend inline fun <T> safeCall(block: () -> List<T>): List<T> = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}
