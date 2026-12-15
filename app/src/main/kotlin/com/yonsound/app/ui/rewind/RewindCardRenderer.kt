package com.yonsound.app.ui.rewind

import com.yonsound.app.R
import com.yonsound.app.ui.theme.YonsoundWordmarkAspectRatio
import com.yonsound.app.ui.theme.drawYonsoundWordmark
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

internal data class RewindCardSwatch(
    val id: String,
    val label: String,
    val bgTop: Color,
    val bgBottom: Color,
    val cardColor: Color,
    val accentColor: Color,
    val waveTint: Color,
    val textColor: Color,
    val mutedColor: Color
)

internal val RewindCardSwatches = listOf(
    RewindCardSwatch(
        id = "blue_mist_dark",
        label = "Blue Mist Gelap",
        bgTop = Color(0xFF21384D),
        bgBottom = Color(0xFF101C29),
        cardColor = Color(0xFF172738),
        accentColor = Color(0xFF8CB4CE),
        waveTint = Color(0xFF8CB4CE),
        textColor = Color(0xFFF0F6FA),
        mutedColor = Color(0xFF9EB8CA)
    ),
    RewindCardSwatch(
        id = "blue_mist_light",
        label = "Blue Mist Terang",
        bgTop = Color(0xFFE7F0F7),
        bgBottom = Color(0xFFC9DBEC),
        cardColor = Color(0xFFF6FAFD),
        accentColor = Color(0xFF395261),
        waveTint = Color(0xFF6B8BAE),
        textColor = Color(0xFF172632),
        mutedColor = Color(0xFF4D6B7D)
    ),
    RewindCardSwatch(
        id = "slate",
        label = "YonSound Slate",
        bgTop = Color(0xFF537387),
        bgBottom = Color(0xFF324857),
        cardColor = Color(0xFF283C4A),
        accentColor = Color(0xFFC6D4DB),
        waveTint = Color(0xFFC6D4DB),
        textColor = Color.White,
        mutedColor = Color(0xFFD5E1E8)
    ),
    RewindCardSwatch(
        id = "charcoal_vinyl",
        label = "Charcoal Vinyl",
        bgTop = Color(0xFF21252C),
        bgBottom = Color(0xFF101318),
        cardColor = Color(0xFF191D23),
        accentColor = Color(0xFF9FB3BF),
        waveTint = Color(0xFF9FB3BF),
        textColor = Color(0xFFF5F7F6),
        mutedColor = Color(0xFFA8B5BE)
    ),
    RewindCardSwatch(
        id = "ocean_teal",
        label = "Ocean Teal",
        bgTop = Color(0xFF174B56),
        bgBottom = Color(0xFF0C2B33),
        cardColor = Color(0xFF113942),
        accentColor = Color(0xFF76D3E3),
        waveTint = Color(0xFF76D3E3),
        textColor = Color(0xFFEEF9FC),
        mutedColor = Color(0xFF9EDAE6)
    ),
    RewindCardSwatch(
        id = "twilight_indigo",
        label = "Twilight Indigo",
        bgTop = Color(0xFF2B2752),
        bgBottom = Color(0xFF171530),
        cardColor = Color(0xFF211E40),
        accentColor = Color(0xFFAEA6FF),
        waveTint = Color(0xFFAEA6FF),
        textColor = Color(0xFFF3F2FF),
        mutedColor = Color(0xFFC1BCFA)
    ),
    RewindCardSwatch(
        id = "deep_forest",
        label = "Deep Forest",
        bgTop = Color(0xFF205A3B),
        bgBottom = Color(0xFF123622),
        cardColor = Color(0xFF18462D),
        accentColor = Color(0xFF89D6A3),
        waveTint = Color(0xFF89D6A3),
        textColor = Color(0xFFF4FBF7),
        mutedColor = Color(0xFFAEDEC0)
    ),
    RewindCardSwatch(
        id = "velvet_wine",
        label = "Velvet Wine",
        bgTop = Color(0xFF77273A),
        bgBottom = Color(0xFF471521),
        cardColor = Color(0xFF5D1D2D),
        accentColor = Color(0xFFF0A8B8),
        waveTint = Color(0xFFF0A8B8),
        textColor = Color(0xFFFFF5F7),
        mutedColor = Color(0xFFF4C0CC)
    ),
    RewindCardSwatch(
        id = "sunset_terracotta",
        label = "Terracotta",
        bgTop = Color(0xFF7A3A2E),
        bgBottom = Color(0xFF471E17),
        cardColor = Color(0xFF5E2A21),
        accentColor = Color(0xFFF5AB92),
        waveTint = Color(0xFFF5AB92),
        textColor = Color(0xFFFFF5F2),
        mutedColor = Color(0xFFF2C2B3)
    ),
    RewindCardSwatch(
        id = "warm_cream",
        label = "Warm Cream",
        bgTop = Color(0xFFEFE6D6),
        bgBottom = Color(0xFFDCD0BA),
        cardColor = Color(0xFFF7F1E7),
        accentColor = Color(0xFF8C6846),
        waveTint = Color(0xFF9F7E5D),
        textColor = Color(0xFF261F18),
        mutedColor = Color(0xFF6B5A49)
    ),
    RewindCardSwatch(
        id = "sage_mint",
        label = "Sage Mint",
        bgTop = Color(0xFF93DCAC),
        bgBottom = Color(0xFF6EC48C),
        cardColor = Color(0xFFB3E8C4),
        accentColor = Color(0xFF1B4B2E),
        waveTint = Color(0xFF1B4B2E),
        textColor = Color(0xFF0D2416),
        mutedColor = Color(0xFF1E4D30)
    ),
    RewindCardSwatch(
        id = "lavender_mist",
        label = "Lavender Mist",
        bgTop = Color(0xFFDCD7EC),
        bgBottom = Color(0xFFC3BBE0),
        cardColor = Color(0xFFECE8F6),
        accentColor = Color(0xFF675896),
        waveTint = Color(0xFF675896),
        textColor = Color(0xFF201B33),
        mutedColor = Color(0xFF53487A)
    )
)



