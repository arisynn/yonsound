/**
 * Navigation tabs, route keys, and saveable UI/overlay state holder for [YonsoundApp].
 *
 * Role: Centralizes tab definitions ([YonsoundTab]), animated route keys ([YonsoundRouteKey]),
 * and [YonsoundUiState] / [rememberYonsoundUiState] so route selection, back-stack handling,
 * and modal blur flags stay consistent across the shell.
 *
 * Invariants:
 * - [YonsoundTab] is referenced externally by `BottomDock.kt` (`com.yonsound.app.ui.home.YonsoundTab`).
 * - [LIKED_PLAYLIST_ID] (`"__liked_tracks__"`) identifies the synthetic Liked Tracks playlist route.
 */
package com.yonsound.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.yonsound.app.state.AlbumCatalogState
import com.yonsound.app.state.ArtistCatalogState
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.state.normalizeArtistKey
import com.yonsound.app.ui.library.LibraryCategory
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.TrackItem

internal enum class YonsoundTab(val dualIcon: DualStateIcon) {
    HOME(YonsoundIcons.Dual.Home),
    LIBRARY(YonsoundIcons.Dual.Library),
    SEARCH(YonsoundIcons.Dual.Search);

    fun label(strings: YonsoundStrings): String = when (this) {
        HOME -> strings.home
        LIBRARY -> strings.library
        SEARCH -> strings.search
    }
}

internal sealed interface YonsoundRouteKey {
    data object Home : YonsoundRouteKey
    data object Library : YonsoundRouteKey
    data object Search : YonsoundRouteKey
    data class Artist(val id: String, val ownerTab: YonsoundTab) : YonsoundRouteKey
    data class Album(val id: String, val ownerTab: YonsoundTab) : YonsoundRouteKey
    data class Playlist(val id: String) : YonsoundRouteKey
    data class Folder(val id: String) : YonsoundRouteKey
    data class Mix(val id: String) : YonsoundRouteKey
    data class Chart(val id: String) : YonsoundRouteKey
    data object Settings : YonsoundRouteKey
    data object Support : YonsoundRouteKey

    val tabOrdinal: Int
        get() = when (this) {
            Home, Settings, Support, is Mix -> YonsoundTab.HOME.ordinal
            Library, is Playlist, is Folder -> YonsoundTab.LIBRARY.ordinal
            Search, is Chart -> YonsoundTab.SEARCH.ordinal
            is Artist -> ownerTab.ordinal
            is Album -> ownerTab.ordinal
        }

    val isDetail: Boolean
        get() = this is Artist || this is Album || this is Playlist || this is Folder ||
            this is Mix || this is Chart || this is Settings || this is Support
}

internal const val LIKED_PLAYLIST_ID = "__liked_tracks__"

