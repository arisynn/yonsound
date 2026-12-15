package com.yonsound.engine.search

import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundSmartFeed
import com.yonsound.engine.catalog.TasteRegionProfiler
import com.yonsound.engine.playback.PlaybackSessionSnapshot
import com.yonsound.engine.playback.PlaybackSessionStore
import com.yonsound.engine.playback.YonsoundMediaService
import com.yonsound.engine.radio.SmartMixCurator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime

class SmartSearchAndHomeTest {

    // =========================================================================
    // 1. LocalFuzzySearch Tests
    // =========================================================================

    @Test
    fun `LocalFuzzySearch matches typo query tuls monokrm to Monokrom by Tulus at top rank`() {
        val target = TrackItem(
            id = "t_monokrom",
            title = "Monokrom",
            artist = "Tulus",
            album = "Monokrom",
            durationMs = 215_000L
        )
        val sameArtistOther = TrackItem(
            id = "t_hati",
            title = "Hati-Hati di Jalan",
            artist = "Tulus",
            album = "Manusia",
            durationMs = 242_000L
        )
        val unrelated = TrackItem(
            id = "t_sial",
            title = "Sial",
            artist = "Mahalini",
            album = "Fabula",
            durationMs = 243_000L
        )
        val similarNoise = TrackItem(
            id = "t_monolog",
            title = "Monolog",
            artist = "Pamungkas",
            album = "Walk the Talk",
            durationMs = 207_000L
        )

        val library = LibraryState(
            likedTracks = listOf(unrelated, sameArtistOther, target),
            recentTracks = listOf(similarNoise)
        )

        val results = LocalFuzzySearch.search("tuls monokrm", library, limit = 10)
        assertTrue("Expected non-empty fuzzy matches", results.isNotEmpty())
        assertEquals("t_monokrom", results.first().id)
    }

    @Test
    fun `LocalFuzzySearch enforces strict Title greater than Artist greater than Album weight`() {
        val matchTitle = TrackItem(
            id = "match_title",
            title = "Senja",
            artist = "Artis Alpha",
            album = "Album Alpha",
            durationMs = 190_000L
        )
        val matchArtist = TrackItem(
            id = "match_artist",
            title = "Lagu Beta",
            artist = "Senja",
            album = "Album Beta",
            durationMs = 190_000L
        )
        val matchAlbum = TrackItem(
            id = "match_album",
            title = "Lagu Gamma",
            artist = "Artis Gamma",
            album = "Senja",
            durationMs = 190_000L
        )

        val ranked = LocalFuzzySearch.searchTracks(
            query = "senja",
            tracks = listOf(matchAlbum, matchArtist, matchTitle),
            limit = 10
        )

        assertEquals(listOf("match_title", "match_artist", "match_album"), ranked.map { it.id })
        val titleScore = LocalFuzzySearch.scoreTrack("senja", matchTitle)
        val artistScore = LocalFuzzySearch.scoreTrack("senja", matchArtist)
        val albumScore = LocalFuzzySearch.scoreTrack("senja", matchAlbum)
        assertTrue("Title ($titleScore) must outrank Artist ($artistScore)", titleScore > artistScore)
        assertTrue("Artist ($artistScore) must outrank Album ($albumScore)", artistScore > albumScore)
    }

    @Test
    fun `LocalFuzzySearch searches across liked playlists recent and local audio tracks`() {
        val liked = TrackItem("liked_1", "Interaksi", "Tulus", durationMs = 180_000L)
        val inPlaylist = TrackItem("pl_1", "Interlude Malam", "Hindia", durationMs = 200_000L)
        val recent = TrackItem("rec_1", "Internasional", "Barasuara", durationMs = 210_000L)
        val localFile = TrackItem(
            id = "local_1",
            title = "Interstellar Theme",
            artist = "Hans Zimmer",
            album = "Interstellar OST",
            durationMs = 240_000L,
            localUri = "content://local/interstellar.flac",
            audioFormat = "FLAC"
        )

        val library = LibraryState(
            likedTracks = listOf(liked),
            playlists = listOf(PlaylistItem("p1", "Favorit", tracks = listOf(inPlaylist))),
            recentTracks = listOf(recent)
        )

        val results = LocalFuzzySearch.search("inter", library, localAudioTracks = listOf(localFile), limit = 10)
        val ids = results.mapTo(HashSet()) { it.id }
        assertTrue("liked_1" in ids)
        assertTrue("pl_1" in ids)
        assertTrue("rec_1" in ids)
        assertTrue("local_1" in ids)
    }

