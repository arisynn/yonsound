package com.yonsound.app

import com.yonsound.app.state.Lane
import com.yonsound.app.state.SearchTab
import com.yonsound.app.state.buildDiscovery
import com.yonsound.app.ui.search.adjacentSearchTab
import com.yonsound.app.ui.search.visibleSearch
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveDiscoveryTest {
    private fun song(id: String, artist: String = "Artist $id") =
        TrackItem(id, "Song $id", artist, durationMs = 180_000L, thumbnailUrl = "original-$id")

    @Test
    fun coldStartOffersOnlyGenuineCandidatesAndHonoursEmptyCatalog() {
        val empty = buildDiscovery(LibraryState(), emptyList(), HomeRecommendations(), DiscoverFeed())
        assertTrue(empty.lanes.isEmpty())
        assertTrue(empty.searchArtists.isEmpty())
        val discovery = buildDiscovery(LibraryState(), emptyList(), HomeRecommendations(),
            DiscoverFeed(hotSongs = (1..100).map { song(it.toString()) }))
        assertEquals(Lane.EXPLORE, discovery.lanes.single().kind)
        assertEquals(6, discovery.lanes.single().tracks.size)
        assertTrue(discovery.quickPlay.size in 1..16)
    }

    @Test
    fun historyAndLikesChangePicksWithoutMutatingInputsOrRepeatingVisibleSongs() {
        val recent = song("recent")
        val liked = song("liked", "Sora")
        val sibling = song("b-side", "Sora")
        val other = song("new")
        val library = LibraryState(likedTracks = listOf(liked), recentTracks = listOf(recent, recent))
        val home = HomeRecommendations(forYouTracks = listOf(other, sibling, recent, liked, other))
        val feed = buildDiscovery(library, emptyList(), home, DiscoverFeed())
        assertEquals(listOf(Lane.REPLAY, Lane.FAVOURITES, Lane.EXPLORE), feed.lanes.map { it.kind })
        assertSame(recent, feed.lanes.first().tracks.single())
        assertEquals(setOf(liked, sibling), feed.lanes[1].tracks.toSet())
        assertEquals(listOf(other), feed.lanes[2].tracks)
        val ids = (feed.lanes.flatMap { it.tracks } + feed.quickPlay).map { it.id }
        assertEquals(ids.distinct(), ids)
        assertEquals(listOf("Sora"), feed.searchArtists)
        assertEquals(listOf(other, sibling, recent, liked, other), home.forYouTracks)
        assertEquals(feed, buildDiscovery(library, emptyList(), home, DiscoverFeed()))
    }

    @Test
    fun searchPersonalizationNeverReordersPopularAndHasAnHonestColdStart() {
        val current = song("played")
        val liked = song("liked", "Sora")
        val target = song("target", "Sora")
        val popular = listOf(current, liked, song("other"), target)
        val source = DiscoverFeed(hotSongs = popular)
        val cold = buildDiscovery(LibraryState(), emptyList(), HomeRecommendations(), source)
        assertTrue(cold.searchPicks.isEmpty())
        val profile = LibraryState(likedTracks = listOf(liked), recentTracks = listOf(current))
        val warm = buildDiscovery(profile, emptyList(), HomeRecommendations(), source)
        assertEquals(target, warm.searchPicks.first())
        assertTrue(warm.searchPicks.none { it == current || it == liked })
        assertEquals(listOf("played", "liked", "other", "target"), source.hotSongs.map { it.id })
    }

    @Test
    fun shortcutsUseSubstantialListensAndExcludeShortStartsAndUnknowns() {
        fun event(artist: String, time: Long) = ListeningEvent(
            artist, "Song", artist, listenedMs = time, timestampMs = 50L, trackDurationMs = 50_000L
        )
        val feed = buildDiscovery(
            LibraryState(likedArtists = listOf(ArtistItem("A", "Sora"), ArtistItem("B", "Unknown Artist"))),
            listOf(event("Kirana", 40_000), event("Sora", 47_000), event("Pass", 2_000)),
            HomeRecommendations(), DiscoverFeed()
        )
        assertEquals(listOf("Sora", "Kirana"), feed.searchArtists)
    }

    @Test
    fun overviewRemovesHeroAndLocalDuplicatesButRetainsUnmodifiedLongQueues() {
        val songs = (1..40).map { song(it.toString()) }
        val top = SearchTopResult(TopResultType.SONG, "1", "", track = songs.first())
        val rows = visibleSearch(SearchTab.ALL, top, songs.take(4), songs, emptyList(), emptyList())
        assertSame(top, rows.top)
        assertEquals(listOf("2", "3"), rows.local.map { it.id })
        assertEquals(listOf("4", "5", "6", "7", "8"), rows.tracks.map { it.id })
        val only = visibleSearch(SearchTab.SONGS, top, songs.take(4), songs, emptyList(), emptyList())
        assertNull(only.top)
        assertEquals(songs, only.local + only.tracks)
        assertSame(songs[5], only.tracks[1])
        assertEquals("original-6", only.tracks[1].thumbnailUrl)
    }

    @Test
    fun separateArtistAndAlbumFiltersCanBeEmptyEvenWhenSongsArePresent() {
        val artist = ArtistItem("a", "Artist")
        val album = AlbumItem("b", "Album", "Artist")
        val hero = SearchTopResult(TopResultType.ARTIST, artist.name, "", artist = artist)
        val all = visibleSearch(SearchTab.ALL, hero, emptyList(), listOf(song("a")), listOf(artist), listOf(album))
        assertTrue(all.artists.isEmpty())
        assertEquals(listOf(album), all.albums)
        assertFalse(all.isEmpty)
        val only = visibleSearch(SearchTab.ALBUMS, hero, listOf(song("local")), listOf(song("song")),
            listOf(artist), emptyList())
        assertTrue(only.isEmpty)
    }

    @Test
    fun swipeStopsAtBothEndsAndReversesWithoutLosingATab() {
        assertNull(adjacentSearchTab(SearchTab.ALL, false))
        assertNull(adjacentSearchTab(SearchTab.ARTISTS, true))
        SearchTab.entries.zipWithNext().forEach { (left, right) ->
            assertEquals(right, adjacentSearchTab(left, true))
            assertEquals(left, adjacentSearchTab(right, false))
        }
    }
}
