@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.yonsound.app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.AlbumItem
import com.yonsound.engine.api.ArtistItem
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.AuthState
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.EqPreset
import com.yonsound.engine.api.HomeRecommendations
import com.yonsound.engine.api.LibraryState
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.PlaylistItem
import com.yonsound.engine.api.PlaylistSource
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.RewindArtistStat
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.SessionHealth
import com.yonsound.engine.api.SmartMix
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.library.PlaylistFileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import com.yonsound.app.ui.player.AnimatedEqualizerBars
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.SmartCenterSquareTransformation
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.app.ui.theme.rememberMistTextureBrush

@Composable
internal fun CatalogSectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
internal fun CatalogMessage(message: String, onRetry: (() -> Unit)? = null) {
    val strings = LocalYonsoundStrings.current
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (onRetry != null) TextButton(onClick = onRetry) { Text(strings.retry) }
    }
}

@Composable
internal fun ArtistArtwork(url: String?, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(220)
            .build()
    }
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(YonsoundIcons.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun AlbumCardItem(
    album: AlbumItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    useSearchCover: Boolean = false
) {
    val palette = rememberGlassPalette()
    val cardShape = RoundedCornerShape(18.dp)
    PastelClickableSurface(
        onClick = onClick,
        shape = cardShape,
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.9.dp, palette.borderColor),
        pressedScale = 0.965f,
        hapticOnTap = true,
        contentAlignment = Alignment.TopStart,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (useSearchCover) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    val edge = constraints.maxWidth.coerceIn(1, 512)
                    TrackArtwork(
                        url = com.yonsound.engine.api.searchArtworkUrl(album.thumbnailUrl, edge),
                        contentDescription = album.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 12.dp,
                        decodeSizePx = edge
                    )
                }
            } else {
                TrackArtwork(
                    url = album.thumbnailUrl,
                    contentDescription = album.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    cornerRadius = 12.dp,
                    smartCenterSquare = true,
                    decodeSizePx = 320
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
            ) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = buildString {
                    append(album.artist)
                    if (!album.year.isNullOrBlank()) {
                        append(" · ")
                        append(album.year)
                    }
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


// =============================================================================
// 2. LIBRARY & PLAYLISTS SCREEN
// =============================================================================

@Composable
internal fun PlaylistCardRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pressBounceClickable(pressedScale = 0.976f, onClick = onClick)
            .liquidGlass(shape = cardShape, borderWidth = 0.95.dp, elevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ArtworkThumb(url = thumbnailUrl, sizeDp = 50)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(YonsoundIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


// =============================================================================
// 5. SHARED COMPONENTS, SHEETS & DIALOGS
// =============================================================================

@Composable
internal fun TrackRowItem(
    track: TrackItem,
    isPlaying: Boolean,
    isLiked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromCurrent: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val rowShape = RoundedCornerShape(16.dp)
    val titleColor by animateColorAsState(
        targetValue = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(220),
        label = "track_row_title_col"
    )
    val moreIconRotation by animateFloatAsState(
        targetValue = if (menuExpanded) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "track_more_rot"
    )
    val moreInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pressBounceClickable(pressedScale = 0.978f, onClick = onClick)
            .liquidGlass(
                shape = rowShape,
                emphasized = isPlaying,
                tintedAccent = if (isPlaying) MaterialTheme.colorScheme.primary else null,
                borderWidth = if (isPlaying) 1.1.dp else 0.85.dp
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ArtworkThumb(url = track.thumbnailUrl, sizeDp = 48)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AnimatedVisibility(
                        visible = isPlaying,
                        enter = expandHorizontally(tween(200)) + fadeIn(tween(180)),
                        exit = shrinkHorizontally(tween(160)) + fadeOut(tween(140))
                    ) {
                        AnimatedEqualizerBars(isPlaying = true)
                    }
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    buildString {
                        append(track.artist)
                        if (track.durationMs > 0L) {
                            append(" • ")
                            append(formatDuration(track.durationMs))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    interactionSource = moreInteraction,
                    modifier = Modifier.pressBounceScale(moreInteraction, pressedScale = 0.88f)
                ) {
                    Icon(
                        YonsoundIcons.MoreVert,
                        contentDescription = "Opsi lagu",
                        modifier = Modifier.graphicsLayer { rotationZ = moreIconRotation }
                    )
                }
                if (menuExpanded) {
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (isLiked) "Batal suka" else "Sukai") },
                            leadingIcon = {
                                Icon(if (isLiked) YonsoundIcons.FavoriteFilled else YonsoundIcons.FavoriteOutline, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleLike()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Tambah ke playlist") },
                            leadingIcon = { Icon(YonsoundIcons.PlaylistAdd, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Tambah ke antrean") },
                            leadingIcon = { Icon(YonsoundIcons.QueueMusic, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            }
                        )
                        if (onRemoveFromCurrent != null) {
                            DropdownMenuItem(
                                text = { Text("Hapus dari playlist") },
                                leadingIcon = { Icon(YonsoundIcons.Delete, contentDescription = null) },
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

@Composable
internal fun ArtworkThumb(url: String?, sizeDp: Int) {
    val decodePx = (sizeDp * 3).coerceIn(144, 256)
    TrackArtwork(
        url = url,
        contentDescription = null,
        modifier = Modifier.size(sizeDp.dp),
        cornerRadius = 10.dp,
        decodeSizePx = decodePx
    )
}

@Composable
internal fun TrackArtwork(
    url: String?,
    contentDescription: String?,
    modifier: Modifier,
    cornerRadius: Dp,
    smartCenterSquare: Boolean = true,
    decodeSizePx: Int = 0
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (decodeSizePx > 0) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            TrackArtworkImage(
                url = url,
                contentDescription = contentDescription,
                smartCenterSquare = smartCenterSquare,
                effectiveDecodePx = decodeSizePx
            )
        }
    } else {
        BoxWithConstraints(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val boundedSide = when {
                constraints.hasBoundedWidth && constraints.hasBoundedHeight -> minOf(maxWidth, maxHeight)
                constraints.hasBoundedWidth -> maxWidth
                constraints.hasBoundedHeight -> maxHeight
                else -> 160.dp
            }
            val effectiveDecodePx = when {
                boundedSide >= 120.dp -> 512
                boundedSide >= 72.dp -> 256
                else -> 160
            }
            TrackArtworkImage(
                url = url,
                contentDescription = contentDescription,
                smartCenterSquare = smartCenterSquare,
                effectiveDecodePx = effectiveDecodePx
            )
        }
    }
}

@Composable
private fun TrackArtworkImage(
    url: String?,
    contentDescription: String?,
    smartCenterSquare: Boolean,
    effectiveDecodePx: Int
) {
    val context = LocalContext.current
    var loaded by remember(url) { mutableStateOf(false) }
    val placeholderAlpha by animateFloatAsState(
        targetValue = if (loaded) 0f else 1f,
        animationSpec = tween(220),
        label = "artwork_placeholder_alpha"
    )
    val isLocalUri = url != null && (url.startsWith("content://") || url.startsWith("file://") || url.startsWith("/"))
    val useSmartCrop = smartCenterSquare && !(isLocalUri && effectiveDecodePx <= 192)
    val request = remember(url, useSmartCrop, effectiveDecodePx) {
        ImageRequest.Builder(context)
            .data(url)
            .size(effectiveDecodePx, effectiveDecodePx)
            .crossfade(if (effectiveDecodePx <= 192) 120 else 220)
            .apply {
                if (useSmartCrop) {
                    allowHardware(false)
                    transformations(SmartCenterSquareTransformation)
                }
            }
            .build()
    }
    if (placeholderAlpha > 0.01f) {
        Icon(
            YonsoundIcons.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.graphicsLayer { alpha = placeholderAlpha }
        )
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        onSuccess = { loaded = true },
        onError = { loaded = false },
        modifier = Modifier.fillMaxSize()
    )
}

/**
 * Seamless per-item wrapper that lets a LazyColumn render hundreds of rows via `itemsIndexed`
 * while visually preserving YonSound's cohesive rounded Solid Pastel Blue Mist grouped card
 * (adaptive top/middle/bottom corners, outer-only perimeter hairline border, subtle inner divider).
 */
@Composable
internal fun GroupedGlassRowContainer(
    index: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    borderWidth: Dp = 0.9.dp,
    dividerPaddingHorizontal: Dp = 12.dp,
    dividerAlpha: Float = 0.55f,
    content: @Composable () -> Unit
) {
    val isFirst = index == 0
    val isLast = index >= totalCount - 1
    val shape = when {
        isFirst && isLast -> RoundedCornerShape(cornerRadius)
        isFirst -> RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)
        isLast -> RoundedCornerShape(bottomStart = cornerRadius, bottomEnd = cornerRadius)
        else -> RoundedCornerShape(0.dp)
    }
    val tokens = rememberGlassPalette()
    val mistBrush = rememberMistTextureBrush()
    val grainAlpha = if (tokens.isDark) 0.036f else 0.026f
    val borderColor = tokens.borderColor

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.fillBase)
            .drawBehind {
                drawRect(brush = mistBrush, alpha = grainAlpha)
            }
            .drawWithContent {
                drawContent()
                val strokePx = borderWidth.toPx()
                val half = strokePx / 2f
                val rPx = cornerRadius.toPx()
                when {
                    isFirst && isLast -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(rPx, rPx),
                            style = Stroke(width = strokePx)
                        )
                    }
                    isFirst -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokePx, size.height + rPx),
                            cornerRadius = CornerRadius(rPx, rPx),
                            style = Stroke(width = strokePx)
                        )
                    }
                    isLast -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(half, -rPx),
                            size = Size(size.width - strokePx, size.height + rPx - half),
                            cornerRadius = CornerRadius(rPx, rPx),
                            style = Stroke(width = strokePx)
                        )
                    }
                    else -> {
                        drawLine(
                            color = borderColor,
                            start = Offset(half, 0f),
                            end = Offset(half, size.height),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(size.width - half, 0f),
                            end = Offset(size.width - half, size.height),
                            strokeWidth = strokePx
                        )
                    }
                }
            }
    ) {
        content()
        if (!isLast) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha),
                modifier = Modifier.padding(horizontal = dividerPaddingHorizontal)
            )
        }
    }
}

