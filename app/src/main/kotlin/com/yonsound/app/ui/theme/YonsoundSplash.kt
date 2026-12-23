package com.yonsound.app.ui.theme

import com.yonsound.app.R
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Path as AndroidPath
import android.graphics.PathMeasure
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.setFrom
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

private const val SPLASH_FPS = 60f
private const val SPLASH_TOTAL_FRAMES = 216f
// 1.8x playback speed tunes total splash duration from 3.6s -> 2.0s while keeping 60fps fluid beats & synced SFX.
private const val SPLASH_SPEED_MULTIPLIER = 1.8f

private object SplashBeats {
    const val ASSEMBLE = 48f
    const val RELEASE = 87f
    const val DOCK = 154f
    const val SHINE = 179f
    const val EXIT = 195f
}

private data class SplashThemePalette(
    val background: Color,
    val halo: Color,
    val mark: Color,
    val lower: Color,
    val resonance: Color,
    val line: Color,
    val shutter: Color,
    val shine: Color,
    val mistAlpha: Float
)

private val SplashDarkPalette = SplashThemePalette(
    background = YonsoundBrandColors.DarkBg,
    halo = Color(0xFF25435C),
    mark = Color(0xFFF0F6FA),
    lower = Color(0xFF8CB4CE),
    resonance = Color(0xFFC6D4DB),
    line = Color(0xFF8CB4CE),
    shutter = Color(0xFF203B52),
    shine = Color.White,
    mistAlpha = 0.036f
)

private val SplashLightPalette = SplashThemePalette(
    background = Color(0xFFEAF0F5),
    halo = Color(0xFFF8FBFE),
    mark = Color(0xFF172632),
    lower = Color(0xFF4D6B7D),
    resonance = Color(0xFF304B60),
    line = Color(0xFF4D6B7D),
    shutter = Color(0xFFCEDCE7),
    shine = Color.White,
    mistAlpha = 0.024f
)

private val SplashEase: Easing = CubicBezierEasing(0.24f, 0.73f, 0.28f, 1f)
private val SplashSlide: Easing = CubicBezierEasing(0.47f, 0f, 0.28f, 1f)
private val SplashVinylSpin: Easing = CubicBezierEasing(0.24f, 0.84f, 0.28f, 1f)

private data class SplashOrbitFragment(
    val radius: Float,
    val startDeg: Float,
    val endDeg: Float,
    val length: Float
) {
    val sweepDeg: Float = endDeg - startDeg
    val arcLength: Float = (radius * sweepDeg * PI / 180.0).toFloat()
}

private val SplashOrbitFragments = listOf(
    SplashOrbitFragment(radius = 104f, startDeg = -152f, endDeg = -30f, length = 270f),
    SplashOrbitFragment(radius = 121f, startDeg = 39f, endDeg = 117f, length = 185f),
    SplashOrbitFragment(radius = 137f, startDeg = 153f, endDeg = 228f, length = 195f)
)

private const val EMBLEM_HOME_X = 177f
private const val EMBLEM_HOME_Y = 107f
private const val EMBLEM_HOME_SCALE = 1.78f
private const val WORDMARK_WIDTH = 928f
private const val WORDMARK_HEIGHT = 208f
private const val WORDMARK_Y = 11f

private const val EMBLEM_PATH_DATA =
    "M23.896 58.9 H32 C36.45 58.9 37.72 51.42 40.14 45.4 C43.37 37.38 47.58 36.7 51.08 43.48 L58.26 57.34 C61.1 62.76 63.61 61.62 66.46 55.98 C69.9 49.16 72.64 44.25 77.88 44.25 H82.9 A30.5 30.5 0 0 0 23.896 58.9 Z M31.2 44.1 C34.8 34.6 44.6 28.7 54.45 29.15 C56.65 29.3 56.55 32.35 54.5 32.65 C45.8 32.65 37.8 37.7 34.45 45.05 C33.44 47.05 30.72 46.15 31.2 44.1 Z"

private const val OPENING_WAVE_DATA =
    "M-289 0 H-187 C-134 0 -124 -19 -102 -19 C-76 -19 -68 51 -42 51 C-17 51 -4 -76 24 -76 C48 -76 60 16 89 16 C112 16 124 0 159 0 H289"

private const val GUIDE_WAVE_DATA =
    "M-286 25 C-187 25 -171 18 -116 3 S-58 -31 -12 -31 S52 12 100 12 S161 -25 219 -25 H286"

private data class SplashGlyphSpec(
    val x: Float,
    val startFrame: Float,
    val offsetY: Float,
    val tiltDeg: Float,
    val pathData: String
)

