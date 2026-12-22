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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.yonsound.engine.api.YonsoundStreamLabels
import java.util.Locale

private enum class StreamingHealthLevel { GOOD, FALLBACK, ATTENTION }

/**
 * Single source of truth mapping internal stream client/source identifiers to YonSound-branded labels.
 * Raw internal client names must never appear in user-facing UI.
 */
internal fun resolveUnifiedYonsoundStreamLabel(
    rawSource: String?,
    isLocal: Boolean = false,
    fallbackLabel: String = "YonSound Stream"
): String {
    if (isLocal) return "YonSound Lokal"
    val trimmed = rawSource?.trim().orEmpty()
    if (trimmed.isEmpty()) return fallbackLabel
    val upper = trimmed.uppercase(Locale.ROOT)
    return when {
        upper.startsWith("SABR") -> "YonSound SABR"
        upper == "VISIONOS" -> "YonSound OS"
        upper == "IOS_PRODUCER" -> "YonSound Studio"
        upper == "TV_SAMSUNG" || upper == "TV_ANON" || upper == "TVHTML5" || upper == "TV" -> "YonSound TV"
        upper == "TV_AUTH" -> "YonSound TV (Akun)"
        upper == "WEB_REMIX_AUTH" -> "YonSound Music (Akun)"
        upper == "WEB_REMIX" -> "YonSound Music"
        upper == "WEB" -> "YonSound Web"
        upper == "ANDROID_VR" -> "YonSound VR"
        upper == "ANDROID_KIDS" -> "YonSound Kids"
        upper == "IOS_KIDS" -> "YonSound Kids iOS"
        upper == "IOS" || upper == "IOS_MUSIC" -> "YonSound iOS"
        upper == "WEB_EMBEDDED" || upper == "WEB_EMBEDDED_PLAYER" -> "YonSound Embed"
        upper == "MWEB" -> "YonSound Mobile"
        upper == "INNERTUBE" -> "YonSound Core"
        upper == "LOCAL" || upper == "LOCAL_FALLBACK" -> "YonSound Lokal"
        upper == "OFFLINE_DOWNLOAD" || upper == "OFFLINE" -> "YonSound Offline"
        upper == "PRIMARY_STREAM" -> "YonSound Stream"
        upper == "FALLBACK" || upper == "SECONDARY" || upper == "BACKUP" || upper.startsWith("SECONDARY") -> "YonSound Cadangan"
        else -> {
            val engineLabel = YonsoundStreamLabels.displayName(upper)
            if (engineLabel != "YonSound Stream") {
                engineLabel
            } else {
                when {
                    upper.contains("SABR") -> "YonSound SABR"
                    upper.contains("VISION") -> "YonSound OS"
                    upper.contains("PRODUCER") -> "YonSound Studio"
                    upper.contains("REMIX_AUTH") -> "YonSound Music (Akun)"
                    upper.contains("TV_AUTH") -> "YonSound TV (Akun)"
                    upper.contains("VR") -> "YonSound VR"
                    upper.contains("IOS") && upper.contains("KID") -> "YonSound Kids iOS"
                    upper.contains("KID") -> "YonSound Kids"
                    upper.contains("TV") -> "YonSound TV"
                    upper.contains("IOS") -> "YonSound iOS"
                    upper.contains("EMBED") -> "YonSound Embed"
                    upper.contains("MWEB") || upper.contains("MOBILE") -> "YonSound Mobile"
                    upper.contains("LOCAL") -> "YonSound Lokal"
                    upper.contains("OFFLINE") -> "YonSound Offline"
                    upper.contains("WEB") -> "YonSound Web"
                    else -> fallbackLabel
                }
            }
        }
    }
}

/**
 * Maps internal stream client/source identifiers to YonSound-branded labels.
 * Raw internal client names must never appear in user-facing UI.
 */
