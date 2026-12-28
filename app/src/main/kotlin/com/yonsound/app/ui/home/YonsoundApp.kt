/**
 * Top-level UI shell composable for YonSound mobile & tablet layouts.
 *
 * Role: Collects reactive state from [PlayerViewModel], wires [CompositionLocalProvider]
 * (`LocalYonsoundMetrics`, `LocalPlaylistAddMode`, `LocalOfflineDownloads`), document file launchers,
 * snackbar error/auth prompts, and composes [YonsoundNavigationRail], [YonsoundBottomDockBar],
 * [AppRouteContentHost], and [YonsoundAppOverlays].
 */
package com.yonsound.app.ui.home

import com.yonsound.app.MainActivity
import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.yonsound.app.BuildConfig
import com.yonsound.app.backup.YonsoundBackupPreview
import com.yonsound.app.backup.buildBackupPreview
import com.yonsound.app.backup.decodeBackupBytes
import com.yonsound.app.backup.encodeBackupBytes
import com.yonsound.app.session.SesiClient
import com.yonsound.app.session.SesiPlaybackSnapshot
import com.yonsound.app.session.isShareableVideoId
import com.yonsound.app.share.YonsoundDeepLink
import com.yonsound.app.share.resolveSharedTrackMetadata
import com.yonsound.app.state.SearchTab
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.player.PlayerStyle
import com.yonsound.app.ui.player.loadPlayerStyle
import com.yonsound.app.ui.player.savePlayerStyle
import com.yonsound.app.ui.theme.SplashStyle
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.loadSplashStyle
import com.yonsound.app.ui.theme.saveSplashStyle
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.TrackItem
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yonsound.app.state.PlayerViewModel
import com.yonsound.app.ui.components.LocalOfflineDownloads
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.OfflineDownloadContext
import com.yonsound.app.ui.components.PlaylistAddModeContext
import com.yonsound.app.ui.components.checkMediaNotificationStatus
import com.yonsound.app.ui.components.hasRequestedMediaNotificationPermission
import com.yonsound.app.ui.components.hasShownMediaNotificationReminder
import com.yonsound.app.ui.components.markMediaNotificationPermissionRequested
import com.yonsound.app.ui.components.markMediaNotificationReminderShown
import com.yonsound.app.ui.components.openMediaNotificationSettings
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.settings.SupportDeveloperDialog
import com.yonsound.app.ui.settings.SupportPromptPolicy
import com.yonsound.app.ui.settings.PLAYLIST_IMPORT_MIME_TYPES
import com.yonsound.app.ui.settings.readBytesFromUri
import com.yonsound.app.ui.settings.readTextFromUri
import com.yonsound.app.ui.settings.rememberPlaylistFileImportLauncher
import com.yonsound.app.ui.settings.writeBytesToUri
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.mistCanvasBackground
import com.yonsound.app.ui.theme.rememberYonsoundMetrics
import com.yonsound.app.ui.theme.yonsoundBackdropBlur
import com.yonsound.engine.api.RewindPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun YonsoundApp(
    viewModel: PlayerViewModel,
    isDark: Boolean,
    showSplashOnStart: Boolean,
    pendingDeepLink: YonsoundDeepLink? = null,
    onConsumeDeepLink: () -> Unit = {},
    pendingBackupUri: Uri? = null,
    onConsumeBackupUri: () -> Unit = {},
    pendingShortcutAction: String? = null,
    onConsumeShortcutAction: () -> Unit = {},
    checkingUpdate: Boolean = false,
    onCheckForUpdates: () -> Unit = {}
) {
    // Coarse track/playback signals at root: prevents per-second positionMs ticks from recomposing the whole app tree.
    val activeTrackId by remember(viewModel) {
        viewModel.playback.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val isPlaybackActive by remember(viewModel) {
        viewModel.playback.map { pb ->
            pb.currentTrack != null && (pb.status == PlaybackStatus.PLAYING || pb.status == PlaybackStatus.BUFFERING)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val flags by viewModel.flags.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val fontPreference by viewModel.fontPreference.collectAsStateWithLifecycle()
    val aodEnabled by viewModel.aodEnabled.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val strings = LocalYonsoundStrings.current
    val listeningHistory by viewModel.listeningHistory.collectAsStateWithLifecycle()
    val rewindWeekSummary = remember(listeningHistory) {
        viewModel.getRewindSummary(RewindPeriod.THIS_WEEK)
    }
    val rewindMonthSummary = remember(listeningHistory) {
        viewModel.getRewindSummary(RewindPeriod.THIS_MONTH)
    }
    val localAudio by viewModel.localAudio.collectAsStateWithLifecycle()
    val syncingPlaylistIds by viewModel.syncingPlaylistIds.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val artistCatalog by viewModel.artistCatalog.collectAsStateWithLifecycle()
    val albumCatalog by viewModel.albumCatalog.collectAsStateWithLifecycle()

    val exploreListState = rememberLazyListState()
    val libraryListState = rememberLazyListState()
    // The two lists coexist during the discovery/results transition. Keep scroll per filter
    // for the current query only, even while a detail page is covering Search.
    val discoverListState = rememberLazyListState()
    val searchLists = remember { List(SearchTab.entries.size) { LazyListState() } }

    val homeRecs by viewModel.homeRecs.collectAsStateWithLifecycle()
    val homeLoading by viewModel.homeLoading.collectAsStateWithLifecycle()
    val discoverFeed by viewModel.discoverFeed.collectAsStateWithLifecycle()
    val discoverLoading by viewModel.discoverLoading.collectAsStateWithLifecycle()
    val loadedCharts by viewModel.loadedCharts.collectAsStateWithLifecycle()
    val loadingChartId by viewModel.loadingChartId.collectAsStateWithLifecycle()
    val offlineDownloads by viewModel.offlineDownloads.collectAsStateWithLifecycle()
    val activeAddToPlaylistId by viewModel.activeAddToPlaylistId.collectAsStateWithLifecycle()
    val sessionDisplayName by viewModel.sessionDisplayName.collectAsStateWithLifecycle()
    val diagnosticTarget by viewModel.diagnosticDialogTarget.collectAsStateWithLifecycle()
    val showOfflineSheet by viewModel.showOfflineSheet.collectAsStateWithLifecycle()
    val verificationPrompt by viewModel.verificationPrompt.collectAsStateWithLifecycle()
    val verificationConsentRequest by viewModel.verificationConsentRequest.collectAsStateWithLifecycle()
    val showVerificationWebView by viewModel.showVerificationWebView.collectAsStateWithLifecycle()
    var pendingBackupConfirmation by remember { mutableStateOf<YonsoundBackupPreview?>(null) }
    var supportPromptEligible by remember { mutableStateOf(false) }
    var showSupportPromptDialog by remember { mutableStateOf(false) }

    val appContext = LocalContext.current
    var splashStyle by remember { mutableStateOf(loadSplashStyle(appContext)) }
    var playerStyle by remember { mutableStateOf(loadPlayerStyle(appContext)) }
    var previewSplashStyle by remember { mutableStateOf<SplashStyle?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val uiState = rememberYonsoundUiState(showSplashOnStart = showSplashOnStart, viewModel = viewModel)

    LaunchedEffect(appContext) {
        supportPromptEligible = SupportPromptPolicy.recordAppLaunchAndCheckEligibility(appContext)
    }

    LaunchedEffect(
        supportPromptEligible,
        uiState.showSplash,
        uiState.showNowPlaying,
        uiState.showSettingsPage,
        uiState.showSupportScreen,
        uiState.currentTab,
        flags.isOffline,
        diagnosticTarget,
        showOfflineSheet,
        verificationPrompt,
        verificationConsentRequest,
        pendingBackupConfirmation
    ) {
        if (!supportPromptEligible || showSupportPromptDialog) return@LaunchedEffect
        val blockedContext = uiState.showSplash ||
            uiState.showNowPlaying ||
            uiState.showSettingsPage ||
            uiState.showSupportScreen ||
            uiState.currentTab == YonsoundTab.SEARCH ||
            flags.isOffline ||
            diagnosticTarget != null ||
            showOfflineSheet ||
            verificationPrompt != null ||
            verificationConsentRequest != null ||
            pendingBackupConfirmation != null
        if (blockedContext) return@LaunchedEffect
        kotlinx.coroutines.delay(2_200L)
        if (!uiState.showSplash && !uiState.showNowPlaying && !flags.isOffline) {
            SupportPromptPolicy.markPromptShown(appContext)
            supportPromptEligible = false
            showSupportPromptDialog = true
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            val needsAuth = msg.contains("verifikasi", ignoreCase = true) ||
                msg.contains("verification", ignoreCase = true)
            val result = snackbar.showSnackbar(
                message = msg,
                actionLabel = if (needsAuth && !auth.isSignedIn) strings.signIn else null,
                duration = if (needsAuth) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && needsAuth) {
                uiState.showYtLoginDialog = true
            }
        }
    }

    val fileIoScope = rememberCoroutineScope()
    val currentStrings by rememberUpdatedState(strings)

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && !hasShownMediaNotificationReminder(appContext)) {
            markMediaNotificationReminderShown(appContext)
            fileIoScope.launch {
                val res = snackbar.showSnackbar(
                    message = currentStrings.t(
                        "Aktifkan notifikasi agar kontrol media muncul di panel notifikasi & layar kunci.",
                        "Enable notifications for lock screen & shade media controls."
                    ),
                    actionLabel = currentStrings.t("Aktifkan", "Enable"),
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) {
                    openMediaNotificationSettings(appContext)
                }
            }
        }
    }

    LaunchedEffect(uiState.showSplash, isPlaybackActive) {
        if (uiState.showSplash || !isPlaybackActive) return@LaunchedEffect
        val status = checkMediaNotificationStatus(appContext)
        if (!status.isBlocked) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            status.needsRuntimePermission &&
            !hasRequestedMediaNotificationPermission(appContext)
        ) {
            markMediaNotificationPermissionRequested(appContext)
            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!hasShownMediaNotificationReminder(appContext)) {
            markMediaNotificationReminderShown(appContext)
            val res = snackbar.showSnackbar(
                message = currentStrings.t(
                    "Notifikasi media nonaktif. Aktifkan untuk kontrol di layar kunci & Control Center.",
                    "Media notifications are off. Enable them for lock screen controls."
                ),
                actionLabel = currentStrings.t("Pengaturan", "Settings"),
                duration = SnackbarDuration.Long
            )
            if (res == SnackbarResult.ActionPerformed) {
                openMediaNotificationSettings(appContext)
            }
        }
    }

    val sesiClient = remember(appContext) { SesiClient(appContext, fileIoScope) }
    val sesiState by sesiClient.state.collectAsStateWithLifecycle()
    var showSesiSheet by remember { mutableStateOf(false) }
    var openSettingsAdvanced by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.showSettingsPage) {
        if (!uiState.showSettingsPage) openSettingsAdvanced = false
    }
    var sharedPlaylistDeepLinkId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(sesiClient) {
        onDispose { sesiClient.release() }
    }

    SesiPlaybackSyncEffect(
        viewModel = viewModel,
        sesiClient = sesiClient,
        sesiState = sesiState,
        activePlaybackIsLocal = flags.activePlaybackIsLocal,
        currentStrings = currentStrings
    )

    val latestSessionDisplayName by rememberUpdatedState(sessionDisplayName)

    LaunchedEffect(pendingShortcutAction) {
        val action = pendingShortcutAction ?: return@LaunchedEffect
        onConsumeShortcutAction()
        when (action) {
            MainActivity.ACTION_SHORTCUT_SEARCH -> {
                uiState.showNowPlaying = false
                uiState.selectTab(YonsoundTab.SEARCH)
            }
            MainActivity.ACTION_SHORTCUT_LIKED -> {
                uiState.showNowPlaying = false
                uiState.selectTab(YonsoundTab.LIBRARY)
                uiState.openedPlaylistId = LIKED_PLAYLIST_ID
            }
            MainActivity.ACTION_SHORTCUT_SHUFFLE -> {
                val pool = when {
                    library.likedTracks.isNotEmpty() -> library.likedTracks
                    library.recentTracks.isNotEmpty() -> library.recentTracks
                    localAudio.enabled && localAudio.tracks.isNotEmpty() -> localAudio.tracks
                    else -> emptyList()
                }
                if (pool.isNotEmpty()) {
                    val shuffled = pool.shuffled()
                    viewModel.playPlaylist(
                        queue = shuffled,
                        startIndex = 0,
                        shuffle = true,
                        playlistTitle = currentStrings.t("Putar Acak", "Shuffle Play")
                    )
                    uiState.showNowPlaying = true
                } else {
                    uiState.selectTab(YonsoundTab.SEARCH)
                }
            }
        }
    }

    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        onConsumeDeepLink()
        when (link) {
            is YonsoundDeepLink.JoinSession -> {
                showSesiSheet = true
                // Launch in fileIoScope so clearing pendingDeepLink does NOT cancel the join request!
                fileIoScope.launch {
                    sesiClient.joinSession(link.code, latestSessionDisplayName).onFailure { err ->
                        viewModel.emitMessage(
                            err.message ?: currentStrings.t("Gagal bergabung ke sesi.", "Failed to join session.")
                        )
                    }
                }
            }
            is YonsoundDeepLink.Playlist -> {
                sharedPlaylistDeepLinkId = link.id
            }
            is YonsoundDeepLink.Track -> {
                val pb = viewModel.playback.value
                val localMatch = pb.currentTrack?.takeIf { it.id == link.id }
                    ?: pb.queue.firstOrNull { it.id == link.id }
                    ?: library.recentTracks.firstOrNull { it.id == link.id }
                    ?: library.likedTracks.firstOrNull { it.id == link.id }
                    ?: library.playlists.asSequence().flatMap { it.tracks.asSequence() }
                        .firstOrNull { it.id == link.id }
                    ?: homeRecs.forYouTracks.firstOrNull { it.id == link.id }
                    ?: homeRecs.mixes.asSequence().flatMap { it.tracks.asSequence() }
                        .firstOrNull { it.id == link.id }
                    ?: discoverFeed.hotSongs.firstOrNull { it.id == link.id }
                if (localMatch != null) {
                    viewModel.play(localMatch, listOf(localMatch), PlaybackContextType.SEARCH, localMatch.title)
                    uiState.showNowPlaying = true
                } else {
                    // Launch in fileIoScope so clearing pendingDeepLink does not cancel metadata resolution.
                    fileIoScope.launch {
                        val resolved = viewModel.resolveSharedTrack(link.id)
                            ?: resolveSharedTrackMetadata(link.id)
                            ?: TrackItem(
                                id = link.id,
                                title = "YonSound",
                                artist = "",
                                durationMs = 0L,
                                thumbnailUrl = "https://i.ytimg.com/vi/${link.id}/hqdefault.jpg"
                            )
                        viewModel.play(resolved, listOf(resolved), PlaybackContextType.SEARCH, resolved.title)
                        uiState.showNowPlaying = true
                    }
                }
            }
            is YonsoundDeepLink.Album -> {
                viewModel.openAlbum(AlbumItem(id = link.id, title = "Album", artist = ""))
            }
            is YonsoundDeepLink.Artist -> {
                viewModel.openArtist(ArtistItem(id = link.id, name = "Artis"))
            }
        }
    }

    val importPlaylistFileLauncher = rememberPlaylistFileImportLauncher { uri, displayName, extension ->
        fileIoScope.launch {
            val textResult = withContext(Dispatchers.IO) { readTextFromUri(appContext, uri) }
            textResult.fold(
                onSuccess = { content -> viewModel.importPlaylistFromText(displayName, content, extension) },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membaca file playlist.") }
            )
        }
    }

    val applyRestoredBackup: (YonsoundBackupPreview) -> Unit = { preview ->
        val env = preview.envelope
        // Apply preferences ONLY after library restore succeeds so a corrupt backup never mutates settings.
        viewModel.restoreFullBackup(
            libraryJson = env.libraryJson,
            historyEvents = preview.historyEvents,
            onLibraryRestored = {
                var prefsApplied = 0
                env.preferencesJson?.let { prefsRaw ->
                    runCatching {
                        val p = JSONObject(prefsRaw)
                        p.optString("themeMode").takeIf { it.isNotBlank() }?.let {
                            runCatching { viewModel.setThemeMode(ThemeMode.valueOf(it)); prefsApplied++ }
                        }
                        p.optString("fontPreference").takeIf { it.isNotBlank() }?.let {
                            runCatching { viewModel.setFontPreference(FontPreference.valueOf(it)); prefsApplied++ }
                        }
                        p.optString("appLanguage").takeIf { it.isNotBlank() }?.let {
                            viewModel.setAppLanguage(AppLanguage.fromStorageKey(it)); prefsApplied++
                        }
                        if (p.has("aodEnabled")) {
                            viewModel.setAodEnabled(p.optBoolean("aodEnabled")); prefsApplied++
                        }
                        p.optString("splashStyle").takeIf { it.isNotBlank() }?.let {
                            val restored = SplashStyle.fromStorageKey(it)
                            splashStyle = restored
                            saveSplashStyle(appContext, restored)
                            prefsApplied++
                        }
                        p.optString("sessionDisplayName").takeIf { it.isNotBlank() }?.let {
                            viewModel.updateSessionDisplayName(it); prefsApplied++
                        }
                        p.optString("preferredQuality").takeIf { it.isNotBlank() }?.let {
                            runCatching { viewModel.setAudioQuality(AudioQuality.valueOf(it)); prefsApplied++ }
                        }
                        if (p.has("normalizeAudio")) {
                            viewModel.setNormalizeAudio(p.optBoolean("normalizeAudio")); prefsApplied++
                        }
                        if (p.has("skipSilence")) {
                            viewModel.setSkipSilence(p.optBoolean("skipSilence")); prefsApplied++
                        }
                        if (p.has("crossfadeSeconds")) {
                            viewModel.setCrossfadeSeconds(p.optInt("crossfadeSeconds", 0)); prefsApplied++
                        }
                        if (p.has("autoplayEnabled")) {
                            viewModel.setAutoplayEnabled(p.optBoolean("autoplayEnabled")); prefsApplied++
                        }
                        if (p.has("playbackSpeed")) {
                            viewModel.setPlaybackSpeed(p.optDouble("playbackSpeed", 1.0).toFloat()); prefsApplied++
                        }
                        p.optString("eqPreset").takeIf { it.isNotBlank() }?.let {
                            runCatching { viewModel.setEqPreset(EqPreset.valueOf(it)); prefsApplied++ }
                        }
                    }
                }
                if (prefsApplied > 0) {
                    currentStrings.t("$prefsApplied pengaturan", "$prefsApplied settings")
                } else null
            }
        )
    }

    LaunchedEffect(pendingBackupUri) {
        val uri = pendingBackupUri ?: return@LaunchedEffect
        onConsumeBackupUri()
        fileIoScope.launch {
            val readRes = withContext(Dispatchers.IO) { readBytesFromUri(appContext, uri) }
            readRes.fold(
                onSuccess = { bytes ->
                    val decoded = withContext(Dispatchers.Default) {
                        decodeBackupBytes(bytes).map(::buildBackupPreview)
                    }
                    decoded.fold(
                        onSuccess = { preview ->
                            pendingBackupConfirmation = preview
                        },
                        onFailure = { err ->
                            viewModel.emitMessage(
                                err.message ?: currentStrings.t(
                                    "File cadangan tidak valid.",
                                    "Invalid backup file."
                                )
                            )
                        }
                    )
                },
                onFailure = { err ->
                    viewModel.emitMessage(
                        err.message ?: currentStrings.t(
                            "Gagal membaca file cadangan.",
                            "Failed to read backup file."
                        )
                    )
                }
            )
        }
    }

    val handleExportBackupToUri: (Uri) -> Unit = { uri ->
        fileIoScope.launch {
            val jsonResult = viewModel.exportLibraryBackupJson()
            jsonResult.fold(
                onSuccess = { libraryJson ->
                    val prefsObj = JSONObject().apply {
                        put("themeMode", themeMode.name)
                        put("fontPreference", fontPreference.name)
                        put("appLanguage", appLanguage.storageKey)
                        put("aodEnabled", aodEnabled)
                        put("splashStyle", splashStyle.name)
                        put("sessionDisplayName", sessionDisplayName)
                        put("preferredQuality", flags.preferredQuality.name)
                        put("normalizeAudio", flags.normalizeAudio)
                        put("skipSilence", flags.skipSilence)
                        put("crossfadeSeconds", flags.crossfadeSeconds)
                        put("autoplayEnabled", flags.autoplayEnabled)
                        put("playbackSpeed", flags.playbackSpeed.toDouble())
                        put("eqPreset", flags.eqPreset.name)
                    }
                    val encodedBytes = withContext(Dispatchers.Default) {
                        encodeBackupBytes(
                            appVersion = BuildConfig.VERSION_NAME,
                            libraryJson = libraryJson,
                            history = viewModel.getListeningHistorySnapshot(),
                            preferences = prefsObj
                        )
                    }
                    val writeRes = withContext(Dispatchers.IO) { writeBytesToUri(appContext, uri, encodedBytes) }
                    writeRes.fold(
                        onSuccess = {
                            viewModel.emitMessage(
                                strings.t(
                                    "Cadangan lengkap .yonsound berhasil disimpan.",
                                    "Full .yonsound backup saved."
                                )
                            )
                        },
                        onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal menyimpan file cadangan.") }
                    )
                },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membuat cadangan pustaka.") }
            )
        }
    }

    val handleRestoreBackupFromUri: (Uri) -> Unit = { uri ->
        fileIoScope.launch {
            val readRes = withContext(Dispatchers.IO) { readBytesFromUri(appContext, uri) }
            readRes.fold(
                onSuccess = { bytes ->
                    val decoded = withContext(Dispatchers.Default) {
                        decodeBackupBytes(bytes).map(::buildBackupPreview)
                    }
                    decoded.fold(
                        onSuccess = { preview -> applyRestoredBackup(preview) },
                        onFailure = { err ->
                            viewModel.emitMessage(err.message ?: currentStrings.t("File cadangan tidak valid.", "Invalid backup file."))
                        }
                    )
                },
                onFailure = { err -> viewModel.emitMessage(err.message ?: "Gagal membaca file cadangan.") }
            )
        }
    }

    val libraryExportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) handleExportBackupToUri(uri)
    }

    val libraryRestoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) handleRestoreBackupFromUri(uri)
    }

    val likedIds = remember(library.likedTracks) { library.likedTracks.map { it.id }.toSet() }
    val isArtistOpen = artistCatalog != null
    val isAlbumOpen = albumCatalog != null

    YonsoundNavigationBackHandler(
        uiState = uiState,
        hasCurrentTrack = activeTrackId != null,
        isArtistOpen = isArtistOpen,
        isAlbumOpen = isAlbumOpen,
        viewModel = viewModel
    )

    val hasModalBlurOverlay = uiState.hasModalBlurOverlay(hasCurrentTrack = activeTrackId != null)

    val activeAddPlaylist = remember(activeAddToPlaylistId, library.playlists) {
        activeAddToPlaylistId?.let { targetId ->
            library.playlists.firstOrNull { it.id == targetId }
        }
    }
    LaunchedEffect(activeAddToPlaylistId, activeAddPlaylist) {
        if (activeAddToPlaylistId != null && activeAddPlaylist == null) {
            viewModel.finishPlaylistAddMode()
        }
    }
    val addModeContext = remember(activeAddPlaylist) {
        if (activeAddPlaylist == null) {
            PlaylistAddModeContext()
        } else {
            PlaylistAddModeContext(
                activePlaylistId = activeAddPlaylist.id,
                activePlaylistName = activeAddPlaylist.title,
                activeTrackIds = activeAddPlaylist.tracks.mapTo(HashSet()) { it.id },
                activeTracks = activeAddPlaylist.tracks,
                trackCount = activeAddPlaylist.tracks.size,
                onToggleTrack = viewModel::toggleTrackInActivePlaylist,
                onDone = {
                    val targetId = viewModel.finishPlaylistAddMode()
                    viewModel.closeAlbum()
                    viewModel.closeArtist()
                    uiState.showSupportScreen = false
                    uiState.showSettingsPage = false
                    uiState.openedMixId = null
                    uiState.openedChartId = null
                    uiState.openedFolderId = null
                    uiState.selectedLibraryCategory = null
                    if (targetId != null) {
                        uiState.currentTab = YonsoundTab.LIBRARY
                        uiState.openedPlaylistId = targetId
                    }
                }
            )
        }
    }
    var addCardExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(addModeContext.isActive) {
        if (!addModeContext.isActive) addCardExpanded = false
    }

    // Transient Offline indicator pill: appears briefly (~3s) when connectivity drops, never sticks permanently
    var showOfflinePill by remember { mutableStateOf(false) }
    LaunchedEffect(flags.isOffline, uiState.showSplash) {
        if (flags.isOffline && !uiState.showSplash) {
            showOfflinePill = true
            kotlinx.coroutines.delay(3_200L)
            showOfflinePill = false
        } else {
            showOfflinePill = false
        }
    }
    val offlineDownloadContext = remember(offlineDownloads) {
        OfflineDownloadContext(
            entriesByTrackId = offlineDownloads.entries.associateBy { it.track.id },
            onDownloadTrack = viewModel::downloadTrack,
            onCancelDownload = viewModel::cancelDownload,
            onDeleteDownload = viewModel::deleteDownload
        )
    }

    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.64f).dp.coerceIn(320.dp, 620.dp)

    BoxWithConstraints(Modifier.fillMaxSize().mistCanvasBackground(isDark = isDark)) {
        val layout = remember(maxWidth, maxHeight) { YonsoundLayoutSpec(maxWidth, maxHeight) }
        val metrics = rememberYonsoundMetrics(layout)
        val sideNavigation = layout.useNavigationRail
        val hasTrack = activeTrackId != null
        val dockState = rememberDockCollapseState(
            hasTrack = hasTrack,
            sideNavigation = sideNavigation,
            uiState = uiState,
            artistCatalog = artistCatalog,
            albumCatalog = albumCatalog
        )
        val selectTab: (YonsoundTab) -> Unit = { tab ->
            // A second tap at the root scrolls up. Returning from details preserves the old position.
            if (tab == uiState.currentTab && !uiState.activeRoute(artistCatalog, albumCatalog).isDetail) {
                when (tab) {
                    YonsoundTab.HOME -> exploreListState.requestScrollToItem(0)
                    YonsoundTab.SEARCH -> {
                        val list = if (viewModel.query.value.isBlank()) {
                            discoverListState
                        } else {
                            searchLists[viewModel.searchTab.value.ordinal]
                        }
                        list.requestScrollToItem(0)
                    }
                    YonsoundTab.LIBRARY -> libraryListState.requestScrollToItem(0)
                }
            }
            uiState.selectTab(tab)
        }
        val openRewindStory: () -> Unit = {
            uiState.selectedRewindPeriod = when {
                !rewindMonthSummary.isEmpty -> RewindPeriod.THIS_MONTH
                !rewindWeekSummary.isEmpty -> RewindPeriod.THIS_WEEK
                else -> RewindPeriod.ALL_TIME
            }
            uiState.showRewind = true
        }

        CompositionLocalProvider(
            LocalYonsoundMetrics provides metrics,
            LocalPlaylistAddMode provides addModeContext,
            LocalOfflineDownloads provides offlineDownloadContext
        ) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = layout.contentMaxWidth)
                    .fillMaxSize()
                    .yonsoundBackdropBlur(enabled = hasModalBlurOverlay, radiusDp = 16.dp)
            ) {
                if (sideNavigation) {
                    YonsoundNavigationRail(
                        currentTab = uiState.currentTab,
                        showSettingsPage = uiState.showSettingsPage,
                        isSessionActive = sesiState.isActive,
                        onSelectTab = selectTab,
                        onOpenSession = { showSesiSheet = true },
                        onSelectSettings = {
                            openSettingsAdvanced = false
                            uiState.selectTab(YonsoundTab.HOME)
                            uiState.showSettingsPage = true
                        }
                    )
                }

                Scaffold(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .nestedScroll(dockState.nestedScrollConnection),
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = {
                        SnackbarHost(snackbar) { data ->
                            Snackbar(
                                snackbarData = data,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                actionColor = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(16.dp)
                            )
                        }
                    },
                    bottomBar = {
                        YonsoundBottomDockBar(
                            playbackFlow = viewModel.playback,
                            isResolvingStream = flags.isResolvingStream,
                            hasTrack = hasTrack,
                            isCurrentTrackLiked = activeTrackId in likedIds,
                            sideNavigation = sideNavigation,
                            currentTab = uiState.currentTab,
                            dockState = dockState,
                            addModeContext = addModeContext,
                            addCardExpanded = addCardExpanded,
                            onToggleAddCardExpanded = { addCardExpanded = !addCardExpanded },
                            onSelectTab = selectTab,
                            onOpenPlayer = { uiState.showNowPlaying = true },
                            onToggleLike = viewModel::toggleLike,
                            onPrevious = viewModel::skipPrevious,
                            onTogglePlay = viewModel::togglePlayPause,
                            onNext = viewModel::skipNext
                        )
                    }
                ) { innerPadding ->
                    Box(Modifier.fillMaxSize()) {
                        AppRouteContentHost(
                            innerPadding = innerPadding,
                            activeRoute = uiState.activeRoute(artistCatalog, albumCatalog),
                            layout = layout,
                            uiState = uiState,
                            viewModel = viewModel,
                            activeTrackId = activeTrackId,
                            flags = flags,
                            library = library,
                            auth = auth,
                            likedIds = likedIds,
                            listeningHistory = listeningHistory,
                            exploreListState = exploreListState,
                            libraryListState = libraryListState,
                            searchLists = searchLists,
                            discoverListState = discoverListState,
                            localAudio = localAudio,
                            syncingPlaylistIds = syncingPlaylistIds,
                            backupBusy = backupBusy,
                            artistCatalog = artistCatalog,
                            albumCatalog = albumCatalog,
                            homeRecs = homeRecs,
                            homeLoading = homeLoading,
                            discoverFeed = discoverFeed,
                            discoverLoading = discoverLoading,
                            loadedCharts = loadedCharts,
                            loadingChartId = loadingChartId,
                            themeMode = themeMode,
                            fontPreference = fontPreference,
                            aodEnabled = aodEnabled,
                            appLanguage = appLanguage,
                            splashStyle = splashStyle,
                            onSplashStyleChange = { selected ->
                                splashStyle = selected
                                saveSplashStyle(appContext, selected)
                            },
                            playerStyle = playerStyle,
                            onPlayerStyleChange = { selected ->
                                playerStyle = selected
                                savePlayerStyle(appContext, selected)
                            },
                            onPreviewSplash = { style -> previewSplashStyle = style },
                            offlineDownloads = offlineDownloads,
                            openRewindStory = openRewindStory,
                            onLaunchImportPlaylistFile = {
                                importPlaylistFileLauncher.launch(PLAYLIST_IMPORT_MIME_TYPES)
                            },
                            onLaunchExportBackup = {
                                val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                                libraryExportBackupLauncher.launch("yonsound-backup-$stamp.yonsound")
                            },
                            onLaunchRestoreBackup = {
                                libraryRestoreBackupLauncher.launch(
                                    arrayOf("application/octet-stream", "application/json", "*/*")
                                )
                            },
                            onExportBackupToUri = handleExportBackupToUri,
                            onRestoreBackupFromUri = handleRestoreBackupFromUri,
                            sessionDisplayName = sessionDisplayName,
                            onUpdateSessionDisplayName = viewModel::updateSessionDisplayName,
                            isSessionActive = sesiState.isActive,
                            sessionParticipantCount = sesiState.participants.size,
                            onOpenSession = { showSesiSheet = true },
                            checkingUpdate = checkingUpdate,
                            onCheckForUpdates = onCheckForUpdates,
                            initialSettingsAdvancedExpanded = openSettingsAdvanced
                        )
                        // Subtle dim dismiss backdrop behind the upward-expanding Add-to-Playlist card
                        androidx.compose.animation.AnimatedVisibility(
                            visible = addModeContext.isActive && addCardExpanded,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = if (isDark) 0.44f else 0.24f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { addCardExpanded = false }
                                    )
                            )
                        }
                    }
                }
            }

            // Transient top "Offline" pill (auto-hides after ~3s or on tap, never stays permanently)
            AnimatedVisibility(
                visible = showOfflinePill && !uiState.showSplash,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showOfflinePill = false }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(MaterialTheme.colorScheme.outline, CircleShape)
                        )
                        Text(
                            text = strings.t("Offline · Mode lokal aktif", "Offline · Local mode active"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (showSupportPromptDialog) {
                SupportDeveloperDialog(
                    onSupport = {
                        showSupportPromptDialog = false
                        SupportPromptPolicy.markCompletedOrOptedOut(appContext)
                        uiState.showSettingsPage = false
                        uiState.showSupportScreen = true
                    },
                    onDismiss = {
                        showSupportPromptDialog = false
                    },
                    onDontShowAgain = {
                        showSupportPromptDialog = false
                        SupportPromptPolicy.markCompletedOrOptedOut(appContext)
                    }
                )
            }

            YonsoundAppOverlays(
                uiState = uiState,
                viewModel = viewModel,
                flags = flags,
                library = library,
                auth = auth,
                likedIds = likedIds,
                listeningHistory = listeningHistory,
                isDark = isDark,
                aodEnabled = aodEnabled,
                maxSheetHeight = maxSheetHeight,
                fileIoScope = fileIoScope,
                sesiClient = sesiClient,
                sesiState = sesiState,
                sessionDisplayName = sessionDisplayName,
                showSesiSheet = showSesiSheet,
                onShowSesiSheetChange = { showSesiSheet = it },
                diagnosticTarget = diagnosticTarget,
                showOfflineSheet = showOfflineSheet,
                onDismissOfflineSheet = viewModel::dismissOfflineSheet,
                onOpenOfflineLibrary = {
                    uiState.showNowPlaying = false
                    uiState.showSettingsPage = false
                    uiState.showSupportScreen = false
                    uiState.openedPlaylistId = null
                    uiState.openedFolderId = null
                    uiState.openedMixId = null
                    uiState.openedChartId = null
                    viewModel.closeAlbum()
                    viewModel.closeArtist()
                    uiState.selectTab(YonsoundTab.LIBRARY)
                },
                verificationPrompt = verificationPrompt,
                verificationConsentRequest = verificationConsentRequest,
                showVerificationWebView = showVerificationWebView,
                pendingBackupConfirmation = pendingBackupConfirmation,
                onConfirmBackupRestore = { preview ->
                    pendingBackupConfirmation = null
                    applyRestoredBackup(preview)
                },
                onDismissBackupRestore = { pendingBackupConfirmation = null },
                onOpenProxySettings = {
                    uiState.showNowPlaying = false
                    openSettingsAdvanced = true
                    uiState.showSettingsPage = true
                },
                sharedPlaylistDeepLinkId = sharedPlaylistDeepLinkId,
                onDismissSharedPlaylistPreview = { sharedPlaylistDeepLinkId = null },
                splashStyle = splashStyle,
                playerStyle = playerStyle,
                previewSplashStyle = previewSplashStyle,
                onClearPreviewSplash = { previewSplashStyle = null }
            )
        }
    }
}