@Stable
internal class YonsoundUiState(
    currentTabState: MutableState<YonsoundTab>,
    showSettingsPageState: MutableState<Boolean>,
    showSupportScreenState: MutableState<Boolean>,
    selectedLibraryCategoryState: MutableState<LibraryCategory?>,
    openedPlaylistIdState: MutableState<String?>,
    openedFolderIdState: MutableState<String?>,
    openedMixIdState: MutableState<String?>,
    openedChartIdState: MutableState<String?>,
    trackInfoTargetState: MutableState<TrackItem?>,
    showSplashState: MutableState<Boolean>,
    showNowPlayingState: MutableState<Boolean>,
    showQueueSheetState: MutableState<Boolean>,
    showLyricsState: MutableState<Boolean>,
    showRewindState: MutableState<Boolean>,
    selectedRewindPeriodState: MutableState<RewindPeriod>,
    showAudioControlsSheetState: MutableState<Boolean>,
    showYtLoginDialogState: MutableState<Boolean>,
    showCreatePlaylistDialogState: MutableState<Boolean>,
    showImportUrlDialogState: MutableState<Boolean>,
    showSleepTimerDialogState: MutableState<Boolean>,
    trackToAddToPlaylistState: MutableState<TrackItem?>,
    folderPickerEntryTargetState: MutableState<FolderEntryRef?>,
    showCreateFolderForPickerState: MutableState<Boolean>,
    exportPlaylistTargetState: MutableState<PlaylistItem?>,
    private val viewModel: PlayerViewModel
) {
    var currentTab by currentTabState
    var showSettingsPage by showSettingsPageState
    var showSupportScreen by showSupportScreenState
    var selectedLibraryCategory by selectedLibraryCategoryState
    var openedPlaylistId by openedPlaylistIdState
    var openedFolderId by openedFolderIdState
    var openedMixId by openedMixIdState
    var openedChartId by openedChartIdState
    var trackInfoTarget by trackInfoTargetState
    var showSplash by showSplashState
    var showNowPlaying by showNowPlayingState
    var showQueueSheet by showQueueSheetState
    var showLyrics by showLyricsState
    var showRewind by showRewindState
    var selectedRewindPeriod by selectedRewindPeriodState
    var showAudioControlsSheet by showAudioControlsSheetState
    var showYtLoginDialog by showYtLoginDialogState
    var showCreatePlaylistDialog by showCreatePlaylistDialogState
    var showImportUrlDialog by showImportUrlDialogState
    var showSleepTimerDialog by showSleepTimerDialogState
    var trackToAddToPlaylist by trackToAddToPlaylistState
    var folderPickerEntryTarget by folderPickerEntryTargetState
    var showCreateFolderForPicker by showCreateFolderForPickerState
    var exportPlaylistTarget by exportPlaylistTargetState

    fun closeRewind() {
        showRewind = false
        viewModel.stopRewindSoundtrack()
    }

    fun selectTab(tab: YonsoundTab) {
        if (tab == currentTab) {
            // Re-tapping active tab cleanly pops back to tab root
            viewModel.closeAlbum()
            viewModel.closeArtist()
            showSupportScreen = false
            showSettingsPage = false
            openedMixId = null
            openedChartId = null
            if (tab == YonsoundTab.LIBRARY) {
                openedPlaylistId = null
                openedFolderId = null
                selectedLibraryCategory = null
            }
        } else {
            currentTab = tab
            showSupportScreen = false
            showSettingsPage = false
            openedMixId = null
            openedChartId = null
            viewModel.closeAlbum()
            viewModel.closeArtist()
            if (tab != YonsoundTab.LIBRARY) {
                openedPlaylistId = null
                openedFolderId = null
                selectedLibraryCategory = null
            }
        }
    }

    fun hasModalBlurOverlay(hasCurrentTrack: Boolean): Boolean =
        (showNowPlaying && hasCurrentTrack) ||
            (showLyrics && hasCurrentTrack) || showRewind || showQueueSheet ||
            showAudioControlsSheet || showCreatePlaylistDialog || showCreateFolderForPicker ||
            showImportUrlDialog || showSleepTimerDialog || trackToAddToPlaylist != null ||
            folderPickerEntryTarget != null || trackInfoTarget != null

    fun activeRoute(
        artistCatalog: ArtistCatalogState?,
        albumCatalog: AlbumCatalogState?
    ): YonsoundRouteKey = when {
        showSupportScreen ->
            YonsoundRouteKey.Support
        albumCatalog != null ->
            YonsoundRouteKey.Album("album:${albumCatalog.album.id}", currentTab)
        artistCatalog != null ->
            YonsoundRouteKey.Artist("artist:${normalizeArtistKey(artistCatalog.artist.name)}", currentTab)
        openedMixId != null ->
            YonsoundRouteKey.Mix(openedMixId!!)
        openedChartId != null ->
            YonsoundRouteKey.Chart(openedChartId!!)
        currentTab == YonsoundTab.LIBRARY && openedPlaylistId != null ->
            YonsoundRouteKey.Playlist(openedPlaylistId!!)
        currentTab == YonsoundTab.LIBRARY && openedFolderId != null ->
            YonsoundRouteKey.Folder(openedFolderId!!)
        showSettingsPage ->
            YonsoundRouteKey.Settings
        currentTab == YonsoundTab.HOME -> YonsoundRouteKey.Home
        currentTab == YonsoundTab.LIBRARY -> YonsoundRouteKey.Library
        else -> YonsoundRouteKey.Search
    }
}

