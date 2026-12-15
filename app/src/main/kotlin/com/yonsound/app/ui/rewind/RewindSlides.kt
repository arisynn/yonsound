package com.yonsound.app.ui.rewind

import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundWordmark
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

internal class RewindSlideMotion(
    val reveal: State<Float>,
    val ambient: State<Float>,
    val enabled: Boolean
) {
    fun fraction(step: Int): Float =
        FastOutSlowInEasing.transform(((reveal.value - step * 0.075f) / 0.55f).coerceIn(0f, 1f))
}

@Composable
internal fun rememberRewindAmbient(enabled: Boolean): State<Float> {
    if (!enabled) return remember { mutableFloatStateOf(0f) }
    return rememberInfiniteTransition(label = "Rewind orbit").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing)),
        label = "Rewind ambient phase"
    )
}

@Composable
internal fun rememberRewindSlideMotion(
    visible: Boolean,
    period: RewindPeriod,
    enabled: Boolean,
    ambient: State<Float>
): RewindSlideMotion {
    val reveal = remember(period, enabled) { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(reveal, visible) {
        if (enabled) {
            reveal.animateTo(
                if (visible) 1f else 0f,
                tween(if (visible) 870 else 180, easing = LinearEasing)
            )
        }
    }
    return remember(reveal, ambient, enabled) { RewindSlideMotion(reveal.asState(), ambient, enabled) }
}

internal fun Modifier.rewindReveal(
    motion: RewindSlideMotion,
    step: Int,
    floating: Boolean = false
): Modifier = graphicsLayer {
    if (motion.enabled) {
        val entered = motion.fraction(step)
        alpha = entered
        val lift = if (floating) 4.dp.toPx() * sin(motion.ambient.value * 4f * PI.toFloat() + step) else 0f
        translationY = (1f - entered) * 22.dp.toPx() + lift
        if (floating) {
            scaleX = 0.94f + 0.06f * entered
            scaleY = scaleX
            rotationZ = -2.5f * (1f - entered)
        }
    }
}

@Composable
internal fun RewindOrbit(
    motion: RewindSlideMotion,
    accent: Color,
    surface: Color,
    modifier: Modifier = Modifier,
    emblemSize: Dp = 26.dp
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val orbitWidth = (maxWidth - emblemSize).coerceAtLeast(0.dp)
        val orbitHeight = (maxHeight - emblemSize).coerceAtLeast(0.dp)
        ComposeCanvas(Modifier.size(orbitWidth, orbitHeight)) {
            val phase = motion.ambient.value
            drawOval(accent.copy(alpha = 0.23f), style = Stroke(1.dp.toPx()))
            drawArc(
                color = accent.copy(alpha = 0.55f),
                startAngle = phase * 360f - 104f,
                sweepAngle = 44f,
                useCenter = false,
                style = Stroke(1.dp.toPx())
            )
        }
        Box(
            Modifier.size(emblemSize).graphicsLayer {
                val phase = motion.ambient.value
                val angle = phase * 2f * PI.toFloat() - PI.toFloat() / 3f
                translationX = orbitWidth.toPx() * 0.5f * cos(angle)
                translationY = orbitHeight.toPx() * 0.5f * sin(angle)
                rotationZ = -24f + phase * 360f
            }.background(surface, CircleShape)
                .border(1.dp, accent.copy(alpha = 0.48f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.brand_monogram),
                contentDescription = null,
                modifier = Modifier.size(emblemSize * 0.86f)
            )
        }
    }
}

@Composable
internal fun RewindSlideLayout(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight).padding(horizontal = 23.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            content = content
        )
    }
}

@Composable
internal fun RewindSlideHeading(
    label: String,
    title: String,
    accent: Color,
    titleColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        RewindStoryLabel(label, accent)
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Medium,
                lineHeight = 34.sp
            ),
            color = titleColor
        )
    }
}

@Composable
internal fun RewindStoryLabel(label: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        label,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp
        ),
        color = color
    )
}