/**
 * Isolated side-effect composable for Sesi (Listen Together) playback synchronization.
 * Only composed while [sesiState.isActive] is true so per-second playback ticks never
 * cause root [YonsoundApp] recompositions during normal solo listening.
 */
@Composable
private fun SesiPlaybackSyncEffect(
    viewModel: PlayerViewModel,
    sesiClient: SesiClient,
    sesiState: com.yonsound.app.session.SesiState,
    activePlaybackIsLocal: Boolean,
    currentStrings: com.yonsound.app.ui.theme.YonsoundStrings
) {
    // Only subscribe to live playback ticks while a Sesi room is active.
    val playback = if (sesiState.isActive) {
        viewModel.playback.collectAsStateWithLifecycle().value
    } else {
        null
    }
    var pendingRemoteSync by remember { mutableStateOf<SesiPlaybackSnapshot?>(null) }
    var lastHostPublishedTrackId by remember { mutableStateOf<String?>(null) }
    var lastHostPublishedPlaying by remember { mutableStateOf<Boolean?>(null) }
    var lastHostPublishedPosMs by remember { mutableStateOf(0L) }
    var lastHostPublishedWallMs by remember { mutableStateOf(0L) }

    LaunchedEffect(
        sesiState.isActive,
        sesiState.isHost,
        playback?.currentTrack?.id,
        playback?.status,
        playback?.positionMs
    ) {
        if (!sesiState.isActive || !sesiState.isHost || playback == null) {
            lastHostPublishedTrackId = null
            lastHostPublishedPlaying = null
            return@LaunchedEffect
        }
        val track = playback.currentTrack ?: return@LaunchedEffect
        if (!isShareableVideoId(track.id) || activePlaybackIsLocal) return@LaunchedEffect
        if (playback.status == PlaybackStatus.BUFFERING && lastHostPublishedTrackId == track.id) {
            return@LaunchedEffect
        }
        val isPlaying = playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.READY
        val posMs = playback.positionMs.coerceAtLeast(0L)
        val nowMs = System.currentTimeMillis()
        val trackChanged = lastHostPublishedTrackId != track.id
        val playStateChanged = lastHostPublishedPlaying != isPlaying
        val expectedPosMs = if (lastHostPublishedPlaying == true) {
            lastHostPublishedPosMs + (nowMs - lastHostPublishedWallMs).coerceAtLeast(0L)
        } else {
            lastHostPublishedPosMs
        }
        val seekDetected = !trackChanged && abs(posMs - expectedPosMs) > 2_000L
        val periodicResyncDue = isPlaying && (nowMs - lastHostPublishedWallMs) >= 30_000L

        if (!trackChanged && !playStateChanged && !seekDetected && !periodicResyncDue) {
            return@LaunchedEffect
        }
        lastHostPublishedTrackId = track.id
        lastHostPublishedPlaying = isPlaying
        lastHostPublishedPosMs = posMs
        lastHostPublishedWallMs = nowMs

        sesiClient.publishPlayback(
            SesiPlaybackSnapshot(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                durationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs,
                isPlaying = isPlaying,
                positionMs = posMs,
                updatedAtServerMs = nowMs + sesiState.serverTimeOffsetMs
            )
        )
    }

    LaunchedEffect(sesiClient) {
        sesiClient.onRemotePlaybackChanged = { snap ->
            val latestPlayback = viewModel.playback.value
            val currentTrack = latestPlayback.currentTrack
            val currentPlaying = latestPlayback.status == PlaybackStatus.PLAYING ||
                latestPlayback.status == PlaybackStatus.BUFFERING ||
                latestPlayback.status == PlaybackStatus.READY
            if (currentTrack?.id != snap.trackId) {
                pendingRemoteSync = snap
                val track = TrackItem(
                    id = snap.trackId,
                    title = snap.title,
                    artist = snap.artist,
                    durationMs = snap.durationMs,
                    thumbnailUrl = snap.thumbnailUrl
                )
                viewModel.play(track, listOf(track), PlaybackContextType.RADIO, "Sesi · ${sesiClient.state.value.code}")
            } else {
                pendingRemoteSync = null
                if (snap.isPlaying && !currentPlaying) {
                    viewModel.resume()
                } else if (!snap.isPlaying && currentPlaying) {
                    viewModel.pause()
                }
                val targetPos = sesiClient.state.value.targetPositionMs()
                if (abs(latestPlayback.positionMs - targetPos) > 1_200L) {
                    viewModel.seekTo(targetPos)
                }
            }
        }
        sesiClient.onSessionClosed = {
            pendingRemoteSync = null
            viewModel.emitMessage(currentStrings.t("Sesi telah ditutup.", "Session has ended."))
        }
    }

    LaunchedEffect(pendingRemoteSync, playback?.currentTrack?.id, playback?.status, sesiState.isActive) {
        val pending = pendingRemoteSync ?: return@LaunchedEffect
        if (!sesiState.isActive || sesiState.isHost || playback == null) {
            pendingRemoteSync = null
            return@LaunchedEffect
        }
        if (playback.currentTrack?.id != pending.trackId) return@LaunchedEffect
        if (playback.status != PlaybackStatus.PLAYING &&
            playback.status != PlaybackStatus.READY &&
            playback.status != PlaybackStatus.PAUSED
        ) {
            return@LaunchedEffect
        }
        val targetPos = sesiClient.state.value.targetPositionMs()
        if (abs(playback.positionMs - targetPos) > 1_200L) {
            viewModel.seekTo(targetPos)
        }
        if (pending.isPlaying && playback.status == PlaybackStatus.PAUSED) {
            viewModel.resume()
        } else if (!pending.isPlaying && (playback.status == PlaybackStatus.PLAYING || playback.status == PlaybackStatus.READY)) {
            viewModel.pause()
        }
        pendingRemoteSync = null
    }
}