@Composable
internal fun rememberYonsoundUiState(
    showSplashOnStart: Boolean,
    viewModel: PlayerViewModel
): YonsoundUiState {
    val currentTabState = rememberSaveable { mutableStateOf(YonsoundTab.HOME) }
    val showSettingsPageState = rememberSaveable { mutableStateOf(false) }
    val showSupportScreenState = rememberSaveable { mutableStateOf(false) }
    val selectedLibraryCategoryState = rememberSaveable { mutableStateOf<LibraryCategory?>(null) }
    val openedPlaylistIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val openedFolderIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val openedMixIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val openedChartIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val trackInfoTargetState = remember { mutableStateOf<TrackItem?>(null) }
    val showSplashState = rememberSaveable { mutableStateOf(showSplashOnStart) }
    val showNowPlayingState = rememberSaveable { mutableStateOf(false) }
    val showQueueSheetState = rememberSaveable { mutableStateOf(false) }
    val showLyricsState = rememberSaveable { mutableStateOf(false) }
    val showRewindState = rememberSaveable { mutableStateOf(false) }
    val selectedRewindPeriodState = rememberSaveable { mutableStateOf(RewindPeriod.THIS_MONTH) }
    val showAudioControlsSheetState = rememberSaveable { mutableStateOf(false) }
    val showYtLoginDialogState = rememberSaveable { mutableStateOf(false) }
    val showCreatePlaylistDialogState = rememberSaveable { mutableStateOf(false) }
    val showImportUrlDialogState = rememberSaveable { mutableStateOf(false) }
    val showSleepTimerDialogState = rememberSaveable { mutableStateOf(false) }
    val trackToAddToPlaylistState = remember { mutableStateOf<TrackItem?>(null) }
    val folderPickerEntryTargetState = remember { mutableStateOf<FolderEntryRef?>(null) }
    val showCreateFolderForPickerState = rememberSaveable { mutableStateOf(false) }
    val exportPlaylistTargetState = remember { mutableStateOf<PlaylistItem?>(null) }

    return remember(viewModel) {
        YonsoundUiState(
            currentTabState = currentTabState,
            showSettingsPageState = showSettingsPageState,
            showSupportScreenState = showSupportScreenState,
            selectedLibraryCategoryState = selectedLibraryCategoryState,
            openedPlaylistIdState = openedPlaylistIdState,
            openedFolderIdState = openedFolderIdState,
            openedMixIdState = openedMixIdState,
            openedChartIdState = openedChartIdState,
            trackInfoTargetState = trackInfoTargetState,
            showSplashState = showSplashState,
            showNowPlayingState = showNowPlayingState,
            showQueueSheetState = showQueueSheetState,
            showLyricsState = showLyricsState,
            showRewindState = showRewindState,
            selectedRewindPeriodState = selectedRewindPeriodState,
            showAudioControlsSheetState = showAudioControlsSheetState,
            showYtLoginDialogState = showYtLoginDialogState,
            showCreatePlaylistDialogState = showCreatePlaylistDialogState,
            showImportUrlDialogState = showImportUrlDialogState,
            showSleepTimerDialogState = showSleepTimerDialogState,
            trackToAddToPlaylistState = trackToAddToPlaylistState,
            folderPickerEntryTargetState = folderPickerEntryTargetState,
            showCreateFolderForPickerState = showCreateFolderForPickerState,
            exportPlaylistTargetState = exportPlaylistTargetState,
            viewModel = viewModel
        )
    }
}

@Composable
internal fun YonsoundNavigationBackHandler(
    uiState: YonsoundUiState,
    playback: PlaybackState,
    isArtistOpen: Boolean,
    isAlbumOpen: Boolean,
    viewModel: PlayerViewModel
) {
    // Safety net (Point 3): never allow Now Playing overlay or backdrop blur to get stuck when queue becomes empty
    LaunchedEffect(playback.currentTrack) {
        if (playback.currentTrack == null) {
            uiState.showNowPlaying = false
            uiState.showLyrics = false
        }
    }

    BackHandler(
        enabled = uiState.showRewind || uiState.showLyrics ||
            (uiState.showNowPlaying && playback.currentTrack != null) ||
            uiState.showSupportScreen || isAlbumOpen || isArtistOpen ||
            uiState.openedMixId != null || uiState.openedChartId != null ||
            uiState.openedPlaylistId != null || uiState.openedFolderId != null ||
            uiState.selectedLibraryCategory != null || uiState.showSettingsPage ||
            uiState.currentTab != YonsoundTab.HOME
    ) {
        when {
            uiState.showRewind -> uiState.closeRewind()
            uiState.showLyrics -> uiState.showLyrics = false
            uiState.showNowPlaying && playback.currentTrack != null -> uiState.showNowPlaying = false
            uiState.showSupportScreen -> uiState.showSupportScreen = false
            isAlbumOpen -> viewModel.closeAlbum()
            isArtistOpen -> viewModel.closeArtist()
            uiState.openedMixId != null -> uiState.openedMixId = null
            uiState.openedChartId != null -> uiState.openedChartId = null
            uiState.openedPlaylistId != null -> uiState.openedPlaylistId = null
            uiState.openedFolderId != null -> uiState.openedFolderId = null
            uiState.selectedLibraryCategory != null -> uiState.selectedLibraryCategory = null
            uiState.showSettingsPage -> uiState.showSettingsPage = false
            else -> uiState.selectTab(YonsoundTab.HOME)
        }
    }
}
