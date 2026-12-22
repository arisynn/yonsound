package com.yonsound.engine.radio

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.MusicSourceProvider
import com.yonsound.engine.catalog.RichHomeFeed
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.radio.SmartMixTextUtils.buildDefaultIndonesianMixes
import com.yonsound.engine.radio.SmartMixTextUtils.cleanArtist
import com.yonsound.engine.radio.SmartMixTextUtils.collectInterleavedCandidates
import com.yonsound.engine.radio.SmartMixTextUtils.interleaveFavoritesAndFresh
import com.yonsound.engine.radio.SmartMixTextUtils.normalizeArtist
import com.yonsound.engine.session.YonsoundSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.ZoneId

/**
 * Curates personalized Home recommendations ("Mix Untukmu", YonSound local mixes,
 * Daily Exploration, and "Lagu Untukmu") by combining on-device listening history, local library,
 * YouTube Music `RDAMVM` radio graphs, and rich `FEmusic_home` shelves.
 *
 * Delegates local/exploration mix generation to [SmartMixLocalBuilders] and text/pacing utilities to [SmartMixTextUtils].
 * Invariant: Pure JVM (compiled directly by both Android and `desktop` modules).
 */
internal object SmartMixCurator {

    internal data class YonsoundMixContext(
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
        // ECC-3: fetch FEmusic_home once via smartFeed.fetchRichHomeFeed and reuse its quickPicks
        // & albums shelves instead of issuing 3 separate FEmusic_home requests.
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
        val favoriteReleasesDeferred = async {
            fetchFavoriteArtistReleases(
                source = source,
                library = library,
                listeningHistory = listeningHistory
            )
        }

        // 100% local on-device YonSound mixes (computed immediately with zero network cost)
        val onRepeatMix = buildOnRepeatMix(library, listeningHistory, localTracks, nowMs)
        val forgottenMix = buildForgottenFavorites(library, listeningHistory, localTracks, nowMs)
        val deepCatalogMix = buildDeepCatalogGems(library, listeningHistory, localTracks, nowMs, zoneId)
        val localDeviceMixes = listOfNotNull(onRepeatMix, forgottenMix, deepCatalogMix)

        if (topSeeds.isEmpty() && library.likedArtists.isEmpty()) {
            val indieChillDeferred = async {
                safeCall { source.searchTracks("indie akustik santai indonesia", 12) }
            }
            val richHome = richHomeDeferred.await()
            val fallbackQuickPicks = if (richHome.quickPicks.isEmpty() && richHome.listenAgain.isEmpty()) {
                safeCall { source.getHomeQuickPicks(28) }
                    .ifEmpty { safeCall { source.searchTracks("lagu pop indonesia hits terbaru", 20) } }
            } else {
                emptyList()
            }
            val rawQuickPicks = (richHome.quickPicks + richHome.listenAgain + fallbackQuickPicks)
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
            val combinedMixes = (localDeviceMixes + remoteHomeMixes + defaultMixes)
                .distinctBy { it.id }
                .take(6)
            val albums = richHome.albums
                .ifEmpty { safeCall { source.getHomeAlbums(12) } }
                .distinctBy { it.id }
                .ifEmpty { safeCall { source.searchAlbums("top pop albums", 8) } }
            val favoriteReleases = favoriteReleasesDeferred.await()

            return@coroutineScope HomeRecommendations(
                mixes = combinedMixes,
                forYouTracks = diverseForYou,
                albums = albums.take(10),
                isPersonalized = localDeviceMixes.isNotEmpty() || richHome.listenAgain.isNotEmpty(),
                favoriteArtistReleases = favoriteReleases
            )
        }

        val radioPools = topSeeds.map { seed ->
            async { seed to safeCall { source.getRadioTracks(seed.id, 24) } }
        }.awaitAll()
        val likedArtistPools = library.likedArtists.take(2).map { artist ->
            async { safeCall { source.getArtistTracks(artist, 8) } }
        }.awaitAll()

        val richHome = richHomeDeferred.await()
        val fallbackQuickPicks = if (richHome.quickPicks.isEmpty() && richHome.listenAgain.isEmpty()) {
            safeCall { source.getHomeQuickPicks(16) }
        } else {
            emptyList()
        }
        val rawHomeQuickPicks = filterCleanTracks(
            (richHome.quickPicks + richHome.listenAgain + fallbackQuickPicks).distinctBy { it.id }
        )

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

        val mainMixFresh = runMixPipeline(
            candidates = allCandidates,
            context = YonsoundMixContext(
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

        localDeviceMixes.forEach { mixes += it }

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

        richHome.mixedForYou
            .filter { it.tracks.size >= 3 }
            .take(2)
            .forEach { mixes += it }

        val chillTracks = runMixPipeline(
            candidates = allCandidates,
            context = YonsoundMixContext(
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

        val upbeatTracks = runMixPipeline(
            candidates = allCandidates,
            context = YonsoundMixContext(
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
            runMixPipeline(
                candidates = allCandidates,
                context = YonsoundMixContext(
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
        val albums = richHome.albums
            .ifEmpty { safeCall { source.getHomeAlbums(12) } }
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

        library.likedArtists.forEach(::tryAdd)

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

    internal fun buildForgottenFavorites(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        minDaysUnplayed: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? = SmartMixLocalBuilders.buildForgottenFavorites(
        library, listeningHistory, localTracks, nowMs, minDaysUnplayed, minTracks, limit
    )

    internal fun buildOnRepeatMix(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        windowDays: Int = 14,
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? = SmartMixLocalBuilders.buildOnRepeatMix(
        library, listeningHistory, localTracks, nowMs, windowDays, minTracks, limit
    )

    internal fun buildDeepCatalogGems(
        library: LibraryState,
        listeningHistory: List<ListeningEvent>,
        localTracks: List<TrackItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        minTracks: Int = 2,
        limit: Int = 15
    ): SmartMix? = SmartMixLocalBuilders.buildDeepCatalogGems(
        library, listeningHistory, localTracks, nowMs, zoneId, minTracks, limit
    )

    internal fun buildDailyExplorationMix(
        candidates: List<TrackItem>,
        library: LibraryState,
        topSeeds: List<TrackItem> = rankUserSeeds(library, maxSeeds = 3),
        radioIds: Set<String> = emptySet(),
        homeIds: Set<String> = emptySet(),
        limit: Int = 14
    ): SmartMix? = SmartMixLocalBuilders.buildDailyExplorationMix(
        candidates, library, topSeeds, radioIds, homeIds, limit
    )

    internal fun runMixPipeline(
        candidates: List<TrackItem>,
        context: YonsoundMixContext,
        maxPerArtist: Int = 2,
        limit: Int = 12
    ): List<TrackItem> = SmartMixLocalBuilders.runMixPipeline(candidates, context, maxPerArtist, limit)

    internal fun filterCleanTracks(tracks: List<TrackItem>): List<TrackItem> =
        SmartMixTextUtils.filterCleanTracks(tracks)

    internal fun paceInterleave(
        tracks: List<TrackItem>,
        maxPerArtist: Int,
        limit: Int
    ): List<TrackItem> = SmartMixTextUtils.paceInterleave(tracks, maxPerArtist, limit)

    internal fun isKidsOrNonMusic(track: TrackItem): Boolean =
        SmartMixTextUtils.isKidsOrNonMusic(track)

    internal fun artistKey(track: TrackItem): String =
        SmartMixTextUtils.artistKey(track)

    private suspend inline fun <T> safeCall(block: () -> List<T>): List<T> = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}
