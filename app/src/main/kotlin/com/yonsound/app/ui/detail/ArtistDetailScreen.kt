package com.yonsound.app.ui.detail

import com.yonsound.app.state.ArtistCatalogState
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.app.ui.components.CatalogMessage
import com.yonsound.app.ui.components.DetailStickyCollapsibleHeader
import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.HeartToggleCircleButton
import com.yonsound.app.ui.components.LocalBottomDockInset
import com.yonsound.app.ui.components.PagerDotIndicator
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.player.CollapsibleMenuContainer
import com.yonsound.app.ui.player.TrackInfoSheet
import com.yonsound.app.ui.player.YonsoundLayoutSpec
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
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

internal fun formatArtistMetaLine(
    monthlyListeners: String?,
    trackCount: Int,
    releaseCount: Int,
    strings: YonsoundStrings
): String {
    val cleanListeners = monthlyListeners
        ?.trim()
        ?.replace(Regex("\\s+"), " ")
        ?.takeIf { it.isNotBlank() }
    return buildString {
        if (cleanListeners != null) append(cleanListeners)
        if (trackCount > 0) {
            if (isNotEmpty()) append(" · ")
            append(strings.songCount(trackCount))
        } else if (releaseCount > 0) {
            if (isNotEmpty()) append(" · ")
            append(if (strings.isIndonesian) "$releaseCount rilisan" else "$releaseCount releases")
        }
    }
}


/**
 * Redesigned Solid Pastel Blue Mist Artist Detail Screen:
 * - Uniform ~12% portrait header spacing with scrolling title reveal & compact `⋯` action menu
 * - Centered Hero with wide artist photo melting into Solid Pastel Blue Mist + centered Acak · Putar · Suka Artis
 * - "Rilisan terbaru" horizontal solid pastel card
 * - "Populer" 5-song HorizontalPager + dot indicator
 * - "Album (N)" & "Single & EP (N)" shelves with expandable "Lihat semua" full-discography view
 * - Adaptive 2-column split on tablet / landscape!
 */