private val SplashGlyphSpecs = listOf(
    SplashGlyphSpec(
        x = 9f,
        startFrame = 121f,
        offsetY = 51f,
        tiltDeg = -12f,
        pathData = "M6 43 H25 Q29 43 31 47 L53 107 Q55 112 57 112 Q59 112 61 107 L84 47 Q86 43 90 43 H108 Q114 43 112 48 L72 148 C63 171 54 184 35 187 C26 189 17 188 9 185 Q5 183 6 179 L9 166 Q10 161 15 163 C22 165 28 166 33 164 C42 162 47 157 51 148 L53 143 C48 142 45 139 43 134 L2 48 Q0 43 6 43 Z"
    ),
    SplashGlyphSpec(
        x = 238f,
        startFrame = 116f,
        offsetY = -49f,
        tiltDeg = 6f,
        pathData = "M9 43 H24 Q29 43 30 47 L31 53 C39 45 51 40 65 40 C92 40 107 56 107 80 V144 Q107 149 102 149 H86 Q81 149 81 144 V84 C81 72 75 65 65 64 C51 62 41 68 34 78 Q31 82 31 89 V144 Q31 149 26 149 H10 Q5 149 5 144 V48 Q5 43 9 43 Z"
    ),
    SplashGlyphSpec(
        x = 354f,
        startFrame = 107f,
        offsetY = 39f,
        tiltDeg = -7f,
        pathData = "M95 54 Q99 57 96 61 L87 72 Q84 76 80 73 C71 67 61 63 48 63 C37 63 29 67 29 74 C29 80 35 83 43 84 L65 88 C87 92 100 101 100 120 C100 140 81 152 52 152 C31 152 13 146 2 135 Q-1 132 2 128 L12 117 Q15 114 18 117 C28 126 40 130 53 130 C66 130 74 126 74 120 C74 114 70 111 61 109 L38 105 C16 101 3 93 3 75 C3 53 21 40 49 40 C67 40 84 45 95 54 Z"
    ),
    SplashGlyphSpec(
        x = 459f,
        startFrame = 101f,
        offsetY = -45f,
        tiltDeg = 8f,
        pathData = "M58 40 C76 40 91 45 101 55 C110 64 114 77 114 95 C114 113 109 128 100 137 C90 147 75 152 56 152 C37 152 23 147 13 137 C4 128 0 114 0 96 C0 78 5 64 15 55 C25 45 40 40 58 40 Z M57 64 C46 64 38 67 33 73 C28 79 26 86 26 96 C26 106 28 114 33 120 C38 126 46 128 56 128 C67 128 76 125 81 119 C86 113 88 105 88 95 C88 85 86 78 81 72 C76 66 68 64 57 64 Z"
    ),
    SplashGlyphSpec(
        x = 577f,
        startFrame = 113f,
        offsetY = 48f,
        tiltDeg = -7f,
        pathData = "M10 43 H26 Q31 43 31 48 V108 C31 121 37 128 48 129 C61 131 72 125 79 115 Q82 111 82 104 V48 Q82 43 87 43 H103 Q108 43 108 48 V144 Q108 149 103 149 H87 Q83 149 82 145 L81 139 C73 147 61 152 46 152 C20 152 5 137 5 112 V48 Q5 43 10 43 Z"
    ),
    SplashGlyphSpec(
        x = 693f,
        startFrame = 125f,
        offsetY = -35f,
        tiltDeg = 3f,
        pathData = "M9 43 H24 Q29 43 30 47 L31 53 C39 45 51 40 65 40 C92 40 107 56 107 80 V144 Q107 149 102 149 H86 Q81 149 81 144 V84 C81 72 75 65 65 64 C51 62 41 68 34 78 Q31 82 31 89 V144 Q31 149 26 149 H10 Q5 149 5 144 V48 Q5 43 9 43 Z"
    ),
    SplashGlyphSpec(
        x = 807f,
        startFrame = 131f,
        offsetY = 34f,
        tiltDeg = -8f,
        pathData = "M82 51 V8 Q82 4 86 3 L103 0 Q108 -1 108 4 V144 Q108 149 103 149 H88 Q83 149 82 145 L81 141 C73 148 62 152 49 152 C18 152 0 132 0 96 C0 59 20 40 50 40 C63 40 74 44 82 51 Z M54 64 C37 64 26 74 26 96 C26 118 36 128 53 128 C69 128 79 119 82 109 V84 C78 72 68 64 54 64 Z"
    )
)

private class SplashVectorCache {
    val emblemPath: Path = PathParser.createPathFromPathData(EMBLEM_PATH_DATA).asComposePath().apply {
        fillType = PathFillType.EvenOdd
    }
    val openingWavePath: Path = PathParser.createPathFromPathData(OPENING_WAVE_DATA).asComposePath()
    val guideWavePath: Path = PathParser.createPathFromPathData(GUIDE_WAVE_DATA).asComposePath()
    val shutterUpperPath: Path = buildGrooveBandPath(105f, 146f, -148f, -29f)
    val shutterLowerPath: Path = buildGrooveBandPath(106f, 150f, 29f, 150f)

    val glyphPaths: List<Path> = SplashGlyphSpecs.map { spec ->
        PathParser.createPathFromPathData(spec.pathData).asComposePath().apply {
            fillType = PathFillType.EvenOdd
        }
    }

