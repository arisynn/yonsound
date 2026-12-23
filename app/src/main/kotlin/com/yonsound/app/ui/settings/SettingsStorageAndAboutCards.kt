@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

/**
 * Offline storage management card, Anonymous Pulse diagnostics toggle, About card, and Support dialog.
 */
package com.yonsound.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.BuildConfig
import com.yonsound.app.R
import com.yonsound.app.state.CacheBreakdown
import com.yonsound.app.ui.components.SegmentedOptionBar
import com.yonsound.app.ui.components.honestBitrateLabel
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundMetrics
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundWordmark
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.OfflineDownloadState
import com.yonsound.engine.api.OfflineDownloadStatus
import java.util.Locale

internal fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
    val mb = kb / 1024.0
    if (mb < 1024.0) {
        return String.format(Locale.US, "%.1f MB", mb)
    }
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@Composable
internal fun DownloadsAndStorageSettingsCard(
    offlineDownloadState: OfflineDownloadState,
    cacheSizeBytes: Long,
    onSetDownloadQuality: (AudioQuality) -> Unit,
    onSetDownloadWifiOnly: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onRequestDeleteAllDownloads: () -> Unit,
    cacheBreakdown: CacheBreakdown = CacheBreakdown(otherBytes = cacheSizeBytes),
    audioCacheLimitMb: Int = DEFAULT_AUDIO_CACHE_LIMIT_MB,
    onSetAudioCacheLimitMb: (Int) -> Unit = {},
    embeddedInGroup: Boolean = false
) {
    val strings = LocalYonsoundStrings.current
    val effectiveQuality = if (offlineDownloadState.downloadQuality == AudioQuality.BEST) {
        AudioQuality.HIGH
    } else {
        offlineDownloadState.downloadQuality
    }
    val downloadedCount = remember(offlineDownloadState.entries) {
        offlineDownloadState.entries.count { it.status == OfflineDownloadStatus.COMPLETED }
    }
    val hasDownloads = downloadedCount > 0 ||
        offlineDownloadState.entries.isNotEmpty() ||
        offlineDownloadState.totalSizeBytes > 0L

    val cardContent: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Download quality selector
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedDualStateIcon(
                            icon = YonsoundIcons.Dual.AudioQuality,
                            active = effectiveQuality != AudioQuality.LOW,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = strings.t("Kualitas Unduhan", "Download Quality"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = effectiveQuality.honestBitrateLabel(strings),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                SegmentedOptionBar(
                    options = listOf(
                        AudioQuality.LOW to strings.qualityLow,
                        AudioQuality.MEDIUM to strings.qualityMedium,
                        AudioQuality.HIGH to strings.qualityHigh
                    ),
                    selected = effectiveQuality,
                    onSelect = onSetDownloadQuality
                )
            }

            SettingsInsetDivider()

            // Wi-Fi only switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = strings.t("Hanya unduh lewat Wi-Fi", "Download on Wi-Fi only"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = strings.t("Hemat kuota seluler", "Save mobile data"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CompactSettingsSwitch(
                    checked = offlineDownloadState.wifiOnly,
                    onCheckedChange = onSetDownloadWifiOnly,
                    contentDescription = strings.t("Hanya unduh lewat Wi-Fi", "Download on Wi-Fi only")
                )
            }

            SettingsInsetDivider()

            // Storage breakdown & uniform pill actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.t("Unduhan Offline", "Offline Downloads"),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${strings.songCount(downloadedCount)} · ${formatStorageSize(offlineDownloadState.totalSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = strings.t("Cache Sementara", "Temporary Cache"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.t(
                                "Audio ${formatStorageSize(cacheBreakdown.audioBytes)} · Sampul ${formatStorageSize(cacheBreakdown.artworkBytes)} · Lainnya ${formatStorageSize(cacheBreakdown.otherBytes)}",
                                "Audio ${formatStorageSize(cacheBreakdown.audioBytes)} · Art ${formatStorageSize(cacheBreakdown.artworkBytes)} · Other ${formatStorageSize(cacheBreakdown.otherBytes)}"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formatStorageSize(cacheSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.t("Batas Cache Audio", "Audio Cache Limit"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (audioCacheLimitMb <= 0) {
                                strings.t("Mati", "Off")
                            } else {
                                "$audioCacheLimitMb MB"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    SegmentedOptionBar(
                        options = listOf(
                            0 to strings.t("Mati", "Off"),
                            50 to "50 MB",
                            150 to "150 MB",
                            300 to "300 MB"
                        ),
                        selected = sanitizeAudioCacheLimitMb(audioCacheLimitMb),
                        onSelect = onSetAudioCacheLimitMb
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsPillButton(
                        text = strings.t("Bersihkan Cache", "Clear Cache"),
                        onClick = onClearCache,
                        modifier = Modifier.weight(1f)
                    )
                    SettingsPillButton(
                        text = strings.t("Hapus Unduhan", "Delete Downloads"),
                        onClick = onRequestDeleteAllDownloads,
                        enabled = hasDownloads,
                        destructive = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (embeddedInGroup) {
        Box(modifier = Modifier.fillMaxWidth()) { cardContent() }
    } else {
        SettingsGroupCard { cardContent() }
    }
}

@Composable
internal fun AnonymousPulseSettingsCard(
    context: Context,
    embeddedInGroup: Boolean = false
) {
    val strings = LocalYonsoundStrings.current
    var pulseEnabled by remember { mutableStateOf(AnonymousPulseClient.isEnabled(context)) }
    var showInfo by remember { mutableStateOf(false) }

    val cardContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.Info,
                    active = pulseEnabled,
                    contentDescription = null,
                    tint = if (pulseEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.t("Statistik Anonim Harian", "Anonymous Daily Pulse"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        SettingsInfoToggleButton(
                            expanded = showInfo,
                            onClick = { showInfo = !showInfo },
                            contentDescription = strings.t("Info privasi statistik", "Stats privacy info")
                        )
                    }
                    Text(
                        text = strings.t(
                            "1 ping anonim/hari · tanpa data pribadi",
                            "1 anonymous ping/day · no personal data"
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CompactSettingsSwitch(
                    checked = pulseEnabled,
                    onCheckedChange = { enabled ->
                        pulseEnabled = enabled
                        AnonymousPulseClient.setEnabled(context, enabled)
                    },
                    contentDescription = strings.t("Statistik Anonim Harian", "Anonymous Daily Pulse")
                )
            }

            AnimatedVisibility(
                visible = showInfo,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Text(
                    text = strings.t(
                        "Mengirim 1 ping anonim per hari dengan token acak yang berganti setiap hari. Tidak menyimpan alamat IP, ID perangkat, akun, atau riwayat lagu.",
                        "Sends 1 anonymous ping per day with a daily rotating random token. Never stores IP addresses, device IDs, accounts, or listening history."
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }
    }

    if (embeddedInGroup) {
        Box(modifier = Modifier.fillMaxWidth()) { cardContent() }
    } else {
        SettingsGroupCard { cardContent() }
    }
}

@Composable
internal fun AboutCard(
    onOpenSupportScreen: (() -> Unit)? = null,
    checkingUpdate: Boolean = false,
    onCheckForUpdates: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    val email = "yondev.official@outlook.com"

    fun copyAddress() {
        clipboard.setText(AnnotatedString(email))
        copied = true
    }

    fun emailSubject(subject: String) {
        try {
            uriHandler.openUri("mailto:$email?subject=${Uri.encode("YonSound ${BuildConfig.VERSION_NAME} — $subject")}")
        } catch (_: IllegalArgumentException) {
            copyAddress()
        }
    }

    SettingsGroupCard {
        // Sleek compact brand lockup
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_background),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = strings.t("Ikon YonSound", "YonSound icon"),
                    modifier = Modifier.size(32.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                YonsoundWordmark(width = 108.dp)
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · Crafted by Karisyono",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Uniform pill action row: Lapor bug, Usul fitur, Dukung YonSound
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsPillButton(
                    text = strings.t("Lapor bug", "Report bug"),
                    onClick = { emailSubject("Laporan bug") },
                    leadingIcon = YonsoundIcons.Dual.BugReport,
                    modifier = Modifier.weight(1f)
                )
                SettingsPillButton(
                    text = strings.t("Usul fitur", "Suggest"),
                    onClick = { emailSubject("Usulan fitur") },
                    leadingIcon = YonsoundIcons.Dual.Lightbulb,
                    modifier = Modifier.weight(1f)
                )
            }
            if (onCheckForUpdates != null) {
                SettingsPillButton(
                    text = if (checkingUpdate) {
                        strings.t("Memeriksa…", "Checking…")
                    } else {
                        strings.t("Cek pembaruan", "Check for updates")
                    },
                    onClick = onCheckForUpdates,
                    enabled = !checkingUpdate,
                    isLoading = checkingUpdate,
                    leadingIcon = YonsoundIcons.Dual.SystemUpdate,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            SettingsPillButton(
                text = strings.t("Lisensi Open Source", "Open Source Licenses"),
                onClick = { showLicensesDialog = true },
                leadingIcon = YonsoundIcons.Dual.Info,
                modifier = Modifier.fillMaxWidth()
            )
            SettingsPillButton(
                text = strings.t("Dukung YonSound", "Support YonSound"),
                onClick = {
                    if (onOpenSupportScreen != null) {
                        onOpenSupportScreen()
                    } else {
                        uriHandler.openUri("https://sociabuzz.com/karisyono/tribe")
                    }
                },
                primary = true,
                leadingIcon = YonsoundIcons.Dual.Favorite,
                modifier = Modifier.fillMaxWidth()
            )
        }

        SettingsInsetDivider()

        // Copyable contact email row
        val copyInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { emailSubject("Kontak") }
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (copied) {
                    strings.t("Disalin: $email", "Copied: $email")
                } else {
                    email
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(
                onClick = ::copyAddress,
                interactionSource = copyInteraction,
                modifier = Modifier.size(34.dp)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Copy,
                    active = copied,
                    interactionSource = copyInteraction,
                    contentDescription = strings.t("Salin email", "Copy email"),
                    tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }

    if (showLicensesDialog) {
        OpenSourceLicensesDialog(onDismiss = { showLicensesDialog = false })
    }
}

internal data class OpenSourceComponentLicense(
    val name: String,
    val license: String,
    val detailId: String,
    val detailEn: String,
    val url: String? = null
)

internal val ANDROID_OPEN_SOURCE_LICENSES: List<OpenSourceComponentLicense> = listOf(
    OpenSourceComponentLicense(
        name = "YonSound & yonsound-engine",
        license = "MPL-2.0",
        detailId = "Termasuk ikon UI YonsoundIcons.kt",
        detailEn = "Includes UI icons (YonsoundIcons.kt)",
        url = "https://github.com/arisynn/yonsound"
    ),
    OpenSourceComponentLicense(
        name = "YonSound Sans",
        license = "OFL-1.1",
        detailId = "Reserved Font Name: \"YonSound Sans\"",
        detailEn = "Reserved Font Name: \"YonSound Sans\""
    ),
    OpenSourceComponentLicense(
        name = "Mozilla Rhino 1.8.1",
        license = "MPL-2.0",
        detailId = "Mesin eksekusi JavaScript open source",
        detailEn = "Open-source JavaScript engine",
        url = "https://github.com/mozilla/rhino"
    ),
    OpenSourceComponentLicense(
        name = "AndroidX & Jetpack Compose (BOM 2024.11.00)",
        license = "Apache 2.0",
        detailId = "Komponen UI & arsitektur Android",
        detailEn = "Android UI & architecture components"
    ),
    OpenSourceComponentLicense(
        name = "AndroidX Media3 1.5.1",
        license = "Apache 2.0",
        detailId = "Pemutar audio ExoPlayer & MediaSession",
        detailEn = "ExoPlayer & MediaSession audio playback"
    ),
    OpenSourceComponentLicense(
        name = "Coil 2.7.0",
        license = "Apache 2.0",
        detailId = "Pemuat sampul album Compose",
        detailEn = "Compose artwork image loader"
    ),
    OpenSourceComponentLicense(
        name = "Kotlin Coroutines 1.9.0",
        license = "Apache 2.0",
        detailId = "Konkurensi asinkron Kotlin",
        detailEn = "Kotlin asynchronous concurrency"
    ),
    OpenSourceComponentLicense(
        name = "OkHttp 4.12.0",
        license = "Apache 2.0",
        detailId = "Klien HTTP/HTTPS & cache jaringan",
        detailEn = "HTTP/HTTPS client & network caching"
    ),
    OpenSourceComponentLicense(
        name = "Google desugar_jdk_libs_nio 2.1.2",
        license = "GPLv2 + Classpath Exception",
        detailId = "Desugaring pustaka standar Java NIO",
        detailEn = "Java NIO standard library desugaring"
    )
)

@Composable
internal fun OpenSourceLicensesDialog(
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val uriHandler = LocalUriHandler.current

    fun openSafeUrl(url: String) {
        runCatching { uriHandler.openUri(url) }
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.t("Lisensi Open Source", "Open Source Licenses"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.t(
                        "Komponen yang dibundel di YonSound Android",
                        "Components bundled in YonSound Android"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Quick GitHub links (Repo, Bug Report, Feature Request)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsPillButton(
                    text = "github.com/arisynn/yonsound",
                    onClick = { openSafeUrl("https://github.com/arisynn/yonsound") },
                    primary = true,
                    leadingIcon = YonsoundIcons.Dual.Public,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsPillButton(
                        text = strings.t("Lapor Bug", "Bug Report"),
                        onClick = { openSafeUrl("https://github.com/arisynn/yonsound/issues/new") },
                        leadingIcon = YonsoundIcons.Dual.BugReport,
                        modifier = Modifier.weight(1f)
                    )
                    SettingsPillButton(
                        text = strings.t("Usul Fitur", "Feature Request"),
                        onClick = { openSafeUrl("https://github.com/arisynn/yonsound/issues/new") },
                        leadingIcon = YonsoundIcons.Dual.Lightbulb,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ANDROID_OPEN_SOURCE_LICENSES.forEach { item ->
                    val cardModifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f))
                        .then(
                            if (item.url != null) {
                                Modifier.clickable { openSafeUrl(item.url) }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                    Column(
                        modifier = cardModifier,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ) {
                                Text(
                                    text = item.license,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (strings.isIndonesian) item.detailId else item.detailEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (item.url != null) {
                            Text(
                                text = item.url.removePrefix("https://"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Trademark & Brand Assets Notice
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.t("Catatan Merek Dagang & Aset Merek", "Trademark & Brand Assets Notice"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.t(
                            "Nama \"YonSound\", logo, emblem Vinyl-Wave, ikon aplikasi (launcher), wordmark (YonSoundWordmark-Regular.otf), animasi splash/outro, serta aset merek dilindungi oleh Hak Cipta & Merek Dagang di luar lisensi MPL-2.0.",
                            "The \"YonSound\" name, logo, Vinyl-Wave emblem, launcher app icon, wordmark (YonSoundWordmark-Regular.otf), splash/outro animations, and brand assets are protected by Copyright & Trademark outside the MPL-2.0 license."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(strings.close, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

internal object SupportPromptPolicy {
    private const val PREFS_NAME = "yonsound_ui_prefs"
    private const val KEY_FIRST_SEEN_MS = "support_prompt_first_seen_ms"
    private const val KEY_LAUNCH_COUNT = "support_prompt_launch_count"
    private const val KEY_PROMPT_COUNT = "support_prompt_shown_count"
    private const val KEY_LAST_PROMPT_MS = "support_prompt_last_shown_ms"
    private const val KEY_OPTED_OUT = "support_prompt_opted_out"

    internal const val MIN_DAYS_INSTALLED = 3L
    internal const val MIN_LAUNCH_COUNT = 5
    internal const val COOLDOWN_DAYS = 30L
    internal const val MAX_LIFETIME_PROMPTS = 2
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun recordAppLaunchAndCheckEligibility(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val firstSeen = prefs.getLong(KEY_FIRST_SEEN_MS, 0L).let { existing ->
            if (existing > 0L) existing else nowMs
        }
        val launches = prefs.getInt(KEY_LAUNCH_COUNT, 0) + 1
        prefs.edit()
            .putLong(KEY_FIRST_SEEN_MS, firstSeen)
            .putInt(KEY_LAUNCH_COUNT, launches)
            .apply()

        return isEligible(
            firstSeenMs = firstSeen,
            launchCount = launches,
            promptCount = prefs.getInt(KEY_PROMPT_COUNT, 0),
            lastPromptMs = prefs.getLong(KEY_LAST_PROMPT_MS, 0L),
            optedOut = prefs.getBoolean(KEY_OPTED_OUT, false),
            nowMs = nowMs
        )
    }

    internal fun isEligible(
        firstSeenMs: Long,
        launchCount: Int,
        promptCount: Int,
        lastPromptMs: Long,
        optedOut: Boolean,
        nowMs: Long
    ): Boolean {
        if (optedOut) return false
        if (promptCount >= MAX_LIFETIME_PROMPTS) return false
        if (launchCount < MIN_LAUNCH_COUNT) return false
        if (firstSeenMs <= 0L || (nowMs - firstSeenMs) < MIN_DAYS_INSTALLED * DAY_MS) return false
        if (lastPromptMs > 0L && (nowMs - lastPromptMs) < COOLDOWN_DAYS * DAY_MS) return false
        return true
    }

    fun markPromptShown(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_PROMPT_COUNT, prefs.getInt(KEY_PROMPT_COUNT, 0) + 1)
            .putLong(KEY_LAST_PROMPT_MS, nowMs)
            .apply()
    }

    fun markCompletedOrOptedOut(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPTED_OUT, true)
            .apply()
    }
}

@Composable
internal fun SupportDeveloperDialog(
    onSupport: () -> Unit,
    onDismiss: () -> Unit,
    onDontShowAgain: () -> Unit = onDismiss
) {
    val strings = LocalYonsoundStrings.current
    val metrics = LocalYonsoundMetrics.current
    val compact = metrics.isCompactHeight
    val scrollState = rememberScrollState()
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(
                    horizontal = if (compact) 20.dp else 24.dp,
                    vertical = if (compact) 18.dp else 22.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 48.dp else 56.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = YonsoundIcons.Dual.Favorite.solid,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (compact) 22.dp else 25.dp)
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(
                    text = strings.t("Gratis · Tanpa Iklan · Open Source", "Free · Ad-Free · Open Source"),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = strings.t("Menikmati YonSound?", "Enjoying YonSound?"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = strings.t(
                        "YonSound dirawat secara independen supaya pengalaman mendengarkan musikmu tetap tenang dan bebas iklan. Kalau berkenan, kamu bisa ikut mendukung pengembangannya.",
                        "YonSound is independently crafted to keep your music listening calm and ad-free. If you'd like, you can support its ongoing development."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(2.dp))

            val supportInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onSupport,
                interactionSource = supportInteraction,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .pressBounceScale(supportInteraction, pressedScale = 0.96f)
            ) {
                PressableDualStateIcon(
                    icon = YonsoundIcons.Dual.Favorite,
                    active = true,
                    interactionSource = supportInteraction,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.t("Dukung YonSound", "Support YonSound"),
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val optOutInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = onDontShowAgain,
                    interactionSource = optOutInteraction,
                    modifier = Modifier.pressBounceScale(optOutInteraction, pressedScale = 0.95f)
                ) {
                    Text(
                        text = strings.t("Jangan tampilkan lagi", "Don't show again"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f)
                    )
                }

                val dismissInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = onDismiss,
                    interactionSource = dismissInteraction,
                    modifier = Modifier.pressBounceScale(dismissInteraction, pressedScale = 0.95f)
                ) {
                    Text(
                        text = strings.t("Nanti saja", "Maybe later"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
