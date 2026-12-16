package com.yonsound.app.ui.search

import com.yonsound.app.ui.components.ArtistArtwork
import com.yonsound.app.ui.theme.LiquidGlassTokens
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.MoodGenreChip
import com.yonsound.engine.api.SearchTopResult
import com.yonsound.engine.api.TopResultType
import com.yonsound.engine.api.TrackItem

// The resolved CDN variant is the Coil data/cache key. Original domain models keep full resolution.
@Composable
internal fun searchCover(url: String?, size: androidx.compose.ui.unit.Dp): String? {
    val pixels = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    return remember(url, pixels) { com.yonsound.engine.api.searchArtworkUrl(url, pixels) }
}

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
            ArtistArtwork(searchCover(artist.thumbnailUrl, 42.dp), Modifier.size(42.dp))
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
        Box(
            modifier = Modifier
                .size(62.dp)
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
                    model = searchCover(topResult.thumbnailUrl, 62.dp),
                    contentDescription = topResult.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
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

        // One labelled action per card. An album opens its detail, it does not start playback.
        val plays = topResult.type == TopResultType.SONG
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (plays) MaterialTheme.colorScheme.primary else palette.fillBase),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (plays) YonsoundIcons.Play else YonsoundIcons.ChevronRight,
                contentDescription = if (plays) strings.play else strings.t("Buka", "Open"),
                tint = if (plays) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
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