    // Combined wordmark + docked twin-piece emblem clip path for the diagonal gloss sweep.
    val letteringClipPath: Path = AndroidPath().apply {
        val matrix = AndroidMatrix()
        SplashGlyphSpecs.forEach { spec ->
            val gp = PathParser.createPathFromPathData(spec.pathData)
            matrix.reset()
            matrix.postTranslate(spec.x, WORDMARK_Y)
            gp.transform(matrix)
            addPath(gp)
        }
        val emblemUpper = PathParser.createPathFromPathData(EMBLEM_PATH_DATA)
        matrix.reset()
        matrix.postTranslate(-54f, -54f)
        matrix.postScale(EMBLEM_HOME_SCALE, EMBLEM_HOME_SCALE)
        matrix.postTranslate(EMBLEM_HOME_X, EMBLEM_HOME_Y)
        emblemUpper.transform(matrix)
        addPath(emblemUpper)

        val emblemLower = PathParser.createPathFromPathData(EMBLEM_PATH_DATA)
        matrix.reset()
        matrix.postTranslate(-54f, -54f)
        matrix.postRotate(180f)
        matrix.postScale(EMBLEM_HOME_SCALE, EMBLEM_HOME_SCALE)
        matrix.postTranslate(EMBLEM_HOME_X, EMBLEM_HOME_Y)
        emblemLower.transform(matrix)
        addPath(emblemLower)
    }.asComposePath().apply {
        fillType = PathFillType.EvenOdd
    }

    val glossSkewMatrix: Matrix = Matrix().apply {
        val m = AndroidMatrix().apply {
            setSkew(tan(-26.0 * PI / 180.0).toFloat(), 0f)
        }
        setFrom(m)
    }

    val ticks: List<Triple<Offset, Offset, Float>> = List(24) { index ->
        val angle = index * 15f
        val from = polarOffset(149f, angle)
        val to = polarOffset(if (index % 6 == 0) 160f else 153f, angle)
        Triple(from, to, if (index % 6 == 0) 0.64f else 0.27f)
    }

    // Cached stage-dependent paths (rebuilt only when canvas dimensions change)
    private var cachedStageW: Float = -1f
    private var cachedStageH: Float = -1f
    private var trailMeasure: PathMeasure = PathMeasure()
    private var echo1Measure: PathMeasure = PathMeasure()
    private var echo2Measure: PathMeasure = PathMeasure()
    private val scratchAndroidPath: AndroidPath = AndroidPath()
    private val scratchComposePath: Path = Path()

    fun ensureStagePaths(stageW: Float, stageH: Float, cx: Float, introY: Float, dockX: Float, dockY: Float) {
        if (cachedStageW == stageW && cachedStageH == stageH) return
        cachedStageW = stageW
        cachedStageH = stageH

        val trail = AndroidPath().apply {
            moveTo(cx, introY)
            cubicTo(cx + 103f, introY - 151f, dockX + 168f, dockY - 181f, dockX, dockY)
        }
        trailMeasure = PathMeasure(trail, false)

        val echo1 = PathParser.createPathFromPathData(
            "M${dockX - 28f} ${dockY + 69f} H${dockX + 30f} " +
                "C${dockX + 65f} ${dockY + 69f} ${dockX + 72f} ${dockY + 56f} ${dockX + 106f} ${dockY + 56f} " +
                "S${dockX + 169f} ${dockY + 76f} ${dockX + 202f} ${dockY + 76f} " +
                "S${dockX + 246f} ${dockY + 62f} ${dockX + 290f} ${dockY + 62f} H${cx + 228f}"
        )
        echo1Measure = PathMeasure(echo1, false)

        val echo2 = PathParser.createPathFromPathData(
            "M${dockX - 13f} ${dockY + 77f} " +
                "C${dockX + 32f} ${dockY + 77f} ${dockX + 66f} ${dockY + 71f} ${dockX + 114f} ${dockY + 71f} " +
                "S${dockX + 195f} ${dockY + 83f} ${dockX + 250f} ${dockY + 77f} H${cx + 218f}"
        )
        echo2Measure = PathMeasure(echo2, false)
    }

    fun sliceTrail(startNorm: Float, endNorm: Float): Path? = sliceMeasured(trailMeasure, startNorm, endNorm)
    fun sliceEcho1(startNorm: Float, endNorm: Float): Path? = sliceMeasured(echo1Measure, startNorm, endNorm)
    fun sliceEcho2(startNorm: Float, endNorm: Float): Path? = sliceMeasured(echo2Measure, startNorm, endNorm)

    private fun sliceMeasured(measure: PathMeasure, startNorm: Float, endNorm: Float): Path? {
        val len = measure.length
        if (len <= 0f) return null
        val s = startNorm.coerceIn(0f, 1f) * len
        val e = endNorm.coerceIn(0f, 1f) * len
        if (e - s <= 0.5f) return null
        scratchAndroidPath.reset()
        if (!measure.getSegment(s, e, scratchAndroidPath, true)) return null
        scratchComposePath.reset()
        scratchComposePath.addPath(scratchAndroidPath.asComposePath())
        return scratchComposePath
    }
}

