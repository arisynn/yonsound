package com.yonsound.engine.radio

import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.catalog.YonsoundNextFeed
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRadioTest {

    @Test
    fun `parseNextRadioTracks extracts RDAMVM playlist panel tracks`() {
        val json = JSONObject(
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "panel": [
                    {
                      "playlistPanelVideoRenderer": {
                        "videoId": "abc12345678",
                        "title": { "runs": [{ "text": "Easily" }] },
                        "shortBylineText": { "runs": [{ "text": "Bruno Major • 2017" }] },
                        "lengthText": { "runs": [{ "text": "3:29" }] },
                        "thumbnail": {
                          "thumbnails": [{ "url": "https://lh3.googleusercontent.com/test=w120-h120", "width": 120, "height": 120 }]
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        val parsed = YonsoundCatalogClient.parseNextRadioTracks(json)
        assertEquals(1, parsed.size)
        assertEquals("abc12345678", parsed[0].id)
        assertEquals("Easily", parsed[0].title)
        assertEquals("Bruno Major", parsed[0].artist)
        assertEquals(209_000L, parsed[0].durationMs)
        assertTrue(parsed[0].isOfficialUpload)
    }

    @Test
    fun `YonsoundNextFeed parseNextResponse extracts tracks automix continuation and native mood chips`() {
        val json = JSONObject(
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        {
                          "tabRenderer": {
                            "content": {
                              "musicQueueRenderer": {
                                "subHeaderChipCloud": {
                                  "chipCloudRenderer": {
                                    "chips": [
                                      {
                                        "chipCloudChipRenderer": {
                                          "text": { "runs": [{ "text": "Simpan" }] },
                                          "isSelected": false,
                                          "navigationEndpoint": {
                                            "modalEndpoint": { "modal": {} },
                                            "saveQueueToPlaylistCommand": {}
                                          }
                                        }
                                      },
                                      {
                                        "chipCloudChipRenderer": {
                                          "text": { "runs": [{ "text": "All" }] },
                                          "isSelected": true,
                                          "navigationEndpoint": {
                                            "queueUpdateCommand": {
                                              "fetchContentsCommand": {
                                                "watchEndpoint": {
                                                  "playlistId": "RDAMVMvid_official1",
                                                  "params": "PARAM_ALL"
                                                }
                                              }
                                            }
                                          }
                                        }
                                      },
                                      {
                                        "chipCloudChipRenderer": {
                                          "text": { "runs": [{ "text": "Chill" }] },
                                          "isSelected": false,
                                          "navigationEndpoint": {
                                            "watchEndpoint": {
                                              "playlistId": "RDATmXvvid_official1",
                                              "params": "PARAM_CHILL"
                                            }
                                          }
                                        }
                                      }
                                    ]
                                  }
                                },
                                "content": {
                                  "playlistPanelRenderer": {
                                    "contents": [
                                      {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "vid_official1",
                                          "title": { "runs": [{ "text": "Easily" }] },
                                          "shortBylineText": { "runs": [{ "text": "Bruno Major • 2017" }] },
                                          "lengthText": { "runs": [{ "text": "3:29" }] },
                                          "thumbnail": {
                                            "thumbnails": [{ "url": "https://lh3.googleusercontent.com/test=w120-h120", "width": 120, "height": 120 }]
                                          }
                                        }
                                      },
                                      {
                                        "playlistPanelVideoWrapperRenderer": {
                                          "primaryRenderer": {
                                            "playlistPanelVideoRenderer": {
                                              "videoId": "vid_wrapped2",
                                              "title": { "runs": [{ "text": "From The Start" }] },
                                              "shortBylineText": { "runs": [{ "text": "Laufey" }] },
                                              "lengthText": { "runs": [{ "text": "2:49" }] }
                                            }
                                          }
                                        }
                                      },
                                      {
                                        "automixPreviewVideoRenderer": {
                                          "content": {
                                            "automixPlaylistVideoRenderer": {
                                              "navigationEndpoint": {
                                                "watchPlaylistEndpoint": {
                                                  "playlistId": "RDAMPL_ENDLESS_99",
                                                  "params": "AUTOMIX_PARAMS_99"
                                                }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    ],
                                    "continuations": [
                                      {
                                        "nextRadioContinuationData": {
                                          "continuation": "CONT_TOKEN_ABC"
                                        }
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )

        val response = YonsoundNextFeed.parseNextResponse(json)
        assertEquals(2, response.tracks.size)
        assertEquals("vid_official1", response.tracks[0].id)
        assertEquals("Bruno Major", response.tracks[0].artist)
        assertEquals(209_000L, response.tracks[0].durationMs)
        assertTrue(response.tracks[0].isOfficialUpload)
        assertEquals("vid_wrapped2", response.tracks[1].id)
        assertEquals("Laufey", response.tracks[1].artist)

        assertEquals("RDAMPL_ENDLESS_99", response.automixPlaylistId)
        assertEquals("AUTOMIX_PARAMS_99", response.automixParams)
        assertEquals("CONT_TOKEN_ABC", response.continuationToken)

        // "Simpan" modalEndpoint action chip must be filtered out; playlistId + params preserved
        assertEquals(2, response.moodChips.size)
        assertEquals("All", response.moodChips[0].label)
        assertEquals("PARAM_ALL", response.moodChips[0].params)
        assertEquals("RDAMVMvid_official1", response.moodChips[0].playlistId)
        assertTrue(response.moodChips[0].isSelected)
        assertEquals("Chill", response.moodChips[1].label)
        assertEquals("PARAM_CHILL", response.moodChips[1].params)
        assertEquals("RDATmXvvid_official1", response.moodChips[1].playlistId)
        assertFalse(response.moodChips[1].isSelected)
    }

    @Test
    fun `YonsoundNextFeed distinguishes official YouTube Music entries from raw YouTube video stats`() {
        val json = JSONObject(
            """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "panel": [
                    {
                      "playlistPanelVideoRenderer": {
                        "videoId": "rawvideo123",
                        "title": { "runs": [{ "text": "Lihat Kebunku" }] },
                        "shortBylineText": { "runs": [{ "text": "Channel Anak • 12M views • 2 years ago" }] },
                        "lengthText": { "runs": [{ "text": "2:10" }] }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        val parsed = YonsoundNextFeed.parseNextResponse(json)
        assertEquals(1, parsed.tracks.size)
        assertFalse(parsed.tracks[0].isOfficialUpload)
    }

    @Test
    fun `RadioFilter compatibility shim delegates safety checks to QueueSafetyFilter`() {
        val kids = TrackItem("kids_1", "Lihat Kebunku (Taman Bungaku)", "Lagu Anak Indonesia", durationMs = 135_000L)
        val noise = TrackItem("noise_1", "ASMR Suara Hujan 1 Jam", "Sleep Sounds", durationMs = 180_000L)
        val pop = TrackItem("pop_1", "Pelangi", "HIVI!", durationMs = 218_000L, isOfficialUpload = true)
        val popDup = TrackItem("pop_2", "Pelangi (Official Audio)", "HIVI! - Topic", durationMs = 218_000L, isOfficialUpload = true)

        assertTrue(RadioFilter.isKidsOrNonMusic(kids))
        assertTrue(RadioFilter.isKidsOrNonMusic(noise))
        assertFalse(RadioFilter.isKidsOrNonMusic(pop))
        assertTrue(RadioFilter.hasOfficialUploadEvidence("HIVI! - Topic", "Pelangi", false))
        assertEquals("hivi", RadioFilter.artistKey(popDup))
        assertEquals(RadioFilter.songFingerprint(pop), RadioFilter.songFingerprint(popDup))
        assertTrue(RadioFilter.sameScriptFamily(pop, TrackItem("p3", "Komang", "Raim Laode", durationMs = 220_000L)))

        val filtered = RadioFilter.filterQuickPicks(listOf(kids, noise, pop, popDup))
        assertEquals(listOf("pop_1"), filtered.map { it.id })
    }

    @Test
    fun `YonsoundQueueAdapter builds taste profile with liked artists and playlist co-occurrence`() {
        val t1 = TrackItem("t1", "Nothing", "Bruno Major", durationMs = 163_000L)
        val t2 = TrackItem("t2", "From The Start", "Laufey", durationMs = 169_000L)
        val lib = LibraryState(
            playlists = listOf(PlaylistItem("pl1", "Chill", tracks = listOf(t1, t2))),
            likedTracks = listOf(t1),
            likedArtists = listOf(ArtistItem("ar1", "Laufey")),
            playCounts = mapOf("t1" to 8)
        )
        val history = listOf(
            ListeningEvent("t1", "Nothing", "Bruno Major", listenedMs = 160_000L, timestampMs = 1_700_000_000_000L, trackDurationMs = 163_000L)
        )

        val profile = YonsoundQueueAdapter.buildTasteProfile(lib, history)
        assertTrue("t1" in profile.likedTrackIds)
        assertTrue("Laufey" in profile.likedArtists)
        assertTrue("t2" in (profile.playlistCoOccurrencePairs["t1"] ?: emptySet()))
        assertEquals(1, profile.listeningSignals.size)
        assertEquals(8, profile.playCounts["t1"])
    }

    @Test
    fun `SmartMixCurator ranks top played and liked seeds with artist diversity`() {
        val t1 = TrackItem("t1", "Lagu A", "Artis 1", durationMs = 180_000L)
        val t2 = TrackItem("t2", "Lagu B", "Artis 1", durationMs = 180_000L)
        val t3 = TrackItem("t3", "Lagu C", "Artis 2", durationMs = 180_000L)
        val lib = LibraryState(
            likedTracks = listOf(t3),
            recentTracks = listOf(t1, t2, t3),
            playCounts = mapOf("t1" to 12, "t2" to 9, "t3" to 5)
        )
        val seeds = SmartMixCurator.rankUserSeeds(lib, maxSeeds = 3)
        assertEquals(listOf("t1", "t3"), seeds.map { it.id })
    }
}