@Composable
internal fun RewindIntroSlide(
    summary: RewindSummary,
    palette: RewindStoryPalette,
    motion: RewindSlideMotion
) {
    RewindSlideLayout {
        RewindSlideHeading(
            "REKAP MUSIK · ${summary.period.label.uppercase()}",
            "Musik yang menemani harimu",
            palette.accent,
            palette.textPrimary,
            Modifier.rewindReveal(motion, 0)
        )
        Box(Modifier.fillMaxWidth().rewindReveal(motion, 1, floating = true)) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 10.dp),
                shape = RoundedCornerShape(25.dp),
                color = palette.highlightSurface,
                border = BorderStroke(1.dp, palette.highlightBorder),
                shadowElevation = 10.dp
            ) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RewindStoryLabel("WAKTU MENDENGARKAN", palette.accent)
                    Text(
                        formatDurationHuman(summary.totalListenedMs),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Medium
                        ),
                        color = palette.textPrimary
                    )
                    Text(
                        summary.period.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
            RewindOrbit(motion, palette.accent, palette.highlightSurface, Modifier.matchParentSize())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RewindMiniStatBox(
                modifier = Modifier.weight(1f).rewindReveal(motion, 2),
                label = "TOTAL PUTAR",
                value = summary.totalPlays.toString(),
                palette = palette
            )
            RewindMiniStatBox(
                modifier = Modifier.weight(1f).rewindReveal(motion, 3),
                label = "LAGU UNIK",
                value = summary.uniqueTracks.toString(),
                caption = "${summary.uniqueArtists} artis",
                palette = palette
            )
        }
        Box(Modifier.rewindReveal(motion, 4)) {
            YonsoundWordmark(width = 96.dp, tintColor = palette.textPrimary.copy(alpha = 0.86f))
        }
    }
}

@Composable
internal fun RewindTopTrackSlide(
    summary: RewindSummary,
    palette: RewindStoryPalette,
    motion: RewindSlideMotion,
    lyrics: TrackLyrics?,
    positionMs: Long?
) {
    RewindSlideLayout {
        RewindStoryLabel("LAGU #1 · PALING SERING DIPUTAR", palette.accent, Modifier.rewindReveal(motion, 0))
        val top = summary.topTracks.firstOrNull() ?: return@RewindSlideLayout
        BoxWithConstraints(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .widthIn(max = 310.dp).fillMaxWidth().aspectRatio(1.72f)
                .rewindReveal(motion, 1, floating = true),
            contentAlignment = Alignment.Center
        ) {
            val coverSize = maxHeight * 0.88f
            val offset = maxWidth * 0.14f
            Box(
                Modifier.size(coverSize * 0.95f)
                    .graphicsLayer { translationX = offset.toPx() }
                    .shadow(11.dp, CircleShape).clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painterResource(R.drawable.vinyl_record),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = motion.ambient.value * 720f
                    },
                    contentScale = ContentScale.FillBounds
                )
                TrackArtwork(
                    url = top.track.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(coverSize * 0.43f).clip(CircleShape).graphicsLayer {
                        rotationZ = motion.ambient.value * 720f
                    },
                    cornerRadius = 0.dp
                )
            }
            TrackArtwork(
                url = top.track.thumbnailUrl,
                contentDescription = top.track.title,
                modifier = Modifier.size(coverSize).graphicsLayer { translationX = -offset.toPx() }
                    .shadow(14.dp, RoundedCornerShape(17.dp))
                    .border(1.dp, palette.highlightBorder, RoundedCornerShape(17.dp)),
                cornerRadius = 17.dp
            )
            RewindOrbit(
                motion, palette.accent, palette.highlightSurface, Modifier.matchParentSize(),
                emblemSize = 30.dp
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().rewindReveal(motion, 2),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                top.track.title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium
                ),
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                top.track.artist,
                style = MaterialTheme.typography.titleSmall,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${top.playCount} putar · ${formatDurationHuman(top.totalListenedMs)}",
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent
            )
        }
        if (lyrics != null && !lyrics.instrumental) {
            RewindLyricCard(
                lyrics, positionMs, palette, motion, Modifier.rewindReveal(motion, 3)
            )
        }
    }
}

