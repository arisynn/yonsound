package com.yonsound.engine.local

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalFolderEntry
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.PlaylistFileCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalAudioAndCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // 1. LocalAudioMatcher Tests
    // =========================================================================

    @Test
    fun matcherMatchesOfficialVideoTitleWithTopicArtistToLocalFlac() {
        val localFlac = TrackItem(
            id = "local_style_flac",
            title = "Style.flac",
            artist = "Taylor Swift",
            album = "1989",
            durationMs = 231_000L,
            localUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/style.flac",
            audioFormat = "FLAC"
        )
        val streaming = TrackItem(
            id = "yt_style_01",
            title = "Taylor Swift - Style (Official Music Video)",
            artist = "Taylor Swift - Topic",
            durationMs = 235_000L // +4s delta (within ±8s)
        )

        val matched = LocalAudioMatcher.match(streaming, listOf(localFlac))
        assertNotNull(matched)
        assertEquals("local_style_flac", matched?.id)
        assertTrue(matched!!.isLocal)
    }

    @Test
    fun matcherEnforcesDurationToleranceOf8Seconds() {
        val local = TrackItem(
            id = "local_mono",
            title = "Monokrom",
            artist = "Tulus",
            durationMs = 214_000L,
            localUri = "content://local/monokrom.flac",
            audioFormat = "FLAC"
        )
        val atExactTolerance = TrackItem(
            id = "yt_mono_ok",
            title = "Monokrom (Official Audio)",
            artist = "Tulus - Topic",
            durationMs = 222_000L // +8000ms -> accepted
        )
        val outsideTolerance = TrackItem(
            id = "yt_mono_long",
            title = "Monokrom (Official Audio)",
            artist = "Tulus - Topic",
            durationMs = 222_500L // +8500ms -> rejected
        )

        val index = LocalAudioMatcher.buildIndex(listOf(local))
        assertEquals("local_mono", index.match(atExactTolerance)?.id)
        assertNull(index.match(outsideTolerance))
    }

    @Test
    fun matcherPrefersLosslessFlacOverMp3AndM4a() {
        val mp3 = TrackItem(
            id = "local_mp3",
            title = "Style",
            artist = "Taylor Swift",
            durationMs = 231_000L,
            localUri = "content://local/style.mp3",
            audioFormat = "MP3"
        )
        val m4a = TrackItem(
            id = "local_m4a",
            title = "Style",
            artist = "Taylor Swift",
            durationMs = 231_000L,
            localUri = "content://local/style.m4a",
            audioFormat = "M4A"
        )
        val flac = TrackItem(
            id = "local_flac",
            title = "Style",
            artist = "Taylor Swift",
            durationMs = 232_000L,
            localUri = "content://local/style.flac",
            audioFormat = "FLAC"
        )
        val streaming = TrackItem(
            id = "yt_style",
            title = "Style (Lyrics)",
            artist = "Taylor Swift",
            durationMs = 231_000L
        )

        val matched = LocalAudioMatcher.match(streaming, listOf(mp3, m4a, flac))
        assertEquals("local_flac", matched?.id)

        // Verify format priority ordering: FLAC > WAV/ALAC/AIFF > M4A/OPUS/AAC > MP3/OGG/WMA
        assertTrue(LocalAudioMatcher.formatPriority("FLAC") > LocalAudioMatcher.formatPriority("WAV"))
        assertTrue(LocalAudioMatcher.formatPriority("WAV") > LocalAudioMatcher.formatPriority("M4A"))
        assertTrue(LocalAudioMatcher.formatPriority("OPUS") > LocalAudioMatcher.formatPriority("MP3"))
        assertTrue(LocalAudioMatcher.formatPriority("MP3") > LocalAudioMatcher.formatPriority("WMA"))
    }

    @Test
    fun matcherHandlesFeatDiacriticsAndFastIndexLookupForQueueOf50Tracks() {
        val localTracks = (1..50).map { i ->
            TrackItem(
                id = "local_$i",
                title = if (i == 25) "Déjà Vu" else "Song Number $i",
                artist = if (i == 25) "Beyoncé, Jay-Z" else "Artist $i",
                durationMs = 200_000L + i * 1_000L,
                localUri = "content://local/track_$i.flac",
                audioFormat = "FLAC"
            )
        }
        val index = LocalAudioMatcher.buildIndex(localTracks)
        assertEquals(50, index.size)

        val streamingFeat = TrackItem(
            id = "yt_25",
            title = "Deja Vu (feat. Jay-Z) [Official Video]",
            artist = "Beyonce - Topic",
            durationMs = 225_000L
        )
        assertEquals("local_25", index.match(streamingFeat)?.id)

        // Query match (including playlist import with swapped title/artist)
        val byQuery = LocalAudioMatcher.matchByQuery(
            title = "Deja Vu",
            artist = "Beyonce",
            durationMs = 0L,
            index = index
        )
        assertEquals("local_25", byQuery?.id)
    }

    // =========================================================================
    // 2. LocalAudioIndexStore & Metadata Helpers Tests
    // =========================================================================

    @Test
    fun incrementalDiffSkipsUnchangedFilesAndReExtractsModifiedAndNew() {
        val unchanged = IndexedLocalFile(
            id = LocalAudioMetadataUtils.localTrackIdForUri("content://tree/a.flac"),
            uri = "content://tree/a.flac",
            folderTreeUri = "content://tree",
            fileName = "Tulus - Monokrom.flac",
            lastModifiedMs = 1_700_000_000L,
            sizeBytes = 32_000_000L,
            title = "Monokrom",
            artist = "Tulus",
            durationMs = 214_000L,
            format = "FLAC"
        )
        val modifiedBefore = IndexedLocalFile(
            id = LocalAudioMetadataUtils.localTrackIdForUri("content://tree/b.mp3"),
            uri = "content://tree/b.mp3",
            folderTreeUri = "content://tree",
            fileName = "Bruno Major - Easily.mp3",
            lastModifiedMs = 1_700_000_000L,
            sizeBytes = 8_000_000L,
            title = "Easily",
            artist = "Bruno Major",
            durationMs = 209_000L,
            format = "MP3"
        )
        val removed = IndexedLocalFile(
            id = LocalAudioMetadataUtils.localTrackIdForUri("content://tree/deleted.m4a"),
            uri = "content://tree/deleted.m4a",
            folderTreeUri = "content://tree",
            fileName = "Deleted.m4a",
            lastModifiedMs = 1_600_000_000L,
            sizeBytes = 4_000_000L,
            title = "Deleted",
            artist = "Someone",
            durationMs = 180_000L,
            format = "M4A"
        )

        val discovered = listOf(
            DiscoveredLocalFile(
                uri = "content://tree/a.flac",
                folderTreeUri = "content://tree",
                fileName = "Tulus - Monokrom.flac",
                lastModifiedMs = 1_700_000_000L,
                sizeBytes = 32_000_000L,
                format = "FLAC"
            ),
            DiscoveredLocalFile(
                uri = "content://tree/b.mp3",
                folderTreeUri = "content://tree",
                fileName = "Bruno Major - Easily.mp3",
                lastModifiedMs = 1_700_555_555L, // modified timestamp
                sizeBytes = 8_000_000L,
                format = "MP3"
            ),
            DiscoveredLocalFile(
                uri = "content://tree/c.opus",
                folderTreeUri = "content://tree",
                fileName = "NIKI - Lowkey.opus",
                lastModifiedMs = 1_700_999_999L,
                sizeBytes = 5_000_000L,
                format = "OPUS"
            )
        )

        val diff = LocalAudioMetadataUtils.incrementalDiff(
            existingEntries = listOf(unchanged, modifiedBefore, removed),
            discoveredFiles = discovered
        )

        assertEquals(1, diff.reusedEntries.size)
        assertEquals("content://tree/a.flac", diff.reusedEntries.first().uri)
        assertEquals(2, diff.filesToExtract.size)
        assertEquals(
            setOf("content://tree/b.mp3", "content://tree/c.opus"),
            diff.filesToExtract.map { it.uri }.toSet()
        )
    }

    @Test
    fun indexStoreJsonRoundTripAndBridgePersistence() {
        val indexFile = File(tempFolder.root, "local_audio_index.json")
        val bridgeFile = File(tempFolder.root, "local_yt_bridge.json")
        val store = LocalAudioIndexStore(indexFile = indexFile, bridgeFile = bridgeFile)

        // Default is opt-in false
        assertFalse(store.loadSnapshot().enabled)

        val entry = IndexedLocalFile(
            id = LocalAudioMetadataUtils.localTrackIdForUri("content://tree/music/monokrom.flac"),
            uri = "content://tree/music/monokrom.flac",
            folderTreeUri = "content://tree/music",
            fileName = "Tulus - Monokrom.flac",
            lastModifiedMs = 1_710_000_000L,
            sizeBytes = 29_500_000L,
            title = "Monokrom",
            artist = "Tulus",
            album = "Monokrom",
            durationMs = 214_000L,
            format = "FLAC",
            artworkUri = "file:///cache/local_artwork/abc123.jpg"
        )
        assertTrue(LocalAudioMetadataUtils.isLocalTrackId(entry.id))

        val snapshot = LocalAudioIndexSnapshot(
            enabled = true,
            folders = listOf(LocalFolderEntry("content://tree/music", "Music/FLAC", 1)),
            entries = listOf(entry),
            lastScannedAtEpochMs = 1_710_000_123L
        )
        store.saveSnapshot(snapshot)

        val reloaded = store.loadSnapshot()
        assertTrue(reloaded.enabled)
        assertEquals(1_710_000_123L, reloaded.lastScannedAtEpochMs)
        assertEquals(1, reloaded.folders.size)
        assertEquals("Music/FLAC", reloaded.folders.first().displayName)
        assertEquals(1, reloaded.entries.size)
        assertEquals(entry, reloaded.entries.first())

        val track = reloaded.entries.first().toTrackItem()
        assertTrue(track.isLocal)
        assertEquals("FLAC", track.audioFormat)
        assertEquals(entry.artworkUri, track.thumbnailUrl)

        // Bridge cache round-trip
        store.saveBridgeMap(mapOf(entry.id to "ytVideo12345"))
        assertEquals(mapOf(entry.id to "ytVideo12345"), store.loadBridgeMap())
    }

    @Test
    fun filenameMetadataParserAndAllTenFormatsDetected() {
        assertEquals("Tulus" to "Monokrom", LocalAudioMetadataUtils.parseFilenameMetadata("Tulus - Monokrom.flac"))
        assertEquals("Bruno Major" to "Easily", LocalAudioMetadataUtils.parseFilenameMetadata("02 - Bruno Major - Easily.mp3"))
        assertEquals(null to "Style", LocalAudioMetadataUtils.parseFilenameMetadata("01. Style.m4a"))
        assertEquals("NIKI" to "Every Summertime", LocalAudioMetadataUtils.parseFilenameMetadata("1-03 - NIKI - Every Summertime.FLAC"))
        assertEquals(null to "Monokrom", LocalAudioMetadataUtils.parseFilenameMetadata("Monokrom.opus"))

        val expectedFormats = listOf(
            "a.flac" to "FLAC",
            "b.MP3" to "MP3",
            "c.m4a" to "M4A",
            "d.AAC" to "AAC",
            "e.opus" to "OPUS",
            "f.ogg" to "OGG",
            "g.WAV" to "WAV",
            "h.alac" to "ALAC",
            "i.aiff" to "AIFF",
            "j.wma" to "WMA"
        )
        for ((name, expected) in expectedFormats) {
            assertEquals("Expected $expected for $name", expected, LocalAudioMetadataUtils.detectAudioFormat(name))
        }
        // MIME fallback when extension is omitted
        assertEquals("FLAC", LocalAudioMetadataUtils.detectAudioFormat("track_no_ext", "audio/flac"))
        assertEquals("OPUS", LocalAudioMetadataUtils.detectAudioFormat("track_no_ext", "audio/opus"))
        // Non-audio rejected
        assertNull(LocalAudioMetadataUtils.detectAudioFormat("cover.jpg", "image/jpeg"))
        assertNull(LocalAudioMetadataUtils.detectAudioFormat("playlist.m3u8", "audio/x-mpegurl"))
        assertNull(LocalAudioMetadataUtils.detectAudioFormat("video.mp4", "video/mp4"))
    }

    // =========================================================================
    // 3. PlaylistFileCodec Tests (.m3u8, .txt, .json Backup & Merge Restore)
    // =========================================================================

    @Test
    fun parseM3u8WithBomExtInfFloatNegativeAndPathFallback() {
        val m3u8 = "\uFEFF#EXTM3U\n" +
            "#PLAYLIST:Favorit Malam\n" +
            "#EXT-X-VERSION:3\n" +
            "#EXTINF:231,Taylor Swift - Style\n" +
            "content://local/style.flac\n" +
            "#EXTINF:-1,Monokrom\n" +
            "https://music.youtube.com/watch?v=abc12345678\n" +
            "#EXTINF:185.5,Tulus - Hati-Hati di Jalan\n" +
            "/storage/emulated/0/Music/Hati.mp3\n" +
            "/storage/emulated/0/Music/02 - Bruno Major - Easily.flac\n"

        val parsed = PlaylistFileCodec.parseM3u(m3u8)
        assertEquals(4, parsed.size)

        assertEquals("Style", parsed[0].title)
        assertEquals("Taylor Swift", parsed[0].artist)
        assertEquals(231_000L, parsed[0].durationMs)

        assertEquals("Monokrom", parsed[1].title)
        assertNull(parsed[1].artist)
        assertEquals(0L, parsed[1].durationMs)

        assertEquals("Hati-Hati di Jalan", parsed[2].title)
        assertEquals("Tulus", parsed[2].artist)
        assertEquals(185_500L, parsed[2].durationMs)

        assertEquals("Easily", parsed[3].title)
        assertEquals("Bruno Major", parsed[3].artist)
        assertEquals("02 - Bruno Major - Easily.flac", parsed[3].fileNameHint)
    }

    @Test
    fun parseTxtHandlesCommentsNumberingDashesAndSingleTitle() {
        val txt = """
            # Playlist Santai Malam
            
            Tulus - Monokrom
            1. Bruno Major - Easily
            Style — Taylor Swift
            Lowkey – NIKI
            Bohemian Rhapsody
        """.trimIndent()

        val parsed = PlaylistFileCodec.parseTxt(txt)
        assertEquals(5, parsed.size)

        assertEquals("Monokrom", parsed[0].title)
        assertEquals("Tulus", parsed[0].artist)

        assertEquals("Easily", parsed[1].title)
        assertEquals("Bruno Major", parsed[1].artist)

        assertEquals("Style", parsed[2].title)
        assertEquals("Taylor Swift", parsed[2].artist)

        assertEquals("Lowkey", parsed[3].title)
        assertEquals("NIKI", parsed[3].artist)

        assertEquals("Bohemian Rhapsody", parsed[4].title)
        assertNull(parsed[4].artist)
    }

    @Test
    fun exportM3u8AndTxtRoundTripsCleanly() {
        val localTrack = TrackItem(
            id = "local_abc123",
            title = "Style",
            artist = "Taylor Swift",
            durationMs = 231_000L,
            localUri = "content://music/style.flac",
            audioFormat = "FLAC"
        )
        val streamingTrack = TrackItem(
            id = "dQw4w9WgXcQ",
            title = "Monokrom",
            artist = "Tulus",
            durationMs = 214_000L
        )
        val playlist = PlaylistItem(
            id = "pl_1",
            title = "Lagu Pilihan",
            tracks = listOf(localTrack, streamingTrack)
        )

        val m3u8 = PlaylistFileCodec.exportToM3u8(playlist)
        assertTrue(m3u8.contains("#EXTM3U"))
        assertTrue(m3u8.contains("#PLAYLIST:Lagu Pilihan"))
        assertTrue(m3u8.contains("#EXTINF:231,Taylor Swift - Style"))
        assertTrue(m3u8.contains("content://music/style.flac"))
        assertTrue(m3u8.contains("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))

        val reparsedM3u8 = PlaylistFileCodec.parsePlaylist(m3u8, "m3u8")
        assertEquals(2, reparsedM3u8.size)
        assertEquals("Style", reparsedM3u8[0].title)
        assertEquals("Taylor Swift", reparsedM3u8[0].artist)
        assertEquals("Monokrom", reparsedM3u8[1].title)
        assertEquals("Tulus", reparsedM3u8[1].artist)

        val txt = PlaylistFileCodec.exportToTxt(playlist)
        assertTrue(txt.startsWith("# Lagu Pilihan"))
        val reparsedTxt = PlaylistFileCodec.parsePlaylist(txt, "txt")
        assertEquals(2, reparsedTxt.size)
        assertEquals("Taylor Swift", reparsedTxt[0].artist)
        assertEquals("Style", reparsedTxt[0].title)
    }

    @Test
    fun backupJsonRoundTripAndSafeMergeRestoreDeduplicatesCorrectly() {
        val trackA = TrackItem("id_a", "Monokrom", "Tulus", durationMs = 214_000L)
        val trackB = TrackItem("id_b", "Style", "Taylor Swift", durationMs = 231_000L, localUri = "content://style.flac", audioFormat = "FLAC")
        val trackC = TrackItem("id_c", "Easily", "Bruno Major", durationMs = 209_000L)

        val artistTulus = ArtistItem("ar_1", "Tulus", "https://img/tulus.jpg")
        val artistNiki = ArtistItem("ar_2", "NIKI", "https://img/niki.jpg")
        val album1989 = AlbumItem("al_1", "1989", "Taylor Swift", "2014", type = "Album")
        val albumNicole = AlbumItem("al_2", "Nicole", "NIKI", "2022", type = "Album")

        val backupLibrary = LibraryState(
            playlists = listOf(
                PlaylistItem(
                    id = "pl_backup_same_title",
                    title = "Favorit",
                    tracks = listOf(trackA, trackB),
                    source = PlaylistSource.LOCAL,
                    updatedAtEpochMs = 200L
                ),
                PlaylistItem(
                    id = "pl_backup_new",
                    title = "Perjalanan",
                    tracks = listOf(trackC),
                    source = PlaylistSource.IMPORTED,
                    updatedAtEpochMs = 300L
                )
            ),
            likedTracks = listOf(trackA, trackB),
            likedArtists = listOf(ArtistItem("ar_dup_id", "tulus"), artistNiki),
            savedAlbums = listOf(AlbumItem("al_dup_id", "1989", "taylor swift"), albumNicole)
        )

        val json = PlaylistFileCodec.exportBackupJson(backupLibrary, exportedAtEpochMs = 1_734_144_000_000L)
        val fileName = PlaylistFileCodec.defaultBackupFileName(1_734_144_000_000L)
        assertTrue(fileName.startsWith("yonsound-backup-"))
        assertTrue(fileName.endsWith(".json"))

        val parsedResult = PlaylistFileCodec.parseBackupJson(json)
        assertTrue(parsedResult.isSuccess)
        val snapshot = parsedResult.getOrThrow()
        assertEquals(1, snapshot.version)
        assertEquals("YonSound", snapshot.app)
        assertEquals(2, snapshot.playlists.size)
        assertEquals("FLAC", snapshot.likedTracks[1].audioFormat)
        assertEquals("content://style.flac", snapshot.likedTracks[1].localUri)

        // Existing library already has "Favorit" (with trackA), trackA liked, artist Tulus, album 1989, and recentTracks/playCounts
        val existingLibrary = LibraryState(
            playlists = listOf(
                PlaylistItem(
                    id = "pl_existing_fav",
                    title = "  favorit ",
                    tracks = listOf(trackA),
                    source = PlaylistSource.LOCAL,
                    updatedAtEpochMs = 100L
                )
            ),
            likedTracks = listOf(trackA),
            recentTracks = listOf(trackA),
            playCounts = mapOf("id_a" to 7),
            likedArtists = listOf(artistTulus),
            savedAlbums = listOf(album1989)
        )

        val (merged, report) = PlaylistFileCodec.mergeBackup(existingLibrary, snapshot)

        // Same-title playlist was merged (not duplicated), adding missing trackB
        assertEquals(2, merged.playlists.size)
        val mergedFav = merged.playlists.first { it.id == "pl_existing_fav" }
        assertEquals(listOf("id_a", "id_b"), mergedFav.tracks.map { it.id })
        assertEquals(1, report.addedPlaylists)

        // Liked tracks deduplicated by ID -> only trackB added
        assertEquals(listOf("id_a", "id_b"), merged.likedTracks.map { it.id })
        assertEquals(1, report.addedLikedTracks)

        // Liked artists deduplicated by normalized name -> "tulus" skipped, "NIKI" added
        assertEquals(listOf("Tulus", "NIKI"), merged.likedArtists.map { it.name })
        assertEquals(1, report.addedLikedArtists)

        // Saved albums deduplicated by normalized title+artist -> "1989" skipped, "Nicole" added
        assertEquals(listOf("1989", "Nicole"), merged.savedAlbums.map { it.title })
        assertEquals(1, report.addedSavedAlbums)

        // Existing recentTracks and playCounts preserved untouched
        assertEquals(listOf(trackA), merged.recentTracks)
        assertEquals(mapOf("id_a" to 7), merged.playCounts)
    }
}
