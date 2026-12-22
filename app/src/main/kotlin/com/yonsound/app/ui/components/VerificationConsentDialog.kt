package com.yonsound.app.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yonsound.app.MainActivity
import com.yonsound.app.R
import com.yonsound.app.state.VerificationConsentRequest
import com.yonsound.app.ui.settings.buildSanitizedDeviceWebViewUserAgent
import com.yonsound.app.ui.settings.isAllowedAuthWebViewUrl
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import kotlinx.coroutines.delay

internal const val EXTRA_OPEN_VERIFICATION_CONSENT = "open_verification_consent"
internal const val EXTRA_VERIFICATION_TRACK_ID = "verification_track_id"
internal const val EXTRA_VERIFICATION_TRACK_TITLE = "verification_track_title"
internal const val EXTRA_VERIFICATION_REASON = "verification_reason"

private const val VERIFICATION_CHANNEL_ID = "yonsound_verification_consent"
private const val VERIFICATION_NOTIFICATION_ID = 4109
private const val VERIFICATION_ENTRY_URL = "https://music.youtube.com/"
private const val VERIFICATION_HOST = "music.youtube.com"
private const val OVERLAY_FALLBACK_TIMEOUT_MS = 3_500L

private const val EXTRACT_VISITOR_DATA_JS =
    "(function(){try{return (window.ytcfg && window.ytcfg.get) ? (window.ytcfg.get('VISITOR_DATA') || '') : '';}catch(e){return '';}})()"

/**
 * Posts a Play-Protect-safe background notification asking the user for opt-in verification
 * consent when playback is blocked while the app is in the background.
 */
internal fun postVerificationConsentNotification(
    context: Context,
    request: VerificationConsentRequest,
    isIndonesian: Boolean
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val channelName = if (isIndonesian) "Verifikasi Pemutaran" else "Playback Verification"
    val channelDesc = if (isIndonesian) {
        "Pemberitahuan saat pemutaran musik membutuhkan verifikasi singkat"
    } else {
        "Alerts when music playback needs a quick verification check"
    }
    val channel = NotificationChannel(
        VERIFICATION_CHANNEL_ID,
        channelName,
        NotificationManager.IMPORTANCE_DEFAULT
    ).apply {
        description = channelDesc
    }
    manager.createNotificationChannel(channel)

    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_OPEN_VERIFICATION_CONSENT, true)
        putExtra(EXTRA_VERIFICATION_TRACK_ID, request.trackId)
        putExtra(EXTRA_VERIFICATION_TRACK_TITLE, request.trackTitle)
        putExtra(EXTRA_VERIFICATION_REASON, request.reason)
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        VERIFICATION_NOTIFICATION_ID,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val title = if (isIndonesian) "Verifikasi pemutaran diperlukan" else "Playback verification needed"
    val trackPart = request.trackTitle?.takeIf { it.isNotBlank() }?.let { "\"$it\" " }.orEmpty()
    val body = if (isIndonesian) {
        "Pemutaran ${trackPart}tertahan karena semua jalur normal dibatasi. Ketuk untuk verifikasi."
    } else {
        "Playback ${trackPart}paused because normal routes are restricted. Tap to verify."
    }
    val actionLabel = if (isIndonesian) "Lanjutkan / Verifikasi" else "Continue / Verify"

    val action = Notification.Action.Builder(null as Icon?, actionLabel, pendingIntent).build()
    val notification = Notification.Builder(context, VERIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.media3_notification_small_icon)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(pendingIntent)
        .addAction(action)
        .setAutoCancel(true)
        .build()

    runCatching { manager.notify(VERIFICATION_NOTIFICATION_ID, notification) }
}

internal fun cancelVerificationConsentNotification(context: Context) {
    runCatching {
        context.getSystemService(NotificationManager::class.java)?.cancel(VERIFICATION_NOTIFICATION_ID)
    }
}

/**
 * Foreground opt-in consent dialog shown only when all normal streaming routes (Direct + SABR + rotation)
 * are exhausted and user permission is needed before opening the visible verification WebView.
 */
