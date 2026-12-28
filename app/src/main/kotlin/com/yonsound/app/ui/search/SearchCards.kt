package com.yonsound.app.ui.search

import com.yonsound.app.ui.components.ArtistArtwork
import com.yonsound.app.ui.player.MiniPeekingVinylCover
import androidx.compose.ui.draw.shadow
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.app.ui.theme.LiquidGlassTokens
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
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

@Composable
internal fun GroupedArtistRow(
    artist: ArtistItem,
    onClick: () -> Unit,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        contentAlignment = Alignment.CenterStart,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ArtistArtwork(artist, Modifier.size(42.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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

@Composable
internal fun SearchAutocompleteCard(
    isEmptyQuery: Boolean,
    historyItems: List<String>,
    suggestionItems: List<String>,
    onSelect: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    Column(
        modifier = modifier
            .liquidGlass(shape = RoundedCornerShape(20.dp), emphasized = true, borderWidth = 0.9.dp)
            .padding(vertical = 4.dp)
    ) {
        if (isEmptyQuery && historyItems.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.recentSearches,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onClearHistory,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = strings.clear,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        val totalRows = historyItems.size + suggestionItems.size
        var rendered = 0

        historyItems.forEach { historyQuery ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressBounceClickable(pressedScale = 0.99f) { onSelect(historyQuery) }
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = YonsoundIcons.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = historyQuery,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val removeHistInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { onRemoveHistory(historyQuery) },
                    interactionSource = removeHistInteraction,
                    modifier = Modifier
                        .size(34.dp)
                        .pressBounceScale(removeHistInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Close,
                        interactionSource = removeHistInteraction,
                        contentDescription = "Hapus riwayat $historyQuery",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            rendered++
            if (rendered < totalRows) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
        }

        suggestionItems.forEach { suggestion ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressBounceClickable(pressedScale = 0.99f) { onSelect(suggestion) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = YonsoundIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            rendered++
            if (rendered < totalRows) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
        }
    }
}

@Composable
internal fun SearchTopResultCard(
    topResult: SearchTopResult,
    palette: LiquidGlassTokens,
    onPlayTrack: (TrackItem) -> Unit,
    onOpenArtist: (ArtistItem) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val badgeLabel = when (topResult.type) {
        TopResultType.SONG -> strings.songs
        TopResultType.ARTIST -> strings.artists
        TopResultType.ALBUM -> strings.albums
    }
    val artworkShape = if (topResult.type == TopResultType.ARTIST) CircleShape else RoundedCornerShape(14.dp)
    val onCardClick: () -> Unit = {
        when (topResult.type) {
            TopResultType.SONG -> topResult.track?.let(onPlayTrack)
            TopResultType.ARTIST -> topResult.artist?.let(onOpenArtist)
            TopResultType.ALBUM -> topResult.album?.let(onOpenAlbum)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressBounceClickable(pressedScale = 0.985f, hapticOnTap = true, onClick = onCardClick)
            .liquidGlass(shape = RoundedCornerShape(22.dp), emphasized = true, borderWidth = 1.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (topResult.type != TopResultType.ARTIST && !topResult.thumbnailUrl.isNullOrBlank()) {
            MiniPeekingVinylCover(
                artworkUrl = topResult.thumbnailUrl,
                contentDescription = topResult.title,
                isDark = palette.isDark,
                sleeveSize = 66.dp,
                cornerRadius = 18.dp,
                peekOffset = 18.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(artworkShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (topResult.type) {
                        TopResultType.SONG -> YonsoundIcons.MusicNote
                        TopResultType.ARTIST -> YonsoundIcons.Person
                        TopResultType.ALBUM -> YonsoundIcons.Album
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp)
                )
                if (!topResult.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = topResult.thumbnailUrl.withArtworkSize(180),
                        contentDescription = topResult.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = topResult.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (topResult.subtitle.isNotBlank()) {
                Text(
                    text = topResult.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val topTrack = topResult.track
        val topAlbum = topResult.album
        val topArtist = topResult.artist
        when {
            topResult.type == TopResultType.SONG && topTrack != null -> {
                val playTopInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onPlayTrack(topTrack) },
                    interactionSource = playTopInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.90f,
                    hapticOnTap = true,
                    modifier = Modifier
                        .size(42.dp)
                        .shadow(
                            elevation = 7.dp,
                            shape = CircleShape,
                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
                        )
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Play,
                        active = true,
                        interactionSource = playTopInteraction,
                        contentDescription = "Putar ${topResult.title}",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            topResult.type == TopResultType.ALBUM && topAlbum != null -> {
                val playAlbInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onOpenAlbum(topAlbum) },
                    interactionSource = playAlbInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.92f,
                    hapticOnTap = true
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Play,
                            interactionSource = playAlbInteraction,
                            contentDescription = strings.play,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = strings.play,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            topResult.type == TopResultType.ARTIST && topArtist != null -> {
                val openArtInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = { onOpenArtist(topArtist) },
                    interactionSource = openArtInteraction,
                    shape = CircleShape,
                    color = palette.fillBase,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.85.dp, palette.borderColor),
                    pressedScale = 0.92f,
                    hapticOnTap = true
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.t("Buka", "Open"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.ChevronRight,
                            interactionSource = openArtInteraction,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoodGenreChipRow(
    chips: List<MoodGenreChip>,
    palette: LiquidGlassTokens,
    onSelectChip: (MoodGenreChip) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(chips, key = { "mood_chip_${it.title}_${it.params.orEmpty()}" }) { chip ->
            PastelClickableSurface(
                onClick = { onSelectChip(chip) },
                shape = CircleShape,
                color = palette.fillBase,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.85.dp, palette.borderColor),
                pressedScale = 0.93f,
                hapticOnTap = true
            ) {
                Text(
                    text = chip.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}