internal fun formatYonsoundStreamLabel(rawId: String): String =
    resolveUnifiedYonsoundStreamLabel(rawSource = rawId, isLocal = false, fallbackLabel = "YonSound Stream")

private fun resolveStreamingLevel(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>
): StreamingHealthLevel {
    val totalOk = metrics.clients.values.sumOf { it.successCount }
    val verifFails = metrics.clients.values.sumOf {
        it.failuresByReason[DiagnosticReason.VERIFICATION_REQUIRED] ?: 0L
    }
    val anyCircuitOpen = sourceHealth.any { it.circuitOpen }
    return when {
        anyCircuitOpen || (verifFails > 0L && totalOk == 0L) -> StreamingHealthLevel.ATTENTION
        routeHealth.identityStage != IdentityStage.DEFAULT -> StreamingHealthLevel.FALLBACK
        else -> StreamingHealthLevel.GOOD
    }
}

private fun resolvePrimaryBrandedClient(metrics: EngineMetricsSnapshot): String? {
    val best = metrics.clients.entries
        .filter { it.value.successCount > 0L }
        .maxByOrNull { it.value.successCount }
        ?.key
    return best?.let(::formatYonsoundStreamLabel)
}

/**
 * Compact 1-line branded stream route summary row for Audio & Pemutaran.
 */