@Composable
internal fun VerificationConsentDialog(
    request: VerificationConsentRequest,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    YonsoundGlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = YonsoundIcons.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.t("Verifikasi koneksi", "Verify connection"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    request.trackTitle?.takeIf { it.isNotBlank() }?.let { title ->
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = strings.t(
                    "Semua jalur pemutaran normal sedang dibatasi jaringan. Izinkan YonSound membuka pemeriksaan verifikasi singkat agar lagu bisa dilanjutkan?",
                    "All normal playback routes are currently restricted. Allow YonSound to open a quick verification check to resume playback?"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.t("Verifikasi Sekarang", "Verify Now"),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.t("Nanti", "Later"),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Play-Protect-safe visible modal WebView for opt-in verification.
 * Uses a normal-sized visible WebView (NEVER 0px/hidden) with strict security hardening,
 * covered by a clean loading overlay that automatically disappears after 3.5 seconds
 * if user interaction is needed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun VerificationWebViewModal(
    onCompleted: (visitorData: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var showLoadingOverlay by remember { mutableStateOf(true) }
    var completed by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        delay(OVERLAY_FALLBACK_TIMEOUT_MS)
        if (!completed) {
            showLoadingOverlay = false
        }
    }

    fun finishWithWebView(view: WebView?) {
        if (completed) return
        if (view == null) {
            completed = true
            onCompleted(null)
            return
        }
        view.evaluateJavascript(EXTRACT_VISITOR_DATA_JS) { raw ->
            if (!completed) {
                completed = true
                onCompleted(parseJsStringResult(raw))
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = strings.t("Verifikasi Pemutaran", "Playback Verification"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    ),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(YonsoundIcons.Close, contentDescription = strings.close)
                        }
                    },
                    actions = {
                        if (!showLoadingOverlay) {
                            TextButton(onClick = { finishWithWebView(webViewRef) }) {
                                Text(strings.done, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        WebView(context).apply {
                            webViewRef = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                settings.safeBrowsingEnabled = true
                            }
                            settings.userAgentString =
                                buildSanitizedDeviceWebViewUserAgent(settings.userAgentString)
                            cookieManager.setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    return !isAllowedAuthWebViewUrl(request?.url?.toString())
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (completed) return
                                    val parsed = url?.let(Uri::parse) ?: return
                                    val isYtmPage = parsed.scheme == "https" &&
                                        parsed.host.equals(VERIFICATION_HOST, ignoreCase = true)
                                    val path = parsed.path.orEmpty()
                                    val isChallenge = path.contains("sorry", ignoreCase = true) ||
                                        path.contains("consent", ignoreCase = true)
                                    if (isYtmPage && !isChallenge) {
                                        view?.evaluateJavascript(EXTRACT_VISITOR_DATA_JS) { raw ->
                                            val visitorData = parseJsStringResult(raw)
                                            if (!completed && !visitorData.isNullOrBlank()) {
                                                completed = true
                                                onCompleted(visitorData)
                                            }
                                        }
                                    } else {
                                        showLoadingOverlay = false
                                    }
                                }
                            }
                            loadUrl(VERIFICATION_ENTRY_URL)
                        }
                    },
                    onRelease = { webView ->
                        if (webViewRef === webView) webViewRef = null
                        webView.stopLoading()
                        webView.destroy()
                    }
                )

                AnimatedVisibility(
                    visible = showLoadingOverlay,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(34.dp),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = strings.t(
                                    "Memverifikasi koneksi pemutaran…",
                                    "Verifying playback connection…"
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = strings.t(
                                    "Tunggu sebentar. Jika dibutuhkan interaksi, halaman akan tampil otomatis.",
                                    "Just a moment. If interaction is needed, the page will appear automatically."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun parseJsStringResult(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
    val unquoted = if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
        trimmed.substring(1, trimmed.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    } else {
        trimmed
    }
    return unquoted.trim().takeIf { it.isNotBlank() && it != "null" }
}
