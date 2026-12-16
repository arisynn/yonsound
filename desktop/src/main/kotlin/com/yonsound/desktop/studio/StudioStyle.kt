package com.yonsound.desktop.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image
import java.io.File
import java.net.URI
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

internal val ink = Color(0xFF132936)
internal val pale = Color(0xFFD8E8EE)
internal val haze = Color(0xFF7598AD)
internal val peach = Color(0xFFFFBF93)
internal val cardShape = RoundedCornerShape(22.dp)

internal val lightMist = lightColorScheme(
    primary = Color(0xFF275879), onPrimary = Color.White, primaryContainer = Color(0xFFD2E6F4),
    onPrimaryContainer = ink, secondary = Color(0xFF49657A), secondaryContainer = Color(0xFFE3EDF4),
    background = Color(0xFFF2F7FB), onBackground = ink,
    surface = Color(0xFFF9FCFD), onSurface = ink, surfaceVariant = Color(0xFFE7F0F5),
    onSurfaceVariant = Color(0xFF4F6A7A), outline = Color(0xFFB2C3CE), outlineVariant = Color(0xFFD8E4EB),
    surfaceContainer = Color(0xFFEAF2F7), surfaceContainerHigh = Color(0xFFE3EDF4)
)
internal val darkMist = darkColorScheme(
    primary = Color(0xFFA7CFE9), onPrimary = Color(0xFF143247), primaryContainer = Color(0xFF27485D),
    onPrimaryContainer = pale, secondary = Color(0xFFBDD3E1), secondaryContainer = Color(0xFF243B4B),
    background = Color(0xFF111E28), onBackground = Color(0xFFEAF4F9),
    surface = Color(0xFF1A2A37), onSurface = Color(0xFFEAF4F9), surfaceVariant = Color(0xFF263A47),
    onSurfaceVariant = Color(0xFFB4C8D5), outline = Color(0xFF6B879A), outlineVariant = Color(0xFF304B5C),
    surfaceContainer = Color(0xFF1D3040), surfaceContainerHigh = Color(0xFF253C4E)
)
internal fun studioTypography(): Typography {
    val fonts = FontFamily(
        Font("fonts/YonSoundSans-Regular.otf", FontWeight.Normal),
        Font("fonts/YonSoundSans-Medium.otf", FontWeight.Medium),
        Font("fonts/YonSoundSans-SemiBold.otf", FontWeight.SemiBold),
        Font("fonts/YonSoundSans-Bold.otf", FontWeight.Bold)
    )
    val default = Typography()
    return default.copy(
        displayLarge = default.displayLarge.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        displayMedium = default.displayMedium.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        displaySmall = default.displaySmall.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        headlineLarge = default.headlineLarge.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        headlineMedium = default.headlineMedium.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        headlineSmall = default.headlineSmall.copy(fontFamily = fonts, fontWeight = FontWeight.SemiBold),
        titleLarge = default.titleLarge.copy(fontFamily = fonts, fontWeight = FontWeight.Bold),
        titleMedium = default.titleMedium.copy(fontFamily = fonts, fontWeight = FontWeight.SemiBold),
        titleSmall = default.titleSmall.copy(fontFamily = fonts, fontWeight = FontWeight.SemiBold),
        bodyLarge = default.bodyLarge.copy(fontFamily = fonts),
        bodyMedium = default.bodyMedium.copy(fontFamily = fonts),
        bodySmall = default.bodySmall.copy(fontFamily = fonts),
        labelSmall = default.labelSmall.copy(fontFamily = fonts, fontWeight = FontWeight.Medium),
        labelMedium = default.labelMedium.copy(fontFamily = fonts, fontWeight = FontWeight.SemiBold),
        labelLarge = default.labelLarge.copy(fontFamily = fonts, fontWeight = FontWeight.SemiBold)
    )
}

