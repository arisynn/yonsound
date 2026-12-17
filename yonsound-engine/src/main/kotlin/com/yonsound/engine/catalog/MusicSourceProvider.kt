package com.yonsound.engine.catalog

import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.ResolvedStream
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.TrackItem

/**
 * Pluggable catalog & audio stream provider contract.
 */
interface MusicSourceProvider {
    fun ensureInitialized()
    suspend fun searchTracks(query: String, limit: Int = 40): List<TrackItem>
    suspend fun searchArtists(query: String, limit: Int = 16): List<ArtistItem> = emptyList()
    suspend fun searchAlbums(query: String, limit: Int = 16): List<AlbumItem> = emptyList()
    suspend fun getArtistTracks(artist: ArtistItem, limit: Int): List<TrackItem> = emptyList()
    suspend fun getArtistProfile(artist: ArtistItem, limit: Int = 50): ArtistProfile =
        ArtistProfile(artist = artist, popularTracks = getArtistTracks(artist, limit))
    suspend fun getAlbumTracks(album: AlbumItem, limit: Int = 100): List<TrackItem> = emptyList()
    suspend fun getDiscoverFeed(): DiscoverFeed = DiscoverFeed()
    suspend fun getRelatedTracks(trackId: String, limit: Int = 20): List<TrackItem>
    suspend fun resolveStream(trackId: String, quality: AudioQuality): ResolvedStream

    /**
     * Fetches YouTube Music song-radio candidates (`RDAMVM<trackId>`) with fallback to [getRelatedTracks].
     */
    suspend fun getRadioTracks(trackId: String, limit: Int = 30): List<TrackItem> =
        getRelatedTracks(trackId, limit)

    suspend fun getRadioTracks(
        trackId: String,
        limit: Int = 30,
        mood: RadioMood = RadioMood.MATCH
    ): List<TrackItem> = getRadioTracks(trackId, limit)

    /**
     * Fetches regional YouTube Music Quick Picks / Home recommendations (default Indonesian catalog).
     */
    suspend fun getHomeQuickPicks(limit: Int = 24): List<TrackItem> = emptyList()

    suspend fun getHomeAlbums(limit: Int = 12): List<AlbumItem> = emptyList()

    suspend fun fetchPublicPlaylist(urlOrId: String, limit: Int = 100): Pair<String, List<TrackItem>> =
        throw UnsupportedOperationException("Public playlist import not supported")

    fun prefetchStream(trackId: String, quality: AudioQuality) = Unit
    /** Cancel speculative URL lookups that left the playback window. Never cancel a listener. */
    fun retainStreamPrefetches(trackIds: Set<String>) = Unit
    fun invalidateStream(quality: AudioQuality, expired: ResolvedStream) = Unit
    fun invalidateTrackStream(trackId: String) = Unit
    fun streamSourceHealth(): List<StreamSourceHealth> = emptyList()
}
