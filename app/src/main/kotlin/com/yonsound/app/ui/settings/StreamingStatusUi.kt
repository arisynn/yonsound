package com.yonsound.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.api.EngineMetricsSnapshot
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.RouteHealth
import com.yonsound.engine.api.StreamSourceHealth

private enum class StreamingHealthLevel { GOOD, FALLBACK, ATTENTION }

@Composable
internal fun StreamingStatusCard(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>,
    settings: StreamingSettings,
    onRefreshRoutes: () -> Unit,
    onUpdateSettings: (StreamingSettings) -> Unit,
    onBuildDiagnosticsText: () -> String,
    embeddedInGroup: Boolean = false
) {
    val strings = LocalYonsoundStrings.current
    var showSheet by remember { mutableStateOf(false) }

    val totalOk = metrics.clients.values.sumOf { it.successCount }
    val totalFail = metrics.clients.values.sumOf { it.failureCount }
    val verifFails = metrics.clients.values.sumOf {
        it.failuresByReason[DiagnosticReason.VERIFICATION_REQUIRED] ?: 0L
    }
    val anyCircuitOpen = sourceHealth.any { it.circuitOpen }
    val avgLatencyMs = metrics.clients.values
        .filter { it.successCount > 0L && it.avgLatencyMs > 0L }
        .map { it.avgLatencyMs }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toLong()

    val level = when {
        anyCircuitOpen || (verifFails > 0L && totalOk == 0L) ->
            StreamingHealthLevel.ATTENTION
        routeHealth.identityStage != IdentityStage.DEFAULT ->
            StreamingHealthLevel.FALLBACK
        else -> StreamingHealthLevel.GOOD
    }

    val dotColor = when (level) {
        StreamingHealthLevel.GOOD -> Color(0xFF34A853)
        StreamingHealthLevel.FALLBACK -> Color(0xFFE09F3E)
        StreamingHealthLevel.ATTENTION -> MaterialTheme.colorScheme.error
    }

    val statusTitle = when (level) {
        StreamingHealthLevel.GOOD -> strings.t("Streaming · Normal", "Streaming · Normal")
        StreamingHealthLevel.FALLBACK -> strings.t("Streaming · Jalur Cadangan", "Streaming · Backup Route")
        StreamingHealthLevel.ATTENTION -> strings.t("Streaming · Perlu Perhatian", "Streaming · Needs Attention")
    }

    val routeSummary = buildString {
        append(
            when (routeHealth.identityStage) {
                IdentityStage.DEFAULT -> strings.t("Jalur utama", "Primary route")
                IdentityStage.NEW_ID -> strings.t("Jalur otomatis baru", "Fresh auto route")
                IdentityStage.PROXY -> strings.t("Proxy cadangan", "Backup proxy")
            }
        )
        if (avgLatencyMs != null) {
            append(" · ~${avgLatencyMs} ms")
        }
        if (totalOk > 0L || totalFail > 0L) {
            append(if (strings.isIndonesian) " · $totalOk berhasil" else " · $totalOk ok")
            if (totalFail > 0L) {
                append(if (strings.isIndonesian) ", $totalFail gagal" else ", $totalFail failed")
            }
        } else {
            append(strings.t(" · Siap memutar", " · Ready to play"))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showSheet = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = routeSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onRefreshRoutes,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
            ) {
                Text(
                    text = strings.t("Segarkan", "Refresh"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.t(
                    "Panduan cepat, status jalur & opsi lanjutan",
                    "Quick guide, route status & advanced options"
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = YonsoundIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }

    if (showSheet) {
        StreamingGuideAndDetailsDialog(
            routeHealth = routeHealth,
            metrics = metrics,
            sourceHealth = sourceHealth,
            settings = settings,
            onRefreshRoutes = onRefreshRoutes,
            onUpdateSettings = onUpdateSettings,
            onBuildDiagnosticsText = onBuildDiagnosticsText,
            onDismiss = { showSheet = false }
        )
    }
}

@Composable
private fun StreamingGuideAndDetailsDialog(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>,
    settings: StreamingSettings,
    onRefreshRoutes: () -> Unit,
    onUpdateSettings: (StreamingSettings) -> Unit,
    onBuildDiagnosticsText: () -> String,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val clipboard = LocalClipboardManager.current
    var showAdvanced by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var secondaryUrlDraft by remember(settings.secondarySourceUrl) {
        mutableStateOf(settings.secondarySourceUrl)
    }
    var urlError by remember { mutableStateOf<String?>(null) }

    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header seragam dengan ProxySettingsUi
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("Status Streaming", "Streaming Status"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.t("Panduan cepat & kontrol jalur", "Quick guide & route controls"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Area konten yang bisa di-scroll rapi dengan tinggi terukur
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Penjelasan ringkas & ramah pengguna awam
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.t("Cara kerja YonSound", "How YonSound plays music"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        GuideBullet(
                            title = strings.t("Jalur cepat otomatis", "Automatic fast routes"),
                            body = strings.t(
                                "YonSound punya beberapa jalur cadangan. Jika satu jalur sibuk, aplikasi otomatis pindah tanpa mengganggu musik.",
                                "YonSound keeps multiple backup routes. If one is busy, it switches automatically without interrupting playback."
                            )
                        )
                        GuideBullet(
                            title = strings.t("Akun tetap aman", "Account stays protected"),
                            body = strings.t(
                                "Jalur anonim selalu dipakai lebih dulu. Akun login hanya jadi cadangan terakhir dan tidak pernah lewat proxy.",
                                "Anonymous routes are always tried first. Your signed-in account is only a last resort and never uses a proxy."
                            )
                        )
                    }
                }

                // 2. Panduan praktis jika lagu gagal diputar
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.t("Kalau lagu gagal diputar", "If a song won't play"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        GuideStep(
                            number = "1",
                            text = strings.t(
                                "Ketuk Segarkan Jalur di bawah untuk membersihkan jalur yang sempat macet.",
                                "Tap Refresh Routes below to clear any stuck route."
                            )
                        )
                        GuideStep(
                            number = "2",
                            text = strings.t(
                                "Coba pindah Wi-Fi ↔ Data Seluler, atau aktifkan Proxy di menu Pengaturan.",
                                "Switch Wi-Fi ↔ Mobile Data, or enable Backup Proxy in Settings."
                            )
                        )
                        GuideStep(
                            number = "3",
                            text = strings.t(
                                "Untuk lagu khusus usia/login, masuk di menu Akun. Untuk mode offline, aktifkan Musik Lokal.",
                                "For restricted tracks, sign in under Account. For offline fallback, enable Local Music."
                            )
                        )
                    }
                }

                // 3. Kontrol sederhana: Pemulihan otomatis
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.t("Pemulihan otomatis", "Automatic recovery"),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = strings.t(
                                    "Cari jalur baru otomatis saat jaringan dibatasi agar musik tidak berhenti.",
                                    "Automatically finds a fresh route when the network is throttled."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )
                        }
                        Switch(
                            checked = settings.rotationEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings(settings.copy(rotationEnabled = enabled))
                            }
                        )
                    }
                }

                // 4. Opsi Lanjutan & Statistik (Tersembunyi default supaya pengguna awam tidak bingung!)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showAdvanced = !showAdvanced }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = strings.t("Opsi lanjutan & statistik", "Advanced options & stats"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (showAdvanced) strings.t("Tutup", "Hide") else strings.t("Buka", "Open"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = showAdvanced) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                                // Server cadangan opsional (Piped / Invidious / Cobalt)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = strings.t(
                                            "Server cadangan (Piped / Invidious / Cobalt)",
                                            "Backup server (Piped / Invidious / Cobalt)"
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    OutlinedTextField(
                                        value = secondaryUrlDraft,
                                        onValueChange = {
                                            secondaryUrlDraft = it
                                            urlError = null
                                        },
                                        singleLine = true,
                                        placeholder = { Text("https://server-kamu.example.com") },
                                        isError = urlError != null,
                                        supportingText = {
                                            Text(
                                                urlError ?: strings.t(
                                                    "Opsional. Pisahkan beberapa URL HTTPS dengan koma.",
                                                    "Optional. Separate multiple HTTPS URLs with commas."
                                                )
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (secondaryUrlDraft.trim() != settings.secondarySourceUrl.trim()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            Button(
                                                onClick = {
                                                    val cleaned = secondaryUrlDraft.trim()
                                                    val parts = cleaned.split(',', '\n')
                                                        .map { it.trim() }
                                                        .filter { it.isNotEmpty() }
                                                    if (parts.any { !it.startsWith("https://") }) {
                                                        urlError = strings.t(
                                                            "Semua URL harus diawali https://",
                                                            "All URLs must start with https://"
                                                        )
                                                    } else {
                                                        urlError = null
                                                        onUpdateSettings(settings.copy(secondarySourceUrl = cleaned))
                                                    }
                                                }
                                            ) {
                                                Text(strings.save)
                                            }
                                        }
                                    }
                                }

                                // Statistik jalur tanpa data pribadi
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        sourceHealth.forEach { src ->
                                            val label = when (src.sourceId) {
                                                "PRIMARY_STREAM" -> strings.t("Jalur Utama (6 profil)", "Primary (6 profiles)")
                                                "SECONDARY_INSTANCE" -> strings.t("Server Cadangan", "Backup Server")
                                                "LOCAL_FALLBACK" -> strings.t("Musik Lokal", "Local Music")
                                                else -> src.sourceId
                                            }
                                            val stateLabel = when {
                                                !src.enabled -> strings.t("Nonaktif", "Off")
                                                src.circuitOpen -> strings.t("Jeda sementara", "Cooling down")
                                                else -> strings.t("Siap", "Ready")
                                            }
                                            Text(
                                                text = "$label · $stateLabel (${src.successCount} ok / ${src.failureCount} fail)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (metrics.clients.isNotEmpty()) {
                                            Spacer(Modifier.height(2.dp))
                                            metrics.clients.forEach { (client, stat) ->
                                                Text(
                                                    text = "$client · ok=${stat.successCount} fail=${stat.failureCount} p95=${stat.p95LatencyMs}ms",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Text(
                                            text = strings.t(
                                                "Pemulihan otomatis: ${metrics.escalationCount}x",
                                                "Auto recoveries: ${metrics.escalationCount}x"
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(onBuildDiagnosticsText()))
                                        copied = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (copied) {
                                            strings.t("Diagnostik aman disalin", "Safe diagnostics copied")
                                        } else {
                                            strings.t("Salin diagnostik (tanpa data pribadi)", "Copy diagnostics (no personal data)")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Footer tombol aksi yang selalu rapi & lega
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRefreshRoutes,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(strings.t("Segarkan Jalur", "Refresh Routes"))
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.close, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun GuideBullet(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "• $title",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
}

@Composable
private fun GuideStep(number: String, text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
