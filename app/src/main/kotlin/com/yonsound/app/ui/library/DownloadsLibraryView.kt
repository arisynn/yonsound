/**
 * Offline Downloads library view and per-track download progress/status rows.
 */
package com.yonsound.app.ui.library

import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.GroupedGlassRowContainer
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.LocalPlaylistAddMode
import com.yonsound.app.ui.components.QuickInListFilterBar
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.components.formatStorageBytes
import com.yonsound.app.ui.components.matchesTrackQuickFilter
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadEntry
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

/**
 * Compact Offline Downloads library view (A.3):
 * Shows total count + storage size, Play All Offline, Shuffle, sort/search, per-track
 * progress/size, and 1-tap cancel/delete/retry.
 */
@Composable
internal fun DownloadsLibraryView(
    offlineDownloads: OfflineDownloadState,
    sortOption: LibrarySortOption,
    onSelectSort: (LibrarySortOption) -> Unit,
    activeTrackId: String?,
    likedIds: Set<String>,
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onPlayAll: (List<TrackItem>) -> Unit,
    onShuffleAll: (List<TrackItem>) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit,
    onDownloadTrack: ((TrackItem) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    onDeleteAllDownloads: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }

    BackHandler(enabled = filterOpen) {
        filterQuery = ""
        filterOpen = false
    }

    val sortedEntries = remember(offlineDownloads.entries, sortOption, filterQuery) {
        val base = if (filterQuery.isBlank()) {
            offlineDownloads.entries
        } else {
            offlineDownloads.entries.filter { matchesTrackQuickFilter(it.track, filterQuery) }
        }
        when (sortOption) {
            LibrarySortOption.TITLE -> base.sortedBy { it.track.title.lowercase() }
            LibrarySortOption.ARTIST -> base.sortedWith(
                compareBy<OfflineDownloadEntry> { it.track.artist.lowercase() }
                    .thenBy { it.track.title.lowercase() }
            )
            LibrarySortOption.DURATION -> base.sortedByDescending { it.track.durationMs }
            else -> base.sortedWith(
                compareBy<OfflineDownloadEntry> {
                    when (it.status) {
                        OfflineDownloadStatus.DOWNLOADING -> 0
                        OfflineDownloadStatus.QUEUED -> 1
                        OfflineDownloadStatus.FAILED -> 2
                        OfflineDownloadStatus.COMPLETED -> 3
                    }
                }.thenByDescending { it.downloadedAtEpochMs }
            )
        }
    }
    val completedTracks = remember(sortedEntries) {
        sortedEntries
            .filter { it.status == OfflineDownloadStatus.COMPLETED }
            .map { it.track }
    }
    val totalCompleted = remember(offlineDownloads.entries) {
        offlineDownloads.entries.count { it.status == OfflineDownloadStatus.COMPLETED }
    }
    val totalActive = remember(offlineDownloads.entries) {
        offlineDownloads.entries.count {
            it.status == OfflineDownloadStatus.DOWNLOADING || it.status == OfflineDownloadStatus.QUEUED
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (offlineDownloads.entries.isNotEmpty()) {
            QuickInListFilterBar(
                visible = filterOpen,
                query = filterQuery,
                onQueryChange = { filterQuery = it },
                onClose = {
                    filterQuery = ""
                    filterOpen = false
                },
                placeholder = strings.t("Cari lagu unduhan…", "Filter downloaded songs…")
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp + LocalBottomDockInset.current),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (offlineDownloads.entries.isEmpty()) {
                item(key = "dl_filter_empty") {
                    CatalogMessage(strings.t("Belum ada lagu terunduh.", "No downloaded songs yet."))
                }
            } else {
                item(key = "dl_summary_bar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val summaryText = buildString {
                                append(strings.songCount(totalCompleted))
                                if (offlineDownloads.totalSizeBytes > 0L) {
                                    append(" · ")
                                    append(formatStorageBytes(offlineDownloads.totalSizeBytes))
                                }
                                if (totalActive > 0) {
                                    append(" · ")
                                    append(strings.t("$totalActive mengunduh", "$totalActive downloading"))
                                }
                            }
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (onDeleteAllDownloads != null) {
                                PastelClickableSurface(
                                    onClick = { showClearConfirm = true },
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.error,
                                    pressedScale = 0.94f
                                ) {
                                    Text(
                                        text = strings.t("Hapus semua", "Clear all"),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val playInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { if (completedTracks.isNotEmpty()) onPlayAll(completedTracks) },
                                interactionSource = playInteraction,
                                enabled = completedTracks.isNotEmpty(),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                pressedScale = 0.93f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Play,
                                        active = true,
                                        interactionSource = playInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = strings.t("Putar Offline", "Play Offline"),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                            val shuffleInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { if (completedTracks.isNotEmpty()) onShuffleAll(completedTracks) },
                                interactionSource = shuffleInteraction,
                                enabled = completedTracks.isNotEmpty(),
                                shape = CircleShape,
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.93f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    PressableDualStateIcon(
                                        icon = YonsoundIcons.Dual.Shuffle,
                                        interactionSource = shuffleInteraction,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = strings.shuffle,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            val searchInteraction = remember { MutableInteractionSource() }
                            val searchActive = filterOpen || filterQuery.isNotBlank()
                            PastelClickableSurface(
                                onClick = {
                                    if (filterOpen) {
                                        filterQuery = ""
                                        filterOpen = false
                                    } else {
                                        filterOpen = true
                                    }
                                },
                                interactionSource = searchInteraction,
                                shape = CircleShape,
                                color = if (searchActive) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                                contentColor = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(0.85.dp, palette.borderColor),
                                pressedScale = 0.9f,
                                hapticOnTap = true,
                                modifier = Modifier.size(32.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Search,
                                    active = searchActive,
                                    interactionSource = searchInteraction,
                                    contentDescription = strings.search,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            LibrarySortChip(
                                selected = sortOption,
                                options = listOf(
                                    LibrarySortOption.RECENT,
                                    LibrarySortOption.TITLE,
                                    LibrarySortOption.ARTIST,
                                    LibrarySortOption.DURATION
                                ),
                                onSelect = onSelectSort
                            )
                        }
                    }
                }

                if (sortedEntries.isEmpty()) {
                    item(key = "dl_filter_no_match") {
                        CatalogMessage(
                            strings.t(
                                "Tidak ada lagu cocok dengan \"${filterQuery.trim()}\".",
                                "No songs match \"${filterQuery.trim()}\"."
                            )
                        )
                    }
                } else {
                    itemsIndexed(
                        items = sortedEntries,
                        key = { idx, entry -> "dl_row_${entry.track.id}_$idx" },
                        contentType = { _, _ -> "download_row" }
                    ) { idx, entry ->
                        GroupedGlassRowContainer(
                            index = idx,
                            totalCount = sortedEntries.size,
                            cornerRadius = 20.dp
                        ) {
                            DownloadEntryTrackRow(
                                entry = entry,
                                isPlaying = entry.track.id == activeTrackId,
                                isLiked = entry.track.id in likedIds,
                                onClick = {
                                    if (entry.status == OfflineDownloadStatus.COMPLETED) {
                                        onPlayTrack(entry.track, completedTracks.ifEmpty { listOf(entry.track) })
                                    } else if (entry.status == OfflineDownloadStatus.FAILED && onDownloadTrack != null) {
                                        onDownloadTrack(entry.track)
                                    }
                                },
                                onToggleLike = { onToggleLike(entry.track) },
                                onAddToQueue = { onAddToQueue(entry.track) },
                                onPlayNext = { onPlayNext(entry.track) },
                                onAddToPlaylist = { onAddToPlaylist(entry.track) },
                                onTrackInfo = { onTrackInfo(entry.track) },
                                onRetry = onDownloadTrack?.let { cb -> { cb(entry.track) } },
                                onCancel = onCancelDownload?.let { cb -> { cb(entry.track.id) } },
                                onDelete = onDeleteDownload?.let { cb -> { cb(entry.track.id) } }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm && onDeleteAllDownloads != null) {
        YonsoundGlassDialog(onDismissRequest = { showClearConfirm = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = strings.t("Hapus semua unduhan?", "Remove all downloads?"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.t(
                        "Semua berkas audio offline (${formatStorageBytes(offlineDownloads.totalSizeBytes)}) akan dihapus dari perangkat. Playlist dan lagu disukai tetap aman.",
                        "All offline audio files (${formatStorageBytes(offlineDownloads.totalSizeBytes)}) will be removed from this device. Playlists and liked songs remain safe."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    TextButton(onClick = { showClearConfirm = false }) {
                        Text(strings.cancel)
                    }
                    Button(
                        onClick = {
                            showClearConfirm = false
                            onDeleteAllDownloads()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(strings.delete)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadEntryTrackRow(
    entry: OfflineDownloadEntry,
    isPlaying: Boolean,
    isLiked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToQueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onTrackInfo: () -> Unit,
    onRetry: (() -> Unit)?,
    onCancel: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val addMode = LocalPlaylistAddMode.current

    if (addMode.isActive) {
        GroupedTrackRow(
            track = entry.track,
            isPlaying = isPlaying,
            isLiked = isLiked,
            onClick = onClick,
            onToggleLike = onToggleLike,
            onAddToQueue = onAddToQueue,
            onPlayNext = onPlayNext,
            onAddToPlaylist = onAddToPlaylist,
            onTrackInfo = onTrackInfo,
            downloadEntry = entry,
            onDownloadTrack = onRetry,
            onCancelDownload = onCancel,
            onDeleteDownload = onDelete
        )
        return
    }

    val track = entry.track
    val titleColor by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(200),
        label = "dl_row_title"
    )
    val rowBg by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f) else Color.Transparent,
        animationSpec = tween(200),
        label = "dl_row_bg"
    )

    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(0.dp),
        color = rowBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TrackArtwork(
                url = track.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                cornerRadius = 9.dp,
                decodeSizePx = 144
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isPlaying) {
                        AnimatedEqualizerBars(isPlaying = true)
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
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    when (entry.status) {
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
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(9.dp)
                                )
                            }
                        }
                        OfflineDownloadStatus.DOWNLOADING -> {
                            if (entry.progress > 0.01f) {
                                CircularProgressIndicator(
                                    progress = { entry.progress.coerceIn(0.05f, 1f) },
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
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    val meta = buildString {
                        append(track.artist)
                        when (entry.status) {
                            OfflineDownloadStatus.COMPLETED -> {
                                if (entry.sizeBytes > 0L) {
                                    append(" · ")
                                    append(formatStorageBytes(entry.sizeBytes))
                                } else if (track.durationMs > 0L) {
                                    append(" · ")
                                    append(formatDuration(track.durationMs))
                                }
                            }
                            OfflineDownloadStatus.DOWNLOADING -> {
                                append(" · ")
                                val pct = (entry.progress * 100f).toInt().coerceIn(0, 99)
                                append(if (pct > 0) "$pct%" else strings.t("Mengunduh…", "Downloading…"))
                            }
                            OfflineDownloadStatus.QUEUED -> {
                                append(" · ")
                                append(strings.t("Antre", "Queued"))
                            }
                            OfflineDownloadStatus.FAILED -> {
                                append(" · ")
                                append(strings.t("Gagal · ketuk ulang", "Failed · tap retry"))
                            }
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.status == OfflineDownloadStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 1-tap action per track: Cancel (if downloading/queued), Retry + Delete (if failed), or Delete (if completed)
            when (entry.status) {
                OfflineDownloadStatus.DOWNLOADING, OfflineDownloadStatus.QUEUED -> {
                    if (onCancel != null) {
                        val cancelInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onCancel,
                            interactionSource = cancelInteraction,
                            modifier = Modifier
                                .size(34.dp)
                                .pressBounceScale(cancelInteraction, pressedScale = 0.86f)
                        ) {
                            Icon(
                                imageVector = YonsoundIcons.Close,
                                contentDescription = strings.t("Batalkan unduhan", "Cancel download"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                OfflineDownloadStatus.FAILED -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (onRetry != null) {
                            val retryInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = onRetry,
                                interactionSource = retryInteraction,
                                shape = CircleShape,
                                color = palette.fillBase,
                                contentColor = MaterialTheme.colorScheme.primary,
                                border = BorderStroke(0.8.dp, palette.borderColor),
                                pressedScale = 0.88f,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.Refresh,
                                    contentDescription = strings.retry,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        if (onDelete != null) {
                            val delInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onDelete,
                                interactionSource = delInteraction,
                                modifier = Modifier
                                    .size(34.dp)
                                    .pressBounceScale(delInteraction, pressedScale = 0.86f)
                            ) {
                                Icon(
                                    imageVector = YonsoundIcons.Delete,
                                    contentDescription = strings.delete,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                OfflineDownloadStatus.COMPLETED -> {
                    if (onDelete != null) {
                        val delInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onDelete,
                            interactionSource = delInteraction,
                            modifier = Modifier
                                .size(34.dp)
                                .pressBounceScale(delInteraction, pressedScale = 0.86f)
                        ) {
                            Icon(
                                imageVector = YonsoundIcons.Delete,
                                contentDescription = strings.t("Hapus unduhan", "Remove download"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
