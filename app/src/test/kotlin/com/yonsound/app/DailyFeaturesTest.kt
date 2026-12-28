package com.yonsound.app

import com.yonsound.app.ui.library.groupRecentTracksByDate
import com.yonsound.app.ui.settings.SettingsPlace
import com.yonsound.app.ui.settings.filterSettingsSearch
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DailyFeaturesTest {
    @Test
    fun filterSettingsSearchMatchesIndonesianEnglishAndKeywords() {
        assertTrue(filterSettingsSearch("").isEmpty())
        assertTrue(filterSettingsSearch("   ").isEmpty())

        val proxyHits = filterSettingsSearch("proxy")
        assertTrue(proxyHits.any { it.place == SettingsPlace.NETWORK })

        val splashHits = filterSettingsSearch("karaoke")
        assertTrue(splashHits.any { it.place == SettingsPlace.APPEARANCE })

        val eqHits = filterSettingsSearch("equalizer")
        assertTrue(eqHits.any { it.place == SettingsPlace.AUDIO })

        val backupHits = filterSettingsSearch("cadangan")
        assertTrue(backupHits.any { it.place == SettingsPlace.DATA })

        val flacHits = filterSettingsSearch("flac")
        assertTrue(flacHits.any { it.place == SettingsPlace.LOCAL_MUSIC })

        val licenseHits = filterSettingsSearch("rhino")
        assertTrue(licenseHits.any { it.place == SettingsPlace.ABOUT })
    }

    @Test
    fun groupRecentTracksByDateGroupsTodayYesterdayAndEarlier() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 28)
        val nowMs = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val yesterdayMs = today.minusDays(1).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val olderMs = today.minusDays(20).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

        val t1 = TrackItem(id = "trk_today", title = "A", artist = "Art", durationMs = 180_000L)
        val t2 = TrackItem(id = "trk_yest", title = "B", artist = "Art", durationMs = 180_000L)
        val t3 = TrackItem(id = "trk_old", title = "C", artist = "Art", durationMs = 180_000L)
        val t4 = TrackItem(id = "trk_none", title = "D", artist = "Art", durationMs = 180_000L)

        val history = listOf(
            ListeningEvent(trackId = "trk_today", title = "A", artist = "Art", listenedMs = 60_000, timestampMs = nowMs - 1_000),
            ListeningEvent(trackId = "trk_yest", title = "B", artist = "Art", listenedMs = 60_000, timestampMs = yesterdayMs),
            ListeningEvent(trackId = "trk_old", title = "C", artist = "Art", listenedMs = 60_000, timestampMs = olderMs)
        )

        val groupsId = groupRecentTracksByDate(
            recentTracks = listOf(t1, t2, t3, t4),
            listeningHistory = history,
            isIndonesian = true,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(listOf("Hari Ini", "Kemarin", "8 Des 2026", "Sebelumnya"), groupsId.map { it.label })
        assertEquals(listOf("trk_today"), groupsId[0].tracks.map { it.id })
        assertEquals(listOf("trk_yest"), groupsId[1].tracks.map { it.id })
        assertEquals(listOf("trk_old"), groupsId[2].tracks.map { it.id })
        assertEquals(listOf("trk_none"), groupsId[3].tracks.map { it.id })
    }
}
