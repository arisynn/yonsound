package com.yonsound.app.ui.rewind

import com.yonsound.app.R
import com.yonsound.app.ui.player.AmbientPlayerBackground
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.pressBounceScale
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.DrawableCompat
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.yonsound.engine.api.ListeningEvent
import com.yonsound.engine.api.ListeningTimeSlot
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.RewindPeriod
import com.yonsound.engine.api.RewindSummary
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal data class RewindStoryPalette(
    val baseBg: Color,
    val surfaceBg: Color,
    val highlightSurface: Color,
    val borderColor: Color,
    val highlightBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val chipBg: Color,
    val progressTrack: Color,
    val ambientPrimary: Color,
    val ambientSecondary: Color
)

/**
 * Minimalist entry card on LibraryScreen matching PlaylistCardRow and Settings card styling.
 */
@Composable
internal fun RewindLibraryBanner(
    summary: RewindSummary,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val iconTint = MaterialTheme.colorScheme.primary
    val iconContainer = if (isDark) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconContainer),
                contentAlignment = Alignment.Center
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.VinylDisc,
                    active = !summary.isEmpty,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(26.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Rekap Musik",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitleText = if (summary.isEmpty) {
                    "Dengarkan beberapa lagu untuk melihat rangkuman musikmu."
                } else {
                    "${formatDurationHuman(summary.totalListenedMs)} · ${summary.totalPlays} putar · ${summary.period.label}"
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = YonsoundIcons.ChevronRight,
                contentDescription = "Buka Rekap Musik",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun RewindStoryScreen(
    initialPeriod: RewindPeriod = RewindPeriod.THIS_MONTH,
    listeningHistory: List<ListeningEvent>,
    isDark: Boolean,
    getSummary: (RewindPeriod) -> RewindSummary,
    onClose: () -> Unit,
    playback: PlaybackState = PlaybackState(),
    onPlayTopTrack: (TrackItem) -> Unit = {},
    onTogglePlayPause: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPeriod by remember { mutableStateOf(initialPeriod) }
    val summary = remember(selectedPeriod, listeningHistory) { getSummary(selectedPeriod) }
    val topTrack = summary.topTracks.firstOrNull()?.track
    val requestPlayback by rememberUpdatedState(onPlayTopTrack)
    var soundtrack by remember { mutableStateOf<TrackItem?>(null) }
    LaunchedEffect(topTrack?.id) {
        if (soundtrack == null && topTrack != null) {
            soundtrack = topTrack
            requestPlayback(topTrack)
        }
    }

    var lyrics by remember(topTrack?.id) { mutableStateOf<TrackLyrics?>(null) }
    LaunchedEffect(topTrack?.id) {
        if (topTrack != null) {
            lyrics = try {
                LyricsClient.find(topTrack)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    val coverUrl = topTrack?.thumbnailUrl
    var cover by remember(coverUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(context, coverUrl) {
        cover = loadRewindArtwork(context, coverUrl)
    }
    val accent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDeep
    var coverTints by remember(cover, accent) {
        mutableStateOf(accent to YonsoundBrandColors.SlateDark)
    }
    LaunchedEffect(cover, accent) {
        val bitmap = cover ?: return@LaunchedEffect
        coverTints = withContext(Dispatchers.Default) {
            val colors = Palette.from(bitmap).generate()
            val primary = colors.getVibrantColor(colors.getMutedColor(accent.toArgb()))
            val secondary = colors.getDarkMutedColor(YonsoundBrandColors.SlateDark.toArgb())
            Color(primary) to Color(secondary)
        }
    }
    val palette = remember(isDark, coverTints) { rewindStoryPalette(isDark, coverTints) }

    val motionEnabled = remember { areSystemAnimatorsEnabled() }
    val ambient = rememberRewindAmbient(motionEnabled && !summary.isEmpty)
    val pageCount = 5
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val page = pagerState.settledPage
    val progress = remember(page, selectedPeriod, summary.isEmpty) { mutableFloatStateOf(0f) }
    var isHoldingStory by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var swatch by remember(isDark) {
        mutableStateOf(RewindCardSwatches[if (isDark) 0 else 1])
    }

    LaunchedEffect(selectedPeriod) {
        if (pagerState.currentPage != 0 || pagerState.isScrollInProgress) {
            pagerState.scrollToPage(0)
        }
    }

    val canAdvance = !summary.isEmpty && page < pageCount - 1 &&
        !isHoldingStory && !isExporting && !pagerState.isScrollInProgress
    LaunchedEffect(progress, canAdvance) {
        if (!canAdvance) return@LaunchedEffect
        val durationMs = when (page) {
            0 -> 7_500
            1 -> 15_000
            else -> 9_000
        }
        val start = withFrameNanos { it }
        val startingFraction = progress.floatValue
        while (progress.floatValue < 1f) {
            withFrameNanos { now ->
                val elapsed = (now - start) / 1_000_000f
                progress.floatValue = (startingFraction + elapsed / durationMs).coerceAtMost(1f)
            }
        }
        scope.launch {
            if (pagerState.settledPage == page && !pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage(page + 1)
            }
        }
    }

    val isShare = pagerState.currentPage == pageCount - 1 && !summary.isEmpty
    val shareWash by animateFloatAsState(
        targetValue = if (isShare) 1f else 0f,
        animationSpec = if (motionEnabled) tween(320) else snap(),
        label = "Rewind share background"
    )
    val shareTop by animateColorAsState(swatch.bgTop, label = "Rewind swatch light")
    val shareBottom by animateColorAsState(swatch.bgBottom, label = "Rewind swatch shadow")
    val chromeText = lerp(palette.textPrimary, swatch.textColor, shareWash)
    val chromeAccent = lerp(palette.accent, swatch.accentColor, shareWash)
    val chromeTrack = lerp(
        palette.progressTrack, swatch.textColor.copy(alpha = 0.22f), shareWash
    )
    val chromeChip = lerp(
        palette.chipBg, swatch.textColor.copy(alpha = 0.12f), shareWash
    )

    Box(Modifier.fillMaxSize().background(palette.baseBg)) {
        AmbientPlayerBackground(
            baseBg = palette.baseBg,
            primaryTint = palette.ambientPrimary,
            secondaryTint = palette.ambientSecondary,
            isPlaying = motionEnabled && !summary.isEmpty && shareWash < 1f,
            isDark = isDark
        )
        if (shareWash > 0f) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = shareWash }
                    .background(Brush.verticalGradient(listOf(shareTop, shareBottom)))
            )
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (!summary.isEmpty) {
                    RewindStoryProgress(
                        currentPage = page,
                        pageCount = pageCount,
                        progress = progress,
                        ambient = ambient,
                        trackColor = chromeTrack,
                        accent = chromeAccent
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val density = LocalDensity.current
                    val useCompactDropdown = maxWidth < 330.dp || density.fontScale > 1.25f
                    var periodMenuExpanded by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (useCompactDropdown) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                val periodChipInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = { periodMenuExpanded = true },
                                    interactionSource = periodChipInteraction,
                                    shape = CircleShape,
                                    color = chromeChip,
                                    border = BorderStroke(1.dp, chromeAccent.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = selectedPeriod.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = chromeText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.ChevronDown,
                                            active = periodMenuExpanded,
                                            interactionSource = periodChipInteraction,
                                            contentDescription = "Pilih periode rekap",
                                            tint = chromeText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = periodMenuExpanded,
                                    onDismissRequest = { periodMenuExpanded = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    RewindPeriod.entries.forEach { period ->
                                        val selected = period == selectedPeriod
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = period.label,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                )
                                            },
                                            onClick = {
                                                periodMenuExpanded = false
                                                selectedPeriod = period
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                RewindPeriod.entries.forEach { period ->
                                    val selected = period == selectedPeriod
                                    Surface(
                                        onClick = { selectedPeriod = period },
                                        shape = CircleShape,
                                        color = if (selected) chromeAccent.copy(alpha = 0.18f) else chromeChip,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) chromeAccent.copy(alpha = 0.60f)
                                            else chromeText.copy(alpha = 0.14f)
                                        )
                                    ) {
                                        Text(
                                            text = period.label,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = chromeText,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            soundtrack?.let { track ->
                                val isCurrent = playback.currentTrack?.id == track.id
                                val playing = isCurrent && when (playback.status) {
                                    PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING, PlaybackStatus.READY -> true
                                    else -> false
                                }
                                RewindHeaderButton(
                                    icon = if (playing) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                                    active = playing,
                                    description = if (playing) "Jeda backsound" else "Putar backsound",
                                    tint = chromeText,
                                    background = chromeChip,
                                    onClick = {
                                        if (playing || (isCurrent && playback.status == PlaybackStatus.PAUSED)) {
                                            onTogglePlayPause()
                                        } else {
                                            requestPlayback(track)
                                        }
                                    }
                                )
                            }
                            RewindHeaderButton(
                                icon = YonsoundIcons.Dual.Close,
                                description = "Tutup Rekap Musik",
                                tint = chromeText,
                                background = chromeChip,
                                onClick = onClose
                            )
                        }
                    }
                }
            }

            if (summary.isEmpty) {
                RewindEmptyState(
                    period = selectedPeriod,
                    hasAnyHistory = listeningHistory.isNotEmpty(),
                    palette = palette,
                    onSwitchAllTime = { selectedPeriod = RewindPeriod.ALL_TIME },
                    onClose = onClose
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth().pointerInput(pagerState) {
                        detectTapGestures(
                            onPress = {
                                isHoldingStory = true
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    isHoldingStory = false
                                }
                            },
                            onTap = { offset ->
                                val direction = if (offset.x < size.width * 0.32f) -1 else 1
                                val target = (pagerState.currentPage + direction).coerceIn(0, pageCount - 1)
                                scope.launch { pagerState.animateScrollToPage(target) }
                            }
                        )
                    }
                ) { index ->
                    val visible by remember(pagerState, index) {
                        derivedStateOf { abs(pagerState.getOffsetDistanceInPages(index)) < 0.93f }
                    }
                    val motion = rememberRewindSlideMotion(visible, selectedPeriod, motionEnabled, ambient)
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            if (motionEnabled) {
                                val offset = pagerState.getOffsetDistanceInPages(index).coerceIn(-1f, 1f)
                                val distance = abs(offset)
                                translationX = -offset * size.width * 0.14f
                                translationY = distance * 18.dp.toPx()
                                rotationZ = offset * 2.5f
                                scaleX = 1f - distance * 0.085f
                                scaleY = scaleX
                                alpha = 1f - distance * 0.72f
                            }
                        }
                    ) {
                        when (index) {
                            0 -> RewindIntroSlide(summary, palette, motion)
                            1 -> RewindTopTrackSlide(
                                summary, palette, motion, lyrics,
                                playback.positionMs.takeIf {
                                    topTrack != null && playback.currentTrack?.id == topTrack.id &&
                                        playback.status != PlaybackStatus.IDLE && playback.status != PlaybackStatus.ERROR
                                }
                            )
                            2 -> RewindTopTracksListSlide(summary, palette, motion)
                            3 -> RewindArtistsAndVibeSlide(summary, palette, motion)
                            else -> RewindShareSummarySlide(
                                summary = summary,
                                swatch = swatch,
                                cover = cover,
                                motion = motion,
                                isExporting = isExporting,
                                onSelectSwatch = { swatch = it },
                                onShare = {
                                    if (!isExporting) {
                                        isExporting = true
                                        val exportSwatch = swatch
                                        scope.launch {
                                            try {
                                                if (!shareRewindCard(context, summary, exportSwatch, cover)) {
                                                    Toast.makeText(
                                                        context,
                                                        "Gagal menyiapkan gambar Rekap Musik.",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            } finally {
                                                isExporting = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                Text(
                    text = if (page < pageCount - 1) {
                        "Ketuk atau geser · ${page + 1}/$pageCount"
                    } else {
                        "${page + 1}/$pageCount"
                    },
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 24.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = chromeText.copy(alpha = 0.82f)
                )
            }
        }
    }
}

internal fun rewindStoryPalette(isDark: Boolean, coverTints: Pair<Color, Color>): RewindStoryPalette {
    val accent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDeep
    return RewindStoryPalette(
        baseBg = if (isDark) YonsoundBrandColors.DarkBg else Color(0xFFE7EFF7),
        surfaceBg = if (isDark) YonsoundBrandColors.DarkSurface.copy(alpha = 0.92f)
            else Color.White.copy(alpha = 0.86f),
        highlightSurface = if (isDark) YonsoundBrandColors.DarkSurfaceVariant else Color(0xFFF6FAFD),
        borderColor = if (isDark) Color.White.copy(alpha = 0.14f) else accent.copy(alpha = 0.18f),
        highlightBorder = accent.copy(alpha = 0.42f),
        textPrimary = if (isDark) Color(0xFFF1F6FA) else YonsoundBrandColors.LightOnBg,
        textSecondary = if (isDark) Color(0xFFC0D3E1) else Color(0xFF395464),
        accent = accent,
        chipBg = Color.White.copy(alpha = if (isDark) 0.10f else 0.70f),
        progressTrack = if (isDark) Color.White.copy(alpha = 0.22f) else accent.copy(alpha = 0.22f),
        ambientPrimary = coverTints.first,
        ambientSecondary = coverTints.second
    )
}

@Composable
internal fun RewindHeaderButton(
    icon: DualStateIcon,
    description: String,
    tint: Color,
    background: Color,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(48.dp)
            .pressBounceScale(interactionSource, pressedScale = 0.88f)
    ) {
        Box(Modifier.size(34.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
            PressableDualStateIcon(
                icon = icon,
                active = active,
                interactionSource = interactionSource,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun RewindStoryProgress(
    currentPage: Int,
    pageCount: Int,
    progress: State<Float>,
    ambient: State<Float>,
    trackColor: Color,
    accent: Color
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(pageCount) { index ->
            ComposeCanvas(Modifier.weight(1f).height(4.dp)) {
                val corner = CornerRadius(size.height / 2f)
                drawRoundRect(trackColor, cornerRadius = corner)
                val fraction = when {
                    index < currentPage || currentPage == pageCount - 1 -> 1f
                    index == currentPage -> progress.value
                    else -> 0f
                }
                val width = size.width * fraction
                if (width > 0f) {
                    drawRoundRect(accent, size = Size(width, size.height), cornerRadius = corner)
                    if (index == currentPage && fraction < 1f) {
                        val gleamWidth = minOf(width, 21.dp.toPx())
                        val start = width - gleamWidth
                        val opacity = 0.42f + 0.16f * sin(ambient.value * 4f * PI.toFloat())
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = opacity)),
                                startX = start,
                                endX = width
                            ),
                            topLeft = Offset(start, 0f),
                            size = Size(gleamWidth, size.height),
                            cornerRadius = corner
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RewindEmptyState(
    period: RewindPeriod,
    hasAnyHistory: Boolean,
    palette: RewindStoryPalette,
    onSwitchAllTime: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(62.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = if (hasAnyHistory) {
                "Belum ada rangkuman di ${period.label}"
            } else {
                "Rekap Musik Masih Kosong"
            },
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            ),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (hasAnyHistory) {
                "Belum ada lagu yang tercatat di ${period.subtitle.lowercase()}. Kamu masih bisa melihat rangkuman di Semua Waktu."
            } else {
                "Dengarkan beberapa lagu favoritmu terlebih dahulu untuk mulai membentuk rangkuman musik di sini."
            },
            style = MaterialTheme.typography.bodyMedium.copy(
                color = palette.textSecondary,
                lineHeight = 21.sp
            ),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        if (hasAnyHistory && period != RewindPeriod.ALL_TIME) {
            Button(
                onClick = onSwitchAllTime,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Lihat Semua Waktu", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = onClose,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.chipBg,
                contentColor = palette.textPrimary
            )
        ) {
            Text("Kembali ke Pustaka")
        }
    }
}

