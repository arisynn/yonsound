package com.yonsound.app.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Dual-state icon pair holding both the outlined (`line`) and filled (`solid`) glyphs.
 */
internal data class DualStateIcon(
    val line: ImageVector,
    val solid: ImageVector
)

/**
 * Renders a [DualStateIcon] with a smooth alpha crossfade and micro-scale spring pulse
 * whenever [active] transitions between line and solid states.
 */
@Composable
internal fun AnimatedDualStateIcon(
    icon: DualStateIcon,
    active: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    val scale by animateFloatAsState(
        targetValue = if (active) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = 0.55f,
            stiffness = 450f
        ),
        label = "dualStateIconScale"
    )
    val solidAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "dualStateIconSolidAlpha"
    )
    val lineAlpha by animateFloatAsState(
        targetValue = if (active) 0f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "dualStateIconLineAlpha"
    )

    Box(
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true
    ) {
        if (!active || lineAlpha > 0.01f) {
            Icon(
                imageVector = icon.line,
                contentDescription = if (!active) contentDescription else null,
                modifier = Modifier.graphicsLayer { alpha = lineAlpha },
                tint = tint
            )
        }
        if (active || solidAlpha > 0.01f) {
            Icon(
                imageVector = icon.solid,
                contentDescription = if (active) contentDescription else null,
                modifier = Modifier.graphicsLayer { alpha = solidAlpha },
                tint = tint
            )
        }
    }
}