    // =========================================================================
    // 2. SearchHistoryStore Tests
    // =========================================================================

    @Test
    fun `SearchHistoryStore records deduplicates removes clears and persists to disk`() {
        val tempDir = Files.createTempDirectory("yonsound_search_history_test").toFile()
        try {
            val file = File(tempDir, SearchHistoryStore.DEFAULT_FILE_NAME)
            val store = SearchHistoryStore(file)

            store.record("Tulus Monokrom")
            store.record("Hindia")
            store.record("tulus monokrom") // case-insensitive dedup -> moves to top
            assertEquals(listOf("tulus monokrom", "Hindia"), store.history.value)

            // Matching prioritizes prefix then substring
            store.record("Lagu Hindia Terbaik")
            assertEquals(listOf("Hindia", "Lagu Hindia Terbaik"), store.matching("hind", limit = 5))

            // Remove single entry case-insensitively
            store.remove("HINDIA")
            assertEquals(listOf("Lagu Hindia Terbaik", "tulus monokrom"), store.history.value)

            // Reload from disk verifies atomic persistence
            val reloaded = SearchHistoryStore(file)
            assertEquals(listOf("Lagu Hindia Terbaik", "tulus monokrom"), reloaded.history.value)

            // Max 30 entries cap
            for (i in 1..35) {
                reloaded.record("query $i")
            }
            assertEquals(SearchHistoryStore.MAX_ENTRIES, reloaded.history.value.size)
            assertEquals("query 35", reloaded.history.value.first())

            // Clear empties memory & disk
            reloaded.clear()
            assertTrue(reloaded.history.value.isEmpty())
            val afterClear = SearchHistoryStore(file)
            assertTrue(afterClear.history.value.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // =========================================================================
    // 3. YonsoundSmartFeed Pure Parser Tests
    // =========================================================================

    @Test
    fun `parseSearchSuggestions extracts history and search suggestions deduplicated`() {
        val json = JSONObject(
            """
            {
              "contents": [
                {
                  "searchSuggestionsSectionRenderer": {
                    "contents": [
                      {
                        "historySuggestionRenderer": {
                          "suggestion": { "runs": [{ "text": "tulus " }, { "text": "monokrom" }] }
                        }
                      },
                      {
                        "searchSuggestionRenderer": {
                          "suggestion": { "runs": [{ "text": "Tulus Monokrom" }] }
                        }
                      },
                      {
                        "searchSuggestionRenderer": {
                          "suggestion": { "runs": [{ "text": "tulus hati hati di jalan" }] }
                        }
                      },
                      {
                        "searchSuggestionRenderer": {
                          "navigationEndpoint": {
                            "searchEndpoint": { "query": "tulus pamit" }
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        )

        val parsed = YonsoundSmartFeed.parseSearchSuggestions(json)
        assertEquals(
            listOf("tulus monokrom", "tulus hati hati di jalan", "tulus pamit"),
            parsed
        )
    }

    @Test
    fun `parseTopResult parses SONG ARTIST and ALBUM from musicCardShelfRenderer`() {
        // 1. SONG
        val songJson = JSONObject(
            """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicCardShelfRenderer": {
                              "thumbnail": {
                                "musicThumbnailRenderer": {
                                  "thumbnail": {
                                    "thumbnails": [{ "url": "https://lh3.googleusercontent.com/song=w120-h120", "width": 120, "height": 120 }]
                                  }
                                }
                              },
                              "title": {
                                "runs": [{
                                  "text": "Monokrom",
                                  "navigationEndpoint": {
                                    "watchEndpoint": { "videoId": "songVid1234" }
                                  }
                                }]
                              },
                              "subtitle": {
                                "runs": [
                                  { "text": "Song" },
                                  { "text": " • " },
                                  {
                                    "text": "Tulus",
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "UC_tulus_01",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                        }
                                      }
                                    }
                                  },
                                  { "text": " • " },
                                  {
                                    "text": "Monokrom",
                                    "navigationEndpoint": {
                                      "browseEndpoint": {
                                        "browseId": "MPREb_monokrom",
                                        "browseEndpointContextSupportedConfigs": {
                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                                        }
                                      }
                                    }
                                  },
                                  { "text": " • " },
                                  { "text": "3:35" }
                                ]
                              }
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent()
        )
        val songTop = YonsoundSmartFeed.parseTopResult(songJson)
        assertNotNull(songTop)
        assertEquals(TopResultType.SONG, songTop!!.type)
        assertEquals("Monokrom", songTop.title)
        assertNotNull(songTop.track)
        assertEquals("songVid1234", songTop.track!!.id)
        assertEquals("Tulus", songTop.track!!.artist)
        assertEquals("Monokrom", songTop.track!!.album)
        assertEquals(215_000L, songTop.track!!.durationMs)

        // 2. ARTIST (even when buttons contain a shuffle watchEndpoint)
        val artistJson = JSONObject(
            """
            {
              "musicCardShelfRenderer": {
                "title": {
                  "runs": [{
                    "text": "Tulus",
                    "navigationEndpoint": {
                      "browseEndpoint": {
                        "browseId": "UC_tulus_01",
                        "browseEndpointContextSupportedConfigs": {
                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                        }
                      }
                    }
                  }]
                },
                "subtitle": { "runs": [{ "text": "Artist • 15M monthly audience" }] },
                "buttons": [{ "buttonRenderer": { "command": { "watchEndpoint": { "videoId": "shuffleVid99" } } } }]
              }
            }
            """.trimIndent()
        )
        val artistTop = YonsoundSmartFeed.parseTopResult(artistJson)
        assertNotNull(artistTop)
        assertEquals(TopResultType.ARTIST, artistTop!!.type)
        assertNotNull(artistTop.artist)
        assertEquals("UC_tulus_01", artistTop.artist!!.id)
        assertEquals("Tulus", artistTop.artist!!.name)

        // 3. ALBUM
        val albumJson = JSONObject(
            """
            {
              "musicCardShelfRenderer": {
                "title": {
                  "runs": [{
                    "text": "Manusia",
                    "navigationEndpoint": {
                      "browseEndpoint": {
                        "browseId": "MPREb_manusia2022",
                        "browseEndpointContextSupportedConfigs": {
                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                        }
                      }
                    }
                  }]
                },
                "subtitle": { "runs": [{ "text": "Album • Tulus • 2022" }] }
              }
            }
            """.trimIndent()
        )
        val albumTop = YonsoundSmartFeed.parseTopResult(albumJson)
        assertNotNull(albumTop)
        assertEquals(TopResultType.ALBUM, albumTop!!.type)
        assertNotNull(albumTop.album)
        assertEquals("MPREb_manusia2022", albumTop.album!!.id)
        assertEquals("Tulus", albumTop.album!!.artist)
        assertEquals("2022", albumTop.album!!.year)
    }