@Composable
internal fun YonsoundSplashOverlay(isDark: Boolean, onFinished: () -> Unit) {
    val context = LocalContext.current
    val latestOnFinished by rememberUpdatedState(onFinished)
    val palette = if (isDark) SplashDarkPalette else SplashLightPalette
    val mistBrush = rememberMistTextureBrush()
    val vectorCache = remember { SplashVectorCache() }

    var currentFrame by remember { mutableFloatStateOf(0f) }

    val sfxPlayer = remember {
        if (!ValueAnimator.areAnimatorsEnabled()) null else createSplashAudioPlayer(context)
    }

    DisposableEffect(sfxPlayer) {
        onDispose {
            runCatching {
                if (sfxPlayer?.isPlaying == true) sfxPlayer.stop()
            }
            runCatching { sfxPlayer?.release() }
        }
    }

    LaunchedEffect(Unit) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            latestOnFinished()
            return@LaunchedEffect
        }
        runCatching { sfxPlayer?.start() }
        var startNanos = -1L
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val sfxBaseVol = if (audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0) 0f else 1.0f
        while (true) {
            val frame = withFrameNanos { now ->
                if (startNanos < 0L) startNanos = now
                val elapsedSec = (now - startNanos) / 1_000_000_000f
                (elapsedSec * SPLASH_FPS * SPLASH_SPEED_MULTIPLIER).coerceAtMost(SPLASH_TOTAL_FRAMES)
            }
            currentFrame = frame
            if (sfxPlayer != null && sfxBaseVol > 0f && frame >= SplashBeats.EXIT) {
                val tail = ((SPLASH_TOTAL_FRAMES - frame) / (SPLASH_TOTAL_FRAMES - SplashBeats.EXIT)).coerceIn(0f, 1f)
                val v = sfxBaseVol * tail
                runCatching { sfxPlayer.setVolume(v, v) }
            }
            if (frame >= SPLASH_TOTAL_FRAMES) break
        }
        latestOnFinished()
    }

    // Fade the entire splash canvas out cleanly into the Pastel Mist app during the final exit frames.
    val overlayAlpha = splashInterpolate(
        value = currentFrame,
        inputRange = floatArrayOf(SplashBeats.EXIT + 3f, SPLASH_TOTAL_FRAMES),
        outputRange = floatArrayOf(1f, 0f),
        easing = SplashSlide
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } }
            }
            .graphicsLayer { alpha = overlayAlpha }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawNativeYonsoundSplash(
                frame = currentFrame,
                palette = palette,
                mistBrush = mistBrush,
                cache = vectorCache
            )
        }
    }
}

