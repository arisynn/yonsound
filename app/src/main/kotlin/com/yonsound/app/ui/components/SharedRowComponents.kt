package com.yonsound.app.ui.components

import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.TrackItem
import java.util.Locale

/**
 * Cross-screen Add-to-Playlist mode context (A.14).
 * Provided at the app root so every [GroupedTrackRow] across Home, Search, Library,
 * Artist, Album, Liked, and Local Music automatically swaps its overflow button into
 * a 1-tap circular `+` / `✓` toggle with zero prop-drilling.
 */
@Immutable
internal data class PlaylistAddModeContext(
    val activePlaylistId: String? = null,
    val activePlaylistName: String = "",
    val activeTrackIds: Set<String> = emptySet(),
    val activeTracks: List<TrackItem> = emptyList(),
    val trackCount: Int = 0,
    val onToggleTrack: (TrackItem) -> Unit = {},
    val onDone: () -> Unit = {}
) {
    val isActive: Boolean get() = !activePlaylistId.isNullOrBlank()
}

internal val LocalPlaylistAddMode = compositionLocalOf { PlaylistAddModeContext() }

/**
 * Ambient bottom dock inset provided by [AppRouteContentHost] so scrollable screens can
 * let list items glide cleanly BEHIND the floating glass Bottom Dock while keeping the
 * final item fully reachable above it.
 */
internal val LocalBottomDockInset = compositionLocalOf { 0.dp }

/**
 * Optional ambient offline download lookup & actions (A.3) so [GroupedTrackRow] can
 * display download status badges & menu actions across all screens when provided at root,
 * while still honoring explicit per-row overrides.
 */
@Immutable
internal data class OfflineDownloadContext(
    val entriesByTrackId: Map<String, OfflineDownloadEntry> = emptyMap(),
    val onDownloadTrack: ((TrackItem) -> Unit)? = null,
    val onCancelDownload: ((String) -> Unit)? = null,
    val onDeleteDownload: ((String) -> Unit)? = null
)

internal val LocalOfflineDownloads = compositionLocalOf { OfflineDownloadContext() }

/**
 * Compact human-readable byte formatter (e.g. `4.8 MB`, `118 MB`, `1.2 GB`).
 */
