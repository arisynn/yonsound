package com.yonsound.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundStrings
import com.yonsound.app.ui.theme.rememberGlassPalette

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
    SettingsSearchEntry(SettingsPlace.APPEARANCE, "Gaya Pemutar (Clean / Vinyl)", "Player Style (Clean / Vinyl)", "player pemutar clean vinyl turntable minimalist full-bleed"),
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
