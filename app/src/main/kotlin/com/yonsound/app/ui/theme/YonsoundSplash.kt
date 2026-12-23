package com.yonsound.app.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yonsound.app.R

private const val UI_PREFS_NAME = "yonsound_ui_prefs"
private const val KEY_SPLASH_STYLE = "splash_style"

internal enum class SplashStyle(
    val displayName: String,
    val hintId: String,
    val hintEn: String,
    val duration: Float,
    val exitAt: Float,
    val sfx: Int
) {
    Karaoke(
        displayName = "Karaoke",
        hintId = "Bola memantul ikuti huruf",
        hintEn = "Bouncing dot across letters",
        duration = 1900f,
        exitAt = 1600f,
        sfx = R.raw.ys_sfx_karaoke
    ),
    Belah(
        displayName = "Belah",
        hintId = "Logo terbelah seperti pintu",
        hintEn = "Emblem splits open cleanly",
        duration = 1600f,
        exitAt = 1100f,
        sfx = R.raw.ys_sfx_belah
    ),
    Dentum(
        displayName = "Dentum",
        hintId = "Dua dentuman & bukaan bulat",
        hintEn = "Double beat & circular reveal",
        duration = 1500f,
        exitAt = 1150f,
        sfx = R.raw.ys_sfx_dentum
    ),
    Goresan(
        displayName = "Goresan",
        hintId = "Garis tergores lalu terisi air",
        hintEn = "Drawn strokes with wave fill",
        duration = 2000f,
        exitAt = 1700f,
        sfx = R.raw.ys_sfx_goresan
    ),
    Poster(
        displayName = "Poster",
        hintId = "Huruf raksasa menyatu",
        hintEn = "Bold typography snap-in",
        duration = 1800f,
        exitAt = 1520f,
        sfx = R.raw.ys_sfx_poster
    ),
    Gema(
        displayName = "Gema",
        hintId = "Gelombang gema berlapis",
        hintEn = "Layered acoustic echoes",
        duration = 1700f,
        exitAt = 1450f,
        sfx = R.raw.ys_sfx_gema
    ),
    Reel(
        displayName = "Reel",
        hintId = "Gulungan huruf seperti kaset",
        hintEn = "Mechanical tape reel spin",
        duration = 1800f,
        exitAt = 1420f,
        sfx = R.raw.ys_sfx_reel
    );

    companion object {
        val Default: SplashStyle = Karaoke

        fun fromStorageKey(raw: String?): SplashStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: Default
    }
}

internal fun loadSplashStyle(context: Context): SplashStyle {
    val raw = context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_SPLASH_STYLE, null)
    return SplashStyle.fromStorageKey(raw)
}

internal fun saveSplashStyle(context: Context, style: SplashStyle) {
    context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_SPLASH_STYLE, style.name)
        .apply()
}

private const val EMBLEM =
    "M23.896 58.9 H32 C36.45 58.9 37.72 51.42 40.14 45.4 C43.37 37.38 47.58 36.7 51.08 43.48 L58.26 57.34 C61.1 62.76 63.61 61.62 66.46 55.98 C69.9 49.16 72.64 44.25 77.88 44.25 H82.9 A30.5 30.5 0 0 0 23.896 58.9 Z M31.2 44.1 C34.8 34.6 44.6 28.7 54.45 29.15 C56.65 29.3 56.55 32.35 54.5 32.65 C45.8 32.65 37.8 37.7 34.45 45.05 C33.44 47.05 30.72 46.15 31.2 44.1 Z"

