package com.yonsound.app.ui.settings

import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val YTM_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F"
private const val YTM_HOST = "music.youtube.com"
private val WEBVIEW_WV_MARKER = Regex(";\\s*wv\\b", RegexOption.IGNORE_CASE)
private val WEBVIEW_VERSION_TOKEN = Regex("\\bVersion/\\S+\\s*", RegexOption.IGNORE_CASE)
private val MULTI_WHITESPACE = Regex("\\s{2,}")

/**
 * Derives a Google Sign-In compatible User-Agent from the device's real WebView User-Agent
 * by stripping only the WebView markers (`; wv` and `Version/x.x `), preserving the real
 * Android OS version, device model, and installed Chrome WebView version.
 */
internal fun buildSanitizedDeviceWebViewUserAgent(rawUserAgent: String?): String {
    val raw = rawUserAgent?.trim().orEmpty()
    if (raw.isEmpty()) {
        val release = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "14"
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        return "Mozilla/5.0 (Linux; Android $release; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
    return raw
        .replace(WEBVIEW_WV_MARKER, "")
        .replace(WEBVIEW_VERSION_TOKEN, "")
        .replace(MULTI_WHITESPACE, " ")
        .trim()
}

/**
 * Full-screen WebView sign-in modal for YonSound YouTube Music account synchronization.
 * Captures SAPISID cookies automatically once Google redirects to music.youtube.com.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun YonsoundAccountDialog(
    onCookieCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var captured by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { visible = true }

    fun dismissSmooth() {
        if (dismissing) return
        if (!animEnabled) {
            onDismiss()
            return
        }
        dismissing = true
        visible = false
        scope.launch {
            delay(175L)
            onDismiss()
        }
    }

    val slideFrac by animateFloatAsState(
        targetValue = if (visible || !animEnabled) 0f else 1f,
        animationSpec = if (visible) {
            spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(170, easing = YonsoundMotion.EmphasizedAccelerate)
        },
        label = "yt_login_slide"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (visible || !animEnabled) 1f else 0f,
        animationSpec = tween(if (visible) 200 else 150),
        label = "yt_login_alpha"
    )

    Dialog(
        onDismissRequest = ::dismissSmooth,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = size.height * 0.14f * slideFrac
                    alpha = contentAlpha
                },
            topBar = {
                val closeInteraction = remember { MutableInteractionSource() }
                TopAppBar(
                    title = { Text("Masuk ke YouTube Music") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = ::dismissSmooth,
                            interactionSource = closeInteraction,
                            modifier = Modifier.pressBounceScale(closeInteraction, pressedScale = 0.90f)
                        ) {
                            Icon(YonsoundIcons.Close, contentDescription = "Tutup")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AnimatedVisibility(
                    visible = loading,
                    enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString =
                                buildSanitizedDeviceWebViewUserAgent(settings.userAgentString)
                            cookieManager.setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loading = false
                                    val page = url?.let(Uri::parse)
                                    if (!captured && page?.scheme == "https" && page.host == YTM_HOST) {
                                        val cookie = cookieManager.getCookie("https://$YTM_HOST").orEmpty()
                                        if (cookie.contains("SAPISID=") || cookie.contains("__Secure-3PAPISID=")) {
                                            captured = true
                                            onCookieCaptured(cookie)
                                        }
                                    }
                                }
                            }
                            loadUrl(YTM_LOGIN_URL)
                        }
                    },
                    onRelease = { webView ->
                        webView.stopLoading()
                        webView.destroy()
                    }
                )
            }
        }
    }
}
