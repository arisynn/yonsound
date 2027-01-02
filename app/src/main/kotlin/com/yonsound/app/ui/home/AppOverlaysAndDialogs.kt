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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.yonsound.app.backup.YonsoundBackupPreview
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.state.VerificationConsentRequest
import com.yonsound.app.state.VerificationPromptState
import androidx.compose.material3.OutlinedButton
import android.content.Intent
import android.net.Uri
import com.yonsound.app.session.SesiClient
import com.yonsound.app.session.SesiPlaybackSnapshot
import com.yonsound.app.session.SesiSheetContent
import com.yonsound.app.session.SesiState
import com.yonsound.app.session.isShareableVideoId
import com.yonsound.app.share.YONSOUND_WEB_BASE
import com.yonsound.app.share.trackShareUrl
import com.yonsound.app.ui.components.AddToPlaylistSheet
import com.yonsound.app.ui.components.AudioControlsSheetContent
import com.yonsound.app.ui.components.PlaybackDiagnosticDialog
import com.yonsound.app.ui.components.PlaybackDiagnosticInfo
import com.yonsound.app.ui.components.QueueSheetContent
import com.yonsound.app.ui.components.SleepTimerDialog
import com.yonsound.app.ui.components.TextInputDialog
import com.yonsound.app.ui.components.VerificationConsentDialog
import com.yonsound.app.ui.components.VerificationWebViewModal
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackStatus
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.yonsound.app.ui.player.LyricsScreen
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.VinylNowPlayingScreen
import com.yonsound.app.ui.rewind.RewindStoryScreen
import com.yonsound.app.ui.settings.PlaylistFileActionsDialog
import com.yonsound.app.ui.settings.YonsoundAccountDialog
import com.yonsound.app.ui.settings.writeTextToUri
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.SplashStyle
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundSplashOverlay
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.AuthState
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
    flags: EngineFlags,
    library: LibraryState,
    auth: AuthState,
    likedIds: Set<String>,
    listeningHistory: List<ListeningEvent>,
    isDark: Boolean,
    aodEnabled: Boolean,
    maxSheetHeight: Dp,
    fileIoScope: CoroutineScope,
    sesiClient: SesiClient? = null,
    sesiState: SesiState = SesiState(),
    sessionDisplayName: String = "",
    showSesiSheet: Boolean = false,
    onShowSesiSheetChange: (Boolean) -> Unit = {},
    diagnosticTarget: PlaybackDiagnosticInfo? = null,
    showOfflineSheet: Boolean = false,
    onDismissOfflineSheet: () -> Unit = {},
    onOpenOfflineLibrary: () -> Unit = {},
    verificationPrompt: VerificationPromptState? = null,
    verificationConsentRequest: VerificationConsentRequest? = null,
    showVerificationWebView: Boolean = false,
    pendingBackupConfirmation: YonsoundBackupPreview? = null,
    onConfirmBackupRestore: (YonsoundBackupPreview) -> Unit = {},
    onDismissBackupRestore: () -> Unit = {},
    onOpenProxySettings: () -> Unit = {},
    sharedPlaylistDeepLinkId: String? = null,
    onDismissSharedPlaylistPreview: () -> Unit = {},
    splashStyle: SplashStyle = SplashStyle.Default,
    previewSplashStyle: SplashStyle? = null,
    onClearPreviewSplash: () -> Unit = {}
) {
    val appContext = LocalContext.current
    val strings = LocalYonsoundStrings.current
    val needsTimelinePlayback = uiState.showNowPlaying ||
        uiState.showLyrics ||
        uiState.showRewind
    val needsCoarsePlayback = uiState.showQueueSheet ||
        uiState.showAudioControlsSheet ||
        showSesiSheet ||
        uiState.trackInfoTarget != null ||
        showOfflineSheet ||
        diagnosticTarget != null
    val coarsePlaybackFlow = remember(viewModel.playback) {
        viewModel.playback
            .map { it.copy(positionMs = 0L, bufferedPositionMs = 0L) }
            .distinctUntilChanged()
    }
    val initialCoarsePlayback = remember(viewModel.playback) { snapshotCoarsePlayback(viewModel.playback) }
    val playback = when {
        needsTimelinePlayback -> viewModel.playback.collectAsStateWithLifecycle().value
        needsCoarsePlayback -> coarsePlaybackFlow.collectAsStateWithLifecycle(
            initialValue = initialCoarsePlayback
        ).value
        else -> PlaybackState()
    }
    val needsRouteOptions = uiState.showNowPlaying || uiState.trackInfoTarget != null
    val streamRouteOptions = if (needsRouteOptions) {
        viewModel.streamRouteOptions.collectAsStateWithLifecycle().value
    } else {
        emptyList()
    }
    val isProbingStreamRoutes = if (needsRouteOptions) {
        viewModel.isProbingStreamRoutes.collectAsStateWithLifecycle().value
    } else {
        false
    }
    val shareTrack: (TrackItem) -> Unit = { target ->
        val url = trackShareUrl(target.id)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${target.title} — ${target.artist}: $url")
        }
        runCatching {
            appContext.startActivity(Intent.createChooser(intent, strings.share))
        }
    }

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
                onSeek = { targetMs ->
                    viewModel.seekTo(targetMs)
                    if (sesiClient != null && sesiState.isActive && sesiState.isHost &&
                        isShareableVideoId(track.id) && !flags.activePlaybackIsLocal
                    ) {
                        sesiClient.publishPlayback(
                            SesiPlaybackSnapshot(
                                trackId = track.id,
                                title = track.title,
                                artist = track.artist,
                                thumbnailUrl = track.thumbnailUrl,
                                durationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs,
                                isPlaying = playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.BUFFERING,
                                positionMs = targetMs.coerceAtLeast(0L),
                                updatedAtServerMs = System.currentTimeMillis() + sesiState.serverTimeOffsetMs
                            )
                        )
                    }
                },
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
                onSaveQueueToPlaylist = requestSaveCurrentQueue,
                onOpenSession = { onShowSesiSheetChange(true) },
                isSessionActive = sesiState.isActive,
                onRefreshStream = viewModel::refreshCurrentStream,
                onShareTrack = { shareTrack(track) },
                streamRouteOptions = streamRouteOptions,
                isProbingStreamRoutes = isProbingStreamRoutes,
                onLoadStreamRoutes = viewModel::loadStreamRoutes,
                onSelectStreamRoute = viewModel::selectStreamRoute,
                onOpenLogin = { uiState.showYtLoginDialog = true }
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
                    onSelectPreferredAudioDevice = viewModel::setPreferredAudioDevice,
                    onShowTrackInfo = playback.currentTrack?.let { current ->
                        {
                            uiState.showAudioControlsSheet = false
                            uiState.trackInfoTarget = current
                        }
                    }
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
                onSeek = { targetMs ->
                    viewModel.seekTo(targetMs)
                    if (sesiClient != null && sesiState.isActive && sesiState.isHost &&
                        isShareableVideoId(track.id) && !flags.activePlaybackIsLocal
                    ) {
                        sesiClient.publishPlayback(
                            SesiPlaybackSnapshot(
                                trackId = track.id,
                                title = track.title,
                                artist = track.artist,
                                thumbnailUrl = track.thumbnailUrl,
                                durationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs,
                                isPlaying = playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.BUFFERING,
                                positionMs = targetMs.coerceAtLeast(0L),
                                updatedAtServerMs = System.currentTimeMillis() + sesiState.serverTimeOffsetMs
                            )
                        )
                    }
                },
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
            },
            streamSource = if (isCurrent) {
                if (flags.activePlaybackIsLocal || infoTrack.isLocal) "LOCAL"
                else flags.routeHealth.lastSuccessfulClient
            } else null,
            usedProxy = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                flags.routeHealth.lastStreamUsedProxy
            } else null,
            onRefreshStream = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                { viewModel.refreshCurrentStream() }
            } else null,
            streamRouteOptions = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                streamRouteOptions
            } else emptyList(),
            isProbingStreamRoutes = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                isProbingStreamRoutes
            } else false,
            onLoadStreamRoutes = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                viewModel::loadStreamRoutes
            } else null,
            onSelectStreamRoute = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                viewModel::selectStreamRoute
            } else null,
            onOpenLogin = if (isCurrent && !flags.activePlaybackIsLocal && !infoTrack.isLocal) {
                {
                    uiState.trackInfoTarget = null
                    uiState.showYtLoginDialog = true
                }
            } else null,
            onShareTrack = if (!infoTrack.isLocal && isShareableVideoId(infoTrack.id)) {
                { shareTrack(infoTrack) }
            } else null
        )
    }

    // Sesi (Listen Together) Bottom Sheet
    if (showSesiSheet && sesiClient != null) {
        val sesiSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onShowSesiSheetChange(false) },
            sheetState = sesiSheetState,
            sheetMaxWidth = 520.dp,
            containerColor = glassSheetColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
        ) {
            val currentTrack = playback.currentTrack
            val isLocalOnly = currentTrack != null && (!isShareableVideoId(currentTrack.id) || flags.activePlaybackIsLocal)
            SesiSheetContent(
                state = sesiState,
                initialDisplayName = sessionDisplayName,
                isCurrentTrackLocalOnly = isLocalOnly,
                onSaveDisplayName = viewModel::updateSessionDisplayName,
                onStartSession = { name ->
                    viewModel.updateSessionDisplayName(name)
                    val initial = currentTrack?.takeIf { isShareableVideoId(it.id) && !flags.activePlaybackIsLocal }?.let { t ->
                        SesiPlaybackSnapshot(
                            trackId = t.id,
                            title = t.title,
                            artist = t.artist,
                            thumbnailUrl = t.thumbnailUrl,
                            durationMs = if (playback.durationMs > 0L) playback.durationMs else t.durationMs,
                            isPlaying = playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.BUFFERING,
                            positionMs = playback.positionMs.coerceAtLeast(0L),
                            updatedAtServerMs = System.currentTimeMillis() + sesiState.serverTimeOffsetMs
                        )
                    }
                    fileIoScope.launch {
                        sesiClient.createSession(name, initial)
                    }
                },
                onJoinSession = { codeOrLink, name ->
                    viewModel.updateSessionDisplayName(name)
                    fileIoScope.launch {
                        sesiClient.joinSession(codeOrLink, name)
                    }
                },
                onLeaveOrCloseSession = {
                    fileIoScope.launch {
                        sesiClient.leaveOrCloseSession()
                    }
                },
                onDismiss = { onShowSesiSheetChange(false) }
            )
        }
    }

    // Friendly Offline Sheet (never treat lack of internet as an app/streaming bug)
    if (showOfflineSheet) {
        YonsoundGlassDialog(onDismissRequest = onDismissOfflineSheet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.t("Kamu sedang offline", "You're offline"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = strings.t(
                        "Tidak ada koneksi internet. Kamu tetap bisa memutar Musik Lokal, Unduhan Offline, atau lagu yang tersimpan di cache.",
                        "No internet connection. You can still play Local Music, Offline Downloads, or cached tracks."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onDismissOfflineSheet()
                            onOpenOfflineLibrary()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            strings.t("Musik Lokal & Unduhan", "Local Music & Downloads"),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onDismissOfflineSheet()
                            if (playback.currentTrack != null) {
                                viewModel.refreshCurrentStream()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.t("Coba Lagi", "Try Again"))
                    }
                }
            }
        }
    }

    // Playback Diagnostic Dialog (replaces fleeting playback error snackbar)
    diagnosticTarget?.let { info ->
        PlaybackDiagnosticDialog(
            info = info,
            onDismiss = viewModel::dismissPlaybackDiagnostic,
            onRetry = playback.currentTrack?.let {
                {
                    viewModel.dismissPlaybackDiagnostic()
                    viewModel.refreshCurrentStream()
                }
            }
        )
    }

    // Friendly Verification / Account Session Notice Dialog (never auto-redirects to YouTube WebView)
    verificationPrompt?.let { prompt ->
        val isSessionExpired = prompt.isSessionExpired || auth.isSessionExpired
        val isSignedInValid = auth.isSignedIn && !isSessionExpired
        YonsoundGlassDialog(onDismissRequest = viewModel::dismissVerificationPrompt) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            isSessionExpired -> strings.t("Sesi akun berakhir", "Session expired")
                            isSignedInValid -> strings.t("Verifikasi jaringan", "Network verification")
                            else -> strings.t("Perlu verifikasi", "Verification needed")
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = when {
                        isSessionExpired -> strings.t(
                            "Sesi akun berakhir. Masuk ulang untuk memperbarui, atau atur proxy.",
                            "Your account session expired. Sign in again to refresh it, or configure a proxy."
                        )
                        isSignedInValid -> strings.t(
                            "Akunmu sudah terhubung, tetapi jaringan saat ini masih diminta verifikasi. Coba atur proxy atau masuk ulang akun.",
                            "Your account is already signed in, but this network still requires verification. Try configuring a proxy or signing in again."
                        )
                        else -> strings.t(
                            "Jalur anonim sedang diminta verifikasi. Kamu bisa masuk akun atau atur proxy untuk melanjutkan.",
                            "The anonymous route requires verification. You can sign in or configure a proxy to continue."
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isSignedInValid) {
                        Button(
                            onClick = {
                                viewModel.dismissVerificationPrompt()
                                onOpenProxySettings()
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = strings.t("Atur Proxy", "Proxy"),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.dismissVerificationPrompt()
                                    uiState.showYtLoginDialog = true
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = strings.t("Masuk Ulang", "Re-sign In"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = viewModel::dismissVerificationPrompt,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = strings.t("Nanti", "Later"),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                viewModel.dismissVerificationPrompt()
                                uiState.showYtLoginDialog = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isSessionExpired) {
                                    strings.t("Masuk Ulang", "Re-sign In")
                                } else {
                                    strings.t("Masuk Akun", "Sign In")
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.dismissVerificationPrompt()
                                    onOpenProxySettings()
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = strings.t("Atur Proxy", "Proxy"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = viewModel::dismissVerificationPrompt,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = strings.t("Nanti", "Later"),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Deep-link Shared Playlist Preview Dialog (/p/<id>)
    sharedPlaylistDeepLinkId?.let { sharedId ->
        var loading by remember(sharedId) { mutableStateOf(true) }
        var previewTitle by remember(sharedId) { mutableStateOf("Playlist YonSound") }
        var previewTracks by remember(sharedId) { mutableStateOf<List<TrackItem>>(emptyList()) }

        LaunchedEffect(sharedId) {
            loading = true
            val encodedId = Uri.encode(sharedId)
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL("$YONSOUND_WEB_BASE/api/share/playlist?id=$encodedId").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6_000
                        readTimeout = 8_000
                    }
                    try {
                        if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                        val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                        val arr = root.optJSONArray("tracks") ?: return@runCatching null
                        val items = buildList {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                                add(
                                    TrackItem(
                                        id = id,
                                        title = obj.optString("title").ifBlank { "Lagu" },
                                        artist = obj.optString("artist"),
                                        durationMs = obj.optLong("durationMs", 0L),
                                        thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.startsWith("https://") }
                                    )
                                )
                            }
                        }
                        root.optString("title").ifBlank { "Playlist YonSound" } to items
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
            }
            if (fetched != null && fetched.second.isNotEmpty()) {
                previewTitle = fetched.first
                previewTracks = fetched.second
            }
            loading = false
        }

        YonsoundGlassDialog(onDismissRequest = onDismissSharedPlaylistPreview) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = previewTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                if (loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            strings.t("Memuat pratinjau playlist…", "Loading playlist preview…"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else if (previewTracks.isNotEmpty()) {
                    Text(
                        text = strings.songCount(previewTracks.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.playPlaylist(previewTracks, startIndex = 0, playlistTitle = previewTitle, contextType = PlaybackContextType.PLAYLIST)
                                onDismissSharedPlaylistPreview()
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(strings.t("Putar", "Play")) }
                        FilledTonalButton(
                            onClick = {
                                viewModel.saveTracksAsPlaylist(previewTitle, previewTracks)
                                onDismissSharedPlaylistPreview()
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(strings.t("Simpan", "Save")) }
                    }
                } else {
                    Text(
                        text = strings.t(
                            "Playlist ini dapat langsung diimpor ke Koleksi YonSound kamu.",
                            "This playlist can be imported directly into your YonSound Library."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = onDismissSharedPlaylistPreview,
                            modifier = Modifier.weight(1f)
                        ) { Text(strings.cancel) }
                        Button(
                            onClick = {
                                viewModel.importPublicPlaylist(sharedId)
                                onDismissSharedPlaylistPreview()
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(strings.t("Impor ke Koleksi", "Add to Library")) }
                    }
                }
            }
        }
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
            onExtendMinutes = { addMins ->
                viewModel.extendSleepTimer(addMins)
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

    // Play-Protect-Safe Opt-In Verification Consent Dialog & Hardened Visible WebView Modal
    verificationConsentRequest?.let { req ->
        VerificationConsentDialog(
            request = req,
            onAccept = viewModel::acceptVerificationConsent,
            onDismiss = viewModel::dismissVerificationConsent
        )
    }
    if (showVerificationWebView) {
        VerificationWebViewModal(
            onCompleted = { visitorData ->
                viewModel.completeVerificationConsent(visitorData)
            },
            onDismiss = viewModel::dismissVerificationConsent
        )
    }

    // Confirmation Dialog when opening a .yonsound backup directly from a file manager
    pendingBackupConfirmation?.let { preview ->
        val dateText = remember(preview.envelope.exportedAtEpochMs) {
            if (preview.envelope.exportedAtEpochMs > 0L) {
                java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(preview.envelope.exportedAtEpochMs))
            } else null
        }
        val versionLabel = preview.envelope.appVersion.takeIf { it.isNotBlank() }?.let { "v$it" }
        YonsoundGlassDialog(onDismissRequest = onDismissBackupRestore) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.RestoreImport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.t("Pulihkan cadangan YonSound?", "Restore YonSound backup?"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val metaLine = listOfNotNull(versionLabel, dateText).joinToString(" · ")
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.t(
                                "• ${preview.playlistCount} playlist · ${preview.likedTrackCount} lagu disukai",
                                "• ${preview.playlistCount} playlists · ${preview.likedTrackCount} liked songs"
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (preview.folderCount > 0) {
                            Text(
                                text = strings.t(
                                    "• ${preview.folderCount} folder pustaka",
                                    "• ${preview.folderCount} library folders"
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (preview.historyCount > 0) {
                            Text(
                                text = strings.t(
                                    "• ${preview.historyCount} riwayat putar (Rewind)",
                                    "• ${preview.historyCount} listening history entries"
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (preview.hasPreferences) {
                            Text(
                                text = strings.t(
                                    "• Termasuk preferensi tampilan & audio",
                                    "• Includes appearance & audio preferences"
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Text(
                    text = strings.t(
                        "Pustaka dan preferensi dari file cadangan ini akan dipulihkan ke YonSound.",
                        "Library items and preferences from this backup file will be restored into YonSound."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = onDismissBackupRestore,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.cancel, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = { onConfirmBackupRestore(preview) },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.t("Pulihkan", "Restore"), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (uiState.showSplash) {
        YonsoundSplashOverlay(
            isDark = isDark,
            style = splashStyle,
            isPreview = false,
            onFinished = { uiState.showSplash = false }
        )
    } else if (previewSplashStyle != null) {
        YonsoundSplashOverlay(
            isDark = isDark,
            style = previewSplashStyle,
            isPreview = true,
            onFinished = onClearPreviewSplash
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
