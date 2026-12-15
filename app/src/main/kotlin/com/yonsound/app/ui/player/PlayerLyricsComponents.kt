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
    var showRomanized by remember(trackId) { mutableStateOf(false) }
    var showTranslated by remember(trackId) { mutableStateOf(false) }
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
                Column(modifier = Modifier.fillMaxSize()) {
                    // Compact Romanize & Translate pill toggles (clean, non-intrusive)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val chipPalette = rememberGlassPalette()
                        if (hasNonLatin) {
                            val romanizeInteraction = remember { MutableInteractionSource() }
                            PastelClickableSurface(
                                onClick = { showRomanized = !showRomanized },
                                interactionSource = romanizeInteraction,
                                shape = CircleShape,
                                color = if (showRomanized) accent.copy(alpha = 0.20f) else chipPalette.fillBase,
                                contentColor = if (showRomanized) accent else textSecondary,
                                border = BorderStroke(
                                    0.85.dp,
                                    if (showRomanized) accent.copy(alpha = 0.45f) else chipPalette.borderColor
                                ),
                                pressedScale = 0.93f,
                                hapticOnTap = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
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
                        }

                        val translateInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { showTranslated = !showTranslated },
                            interactionSource = translateInteraction,
                            shape = CircleShape,
                            color = if (showTranslated) accent.copy(alpha = 0.20f) else chipPalette.fillBase,
                            contentColor = if (showTranslated) accent else textSecondary,
                            border = BorderStroke(
                                0.85.dp,
                                if (showTranslated) accent.copy(alpha = 0.45f) else chipPalette.borderColor
                            ),
                            pressedScale = 0.93f,
                            hapticOnTap = true
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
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

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .nestedScroll(headerNestedScroll),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (lyrics.lines.isEmpty()) {
                            itemsIndexed(rawLines) { index, rawLine ->
                                if (rawLine.isBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                } else {
                                    val rom = romanizedLines.getOrNull(index)
                                    val tr = if (showTranslated) translatedLines?.getOrNull(index) else null
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = rawLine,
                                            style = MaterialTheme.typography.titleLarge.copy(lineHeight = 32.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = textPrimary
                                        )
                                        if (!rom.isNullOrBlank()) {
                                            Text(
                                                text = rom,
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
                                        active == -1 -> textPrimary.copy(alpha = if (isDark) 0.90f else 0.88f)
                                        index < active -> textPrimary.copy(alpha = if (isDark) 0.56f else 0.54f)
                                        else -> textPrimary.copy(alpha = if (isDark) 0.74f else 0.70f)
                                    },
                                    animationSpec = tween(220),
                                    label = "seamless_lyric_col_$index"
                                )
                                val lineBg by animateColorAsState(
                                    targetValue = if (selected) accent.copy(alpha = if (isDark) 0.18f else 0.12f) else Color.Transparent,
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
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = line.text,
                                        style = MaterialTheme.typography.titleLarge.copy(lineHeight = 30.sp),
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = lineColor
                                    )
                                    if (!rom.isNullOrBlank()) {
                                        Text(
                                            text = rom,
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
                }

                // Floating bottom bar: Follow lyrics + Share Lyrics
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, bgBot)))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                            border = BorderStroke(0.9.dp, btnPalette.borderColor),
                            pressedScale = 0.93f
                        ) {
                            Text(
                                strings.t("Ikuti lirik", "Follow lyrics"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                    val shareInteraction = remember { MutableInteractionSource() }
                    val sharePalette = rememberGlassPalette(emphasized = true)
                    PastelClickableSurface(
                        onClick = onShareClick,
                        interactionSource = shareInteraction,
                        shape = CircleShape,
                        color = if (isDark) Color(0xFF1B2B3D) else Color(0xFFF8FBFE),
                        contentColor = textPrimary,
                        border = BorderStroke(0.9.dp, sharePalette.borderColor),
                        pressedScale = 0.93f
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            PressableDualStateIcon(
                                icon = YonsoundIcons.Dual.Share,
                                interactionSource = shareInteraction,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(strings.shareLyrics, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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

private enum class TrackInfoRowAction { NONE, ARTIST, ALBUM }

private data class TrackInfoRowData(
    val label: String,
    val value: String,
    val action: TrackInfoRowAction = TrackInfoRowAction.NONE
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
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var artistPickerChoices by remember { mutableStateOf<List<String>?>(null) }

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

    val rows = remember(track, isLocal, format, bitrateKbps, sampleRateLabel, strings.isIndonesian) {
        buildList {
            add(TrackInfoRowData(strings.titleLabel, track.title))
            add(TrackInfoRowData(strings.artistLabel, track.artist, TrackInfoRowAction.ARTIST))
            track.album?.takeIf { it.isNotBlank() }?.let {
                add(TrackInfoRowData(strings.albumLabel, it, TrackInfoRowAction.ALBUM))
            }
            if (track.durationMs > 0L) {
                add(TrackInfoRowData(strings.durationLabel, formatDuration(track.durationMs)))
            }
            add(TrackInfoRowData(strings.sourceLabel, if (isLocal) strings.local else strings.streaming))
            format?.takeIf { it.isNotBlank() }?.let {
                add(TrackInfoRowData(strings.formatLabel, it.uppercase()))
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
                    Text(
                        text = strings.trackInfo,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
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
                        TrackInfoRowAction.NONE -> null
                    }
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
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                horizontalArrangement = Arrangement.End
            ) {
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
}

internal fun extractShareableLines(lyrics: TrackLyrics?): List<String> {
    if (lyrics == null || lyrics.instrumental) return emptyList()
    return if (lyrics.lines.isNotEmpty()) {
        lyrics.lines.map { it.text }.filter { it.isNotBlank() }
    } else {
        lyrics.text.lines().map { it.trim() }.filter { it.isNotBlank() }
    }
}

internal suspend fun shareLyricCard(
    context: Context,
    track: TrackItem,
    lines: List<String>,
    swatch: LyricCardSwatch
) {
    if (lines.isEmpty()) return
    val fileUri = withContext(Dispatchers.IO) {
        runCatching {
            val artworkBmp = track.thumbnailUrl?.let { url ->
                val req = ImageRequest.Builder(context).data(url).size(192).allowHardware(false).build()
                (context.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
            }
            val bitmap = renderLyricCardBitmap(context, track, lines, swatch, artworkBmp)
            val dir = File(context.cacheDir, "shared_lyrics").apply { mkdirs() }
            val outFile = File(dir, "yonsound_lyric_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.updates", outFile)
        }.getOrNull()
    }

    val quoteText = buildString {
        append(lines.joinToString("\n"))
        append("\n\n— ${track.title} · ${track.artist} (YonSound)")
    }

    val intent = if (fileUri != null) {
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, fileUri)
            putExtra(Intent.EXTRA_TEXT, quoteText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, quoteText)
        }
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Bagikan Lirik"))
    }
}

internal fun renderLyricCardBitmap(
    context: Context,
    track: TrackItem,
    lines: List<String>,
    swatch: LyricCardSwatch,
    artwork: Bitmap?
): Bitmap {
    val width = 1080
    val padding = 76f
    val cardMargin = 72f
    val barWidth = 9f
    val barGap = 30f
    val contentW = (width - (cardMargin + padding) * 2 - barWidth - barGap).toInt()

    val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = swatch.cardFg.toArgb()
        textSize = if (lines.size >= 4) 50f else 54f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val quoteText = lines.joinToString("\n\n")
    val layout = StaticLayout.Builder.obtain(quoteText, 0, quoteText.length, quotePaint, contentW)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(10f, 1f)
        .build()

    val headerHeight = 132f
    val footerHeight = 126f
    val cardHeight = padding + headerHeight + 52f + layout.height + 52f + footerHeight
    val totalHeight = (cardHeight + cardMargin * 2).toInt().coerceAtLeast(1080)
    val bmp = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)

    // Page background gradient
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, 0f, totalHeight.toFloat(),
            swatch.pageTop.toArgb(), android.graphics.Color.rgb(8, 12, 18),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), totalHeight.toFloat(), bgPaint)

    // Rounded card with multi-stop Blue Mist / editorial gradient + hairline border
    val cardTop = (totalHeight - cardHeight) / 2f
    val cardRect = RectF(cardMargin, cardTop, width - cardMargin, cardTop + cardHeight)
    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            cardRect.left, cardRect.top, cardRect.left, cardRect.bottom,
            swatch.cardBg.toArgb(), swatch.cardBgBot.toArgb(),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRoundRect(cardRect, 56f, 56f, cardPaint)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = swatch.cardFg.copy(alpha = 0.14f).toArgb()
    }
    canvas.drawRoundRect(cardRect, 56f, 56f, borderPaint)

    // Subtle decorative latest app monogram clipped inside the card
    val cardClip = android.graphics.Path().apply { addRoundRect(cardRect, 56f, 56f, android.graphics.Path.Direction.CW) }
    ContextCompat.getDrawable(context, R.drawable.brand_monogram)?.mutate()?.let { monogram ->
        val waveSave = canvas.save()
        canvas.clipPath(cardClip)
        DrawableCompat.setTint(monogram, swatch.cardFg.copy(alpha = 0.06f).toArgb())
        val monoSize = cardRect.width() * 0.92f
        val wx = cardRect.centerX() - monoSize / 2f
        val wy = cardRect.centerY() - monoSize / 2f + 24f
        monogram.setBounds(wx.toInt(), wy.toInt(), (wx + monoSize).toInt(), (wy + monoSize).toInt())
        monogram.draw(canvas)
        canvas.restoreToCount(waveSave)
    }

    // Header: Artwork + Title + Artist
    val thumbSize = 124f
    val thumbLeft = cardRect.left + padding
    val thumbTop = cardRect.top + padding
    val thumbRect = RectF(thumbLeft, thumbTop, thumbLeft + thumbSize, thumbTop + thumbSize)
    if (artwork != null) {
        val save = canvas.save()
        val clipPath = android.graphics.Path().apply { addRoundRect(thumbRect, 26f, 26f, android.graphics.Path.Direction.CW) }
        canvas.clipPath(clipPath)
        canvas.drawBitmap(artwork, null, thumbRect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(save)
    } else {
        val ph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = swatch.cardFg.copy(alpha = 0.14f).toArgb() }
        canvas.drawRoundRect(thumbRect, 26f, 26f, ph)
    }
    canvas.drawRoundRect(thumbRect, 26f, 26f, borderPaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = swatch.cardFg.toArgb()
        textSize = 40f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = swatch.cardFg.copy(alpha = 0.74f).toArgb()
        textSize = 32f
    }
    val textLeft = thumbRect.right + 30f
    canvas.drawText(track.title.take(30), textLeft, thumbTop + 52f, titlePaint)
    canvas.drawText(track.artist.take(34), textLeft, thumbTop + 98f, artistPaint)

    // Left accent bar + Quote lines
    val quoteTop = thumbRect.bottom + 54f
    val barRect = RectF(
        cardRect.left + padding,
        quoteTop + 6f,
        cardRect.left + padding + barWidth,
        quoteTop + layout.height.toFloat() - 6f
    )
    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = swatch.accent.copy(alpha = 0.85f).toArgb() }
    canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, barPaint)

    canvas.save()
    canvas.translate(cardRect.left + padding + barWidth + barGap, quoteTop)
    layout.draw(canvas)
    canvas.restore()

    // Footer separator and wordmark.
    val dividerY = cardRect.bottom - footerHeight + 10f
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 2f
        color = swatch.cardFg.copy(alpha = 0.14f).toArgb()
    }
    canvas.drawLine(cardRect.left + padding, dividerY, cardRect.right - padding, dividerY, dividerPaint)

    val wordmarkWidth = 240f
    val wordmarkHeight = wordmarkWidth / YonsoundWordmarkAspectRatio
    val footerCenterY = (dividerY + cardRect.bottom) / 2f
    drawYonsoundWordmark(
        canvas = canvas,
        context = context,
        left = cardRect.left + padding,
        top = footerCenterY - wordmarkHeight / 2f,
        width = wordmarkWidth,
        tint = swatch.cardFg.copy(alpha = 0.92f)
    )

    val dotRadius = 9f
    val dotCenterX = cardRect.right - padding - dotRadius
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = swatch.accent.copy(alpha = 0.8f).toArgb() }
    canvas.drawCircle(dotCenterX, footerCenterY, dotRadius, dotPaint)

    val domainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = swatch.cardFg.copy(alpha = 0.62f).toArgb()
        textSize = 28f
        letterSpacing = 0.04f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val domainFm = domainPaint.fontMetrics
    val domainBaselineY = footerCenterY - (domainFm.ascent + domainFm.descent) / 2f
    canvas.drawText("yonsound.my.id", dotCenterX - dotRadius - 18f, domainBaselineY, domainPaint)

    return bmp
}
