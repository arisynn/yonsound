@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

/**
 * Modern calm grouped-inset Settings screen for YonSound.
 * Organized most-used to least-used: Akun & Sesi, Tampilan, Audio & Pemutaran,
 * Musik Lokal, Data & Backup, Lanjutan (collapsible), and Privasi & Tentang YonSound.
 */
package com.yonsound.app.ui.settings

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.MediaNotificationStatusBanner
import com.yonsound.app.ui.components.checkMediaNotificationStatus
import com.yonsound.app.ui.components.hasRequestedMediaNotificationPermission
import com.yonsound.app.ui.components.markMediaNotificationPermissionRequested
import com.yonsound.app.ui.components.openMediaNotificationSettings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.app.state.CacheBreakdown
import com.yonsound.app.ui.components.AudioQualityRow
import com.yonsound.app.ui.components.EqualizerControls
import com.yonsound.app.ui.components.SegmentedOptionBar
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.player.PlayerStyle
import com.yonsound.app.ui.theme.SplashStyle
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.api.StreamSourceHealth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// =============================================================================
// Shared Calm Grouped-Inset Settings Primitives
// =============================================================================

@Composable
internal fun SettingsGroupLabel(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
        modifier = modifier.padding(start = 10.dp, top = 12.dp, bottom = 3.dp)
    )
}

@Composable
internal fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = rememberGlassPalette()
    val shape = RoundedCornerShape(20.dp)
    val hairline = palette.borderColor.copy(alpha = if (palette.isDark) 0.50f else 0.42f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.containerColor.copy(alpha = if (palette.isDark) 0.88f else 0.94f), shape)
            .border(BorderStroke(0.5.dp, hairline), shape),
        content = content
    )
}

@Composable
internal fun SettingsInsetDivider(
    modifier: Modifier = Modifier
) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f),
        modifier = modifier.padding(horizontal = 16.dp)
    )
}

@Composable
internal fun CompactSettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null
) {
    val palette = rememberGlassPalette()
    val trackColor by animateColorAsState(
        targetValue = when {
            checked && enabled -> MaterialTheme.colorScheme.primary
            checked && !enabled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            palette.isDark -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        },
        animationSpec = tween(180, easing = YonsoundMotion.EmphasizedDecelerate),
        label = "compact_switch_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 3.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "compact_switch_thumb"
    )

    Box(
        modifier = modifier
            .semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            }
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = onCheckedChange
            )
            .alpha(if (enabled) 1f else 0.55f)
            .padding(vertical = 4.dp)
            .size(width = 41.dp, height = 24.dp)
            .clip(CircleShape)
            .background(trackColor),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(18.dp)
                .shadow(elevation = 1.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(if (checked) MaterialTheme.colorScheme.onPrimary else Color.White)
        )
    }
}

