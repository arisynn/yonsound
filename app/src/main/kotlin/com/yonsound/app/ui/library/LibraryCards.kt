package com.yonsound.app.ui.library

import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.engine.core.withArtworkSize
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.FolderEntryType
import com.yonsound.engine.api.LibraryFolder
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.TrackItem

@Composable
internal fun UnifiedPlaylistRow(
    playlist: PlaylistItem,
    onOpen: () -> Unit,
    onQuickPlay: () -> Unit,
    onTogglePin: () -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val pinInteraction = remember { MutableInteractionSource() }

    PastelClickableSurface(
        onClick = onOpen,
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        hapticOnTap = true,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val coverUrl = playlist.thumbnailUrl ?: playlist.tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            TrackArtwork(
                url = coverUrl,
                contentDescription = playlist.title,
                modifier = Modifier.size(48.dp),
                cornerRadius = 11.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = strings.songCount(playlist.tracks.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (playlist.tracks.isNotEmpty()) {
                val quickPlayInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onQuickPlay,
                    interactionSource = quickPlayInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    pressedScale = 0.88f,
                    hapticOnTap = true,
                    modifier = Modifier.size(32.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Play,
                        interactionSource = quickPlayInteraction,
                        contentDescription = strings.play,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            IconButton(
                onClick = onTogglePin,
                interactionSource = pinInteraction,
                modifier = Modifier
                    .size(34.dp)
                    .pressBounceScale(pinInteraction, pressedScale = 0.86f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Pin,
                    active = playlist.isPinned,
                    interactionSource = pinInteraction,
                    contentDescription = if (playlist.isPinned) strings.unpin else strings.pin,
                    tint = if (playlist.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun LibraryArtistStripTile(
    entry: LibraryArtistEntry,
    onClick: () -> Unit
) {
    val palette = rememberGlassPalette()
    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.95f,
        hapticOnTap = true,
        modifier = Modifier.width(78.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(66.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
                        .border(1.dp, palette.borderColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (!entry.artist.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.artist.thumbnailUrl.withArtworkSize(180),
                            contentDescription = entry.artist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = YonsoundIcons.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                if (entry.isLiked) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.background),
                        modifier = Modifier
                            .size(20.dp)
                            .align(Alignment.BottomEnd)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.FavoriteFilled,
                                contentDescription = "Artis disukai",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
            }
            Text(
                text = entry.artist.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun LibraryArtistGridCard(
    entry: LibraryArtistEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberGlassPalette()
    PastelClickableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.85.dp, palette.borderColor),
        pressedScale = 0.96f,
        hapticOnTap = true,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(modifier = Modifier.size(68.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
                        .border(1.dp, palette.borderColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (!entry.artist.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = entry.artist.thumbnailUrl.withArtworkSize(180),
                            contentDescription = entry.artist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = YonsoundIcons.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                if (entry.isLiked) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.5.dp, palette.fillBase),
                        modifier = Modifier
                            .size(20.dp)
                            .align(Alignment.BottomEnd)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.FavoriteFilled,
                                contentDescription = "Artis disukai",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = entry.artist.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val strings = LocalYonsoundStrings.current
                val sub = when {
                    entry.trackCount > 0 -> strings.songCount(entry.trackCount)
                    entry.isLiked -> strings.liked
                    else -> strings.artists
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun LibraryAlbumCard(
    entry: LibraryAlbumEntry,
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
                    url = entry.album.thumbnailUrl,
                    contentDescription = entry.album.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 11.dp,
                    smartCenterSquare = true
                )
                if (entry.isSaved) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YonsoundIcons.FavoriteFilled,
                                contentDescription = "Album tersimpan",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = entry.album.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val strings = LocalYonsoundStrings.current
                val subtitle = buildString {
                    append(entry.album.artist)
                    if (!entry.album.year.isNullOrBlank()) {
                        append(" · ")
                        append(entry.album.year)
                    } else if (entry.tracks.isNotEmpty()) {
                        append(" · ")
                        append(strings.songCount(entry.tracks.size))
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun PlaylistLayoutToggleButton(
    isGrid: Boolean,
    onToggle: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val interaction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onToggle,
        interactionSource = interaction,
        shape = CircleShape,
        color = if (isGrid) MaterialTheme.colorScheme.primaryContainer else palette.fillBase,
        contentColor = if (isGrid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            0.85.dp,
            if (isGrid) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else palette.borderColor
        ),
        pressedScale = 0.91f,
        hapticOnTap = true,
        modifier = Modifier.size(30.dp)
    ) {
        PressableDualStateIcon(
            icon = if (isGrid) YonsoundIcons.Dual.ViewGrid else YonsoundIcons.Dual.ViewList,
            active = isGrid,
            interactionSource = interaction,
            contentDescription = if (isGrid) strings.t("Tampilan daftar", "List view") else strings.t("Tampilan grid", "Grid view"),
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
internal fun UnifiedPlaylistGridCard(
    playlist: PlaylistItem,
    onOpen: () -> Unit,
    onQuickPlay: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val cardInteraction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onOpen,
        interactionSource = cardInteraction,
        shape = RoundedCornerShape(18.dp),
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
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                TrackArtwork(
                    url = playlist.thumbnailUrl ?: playlist.tracks.firstOrNull()?.thumbnailUrl,
                    contentDescription = playlist.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 12.dp,
                    smartCenterSquare = true
                )
                val pinInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onTogglePin,
                    interactionSource = pinInteraction,
                    shape = CircleShape,
                    color = if (playlist.isPinned) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                    },
                    contentColor = if (playlist.isPinned) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    pressedScale = 0.88f,
                    hapticOnTap = true,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Pin,
                        active = playlist.isPinned,
                        interactionSource = pinInteraction,
                        contentDescription = if (playlist.isPinned) strings.unpin else strings.pin,
                        modifier = Modifier.size(13.dp)
                    )
                }
                if (playlist.tracks.isNotEmpty()) {
                    val playInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onQuickPlay,
                        interactionSource = playInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.88f,
                        hapticOnTap = true,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(30.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Play,
                            active = true,
                            interactionSource = playInteraction,
                            contentDescription = strings.play,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = strings.songCount(playlist.tracks.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

internal fun formatFolderSummary(
    folder: LibraryFolder,
    strings: YonsoundStrings
): String {
    if (folder.items.isEmpty()) return strings.t("Folder kosong", "Empty folder")
    val playlistCount = folder.items.count { it.type == FolderEntryType.PLAYLIST }
    val albumCount = folder.items.count { it.type == FolderEntryType.ALBUM }
    val artistCount = folder.items.count { it.type == FolderEntryType.ARTIST }
    val parts = buildList {
        if (playlistCount > 0) add(strings.playlistCount(playlistCount))
        if (albumCount > 0) add(strings.albumCount(albumCount))
        if (artistCount > 0) add(strings.artistCount(artistCount))
    }
    return parts.joinToString(" · ")
}

internal fun resolveFolderCollageUrls(
    folder: LibraryFolder,
    playlistsById: Map<String, PlaylistItem>
): List<String> {
    val urls = LinkedHashSet<String>()
    for (item in folder.items) {
        if (urls.size >= 4) break
        val direct = item.artworkUrl.trim()
        if (direct.isNotEmpty()) {
            urls += direct
            continue
        }
        if (item.type == FolderEntryType.PLAYLIST) {
            val pl = playlistsById[item.id]
            val plThumb = pl?.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: pl?.tracks?.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            if (!plThumb.isNullOrBlank()) {
                urls += plThumb
            }
        }
    }
    return urls.toList()
}

@Composable
internal fun FolderArtworkBadge(
    artworkUrls: List<String>,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 11.dp,
    showFolderChip: Boolean = true,
    decodeSizePx: Int = 160
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center
    ) {
        when {
            artworkUrls.size >= 4 -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        TrackArtwork(
                            url = artworkUrls[0],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            cornerRadius = 0.dp,
                            decodeSizePx = decodeSizePx
                        )
                        TrackArtwork(
                            url = artworkUrls[1],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            cornerRadius = 0.dp,
                            decodeSizePx = decodeSizePx
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        TrackArtwork(
                            url = artworkUrls[2],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            cornerRadius = 0.dp,
                            decodeSizePx = decodeSizePx
                        )
                        TrackArtwork(
                            url = artworkUrls[3],
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            cornerRadius = 0.dp,
                            decodeSizePx = decodeSizePx
                        )
                    }
                }
            }
            artworkUrls.isNotEmpty() -> {
                TrackArtwork(
                    url = artworkUrls.first(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = cornerRadius,
                    decodeSizePx = decodeSizePx
                )
            }
            else -> {
                Icon(
                    imageVector = YonsoundIcons.FolderMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        if (showFolderChip && artworkUrls.isNotEmpty()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(3.dp)
                    .size(18.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = YonsoundIcons.FolderMusicSolid,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun FolderRowCard(
    folder: LibraryFolder,
    playlistsById: Map<String, PlaylistItem> = emptyMap(),
    onOpen: () -> Unit,
    onQuickPlay: () -> Unit,
    onTogglePin: () -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val pinInteraction = remember { MutableInteractionSource() }
    val collageUrls = remember(folder.items, playlistsById) {
        resolveFolderCollageUrls(folder, playlistsById)
    }

    PastelClickableSurface(
        onClick = onOpen,
        shape = RoundedCornerShape(0.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        pressedScale = 0.99f,
        hapticOnTap = true,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FolderArtworkBadge(
                artworkUrls = collageUrls,
                modifier = Modifier.size(48.dp),
                cornerRadius = 11.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatFolderSummary(folder, strings),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (folder.items.isNotEmpty()) {
                val quickPlayInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onQuickPlay,
                    interactionSource = quickPlayInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                    pressedScale = 0.88f,
                    hapticOnTap = true,
                    modifier = Modifier.size(32.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Play,
                        interactionSource = quickPlayInteraction,
                        contentDescription = strings.t("Putar berurutan", "Play in order"),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            IconButton(
                onClick = onTogglePin,
                interactionSource = pinInteraction,
                modifier = Modifier
                    .size(34.dp)
                    .pressBounceScale(pinInteraction, pressedScale = 0.86f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Pin,
                    active = folder.isPinned,
                    interactionSource = pinInteraction,
                    contentDescription = if (folder.isPinned) strings.unpin else strings.pin,
                    tint = if (folder.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun FolderGridCard(
    folder: LibraryFolder,
    playlistsById: Map<String, PlaylistItem> = emptyMap(),
    onOpen: () -> Unit,
    onQuickPlay: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val cardInteraction = remember { MutableInteractionSource() }
    val collageUrls = remember(folder.items, playlistsById) {
        resolveFolderCollageUrls(folder, playlistsById)
    }

    PastelClickableSurface(
        onClick = onOpen,
        interactionSource = cardInteraction,
        shape = RoundedCornerShape(18.dp),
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
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                FolderArtworkBadge(
                    artworkUrls = collageUrls,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 12.dp,
                    showFolderChip = false,
                    decodeSizePx = 220
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = YonsoundIcons.FolderMusicSolid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                val pinInteraction = remember { MutableInteractionSource() }
                PastelClickableSurface(
                    onClick = onTogglePin,
                    interactionSource = pinInteraction,
                    shape = CircleShape,
                    color = if (folder.isPinned) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                    },
                    contentColor = if (folder.isPinned) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    pressedScale = 0.88f,
                    hapticOnTap = true,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Pin,
                        active = folder.isPinned,
                        interactionSource = pinInteraction,
                        contentDescription = if (folder.isPinned) strings.unpin else strings.pin,
                        modifier = Modifier.size(13.dp)
                    )
                }
                if (folder.items.isNotEmpty()) {
                    val playInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = onQuickPlay,
                        interactionSource = playInteraction,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        pressedScale = 0.88f,
                        hapticOnTap = true,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(30.dp)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Play,
                            active = true,
                            interactionSource = playInteraction,
                            contentDescription = strings.t("Putar berurutan", "Play in order"),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatFolderSummary(folder, strings),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