internal fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} KB"
    val mb = kb / 1024.0
    if (mb < 1024.0) {
        return if (mb >= 100.0) {
            "${mb.toInt()} MB"
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

/**
 * Upward-expanding Liquid Glass card positioned directly above the locked compact Bottom Dock
 * while Cross-Screen Add-to-Playlist Mode is active.
 *
 * Tapping the card header smoothly expands a scrollable list of songs currently in the target
 * playlist upward inside the same glass card (with quick `×` removal), while keeping the bottom
 * Mini-Player + tab orb intact underneath.
 */
@Composable
internal fun ExpandingPlaylistAddDockCard(
    addMode: PlaylistAddModeContext,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!addMode.isActive) return
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette(emphasized = true)
    val isDark = palette.isDark
    val doneInteraction = remember { MutableInteractionSource() }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "add_card_chevron"
    )
    val cardShape = RoundedCornerShape(25.dp)
    val shadowColor = if (isDark) {
        Color(0xFF040A12).copy(alpha = 0.46f)
    } else {
        Color(0xFF3E607A).copy(alpha = 0.18f)
    }

    Surface(
        shape = cardShape,
        color = palette.fillBase.copy(alpha = if (isDark) 0.94f else 0.95f),
        border = BorderStroke(
            width = 0.95.dp,
            brush = Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = if (isDark) 0.20f else 0.96f),
                0.5f to MaterialTheme.colorScheme.primary.copy(alpha = 0.32f),
                1.0f to palette.borderColor.copy(alpha = 0.55f)
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (expanded) 18.dp else 10.dp,
                shape = cardShape,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
                    expandFrom = Alignment.Bottom
                ) + fadeIn(tween(200)),
                exit = shrinkVertically(
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
                    shrinkTowards = Alignment.Bottom
                ) + fadeOut(tween(150))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Subtle handle at top of expanded card
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 9.dp, bottom = 5.dp)
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    )
                    if (addMode.activeTracks.isEmpty()) {
                        Text(
                            text = strings.t(
                                "Belum ada lagu di \"${addMode.activePlaylistName}\". Ketuk tombol + pada lagu untuk menambahkan.",
                                "No songs in \"${addMode.activePlaylistName}\" yet. Tap + on any song to add it."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 18.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(addMode.activeTracks, key = { it.id }) { track ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.55f else 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TrackArtwork(
                                            url = track.thumbnailUrl,
                                            contentDescription = track.title,
                                            modifier = Modifier.size(36.dp),
                                            cornerRadius = 9.dp,
                                            decodeSizePx = 128
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(1.dp)
                                        ) {
                                            Text(
                                                text = track.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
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
                                        val rmInteraction = remember { MutableInteractionSource() }
                                        PastelClickableSurface(
                                            onClick = { addMode.onToggleTrack(track) },
                                            interactionSource = rmInteraction,
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            pressedScale = 0.88f,
                                            hapticOnTap = true,
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = YonsoundIcons.Close,
                                                contentDescription = strings.t("Hapus dari playlist", "Remove from playlist"),
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(
                        color = palette.borderColor.copy(alpha = 0.55f),
                        thickness = 0.75.dp
                    )
                }
            }

            // Anchored bottom bar of the card (always visible at the bottom of the card)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.PlaylistAdd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = strings.t(
                            "Menambah ke \"${addMode.activePlaylistName}\"",
                            "Adding to \"${addMode.activePlaylistName}\""
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "· ${strings.songCount(addMode.trackCount)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = YonsoundIcons.ChevronUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(chevronRotation)
                        )
                    }
                }
                PastelClickableSurface(
                    onClick = addMode.onDone,
                    interactionSource = doneInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.93f,
                    hapticOnTap = true
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = YonsoundIcons.CheckSolid,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = strings.done,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean minimalist Blue Mist pager dot indicator for compact horizontal song pagers.
 */
@Composable
internal fun PagerDotIndicator(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier
) {
    if (pageCount <= 1) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { idx ->
            val selected = idx == currentPage
            val width by animateDpAsState(
                targetValue = if (selected) 18.dp else 6.dp,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                label = "dot_w_$idx"
            )
            val color by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                animationSpec = tween(200),
                label = "dot_col_$idx"
            )
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Compact track row intended to live inside a unified Grouped Solid Pastel Blue Mist card
 * separated by hairline [HorizontalDivider]s — clean, dense, thumb-friendly, zero card clutter.
 */
@Composable
internal fun GroupedTrackRow(
    track: TrackItem,
    isPlaying: Boolean,
    isLiked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onRemoveFromCurrent: (() -> Unit)? = null,
    onTrackInfo: (() -> Unit)? = null,
    trackNumber: Int? = null,
    showArtwork: Boolean = true,
    downloadEntry: OfflineDownloadEntry? = null,
    onDownloadTrack: (() -> Unit)? = null,
    onCancelDownload: (() -> Unit)? = null,
    onDeleteDownload: (() -> Unit)? = null,
    onAddToFolder: (() -> Unit)? = null,
    addModeActive: Boolean = false,
    isInActiveAddPlaylist: Boolean = false,
    onToggleInActiveAddPlaylist: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val localAddMode = LocalPlaylistAddMode.current
    val localDownloads = LocalOfflineDownloads.current
    val effectiveAddMode = addModeActive || localAddMode.isActive
    val effectiveInAddPlaylist = if (addModeActive) isInActiveAddPlaylist else (track.id in localAddMode.activeTrackIds)
    val effectiveToggleAdd: () -> Unit = {
        if (onToggleInActiveAddPlaylist != null) {
            onToggleInActiveAddPlaylist()
        } else {
            localAddMode.onToggleTrack(track)
        }
    }
    val effectiveDownloadEntry = downloadEntry ?: localDownloads.entriesByTrackId[track.id]
    val effectiveOnDownloadTrack: (() -> Unit)? = onDownloadTrack
        ?: localDownloads.onDownloadTrack?.let { cb -> { cb(track) } }
    val effectiveOnCancelDownload: (() -> Unit)? = onCancelDownload
        ?: localDownloads.onCancelDownload?.let { cb -> { cb(track.id) } }
    val effectiveOnDeleteDownload: (() -> Unit)? = onDeleteDownload
        ?: localDownloads.onDeleteDownload?.let { cb -> { cb(track.id) } }

    var menuExpanded by remember { mutableStateOf(false) }
    val titleColor by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(200),
        label = "grp_track_title"
    )
    val rowBg by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f) else Color.Transparent,
        animationSpec = tween(200),
        label = "grp_track_bg"
    )
    val moreInteraction = remember { MutableInteractionSource() }

    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(0.dp),
        color = rowBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        contentAlignment = Alignment.CenterStart,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = if (effectiveAddMode) 10.dp else 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (trackNumber != null) {
                Box(
                    modifier = Modifier.width(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isPlaying) {
                        AnimatedEqualizerBars(isPlaying = true)
                    } else {
                        Text(
                            text = trackNumber.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (showArtwork) {
                TrackArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = 9.dp
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (trackNumber == null) {
                        AnimatedVisibility(
                            visible = isPlaying,
                            enter = expandHorizontally(tween(180)) + fadeIn(tween(160)),
                            exit = shrinkHorizontally(tween(140)) + fadeOut(tween(120))
                        ) {
                            AnimatedEqualizerBars(isPlaying = true)
                        }
                    }
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.isExplicit) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "E",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (effectiveDownloadEntry != null) {
                        when (effectiveDownloadEntry.status) {
                            OfflineDownloadStatus.COMPLETED -> {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = YonsoundIcons.CheckSolid,
                                        contentDescription = strings.t("Tersedia offline", "Available offline"),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(9.dp)
                                    )
                                }
                            }
                            OfflineDownloadStatus.DOWNLOADING -> {
                                if (effectiveDownloadEntry.progress > 0.01f) {
                                    CircularProgressIndicator(
                                        progress = { effectiveDownloadEntry.progress.coerceIn(0.05f, 1f) },
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 1.6.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 1.6.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            OfflineDownloadStatus.QUEUED -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.5.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            OfflineDownloadStatus.FAILED -> {
                                Icon(
                                    imageVector = YonsoundIcons.Close,
                                    contentDescription = strings.t("Unduhan gagal", "Download failed"),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = buildString {
                            append(track.artist)
                            if (track.durationMs > 0L) {
                                append(" · ")
                                append(formatDuration(track.durationMs))
                            }
                            if (track.isLocal) {
                                append(" · ")
                                append(track.audioFormat?.takeIf { it.isNotBlank() }?.uppercase() ?: strings.local)
                            } else if (effectiveDownloadEntry?.status == OfflineDownloadStatus.DOWNLOADING && effectiveDownloadEntry.progress > 0f) {
                                append(" · ")
                                append("${(effectiveDownloadEntry.progress * 100f).toInt().coerceIn(1, 99)}%")
                            } else if (effectiveDownloadEntry?.status == OfflineDownloadStatus.QUEUED) {
                                append(" · ")
                                append(strings.t("Antre", "Queued"))
                            } else if (effectiveDownloadEntry?.status == OfflineDownloadStatus.FAILED) {
                                append(" · ")
                                append(strings.t("Gagal", "Failed"))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (effectiveAddMode) {
                val addBg by animateColorAsState(
                    targetValue = if (effectiveInAddPlaylist) MaterialTheme.colorScheme.primary else palette.fillBase,
                    animationSpec = tween(180),
                    label = "add_mode_btn_bg"
                )
                val addFg by animateColorAsState(
                    targetValue = if (effectiveInAddPlaylist) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    animationSpec = tween(180),
                    label = "add_mode_btn_fg"
                )
                val addBorder by animateColorAsState(
                    targetValue = if (effectiveInAddPlaylist) MaterialTheme.colorScheme.primary else palette.borderColor,
                    animationSpec = tween(180),
                    label = "add_mode_btn_border"
                )
                val addInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = effectiveToggleAdd,
                    interactionSource = addInteraction,
                    shape = CircleShape,
                    color = addBg,
                    contentColor = addFg,
                    border = BorderStroke(0.9.dp, addBorder),
                    pressedScale = 0.86f,
                    hapticOnTap = true,
                    modifier = Modifier.size(32.dp)
                ) {
                    AnimatedContent(
                        targetState = effectiveInAddPlaylist,
                        transitionSpec = {
                            (scaleIn(tween(150), initialScale = 0.72f) + fadeIn(tween(140))) togetherWith
                                (scaleOut(tween(110), targetScale = 0.72f) + fadeOut(tween(100)))
                        },
                        label = "add_mode_icon"
                    ) { added ->
                        Icon(
                            imageVector = if (added) YonsoundIcons.CheckSolid else YonsoundIcons.Add,
                            contentDescription = if (added) {
                                strings.t("Hapus dari playlist", "Remove from playlist")
                            } else {
                                strings.addToPlaylist
                            },
                            tint = addFg,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        interactionSource = moreInteraction,
                        modifier = Modifier
                            .size(36.dp)
                            .pressBounceScale(moreInteraction, pressedScale = 0.88f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.MoreVert,
                            active = menuExpanded,
                            interactionSource = moreInteraction,
                            contentDescription = strings.more,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (menuExpanded) {
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (isLiked) strings.t("Batal suka", "Unlike") else strings.t("Sukai", "Like")) },
                                leadingIcon = {
                                    AnimatedDualStateIcon(
                                        icon = YonsoundIcons.Dual.Favorite,
                                        active = isLiked,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleLike()
                                }
                            )
                            if (onPlayNext != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.playNext) },
                                    leadingIcon = { Icon(YonsoundIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        onPlayNext()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(strings.addToPlaylist) },
                                leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onAddToPlaylist()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.addToQueue) },
                                leadingIcon = { Icon(YonsoundIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onAddToQueue()
                                }
                            )
                            if (onAddToFolder != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.t("Tambah ke folder", "Add to folder")) },
                                    leadingIcon = { Icon(YonsoundIcons.FolderMusic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        onAddToFolder()
                                    }
                                )
                            }
                            when (effectiveDownloadEntry?.status) {
                                OfflineDownloadStatus.COMPLETED -> {
                                    if (effectiveOnDeleteDownload != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.t("Hapus unduhan", "Remove download")) },
                                            leadingIcon = {
                                                Icon(
                                                    YonsoundIcons.Delete,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                effectiveOnDeleteDownload()
                                            }
                                        )
                                    }
                                }
                                OfflineDownloadStatus.DOWNLOADING, OfflineDownloadStatus.QUEUED -> {
                                    if (effectiveOnCancelDownload != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.t("Batalkan unduhan", "Cancel download")) },
                                            leadingIcon = {
                                                Icon(
                                                    YonsoundIcons.Close,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                effectiveOnCancelDownload()
                                            }
                                        )
                                    }
                                }
                                else -> {
                                    if (!track.isLocal && effectiveOnDownloadTrack != null) {
                                        DropdownMenuItem(
                                            text = { Text(strings.t("Unduh offline", "Download offline")) },
                                            leadingIcon = {
                                                Icon(
                                                    YonsoundIcons.RestoreImport,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                effectiveOnDownloadTrack()
                                            }
                                        )
                                    }
                                }
                            }
                            if (onTrackInfo != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.trackInfo) },
                                    leadingIcon = { Icon(YonsoundIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        onTrackInfo()
                                    }
                                )
                            }
                            if (onRemoveFromCurrent != null) {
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
                                        onRemoveFromCurrent()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable pastel circular heart toggle button with tactile spring heart-bounce animation
 * and active Solid Pastel Blue Mist accent, shared between Artist Detail and Album Detail.
 */
@Composable
internal fun HeartToggleCircleButton(
    liked: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberGlassPalette()
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val bounceScale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(liked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (animEnabled) {
            bounceScale.snapTo(if (liked) 0.78f else 0.9f)
            bounceScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = if (liked) Spring.DampingRatioLowBouncy else Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    val containerColor by animateColorAsState(
        targetValue = if (liked) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
        animationSpec = tween(200),
        label = "heart_btn_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(200),
        label = "heart_btn_fg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (liked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else palette.borderColor,
        animationSpec = tween(200),
        label = "heart_btn_border"
    )

    val heartInteraction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = heartInteraction,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(0.95.dp, borderColor),
        pressedScale = 0.89f,
        hapticOnTap = true,
        modifier = modifier.size(44.dp)
    ) {
        PressableDualStateIcon(
            icon = YonsoundIcons.Dual.Favorite,
            active = liked,
            interactionSource = heartInteraction,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier
                .size(19.dp)
                .graphicsLayer {
                    scaleX = bounceScale.value
                    scaleY = bounceScale.value
                }
        )
    }
}

/**
 * Sleek sticky collapsible top bar shared by Artist Detail & Album Detail.
 * Smoothly reveals a Solid Pastel Blue Mist surface bar, title, and compact quick-play action
 * once the user scrolls past the hero banner/artwork.
 */
@Composable
internal fun DetailStickyCollapsibleHeader(
    idleTitle: String,
    scrolledTitle: String,
    isScrolled: Boolean,
    showQuickPlay: Boolean,
    onBack: () -> Unit,
    onQuickPlay: () -> Unit,
    menuContent: @Composable (onDismiss: () -> Unit) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette(emphasized = true)
    val addMode = LocalPlaylistAddMode.current
    var menuExpanded by remember { mutableStateOf(false) }

    val barBg by animateColorAsState(
        targetValue = if (isScrolled) palette.fillBase.copy(alpha = 0.96f) else Color.Transparent,
        animationSpec = tween(220),
        label = "detail_sticky_bg"
    )
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 0.55f else 0f,
        animationSpec = tween(220),
        label = "detail_sticky_div"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(barBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val backInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = onBack,
                interactionSource = backInteraction,
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.9.dp, palette.borderColor),
                pressedScale = 0.89f,
                modifier = Modifier.size(38.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.ArrowBack,
                    interactionSource = backInteraction,
                    contentDescription = strings.back,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedContent(
                targetState = isScrolled,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                modifier = Modifier.weight(1f),
                label = "detail_sticky_title"
            ) { collapsedBar ->
                Text(
                    text = if (collapsedBar) scrolledTitle else idleTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (collapsedBar) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedVisibility(
                visible = isScrolled && showQuickPlay,
                enter = scaleIn(tween(180), initialScale = 0.78f) + fadeIn(tween(160)),
                exit = scaleOut(tween(130), targetScale = 0.78f) + fadeOut(tween(120))
            ) {
                val quickPlayInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onQuickPlay,
                    interactionSource = quickPlayInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.88f,
                    hapticOnTap = true,
                    modifier = Modifier.size(38.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Play,
                        interactionSource = quickPlayInteraction,
                        contentDescription = strings.play,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Box {
                val headerMoreInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { menuExpanded = true },
                    interactionSource = headerMoreInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.9.dp, palette.borderColor),
                    pressedScale = 0.89f,
                    modifier = Modifier.size(38.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.MoreVert,
                        active = menuExpanded,
                        interactionSource = headerMoreInteraction,
                        contentDescription = strings.more,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (menuExpanded) {
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        menuContent { menuExpanded = false }
                    }
                }
            }
        }
        if (dividerAlpha > 0.01f) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
            )
        }
    }
}

