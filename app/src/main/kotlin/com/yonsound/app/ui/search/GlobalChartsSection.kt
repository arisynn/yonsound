package com.yonsound.app.ui.search

import com.yonsound.app.ui.components.GroupedTrackRow
import com.yonsound.app.ui.components.PagerDotIndicator
import com.yonsound.app.ui.components.shortLabel
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LiquidGlassTokens
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.liquidGlass
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.ChartCatalogEntry
import com.yonsound.engine.api.ChartCategory
import com.yonsound.engine.api.ChartPlaylist
import com.yonsound.engine.api.DiscoverFeed
import com.yonsound.engine.api.MoodGenreChip
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem

internal fun chartCategoryLabel(category: ChartCategory, strings: YonsoundStrings): String = when (category) {
    ChartCategory.GLOBAL -> "Global"
    ChartCategory.COUNTRY -> strings.t("Negara", "Country")
    ChartCategory.GENRE -> "Genre"
    ChartCategory.TRENDING -> "Trending"
}

@Composable
internal fun GlobalChartsShowcaseSection(
    catalog: List<ChartCatalogEntry>,
    selectedCategory: ChartCategory,
    selectedChartId: String,
    loadedCharts: Map<String, ChartPlaylist>,
    loadingChartId: String?,
    activeTrackId: String?,
    likedIds: Set<String>,
    palette: LiquidGlassTokens,
    onSelectCategory: (ChartCategory) -> Unit,
    onSelectChart: (String) -> Unit,
    onOpenChartDetail: (ChartPlaylist) -> Unit,
    onPlayChartTrack: (TrackItem, ChartPlaylist) -> Unit,
    onToggleLike: (TrackItem) -> Unit,
    onAddToQueue: (TrackItem) -> Unit,
    onPlayNext: (TrackItem) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onTrackInfo: (TrackItem) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val entriesInCategory = remember(catalog, selectedCategory) {
        catalog.filter { it.category == selectedCategory }
    }
    val activeEntry = remember(entriesInCategory, selectedChartId) {
        entriesInCategory.firstOrNull { it.id == selectedChartId } ?: entriesInCategory.firstOrNull()
    }
    val activeChart = activeEntry?.let { loadedCharts[it.id] }
    val isLoadingActive = activeEntry != null && loadingChartId == activeEntry.id && activeChart?.tracks.isNullOrEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.ChartTrending,
                active = true,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = strings.globalCharts,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (activeChart != null && activeChart.tracks.isNotEmpty()) {
                PastelClickableSurface(
                    onClick = { onOpenChartDetail(activeChart) },
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    pressedScale = 0.94f
                ) {
                    Text(
                        text = strings.t("Semua", "See all"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // Row 1: Category selector tabs (Global · Country · Genre · Trending)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ChartCategory.entries, key = { "chart_cat_${it.name}" }) { category ->
                val isSelected = category == selectedCategory
                val chipBg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else palette.fillBase,
                    animationSpec = tween(180),
                    label = "chart_cat_bg_${category.name}"
                )
                val chipFg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    animationSpec = tween(180),
                    label = "chart_cat_fg_${category.name}"
                )
                val chipBorder by animateColorAsState(
                    targetValue = if (isSelected) Color.Transparent else palette.borderColor,
                    animationSpec = tween(180),
                    label = "chart_cat_bd_${category.name}"
                )
                PastelClickableSurface(
                    onClick = { onSelectCategory(category) },
                    shape = CircleShape,
                    color = chipBg,
                    contentColor = chipFg,
                    border = BorderStroke(0.85.dp, chipBorder),
                    pressedScale = 0.93f,
                    hapticOnTap = !isSelected
                ) {
                    Text(
                        text = chartCategoryLabel(category, strings),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Row 2: Official chart selector chips inside the chosen category
        if (entriesInCategory.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(entriesInCategory, key = { "chart_entry_${it.id}" }) { entry ->
                    val isSelected = entry.id == activeEntry?.id
                    val chipBg by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
                        animationSpec = tween(180),
                        label = "chart_ent_bg_${entry.id}"
                    )
                    val chipFg by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "chart_ent_fg_${entry.id}"
                    )
                    val chipBorder by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else palette.borderColor,
                        animationSpec = tween(180),
                        label = "chart_ent_bd_${entry.id}"
                    )
                    PastelClickableSurface(
                        onClick = { onSelectChart(entry.id) },
                        shape = CircleShape,
                        color = chipBg,
                        contentColor = chipFg,
                        border = BorderStroke(0.85.dp, chipBorder),
                        pressedScale = 0.93f,
                        hapticOnTap = !isSelected
                    ) {
                        Text(
                            text = entry.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Active chart title + official source attribution
        if (activeEntry != null) {
            val effectiveSource = activeChart?.source ?: activeEntry.source
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = activeEntry.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = effectiveSource.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }

        val chartTracks = activeChart?.tracks.orEmpty()
        if (isLoadingActive) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.4.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else if (chartTracks.isNotEmpty() && activeChart != null) {
            val pages = remember(chartTracks) { chartTracks.take(20).chunked(4) }
            val pagerState = rememberPagerState(pageCount = { pages.size })
            LaunchedEffect(activeChart.id) {
                if (pagerState.currentPage != 0) {
                    pagerState.scrollToPage(0)
                }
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
                        val rank = pageIdx * 4 + localIdx + 1
                        GroupedTrackRow(
                            useSearchCover = true,
                            track = track,
                            isPlaying = track.id == activeTrackId,
                            isLiked = track.id in likedIds,
                            onClick = { onPlayChartTrack(track, activeChart) },
                            onToggleLike = { onToggleLike(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onTrackInfo = { onTrackInfo(track) },
                            trackNumber = rank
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
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
            }
        } else if (activeEntry != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(20.dp), borderWidth = 0.9.dp)
                    .padding(vertical = 18.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                PastelClickableSurface(
                    onClick = { onSelectChart(activeEntry.id) },
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = BorderStroke(0.85.dp, palette.borderColor),
                    pressedScale = 0.94f
                ) {
                    Text(
                        text = strings.t("Muat ulang chart", "Reload chart"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

