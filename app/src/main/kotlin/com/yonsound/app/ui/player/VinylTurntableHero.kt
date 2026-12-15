package com.yonsound.app.ui.player

import com.yonsound.app.R
import com.yonsound.app.ui.components.TrackArtwork
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.ProvideClampedFontScale
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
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

// Turntable positions and dimensions are measured in record diameters, matching
// turntable_plinth_light.webp & turntable_plinth_dark.webp (1080x930 = 1.44 x 1.24).
internal const val TurntableWidth = 1.44f
internal const val TurntableHeight = 1.24f
internal const val DiscCenterX = 0.59f
internal const val DiscCenterY = 0.66f
internal const val PivotX = 1.17f
internal const val PivotY = 0.22f
internal const val ArmLength = 0.66f
internal const val ParkedAngle = -5f

// Intersect the stylus arc around the hinge with the current groove radius.
internal fun vinylTonearmAngle(progress: Float): Float {
    val dx = (PivotX - DiscCenterX).toDouble()
    val dy = (DiscCenterY - PivotY).toDouble()
    val distance = hypot(dx, dy)
    val grooveRadius = 0.475 - (0.475 - 0.258) * progress.coerceIn(0f, 1f)
    val arm = ArmLength.toDouble()
    val angleFromCenter = acos((distance * distance + arm * arm - grooveRadius * grooveRadius) / (2 * distance * arm))
    return Math.toDegrees(atan2(dx, dy) - angleFromCenter).toFloat()
}

