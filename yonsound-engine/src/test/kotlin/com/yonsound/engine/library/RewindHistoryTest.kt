package com.yonsound.engine.library

import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime

class RewindHistoryTest {

    @Test
    fun `qualifiesAsListen ignores skipped tracks under 30s unless over 50 percent of short track`() {
        // Long track skipped at 15s or 29.9s -> does NOT qualify
        assertFalse(RewindAggregator.qualifiesAsListen(listenedMs = 0L, trackDurationMs = 200_000L))
        assertFalse(RewindAggregator.qualifiesAsListen(listenedMs = 15_000L, trackDurationMs = 200_000L))
        assertFalse(RewindAggregator.qualifiesAsListen(listenedMs = 29_999L, trackDurationMs = 200_000L))

        // Long track listened >= 30s -> qualifies
        assertTrue(RewindAggregator.qualifiesAsListen(listenedMs = 30_000L, trackDurationMs = 200_000L))
        assertTrue(RewindAggregator.qualifiesAsListen(listenedMs = 95_000L, trackDurationMs = 200_000L))

        // Short interlude track (e.g. 40s duration) qualifies once > 50% (> 20s)
        assertFalse(RewindAggregator.qualifiesAsListen(listenedMs = 20_000L, trackDurationMs = 40_000L))
        assertTrue(RewindAggregator.qualifiesAsListen(listenedMs = 20_500L, trackDurationMs = 40_000L))
    }

    @Test
    fun `session tracker ignores skipped songs and accumulates real listening time`() {
        var now = 1_700_000_000_000L
        val recorded = mutableListOf<ListeningEvent>()
        val tracker = ListeningSessionTracker(
            clockMs = { now },
            onQualifyOrUpdate = { event ->
                val idx = recorded.indexOfLast {
                    it.trackId == event.trackId && it.timestampMs == event.timestampMs
                }
                if (idx >= 0) recorded[idx] = event else recorded += event
            }
        )

        val skippedTrack = TrackItem("skip_1", "Intro Cepat", "Artis A", durationMs = 180_000L)
        tracker.onPlaybackProgress(skippedTrack, 180_000L, isPlaying = true)
        repeat(8) {
            now += 2_000L
            tracker.onPlaybackProgress(skippedTrack, 180_000L, isPlaying = true)
        }
        // Switch track after only 16s -> should NOT emit any event
        val realTrack = TrackItem("track_2", "Bintang Malam", "Artis B", durationMs = 210_000L)
        tracker.onPlaybackProgress(realTrack, 210_000L, isPlaying = true)
        assertTrue("Skipped track <30s must not be recorded", recorded.isEmpty())

        // Listen to realTrack for 36s in 2s ticks -> qualifies cleanly
        repeat(18) {
            now += 2_000L
            tracker.onPlaybackProgress(realTrack, 210_000L, isPlaying = true)
        }
        // Pause during a gap (clock advances while paused must NOT count toward listening time)
        tracker.onPlaybackProgress(realTrack, 210_000L, isPlaying = false)
        now += 60_000L
        tracker.flush()

        assertEquals(1, recorded.size)
        assertEquals("track_2", recorded.single().trackId)
        assertEquals(36_000L, recorded.single().listenedMs)
    }

    @Test
    fun `summarize ranks top 5 tracks, top 5 artists, and classifies favorite time slot`() {
        val zone = ZoneId.of("Asia/Jakarta")
        val nowZdt = ZonedDateTime.of(2026, 5, 18, 21, 0, 0, 0, zone)
        val nowMs = nowZdt.toInstant().toEpochMilli()

        val events = mutableListOf<ListeningEvent>()

        fun addPlays(
            trackId: String,
            title: String,
            artist: String,
            count: Int,
            listenedEachMs: Long,
            at: ZonedDateTime
        ) {
            repeat(count) { i ->
                events += ListeningEvent(
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    thumbnailUrl = "https://example.com/$trackId.jpg",
                    listenedMs = listenedEachMs,
                    timestampMs = at.plusMinutes(i.toLong()).toInstant().toEpochMilli(),
                    trackDurationMs = 220_000L
                )
            }
        }

        // Unqualified event (10s) must be excluded by aggregator too
        events += ListeningEvent(
            trackId = "ignored",
            title = "Di-skip",
            artist = "Skip Artist",
            listenedMs = 10_000L,
            timestampMs = nowZdt.minusHours(1).toInstant().toEpochMilli(),
            trackDurationMs = 200_000L
        )

        // 6 tracks in THIS_MONTH across different artists (mostly at Night 22:00)
        val nightSlot = ZonedDateTime.of(2026, 5, 10, 22, 15, 0, 0, zone)
        val morningSlot = ZonedDateTime.of(2026, 5, 11, 7, 30, 0, 0, zone)
        addPlays("t1", "Lagu Juara", "Tulus - Topic", count = 6, listenedEachMs = 180_000L, at = nightSlot)
        addPlays("t2", "Lagu Kedua", "Tulus", count = 4, listenedEachMs = 150_000L, at = nightSlot)
        addPlays("t3", "Lagu Ketiga", "Hindia", count = 5, listenedEachMs = 120_000L, at = nightSlot)
        addPlays("t4", "Lagu Keempat", "Nadin Amizah", count = 3, listenedEachMs = 140_000L, at = morningSlot)
        addPlays("t5", "Lagu Kelima", "Efek Rumah Kaca", count = 2, listenedEachMs = 160_000L, at = morningSlot)
        addPlays("t6", "Lagu Keenam", "Payung Teduh", count = 1, listenedEachMs = 100_000L, at = morningSlot)
        addPlays("t7", "Lagu Ketujuh", "Sheila On 7", count = 1, listenedEachMs = 60_000L, at = morningSlot)

        val summary = RewindAggregator.summarize(
            events = events,
            period = RewindPeriod.THIS_MONTH,
            nowMs = nowMs,
            zoneId = zone
        )

        // Play count: 6 + 4 + 5 + 3 + 2 + 1 + 1 = 22 (the 10s event is ignored)
        assertEquals(22, summary.totalPlays)
        assertEquals(7, summary.uniqueTracks)
        assertEquals(6, summary.uniqueArtists) // "Tulus - Topic" normalizes into "Tulus"

        assertEquals(5, summary.topTracks.size)
        assertEquals("t1", summary.topTracks[0].track.id)
        assertEquals(6, summary.topTracks[0].playCount)
        assertEquals("t3", summary.topTracks[1].track.id)
        assertEquals(5, summary.topTracks[1].playCount)
        assertEquals("t2", summary.topTracks[2].track.id)

        assertEquals(5, summary.topArtists.size)
        assertEquals("Tulus", summary.topArtists[0].artist)
        assertEquals(10, summary.topArtists[0].playCount)
        assertEquals("Hindia", summary.topArtists[1].artist)

        assertEquals(ListeningTimeSlot.NIGHT, summary.favoriteTimeSlot)
        assertEquals("Penikmat Musik Malam", summary.favoriteTimeSlot.badge)
    }

