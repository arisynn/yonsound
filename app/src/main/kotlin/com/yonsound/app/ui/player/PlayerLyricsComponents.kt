/**
 * Synchronized lyrics panel, gradient card swatches, and contiguous lyric selection logic.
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

internal data class LyricCardSwatch(
    val cardBg: Color,
    val cardBgBot: Color,
    val cardFg: Color,
    val accent: Color,
    val pageTop: Color
)

internal val ShareLyricSwatches = listOf(
    LyricCardSwatch(Color(0xFF21384D), Color(0xFF132232), Color(0xFFF0F6FA), Color(0xFF8CB4CE), Color(0xFF0D151F)), // YonSound Dark Blue Mist
    LyricCardSwatch(Color(0xFFE7F0F7), Color(0xFFD2E1EE), Color(0xFF172632), Color(0xFF4D6B7D), Color(0xFF253549)), // Soft Ice Mist
    LyricCardSwatch(Color(0xFF537387), Color(0xFF395261), Color(0xFFFFFFFF), Color(0xFFC6D4DB), Color(0xFF152333)), // YonSound Slate
    LyricCardSwatch(Color(0xFF21252C), Color(0xFF13161B), Color(0xFFF5F7F6), Color(0xFF9FB3BF), Color(0xFF090B0E)), // Charcoal Vinyl
    LyricCardSwatch(Color(0xFF174B56), Color(0xFF0C2B33), Color(0xFFEEF9FC), Color(0xFF76D3E3), Color(0xFF091D24)), // Ocean Teal
    LyricCardSwatch(Color(0xFF2B2752), Color(0xFF171530), Color(0xFFF3F2FF), Color(0xFFAEA6FF), Color(0xFF100E24)), // Twilight Indigo
    LyricCardSwatch(Color(0xFF205A3B), Color(0xFF133A25), Color(0xFFF4FBF7), Color(0xFF89D6A3), Color(0xFF0B2216)), // Deep Forest
    LyricCardSwatch(Color(0xFF77273A), Color(0xFF4C1724), Color(0xFFFFF5F7), Color(0xFFF0A8B8), Color(0xFF290C13)), // Velvet Wine
    LyricCardSwatch(Color(0xFF7A3A2E), Color(0xFF4C211A), Color(0xFFFFF5F2), Color(0xFFF5AB92), Color(0xFF2C120E)), // Sunset Terracotta
    LyricCardSwatch(Color(0xFFEFE6D6), Color(0xFFDFD1BC), Color(0xFF261F18), Color(0xFF8C6846), Color(0xFF2A241D)), // Warm Cream
    LyricCardSwatch(Color(0xFF93DCAC), Color(0xFF6EC48C), Color(0xFF0D2416), Color(0xFF1B4B2E), Color(0xFF183624)), // Sage Mint
    LyricCardSwatch(Color(0xFFDCD7EC), Color(0xFFC5BDE0), Color(0xFF201B33), Color(0xFF675896), Color(0xFF1C182B))  // Lavender Mist
)

internal fun updateContiguousLyricSelection(
    current: List<Int>,
    tappedIndex: Int,
    maxLines: Int = 5
): List<Int> {
    val sorted = current.distinct().sorted()
    if (sorted.isEmpty()) return listOf(tappedIndex)
    val start = sorted.first()
    val end = sorted.last()
    return when {
        tappedIndex == end + 1 -> {
            if (sorted.size < maxLines) (start..tappedIndex).toList()
            else ((start + 1)..tappedIndex).toList()
        }
        tappedIndex == start - 1 -> {
            if (sorted.size < maxLines) (tappedIndex..end).toList()
            else (tappedIndex..(end - 1)).toList()
        }
        tappedIndex in start..end -> {
            when {
                sorted.size == 1 -> emptyList()
                tappedIndex == start -> ((start + 1)..end).toList()
                else -> (start..tappedIndex).toList()
            }
        }
        tappedIndex > end && (tappedIndex - start + 1) <= maxLines -> (start..tappedIndex).toList()
        tappedIndex < start && (end - tappedIndex + 1) <= maxLines -> (tappedIndex..end).toList()
        else -> listOf(tappedIndex)
    }
}


@Composable
internal fun SeamlessLyricsPanel(
    trackId: String,
    lyrics: TrackLyrics?,
    loading: Boolean,
    failed: Boolean,
    positionMs: Long,
    listState: LazyListState,
    headerNestedScroll: NestedScrollConnection,
    textPrimary: Color,
    textSecondary: Color,
    accent: Color,
    bgBot: Color,
    isDark: Boolean,
    onRetry: () -> Unit,
    onSeek: (Long) -> Unit,
    onShareClick: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    var follow by remember(trackId) { mutableStateOf(true) }
    val active = lyrics?.activeLine(positionMs) ?: -1

    val rawLines = remember(lyrics) {
        when {
            lyrics == null || lyrics.instrumental -> emptyList()
            lyrics.lines.isNotEmpty() -> lyrics.lines.map { it.text }
            else -> lyrics.text.lines()
        }
    }
    val hasNonLatin = remember(rawLines) { LyricsRomanizer.hasNonLatinScript(rawLines) }
    val targetLang = if (strings.isIndonesian) "id" else "en"
    val lyricsContext = LocalContext.current
    val lyricsPrefs = remember(lyricsContext) {
        lyricsContext.getSharedPreferences("yonsound_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showRomanized by remember(trackId) { mutableStateOf(false) }
    var romanizeAsMainLine by remember {
        mutableStateOf(lyricsPrefs.getBoolean("romanize_as_main_line", false))
    }
    var showTranslated by remember(trackId) { mutableStateOf(false) }
    var showLyricTools by remember(trackId) { mutableStateOf(false) }
    var translating by remember(trackId, targetLang) { mutableStateOf(false) }
    var translatedLines by remember(trackId, targetLang) { mutableStateOf<List<String?>?>(null) }

    val romanizedLines = remember(rawLines, showRomanized) {
        if (showRomanized && hasNonLatin) LyricsRomanizer.romanizeLines(rawLines) else emptyList()
    }

    LaunchedEffect(trackId, rawLines, showTranslated, targetLang) {
        if (showTranslated && rawLines.isNotEmpty() && translatedLines == null && !translating) {
            translating = true
            try {
                translatedLines = LyricsRomanizer.translateLines(rawLines, targetLang)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                translatedLines = emptyList()
            } finally {
                translating = false
            }
        }
    }

    LaunchedEffect(dragging) {
        if (dragging) follow = false
    }
    LaunchedEffect(active, follow) {
        if (active >= 0 && follow && lyrics != null && lyrics.lines.isNotEmpty()) {
            listState.animateScrollToItem((active - 1).coerceAtLeast(0))
        }
    }

    val panelState = when {
        lyrics != null && !lyrics.instrumental -> 0
        loading -> 1
        failed -> 2
        lyrics?.instrumental == true -> 3
        else -> 4
    }

    AnimatedContent(
        targetState = panelState,
        transitionSpec = { YonsoundMotion.contentStateTransition() },
        modifier = Modifier.fillMaxSize(),
        label = "seamless_lyrics_state"
    ) { stateKey ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (stateKey == 0 && lyrics != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(headerNestedScroll),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (lyrics.lines.isEmpty()) {
                            itemsIndexed(rawLines) { index, rawLine ->
                                if (rawLine.isBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                } else {
                                    val rom = romanizedLines.getOrNull(index)
                                    val tr = if (showTranslated) translatedLines?.getOrNull(index) else null
                                    val swapRom = romanizeAsMainLine && !rom.isNullOrBlank()
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (swapRom) rom!! else rawLine,
                                            style = MaterialTheme.typography.titleLarge.copy(lineHeight = 32.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = textPrimary
                                        )
                                        if (!rom.isNullOrBlank()) {
                                            Text(
                                                text = if (swapRom) rawLine else rom,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = textSecondary.copy(alpha = 0.85f)
                                            )
                                        }
                                        if (!tr.isNullOrBlank()) {
                                            Text(
                                                text = tr,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = accent.copy(alpha = 0.90f)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(lyrics.lines) { index, line ->
                                val selected = index == active
                                val lineColor by animateColorAsState(
                                    targetValue = when {
                                        selected -> textPrimary
                                        active == -1 -> textPrimary.copy(alpha = if (isDark) 0.86f else 0.84f)
                                        index < active -> textPrimary.copy(alpha = if (isDark) 0.44f else 0.42f)
                                        else -> textPrimary.copy(alpha = if (isDark) 0.62f else 0.58f)
                                    },
                                    animationSpec = tween(220),
                                    label = "seamless_lyric_col_$index"
                                )
                                val lineBg by animateColorAsState(
                                    targetValue = if (selected) accent.copy(alpha = if (isDark) 0.11f else 0.08f) else Color.Transparent,
                                    animationSpec = tween(220),
                                    label = "seamless_lyric_bg_$index"
                                )
                                val lineScale by animateFloatAsState(
                                    targetValue = if (selected) 1.02f else 0.985f,
                                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                    label = "seamless_lyric_scale_$index"
                                )
                                val rom = romanizedLines.getOrNull(index)
                                val tr = if (showTranslated) translatedLines?.getOrNull(index) else null
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            scaleX = lineScale
                                            scaleY = lineScale
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        }
                                        .pressBounceClickable(pressedScale = 0.985f, role = Role.Button) {
                                            onSeek(line.startsAtMs)
                                            follow = true
                                        }
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(lineBg)
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    val swapRom = romanizeAsMainLine && !rom.isNullOrBlank()
                                    Text(
                                        text = if (swapRom) rom!! else line.text,
                                        style = MaterialTheme.typography.titleLarge.copy(lineHeight = 30.sp),
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = lineColor
                                    )
                                    if (!rom.isNullOrBlank()) {
                                        Text(
                                            text = if (swapRom) line.text else rom,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = lineColor.copy(alpha = if (selected) 0.78f else 0.62f)
                                        )
                                    }
                                    if (!tr.isNullOrBlank()) {
                                        Text(
                                            text = tr,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) accent else accent.copy(alpha = 0.72f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Soft top gradient fade so scrolled lines melt smoothly into the canvas
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(28.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(bgBot.copy(alpha = 0.86f), Color.Transparent)
                                )
                            )
                    )

                    // Floating bottom overlay: expandable Romanize/Translate pill strip + Follow/Share + Globe FAB
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.55f to bgBot.copy(alpha = 0.78f),
                                    1.0f to bgBot
                                )
                            )
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedVisibility(
                            visible = showLyricTools,
                            enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                            exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
                        ) {
                            val chipPalette = rememberGlassPalette(emphasized = true)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (hasNonLatin) {
                                    val romanizeInteraction = remember { MutableInteractionSource() }
                                    PastelClickableSurface(
                                        onClick = { showRomanized = !showRomanized },
                                        interactionSource = romanizeInteraction,
                                        shape = CircleShape,
                                        color = if (showRomanized) accent.copy(alpha = 0.22f) else chipPalette.fillBase,
                                        contentColor = if (showRomanized) accent else textSecondary,
                                        border = BorderStroke(
                                            0.85.dp,
                                            if (showRomanized) accent.copy(alpha = 0.45f) else chipPalette.borderColor
                                        ),
                                        pressedScale = 0.93f,
                                        hapticOnTap = true
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Language,
                                                active = showRomanized,
                                                interactionSource = romanizeInteraction,
                                                contentDescription = null,
                                                tint = if (showRomanized) accent else textSecondary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = strings.romanize,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (showRomanized) FontWeight.Bold else FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    if (showRomanized) {
                                        val swapInteraction = remember { MutableInteractionSource() }
                                        PastelClickableSurface(
                                            onClick = {
                                                val next = !romanizeAsMainLine
                                                romanizeAsMainLine = next
                                                lyricsPrefs.edit().putBoolean("romanize_as_main_line", next).apply()
                                            },
                                            interactionSource = swapInteraction,
                                            shape = CircleShape,
                                            color = if (romanizeAsMainLine) accent.copy(alpha = 0.24f) else chipPalette.fillBase,
                                            contentColor = if (romanizeAsMainLine) accent else textSecondary,
                                            border = BorderStroke(
                                                0.85.dp,
                                                if (romanizeAsMainLine) accent.copy(alpha = 0.45f) else chipPalette.borderColor
                                            ),
                                            pressedScale = 0.93f,
                                            hapticOnTap = true
                                        ) {
                                            Text(
                                                text = if (romanizeAsMainLine) {
                                                    strings.t("Romaji Utama", "Romaji Main")
                                                } else {
                                                    strings.t("Tukar Utama", "Swap Main")
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (romanizeAsMainLine) FontWeight.Bold else FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                                val translateInteraction = remember { MutableInteractionSource() }
                                PastelClickableSurface(
                                    onClick = { showTranslated = !showTranslated },
                                    interactionSource = translateInteraction,
                                    shape = CircleShape,
                                    color = if (showTranslated) accent.copy(alpha = 0.22f) else chipPalette.fillBase,
                                    contentColor = if (showTranslated) accent else textSecondary,
                                    border = BorderStroke(
                                        0.85.dp,
                                        if (showTranslated) accent.copy(alpha = 0.45f) else chipPalette.borderColor
                                    ),
                                    pressedScale = 0.93f,
                                    hapticOnTap = true
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (translating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.6.dp,
                                                color = accent
                                            )
                                        } else {
                                            PressableDualStateIcon(
                                                icon = YonsoundIcons.Dual.Translate,
                                                active = showTranslated,
                                                interactionSource = translateInteraction,
                                                contentDescription = null,
                                                tint = if (showTranslated) accent else textSecondary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Text(
                                            text = if (translating) strings.translating else strings.translate,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (showTranslated) FontWeight.Bold else FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val shareInteraction = remember { MutableInteractionSource() }
                                val sharePalette = rememberGlassPalette(emphasized = true)
                                PastelClickableSurface(
                                    onClick = onShareClick,
                                    interactionSource = shareInteraction,
                                    shape = CircleShape,
                                    color = if (isDark) Color(0xFF1B2B3D) else Color(0xFFF8FBFE),
                                    contentColor = textPrimary,
                                    border = BorderStroke(0.85.dp, sharePalette.borderColor),
                                    pressedScale = 0.93f
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.Share,
                                            interactionSource = shareInteraction,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            strings.shareLyrics,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                AnimatedVisibility(
                                    visible = !follow && lyrics.lines.isNotEmpty(),
                                    enter = scaleIn(spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMedium), initialScale = 0.86f) + fadeIn(tween(180)),
                                    exit = scaleOut(tween(140), targetScale = 0.86f) + fadeOut(tween(140))
                                ) {
                                    val followInteraction = remember { MutableInteractionSource() }
                                    val btnPalette = rememberGlassPalette(emphasized = true)
                                    PastelClickableSurface(
                                        onClick = { follow = true },
                                        interactionSource = followInteraction,
                                        shape = CircleShape,
                                        color = if (isDark) Color(0xFF1B2B3D) else Color(0xFFF8FBFE),
                                        contentColor = accent,
                                        border = BorderStroke(0.85.dp, btnPalette.borderColor),
                                        pressedScale = 0.93f
                                    ) {
                                        Text(
                                            strings.t("Ikuti lirik", "Follow lyrics"),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }

                            // Floating circular Romanize/Translate toggle button (inspired by clean lyrics UX)
                            val globeInteraction = remember { MutableInteractionSource() }
                            val globeActive = showLyricTools || showRomanized || showTranslated
                            val globePalette = rememberGlassPalette(emphasized = true)
                            PastelClickableSurface(
                                onClick = { showLyricTools = !showLyricTools },
                                interactionSource = globeInteraction,
                                shape = CircleShape,
                                color = if (globeActive) accent.copy(alpha = 0.24f) else if (isDark) Color(0xFF1B2B3D) else Color(0xFFF8FBFE),
                                contentColor = if (globeActive) accent else textPrimary,
                                border = BorderStroke(
                                    0.85.dp,
                                    if (globeActive) accent.copy(alpha = 0.45f) else globePalette.borderColor
                                ),
                                pressedScale = 0.90f,
                                hapticOnTap = true,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (translating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 1.8.dp,
                                            color = accent
                                        )
                                    } else {
                                        PressableDualStateIcon(
                                            icon = YonsoundIcons.Dual.PublicGlobe,
                                            active = globeActive,
                                            interactionSource = globeInteraction,
                                            contentDescription = strings.translate,
                                            tint = if (globeActive) accent else textPrimary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    when (stateKey) {
                        1 -> CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp, color = accent)
                        2 -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.t("Lirik gagal dimuat.", "Failed to load lyrics."), color = textSecondary)
                            TextButton(onClick = onRetry) { Text(strings.retry, color = accent) }
                        }
                        3 -> Text(strings.t("Instrumental", "Instrumental"), color = textSecondary)
                        else -> Text(strings.noLyrics, color = textSecondary)
                    }
                }
            }
        }
    }
}
