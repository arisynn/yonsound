/**
 * Track metadata sheet and multi-artist disambiguation dialog.
 *
 * Role: Provides [splitArtistNames], [ArtistPickerDialog], and [TrackInfoSheet].
 */
package com.yonsound.app.ui.player

import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.components.formatDuration
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmarkAspectRatio
import com.yonsound.app.ui.theme.drawYonsoundWordmark
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.rememberGlassPalette
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.exp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.imageLoader
import coil.request.ImageRequest
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.QueueMoodChip
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.RepeatMode
import com.yonsound.engine.api.StreamRouteOption
import com.yonsound.engine.api.StreamRouteStatus
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val ARTIST_SPLIT_REGEX = Regex(
    """\s*(?:,\s+|\s+&\s+|\s+(?:feat\.?|ft\.?|featuring)\s+|\s+[x×]\s+)\s*""",
    RegexOption.IGNORE_CASE
)

internal fun splitArtistNames(rawArtist: String): List<String> {
    val trimmed = rawArtist.trim()
    if (trimmed.isEmpty()) return emptyList()
    val parts = trimmed.split(ARTIST_SPLIT_REGEX)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    return if (parts.isEmpty()) listOf(trimmed) else parts
}

@Composable
internal fun ArtistPickerDialog(
    artists: List<String>,
    onSelectArtist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.t("Pilih Artis", "Choose Artist"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(16.dp), borderWidth = 0.9.dp)
            ) {
                artists.forEachIndexed { index, artist ->
                    val rowInteraction = remember { MutableInteractionSource() }
                    PastelClickableSurface(
                        onClick = { onSelectArtist(artist) },
                        interactionSource = rowInteraction,
                        shape = RoundedCornerShape(0.dp),
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        pressedScale = 0.99f,
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Person,
                                interactionSource = rowInteraction,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = YonsoundIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (index < artists.lastIndex) {
                        HorizontalDivider(
                            color = palette.borderColor.copy(alpha = 0.55f),
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(strings.close)
                }
            }
        }
    }
}

private enum class TrackInfoRowAction { NONE, ARTIST, ALBUM, STREAM_SOURCE }

private data class TrackInfoRowData(
    val label: String,
    val value: String,
    val action: TrackInfoRowAction = TrackInfoRowAction.NONE
)

/**
 * Maps internal engine stream client identifiers into clean YonSound-branded labels
 * so raw internal names (such as VISIONOS or ANDROID_VR) are never exposed in UI.
 */
internal fun formatYonsoundStreamLabel(
    rawSource: String?,
    isLocal: Boolean,
    fallbackStreamingLabel: String = "Streaming"
): String = com.yonsound.app.ui.settings.resolveUnifiedYonsoundStreamLabel(
    rawSource = rawSource,
    isLocal = isLocal,
    fallbackLabel = fallbackStreamingLabel
)

/**
 * Reusable minimalist Solid Pastel Blue Mist Song & Audio Info sheet/dialog
 * shared across Player, Artist Detail, Album Detail, Library, and Search screens.
 */