private fun DrawScope.drawNativeYonsoundSplash(
    frame: Float,
    palette: SplashThemePalette,
    mistBrush: Brush,
    cache: SplashVectorCache
) {
    if (size.width <= 0f || size.height <= 0f) return

    // Edge-to-edge solid background matching the Pastel Mist canvas with zero aspect-ratio seam.
    drawRect(color = palette.background)

    // Stage coordinates match YonsoundSplash.tsx (720px wide on portrait, safely framed on landscape/tablets).
    val stageScale = min(size.width / 720f, size.height / 720f)
    val stageW = size.width / stageScale
    val stageH = size.height / stageScale
    val cx = stageW / 2f
    val cy = stageH / 2f
    val wordScale = 596f / WORDMARK_WIDTH
    val left = cx - WORDMARK_WIDTH * wordScale / 2f
    val top = cy - WORDMARK_HEIGHT * wordScale / 2f
    val dockX = left + EMBLEM_HOME_X * wordScale
    val dockY = top + EMBLEM_HOME_Y * wordScale
    val introY = cy - 42f

    cache.ensureStagePaths(stageW, stageH, cx, introY, dockX, dockY)

    val entry = splashInterpolate(frame, floatArrayOf(19f, SplashBeats.ASSEMBLE + 2f), floatArrayOf(0f, 1f), SplashEase)
    val entryOvershoot = splashPulse(frame, SplashBeats.ASSEMBLE - 2f, 20f)
    val fly = splashInterpolate(frame, floatArrayOf(SplashBeats.RELEASE, SplashBeats.DOCK), floatArrayOf(0f, 1f), SplashSlide)
    val dockBounce = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.DOCK - 11f, SplashBeats.DOCK, SplashBeats.DOCK + 8f, SplashBeats.DOCK + 19f),
        floatArrayOf(1f, 1f, 1.035f, 1f)
    )
    val emblemX = splashInterpolate(fly, floatArrayOf(0f, 0.48f, 1f), floatArrayOf(cx, cx + 16f, dockX), SplashEase)
    val windUp = sin(
        PI.toFloat() * splashInterpolate(
            frame,
            floatArrayOf(SplashBeats.ASSEMBLE + 6f, SplashBeats.RELEASE),
            floatArrayOf(0f, 1f)
        )
    )
    val emblemY = introY + (dockY - introY) * fly - sin(fly * PI.toFloat()) * 128f - windUp * 11f
    val emblemScale = splashInterpolate(fly, floatArrayOf(0f, 1f), floatArrayOf(2.92f, EMBLEM_HOME_SCALE * wordScale)) *
        (0.63f + entry * 0.37f + entryOvershoot * 0.055f) * dockBounce
    val vinylSpin = splashInterpolate(fly, floatArrayOf(0f, 1f), floatArrayOf(0f, 720f), SplashVinylSpin)
    val rotate = -48f * (1f - entry) + vinylSpin - windUp * 24f
    val separation = splashInterpolate(entry, floatArrayOf(0f, 1f), floatArrayOf(17f, 0f))
    val exit = splashInterpolate(frame, floatArrayOf(SplashBeats.EXIT, 211f), floatArrayOf(0f, 1f), SplashSlide)
    val release = splashPulse(frame, SplashBeats.RELEASE, 25f)
    val energy = splashPulse(frame, SplashBeats.DOCK, 41f)
    val trailOpacity = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.RELEASE, SplashBeats.RELEASE + 17f, SplashBeats.DOCK - 16f, SplashBeats.DOCK),
        floatArrayOf(0f, 0.6f, 0.36f, 0f)
    )
    val reflection = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.SHINE - 12f, SplashBeats.SHINE + 16f),
        floatArrayOf(-85f, 1090f),
        SplashSlide
    )
    val reflectionAlpha = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.SHINE - 11f, SplashBeats.SHINE - 5f, SplashBeats.SHINE + 9f, SplashBeats.SHINE + 16f),
        floatArrayOf(0f, 0.76f, 0.54f, 0f)
    )
    val echo = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.DOCK + 2f, SplashBeats.SHINE + 13f),
        floatArrayOf(0f, 1f),
        SplashEase
    )
    val echoAlpha = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.DOCK + 2f, SplashBeats.DOCK + 12f, SplashBeats.SHINE + 4f, SplashBeats.SHINE + 14f),
        floatArrayOf(0f, 0.72f, 0.36f, 0f)
    )
    val stageOpacity = (1f - exit).coerceIn(0f, 1f)
    val lift = 10f * exit

    // Seamless full-screen elliptical radial halo (SVG yon-space equivalent with zero box clipping).
    val haloAlpha = (stageOpacity * (0.83f + energy * 0.16f)).coerceIn(0f, 1f)
    if (haloAlpha > 0.001f) {
        val haloCenter = Offset(size.width * 0.5f, size.height * 0.46f)
        val haloScaleY = size.height / size.width
        val haloBaseRadius = size.width * 0.54f
        withTransform({
            translate(haloCenter.x, haloCenter.y)
            scale(1f, haloScaleY, pivot = Offset.Zero)
        }) {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to palette.halo.copy(alpha = haloAlpha),
                        0.72f to palette.halo.copy(alpha = 0.37f * haloAlpha),
                        1.00f to palette.halo.copy(alpha = 0f)
                    ),
                    center = Offset.Zero,
                    radius = haloBaseRadius
                ),
                radius = haloBaseRadius,
                center = Offset.Zero
            )
        }
    }

    // Subtle organic mist grain matching the Pastel Mist UI canvas.
    drawRect(brush = mistBrush, alpha = palette.mistAlpha)

    if (stageOpacity <= 0.001f) return

    withTransform({
        scale(stageScale, stageScale, pivot = Offset.Zero)
        translate(0f, -lift)
    }) {
        // 1. Orbit (shutters, concentric rings, 24 ticks, 3 dashed arcs, aperture-clipped waves + shimmer)
        drawSplashOrbit(
            frame = frame,
            palette = palette,
            x = cx,
            y = introY,
            stageOpacity = stageOpacity,
            cache = cache
        )

        // 2. Release ripple + curved flight trail
        if (release > 0.001f) {
            val rippleRadius = 137f + (frame - SplashBeats.RELEASE) * 1.7f
            drawCircle(
                color = palette.line.copy(alpha = (release * 0.34f * stageOpacity).coerceIn(0f, 1f)),
                radius = rippleRadius,
                center = Offset(cx, introY),
                style = Stroke(width = 1f)
            )
        }

        if (trailOpacity > 0.001f) {
            val trailStart = -(0.11f - 0.77f * fly)
            val trailEnd = trailStart + 0.13f
            val trailSlice = cache.sliceTrail(trailStart, trailEnd)
            if (trailSlice != null) {
                val trailBrush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.00f to palette.line.copy(alpha = 0.20f * trailOpacity * stageOpacity),
                        0.68f to palette.line.copy(alpha = 1.00f * trailOpacity * stageOpacity),
                        1.00f to palette.line.copy(alpha = 0.22f * trailOpacity * stageOpacity)
                    ),
                    startX = min(cx, dockX),
                    endX = cx + 103f
                )
                drawPath(
                    path = trailSlice,
                    brush = trailBrush,
                    style = Stroke(width = 1.75f, cap = StrokeCap.Round)
                )
            }
        }

        // 3. Wordmark glyphs (slot-clipped arrival + dock settle) + dock lock arcs
        withTransform({
            translate(left, top)
            scale(wordScale, wordScale, pivot = Offset.Zero)
        }) {
            drawSplashWordmark(
                frame = frame,
                palette = palette,
                exit = exit,
                stageOpacity = stageOpacity,
                cache = cache
            )
        }

        // 4. Twin-piece Emblem (assembles, winds up, spins 720 deg into EMBLEM_HOME)
        val emblemAlpha = (min(1f, entry * 2.3f) * stageOpacity).coerceIn(0f, 1f)
        if (emblemAlpha > 0.001f) {
            withTransform({
                translate(emblemX, emblemY)
                rotate(rotate, pivot = Offset.Zero)
                scale(emblemScale, emblemScale * (1f - 0.045f * entryOvershoot), pivot = Offset.Zero)
            }) {
                // Upper resonance piece
                withTransform({
                    translate(-separation * 0.4f, -separation)
                    rotate(separation * 0.74f, pivot = Offset.Zero)
                    translate(-54f, -54f)
                }) {
                    drawPath(
                        path = cache.emblemPath,
                        color = palette.resonance.copy(alpha = emblemAlpha)
                    )
                }
                // Lower 180-deg inverted piece
                withTransform({
                    translate(separation * 0.4f, separation)
                    rotate(180f + separation * -0.74f, pivot = Offset.Zero)
                    translate(-54f, -54f)
                }) {
                    drawPath(
                        path = cache.emblemPath,
                        color = palette.lower.copy(alpha = emblemAlpha)
                    )
                }
            }
        }

        // 5. Skewed diagonal gloss reflection clipped to lettering + docked emblem
        val glossAlpha = (reflectionAlpha * stageOpacity).coerceIn(0f, 1f)
        if (glossAlpha > 0.001f) {
            withTransform({
                translate(left, top)
                scale(wordScale, wordScale, pivot = Offset.Zero)
            }) {
                clipPath(cache.letteringClipPath) {
                    withTransform({
                        transform(cache.glossSkewMatrix)
                    }) {
                        val glossBrush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.00f to palette.shine.copy(alpha = 0f),
                                0.48f to palette.shine.copy(alpha = 0.78f * glossAlpha),
                                0.58f to palette.shine.copy(alpha = 0.61f * glossAlpha),
                                1.00f to palette.shine.copy(alpha = 0f)
                            ),
                            startX = reflection,
                            endX = reflection + 230f
                        )
                        drawRect(
                            brush = glossBrush,
                            topLeft = Offset(reflection, -130f),
                            size = Size(230f, 478f)
                        )
                    }
                }
            }
        }

        // 6. Twin streaming echo waves below the wordmark
        val finalEchoAlpha = (echoAlpha * stageOpacity).coerceIn(0f, 1f)
        if (finalEchoAlpha > 0.001f) {
            val echoStartX = dockX - 28f
            val echoEndX = cx + 228f
            val echoBrushPrimary = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.00f to palette.line.copy(alpha = 0.20f * finalEchoAlpha),
                    0.68f to palette.line.copy(alpha = 1.00f * finalEchoAlpha),
                    1.00f to palette.line.copy(alpha = 0.22f * finalEchoAlpha)
                ),
                startX = echoStartX,
                endX = echoEndX
            )
            cache.sliceEcho1(echo - 0.37f, echo)?.let { slice ->
                drawPath(
                    path = slice,
                    brush = echoBrushPrimary,
                    style = Stroke(width = 1.8f, cap = StrokeCap.Round)
                )
            }

            val echoBrushSecondary = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.00f to palette.line.copy(alpha = 0.20f * finalEchoAlpha * 0.5f),
                    0.68f to palette.line.copy(alpha = 1.00f * finalEchoAlpha * 0.5f),
                    1.00f to palette.line.copy(alpha = 0.22f * finalEchoAlpha * 0.5f)
                ),
                startX = dockX - 13f,
                endX = cx + 218f
            )
            cache.sliceEcho2(echo - 0.31f, echo - 0.07f)?.let { slice ->
                drawPath(
                    path = slice,
                    brush = echoBrushSecondary,
                    style = Stroke(width = 0.8f, cap = StrokeCap.Round)
                )
            }
        }
    }
}

