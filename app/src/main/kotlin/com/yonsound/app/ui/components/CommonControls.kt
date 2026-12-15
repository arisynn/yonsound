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
import com.yonsound.app.audio.AudioOutputControlCard
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette

@Composable
internal fun QueueSheetContent(
    playback: PlaybackState,
    flags: EngineFlags,
    onPlayIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onSelectMood: (RadioMood) -> Unit,
    onSelectQueueMoodChip: (QueueMoodChip) -> Unit = {},
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Antrean & Radio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val activeNativeLabel = flags.activeMoodChipId?.let { id ->
                    flags.availableMoodChips.firstOrNull { it.id == id }?.label
                }
                Text(
                    if (flags.isRadioActive) "Autoplay aktif · ${activeNativeLabel ?: flags.radioMood.label}" else "Autoplay nonaktif",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Switch(checked = flags.isRadioActive, onCheckedChange = onToggleAutoplay)
                if (playback.queue.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text("Bersihkan") }
                }
            }
        }

        AnimatedVisibility(
            visible = flags.isRadioActive,
            enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180, easing = YonsoundMotion.EmphasizedAccelerate)) + fadeOut(tween(150))
        ) {
            Column {
                Spacer(Modifier.height(8.dp))
                val nativeChips = remember(flags.availableMoodChips) {
                    flags.availableMoodChips.filterNot { chip ->
                        chip.playlistId?.startsWith("RDAMVM") == true ||
                            chip.id == "chip_semua" ||
                            chip.id == "chip_all"
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(RadioMood.entries.toList(), key = { it.name }) { mood ->
                        FilterChip(
                            selected = flags.activeMoodChipId == null && flags.radioMood == mood,
                            onClick = { onSelectMood(mood) },
                            label = { Text(mood.label) }
                        )
                    }
                    if (nativeChips.isNotEmpty()) {
                        items(nativeChips, key = { "sheet_ytchip_${it.id}" }) { chip ->
                            FilterChip(
                                selected = flags.activeMoodChipId == chip.id,
                                onClick = { onSelectQueueMoodChip(chip) },
                                label = { Text(chip.label) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(playback.queue, key = { idx, item -> "sheet_q_${idx}_${item.id}" }) { idx, item ->
                val isCurrent = idx == playback.currentIndex
                val queueItemShape = RoundedCornerShape(15.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .pressBounceClickable(pressedScale = 0.978f) { onPlayIndex(idx) }
                        .liquidGlass(
                            shape = queueItemShape,
                            emphasized = isCurrent,
                            tintedAccent = if (isCurrent) MaterialTheme.colorScheme.primary else null,
                            borderWidth = if (isCurrent) 1.1.dp else 0.75.dp
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ArtworkThumb(item.thumbnailUrl, 40)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isCurrent) {
                                AnimatedEqualizerBars(isPlaying = playback.status == PlaybackStatus.PLAYING)
                            }
                            Text(
                                item.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                        Text(item.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    IconButton(onClick = { onRemoveIndex(idx) }) {
                        Icon(YonsoundIcons.Delete, contentDescription = "Hapus dari antrean")
                    }
                }
            }
        }
    }
}

internal fun AudioQuality.shortLabel(): String = when (this) {
    AudioQuality.LOW -> "Hemat"
    AudioQuality.MEDIUM -> "Sedang"
    AudioQuality.HIGH -> "Tinggi"
    AudioQuality.BEST -> "Terbaik"
}

internal fun AudioQuality.honestBitrateLabel(strings: YonsoundStrings): String = when (this) {
    AudioQuality.LOW -> strings.t("Hingga 64 kbps", "Up to 64 kbps")
    AudioQuality.MEDIUM -> strings.t("Hingga 128 kbps", "Up to 128 kbps")
    AudioQuality.HIGH -> strings.t("Tinggi (~160 kbps)", "High (~160 kbps)")
    AudioQuality.BEST -> strings.t("Tertinggi tersedia", "Highest available")
}

internal fun AudioQuality.displayLabel(strings: YonsoundStrings? = null): String = when (this) {
    AudioQuality.LOW -> strings?.t("Hingga 64 kbps", "Up to 64 kbps") ?: "Hingga 64 kbps"
    AudioQuality.MEDIUM -> strings?.t("Hingga 128 kbps", "Up to 128 kbps") ?: "Hingga 128 kbps"
    AudioQuality.HIGH -> strings?.t("Tinggi (~160 kbps)", "High (~160 kbps)") ?: "Tinggi (~160 kbps)"
    AudioQuality.BEST -> strings?.t("Tertinggi tersedia", "Highest available") ?: "Tertinggi tersedia"
}

@Composable
internal fun <T> SegmentedOptionBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(shape = RoundedCornerShape(14.dp), borderWidth = 0.85.dp)
    ) {
        val density = LocalDensity.current
        var innerWidthPx by remember { mutableIntStateOf(0) }
        val spacing = 4.dp
        val count = options.size.coerceAtLeast(1)
        val totalWidthDp = with(density) { innerWidthPx.toDp() }
        val itemWidth = if (innerWidthPx > 0) {
            ((totalWidthDp - spacing * (count - 1)) / count).coerceAtLeast(1.dp)
        } else 0.dp
        val animatedOptIndex by animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = if (animEnabled) {
                spring(dampingRatio = 0.78f, stiffness = 400f)
            } else {
                tween(0)
            },
            label = "segmented_sliding_pill"
        )
        val pillOffset = (itemWidth + spacing) * animatedOptIndex

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(4.dp)
                .onSizeChanged { innerWidthPx = it.width }
        ) {
            // Sliding active pill indicator (exact 1-segment width!)
            if (innerWidthPx > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = pillOffset)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    val optInteraction = remember { MutableInteractionSource() }
                    val fgColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(200),
                        label = "seg_fg_$label"
                    )
                    PastelClickableSurface(
                        onClick = {
                            if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        },
                        interactionSource = optInteraction,
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Transparent,
                        contentColor = fgColor,
                        pressedScale = 0.95f,
                        role = androidx.compose.ui.semantics.Role.Tab,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .fillMaxHeight()
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AudioQualityRow(title: String, selected: AudioQuality, onSelect: (AudioQuality) -> Unit) {
    val strings = LocalYonsoundStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    active = selected != AudioQuality.LOW,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            Text(
                selected.honestBitrateLabel(strings),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SegmentedOptionBar(
            options = AudioQuality.entries.map { q ->
                q to when (q) {
                    AudioQuality.LOW -> strings.qualityLow
                    AudioQuality.MEDIUM -> strings.qualityMedium
                    AudioQuality.HIGH -> strings.qualityHigh
                    AudioQuality.BEST -> strings.qualityBest
                }
            },
            selected = selected,
            onSelect = onSelect
        )
        Text(
            text = strings.t(
                "Bitrate aktual mengikuti kualitas tertinggi yang tersedia dari server.",
                "Actual bitrate follows the highest stream available from the server."
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        )
    }
}

@Composable
internal fun LocalAudioQualityRow(track: TrackItem) {
    val strings = LocalYonsoundStrings.current
    val primaryBadge = remember(track.audioFormat, track.bitrateKbps, track.sampleRateHz, strings) {
        val parts = buildList {
            track.audioFormat?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()?.let(::add)
            track.bitrateKbps?.takeIf { it > 0 }?.let { add("$it kbps") }
        }
        if (parts.isNotEmpty()) {
            parts.joinToString(" · ")
        } else {
            val sr = track.sampleRateHz?.takeIf { it > 0 }?.let { hz ->
                val khz = hz / 1000.0
                if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(java.util.Locale.US, "%.1f kHz", khz)
            }
            sr ?: strings.t("File asli", "Original")
        }
    }
    val sampleRateLabel = remember(track.sampleRateHz, track.audioFormat, track.bitrateKbps) {
        val hasPrimary = !track.audioFormat.isNullOrBlank() || (track.bitrateKbps ?: 0) > 0
        if (!hasPrimary) return@remember null
        track.sampleRateHz?.takeIf { it > 0 }?.let { hz ->
            val khz = hz / 1000.0
            if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(java.util.Locale.US, "%.1f kHz", khz)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.AudioQuality,
                active = true,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = strings.audioQuality,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = strings.localFile,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = primaryBadge,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (sampleRateLabel != null) {
                Text(
                    text = sampleRateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun ListSettingRow(
    title: String,
    value: String,
    expanded: Boolean,
    leadingDualIcon: DualStateIcon? = null,
    leadingActive: Boolean = expanded,
    onClick: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "setting_chevron_rot"
    )
    val rowInteraction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = rowInteraction,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.985f,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingDualIcon != null) {
                PressableDualStateIcon(
                    icon = leadingDualIcon,
                    active = leadingActive,
                    interactionSource = rowInteraction,
                    contentDescription = null,
                    tint = if (leadingActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Icon(
                YonsoundIcons.ChevronDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotation }
            )
        }
    }
}

@Composable
internal fun EqualizerControls(
    flags: EngineFlags,
    onSelectEqPreset: (EqPreset) -> Unit,
    onChangeEqBand: (Int, Int) -> Unit,
    onExpanded: () -> Unit = {}
) {
    var expanded by rememberSaveable { mutableStateOf(flags.eqBandLevelsMb.any { it != 0 }) }
    val eqPresets = listOf(EqPreset.FLAT, EqPreset.WARM_VINYL, EqPreset.BASS_BOOST, EqPreset.VOCAL)
    val bandLabels = listOf("60Hz", "230Hz", "910Hz", "3.6k", "14k")

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ListSettingRow(
            title = "Equalizer",
            value = flags.eqPreset.label,
            expanded = expanded,
            leadingDualIcon = YonsoundIcons.Dual.Equalizer,
            leadingActive = expanded || flags.eqPreset != EqPreset.FLAT
        ) {
            val next = !expanded
            expanded = next
            if (next) onExpanded()
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(200, easing = YonsoundMotion.EmphasizedAccelerate)) + fadeOut(tween(150))
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(eqPresets, key = { it.name }) { preset ->
                        val active = flags.eqPreset == preset
                        val presetInteraction = remember { MutableInteractionSource() }
                        val presetBg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            animationSpec = tween(210),
                            label = "eq_preset_bg_${preset.name}"
                        )
                        val presetFg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = tween(210),
                            label = "eq_preset_fg_${preset.name}"
                        )
                        PastelClickableSurface(
                            onClick = { onSelectEqPreset(preset) },
                            interactionSource = presetInteraction,
                            shape = RoundedCornerShape(10.dp),
                            color = presetBg,
                            contentColor = presetFg,
                            pressedScale = 0.93f
                        ) {
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        bandLabels.forEachIndexed { idx, freq ->
                            val levelMb = flags.eqBandLevelsMb.getOrElse(idx) { 0 }
                            val smoothLevel by animateFloatAsState(
                                targetValue = levelMb.toFloat(),
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
                                label = "eq_band_glide_$idx"
                            )
                            val dbVal = smoothLevel / 100f
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    freq,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(42.dp)
                                )
                                Slider(
                                    value = smoothLevel,
                                    onValueChange = { onChangeEqBand(idx, it.toInt()) },
                                    valueRange = -600f..600f,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (dbVal >= 0f) "+%.1f".format(dbVal) else "%.1f".format(dbVal),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(38.dp)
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
internal fun AudioControlsSheetContent(
    currentTrack: TrackItem?,
    flags: EngineFlags,
    onSelectQuality: (AudioQuality) -> Unit,
    onToggleNormalizeAudio: (Boolean) -> Unit,
    onSelectEqPreset: (EqPreset) -> Unit,
    onChangeEqBand: (Int, Int) -> Unit,
    onSelectPreferredAudioDevice: (Int?) -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val scrollState = rememberScrollState()
    val sheetScope = rememberCoroutineScope()
    var eqCardTopPx by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(strings.audioControls, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            AnimatedVisibility(
                visible = flags.eqPreset != EqPreset.FLAT,
                enter = scaleIn(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium), initialScale = 0.8f) + fadeIn(tween(160)),
                exit = scaleOut(tween(130), targetScale = 0.8f) + fadeOut(tween(130))
            ) {
                PastelClickableSurface(
                    onClick = { onSelectEqPreset(EqPreset.FLAT) },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    pressedScale = 0.93f
                ) {
                    Text(
                        "Reset EQ",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 1. Output Audio (single clean Blue Mist dialog, zero OS popup overlap)
        AudioOutputControlCard(
            currentTrack = currentTrack,
            preferredAudioDeviceId = flags.preferredAudioDeviceId,
            onSelectPreferredAudioDevice = onSelectPreferredAudioDevice
        )

        // 2. Equalizer (collapsible 5-band + presets)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { eqCardTopPx = it.positionInParent().y.toInt() }
                .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            EqualizerControls(
                flags = flags,
                onSelectEqPreset = onSelectEqPreset,
                onChangeEqBand = onChangeEqBand,
                onExpanded = {
                    sheetScope.launch {
                        delay(140L)
                        val target = (eqCardTopPx - 16).coerceIn(0, scrollState.maxValue)
                        scrollState.animateScrollTo(target, tween(280, easing = YonsoundMotion.EmphasizedDecelerate))
                    }
                }
            )
        }

        // 3. Normalisasi Volume (ReplayGain / LoudnessEnhancer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.VolumeNormalize,
                active = flags.normalizeAudio,
                contentDescription = null,
                tint = if (flags.normalizeAudio) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = strings.volumeNormalization,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = flags.normalizeAudio,
                onCheckedChange = onToggleNormalizeAudio
            )
        }

        // 4. Kualitas Audio (adaptif: file lokal tampilkan kualitas asli, streaming tampilkan pemilih bitrate)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (currentTrack?.isLocal == true) {
                LocalAudioQualityRow(track = currentTrack)
            } else {
                AudioQualityRow(strings.streamingQuality, flags.preferredQuality, onSelectQuality)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
internal fun SleepQuickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val chipInteraction = remember { MutableInteractionSource() }
    val palette = rememberGlassPalette()
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else palette.fillBase,
        animationSpec = tween(210),
        label = "sleep_chip_bg_$label"
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(210),
        label = "sleep_chip_fg_$label"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else palette.borderColor,
        animationSpec = tween(210),
        label = "sleep_chip_border_$label"
    )
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = chipInteraction,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(0.85.dp, borderColor),
        pressedScale = 0.93f
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
internal fun AddToPlaylistSheet(
    track: TrackItem,
    playlists: List<PlaylistItem>,
    onSelectPlaylist: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(strings.addToPlaylist, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            track.title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onCreateNew, modifier = Modifier.fillMaxWidth()) {
            Icon(YonsoundIcons.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(strings.t("Buat playlist", "New playlist"))
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(playlists, key = { "pick_${it.id}" }) { pl ->
                PlaylistCardRow(
                    title = pl.title,
                    subtitle = strings.songCount(pl.tracks.size),
                    thumbnailUrl = pl.thumbnailUrl,
                    onClick = { onSelectPlaylist(pl.id) }
                )
            }
        }
    }
}

@Composable
internal fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                val cancelInteraction = remember { MutableInteractionSource() }
                val okInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = onDismiss,
                    interactionSource = cancelInteraction,
                    modifier = Modifier.pressBounceScale(cancelInteraction, pressedScale = 0.94f)
                ) { Text(LocalYonsoundStrings.current.cancel) }
                Button(
                    onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                    enabled = text.isNotBlank(),
                    interactionSource = okInteraction,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.pressBounceScale(okInteraction, pressedScale = 0.95f)
                ) { Text(confirmText) }
            }
        }
    }
}

@Composable
internal fun SleepTimerDialog(
    activeEndsAtMs: Long?,
    sleepAtEndOfTrack: Boolean,
    onSelectMinutes: (Int?) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.SleepTimer,
                    active = activeEndsAtMs != null || sleepAtEndOfTrack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(strings.sleepTimer, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            val activeLabel = when {
                sleepAtEndOfTrack -> strings.endOfTrack
                activeEndsAtMs != null -> {
                    val minsLeft = ((activeEndsAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                    strings.t("$minsLeft menit lagi", "$minsLeft min left")
                }
                else -> strings.off
            }
            Text(
                activeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            val sleepPalette = rememberGlassPalette()
            val eotInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onSelectEndOfTrack,
                interactionSource = eotInteraction,
                shape = RoundedCornerShape(14.dp),
                color = if (sleepAtEndOfTrack) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f) else sleepPalette.fillBase,
                contentColor = if (sleepAtEndOfTrack) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    width = 0.85.dp,
                    color = if (sleepAtEndOfTrack) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else sleepPalette.borderColor
                ),
                pressedScale = 0.97f,
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(strings.endOfTrack, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (sleepAtEndOfTrack) {
                        Icon(YonsoundIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }

            listOf(listOf(15, 30), listOf(45, 60)).forEach { rowMinutes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowMinutes.forEach { mins ->
                        val chipInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { onSelectMinutes(mins) },
                            interactionSource = chipInteraction,
                            shape = RoundedCornerShape(14.dp),
                            color = sleepPalette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.85.dp, sleepPalette.borderColor),
                            pressedScale = 0.95f,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                strings.t("$mins mnt", "$mins min"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
            if (activeEndsAtMs != null || sleepAtEndOfTrack) {
                val offInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onSelectMinutes(null) },
                    interactionSource = offInteraction,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    pressedScale = 0.96f,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        strings.t("Matikan timer", "Turn off"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(vertical = 11.dp)
                    )
                }
            }
            val closeInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onDismiss,
                interactionSource = closeInteraction,
                modifier = Modifier
                    .align(Alignment.End)
                    .pressBounceScale(closeInteraction, pressedScale = 0.94f)
            ) { Text(strings.close) }
        }
    }
}