    @Test
    fun `parseRichHomeFeed parses Listen Again Quick Picks Mixed for You and Albums`() {
        val homeJson = JSONObject(
            """
            {
              "contents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "musicCarouselShelfRenderer": {
                        "header": {
                          "musicCarouselShelfBasicHeaderRenderer": {
                            "title": { "runs": [{ "text": "Dengarkan lagi" }] }
                          }
                        },
                        "contents": [
                          {
                            "musicTwoRowItemRenderer": {
                              "title": { "runs": [{ "text": "Komang" }] },
                              "subtitle": { "runs": [{ "text": "Raim Laode" }] },
                              "navigationEndpoint": { "watchEndpoint": { "videoId": "komang12345" } }
                            }
                          }
                        ]
                      }
                    },
                    {
                      "musicCarouselShelfRenderer": {
                        "header": {
                          "musicCarouselShelfBasicHeaderRenderer": {
                            "title": { "runs": [{ "text": "Quick picks" }] }
                          }
                        },
                        "contents": [
                          {
                            "musicResponsiveListItemRenderer": {
                              "playlistItemData": { "videoId": "quick123456" },
                              "flexColumns": [
                                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Sisa Rasa" }] } } },
                                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Mahalini • 4:14" }] } } }
                              ]
                            }
                          }
                        ]
                      }
                    },
                    {
                      "musicCarouselShelfRenderer": {
                        "header": {
                          "musicCarouselShelfBasicHeaderRenderer": {
                            "title": { "runs": [{ "text": "Mixed for you" }] }
                          }
                        },
                        "contents": [
                          {
                            "musicTwoRowItemRenderer": {
                              "title": { "runs": [{ "text": "My Supermix" }] },
                              "subtitle": { "runs": [{ "text": "Tulus, Hindia, Pamungkas" }] },
                              "navigationEndpoint": { "browseEndpoint": { "browseId": "VLRDCLAK5uy_supermix" } }
                            }
                          }
                        ]
                      }
                    },
                    {
                      "musicCarouselShelfRenderer": {
                        "header": {
                          "musicCarouselShelfBasicHeaderRenderer": {
                            "title": { "runs": [{ "text": "Album untukmu" }] }
                          }
                        },
                        "contents": [
                          {
                            "musicTwoRowItemRenderer": {
                              "title": { "runs": [{ "text": "Menari Dengan Bayangan" }] },
                              "subtitle": { "runs": [{ "text": "Album • Hindia • 2019" }] },
                              "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_hindia2019" } }
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )

        val feed = YonsoundSmartFeed.parseRichHomeFeed(homeJson)
        assertEquals(listOf("komang12345"), feed.listenAgain.map { it.id })
        assertEquals(listOf("quick123456"), feed.quickPicks.map { it.id })
        assertEquals(1, feed.mixedForYou.size)
        assertEquals("My Supermix", feed.mixedForYou.first().title)
        assertEquals(listOf("MPREb_hindia2019"), feed.albums.map { it.id })
    }

    @Test
    fun `parseMoodsAndGenres extracts navigation chips and skips top-level explore shortcuts`() {
        val json = JSONObject(
            """
            {
              "contents": {
                "gridRenderer": {
                  "items": [
                    {
                      "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [{ "text": "Charts" }] },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_charts" } }
                      }
                    },
                    {
                      "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [{ "text": "Santai" }] },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_moods_and_genres_category", "params": "ggMPOg1uX1JOQWZFeDByc2Jm" } }
                      }
                    },
                    {
                      "musicNavigationButtonRenderer": {
                        "buttonText": { "runs": [{ "text": "Fokus" }] },
                        "clickCommand": { "browseEndpoint": { "browseId": "FEmusic_moods_and_genres_category", "params": "ggMPOg1uX0UzVmZ5" } }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )

        val chips = YonsoundSmartFeed.parseMoodsAndGenres(json)
        assertEquals(listOf("Santai", "Fokus"), chips.map { it.title })
        assertEquals("ggMPOg1uX1JOQWZFeDByc2Jm", chips.first().params)
        assertEquals("Santai", chips.first().query)
    }

