package com.yonsound.engine

import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.session.YonsoundAuthStore
import com.yonsound.engine.catalog.YonsoundCatalogClient
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.catalog.YonsoundCatalogGateway
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class YtMusicAuthAndLibraryTest {
    @Test
    fun parsesSapisidAndComputesValidHash() {
        val cookie = "HSID=abc; SAPISID=test_sapisid_123/xyz; SID=999"
        val sapisid = YonsoundAuthStore.parseSapisid(cookie)
        assertEquals("test_sapisid_123/xyz", sapisid)

        val hash = YonsoundAuthStore.computeSapisidHash(
            sapisid = sapisid!!,
            origin = "https://music.youtube.com",
            timestampSec = 1700000000L
        )
        assertTrue(hash.startsWith("SAPISIDHASH 1700000000_"))
        assertEquals("SAPISIDHASH 1700000000_".length + 40, hash.length)
    }

    @Test
    fun parsesInnerTubeLibraryPlaylistsAndTracks() {
        val libraryJson = JSONObject(
            """
            {
              "contents": {
                "grid": [
                  {
                    "musicTwoRowItemRenderer": {
                      "title": { "runs": [{ "text": "Favorit Malam" }] },
                      "subtitle": { "runs": [{ "text": "Playlist • 12 lagu" }] },
                      "navigationEndpoint": {
                        "browseEndpoint": { "browseId": "VLPL1234567890" }
                      }
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val playlists = YonsoundCatalogClient.parseLibraryPlaylists(libraryJson)
        assertEquals(1, playlists.size)
        assertEquals("Favorit Malam", playlists[0].title)
        assertEquals("VLPL1234567890", playlists[0].remoteId)
        assertEquals(PlaylistSource.YOUTUBE_MUSIC, playlists[0].source)

        val tracksJson = JSONObject(
            """
            {
              "items": [
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "dQw4w9WgXcQ" },
                    "flexColumns": [
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Lagu Uji" }] } } },
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artis Uji • 3:45" }] } } }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val tracks = YonsoundCatalogClient.parsePlaylistTracks(tracksJson)
        assertEquals(1, tracks.size)
        assertEquals("dQw4w9WgXcQ", tracks[0].id)
        assertEquals("Lagu Uji", tracks[0].title)
        assertEquals("Artis Uji", tracks[0].artist)
        assertEquals(225_000L, tracks[0].durationMs)
    }

    @Test
    fun localLibraryPersistsPlaylistsLikesAndRecents() {
        val tempFile = File.createTempFile("yonsound_lib_test", ".json")
        try {
            val store = LocalLibraryStore(tempFile)
            val track = TrackItem("abc12345678", "Senja", "Yonsound Band", durationMs = 180_000L)
            val created = store.createPlaylist("Santai")
            assertTrue(store.addTrackToPlaylist(created.id, track))
            assertTrue(store.toggleLike(track))
            store.recordPlayed(track)

            val reloaded = LocalLibraryStore(tempFile)
            assertEquals(1, reloaded.state.value.playlists.size)
            assertEquals("Santai", reloaded.state.value.playlists[0].title)
            assertEquals(1, reloaded.state.value.playlists[0].tracks.size)
            assertEquals(1, reloaded.state.value.likedTracks.size)
            assertEquals(1, reloaded.state.value.recentTracks.size)

            assertFalse(reloaded.toggleLike(track))
            assertTrue(reloaded.state.value.likedTracks.isEmpty())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun normalizesPublicPlaylistUrls() {
        assertEquals(
            "https://music.youtube.com/playlist?list=PLabcdef123456",
            YonsoundCatalogGateway.normalizePlaylistUrl("https://www.youtube.com/watch?v=12345678901&list=PLabcdef123456")
        )
        assertNotNull(YonsoundCatalogGateway.normalizePlaylistUrl("PLabcdef123456"))
    }

    @Test
    fun parsesArtistProfileWithBannerListenersLatestReleaseAlbumsAndSingles() {
        val artistJson = JSONObject(
            """
            {
              "header": {
                "musicImmersiveHeaderRenderer": {
                  "title": { "runs": [{ "text": "Nadin Amizah" }] },
                  "monthlyListenerCount": { "runs": [{ "text": "8,4 jt pendengar bulanan" }] },
                  "thumbnail": {
                    "musicThumbnailRenderer": {
                      "thumbnail": {
                        "thumbnails": [{ "url": "https://img/banner.jpg", "width": 1200, "height": 500 }]
                      }
                    }
                  }
                }
              },
              "contents": {
                "shelves": [
                  {
                    "musicShelfRenderer": {
                      "title": { "runs": [{ "text": "Songs" }] },
                      "contents": [
                        {
                          "musicResponsiveListItemRenderer": {
                            "playlistItemData": { "videoId": "song1234567" },
                            "flexColumns": [
                              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Bertaut" }] } } },
                              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Nadin Amizah • 4:20" }] } } }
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
                          "title": { "runs": [{ "text": "Albums" }] }
                        }
                      },
                      "contents": [
                        {
                          "musicTwoRowItemRenderer": {
                            "title": { "runs": [{ "text": "Untuk Dunia, Cinta, dan Kotornya" }] },
                            "subtitle": { "runs": [{ "text": "Album • 2023" }] },
                            "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_album1" } }
                          }
                        }
                      ]
                    }
                  },
                  {
                    "musicCarouselShelfRenderer": {
                      "header": {
                        "musicCarouselShelfBasicHeaderRenderer": {
                          "title": { "runs": [{ "text": "Singles & EPs" }] }
                        }
                      },
                      "contents": [
                        {
                          "musicTwoRowItemRenderer": {
                            "title": { "runs": [{ "text": "Di Akhir Perang" }] },
                            "subtitle": { "runs": [{ "text": "Single • 2025" }] },
                            "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_single1" } }
                          }
                        }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val profile = YonsoundCatalogClient.parseArtistProfile(artistJson, ArtistItem("UC_nadin", "Nadin Amizah"))
        assertEquals("Nadin Amizah", profile.artist.name)
        assertEquals("8,4 jt pendengar bulanan", profile.monthlyListeners)
        assertEquals("https://img/banner.jpg", profile.bannerUrl)
        assertEquals(1, profile.popularTracks.size)
        assertEquals("Bertaut", profile.popularTracks.first().title)
        assertEquals(1, profile.albums.size)
        assertEquals("MPREb_album1", profile.albums.first().id)
        assertEquals(1, profile.singlesAndEps.size)
        assertEquals("Single", profile.singlesAndEps.first().type)
        assertEquals("MPREb_single1", profile.latestRelease?.id)
    }

    @Test
    fun parsesDiscoverFeedArtistsSongsNewReleasesAndAlbums() {
        val discoverJson = JSONObject(
            """
            {
              "contents": {
                "shelves": [
                  {
                    "musicCarouselShelfRenderer": {
                      "header": {
                        "musicCarouselShelfBasicHeaderRenderer": {
                          "title": { "runs": [{ "text": "Artis populer" }] }
                        }
                      },
                      "contents": [
                        {
                          "musicTwoRowItemRenderer": {
                            "title": { "runs": [{ "text": "Hindia" }] },
                            "navigationEndpoint": { "browseEndpoint": { "browseId": "UC_hindia123" } }
                          }
                        }
                      ]
                    }
                  },
                  {
                    "musicCarouselShelfRenderer": {
                      "header": {
                        "musicCarouselShelfBasicHeaderRenderer": {
                          "title": { "runs": [{ "text": "Rilis baru" }] }
                        }
                      },
                      "contents": [
                        {
                          "musicTwoRowItemRenderer": {
                            "title": { "runs": [{ "text": "Lagipula Hidup Akan Berakhir" }] },
                            "subtitle": { "runs": [{ "text": "Album • Hindia • 2024" }] },
                            "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_newrel1" } }
                          }
                        }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val feed = YonsoundCatalogClient.parseDiscoverFeed(discoverJson)
        assertEquals(listOf("Hindia"), feed.hotArtists.map { it.name })
        assertEquals(listOf("MPREb_newrel1"), feed.newReleases.map { it.id })
    }

    @Test
    fun detectsLikedMusicPlaylistsAndExtractsBrowseContinuations() {
        assertTrue(YonsoundCatalogClient.isLikedMusicPlaylist("VLLM", "Musik yang Disukai"))
        assertTrue(YonsoundCatalogClient.isLikedMusicPlaylist("LM", "Liked Music"))
        assertTrue(YonsoundCatalogClient.isLikedMusicPlaylist("FEmusic_liked_videos", null))
        assertTrue(YonsoundCatalogClient.isLikedMusicPlaylist("ytm_VLLM", "Liked Music"))
        assertFalse(YonsoundCatalogClient.isLikedMusicPlaylist("VLPL1234567890", "Roadtrip"))

        val contJson = JSONObject(
            """
            {
              "contents": {
                "continuations": [
                  { "nextContinuationData": { "continuation": "TOKEN_PAGE_2" } }
                ]
              }
            }
            """.trimIndent()
        )
        assertEquals("TOKEN_PAGE_2", YonsoundCatalogClient.extractBrowseContinuationToken(contJson))
    }
}