@Composable
internal fun VinylTurntableHero(
    track: TrackItem,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isDark: Boolean,
    isScrubbing: Boolean,
    ambientProgress: Float,
    playbackSpeed: Float,
    progress: Float,
    modifier: Modifier,
    onVinylOrArmTap: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit
) {
    val animate = remember { areSystemAnimatorsEnabled() }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestIsBuffering by rememberUpdatedState(isBuffering)
    val latestSpeed by rememberUpdatedState(playbackSpeed.coerceIn(0.5f, 2.0f))

    // 1. REAL MOTOR INERTIA PHYSICS & 2-STAGE MECHANICAL TONEARM SYNC
    // armCueState: 0 = PARKED on cradle, 1 = ON_GROOVE tracking vinyl, -1 = CUEING_TO_GROOVE, -2 = PARKING
    val armAngleAnim = remember { Animatable(if (isPlaying) vinylTonearmAngle(progress) else ParkedAngle) }
    val armLiftAnim = remember { Animatable(if (isPlaying) 0f else 0.18f) }
    var armCueState by remember { mutableIntStateOf(if (isPlaying) 1 else 0) }
    var syncedTrackId by remember { mutableStateOf(track.id) }
    val latestProgress by rememberUpdatedState(progress)
    val latestCueState by rememberUpdatedState(armCueState)
    val latestArmLift by rememberUpdatedState(armLiftAnim.value)

    var recordRotation by remember { mutableFloatStateOf(0f) }
    var angularVelocity by remember { mutableFloatStateOf(0f) }
    val motorActive = isPlaying || isBuffering || angularVelocity > 0.35f

    LaunchedEffect(motorActive, animate) {
        if (!animate) {
            angularVelocity = 0f
            return@LaunchedEffect
        }
        if (!motorActive) return@LaunchedEffect
        var lastFrame = 0L
        while (true) {
            val shouldStop = withFrameNanos { frame ->
                if (lastFrame != 0L) {
                    val dt = ((frame - lastFrame) / 1_000_000_000f).coerceAtMost(0.05f)
                    // A 33⅓ RPM LP rotates 200 deg/sec scaled by playbackSpeed.
                    // Motor spools up smoothly as the stylus approaches touchdown and locks at 100% on contact!
                    val targetVel = when {
                        latestIsPlaying && (latestCueState == 1 || latestArmLift < 0.25f) -> 200f * latestSpeed
                        latestIsPlaying -> 125f * latestSpeed
                        latestIsBuffering -> 36f
                        else -> 0f
                    }
                    // Snappy direct-drive spin-up torque (~0.17s tau) & weighty platter coast-down (~0.34s tau)
                    val tau = if (targetVel > angularVelocity) 0.17f else 0.34f
                    val alpha = 1f - exp(-dt / tau)
                    angularVelocity += (targetVel - angularVelocity) * alpha
                    if (!latestIsPlaying && !latestIsBuffering && angularVelocity < 0.35f) {
                        angularVelocity = 0f
                    }
                    recordRotation = (recordRotation + angularVelocity * dt) % 360f
                }
                lastFrame = frame
                !latestIsPlaying && !latestIsBuffering && angularVelocity <= 0.35f
            }
            if (shouldStop) break
        }
    }

    // 2. DIRECT STUDIO SPOTLIGHT DIMMER PHYSICS
    // Warms up softly during tonearm cueing, blooms crisp on stylus touchdown, dims to deep matte black on Pause.
    val targetSpotlight = when {
        isPlaying && armCueState == 1 && ambientProgress > 0.5f -> 0.48f
        isPlaying && armCueState == 1 -> 1f
        isPlaying -> 0.42f
        isBuffering -> 0.30f
        else -> 0f
    }
    val spotlightIntensity by animateFloatAsState(
        targetValue = targetSpotlight,
        animationSpec = if (!animate) {
            tween(0)
        } else {
            tween(
                durationMillis = when {
                    targetSpotlight >= 0.9f -> 380
                    targetSpotlight > 0.2f -> 260
                    else -> 580
                },
                easing = YonsoundMotion.EmphasizedDecelerate
            )
        },
        label = "vinyl_spotlight_intensity"
    )
    val bufferPulse = if (isBuffering && !isPlaying && animate) {
        val inf = rememberInfiniteTransition(label = "turntable_buf_pulse")
        inf.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(780, easing = FastOutSlowInEasing), AnimRepeatMode.Reverse),
            label = "buf_led"
        ).value
    } else 1f
    val activeLight = (spotlightIntensity * bufferPulse).coerceIn(0f, 1f)
    // Warm-to-crisp dimmer tint factor: warm tungsten while warming up (~0.35), crisp studio ice-white at full power (1.0)
    val lampWarmth = (1f - ((activeLight - 0.15f) / 0.85f).coerceIn(0f, 1f)) * activeLight

    // 3. 2-STAGE MECHANICAL TONEARM CUEING (~300ms responsive weighty curve synced with touchdown!)
    LaunchedEffect(isPlaying, track.id, animate) {
        val targetAngle = if (isPlaying) vinylTonearmAngle(latestProgress) else ParkedAngle
        if (!animate) {
            armAngleAnim.snapTo(targetAngle)
            armLiftAnim.snapTo(if (isPlaying) 0f else 0.18f)
            syncedTrackId = track.id
            armCueState = if (isPlaying) 1 else 0
            return@LaunchedEffect
        }

        val trackChanged = track.id != syncedTrackId
        val wasOnGroove = armCueState == 1

        if (isPlaying) {
            if (!wasOnGroove || trackChanged) {
                armCueState = -1
                val destination = if (wasOnGroove && trackChanged) {
                    vinylTonearmAngle(latestProgress.coerceAtMost(0.08f))
                } else {
                    vinylTonearmAngle(latestProgress)
                }
                // Stage 1: Crisp lift off cradle / previous groove (~65ms)
                if (armLiftAnim.value < 0.72f) {
                    armLiftAnim.animateTo(0.82f, tween(65, easing = YonsoundMotion.EmphasizedDecelerate))
                }
                // Stage 2: Responsive weighted spring swing to target groove (~150ms)
                armAngleAnim.animateTo(
                    targetValue = destination,
                    animationSpec = spring(
                        dampingRatio = 0.84f,
                        stiffness = if (wasOnGroove && trackChanged) 440f else 390f,
                        visibilityThreshold = 0.22f
                    )
                )
                // Stage 3: Smooth stylus touchdown onto vinyl groove (~85ms)
                armLiftAnim.animateTo(0f, tween(85, easing = YonsoundMotion.EmphasizedDecelerate))
                syncedTrackId = track.id
                armCueState = 1
            } else {
                syncedTrackId = track.id
            }
        } else {
            val alreadyParked = armCueState == 0 &&
                kotlin.math.abs(armAngleAnim.value - ParkedAngle) < 0.4f &&
                kotlin.math.abs(armLiftAnim.value - 0.18f) < 0.04f
            if (!alreadyParked) {
                armCueState = -2
                if (armLiftAnim.value < 0.80f) {
                    armLiftAnim.animateTo(0.92f, tween(90, easing = YonsoundMotion.EmphasizedDecelerate))
                }
                armAngleAnim.animateTo(
                    targetValue = ParkedAngle,
                    animationSpec = spring(
                        dampingRatio = 0.86f,
                        stiffness = 240f,
                        visibilityThreshold = 0.25f
                    )
                )
                armLiftAnim.animateTo(0.18f, tween(120, easing = YonsoundMotion.EmphasizedDecelerate))
            }
            syncedTrackId = track.id
            armCueState = 0
        }
    }

    // Track continuous groove progress & responsive scrubbing ONLY when arm is settled on groove!
    // Synchronously yields whenever Play/Pause/Track-change cueing is pending or in progress.
    LaunchedEffect(progress, isScrubbing, isPlaying, armCueState, syncedTrackId, track.id, animate) {
        if (!isPlaying || armCueState != 1 || track.id != syncedTrackId) return@LaunchedEffect
        val targetAngle = vinylTonearmAngle(progress)
        if (!animate) {
            armAngleAnim.snapTo(targetAngle)
            armLiftAnim.snapTo(0f)
            return@LaunchedEffect
        }
        if (isScrubbing) {
            if (armLiftAnim.targetValue < 0.55f) {
                armLiftAnim.animateTo(0.65f, tween(85))
            }
            armAngleAnim.animateTo(targetAngle, tween(70, easing = FastOutSlowInEasing))
        } else {
            if (armLiftAnim.value > 0.03f) {
                armLiftAnim.animateTo(0f, tween(145, easing = YonsoundMotion.EmphasizedDecelerate))
            }
            if (kotlin.math.abs(armAngleAnim.value - targetAngle) > 0.08f) {
                armAngleAnim.animateTo(targetAngle, tween(150, easing = FastOutSlowInEasing))
            }
        }
    }

    val armAngle = armAngleAnim.value
    val armLift = armLiftAnim.value

    // Horizontal swipe on platter for quick Next/Prev with spring follow-through
    val swipeDragX = remember { Animatable(0f) }
    val swipeScope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Fit the full turntable plinth cleanly inside available viewport
        val disc = minOf(maxWidth / TurntableWidth, maxHeight / TurntableHeight)
        if (disc <= 0.dp) return@BoxWithConstraints
        val bearingCenter = 0.198f
        val spriteHeight = disc * (ArmLength / (0.997f - bearingCenter))
        val spriteWidth = spriteHeight * (144f / 640f)
        val turntableW = disc * TurntableWidth
        val turntableH = disc * TurntableHeight

        Box(
            modifier = Modifier
                .size(width = turntableW, height = turntableH)
                .graphicsLayer {
                    translationX = swipeDragX.value * 0.35f
                }
                .pointerInput(track.id) {
                    var totalDx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDx = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            totalDx += dragAmount
                            val damped = totalDx.coerceIn(-120f, 120f)
                            swipeScope.launch { swipeDragX.snapTo(damped) }
                        },
                        onDragEnd = {
                            when {
                                totalDx < -78f -> onSwipeNext()
                                totalDx > 78f -> onSwipePrevious()
                            }
                            totalDx = 0f
                            swipeScope.launch {
                                swipeDragX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                            }
                        },
                        onDragCancel = {
                            totalDx = 0f
                            swipeScope.launch {
                                swipeDragX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                            }
                        }
                    )
                }
        ) {
            // LAYER 0: HI-FI TURNTABLE PLINTH DECK (fills empty space cleanly in Light & Dark Blue Mist)
            Crossfade(
                targetState = isDark,
                animationSpec = tween(280),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - ambientProgress },
                label = "plinth_theme_xfade"
            ) { darkPlinth ->
                Image(
                    painter = painterResource(
                        if (darkPlinth) R.drawable.turntable_plinth_dark else R.drawable.turntable_plinth_light
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Subtle overhead spotlight spill across top-left of turntable plinth (ON when Playing, OFF when Paused!)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = activeLight * (1f - ambientProgress) }
                    .drawWithCache {
                        val spillBrush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFD8EEFF).copy(alpha = if (isDark) 0.16f else 0.24f),
                                Color(0xFF9AC5E2).copy(alpha = if (isDark) 0.06f else 0.08f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.26f, size.height * 0.22f),
                            radius = size.maxDimension * 0.78f
                        )
                        onDrawBehind {
                            drawRoundRect(
                                brush = spillBrush,
                                topLeft = Offset(size.width * 0.02f, size.height * 0.02f),
                                size = Size(size.width * 0.96f, size.height * 0.96f),
                                cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx())
                            )
                        }
                    }
            )

            // Machined Power / Motor Status LED on lower-right deck (glows when Playing, dims OFF when Paused!)
            val ledSize = (disc * 0.032f).coerceIn(6.dp, 10.dp)
            Box(
                modifier = Modifier
                    .absoluteOffset(
                        x = turntableW * 0.840f - ledSize / 2f,
                        y = turntableH * 0.858f - ledSize / 2f
                    )
                    .size(ledSize * 2.4f)
                    .graphicsLayer { alpha = 1f - ambientProgress },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = center
                    val rCore = size.minDimension * 0.20f
                    if (activeLight > 0.02f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF8CD3FF).copy(alpha = 0.65f * activeLight),
                                    Color(0xFF5FA8D6).copy(alpha = 0.22f * activeLight),
                                    Color.Transparent
                                ),
                                center = c,
                                radius = size.minDimension * 0.5f
                            ),
                            radius = size.minDimension * 0.5f,
                            center = c
                        )
                    }
                    // LED housing bezel
                    drawCircle(
                        color = if (isDark) Color(0xFF0A121A) else Color(0xFF9FB4C4),
                        radius = rCore * 1.38f,
                        center = c
                    )
                    // LED core: off slate-charcoal -> glowing ice-cyan when playing
                    val coreColor = lerp(
                        if (isDark) Color(0xFF283949) else Color(0xFF7B90A0),
                        if (isDark) Color(0xFFA9E1FF) else Color(0xFF2E95D3),
                        activeLight
                    )
                    drawCircle(color = coreColor, radius = rCore, center = c)
                }
            }

            // EASTER EGG: INTERACTIVE TURNTABLE BOARD VOLUME FADER (Controls real STREAM_MUSIC volume!)
            TurntableVolumeFader(
                turntableW = turntableW,
                turntableH = turntableH,
                isDark = isDark,
                activeLight = activeLight,
                ambientProgress = ambientProgress
            )

            // LAYER 1: FULL-BLACK MICRO-GROOVED VINYL PLATTER + DIRECT SPOTLIGHT PHYSICS
            val platterInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .absoluteOffset(x = disc * (DiscCenterX - 0.5f), y = disc * (DiscCenterY - 0.5f))
                    .size(disc)
                    .pressBounceScale(platterInteraction, pressedScale = 0.976f)
                    .shadow(
                        elevation = if (isPlaying) 18.dp else 10.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.62f),
                        spotColor = Color.Black.copy(alpha = 0.62f)
                    )
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = platterInteraction,
                        indication = null,
                        onClick = onVinylOrArmTap,
                        role = Role.Button,
                        onClickLabel = "Putar atau jeda"
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Pure pitch-black micro-grooved LP vinyl rotating with real motor inertia
                Image(
                    painterResource(R.drawable.vinyl_record),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = recordRotation },
                    contentScale = ContentScale.FillBounds
                )

                // LAYER 1A: Physical LP Track-Gap Gloss Rings & Groove-Depth Contrast Bands
                // Subtle real-world variation between matte modulated song grooves and glossier track gaps / lead-out wax.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val outerRadius = size.minDimension / 2f
                            val trackGapRadii = floatArrayOf(0.515f, 0.620f, 0.732f, 0.848f, 0.942f)
                            val trackBandRadii = floatArrayOf(0.568f, 0.676f, 0.790f, 0.896f)
                            val gapStroke = Stroke(width = outerRadius * 0.022f)
                            val bandStroke = Stroke(width = outerRadius * 0.072f)
                            val hairlineStroke = Stroke(width = 0.55.dp.toPx())
                            onDrawBehind {
                                // Subtle tonal depth across recorded music bands
                                for (i in trackBandRadii.indices) {
                                    val r = outerRadius * trackBandRadii[i]
                                    drawCircle(
                                        color = if (i % 2 == 0) Color.White.copy(alpha = 0.018f + 0.028f * activeLight)
                                        else Color.Black.copy(alpha = 0.14f),
                                        radius = r,
                                        style = bandStroke
                                    )
                                }
                                // Darker mirror-gloss track separator gaps & lead-out dead wax
                                for (rFrac in trackGapRadii) {
                                    val r = outerRadius * rFrac
                                    drawCircle(
                                        color = Color.Black.copy(alpha = 0.30f),
                                        radius = r,
                                        style = gapStroke
                                    )
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.025f + 0.045f * activeLight),
                                        radius = r + outerRadius * 0.011f,
                                        style = hairlineStroke
                                    )
                                }
                            }
                        }
                )

                // LAYER 1B: Rotating Micro-Groove Glints + Delicate Warm/Cool Diffraction Shimmer
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = recordRotation
                            alpha = (activeLight * 0.92f).coerceIn(0f, 1f)
                        }
                        .drawWithCache {
                            val outerRadius = size.minDimension / 2f
                            val arcRadii = floatArrayOf(0.542f, 0.588f, 0.652f, 0.708f, 0.772f, 0.824f, 0.884f, 0.928f)
                            val startAngles = floatArrayOf(24f, 114f, 198f, 44f, 154f, 256f, 312f, 78f)
                            val sweepAngles = floatArrayOf(52f, 44f, 58f, 38f, 54f, 46f, 36f, 42f)
                            val strokePrimary = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round)
                            val strokeFine = Stroke(width = 0.6.dp.toPx(), cap = StrokeCap.Round)
                            onDrawBehind {
                                for (i in arcRadii.indices) {
                                    val r = outerRadius * arcRadii[i]
                                    val topLeft = Offset(center.x - r, center.y - r)
                                    val arcSize = Size(r * 2f, r * 2f)
                                    // Crisp micro-groove glint
                                    drawArc(
                                        color = if (i % 3 == 0) Color(0xFFFFF1DC).copy(alpha = 0.11f)
                                        else Color.White.copy(alpha = if (i % 2 == 0) 0.13f else 0.08f),
                                        startAngle = startAngles[i],
                                        sweepAngle = sweepAngles[i],
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = if (i % 2 == 0) strokePrimary else strokeFine
                                    )
                                    // Subtle cool-ice optical diffraction counterpoint on opposite groove arc
                                    drawArc(
                                        color = Color(0xFFAAD7F5).copy(alpha = 0.095f),
                                        startAngle = (startAngles[i] + 180f) % 360f,
                                        sweepAngle = sweepAngles[i] * 0.72f,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = strokeFine
                                    )
                                }
                            }
                        }
                )

                // LAYER 1C: Physically Layered Anisotropic Bowtie Specular + Directional Lamp Falloff
                // Combines a broad diffuse brushed halo, tight cylindrical micro-groove specular peaks (brighter toward
                // the ~10:30 studio lamp, softer on the opposite side), subtle optical diffraction fringes, and warm-dimmer bloom!
                val shimmerPhase = sin(Math.toRadians((recordRotation * 2.0))).toFloat()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val outerRadius = size.minDimension / 2f
                            val cacheCenter = Offset(size.width / 2f, size.height / 2f)
                            val innerRadius = outerRadius * 0.482f
                            val grooveBandWidth = outerRadius - innerRadius
                            val grooveMidRadius = innerRadius + grooveBandWidth * 0.5f

                            // 1) Wide soft diffuse anisotropic sheen (non-linear shoulder falloff)
                            val diffuseHaloBrush = Brush.sweepGradient(
                                0.000f to Color.Transparent,
                                0.035f to Color(0xFF9AC4E2).copy(alpha = 0.04f),
                                0.085f to Color(0xFFD5E9F8).copy(alpha = 0.15f),
                                0.125f to Color.White.copy(alpha = 0.20f),
                                0.165f to Color(0xFFCDE2F2).copy(alpha = 0.13f),
                                0.220f to Color(0xFF8CB6D4).copy(alpha = 0.03f),
                                0.265f to Color.Transparent,
                                0.500f to Color.Transparent,
                                0.545f to Color(0xFF8CB6D4).copy(alpha = 0.03f),
                                0.595f to Color(0xFFC5DFF2).copy(alpha = 0.11f),
                                0.625f to Color(0xFFE6F3FC).copy(alpha = 0.15f),
                                0.660f to Color(0xFFBBD7EC).copy(alpha = 0.09f),
                                0.720f to Color.Transparent,
                                1.000f to Color.Transparent,
                                center = cacheCenter
                            )

                            // 2) Sharp primary cylindrical specular peak + ultra-subtle optical diffraction edge tint
                            val primarySpecularBrush = Brush.sweepGradient(
                                0.000f to Color.Transparent,
                                0.096f to Color.Transparent,
                                0.110f to Color(0xFFA7D6F5).copy(alpha = 0.18f), // cool leading diffraction edge
                                0.121f to Color.White.copy(alpha = 0.42f),
                                0.126f to Color(0xFFF6FBFF).copy(alpha = 0.52f), // crisp narrow cylindrical peak (lamp side)
                                0.131f to Color.White.copy(alpha = 0.36f),
                                0.143f to Color(0xFFF7E5CE).copy(alpha = 0.14f), // warm trailing diffraction edge
                                0.160f to Color.Transparent,
                                0.598f to Color.Transparent,
                                0.612f to Color(0xFFA7D6F5).copy(alpha = 0.12f),
                                0.623f to Color.White.copy(alpha = 0.28f),
                                0.627f to Color(0xFFE6F4FF).copy(alpha = 0.34f), // softer opposite lobe (lamp falloff)
                                0.633f to Color.White.copy(alpha = 0.22f),
                                0.646f to Color(0xFFF5E3CC).copy(alpha = 0.08f),
                                0.665f to Color.Transparent,
                                1.000f to Color.Transparent,
                                center = cacheCenter
                            )

                            // 3) Directional studio lamp hotspot (10:30 o'clock) + opposite-side deep shadow crescent
                            val directionalLampBrush = Brush.radialGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f),
                                    Color(0xFFC5E3F8).copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.25f, size.height * 0.22f),
                                radius = outerRadius * 1.05f
                            )
                            val warmDimmerBrush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFFFDFB8).copy(alpha = 0.24f),
                                    Color(0xFFEAC297).copy(alpha = 0.09f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.28f, size.height * 0.25f),
                                radius = outerRadius * 0.95f
                            )
                            val oppositeShadowBrush = Brush.radialGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.34f),
                                    Color.Black.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.80f, size.height * 0.82f),
                                radius = outerRadius * 0.92f
                            )
                            val grooveStroke = Stroke(width = grooveBandWidth * 0.96f)
                            val sharpStroke = Stroke(width = grooveBandWidth * 0.90f)
                            onDrawBehind {
                                // Subtle ambient sheen even when paused so vinyl remains dimensional matte black
                                val ambientHaloAlpha = 0.12f + 0.88f * activeLight
                                rotate(degrees = -39f + shimmerPhase * 1.4f, pivot = center) {
                                    drawCircle(
                                        brush = diffuseHaloBrush,
                                        radius = grooveMidRadius,
                                        alpha = ambientHaloAlpha,
                                        style = grooveStroke
                                    )
                                    if (activeLight > 0.02f) {
                                        drawCircle(
                                            brush = primarySpecularBrush,
                                            radius = grooveMidRadius,
                                            alpha = activeLight,
                                            style = sharpStroke
                                        )
                                    }
                                }
                                if (activeLight > 0.02f) {
                                    drawCircle(
                                        brush = directionalLampBrush,
                                        radius = outerRadius - 1.dp.toPx(),
                                        alpha = activeLight
                                    )
                                }
                                if (lampWarmth > 0.01f) {
                                    drawCircle(
                                        brush = warmDimmerBrush,
                                        radius = outerRadius - 1.dp.toPx(),
                                        alpha = lampWarmth
                                    )
                                }
                                // Directional shadow falloff on far side from lamp
                                drawCircle(
                                    brush = oppositeShadowBrush,
                                    radius = outerRadius - 0.5.dp.toPx(),
                                    alpha = 0.55f + 0.45f * activeLight
                                )
                            }
                        }
                )

                // Stationary physical beveled outer rim catchlight (directional top-left highlight -> deep lower-right edge)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val outerRadius = size.minDimension / 2f
                            val rimBrush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f + 0.28f * activeLight),
                                    Color(0xFFCDE6F8).copy(alpha = 0.08f + 0.10f * activeLight),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.52f)
                                ),
                                start = Offset(size.width * 0.12f, size.height * 0.10f),
                                end = Offset(size.width * 0.88f, size.height * 0.90f)
                            )
                            val rimStroke = Stroke(width = 1.45.dp.toPx())
                            onDrawBehind {
                                drawCircle(
                                    brush = rimBrush,
                                    radius = outerRadius - 0.75.dp.toPx(),
                                    style = rimStroke
                                )
                            }
                        }
                )

                // Rotating Center Album Label — powered by Smart Auto-Crop & Center Square Engine + Crossfade!
                Box(
                    modifier = Modifier.size(disc * 0.47f),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = track.id to track.thumbnailUrl,
                        animationSpec = tween(320, easing = YonsoundMotion.EmphasizedDecelerate),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = recordRotation
                                shape = CircleShape
                                clip = true
                            },
                        label = "vinyl_label_xfade"
                    ) { (_, artworkUrl) ->
                        TrackArtwork(
                            url = artworkUrl,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 0.dp,
                            smartCenterSquare = true
                        )
                    }
                    // Subtle matte paper label shading + soft spotlight gloss that dims when paused
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.06f + 0.14f * activeLight),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.12f * (1f - activeLight * 0.5f))
                                    )
                                )
                            )
                            .border(
                                width = 1.15.dp,
                                color = Color.White.copy(alpha = 0.16f + 0.18f * activeLight),
                                shape = CircleShape
                            )
                    )
                }
            }

            // LAYER 2: TONEARM PIVOT MOUNT
            val mountSize = disc * 0.193f
            Box(
                Modifier
                    .absoluteOffset(x = disc * PivotX - mountSize / 2f, y = disc * PivotY - mountSize / 2f)
                    .size(mountSize)
                    .shadow(5.dp, CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF34414D), Color(0xFF141B22))
                        ),
                        CircleShape
                    )
                    .border(
                        1.1.dp,
                        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.48f), Color(0xFF45515C))),
                        CircleShape
                    )
            )

            // LAYER 3: PRECISION U-NOTCH TONEARM REST CRADLE
            // Positioned right above the silver headshell collar (y_frac=0.845) verified pixel-by-pixel!
            val restBaseSize = disc * 0.082f
            val parkRad = Math.toRadians(ParkedAngle.toDouble())
            val restArmDistance = ((0.845f - bearingCenter) / (0.997f - bearingCenter)) * ArmLength
            val shaftCenterOffsetNorm = (72.5f / 144f - 0.5f) * (ArmLength / (0.997f - bearingCenter)) * (144f / 640f)
            val cosPark = cos(parkRad).toFloat()
            val sinPark = sin(parkRad).toFloat()
            val restCenterX = PivotX + shaftCenterOffsetNorm * cosPark - restArmDistance * sinPark
            val restCenterY = PivotY + shaftCenterOffsetNorm * sinPark + restArmDistance * cosPark

            Box(
                modifier = Modifier
                    .absoluteOffset(
                        x = disc * restCenterX - restBaseSize / 2f,
                        y = disc * restCenterY - restBaseSize / 2f
                    )
                    .size(restBaseSize)
                    .graphicsLayer { rotationZ = ParkedAngle }
                    .drawWithCache {
                        val rBase = size.minDimension * 0.44f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val baseBrush = Brush.radialGradient(
                            colors = listOf(Color(0xFF4B5B69), Color(0xFF1A232C)),
                            center = Offset(c.x - rBase * 0.25f, c.y - rBase * 0.25f),
                            radius = rBase * 1.35f
                        )
                        val jawBrush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF7D90A0), Color(0xFF2D3944))
                        )
                        val rimStroke = Stroke(width = 1.dp.toPx())
                        onDrawBehind {
                            // Pedestal drop shadow
                            drawCircle(
                                color = Color.Black.copy(alpha = 0.34f),
                                radius = rBase * 1.05f,
                                center = Offset(c.x + 1.5.dp.toPx(), c.y + 2.dp.toPx())
                            )
                            // Circular metallic pedestal
                            drawCircle(brush = baseBrush, radius = rBase, center = c)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.28f),
                                radius = rBase,
                                center = c,
                                style = rimStroke
                            )
                            // Left & right U-notch cradle jaws hugging the parked silver arm tube symmetrically
                            val jawW = size.width * 0.16f
                            val jawH = size.height * 0.42f
                            val tubeGap = size.width * 0.20f
                            val jawTop = c.y - jawH / 2f
                            // Dark rubber channel in the exact center where tube rests
                            drawRoundRect(
                                color = Color(0xFF0E141A),
                                topLeft = Offset(c.x - tubeGap / 2f, jawTop + 1.dp.toPx()),
                                size = Size(tubeGap, jawH - 2.dp.toPx()),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            )
                            // Left jaw
                            drawRoundRect(
                                brush = jawBrush,
                                topLeft = Offset(c.x - tubeGap / 2f - jawW, jawTop),
                                size = Size(jawW, jawH),
                                cornerRadius = CornerRadius(jawW / 2f, jawW / 2f)
                            )
                            // Right jaw
                            drawRoundRect(
                                brush = jawBrush,
                                topLeft = Offset(c.x + tubeGap / 2f, jawTop),
                                size = Size(jawW, jawH),
                                cornerRadius = CornerRadius(jawW / 2f, jawW / 2f)
                            )
                        }
                    }
            )

            // LAYER 4A: DYNAMIC 3D DROP SHADOW BENEATH TONEARM (shifts further & softer when lifted!)
            val shadowOffsetX = (3f + 7.5f * armLift).dp
            val shadowOffsetY = (4f + 9.5f * armLift).dp
            val shadowAlpha = (0.36f - 0.15f * armLift).coerceIn(0.12f, 0.42f)
            Image(
                painterResource(R.drawable.vinyl_tonearm),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.Black),
                modifier = Modifier
                    .absoluteOffset(
                        x = disc * PivotX - spriteWidth / 2f + shadowOffsetX,
                        y = disc * PivotY - spriteHeight * bearingCenter + shadowOffsetY
                    )
                    .size(width = spriteWidth, height = spriteHeight)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, bearingCenter)
                        rotationZ = armAngle
                        alpha = shadowAlpha * (1f - 0.6f * ambientProgress)
                        scaleX = 1f + 0.015f * armLift
                        scaleY = 1f + 0.015f * armLift
                    },
                contentScale = ContentScale.FillBounds
            )

            // LAYER 4B: TONEARM SPRITE (subtle elevation scale as stylus lifts off the vinyl!)
            Image(
                painterResource(R.drawable.vinyl_tonearm),
                contentDescription = null,
                modifier = Modifier
                    .absoluteOffset(x = disc * PivotX - spriteWidth / 2f, y = disc * PivotY - spriteHeight * bearingCenter)
                    .size(width = spriteWidth, height = spriteHeight)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, bearingCenter)
                        rotationZ = armAngle
                        scaleX = 1f + 0.024f * armLift
                        scaleY = 1f + 0.024f * armLift
                    }
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "Putar atau jeda",
                        onClick = onVinylOrArmTap
                    ),
                contentScale = ContentScale.FillBounds
            )
        }
    }
}