internal data class RewindLyricExcerpt(
    val first: String,
    val second: String?,
    val highlight: Boolean = false
)

@Composable
internal fun RewindLyricCard(
    lyrics: TrackLyrics,
    positionMs: Long?,
    palette: RewindStoryPalette,
    motion: RewindSlideMotion,
    modifier: Modifier
) {
    val synced = positionMs != null && lyrics.lines.isNotEmpty()
    val unsyncedExcerpt = remember(lyrics) { rewindLyricExcerpt(lyrics.text) }
    val excerpt = if (synced) {
        val active = lyrics.activeLine(checkNotNull(positionMs))
        val first = active.coerceAtLeast(0)
        RewindLyricExcerpt(
            lyrics.lines[first].text,
            lyrics.lines.getOrNull(first + 1)?.text,
            highlight = active >= 0
        )
    } else {
        unsyncedExcerpt ?: return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        color = palette.surfaceBg,
        border = BorderStroke(1.dp, palette.borderColor)
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(YonsoundIcons.Lyrics, null, tint = palette.accent, modifier = Modifier.size(17.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RewindStoryLabel(if (synced) "LIRIK LANGSUNG" else "CUPLIKAN LIRIK", palette.accent)
                AnimatedContent(
                    targetState = excerpt,
                    transitionSpec = {
                        if (motion.enabled) {
                            (fadeIn(tween(240, delayMillis = 35)) +
                                slideInVertically(tween(275)) { it / 5 }) togetherWith
                                (fadeOut(tween(135)) + slideOutVertically(tween(180)) { -it / 6 })
                        } else {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        }
                    },
                    label = "Rewind lyric line"
                ) { line ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            line.first,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = if (line.highlight) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (line.highlight) palette.accent else palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        line.second?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun rewindLyricExcerpt(text: String): RewindLyricExcerpt? {
    val stanzas = text.split(Regex("\r?\n[ \t]*\r?\n")).map { stanza ->
        stanza.lineSequence().map(String::trim)
            .filter { it.isNotEmpty() && !(it.startsWith('[') && it.endsWith(']')) }
            .toList()
    }
    val pairs = stanzas.flatMap { it.zipWithNext() }
    val repetitions = pairs.groupingBy { (line, next) -> line.lowercase() to next.lowercase() }.eachCount()
    val pair = pairs.maxByOrNull { (line, next) ->
        repetitions.getValue(line.lowercase() to next.lowercase())
    }
    return pair?.let { RewindLyricExcerpt(it.first, it.second) }
        ?: stanzas.firstNotNullOfOrNull { it.firstOrNull() }?.let { RewindLyricExcerpt(it, null) }
}

@Composable
internal fun RewindTopTracksListSlide(
    summary: RewindSummary,
    palette: RewindStoryPalette,
    motion: RewindSlideMotion
) {
    val leaderCount = summary.topTracks.firstOrNull()?.playCount?.coerceAtLeast(1) ?: 1
    RewindSlideLayout {
        RewindSlideHeading(
            "BERDASARKAN JUMLAH PUTAR", "Lagu teratas", palette.accent, palette.textPrimary,
            Modifier.rewindReveal(motion, 0)
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            summary.topTracks.take(5).forEachIndexed { index, stat ->
                Box(Modifier.fillMaxWidth().rewindReveal(motion, index + 1, floating = index == 0)) {
                    RewindRankRow(
                        rank = index + 1,
                        title = stat.track.title,
                        subtitle = stat.track.artist,
                        count = "${stat.playCount}×",
                        detail = formatDurationShort(stat.totalListenedMs),
                        palette = palette,
                        modifier = if (index == 0) Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            else Modifier
                    ) {
                        TrackArtwork(stat.track.thumbnailUrl, null, Modifier.size(36.dp), 9.dp)
                    }
                    ComposeCanvas(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(horizontal = if (index == 0) 26.dp else 16.dp)
                            .padding(bottom = if (index == 0) 10.dp else 2.dp).height(2.dp)
                    ) {
                        val fraction = (stat.playCount.toFloat() / leaderCount).coerceIn(0f, 1f)
                        val entered = motion.fraction(index + 2)
                        val width = size.width * fraction * entered
                        drawRoundRect(
                            palette.accent.copy(alpha = if (index == 0) 0.65f else 0.28f),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(size.height / 2f)
                        )
                    }
                    if (index == 0) {
                        RewindOrbit(motion, palette.accent, palette.highlightSurface, Modifier.matchParentSize(), 21.dp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RewindArtistsAndVibeSlide(
    summary: RewindSummary,
    palette: RewindStoryPalette,
    motion: RewindSlideMotion
) {
    val slot = summary.favoriteTimeSlot
    RewindSlideLayout {
        RewindSlideHeading(
            "ARTIS & WAKTU FAVORIT", "Suara favoritmu", palette.accent, palette.textPrimary,
            Modifier.rewindReveal(motion, 0)
        )
        Box(Modifier.fillMaxWidth().rewindReveal(motion, 1, floating = true)) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 10.dp),
                shape = RoundedCornerShape(21.dp),
                color = palette.highlightSurface,
                border = BorderStroke(1.dp, palette.highlightBorder),
                shadowElevation = 5.dp
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier.size(42.dp).background(palette.accent.copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedDualStateIcon(
                            icon = timeSlotDualIcon(slot),
                            active = true,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        RewindStoryLabel("WAKTU FAVORIT · ${slot.label.uppercase()}", palette.accent)
                        Text(slot.badge, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(slot.tagline, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
            RewindOrbit(motion, palette.accent, palette.highlightSurface, Modifier.matchParentSize(), 24.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            summary.topArtists.take(5).forEachIndexed { index, stat ->
                RewindRankRow(
                    rank = index + 1,
                    title = stat.artist,
                    count = "${stat.playCount} putar",
                    palette = palette,
                    modifier = Modifier.rewindReveal(motion, index + 2)
                ) {
                    if (stat.thumbnailUrl.isNullOrBlank()) {
                        Box(
                            Modifier.size(34.dp).background(palette.accent.copy(alpha = 0.13f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(YonsoundIcons.Person, null, tint = palette.accent, modifier = Modifier.size(17.dp))
                        }
                    } else {
                        TrackArtwork(stat.thumbnailUrl, null, Modifier.size(34.dp), 17.dp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RewindRankRow(
    rank: Int,
    title: String,
    count: String,
    palette: RewindStoryPalette,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    detail: String? = null,
    artwork: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (rank == 1) palette.highlightSurface else palette.surfaceBg,
        border = BorderStroke(1.dp, if (rank == 1) palette.highlightBorder else palette.borderColor)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                rank.toString().padStart(2, '0'),
                Modifier.width(22.dp),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = if (rank == 1) palette.accent else palette.textSecondary
            )
            artwork()
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                subtitle?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(count, style = MaterialTheme.typography.labelLarge, color = palette.accent)
                detail?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            }
        }
    }
}

@Composable
internal fun RewindShareSummarySlide(
    summary: RewindSummary,
    swatch: RewindCardSwatch,
    cover: Bitmap?,
    motion: RewindSlideMotion,
    isExporting: Boolean,
    onSelectSwatch: (RewindCardSwatch) -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    var preview by remember(summary) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(context, summary, swatch, cover) {
        preview = withContext(Dispatchers.Default) {
            renderRewindSummaryBitmap(context, summary, swatch, cover, outputWidth = 540)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val previewWidth = minOf(228.dp, maxWidth - 96.dp, ((maxHeight - 220.dp) * (9f / 16f)))
            .coerceAtLeast(120.dp)
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 23.dp).rewindReveal(motion, 0),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                RewindStoryLabel("KARTU STORY · PNG 9:16", swatch.accentColor)
                Text(
                    "Bagikan rekapmu",
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
                    color = swatch.textColor
                )
            }

            Box(
                Modifier.rewindReveal(motion, 1, floating = true),
                contentAlignment = Alignment.Center
            ) {
                val previewShape = RoundedCornerShape(16.dp)
                RewindOrbit(motion, swatch.accentColor, swatch.cardColor, Modifier.matchParentSize(), 24.dp)
                Box(Modifier.padding(horizontal = 32.dp, vertical = 22.dp)) {
                    AnimatedContent(
                        targetState = preview,
                        transitionSpec = {
                            if (motion.enabled) fadeIn(tween(250)) togetherWith fadeOut(tween(200))
                            else fadeIn(snap()) togetherWith fadeOut(snap())
                        },
                        label = "Rewind PNG preview"
                    ) { image ->
                        Box(
                            Modifier.width(previewWidth).aspectRatio(9f / 16f)
                                .shadow(10.dp, previewShape).clip(previewShape)
                                .background(swatch.cardColor)
                                .border(1.dp, swatch.textColor.copy(alpha = 0.18f), previewShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (image != null) {
                                Image(
                                    bitmap = remember(image) { image.asImageBitmap() },
                                    contentDescription = "Pratinjau Rekap Musik ${summary.period.label}",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().rewindReveal(motion, 2),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(swatch.label, style = MaterialTheme.typography.labelMedium, color = swatch.textColor)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RewindCardSwatches.forEach { option ->
                        val selected = option.id == swatch.id
                        Box(
                            Modifier.size(48.dp).selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelectSwatch(option) }
                            ).semantics { contentDescription = option.label },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier.size(29.dp).clip(CircleShape)
                                    .background(Brush.verticalGradient(listOf(option.bgTop, option.bgBottom)))
                                    .border(
                                        if (selected) 2.dp else 1.dp,
                                        swatch.textColor.copy(alpha = if (selected) 1f else 0.40f),
                                        CircleShape
                                    )
                            )
                        }
                    }
                }
            }

            val sharePngInteraction = remember { MutableInteractionSource() }
            Button(
                modifier = Modifier
                    .rewindReveal(motion, 3)
                    .pressBounceScale(sharePngInteraction, pressedScale = 0.94f),
                onClick = onShare,
                interactionSource = sharePngInteraction,
                enabled = !isExporting,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 23.dp, vertical = 9.dp),
                colors = ButtonDefaults.buttonColors(containerColor = swatch.textColor, contentColor = swatch.bgBottom)
            ) {
                if (isExporting) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = swatch.bgBottom)
                } else {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Share,
                        interactionSource = sharePngInteraction,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(if (isExporting) "Menyiapkan PNG…" else "Bagikan PNG", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun RewindMiniStatBox(
    modifier: Modifier,
    label: String,
    value: String,
    palette: RewindStoryPalette,
    caption: String? = null
) {
    Surface(
        modifier = modifier.heightIn(min = 100.dp),
        shape = RoundedCornerShape(17.dp),
        color = palette.surfaceBg,
        border = BorderStroke(1.dp, palette.borderColor)
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            RewindStoryLabel(label, palette.textSecondary)
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
                color = palette.textPrimary
            )
            caption?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = palette.accent)
            }
        }
    }
}

internal fun timeSlotDualIcon(slot: ListeningTimeSlot): DualStateIcon = when (slot) {
    ListeningTimeSlot.MORNING -> YonsoundIcons.Dual.Morning
    ListeningTimeSlot.AFTERNOON -> YonsoundIcons.Dual.Afternoon
    ListeningTimeSlot.EVENING -> YonsoundIcons.Dual.Evening
    ListeningTimeSlot.NIGHT -> YonsoundIcons.Dual.Night
}

internal fun formatDurationHuman(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "$hours jam $minutes mnt"
        hours > 0L -> "$hours jam"
        else -> "$totalMinutes menit"
    }
}

internal fun formatDurationShort(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1L)
    return if (totalMinutes >= 60L) {
        "${totalMinutes / 60L}j ${totalMinutes % 60L}m"
    } else {
        "${totalMinutes}m"
    }
}
