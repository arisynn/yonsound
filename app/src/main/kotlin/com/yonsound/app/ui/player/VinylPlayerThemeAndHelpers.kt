/**
 * Palette, context labels, panel state enum, and Ambient (AOD) window effect for [VinylNowPlayingScreen].
 *
 * Role: Holds [NowPlayingPanel], [BlueMistPlayerColors], [localizedRadioMoodLabel],
 * [resolvePlaybackContextLabel], and [AmbientWindowEffect].
 */
package com.yonsound.app.ui.player

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.PlaybackContextType
import com.yonsound.engine.api.RadioMood
import com.yonsound.engine.api.TrackItem
import java.util.Calendar

internal enum class NowPlayingPanel { NONE, QUEUE, LYRICS }

@Immutable
internal data class BlueMistPlayerColors(
    val bgTop: Color,
    val bgMid: Color,
    val bgBot: Color,
    val accent: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val pillBg: Color,
    val handleColor: Color,
    val waveTrack: Color
)

internal fun blueMistPlayerColors(isDark: Boolean): BlueMistPlayerColors = BlueMistPlayerColors(
    bgTop = if (isDark) YonsoundBrandColors.DarkBgCenter else YonsoundBrandColors.LightBgCenter,
    bgMid = if (isDark) Color(0xFF101B28) else YonsoundBrandColors.LightSurfaceVariant,
    bgBot = if (isDark) YonsoundBrandColors.DarkBg else Color(0xFFE3ECF3),
    accent = if (isDark) YonsoundBrandColors.DarkWaveFront else YonsoundBrandColors.SlateDark,
    onAccent = if (isDark) Color(0xFF0A1622) else Color.White,
    textPrimary = if (isDark) YonsoundBrandColors.DarkWordmark else YonsoundBrandColors.LightOnBg,
    textSecondary = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted else YonsoundBrandColors.LightOnSurfaceMuted,
    pillBg = if (isDark) YonsoundBrandColors.DarkWaveFront.copy(alpha = 0.12f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.09f),
    handleColor = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted.copy(alpha = 0.36f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.28f),
    waveTrack = if (isDark) YonsoundBrandColors.DarkOnSurfaceMuted.copy(alpha = 0.26f) else YonsoundBrandColors.SlateDark.copy(alpha = 0.22f)
)

internal fun localizedRadioMoodLabel(mood: RadioMood, strings: YonsoundStrings): String = when (mood) {
    RadioMood.MATCH -> strings.t("Seirama", "Match")
    RadioMood.CHILL -> strings.t("Santai", "Chill")
    RadioMood.UPBEAT -> strings.t("Energi", "Upbeat")
    RadioMood.TASTE_MIX -> strings.t("Mix Selera", "Taste Mix")
    RadioMood.DISCOVERY -> strings.t("Penemuan", "Discovery")
}

internal fun resolvePlaybackContextLabel(
    flags: EngineFlags,
    currentTrack: TrackItem?,
    strings: YonsoundStrings
): String {
    val cleanTitle = flags.playbackContextTitle?.trim()?.takeIf { it.isNotBlank() }

    if (flags.isRadioContinuation && cleanTitle != null) {
        return strings.radioForCollection(cleanTitle)
    }

    return when (flags.playbackContextType) {
        PlaybackContextType.PLAYLIST -> cleanTitle ?: strings.playlists
        PlaybackContextType.LIKED -> strings.liked
        PlaybackContextType.ALBUM -> cleanTitle
            ?: currentTrack?.album?.trim()?.takeIf { it.isNotBlank() }
            ?: strings.albums
        PlaybackContextType.ARTIST -> cleanTitle
            ?: currentTrack?.artist?.trim()?.takeIf { it.isNotBlank() }
            ?: strings.artists
        PlaybackContextType.MIX -> cleanTitle ?: strings.mixForYou
        PlaybackContextType.CHART -> cleanTitle ?: strings.globalCharts
        PlaybackContextType.SEARCH -> cleanTitle ?: strings.search
        PlaybackContextType.RECENT -> strings.recent
        PlaybackContextType.RADIO -> when (flags.radioMood) {
            RadioMood.CHILL -> strings.radioMoodChill
            RadioMood.UPBEAT -> strings.radioMoodUpbeat
            RadioMood.TASTE_MIX -> strings.radioMoodTaste
            RadioMood.DISCOVERY -> strings.radioMoodDiscovery
            RadioMood.MATCH -> when {
                cleanTitle != null -> {
                    if (cleanTitle.endsWith("Radio", ignoreCase = true) ||
                        cleanTitle.startsWith("Radio ", ignoreCase = true)
                    ) {
                        cleanTitle
                    } else {
                        strings.radioForTrack(cleanTitle)
                    }
                }
                currentTrack != null && flags.isArtistQueue -> strings.radioForArtist(currentTrack.artist)
                else -> strings.radioForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
            }
        }
    }
}

@Composable
internal fun AmbientWindowEffect() {
    val context = LocalContext.current
    val window = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull()?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val behavior = controller.systemBarsBehavior
        val keepScreenOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val wasKeepingScreenOn = window.attributes.flags and keepScreenOn != 0
        window.addFlags(keepScreenOn)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = behavior
            if (!wasKeepingScreenOn) window.clearFlags(keepScreenOn)
        }
    }
}
