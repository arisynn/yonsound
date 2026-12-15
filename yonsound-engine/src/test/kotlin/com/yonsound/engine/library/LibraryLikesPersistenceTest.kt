package com.yonsound.engine.library

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryLikesPersistenceTest {

    @Test
    fun `toggleLikeArtist adds at front, deduplicates by normalized name or id, removes, and round-trips JSON`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_artists_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            val store1 = LocalLibraryStore(file)

            val tulus = ArtistItem(
                id = "UC_tulus_001",
                name = "Tulus",
                thumbnailUrl = "https://example.com/tulus.jpg"
            )
            val hindia = ArtistItem(
                id = "UC_hindia_002",
                name = "Hindia",
                thumbnailUrl = "https://example.com/hindia.jpg"
            )

            assertTrue(store1.toggleLikeArtist(tulus))
            assertTrue(store1.toggleLikeArtist(hindia))
            // Newest liked artist inserted at front
            assertEquals(listOf("UC_hindia_002", "UC_tulus_001"), store1.state.value.likedArtists.map { it.id })

            // Reload from disk and verify JSON round-trip
            val store2 = LocalLibraryStore(file)
            assertEquals(2, store2.state.value.likedArtists.size)
            assertEquals("Hindia", store2.state.value.likedArtists[0].name)
            assertEquals("https://example.com/hindia.jpg", store2.state.value.likedArtists[0].thumbnailUrl)
            assertEquals("Tulus", store2.state.value.likedArtists[1].name)

            // Toggle off Tulus using case-insensitive + whitespace-padded name with different id
            val tulusDuplicateByName = ArtistItem(id = "lib_tulus", name = "  tUlUs  ")
            assertFalse(store2.toggleLikeArtist(tulusDuplicateByName))
            assertEquals(listOf("UC_hindia_002"), store2.state.value.likedArtists.map { it.id })

            // Toggle off Hindia using matching id
            val hindiaById = ArtistItem(id = "UC_hindia_002", name = "Baskara Putra")
            assertFalse(store2.toggleLikeArtist(hindiaById))
            assertTrue(store2.state.value.likedArtists.isEmpty())

            // Reload confirms removal persisted atomically
            val store3 = LocalLibraryStore(file)
            assertTrue(store3.state.value.likedArtists.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `toggleSaveAlbum adds at front, deduplicates by title and artist or id, removes, and round-trips JSON`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_albums_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            val store1 = LocalLibraryStore(file)

            val monokrom = AlbumItem(
                id = "MPREb_monokrom",
                title = "Monokrom",
                artist = "Tulus",
                year = "2016",
                thumbnailUrl = "https://example.com/monokrom.jpg",
                type = "Album"
            )
            val menari = AlbumItem(
                id = "MPREb_menari",
                title = "Menari Dengan Bayangan",
                artist = "Hindia",
                year = "2019",
                thumbnailUrl = "https://example.com/menari.jpg",
                type = "Album"
            )

            assertTrue(store1.toggleSaveAlbum(monokrom))
            assertTrue(store1.toggleSaveAlbum(menari))
            assertEquals(listOf("MPREb_menari", "MPREb_monokrom"), store1.state.value.savedAlbums.map { it.id })

            // Reload from disk and verify full metadata round-trip
            val store2 = LocalLibraryStore(file)
            assertEquals(2, store2.state.value.savedAlbums.size)
            assertEquals(menari, store2.state.value.savedAlbums[0])
            assertEquals(monokrom, store2.state.value.savedAlbums[1])

            // Toggle off Monokrom by normalized (title, artist) with a different id
            val monokromByTitleArtist = AlbumItem(
                id = "lib_album_1234",
                title = "  MONOKROM ",
                artist = "tulus"
            )
            assertFalse(store2.toggleSaveAlbum(monokromByTitleArtist))
            assertEquals(listOf("MPREb_menari"), store2.state.value.savedAlbums.map { it.id })

            // Toggle off Menari by matching id
            assertFalse(store2.toggleSaveAlbum(AlbumItem(id = "MPREb_menari", title = "Other", artist = "Other")))
            assertTrue(store2.state.value.savedAlbums.isEmpty())

            val store3 = LocalLibraryStore(file)
            assertTrue(store3.state.value.savedAlbums.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `loads legacy JSON without likedArtists, savedAlbums, localUri, or audioFormat cleanly`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_legacy_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            file.writeText(
                """
                {
                  "version": 1,
                  "playlists": [
                    {
                      "id": "pl_legacy1",
                      "title": "Klasik Lama",
                      "source": "LOCAL",
                      "updatedAtEpochMs": 1700000000000,
                      "tracks": [
                        {
                          "id": "vid_01",
                          "title": "Sepatu",
                          "artist": "Tulus",
                          "album": "Gajah",
                          "durationMs": 225000,
                          "isExplicit": false
                        }
                      ]
                    }
                  ],
                  "likedTracks": [
                    {
                      "id": "vid_02",
                      "title": "Pamit",
                      "artist": "Tulus",
                      "durationMs": 240000,
                      "isExplicit": false
                    }
                  ],
                  "recentTracks": [],
                  "playCounts": { "vid_01": 4 }
                }
                """.trimIndent()
            )

            val store = LocalLibraryStore(file)
            val loaded = store.state.value
            assertEquals(1, loaded.playlists.size)
            assertEquals("Klasik Lama", loaded.playlists.single().title)
            assertEquals(1, loaded.likedTracks.size)
            assertEquals("Pamit", loaded.likedTracks.single().title)
            assertNull(loaded.likedTracks.single().localUri)
            assertNull(loaded.likedTracks.single().audioFormat)
            assertFalse(loaded.likedTracks.single().isLocal)
            assertEquals(4, loaded.playCounts["vid_01"])
            assertTrue(loaded.likedArtists.isEmpty())
            assertTrue(loaded.savedAlbums.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `TrackItem localUri and audioFormat persist when present and stay omitted when null`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_local_track_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            val store1 = LocalLibraryStore(file)

            val localTrack = TrackItem(
                id = "local_flac_1",
                title = "Monokrom",
                artist = "Tulus",
                album = "Monokrom",
                durationMs = 214_000L,
                localUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/Monokrom.flac",
                audioFormat = "FLAC"
            )
            val streamTrack = TrackItem(
                id = "yt_stream_1",
                title = "Evaluasi",
                artist = "Hindia",
                durationMs = 195_000L
            )

            store1.toggleLike(localTrack)
            store1.toggleLike(streamTrack)
            store1.createPlaylist("Mix Hybrid", listOf(localTrack, streamTrack))

            val rawJson = file.readText()
            assertTrue(rawJson.contains("\"localUri\""))
            assertTrue(rawJson.contains("\"audioFormat\":\"FLAC\""))

            val store2 = LocalLibraryStore(file)
            val reloadedLocal = store2.state.value.likedTracks.first { it.id == "local_flac_1" }
            val reloadedStream = store2.state.value.likedTracks.first { it.id == "yt_stream_1" }

            assertTrue(reloadedLocal.isLocal)
            assertEquals(localTrack.localUri, reloadedLocal.localUri)
            assertEquals("FLAC", reloadedLocal.audioFormat)

            assertFalse(reloadedStream.isLocal)
            assertNull(reloadedStream.localUri)
            assertNull(reloadedStream.audioFormat)

            val reloadedPlTracks = store2.state.value.playlists.single().tracks
            assertEquals(2, reloadedPlTracks.size)
            assertEquals("FLAC", reloadedPlTracks[0].audioFormat)
            assertNull(reloadedPlTracks[1].localUri)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `replaceState atomically commits merged library state and persists to disk`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_replace_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            val store1 = LocalLibraryStore(file)

            val merged = LibraryState(
                playlists = listOf(
                    PlaylistItem(
                        id = "pl_merged",
                        title = "Restored Mix",
                        source = PlaylistSource.IMPORTED,
                        tracks = listOf(TrackItem("t1", "Lagu 1", "Artis 1", durationMs = 180_000L))
                    )
                ),
                likedTracks = listOf(TrackItem("t2", "Lagu 2", "Artis 2", durationMs = 200_000L)),
                likedArtists = listOf(ArtistItem("UC_a1", "Artis 1")),
                savedAlbums = listOf(AlbumItem("MPREb_1", "Album 1", "Artis 1", year = "2024", type = "Album"))
            )

            store1.replaceState(merged)

            val store2 = LocalLibraryStore(file)
            assertEquals(1, store2.state.value.playlists.size)
            assertEquals("Restored Mix", store2.state.value.playlists.single().title)
            assertEquals(1, store2.state.value.likedArtists.size)
            assertEquals("UC_a1", store2.state.value.likedArtists.single().id)
            assertEquals(1, store2.state.value.savedAlbums.size)
            assertEquals("MPREb_1", store2.state.value.savedAlbums.single().id)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `pin playlist sorts pinned first persists across reloads and backup restore and supports track reorder`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_pin_reorder_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            val store1 = LocalLibraryStore(file)

            val t1 = TrackItem("vid_1", "Song 1", "Artist 1", durationMs = 180_000L)
            val t2 = TrackItem("vid_2", "Song 2", "Artist 2", durationMs = 190_000L)
            val t3 = TrackItem("vid_3", "Song 3", "Artist 3", durationMs = 200_000L)

            val first = store1.createPlaylist("Alpha", listOf(t1, t2, t3))
            val second = store1.createPlaylist("Beta", listOf(t1))

            // Beta was added last so it starts at index 0
            assertEquals(listOf(second.id, first.id), store1.state.value.playlists.map { it.id })

            // Pin Alpha -> Alpha moves to index 0
            assertEquals(true, store1.togglePinPlaylist(first.id))
            assertEquals(listOf(first.id, second.id), store1.state.value.playlists.map { it.id })
            assertTrue(store1.state.value.playlists[0].isPinned)

            // Reorder track 2 -> index 0 inside Alpha
            assertTrue(store1.reorderPlaylistTrack(first.id, 2, 0))
            assertEquals(
                listOf("vid_3", "vid_1", "vid_2"),
                store1.state.value.playlists[0].tracks.map { it.id }
            )

            // Reload from disk verifies pin + track order persisted
            val store2 = LocalLibraryStore(file)
            assertEquals(listOf(first.id, second.id), store2.state.value.playlists.map { it.id })
            assertTrue(store2.state.value.playlists[0].isPinned)
            assertEquals(
                listOf("vid_3", "vid_1", "vid_2"),
                store2.state.value.playlists[0].tracks.map { it.id }
            )

            // Backup export & restore preserves isPinned
            val backupJson = PlaylistFileCodec.exportBackupJson(store2.state.value)
            val parsed = PlaylistFileCodec.parseBackupJson(backupJson).getOrThrow()
            assertTrue(parsed.playlists.first { it.id == first.id }.isPinned)
            val (merged, _) = PlaylistFileCodec.mergeBackup(LibraryState(), parsed)
            assertEquals(first.id, merged.playlists.first().id)
            assertTrue(merged.playlists.first().isPinned)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `stale YT Music Liked Music VLLM playlist is filtered from playlists and rescued into likedTracks`() {
        val tempDir = Files.createTempDirectory("yonsound_lib_liked_unify_test").toFile()
        try {
            val file = File(tempDir, "yonsound_library.json")
            file.writeText(
                """
                {
                  "version": 1,
                  "playlists": [
                    {
                      "id": "ytm_VLLM",
                      "title": "Musik yang Disukai",
                      "source": "YOUTUBE_MUSIC",
                      "remoteId": "VLLM",
                      "tracks": [
                        { "id": "yt_liked_1", "title": "Remote Fav", "artist": "Artist R", "durationMs": 200000 }
                      ]
                    },
                    {
                      "id": "ytm_VLPL999",
                      "title": "Roadtrip",
                      "source": "YOUTUBE_MUSIC",
                      "remoteId": "VLPL999",
                      "tracks": []
                    }
                  ],
                  "likedTracks": [
                    { "id": "local_fav_1", "title": "Local Fav", "artist": "Artist L", "durationMs": 210000 }
                  ]
                }
                """.trimIndent()
            )

            val store = LocalLibraryStore(file)
            assertEquals(listOf("ytm_VLPL999"), store.state.value.playlists.map { it.id })
            assertEquals(listOf("local_fav_1", "yt_liked_1"), store.state.value.likedTracks.map { it.id })

            // Merging more remote liked tracks preserves existing local likes and deduplicates
            val added = store.mergeLikedTracks(
                listOf(
                    TrackItem("local_fav_1", "Local Fav", "Artist L", durationMs = 210_000L),
                    TrackItem("yt_liked_2", "Remote Fav 2", "Artist R2", durationMs = 195_000L)
                )
            )
            assertEquals(1, added)
            assertEquals(
                listOf("local_fav_1", "yt_liked_1", "yt_liked_2"),
                store.state.value.likedTracks.map { it.id }
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