private fun DrawScope.drawSplashOrbit(
    frame: Float,
    palette: SplashThemePalette,
    x: Float,
    y: Float,
    stageOpacity: Float,
    cache: SplashVectorCache
) {
    val fade = splashInterpolate(
        frame,
        floatArrayOf(SplashBeats.RELEASE - 7f, SplashBeats.RELEASE + 27f),
        floatArrayOf(1f, 0f)
    )
    val groupAlpha = (fade * stageOpacity).coerceIn(0f, 1f)
    if (groupAlpha <= 0.001f) return

    val reveal = splashInterpolate(frame, floatArrayOf(0f, SplashBeats.ASSEMBLE + 9f), floatArrayOf(0.11f, 1f), SplashEase)
    val kick = splashPulse(frame, SplashBeats.ASSEMBLE - 2f, 29f)
    val rotation = splashInterpolate(frame, floatArrayOf(0f, SplashBeats.RELEASE + 27f), floatArrayOf(-32f, 86f), SplashEase)
    val split = splashInterpolate(
        frame,
        floatArrayOf(12f, SplashBeats.ASSEMBLE, SplashBeats.RELEASE + 5f),
        floatArrayOf(0f, 26f, 51f)
    )
    val shutterAlpha = splashInterpolate(
        frame,
        floatArrayOf(6f, SplashBeats.ASSEMBLE - 12f, SplashBeats.RELEASE + 8f),
        floatArrayOf(0f, 0.82f, 0f)
    )
    val aperture = splashInterpolate(frame, floatArrayOf(0f, SplashBeats.ASSEMBLE + 8f), floatArrayOf(26f, 296f), SplashEase)
    val shimmer = splashInterpolate(
        frame,
        floatArrayOf(0f, 17f, SplashBeats.ASSEMBLE + 3f),
        floatArrayOf(0.34f, 0.7f, 0f)
    )

    withTransform({
        translate(x, y)
    }) {
        // 1. Splitting groove shutters
        val effectiveShutterAlpha = (shutterAlpha * groupAlpha).coerceIn(0f, 1f)
        if (effectiveShutterAlpha > 0.001f) {
            val shutterScale = 1f + kick * 0.035f
            withTransform({
                rotate(-35f + rotation * 0.34f, pivot = Offset.Zero)
                scale(shutterScale, shutterScale, pivot = Offset.Zero)
            }) {
                withTransform({ translate(-split * 0.29f, -split * 0.38f) }) {
                    drawPath(cache.shutterUpperPath, color = palette.shutter.copy(alpha = effectiveShutterAlpha))
                }
                withTransform({ translate(split * 0.29f, split * 0.38f) }) {
                    drawPath(cache.shutterLowerPath, color = palette.shutter.copy(alpha = effectiveShutterAlpha))
                }
            }
        }

        // 2. Rotating concentric rings, 24 radial ticks, and 3 reveal arcs
        val ringScale = 0.83f + reveal * 0.17f + kick * 0.014f
        withTransform({
            rotate(rotation, pivot = Offset.Zero)
            scale(ringScale, ringScale, pivot = Offset.Zero)
        }) {
            drawCircle(
                color = palette.line.copy(alpha = ((0.15f + reveal * 0.21f) * groupAlpha).coerceIn(0f, 1f)),
                radius = 93f,
                center = Offset.Zero,
                style = Stroke(width = 0.8f)
            )
            drawCircle(
                color = palette.line.copy(alpha = ((0.15f + reveal * 0.08f) * groupAlpha).coerceIn(0f, 1f)),
                radius = 128f,
                center = Offset.Zero,
                style = Stroke(width = 0.8f)
            )
            cache.ticks.forEach { (from, to, tickOpacity) ->
                drawLine(
                    color = palette.line.copy(alpha = (reveal * tickOpacity * groupAlpha).coerceIn(0f, 1f)),
                    start = from,
                    end = to,
                    strokeWidth = 1.25f
                )
            }
            SplashOrbitFragments.forEachIndexed { index, fragment ->
                val visibleFrac = ((fragment.length * reveal) / fragment.arcLength).coerceIn(0f, 1f)
                if (visibleFrac > 0.002f) {
                    val d = fragment.radius * 2f
                    drawArc(
                        color = palette.line.copy(alpha = ((0.76f - index * 0.18f) * groupAlpha).coerceIn(0f, 1f)),
                        startAngle = fragment.startDeg,
                        sweepAngle = fragment.sweepDeg * visibleFrac,
                        useCenter = false,
                        topLeft = Offset(-fragment.radius, -fragment.radius),
                        size = Size(d, d),
                        style = Stroke(
                            width = if (index == 0) 2.8f else 1.35f,
                            cap = StrokeCap.Round
                        )
                    )
                }
            }
        }

        // 3. Aperture-clipped opening waveform, guide wave, and shimmer ring
        clipRect(left = -aperture, top = -100f, right = aperture, bottom = 100f) {
            drawPath(
                path = cache.guideWavePath,
                color = palette.line.copy(alpha = (0.23f * groupAlpha).coerceIn(0f, 1f)),
                style = Stroke(width = 1.15f, cap = StrokeCap.Round)
            )
            drawPath(
                path = cache.openingWavePath,
                color = palette.line.copy(alpha = ((0.72f - kick * 0.13f) * groupAlpha).coerceIn(0f, 1f)),
                style = Stroke(width = 2.65f, cap = StrokeCap.Round)
            )
            if (shimmer > 0.001f) {
                drawCircle(
                    color = palette.line.copy(alpha = (shimmer * groupAlpha).coerceIn(0f, 1f)),
                    radius = 14f + aperture * 0.16f,
                    center = Offset(0f, 1f),
                    style = Stroke(width = 1f)
                )
            }
        }
    }
}