private val GLYPHS = listOf(
    9f to "M6 43 H25 Q29 43 31 47 L53 107 Q55 112 57 112 Q59 112 61 107 L84 47 Q86 43 90 43 H108 Q114 43 112 48 L72 148 C63 171 54 184 35 187 C26 189 17 188 9 185 Q5 183 6 179 L9 166 Q10 161 15 163 C22 165 28 166 33 164 C42 162 47 157 51 148 L53 143 C48 142 45 139 43 134 L2 48 Q0 43 6 43 Z",
    238f to "M9 43 H24 Q29 43 30 47 L31 53 C39 45 51 40 65 40 C92 40 107 56 107 80 V144 Q107 149 102 149 H86 Q81 149 81 144 V84 C81 72 75 65 65 64 C51 62 41 68 34 78 Q31 82 31 89 V144 Q31 149 26 149 H10 Q5 149 5 144 V48 Q5 43 9 43 Z",
    354f to "M95 54 Q99 57 96 61 L87 72 Q84 76 80 73 C71 67 61 63 48 63 C37 63 29 67 29 74 C29 80 35 83 43 84 L65 88 C87 92 100 101 100 120 C100 140 81 152 52 152 C31 152 13 146 2 135 Q-1 132 2 128 L12 117 Q15 114 18 117 C28 126 40 130 53 130 C66 130 74 126 74 120 C74 114 70 111 61 109 L38 105 C16 101 3 93 3 75 C3 53 21 40 49 40 C67 40 84 45 95 54 Z",
    459f to "M58 40 C76 40 91 45 101 55 C110 64 114 77 114 95 C114 113 109 128 100 137 C90 147 75 152 56 152 C37 152 23 147 13 137 C4 128 0 114 0 96 C0 78 5 64 15 55 C25 45 40 40 58 40 Z M57 64 C46 64 38 67 33 73 C28 79 26 86 26 96 C26 106 28 114 33 120 C38 126 46 128 56 128 C67 128 76 125 81 119 C86 113 88 105 88 95 C88 85 86 78 81 72 C76 66 68 64 57 64 Z",
    577f to "M10 43 H26 Q31 43 31 48 V108 C31 121 37 128 48 129 C61 131 72 125 79 115 Q82 111 82 104 V48 Q82 43 87 43 H103 Q108 43 108 48 V144 Q108 149 103 149 H87 Q83 149 82 145 L81 139 C73 147 61 152 46 152 C20 152 5 137 5 112 V48 Q5 43 10 43 Z",
    693f to "M9 43 H24 Q29 43 30 47 L31 53 C39 45 51 40 65 40 C92 40 107 56 107 80 V144 Q107 149 102 149 H86 Q81 149 81 144 V84 C81 72 75 65 65 64 C51 62 41 68 34 78 Q31 82 31 89 V144 Q31 149 26 149 H10 Q5 149 5 144 V48 Q5 43 9 43 Z",
    807f to "M82 51 V8 Q82 4 86 3 L103 0 Q108 -1 108 4 V144 Q108 149 103 149 H88 Q83 149 82 145 L81 141 C73 148 62 152 49 152 C18 152 0 132 0 96 C0 59 20 40 50 40 C63 40 74 44 82 51 Z M54 64 C37 64 26 74 26 96 C26 118 36 128 53 128 C69 128 79 119 82 109 V84 C78 72 68 64 54 64 Z"
)

private fun parse(d: String) = PathParser().parsePathString(d).toPath()

@Composable
internal fun YonsoundSplashOverlay(
    isDark: Boolean,
    style: SplashStyle = SplashStyle.Default,
    isPreview: Boolean = false,
    isAppReady: () -> Boolean = { true },
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val ready by rememberUpdatedState(isAppReady)
    val done by rememberUpdatedState(onFinished)
    var time by remember(style) { mutableFloatStateOf(0f) }
    val art = remember {
        Art(
            parse(EMBLEM).apply { fillType = PathFillType.EvenOdd },
            GLYPHS.map { it.first to parse(it.second) }
        )
    }
    val colors = if (isDark) {
        Pal(Color(0xFF0E1722), Color(0xFFF0F6FA), Color(0xFF8CB4CE))
    } else {
        Pal(Color(0xFFEAF0F5), Color(0xFF172632), Color(0xFF4D6B7D))
    }

    DisposableEffect(style, isPreview) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var pool: SoundPool? = null
        val canPlaySfx = ValueAnimator.areAnimatorsEnabled() && audio != null &&
            (isPreview || (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && !audio.isMusicActive))
        if (canPlaySfx) {
            pool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            ).build().also { sp ->
                sp.setOnLoadCompleteListener { p, id, status ->
                    if (status == 0) p.play(id, 1f, 1f, 1, 0, 1f)
                }
                sp.load(context, style.sfx, 1)
            }
        }
        onDispose { pool?.release() }
    }

    LaunchedEffect(style) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            done()
            return@LaunchedEffect
        }
        val start = withFrameNanos { it }
        var held = 0f
        while (time < style.duration) {
            withFrameNanos { now ->
                val elapsed = (now - start) / 1_000_000f
                var next = elapsed - held
                if (next > style.exitAt && elapsed < 2000f && !ready()) {
                    held = elapsed - style.exitAt
                    next = style.exitAt
                }
                time = next
            }
        }
        done()
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } }
            }
            .graphicsLayer {
                alpha = if (style == SplashStyle.Goresan) 1f - p(time, 1700f, 2000f, In) else 1f
            }
    ) {
        val t = time
        val s = 1.dp.toPx()
        val hw = size.width / 2 / s
        val hh = size.height / 2 / s
        withTransform({
            translate(center.x, center.y)
            scale(s, s, Offset.Zero)
        }) {
            when (style) {
                SplashStyle.Belah -> belah(t, art, colors, hw, hh)
                SplashStyle.Dentum -> dentum(t, art, colors, hw, hh)
                SplashStyle.Goresan -> goresan(t, art, colors, hw, hh)
                SplashStyle.Poster -> poster(t, art, colors, hw, hh)
                SplashStyle.Karaoke -> karaoke(t, art, colors, hw, hh)
                SplashStyle.Gema -> gema(t, art, colors, hw, hh)
                SplashStyle.Reel -> reel(t, art, colors, hw, hh)
            }
        }
    }
}