// Exact normalized coordinates of the recessed volume fader slot baked into turntable_plinth_*.webp
internal const val FaderXFrac = 0.922f
internal const val FaderYTopFrac = 0.615f
internal const val FaderYBotFrac = 0.865f

/**
 * Interactive turntable board Volume Fader (Easter Egg!).
 * Dragging up/down controls real Android STREAM_MUSIC volume with tactile haptic ticks,
 * illuminated Blue Mist level fill, and a floating glass percentage badge.
 * Also stays in live sync with physical hardware volume buttons!
 */
@Composable
internal fun TurntableVolumeFader(
    turntableW: androidx.compose.ui.unit.Dp,
    turntableH: androidx.compose.ui.unit.Dp,
    isDark: Boolean,
    activeLight: Float,
    ambientProgress: Float
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxVol = remember(audioManager) {
        (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
    }

    fun readCurrentFraction(): Float {
        val current = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
        return (current.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    var volumeFraction by remember { mutableFloatStateOf(readCurrentFraction()) }
    var lastAppliedStep by remember { mutableIntStateOf((volumeFraction * maxVol).roundToInt()) }
    var isDragging by remember { mutableStateOf(false) }
    var isReadoutLit by remember { mutableStateOf(false) }
    var readoutPulseTick by remember { mutableIntStateOf(0) }

    // Stay synced with physical volume rocker keys
    DisposableEffect(context, audioManager, maxVol) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (!isDragging && intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    val fresh = readCurrentFraction()
                    val freshStep = (fresh * maxVol).roundToInt()
                    if (freshStep != lastAppliedStep) {
                        volumeFraction = fresh
                        lastAppliedStep = freshStep
                        isReadoutLit = true
                        readoutPulseTick++
                    }
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Illuminate the embedded deck readout while adjusting, then smoothly dim back into the plinth
    LaunchedEffect(isDragging, readoutPulseTick) {
        if (isDragging) {
            isReadoutLit = true
        } else if (isReadoutLit) {
            delay(1_150L)
            isReadoutLit = false
        }
    }

    fun applyVolumeFraction(rawFrac: Float) {
        val clamped = rawFrac.coerceIn(0f, 1f)
        volumeFraction = clamped
        isReadoutLit = true
        readoutPulseTick++
        val step = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        if (step != lastAppliedStep) {
            lastAppliedStep = step
            runCatching {
                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
            }
            if (step == 0 || step == maxVol) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    val smoothVol by animateFloatAsState(
        targetValue = volumeFraction,
        animationSpec = if (isDragging) tween(0) else spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium),
        label = "turntable_fader_vol"
    )
    val knobGrabScale by animateFloatAsState(
        targetValue = if (isDragging) 1.14f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "turntable_fader_scale"
    )
    val litProgress by animateFloatAsState(
        targetValue = if (isReadoutLit) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isReadoutLit) 150 else 560,
            easing = YonsoundMotion.EmphasizedDecelerate
        ),
        label = "turntable_fader_readout_lit"
    )

    val slotTopDp = turntableH * FaderYTopFrac
    val slotHeightDp = turntableH * (FaderYBotFrac - FaderYTopFrac)
    val faderScale = (turntableW / 320.dp).coerceIn(0.72f, 1.0f)
    val hitWidth = (40.dp * faderScale).coerceAtLeast(30.dp)
    val hitPadV = (12.dp * faderScale).coerceAtLeast(8.dp)
    val faderAccent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDark

    // Embedded silk-screen / backlit deck percentage readout.
    // Scales proportionally and shifts cleanly into the clear upper-right deck bay on compact landscape
    // so it NEVER overlaps the tonearm, vinyl disc, or fader track.
    val isCompactDeck = turntableW < 252.dp || turntableH < 216.dp
    val readoutW = if (isCompactDeck) (turntableW * 0.135f).coerceIn(28.dp, 34.dp) else 36.dp
    val readoutH = if (isCompactDeck) (turntableH * 0.078f).coerceIn(15.dp, 17.dp) else 18.dp
    val readoutX = if (isCompactDeck) {
        (turntableW - readoutW - 5.dp).coerceAtLeast(turntableW * 0.855f)
    } else {
        (turntableW * FaderXFrac - readoutW / 2f)
            .coerceAtLeast(turntableW * 0.865f)
            .coerceAtMost(turntableW - readoutW - 4.dp)
    }
    val readoutY = if (isCompactDeck) {
        (turntableH * 0.045f).coerceIn(5.dp, 12.dp)
    } else {
        (turntableH * 0.546f - readoutH / 2f)
            .coerceAtLeast(4.dp)
            .coerceAtMost((slotTopDp - readoutH - 4.dp).coerceAtLeast(4.dp))
    }
    val dimTextColor = if (isDark) {
        Color(0xFF5D768C).copy(alpha = 0.42f)
    } else {
        Color(0xFF6B8498).copy(alpha = 0.46f)
    }
    val litTextColor = if (isDark) {
        Color(0xFFE0F3FF)
    } else {
        YonsoundBrandColors.SlateDeep
    }
    val readoutTextColor = lerp(dimTextColor, litTextColor, litProgress)

    Box(
        modifier = Modifier
            .absoluteOffset(x = readoutX, y = readoutY)
            .size(width = readoutW, height = readoutH)
            .graphicsLayer { alpha = 1f - ambientProgress },
        contentAlignment = Alignment.Center
    ) {
        // Subtle recessed deck window & backlit LED aura (zero floating card/shadow)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cr = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            // Barely-there etched groove on the board
            drawRoundRect(
                color = if (isDark) {
                    Color.Black.copy(alpha = 0.16f + 0.14f * litProgress)
                } else {
                    Color(0xFF47687C).copy(alpha = 0.05f + 0.06f * litProgress)
                },
                cornerRadius = cr
            )
            drawRoundRect(
                color = if (isDark) {
                    lerp(Color.White.copy(alpha = 0.05f), faderAccent.copy(alpha = 0.34f), litProgress)
                } else {
                    lerp(Color(0xFF47687C).copy(alpha = 0.10f), faderAccent.copy(alpha = 0.38f), litProgress)
                },
                cornerRadius = cr,
                style = Stroke(width = 0.75.dp.toPx())
            )
            // Soft backlit glow bleeding softly into the etched readout when active
            if (litProgress > 0.02f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            faderAccent.copy(alpha = (if (isDark) 0.34f else 0.22f) * litProgress),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.maxDimension * 0.78f
                    ),
                    radius = size.maxDimension * 0.78f,
                    center = center
                )
            }
        }
        ProvideClampedFontScale(1.0f) {
            Text(
                text = "${(smoothVol * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (isCompactDeck) 8.sp else 9.sp,
                    lineHeight = 10.sp,
                    letterSpacing = (-0.2).sp,
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = if (litProgress > 0.4f) FontWeight.Bold else FontWeight.SemiBold,
                color = readoutTextColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }

    Box(
        modifier = Modifier
            .absoluteOffset(
                x = turntableW * FaderXFrac - hitWidth / 2f,
                y = slotTopDp - hitPadV
            )
            .size(width = hitWidth, height = slotHeightDp + hitPadV * 2f)
            .graphicsLayer { alpha = 1f - ambientProgress }
            .semantics { contentDescription = "Volume ${(smoothVol * 100).roundToInt()} persen" }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val padPx = hitPadV.toPx()
                    val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                    val frac = 1f - ((offset.y - padPx) / usableH)
                    applyVolumeFraction(frac)
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val padPx = hitPadV.toPx()
                        val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                        applyVolumeFraction(1f - ((offset.y - padPx) / usableH))
                    },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val padPx = hitPadV.toPx()
                        val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
                        applyVolumeFraction(1f - ((change.position.y - padPx) / usableH))
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padPx = hitPadV.toPx()
            val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)
            val cx = size.width / 2f
            val knobY = padPx + usableH * (1f - smoothVol)
            val slotBotY = padPx + usableH

            // Glowing volume fill bar inside the recessed slot (bottom -> knob)
            if (smoothVol > 0.01f) {
                val fillW = 3.2.dp.toPx()
                drawRoundRect(
                    color = faderAccent.copy(alpha = if (isDragging) 0.92f else (0.52f + 0.32f * activeLight)),
                    topLeft = Offset(cx - fillW / 2f, knobY),
                    size = Size(fillW, (slotBotY - knobY).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(fillW / 2f, fillW / 2f)
                )
            }

            // Tactile machined brushed-metal fader knob
            val knobW = 16.dp.toPx() * faderScale * knobGrabScale
            val knobH = 10.dp.toPx() * faderScale * knobGrabScale
            // Soft shadow under knob
            drawRoundRect(
                color = Color.Black.copy(alpha = if (isDark) 0.48f else 0.24f),
                topLeft = Offset(cx - knobW / 2f + 1.dp.toPx(), knobY - knobH / 2f + 1.8.dp.toPx()),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            // Metallic knob cap gradient
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF607B93), Color(0xFF2E4357))
                    } else {
                        listOf(Color(0xFFFFFFFF), Color(0xFFD5E3EE))
                    },
                    startY = knobY - knobH / 2f,
                    endY = knobY + knobH / 2f
                ),
                topLeft = Offset(cx - knobW / 2f, knobY - knobH / 2f),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            // Crisp specular rim around knob
            drawRoundRect(
                color = if (isDragging) faderAccent else Color.White.copy(alpha = if (isDark) 0.36f else 0.85f),
                topLeft = Offset(cx - knobW / 2f, knobY - knobH / 2f),
                size = Size(knobW, knobH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = if (isDragging) 1.3.dp.toPx() else 0.85.dp.toPx())
            )
            // Center indicator grip line on knob
            drawLine(
                color = if (isDragging) faderAccent else (if (isDark) Color(0xFFD5EAF8) else Color(0xFF435D70)),
                start = Offset(cx - knobW * 0.30f, knobY),
                end = Offset(cx + knobW * 0.30f, knobY),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
internal fun ActionPillButton(
    label: String,
    accessibleLabel: String,
    showLabel: Boolean,
    tightHorizontalPadding: Boolean,
    selected: Boolean,
    @Suppress("UNUSED_PARAMETER") pillBg: Color,
    activeBg: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: @Composable (InteractionSource) -> Unit,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val palette = rememberGlassPalette()
    val bgColor by animateColorAsState(
        targetValue = if (selected) activeBg else palette.fillBase,
        animationSpec = tween(220),
        label = "action_pill_bg_$label"
    )
    val fgColor by animateColorAsState(
        targetValue = contentColor,
        animationSpec = tween(220),
        label = "action_pill_fg_$label"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) contentColor.copy(alpha = 0.36f) else palette.borderColor,
        animationSpec = tween(220),
        label = "action_pill_border_$label"
    )
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.9.dp,
            color = borderColor
        ),
        pressedScale = 0.93f,
        modifier = modifier
            .heightIn(min = 38.dp)
            .semantics {
                if (!showLabel) contentDescription = accessibleLabel
            }
    ) {
        if (showLabel) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (tightHorizontalPadding) 6.dp else 10.dp,
                    vertical = 9.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(
                    if (tightHorizontalPadding) 4.dp else 5.dp,
                    Alignment.CenterHorizontally
                )
            ) {
                icon(interactionSource)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Box(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                icon(interactionSource)
            }
        }
    }
}

