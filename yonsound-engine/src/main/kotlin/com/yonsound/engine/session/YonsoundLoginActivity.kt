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
        setContentView(
            FrameLayout(this).apply {
                fitsSystemWindows = true
                addView(webView)
            }
        )
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "https"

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
