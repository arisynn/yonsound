package com.yonsound.engine

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.LocalLibraryStore
import com.yonsound.engine.library.PlaylistFileCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryFolderStoreTest {

    private fun withTempFile(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("yonsound-folder-test").toFile()
        try {
            block(File(dir, "yonsound_library.json"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `folder CRUD, dedupe, reorder, pin, and persistence round-trip`() = withTempFile { file ->
        val store = LocalLibraryStore(file)

        val folderA = store.createFolder("  Koleksi Tulus & HIVI!  ")
        val folderB = store.createFolder("Roadtrip")
        assertEquals("Koleksi Tulus & HIVI!", folderA.name)
        assertEquals(2, store.state.value.folders.size)

        // Rename
        assertTrue(store.renameFolder(folderA.id, "Diskografi Favorit"))
        assertFalse(store.renameFolder(folderA.id, "   "))
        assertFalse(store.renameFolder("missing_id", "X"))

        // Add mixed entries & verify deduplication by (type, id)
        val plRef = FolderEntryRef(FolderEntryType.PLAYLIST, "pl_1", "Santai", "12 lagu", "https://img/1")
        val albumRef = FolderEntryRef(FolderEntryType.ALBUM, "al_1", "Monokrom", "Tulus", "https://img/2")
        val artistRef = FolderEntryRef(FolderEntryType.ARTIST, "ar_1", "Tulus", "Artis", "https://img/3")
        val sameIdDifferentType = FolderEntryRef(FolderEntryType.ALBUM, "pl_1", "Same ID Album")

        assertTrue(store.addEntryToFolder(folderA.id, plRef))
        assertTrue(store.addEntryToFolder(folderA.id, albumRef))
        assertTrue(store.addEntryToFolder(folderA.id, artistRef))
        // Duplicate (same type + id) should be ignored
        assertTrue(store.addEntryToFolder(folderA.id, plRef.copy(title = "Duplicate")))
        // Same ID with a different type is distinct and allowed
        assertTrue(store.addEntryToFolder(folderA.id, sameIdDifferentType))

        val loadedA = store.state.value.folders.first { it.id == folderA.id }
        assertEquals(4, loadedA.items.size)
        assertEquals(
            listOf(
                FolderEntryType.PLAYLIST to "pl_1",
                FolderEntryType.ALBUM to "al_1",
                FolderEntryType.ARTIST to "ar_1",
                FolderEntryType.ALBUM to "pl_1"
            ),
            loadedA.items.map { it.type to it.id }
        )

        // Reorder entries (and verify dedupe in reorder)
        assertTrue(
            store.reorderFolderEntries(
                folderA.id,
                listOf(artistRef, plRef, albumRef, artistRef)
            )
        )
        assertEquals(
            listOf("ar_1", "pl_1", "al_1"),
            store.state.value.folders.first { it.id == folderA.id }.items.map { it.id }
        )

        // Remove entry
        assertTrue(store.removeEntryFromFolder(folderA.id, FolderEntryType.ALBUM, "al_1"))
        assertFalse(store.removeEntryFromFolder(folderA.id, FolderEntryType.ALBUM, "al_1"))
        assertEquals(
            listOf("ar_1", "pl_1"),
            store.state.value.folders.first { it.id == folderA.id }.items.map { it.id }
        )

        // Pin folder A -> moves to front
        assertEquals(true, store.togglePinFolder(folderA.id))
        assertEquals(folderA.id, store.state.value.folders.first().id)
        assertTrue(store.state.value.folders.first().isPinned)
        assertNull(store.togglePinFolder("non_existent"))

        // Reload from disk and verify everything survived
        val reloaded = LocalLibraryStore(file)
        assertEquals(2, reloaded.state.value.folders.size)
        val persistedA = reloaded.state.value.folders.first()
        assertEquals(folderA.id, persistedA.id)
        assertEquals("Diskografi Favorit", persistedA.name)
        assertTrue(persistedA.isPinned)
        assertEquals(listOf("ar_1", "pl_1"), persistedA.items.map { it.id })
        assertEquals(folderB.id, reloaded.state.value.folders[1].id)
    }

    @Test
    fun `deleting folder preserves underlying playlists, albums, and artists`() = withTempFile { file ->
        val store = LocalLibraryStore(file)
        val track = TrackItem(id = "trk_123456", title = "Hati-Hati di Jalan", artist = "Tulus", durationMs = 240_000L)
        val playlist = store.createPlaylist("Favorit Pagi", listOf(track))
        val artist = ArtistItem(id = "ar_tulus", name = "Tulus")
        val album = AlbumItem(id = "al_manusia", title = "Manusia", artist = "Tulus")
        store.toggleLikeArtist(artist)
        store.toggleSaveAlbum(album)

        val folder = store.createFolder("Semua Tulus")
        store.addEntryToFolder(folder.id, FolderEntryRef(FolderEntryType.PLAYLIST, playlist.id, playlist.title))
        store.addEntryToFolder(folder.id, FolderEntryRef(FolderEntryType.ARTIST, artist.id, artist.name))
        store.addEntryToFolder(folder.id, FolderEntryRef(FolderEntryType.ALBUM, album.id, album.title))

        assertTrue(store.deleteFolder(folder.id))
        assertTrue(store.state.value.folders.isEmpty())
        // Underlying items remain 100% intact!
        assertEquals(1, store.state.value.playlists.size)
        assertEquals(playlist.id, store.state.value.playlists.first().id)
        assertEquals(1, store.state.value.likedArtists.size)
        assertEquals(1, store.state.value.savedAlbums.size)
    }

    @Test
    fun `loads legacy yonsound_library json without folders field safely`() = withTempFile { file ->
        file.writeText(
            """
            {
              "version": 1,
              "playlists": [
                {
                  "id": "pl_legacy",
                  "title": "Legacy Mix",
                  "source": "LOCAL",
                  "updatedAtEpochMs": 1000,
                  "tracks": []
                }
              ],
              "likedTracks": [],
              "recentTracks": [],
              "playCounts": {},
              "likedArtists": [],
              "savedAlbums": []
            }
            """.trimIndent()
        )

        val store = LocalLibraryStore(file)
        assertEquals(1, store.state.value.playlists.size)
        assertEquals("Legacy Mix", store.state.value.playlists.first().title)
        assertTrue(store.state.value.folders.isEmpty())
    }

    @Test
    fun `backup and restore round-trip includes folders and merges non-destructively`() {
        val refPl1 = FolderEntryRef(FolderEntryType.PLAYLIST, "pl_1", "Playlist 1")
        val refAlb1 = FolderEntryRef(FolderEntryType.ALBUM, "al_1", "Album 1")
        val refArt1 = FolderEntryRef(FolderEntryType.ARTIST, "ar_1", "Artist 1")

        val backupState = LibraryState(
            folders = listOf(
                LibraryFolder(
                    id = "fld_backup_1",
                    name = "Fokus Kerja",
                    items = listOf(refPl1, refAlb1),
                    isPinned = true,
                    updatedAtEpochMs = 500L
                ),
                LibraryFolder(
                    id = "fld_backup_2",
                    name = "Malam Santai",
                    items = listOf(refArt1),
                    isPinned = false,
                    updatedAtEpochMs = 600L
                )
            )
        )

        val json = PlaylistFileCodec.exportBackupJson(backupState, exportedAtEpochMs = 1_750_000_000_000L)
        val parsed = PlaylistFileCodec.parseBackupJson(json).getOrThrow()
        assertEquals(2, parsed.folders.size)

        // Existing library already has "fokus kerja" (different ID, same normalized name) with refPl1 only
        val existing = LibraryState(
            folders = listOf(
                LibraryFolder(
                    id = "fld_existing_1",
                    name = "  fokus kerja ",
                    items = listOf(refPl1),
                    isPinned = false,
                    updatedAtEpochMs = 100L
                )
            )
        )

        val (merged, report) = PlaylistFileCodec.mergeBackup(existing, parsed)
        assertEquals(1, report.addedFolders)
        assertEquals(2, merged.folders.size)
        val mergedFocus = merged.folders.firstOrNull { it.id == "fld_existing_1" }
        assertNotNull(mergedFocus)
        assertTrue(mergedFocus!!.isPinned)
        assertEquals(listOf("pl_1", "al_1"), mergedFocus.items.map { it.id })
        // Pinned folder comes first
        assertEquals("fld_existing_1", merged.folders.first().id)

        // Legacy backup JSON without "folders" parses cleanly with empty folders
        val legacyBackupJson = """{"version":1,"app":"YonSound","playlists":[],"likedTracks":[]}"""
        val legacyParsed = PlaylistFileCodec.parseBackupJson(legacyBackupJson).getOrThrow()
        assertTrue(legacyParsed.folders.isEmpty())
    }
}
