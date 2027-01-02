/**
 * Lyric card PNG bitmap renderer and Android share intent exporter.
 *
 * Role: Provides [extractShareableLines], [shareLyricCard], and [renderLyricCardBitmap].
 * Invariant: Shares rendered PNGs through FileProvider authority `\${packageName}.updates`.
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
            // Prune stale shared lyric cards so cacheDir stays bounded
            dir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(4)
                ?.forEach { runCatching { it.delete() } }
            val outFile = File(dir, "yonsound_lyric_${System.currentTimeMillis()}.png")
            try {
                FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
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