    // =========================================================================
    // 4. SmartMixCurator Overtone Local Mixes & Troi Pipeline Tests
    // =========================================================================

    @Test
    fun `buildForgottenFavorites surfaces old liked and high-play tracks while excluding recent ones`() {
        val dayMs = 24L * 60L * 60L * 1000L
        val nowMs = 1_750_000_000_000L

        val oldLiked = TrackItem("old_1", "Pamit", "Tulus", durationMs = 230_000L)
        val oldHighPlay = TrackItem("old_2", "Evaluasi", "Hindia", durationMs = 195_000L)
        val playedRecently = TrackItem("recent_1", "Sial", "Mahalini", durationMs = 240_000L)

        val library = LibraryState(
            likedTracks = listOf(oldLiked, playedRecently),
            playCounts = mapOf("old_1" to 4, "old_2" to 9, "recent_1" to 12)
        )
        val history = listOf(
            ListeningEvent("old_1", "Pamit", "Tulus", listenedMs = 210_000L, timestampMs = nowMs - 32 * dayMs, trackDurationMs = 230_000L),
            ListeningEvent("old_2", "Evaluasi", "Hindia", listenedMs = 190_000L, timestampMs = nowMs - 21 * dayMs, trackDurationMs = 195_000L),
            ListeningEvent("old_2", "Evaluasi", "Hindia", listenedMs = 185_000L, timestampMs = nowMs - 25 * dayMs, trackDurationMs = 195_000L),
            ListeningEvent("recent_1", "Sial", "Mahalini", listenedMs = 220_000L, timestampMs = nowMs - 3 * dayMs, trackDurationMs = 240_000L)
        )

        val mix = SmartMixCurator.buildForgottenFavorites(
            library = library,
            listeningHistory = history,
            nowMs = nowMs
        )

        assertNotNull(mix)
        assertEquals("Favorit Lama", mix!!.title)
        val ids = mix.tracks.map { it.id }
        assertTrue("old_1" in ids)
        assertTrue("old_2" in ids)
        assertFalse("recent_1" in ids)
    }