@Composable
internal fun RedesignedArtistDetailScreen(
    catalog: ArtistCatalogState,
    layout: YonsoundLayoutSpec,
    activeTrackId: String?,
    likedIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: (Int, Boolean) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    isArtistLiked: Boolean = false,
    onToggleLikeArtist: () -> Unit = {},
    onStartArtistRadio: (() -> Unit)? = null,
    onAddArtistToFolder: (() -> Unit)? = null,
    onTrackInfo: ((TrackItem) -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
    val palette = rememberGlassPalette()
    var collapsed by rememberSaveable(catalog.artist.id) { mutableFloatStateOf(0f) }
    var localInfoTrack by remember { mutableStateOf<TrackItem?>(null) }
    val handleTrackInfo: (TrackItem) -> Unit = { track ->
        if (onTrackInfo != null) onTrackInfo(track) else localInfoTrack = track
    }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val titleRevealPx = with(density) { (if (layout.isCompactHeight) 140.dp else 190.dp).toPx() }.toInt()
    val showStickyTitle by remember(titleRevealPx, layout.isTwoColumnDetail) {
        derivedStateOf {
            !layout.isTwoColumnDetail &&
                (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleRevealPx)
        }
    }
    val heroScrolledOut by remember(layout.isTwoColumnDetail) {
        derivedStateOf { !layout.isTwoColumnDetail && listState.firstVisibleItemIndex > 0 }
    }

    val shareArtist: () -> Unit = {
        val shareText = "${catalog.artist.name}: https://yonsound.my.id/ar/${android.net.Uri.encode(catalog.artist.id)}"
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

    val heroBlock: @Composable () -> Unit = {
        val bannerUrl = catalog.bannerUrl ?: catalog.artist.thumbnailUrl
        val bgSurface = MaterialTheme.colorScheme.background
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Wide soft-blended artist hero frame
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (layout.isCompactHeight) 140.dp else 188.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
            ) {
                if (!bannerUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = bannerUrl.withArtworkSize(544),
                        contentDescription = catalog.artist.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            YonsoundIcons.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }
                // Soft Blue Mist melt gradient from hero bottom into Solid Pastel background
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.52f to bgSurface.copy(alpha = 0.28f),
                                0.86f to bgSurface.copy(alpha = 0.84f),
                                1.0f to bgSurface
                            )
                        )
                )
                // Artist name & compact listener subtitle anchored at bottom of hero
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = catalog.artist.name,
                        style = if (layout.isCompactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaLine = remember(
                        catalog.monthlyListeners,
                        catalog.tracks.size,
                        catalog.albums.size,
                        catalog.singlesAndEps.size,
                        strings.isIndonesian
                    ) {
                        formatArtistMetaLine(
                            monthlyListeners = catalog.monthlyListeners,
                            trackCount = catalog.tracks.size,
                            releaseCount = catalog.albums.size + catalog.singlesAndEps.size,
                            strings = strings
                        )
                    }
                    if (metaLine.isNotEmpty()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Centered round action row: Acak • Putar (Primary large) • Suka Artis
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
                        liked = isArtistLiked,
                        contentDescription = if (isArtistLiked) strings.t("Batal suka", "Unlike") else strings.t("Sukai", "Like"),
                        onClick = onToggleLikeArtist
                    )
                }
            }

            // Latest release card
            catalog.latestRelease?.let { latest ->
                PastelClickableSurface(
                    onClick = { onOpenAlbum(latest) },
                    shape = RoundedCornerShape(18.dp),
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.95.dp, palette.borderColor),
                    pressedScale = 0.975f,
                    hapticOnTap = true,
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackArtwork(
                            url = latest.thumbnailUrl,
                            contentDescription = latest.title,
                            modifier = Modifier.size(58.dp),
                            cornerRadius = 12.dp,
                            smartCenterSquare = true
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = strings.t("Rilisan terbaru", "Latest release"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = latest.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val relMeta = buildString {
                                append(latest.type ?: "Album")
                                if (!latest.year.isNullOrBlank()) {
                                    append(" · ")
                                    append(latest.year)
                                }
                            }
                            Text(
                                text = relMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            YonsoundIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    val discographyBody: @Composable (Modifier) -> Unit = { mod ->
        LazyColumn(
            state = listState,
            modifier = mod,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp + LocalBottomDockInset.current),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!layout.isTwoColumnDetail) {
                item(key = "artist_hero_block") { heroBlock() }
            }

            when {
                catalog.loading -> item(key = "artist_loading") {
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
                }
                catalog.failed -> item(key = "artist_failed") {
                    CatalogMessage(strings.t("Gagal memuat artis.", "Failed to load artist."), onRetry)
                }
                catalog.tracks.isEmpty() && catalog.albums.isEmpty() && catalog.singlesAndEps.isEmpty() -> item(key = "artist_empty") {
                    CatalogMessage(strings.t("Belum ada katalog.", "No catalog available."))
                }
                else -> {
                    // Section 1: Popular — 5-song HorizontalPager + Dot Indicator
                    if (catalog.tracks.isNotEmpty()) {
                        item(key = "artist_popular_section") {
                            val pages = remember(catalog.tracks) {
                                catalog.tracks.take(20).chunked(5)
                            }
                            val pagerState = rememberPagerState(pageCount = { pages.size })
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = strings.t("Populer", "Popular"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = strings.songCount(catalog.tracks.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                HorizontalPager(
                                    state = pagerState,
                                    pageSpacing = 12.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) { pageIdx ->
                                    val pageTracks = pages[pageIdx]
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                                    ) {
                                        pageTracks.forEachIndexed { localIdx, track ->
                                            val globalIdx = pageIdx * 5 + localIdx
                                            GroupedTrackRow(
                                                track = track,
                                                isPlaying = track.id == activeTrackId,
                                                isLiked = track.id in likedIds,
                                                onClick = { onPlay(globalIdx, false) },
                                                onToggleLike = { onToggleLike(track) },
                                                onAddToQueue = { onAddToQueue(track) },
                                                onPlayNext = { onPlayNext(track) },
                                                onAddToPlaylist = { onAddToPlaylist(track) },
                                                onTrackInfo = { handleTrackInfo(track) }
                                            )
                                            if (localIdx < pageTracks.lastIndex) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                                    modifier = Modifier.padding(horizontal = 12.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (pages.size > 1) {
                                    PagerDotIndicator(
                                        pageCount = pages.size,
                                        currentPage = pagerState.currentPage,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Section 2: Albums
                    if (catalog.albums.isNotEmpty()) {
                        item(key = "artist_albums_section") {
                            ArtistReleaseShelf(
                                title = "${strings.albums} (${catalog.albums.size})",
                                releases = catalog.albums,
                                showTypeBadge = false,
                                gridColumns = layout.gridColumns,
                                onOpenAlbum = onOpenAlbum
                            )
                        }
                    }

                    // Section 3: Singles & EPs
                    if (catalog.singlesAndEps.isNotEmpty()) {
                        item(key = "artist_singles_section") {
                            ArtistReleaseShelf(
                                title = "${strings.t("Single & EP", "Singles & EPs")} (${catalog.singlesAndEps.size})",
                                releases = catalog.singlesAndEps,
                                showTypeBadge = true,
                                gridColumns = layout.gridColumns,
                                onOpenAlbum = onOpenAlbum
                            )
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
            idleTitle = strings.artists,
            scrolledTitle = catalog.artist.name,
            isScrolled = showStickyTitle || layout.isTwoColumnDetail,
            showQuickPlay = heroScrolledOut && catalog.tracks.isNotEmpty() && !catalog.loading,
            onBack = onBack,
            onQuickPlay = { onPlay(0, false) }
        ) { dismiss ->
            if (onAddArtistToFolder != null) {
                DropdownMenuItem(
                    text = { Text(strings.t("Tambah ke folder", "Add to folder")) },
                    leadingIcon = {
                        Icon(YonsoundIcons.FolderMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        dismiss()
                        onAddArtistToFolder()
                    }
                )
            }
            if (onStartArtistRadio != null) {
                DropdownMenuItem(
                    text = { Text(strings.startRadio) },
                    leadingIcon = {
                        Icon(YonsoundIcons.VinylDisc, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        dismiss()
                        onStartArtistRadio()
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
                        catalog.tracks.take(20).forEach { onAddToQueue(it) }
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(strings.share) },
                leadingIcon = {
                    Icon(YonsoundIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    dismiss()
                    shareArtist()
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
                        .weight(0.42f)
                        .fillMaxHeight()
                        .padding(start = 20.dp, top = 8.dp, bottom = 16.dp)
                ) {
                    heroBlock()
                }
                discographyBody(Modifier.weight(0.58f).fillMaxHeight())
            }
        } else {
            discographyBody(Modifier.weight(1f).fillMaxWidth())
        }
    }

    localInfoTrack?.let { infoTrack ->
        TrackInfoSheet(
            track = infoTrack,
            onDismiss = { localInfoTrack = null }
        )
    }
}

@Composable
internal fun ArtistReleaseShelf(
    title: String,
    releases: List<AlbumItem>,
    showTypeBadge: Boolean,
    gridColumns: Int,
    onOpenAlbum: (AlbumItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val canExpand = releases.size > 4

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (canExpand) {
                PastelClickableSurface(
                    onClick = { expanded = !expanded },
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    pressedScale = 0.94f,
                    hapticOnTap = true
                ) {
                    Text(
                        text = if (expanded) strings.t("Ringkas", "Less") else strings.t("Lihat semua", "See all"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        AnimatedContent(
            targetState = expanded && canExpand,
            transitionSpec = { YonsoundMotion.contentStateTransition() },
            label = "artist_release_shelf_$title"
        ) { showAllGrid ->
            if (showAllGrid) {
                val cols = gridColumns.coerceIn(2, 4)
                val rows = remember(releases, cols) { releases.chunked(cols) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { release ->
                                ArtistReleaseCard(
                                    release = release,
                                    showTypeBadge = showTypeBadge,
                                    onClick = { onOpenAlbum(release) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(cols - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(releases, key = { "rel_${title}_${it.id}" }) { release ->
                        ArtistReleaseCard(
                            release = release,
                            showTypeBadge = showTypeBadge,
                            onClick = { onOpenAlbum(release) },
                            modifier = Modifier.width(132.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArtistReleaseCard(
    release: AlbumItem,
    showTypeBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberGlassPalette()
    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.85.dp, palette.borderColor),
        pressedScale = 0.96f,
        hapticOnTap = true,
        contentAlignment = Alignment.TopStart,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                TrackArtwork(
                    url = release.thumbnailUrl,
                    contentDescription = release.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 11.dp,
                    smartCenterSquare = true
                )
                if (showTypeBadge) {
                    val badgeLabel = release.type?.takeIf { it.isNotBlank() } ?: "Single"
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = release.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = release.year?.takeIf { it.isNotBlank() } ?: (release.type ?: "Album"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