internal fun matchesTrackQuickFilter(track: TrackItem, query: String): Boolean {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return true
    val tokens = trimmed.lowercase().split(' ').filter { it.isNotBlank() }
    if (tokens.isEmpty()) return true
    val title = track.title.lowercase()
    val artist = track.artist.lowercase()
    val album = track.album?.lowercase().orEmpty()
    val format = track.audioFormat?.lowercase().orEmpty()
    val localTag = if (track.isLocal) "lokal local" else ""
    return tokens.all { token ->
        title.contains(token) ||
            artist.contains(token) ||
            album.contains(token) ||
            format.contains(token) ||
            localTag.contains(token)
    }
}

@Composable
internal fun QuickInListFilterBar(
    visible: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(visible) {
        if (visible) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(200)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(160)) + fadeOut(tween(140)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .height(42.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(palette.fillBase)
                .border(0.9.dp, palette.borderColor, RoundedCornerShape(21.dp))
                .padding(start = 13.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = YonsoundIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
            val closeInteraction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = {
                    keyboard?.hide()
                    onClose()
                },
                interactionSource = closeInteraction,
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                pressedScale = 0.88f,
                modifier = Modifier.size(30.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Close,
                    interactionSource = closeInteraction,
                    contentDescription = strings.close,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}



internal fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
