/**
 * Modal overlays, bottom sheets, dialogs, and splash layer for [YonsoundApp].
 *
 * Role: Hosts [YonsoundAppOverlays] including full-screen [VinylNowPlayingScreen], [LyricsScreen],
 * [RewindStoryScreen], bottom sheets (queue, audio controls, add-to-playlist, folder picker, track info),
 * text-input / sleep-timer / YouTube Music WebView login dialogs, and [YonsoundSplashOverlay].
 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yonsound.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.ui.components.AddToPlaylistSheet
import com.yonsound.app.ui.components.AudioControlsSheetContent
import com.yonsound.app.ui.components.QueueSheetContent
import com.yonsound.app.ui.components.SleepTimerDialog
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.player.LyricsScreen
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.VinylNowPlayingScreen
import com.yonsound.app.ui.rewind.RewindStoryScreen
import com.yonsound.app.ui.settings.PlaylistFileActionsDialog
import com.yonsound.app.ui.settings.YonsoundAccountDialog
import com.yonsound.app.ui.settings.writeTextToUri
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundSplashOverlay
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.FolderEntryRef
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun YonsoundAppOverlays(
    uiState: YonsoundUiState,
    viewModel: PlayerViewModel,
    playback: PlaybackState,
    flags: EngineFlags,
    library: LibraryState,
    likedIds: Set<String>,
    listeningHistory: List<ListeningEvent>,
    isDark: Boolean,
    aodEnabled: Boolean,
    maxSheetHeight: Dp,
    fileIoScope: CoroutineScope
) {
    val appContext = LocalContext.current
    val strings = LocalYonsoundStrings.current

    var saveQueueRequest by remember { mutableStateOf<Pair<String, List<TrackItem>>?>(null) }
    val requestSaveCurrentQueue: () -> Unit = {
        val snapshot = playback.queue.distinctBy { it.id }
        if (snapshot.isNotEmpty()) {
            val activeChipLabel = flags.activeMoodChipId?.let { id ->
                flags.availableMoodChips.firstOrNull { it.id == id }?.label
            }
            val suggestedTitle = when {
                !activeChipLabel.isNullOrBlank() -> "Radio · $activeChipLabel"
                flags.isRadioActive -> "Radio · ${flags.radioMood.label}"
                else -> strings.t("Antrean tersimpan", "Saved Queue")
            }
            saveQueueRequest = suggestedTitle to snapshot
        }
    }

    // Full-screen Now Playing Overlay
    AnimatedVisibility(
        visible = uiState.showNowPlaying && playback.currentTrack != null,
        enter = YonsoundMotion.playerOverlayEnter,
        exit = YonsoundMotion.playerOverlayExit
    ) {
        playback.currentTrack?.let { track ->
            VinylNowPlayingScreen(
                track = track,
                playback = playback,
                flags = flags,
                isDark = isDark,
                isLiked = track.id in likedIds,
                allowAmbient = aodEnabled && uiState.showNowPlaying && !uiState.showQueueSheet &&
                    !uiState.showAudioControlsSheet && !uiState.showSleepTimerDialog &&
                    !uiState.showYtLoginDialog && uiState.trackToAddToPlaylist == null &&
                    saveQueueRequest == null,
                isAudioControlsOpen = uiState.showAudioControlsSheet,
                onClose = { uiState.showNowPlaying = false },
                onTogglePlay = viewModel::togglePlayPause,
                onSeek = viewModel::seekTo,
                onNext = viewModel::skipNext,
                onPrevious = viewModel::skipPrevious,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeatMode,
                onToggleLike = { viewModel.toggleLike(track) },
                onAddToPlaylist = { uiState.trackToAddToPlaylist = track },
                onOpenSleepTimer = { uiState.showSleepTimerDialog = true },
                onOpenAudioControls = { uiState.showAudioControlsSheet = true },
                onPlayQueueRow = viewModel::playQueueItem,
                onMoveQueueRow = viewModel::moveQueueItem,
                onRemoveQueueRow = viewModel::removeFromQueue,
                onUndoRemoveFromQueue = viewModel::restoreQueueItem,
                onPlayNextInQueue = viewModel::playNextInQueue,
                onAddToPlaylistTrack = { target -> uiState.trackToAddToPlaylist = target },
                onOpenArtist = { artistName, thumb ->
                    uiState.showNowPlaying = false
                    viewModel.openArtistByName(artistName, thumb)
                },
                onToggleAutoplay = viewModel::setAutoplayEnabled,
                onSelectMood = viewModel::setRadioMood,
                onSelectQueueMoodChip = viewModel::selectQueueMoodChip,
                onClearQueue = viewModel::clearQueue,
                onShowTrackInfo = { uiState.trackInfoTarget = it },
                onSaveQueueToPlaylist = requestSaveCurrentQueue
            )
        }
    }

    // Queue & Smart Radio Bottom Sheet (capped height & width for clean framing)
    val glassSheetColor = rememberGlassPalette(emphasized = true).containerColor
    if (uiState.showQueueSheet) {
        val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { uiState.showQueueSheet = false },
            sheetState = queueSheetState,
            sheetMaxWidth = 520.dp,
            containerColor = glassSheetColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
        ) {
            Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                QueueSheetContent(
                    playback = playback,
                    flags = flags,
                    onPlayRow = viewModel::playQueueItem,
                    onRemoveRow = viewModel::removeFromQueue,
                    onToggleAutoplay = viewModel::setAutoplayEnabled,
                    onSelectMood = viewModel::setRadioMood,
                    onSelectQueueMoodChip = viewModel::selectQueueMoodChip,
                    onClear = {
                        viewModel.clearQueue()
                        uiState.showQueueSheet = false
                    },
                    onSaveQueueToPlaylist = {
                        uiState.showQueueSheet = false
                        requestSaveCurrentQueue()
                    }
                )
            }
        }
    }

    // Quick Audio Controls Bottom Sheet (Point 4: max ~64% screen height, compact & glanceable)
    if (uiState.showAudioControlsSheet) {
        val audioSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { uiState.showAudioControlsSheet = false },
            sheetState = audioSheetState,
            sheetMaxWidth = 520.dp,
            containerColor = glassSheetColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
        ) {
            Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                AudioControlsSheetContent(
                    currentTrack = playback.currentTrack,
                    flags = flags,
                    onSelectQuality = viewModel::setAudioQuality,
                    onToggleNormalizeAudio = viewModel::setNormalizeAudio,
                    onSelectEqPreset = viewModel::setEqPreset,
                    onChangeEqBand = viewModel::setEqBandLevel,
                    onSelectPreferredAudioDevice = viewModel::setPreferredAudioDevice
                )
            }
        }
    }

    uiState.exportPlaylistTarget?.let { targetPlaylist ->
        PlaylistFileActionsDialog(
            playlistTitle = targetPlaylist.title,
            onDismiss = { uiState.exportPlaylistTarget = null },
            onExportM3u8 = { targetUri ->
                fileIoScope.launch {
                    viewModel.exportPlaylistToM3u8(targetPlaylist.id).fold(
                        onSuccess = { m3u8 ->
                            val res = withContext(Dispatchers.IO) { writeTextToUri(appContext, targetUri, m3u8) }
                            res.fold(
                                onSuccess = { viewModel.emitMessage("Playlist diekspor ke .m3u8") },
                                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file .m3u8") }
                            )
                        },
                        onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal mengekspor playlist") }
                    )
                }
            },
            onExportTxt = { targetUri ->
                fileIoScope.launch {
                    viewModel.exportPlaylistToTxt(targetPlaylist.id).fold(
                        onSuccess = { txt ->
                            val res = withContext(Dispatchers.IO) { writeTextToUri(appContext, targetUri, txt) }
                            res.fold(
                                onSuccess = { viewModel.emitMessage("Playlist diekspor ke .txt") },
                                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file .txt") }
                            )
                        },
                        onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal mengekspor playlist") }
                    )
                }
            }
        )
    }

    AnimatedVisibility(
        visible = uiState.showLyrics && playback.currentTrack != null,
        enter = YonsoundMotion.sheetOverlayEnter,
        exit = YonsoundMotion.sheetOverlayExit
    ) {
        playback.currentTrack?.let { track ->
            LyricsScreen(
                track = track,
                playback = playback,
                onBack = { uiState.showLyrics = false },
                onSeek = viewModel::seekTo,
                onTogglePlay = viewModel::togglePlayPause
            )
        }
    }

    LaunchedEffect(uiState.showRewind) {
        if (!uiState.showRewind) viewModel.stopRewindSoundtrack()
    }
    AnimatedVisibility(
        visible = uiState.showRewind,
        enter = YonsoundMotion.sheetOverlayEnter,
        exit = YonsoundMotion.sheetOverlayExit
    ) {
        key(uiState.selectedRewindPeriod) {
            RewindStoryScreen(
                initialPeriod = uiState.selectedRewindPeriod,
                listeningHistory = listeningHistory,
                isDark = isDark,
                getSummary = viewModel::getRewindSummary,
                playback = playback,
                onPlayTopTrack = { topTrack ->
                    if (uiState.showRewind) viewModel.playRewindSoundtrack(topTrack)
                },
                onTogglePlayPause = viewModel::togglePlayPause,
                onClose = uiState::closeRewind
            )
        }
    }

    // Add Track to Playlist Bottom Sheet (capped height & width)
    uiState.trackToAddToPlaylist?.let { targetTrack ->
        val addPlSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { uiState.trackToAddToPlaylist = null },
            sheetState = addPlSheetState,
            sheetMaxWidth = 520.dp,
            containerColor = glassSheetColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
        ) {
            Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                AddToPlaylistSheet(
                    track = targetTrack,
                    playlists = library.playlists,
                    onSelectPlaylist = { plId ->
                        viewModel.addTrackToPlaylist(plId, targetTrack)
                        uiState.trackToAddToPlaylist = null
                    },
                    onCreateNew = {
                        uiState.trackToAddToPlaylist = null
                        uiState.showCreatePlaylistDialog = true
                    }
                )
            }
        }
    }

    // Track Info Dialog
    uiState.trackInfoTarget?.let { infoTrack ->
        val isCurrent = infoTrack.id == playback.currentTrack?.id
        TrackInfoSheet(
            track = infoTrack,
            isLocal = if (isCurrent) flags.activePlaybackIsLocal || infoTrack.isLocal else infoTrack.isLocal,
            format = if (isCurrent) flags.activePlaybackFormat ?: infoTrack.audioFormat else infoTrack.audioFormat,
            bitrateKbps = if (isCurrent) flags.activePlaybackBitrateKbps ?: infoTrack.bitrateKbps else infoTrack.bitrateKbps,
            sampleRateHz = if (isCurrent) flags.activePlaybackSampleRateHz ?: infoTrack.sampleRateHz else infoTrack.sampleRateHz,
            onDismiss = { uiState.trackInfoTarget = null },
            onOpenArtist = { artistName ->
                uiState.trackInfoTarget = null
                uiState.showNowPlaying = false
                viewModel.openArtistByName(artistName, infoTrack.thumbnailUrl)
            },
            onOpenAlbum = infoTrack.album?.takeIf { it.isNotBlank() }?.let { albumName ->
                {
                    uiState.trackInfoTarget = null
                    uiState.showNowPlaying = false
                    viewModel.openAlbumByName(albumName, infoTrack.artist, infoTrack.thumbnailUrl)
                }
            }
        )
    }

    // Add Playlist / Album / Artist to Folder Bottom Sheet (A.2)
    uiState.folderPickerEntryTarget?.let { entry ->
        FolderPickerBottomSheet(
            entry = entry,
            library = library,
            glassSheetColor = glassSheetColor,
            maxSheetHeight = maxSheetHeight,
            onDismiss = { uiState.folderPickerEntryTarget = null },
            onCreateFolderClick = { uiState.showCreateFolderForPicker = true },
            onSelectFolder = { folderId ->
                viewModel.addEntryToFolder(folderId, entry)
                uiState.folderPickerEntryTarget = null
            },
            onAlreadyInFolder = { uiState.folderPickerEntryTarget = null }
        )
    }

    if (uiState.showCreateFolderForPicker) {
        TextInputDialog(
            title = strings.t("Buat folder baru", "New folder"),
            label = strings.t("Nama folder", "Folder name"),
            confirmText = strings.create,
            onConfirm = { name ->
                viewModel.createFolder(name)
                uiState.showCreateFolderForPicker = false
            },
            onDismiss = { uiState.showCreateFolderForPicker = false }
        )
    }

    // Save Radio / Queue as Playlist Dialog
    saveQueueRequest?.let { (suggestedTitle, snapshotTracks) ->
        TextInputDialog(
            title = strings.t("Simpan radio ke playlist", "Save radio to playlist"),
            subtitle = strings.t(
                "${snapshotTracks.size} lagu dari antrean saat ini akan disimpan ke playlist baru.",
                "${snapshotTracks.size} songs from the current queue will be saved to a new playlist."
            ),
            label = strings.t("Nama playlist", "Playlist name"),
            initialValue = suggestedTitle,
            confirmText = strings.save,
            onConfirm = { name ->
                viewModel.saveTracksAsPlaylist(name, snapshotTracks)
                saveQueueRequest = null
            },
            onDismiss = { saveQueueRequest = null }
        )
    }

    // Create Playlist Dialog
    if (uiState.showCreatePlaylistDialog) {
        TextInputDialog(
            title = strings.t("Buat playlist", "New playlist"),
            label = strings.t("Nama playlist", "Playlist name"),
            confirmText = strings.create,
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                uiState.showCreatePlaylistDialog = false
            },
            onDismiss = { uiState.showCreatePlaylistDialog = false }
        )
    }

    // Import Public Playlist URL Dialog
    if (uiState.showImportUrlDialog) {
        TextInputDialog(
            title = strings.t("Impor Playlist", "Import Playlist"),
            label = strings.t("URL atau ID YouTube Music", "YouTube Music URL or ID"),
            confirmText = strings.importAction,
            onConfirm = { url ->
                viewModel.importPublicPlaylist(url)
                uiState.showImportUrlDialog = false
            },
            onDismiss = { uiState.showImportUrlDialog = false }
        )
    }

    // Timer tidur Dialog
    if (uiState.showSleepTimerDialog) {
        SleepTimerDialog(
            activeEndsAtMs = flags.sleepTimerEndsAtEpochMs,
            sleepAtEndOfTrack = flags.sleepAtEndOfTrack,
            onSelectMinutes = { mins ->
                viewModel.setSleepTimer(mins)
                uiState.showSleepTimerDialog = false
            },
            onSelectEndOfTrack = {
                viewModel.setSleepAtEndOfTrack(true)
                uiState.showSleepTimerDialog = false
            },
            onDismiss = { uiState.showSleepTimerDialog = false }
        )
    }

    // YouTube Music WebView Sign-In Dialog (Option A - no microG)
    if (uiState.showYtLoginDialog) {
        YonsoundAccountDialog(
            onCookieCaptured = { cookie ->
                uiState.showYtLoginDialog = false
                viewModel.onYtMusicCookieCaptured(cookie)
            },
            onDismiss = { uiState.showYtLoginDialog = false }
        )
    }

    if (uiState.showSplash) {
        YonsoundSplashOverlay(
            isDark = isDark,
            onFinished = { uiState.showSplash = false }
        )
    }
}

@Composable
private fun FolderPickerBottomSheet(
    entry: FolderEntryRef,
    library: LibraryState,
    glassSheetColor: androidx.compose.ui.graphics.Color,
    maxSheetHeight: Dp,
    onDismiss: () -> Unit,
    onCreateFolderClick: () -> Unit,
    onSelectFolder: (String) -> Unit,
    onAlreadyInFolder: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val folderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = folderSheetState,
        sheetMaxWidth = 520.dp,
        containerColor = glassSheetColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.t("Tambah ke folder", "Add to folder"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FilledTonalButton(
                onClick = onCreateFolderClick,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(YonsoundIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.t("Buat folder baru", "Create new folder"))
            }
            if (library.folders.isEmpty()) {
                Text(
                    text = strings.t(
                        "Belum ada folder. Buat folder baru untuk mengelompokkan playlist, album, dan artis.",
                        "No folders yet. Create one to group playlists, albums, and artists."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    items(library.folders, key = { "pick_folder_${it.id}" }) { folder ->
                        val alreadyIn = folder.items.any { it.type == entry.type && it.id == entry.id }
                        Surface(
                            onClick = {
                                if (!alreadyIn) onSelectFolder(folder.id)
                                else onAlreadyInFolder()
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.FolderMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = strings.t("${folder.items.size} item", "${folder.items.size} items"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (alreadyIn) {
                                    Icon(
                                        imageVector = YonsoundIcons.CheckSolid,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