    @Test
    fun `summarize filters correctly by THIS_WEEK, THIS_MONTH, THIS_YEAR, and ALL_TIME`() {
        val zone = ZoneId.of("Asia/Jakarta")
        // 2026-05-18 is a Monday
        val nowZdt = ZonedDateTime.of(2026, 5, 20, 14, 0, 0, 0, zone)
        val nowMs = nowZdt.toInstant().toEpochMilli()

        val thisWeekEv = ListeningEvent(
            trackId = "w1",
            title = "Minggu Ini",
            artist = "Artis Minggu",
            listenedMs = 45_000L,
            timestampMs = ZonedDateTime.of(2026, 5, 19, 21, 0, 0, 0, zone).toInstant().toEpochMilli(),
            trackDurationMs = 180_000L
        )
        val thisMonthEv = ListeningEvent(
            trackId = "m1",
            title = "Mei",
            artist = "Artis Mei",
            listenedMs = 60_000L,
            timestampMs = ZonedDateTime.of(2026, 5, 2, 9, 0, 0, 0, zone).toInstant().toEpochMilli(),
            trackDurationMs = 180_000L
        )
        val earlierThisYearEv = ListeningEvent(
            trackId = "y1",
            title = "Februari",
            artist = "Artis Feb",
            listenedMs = 120_000L,
            timestampMs = ZonedDateTime.of(2026, 2, 14, 16, 0, 0, 0, zone).toInstant().toEpochMilli(),
            trackDurationMs = 180_000L
        )
        val lastYearEv = ListeningEvent(
            trackId = "a1",
            title = "Tahun Lalu",
            artist = "Artis Lama",
            listenedMs = 240_000L,
            timestampMs = ZonedDateTime.of(2025, 11, 20, 20, 0, 0, 0, zone).toInstant().toEpochMilli(),
            trackDurationMs = 240_000L
        )

        val events = listOf(thisWeekEv, thisMonthEv, earlierThisYearEv, lastYearEv)

        val weekSummary = RewindAggregator.summarize(events, RewindPeriod.THIS_WEEK, nowMs, zone)
        assertEquals(1, weekSummary.totalPlays)
        assertEquals(45_000L, weekSummary.totalListenedMs)
        assertEquals(ListeningTimeSlot.NIGHT, weekSummary.favoriteTimeSlot)

        val monthSummary = RewindAggregator.summarize(events, RewindPeriod.THIS_MONTH, nowMs, zone)
        assertEquals(2, monthSummary.totalPlays)
        assertEquals(105_000L, monthSummary.totalListenedMs)

        val yearSummary = RewindAggregator.summarize(events, RewindPeriod.THIS_YEAR, nowMs, zone)
        assertEquals(3, yearSummary.totalPlays)
        assertEquals(225_000L, yearSummary.totalListenedMs)

        val allSummary = RewindAggregator.summarize(events, RewindPeriod.ALL_TIME, nowMs, zone)
        assertEquals(4, allSummary.totalPlays)
        assertEquals(465_000L, allSummary.totalListenedMs)
    }

    @Test
    fun `history store persists and reloads events cleanly across instances`() {
        val tempDir = Files.createTempDirectory("yonsound_rewind_test").toFile()
        try {
            val file = File(tempDir, "rewind.json")
            val store1 = ListeningHistoryStore(file)
            val ts = 1_770_000_000_000L
            store1.recordOrUpdate(
                ListeningEvent(
                    trackId = "abc",
                    title = "Harmoni Pagi",
                    artist = "Sore",
                    thumbnailUrl = "https://example.com/art.jpg",
                    listenedMs = 35_000L,
                    timestampMs = ts,
                    trackDurationMs = 200_000L
                )
            )
            // Updating same active session keeps single event with increased listenedMs
            store1.recordOrUpdate(
                ListeningEvent(
                    trackId = "abc",
                    title = "Harmoni Pagi",
                    artist = "Sore",
                    thumbnailUrl = "https://example.com/art.jpg",
                    listenedMs = 95_000L,
                    timestampMs = ts,
                    trackDurationMs = 200_000L
                )
            )

            val store2 = ListeningHistoryStore(file)
            assertEquals(1, store2.events.value.size)
            assertEquals(95_000L, store2.events.value.single().listenedMs)
            assertEquals("Harmoni Pagi", store2.events.value.single().title)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
