/**
 * Expandable queue, smart radio mood selector, drag-to-reorder, swipe-to-remove, and undo banner
 * for [VinylNowPlayingScreen].
 *
 * Role: Renders [VinylQueuePanel] inside the Now Playing bottom sheet/dock.
 */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yonsound.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.TrackItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private enum class QueueDisplaySection { CURRENT, UPCOMING, PREVIOUS }

private data class QueueDisplayEntry(
    val originalIndex: Int,
    val rowKey: String,
    val track: TrackItem,
    val section: QueueDisplaySection
)

@Composable
internal fun VinylQueuePanel(
    playback: PlaybackState,
    flags: EngineFlags,
    playbackContextLabel: String,
    isPlaying: Boolean,
    isDark: Boolean,
    colors: BlueMistPlayerColors,
    queueListState: LazyListState,
    queueHeaderNestedScroll: NestedScrollConnection,
    onToggleAutoplay: (Boolean) -> Unit,
    onClearQueue: () -> Unit,
    onSelectMood: (RadioMood) -> Unit,
    onSelectQueueMoodChip: (QueueMoodChip) -> Unit,
    onPlayQueueRow: (String) -> Unit,
    onMoveQueueRow: (String, String) -> Unit,
    onRemoveQueueRow: (String) -> Unit,
    onPlayNextInQueue: (TrackItem) -> Unit,
    onAddToPlaylistTrack: (TrackItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onShowTrackInfo: (TrackItem) -> Unit,
    onUndoRemoveFromQueue: (String) -> Unit,
    onSaveQueueToPlaylist: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current
    val headerPalette = rememberGlassPalette()

    LaunchedEffect(Unit) {
        queueListState.scrollToItem(0)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 2-tier breathable header so context title always gets full room
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: Full-width title + compact Autoplay pill toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = playbackContextLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val autoplayBg by animateColorAsState(
                    targetValue = if (flags.isRadioActive) {
                        colors.accent.copy(alpha = if (isDark) 0.18f else 0.12f)
                    } else {
                        headerPalette.fillBase
                    },
                    animationSpec = tween(200),
                    label = "q_autoplay_pill_bg"
                )
                val autoplayBorder by animateColorAsState(
                    targetValue = if (flags.isRadioActive) {
                        colors.accent.copy(alpha = if (isDark) 0.42f else 0.30f)
                    } else {
                        headerPalette.borderColor
                    },
                    animationSpec = tween(200),
                    label = "q_autoplay_pill_border"
                )
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(autoplayBg)
                        .border(0.85.dp, autoplayBorder, CircleShape)
                        .toggleable(
                            value = flags.isRadioActive,
                            role = Role.Switch,
                            onValueChange = onToggleAutoplay
                        )
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.t("Autoplay", "Autoplay"),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (flags.isRadioActive) colors.accent else colors.textSecondary,
                        maxLines = 1
                    )
                    Box(
                        modifier = Modifier.size(width = 38.dp, height = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Switch(
                            checked = flags.isRadioActive,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.onAccent,
                                checkedTrackColor = colors.accent,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedTrackColor = colors.textSecondary.copy(alpha = if (isDark) 0.22f else 0.16f),
                                uncheckedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.scale(0.68f)
                        )
                    }
                }
            }

            // Row 2: Track count subtitle + uniform 32.dp action pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = buildString {
                        append(strings.songCount(playback.queue.size))
                        append(" · ")
                        append(if (flags.isRadioActive) strings.autoplayOn else strings.autoplayOff)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                if (playback.queue.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onSaveQueueToPlaylist != null) {
                            PastelClickableSurface(
                                onClick = onSaveQueueToPlaylist,
                                shape = CircleShape,
                                color = colors.accent.copy(alpha = if (isDark) 0.18f else 0.12f),
                                contentColor = colors.accent,
                                border = BorderStroke(
                                    width = 0.85.dp,
                                    color = colors.accent.copy(alpha = if (isDark) 0.36f else 0.26f)
                                ),
                                pressedScale = 0.94f,
                                hapticOnTap = true,
                                modifier = Modifier.height(32.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = YonsoundIcons.PlaylistAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = strings.t("Simpan", "Save"),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        val clearTint = MaterialTheme.colorScheme.error
                        PastelClickableSurface(
                            onClick = onClearQueue,
                            shape = CircleShape,
                            color = clearTint.copy(alpha = if (isDark) 0.16f else 0.09f),
                            contentColor = clearTint,
                            border = BorderStroke(
                                width = 0.85.dp,
                                color = clearTint.copy(alpha = if (isDark) 0.34f else 0.24f)
                            ),
                            pressedScale = 0.94f,
                            hapticOnTap = true,
                            modifier = Modifier.height(32.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.Delete,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = strings.t("Bersihkan", "Clear"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = flags.isRadioActive,
            enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180, easing = YonsoundMotion.EmphasizedAccelerate)) + fadeOut(tween(150))
        ) {
            val nativeChips = remember(flags.availableMoodChips) {
                flags.availableMoodChips.filterNot { chip ->
                    chip.playlistId?.startsWith("RDAMVM") == true ||
                        chip.id == "chip_semua" ||
                        chip.id == "chip_all"
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(RadioMood.entries.toList(), key = { it.name }) { mood ->
                    val sel = flags.activeMoodChipId == null && flags.radioMood == mood
                    val moodInteraction = remember { MutableInteractionSource() }
                    val moodPalette = rememberGlassPalette()
                    val chipBg by animateColorAsState(
                        targetValue = if (sel) colors.accent else moodPalette.fillBase,
                        animationSpec = tween(220),
                        label = "mood_bg_${mood.name}"
                    )
                    val chipFg by animateColorAsState(
                        targetValue = if (sel) colors.onAccent else colors.textPrimary,
                        animationSpec = tween(220),
                        label = "mood_fg_${mood.name}"
                    )
                    val chipBorder by animateColorAsState(
                        targetValue = if (sel) {
                            Color.White.copy(alpha = if (isDark) 0.25f else 0.55f)
                        } else {
                            moodPalette.borderColor
                        },
                        animationSpec = tween(220),
                        label = "mood_border_${mood.name}"
                    )
                    PastelClickableSurface(
                        onClick = { onSelectMood(mood) },
                        interactionSource = moodInteraction,
                        shape = RoundedCornerShape(12.dp),
                        color = chipBg,
                        contentColor = chipFg,
                        border = BorderStroke(
                            width = if (sel) 1.dp else 0.85.dp,
                            color = chipBorder
                        ),
                        pressedScale = 0.94f
                    ) {
                        Text(
                            text = localizedRadioMoodLabel(mood, strings),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
                if (nativeChips.isNotEmpty()) {
                    items(nativeChips, key = { "ytchip_${it.id}" }) { chip ->
                        val sel = flags.activeMoodChipId == chip.id
                        val chipInteraction = remember { MutableInteractionSource() }
                        val moodPalette = rememberGlassPalette()
                        val chipBg by animateColorAsState(
                            targetValue = if (sel) colors.accent else moodPalette.fillBase,
                            animationSpec = tween(220),
                            label = "ytchip_bg_${chip.id}"
                        )
                        val chipFg by animateColorAsState(
                            targetValue = if (sel) colors.onAccent else colors.textPrimary,
                            animationSpec = tween(220),
                            label = "ytchip_fg_${chip.id}"
                        )
                        val chipBorder by animateColorAsState(
                            targetValue = if (sel) {
                                Color.White.copy(alpha = if (isDark) 0.25f else 0.55f)
                            } else {
                                moodPalette.borderColor
                            },
                            animationSpec = tween(220),
                            label = "ytchip_border_${chip.id}"
                        )
                        PastelClickableSurface(
                            onClick = { onSelectQueueMoodChip(chip) },
                            interactionSource = chipInteraction,
                            shape = RoundedCornerShape(12.dp),
                            color = chipBg,
                            contentColor = chipFg,
                            border = BorderStroke(
                                width = if (sel) 1.dp else 0.85.dp,
                                color = chipBorder
                            ),
                            pressedScale = 0.94f
                        ) {
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = flags.isRadioRefreshing,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(140)) + fadeOut(tween(140))
        ) {
            LinearProgressIndicator(
                color = colors.accent,
                trackColor = colors.accent.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp)
                    .height(3.dp)
                    .clip(CircleShape)
            )
        }

        if (flags.radioRefillFailed) {
            Text(
                text = strings.t("Rekomendasi belum tersedia", "Recommendations unavailable"),
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }

        var draggingKey by remember { mutableStateOf<String?>(null) }
        var draggingQueueIdx by remember { mutableStateOf<Int?>(null) }
        var dragOffsetY by remember { mutableFloatStateOf(0f) }
        var activeDragRootY by remember { mutableStateOf<Float?>(null) }
        var listTopRootY by remember { mutableFloatStateOf(0f) }
        var listBottomRootY by remember { mutableFloatStateOf(0f) }
        var pendingUndoRemoval by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(pendingUndoRemoval) {
            if (pendingUndoRemoval != null) {
                delay(4000L)
                pendingUndoRemoval = null
            }
        }
        val density = LocalDensity.current
        val defaultRowStepPx = with(density) { 68.dp.toPx() }
        val autoScrollZonePx = with(density) { 56.dp.toPx() }
        val autoScrollMaxPxPerSec = with(density) { 420.dp.toPx() }
        val latestQueue by rememberUpdatedState(playback.queue)
        val latestCurrentIndex by rememberUpdatedState(playback.currentIndex)
        val queueRowKeys = remember(playback.queue, playback.queueOccurrenceIds) {
            playback.queue.mapIndexed { index, song ->
                playback.queueOccurrenceIds.getOrNull(index) ?: "legacy_${index}_${song.id}"
            }
        }
        val currentEntry = remember(playback.queue, playback.currentIndex, queueRowKeys) {
            val idx = playback.currentIndex
            if (idx in playback.queue.indices) {
                QueueDisplayEntry(idx, queueRowKeys[idx], playback.queue[idx], QueueDisplaySection.CURRENT)
            } else null
        }
        val upcomingEntries = remember(playback.queue, playback.currentIndex, queueRowKeys) {
            val range = if (playback.currentIndex in playback.queue.indices) {
                (playback.currentIndex + 1)..playback.queue.lastIndex
            } else {
                playback.queue.indices
            }
            range.map { idx ->
                QueueDisplayEntry(idx, queueRowKeys[idx], playback.queue[idx], QueueDisplaySection.UPCOMING)
            }
        }
        val previousEntries = remember(playback.queue, playback.currentIndex, queueRowKeys) {
            if (playback.currentIndex > 0 && playback.currentIndex in playback.queue.indices) {
                ((playback.currentIndex - 1) downTo 0).map { idx ->
                    QueueDisplayEntry(idx, queueRowKeys[idx], playback.queue[idx], QueueDisplaySection.PREVIOUS)
                }
            } else emptyList()
        }
        val upcomingKeys = remember(upcomingEntries) { upcomingEntries.map { it.rowKey } }
        val latestKeys by rememberUpdatedState(queueRowKeys)
        val latestUpcomingKeys by rememberUpdatedState(upcomingKeys)
        LaunchedEffect(upcomingKeys) {
            val moving = draggingKey ?: return@LaunchedEffect
            val position = upcomingKeys.indexOf(moving)
            if (position < 0) {
                draggingKey = null
                draggingQueueIdx = null
                dragOffsetY = 0f
                activeDragRootY = null
            } else draggingQueueIdx = position
        }

        fun currentRowStridePx(): Float {
            val info = queueListState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return defaultRowStepPx
            val avgSize = visible.sumOf { it.size }.toFloat() / visible.size
            return (avgSize + info.mainAxisItemSpacing).coerceAtLeast(40f)
        }

        fun handleVerticalReorderDrag(dragDeltaY: Float) {
            val moving = draggingKey ?: return
            val reorderSlice = latestUpcomingKeys
            if (draggingQueueIdx == null || reorderSlice.size <= 1) return
            val stepPx = currentRowStridePx()
            dragOffsetY += dragDeltaY
            val swapThreshold = stepPx * 0.52f
            // Restrict reordering cleanly inside the upcoming slice using original occurrence keys.
            if (kotlin.math.abs(dragOffsetY) >= swapThreshold) {
                val neighbours = reorderSlice.filterNot { it == moving }
                if (neighbours.size == reorderSlice.size) return
                while (kotlin.math.abs(dragOffsetY) >= swapThreshold) {
                    val cur = draggingQueueIdx ?: return
                    val down = dragOffsetY > 0
                    val target = neighbours.getOrNull(if (down) cur else cur - 1) ?: break
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onMoveQueueRow(moving, target)
                    draggingQueueIdx = if (down) cur + 1 else cur - 1
                    dragOffsetY += if (down) -stepPx else stepPx
                }
            }
            val curAfter = draggingQueueIdx ?: 0
            val minOff = if (curAfter <= 0) -stepPx * 0.25f else -stepPx * 2f
            val maxOff = if (curAfter >= reorderSlice.lastIndex) stepPx * 0.25f else stepPx * 2f
            dragOffsetY = dragOffsetY.coerceIn(minOff, maxOff)
        }

        LaunchedEffect(draggingKey) {
            if (draggingKey == null) return@LaunchedEffect
            var lastFrameNanos = 0L
            while (isActive && draggingKey != null) {
                withFrameNanos { frameNanos ->
                    val dtSec = if (lastFrameNanos == 0L) 0f
                    else ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastFrameNanos = frameNanos
                    val pointerY = activeDragRootY ?: return@withFrameNanos
                    if (dtSec <= 0f || listBottomRootY <= listTopRootY) return@withFrameNanos
                    val topDist = pointerY - listTopRootY
                    val botDist = listBottomRootY - pointerY
                    val speedPx = when {
                        botDist in 0f..autoScrollZonePx && queueListState.canScrollForward ->
                            (1f - botDist / autoScrollZonePx) * autoScrollMaxPxPerSec
                        topDist in 0f..autoScrollZonePx && queueListState.canScrollBackward ->
                            -((1f - topDist / autoScrollZonePx) * autoScrollMaxPxPerSec)
                        else -> 0f
                    }
                    if (speedPx != 0f) {
                        val consumed = queueListState.dispatchRawDelta(speedPx * dtSec)
                        if (consumed != 0f) {
                            handleVerticalReorderDrag(consumed)
                        }
                    }
                }
            }
        }

        @Composable
        fun QueueRowItem(
            entry: QueueDisplayEntry,
            upcomingIndex: Int?,
            rowModifier: Modifier
        ) {
            val rowKey = entry.rowKey
            val item = entry.track
            val canReorder = entry.section == QueueDisplaySection.UPCOMING && upcomingIndex != null
            val latestIdx by rememberUpdatedState(entry.originalIndex)
            val latestUpcomingIdx by rememberUpdatedState(upcomingIndex ?: -1)
            val latestItem by rememberUpdatedState(item)
            val isCurrent = entry.section == QueueDisplaySection.CURRENT
            val isPrevious = entry.section == QueueDisplaySection.PREVIOUS
            val isDragging = canReorder && draggingKey == rowKey
            var menuExpanded by remember { mutableStateOf(false) }
            var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val rowShape = RoundedCornerShape(16.dp)
            val titleColor by animateColorAsState(
                targetValue = if (isCurrent) colors.accent else colors.textPrimary,
                animationSpec = tween(220),
                label = "q_title_col_$rowKey"
            )
            val dragScale by animateFloatAsState(
                targetValue = if (isDragging) 1.025f else 1f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                label = "q_drag_scale_$rowKey"
            )

            val reorderPointerModifier = if (canReorder) {
                Modifier.pointerInput(rowKey) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { startOffset ->
                            if (latestUpcomingIdx < 0) return@detectDragGesturesAfterLongPress
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            draggingKey = rowKey
                            draggingQueueIdx = latestUpcomingIdx
                            dragOffsetY = 0f
                            activeDragRootY = rowCoords?.takeIf { it.isAttached }
                                ?.localToRoot(startOffset)?.y
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val rootY = rowCoords?.takeIf { it.isAttached }
                                ?.localToRoot(change.position)?.y
                            val dy = if (rootY != null && activeDragRootY != null) {
                                (rootY - activeDragRootY!!).also { activeDragRootY = rootY }
                            } else {
                                dragAmount.y
                            }
                            handleVerticalReorderDrag(dy)
                        },
                        onDragEnd = {
                            draggingKey = null
                            draggingQueueIdx = null
                            dragOffsetY = 0f
                            activeDragRootY = null
                        },
                        onDragCancel = {
                            draggingKey = null
                            draggingQueueIdx = null
                            dragOffsetY = 0f
                            activeDragRootY = null
                        }
                    )
                }
            } else Modifier

            val rowContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { rowCoords = it }
                        .zIndex(if (isDragging) 2f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffsetY else 0f
                            scaleX = dragScale
                            scaleY = dragScale
                            alpha = if (isPrevious) 0.88f else 1f
                        }
                        .then(
                            if (isDragging) {
                                Modifier.shadow(12.dp, rowShape)
                            } else Modifier
                        )
                        .then(reorderPointerModifier)
                        .pressBounceClickable(pressedScale = 0.98f) {
                            onPlayQueueRow(rowKey)
                        }
                        .liquidGlass(
                            shape = rowShape,
                            emphasized = isCurrent || isDragging,
                            tintedAccent = if (isCurrent || isDragging) colors.accent else null,
                            borderWidth = if (isCurrent || isDragging) 1.1.dp else 0.75.dp
                        )
                        .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canReorder) {
                        // Direct vertical drag handle (≡) for instant reorder inside upcoming section
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .onGloballyPositioned { handleCoords = it }
                                .pointerInput(rowKey) {
                                    detectVerticalDragGestures(
                                        onDragStart = { startOffset ->
                                            if (latestUpcomingIdx < 0) return@detectVerticalDragGestures
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            draggingKey = rowKey
                                            draggingQueueIdx = latestUpcomingIdx
                                            dragOffsetY = 0f
                                            activeDragRootY = handleCoords?.takeIf { it.isAttached }
                                                ?.localToRoot(startOffset)?.y
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            val rootY = handleCoords?.takeIf { it.isAttached }
                                                ?.localToRoot(change.position)?.y
                                            val dy = if (rootY != null && activeDragRootY != null) {
                                                (rootY - activeDragRootY!!).also { activeDragRootY = rootY }
                                            } else {
                                                dragAmount
                                            }
                                            handleVerticalReorderDrag(dy)
                                        },
                                        onDragEnd = {
                                            draggingKey = null
                                            draggingQueueIdx = null
                                            dragOffsetY = 0f
                                            activeDragRootY = null
                                        },
                                        onDragCancel = {
                                            draggingKey = null
                                            draggingQueueIdx = null
                                            dragOffsetY = 0f
                                            activeDragRootY = null
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedDualStateIcon(
                                icon = YonsoundIcons.Dual.DragHandle,
                                active = isDragging,
                                contentDescription = strings.t("Tarik untuk ubah urutan", "Drag to reorder"),
                                tint = colors.textSecondary.copy(alpha = if (isDragging) 0.95f else 0.55f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else if (isCurrent) {
                        Box(
                            modifier = Modifier.size(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedEqualizerBars(isPlaying = isPlaying, color = colors.accent)
                        }
                    } else {
                        Box(
                            modifier = Modifier.size(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = YonsoundIcons.History,
                                contentDescription = null,
                                tint = colors.textSecondary.copy(alpha = 0.5f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    TrackArtwork(item.thumbnailUrl, null, Modifier.size(44.dp), 10.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            buildString {
                                append(item.artist)
                                if (item.durationMs > 0L) {
                                    append(" · ")
                                    append(formatDuration(item.durationMs))
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box {
                        val queueMoreInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = { menuExpanded = true },
                            interactionSource = queueMoreInteraction,
                            modifier = Modifier
                                .size(36.dp)
                                .pressBounceScale(queueMoreInteraction, pressedScale = 0.88f)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.MoreVert,
                                active = menuExpanded,
                                interactionSource = queueMoreInteraction,
                                contentDescription = strings.t("Opsi lagu antrean", "Queue track options"),
                                tint = colors.textSecondary.copy(alpha = 0.8f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            if (!isCurrent && latestIdx != latestCurrentIndex + 1) {
                                DropdownMenuItem(
                                    text = { Text(strings.playNext) },
                                    leadingIcon = { Icon(YonsoundIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        val curIdx = latestIdx
                                        val playingIdx = latestCurrentIndex
                                        val target = if (curIdx < playingIdx) {
                                            playingIdx
                                        } else {
                                            (playingIdx + 1).coerceAtMost(latestQueue.lastIndex)
                                        }
                                        if (playingIdx >= 0 && target != curIdx) {
                                            latestKeys.getOrNull(target)?.let { onMoveQueueRow(rowKey, it) }
                                        } else {
                                            onPlayNextInQueue(latestItem)
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(strings.addToPlaylist) },
                                leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onAddToPlaylistTrack(latestItem)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.t("Buka artis", "View artist")) },
                                leadingIcon = { Icon(YonsoundIcons.Person, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenArtist(latestItem.artist, latestItem.thumbnailUrl)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.trackInfo) },
                                leadingIcon = { Icon(YonsoundIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onShowTrackInfo(latestItem)
                                }
                            )
                            if (!isCurrent) {
                                DropdownMenuItem(
                                    text = { Text(strings.remove, color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            YonsoundIcons.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        pendingUndoRemoval = rowKey
                                        onRemoveQueueRow(rowKey)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (isCurrent) {
                Box(modifier = rowModifier) {
                    rowContent()
                }
            } else {
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { target ->
                        if (target == SwipeToDismissBoxValue.EndToStart) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            pendingUndoRemoval = rowKey
                            onRemoveQueueRow(rowKey)
                            true
                        } else {
                            false
                        }
                    },
                    positionalThreshold = { it * 0.62f }
                )
                val crossedThreshold = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                LaunchedEffect(crossedThreshold) {
                    if (crossedThreshold) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                val dismissBg by animateColorAsState(
                    targetValue = if (crossedThreshold) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                    },
                    animationSpec = tween(160),
                    label = "q_dismiss_bg_$rowKey"
                )
                val dismissIconTint by animateColorAsState(
                    targetValue = if (crossedThreshold) {
                        MaterialTheme.colorScheme.onError
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                    animationSpec = tween(160),
                    label = "q_dismiss_fg_$rowKey"
                )
                val dismissIconScale by animateFloatAsState(
                    targetValue = if (crossedThreshold) 1.24f else 0.90f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
                    label = "q_dismiss_scale_$rowKey"
                )
                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    enableDismissFromEndToStart = draggingKey == null,
                    modifier = rowModifier,
                    backgroundContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(rowShape)
                                .background(dismissBg)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Icon(
                                imageVector = YonsoundIcons.Delete,
                                contentDescription = strings.t("Hapus dari antrean", "Remove from queue"),
                                tint = dismissIconTint,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = dismissIconScale
                                        scaleY = dismissIconScale
                                    }
                            )
                        }
                    },
                    content = { rowContent() }
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = queueListState,
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val bounds = coords.boundsInRoot()
                        listTopRootY = bounds.top
                        listBottomRootY = bounds.bottom
                    }
                    .nestedScroll(queueHeaderNestedScroll),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentEntry != null) {
                    item(key = currentEntry.rowKey) {
                        QueueRowItem(
                            entry = currentEntry,
                            upcomingIndex = null,
                            rowModifier = Modifier.animateItem()
                        )
                    }
                }
                itemsIndexed(
                    items = upcomingEntries,
                    key = { _, entry -> entry.rowKey }
                ) { upcomingIdx, entry ->
                    val isDragging = draggingKey == entry.rowKey
                    QueueRowItem(
                        entry = entry,
                        upcomingIndex = upcomingIdx,
                        rowModifier = if (isDragging) Modifier else Modifier.animateItem()
                    )
                }
                if (previousEntries.isNotEmpty()) {
                    item(key = "__previously_played_divider__") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = colors.textSecondary.copy(alpha = 0.22f)
                            )
                            Text(
                                text = strings.t("Sebelumnya diputar", "Previously played"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary.copy(alpha = 0.85f),
                                maxLines = 1
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = colors.textSecondary.copy(alpha = 0.22f)
                            )
                        }
                    }
                    items(
                        items = previousEntries,
                        key = { entry -> entry.rowKey }
                    ) { entry ->
                        QueueRowItem(
                            entry = entry,
                            upcomingIndex = null,
                            rowModifier = Modifier.animateItem()
                        )
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = pendingUndoRemoval != null,
                enter = slideInVertically(tween(200)) { it / 2 } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(160)) { it / 2 } + fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val removed = pendingUndoRemoval
                if (removed != null) {
                    val undoPalette = rememberGlassPalette(emphasized = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(10.dp, RoundedCornerShape(18.dp))
                            .clip(RoundedCornerShape(18.dp))
                            .background(undoPalette.fillBase)
                            .border(0.95.dp, undoPalette.borderColor, RoundedCornerShape(18.dp))
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.t("Dihapus dari antrean", "Removed from queue"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                pendingUndoRemoval = null
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUndoRemoveFromQueue(removed)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = strings.t("Urungkan", "Undo"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.accent
                            )
                        }
                    }
                }
            }
        }
    }
}
