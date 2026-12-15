@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.settings

import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.StreamSourceHealth
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.PlaylistFileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import com.yonsound.app.BuildConfig
import com.yonsound.app.R
import com.yonsound.app.ui.components.AudioQualityRow
import com.yonsound.app.ui.components.EqualizerControls
import com.yonsound.app.ui.components.SegmentedOptionBar
import com.yonsound.app.ui.components.honestBitrateLabel
import java.util.Locale
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.AppLanguage
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette

// =============================================================================
// 3. SETTINGS SCREEN (Point 10: Minimalist, Space-Efficient Grouped Cards)
// =============================================================================

@Composable
internal fun SettingsGroupLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
internal fun SettingsScreen(
    flags: EngineFlags,
    auth: AuthState,
    themeMode: ThemeMode,
    fontPreference: FontPreference = FontPreference.YONSOUND,
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    aodEnabled: Boolean,
    localAudioState: LocalAudioState = LocalAudioState(),
    backupBusy: Boolean = false,
    onBack: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontPreferenceChange: (FontPreference) -> Unit = {},
    onAppLanguageChange: (AppLanguage) -> Unit = {},
    onAodEnabledChange: (Boolean) -> Unit,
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
    onRefreshStreamingRoutes: () -> Unit = {},
    onUpdateStreamingSettings: (StreamingSettings) -> Unit = {},
    onBuildDiagnosticsText: () -> String = { "" },
    onOpenYtLogin: () -> Unit,
    onSyncYtMusic: () -> Unit,
    onSignOutYtMusic: () -> Unit,
    offlineDownloadState: OfflineDownloadState = OfflineDownloadState(),
    cacheSizeBytes: Long = 0L,
    onSetDownloadQuality: (AudioQuality) -> Unit = {},
    onSetDownloadWifiOnly: (Boolean) -> Unit = {},
    onClearCache: () -> Unit = {},
    onDeleteAllDownloads: () -> Unit = {},
    onOpenSupportScreen: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalYonsoundStrings.current
    var collapsed by rememberSaveable { mutableFloatStateOf(0f) }
    var showLocalSupportScreen by rememberSaveable { mutableStateOf(false) }
    var showDeleteAllDownloadsDialog by remember { mutableStateOf(false) }
    val settingsScrollState = rememberScrollState()
    val settingsScope = rememberCoroutineScope()
    val palette = rememberGlassPalette()
    var playbackCardTopPx by remember { mutableIntStateOf(0) }
    val speeds = listOf(0.75f to "0.75x", 1.0f to "1.0x", 1.25f to "1.25x", 1.5f to "1.5x")
    val crossfades = listOf(0 to "Gapless", 2 to "2s", 3 to "3s", 5 to "5s")

    if (showLocalSupportScreen) {
        SupportScreen(onBack = { showLocalSupportScreen = false })
        return
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val settingsBackInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onBack,
                interactionSource = settingsBackInteraction,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.9.dp, palette.borderColor),
                pressedScale = 0.89f,
                hapticOnTap = true,
                modifier = Modifier.size(38.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.ArrowBack,
                    interactionSource = settingsBackInteraction,
                    contentDescription = strings.back,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(strings.settings, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(settingsScrollState)
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsGroupLabel(strings.t("Tentang & Privasi", "About & Privacy"))
            AboutCard(
                onOpenSupportScreen = {
                    if (onOpenSupportScreen != null) {
                        onOpenSupportScreen()
                    } else {
                        showLocalSupportScreen = true
                    }
                }
            )
            AnonymousPulseSettingsCard(context = context)

            SettingsGroupLabel(strings.localMusic)
            LocalMusicSettingsCard(
                localAudioState = localAudioState,
                onToggleEnabled = onToggleLocalMusic,
                onAddFolder = onAddLocalFolder,
                onRemoveFolder = onRemoveLocalFolder,
                onRescan = onRescanLocalFolders
            )
            LibraryBackupSettingsCard(
                onExportBackup = onExportBackup,
                onRestoreBackup = onRestoreBackup,
                busy = backupBusy
            )

            SettingsGroupLabel(strings.t("Unduhan & Penyimpanan", "Downloads & Storage"))
            DownloadsAndStorageSettingsCard(
                offlineDownloadState = offlineDownloadState,
                cacheSizeBytes = cacheSizeBytes,
                onSetDownloadQuality = onSetDownloadQuality,
                onSetDownloadWifiOnly = onSetDownloadWifiOnly,
                onClearCache = onClearCache,
                onRequestDeleteAllDownloads = { showDeleteAllDownloadsDialog = true }
            )

            SettingsGroupLabel(strings.appearance)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                modifier = Modifier.size(18.dp)
                            )
                            Text(strings.language, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = when (appLanguage) {
                                AppLanguage.SYSTEM -> strings.followSystem
                                AppLanguage.INDONESIAN -> "ID"
                                AppLanguage.ENGLISH -> "EN"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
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
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                modifier = Modifier.size(18.dp)
                            )
                            Text(strings.t("Tema", "Theme"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "Blue Mist",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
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
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Font", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = fontPreference.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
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
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(strings.alwaysOnDisplay, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Switch(checked = aodEnabled, onCheckedChange = onAodEnabledChange)
                }
            }

            SettingsGroupLabel(strings.audioSection)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { playbackCardTopPx = it.positionInParent().y.toInt() }
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
            ) {
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    AudioQualityRow(strings.streamingQuality, flags.preferredQuality, onQualityChange)
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AnimatedDualStateIcon(
                        icon = YonsoundIcons.Dual.VolumeNormalize,
                        active = flags.normalizeAudio,
                        contentDescription = null,
                        tint = if (flags.normalizeAudio) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(strings.volumeNormalization, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Switch(checked = flags.normalizeAudio, onCheckedChange = onNormalizeAudioChange)
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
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
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(strings.playbackSpeed, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    SegmentedOptionBar(
                        options = speeds,
                        selected = speeds.minBy { kotlin.math.abs(it.first - flags.playbackSpeed) }.first,
                        onSelect = onPlaybackSpeedChange
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(strings.crossfade, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    SegmentedOptionBar(
                        options = crossfades,
                        selected = flags.crossfadeSeconds,
                        onSelect = onCrossfadeChange
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(strings.skipSilence, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Switch(checked = flags.skipSilence, onCheckedChange = onSkipSilenceChange)
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                val sleepRowInteraction = remember { MutableInteractionSource() }
                val sleepActive = flags.sleepAtEndOfTrack || flags.sleepTimerEndsAtEpochMs != null
                PastelClickableSurface(
                    onClick = onOpenSleepTimer,
                    interactionSource = sleepRowInteraction,
                    shape = RoundedCornerShape(0.dp),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    pressedScale = 0.99f,
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.SleepTimer,
                            active = sleepActive,
                            interactionSource = sleepRowInteraction,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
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
                                val minsLeft = ((flags.sleepTimerEndsAtEpochMs!! - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                                "${minsLeft}m"
                            }
                            else -> strings.off
                        }
                        Text(
                            text = activeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeLabel == strings.off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            YonsoundIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            SettingsGroupLabel(strings.account)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                            .size(19.dp)
                            .rotate(if (auth.isSyncing) syncRotation else 0f)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("YouTube Music", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        val sessionExpired = auth.isSignedIn && (auth.isSessionExpired || flags.routeHealth.session == SessionHealth.EXPIRED)
                        val subText = when {
                            !auth.isSignedIn -> strings.notConnected
                            sessionExpired -> strings.t("Sesi kedaluwarsa", "Session expired")
                            auth.isSyncing -> strings.syncing
                            else -> listOfNotNull(auth.accountName, auth.accountEmail).joinToString(" · ").ifBlank { strings.connected }
                        }
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sessionExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!auth.isSignedIn) {
                        PastelClickableSurface(
                            onClick = onOpenYtLogin,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            pressedScale = 0.94f
                        ) {
                            Text(
                                strings.signIn,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    } else {
                        val sessionExpired = auth.isSessionExpired || flags.routeHealth.session == SessionHealth.EXPIRED
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PastelClickableSurface(
                                onClick = if (sessionExpired) onOpenYtLogin else onSyncYtMusic,
                                enabled = !auth.isSyncing,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                pressedScale = 0.94f
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (auth.isSyncing) {
                                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp)
                                    }
                                    Text(
                                        text = if (sessionExpired) strings.signIn else strings.sync,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            val signOutInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = onSignOutYtMusic,
                                interactionSource = signOutInteraction,
                                shape = CircleShape,
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.error,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.94f
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Logout,
                                        interactionSource = signOutInteraction,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = strings.signOut,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
                auth.lastError?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }

            SettingsGroupLabel(strings.t("Streaming & Jaringan", "Streaming & Network"))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
            ) {
                StreamingStatusCard(
                    routeHealth = flags.routeHealth,
                    metrics = streamingMetrics,
                    sourceHealth = streamSourceHealth,
                    settings = streamingSettings,
                    onRefreshRoutes = onRefreshStreamingRoutes,
                    onUpdateSettings = onUpdateStreamingSettings,
                    onBuildDiagnosticsText = onBuildDiagnosticsText,
                    embeddedInGroup = true
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                ProxySettingsCard(
                    settings = proxySettings,
                    busy = proxySettingsBusy,
                    routeHealth = flags.routeHealth,
                    onSettingsChange = onProxySettingsChange,
                    embeddedInGroup = true
                )
            }
            Spacer(Modifier.height(14.dp))
        }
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
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                        pressedScale = 0.95f
                    ) {
                        Text(
                            text = strings.delete,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
    val mb = kb / 1024.0
    if (mb < 1024.0) {
        return String.format(Locale.US, "%.1f MB", mb)
    }
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@Composable
private fun DownloadsAndStorageSettingsCard(
    offlineDownloadState: OfflineDownloadState,
    cacheSizeBytes: Long,
    onSetDownloadQuality: (AudioQuality) -> Unit,
    onSetDownloadWifiOnly: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onRequestDeleteAllDownloads: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val effectiveQuality = if (offlineDownloadState.downloadQuality == AudioQuality.BEST) {
        AudioQuality.HIGH
    } else {
        offlineDownloadState.downloadQuality
    }
    val downloadedCount = remember(offlineDownloadState.entries) {
        offlineDownloadState.entries.count { it.status == OfflineDownloadStatus.COMPLETED }
    }
    val hasDownloads = downloadedCount > 0 ||
        offlineDownloadState.entries.isNotEmpty() ||
        offlineDownloadState.totalSizeBytes > 0L

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
    ) {
        // Download quality selector (Hemat / Sedang / Tinggi)
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                        icon = YonsoundIcons.Dual.AudioQuality,
                        active = effectiveQuality != AudioQuality.LOW,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = strings.t("Kualitas Unduhan", "Download Quality"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = effectiveQuality.honestBitrateLabel(strings),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            SegmentedOptionBar(
                options = listOf(
                    AudioQuality.LOW to strings.qualityLow,
                    AudioQuality.MEDIUM to strings.qualityMedium,
                    AudioQuality.HIGH to strings.qualityHigh
                ),
                selected = effectiveQuality,
                onSelect = onSetDownloadQuality
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 14.dp)
        )

        // Wi-Fi only switch (default true)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = strings.t("Hanya unduh lewat Wi-Fi", "Download on Wi-Fi only"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = strings.t(
                        "Hemat kuota seluler saat mengunduh lagu offline.",
                        "Save mobile data when downloading tracks for offline listening."
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = offlineDownloadState.wifiOnly,
                onCheckedChange = onSetDownloadWifiOnly
            )
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 14.dp)
        )

        // Storage breakdown
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.t("Unduhan Offline", "Offline Downloads"),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${strings.songCount(downloadedCount)} · ${formatStorageSize(offlineDownloadState.totalSizeBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = strings.t("Cache Sementara", "Temporary Cache"),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.t("Sampul, lirik & cipher sementara", "Artwork, lyrics & cipher cache"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formatStorageSize(cacheSizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Action buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val clearCacheInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onClearCache,
                    interactionSource = clearCacheInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.85.dp, palette.borderColor),
                    pressedScale = 0.95f,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = strings.t("Bersihkan Cache", "Clear Cache"),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                    )
                }

                val deleteAllInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onRequestDeleteAllDownloads,
                    enabled = hasDownloads,
                    interactionSource = deleteAllInteraction,
                    shape = CircleShape,
                    color = if (hasDownloads) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    } else {
                        palette.fillBase.copy(alpha = 0.55f)
                    },
                    contentColor = if (hasDownloads) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    border = BorderStroke(
                        0.85.dp,
                        if (hasDownloads) MaterialTheme.colorScheme.error.copy(alpha = 0.25f) else palette.borderColor
                    ),
                    pressedScale = 0.95f,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = strings.t("Hapus Unduhan", "Delete Downloads"),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AnonymousPulseSettingsCard(context: Context) {
    val strings = LocalYonsoundStrings.current
    var pulseEnabled by remember { mutableStateOf(AnonymousPulseClient.isEnabled(context)) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedDualStateIcon(
            icon = YonsoundIcons.Dual.Info,
            active = pulseEnabled,
            contentDescription = null,
            tint = if (pulseEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = strings.t("Statistik Anonim Harian", "Anonymous Daily Pulse"),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = strings.t(
                    "Kirim 1 ping anonim/hari dengan token acak yang berganti tiap hari. Tanpa IP, ID perangkat, atau riwayat lagu.",
                    "Sends 1 anonymous ping/day with a daily rotating token. No IP, device ID, or listening history."
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = pulseEnabled,
            onCheckedChange = { enabled ->
                pulseEnabled = enabled
                AnonymousPulseClient.setEnabled(context, enabled)
            }
        )
    }
}

@Composable
internal fun AboutCard(
    onOpenSupportScreen: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val email = "yondev.official@outlook.com"

    fun copyAddress() {
        clipboard.setText(AnnotatedString(email))
        copied = true
    }

    fun emailSubject(subject: String) {
        try {
            uriHandler.openUri("mailto:$email?subject=${Uri.encode("YonSound ${BuildConfig.VERSION_NAME} — $subject")}")
        } catch (_: IllegalArgumentException) {
            copyAddress()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.95.dp)
    ) {
        // Compact Brand & Version Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_background),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = "Ikon YonSound",
                    modifier = Modifier.size(34.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                YonsoundWordmark(width = 112.dp)
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · Crafted by Karisyono",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Compact grouped contact & support rows
        PastelClickableSurface(
            onClick = { emailSubject("Kontak") },
            shape = RoundedCornerShape(0.dp),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            pressedScale = 0.99f,
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (copied) "Disalin: $email" else email,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val copyInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = ::copyAddress,
                    interactionSource = copyInteraction,
                    modifier = Modifier.size(36.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Copy,
                        active = copied,
                        interactionSource = copyInteraction,
                        contentDescription = "Salin email",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 14.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val palette = rememberGlassPalette()
            val bugInteraction = remember { MutableInteractionSource() }
            val ideaInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = { emailSubject("Laporan bug") },
                interactionSource = bugInteraction,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.85.dp, palette.borderColor),
                pressedScale = 0.95f,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.BugReport,
                        interactionSource = bugInteraction,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Lapor bug", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            PastelClickableSurface(
                onClick = { emailSubject("Usulan fitur") },
                interactionSource = ideaInteraction,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.85.dp, palette.borderColor),
                pressedScale = 0.95f,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Lightbulb,
                        interactionSource = ideaInteraction,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Usul fitur", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            modifier = Modifier.padding(horizontal = 14.dp)
        )

        val supportRowInteraction = remember { MutableInteractionSource() }
        PastelClickableSurface(
            onClick = {
                if (onOpenSupportScreen != null) {
                    onOpenSupportScreen()
                } else {
                    uriHandler.openUri("https://sociabuzz.com/karisyono/tribe")
                }
            },
            interactionSource = supportRowInteraction,
            shape = RoundedCornerShape(0.dp),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            pressedScale = 0.99f,
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Favorite,
                    interactionSource = supportRowInteraction,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    strings.t("Dukung YonSound", "Support YonSound"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Icon(YonsoundIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}


@Composable
internal fun SupportDeveloperDialog(
    onSupport: () -> Unit,
    onDismiss: () -> Unit
) {
    val metrics = LocalYonsoundMetrics.current
    val compact = metrics.isCompactHeight
    val scrollState = rememberScrollState()
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(
                    horizontal = if (compact) 20.dp else 24.dp,
                    vertical = if (compact) 16.dp else 24.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)
        ) {
            // Glowing Vinyl-Wave emblem + Wordmark lockup
            Box(
                modifier = Modifier
                    .size(if (compact) 56.dp else 72.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = CircleShape,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    )
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            )
                        )
                    )
                    .border(
                        width = 1.2.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.72f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 48.dp else 64.dp)
                )
            }

            YonsoundWordmark(width = if (compact) 118.dp else 134.dp)

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.border(
                    width = 0.85.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    shape = CircleShape
                )
            ) {
                Text(
                    text = "Bebas Iklan · Open Source",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Dukung Perjalanan YonSound",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "YonSound dibuat dan dirawat secara independen supaya pengalaman mendengarkan musikmu tetap bersih, tenang, dan tanpa iklan. Dukunganmu sangat berarti untuk pengembangan fitur berikutnya!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(2.dp))

            val supportInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onSupport,
                interactionSource = supportInteraction,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .pressBounceScale(supportInteraction, pressedScale = 0.96f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Favorite,
                    active = true,
                    interactionSource = supportInteraction,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Traktir Kopi via Saweria",
                    fontWeight = FontWeight.Bold
                )
            }

            val dismissInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onDismiss,
                interactionSource = dismissInteraction,
                modifier = Modifier.pressBounceScale(dismissInteraction, pressedScale = 0.95f)
            ) {
                Text(
                    text = "Lain kali",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

