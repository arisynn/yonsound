package com.yonsound.desktop.studio

import com.yonsound.desktop.queueIndexAfterMove
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.LocalLibraryStore
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudioBehaviorTest {
    @Test fun moveKeepsCurrentOccurrence() {
        for (size in 1..12) for (active in 0 until size) for (from in 0 until size) for (to in 0 until size) {
            val expected = (0 until size).toMutableList().apply { add(to, removeAt(from)) }
            assertEquals(expected.indexOf(active), queueIndexAfterMove(active, from, to))
        }
    }

    @Test fun syncedLocalLyricsKeepStableTimestamps() {
        val lyrics = requireNotNull(StudioEngine.parseLrc("[ti:Contoh]\n[00:08.500]Tengah\n[00:00.5][00:16.00]Awal\n[00:24]Akhir"))
        assertEquals(listOf(500L, 8500L, 16000L, 24000L), lyrics.lines.map { it.startsAtMs })
        assertEquals(-1, lyrics.activeLine(499L))
        assertEquals(0, lyrics.activeLine(500L))
        assertEquals(1, lyrics.activeLine(8500L))
        assertEquals(3, lyrics.activeLine(999999L))
        assertNull(StudioEngine.parseLrc("[ar:No lines]"))
    }

    @Test fun oldLibraryFormatsRoundTrip() {
        val dir = createTempDirectory("yonsound-studio-test-").toFile()
        try {
            val path = File(dir, "library.json")
            val initial = LocalLibraryStore(path)
            val t = TrackItem("local-fixture", "Biru Senja", "Studio", durationMs = 40_000L,
                localUri = File(dir, "Biru%Senja.wav").toURI().toASCIIString())
            assertTrue(initial.toggleLike(t))
            initial.recordPlayed(t)
            val playlist = initial.createPlaylist("Senja", listOf(t))
            val reopened = LocalLibraryStore(path)
            assertEquals(t.localUri, reopened.state.value.likedTracks.single().localUri)
            assertEquals(t.id, reopened.state.value.recentTracks.single().id)
            assertEquals(t.id, reopened.state.value.playlists.single().tracks.single().id)
            assertEquals(playlist.id, reopened.state.value.playlists.single().id)
            assertFalse(reopened.toggleLike(t))
            assertTrue(LocalLibraryStore(path).state.value.likedTracks.isEmpty())
        } finally { dir.deleteRecursively() }
    }
}