internal suspend fun loadRewindArtwork(context: Context, url: String?): Bitmap? {
    if (url.isNullOrBlank()) return null
    return try {
        val request = ImageRequest.Builder(context).data(url).size(512).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult
        (result?.drawable as? BitmapDrawable)?.bitmap
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal suspend fun shareRewindCard(
    context: Context,
    summary: RewindSummary,
    swatch: RewindCardSwatch,
    cover: Bitmap?
): Boolean {
    return try {
        val artwork = cover ?: loadRewindArtwork(context, summary.topTracks.firstOrNull()?.track?.thumbnailUrl)
        val pngFile = withContext(Dispatchers.IO) {
            val bitmap = renderRewindCardBitmap(context, summary, swatch, artwork)
            try {
                val outDir = File(context.cacheDir, "shared_rewind").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
                outDir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
                val file = File.createTempFile("yonsound_rekap_", ".png", outDir)
                try {
                    FileOutputStream(file).use { stream ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                    }
                    file
                } catch (failure: Exception) {
                    file.delete()
                    throw failure
                }
            } finally {
                bitmap.recycle()
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", pngFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                "Rekap Musik YonSound (${summary.period.label}) · ${formatDurationHuman(summary.totalListenedMs)} mendengarkan."
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Bagikan Rekap Musik"))
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}

internal fun renderRewindCardBitmap(
    context: Context,
    summary: RewindSummary,
    swatch: RewindCardSwatch = RewindCardSwatches.first(),
    coverBitmap: Bitmap? = null
): Bitmap = renderRewindSummaryBitmap(context, summary, swatch, coverBitmap)

internal fun renderRewindSummaryBitmap(
    context: Context,
    summary: RewindSummary,
    swatch: RewindCardSwatch,
    coverBitmap: Bitmap?,
    outputWidth: Int = 1080
): Bitmap {
    val width = 1080f
    val height = 1920f
    val bitmap = Bitmap.createBitmap(outputWidth, outputWidth * 16 / 9, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val scale = outputWidth / width
    canvas.scale(scale, scale)

    val mist = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, width * 0.62f, height,
            swatch.bgTop.toArgb(), swatch.bgBottom.toArgb(), Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, width, height, mist)
    mist.shader = RadialGradient(
        870f, 240f, 725f, swatch.waveTint.copy(alpha = 0.30f).toArgb(),
        Color.Transparent.toArgb(), Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, width, height, mist)

    val monoSize = 1120
    ContextCompat.getDrawable(context, R.drawable.brand_monogram)?.mutate()?.let { monogram ->
        DrawableCompat.setTint(monogram, swatch.waveTint.copy(alpha = 0.12f).toArgb())
        val monoLeft = ((width - monoSize) / 2f).toInt()
        monogram.setBounds(monoLeft, 480, monoLeft + monoSize, 480 + monoSize)
        monogram.draw(canvas)
    }

    val left = 84f
    val right = width - left
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = swatch.cardColor.toArgb() }
    val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = swatch.textColor.copy(alpha = 0.17f).toArgb()
        strokeWidth = 2f
    }
    val outline = Paint(rule).apply { style = Paint.Style.STROKE }
    val label = rewindCardText(swatch.accentColor, 25f, Typeface.DEFAULT_BOLD).apply {
        letterSpacing = 0.14f
    }
    val display = rewindCardText(swatch.textColor, 78f, Typeface.SERIF)
    val duration = rewindCardText(swatch.textColor, 67f, Typeface.SERIF)
    val title = rewindCardText(swatch.textColor, 34f, Typeface.DEFAULT_BOLD)
    val caption = rewindCardText(swatch.mutedColor, 28f)
    val rank = rewindCardText(swatch.accentColor, 26f, Typeface.MONOSPACE)
    val count = rewindCardText(swatch.accentColor, 27f, Typeface.DEFAULT_BOLD).apply {
        textAlign = Paint.Align.RIGHT
    }
    val footer = TextPaint(caption).apply { textAlign = Paint.Align.RIGHT }

    fun panel(top: Float, bottom: Float): RectF {
        val rect = RectF(left, top, right, bottom)
        canvas.drawRoundRect(rect, 38f, 38f, fill)
        canvas.drawRoundRect(rect, 38f, 38f, outline)
        return rect
    }

    fun drawFitted(text: String, x: Float, baseline: Float, maxWidth: Float, paint: TextPaint) {
        val fitted = TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END)
        canvas.drawText(fitted.toString(), x, baseline, paint)
    }

    canvas.drawText(summary.period.label.uppercase(), left, 138f, label)
    canvas.drawText("Rekap Musik", left, 223f, display)
    drawRewindVinyl(canvas, right - 54f, 174f, 52f, swatch.accentColor)
    canvas.drawLine(left, 253f, right, 253f, rule)

    val hero = panel(292f, 645f)
    val artRect = RectF(left + 36f, hero.top + 42f, left + 305f, hero.bottom - 42f)
    canvas.drawRoundRect(
        artRect, 25f, 25f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = swatch.waveTint.copy(alpha = 0.14f).toArgb() }
    )
    if (coverBitmap != null && !coverBitmap.isRecycled) {
        val crop = minOf(coverBitmap.width, coverBitmap.height)
        val x = (coverBitmap.width - crop) / 2
        val y = (coverBitmap.height - crop) / 2
        val clip = android.graphics.Path().apply {
            addRoundRect(artRect, 25f, 25f, android.graphics.Path.Direction.CW)
        }
        val saved = canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(
            coverBitmap, Rect(x, y, x + crop, y + crop), artRect,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        canvas.restoreToCount(saved)
    } else {
        drawRewindVinyl(canvas, artRect.centerX(), artRect.centerY(), 79f, swatch.accentColor)
    }

    val heroTextX = artRect.right + 42f
    val heroTextWidth = (right - 36f - heroTextX).toInt()
    canvas.drawText("WAKTU MENDENGARKAN", heroTextX, 376f, label)
    val formattedDuration = formatDurationHuman(summary.totalListenedMs)
    val durationLayout = StaticLayout.Builder
        .obtain(formattedDuration, 0, formattedDuration.length, duration, heroTextWidth)
        .setMaxLines(2)
        .setEllipsize(TextUtils.TruncateAt.END)
        .setIncludePad(false)
        .build()
    val saved = canvas.save()
    canvas.translate(heroTextX, 397f)
    durationLayout.draw(canvas)
    canvas.restoreToCount(saved)
    if (durationLayout.lineCount == 1) {
        drawFitted(summary.period.subtitle, heroTextX, 526f, heroTextWidth.toFloat(), caption)
    }
    drawFitted(
        "${summary.totalPlays} putar · ${summary.uniqueTracks} lagu unik",
        heroTextX, 581f, heroTextWidth.toFloat(), caption
    )

    val tracks = panel(685f, 1210f)
    val artists = panel(1244f, 1645f)
    val rowLeft = left + 38f
    val rowTextX = rowLeft + 71f
    val rowRight = right - 38f
    canvas.drawText("LAGU TERATAS", rowLeft, tracks.top + 60f, label)
    canvas.drawText("ARTIS TERATAS", rowLeft, artists.top + 60f, label)

    fun drawRank(index: Int, name: String, plays: String, baseline: Float, artist: String? = null) {
        canvas.drawText((index + 1).toString().padStart(2, '0'), rowLeft, baseline, rank)
        val textWidth = rowRight - rowTextX - count.measureText(plays) - 28f
        drawFitted(name, rowTextX, baseline, textWidth, title)
        artist?.let { drawFitted(it, rowTextX, baseline + 30f, textWidth, caption) }
        canvas.drawText(plays, rowRight, baseline, count)
    }

    summary.topTracks.take(5).forEachIndexed { index, stat ->
        val baseline = tracks.top + 119f + index * 83f
        if (index > 0) canvas.drawLine(rowLeft, baseline - 44f, rowRight, baseline - 44f, rule)
        drawRank(index, stat.track.title, "${stat.playCount}×", baseline, stat.track.artist)
    }
    summary.topArtists.take(5).forEachIndexed { index, stat ->
        val baseline = artists.top + 120f + index * 59f
        if (index > 0) canvas.drawLine(rowLeft, baseline - 42f, rowRight, baseline - 42f, rule)
        drawRank(index, stat.artist, "${stat.playCount} putar", baseline)
    }

    canvas.drawLine(left, 1694f, right, 1694f, rule)
    val wordmarkWidth = 225f
    val wordmarkHeight = wordmarkWidth / YonsoundWordmarkAspectRatio
    drawYonsoundWordmark(
        canvas = canvas,
        context = context,
        left = left,
        top = 1756f - wordmarkHeight / 2f,
        width = wordmarkWidth,
        tint = swatch.textColor
    )
    val domainWatermark = rewindCardText(swatch.mutedColor.copy(alpha = 0.78f), 22f).apply {
        letterSpacing = 0.06f
    }
    canvas.drawText("yonsound.my.id", left, 1814f, domainWatermark)
    val footerLabel = TextPaint(label).apply { textAlign = Paint.Align.RIGHT }
    canvas.drawText("WAKTU FAVORIT · ${summary.favoriteTimeSlot.label.uppercase()}", right, 1754f, footerLabel)
    drawFitted(summary.favoriteTimeSlot.badge, right, 1796f, right - left - wordmarkWidth - 36f, footer)
    return bitmap
}

internal fun rewindCardText(color: Color, size: Float, face: Typeface = Typeface.DEFAULT): TextPaint =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        textSize = size
        typeface = face
    }

internal fun drawRewindVinyl(canvas: Canvas, x: Float, y: Float, radius: Float, color: Color) {
    val grooves = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.copy(alpha = 0.54f).toArgb()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    canvas.drawCircle(x, y, radius, grooves)
    canvas.drawCircle(x, y, radius * 0.76f, grooves)
    canvas.drawCircle(x, y, radius * 0.52f, grooves)
    grooves.style = Paint.Style.FILL
    canvas.drawCircle(x, y, radius * 0.11f, grooves)
    canvas.drawCircle(x + radius * 0.69f, y - radius * 0.72f, radius * 0.11f, grooves)
}
