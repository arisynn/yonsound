package com.yonsound.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.BuildConfig
import com.yonsound.app.state.CacheBreakdown
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.FontPreference
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.SplashStyle
import com.yonsound.app.ui.theme.ThemeMode
import com.yonsound.app.ui.theme.YonsoundBrandColors
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.rememberGlassPalette
import com.yonsound.engine.api.EngineFlags
import com.yonsound.engine.api.LocalAudioState
import com.yonsound.engine.api.OfflineDownloadState

/**
 * Focused Settings categories inspired by Mornye's Settings Places architecture.
 * Every existing YonSound option lives inside one clear, calm subpage with zero clutter.
 */
internal enum class SettingsPlace {
    APPEARANCE,
    AUDIO,
    LOCAL_MUSIC,
    DATA,
    NETWORK,
    ABOUT;

    fun title(strings: YonsoundStrings): String = when (this) {
        APPEARANCE -> strings.appearance
        AUDIO -> strings.t("Audio & Pemutaran", "Audio & Playback")
        LOCAL_MUSIC -> strings.localMusic
        DATA -> strings.t("Data & Cache", "Storage & Backup")
        NETWORK -> strings.t("Jaringan & Stream", "Network & Stream")
        ABOUT -> strings.t("Tentang & Privasi", "About & Privacy")
    }

    fun icon(): DualStateIcon = when (this) {
        APPEARANCE -> YonsoundIcons.Dual.ThemeMode
        AUDIO -> YonsoundIcons.Dual.AudioControls
        LOCAL_MUSIC -> YonsoundIcons.Dual.FolderMusic
        DATA -> YonsoundIcons.Dual.BackupExport
        NETWORK -> YonsoundIcons.Dual.PublicGlobe
        ABOUT -> YonsoundIcons.Dual.Info
    }
}

internal data class SettingsSearchEntry(
    val place: SettingsPlace,
    val titleId: String,
    val titleEn: String,
    val keywords: String
)

internal val SETTINGS_SEARCH_INDEX = listOf(
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Tema (Otomatis / Terang / Gelap)", "Theme (Auto / Light / Dark)", "theme dark light mode gelap terang otomatis"),
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Bahasa Aplikasi", "App Language", "language bahasa indonesia english"),
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Gaya Huruf / Font", "Font Style", "font typography huruf"),
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Animasi Pembuka (Splash)", "Opening Animation (Splash)", "splash karaoke belah dentum goresan poster gema reel animasi"),
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Layar Tetap Menyala (AOD)", "Always-On Dim (AOD)", "aod screen layar dim"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Kualitas Streaming", "Streaming Quality", "audio quality kualitas bitrate"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Putar Otomatis (Autoplay)", "Autoplay", "autoplay radio otomatis antrean queue"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Kecepatan Putar & Crossfade", "Playback Speed & Crossfade", "speed kecepatan crossfade gapless"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Lewati Hening & Normalisasi", "Skip Silence & Normalize", "skip silence hening normalize normalisasi volume loudness"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Equalizer 5-Band", "5-Band Equalizer", "eq equalizer bass treble preset"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Timer Tidur", "Sleep Timer", "sleep timer tidur fade"),
    SettingsSearchEntry(SettingsPlace.AUDIO, "Izin Notifikasi Media", "Media Notification Permission", "notification notifikasi lock screen layar kunci"),
    SettingsSearchEntry(SettingsPlace.LOCAL_MUSIC, "Musik Lokal & Folder", "Local Music & Folders", "local lokal folder flac mp3 m4a pindai scan"),
    SettingsSearchEntry(SettingsPlace.DATA, "Backup & Pulihkan (.yonsound)", "Backup & Restore (.yonsound)", "backup restore cadangan pulihkan export import"),
    SettingsSearchEntry(SettingsPlace.DATA, "Unduhan Offline & Kualitas", "Offline Downloads & Quality", "download unduhan offline wifi"),
    SettingsSearchEntry(SettingsPlace.DATA, "Cache Audio & Sampul", "Audio & Artwork Cache", "cache penyimpanan storage hapus bersihkan limit"),
    SettingsSearchEntry(SettingsPlace.NETWORK, "Status & Rute Streaming", "Streaming Status & Routes", "stream route rute sabr beta diagnostik"),
    SettingsSearchEntry(SettingsPlace.NETWORK, "Proxy (HTTP / SOCKS)", "Proxy (HTTP / SOCKS)", "proxy host port socks http jaringan network"),
    SettingsSearchEntry(SettingsPlace.ABOUT, "Analitik Anonim (Pulse)", "Anonymous Pulse", "privacy privasi pulse anonim"),
    SettingsSearchEntry(SettingsPlace.ABOUT, "Cek Pembaruan", "Check for Updates", "update pembaruan versi version"),
    SettingsSearchEntry(SettingsPlace.ABOUT, "Dukung & Laporkan Bug", "Support & Bug Report", "support dukung bug feature github"),
    SettingsSearchEntry(SettingsPlace.ABOUT, "Lisensi Open Source", "Open Source Licenses", "license lisensi open source rhino")
)