private fun DrawScope.drawSplashWordmark(
    frame: Float,
    palette: SplashThemePalette,
    exit: Float,
    stageOpacity: Float,
    cache: SplashVectorCache
) {
    SplashGlyphSpecs.forEachIndexed { index, spec ->
        val progress = splashInterpolate(
            frame,
            floatArrayOf(spec.startFrame, spec.startFrame + 29f),
            floatArrayOf(0f, 1f),
            SplashEase
        )
        val alpha = (min(1f, progress * 2.3f) * stageOpacity).coerceIn(0f, 1f)
        if (alpha <= 0.001f) return@forEachIndexed

        val arrival = splashInterpolate(
            frame,
            floatArrayOf(spec.startFrame, spec.startFrame + 21f),
            floatArrayOf(0f, 1f),
            SplashEase
        )
        val settle = splashPulse(frame, SplashBeats.DOCK + 2f + index * 3f, 24f) *
            if (index == 0) 5f else -7f
        val offsetX = (1f - progress) * if (index == 0) 24f else -11f
        val offsetY = (1f - progress) * spec.offsetY + settle

        val slotTop = 185f * (1f - arrival)
        val slotHeight = 30f + 190f * arrival

        clipRect(
            left = spec.x - 4f,
            top = slotTop,
            right = spec.x - 4f + 123f,
            bottom = slotTop + slotHeight
        ) {
            withTransform({
                translate(spec.x + offsetX, WORDMARK_Y + offsetY)
                rotate((1f - progress) * spec.tiltDeg, pivot = Offset(55f, 95f))
            }) {
                drawPath(
                    path = cache.glyphPaths[index],
                    color = palette.mark.copy(alpha = alpha)
                )
            }
        }
    }

    val lockPulse = splashPulse(frame, SplashBeats.DOCK, 34f)
    val lockAlpha = (lockPulse * (1f - exit) * 0.58f * stageOpacity).coerceIn(0f, 1f)
    if (lockAlpha > 0.001f) {
        val lockRadius = 64f + lockPulse * 23f
        val d = lockRadius * 2f
        val stroke = Stroke(width = 1.45f, cap = StrokeCap.Round)
        val lockColor = palette.line.copy(alpha = lockAlpha)
        withTransform({ translate(EMBLEM_HOME_X, EMBLEM_HOME_Y) }) {
            drawArc(
                color = lockColor,
                startAngle = 193f,
                sweepAngle = 146f,
                useCenter = false,
                topLeft = Offset(-lockRadius, -lockRadius),
                size = Size(d, d),
                style = stroke
            )
            drawArc(
                color = lockColor,
                startAngle = 13f,
                sweepAngle = 146f,
                useCenter = false,
                topLeft = Offset(-lockRadius, -lockRadius),
                size = Size(d, d),
                style = stroke
            )
        }
    }
}

