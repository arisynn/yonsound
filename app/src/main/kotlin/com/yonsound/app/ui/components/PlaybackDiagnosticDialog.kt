package com.yonsound.app.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.BuildConfig
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SUPPORT_EMAIL = "yondev.official@outlook.com"

private val RAW_ROUTE_LABELS = listOf(
    "VISIONOS" to "YonSound OS",
    "IOS_PRODUCER" to "YonSound Studio",
    "TV_SAMSUNG" to "YonSound TV",
    "TV_AUTH" to "YonSound TV (Akun)",
    "TV_ANON" to "YonSound TV",
    "WEB_REMIX_AUTH" to "YonSound Music (Akun)",
    "ANDROID_VR" to "YonSound VR",
    "ANDROID_KIDS" to "YonSound Kids",
    "IOS_KIDS" to "YonSound Kids iOS",
    "WEB_EMBEDDED" to "YonSound Embed",
    "WEB_REMIX" to "YonSound Music",
    "MWEB" to "YonSound Mobile",
    "IOS" to "YonSound iOS",
    "WEB" to "YonSound Web",
    "INNERTUBE" to "YonSound Core",
    "OFFLINE_DOWNLOAD" to "YonSound Offline",
    "LOCAL_FALLBACK" to "YonSound Lokal",
    "LOCAL" to "YonSound Lokal",
    "SECONDARY" to "YonSound Cadangan"
)

internal data class PlaybackDiagnosticInfo(
    val trackTitle: String? = null,
    val trackArtist: String? = null,
    val trackId: String? = null,
    val errorReason: String,
    val httpStatus: Int? = null,
    val routesTried: List<String> = emptyList(),
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val appVersion: String = BuildConfig.VERSION_NAME,
    val androidSdk: Int = Build.VERSION.SDK_INT,
    val deviceModel: String = defaultDeviceLabel(),
    val extraNote: String? = null
)

/** Maps raw internal stream client identifiers to YonSound-branded route labels. */
internal fun brandStreamRouteName(rawClient: String): String {
    val trimmed = rawClient.trim()
    if (trimmed.isEmpty()) return "YonSound Route"
    val upper = trimmed.uppercase(Locale.ROOT)
    RAW_ROUTE_LABELS.firstOrNull { (key, _) -> key == upper }?.let { return it.second }
    if (upper.startsWith("SECONDARY")) return "YonSound Cadangan"
    return if (trimmed.startsWith("YonSound", ignoreCase = true)) {
        trimmed
    } else {
        "YonSound Route"
    }
}

/** Replaces raw internal client names inside error text with YonSound-branded route names. */
internal fun sanitizeDiagnosticReason(raw: String): String {
    var result = raw.trim()
    for ((rawKey, branded) in RAW_ROUTE_LABELS) {
        if (rawKey.length >= 4) {
            result = result.replace(Regex("\\b${Regex.escape(rawKey)}\\b", RegexOption.IGNORE_CASE), branded)
        }
    }
    return result.ifBlank { "Unknown playback error" }
}

/** Builds a clean, privacy-safe plaintext diagnostic report suitable for clipboard or email. */
internal fun buildDiagnosticReportText(
    info: PlaybackDiagnosticInfo,
    isIndonesian: Boolean = true
): String {
    val formattedTime = formatDiagnosticTimestamp(info.timestampEpochMs)
    val brandedRoutes = info.routesTried
        .map(::brandStreamRouteName)
        .distinct()
        .ifEmpty { listOf("YonSound Core") }
        .joinToString(", ")
    val cleanReason = sanitizeDiagnosticReason(info.errorReason)

    return buildString {
        appendLine("YonSound Playback Diagnostic")
        appendLine("--------------------------------")
        appendLine(
            if (isIndonesian) "Waktu       : $formattedTime" else "Timestamp   : $formattedTime"
        )
        appendLine(
            if (isIndonesian) "Versi App   : ${info.appVersion}" else "App Version : ${info.appVersion}"
        )
        appendLine(
            if (isIndonesian) {
                "Perangkat   : ${info.deviceModel} (Android SDK ${info.androidSdk})"
            } else {
                "Device      : ${info.deviceModel} (Android SDK ${info.androidSdk})"
            }
        )
        if (!info.trackTitle.isNullOrBlank()) {
            appendLine(
                if (isIndonesian) "Judul Lagu  : ${info.trackTitle}" else "Track Title : ${info.trackTitle}"
            )
        }
        if (!info.trackArtist.isNullOrBlank()) {
            appendLine(
                if (isIndonesian) "Artis       : ${info.trackArtist}" else "Artist      : ${info.trackArtist}"
            )
        }
        if (!info.trackId.isNullOrBlank()) {
            appendLine("Track ID    : ${info.trackId}")
        }
        appendLine(
            if (isIndonesian) "Alasan      : $cleanReason" else "Reason      : $cleanReason"
        )
        if (info.httpStatus != null) {
            appendLine("HTTP Status : ${info.httpStatus}")
        }
        appendLine(
            if (isIndonesian) "Jalur Dicoba: $brandedRoutes" else "Routes Tried: $brandedRoutes"
        )
        if (!info.extraNote.isNullOrBlank()) {
            appendLine(
                if (isIndonesian) "Catatan     : ${sanitizeDiagnosticReason(info.extraNote)}"
                else "Note        : ${sanitizeDiagnosticReason(info.extraNote)}"
            )
        }
        appendLine("--------------------------------")
        append(
            if (isIndonesian) {
                "Catatan privasi: laporan ini tidak menyertakan cookie, token, atau data akun."
            } else {
                "Privacy note: this report excludes cookies, tokens, and account credentials."
            }
        )
    }
}