@Composable
internal fun SettingsPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    destructive: Boolean = false,
    leadingIcon: DualStateIcon? = null,
    isLoading: Boolean = false
) {
    val palette = rememberGlassPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
        destructive -> MaterialTheme.colorScheme.errorContainer.copy(alpha = if (palette.isDark) 0.55f else 0.65f)
        primary -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (palette.isDark) 0.85f else 0.92f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (palette.isDark) 0.45f else 0.52f)
    }
    val fgColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        primary -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    PastelClickableSurface(
        onClick = onClick,
        enabled = enabled && !isLoading,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = bgColor,
        contentColor = fgColor,
        pressedScale = 0.95f,
        hapticOnTap = true,
        modifier = modifier.heightIn(min = 34.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.6.dp,
                    color = fgColor
                )
            } else if (leadingIcon != null) {
                PressableDualStateIcon(
                    icon = leadingIcon,
                    interactionSource = interactionSource,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun SettingsInfoToggleButton(
    expanded: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .size(28.dp)
            .pressBounceScale(interactionSource, pressedScale = 0.88f)
    ) {
        AnimatedDualStateIcon(
            icon = YonsoundIcons.Dual.Info,
            active = expanded,
            contentDescription = contentDescription,
            tint = if (expanded) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
            },
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun SettingsScreen(
    flags: EngineFlags,
    auth: AuthState,
    themeMode: ThemeMode,
    fontPreference: FontPreference = FontPreference.YONSOUND,
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    aodEnabled: Boolean,
    splashStyle: SplashStyle = SplashStyle.Default,
    playerStyle: PlayerStyle = PlayerStyle.CLEAN,
    localAudioState: LocalAudioState = LocalAudioState(),
    backupBusy: Boolean = false,
    onBack: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontPreferenceChange: (FontPreference) -> Unit = {},
    onAppLanguageChange: (AppLanguage) -> Unit = {},
    onAodEnabledChange: (Boolean) -> Unit,
    onSplashStyleChange: (SplashStyle) -> Unit = {},
    onPlayerStyleChange: (PlayerStyle) -> Unit = {},
    onPreviewSplash: (SplashStyle) -> Unit = {},
    onToggleLocalMusic: (Boolean) -> Unit = {},
    onAddLocalFolder: (String, String) -> Unit = { _, _ -> },
    onRemoveLocalFolder: (String) -> Unit = {},
    onRescanLocalFolders: () -> Unit = {},
    onExportBackup: (Uri) -> Unit = {},
    onRestoreBackup: (Uri) -> Unit = {},
    onQualityChange: (AudioQuality) -> Unit,
    onNormalizeAudioChange: (Boolean) -> Unit = {},
    onPlaybackSpeedChange: (Float) -> Unit = {},
    onCrossfadeChange: (Int) -> Unit = {},
    onSkipSilenceChange: (Boolean) -> Unit,
    onOpenSleepTimer: () -> Unit,
    onSelectEqPreset: (EqPreset) -> Unit,
    onChangeEqBand: (Int, Int) -> Unit,
    proxySettings: ProxySettings,
    proxySettingsBusy: Boolean,
    onProxySettingsChange: (ProxySettings, () -> Unit) -> Unit,
    streamingSettings: StreamingSettings = StreamingSettings(),
    streamingMetrics: EngineMetricsSnapshot = EngineMetricsSnapshot(),
    streamSourceHealth: List<StreamSourceHealth> = emptyList(),
    isRefreshingRoutes: Boolean = false,
    onRefreshStreamingRoutes: () -> Unit = {},
    onUpdateStreamingSettings: (StreamingSettings) -> Unit = {},
    onBuildDiagnosticsText: () -> String = { "" },
    onOpenYtLogin: () -> Unit,
    onSyncYtMusic: () -> Unit,
    onSignOutYtMusic: () -> Unit,
    offlineDownloadState: OfflineDownloadState = OfflineDownloadState(),
    cacheSizeBytes: Long = 0L,
    cacheBreakdown: CacheBreakdown = CacheBreakdown(otherBytes = cacheSizeBytes),
    audioCacheLimitMb: Int = streamingSettings.audioCacheLimitMb,
    onSetAudioCacheLimitMb: (Int) -> Unit = {},
    onSetDownloadQuality: (AudioQuality) -> Unit = {},
    onSetDownloadWifiOnly: (Boolean) -> Unit = {},
    onClearCache: () -> Unit = {},
    onDeleteAllDownloads: () -> Unit = {},
    onOpenSupportScreen: (() -> Unit)? = null,
    sessionDisplayName: String = "",
    onUpdateSessionDisplayName: ((String) -> Unit)? = null,
    isSessionActive: Boolean = false,
    sessionParticipantCount: Int = 0,
    onOpenSession: (() -> Unit)? = null,
    checkingUpdate: Boolean = false,
    onCheckForUpdates: (() -> Unit)? = null,
    initialAdvancedExpanded: Boolean = false,
    onAutoplayChange: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalYonsoundStrings.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var collapsed by rememberSaveable { mutableFloatStateOf(0f) }
    var showLocalSupportScreen by rememberSaveable { mutableStateOf(false) }
    var showDeleteAllDownloadsDialog by remember { mutableStateOf(false) }
    var showSplashPickerDialog by remember { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable(initialAdvancedExpanded) { mutableStateOf(initialAdvancedExpanded) }
    var showRouteDetailsDialog by remember { mutableStateOf(false) }
    var editingSessionName by remember { mutableStateOf(false) }
    var sessionNameDraft by remember(sessionDisplayName) { mutableStateOf(sessionDisplayName) }
    var activePlace by rememberSaveable(initialAdvancedExpanded) {
        mutableStateOf<SettingsPlace?>(if (initialAdvancedExpanded) SettingsPlace.NETWORK else null)
    }
    var settingsSearchQuery by rememberSaveable { mutableStateOf("") }
    val settingsScrollState = rememberScrollState()
    val settingsScope = rememberCoroutineScope()
    val palette = rememberGlassPalette()
    var playbackCardTopPx by remember { mutableIntStateOf(0) }
    val speeds = listOf(0.75f to "0.75x", 1.0f to "1.0x", 1.25f to "1.25x", 1.5f to "1.5x")
    val crossfades = listOf(0 to "Gapless", 2 to "2s", 3 to "3s", 5 to "5s")

    LaunchedEffect(activePlace) {
        settingsScrollState.scrollTo(0)
    }
    BackHandler(enabled = activePlace != null) {
        activePlace = null
    }
    val openPlace: (SettingsPlace) -> Unit = { place ->
        focusManager.clearFocus()
        keyboardController?.hide()
        if (place == SettingsPlace.NETWORK) {
            advancedExpanded = true
        }
        activePlace = place
    }
    val hubFacts = remember(
        strings.isIndonesian,
        themeMode,
        splashStyle,
        playerStyle,
        flags.preferredQuality,
        flags.autoplayEnabled,
        localAudioState.enabled,
        localAudioState.tracks.size,
        cacheSizeBytes,
        offlineDownloadState.entries.size,
        proxySettings.enabled,
        flags.routeHealth
    ) {
        val themeFact = when (themeMode) {
            ThemeMode.AUTO -> strings.t("Otomatis", "Auto")
            ThemeMode.LIGHT -> strings.t("Terang", "Light")
            ThemeMode.DARK -> strings.t("Gelap", "Dark")
        }
        val qualityFact = when (flags.preferredQuality) {
            AudioQuality.LOW -> strings.t("Hemat", "Low")
            AudioQuality.MEDIUM -> strings.t("Standar", "Medium")
            AudioQuality.HIGH -> strings.t("Tinggi", "High")
            AudioQuality.BEST -> strings.t("Terbaik", "Best")
        }
        val cacheMb = (cacheSizeBytes / (1024L * 1024L)).coerceAtLeast(0L)
        val downloadCount = offlineDownloadState.entries.size
        val localFact = if (localAudioState.enabled) {
            strings.t("Aktif · ${localAudioState.tracks.size} lagu", "On · ${localAudioState.tracks.size} songs")
        } else {
            strings.off
        }
        val netFact = if (proxySettings.enabled) {
            strings.t("Proxy aktif", "Proxy on")
        } else {
            strings.t("Proxy mati · Koneksi langsung", "Direct connection")
        }
        mapOf(
            SettingsPlace.APPEARANCE to "$themeFact · ${playerStyle.displayName(strings)}",
            SettingsPlace.AUDIO to if (flags.autoplayEnabled) "$qualityFact · Autoplay" else qualityFact,
            SettingsPlace.LOCAL_MUSIC to localFact,
            SettingsPlace.DATA to strings.t("$cacheMb MB · $downloadCount unduhan", "$cacheMb MB · $downloadCount saved"),
            SettingsPlace.NETWORK to netFact,
            SettingsPlace.ABOUT to "YonSound v${com.yonsound.app.BuildConfig.VERSION_NAME}"
        )
    }
    val searchResults = remember(settingsSearchQuery) {
        filterSettingsSearch(settingsSearchQuery)
    }

    if (showLocalSupportScreen) {
        SupportScreen(onBack = { showLocalSupportScreen = false })
        return
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it },
        gapFraction = 0.022f,
        minGap = 6.dp,
        maxGap = 16.dp
    ) {
        // Grounded compact header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val settingsBackInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = {
                    if (activePlace != null) {
                        activePlace = null
                    } else {
                        onBack()
                    }
                },
                interactionSource = settingsBackInteraction,
                shape = CircleShape,
                color = palette.containerColor.copy(alpha = if (palette.isDark) 0.9f else 0.95f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.5.dp, palette.borderColor.copy(alpha = 0.45f)),
                pressedScale = 0.89f,
                hapticOnTap = true,
                modifier = Modifier.size(36.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.ArrowBack,
                    interactionSource = settingsBackInteraction,
                    contentDescription = strings.back,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = activePlace?.title(strings) ?: strings.settings,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(settingsScrollState)
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activePlace == null) {
                SettingsSearchField(
                    query = settingsSearchQuery,
                    onQueryChange = { settingsSearchQuery = it },
                    onClear = { settingsSearchQuery = "" },
                    onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                )
                Spacer(Modifier.height(2.dp))
            }

            if (activePlace == null && settingsSearchQuery.isNotBlank()) {
                SettingsSearchResultsCard(
                    results = searchResults,
                    onSelectPlace = openPlace
                )
                Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            } else {
                // =================================================================
                // 1. Akun & Sesi (Hero Card on Settings Hub)
                // =================================================================
                if (activePlace == null) {
                    SettingsGroupLabel(strings.t("Akun & Sesi", "Account & Session"))
                    SettingsGroupCard {
                val syncSpinTransition = rememberInfiniteTransition(label = "yt_sync_spin")
                val syncRotation by syncSpinTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(900, easing = LinearEasing),
                        repeatMode = AnimRepeatMode.Restart
                    ),
                    label = "yt_sync_angle"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedDualStateIcon(
                            icon = YonsoundIcons.Dual.Sync,
                            active = auth.isSyncing,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (auth.isSyncing) syncRotation else 0f)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                "YouTube Music",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val sessionExpired = auth.isSignedIn &&
                                (auth.isSessionExpired || flags.routeHealth.session == SessionHealth.EXPIRED)
                            val subText = when {
                                !auth.isSignedIn -> strings.notConnected
                                sessionExpired -> strings.t("Sesi kedaluwarsa", "Session expired")
                                auth.isSyncing -> strings.syncing
                                else -> listOfNotNull(auth.accountName, auth.accountEmail)
                                    .joinToString(" · ")
                                    .ifBlank { strings.connected }
                            }
                            Text(
                                text = subText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sessionExpired) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!auth.isSignedIn) {
                            SettingsPillButton(
                                text = strings.signIn,
                                onClick = onOpenYtLogin,
                                primary = true
                            )
                        } else {
                            val sessionExpired = auth.isSessionExpired ||
                                flags.routeHealth.session == SessionHealth.EXPIRED
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SettingsPillButton(
                                    text = if (sessionExpired) strings.signIn else strings.sync,
                                    onClick = if (sessionExpired) onOpenYtLogin else onSyncYtMusic,
                                    enabled = !auth.isSyncing,
                                    isLoading = auth.isSyncing,
                                    primary = true
                                )
                                SettingsPillButton(
                                    text = strings.signOut,
                                    onClick = onSignOutYtMusic,
                                    destructive = true,
                                    leadingIcon = YonsoundIcons.Dual.Logout
                                )
                            }
                        }
                    }
                    auth.lastError?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                SettingsInsetDivider()

                // Compact Local Session Display Name ("Sesi")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedDualStateIcon(
                            icon = YonsoundIcons.Dual.Person,
                            active = sessionDisplayName.isNotBlank(),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = strings.t("Nama Tampilan Sesi", "Session Display Name"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = sessionDisplayName.trim().ifBlank {
                                    strings.t("Lokal · Belum diatur", "Local · Not set")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (onUpdateSessionDisplayName != null && !editingSessionName) {
                            SettingsPillButton(
                                text = if (sessionDisplayName.isBlank()) {
                                    strings.t("Atur", "Set")
                                } else {
                                    strings.edit
                                },
                                onClick = {
                                    sessionNameDraft = sessionDisplayName
                                    editingSessionName = true
                                }
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = editingSessionName && onUpdateSessionDisplayName != null,
                        enter = fadeIn(tween(160)) + expandVertically(tween(180)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
                    ) {
                        val saveSessionName: () -> Unit = {
                            val trimmed = sessionNameDraft.trim().take(32)
                            onUpdateSessionDisplayName?.invoke(trimmed)
                            editingSessionName = false
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(
                                            alpha = if (palette.isDark) 0.45f else 0.50f
                                        )
                                    )
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (sessionNameDraft.isEmpty()) {
                                    Text(
                                        text = strings.t("Contoh: Raka", "e.g. Alex"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    )
                                }
                                BasicTextField(
                                    value = sessionNameDraft,
                                    onValueChange = { sessionNameDraft = it.take(32) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { saveSessionName() }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SettingsPillButton(
                                text = strings.cancel,
                                onClick = {
                                    sessionNameDraft = sessionDisplayName
                                    editingSessionName = false
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            )
                            SettingsPillButton(
                                text = strings.save,
                                onClick = saveSessionName,
                                primary = true
                            )
                        }
                    }
                }

                if (onOpenSession != null) {
                    SettingsInsetDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenSession)
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedDualStateIcon(
                            icon = YonsoundIcons.Dual.Session,
                            active = isSessionActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = strings.t("Sesi", "Session"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isSessionActive) {
                                    strings.t(
                                        "Aktif · ${sessionParticipantCount.coerceAtLeast(1)} terhubung",
                                        "Active · ${sessionParticipantCount.coerceAtLeast(1)} connected"
                                    )
                                } else {
                                    strings.t("Dengar bareng", "Listen together")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSessionActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SettingsPillButton(
                            text = if (isSessionActive) strings.t("Lihat", "View") else strings.t("Buka", "Open"),
                            onClick = onOpenSession,
                            primary = isSessionActive
                        )
                    }
                }
            }

                    Spacer(Modifier.height(4.dp))
                    SettingsGroupLabel(strings.t("Kategori", "Categories"))
                    SettingsHubGrid(
                        facts = hubFacts,
                        onSelectPlace = openPlace
                    )
                    Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
                } // end activePlace == null

            // =================================================================
            // 2. Tampilan
            // =================================================================
            if (activePlace == SettingsPlace.APPEARANCE) {
            SettingsGroupLabel(strings.appearance)
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedDualStateIcon(
                                icon = YonsoundIcons.Dual.ThemeMode,
                                active = themeMode != ThemeMode.AUTO,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                strings.t("Tema", "Theme"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "Blue Mist",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SegmentedOptionBar(
                        options = listOf(
                            ThemeMode.AUTO to strings.t("Otomatis", "Auto"),
                            ThemeMode.LIGHT to strings.t("Terang", "Light"),
                            ThemeMode.DARK to strings.t("Gelap", "Dark")
                        ),
                        selected = themeMode,
                        onSelect = onThemeModeChange
                    )
                }

                SettingsInsetDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedDualStateIcon(
                                icon = YonsoundIcons.Dual.FontTypography,
                                active = fontPreference == FontPreference.YONSOUND,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                "Font",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = fontPreference.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SegmentedOptionBar(
                        options = listOf(
                            FontPreference.YONSOUND to "YonSound Sans",
                            FontPreference.SYSTEM to strings.t("Sistem", "System")
                        ),
                        selected = fontPreference,
                        onSelect = onFontPreferenceChange
                    )
                }

                SettingsInsetDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedDualStateIcon(
                                icon = YonsoundIcons.Dual.Language,
                                active = appLanguage != AppLanguage.SYSTEM,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                strings.language,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = when (appLanguage) {
                                AppLanguage.SYSTEM -> strings.followSystem
                                AppLanguage.INDONESIAN -> "ID"
                                AppLanguage.ENGLISH -> "EN"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SegmentedOptionBar(
                        options = listOf(
                            AppLanguage.SYSTEM to strings.t("Sistem", "System"),
                            AppLanguage.INDONESIAN to "Indonesia",
                            AppLanguage.ENGLISH to "English"
                        ),
                        selected = appLanguage,
                        onSelect = onAppLanguageChange
                    )
                }

                SettingsInsetDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedDualStateIcon(
                                icon = YonsoundIcons.Dual.VinylDisc,
                                active = playerStyle == PlayerStyle.VINYL,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                strings.t("Gaya Pemutar", "Player Style"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = playerStyle.displayName(strings),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SegmentedOptionBar(
                        options = listOf(
                            PlayerStyle.CLEAN to strings.t("Clean", "Clean"),
                            PlayerStyle.VINYL to strings.t("Turntable Vinyl", "Turntable Vinyl")
                        ),
                        selected = playerStyle,
                        onSelect = onPlayerStyleChange
                    )
                }

                SettingsInsetDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        strings.alwaysOnDisplay,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    CompactSettingsSwitch(
                        checked = aodEnabled,
                        onCheckedChange = onAodEnabledChange,
                        contentDescription = strings.alwaysOnDisplay
                    )
                }

                SettingsInsetDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSplashPickerDialog = true }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = strings.t("Animasi pembuka", "Splash animation"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${splashStyle.displayName} · ${strings.t(splashStyle.hintId, splashStyle.hintEn)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    SettingsPillButton(
                        text = strings.t("Pilih", "Choose"),
                        onClick = { showSplashPickerDialog = true }
                    )
                }
            }

            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            } // end APPEARANCE

            // =================================================================
            // 3. Audio & Pemutaran
            // =================================================================
            val settingsContext = LocalContext.current
            val settingsLifecycleOwner = LocalLifecycleOwner.current
            var mediaNotifStatus by remember(settingsContext) {
                mutableStateOf(checkMediaNotificationStatus(settingsContext))
            }
            val notifPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                mediaNotifStatus = checkMediaNotificationStatus(settingsContext)
            }
            DisposableEffect(settingsLifecycleOwner, settingsContext) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        mediaNotifStatus = checkMediaNotificationStatus(settingsContext)
                    }
                }
                settingsLifecycleOwner.lifecycle.addObserver(observer)
                onDispose { settingsLifecycleOwner.lifecycle.removeObserver(observer) }
            }
            if (activePlace == SettingsPlace.AUDIO) {
            SettingsGroupLabel(strings.t("Audio & Pemutaran", "Audio & Playback"))
            if (mediaNotifStatus.isBlocked) {
                MediaNotificationStatusBanner(
                    status = mediaNotifStatus,
                    onActionClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            mediaNotifStatus.needsRuntimePermission &&
                            !hasRequestedMediaNotificationPermission(settingsContext)
                        ) {
                            markMediaNotificationPermissionRequested(settingsContext)
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openMediaNotificationSettings(settingsContext)
                        }
                    }
                )
            }
            SettingsGroupCard(
                modifier = Modifier.onGloballyPositioned {
                    playbackCardTopPx = it.positionInParent().y.toInt()
                }
            ) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    AudioQualityRow(strings.streamingQuality, flags.preferredQuality, onQualityChange)
                }

                SettingsInsetDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AnimatedDualStateIcon(
                        icon = YonsoundIcons.Dual.VolumeNormalize,
                        active = flags.normalizeAudio,
                        contentDescription = null,
                        tint = if (flags.normalizeAudio) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        strings.volumeNormalization,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    CompactSettingsSwitch(
                        checked = flags.normalizeAudio,
                        onCheckedChange = onNormalizeAudioChange,
                        contentDescription = strings.volumeNormalization
                    )
                }

                SettingsInsetDivider()

                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    EqualizerControls(
                        flags = flags,
                        onSelectEqPreset = onSelectEqPreset,
                        onChangeEqBand = onChangeEqBand,
                        onExpanded = {
                            settingsScope.launch {
                                delay(140L)
                                settingsScrollState.animateScrollTo(
                                    (playbackCardTopPx + 100).coerceIn(0, settingsScrollState.maxValue),
                                    tween(300, easing = YonsoundMotion.EmphasizedDecelerate)
                                )
                            }
                        }
                    )
                }

                SettingsInsetDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        strings.playbackSpeed,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    SegmentedOptionBar(
                        options = speeds,
                        selected = speeds.minBy { abs(it.first - flags.playbackSpeed) }.first,
                        onSelect = onPlaybackSpeedChange
                    )
                }

                SettingsInsetDivider()

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        strings.crossfade,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    SegmentedOptionBar(
                        options = crossfades,
                        selected = flags.crossfadeSeconds,
                        onSelect = onCrossfadeChange
                    )
                }

                SettingsInsetDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        strings.skipSilence,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    CompactSettingsSwitch(
                        checked = flags.skipSilence,
                        onCheckedChange = onSkipSilenceChange,
                        contentDescription = strings.skipSilence
                    )
                }

                SettingsInsetDivider()

                // Autoplay row (interactive when wired, clean status badge otherwise)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            strings.autoplay,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            strings.t("Lanjut lagu serupa otomatis", "Continue with similar tracks"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (onAutoplayChange != null) {
                        CompactSettingsSwitch(
                            checked = flags.autoplayEnabled,
                            onCheckedChange = onAutoplayChange,
                            contentDescription = strings.autoplay
                        )
                    } else {
                        Text(
                            text = if (flags.autoplayEnabled) strings.on else strings.off,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (flags.autoplayEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                SettingsInsetDivider()

                val sleepRowInteraction = remember { MutableInteractionSource() }
                val sleepActive = flags.sleepAtEndOfTrack || flags.sleepTimerEndsAtEpochMs != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = sleepRowInteraction,
                            indication = null,
                            onClick = onOpenSleepTimer
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.SleepTimer,
                        active = sleepActive,
                        interactionSource = sleepRowInteraction,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        strings.sleepTimer,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    val activeLabel = when {
                        flags.sleepAtEndOfTrack -> strings.endOfTrack
                        flags.sleepTimerEndsAtEpochMs != null -> {
                            val minsLeft = ((flags.sleepTimerEndsAtEpochMs!! - System.currentTimeMillis()) / 60_000L)
                                .coerceAtLeast(1L)
                            "${minsLeft}m"
                        }
                        else -> strings.off
                    }
                    Text(
                        text = activeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeLabel == strings.off) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        YonsoundIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                SettingsInsetDivider()

                // Compact YonSound-branded stream route summary row
                StreamingRouteSummaryRow(
                    routeHealth = flags.routeHealth,
                    metrics = streamingMetrics,
                    sourceHealth = streamSourceHealth,
                    onClick = { showRouteDetailsDialog = true }
                )
            }

            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            } // end AUDIO

            // =================================================================
            // 4. Musik Lokal
            // =================================================================
            if (activePlace == SettingsPlace.LOCAL_MUSIC) {
            SettingsGroupLabel(strings.localMusic)
            SettingsGroupCard {
                LocalMusicSettingsCard(
                    localAudioState = localAudioState,
                    onToggleEnabled = onToggleLocalMusic,
                    onAddFolder = onAddLocalFolder,
                    onRemoveFolder = onRemoveLocalFolder,
                    onRescan = onRescanLocalFolders,
                    embeddedInGroup = true
                )
            }
            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            }

            // =================================================================
            // 5. Data & Backup
            // =================================================================
            if (activePlace == SettingsPlace.DATA) {
            SettingsGroupLabel(strings.t("Data & Backup", "Data & Backup"))
            SettingsGroupCard {
                LibraryBackupSettingsCard(
                    onExportBackup = onExportBackup,
                    onRestoreBackup = onRestoreBackup,
                    busy = backupBusy,
                    embeddedInGroup = true
                )
                SettingsInsetDivider()
                DownloadsAndStorageSettingsCard(
                    offlineDownloadState = offlineDownloadState,
                    cacheSizeBytes = cacheSizeBytes,
                    onSetDownloadQuality = onSetDownloadQuality,
                    onSetDownloadWifiOnly = onSetDownloadWifiOnly,
                    onClearCache = onClearCache,
                    onRequestDeleteAllDownloads = { showDeleteAllDownloadsDialog = true },
                    cacheBreakdown = cacheBreakdown,
                    audioCacheLimitMb = audioCacheLimitMb,
                    onSetAudioCacheLimitMb = onSetAudioCacheLimitMb,
                    embeddedInGroup = true
                )
            }
            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            }

            // =================================================================
            // 6. Jaringan & Stream (Lanjutan)
            // =================================================================
            if (activePlace == SettingsPlace.NETWORK) {
            SettingsGroupLabel(strings.t("Jaringan & Stream", "Network & Stream"))
            SettingsGroupCard {
                val chevronRotation by animateFloatAsState(
                    targetValue = if (advancedExpanded) 180f else 0f,
                    animationSpec = tween(200, easing = YonsoundMotion.EmphasizedDecelerate),
                    label = "advanced_chevron_rotation"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AnimatedDualStateIcon(
                        icon = YonsoundIcons.Dual.AudioControls,
                        active = advancedExpanded || proxySettings.enabled,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = strings.t("Proxy, Cadangan & Diagnostik", "Proxy, Backup & Diagnostics"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = strings.t(
                                "Pengaturan rute jaringan & statistik YonSound Stream",
                                "Network routing & YonSound Stream diagnostics"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = YonsoundIcons.ChevronDown,
                        contentDescription = if (advancedExpanded) {
                            strings.t("Tutup lanjutan", "Collapse advanced")
                        } else {
                            strings.t("Buka lanjutan", "Expand advanced")
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(chevronRotation)
                    )
                }

                AnimatedVisibility(
                    visible = advancedExpanded,
                    enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = YonsoundMotion.EmphasizedDecelerate)),
                    exit = fadeOut(tween(130)) + shrinkVertically(tween(180))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsInsetDivider()
                        StreamingStatusCard(
                            routeHealth = flags.routeHealth,
                            metrics = streamingMetrics,
                            sourceHealth = streamSourceHealth,
                            settings = streamingSettings,
                            onRefreshRoutes = onRefreshStreamingRoutes,
                            onUpdateSettings = onUpdateStreamingSettings,
                            onBuildDiagnosticsText = onBuildDiagnosticsText,
                            isRefreshingRoutes = isRefreshingRoutes,
                            embeddedInGroup = true
                        )
                        SettingsInsetDivider()
                        ProxySettingsCard(
                            settings = proxySettings,
                            busy = proxySettingsBusy,
                            routeHealth = flags.routeHealth,
                            onSettingsChange = onProxySettingsChange,
                            embeddedInGroup = true
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            } // end NETWORK

            // =================================================================
            // 7. Privasi & Tentang YonSound
            // =================================================================
            if (activePlace == SettingsPlace.ABOUT) {
            SettingsGroupLabel(strings.t("Privasi & Tentang YonSound", "Privacy & About YonSound"))
            SettingsGroupCard {
                AnonymousPulseSettingsCard(
                    context = context,
                    embeddedInGroup = true
                )
            }
            Spacer(Modifier.height(4.dp))
            AboutCard(
                onOpenSupportScreen = {
                    if (onOpenSupportScreen != null) {
                        onOpenSupportScreen()
                    } else {
                        showLocalSupportScreen = true
                    }
                },
                checkingUpdate = checkingUpdate,
                onCheckForUpdates = onCheckForUpdates
            )
            Spacer(Modifier.height(20.dp + LocalBottomDockInset.current))
            } // end ABOUT
            } // end searchResults else
        }
    }

    if (showRouteDetailsDialog) {
        StreamingGuideAndDetailsDialog(
            routeHealth = flags.routeHealth,
            metrics = streamingMetrics,
            sourceHealth = streamSourceHealth,
            settings = streamingSettings,
            onRefreshRoutes = onRefreshStreamingRoutes,
            onUpdateSettings = onUpdateStreamingSettings,
            onBuildDiagnosticsText = onBuildDiagnosticsText,
            isRefreshingRoutes = isRefreshingRoutes,
            onDismiss = { showRouteDetailsDialog = false }
        )
    }

    if (showDeleteAllDownloadsDialog) {
        val downloadedCount = offlineDownloadState.entries.count { it.status == OfflineDownloadStatus.COMPLETED }
        YonsoundGlassDialog(onDismissRequest = { showDeleteAllDownloadsDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = strings.t("Hapus semua unduhan?", "Delete all downloads?"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.t(
                        "Semua berkas lagu offline (${strings.songCount(downloadedCount)} · ${formatStorageSize(offlineDownloadState.totalSizeBytes)}) akan dihapus dari penyimpanan internal. Playlist, Suka, dan riwayat tetap aman.",
                        "All offline song files (${strings.songCount(downloadedCount)} · ${formatStorageSize(offlineDownloadState.totalSizeBytes)}) will be removed from internal storage. Your playlists, likes, and history stay safe."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    val cancelInteraction = remember { MutableInteractionSource() }
                    val confirmInteraction = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = { showDeleteAllDownloadsDialog = false },
                        interactionSource = cancelInteraction,
                        modifier = Modifier.pressBounceScale(cancelInteraction, pressedScale = 0.94f)
                    ) {
                        Text(strings.cancel)
                    }
                    PastelClickableSurface(
                        onClick = {
                            showDeleteAllDownloadsDialog = false
                            onDeleteAllDownloads()
                        },
                        interactionSource = confirmInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                        pressedScale = 0.95f
                    ) {
                        Text(
                            text = strings.delete,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }

    if (showSplashPickerDialog) {
        YonsoundGlassDialog(onDismissRequest = { showSplashPickerDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.t("Animasi pembuka", "Splash animation"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.t(
                            "Pilih gaya pembuka favoritmu lalu ketuk Pratinjau untuk melihat hasilnya.",
                            "Pick your favorite startup style and tap Preview to watch it live."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SplashStyle.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { option ->
                                val selected = option == splashStyle
                                val itemInteraction = remember(option) { MutableInteractionSource() }
                                PastelClickableSurface(
                                    onClick = { onSplashStyleChange(option) },
                                    interactionSource = itemInteraction,
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (palette.isDark) 0.90f else 0.96f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (palette.isDark) 0.48f else 0.55f)
                                    },
                                    contentColor = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.25.dp else 0.6.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                                        } else {
                                            palette.borderColor.copy(alpha = 0.45f)
                                        }
                                    ),
                                    pressedScale = 0.96f,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = option.displayName,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = YonsoundIcons.Check,
                                                    contentDescription = strings.t("Dipilih", "Selected"),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = strings.t(option.hintId, option.hintEn),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsPillButton(
                        text = strings.t("Pratinjau", "Preview"),
                        onClick = {
                            showSplashPickerDialog = false
                            onPreviewSplash(splashStyle)
                        },
                        leadingIcon = YonsoundIcons.Dual.Play
                    )
                    SettingsPillButton(
                        text = strings.t("Selesai", "Done"),
                        onClick = { showSplashPickerDialog = false },
                        primary = true
                    )
                }
            }
        }
    }
}