    @Test
    fun `buildOnRepeatMix ranks high completion rate and frequent recent tracks above skipped or stale ones`() {
        val dayMs = 24L * 60L * 60L * 1000L
        val nowMs = 1_750_000_000_000L

        val history = listOf(
            // Track A: 3 full plays in last 5 days (100% completion)
            ListeningEvent("rep_a", "Monokrom", "Tulus", listenedMs = 215_000L, timestampMs = nowMs - 1 * dayMs, trackDurationMs = 215_000L),
            ListeningEvent("rep_a", "Monokrom", "Tulus", listenedMs = 210_000L, timestampMs = nowMs - 2 * dayMs, trackDurationMs = 215_000L),
            ListeningEvent("rep_a", "Monokrom", "Tulus", listenedMs = 215_000L, timestampMs = nowMs - 4 * dayMs, trackDurationMs = 215_000L),
            // Track B: 2 full plays in last 10 days (95% completion)
            ListeningEvent("rep_b", "Komang", "Raim Laode", listenedMs = 210_000L, timestampMs = nowMs - 5 * dayMs, trackDurationMs = 220_000L),
            ListeningEvent("rep_b", "Komang", "Raim Laode", listenedMs = 205_000L, timestampMs = nowMs - 9 * dayMs, trackDurationMs = 220_000L),
            // Track C: played 5 times but always skipped at 15s (~7% completion) -> excluded
            ListeningEvent("skip_c", "Skip Track", "Artist C", listenedMs = 15_000L, timestampMs = nowMs - 1 * dayMs, trackDurationMs = 220_000L),
            ListeningEvent("skip_c", "Skip Track", "Artist C", listenedMs = 12_000L, timestampMs = nowMs - 2 * dayMs, trackDurationMs = 220_000L),
            // Track D: stale (25 days ago) -> outside 14-day window
            ListeningEvent("stale_d", "Old Song", "Artist D", listenedMs = 200_000L, timestampMs = nowMs - 25 * dayMs, trackDurationMs = 200_000L)
        )

        val mix = SmartMixCurator.buildOnRepeatMix(
            library = LibraryState(),
            listeningHistory = history,
            nowMs = nowMs
        )

        assertNotNull(mix)
        assertEquals("Sedang Sering Diputar", mix!!.title)
        assertEquals(listOf("rep_a", "rep_b"), mix.tracks.map { it.id })
    }