@Composable
internal fun StreamingRouteSummaryRow(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>,
    onClick: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    val level = resolveStreamingLevel(routeHealth, metrics, sourceHealth)
    val dotColor = when (level) {
        StreamingHealthLevel.GOOD -> Color(0xFF34A853)
        StreamingHealthLevel.FALLBACK -> Color(0xFFE09F3E)
        StreamingHealthLevel.ATTENTION -> MaterialTheme.colorScheme.error
    }
    val activeLabel = resolvePrimaryBrandedClient(metrics) ?: when (routeHealth.identityStage) {
        IdentityStage.DEFAULT -> "YonSound Stream"
        IdentityStage.NEW_ID -> strings.t("YonSound Adaptif", "YonSound Adaptive")
        IdentityStage.PROXY -> "YonSound Cadangan"
    }
    val avgLatencyMs = metrics.clients.values
        .filter { it.successCount > 0L && it.avgLatencyMs > 0L }
        .map { it.avgLatencyMs }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toLong()

    val stateLabel = when (level) {
        StreamingHealthLevel.GOOD -> strings.t("Normal", "Normal")
        StreamingHealthLevel.FALLBACK -> strings.t("Cadangan", "Backup")
        StreamingHealthLevel.ATTENTION -> strings.t("Perhatian", "Attention")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = strings.t("Rute Stream", "Stream Route"),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = buildString {
                append(activeLabel)
                append(" · ")
                append(stateLabel)
                if (avgLatencyMs != null) {
                    append(" · ~${avgLatencyMs}ms")
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Icon(
            imageVector = YonsoundIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun StreamingStatusCard(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>,
    settings: StreamingSettings,
    onRefreshRoutes: () -> Unit,
    onUpdateSettings: (StreamingSettings) -> Unit,
    onBuildDiagnosticsText: () -> String,
    isRefreshingRoutes: Boolean = false,
    embeddedInGroup: Boolean = false
) {
    val strings = LocalYonsoundStrings.current
    var showSheet by remember { mutableStateOf(false) }

    val totalOk = metrics.clients.values.sumOf { it.successCount }
    val totalFail = metrics.clients.values.sumOf { it.failureCount }
    val avgLatencyMs = metrics.clients.values
        .filter { it.successCount > 0L && it.avgLatencyMs > 0L }
        .map { it.avgLatencyMs }
        .takeIf { it.isNotEmpty() }
        ?.average()
        ?.toLong()

    val level = resolveStreamingLevel(routeHealth, metrics, sourceHealth)

    val dotColor = when (level) {
        StreamingHealthLevel.GOOD -> Color(0xFF34A853)
        StreamingHealthLevel.FALLBACK -> Color(0xFFE09F3E)
        StreamingHealthLevel.ATTENTION -> MaterialTheme.colorScheme.error
    }

    val statusTitle = when (level) {
        StreamingHealthLevel.GOOD -> strings.t("YonSound Stream · Normal", "YonSound Stream · Normal")
        StreamingHealthLevel.FALLBACK -> strings.t("YonSound Stream · Cadangan", "YonSound Stream · Backup")
        StreamingHealthLevel.ATTENTION -> strings.t("YonSound Stream · Perhatian", "YonSound Stream · Attention")
    }

    val activeClientName = resolvePrimaryBrandedClient(metrics)
    val routeSummary = buildString {
        append(
            activeClientName ?: when (routeHealth.identityStage) {
                IdentityStage.DEFAULT -> strings.t("Jalur utama", "Primary route")
                IdentityStage.NEW_ID -> strings.t("Jalur otomatis baru", "Fresh auto route")
                IdentityStage.PROXY -> "YonSound Cadangan"
            }
        )
        if (avgLatencyMs != null) {
            append(" · ~${avgLatencyMs} ms")
        }
        if (totalOk > 0L || totalFail > 0L) {
            append(" · $totalOk ok")
            if (totalFail > 0L) {
                append(if (strings.isIndonesian) ", $totalFail gagal" else ", $totalFail failed")
            }
        } else {
            append(strings.t(" · Siap memutar", " · Ready"))
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showSheet = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = routeSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SettingsPillButton(
                    text = if (isRefreshingRoutes) {
                        strings.t("Memeriksa…", "Checking…")
                    } else {
                        strings.t("Segarkan", "Refresh")
                    },
                    onClick = onRefreshRoutes,
                    isLoading = isRefreshingRoutes,
                    primary = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.t(
                        "Panduan, sumber cadangan & diagnostik",
                        "Guide, backup servers & diagnostics"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = YonsoundIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }

    if (embeddedInGroup) {
        content()
    } else {
        SettingsGroupCard { content() }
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
            isRefreshingRoutes = isRefreshingRoutes,
            onDismiss = { showSheet = false }
        )
    }
}

@Composable
internal fun StreamingGuideAndDetailsDialog(
    routeHealth: RouteHealth,
    metrics: EngineMetricsSnapshot,
    sourceHealth: List<StreamSourceHealth>,
    settings: StreamingSettings,
    onRefreshRoutes: () -> Unit,
    onUpdateSettings: (StreamingSettings) -> Unit,
    onBuildDiagnosticsText: () -> String,
    isRefreshingRoutes: Boolean = false,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = YonsoundIcons.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("Status YonSound Stream", "YonSound Stream Status"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.t("Panduan cepat & kontrol rute", "Quick guide & route controls"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Concise guide block
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f))
                        .padding(13.dp),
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
                            "Jika satu rute sibuk, YonSound otomatis pindah ke rute cadangan tanpa mengganggu lagu.",
                            "If one route is busy, YonSound switches automatically without interrupting playback."
                        )
                    )
                    GuideBullet(
                        title = strings.t("Akun tetap aman", "Account stays protected"),
                        body = strings.t(
                            "Rute anonim selalu dicoba lebih dulu. Akun login hanya jadi cadangan terakhir.",
                            "Anonymous routes are always tried first. Your signed-in account is only a last resort."
                        )
                    )
                }

                // Quick troubleshooting
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f))
                        .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = strings.t("Jika lagu gagal diputar", "If a song won't play"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    GuideStep(
                        number = "1",
                        text = strings.t(
                            "Ketuk Segarkan Jalur di bawah untuk membersihkan rute yang macet.",
                            "Tap Refresh Routes below to clear any stuck route."
                        )
                    )
                    GuideStep(
                        number = "2",
                        text = strings.t(
                            "Coba pindah Wi-Fi ↔ Data Seluler, atau aktifkan Proxy cadangan.",
                            "Switch Wi-Fi ↔ Mobile Data, or enable Backup Proxy."
                        )
                    )
                    GuideStep(
                        number = "3",
                        text = strings.t(
                            "Masuk di Akun untuk lagu terbatas, atau aktifkan Musik Lokal.",
                            "Sign in under Account for restricted tracks, or enable Local Music."
                        )
                    )
                }

                // Auto recovery toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.26f))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = strings.t("Pemulihan otomatis", "Automatic recovery"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = strings.t(
                                "Cari rute baru otomatis saat jaringan dibatasi.",
                                "Automatically finds a fresh route when throttled."
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CompactSettingsSwitch(
                        checked = settings.rotationEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings(settings.copy(rotationEnabled = enabled))
                        },
                        contentDescription = strings.t("Pemulihan otomatis", "Automatic recovery")
                    )
                }

                // Collapsible diagnostics & backup servers
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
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
                            text = strings.t("Sumber cadangan & diagnostik", "Backup servers & diagnostics"),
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
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            )

                            // SABR Backup Route toggle (Beta, opt-in)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Text(
                                        text = strings.t(
                                            "Jalur backup SABR (Beta)",
                                            "SABR backup route (Beta)"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = strings.t(
                                            "Aktif otomatis saat jalur utama buntu. Tetap anonim.",
                                            "Used automatically only if direct routes fail. Stays anonymous."
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                CompactSettingsSwitch(
                                    checked = settings.enableSabrFallback,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings(settings.copy(enableSabrFallback = enabled))
                                    },
                                    contentDescription = strings.t(
                                        "Jalur backup SABR (Beta)",
                                        "SABR backup route (Beta)"
                                    )
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = strings.t(
                                        "Server cadangan (opsional)",
                                        "Backup server (optional)"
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
                                    shape = RoundedCornerShape(12.dp),
                                    placeholder = { Text("https://server-kamu.example.com") },
                                    isError = urlError != null,
                                    supportingText = {
                                        Text(
                                            urlError ?: strings.t(
                                                "Pisahkan beberapa URL HTTPS dengan koma.",
                                                "Separate multiple HTTPS URLs with commas."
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
                                        SettingsPillButton(
                                            text = strings.save,
                                            primary = true,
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
                                        )
                                    }
                                }
                            }

                            // Branded route statistics (no raw internal client names!)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                sourceHealth.forEach { src ->
                                    val label = when (src.sourceId.trim().uppercase(Locale.ROOT)) {
                                        "PRIMARY_STREAM" -> strings.t("YonSound Stream (Utama)", "YonSound Stream (Primary)")
                                        "SECONDARY_INSTANCE" -> "YonSound Cadangan"
                                        "LOCAL_FALLBACK" -> "YonSound Lokal"
                                        "OFFLINE_DOWNLOAD" -> "YonSound Offline"
                                        else -> formatYonsoundStreamLabel(src.sourceId)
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
                                        val brandedName = formatYonsoundStreamLabel(client)
                                        Text(
                                            text = "$brandedName · ok=${stat.successCount} fail=${stat.failureCount} p95=${stat.p95LatencyMs}ms",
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

                            SettingsPillButton(
                                text = if (copied) {
                                    strings.t("Diagnostik aman disalin", "Safe diagnostics copied")
                                } else {
                                    strings.t("Salin diagnostik aman", "Copy safe diagnostics")
                                },
                                leadingIcon = YonsoundIcons.Dual.Copy,
                                onClick = {
                                    clipboard.setText(AnnotatedString(onBuildDiagnosticsText()))
                                    copied = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsPillButton(
                    text = if (isRefreshingRoutes) {
                        strings.t("Memeriksa jalur…", "Checking routes…")
                    } else {
                        strings.t("Segarkan Jalur", "Refresh Routes")
                    },
                    onClick = onRefreshRoutes,
                    isLoading = isRefreshingRoutes,
                    primary = true
                )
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