/**
 * Liquid-glass dialog presenting user-friendly playback error details with one-tap copy
 * and email chooser reporting.
 */
@Composable
internal fun PlaybackDiagnosticDialog(
    info: PlaybackDiagnosticInfo,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null
) {
    val strings = LocalYonsoundStrings.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var emailMissing by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2_200L)
            copied = false
        }
    }

    val brandedRoutes = remember(info.routesTried) {
        info.routesTried
            .map(::brandStreamRouteName)
            .distinct()
            .ifEmpty { listOf("YonSound Core") }
    }
    val cleanReason = remember(info.errorReason) {
        sanitizeDiagnosticReason(info.errorReason)
    }
    val reportText = remember(info, strings.isIndonesian) {
        buildDiagnosticReportText(info, isIndonesian = strings.isIndonesian)
    }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("Gagal memutar lagu", "Playback error"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val subtitle = listOfNotNull(
                        info.trackTitle?.takeIf { it.isNotBlank() },
                        info.trackArtist?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Diagnostic details card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DiagnosticFieldRow(
                        label = strings.t("Penyebab", "Reason"),
                        value = if (info.httpStatus != null) {
                            "$cleanReason (HTTP ${info.httpStatus})"
                        } else {
                            cleanReason
                        }
                    )
                    DiagnosticFieldRow(
                        label = strings.t("Jalur", "Route"),
                        value = brandedRoutes.joinToString(", ")
                    )
                    if (!info.trackId.isNullOrBlank()) {
                        DiagnosticFieldRow(
                            label = "Track ID",
                            value = info.trackId,
                            monospace = true
                        )
                    }
                    DiagnosticFieldRow(
                        label = strings.t("Aplikasi", "App"),
                        value = "v${info.appVersion} · ${info.deviceModel} (SDK ${info.androidSdk})"
                    )
                    Text(
                        text = strings.t(
                            "Akun & token tidak disertakan.",
                            "Account & tokens excluded."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (emailMissing) {
                Text(
                    text = strings.t(
                        "Tidak ditemukan aplikasi email. Detail sudah bisa disalin dan dikirim ke $SUPPORT_EMAIL.",
                        "No email app found. Copy the details above and send them to $SUPPORT_EMAIL."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Copy & Report actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("YonSound Diagnostic", reportText))
                        copied = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (copied) YonsoundIcons.Check else YonsoundIcons.Copy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (copied) {
                            strings.t("Tersalin!", "Copied!")
                        } else {
                            strings.t("Salin", "Copy")
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = {
                        val subject = "YonSound ${info.appVersion} — Playback Error"
                        val mailUri = Uri.parse(
                            "mailto:$SUPPORT_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(reportText)}"
                        )
                        val sendIntent = Intent(Intent.ACTION_SENDTO, mailUri)
                        val chooser = Intent.createChooser(
                            sendIntent,
                            strings.t("Laporkan via Email", "Report via Email")
                        )
                        val opened = try {
                            context.startActivity(chooser)
                            true
                        } catch (_: ActivityNotFoundException) {
                            false
                        }
                        emailMissing = !opened
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = strings.t("Laporkan", "Report"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (onRetry != null) {
                    Arrangement.SpaceBetween
                } else {
                    Arrangement.End
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onRetry != null) {
                    TextButton(onClick = onRetry) {
                        Icon(
                            imageVector = YonsoundIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(strings.t("Coba lagi", "Try again"))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.close, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticFieldRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 17.sp
        )
    }
}

private fun formatDiagnosticTimestamp(epochMs: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date(epochMs))

private fun defaultDeviceLabel(): String =
    listOfNotNull(
        Build.MANUFACTURER?.trim()?.takeIf { it.isNotEmpty() },
        Build.MODEL?.trim()?.takeIf { it.isNotEmpty() }
    ).distinct().joinToString(" ").ifBlank { "Android" }