    @Test
    fun `buildDeepCatalogGems matches tracks to current listening time slot across playlists and local audio`() {
        val zone = ZoneId.of("Asia/Jakarta")
        val nightNow = ZonedDateTime.of(2026, 6, 15, 22, 30, 0, 0, zone).toInstant().toEpochMilli()
        val morningTime = ZonedDateTime.of(2026, 6, 14, 7, 30, 0, 0, zone).toInstant().toEpochMilli()
        val prevNight1 = ZonedDateTime.of(2026, 6, 14, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        val prevNight2 = ZonedDateTime.of(2026, 6, 13, 21, 45, 0, 0, zone).toInstant().toEpochMilli()

        val nightPlaylistTrack = TrackItem("night_pl", "Midnight Rain", "Laufey", durationMs = 180_000L)
        val nightLocalTrack = TrackItem(
            id = "night_local",
            title = "Malam Tenang (Acoustic)",
            artist = "Nadin Amizah",
            durationMs = 210_000L,
            localUri = "content://local/malam.flac",
            audioFormat = "FLAC"
        )
        val morningTrack = TrackItem("morning_1", "Workout Energy Pop", "Fast Band", durationMs = 170_000L)

        val library = LibraryState(
            playlists = listOf(PlaylistItem("p_night", "Malam", tracks = listOf(nightPlaylistTrack, morningTrack)))
        )
        val history = listOf(
            ListeningEvent("night_pl", nightPlaylistTrack.title, nightPlaylistTrack.artist, listenedMs = 175_000L, timestampMs = prevNight1, trackDurationMs = 180_000L),
            ListeningEvent("night_pl", nightPlaylistTrack.title, nightPlaylistTrack.artist, listenedMs = 170_000L, timestampMs = prevNight2, trackDurationMs = 180_000L),
            ListeningEvent("night_local", nightLocalTrack.title, nightLocalTrack.artist, listenedMs = 200_000L, timestampMs = prevNight1, trackDurationMs = 210_000L),
            ListeningEvent("morning_1", morningTrack.title, morningTrack.artist, listenedMs = 160_000L, timestampMs = morningTime, trackDurationMs = 170_000L)
        )

        val mix = SmartMixCurator.buildDeepCatalogGems(
            library = library,
            listeningHistory = history,
            localTracks = listOf(nightLocalTrack),
            nowMs = nightNow,
            zoneId = zone
        )

        assertNotNull(mix)
        assertEquals("Koleksi Mendalam", mix!!.title)
        assertTrue(mix.subtitle.contains("malam", ignoreCase = true))
        val topTwoIds = mix.tracks.take(2).mapTo(HashSet()) { it.id }
        assertTrue("Expected night_pl in top 2, got $topTwoIds", "night_pl" in topTwoIds)
        assertTrue("Expected night_local in top 2, got $topTwoIds", "night_local" in topTwoIds)
    }

    @Test
    fun `buildDailyExplorationMix filters non-music boosts likedArtists and spaces artists`() {
        val library = LibraryState(
            likedArtists = listOf(ArtistItem("UC_hindia", "Hindia"))
        )
        val candidates = listOf(
            TrackItem("kids_1", "Balonku Ada Lima", "Cocomelon Indonesia", durationMs = 120_000L),
            TrackItem("noise_1", "ASMR Hujan 1 Jam", "Sleep Sounds", durationMs = 300_000L),
            TrackItem("hindia_1", "Cincin", "Hindia", durationMs = 240_000L, isOfficialUpload = true),
            TrackItem("hindia_2", "Secukupnya", "Hindia", durationMs = 205_000L, isOfficialUpload = true),
            TrackItem("fresh_1", "Bertaut", "Nadin Amizah", durationMs = 310_000L, isOfficialUpload = true),
            TrackItem("fresh_2", "Gala Bunga Matahari", "Sal Priadi", durationMs = 210_000L, isOfficialUpload = true)
        )

        val mix = SmartMixCurator.buildDailyExplorationMix(
            candidates = candidates,
            library = library,
            radioIds = setOf("hindia_1", "fresh_1", "fresh_2")
        )

        assertNotNull(mix)
        assertEquals("Eksplorasi Harian", mix!!.title)
        val ids = mix.tracks.map { it.id }
        assertFalse("kids_1" in ids)
        assertFalse("noise_1" in ids)
        assertEquals("hindia_1", ids.first())
        // Verify no back-to-back same artist
        for (i in 0 until mix.tracks.lastIndex) {
            assertFalse(
                "Back-to-back artist at $i",
                SmartMixCurator.artistKey(mix.tracks[i]) == SmartMixCurator.artistKey(mix.tracks[i + 1])
            )
        }
    }

    @Test
    fun `TasteRegionProfiler adapts preferred regions to global searches and listening signals`() {
        val regions = TasteRegionProfiler.inferPreferredRegions(
            searchHistory = listOf("Eminem", "Ariana Grande", "NewJeans 하입보이", "K-Pop hits"),
            library = LibraryState(),
            listeningHistory = emptyList(),
            deviceCountry = "ID"
        )
        assertEquals("ZZ", regions.first())
        val topThree = regions.take(3).toSet()
        assertTrue("Expected US in top 3, got $regions", "US" in topThree)
        assertTrue("Expected KR in top 3, got $regions", "KR" in topThree)
        assertTrue("All 6 chart regions should be present", regions.containsAll(listOf("ZZ", "US", "GB", "KR", "JP", "ID")))
    }

    @Test
    fun `PlaybackSessionStore round-trips snapshot atomically and clears cleanly`() {
        val tempDir = Files.createTempDirectory("yonsound_session_store_test").toFile()
        try {
            val file = File(tempDir, PlaybackSessionStore.DEFAULT_FILE_NAME)
            val store = PlaybackSessionStore(file)
            val snap = PlaybackSessionSnapshot(
                queue = listOf(
                    TrackItem("track_01", "Loose", "Daniel Caesar", durationMs = 240_000L, audioFormat = "FLAC", bitrateKbps = 920, sampleRateHz = 44100),
                    TrackItem("track_02", "Super Shy", "NewJeans", durationMs = 154_000L)
                ),
                currentIndex = 1,
                positionMs = 42_500L,
                playbackContextTitle = "Night Drive",
                isPlaylistQueue = true,
                isArtistQueue = false,
                repeatMode = RepeatMode.ALL,
                shuffleEnabled = true,
                autoplayEnabled = false,
                savedAtEpochMs = 1_750_000_000_000L
            )
            store.save(snap)

            val loaded = store.load()
            assertNotNull(loaded)
            assertEquals(2, loaded!!.queue.size)
            assertEquals(1, loaded.currentIndex)
            assertEquals(42_500L, loaded.positionMs)
            assertEquals("Night Drive", loaded.playbackContextTitle)
            assertTrue(loaded.isPlaylistQueue)
            assertFalse(loaded.autoplayEnabled)
            assertEquals(RepeatMode.ALL, loaded.repeatMode)
            assertTrue(loaded.shuffleEnabled)
            assertEquals(920, loaded.queue[0].bitrateKbps)
            assertEquals(44100, loaded.queue[0].sampleRateHz)

            store.clear()
            assertEquals(null, store.load())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `YonsoundMediaService parses ReplayGain and R128 metadata and computes leveling gain`() {
        assertEquals(-4.2f, YonsoundMediaService.parseReplayGainDb("VC: REPLAYGAIN_TRACK_GAIN=-4.2 dB")!!, 0.01f)
        assertEquals(2.5f, YonsoundMediaService.parseReplayGainDb("TXXX: description=REPLAYGAIN_TRACK_GAIN, values=[+2.5 dB]")!!, 0.01f)
        assertEquals(3.0f, YonsoundMediaService.parseReplayGainDb("VC: R128_TRACK_GAIN=-512")!!, 0.01f)
        assertTrue(YonsoundMediaService.computeNormalizationGainDb(null, isLocal = true, formatLabel = "FLAC") > 0f)
        assertEquals(-5.0f, YonsoundMediaService.computeNormalizationGainDb(-5.0f, isLocal = false, formatLabel = "OPUS"), 0.01f)
    }
}