@Composable
internal fun PressableDualStateIcon(
    icon: DualStateIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    interactionSource: InteractionSource? = null,
    tint: Color = LocalContentColor.current
) {
    val isPressed = interactionSource?.collectIsPressedAsState()?.value == true
    AnimatedDualStateIcon(
        icon = icon,
        active = active || isPressed,
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}

/** YonSound v0.7.0 custom icon pack (65 icons x line & solid) on a shared 24 dp grid. */
internal object YonsoundIcons {
    // ===========================================================================
    // Line Variants (65)
    // ===========================================================================
    val HomeLine: ImageVector by lazy { svgIcon("HomeLine") {
        strokePath("M3.65 11.3 C3.65 9.95 4.28 8.68 5.36 7.86 L9.92 4.38 C11.15 3.44 12.85 3.44 14.08 4.38 L18.64 7.86 C19.72 8.68 20.35 9.95 20.35 11.3 V15.15 C20.35 18.08 17.98 20.4 15.05 20.4 H8.95 C6.02 20.4 3.65 18.08 3.65 15.15 V11.3 Z")
        strokePath("M9.6 15.8 H14.4")
    } }
    val LibraryLine: ImageVector by lazy { svgIcon("LibraryLine") {
        strokePath("M5.4 4.5 A1.9 1.9 0 0 1 7.3 6.4 V17.6 A1.9 1.9 0 0 1 5.4 19.5 A1.9 1.9 0 0 1 3.5 17.6 V6.4 A1.9 1.9 0 0 1 5.4 4.5 Z")
        strokePath("M11.1 4.5 A1.9 1.9 0 0 1 13 6.4 V17.6 A1.9 1.9 0 0 1 11.1 19.5 A1.9 1.9 0 0 1 9.2 17.6 V6.4 A1.9 1.9 0 0 1 11.1 4.5 Z")
        strokePath("M16.35 5.45 C17.32 5.2 18.32 5.78 18.58 6.75 L20.68 14.6 C20.94 15.57 20.36 16.57 19.39 16.83 L18.55 17.05 C17.58 17.31 16.58 16.73 16.32 15.76 L14.22 7.91 C13.96 6.94 14.54 5.94 15.51 5.68 L16.35 5.45 Z")
    } }
    val SearchLine: ImageVector by lazy { svgIcon("SearchLine") {
        strokePath("M4.05 10.8 A6.75 6.75 0 1 0 17.55 10.8 A6.75 6.75 0 1 0 4.05 10.8 Z")
        strokePath("M15.8 15.8 L19.95 19.95")
    } }
    val SettingsLine: ImageVector by lazy { svgIcon("SettingsLine") {
        strokePath("M10.25 4.25 C10.65 3.1 13.35 3.1 13.75 4.25 L14.2 5.5 C14.78 5.72 15.32 6.03 15.8 6.42 L17.1 6.18 C18.3 5.95 19.65 8.28 18.85 9.22 L18 10.22 C18.12 10.8 18.18 11.39 18.18 12 C18.18 12.61 18.12 13.2 18 13.78 L18.85 14.78 C19.65 15.72 18.3 18.05 17.1 17.82 L15.8 17.58 C15.32 17.97 14.78 18.28 14.2 18.5 L13.75 19.75 C13.35 20.9 10.65 20.9 10.25 19.75 L9.8 18.5 C9.22 18.28 8.68 17.97 8.2 17.58 L6.9 17.82 C5.7 18.05 4.35 15.72 5.15 14.78 L6 13.78 C5.88 13.2 5.82 12.61 5.82 12 C5.82 11.39 5.88 10.8 6 10.22 L5.15 9.22 C4.35 8.28 5.7 5.95 6.9 6.18 L8.2 6.42 C8.68 6.03 9.22 5.72 9.8 5.5 L10.25 4.25 Z")
        strokePath("M9.25 12 A2.75 2.75 0 1 0 14.75 12 A2.75 2.75 0 1 0 9.25 12 Z")
    } }
    val ExploreLine: ImageVector by lazy { svgIcon("ExploreLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M15.4 8.6 L13.75 13.15 C13.63 13.48 13.48 13.63 13.15 13.75 L8.6 15.4 L10.25 10.85 C10.37 10.52 10.52 10.37 10.85 10.25 L15.4 8.6 Z")
    } }
    val PlayLine: ImageVector by lazy { svgIcon("PlayLine") {
        strokePath("M6.4 6.55 C6.4 4.88 8.22 3.85 9.65 4.7 L18.45 9.95 C19.84 10.78 19.84 12.82 18.45 13.65 L9.65 18.9 C8.22 19.75 6.4 18.72 6.4 17.05 V6.55 Z")
    } }
    val PauseLine: ImageVector by lazy { svgIcon("PauseLine") {
        strokePath("M7.6 4.4 A2.2 2.2 0 0 1 9.8 6.6 V17.4 A2.2 2.2 0 0 1 7.6 19.6 A2.2 2.2 0 0 1 5.4 17.4 V6.6 A2.2 2.2 0 0 1 7.6 4.4 Z")
        strokePath("M16.4 4.4 A2.2 2.2 0 0 1 18.6 6.6 V17.4 A2.2 2.2 0 0 1 16.4 19.6 A2.2 2.2 0 0 1 14.2 17.4 V6.6 A2.2 2.2 0 0 1 16.4 4.4 Z")
    } }
    val SkipPreviousLine: ImageVector by lazy { svgIcon("SkipPreviousLine") {
        strokePath("M5.5 5.4 V18.6")
        strokePath("M18.6 8.2 C18.6 6.7 16.95 5.8 15.68 6.6 L9.62 10.4 C8.44 11.14 8.44 12.86 9.62 13.6 L15.68 17.4 C16.95 18.2 18.6 17.3 18.6 15.8 V8.2 Z")
    } }
    val SkipNextLine: ImageVector by lazy { svgIcon("SkipNextLine") {
        strokePath("M18.5 5.4 V18.6")
        strokePath("M5.4 8.2 C5.4 6.7 7.05 5.8 8.32 6.6 L14.38 10.4 C15.56 11.14 15.56 12.86 14.38 13.6 L8.32 17.4 C7.05 18.2 5.4 17.3 5.4 15.8 V8.2 Z")
    } }
    val ShuffleLine: ImageVector by lazy { svgIcon("ShuffleLine") {
        strokePath("M3.8 7.2 H6.5 C8.35 7.2 9.45 8.35 11.2 10.95 L12.8 13.3 C14.55 15.85 15.65 16.8 17.5 16.8 H19.8")
        strokePath("M3.8 16.8 H6.5 C8.35 16.8 9.45 15.65 11.2 13.05 L12.8 10.7 C14.55 8.15 15.65 7.2 17.5 7.2 H19.8")
        strokePath("M17.5 4.8 L20.1 7.2 L17.5 9.6")
        strokePath("M17.5 14.4 L20.1 16.8 L17.5 19.2")
    } }
    val RepeatLine: ImageVector by lazy { svgIcon("RepeatLine") {
        strokePath("M17.2 4.6 L19.85 7.1 L17.2 9.6")
        strokePath("M4.2 11.3 V10.6 C4.2 8.67 5.77 7.1 7.7 7.1 H19.4")
        strokePath("M6.8 19.4 L4.15 16.9 L6.8 14.4")
        strokePath("M19.8 12.7 V13.4 C19.8 15.33 18.23 16.9 16.3 16.9 H4.6")
    } }
    val RepeatOneLine: ImageVector by lazy { svgIcon("RepeatOneLine") {
        strokePath("M17.2 4.4 L19.85 6.8 L17.2 9.2")
        strokePath("M4.2 11.1 V10.3 C4.2 8.37 5.77 6.8 7.7 6.8 H19.4")
        strokePath("M6.8 19.6 L4.15 17.2 L6.8 14.8")
        strokePath("M19.8 12.9 V13.7 C19.8 15.63 18.23 17.2 16.3 17.2 H4.6")
        strokePath("M11 10.55 L12.35 9.65 V14.35")
    } }
    val FavoriteLine: ImageVector by lazy { svgIcon("FavoriteLine") {
        strokePath("M12 19.75 C11.55 19.75 11.12 19.58 10.75 19.28 C7.6 16.75 3.65 13.72 3.65 9.55 C3.65 6.62 5.95 4.45 8.65 4.45 C10.12 4.45 11.35 5.12 12 6.18 C12.65 5.12 13.88 4.45 15.35 4.45 C18.05 4.45 20.35 6.62 20.35 9.55 C20.35 13.72 16.4 16.75 13.25 19.28 C12.88 19.58 12.45 19.75 12 19.75 Z")
    } }
    val LyricsLine: ImageVector by lazy { svgIcon("LyricsLine") {
        strokePath("M5.6 17.35 L4.35 19.95 C4.12 20.42 4.58 20.92 5.08 20.72 L8.05 19.55 C9.22 19.95 10.58 20.15 12 20.15 C16.85 20.15 20.35 16.82 20.35 12.05 C20.35 7.28 16.85 3.95 12 3.95 C7.15 3.95 3.65 7.28 3.65 12.05 C3.65 14.08 4.35 15.92 5.6 17.35 Z")
        strokePath("M8.3 10.45 H15.7")
        strokePath("M8.3 13.95 H13.1")
    } }
    val QueueMusicLine: ImageVector by lazy { svgIcon("QueueMusicLine", autoMirror = true) {
        strokePath("M4 6.6 H19.6")
        strokePath("M4 11.6 H13.8")
        strokePath("M4 16.6 H10.6")
        strokePath("M14.8 13.3 C14.8 12.45 15.72 11.92 16.45 12.36 L19.65 14.26 C20.36 14.68 20.36 15.72 19.65 16.14 L16.45 18.04 C15.72 18.48 14.8 17.95 14.8 17.1 V13.3 Z")
    } }
    val AudioControlsLine: ImageVector by lazy { svgIcon("AudioControlsLine") {
        strokePath("M4 6.5 H7.2 M12.2 6.5 H20")
        strokePath("M7.35 6.5 A2.35 2.35 0 1 0 12.05 6.5 A2.35 2.35 0 1 0 7.35 6.5 Z")
        strokePath("M4 12 H12.4 M17.4 12 H20")
        strokePath("M12.55 12 A2.35 2.35 0 1 0 17.25 12 A2.35 2.35 0 1 0 12.55 12 Z")
        strokePath("M4 17.5 H6.4 M11.4 17.5 H20")
        strokePath("M6.55 17.5 A2.35 2.35 0 1 0 11.25 17.5 A2.35 2.35 0 1 0 6.55 17.5 Z")
    } }
    val EqualizerLine: ImageVector by lazy { svgIcon("EqualizerLine") {
        strokePath("M4.4 10.2 V13.8")
        strokePath("M8.2 7.2 V16.8")
        strokePath("M12 4.6 V19.4")
        strokePath("M15.8 7.8 V16.2")
        strokePath("M19.6 10.2 V13.8")
    } }
    val VolumeNormalizeLine: ImageVector by lazy { svgIcon("VolumeNormalizeLine") {
        strokePath("M4.2 5.4 H19.8")
        strokePath("M4.2 18.6 H19.8")
        strokePath("M4.2 12 C5.9 12 6.8 8.3 8.5 8.3 C10.2 8.3 11.1 15.7 12.8 15.7 C14.5 15.7 15.4 8.3 17.1 8.3 C18.2 8.3 18.8 12 19.8 12")
    } }
    val AudioQualityLine: ImageVector by lazy { svgIcon("AudioQualityLine") {
        strokePath("M8.9 5 H15.1 A5.5 5.5 0 0 1 20.6 10.5 V13.5 A5.5 5.5 0 0 1 15.1 19 H8.9 A5.5 5.5 0 0 1 3.4 13.5 V10.5 A5.5 5.5 0 0 1 8.9 5 Z")
        strokePath("M7.6 10.6 V13.4 M10.5 8.6 V15.4 M13.5 9.6 V14.4 M16.4 10.8 V13.2")
    } }
    val SleepTimerLine: ImageVector by lazy { svgIcon("SleepTimerLine") {
        strokePath("M19.8 14.55 C18.65 17.85 15.52 20.15 11.85 20.15 C7.18 20.15 3.45 16.42 3.45 11.75 C3.45 8.08 5.75 4.95 9.05 3.8 C9.65 3.6 10.18 4.18 9.95 4.78 C9.52 5.92 9.35 7.2 9.52 8.55 C9.92 11.75 12.48 14.3 15.68 14.68 C16.92 14.82 18.08 14.62 19.12 14.15 C19.65 13.92 20 14.02 19.8 14.55 Z")
    } }
    val HeadphonesLine: ImageVector by lazy { svgIcon("HeadphonesLine") {
        strokePath("M4.2 13.4 V11.8 C4.2 7.5 7.68 4 12 4 C16.32 4 19.8 7.5 19.8 11.8 V13.4")
        strokePath("M5.75 12.8 A2.05 2.05 0 0 1 7.8 14.85 V17.55 A2.05 2.05 0 0 1 5.75 19.6 A2.05 2.05 0 0 1 3.7 17.55 V14.85 A2.05 2.05 0 0 1 5.75 12.8 Z")
        strokePath("M18.25 12.8 A2.05 2.05 0 0 1 20.3 14.85 V17.55 A2.05 2.05 0 0 1 18.25 19.6 A2.05 2.05 0 0 1 16.2 17.55 V14.85 A2.05 2.05 0 0 1 18.25 12.8 Z")
    } }
    val BluetoothLine: ImageVector by lazy { svgIcon("BluetoothLine") {
        strokePath("M7.2 7.8 L16.5 15.6 C16.95 15.98 16.92 16.68 16.45 17.02 L13.1 19.45 C12.48 19.9 11.6 19.46 11.6 18.7 V5.3 C11.6 4.54 12.48 4.1 13.1 4.55 L16.45 6.98 C16.92 7.32 16.95 8.02 16.5 8.4 L7.2 16.2")
    } }
    val SpeakerLine: ImageVector by lazy { svgIcon("SpeakerLine") {
        strokePath("M4.2 10.2 C4.2 9.32 4.92 8.6 5.8 8.6 H7.9 L11.75 5.45 C12.55 4.8 13.75 5.36 13.75 6.4 V17.6 C13.75 18.64 12.55 19.2 11.75 18.55 L7.9 15.4 H5.8 C4.92 15.4 4.2 14.68 4.2 13.8 V10.2 Z")
        strokePath("M16.8 9.2 C17.85 10.05 18.4 11 18.4 12 C18.4 13 17.85 13.95 16.8 14.8")
        strokePath("M19 6.8 C20.55 8.2 21.3 9.95 21.3 12 C21.3 14.05 20.55 15.8 19 17.2")
    } }
    val VinylDiscLine: ImageVector by lazy { svgIcon("VinylDiscLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M9.55 12 A2.45 2.45 0 1 0 14.45 12 A2.45 2.45 0 1 0 9.55 12 Z")
        strokePath("M6.8 9.3 C7.7 7.65 9.25 6.55 11.1 6.25")
        strokePath("M17.2 14.7 C16.3 16.35 14.75 17.45 12.9 17.75")
    } }
    val MusicNoteLine: ImageVector by lazy { svgIcon("MusicNoteLine") {
        strokePath("M4.65 17.2 A2.75 2.75 0 1 0 10.15 17.2 A2.75 2.75 0 1 0 4.65 17.2 Z")
        strokePath("M14.05 15.7 A2.75 2.75 0 1 0 19.55 15.7 A2.75 2.75 0 1 0 14.05 15.7 Z")
        strokePath("M10.15 17.2 V7.15 C10.15 6.28 10.78 5.54 11.64 5.4 L17.95 4.38 C18.82 4.24 19.55 4.91 19.55 5.8 V15.7")
        strokePath("M10.15 9.8 L19.55 8.3")
    } }
    val AlbumLine: ImageVector by lazy { svgIcon("AlbumLine") {
        strokePath("M8.8 3.8 H15.2 A5 5 0 0 1 20.2 8.8 V15.2 A5 5 0 0 1 15.2 20.2 H8.8 A5 5 0 0 1 3.8 15.2 V8.8 A5 5 0 0 1 8.8 3.8 Z")
        strokePath("M7.7 12 A4.3 4.3 0 1 0 16.3 12 A4.3 4.3 0 1 0 7.7 12 Z")
        fillPath("M10.95 12 A1.05 1.05 0 1 0 13.05 12 A1.05 1.05 0 1 0 10.95 12 Z")
    } }
    val PersonLine: ImageVector by lazy { svgIcon("PersonLine") {
        strokePath("M8.3 8.1 A3.7 3.7 0 1 0 15.7 8.1 A3.7 3.7 0 1 0 8.3 8.1 Z")
        strokePath("M4.6 18.8 C4.6 15.95 7.45 14.3 12 14.3 C16.55 14.3 19.4 15.95 19.4 18.8 C19.4 19.65 18.72 20.2 17.85 20.2 H6.15 C5.28 20.2 4.6 19.65 4.6 18.8 Z")
    } }
    val PlaylistAddLine: ImageVector by lazy { svgIcon("PlaylistAddLine", autoMirror = true) {
        strokePath("M4 6.6 H19.4")
        strokePath("M4 11.4 H13.4")
        strokePath("M4 16.2 H10.4")
        strokePath("M16.8 12.6 V19.4 M13.4 16 H20.2")
    } }
    val PinLine: ImageVector by lazy { svgIcon("PinLine") {
        strokePath("M14.2 4.35 L19.65 9.8 C20.25 10.4 19.98 11.42 19.16 11.64 L16.55 12.35 L13.75 15.15 L14.2 17.1 C14.38 17.88 13.45 18.42 12.88 17.85 L6.15 11.12 C5.58 10.55 6.12 9.62 6.9 9.8 L8.85 10.25 L11.65 7.45 L12.36 4.84 C12.58 4.02 13.6 3.75 14.2 4.35 Z")
        strokePath("M9.4 14.6 L4.6 19.4")
    } }
    val SortLine: ImageVector by lazy { svgIcon("SortLine") {
        strokePath("M4.2 7 H19.8")
        strokePath("M6.8 12 H17.2")
        strokePath("M9.6 17 H14.4")
    } }
    val HistoryLine: ImageVector by lazy { svgIcon("HistoryLine") {
        strokePath("M4.05 9.45 C5.15 6.08 8.32 3.65 12.05 3.65 C16.68 3.65 20.4 7.38 20.4 12 C20.4 16.62 16.68 20.35 12.05 20.35 C8.35 20.35 5.2 17.95 4.1 14.6")
        strokePath("M3.7 6.1 V9.65 H7.25")
        strokePath("M12 7.8 V12.2 L15.1 14")
    } }
    val ChartTrendingLine: ImageVector by lazy { svgIcon("ChartTrendingLine") {
        strokePath("M3.8 16.8 L8.8 11.8 C9.35 11.25 10.25 11.25 10.8 11.8 L12.7 13.7 C13.25 14.25 14.15 14.25 14.7 13.7 L19.8 8.6")
        strokePath("M15.4 8.2 H20.1 V12.9")
    } }
    val FolderMusicLine: ImageVector by lazy { svgIcon("FolderMusicLine") {
        strokePath("M3.65 8.3 C3.65 6.45 5.15 4.95 7 4.95 H9.15 C9.92 4.95 10.65 5.32 11.1 5.95 L11.85 6.95 C12.22 7.45 12.8 7.75 13.42 7.75 H17 C18.85 7.75 20.35 9.25 20.35 11.1 V15.7 C20.35 17.55 18.85 19.05 17 19.05 H7 C5.15 19.05 3.65 17.55 3.65 15.7 V8.3 Z")
        strokePath("M9.55 15 A1.45 1.45 0 1 0 12.45 15 A1.45 1.45 0 1 0 9.55 15 Z")
        strokePath("M12.45 15 V10.9 L15.1 10.3")
    } }
    val BackupExportLine: ImageVector by lazy { svgIcon("BackupExportLine") {
        strokePath("M4.2 14.5 V16.6 C4.2 18.42 5.68 19.9 7.5 19.9 H16.5 C18.32 19.9 19.8 18.42 19.8 16.6 V14.5")
        strokePath("M12 14.5 V4.4")
        strokePath("M8.3 8 L12 4.3 L15.7 8")
    } }
    val RestoreImportLine: ImageVector by lazy { svgIcon("RestoreImportLine") {
        strokePath("M4.2 14.5 V16.6 C4.2 18.42 5.68 19.9 7.5 19.9 H16.5 C18.32 19.9 19.8 18.42 19.8 16.6 V14.5")
        strokePath("M12 4.2 V14.3")
        strokePath("M8.3 10.7 L12 14.4 L15.7 10.7")
    } }
    val DragHandleLine: ImageVector by lazy { svgIcon("DragHandleLine") {
        strokePath("M5.2 9.2 H18.8")
        strokePath("M5.2 14.8 H18.8")
    } }
    val TranslateLine: ImageVector by lazy { svgIcon("TranslateLine") {
        strokePath("M4.2 6.6 H13.4")
        strokePath("M8.8 4.4 V6.6")
        strokePath("M11.6 6.6 C11.1 10.35 8.55 13.45 4.8 14.95")
        strokePath("M6.4 9.5 C7.75 11.4 9.65 13 11.9 14")
        strokePath("M12.6 19.4 L15.7 11.8 C15.95 11.2 16.85 11.2 17.1 11.8 L20.2 19.4")
        strokePath("M13.9 16.6 H18.9")
    } }
    val LanguageLine: ImageVector by lazy { svgIcon("LanguageLine") {
        strokePath("M7.7 4.3 H11.1 A4.2 4.2 0 0 1 15.3 8.5 V9.5 A4.2 4.2 0 0 1 11.1 13.7 H7.7 A4.2 4.2 0 0 1 3.5 9.5 V8.5 A4.2 4.2 0 0 1 7.7 4.3 Z")
        strokePath("M7.2 9 H11.6")
        strokePath("M15.3 10.3 H16.3 C18.62 10.3 20.5 12.18 20.5 14.5 V15.5 C20.5 17.82 18.62 19.7 16.3 19.7 H12.9 C10.58 19.7 8.7 17.82 8.7 15.5 V13.7")
    } }
    val FontTypographyLine: ImageVector by lazy { svgIcon("FontTypographyLine") {
        strokePath("M4 18.4 L8.05 6.2 C8.28 5.5 9.22 5.5 9.45 6.2 L13.5 18.4")
        strokePath("M5.6 14.6 H11.9")
        strokePath("M14.65 15.5 A2.85 2.85 0 1 0 20.35 15.5 A2.85 2.85 0 1 0 14.65 15.5 Z")
        strokePath("M20.35 12.65 V18.35")
    } }
    val ThemeModeLine: ImageVector by lazy { svgIcon("ThemeModeLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M12 3.15 V20.85")
        strokePath("M12 7.5 L16.2 11.7 M12 12 L17.4 17.4")
    } }
    val InfoLine: ImageVector by lazy { svgIcon("InfoLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M12 11.3 V16.1")
        fillPath("M10.95 7.9 A1.05 1.05 0 1 0 13.05 7.9 A1.05 1.05 0 1 0 10.95 7.9 Z")
    } }
    val PublicGlobeLine: ImageVector by lazy { svgIcon("PublicGlobeLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M7.8 12 A4.2 8.85 0 1 0 16.2 12 A4.2 8.85 0 1 0 7.8 12 Z")
        strokePath("M3.45 12 H20.55")
    } }
    val SyncLine: ImageVector by lazy { svgIcon("SyncLine") {
        strokePath("M19.6 8.2 C18.2 5.5 15.32 3.7 12 3.7 C7.8 3.7 4.35 6.82 3.8 10.85")
        strokePath("M19.95 4.9 V8.55 H16.3")
        strokePath("M4.4 15.8 C5.8 18.5 8.68 20.3 12 20.3 C16.2 20.3 19.65 17.18 20.2 13.15")
        strokePath("M4.05 19.1 V15.45 H7.7")
    } }
    val LogoutLine: ImageVector by lazy { svgIcon("LogoutLine") {
        strokePath("M13.2 4.3 H8.1 C5.95 4.3 4.2 6.05 4.2 8.2 V15.8 C4.2 17.95 5.95 19.7 8.1 19.7 H13.2")
        strokePath("M10.4 12 H19.8")
        strokePath("M16.4 8.5 L19.9 12 L16.4 15.5")
    } }
    val SystemUpdateLine: ImageVector by lazy { svgIcon("SystemUpdateLine") {
        strokePath("M3.15 12 A8.85 8.85 0 1 0 20.85 12 A8.85 8.85 0 1 0 3.15 12 Z")
        strokePath("M12 16.1 V8.1")
        strokePath("M8.6 11.4 L12 8 L15.4 11.4")
    } }
    val BugReportLine: ImageVector by lazy { svgIcon("BugReportLine") {
        strokePath("M12 8.2 A4.6 4.6 0 0 1 16.6 12.8 V14.8 A4.6 4.6 0 0 1 12 19.4 A4.6 4.6 0 0 1 7.4 14.8 V12.8 A4.6 4.6 0 0 1 12 8.2 Z")
        strokePath("M9.1 8.4 C9.1 6.45 10.4 5.2 12 5.2 C13.6 5.2 14.9 6.45 14.9 8.4")
        strokePath("M9.6 5.5 L8.2 3.9 M14.4 5.5 L15.8 3.9")
        strokePath("M7.4 11.4 H4.4 M7.2 14.4 H4.2 M7.8 17.2 L5.2 18.6")
        strokePath("M16.6 11.4 H19.6 M16.8 14.4 H19.8 M16.2 17.2 L18.8 18.6")
        strokePath("M12 11.2 V16.4")
    } }
    val LightbulbLine: ImageVector by lazy { svgIcon("LightbulbLine") {
        strokePath("M9.1 15.9 V14.8 C9.1 13.78 8.45 12.88 7.75 12.08 C6.9 11.1 6.4 9.85 6.4 8.5 C6.4 5.42 8.92 2.95 12 2.95 C15.08 2.95 17.6 5.42 17.6 8.5 C17.6 9.85 17.1 11.1 16.25 12.08 C15.55 12.88 14.9 13.78 14.9 14.8 V15.9 C14.9 16.68 14.28 17.3 13.5 17.3 H10.5 C9.72 17.3 9.1 16.68 9.1 15.9 Z")
        strokePath("M9.7 20.3 H14.3")
    } }
    val ArrowBackLine: ImageVector by lazy { svgIcon("ArrowBackLine", autoMirror = true) {
        strokePath("M19.6 12 H4.8")
        strokePath("M10.4 6.4 L4.8 12 L10.4 17.6")
    } }
    val CloseLine: ImageVector by lazy { svgIcon("CloseLine") {
        strokePath("M6.2 6.2 L17.8 17.8")
        strokePath("M17.8 6.2 L6.2 17.8")
    } }
    val ChevronRightLine: ImageVector by lazy { svgIcon("ChevronRightLine") {
        strokePath("M9.4 5.8 L15.4 12 L9.4 18.2")
    } }
    val ChevronUpLine: ImageVector by lazy { svgIcon("ChevronUpLine") {
        strokePath("M5.8 14.6 L12 8.6 L18.2 14.6")
    } }
    val ChevronDownLine: ImageVector by lazy { svgIcon("ChevronDownLine") {
        strokePath("M5.8 9.4 L12 15.4 L18.2 9.4")
    } }
    val MoreVertLine: ImageVector by lazy { svgIcon("MoreVertLine") {
        strokePath("M10.55 5.5 A1.45 1.45 0 1 0 13.45 5.5 A1.45 1.45 0 1 0 10.55 5.5 Z")
        strokePath("M10.55 12 A1.45 1.45 0 1 0 13.45 12 A1.45 1.45 0 1 0 10.55 12 Z")
        strokePath("M10.55 18.5 A1.45 1.45 0 1 0 13.45 18.5 A1.45 1.45 0 1 0 10.55 18.5 Z")
    } }
    val RefreshLine: ImageVector by lazy { svgIcon("RefreshLine") {
        strokePath("M19.95 9.45 C18.85 6.08 15.68 3.65 11.95 3.65 C7.32 3.65 3.6 7.38 3.6 12 C3.6 16.62 7.32 20.35 11.95 20.35 C15.65 20.35 18.8 17.95 19.9 14.6")
        strokePath("M20.3 6.1 V9.65 H16.75")
    } }
    val AddLine: ImageVector by lazy { svgIcon("AddLine") {
        strokePath("M12 5 V19")
        strokePath("M5 12 H19")
    } }
    val EditLine: ImageVector by lazy { svgIcon("EditLine") {
        strokePath("M14.3 5.2 L18.8 9.7 L9.7 18.8 C9.3 19.2 8.8 19.45 8.25 19.55 L4.8 20.15 C4.28 20.24 3.76 19.72 3.85 19.2 L4.45 15.75 C4.55 15.2 4.8 14.7 5.2 14.3 L14.3 5.2 Z")
        strokePath("M12.2 7.3 L16.7 11.8")
    } }
    val DeleteLine: ImageVector by lazy { svgIcon("DeleteLine") {
        strokePath("M4.5 7 H19.5")
        strokePath("M9 7 V5.3 C9 4.48 9.68 3.8 10.5 3.8 H13.5 C14.32 3.8 15 4.48 15 5.3 V7")
        strokePath("M6.4 7 L7.15 17.4 C7.28 19 8.62 20.2 10.22 20.2 H13.78 C15.38 20.2 16.72 19 16.85 17.4 L17.6 7")
        strokePath("M10.2 11.2 V16 M13.8 11.2 V16")
    } }
    val CopyLine: ImageVector by lazy { svgIcon("CopyLine") {
        strokePath("M12 8.6 H16.6 A3.4 3.4 0 0 1 20 12 V16.6 A3.4 3.4 0 0 1 16.6 20 H12 A3.4 3.4 0 0 1 8.6 16.6 V12 A3.4 3.4 0 0 1 12 8.6 Z")
        strokePath("M15.4 8.6 V7.4 C15.4 5.52 13.88 4 12 4 H7.4 C5.52 4 4 5.52 4 7.4 V12 C4 13.88 5.52 15.4 7.4 15.4 H8.6")
    } }
    val CheckLine: ImageVector by lazy { svgIcon("CheckLine") {
        strokePath("M5 12.6 L9.6 17.2 L19 7.2")
    } }
    val ViewListLine: ImageVector by lazy { svgIcon("ViewListLine") {
        strokePath("M8.8 6.8 H19.6")
        strokePath("M8.8 12 H19.6")
        strokePath("M8.8 17.2 H19.6")
        strokePath("M4.2 6.8 H5.2")
        strokePath("M4.2 12 H5.2")
        strokePath("M4.2 17.2 H5.2")
    } }
    val ViewGridLine: ImageVector by lazy { svgIcon("ViewGridLine") {
        strokePath("M5.6 4.2 H9.2 A1.4 1.4 0 0 1 10.6 5.6 V9.2 A1.4 1.4 0 0 1 9.2 10.6 H5.6 A1.4 1.4 0 0 1 4.2 9.2 V5.6 A1.4 1.4 0 0 1 5.6 4.2 Z")
        strokePath("M14.8 4.2 H18.4 A1.4 1.4 0 0 1 19.8 5.6 V9.2 A1.4 1.4 0 0 1 18.4 10.6 H14.8 A1.4 1.4 0 0 1 13.4 9.2 V5.6 A1.4 1.4 0 0 1 14.8 4.2 Z")
        strokePath("M5.6 13.4 H9.2 A1.4 1.4 0 0 1 10.6 14.8 V18.4 A1.4 1.4 0 0 1 9.2 19.8 H5.6 A1.4 1.4 0 0 1 4.2 18.4 V14.8 A1.4 1.4 0 0 1 5.6 13.4 Z")
        strokePath("M14.8 13.4 H18.4 A1.4 1.4 0 0 1 19.8 14.8 V18.4 A1.4 1.4 0 0 1 18.4 19.8 H14.8 A1.4 1.4 0 0 1 13.4 18.4 V14.8 A1.4 1.4 0 0 1 14.8 13.4 Z")
    } }
    val LinkLine: ImageVector by lazy { svgIcon("LinkLine") {
        strokePath("M10.3 13.7 L13.7 10.3")
        strokePath("M13.8 15.6 L11.7 17.7 C10.05 19.35 7.35 19.35 5.7 17.7 C4.05 16.05 4.05 13.35 5.7 11.7 L7.8 9.6")
        strokePath("M10.2 8.4 L12.3 6.3 C13.95 4.65 16.65 4.65 18.3 6.3 C19.95 7.95 19.95 10.65 18.3 12.3 L16.2 14.4")
    } }
    val ShareLine: ImageVector by lazy { svgIcon("ShareLine") {
        strokePath("M14.55 6.4 A2.65 2.65 0 1 0 19.85 6.4 A2.65 2.65 0 1 0 14.55 6.4 Z")
        strokePath("M4.15 12 A2.65 2.65 0 1 0 9.45 12 A2.65 2.65 0 1 0 4.15 12 Z")
        strokePath("M14.55 17.6 A2.65 2.65 0 1 0 19.85 17.6 A2.65 2.65 0 1 0 14.55 17.6 Z")
        strokePath("M9.15 10.75 L14.85 7.65")
        strokePath("M9.15 13.25 L14.85 16.35")
    } }
    val MorningLine: ImageVector by lazy { svgIcon("MorningLine") {
        strokePath("M3.6 17.6 H20.4")
        strokePath("M7.2 17.6 C7.2 14.95 9.35 12.8 12 12.8 C14.65 12.8 16.8 14.95 16.8 17.6")
        strokePath("M12 5.2 V8.2")
        strokePath("M6.6 8.2 L8.3 9.9")
        strokePath("M17.4 8.2 L15.7 9.9")
        strokePath("M3.8 13.4 L5.6 14 M20.2 13.4 L18.4 14")
    } }
    val AfternoonLine: ImageVector by lazy { svgIcon("AfternoonLine") {
        strokePath("M7.9 12 A4.1 4.1 0 1 0 16.1 12 A4.1 4.1 0 1 0 7.9 12 Z")
        strokePath("M12 3.7 V5.2 M12 18.8 V20.3 M3.7 12 H5.2 M18.8 12 H20.3")
        strokePath("M6.15 6.15 L7.25 7.25 M16.75 16.75 L17.85 17.85 M17.85 6.15 L16.75 7.25 M7.25 16.75 L6.15 17.85")
    } }
    val EveningLine: ImageVector by lazy { svgIcon("EveningLine") {
        strokePath("M7.6 12.2 C7.6 9.78 9.58 7.8 12 7.8 C14.42 7.8 16.4 9.78 16.4 12.2")
        strokePath("M3.8 14.4 H20.2")
        strokePath("M6 17.6 H18")
        strokePath("M9.2 20.4 H14.8")
    } }
    val NightLine: ImageVector by lazy { svgIcon("NightLine") {
        strokePath("M18.6 14.9 C17.45 17.75 14.65 19.75 11.35 19.75 C7.1 19.75 3.65 16.3 3.65 12.05 C3.65 8.75 5.65 5.95 8.5 4.8 C9 4.6 9.48 5.1 9.28 5.6 C8.92 6.55 8.78 7.62 8.95 8.75 C9.32 11.48 11.52 13.68 14.25 14.05 C15.38 14.22 16.45 14.08 17.4 13.72 C17.9 13.52 18.8 14.4 18.6 14.9 Z")
        strokePath("M17 4.2 C17 6 17.9 6.9 19.7 6.9 C17.9 6.9 17 7.8 17 9.6 C17 7.8 16.1 6.9 14.3 6.9 C16.1 6.9 17 6 17 4.2 Z")
    } }
    val SessionLine: ImageVector by lazy { svgIcon("SessionLine") {
        fillPath("M10.35 12 A1.65 1.65 0 1 0 13.65 12 A1.65 1.65 0 1 0 10.35 12 Z")
        strokePath("M15.83 8.79 A5 5 0 0 1 15.83 15.21")
        strokePath("M8.17 15.21 A5 5 0 0 1 8.17 8.79")
        strokePath("M18.04 6.16 A8.4 8.4 0 0 1 18.04 17.84")
        strokePath("M5.96 17.84 A8.4 8.4 0 0 1 5.96 6.16")
    } }

    // ===========================================================================
    // Solid Variants (65)
    // ===========================================================================
    val HomeSolid: ImageVector by lazy { svgIcon("HomeSolid") {
        fillPath("M2.72 11.3 C2.72 9.66 3.48 8.12 4.79 7.12 L9.35 3.64 C10.92 2.44 13.08 2.44 14.65 3.64 L19.21 7.12 C20.52 8.12 21.28 9.66 21.28 11.3 V15.15 C21.28 18.59 18.49 21.32 15.05 21.32 H8.95 C5.51 21.32 2.72 18.59 2.72 15.15 V11.3 Z M9.6 14.88 C9.09 14.88 8.68 15.29 8.68 15.8 C8.68 16.31 9.09 16.72 9.6 16.72 H14.4 C14.91 16.72 15.32 16.31 15.32 15.8 C15.32 15.29 14.91 14.88 14.4 14.88 H9.6 Z", evenOdd = true)
    } }
    val LibrarySolid: ImageVector by lazy { svgIcon("LibrarySolid") {
        fillPath("M5.15 3.7 A2.35 2.35 0 0 1 7.5 6.05 V17.95 A2.35 2.35 0 0 1 5.15 20.3 A2.35 2.35 0 0 1 2.8 17.95 V6.05 A2.35 2.35 0 0 1 5.15 3.7 Z")
        fillPath("M11 3.7 A2.35 2.35 0 0 1 13.35 6.05 V17.95 A2.35 2.35 0 0 1 11 20.3 A2.35 2.35 0 0 1 8.65 17.95 V6.05 A2.35 2.35 0 0 1 11 3.7 Z")
        fillPath("M16.25 4.45 C17.48 4.12 18.75 4.85 19.08 6.08 L21.25 14.18 C21.58 15.41 20.85 16.68 19.62 17.01 L18.62 17.28 C17.39 17.61 16.12 16.88 15.79 15.65 L13.62 7.55 C13.29 6.32 14.02 5.05 15.25 4.72 L16.25 4.45 Z")
    } }
    val SearchSolid: ImageVector by lazy { svgIcon("SearchSolid") {
        fillPath("M10.8 3.1 A7.7 7.7 0 1 0 10.8 18.5 A7.7 7.7 0 1 0 10.8 3.1 Z M7.35 9.15 C7.92 7.82 9.22 6.95 10.7 6.95 C11.2 6.95 11.6 7.35 11.6 7.85 C11.6 8.35 11.2 8.75 10.7 8.75 C9.95 8.75 9.28 9.2 8.98 9.88 C8.78 10.33 8.25 10.54 7.8 10.34 C7.35 10.14 7.15 9.61 7.35 9.15 Z", evenOdd = true)
        strokePath("M16.1 16.1 L20.1 20.1", width = 2.75f)
    } }
    val SettingsSolid: ImageVector by lazy { svgIcon("SettingsSolid") {
        fillPath("M9.75 3.6 C10.3 2.15 13.7 2.15 14.25 3.6 L14.78 5 C15.3 5.22 15.8 5.5 16.25 5.85 L17.7 5.58 C19.22 5.28 20.92 8.22 19.92 9.4 L18.95 10.52 C19.05 11 19.1 11.5 19.1 12 C19.1 12.5 19.05 13 18.95 13.48 L19.92 14.6 C20.92 15.78 19.22 18.72 17.7 18.42 L16.25 18.15 C15.8 18.5 15.3 18.78 14.78 19 L14.25 20.4 C13.7 21.85 10.3 21.85 9.75 20.4 L9.22 19 C8.7 18.78 8.2 18.5 7.75 18.15 L6.3 18.42 C4.78 18.72 3.08 15.78 4.08 14.6 L5.05 13.48 C4.95 13 4.9 12.5 4.9 12 C4.9 11.5 4.95 11 5.05 10.52 L4.08 9.4 C3.08 8.22 4.78 5.28 6.3 5.58 L7.75 5.85 C8.2 5.5 8.7 5.22 9.22 5 L9.75 3.6 Z M12 8.85 A3.15 3.15 0 1 0 12 15.15 A3.15 3.15 0 1 0 12 8.85 Z", evenOdd = true)
    } }
    val ExploreSolid: ImageVector by lazy { svgIcon("ExploreSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M15.95 7.95 C16.22 8.22 16.31 8.62 16.18 8.98 L14.32 13.95 C14.2 14.27 13.95 14.52 13.63 14.64 L8.66 16.5 C8.1 16.71 7.55 16.16 7.76 15.6 L9.62 10.63 C9.74 10.31 9.99 10.06 10.31 9.94 L15.28 8.08 C15.52 7.99 15.77 7.78 15.95 7.95 Z", evenOdd = true)
        fillPath("M10.75 12 A1.25 1.25 0 1 0 13.25 12 A1.25 1.25 0 1 0 10.75 12 Z")
    } }
    val PlaySolid: ImageVector by lazy { svgIcon("PlaySolid") {
        fillPath("M5.5 6.25 C5.5 4.12 7.82 2.82 9.64 3.91 L19.05 9.54 C20.82 10.6 20.82 13.16 19.05 14.22 L9.64 19.85 C7.82 20.94 5.5 19.64 5.5 17.51 V6.25 Z")
    } }
    val PauseSolid: ImageVector by lazy { svgIcon("PauseSolid") {
        fillPath("M7.3 3.5 A2.8 2.8 0 0 1 10.1 6.3 V17.7 A2.8 2.8 0 0 1 7.3 20.5 A2.8 2.8 0 0 1 4.5 17.7 V6.3 A2.8 2.8 0 0 1 7.3 3.5 Z")
        fillPath("M16.7 3.5 A2.8 2.8 0 0 1 19.5 6.3 V17.7 A2.8 2.8 0 0 1 16.7 20.5 A2.8 2.8 0 0 1 13.9 17.7 V6.3 A2.8 2.8 0 0 1 16.7 3.5 Z")
    } }
    val SkipPreviousSolid: ImageVector by lazy { svgIcon("SkipPreviousSolid") {
        fillPath("M5.6 4.5 A1.4 1.4 0 0 1 7 5.9 V18.1 A1.4 1.4 0 0 1 5.6 19.5 A1.4 1.4 0 0 1 4.2 18.1 V5.9 A1.4 1.4 0 0 1 5.6 4.5 Z")
        fillPath("M19.5 7.75 C19.5 5.82 17.4 4.64 15.75 5.67 L8.95 9.92 C7.42 10.88 7.42 13.12 8.95 14.08 L15.75 18.33 C17.4 19.36 19.5 18.18 19.5 16.25 V7.75 Z")
    } }
    val SkipNextSolid: ImageVector by lazy { svgIcon("SkipNextSolid") {
        fillPath("M18.4 4.5 A1.4 1.4 0 0 1 19.8 5.9 V18.1 A1.4 1.4 0 0 1 18.4 19.5 A1.4 1.4 0 0 1 17 18.1 V5.9 A1.4 1.4 0 0 1 18.4 4.5 Z")
        fillPath("M4.5 7.75 C4.5 5.82 6.6 4.64 8.25 5.67 L15.05 9.92 C16.58 10.88 16.58 13.12 15.05 14.08 L8.25 18.33 C6.6 19.36 4.5 18.18 4.5 16.25 V7.75 Z")
    } }
    val ShuffleSolid: ImageVector by lazy { svgIcon("ShuffleSolid") {
        strokePath("M3.8 7.2 H6.5 C8.35 7.2 9.45 8.35 11.2 10.95 L12.8 13.3 C14.55 15.85 15.65 16.8 17.5 16.8 H18.4", width = 2.45f)
        strokePath("M3.8 16.8 H6.5 C8.35 16.8 9.45 15.65 11.2 13.05 L12.8 10.7 C14.55 8.15 15.65 7.2 17.5 7.2 H18.4", width = 2.45f)
        fillPath("M17.2 4.9 C17.2 4.18 18.04 3.78 18.6 4.24 L21.05 6.38 C21.52 6.79 21.52 7.51 21.05 7.92 L18.6 10.06 C18.04 10.52 17.2 10.12 17.2 9.4 V4.9 Z")
        fillPath("M17.2 14.6 C17.2 13.88 18.04 13.48 18.6 13.94 L21.05 16.08 C21.52 16.49 21.52 17.21 21.05 17.62 L18.6 19.76 C18.04 20.22 17.2 19.82 17.2 19.1 V14.6 Z")
    } }
    val RepeatSolid: ImageVector by lazy { svgIcon("RepeatSolid") {
        strokePath("M4.3 11.2 V10.6 C4.3 8.67 5.87 7.1 7.8 7.1 H17.8", width = 2.45f)
        strokePath("M19.7 12.8 V13.4 C19.7 15.33 18.13 16.9 16.2 16.9 H6.2", width = 2.45f)
        fillPath("M16.9 4.8 C16.9 4.08 17.75 3.69 18.3 4.16 L20.75 6.32 C21.22 6.73 21.22 7.47 20.75 7.88 L18.3 10.04 C17.75 10.51 16.9 10.12 16.9 9.4 V4.8 Z")
        fillPath("M7.1 19.2 C7.1 19.92 6.25 20.31 5.7 19.84 L3.25 17.68 C2.78 17.27 2.78 16.53 3.25 16.12 L5.7 13.96 C6.25 13.49 7.1 13.88 7.1 14.6 V19.2 Z")
    } }
    val RepeatOneSolid: ImageVector by lazy { svgIcon("RepeatOneSolid") {
        strokePath("M4.3 11 V10.3 C4.3 8.37 5.87 6.8 7.8 6.8 H17.8", width = 2.45f)
        strokePath("M19.7 13 V13.7 C19.7 15.63 18.13 17.2 16.2 17.2 H6.2", width = 2.45f)
        fillPath("M16.9 4.55 C16.9 3.85 17.75 3.46 18.3 3.92 L20.75 6.02 C21.22 6.43 21.22 7.17 20.75 7.58 L18.3 9.68 C17.75 10.14 16.9 9.75 16.9 9.05 V4.55 Z")
        fillPath("M7.1 19.45 C7.1 20.15 6.25 20.54 5.7 20.08 L3.25 17.98 C2.78 17.57 2.78 16.83 3.25 16.42 L5.7 14.32 C6.25 13.86 7.1 14.25 7.1 14.95 V19.45 Z")
        strokePath("M10.95 10.6 L12.4 9.65 V14.35", width = 2.2f)
    } }
    val FavoriteSolid: ImageVector by lazy { svgIcon("FavoriteSolid") {
        fillPath("M12 20.65 C11.4 20.65 10.8 20.42 10.3 20.02 C6.95 17.32 2.72 14.08 2.72 9.48 C2.72 6.08 5.42 3.55 8.6 3.55 C10.22 3.55 11.35 4.25 12 5.18 C12.65 4.25 13.78 3.55 15.4 3.55 C18.58 3.55 21.28 6.08 21.28 9.48 C21.28 14.08 17.05 17.32 13.7 20.02 C13.2 20.42 12.6 20.65 12 20.65 Z")
    } }
    val LyricsSolid: ImageVector by lazy { svgIcon("LyricsSolid") {
        fillPath("M4.85 17.75 L3.48 20.52 C3.15 21.18 3.8 21.86 4.48 21.58 L7.95 20.28 C9.2 20.72 10.58 20.95 12 20.95 C17.35 20.95 21.25 17.28 21.25 12.05 C21.25 6.82 17.35 3.15 12 3.15 C6.65 3.15 2.75 6.82 2.75 12.05 C2.75 14.22 3.52 16.22 4.85 17.75 Z M8.3 9.52 C7.79 9.52 7.38 9.93 7.38 10.44 C7.38 10.95 7.79 11.36 8.3 11.36 H15.7 C16.21 11.36 16.62 10.95 16.62 10.44 C16.62 9.93 16.21 9.52 15.7 9.52 H8.3 Z M8.3 13.02 C7.79 13.02 7.38 13.43 7.38 13.94 C7.38 14.45 7.79 14.86 8.3 14.86 H13.1 C13.61 14.86 14.02 14.45 14.02 13.94 C14.02 13.43 13.61 13.02 13.1 13.02 H8.3 Z", evenOdd = true)
    } }
    val QueueMusicSolid: ImageVector by lazy { svgIcon("QueueMusicSolid", autoMirror = true) {
        strokePath("M4 6.6 H19.6", width = 2.45f)
        strokePath("M4 11.6 H12.6", width = 2.45f)
        strokePath("M4 16.6 H10.2", width = 2.45f)
        fillPath("M13.95 12.8 C13.95 11.55 15.32 10.78 16.38 11.42 L20.15 13.68 C21.18 14.3 21.18 15.8 20.15 16.42 L16.38 18.68 C15.32 19.32 13.95 18.55 13.95 17.3 V12.8 Z")
    } }
    val AudioControlsSolid: ImageVector by lazy { svgIcon("AudioControlsSolid") {
        strokePath("M4 6.5 H20", width = 2.45f)
        fillPath("M6.6 6.5 A3.1 3.1 0 1 0 12.8 6.5 A3.1 3.1 0 1 0 6.6 6.5 Z")
        strokePath("M4 12 H20", width = 2.45f)
        fillPath("M11.8 12 A3.1 3.1 0 1 0 18 12 A3.1 3.1 0 1 0 11.8 12 Z")
        strokePath("M4 17.5 H20", width = 2.45f)
        fillPath("M5.8 17.5 A3.1 3.1 0 1 0 12 17.5 A3.1 3.1 0 1 0 5.8 17.5 Z")
    } }
    val EqualizerSolid: ImageVector by lazy { svgIcon("EqualizerSolid") {
        fillPath("M4.45 9.2 A1.35 1.35 0 0 1 5.8 10.55 V13.45 A1.35 1.35 0 0 1 4.45 14.8 A1.35 1.35 0 0 1 3.1 13.45 V10.55 A1.35 1.35 0 0 1 4.45 9.2 Z")
        fillPath("M8.25 6.2 A1.35 1.35 0 0 1 9.6 7.55 V16.45 A1.35 1.35 0 0 1 8.25 17.8 A1.35 1.35 0 0 1 6.9 16.45 V7.55 A1.35 1.35 0 0 1 8.25 6.2 Z")
        fillPath("M12 3.6 A1.35 1.35 0 0 1 13.35 4.95 V19.05 A1.35 1.35 0 0 1 12 20.4 A1.35 1.35 0 0 1 10.65 19.05 V4.95 A1.35 1.35 0 0 1 12 3.6 Z")
        fillPath("M15.75 6.8 A1.35 1.35 0 0 1 17.1 8.15 V15.85 A1.35 1.35 0 0 1 15.75 17.2 A1.35 1.35 0 0 1 14.4 15.85 V8.15 A1.35 1.35 0 0 1 15.75 6.8 Z")
        fillPath("M19.55 9.2 A1.35 1.35 0 0 1 20.9 10.55 V13.45 A1.35 1.35 0 0 1 19.55 14.8 A1.35 1.35 0 0 1 18.2 13.45 V10.55 A1.35 1.35 0 0 1 19.55 9.2 Z")
    } }
    val VolumeNormalizeSolid: ImageVector by lazy { svgIcon("VolumeNormalizeSolid") {
        strokePath("M4.2 5.2 H19.8", width = 2.45f)
        strokePath("M4.2 18.8 H19.8", width = 2.45f)
        strokePath("M4.2 12 C5.9 12 6.8 8.4 8.5 8.4 C10.2 8.4 11.1 15.6 12.8 15.6 C14.5 15.6 15.4 8.4 17.1 8.4 C18.2 8.4 18.8 12 19.8 12", width = 2.45f)
    } }
    val AudioQualitySolid: ImageVector by lazy { svgIcon("AudioQualitySolid") {
        fillPath("M2.5 10.5 C2.5 6.95 5.38 4.1 8.9 4.1 H15.1 C18.62 4.1 21.5 6.95 21.5 10.5 V13.5 C21.5 17.05 18.62 19.9 15.1 19.9 H8.9 C5.38 19.9 2.5 17.05 2.5 13.5 V10.5 Z M7.6 9.75 C7.09 9.75 6.68 10.16 6.68 10.67 V13.33 C6.68 13.84 7.09 14.25 7.6 14.25 C8.11 14.25 8.52 13.84 8.52 13.33 V10.67 C8.52 10.16 8.11 9.75 7.6 9.75 Z M10.53 7.75 C10.02 7.75 9.61 8.16 9.61 8.67 V15.33 C9.61 15.84 10.02 16.25 10.53 16.25 C11.04 16.25 11.45 15.84 11.45 15.33 V8.67 C11.45 8.16 11.04 7.75 10.53 7.75 Z M13.47 8.75 C12.96 8.75 12.55 9.16 12.55 9.67 V14.33 C12.55 14.84 12.96 15.25 13.47 15.25 C13.98 15.25 14.39 14.84 14.39 14.33 V9.67 C14.39 9.16 13.98 8.75 13.47 8.75 Z M16.4 9.95 C15.89 9.95 15.48 10.36 15.48 10.87 V13.13 C15.48 13.64 15.89 14.05 16.4 14.05 C16.91 14.05 17.32 13.64 17.32 13.13 V10.87 C17.32 10.36 16.91 9.95 16.4 9.95 Z", evenOdd = true)
    } }
    val SleepTimerSolid: ImageVector by lazy { svgIcon("SleepTimerSolid") {
        fillPath("M20.68 14.82 C19.38 18.48 15.92 21.05 11.82 21.05 C6.65 21.05 2.52 16.92 2.52 11.75 C2.52 7.65 5.1 4.18 8.75 2.88 C9.75 2.52 10.68 3.5 10.3 4.5 C9.88 5.62 9.75 6.88 9.95 8.18 C10.42 11.18 12.82 13.58 15.82 14.05 C17.02 14.24 18.18 14.08 19.22 13.68 C20.15 13.32 21.02 13.9 20.68 14.82 Z")
    } }
    val HeadphonesSolid: ImageVector by lazy { svgIcon("HeadphonesSolid") {
        strokePath("M4.4 13.5 V11.8 C4.4 7.6 7.8 4.2 12 4.2 C16.2 4.2 19.6 7.6 19.6 11.8 V13.5", width = 2.45f)
        fillPath("M5.55 12 A2.65 2.65 0 0 1 8.2 14.65 V17.55 A2.65 2.65 0 0 1 5.55 20.2 A2.65 2.65 0 0 1 2.9 17.55 V14.65 A2.65 2.65 0 0 1 5.55 12 Z")
        fillPath("M18.45 12 A2.65 2.65 0 0 1 21.1 14.65 V17.55 A2.65 2.65 0 0 1 18.45 20.2 A2.65 2.65 0 0 1 15.8 17.55 V14.65 A2.65 2.65 0 0 1 18.45 12 Z")
    } }
    val BluetoothSolid: ImageVector by lazy { svgIcon("BluetoothSolid") {
        strokePath("M7 7.7 L16.45 15.6 C16.92 16 16.88 16.72 16.38 17.08 L13.15 19.42 C12.5 19.88 11.6 19.42 11.6 18.62 V5.38 C11.6 4.58 12.5 4.12 13.15 4.58 L16.38 6.92 C16.88 7.28 16.92 8 16.45 8.4 L7 16.3", width = 2.45f)
    } }
    val SpeakerSolid: ImageVector by lazy { svgIcon("SpeakerSolid") {
        fillPath("M3.2 10.15 C3.2 8.78 4.3 7.68 5.68 7.68 H7.55 L11.6 4.38 C12.88 3.34 14.8 4.25 14.8 5.9 V18.1 C14.8 19.75 12.88 20.66 11.6 19.62 L7.55 16.32 H5.68 C4.3 16.32 3.2 15.22 3.2 13.85 V10.15 Z")
        strokePath("M17.2 9.15 C18.2 10 18.75 10.95 18.75 12 C18.75 13.05 18.2 14 17.2 14.85", width = 2.45f)
        strokePath("M19.35 6.75 C20.85 8.15 21.55 9.9 21.55 12 C21.55 14.1 20.85 15.85 19.35 17.25", width = 2.45f)
    } }
    val VinylDiscSolid: ImageVector by lazy { svgIcon("VinylDiscSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M12 9.2 A2.8 2.8 0 1 0 12 14.8 A2.8 2.8 0 1 0 12 9.2 Z M6.35 8.85 C7.35 7 9.1 5.75 11.15 5.42 C11.65 5.34 12.12 5.68 12.2 6.18 C12.28 6.68 11.94 7.15 11.44 7.23 C9.98 7.47 8.72 8.36 8 9.7 C7.75 10.14 7.19 10.3 6.75 10.06 C6.31 9.81 6.11 9.29 6.35 8.85 Z M17.65 15.15 C16.65 17 14.9 18.25 12.85 18.58 C12.35 18.66 11.88 18.32 11.8 17.82 C11.72 17.32 12.06 16.85 12.56 16.77 C14.02 16.53 15.28 15.64 16 14.3 C16.25 13.86 16.81 13.7 17.25 13.94 C17.69 14.19 17.89 14.71 17.65 15.15 Z", evenOdd = true)
    } }
    val MusicNoteSolid: ImageVector by lazy { svgIcon("MusicNoteSolid") {
        fillPath("M3.85 17.25 A3.45 3.45 0 1 0 10.75 17.25 A3.45 3.45 0 1 0 3.85 17.25 Z")
        fillPath("M13.25 15.75 A3.45 3.45 0 1 0 20.15 15.75 A3.45 3.45 0 1 0 13.25 15.75 Z")
        fillPath("M9.05 7 C9.05 5.65 10.02 4.5 11.35 4.28 L18.1 3.18 C19.5 2.95 20.65 4.02 20.65 5.45 V15.75 H18.35 V8.9 L11.35 10.05 V17.25 H9.05 V7 Z")
    } }
    val AlbumSolid: ImageVector by lazy { svgIcon("AlbumSolid") {
        fillPath("M2.9 8.8 C2.9 5.54 5.54 2.9 8.8 2.9 H15.2 C18.46 2.9 21.1 5.54 21.1 8.8 V15.2 C21.1 18.46 18.46 21.1 15.2 21.1 H8.8 C5.54 21.1 2.9 18.46 2.9 15.2 V8.8 Z M12 7.05 A4.95 4.95 0 1 0 12 16.95 A4.95 4.95 0 1 0 12 7.05 Z", evenOdd = true)
        fillPath("M10.15 12 A1.85 1.85 0 1 0 13.85 12 A1.85 1.85 0 1 0 10.15 12 Z")
    } }
    val PersonSolid: ImageVector by lazy { svgIcon("PersonSolid") {
        fillPath("M7.6 7.9 A4.4 4.4 0 1 0 16.4 7.9 A4.4 4.4 0 1 0 7.6 7.9 Z")
        fillPath("M3.7 19 C3.7 15.45 7.05 13.5 12 13.5 C16.95 13.5 20.3 15.45 20.3 19 C20.3 20.15 19.35 21 18.15 21 H5.85 C4.65 21 3.7 20.15 3.7 19 Z")
    } }
    val PlaylistAddSolid: ImageVector by lazy { svgIcon("PlaylistAddSolid", autoMirror = true) {
        strokePath("M4 6.6 H19.4", width = 2.45f)
        strokePath("M4 11.4 H12.2", width = 2.45f)
        strokePath("M4 16.2 H9.8", width = 2.45f)
        fillPath("M16.6 11.6 A4.5 4.5 0 1 0 16.6 20.6 A4.5 4.5 0 1 0 16.6 11.6 Z M16.6 13.75 C16.12 13.75 15.72 14.15 15.72 14.63 V15.22 H15.13 C14.65 15.22 14.25 15.62 14.25 16.1 C14.25 16.58 14.65 16.98 15.13 16.98 H15.72 V17.57 C15.72 18.05 16.12 18.45 16.6 18.45 C17.08 18.45 17.48 18.05 17.48 17.57 V16.98 H18.07 C18.55 16.98 18.95 16.58 18.95 16.1 C18.95 15.62 18.55 15.22 18.07 15.22 H17.48 V14.63 C17.48 14.15 17.08 13.75 16.6 13.75 Z", evenOdd = true)
    } }
    val PinSolid: ImageVector by lazy { svgIcon("PinSolid") {
        fillPath("M14.85 3.65 L20.35 9.15 C21.3 10.1 20.88 11.72 19.58 12.08 L16.85 12.82 L14.42 15.25 L14.92 17.38 C15.2 18.62 13.72 19.48 12.82 18.58 L5.42 11.18 C4.52 10.28 5.38 8.8 6.62 9.08 L8.75 9.58 L11.18 7.15 L11.92 4.42 C12.28 3.12 13.9 2.7 14.85 3.65 Z")
        strokePath("M9.3 14.7 L4.4 19.6", width = 2.45f)
    } }
    val SortSolid: ImageVector by lazy { svgIcon("SortSolid") {
        fillPath("M4.6 5.6 H19.4 A1.4 1.4 0 0 1 20.8 7 A1.4 1.4 0 0 1 19.4 8.4 H4.6 A1.4 1.4 0 0 1 3.2 7 A1.4 1.4 0 0 1 4.6 5.6 Z")
        fillPath("M7.2 10.6 H16.8 A1.4 1.4 0 0 1 18.2 12 A1.4 1.4 0 0 1 16.8 13.4 H7.2 A1.4 1.4 0 0 1 5.8 12 A1.4 1.4 0 0 1 7.2 10.6 Z")
        fillPath("M10 15.6 H14 A1.4 1.4 0 0 1 15.4 17 A1.4 1.4 0 0 1 14 18.4 H10 A1.4 1.4 0 0 1 8.6 17 A1.4 1.4 0 0 1 10 15.6 Z")
    } }
    val HistorySolid: ImageVector by lazy { svgIcon("HistorySolid") {
        strokePath("M4.35 9.3 C5.48 5.95 8.55 3.65 12.1 3.65 C16.72 3.65 20.4 7.38 20.4 12 C20.4 16.62 16.72 20.35 12.1 20.35 C8.5 20.35 5.45 18.08 4.32 14.75", width = 2.45f)
        fillPath("M3.15 5.85 C3.15 5.12 4.02 4.75 4.55 5.25 L7.65 8.2 C8.15 8.68 7.82 9.52 7.12 9.55 L3.95 9.7 C3.48 9.72 3.1 9.35 3.12 8.88 L3.15 5.85 Z")
        strokePath("M12 7.8 V12.2 L15.1 14", width = 2.45f)
    } }
    val ChartTrendingSolid: ImageVector by lazy { svgIcon("ChartTrendingSolid") {
        strokePath("M3.8 16.8 L8.8 11.8 C9.35 11.25 10.25 11.25 10.8 11.8 L12.7 13.7 C13.25 14.25 14.15 14.25 14.7 13.7 L18.4 10", width = 2.45f)
        fillPath("M14.75 7.45 H19.8 C20.46 7.45 21 7.99 21 8.65 V13.7 C21 14.42 20.12 14.78 19.62 14.28 L14.18 8.84 C13.68 8.34 14.04 7.45 14.75 7.45 Z")
    } }
    val FolderMusicSolid: ImageVector by lazy { svgIcon("FolderMusicSolid") {
        fillPath("M2.75 8.2 C2.75 5.92 4.6 4.08 6.88 4.08 H9.22 C10.22 4.08 11.16 4.55 11.75 5.35 L12.42 6.25 C12.72 6.65 13.18 6.88 13.68 6.88 H17.12 C19.4 6.88 21.25 8.72 21.25 11 V15.8 C21.25 18.08 19.4 19.92 17.12 19.92 H6.88 C4.6 19.92 2.75 18.08 2.75 15.8 V8.2 Z M15.55 9.52 C15.98 9.42 16.4 9.7 16.5 10.12 C16.6 10.55 16.32 10.98 15.9 11.08 L13.55 11.6 V15.15 C13.55 16.45 12.5 17.5 11.2 17.5 C9.9 17.5 8.85 16.45 8.85 15.15 C8.85 13.85 9.9 12.8 11.2 12.8 C11.48 12.8 11.75 12.85 12 12.95 V10.95 C12 10.55 12.28 10.2 12.68 10.12 L15.55 9.52 Z", evenOdd = true)
    } }
    val BackupExportSolid: ImageVector by lazy { svgIcon("BackupExportSolid") {
        strokePath("M4.2 14.6 V16.6 C4.2 18.42 5.68 19.9 7.5 19.9 H16.5 C18.32 19.9 19.8 18.42 19.8 16.6 V14.6", width = 2.45f)
        strokePath("M12 14.6 V7", width = 2.45f)
        fillPath("M11.15 3.65 C11.62 3.18 12.38 3.18 12.85 3.65 L16.35 7.15 C17.02 7.82 16.55 8.95 15.6 8.95 H8.4 C7.45 8.95 6.98 7.82 7.65 7.15 L11.15 3.65 Z")
    } }
    val RestoreImportSolid: ImageVector by lazy { svgIcon("RestoreImportSolid") {
        strokePath("M4.2 14.6 V16.6 C4.2 18.42 5.68 19.9 7.5 19.9 H16.5 C18.32 19.9 19.8 18.42 19.8 16.6 V14.6", width = 2.45f)
        strokePath("M12 4.2 V11.6", width = 2.45f)
        fillPath("M11.15 15.15 C11.62 15.62 12.38 15.62 12.85 15.15 L16.35 11.65 C17.02 10.98 16.55 9.85 15.6 9.85 H8.4 C7.45 9.85 6.98 10.98 7.65 11.65 L11.15 15.15 Z")
    } }
    val DragHandleSolid: ImageVector by lazy { svgIcon("DragHandleSolid") {
        fillPath("M5.65 7.6 H18.35 A1.45 1.45 0 0 1 19.8 9.05 A1.45 1.45 0 0 1 18.35 10.5 H5.65 A1.45 1.45 0 0 1 4.2 9.05 A1.45 1.45 0 0 1 5.65 7.6 Z")
        fillPath("M5.65 13.5 H18.35 A1.45 1.45 0 0 1 19.8 14.95 A1.45 1.45 0 0 1 18.35 16.4 H5.65 A1.45 1.45 0 0 1 4.2 14.95 A1.45 1.45 0 0 1 5.65 13.5 Z")
    } }
    val TranslateSolid: ImageVector by lazy { svgIcon("TranslateSolid") {
        strokePath("M4.2 6.6 H13.4", width = 2.45f)
        strokePath("M8.8 4.3 V6.6", width = 2.45f)
        strokePath("M11.6 6.6 C11.1 10.35 8.55 13.45 4.8 14.95", width = 2.45f)
        strokePath("M6.4 9.5 C7.75 11.4 9.65 13 11.9 14", width = 2.45f)
        strokePath("M12.6 19.4 L15.7 11.8 C15.95 11.2 16.85 11.2 17.1 11.8 L20.2 19.4", width = 2.45f)
        strokePath("M13.9 16.6 H18.9", width = 2.45f)
    } }
    val LanguageSolid: ImageVector by lazy { svgIcon("LanguageSolid") {
        fillPath("M2.8 8.5 C2.8 5.74 5.04 3.5 7.8 3.5 H11.1 C13.86 3.5 16.1 5.74 16.1 8.5 V9.5 C16.1 12.26 13.86 14.5 11.1 14.5 H7.8 C5.04 14.5 2.8 12.26 2.8 9.5 V8.5 Z M6.9 8.15 C6.42 8.15 6.02 8.55 6.02 9.03 C6.02 9.51 6.42 9.91 6.9 9.91 H12 C12.48 9.91 12.88 9.51 12.88 9.03 C12.88 8.55 12.48 8.15 12 8.15 H6.9 Z", evenOdd = true)
        fillPath("M17.55 9.8 C19.65 10.22 21.2 12.08 21.2 14.3 V15.5 C21.2 18.26 18.96 20.5 16.2 20.5 H12.9 C10.45 20.5 8.42 18.75 7.98 16.42 C8 16.2 8.18 16 8.4 16 H11.5 C14.78 16 17.45 13.38 17.55 10.12 V9.8 Z")
    } }
    val FontTypographySolid: ImageVector by lazy { svgIcon("FontTypographySolid") {
        strokePath("M3.9 18.4 L8 6.1 C8.25 5.4 9.25 5.4 9.5 6.1 L13.6 18.4", width = 2.45f)
        strokePath("M5.6 14.6 H11.9", width = 2.45f)
        strokePath("M14.65 15.5 A2.85 2.85 0 1 0 20.35 15.5 A2.85 2.85 0 1 0 14.65 15.5 Z", width = 2.45f)
        strokePath("M20.35 12.65 V18.35", width = 2.45f)
    } }
    val ThemeModeSolid: ImageVector by lazy { svgIcon("ThemeModeSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M12 4.35 A7.65 7.65 0 0 0 12 19.65 V4.35 Z", evenOdd = true)
    } }
    val InfoSolid: ImageVector by lazy { svgIcon("InfoSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M12 6.7 A1.25 1.25 0 1 0 12 9.2 A1.25 1.25 0 1 0 12 6.7 Z M12 10.65 C11.45 10.65 11 11.1 11 11.65 V16.25 C11 16.8 11.45 17.25 12 17.25 C12.55 17.25 13 16.8 13 16.25 V11.65 C13 11.1 12.55 10.65 12 10.65 Z", evenOdd = true)
    } }
    val PublicGlobeSolid: ImageVector by lazy { svgIcon("PublicGlobeSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M12 4.1 C10.55 5.45 9.55 8.15 9.42 11.15 H14.58 C14.45 8.15 13.45 5.45 12 4.1 Z M7.68 11.15 C7.8 8.38 8.58 5.95 9.8 4.42 C6.88 5.28 4.65 7.92 4.28 11.15 H7.68 Z M4.28 12.85 C4.65 16.08 6.88 18.72 9.8 19.58 C8.58 18.05 7.8 15.62 7.68 12.85 H4.28 Z M9.42 12.85 C9.55 15.85 10.55 18.55 12 19.9 C13.45 18.55 14.45 15.85 14.58 12.85 H9.42 Z M16.32 12.85 C16.2 15.62 15.42 18.05 14.2 19.58 C17.12 18.72 19.35 16.08 19.72 12.85 H16.32 Z M19.72 11.15 C19.35 7.92 17.12 5.28 14.2 4.42 C15.42 5.95 16.2 8.38 16.32 11.15 H19.72 Z", evenOdd = true)
    } }
    val SyncSolid: ImageVector by lazy { svgIcon("SyncSolid") {
        strokePath("M19.15 7.65 C17.72 5.25 15.05 3.7 12 3.7 C7.85 3.7 4.45 6.75 3.85 10.75", width = 2.45f)
        fillPath("M20.65 4.55 C20.65 3.82 19.78 3.46 19.25 3.96 L16.25 6.85 C15.75 7.32 16.08 8.18 16.78 8.2 L19.88 8.32 C20.35 8.34 20.72 7.96 20.7 7.48 L20.65 4.55 Z")
        strokePath("M4.85 16.35 C6.28 18.75 8.95 20.3 12 20.3 C16.15 20.3 19.55 17.25 20.15 13.25", width = 2.45f)
        fillPath("M3.35 19.45 C3.35 20.18 4.22 20.54 4.75 20.04 L7.75 17.15 C8.25 16.68 7.92 15.82 7.22 15.8 L4.12 15.68 C3.65 15.66 3.28 16.04 3.3 16.52 L3.35 19.45 Z")
    } }
    val LogoutSolid: ImageVector by lazy { svgIcon("LogoutSolid") {
        strokePath("M13 4.3 H8.1 C5.95 4.3 4.2 6.05 4.2 8.2 V15.8 C4.2 17.95 5.95 19.7 8.1 19.7 H13", width = 2.45f)
        strokePath("M10.2 12 H17.2", width = 2.45f)
        fillPath("M20.55 11.15 C21.02 11.62 21.02 12.38 20.55 12.85 L17.15 16.25 C16.48 16.92 15.35 16.45 15.35 15.5 V8.5 C15.35 7.55 16.48 7.08 17.15 7.75 L20.55 11.15 Z")
    } }
    val SystemUpdateSolid: ImageVector by lazy { svgIcon("SystemUpdateSolid") {
        fillPath("M12 2.25 A9.75 9.75 0 1 0 12 21.75 A9.75 9.75 0 1 0 12 2.25 Z M11.25 7.3 C11.66 6.89 12.34 6.89 12.75 7.3 L16.15 10.7 C16.56 11.11 16.56 11.78 16.15 12.19 C15.74 12.6 15.07 12.6 14.66 12.19 L13.05 10.58 V16.1 C13.05 16.68 12.58 17.15 12 17.15 C11.42 17.15 10.95 16.68 10.95 16.1 V10.58 L9.34 12.19 C8.93 12.6 8.26 12.6 7.85 12.19 C7.44 11.78 7.44 11.11 7.85 10.7 L11.25 7.3 Z", evenOdd = true)
    } }
    val BugReportSolid: ImageVector by lazy { svgIcon("BugReportSolid") {
        fillPath("M8.85 7.8 C8.95 5.82 10.32 4.55 12 4.55 C13.68 4.55 15.05 5.82 15.15 7.8 C16.55 8.55 17.5 10.02 17.5 11.75 V14.8 C17.5 17.85 15.05 20.3 12 20.3 C8.95 20.3 6.5 17.85 6.5 14.8 V11.75 C6.5 10.02 7.45 8.55 8.85 7.8 Z M12 10.65 C11.5 10.65 11.1 11.05 11.1 11.55 V16.15 C11.1 16.65 11.5 17.05 12 17.05 C12.5 17.05 12.9 16.65 12.9 16.15 V11.55 C12.9 11.05 12.5 10.65 12 10.65 Z", evenOdd = true)
        strokePath("M9.5 5.3 L8 3.7 M14.5 5.3 L16 3.7 M6.8 11.4 H4.1 M6.6 14.4 H3.9 M7.4 17.3 L4.9 18.8 M17.2 11.4 H19.9 M17.4 14.4 H20.1 M16.6 17.3 L19.1 18.8", width = 2.1f)
    } }
    val LightbulbSolid: ImageVector by lazy { svgIcon("LightbulbSolid") {
        fillPath("M12 2.2 C8.42 2.2 5.52 5.08 5.52 8.62 C5.52 10.18 6.1 11.62 7.08 12.75 C7.72 13.48 8.22 14.2 8.22 15.02 V16 C8.22 17.22 9.2 18.2 10.42 18.2 H13.58 C14.8 18.2 15.78 17.22 15.78 16 V15.02 C15.78 14.2 16.28 13.48 16.92 12.75 C17.9 11.62 18.48 10.18 18.48 8.62 C18.48 5.08 15.58 2.2 12 2.2 Z M9.25 7.45 C9.68 6.42 10.75 5.72 12 5.72 C12.48 5.72 12.88 6.12 12.88 6.6 C12.88 7.08 12.48 7.48 12 7.48 C11.45 7.48 11 7.78 10.82 8.22 C10.64 8.66 10.12 8.86 9.68 8.68 C9.24 8.5 9.07 7.89 9.25 7.45 Z", evenOdd = true)
        fillPath("M10.2 19.4 H13.8 A1.1 1.1 0 0 1 14.9 20.5 A1.1 1.1 0 0 1 13.8 21.6 H10.2 A1.1 1.1 0 0 1 9.1 20.5 A1.1 1.1 0 0 1 10.2 19.4 Z")
    } }
    val ArrowBackSolid: ImageVector by lazy { svgIcon("ArrowBackSolid", autoMirror = true) {
        strokePath("M19.6 12 H7.8", width = 2.45f)
        fillPath("M3.85 11.12 C3.38 11.6 3.38 12.4 3.85 12.88 L8.95 17.98 C9.68 18.7 10.9 18.18 10.9 17.15 V6.85 C10.9 5.82 9.68 5.3 8.95 6.02 L3.85 11.12 Z")
    } }
    val CloseSolid: ImageVector by lazy { svgIcon("CloseSolid") {
        strokePath("M6.2 6.2 L17.8 17.8", width = 2.65f)
        strokePath("M17.8 6.2 L6.2 17.8", width = 2.65f)
    } }
    val ChevronRightSolid: ImageVector by lazy { svgIcon("ChevronRightSolid") {
        strokePath("M9.2 5.8 L15.4 12 L9.2 18.2", width = 2.65f)
    } }
    val ChevronUpSolid: ImageVector by lazy { svgIcon("ChevronUpSolid") {
        strokePath("M5.8 14.8 L12 8.6 L18.2 14.8", width = 2.65f)
    } }
    val ChevronDownSolid: ImageVector by lazy { svgIcon("ChevronDownSolid") {
        strokePath("M5.8 9.2 L12 15.4 L18.2 9.2", width = 2.65f)
    } }
    val MoreVertSolid: ImageVector by lazy { svgIcon("MoreVertSolid") {
        fillPath("M9.8 5.5 A2.2 2.2 0 1 0 14.2 5.5 A2.2 2.2 0 1 0 9.8 5.5 Z")
        fillPath("M9.8 12 A2.2 2.2 0 1 0 14.2 12 A2.2 2.2 0 1 0 9.8 12 Z")
        fillPath("M9.8 18.5 A2.2 2.2 0 1 0 14.2 18.5 A2.2 2.2 0 1 0 9.8 18.5 Z")
    } }
    val RefreshSolid: ImageVector by lazy { svgIcon("RefreshSolid") {
        strokePath("M19.65 9.3 C18.52 5.95 15.45 3.65 11.9 3.65 C7.28 3.65 3.6 7.38 3.6 12 C3.6 16.62 7.28 20.35 11.9 20.35 C15.5 20.35 18.55 18.08 19.68 14.75", width = 2.45f)
        fillPath("M20.85 5.85 C20.85 5.12 19.98 4.75 19.45 5.25 L16.35 8.2 C15.85 8.68 16.18 9.52 16.88 9.55 L20.05 9.7 C20.52 9.72 20.9 9.35 20.88 8.88 L20.85 5.85 Z")
    } }
    val AddSolid: ImageVector by lazy { svgIcon("AddSolid") {
        strokePath("M12 4.8 V19.2", width = 2.65f)
        strokePath("M4.8 12 H19.2", width = 2.65f)
    } }
    val EditSolid: ImageVector by lazy { svgIcon("EditSolid") {
        fillPath("M14.55 3.95 C15.32 3.18 16.58 3.18 17.35 3.95 L20.05 6.65 C20.82 7.42 20.82 8.68 20.05 9.45 L18.55 10.95 L13.05 5.45 L14.55 3.95 Z")
        fillPath("M11.75 6.75 L17.25 12.25 L9.95 19.55 C9.48 20.02 8.88 20.32 8.22 20.44 L4.45 21.1 C3.58 21.25 2.75 20.42 2.9 19.55 L3.56 15.78 C3.68 15.12 3.98 14.52 4.45 14.05 L11.75 6.75 Z")
    } }
    val DeleteSolid: ImageVector by lazy { svgIcon("DeleteSolid") {
        fillPath("M8.4 5.4 C8.4 4.02 9.52 2.9 10.9 2.9 H13.1 C14.48 2.9 15.6 4.02 15.6 5.4 V6 H19.3 C19.95 6 20.45 6.52 20.45 7.15 C20.45 7.78 19.95 8.3 19.3 8.3 H4.7 C4.05 8.3 3.55 7.78 3.55 7.15 C3.55 6.52 4.05 6 4.7 6 H8.4 V5.4 Z M10.4 6 H13.6 V5.4 C13.6 5.12 13.38 4.9 13.1 4.9 H10.9 C10.62 4.9 10.4 5.12 10.4 5.4 V6 Z")
        fillPath("M5.75 9.6 H18.25 L17.55 17.75 C17.38 19.65 15.78 21.1 13.88 21.1 H10.12 C8.22 21.1 6.62 19.65 6.45 17.75 L5.75 9.6 Z M10.15 11.7 C9.65 11.7 9.25 12.1 9.25 12.6 V16.6 C9.25 17.1 9.65 17.5 10.15 17.5 C10.65 17.5 11.05 17.1 11.05 16.6 V12.6 C11.05 12.1 10.65 11.7 10.15 11.7 Z M13.85 11.7 C13.35 11.7 12.95 12.1 12.95 12.6 V16.6 C12.95 17.1 13.35 17.5 13.85 17.5 C14.35 17.5 14.75 17.1 14.75 16.6 V12.6 C14.75 12.1 14.35 11.7 13.85 11.7 Z", evenOdd = true)
    } }
    val CopySolid: ImageVector by lazy { svgIcon("CopySolid") {
        fillPath("M11.8 7.8 H16.8 A4 4 0 0 1 20.8 11.8 V16.8 A4 4 0 0 1 16.8 20.8 H11.8 A4 4 0 0 1 7.8 16.8 V11.8 A4 4 0 0 1 11.8 7.8 Z")
        fillPath("M7.2 3.2 H12.2 C14.32 3.2 16.05 4.82 16.22 6.88 H11.8 C9.04 6.88 6.88 9.04 6.88 11.8 V16.22 C4.82 16.05 3.2 14.32 3.2 12.2 V7.2 C3.2 4.99 4.99 3.2 7.2 3.2 Z")
    } }
    val CheckSolid: ImageVector by lazy { svgIcon("CheckSolid") {
        strokePath("M4.8 12.6 L9.6 17.4 L19.2 7", width = 2.75f)
    } }
    val LinkSolid: ImageVector by lazy { svgIcon("LinkSolid") {
        strokePath("M10.2 13.8 L13.8 10.2", width = 2.45f)
        strokePath("M13.8 15.6 L11.7 17.7 C10.05 19.35 7.35 19.35 5.7 17.7 C4.05 16.05 4.05 13.35 5.7 11.7 L7.8 9.6", width = 2.45f)
        strokePath("M10.2 8.4 L12.3 6.3 C13.95 4.65 16.65 4.65 18.3 6.3 C19.95 7.95 19.95 10.65 18.3 12.3 L16.2 14.4", width = 2.45f)
    } }
    val ShareSolid: ImageVector by lazy { svgIcon("ShareSolid") {
        fillPath("M13.85 6.4 A3.35 3.35 0 1 0 20.55 6.4 A3.35 3.35 0 1 0 13.85 6.4 Z")
        fillPath("M3.45 12 A3.35 3.35 0 1 0 10.15 12 A3.35 3.35 0 1 0 3.45 12 Z")
        fillPath("M13.85 17.6 A3.35 3.35 0 1 0 20.55 17.6 A3.35 3.35 0 1 0 13.85 17.6 Z")
        strokePath("M9.2 10.7 L14.8 7.7", width = 2.45f)
        strokePath("M9.2 13.3 L14.8 16.3", width = 2.45f)
    } }
    val MorningSolid: ImageVector by lazy { svgIcon("MorningSolid") {
        fillPath("M6.2 17.6 C6.2 14.4 8.8 11.8 12 11.8 C15.2 11.8 17.8 14.4 17.8 17.6 H6.2 Z")
        strokePath("M3.6 17.6 H20.4", width = 2.45f)
        strokePath("M12 4.8 V7.8 M6.4 7.9 L8.2 9.7 M17.6 7.9 L15.8 9.7 M3.8 13.4 L5.6 14 M20.2 13.4 L18.4 14", width = 2.45f)
    } }
    val AfternoonSolid: ImageVector by lazy { svgIcon("AfternoonSolid") {
        fillPath("M7.05 12 A4.95 4.95 0 1 0 16.95 12 A4.95 4.95 0 1 0 7.05 12 Z")
        strokePath("M12 3.5 V4.8 M12 19.2 V20.5 M3.5 12 H4.8 M19.2 12 H20.5", width = 2.45f)
        strokePath("M6 6 L7 7 M17 17 L18 18 M18 6 L17 7 M7 17 L6 18", width = 2.45f)
    } }
    val EveningSolid: ImageVector by lazy { svgIcon("EveningSolid") {
        fillPath("M6.6 12.2 C6.6 9.22 9.02 6.8 12 6.8 C14.98 6.8 17.4 9.22 17.4 12.2 H6.6 Z")
        strokePath("M3.8 14.6 H20.2", width = 2.45f)
        strokePath("M6.2 17.8 H17.8", width = 2.45f)
        strokePath("M9.4 20.6 H14.6", width = 2.45f)
    } }
    val NightSolid: ImageVector by lazy { svgIcon("NightSolid") {
        fillPath("M19.35 15.1 C18.08 18.38 14.92 20.65 11.22 20.65 C6.52 20.65 2.75 16.88 2.75 12.18 C2.75 8.48 5.02 5.32 8.3 4.05 C9.22 3.7 10.08 4.6 9.72 5.52 C9.35 6.48 9.25 7.58 9.45 8.72 C9.88 11.38 12.02 13.52 14.68 13.95 C15.82 14.15 16.92 14.05 17.88 13.68 C18.8 13.32 19.7 14.18 19.35 15.1 Z")
        fillPath("M17 3.35 C17.28 5.52 18.28 6.52 20.45 6.8 C18.28 7.08 17.28 8.08 17 10.25 C16.72 8.08 15.72 7.08 13.55 6.8 C15.72 6.52 16.72 5.52 17 3.35 Z")
    } }
    val SessionSolid: ImageVector by lazy { svgIcon("SessionSolid") {
        fillPath("M9.65 12 A2.35 2.35 0 1 0 14.35 12 A2.35 2.35 0 1 0 9.65 12 Z")
        strokePath("M15.66 8.59 A5 5 0 0 1 15.66 15.41", width = 2.35f)
        strokePath("M8.34 15.41 A5 5 0 0 1 8.34 8.59", width = 2.35f)
        strokePath("M17.73 5.86 A8.4 8.4 0 0 1 17.73 18.14", width = 2.35f)
        strokePath("M6.27 18.14 A8.4 8.4 0 0 1 6.27 5.86", width = 2.35f)
    } }
    val ViewListSolid: ImageVector by lazy { svgIcon("ViewListSolid") {
        strokePath("M8.8 6.8 H19.6", width = 2.45f)
        strokePath("M8.8 12 H19.6", width = 2.45f)
        strokePath("M8.8 17.2 H19.6", width = 2.45f)
        fillPath("M3.4 6.8 A1.45 1.45 0 1 0 6.3 6.8 A1.45 1.45 0 1 0 3.4 6.8 Z")
        fillPath("M3.4 12 A1.45 1.45 0 1 0 6.3 12 A1.45 1.45 0 1 0 3.4 12 Z")
        fillPath("M3.4 17.2 A1.45 1.45 0 1 0 6.3 17.2 A1.45 1.45 0 1 0 3.4 17.2 Z")
    } }
    val ViewGridSolid: ImageVector by lazy { svgIcon("ViewGridSolid") {
        fillPath("M5.6 3.6 H9.2 A2 2 0 0 1 11.2 5.6 V9.2 A2 2 0 0 1 9.2 11.2 H5.6 A2 2 0 0 1 3.6 9.2 V5.6 A2 2 0 0 1 5.6 3.6 Z")
        fillPath("M14.8 3.6 H18.4 A2 2 0 0 1 20.4 5.6 V9.2 A2 2 0 0 1 18.4 11.2 H14.8 A2 2 0 0 1 12.8 9.2 V5.6 A2 2 0 0 1 14.8 3.6 Z")
        fillPath("M5.6 12.8 H9.2 A2 2 0 0 1 11.2 14.8 V18.4 A2 2 0 0 1 9.2 20.4 H5.6 A2 2 0 0 1 3.6 18.4 V14.8 A2 2 0 0 1 5.6 12.8 Z")
        fillPath("M14.8 12.8 H18.4 A2 2 0 0 1 20.4 14.8 V18.4 A2 2 0 0 1 18.4 20.4 H14.8 A2 2 0 0 1 12.8 18.4 V14.8 A2 2 0 0 1 14.8 12.8 Z")
    } }

    // ===========================================================================
    // Default & Backward-Compatible Aliases
    // ===========================================================================
    val Home: ImageVector get() = HomeLine
    val Library: ImageVector get() = LibraryLine
    val Search: ImageVector get() = SearchLine
    val Settings: ImageVector get() = SettingsLine
    val Explore: ImageVector get() = ExploreLine
    val Play: ImageVector get() = PlaySolid
    val Pause: ImageVector get() = PauseSolid
    val SkipPrevious: ImageVector get() = SkipPreviousLine
    val SkipNext: ImageVector get() = SkipNextLine
    val Shuffle: ImageVector get() = ShuffleLine
    val Repeat: ImageVector get() = RepeatLine
    val RepeatOne: ImageVector get() = RepeatOneLine
    val Favorite: ImageVector get() = FavoriteLine
    val Lyrics: ImageVector get() = LyricsLine
    val QueueMusic: ImageVector get() = QueueMusicLine
    val AudioControls: ImageVector get() = AudioControlsLine
    val Equalizer: ImageVector get() = EqualizerLine
    val VolumeNormalize: ImageVector get() = VolumeNormalizeLine
    val AudioQuality: ImageVector get() = AudioQualityLine
    val SleepTimer: ImageVector get() = SleepTimerLine
    val Headphones: ImageVector get() = HeadphonesLine
    val Bluetooth: ImageVector get() = BluetoothLine
    val Speaker: ImageVector get() = SpeakerLine
    val VinylDisc: ImageVector get() = VinylDiscLine
    val MusicNote: ImageVector get() = MusicNoteLine
    val Album: ImageVector get() = AlbumLine
    val Person: ImageVector get() = PersonLine
    val PlaylistAdd: ImageVector get() = PlaylistAddLine
    val Pin: ImageVector get() = PinLine
    val Sort: ImageVector get() = SortLine
    val History: ImageVector get() = HistoryLine
    val ChartTrending: ImageVector get() = ChartTrendingLine
    val FolderMusic: ImageVector get() = FolderMusicLine
    val BackupExport: ImageVector get() = BackupExportLine
    val RestoreImport: ImageVector get() = RestoreImportLine
    val DragHandle: ImageVector get() = DragHandleLine
    val Translate: ImageVector get() = TranslateLine
    val Language: ImageVector get() = LanguageLine
    val FontTypography: ImageVector get() = FontTypographyLine
    val ThemeMode: ImageVector get() = ThemeModeLine
    val Info: ImageVector get() = InfoLine
    val PublicGlobe: ImageVector get() = PublicGlobeLine
    val Sync: ImageVector get() = SyncLine
    val Logout: ImageVector get() = LogoutLine
    val SystemUpdate: ImageVector get() = SystemUpdateLine
    val BugReport: ImageVector get() = BugReportLine
    val Lightbulb: ImageVector get() = LightbulbLine
    val ArrowBack: ImageVector get() = ArrowBackLine
    val Close: ImageVector get() = CloseLine
    val ChevronRight: ImageVector get() = ChevronRightLine
    val ChevronUp: ImageVector get() = ChevronUpLine
    val ChevronDown: ImageVector get() = ChevronDownLine
    val MoreVert: ImageVector get() = MoreVertSolid
    val Refresh: ImageVector get() = RefreshLine
    val Add: ImageVector get() = AddLine
    val Edit: ImageVector get() = EditLine
    val Delete: ImageVector get() = DeleteLine
    val Copy: ImageVector get() = CopyLine
    val Check: ImageVector get() = CheckLine
    val ViewList: ImageVector get() = ViewListLine
    val ViewGrid: ImageVector get() = ViewGridLine
    val Link: ImageVector get() = LinkLine
    val Share: ImageVector get() = ShareLine
    val Morning: ImageVector get() = MorningLine
    val Afternoon: ImageVector get() = AfternoonLine
    val Evening: ImageVector get() = EveningLine
    val Night: ImageVector get() = NightLine
    val Session: ImageVector get() = SessionLine
    val FavoriteOutline: ImageVector get() = FavoriteLine
    val FavoriteFilled: ImageVector get() = FavoriteSolid
    val Public: ImageVector get() = PublicGlobeLine
    val PublicLine: ImageVector get() = PublicGlobeLine
    val PublicSolid: ImageVector get() = PublicGlobeSolid

    // ===========================================================================
    // Dual-State Icon Registry (65 + Public alias)
    // ===========================================================================
    object Dual {
        val Home: DualStateIcon by lazy { DualStateIcon(HomeLine, HomeSolid) }
        val Library: DualStateIcon by lazy { DualStateIcon(LibraryLine, LibrarySolid) }
        val Search: DualStateIcon by lazy { DualStateIcon(SearchLine, SearchSolid) }
        val Settings: DualStateIcon by lazy { DualStateIcon(SettingsLine, SettingsSolid) }
        val Explore: DualStateIcon by lazy { DualStateIcon(ExploreLine, ExploreSolid) }
        val Play: DualStateIcon by lazy { DualStateIcon(PlayLine, PlaySolid) }
        val Pause: DualStateIcon by lazy { DualStateIcon(PauseLine, PauseSolid) }
        val SkipPrevious: DualStateIcon by lazy { DualStateIcon(SkipPreviousLine, SkipPreviousSolid) }
        val SkipNext: DualStateIcon by lazy { DualStateIcon(SkipNextLine, SkipNextSolid) }
        val Shuffle: DualStateIcon by lazy { DualStateIcon(ShuffleLine, ShuffleSolid) }
        val Repeat: DualStateIcon by lazy { DualStateIcon(RepeatLine, RepeatSolid) }
        val RepeatOne: DualStateIcon by lazy { DualStateIcon(RepeatOneLine, RepeatOneSolid) }
        val Favorite: DualStateIcon by lazy { DualStateIcon(FavoriteLine, FavoriteSolid) }
        val Lyrics: DualStateIcon by lazy { DualStateIcon(LyricsLine, LyricsSolid) }
        val QueueMusic: DualStateIcon by lazy { DualStateIcon(QueueMusicLine, QueueMusicSolid) }
        val AudioControls: DualStateIcon by lazy { DualStateIcon(AudioControlsLine, AudioControlsSolid) }
        val Equalizer: DualStateIcon by lazy { DualStateIcon(EqualizerLine, EqualizerSolid) }
        val VolumeNormalize: DualStateIcon by lazy { DualStateIcon(VolumeNormalizeLine, VolumeNormalizeSolid) }
        val AudioQuality: DualStateIcon by lazy { DualStateIcon(AudioQualityLine, AudioQualitySolid) }
        val SleepTimer: DualStateIcon by lazy { DualStateIcon(SleepTimerLine, SleepTimerSolid) }
        val Headphones: DualStateIcon by lazy { DualStateIcon(HeadphonesLine, HeadphonesSolid) }
        val Bluetooth: DualStateIcon by lazy { DualStateIcon(BluetoothLine, BluetoothSolid) }
        val Speaker: DualStateIcon by lazy { DualStateIcon(SpeakerLine, SpeakerSolid) }
        val VinylDisc: DualStateIcon by lazy { DualStateIcon(VinylDiscLine, VinylDiscSolid) }
        val MusicNote: DualStateIcon by lazy { DualStateIcon(MusicNoteLine, MusicNoteSolid) }
        val Album: DualStateIcon by lazy { DualStateIcon(AlbumLine, AlbumSolid) }
        val Person: DualStateIcon by lazy { DualStateIcon(PersonLine, PersonSolid) }
        val PlaylistAdd: DualStateIcon by lazy { DualStateIcon(PlaylistAddLine, PlaylistAddSolid) }
        val Pin: DualStateIcon by lazy { DualStateIcon(PinLine, PinSolid) }
        val Sort: DualStateIcon by lazy { DualStateIcon(SortLine, SortSolid) }
        val History: DualStateIcon by lazy { DualStateIcon(HistoryLine, HistorySolid) }
        val ChartTrending: DualStateIcon by lazy { DualStateIcon(ChartTrendingLine, ChartTrendingSolid) }
        val FolderMusic: DualStateIcon by lazy { DualStateIcon(FolderMusicLine, FolderMusicSolid) }
        val BackupExport: DualStateIcon by lazy { DualStateIcon(BackupExportLine, BackupExportSolid) }
        val RestoreImport: DualStateIcon by lazy { DualStateIcon(RestoreImportLine, RestoreImportSolid) }
        val DragHandle: DualStateIcon by lazy { DualStateIcon(DragHandleLine, DragHandleSolid) }
        val Translate: DualStateIcon by lazy { DualStateIcon(TranslateLine, TranslateSolid) }
        val Language: DualStateIcon by lazy { DualStateIcon(LanguageLine, LanguageSolid) }
        val FontTypography: DualStateIcon by lazy { DualStateIcon(FontTypographyLine, FontTypographySolid) }
        val ThemeMode: DualStateIcon by lazy { DualStateIcon(ThemeModeLine, ThemeModeSolid) }
        val Info: DualStateIcon by lazy { DualStateIcon(InfoLine, InfoSolid) }
        val PublicGlobe: DualStateIcon by lazy { DualStateIcon(PublicGlobeLine, PublicGlobeSolid) }
        val Sync: DualStateIcon by lazy { DualStateIcon(SyncLine, SyncSolid) }
        val Logout: DualStateIcon by lazy { DualStateIcon(LogoutLine, LogoutSolid) }
        val SystemUpdate: DualStateIcon by lazy { DualStateIcon(SystemUpdateLine, SystemUpdateSolid) }
        val BugReport: DualStateIcon by lazy { DualStateIcon(BugReportLine, BugReportSolid) }
        val Lightbulb: DualStateIcon by lazy { DualStateIcon(LightbulbLine, LightbulbSolid) }
        val ArrowBack: DualStateIcon by lazy { DualStateIcon(ArrowBackLine, ArrowBackSolid) }
        val Close: DualStateIcon by lazy { DualStateIcon(CloseLine, CloseSolid) }
        val ChevronRight: DualStateIcon by lazy { DualStateIcon(ChevronRightLine, ChevronRightSolid) }
        val ChevronUp: DualStateIcon by lazy { DualStateIcon(ChevronUpLine, ChevronUpSolid) }
        val ChevronDown: DualStateIcon by lazy { DualStateIcon(ChevronDownLine, ChevronDownSolid) }
        val MoreVert: DualStateIcon by lazy { DualStateIcon(MoreVertLine, MoreVertSolid) }
        val Refresh: DualStateIcon by lazy { DualStateIcon(RefreshLine, RefreshSolid) }
        val Add: DualStateIcon by lazy { DualStateIcon(AddLine, AddSolid) }
        val Edit: DualStateIcon by lazy { DualStateIcon(EditLine, EditSolid) }
        val Delete: DualStateIcon by lazy { DualStateIcon(DeleteLine, DeleteSolid) }
        val Copy: DualStateIcon by lazy { DualStateIcon(CopyLine, CopySolid) }
        val Check: DualStateIcon by lazy { DualStateIcon(CheckLine, CheckSolid) }
        val ViewList: DualStateIcon by lazy { DualStateIcon(ViewListLine, ViewListSolid) }
        val ViewGrid: DualStateIcon by lazy { DualStateIcon(ViewGridLine, ViewGridSolid) }
        val Link: DualStateIcon by lazy { DualStateIcon(LinkLine, LinkSolid) }
        val Share: DualStateIcon by lazy { DualStateIcon(ShareLine, ShareSolid) }
        val Morning: DualStateIcon by lazy { DualStateIcon(MorningLine, MorningSolid) }
        val Afternoon: DualStateIcon by lazy { DualStateIcon(AfternoonLine, AfternoonSolid) }
        val Evening: DualStateIcon by lazy { DualStateIcon(EveningLine, EveningSolid) }
        val Night: DualStateIcon by lazy { DualStateIcon(NightLine, NightSolid) }
        val Session: DualStateIcon by lazy { DualStateIcon(SessionLine, SessionSolid) }
        val Public: DualStateIcon by lazy { DualStateIcon(PublicGlobeLine, PublicGlobeSolid) }
    }
}