internal fun clock(seconds: Double): String {
    val whole = seconds.takeIf { it.isFinite() }?.toLong()?.coerceAtLeast(0L) ?: 0L
    return "%d:%02d".format(whole / 60, whole % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioHint(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content
    )
}

@Composable
internal fun StudioGlyph(name: String, color: Color, modifier: Modifier = Modifier, size: Int = 20) {
    Canvas(modifier.size(size.dp)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * .085f
        fun line(x: Float, y: Float, a: Float, b: Float) = drawLine(color, Offset(x*w, y*h), Offset(a*w, b*h), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun ring(x: Float, y: Float, r: Float) = drawCircle(color, r*w, Offset(x*w,y*h), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        when (name) {
            "search" -> { ring(.44f,.43f,.28f); line(.64f,.65f,.87f,.88f) }
            "home" -> { line(.12f,.47f,.5f,.15f); line(.5f,.15f,.88f,.47f); line(.25f,.44f,.25f,.86f); line(.75f,.44f,.75f,.86f); line(.25f,.86f,.75f,.86f); line(.5f,.86f,.5f,.67f) }
            "library" -> { line(.24f,.2f,.24f,.86f); line(.43f,.2f,.43f,.86f); line(.61f,.26f,.79f,.85f) }
            "disc" -> { ring(.5f,.5f,.35f); ring(.5f,.5f,.12f) }
            "charts" -> { line(.23f,.84f,.23f,.54f); line(.50f,.84f,.50f,.28f); line(.77f,.84f,.77f,.13f) }
            "rewind" -> { ring(.50f,.52f,.32f); line(.5f,.31f,.5f,.53f); line(.5f,.53f,.66f,.62f) }
            "settings" -> { ring(.5f,.5f,.35f); ring(.5f,.5f,.11f); line(.5f,.08f,.5f,.15f); line(.5f,.83f,.5f,.92f); line(.08f,.5f,.15f,.5f); line(.84f,.5f,.92f,.5f) }
            "file" -> { line(.15f,.34f,.15f,.83f); line(.15f,.83f,.86f,.83f); line(.86f,.83f,.86f,.38f); line(.86f,.38f,.49f,.38f); line(.49f,.38f,.39f,.24f); line(.15f,.24f,.39f,.24f); line(.15f,.24f,.15f,.34f) }
            "queue" -> { line(.22f,.27f,.77f,.27f); line(.22f,.5f,.77f,.5f); line(.22f,.73f,.64f,.73f) }
            "lyrics" -> { line(.2f,.3f,.81f,.3f); line(.2f,.5f,.69f,.5f); line(.2f,.7f,.54f,.7f) }
            "play", "next", "previous" -> {
                val backwards = name == "previous"
                val start = if (backwards) .76f else .25f
                val tip = if (backwards) .25f else .77f
                drawPath(Path().apply {
                    moveTo(w * start, h * .19f); lineTo(w * tip, h * .50f)
                    lineTo(w * start, h * .81f); close()
                }, color)
                if (name != "play") {
                    val bar = if (backwards) .15f else .87f
                    line(bar, .22f, bar, .78f)
                }
            }
            "pause" -> { line(.34f,.23f,.34f,.77f); line(.66f,.23f,.66f,.77f) }
            "mini" -> {
                line(.15f,.23f,.85f,.23f); line(.85f,.23f,.85f,.77f)
                line(.85f,.77f,.15f,.77f); line(.15f,.77f,.15f,.23f)
                line(.52f,.57f,.70f,.57f); line(.7f,.57f,.7f,.65f)
            }
            "refresh" -> {
                drawArc(color, 30f, 275f, false, topLeft = Offset(w*.18f,h*.18f),
                    size = androidx.compose.ui.geometry.Size(w*.64f,h*.64f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                line(.62f,.27f,.8f,.3f); line(.8f,.3f,.83f,.10f)
            }
            "volume" -> { line(.17f,.41f,.36f,.41f); line(.36f,.41f,.61f,.24f); line(.61f,.24f,.61f,.76f); line(.61f,.76f,.36f,.59f); line(.36f,.59f,.17f,.59f); line(.17f,.59f,.17f,.41f); line(.79f,.36f,.85f,.5f); line(.85f,.5f,.79f,.64f) }
            else -> ring(.5f,.5f,.26f)
        }
    }
}

@Volatile internal var permittedQaArtwork: String? = null

private val artClient = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
private val artLock = Any()
private val cache = object : LinkedHashMap<String, ImageBitmap>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 28
}
@Composable
internal fun StudioCover(url: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = null
        if (url == null) return@produceState
        value = withContext(Dispatchers.IO) {
            synchronized(artLock) { cache[url] } ?: try {
                val uri = URI(url)
                // Local images are used only when an explicitly supplied QA fixture is loaded.
                val source = when (uri.scheme) {
                    "file" -> File(uri).takeIf { url == permittedQaArtwork && it.isFile && it.length() in 1..1_500_000 }?.readBytes()
                    "https" -> {
                        val resized = if (uri.host == "lh3.googleusercontent.com" || uri.host == "yt3.googleusercontent.com")
                            url.replace(Regex("=w\\d+-h\\d+[^/]*$"), "=w384-h384") else url
                        val req = Request.Builder().url(resized).build()
                        artClient.newCall(req).execute().use { response ->
                            response.body?.takeIf { response.isSuccessful && it.contentLength() <= 1_500_000 }
                                ?.byteStream()?.readNBytes(1_500_001)?.takeIf { it.size <= 1_500_000 }
                        }
                    }
                    else -> null
                }
                source?.let { Image.makeFromEncoded(it).use { image ->
                    if (image.width * image.height.toLong() > 4_000_000) null else image.toComposeImageBitmap()
                } }?.also { synchronized(artLock) { cache[url] = it } }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF263F54)), contentAlignment = Alignment.Center) {
        bitmap?.let {
            androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: Canvas(Modifier.fillMaxSize()) {
            val edge = size.minDimension
            drawRect(Brush.linearGradient(listOf(Color(0xFF16384C), Color(0xFF779EB7))))
            drawCircle(Color(0xFFB6D6E3).copy(.35f), edge * .3f)
            drawCircle(Color(0xFF244D64), edge * .245f)
            drawCircle(Color(0xFFFBC798), edge * .09f)
            drawCircle(Color(0xFF1F4153), edge * .025f)
        }
    }
}

@Composable
internal fun SmallTag(text: String, dark: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = if (dark) Color.White.copy(.11f) else colors.secondaryContainer,
        border = if (dark) BorderStroke(1.dp, Color.White.copy(.13f)) else null) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            color = if (dark) pale else colors.onSecondaryContainer, style = MaterialTheme.typography.labelSmall)
    }
}
