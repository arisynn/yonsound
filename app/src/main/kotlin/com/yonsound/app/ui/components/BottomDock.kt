@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.components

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
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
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
import com.yonsound.app.R
import com.yonsound.app.ui.home.YonsoundTab
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.floatingGlassDock
import com.yonsound.app.ui.theme.isDarkSurface
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.rememberGlassPalette

@Composable
internal fun FloatingGlassNavigationBar(
    currentTab: YonsoundTab,
    onSelectTab: (YonsoundTab) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val dockShape = RoundedCornerShape(24.dp)
    val haptics = LocalHapticFeedback.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val tabs = YonsoundTab.entries
    val selectedIndex = currentTab.ordinal.coerceIn(0, tabs.lastIndex)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .floatingGlassDock(
                shape = dockShape,
                borderWidth = 1.dp,
                elevation = 10.dp
            )
    ) {
        val density = LocalDensity.current
        var innerWidthPx by remember { mutableIntStateOf(0) }
        val spacing = 4.dp
        val totalWidthDp = with(density) { innerWidthPx.toDp() }
        val itemWidth = if (innerWidthPx > 0) {
            ((totalWidthDp - spacing * (tabs.size - 1)) / tabs.size).coerceAtLeast(1.dp)
        } else 0.dp
        val animatedTabIndex by animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = if (animEnabled) {
                spring(dampingRatio = 0.78f, stiffness = 380f)
            } else {
                tween(0)
            },
            label = "nav_sliding_pill"
        )
        val indicatorOffset = (itemWidth + spacing) * animatedTabIndex

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 5.dp, vertical = 4.dp)
                .onSizeChanged { innerWidthPx = it.width }
        ) {
            if (innerWidthPx > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(
                            width = 0.85.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(18.dp)
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = currentTab == tab
                    val tabLabel = tab.label(strings)
                    val interactionSource = remember { MutableInteractionSource() }
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(200),
                        label = "nav_fg_${tab.name}"
                    )

                    PastelClickableSurface(
                        onClick = {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectTab(tab)
                        },
                        interactionSource = interactionSource,
                        shape = RoundedCornerShape(18.dp),
                        color = Color.Transparent,
                        contentColor = contentColor,
                        pressedScale = 0.94f,
                        role = androidx.compose.ui.semantics.Role.Tab,
                        modifier = Modifier
                            .semantics { this.selected = selected }
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 5.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = tab.dualIcon,
                                active = selected,
                                interactionSource = interactionSource,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            ProvideClampedFontScale(1.12f) {
                                Text(
                                    text = tabLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompactUnifiedBottomDock(
    currentTab: YonsoundTab,
    playback: PlaybackState,
    isResolving: Boolean,
    onExpandDock: () -> Unit,
    onQuickRightAction: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val track = playback.currentTrack ?: return
    val strings = LocalYonsoundStrings.current
    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeOffsetX = remember { Animatable(0f) }
    val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
    val targetProgress = if (effectiveDurationMs > 0L) {
        (playback.positionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(260),
        label = "compact_dock_progress"
    )
    val rightTab = if (currentTab == YonsoundTab.SEARCH) YonsoundTab.HOME else YonsoundTab.SEARCH

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val dockCirclePalette = rememberGlassPalette(emphasized = true)
        val dockCircleIsDark = dockCirclePalette.isDark
        val dockCircleFill = dockCirclePalette.fillBase.copy(alpha = if (dockCircleIsDark) 0.90f else 0.92f)
        val dockCircleBorder = BorderStroke(
            width = 0.95.dp,
            brush = Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = if (dockCircleIsDark) 0.18f else 0.72f),
                0.45f to dockCirclePalette.borderColor.copy(alpha = 0.85f),
                1.0f to dockCirclePalette.borderColor.copy(alpha = 0.55f)
            )
        )
        val dockCircleShadowColor = if (dockCircleIsDark) {
            Color(0xFF060E18).copy(alpha = 0.40f)
        } else {
            Color(0xFF537596).copy(alpha = 0.18f)
        }
        // Left circular button: Active Tab (tap expands full dock)
        val leftDockInteraction = remember { MutableInteractionSource() }
        PastelClickableSurface(
            onClick = onExpandDock,
            interactionSource = leftDockInteraction,
            shape = CircleShape,
            color = dockCircleFill,
            contentColor = MaterialTheme.colorScheme.primary,
            border = dockCircleBorder,
            pressedScale = 0.91f,
            hapticOnTap = true,
            modifier = Modifier
                .size(46.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = dockCircleShadowColor,
                    spotColor = dockCircleShadowColor
                )
        ) {
            PressableDualStateIcon(
                icon = currentTab.dualIcon,
                active = true,
                interactionSource = leftDockInteraction,
                contentDescription = strings.t("Buka navigasi", "Expand navigation"),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }

        // Center slim Mini-Player capsule (Play/Pause + Next consistent with normal Mini-Player)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .pressBounceClickable(pressedScale = 0.98f, onClick = onOpenPlayer)
                .floatingGlassDock(shape = RoundedCornerShape(24.dp), borderWidth = 1.dp, elevation = 10.dp)
                .pointerInput(track.id) {
                    var totalDragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDragX = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            totalDragX += dragAmount
                            scope.launch { swipeOffsetX.snapTo((totalDragX * 0.4f).coerceIn(-56f, 56f)) }
                        },
                        onDragEnd = {
                            when {
                                totalDragX < -64f -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNext()
                                }
                                totalDragX > 64f -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPrevious()
                                }
                            }
                            totalDragX = 0f
                            scope.launch {
                                swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium))
                            }
                        },
                        onDragCancel = {
                            totalDragX = 0f
                            scope.launch { swipeOffsetX.animateTo(0f) }
                        }
                    )
                }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (isResolving || playback.status == PlaybackStatus.BUFFERING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                } else {
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 7.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TrackArtwork(
                        url = track.thumbnailUrl,
                        contentDescription = track.title,
                        modifier = Modifier.size(34.dp),
                        cornerRadius = 10.dp,
                        decodeSizePx = 128
                    )
                    ProvideClampedFontScale(1.12f) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer { translationX = swipeOffsetX.value * 0.45f },
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val compactPlayInteraction = remember { MutableInteractionSource() }
                    val compactNextInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onTogglePlay,
                        interactionSource = compactPlayInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.9f,
                        hapticOnTap = true,
                        modifier = Modifier.size(32.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = if (isPlaying) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                            active = true,
                            interactionSource = compactPlayInteraction,
                            contentDescription = if (isPlaying) strings.pause else strings.play,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    PastelClickableSurface(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        interactionSource = compactNextInteraction,
                        shape = CircleShape,
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        pressedScale = 0.88f,
                        modifier = Modifier.size(30.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.SkipNext,
                            interactionSource = compactNextInteraction,
                            contentDescription = strings.t("Lagu berikutnya", "Next song"),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Right circular button: Search (or Home when already on Search)
        val rightDockInteraction = remember { MutableInteractionSource() }
        PastelClickableSurface(
            onClick = onQuickRightAction,
            interactionSource = rightDockInteraction,
            shape = CircleShape,
            color = dockCircleFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = dockCircleBorder,
            pressedScale = 0.91f,
            hapticOnTap = true,
            modifier = Modifier
                .size(46.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = dockCircleShadowColor,
                    spotColor = dockCircleShadowColor
                )
        ) {
            PressableDualStateIcon(
                icon = rightTab.dualIcon,
                active = false,
                interactionSource = rightDockInteraction,
                contentDescription = rightTab.label(strings),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}


// =============================================================================
// 4. MINI PLAYER & FULL NOW PLAYING SCREEN
// =============================================================================

@Composable
internal fun MiniPlayerBar(
    playback: PlaybackState,
    isResolving: Boolean,
    onOpen: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val track = playback.currentTrack ?: return
    val isPlaying = playback.status == PlaybackStatus.PLAYING
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    var miniNavForward by remember { mutableStateOf(true) }

    val effectiveDurationMs = if (playback.durationMs > 0L) playback.durationMs else track.durationMs.coerceAtLeast(0L)
    val targetProgress = if (effectiveDurationMs > 0L) {
        (playback.positionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 280),
        label = "mini_progress"
    )

    // Spinning miniature vinyl disc with smooth motor spin-up & coast-down inertia + dt clamp
    var miniVinylAngle by remember { mutableFloatStateOf(0f) }
    var miniAngularVel by remember { mutableFloatStateOf(0f) }
    val miniMotorActive = isPlaying || miniAngularVel > 0.4f
    LaunchedEffect(miniMotorActive, animEnabled) {
        if (!animEnabled) {
            miniAngularVel = 0f
            return@LaunchedEffect
        }
        if (!miniMotorActive) return@LaunchedEffect
        var lastFrameNs = 0L
        while (true) {
            val stop = withFrameNanos { frameNs ->
                if (lastFrameNs != 0L) {
                    val dtSec = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    val targetVel = if (latestIsPlaying) 64f else 0f
                    val tau = if (targetVel > miniAngularVel) 0.22f else 0.30f
                    miniAngularVel += (targetVel - miniAngularVel) * (1f - exp(-dtSec / tau))
                    if (!latestIsPlaying && miniAngularVel < 0.4f) miniAngularVel = 0f
                    miniVinylAngle = (miniVinylAngle + dtSec * miniAngularVel) % 360f
                }
                lastFrameNs = frameNs
                !latestIsPlaying && miniAngularVel <= 0.4f
            }
            if (stop) break
        }
    }

    // YonSound emblem disc peeks smoothly out from behind album sleeve when playing,
    // and retracts 100% completely behind the cover (0 px visible) when paused/idle.
    val vinylPeekOffset by animateDpAsState(
        targetValue = if (isPlaying) 20.dp else 3.dp,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(0)
        },
        label = "mini_vinyl_peek"
    )
    val vinylPeekAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = if (animEnabled) tween(if (isPlaying) 180 else 140) else tween(0),
        label = "mini_vinyl_alpha"
    )
    val vinylPeekScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.82f,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(0)
        },
        label = "mini_vinyl_scale"
    )
    val sleeveContainerWidth by animateDpAsState(
        targetValue = if (isPlaying) 54.dp else 40.dp,
        animationSpec = if (animEnabled) {
            spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(0)
        },
        label = "mini_sleeve_width"
    )

    // Visual horizontal drag follow-through for swipe Next / Previous
    val swipeOffsetX = remember { Animatable(0f) }

    // Morphing play/pause corner radius (circle when paused -> rounded squircle when playing)
    val playBtnCorner by animateDpAsState(
        targetValue = if (isPlaying) 11.dp else 19.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "mini_play_corner"
    )

    val capsuleShape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .pressBounceClickable(pressedScale = 0.982f, onClick = onOpen)
            .floatingGlassDock(
                shape = capsuleShape,
                borderWidth = 1.dp,
                elevation = 10.dp
            )
            .pointerInput(track.id) {
                var totalDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        totalDragX += dragAmount
                        val damped = (totalDragX * 0.45f).coerceIn(-68f, 68f)
                        scope.launch { swipeOffsetX.snapTo(damped) }
                    },
                    onDragEnd = {
                        when {
                            totalDragX < -72f -> {
                                miniNavForward = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNext()
                            }
                            totalDragX > 72f -> {
                                miniNavForward = false
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPrevious()
                            }
                        }
                        totalDragX = 0f
                        scope.launch {
                            swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                        }
                    },
                    onDragCancel = {
                        totalDragX = 0f
                        scope.launch {
                            swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                        }
                    }
                )
            }
    ) {
        Column {
            if (isResolving || playback.status == PlaybackStatus.BUFFERING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
            } else {
                LinearProgressIndicator(
                    progress = { smoothProgress },
                    modifier = Modifier.fillMaxWidth().height(2.5.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Miniature sleeve + peeking spinning YonSound emblem disc (hidden 100% when paused)
                Box(modifier = Modifier.size(width = sleeveContainerWidth, height = 42.dp)) {
                    if (vinylPeekAlpha > 0.005f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = vinylPeekOffset)
                                .size(34.dp)
                                .graphicsLayer {
                                    alpha = vinylPeekAlpha
                                    scaleX = vinylPeekScale
                                    scaleY = vinylPeekScale
                                    rotationZ = miniVinylAngle
                                }
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(Color(0xFF244666), Color(0xFF14283C), Color(0xFF0A131E))
                                    )
                                )
                                .border(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.brand_monogram),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = 1.48f
                                        scaleY = 1.48f
                                    }
                            )
                        }
                    }
                    Box(modifier = Modifier.align(Alignment.CenterStart)) {
                        ArtworkThumb(url = track.thumbnailUrl, sizeDp = 40)
                    }
                }

                // Animated track title & artist following horizontal swipe drag
                ProvideClampedFontScale(1.14f) {
                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            YonsoundMotion.directionalSlideTransition(forward = miniNavForward)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { translationX = swipeOffsetX.value * 0.55f },
                        label = "mini_track_info"
                    ) { active ->
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AnimatedVisibility(
                                    visible = isPlaying,
                                    enter = expandHorizontally(tween(200)) + fadeIn(tween(180)),
                                    exit = shrinkHorizontally(tween(180)) + fadeOut(tween(150))
                                ) {
                                    AnimatedEqualizerBars(isPlaying = true)
                                }
                                Text(
                                    active.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                active.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Controls: Morphing Play/Pause + Next (100% consistent with CompactUnifiedBottomDock; swipe right for Previous)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val miniPlayInteraction = remember { MutableInteractionSource() }
                    val miniNextInteraction = remember { MutableInteractionSource() }
                    val isDarkTheme = MaterialTheme.colorScheme.background.isDarkSurface()
                    PastelClickableSurface(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTogglePlay()
                        },
                        interactionSource = miniPlayInteraction,
                        shape = RoundedCornerShape(playBtnCorner),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        border = BorderStroke(
                            width = 1.dp,
                            color = Color.White.copy(alpha = if (isDarkTheme) 0.18f else 0.35f)
                        ),
                        pressedScale = 0.90f,
                        modifier = Modifier.size(38.dp)
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                (fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.78f)) togetherWith
                                    (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.78f))
                            },
                            label = "mini_play_icon"
                        ) { playing ->
                            PressableDualStateIcon(
                                icon = if (playing) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                                active = true,
                                interactionSource = miniPlayInteraction,
                                contentDescription = if (playing) "Jeda" else "Putar",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    PastelClickableSurface(
                        onClick = {
                            miniNavForward = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        },
                        interactionSource = miniNextInteraction,
                        shape = CircleShape,
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        pressedScale = 0.88f,
                        modifier = Modifier.size(38.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.SkipNext,
                            interactionSource = miniNextInteraction,
                            contentDescription = "Lagu berikutnya",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

