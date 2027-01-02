package com.yonsound.engine.session

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import com.yonsound.engine.playback.YonsoundSourceBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONTokener

/**
 * Sign-in screen owned by the engine. The user signs in (and completes any check Google
 * shows) themselves; the engine only reads the resulting youtube.com session cookies.
 */
class YonsoundLoginActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private lateinit var webView: WebView
    private var saving = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        val container = FrameLayout(this).apply {
            fitsSystemWindows = true
            setOnApplyWindowInsetsListener { view, insets ->
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime()
                    )
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom
                    )
                }
                insets
            }
            addView(webView)
        }
        setContentView(container)
        container.requestApplyInsets()
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.setSupportMultipleWindows(false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.settings.safeBrowsingEnabled = true
        }
        sanitizeWebViewUserAgent(webView.settings.userAgentString)?.let { realDeviceUa ->
            webView.settings.userAgentString = realDeviceUa
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !isAllowedGoogleAuthUrl(request.url)

            override fun onPageFinished(view: WebView, url: String) = captureSession(url)
        }
        webView.loadUrl(LOGIN_URL)
    }

    private fun captureSession(url: String) {
        if (saving || !url.startsWith("${YonsoundAuthSigner.YTM_ORIGIN}/")) return
        val cookies = CookieManager.getInstance().getCookie("https://www.youtube.com") ?: return
        if (YonsoundAuthSigner.parseSapisid(cookies) == null) return
        saving = true
        webView.evaluateJavascript("(window.ytcfg && ytcfg.get('VISITOR_DATA')) || ''") { raw ->
            val visitor = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                ?.takeIf { it.isNotBlank() }
            scope.launch(Dispatchers.Main) {
                val saved = YonsoundSourceBridge.webLoginHandler?.invoke(cookies, visitor) == true
                val message = if (saved) "Berhasil masuk" else "Gagal menyimpan sesi. Coba lagi."
                Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
    }
}

/**
 * Allowlist for interactive sign-in & silent cookie refresh WebViews: strictly HTTPS on
 * Google / YouTube domains so compromised redirects cannot hijack the WebView session.
 */
internal fun isAllowedGoogleAuthUrl(uri: android.net.Uri?): Boolean {
    if (uri == null || !uri.scheme.equals("https", ignoreCase = true)) return false
    return isAllowedGoogleAuthHost(uri.host)
}

internal fun isAllowedGoogleAuthHost(rawHost: String?): Boolean {
    val host = rawHost?.trim()?.lowercase()?.trimEnd('.') ?: return false
    if (host.isEmpty()) return false
    return host == "youtube.com" ||
        host.endsWith(".youtube.com") ||
        host == "google.com" ||
        host.endsWith(".google.com") ||
        host == "googleapis.com" ||
        host.endsWith(".googleapis.com") ||
        host == "gstatic.com" ||
        host.endsWith(".gstatic.com") ||
        host == "googleusercontent.com" ||
        host.endsWith(".googleusercontent.com") ||
        host == "googlevideo.com" ||
        host.endsWith(".googlevideo.com") ||
        host == "youtube-nocookie.com" ||
        host.endsWith(".youtube-nocookie.com") ||
        host == "google.co.id" ||
        host.endsWith(".google.co.id") ||
        host.matches(Regex("""^(?:[a-z0-9-]+\.)?google\.[a-z]{2,3}(?:\.[a-z]{2})?$"""))
}

/**
 * Builds a Google-Sign-In-compatible User-Agent from the device's real WebView UA by stripping
 * the `; wv` WebView token and `Version/x.x` marker while preserving the actual Android version,
 * real `Build.MODEL`, and installed Chrome WebView version (never spoofing a hardcoded model).
 */
internal fun sanitizeWebViewUserAgent(rawUserAgent: String?): String? {
    val raw = rawUserAgent?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val cleaned = raw
        .replace(Regex("""\s*;\s*wv\b""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\bVersion/\S+\s*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    return cleaned.takeIf { it.isNotEmpty() }
}