private const val defaultStrokeWidth = 1.85f
private val iconInk = SolidColor(Color.Black)

private fun svgIcon(
    name: String,
    autoMirror: Boolean = false,
    paths: ImageVector.Builder.() -> Unit
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    tintColor = Color.Black,
    autoMirror = autoMirror
).apply(paths).build()

private fun ImageVector.Builder.strokePath(
    data: String,
    width: Float = defaultStrokeWidth
) {
    addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        stroke = iconInk,
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    )
}

private fun ImageVector.Builder.fillPath(
    data: String,
    evenOdd: Boolean = false
) {
    addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
        fill = iconInk
    )
}

private fun ImageVector.Builder.svgPath(
    data: String,
    fill: Boolean = false,
    strokeWidth: Float = 0f,
    evenOdd: Boolean = false,
    strokeCap: StrokeCap = StrokeCap.Round,
    strokeJoin: StrokeJoin = StrokeJoin.Round,
    fillAlpha: Float = 1f,
    strokeAlpha: Float = 1f
) {
    addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
        fill = if (fill) iconInk else null,
        fillAlpha = fillAlpha,
        stroke = if (strokeWidth > 0f) iconInk else null,
        strokeAlpha = strokeAlpha,
        strokeLineWidth = strokeWidth,
        strokeLineCap = strokeCap,
        strokeLineJoin = strokeJoin
    )
}
