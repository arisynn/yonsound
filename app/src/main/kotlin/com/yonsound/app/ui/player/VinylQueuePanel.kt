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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueIndex: (Int, Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onPlayNextInQueue: (TrackItem) -> Unit,
    onAddToPlaylistTrack: (TrackItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onShowTrackInfo: (TrackItem) -> Unit,
    onUndoRemoveFromQueue: ((TrackItem, Int) -> Unit)?
) {
    val strings = LocalYonsoundStrings.current
    val haptics = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playbackContextLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (flags.isRadioActive) strings.autoplayOn else strings.autoplayOff,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Switch(checked = flags.isRadioActive, onCheckedChange = onToggleAutoplay)
                if (playback.queue.isNotEmpty()) {
                    TextButton(onClick = onClearQueue) {
                        Text(strings.clear, color = colors.accent)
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

        var draggingQueueIdx by remember { mutableStateOf<Int?>(null) }
        var dragOffsetY by remember { mutableFloatStateOf(0f) }
        var pendingUndoRemoval by remember { mutableStateOf<Pair<TrackItem, Int>?>(null) }
        LaunchedEffect(pendingUndoRemoval) {
            if (pendingUndoRemoval != null) {
                delay(4000L)
                pendingUndoRemoval = null
            }
        }
        val rowStepPx = with(LocalDensity.current) { 74.dp.toPx() }
        val latestQueue by rememberUpdatedState(playback.queue)

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = queueListState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(queueHeaderNestedScroll),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = playback.queue,
                    key = { idx, item -> "q_${item.id}_${idx}" }
                ) { idx, item ->
                    val isCurrent = idx == playback.currentIndex
                    val isDragging = draggingQueueIdx == idx
                    var menuExpanded by remember { mutableStateOf(false) }
                    val rowShape = RoundedCornerShape(16.dp)
                    val titleColor by animateColorAsState(
                        targetValue = if (isCurrent) colors.accent else colors.textPrimary,
                        animationSpec = tween(220),
                        label = "q_title_col_$idx"
                    )
                    val dragScale by animateFloatAsState(
                        targetValue = if (isDragging) 1.025f else 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                        label = "q_drag_scale_$idx"
                    )

                    fun handleVerticalReorderDrag(dragDeltaY: Float) {
                        val activeIdx = draggingQueueIdx ?: return
                        dragOffsetY += dragDeltaY
                        val steps = (dragOffsetY / rowStepPx).toInt()
                        if (steps != 0) {
                            val targetIdx = (activeIdx + steps).coerceIn(0, latestQueue.lastIndex)
                            if (targetIdx != activeIdx) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onMoveQueueIndex(activeIdx, targetIdx)
                                draggingQueueIdx = targetIdx
                                dragOffsetY -= steps * rowStepPx
                            }
                        }
                    }

                    val rowContent: @Composable () -> Unit = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 2f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    scaleX = dragScale
                                    scaleY = dragScale
                                }
                                .then(
                                    if (isDragging) {
                                        Modifier.shadow(12.dp, rowShape)
                                    } else Modifier
                                )
                                .pointerInput(item.id, idx) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            draggingQueueIdx = idx
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            handleVerticalReorderDrag(dragAmount.y)
                                        },
                                        onDragEnd = {
                                            draggingQueueIdx = null
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            draggingQueueIdx = null
                                            dragOffsetY = 0f
                                        }
                                    )
                                }
                                .pressBounceClickable(pressedScale = 0.98f) {
                                    onPlayQueueIndex(idx)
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
                            // Direct vertical drag handle (≡) for instant reorder without long-press wait
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .pointerInput(item.id, idx) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                draggingQueueIdx = idx
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                handleVerticalReorderDrag(dragAmount)
                                            },
                                            onDragEnd = {
                                                draggingQueueIdx = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingQueueIdx = null
                                                dragOffsetY = 0f
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedDualStateIcon(
                                    icon = YonsoundIcons.Dual.DragHandle,
                                    active = isDragging,
                                    contentDescription = "Tarik untuk ubah urutan",
                                    tint = colors.textSecondary.copy(alpha = if (isDragging) 0.95f else 0.55f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            TrackArtwork(item.thumbnailUrl, null, Modifier.size(44.dp), 10.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AnimatedVisibility(visible = isCurrent) {
                                        AnimatedEqualizerBars(isPlaying = isPlaying, color = colors.accent)
                                    }
                                    Text(
                                        item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = titleColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
                                        contentDescription = "Opsi lagu antrean",
                                        tint = colors.textSecondary.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    if (!isCurrent && idx != playback.currentIndex + 1) {
                                        DropdownMenuItem(
                                            text = { Text(strings.playNext) },
                                            leadingIcon = { Icon(YonsoundIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                menuExpanded = false
                                                val target = if (idx < playback.currentIndex) {
                                                    playback.currentIndex
                                                } else {
                                                    (playback.currentIndex + 1).coerceAtMost(playback.queue.lastIndex)
                                                }
                                                if (playback.currentIndex >= 0 && target != idx) {
                                                    onMoveQueueIndex(idx, target)
                                                } else {
                                                    onPlayNextInQueue(item)
                                                }
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(strings.addToPlaylist) },
                                        leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            menuExpanded = false
                                            onAddToPlaylistTrack(item)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.t("Buka artis", "View artist")) },
                                        leadingIcon = { Icon(YonsoundIcons.Person, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            menuExpanded = false
                                            onOpenArtist(item.artist, item.thumbnailUrl)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.trackInfo) },
                                        leadingIcon = { Icon(YonsoundIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            menuExpanded = false
                                            onShowTrackInfo(item)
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
                                                pendingUndoRemoval = item to idx
                                                onRemoveQueueIndex(idx)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isCurrent) {
                        Box(modifier = Modifier.animateItem()) {
                            rowContent()
                        }
                    } else {
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { target ->
                                if (target == SwipeToDismissBoxValue.EndToStart) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    pendingUndoRemoval = item to idx
                                    onRemoveQueueIndex(idx)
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
                            label = "q_dismiss_bg_$idx"
                        )
                        val dismissIconTint by animateColorAsState(
                            targetValue = if (crossedThreshold) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            animationSpec = tween(160),
                            label = "q_dismiss_fg_$idx"
                        )
                        val dismissIconScale by animateFloatAsState(
                            targetValue = if (crossedThreshold) 1.24f else 0.90f,
                            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
                            label = "q_dismiss_scale_$idx"
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = draggingQueueIdx == null,
                            modifier = Modifier.animateItem(),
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
                                val (restoredTrack, restoredIdx) = removed
                                pendingUndoRemoval = null
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (onUndoRemoveFromQueue != null) {
                                    onUndoRemoveFromQueue(restoredTrack, restoredIdx)
                                } else {
                                    onPlayNextInQueue(restoredTrack)
                                }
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