/**
 * Pure-JVM filter across [SETTINGS_SEARCH_INDEX] matching localized title, English/Indonesian
 * fallback title, or keyword tokens.
 */
internal fun filterSettingsSearch(
    query: String,
    entries: List<SettingsSearchEntry> = SETTINGS_SEARCH_INDEX
): List<SettingsSearchEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return entries.filter { entry ->
        entry.titleId.lowercase().contains(needle) ||
            entry.titleEn.lowercase().contains(needle) ||
            entry.keywords.contains(needle)
    }
}

@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.fillBase)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedDualStateIcon(
            icon = YonsoundIcons.Dual.Search,
            active = query.isNotBlank(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = strings.t("Cari pengaturan…", "Search settings…"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onDone() }, onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(32.dp)
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.Close,
                    active = false,
                    contentDescription = strings.clear,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
internal fun SettingsHubGrid(
    facts: Map<SettingsPlace, String>,
    onSelectPlace: (SettingsPlace) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    val rows = remember { SettingsPlace.entries.chunked(2) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { place ->
                    SettingsPlaceTile(
                        title = place.title(strings),
                        fact = facts[place].orEmpty(),
                        icon = place.icon(),
                        onClick = { onSelectPlace(place) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SettingsPlaceTile(
    title: String,
    fact: String,
    icon: DualStateIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberGlassPalette()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    val badgeBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (palette.isDark) 0.55f else 0.78f)
    val badgeTint = MaterialTheme.colorScheme.primary

    PastelClickableSurface(
        onClick = onClick,
        interactionSource = interaction,
        shape = shape,
        color = palette.fillBase,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(0.85.dp, palette.borderColor),
        pressedScale = 0.96f,
        hapticOnTap = true,
        contentAlignment = Alignment.TopStart,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    PressableDualStateIcon(
                        icon = icon,
                        active = true,
                        interactionSource = interaction,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.ChevronRight,
                    active = false,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = fact,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun SettingsSearchResultsCard(
    results: List<SettingsSearchEntry>,
    onSelectPlace: (SettingsPlace) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalYonsoundStrings.current
    if (results.isEmpty()) {
        SettingsGroupCard(modifier = modifier) {
            Text(
                text = strings.t(
                    "Tidak ada pengaturan yang cocok.",
                    "No matching settings found."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
            )
        }
        return
    }
    SettingsGroupCard(modifier = modifier) {
        results.forEachIndexed { index, entry ->
            if (index > 0) SettingsInsetDivider()
            val interaction = remember { MutableInteractionSource() }
            PastelClickableSurface(
                onClick = { onSelectPlace(entry.place) },
                interactionSource = interaction,
                shape = RoundedCornerShape(0.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                pressedScale = 0.99f,
                hapticOnTap = true,
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedDualStateIcon(
                            icon = entry.place.icon(),
                            active = false,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (strings.isIndonesian) entry.titleId else entry.titleEn,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = entry.place.title(strings),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AnimatedDualStateIcon(
                        icon = YonsoundIcons.Dual.ChevronRight,
                        active = false,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Live Blue Mist visual hero banner rendered at the top of each Settings subpage
 * ("Settings you can see" — reflects the user's real live state and offers a direct 1-tap action).
 */
@Composable
internal fun SettingsPlaceVisualHero(
    place: SettingsPlace,
    themeMode: ThemeMode,
    fontPreference: FontPreference,
    splashStyle: SplashStyle,
    flags: EngineFlags,
    localAudioState: LocalAudioState,
    offlineDownloadState: OfflineDownloadState,
    cacheSizeBytes: Long,
    cacheBreakdown: CacheBreakdown,
    proxyEnabled: Boolean,
    healthyRouteCount: Int,
    totalRouteCount: Int,
    checkingUpdate: Boolean,
    onCycleTheme: () -> Unit,
    onPreviewSplash: () -> Unit,
    onRescanLocal: () -> Unit,
    onClearCache: () -> Unit,
    onRefreshRoutes: () -> Unit,
    onCheckUpdates: (() -> Unit)?
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(26.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = primary.copy(alpha = 0.14f),
                spotColor = primary.copy(alpha = 0.14f)
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = if (palette.isDark) {
                        listOf(
                            YonsoundBrandColors.PastelDarkElevated,
                            YonsoundBrandColors.DarkSurfaceVariant.copy(alpha = 0.85f)
                        )
                    } else {
                        listOf(
                            YonsoundBrandColors.PastelLightElevated,
                            YonsoundBrandColors.LightSurfaceVariant.copy(alpha = 0.88f)
                        )
                    }
                )
            )
            .border(0.85.dp, palette.borderColor.copy(alpha = 0.65f), shape)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        when (place) {
            SettingsPlace.APPEARANCE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Miniature Blue Mist Sleeve & Peeking Vinyl preview window
                    Canvas(modifier = Modifier.size(width = 74.dp, height = 58.dp)) {
                        val discR = size.height * 0.44f
                        val discC = Offset(size.width - discR - 2.dp.toPx(), size.height / 2f)
                        drawCircle(color = Color(0xFF17202B), radius = discR, center = discC)
                        drawCircle(
                            color = YonsoundBrandColors.IceTint.copy(alpha = 0.18f),
                            radius = discR * 0.72f,
                            center = discC,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(color = primary, radius = discR * 0.34f, center = discC)
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                listOf(primary, YonsoundBrandColors.SteelMid)
                            ),
                            topLeft = Offset(0f, 3.dp.toPx()),
                            size = Size(52.dp.toPx(), 52.dp.toPx()),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "BLUE MIST · ${
                                when (themeMode) {
                                    ThemeMode.AUTO -> strings.t("OTOMATIS", "AUTO")
                                    ThemeMode.LIGHT -> strings.t("TERANG", "LIGHT")
                                    ThemeMode.DARK -> strings.t("GELAP", "DARK")
                                }
                            }",
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                        Text(
                            text = "${fontPreference.label} · ${splashStyle.displayName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsHeroActionPill(
                                label = strings.t("Ganti Tema", "Switch Theme"),
                                onClick = onCycleTheme
                            )
                            SettingsHeroActionPill(
                                label = strings.t("Coba Splash", "Test Splash"),
                                onClick = onPreviewSplash
                            )
                        }
                    }
                }
            }

            SettingsPlace.AUDIO -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "DSP & STREAM · ${flags.preferredQuality.targetBitrateKbps} KBPS",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                                fontWeight = FontWeight.Bold,
                                color = primary
                            )
                            Text(
                                text = buildString {
                                    append("EQ ${flags.eqPreset.name}")
                                    append(" · ${flags.playbackSpeed}x")
                                    append(if (flags.crossfadeSeconds > 0) " · Crossfade ${flags.crossfadeSeconds}s" else " · Gapless")
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(primary.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (flags.normalizeAudio) strings.t("Normalisasi ON", "Normalize ON")
                                else strings.t("Dinamis Asli", "Pure Dynamic"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = primary
                            )
                        }
                    }
                    // Live 5-Band EQ curve & bars canvas reflecting flags.eqBandLevelsMb
                    val bands = flags.eqBandLevelsMb
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        val count = 5
                        val stepX = size.width / (count + 1)
                        val midY = size.height * 0.52f
                        val maxAmp = size.height * 0.38f
                        val path = Path()
                        for (i in 0 until count) {
                            val mb = bands.getOrElse(i) { 0 }.coerceIn(-600, 600)
                            val norm = mb / 600f
                            val x = stepX * (i + 1)
                            val y = midY - norm * maxAmp
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            drawLine(
                                color = primary.copy(alpha = 0.22f),
                                start = Offset(x, size.height * 0.90f),
                                end = Offset(x, y),
                                strokeWidth = 6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawCircle(color = primary, radius = 4.dp.toPx(), center = Offset(x, y))
                        }
                        drawPath(
                            path = path,
                            color = primary,
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            SettingsPlace.LOCAL_MUSIC -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (localAudioState.enabled) strings.t("PUSTAKA PERANGKAT AKTIF", "ON-DEVICE LIBRARY ACTIVE")
                            else strings.t("PUSTAKA PERANGKAT NONAKTIF", "ON-DEVICE LIBRARY OFF"),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                        Text(
                            text = strings.t(
                                "${localAudioState.tracks.size} lagu · ${localAudioState.folders.size} folder",
                                "${localAudioState.tracks.size} songs · ${localAudioState.folders.size} folders"
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = strings.t("Mendukung FLAC, MP3, M4A & lirik .lrc", "FLAC, MP3, M4A & offline .lrc lyrics"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (localAudioState.enabled) {
                        SettingsHeroActionPill(
                            label = strings.t("Pindai", "Rescan"),
                            onClick = onRescanLocal
                        )
                    }
                }
            }

            SettingsPlace.DATA -> {
                val audioBytes = cacheBreakdown.audioBytes.coerceAtLeast(0L)
                val artBytes = cacheBreakdown.artworkBytes.coerceAtLeast(0L)
                val otherBytes = cacheBreakdown.otherBytes.coerceAtLeast(0L)
                val total = (audioBytes + artBytes + otherBytes).coerceAtLeast(1L)
                val totalMb = cacheSizeBytes / (1024L * 1024L)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = strings.t("PENYIMPANAN & CADANGAN", "STORAGE & BACKUP"),
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                                fontWeight = FontWeight.Bold,
                                color = primary
                            )
                            Text(
                                text = strings.t(
                                    "$totalMb MB cache · ${offlineDownloadState.entries.size} lagu offline",
                                    "$totalMb MB cache · ${offlineDownloadState.entries.size} offline songs"
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (cacheSizeBytes > 0L) {
                            SettingsHeroActionPill(
                                label = strings.t("Bersihkan", "Clean"),
                                onClick = onClearCache
                            )
                        }
                    }
                    // Segmented Blue Mist storage bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(primary.copy(alpha = 0.12f)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val aFrac = (audioBytes.toFloat() / total.toFloat()).coerceIn(0.08f, 1f)
                        val cFrac = (artBytes.toFloat() / total.toFloat()).coerceIn(0.06f, 1f)
                        val oFrac = (otherBytes.toFloat() / total.toFloat()).coerceIn(0.05f, 1f)
                        Box(Modifier.weight(aFrac).fillMaxHeight().background(primary))
                        Box(Modifier.weight(cFrac).fillMaxHeight().background(YonsoundBrandColors.SteelMid))
                        Box(Modifier.weight(oFrac).fillMaxHeight().background(YonsoundBrandColors.MistLight))
                    }
                }
            }

            SettingsPlace.NETWORK -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (proxyEnabled) strings.t("MODE PROXY AKTIF", "PROXY ROUTING ACTIVE")
                            else strings.t("KONEKSI LANGSUNG", "DIRECT CONNECTION"),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                        val routeLine = if (totalRouteCount > 0) {
                            strings.t("$healthyRouteCount/$totalRouteCount jalur sehat", "$healthyRouteCount/$totalRouteCount routes healthy")
                        } else {
                            strings.t("Mesin multi-jalur siap", "Multi-route resolver ready")
                        }
                        Text(
                            text = routeLine,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = flags.routeHealth.lastSuccessfulClient?.let {
                                strings.t("Jalur terakhir: $it", "Last active: $it")
                            } ?: strings.t("Otomatis pilih jalur tercepat", "Auto-selects fastest healthy route"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SettingsHeroActionPill(
                        label = strings.refresh,
                        onClick = onRefreshRoutes
                    )
                }
            }

            SettingsPlace.ABOUT -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        YonsoundWordmark(width = 118.dp)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Media3 1.7.1",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (onCheckUpdates != null) {
                        SettingsHeroActionPill(
                            label = if (checkingUpdate) strings.t("Mengecek…", "Checking…")
                            else strings.t("Cek Update", "Check Update"),
                            onClick = onCheckUpdates
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHeroActionPill(
    label: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    PastelClickableSurface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        pressedScale = 0.92f,
        hapticOnTap = true
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