private fun splashPulse(frame: Float, onset: Float, duration: Float): Float =
    splashInterpolate(
        value = frame,
        inputRange = floatArrayOf(onset, onset + 5f, onset + duration),
        outputRange = floatArrayOf(0f, 1f, 0f)
    )

private fun splashInterpolate(
    value: Float,
    inputRange: FloatArray,
    outputRange: FloatArray,
    easing: Easing? = null
): Float {
    if (value <= inputRange.first()) return outputRange.first()
    if (value >= inputRange.last()) return outputRange.last()
    var seg = 0
    while (seg < inputRange.size - 2 && value > inputRange[seg + 1]) {
        seg++
    }
    val inMin = inputRange[seg]
    val inMax = inputRange[seg + 1]
    val rawT = if (inMax == inMin) 1f else ((value - inMin) / (inMax - inMin)).coerceIn(0f, 1f)
    val t = easing?.transform(rawT) ?: rawT
    return outputRange[seg] + (outputRange[seg + 1] - outputRange[seg]) * t
}

private fun polarOffset(radius: Float, angleDeg: Float): Offset {
    val rad = angleDeg * PI / 180.0
    return Offset((radius * cos(rad)).toFloat(), (radius * sin(rad)).toFloat())
}

private fun buildGrooveBandPath(inner: Float, outer: Float, fromDeg: Float, toDeg: Float): Path {
    val p = AndroidPath()
    val outerRect = RectF(-outer, -outer, outer, outer)
    val innerRect = RectF(-inner, -inner, inner, inner)
    p.arcTo(outerRect, fromDeg, toDeg - fromDeg, true)
    p.arcTo(innerRect, toDeg, fromDeg - toDeg, false)
    p.close()
    return p.asComposePath()
}

private fun createSplashAudioPlayer(context: Context): MediaPlayer? = runCatching {
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val isMuted = audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0
    val volume = if (isMuted) 0f else 1.0f
    val afd = context.resources.openRawResourceFd(R.raw.yonsound_splash_sfx) ?: return@runCatching null
    MediaPlayer().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        afd.close()
        setVolume(volume, volume)
        prepare()
        runCatching {
            playbackParams = playbackParams.setSpeed(SPLASH_SPEED_MULTIPLIER).setPitch(1.0f)
        }
    }
}.getOrNull()
