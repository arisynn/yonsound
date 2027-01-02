/**
 * Full-screen lyric-line selector and shareable lyric card overlays for [VinylNowPlayingScreen].
 *
 * Role: Renders [SelectLyricLinesOverlay] (1–5 contiguous lyric line selection) and
 * [ShareLyricCardOverlay] (12 animated gradient swatches, monogram watermark, PNG export via [shareLyricCard]).
 */
package com.yonsound.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.pressBounceClickable
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.TrackItem
import com.yonsound.engine.lyrics.TrackLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun SelectLyricLinesOverlay(
    visible: Boolean,
    lyrics: TrackLyrics?,
    selectedLyricLines: SnapshotStateList<Int>,
    isDark: Boolean,
    colors: BlueMistPlayerColors,
    onClose: () -> Unit,
    onNext: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    AnimatedVisibility(
        visible = visible,
        enter = YonsoundMotion.sheetOverlayEnter,
        exit = YonsoundMotion.sheetOverlayExit
    ) {
        val allLines = remember(lyrics) { extractShareableLines(lyrics) }
        val selectedSet = selectedLyricLines.toSet()
        val minSel = selectedLyricLines.minOrNull() ?: -1
        val maxSel = selectedLyricLines.maxOrNull() ?: -1
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(colors.bgTop, colors.bgBot)))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        strings.t("Pilih Lirik", "Select Lyrics"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        "${selectedLyricLines.size}/5 ${strings.t("baris", "lines")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                val closeSelectInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onClose,
                    interactionSource = closeSelectInteraction,
                    modifier = Modifier.pressBounceScale(closeSelectInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Close,
                        interactionSource = closeSelectInteraction,
                        contentDescription = strings.close,
                        tint = colors.textPrimary
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    itemsIndexed(
                        items = allLines,
                        key = { idx, line -> "share_${lyrics.hashCode()}_${idx}_${line.hashCode()}" }
                    ) { idx, line ->
                        val isSel = idx in selectedSet
                        val topRadius by animateDpAsState(
                            targetValue = if (!isSel || idx == minSel) 14.dp else 4.dp,
                            animationSpec = tween(200, easing = YonsoundMotion.EmphasizedDecelerate),
                            label = "sel_top_r_$idx"
                        )
                        val botRadius by animateDpAsState(
                            targetValue = if (!isSel || idx == maxSel) 14.dp else 4.dp,
                            animationSpec = tween(200, easing = YonsoundMotion.EmphasizedDecelerate),
                            label = "sel_bot_r_$idx"
                        )
                        val rowBg by animateColorAsState(
                            targetValue = if (isSel) colors.accent.copy(alpha = 0.22f) else Color.Transparent,
                            animationSpec = tween(200),
                            label = "sel_bg_$idx"
                        )
                        val rowTextColor by animateColorAsState(
                            targetValue = if (isSel) colors.textPrimary else colors.textPrimary.copy(alpha = if (isDark) 0.74f else 0.72f),
                            animationSpec = tween(200),
                            label = "sel_fg_$idx"
                        )
                        val lineShape = RoundedCornerShape(
                            topStart = topRadius,
                            topEnd = topRadius,
                            bottomStart = botRadius,
                            bottomEnd = botRadius
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressBounceClickable(pressedScale = 0.988f) {
                                    val next = updateContiguousLyricSelection(selectedLyricLines, idx, maxLines = 5)
                                    selectedLyricLines.clear()
                                    selectedLyricLines.addAll(next)
                                }
                                .clip(lineShape)
                                .background(rowBg)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AnimatedVisibility(
                                visible = isSel,
                                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.5f, animationSpec = tween(180)),
                                exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.5f, animationSpec = tween(130))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent)
                                )
                            }
                            Text(
                                text = line,
                                style = MaterialTheme.typography.titleLarge.copy(lineHeight = 28.sp),
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = rowTextColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, colors.bgBot)))
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val nextBtnInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = onNext,
                        enabled = selectedLyricLines.isNotEmpty(),
                        interactionSource = nextBtnInteraction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        modifier = Modifier.pressBounceScale(nextBtnInteraction, pressedScale = 0.94f)
                    ) {
                        Text(strings.t("Berikutnya", "Next"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShareLyricCardOverlay(
    visible: Boolean,
    track: TrackItem,
    lyrics: TrackLyrics?,
    selectedLyricLines: List<Int>,
    selectedSwatchIdx: Int,
    colors: BlueMistPlayerColors,
    scope: CoroutineScope,
    onSelectSwatch: (Int) -> Unit,
    onBack: () -> Unit,
    onDismissAll: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current

    AnimatedVisibility(
        visible = visible,
        enter = YonsoundMotion.sheetOverlayEnter,
        exit = YonsoundMotion.sheetOverlayExit
    ) {
        val allLines = remember(lyrics) { extractShareableLines(lyrics) }
        val chosenLines = selectedLyricLines.sorted().mapNotNull { allLines.getOrNull(it) }
        val swatch = ShareLyricSwatches[selectedSwatchIdx.coerceIn(0, ShareLyricSwatches.lastIndex)]

        val animPageTop by animateColorAsState(swatch.pageTop, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_page")
        val animCardBg by animateColorAsState(swatch.cardBg, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_bg1")
        val animCardBgBot by animateColorAsState(swatch.cardBgBot, tween(340, easing = YonsoundMotion.EmphasizedDecelerate), label = "sw_bg2")
        val animCardFg by animateColorAsState(swatch.cardFg, tween(300), label = "sw_fg")
        val animCardAccent by animateColorAsState(swatch.accent, tween(300), label = "sw_acc")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(animPageTop, Color(0xFF080C12))))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val backShareInteraction = remember { MutableInteractionSource() }
                val closeShareInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onBack,
                    interactionSource = backShareInteraction,
                    modifier = Modifier.pressBounceScale(backShareInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.ArrowBack,
                        interactionSource = backShareInteraction,
                        contentDescription = strings.back,
                        tint = Color.White
                    )
                }
                Text(strings.shareLyrics, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                IconButton(
                    onClick = onDismissAll,
                    interactionSource = closeShareInteraction,
                    modifier = Modifier.pressBounceScale(closeShareInteraction, pressedScale = 0.88f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Close,
                        interactionSource = closeShareInteraction,
                        contentDescription = strings.close,
                        tint = Color.White
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val cardShape = RoundedCornerShape(24.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(20.dp, cardShape)
                        .clip(cardShape)
                        .background(Brush.verticalGradient(listOf(animCardBg, animCardBgBot)))
                        .border(1.dp, animCardFg.copy(alpha = 0.14f), cardShape)
                ) {
                    // Subtle latest app monogram texture behind the lyric card
                    Image(
                        painter = painterResource(R.drawable.brand_monogram),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(animCardFg.copy(alpha = 0.06f)),
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                scaleX = 1.2f
                                scaleY = 1.2f
                                translationY = 18.dp.toPx()
                            }
                    )

                    Column(modifier = Modifier.padding(22.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TrackArtwork(
                                url = track.thumbnailUrl,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(48.dp)
                                    .border(1.dp, animCardFg.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                                cornerRadius = 10.dp
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = animCardFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = animCardFg.copy(alpha = 0.74f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        val quoteFontSize = if (chosenLines.size >= 4) 19.sp else 21.sp
                        val quoteLineHeight = if (chosenLines.size >= 4) 26.sp else 28.sp
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height((chosenLines.size * 30).coerceIn(32, 170).dp)
                                    .clip(CircleShape)
                                    .background(animCardAccent.copy(alpha = 0.85f))
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                chosenLines.forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontSize = quoteFontSize,
                                            lineHeight = quoteLineHeight
                                        ),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = animCardFg
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))
                        HorizontalDivider(color = animCardFg.copy(alpha = 0.14f))
                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            YonsoundWordmark(
                                width = 96.dp,
                                tintColor = animCardFg.copy(alpha = 0.92f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "yonsound.my.id",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                                    color = animCardFg.copy(alpha = 0.58f),
                                    maxLines = 1
                                )
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(animCardAccent.copy(alpha = 0.75f))
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShareLyricSwatches.forEachIndexed { idx, sw ->
                        val activeSw = idx == selectedSwatchIdx
                        val swSize by animateDpAsState(
                            targetValue = if (activeSw) 37.dp else 31.dp,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                            label = "sw_size_$idx"
                        )
                        val swBorderWidth by animateDpAsState(
                            targetValue = if (activeSw) 2.5.dp else 1.dp,
                            animationSpec = tween(180),
                            label = "sw_bw_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .size(swSize)
                                .pressBounceClickable(pressedScale = 0.88f) { onSelectSwatch(idx) }
                                .clip(CircleShape)
                                .background(Brush.verticalGradient(listOf(sw.cardBg, sw.cardBgBot)))
                                .border(
                                    width = swBorderWidth,
                                    color = if (activeSw) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                val shareBtnInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        scope.launch {
                            shareLyricCard(context, track, chosenLines, swatch)
                            onDismissAll()
                        }
                    },
                    interactionSource = shareBtnInteraction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                    modifier = Modifier.pressBounceScale(shareBtnInteraction, pressedScale = 0.94f)
                ) {
                    PressableDualStateIcon(
                        icon = YonsoundIcons.Dual.Share,
                        interactionSource = shareBtnInteraction,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(strings.share, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
