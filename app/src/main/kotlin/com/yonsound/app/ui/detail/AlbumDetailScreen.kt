package com.yonsound.app.ui.detail

import com.yonsound.app.state.AlbumCatalogState
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.DetailStickyCollapsibleHeader
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.HeartToggleCircleButton
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.ExploreLoadingSkeleton
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.liquidGlass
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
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
import com.yonsound.engine.api.TrackItem

internal fun formatTotalAlbumDuration(totalMs: Long, strings: YonsoundStrings): String {
    if (totalMs <= 0L) return ""
    val totalMinutes = totalMs / 60_000L
    return when {
        totalMinutes < 1L -> {
            val sec = (totalMs / 1000L).coerceAtLeast(1L)
            if (strings.isIndonesian) "$sec dtk" else "${sec}s"
        }
        totalMinutes < 60L -> if (strings.isIndonesian) "$totalMinutes mnt" else "$totalMinutes min"
        else -> {
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            if (strings.isIndonesian) {
                if (mins == 0L) "$hours jam" else "$hours jam $mins mnt"
            } else {
                if (mins == 0L) "${hours}h" else "${hours}h ${mins}m"
            }
        }
    }
}


/**
 * Redesigned Solid Pastel Blue Mist Album Detail Screen:
 * - Uniform ~12% portrait header spacing + back button, scrolling title reveal & compact `⋯` menu
 * - Centered Hero Album Cover with subtle Blue Mist ambient glow
 * - Centered metadata (bold title, clickable artist name, Jenis · Tahun · N lagu · Total durasi)
 * - Consistent centered action bar: Acak (circle) • Putar (primary pill) • Suka / Simpan Album (heart circle)
 * - Numbered tracklist (1, 2, 3...) inside a clean Grouped Solid Pastel Card
 * - Adaptive 2-column split on tablet / landscape!
 */