@Composable
internal fun TrackInfoSheet(
    track: TrackItem,
    isLocal: Boolean = track.isLocal,
    format: String? = track.audioFormat,
    bitrateKbps: Int? = track.bitrateKbps,
    sampleRateHz: Int? = track.sampleRateHz,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenAlbum: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    streamSource: String? = null,
    usedProxy: Boolean? = null,
    onRefreshStream: (() -> Unit)? = null,
    onShareTrack: (() -> Unit)? = null,
    streamRouteOptions: List<StreamRouteOption> = emptyList(),
    isProbingStreamRoutes: Boolean = false,
    onLoadStreamRoutes: ((Boolean) -> Unit)? = null,
    onSelectStreamRoute: ((String) -> Unit)? = null,
    onOpenLogin: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    var artistPickerChoices by remember { mutableStateOf<List<String>?>(null) }
    var showRoutePicker by remember { mutableStateOf(false) }

    fun handleArtistTap() {
        val cb = onOpenArtist ?: return
        val names = splitArtistNames(track.artist)
        if (names.size > 1) {
            artistPickerChoices = names
        } else {
            val single = names.firstOrNull() ?: track.artist.trim()
            if (single.isNotEmpty()) {
                onDismiss()
                cb(single)
            }
        }
    }

    val sampleRateLabel = remember(sampleRateHz) {
        val hz = sampleRateHz ?: return@remember null
        if (hz <= 0) null
        else if (hz % 1000 == 0) "${hz / 1000} kHz"
        else String.format(java.util.Locale.US, "%.1f kHz", hz / 1000f)
    }

    val brandedSourceLabel = remember(streamSource, isLocal, usedProxy, strings.isIndonesian, strings.streaming) {
        val base = formatYonsoundStreamLabel(
            rawSource = streamSource,
            isLocal = isLocal,
            fallbackStreamingLabel = strings.streaming
        )
        if (!isLocal && usedProxy == true) "$base · Relay" else base
    }

    val localQualityBadge = remember(isLocal, format, bitrateKbps, strings.local) {
        if (!isLocal) return@remember null
        val fmt = format?.trim()?.uppercase(java.util.Locale.US)?.takeIf { it.isNotBlank() }
        val kbps = bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" }
        listOfNotNull(fmt ?: strings.local, kbps).joinToString(" · ")
    }

    val rows = remember(track, isLocal, brandedSourceLabel, format, bitrateKbps, sampleRateLabel, strings.isIndonesian) {
        buildList {
            add(TrackInfoRowData(strings.titleLabel, track.title))
            add(TrackInfoRowData(strings.artistLabel, track.artist, TrackInfoRowAction.ARTIST))
            track.album?.takeIf { it.isNotBlank() }?.let {
                add(TrackInfoRowData(strings.albumLabel, it, TrackInfoRowAction.ALBUM))
            }
            if (track.durationMs > 0L) {
                add(TrackInfoRowData(strings.durationLabel, formatDuration(track.durationMs)))
            }
            add(TrackInfoRowData(strings.sourceLabel, brandedSourceLabel, TrackInfoRowAction.STREAM_SOURCE))
            format?.takeIf { it.isNotBlank() }?.let {
                add(TrackInfoRowData(strings.formatLabel, it.uppercase(java.util.Locale.US)))
            }
            bitrateKbps?.takeIf { it > 0 }?.let {
                add(TrackInfoRowData(strings.bitrateLabel, "$it kbps"))
            }
            sampleRateLabel?.let {
                add(TrackInfoRowData(strings.sampleRateLabel, it))
            }
        }
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TrackArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 11.dp,
                    smartCenterSquare = true
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = strings.trackInfo,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (localQualityBadge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .border(
                                        width = 0.75.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = localQualityBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (onOpenArtist != null && track.artist.isNotBlank()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onOpenArtist != null && track.artist.isNotBlank()) {
                            Modifier.clickable(role = Role.Button) { handleArtistTap() }
                        } else {
                            Modifier
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
            ) {
                rows.forEachIndexed { idx, row ->
                    val onRowClick: (() -> Unit)? = when (row.action) {
                        TrackInfoRowAction.ARTIST -> if (onOpenArtist != null && row.value.isNotBlank()) {
                            { handleArtistTap() }
                        } else null
                        TrackInfoRowAction.ALBUM -> if (onOpenAlbum != null && row.value.isNotBlank()) {
                            {
                                onDismiss()
                                onOpenAlbum(row.value)
                            }
                        } else null
                        TrackInfoRowAction.STREAM_SOURCE, TrackInfoRowAction.NONE -> null
                    }
                    val hasRoutePicker = onSelectStreamRoute != null && onLoadStreamRoutes != null
                    val showSwitchRoute = row.action == TrackInfoRowAction.STREAM_SOURCE &&
                        !isLocal &&
                        (hasRoutePicker || onRefreshStream != null)
                    val rowContent: @Composable () -> Unit = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = row.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Row(
                                modifier = Modifier.weight(1f, fill = false),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = row.value,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (onRowClick != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (showSwitchRoute) {
                                    PastelClickableSurface(
                                        onClick = {
                                            if (hasRoutePicker) {
                                                showRoutePicker = true
                                            } else {
                                                onRefreshStream?.invoke()
                                            }
                                        },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                        border = BorderStroke(
                                            0.75.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                                        ),
                                        pressedScale = 0.92f,
                                        hapticOnTap = true
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = YonsoundIcons.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = strings.t("Ganti jalur", "Switch route"),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                if (onRowClick != null) {
                                    Icon(
                                        imageVector = YonsoundIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (onRowClick != null) {
                        PastelClickableSurface(
                            onClick = onRowClick,
                            shape = RoundedCornerShape(0.dp),
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            pressedScale = 0.99f,
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowContent()
                        }
                    } else {
                        rowContent()
                    }
                    if (idx < rows.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onShareTrack != null) {
                    val palette = rememberGlassPalette()
                    PastelClickableSurface(
                        onClick = onShareTrack,
                        shape = CircleShape,
                        color = palette.fillBase,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(0.85.dp, palette.borderColor),
                        pressedScale = 0.94f,
                        hapticOnTap = true
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = YonsoundIcons.Share,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = strings.share,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                PastelClickableSurface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    pressedScale = 0.94f,
                    hapticOnTap = true
                ) {
                    Text(
                        text = strings.close,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }

    artistPickerChoices?.let { choices ->
        ArtistPickerDialog(
            artists = choices,
            onSelectArtist = { chosen ->
                artistPickerChoices = null
                onDismiss()
                onOpenArtist?.invoke(chosen)
            },
            onDismiss = { artistPickerChoices = null }
        )
    }

    if (showRoutePicker && onSelectStreamRoute != null && onLoadStreamRoutes != null) {
        StreamRoutePickerDialog(
            routes = streamRouteOptions,
            isProbing = isProbingStreamRoutes,
            onAutoLoad = { onLoadStreamRoutes(false) },
            onRefresh = { onLoadStreamRoutes(true) },
            onSelectRoute = { clientId ->
                showRoutePicker = false
                onSelectStreamRoute(clientId)
            },
            onOpenLogin = onOpenLogin?.let { loginCb ->
                {
                    showRoutePicker = false
                    onDismiss()
                    loginCb()
                }
            },
            onDismiss = { showRoutePicker = false }
        )
    }
}

/**
 * Liquid glass Stream Route Picker dialog with live 🟢/🟡/🔴 status indicators,
 * Active route badge, optional latency & hints, and real live route probing.
 */
@Composable
internal fun StreamRoutePickerDialog(
    routes: List<StreamRouteOption>,
    isProbing: Boolean,
    onAutoLoad: () -> Unit,
    onRefresh: () -> Unit,
    onSelectRoute: (String) -> Unit,
    onOpenLogin: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val healthyGreen = Color(0xFF34A853)
    val recoveringAmber = Color(0xFFE09F3E)
    val unavailableRed = MaterialTheme.colorScheme.error

    LaunchedEffect(Unit) {
        onAutoLoad()
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.t("Pilih Jalur Stream", "Choose Stream Route"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.t(
                            "Ketuk jalur untuk berpindah tanpa mengulang dari awal",
                            "Tap a route to switch without restarting from 0:00"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                PastelClickableSurface(
                    onClick = onRefresh,
                    enabled = !isProbing,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                    pressedScale = 0.93f,
                    hapticOnTap = true
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = YonsoundIcons.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = strings.t("Segarkan", "Refresh"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .liquidGlass(shape = RoundedCornerShape(18.dp), borderWidth = 0.9.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (routes.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = strings.t("Memeriksa ketersediaan jalur…", "Checking route health…"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = strings.t(
                                    "Belum ada data jalur. Ketuk Segarkan untuk mengecek.",
                                    "No routes available yet. Tap Refresh to probe."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    routes.forEachIndexed { idx, option ->
                        val needsSignIn = option.requiresAuth && !option.isAuthAvailable
                        val canSelect = !needsSignIn
                        val canTapForLogin = needsSignIn && onOpenLogin != null
                        val dotColor = when (option.status) {
                            StreamRouteStatus.HEALTHY -> healthyGreen
                            StreamRouteStatus.RECOVERING -> recoveringAmber
                            StreamRouteStatus.UNAVAILABLE -> unavailableRed
                        }
                        val displayTitle = option.displayName.takeIf { it.isNotBlank() }
                            ?: formatYonsoundStreamLabel(option.clientId, isLocal = false)
                        val defaultStatusHint = when {
                            canTapForLogin -> strings.t("Ketuk untuk masuk akun", "Tap to sign in")
                            needsSignIn -> strings.t("Perlu login", "Sign in required")
                            option.isActive -> strings.t("Sedang dipakai", "Currently playing")
                            option.status == StreamRouteStatus.HEALTHY -> strings.t("Siap", "Ready")
                            option.status == StreamRouteStatus.RECOVERING -> strings.t("Pemulihan", "Recovering")
                            else -> strings.t("Tidak tersedia", "Unavailable")
                        }
                        val subtitleText = buildString {
                            val hint = if (canTapForLogin) {
                                defaultStatusHint
                            } else {
                                option.detailHint?.takeIf { it.isNotBlank() } ?: defaultStatusHint
                            }
                            append(hint)
                            option.latencyMs?.takeIf { it > 0L }?.let { ms ->
                                append(" · ~")
                                append(ms)
                                append(" ms")
                            }
                        }

                        val rowModifier = Modifier.fillMaxWidth()
                        val rowContent: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor.copy(alpha = if (canSelect || canTapForLogin) 1f else 0.65f))
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = displayTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (option.isActive) FontWeight.Bold else FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface.copy(
                                                alpha = if (canSelect || canTapForLogin) 1f else 0.55f
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (option.isActive) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                                    .border(
                                                        width = 0.75.dp,
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                        shape = CircleShape
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = strings.t("Aktif", "Active"),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (canTapForLogin) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                alpha = if (canSelect) 0.9f else 0.6f
                                            )
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (canSelect) {
                                    Icon(
                                        imageVector = if (option.isActive) {
                                            YonsoundIcons.CheckSolid
                                        } else {
                                            YonsoundIcons.ChevronRight
                                        },
                                        contentDescription = null,
                                        tint = if (option.isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                        },
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else if (canTapForLogin) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                            .border(
                                                width = 0.75.dp,
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                                                shape = CircleShape
                                            )
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = strings.signIn,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        if (canSelect || canTapForLogin) {
                            PastelClickableSurface(
                                onClick = {
                                    if (canSelect) {
                                        onSelectRoute(option.clientId)
                                    } else {
                                        onOpenLogin?.invoke()
                                    }
                                },
                                shape = RoundedCornerShape(0.dp),
                                color = if (option.isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
                                } else {
                                    Color.Transparent
                                },
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                pressedScale = 0.99f,
                                hapticOnTap = true,
                                contentAlignment = Alignment.CenterStart,
                                modifier = rowModifier
                            ) {
                                rowContent()
                            }
                        } else {
                            Box(modifier = rowModifier) {
                                rowContent()
                            }
                        }

                        if (idx < routes.lastIndex) {
                            HorizontalDivider(
                                color = palette.borderColor.copy(alpha = 0.50f),
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RouteLegendDot(color = healthyGreen, label = strings.t("Siap", "Ready"))
                    RouteLegendDot(color = recoveringAmber, label = strings.t("Jeda", "Wait"))
                    RouteLegendDot(color = unavailableRed, label = strings.t("Gagal", "Down"))
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.close, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun RouteLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
