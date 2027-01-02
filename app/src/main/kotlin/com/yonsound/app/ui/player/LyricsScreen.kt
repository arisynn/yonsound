package com.yonsound.app.ui.player

import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.engine.api.PlaybackState
import com.yonsound.engine.api.PlaybackStatus
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.LyricsClient
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CancellationException

@Composable
internal fun LyricsScreen(
    track: TrackItem,
    playback: PlaybackState,
    onBack: () -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var lyrics by remember(track.id) { mutableStateOf<TrackLyrics?>(null) }
    var loading by remember(track.id) { mutableStateOf(true) }
    var failed by remember(track.id) { mutableStateOf(false) }
    var attempt by remember(track.id) { mutableIntStateOf(0) }
    LaunchedEffect(track.id, attempt) {
        loading = true
        failed = false
        try {
            lyrics = LyricsClient.find(track)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    val result = lyrics
    val rawLines = remember(result) {
        when {
            result == null || result.instrumental -> emptyList()
            result.lines.isNotEmpty() -> result.lines.map { it.text }
            else -> result.text.lines()
        }
    }
    val hasNonLatin = remember(rawLines) { LyricsRomanizer.hasNonLatinScript(rawLines) }
    val targetLang = if (strings.isIndonesian) "id" else "en"
    val lyricsContext = androidx.compose.ui.platform.LocalContext.current
    val lyricsPrefs = remember(lyricsContext) {
        lyricsContext.getSharedPreferences("yonsound_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showRomanized by remember(track.id) { mutableStateOf(false) }
    var romanizeAsMainLine by remember {
        mutableStateOf(lyricsPrefs.getBoolean("romanize_as_main_line", false))
    }
    var showTranslated by remember(track.id) { mutableStateOf(false) }
    var translating by remember(track.id, targetLang) { mutableStateOf(false) }
    var translatedLines by remember(track.id, targetLang) { mutableStateOf<List<String?>?>(null) }

    val romanizedLines = remember(rawLines, showRomanized) {
        if (showRomanized && hasNonLatin) LyricsRomanizer.romanizeLines(rawLines) else emptyList()
    }

    LaunchedEffect(track.id, rawLines, showTranslated, targetLang) {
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

    val colors = MaterialTheme.colorScheme
    val playing = playback.status in setOf(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING, PlaybackStatus.READY)
    val wash = lerp(colors.background, colors.primaryContainer, 0.69f)
    val chipPalette = rememberGlassPalette()

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(wash, colors.background)))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, top = 12.dp, end = 20.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val backInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onBack,
                    interactionSource = backInteraction,
                    modifier = Modifier.pressBounceScale(backInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.ArrowBack,
                        interactionSource = backInteraction,
                        contentDescription = strings.back
                    )
                }
                TrackArtwork(track.thumbnailUrl, null, Modifier.size(45.dp), 8.dp)
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        track.artist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                val playInteraction = remember { MutableInteractionSource() }
                FilledIconButton(
                    onClick = onTogglePlay,
                    interactionSource = playInteraction,
                    modifier = Modifier.pressBounceScale(playInteraction, pressedScale = 0.91f)
                ) {
                    AnimatedContent(
                        targetState = playing,
                        transitionSpec = {
                            (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.78f)) togetherWith
                                (fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.78f))
                        },
                        label = "lyrics_play_icon"
                    ) { isActivelyPlaying ->
                        AnimatedDualStateIcon(
                            icon = if (isActivelyPlaying) YonsoundIcons.Dual.Pause else YonsoundIcons.Dual.Play,
                            active = true,
                            contentDescription = if (isActivelyPlaying) strings.pause else strings.play,
                            tint = colors.onPrimary
                        )
                    }
                }
            }

            // Compact Romanize & Translate toggle pills when lyrics are ready
            if (result != null && !result.instrumental) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasNonLatin) {
                        val romanizeInteraction = remember { MutableInteractionSource() }
                        PastelClickableSurface(
                            onClick = { showRomanized = !showRomanized },
                            interactionSource = romanizeInteraction,
                            shape = CircleShape,
                            color = if (showRomanized) colors.primaryContainer else chipPalette.fillBase,
                            contentColor = if (showRomanized) colors.primary else colors.onSurfaceVariant,
                            border = BorderStroke(
                                0.85.dp,
                                if (showRomanized) colors.primary.copy(alpha = 0.4f) else chipPalette.borderColor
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
                                    tint = if (showRomanized) colors.primary else colors.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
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
                                color = if (romanizeAsMainLine) colors.primaryContainer else chipPalette.fillBase,
                                contentColor = if (romanizeAsMainLine) colors.primary else colors.onSurfaceVariant,
                                border = BorderStroke(
                                    0.85.dp,
                                    if (romanizeAsMainLine) colors.primary.copy(alpha = 0.4f) else chipPalette.borderColor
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
                        color = if (showTranslated) colors.primaryContainer else chipPalette.fillBase,
                        contentColor = if (showTranslated) colors.primary else colors.onSurfaceVariant,
                        border = BorderStroke(
                            0.85.dp,
                            if (showTranslated) colors.primary.copy(alpha = 0.4f) else chipPalette.borderColor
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
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.6.dp,
                                    color = colors.primary
                                )
                            } else {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Translate,
                                    active = showTranslated,
                                    interactionSource = translateInteraction,
                                    contentDescription = null,
                                    tint = if (showTranslated) colors.primary else colors.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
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

            val contentState = when {
                result != null && !result.instrumental -> 0
                loading -> 1
                failed -> 2
                result?.instrumental == true -> 3
                else -> 4
            }
            AnimatedContent(
                targetState = contentState,
                transitionSpec = { YonsoundMotion.contentStateTransition() },
                modifier = Modifier.fillMaxWidth().weight(1f),
                label = "lyrics_screen_state"
            ) { stateKey ->
                if (stateKey == 0 && result != null) {
                    LyricsLines(
                        lyrics = result,
                        rawLines = rawLines,
                        romanizedLines = romanizedLines,
                        romanizeAsMainLine = romanizeAsMainLine,
                        translatedLines = if (showTranslated) translatedLines.orEmpty() else emptyList(),
                        positionMs = playback.positionMs,
                        onSeek = onSeek,
                        modifier = Modifier.fillMaxSize(),
                        trackId = track.id
                    )
                } else {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        when (stateKey) {
                            1 -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                            2 -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(strings.t("Lirik gagal dimuat.", "Failed to load lyrics."))
                                TextButton(onClick = { attempt++ }) { Text(strings.retry) }
                            }
                            3 -> Text(strings.t("Instrumental", "Instrumental"))
                            else -> Text(strings.noLyrics)
                        }
                    }
                }
            }

            val smoothProgress by animateFloatAsState(
                targetValue = (playback.positionMs.toFloat() / playback.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f),
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                label = "lyrics_progress"
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (result != null && !result.instrumental) {
                    Text("LRCLIB", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                LinearProgressIndicator(
                    progress = { smoothProgress },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LyricsLines(
    lyrics: TrackLyrics,
    rawLines: List<String>,
    romanizedLines: List<String?>,
    romanizeAsMainLine: Boolean = false,
    translatedLines: List<String?>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
    trackId: String
) {
    val strings = LocalYonsoundStrings.current
    val colors = MaterialTheme.colorScheme
    val state = rememberLazyListState()
    val dragging by state.interactionSource.collectIsDraggedAsState()
    var follow by remember(trackId) { mutableStateOf(true) }
    val active = lyrics.activeLine(positionMs)
    LaunchedEffect(dragging) {
        if (dragging) follow = false
    }
    LaunchedEffect(active, follow) {
        if (active >= 0 && follow) state.animateScrollToItem((active - 1).coerceAtLeast(0))
    }

    Box(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (lyrics.lines.isEmpty()) {
                itemsIndexed(
                    items = rawLines,
                    key = { index, _ -> "${trackId}_raw_$index" }
                ) { index, rawLine ->
                    if (rawLine.isBlank()) {
                        Spacer(Modifier.height(6.dp))
                    } else {
                        val rom = romanizedLines.getOrNull(index)
                        val tr = translatedLines.getOrNull(index)
                        val swapRom = romanizeAsMainLine && !rom.isNullOrBlank()
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = if (swapRom) rom!! else rawLine,
                                style = MaterialTheme.typography.headlineSmall.copy(lineHeight = 34.sp),
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!rom.isNullOrBlank()) {
                                Text(
                                    text = if (swapRom) rawLine else rom,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            if (!tr.isNullOrBlank()) {
                                Text(
                                    text = tr,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primary
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = lyrics.lines,
                    key = { index, line -> "${trackId}_${line.startsAtMs}_$index" }
                ) { index, line ->
                    val selected = index == active
                    val textColor by animateColorAsState(
                        targetValue = when {
                            selected -> colors.onSurface
                            index < active -> colors.onSurface.copy(alpha = 0.66f)
                            else -> colors.onSurface.copy(alpha = 0.76f)
                        },
                        animationSpec = tween(220),
                        label = "lyric_color_$index"
                    )
                    val lineScale by animateFloatAsState(
                        targetValue = if (selected) 1.015f else 0.99f,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                        label = "lyric_scale_$index"
                    )
                    val lineShape = RoundedCornerShape(16.dp)
                    val rom = romanizedLines.getOrNull(index)
                    val tr = translatedLines.getOrNull(index)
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
                            .then(
                                if (selected) {
                                    Modifier.liquidGlass(shape = lineShape, emphasized = true, tintedAccent = colors.primary)
                                } else {
                                    Modifier.clip(lineShape)
                                }
                            )
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val swapRom = romanizeAsMainLine && !rom.isNullOrBlank()
                        Text(
                            if (swapRom) rom!! else line.text,
                            style = MaterialTheme.typography.headlineSmall.copy(lineHeight = 32.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor
                        )
                        if (!rom.isNullOrBlank()) {
                            Text(
                                text = if (swapRom) line.text else rom,
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor.copy(alpha = if (selected) 0.78f else 0.62f)
                            )
                        }
                        if (!tr.isNullOrBlank()) {
                            Text(
                                text = tr,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) colors.primary else colors.primary.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = !follow && lyrics.lines.isNotEmpty(),
            enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)) { it / 2 } +
                scaleIn(initialScale = 0.90f, animationSpec = tween(180)) +
                fadeIn(tween(180)),
            exit = slideOutVertically(tween(160)) { it / 2 } +
                scaleOut(targetScale = 0.90f, animationSpec = tween(150)) +
                fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        ) {
            val followInteraction = remember { MutableInteractionSource() }
            val followPalette = rememberGlassPalette(emphasized = true)
            PastelClickableSurface(
                onClick = { follow = true },
                interactionSource = followInteraction,
                shape = RoundedCornerShape(32.dp),
                color = followPalette.fillBase,
                contentColor = MaterialTheme.colorScheme.primary,
                border = BorderStroke(0.95.dp, followPalette.borderColor),
                pressedScale = 0.93f
            ) {
                Text(
                    text = strings.t("Ikuti lirik", "Follow lyrics"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }
}