@Composable
internal fun RedesignedAlbumDetailScreen(
    catalog: AlbumCatalogState,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: (Int, Boolean) -> Unit,
    onAddAlbumToQueue: () -> Unit,
    onOpenArtistByName: (String, String?) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    isAlbumSaved: Boolean = false,
    onToggleSaveAlbum: () -> Unit = {},
    onOpenArtist: (() -> Unit)? = null,
    onShareAlbum: (() -> Unit)? = null,
    onDownloadAlbum: (() -> Unit)? = null,
    onAddAlbumToFolder: (() -> Unit)? = null,
    onTrackInfo: ((TrackItem) -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
    val palette = rememberGlassPalette()
    val album = catalog.album
    var collapsed by rememberSaveable(album.id) { mutableFloatStateOf(0f) }
    var localInfoTrack by remember { mutableStateOf<TrackItem?>(null) }
    val handleTrackInfo: (TrackItem) -> Unit = { track ->
        if (onTrackInfo != null) onTrackInfo(track) else localInfoTrack = track
    }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val titleRevealPx = with(density) { (if (layout.isCompactHeight) 180.dp else 235.dp).toPx() }.toInt()
    val showStickyTitle by remember(titleRevealPx, layout.isTwoColumnDetail) {
        derivedStateOf {
            !layout.isTwoColumnDetail &&
                (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleRevealPx)
        }
    }
    val heroScrolledOut by remember(layout.isTwoColumnDetail) {
        derivedStateOf { !layout.isTwoColumnDetail && listState.firstVisibleItemIndex > 0 }
    }

    val openArtistAction: () -> Unit = {
        if (onOpenArtist != null) {
            onOpenArtist()
        } else {
            onOpenArtistByName(album.artist, album.thumbnailUrl)
        }
    }

    val shareAlbumAction: () -> Unit = {
        if (onShareAlbum != null) {
            onShareAlbum()
        } else {
            val shareText = when {
                album.id.startsWith("MPREb_") ->
                    "${album.title} — ${album.artist}: https://music.youtube.com/browse/${album.id}"
                album.id.startsWith("OLAK5uy_") ->
                    "${album.title} — ${album.artist}: https://music.youtube.com/playlist?list=${album.id}"
                else ->
                    "${album.title} — ${album.artist} · YonSound"
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        },
                        strings.share
                    )
                )
            }
        }
    }

    val totalDurationMs = remember(catalog.tracks) {
        if (catalog.tracks.isEmpty()) {
            0L
        } else {
            val knownCount = catalog.tracks.count { it.durationMs > 0L }
            val completeEnough = if (catalog.tracks.size <= 8) {
                knownCount == catalog.tracks.size
            } else {
                knownCount * 5 >= catalog.tracks.size * 4
            }
            if (completeEnough) catalog.tracks.sumOf { it.durationMs.coerceAtLeast(0L) } else 0L
        }
    }

    val heroBlock: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val coverSize = if (layout.isCompactHeight) 140.dp else 196.dp
            Box(
                modifier = Modifier
                    .size(coverSize)
                    .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.dp, palette.borderColor, RoundedCornerShape(22.dp))
            ) {
                TrackArtwork(
                    url = album.thumbnailUrl,
                    contentDescription = album.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 22.dp,
                    smartCenterSquare = true
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = album.title,
                    style = if (layout.isCompactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                PastelClickableSurface(
                    onClick = openArtistAction,
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    pressedScale = 0.96f
                ) {
                    Text(
                        text = album.artist,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                val meta = remember(album.type, album.year, catalog.tracks.size, totalDurationMs, strings.isIndonesian) {
                    val totalDur = formatTotalAlbumDuration(totalDurationMs, strings)
                    buildString {
                        append(album.type?.takeIf { it.isNotBlank() } ?: "Album")
                        if (!album.year.isNullOrBlank()) {
                            append(" · ")
                            append(album.year)
                        }
                        if (catalog.tracks.isNotEmpty()) {
                            append(" · ")
                            append(strings.songCount(catalog.tracks.size))
                        }
                        if (totalDur.isNotEmpty()) {
                            append(" · ")
                            append(totalDur)
                        }
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Consistent Centered Action Bar: Shuffle • Play • Save Album
            if (!catalog.loading) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (catalog.tracks.isNotEmpty()) {
                        val shuffleHeroInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { onPlay(0, true) },
                            interactionSource = shuffleHeroInteraction,
                            shape = CircleShape,
                            color = palette.fillBase,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.95.dp, palette.borderColor),
                            pressedScale = 0.91f,
                            hapticOnTap = true,
                            modifier = Modifier.size(44.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Shuffle,
                                interactionSource = shuffleHeroInteraction,
                                contentDescription = strings.shuffle,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        val playHeroInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { onPlay(0, false) },
                            interactionSource = playHeroInteraction,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            pressedScale = 0.93f,
                            hapticOnTap = true,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Play,
                                    interactionSource = playHeroInteraction,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = strings.play,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    HeartToggleCircleButton(
                        liked = isAlbumSaved,
                        contentDescription = if (isAlbumSaved) strings.remove else strings.save,
                        onClick = onToggleSaveAlbum
                    )
                }
            }
        }
    }

    val tracksBody: @Composable (Modifier) -> Unit = { mod ->
        LazyColumn(
            state = listState,
            modifier = mod,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!layout.isTwoColumnDetail) {
                item(key = "album_hero_block") { heroBlock() }
            }

            when {
                catalog.loading -> item(key = "album_loading") {
                    ExploreLoadingSkeleton(compactLayout = layout.isCompactHeight)
                }
                catalog.failed -> item(key = "album_failed") {
                    CatalogMessage(strings.t("Gagal memuat album.", "Failed to load album."), onRetry)
                }
                catalog.tracks.isEmpty() -> item(key = "album_empty") {
                    CatalogMessage(strings.t("Belum ada lagu.", "No songs yet."))
                }
                else -> {
                    item(key = "album_grouped_tracks") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .liquidGlass(shape = RoundedCornerShape(22.dp), borderWidth = 0.9.dp)
                        ) {
                            catalog.tracks.forEachIndexed { index, track ->
                                GroupedTrackRow(
                                    track = track,
                                    isPlaying = track.id == activeTrackId,
                                    isLiked = track.id in likedIds,
                                    onClick = { onPlay(index, false) },
                                    onToggleLike = { onToggleLike(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onTrackInfo = { handleTrackInfo(track) },
                                    trackNumber = index + 1,
                                    showArtwork = false
                                )
                                if (index < catalog.tracks.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    CollapsibleMenuContainer(
        collapsed = collapsed,
        onCollapsedChange = { collapsed = it }
    ) {
        DetailStickyCollapsibleHeader(
            idleTitle = album.type?.takeIf { it.isNotBlank() } ?: strings.albums,
            scrolledTitle = album.title,
            isScrolled = showStickyTitle || layout.isTwoColumnDetail,
            showQuickPlay = heroScrolledOut && catalog.tracks.isNotEmpty() && !catalog.loading,
            onBack = onBack,
            onQuickPlay = { onPlay(0, false) }
        ) { dismiss ->
            if (catalog.tracks.isNotEmpty() && onDownloadAlbum != null) {
                DropdownMenuItem(
                    text = { Text(strings.t("Unduh album offline", "Download album offline")) },
                    leadingIcon = {
                        Icon(YonsoundIcons.RestoreImport, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        dismiss()
                        onDownloadAlbum()
                    }
                )
            }
            if (onAddAlbumToFolder != null) {
                DropdownMenuItem(
                    text = { Text(strings.t("Tambah ke folder", "Add to folder")) },
                    leadingIcon = {
                        Icon(YonsoundIcons.FolderMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        dismiss()
                        onAddAlbumToFolder()
                    }
                )
            }
            if (catalog.tracks.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text(strings.addToQueue) },
                    leadingIcon = {
                        Icon(YonsoundIcons.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        dismiss()
                        onAddAlbumToQueue()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(strings.t("Buka artis", "View artist")) },
                leadingIcon = {
                    Icon(YonsoundIcons.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    dismiss()
                    openArtistAction()
                }
            )
            DropdownMenuItem(
                text = { Text(strings.share) },
                leadingIcon = {
                    Icon(YonsoundIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    dismiss()
                    shareAlbumAction()
                }
            )
        }

        if (layout.isTwoColumnDetail) {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.40f)
                        .fillMaxHeight()
                        .padding(start = 20.dp, top = 8.dp, bottom = 16.dp)
                ) {
                    heroBlock()
                }
                tracksBody(Modifier.weight(0.60f).fillMaxHeight())
            }
        } else {
            tracksBody(Modifier.weight(1f).fillMaxWidth())
        }
    }

    localInfoTrack?.let { infoTrack ->
        TrackInfoSheet(
            track = infoTrack,
            onDismiss = { localInfoTrack = null }
        )
    }
}
