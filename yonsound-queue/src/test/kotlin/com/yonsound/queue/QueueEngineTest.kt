package com.yonsound.queue

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class QueueEngineTest {

    // -------------------------------------------------------------------------
    // 1. QueueSafetyFilter tests
    // -------------------------------------------------------------------------

    @Test
    fun `QueueSafetyFilter rejects kids songs non-music covers remixes and duplicates without over-filtering`() {
        val seed = track("seed1", "Pelangi", "HIVI!", durationMs = 218_000L)
        val candidates = listOf(
            track("kids1", "Lihat Kebunku (Taman Bungaku)", "Lagu Anak Indonesia"),
            track("kids2", "Pelangi-Pelangi (Lagu Anak)", "Kak Nunuk"),
            track("kids3", "Balonku Ada Lima", "Cocomelon Indonesia"),
            track("noise1", "ASMR Suara Hujan 1 Jam", "Sleep Sounds"),
            track("noise2", "Podcast Belajar Bisnis", "Creator Channel"),
            track("cover1", "Pelangi (Acoustic Cover)", "Random Singer"),
            track("remix1", "Sial (Sped Up)", "TikTok DJ"),
            track("karaoke1", "Remaja (Karaoke)", "Karaoke Channel"),
            track("dup_seed", "Pelangi (Official Music Video)", "HIVI! - Topic"),
            track("good1", "Remaja", "HIVI!"),
            track("good2", "Komang", "Raim Laode", official = false),
            track("good2_dup", "Komang (Official Audio)", "Raim Laode - Topic"),
            track("good3", "Monokrom", "Tulus")
        )

        val filtered = QueueSafetyFilter.filterCandidates(seed, candidates)
        val ids = filtered.map { it.id }

        assertFalse("kids1" in ids)
        assertFalse("kids2" in ids)
        assertFalse("kids3" in ids)
        assertFalse("noise1" in ids)
        assertFalse("noise2" in ids)
        assertFalse("cover1" in ids)
        assertFalse("remix1" in ids)
        assertFalse("karaoke1" in ids)
        assertFalse("dup_seed" in ids)
        assertFalse("good2_dup" in ids)

        // Genuine music kept even if isOfficialUpload=false (no over-filtering)
        assertEquals(listOf("good1", "good2", "good3"), ids)
    }

    @Test
    fun `QueueSafetyFilter filterQuickPicks and metadata helpers work cleanly`() {
        assertTrue(QueueSafetyFilter.hasOfficialUploadEvidence("Tulus - Topic", "Hati-Hati di Jalan", false))
        assertTrue(QueueSafetyFilter.hasOfficialUploadEvidence("Tulus", "Monokrom (Official Video)", true))
        assertFalse(QueueSafetyFilter.hasOfficialUploadEvidence("Random", "Monokrom (Official Video)", false))

        assertTrue(
            QueueSafetyFilter.sameScriptFamily(
                track("a", "Sial", "Mahalini"),
                track("b", "Komang", "Raim Laode")
            )
        )
        assertFalse(
            QueueSafetyFilter.sameScriptFamily(
                track("a", "Sial", "Mahalini"),
                track("b", "夜に駆ける", "YOASOBI")
            )
        )

        val picks = QueueSafetyFilter.filterQuickPicks(
            listOf(
                track("p1", "Lihat Kebunku", "Lagu Anak"),
                track("p2", "Sial (Karaoke)", "Karaoke"),
                track("p3", "Sial", "Mahalini"),
                track("p4", "Sial (Official Audio)", "Mahalini - Topic")
            )
        )
        assertEquals(listOf("p3"), picks.map { it.id })
    }

    // -------------------------------------------------------------------------
    // 2. YonsoundAutomixProvider tests
    // -------------------------------------------------------------------------

    @Test
    fun `YonsoundAutomixProvider supports RDAMVM initial fetch continuation automix chaining and mood chips`() = runTest {
        val calls = mutableListOf<String>()
        val chipChill = QueueMoodOption(id = "chip_chill", label = "Chill", params = "PARAM_CHILL")
        val chipDiscover = QueueMoodOption(id = "chip_discover", label = "Discover", params = "PARAM_DISCOVER")

        val gateway = object : YonsoundNextGateway {
            override suspend fun fetchNext(
                videoId: String?,
                playlistId: String?,
                continuation: String?,
                params: String?,
                tunerSetting: String?
            ): NextPanelResponse {
                calls += "v=$videoId|p=$playlistId|c=$continuation|params=$params|t=$tunerSetting"
                return when {
                    continuation == "CONT_TOKEN_1" -> NextPanelResponse(
                        tracks = listOf(track("cont_1", "Cont Track 1", "Artist C1")),
                        continuationToken = "CONT_TOKEN_2",
                        automixPlaylistId = "RDAMPL_AUTOMIX_1"
                    )
                    continuation == "CONT_EXHAUSTED" -> NextPanelResponse(tracks = emptyList())
                    params == "PARAM_CHILL" -> NextPanelResponse(
                        tracks = listOf(
                            track("chill_1", "Chill 1", "Artist Ch1"),
                            track("chill_2", "Chill 2", "Artist Ch2"),
                            track("chill_3", "Chill 3", "Artist Ch3")
                        ),
                        continuationToken = "CONT_CHILL_1",
                        moodChips = listOf(chipChill.copy(isSelected = true), chipDiscover)
                    )
                    playlistId == "RDAMPL_AUTOMIX_1" -> NextPanelResponse(
                        tracks = listOf(
                            track("auto_1", "Automix 1", "Artist A1"),
                            track("auto_2", "Automix 2", "Artist A2"),
                            track("auto_3", "Automix 3", "Artist A3")
                        ),
                        continuationToken = "CONT_AUTO_1",
                        automixPlaylistId = "RDAMPL_AUTOMIX_2"
                    )
                    playlistId == "RDAMVMseed1" -> NextPanelResponse(
                        tracks = listOf(
                            track("seed1", "Seed", "Seed Artist"),
                            track("next_1", "Next 1", "Artist 1"),
                            track("next_2", "Next 2", "Artist 2"),
                            track("next_3", "Next 3", "Artist 3")
                        ),
                        continuationToken = "CONT_TOKEN_1",
                        automixPlaylistId = "RDAMPL_AUTOMIX_1",
                        moodChips = listOf(chipChill, chipDiscover)
                    )
                    else -> NextPanelResponse()
                }
            }
        }

        val provider = YonsoundAutomixProvider(gateway)
        val seed = track("seed1", "Seed", "Seed Artist")

        // 1. Initial fetch -> RDAMVMseed1
        val initial = provider.fetch(QueueContext(seedTrack = seed))
        assertEquals(4, initial.tracks.size)
        assertEquals("CONT_TOKEN_1", initial.continuationToken)
        assertEquals("RDAMPL_AUTOMIX_1", initial.automixPlaylistId)
        assertEquals(2, initial.availableMoodChips.size)
        assertTrue(calls.last().contains("p=RDAMVMseed1"))

        // 2. Continuation token pagination
        val page2 = provider.fetch(
            QueueContext(
                seedTrack = seed,
                continuationToken = initial.continuationToken,
                automixPlaylistId = initial.automixPlaylistId
            )
        )
        assertEquals(listOf("cont_1"), page2.tracks.map { it.id })
        assertEquals("CONT_TOKEN_2", page2.continuationToken)
        assertTrue(calls.last().contains("c=CONT_TOKEN_1"))

        // 3. Exhausted continuation seamlessly chains into automixPlaylistId
        val chained = provider.fetch(
            QueueContext(
                seedTrack = seed,
                continuationToken = "CONT_EXHAUSTED",
                automixPlaylistId = "RDAMPL_AUTOMIX_1"
            )
        )
        assertEquals(listOf("auto_1", "auto_2", "auto_3"), chained.tracks.map { it.id })
        assertEquals("RDAMPL_AUTOMIX_2", chained.automixPlaylistId)

        // 4. Native mood chip passes exact YT Music playlistId & params without overriding tunerSetting
        val chipWithPlaylist = chipChill.copy(playlistId = "RDATmXvseed1")
        val moodBatch = provider.fetch(
            QueueContext(
                seedTrack = seed,
                activeMoodChip = chipWithPlaylist
            )
        )
        assertEquals(listOf("chill_1", "chill_2", "chill_3"), moodBatch.tracks.map { it.id })
        assertTrue(calls.last().contains("p=RDATmXvseed1"))
        assertTrue(calls.last().contains("params=PARAM_CHILL"))
        assertTrue(calls.last().contains("t=null"))

        // 5. Mood modes use live RDAT* prefixes instead of deprecated AUTOMIX_SETTING_* tuner values
        assertEquals(listOf("RDATmXv", "RDAMVM", "RD"), YonsoundAutomixProvider.playlistPrefixesFor(QueueMoodMode.CHILL))
        assertEquals(listOf("RDATmYv", "RDAMVM", "RD"), YonsoundAutomixProvider.playlistPrefixesFor(QueueMoodMode.UPBEAT))
        assertEquals(listOf("RDATiXv", "RDAMVM", "RD"), YonsoundAutomixProvider.playlistPrefixesFor(QueueMoodMode.DISCOVERY))
        assertEquals(listOf("RDATpYv", "RDAMVM", "RD"), YonsoundAutomixProvider.playlistPrefixesFor(QueueMoodMode.TASTE_MIX))
        assertEquals(listOf("RDAMVM", "RD"), YonsoundAutomixProvider.playlistPrefixesFor(QueueMoodMode.MATCH))
    }

    // -------------------------------------------------------------------------
    // 3. YonsoundTasteReranker tests
    // -------------------------------------------------------------------------

    @Test
    fun `YonsoundTasteReranker boosts liked artists completion co-occurrence and penalizes skips dismisses`() {
        val reranker = YonsoundTasteReranker(zoneId = ZoneOffset.UTC)
        val seed = track("seed", "Nothing", "Bruno Major")

        val tDismissed = track("dismissed", "Dismissed Song", "Artist X")
        val tSkipped = track("skipped", "Skipped Song", "Skipped Artist")
        val tNeutral = track("neutral", "Neutral Song", "Random Artist")
        val tLikedArtist = track("liked_artist", "Favorite Artist Song", "Laufey")
        val tCoOccur = track("co_occur", "Same Playlist Gem", "Daniel Caesar")
        val tCompleted = track("completed", "Finished Often", "Keshi")

        val now = 1_700_000_000_000L
        val oldTime = now - 20L * 24 * 3_600_000L

        val taste = UserTasteProfile(
            likedArtists = setOf("Laufey"),
            playlistCoOccurrencePairs = mapOf("seed" to setOf("co_occur")),
            skippedTrackIds = setOf("skipped"),
            skippedArtistPenalties = mapOf("Skipped Artist" to 2),
            dismissedTrackIds = setOf("dismissed"),
            listeningSignals = listOf(
                ListeningSignal("completed", "Keshi", listenedMs = 190_000L, durationMs = 200_000L, timestampMs = oldTime)
            ),
            currentHourOfDay = 21
        )

        val ctx = QueueContext(seedTrack = seed, tasteProfile = taste)
        val ranked = reranker.rerank(
            candidates = listOf(tDismissed, tSkipped, tNeutral, tLikedArtist, tCoOccur, tCompleted),
            context = ctx,
            nowMs = now
        )
        val ids = ranked.map { it.id }

        assertFalse("Dismissed track must be excluded", "dismissed" in ids)
        assertEquals("Skipped track/artist should be pushed to the very bottom", "skipped", ids.last())
        assertTrue(
            "Liked artist / co-occurrence / completed tracks should outrank neutral",
            ids.indexOf("liked_artist") < ids.indexOf("neutral") &&
                ids.indexOf("co_occur") < ids.indexOf("neutral") &&
                ids.indexOf("completed") < ids.indexOf("neutral")
        )
    }

    @Test
    fun `YonsoundTasteReranker enforces minimum 3 tracks gap between same artist when pool permits`() {
        val reranker = YonsoundTasteReranker(RerankConfig(minArtistSpacing = 3), ZoneOffset.UTC)
        val seed = track("seed", "Seed", "Seed Artist")
        val candidates = listOf(
            track("a1", "Song A1", "Artist A"),
            track("a2", "Song A2", "Artist A"),
            track("b1", "Song B1", "Artist B"),
            track("c1", "Song C1", "Artist C"),
            track("d1", "Song D1", "Artist D"),
            track("e1", "Song E1", "Artist E")
        )
        val ranked = reranker.rerank(candidates, QueueContext(seedTrack = seed))
        val firstA = ranked.indexOfFirst { it.artist == "Artist A" }
        val secondA = ranked.indexOfLast { it.artist == "Artist A" }

        assertTrue(firstA >= 0 && secondA > firstA)
        assertTrue(
            "Expected >= 3 intervening tracks between Artist A tracks (indices $firstA and $secondA)",
            (secondA - firstA) >= 4
        )
    }

    @Test
    fun `YonsoundTasteReranker applies time-of-day boost for matching listening slot`() {
        val reranker = YonsoundTasteReranker(zoneId = ZoneOffset.UTC)
        val seed = track("seed", "Seed", "Seed Artist")

        // Morning (07:00 UTC) and Night (22:00 UTC) timestamps 10 days ago (outside 3-day cooldown)
        val now = ZonedDateTime.of(2026, 5, 15, 22, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val morningTs = ZonedDateTime.of(2026, 5, 1, 7, 30, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val nightTs = ZonedDateTime.of(2026, 5, 1, 22, 30, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

        val morningArtistTrack = track("m_new", "Morning Song", "Morning Band")
        val nightArtistTrack = track("n_new", "Night Song", "Night Band")

        val tasteAtNight = UserTasteProfile(
            listeningSignals = listOf(
                ListeningSignal("m_old", "Morning Band", 180_000L, 200_000L, morningTs),
                ListeningSignal("n_old", "Night Band", 180_000L, 200_000L, nightTs)
            ),
            currentHourOfDay = 22
        )

        val scored = reranker.scoreCandidates(
            candidates = listOf(morningArtistTrack, nightArtistTrack),
            context = QueueContext(seedTrack = seed, tasteProfile = tasteAtNight),
            nowMs = now
        ).associateBy { it.track.id }

        assertTrue(
            "Night artist should get higher score during night slot (22:00)",
            (scored["n_new"]!!.score) > (scored["m_new"]!!.score)
        )
        assertTrue(scored["n_new"]!!.reasons.any { it.contains("time_of_day_night") })
    }

    // -------------------------------------------------------------------------
    // 4. DefaultQueueRecommendationEngine tests (Live Skip Adaptation & Rolling Seed)
    // -------------------------------------------------------------------------

    @Test
    fun `DefaultQueueRecommendationEngine triggers live skip adaptation after 2 consecutive fast skips`() = runTest {
        val seenContinuations = mutableListOf<String?>()
        val fakeProvider = object : QueueProvider {
            override val id: String = "fake_primary"
            override val priority: Int = 100
            override fun supports(context: QueueContext): Boolean = true
            override suspend fun fetch(context: QueueContext): QueueBatch {
                seenContinuations += context.continuationToken
                return QueueBatch(
                    tracks = listOf(
                        track("bad_next", "Bad Cluster Song", "Skipped Band"),
                        track("fresh_1", "Fresh Song 1", "Fresh Band 1"),
                        track("fresh_2", "Fresh Song 2", "Fresh Band 2")
                    ),
                    continuationToken = "NEXT_CONT"
                )
            }
        }

        val engine = DefaultQueueRecommendationEngine(providers = listOf(fakeProvider))
        val seed = track("seed", "Seed", "Seed Artist")

        // Initial fetch stores continuation token "NEXT_CONT"
        engine.nextBatch(QueueContext(seedTrack = seed))
        assertFalse(engine.isSkipRefreshPending())

        // 1st fast skip (< 20s) -> not enough to trigger shift yet
        engine.recordSkip(track("ap1", "Autoplay 1", "Skipped Band"), listenedMs = 8_000L)
        assertFalse(engine.isSkipRefreshPending())

        // 2nd consecutive fast skip (< 20s) -> triggers live skip adaptation!
        engine.recordSkip(track("ap2", "Autoplay 2", "Skipped Band"), listenedMs = 12_000L)
        assertTrue(engine.isSkipRefreshPending())
        assertTrue(engine.consumeSkipRefreshSignal())
        assertFalse(engine.isSkipRefreshPending())

        // Next batch must NOT reuse the invalidated continuation token, and must push Skipped Band down
        val shifted = engine.nextBatch(QueueContext(seedTrack = seed))
        assertEquals(null, seenContinuations.last())
        assertEquals("fresh_1", shifted.tracks.first().id)
        assertEquals("bad_next", shifted.tracks.last().id)
    }

    @Test
    fun `DefaultQueueRecommendationEngine shifts rolling seed after genuinely enjoyed track`() = runTest {
        val fetchedSeeds = mutableListOf<String>()
        val fakeProvider = object : QueueProvider {
            override val id: String = "fake_primary"
            override val priority: Int = 100
            override fun supports(context: QueueContext): Boolean = true
            override suspend fun fetch(context: QueueContext): QueueBatch {
                fetchedSeeds += context.seedTrack.id
                return QueueBatch(
                    tracks = listOf(track("rec_${fetchedSeeds.size}", "Rec", "Artist ${fetchedSeeds.size}"))
                )
            }
        }

        val engine = DefaultQueueRecommendationEngine(providers = listOf(fakeProvider))
        val seed1 = track("seed1", "Initial Song", "Artist 1", durationMs = 200_000L)
        val enjoyed = track("enjoyed1", "Enjoyed Song", "Artist 2", durationMs = 200_000L)

        engine.nextBatch(QueueContext(seedTrack = seed1))
        assertEquals("seed1", fetchedSeeds.last())

        // Listen > 60% -> updates rolling seed
        engine.recordCompletion(enjoyed, listenedMs = 150_000L, durationMs = 200_000L)
        assertEquals("enjoyed1", engine.currentRollingSeed()?.id)

        // Subsequent refill uses the rolling seed while session history retains seed1
        engine.nextBatch(QueueContext(seedTrack = seed1, sessionHistory = listOf(seed1, enjoyed)))
        assertEquals("enjoyed1", fetchedSeeds.last())
    }

    // -------------------------------------------------------------------------
    // 5. ListenBrainzProvider JSON parsing tests
    // -------------------------------------------------------------------------

    @Test
    fun `ListenBrainzProvider parses MusicBrainz MBID and ListenBrainz similar artists JSON`() {
        val mbJson = """
            {
              "artists": [
                { "id": "b10bbbfc-cf9e-42e0-be17-e2c3e1d2600d", "name": "The Beatles", "score": 100 }
              ]
            }
        """.trimIndent()
        assertEquals("b10bbbfc-cf9e-42e0-be17-e2c3e1d2600d", ListenBrainzProvider.parseArtistMbid(mbJson))

        val lbJson = """
            [
              { "artist_mbid": "m2", "name": "Laufey", "score": 420.5 },
              { "artist_mbid": "m1", "name": "Daniel Caesar", "score": 890.0 },
              { "artist_mbid": "m3", "name": "Laufey", "score": 100.0 }
            ]
        """.trimIndent()
        val parsed = ListenBrainzProvider.parseSimilarArtists(lbJson)
        assertEquals(2, parsed.size)
        assertEquals("Daniel Caesar", parsed[0].name)
        assertEquals("Laufey", parsed[1].name)
        assertNotNull(parsed[0].mbid)
    }

    // -------------------------------------------------------------------------
    // 6. YonsoundRecommendationPipeline tests
    // -------------------------------------------------------------------------

    @Test
    fun `YonsoundRecommendationPipeline exploration mix interleaves familiar and fresh tracks cleanly`() = runTest {
        val seed = track("seed", "Seed", "Seed Artist")
        val pool = listOf(
            track("fav1", "Fav 1", "Fav Artist 1"),
            track("fav2", "Fav 2", "Fav Artist 2"),
            track("fresh1", "Fresh 1", "New Artist 1"),
            track("fresh2", "Fresh 2", "New Artist 2"),
            track("fresh3", "Fresh 3", "New Artist 3"),
            track("fresh4", "Fresh 4", "New Artist 4"),
            track("kids_junk", "Lihat Kebunku", "Lagu Anak")
        )
        val pipeline = YonsoundRecommendationPipeline.forExplorationMix(
            collectors = listOf(CandidateCollector { pool }),
            familiarRatio = 1,
            freshRatio = 2,
            minArtistSpacing = 3
        )
        val ctx = QueueContext(
            seedTrack = seed,
            tasteProfile = UserTasteProfile(likedTrackIds = setOf("fav1", "fav2")),
            desiredCount = 6
        )

        val mix = pipeline.execute(ctx)
        val ids = mix.map { it.id }

        assertEquals(6, ids.size)
        assertFalse("kids_junk" in ids)
        // First item familiar, next two fresh (1:2 interleave pattern)
        assertTrue(ids[0] in setOf("fav1", "fav2"))
        assertTrue(ids[1].startsWith("fresh"))
        assertTrue(ids[2].startsWith("fresh"))
    }

    @Test
    fun `DefaultQueueRecommendationEngine continues playlist context using multi-seed vibe without duplicating playlist tracks`() = runTest {
        val queriedSeeds = mutableListOf<String>()
        val fakeProvider = object : QueueProvider {
            override val id: String = "fake_primary"
            override val priority: Int = 100
            override fun supports(context: QueueContext): Boolean = true
            override suspend fun fetch(context: QueueContext): QueueBatch {
                queriedSeeds += context.seedTrack.id
                return when (context.seedTrack.id) {
                    "pl_3" -> QueueBatch(
                        tracks = listOf(
                            track("pl_1", "Song 1", "Eminem"), // duplicate of playlist track -> must be excluded
                            track("rec_em", "Mockingbird", "Eminem"),
                            track("rec_rand", "Random Song", "Unrelated Artist")
                        )
                    )
                    "pl_2" -> QueueBatch(
                        tracks = listOf(
                            track("pl_3", "Song 3", "NewJeans"), // duplicate -> excluded
                            track("rec_ag", "Into You", "Ariana Grande")
                        )
                    )
                    "pl_1" -> QueueBatch(
                        tracks = listOf(
                            track("rec_nj", "Super Shy", "NewJeans")
                        )
                    )
                    else -> QueueBatch()
                }
            }
        }

        val playlistTracks = listOf(
            track("pl_1", "Song 1", "Eminem"),
            track("pl_2", "Song 2", "Ariana Grande"),
            track("pl_3", "Song 3", "NewJeans")
        )

        val engine = DefaultQueueRecommendationEngine(providers = listOf(fakeProvider))
        val batch = engine.nextBatch(
            QueueContext(
                seedTrack = playlistTracks.last(),
                currentTrack = playlistTracks.last(),
                currentQueue = playlistTracks,
                playlistContextTracks = playlistTracks,
                desiredCount = 5
            )
        )

        assertTrue("Expected multi-seed fanout across playlist seeds, got $queriedSeeds", queriedSeeds.size >= 2)
        val resultIds = batch.tracks.map { it.id }
        assertFalse("pl_1" in resultIds)
        assertFalse("pl_2" in resultIds)
        assertFalse("pl_3" in resultIds)
        assertEquals(4, resultIds.size)
        assertEquals(setOf("rec_em", "rec_ag", "rec_nj", "rec_rand"), resultIds.toSet())
        // All three playlist artists are already in the recent tail: spacing comes first here.
        assertEquals("rec_rand", resultIds.first())
    }

    @Test
    fun `Playlist context boosts relevant artists before applying artist spacing`() {
        val seed = track("seed", "Seed song", "Seed artist")
        val unrelated = track("random", "Other song", "Other artist")
        val relevant = track("relevant", "Another song", "Playlist artist")
        val saved = track("saved", "Saved song", "Playlist artist")
        val context = QueueContext(seedTrack = seed, currentTrack = seed)
        val candidates = listOf(unrelated, relevant)
        val reranker = YonsoundTasteReranker(zoneId = ZoneOffset.UTC)
        val baseline = reranker.scoreCandidates(candidates, context, nowMs = 0L).associateBy { it.track.id }
        val withPlaylist = reranker.scoreCandidates(
            candidates, context.copy(playlistContextTracks = listOf(saved)), nowMs = 0L
        ).associateBy { it.track.id }

        assertTrue(baseline.getValue(unrelated.id).score > baseline.getValue(relevant.id).score)
        assertTrue(withPlaylist.getValue(relevant.id).score > withPlaylist.getValue(unrelated.id).score)
        assertTrue("playlist_context_artist" in withPlaylist.getValue(relevant.id).reasons)
        assertFalse("playlist_context_artist" in withPlaylist.getValue(unrelated.id).reasons)
    }

    @Test
    fun `DefaultQueueRecommendationEngine runs secondary providers and playlist seeds lazily only when primary is below desiredCount`() = runTest {
        val primarySeeds = mutableListOf<String>()
        var primaryPoolSize = 4
        var secondarySupportsCalls = 0
        var secondaryFetchCalls = 0

        val primary = object : QueueProvider {
            override val id: String = YonsoundAutomixProvider.PROVIDER_ID
            override val priority: Int = 100
            override fun supports(context: QueueContext): Boolean = true
            override suspend fun fetch(context: QueueContext): QueueBatch {
                primarySeeds += context.seedTrack.id
                val tracks = if (context.seedTrack.id == "pl_3") {
                    (1..primaryPoolSize).map { i -> track("prim_$i", "Primary $i", "Primary Artist $i") }
                } else {
                    listOf(track("extra_${context.seedTrack.id}", "Extra ${context.seedTrack.id}", "Extra Artist ${context.seedTrack.id}"))
                }
                return QueueBatch(tracks = tracks)
            }
        }
        val secondaryDiscovery = object : QueueProvider {
            override val id: String = ListenBrainzProvider.PROVIDER_ID
            override val priority: Int = 50
            override fun supports(context: QueueContext): Boolean {
                secondarySupportsCalls++
                return true
            }
            override suspend fun fetch(context: QueueContext): QueueBatch {
                secondaryFetchCalls++
                return QueueBatch(tracks = listOf(track("lb_1", "Discovery 1", "Discovery Artist 1")))
            }
        }

        val playlistTracks = listOf(
            track("pl_1", "Song 1", "Artist One"),
            track("pl_2", "Song 2", "Artist Two"),
            track("pl_3", "Song 3", "Artist Three")
        )
        val engine = DefaultQueueRecommendationEngine(providers = listOf(primary, secondaryDiscovery))

        // 1. Primary returns >= desiredCount (4 >= 4): neither secondary provider nor secondary playlist seeds run
        val sufficient = engine.nextBatch(
            QueueContext(
                seedTrack = playlistTracks.last(),
                currentTrack = playlistTracks.last(),
                currentQueue = playlistTracks,
                playlistContextTracks = playlistTracks,
                activeMoodMode = QueueMoodMode.DISCOVERY,
                desiredCount = 4
            )
        )
        assertEquals(4, sufficient.tracks.size)
        assertEquals(listOf("pl_3"), primarySeeds)
        assertEquals(0, secondarySupportsCalls)
        assertEquals(0, secondaryFetchCalls)

        // 2. Primary returns < desiredCount (1 < 4): both secondary discovery provider and secondary playlist seeds run lazily
        primarySeeds.clear()
        primaryPoolSize = 1
        val sparse = engine.nextBatch(
            QueueContext(
                seedTrack = playlistTracks.last(),
                currentTrack = playlistTracks.last(),
                currentQueue = playlistTracks,
                playlistContextTracks = playlistTracks,
                activeMoodMode = QueueMoodMode.DISCOVERY,
                desiredCount = 4
            )
        )
        assertTrue("Expected secondary playlist seeds to run lazily, got $primarySeeds", primarySeeds.size >= 2)
        assertEquals(1, secondarySupportsCalls)
        assertEquals(1, secondaryFetchCalls)
        assertTrue("lb_1" in sparse.tracks.map { it.id })
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        durationMs: Long = 200_000L,
        official: Boolean = true
    ): QueueTrack = QueueTrack(
        id = id,
        title = title,
        artist = artist,
        durationMs = durationMs,
        isOfficialUpload = official
    )
}
