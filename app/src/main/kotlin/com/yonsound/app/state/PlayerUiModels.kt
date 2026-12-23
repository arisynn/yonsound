package com.yonsound.app.state

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ArtistProfile
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.EngineEvent
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.api.YonsoundEngine
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SearchTab(val label: String) {
    ALL("Semua"),
    SONGS("Lagu"),
    ALBUMS("Album"),
    ARTISTS("Artis")
}

internal enum class ExploreMoodChip(val label: String, val query: String?) {
    ALL("Semua", null),
    CHILL("Santai", "lagu santai akustik tenang"),
    FOCUS("Fokus", "lofi instrumental fokus tenang"),
    ENERGY("Energi", "lagu upbeat semangat hits"),
    NIGHT("Malam", "lagu malam syahdu indonesia"),
    INDIE("Indie", "indie pop alternatif indonesia")
}

@Immutable
internal data class CatalogState(
    val loading: Boolean = false,
    val tracks: List<TrackItem> = emptyList(),
    val error: String? = null,
    val artists: List<ArtistItem> = emptyList(),
    val artistSearchFailed: Boolean = false,
    val albums: List<AlbumItem> = emptyList(),
    val albumSearchFailed: Boolean = false
)

@Immutable
internal data class ArtistCatalogState(
    val artist: ArtistItem,
    val bannerUrl: String? = null,
    val monthlyListeners: String? = null,
    val latestRelease: AlbumItem? = null,
    val tracks: List<TrackItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val singlesAndEps: List<AlbumItem> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false
)

@Immutable
internal data class AlbumCatalogState(
    val album: AlbumItem,
    val tracks: List<TrackItem> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false
)



@Immutable
internal data class CacheBreakdown(
    val audioBytes: Long = 0L,
    val artworkBytes: Long = 0L,
    val otherBytes: Long = 0L
) {
    val totalBytes: Long get() = audioBytes + artworkBytes + otherBytes
}

internal val whitespaceCollapsePattern = Regex("\\s+")
internal val artistCreditSplitPattern = Regex("(?:,|\\s+(?:feat\\.?|ft\\.?|x|×|&)\\s+)", RegexOption.IGNORE_CASE)

internal fun normalizeArtistKey(raw: String): String =
    raw.trim()
        .replace(whitespaceCollapsePattern, " ")
        .lowercase()

internal fun artistCreditMatches(trackArtist: String, targetArtistKey: String): Boolean {
    if (targetArtistKey.isBlank()) return false
    if (normalizeArtistKey(trackArtist) == targetArtistKey) return true
    return artistCreditSplitPattern.split(trackArtist).any { normalizeArtistKey(it) == targetArtistKey }
}
