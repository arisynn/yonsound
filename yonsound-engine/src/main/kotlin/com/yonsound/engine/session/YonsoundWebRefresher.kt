package com.yonsound.engine.session

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.core.YonsoundDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Optional refresh using the cookies from the user's existing YouTube WebView session. */
internal class YonsoundWebRefresher(
    private val appContext: Context,
    private val keeper: YonsoundSessionKeeper,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    var enabled = false
        set(value) {
            field = value
            if (!value) main.post { if (!enabled) clearActive() }
        }

    private val main = Handler(Looper.getMainLooper())
    private var active: ActiveRefresh? = null
    private val finishRunnable = Runnable { finishActive(readCookies = true) }
    private val timeoutRunnable = Runnable { finishActive(readCookies = false) }

    private class ActiveRefresh(val web: WebView, val ticket: YonsoundSessionKeeper.WebRefresh)

    fun refreshIfDue() {
        if (enabled) main.post { startIfDue() }
    }

    private fun startIfDue() {
        if (active != null || !enabled) return
        val ticket = keeper.beginWebRefresh() ?: return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = clockMs()
        if (now - prefs.getLong(KEY_LAST_ATTEMPT, 0L) < REFRESH_EVERY_MS) return
        prefs.edit().putLong(KEY_LAST_ATTEMPT, now).apply()

        try {
            val existing = CookieManager.getInstance().getCookie(COOKIE_URL).orEmpty()
            if (YonsoundAuthSigner.parseSapisid(existing) != ticket.sapisid) {
                complete(ticket, null)
                return
            }
            val web = WebView(appContext)
            active = ActiveRefresh(web, ticket)
            web.settings.allowFileAccess = false
            web.settings.allowContentAccess = false
            web.settings.setSupportMultipleWindows(false)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                web.settings.safeBrowsingEnabled = true
            }
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            sanitizeWebViewUserAgent(web.settings.userAgentString)?.let { realDeviceUa ->
                web.settings.userAgentString = realDeviceUa
            }
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: android.webkit.WebResourceRequest
                ): Boolean = !isAllowedGoogleAuthUrl(request.url)

                override fun onPageFinished(view: WebView, url: String) {
                    val page = Uri.parse(url)
                    if (active?.web !== view || page.scheme != "https" || page.host != "music.youtube.com") return
                    main.removeCallbacks(finishRunnable)
                    main.postDelayed(finishRunnable, SETTLE_MS)
                }
            }
            main.postDelayed(timeoutRunnable, TIMEOUT_MS)
            web.onResume()
            web.loadUrl(START_URL)
        } catch (error: Exception) {
            YonsoundDiagnostics.failure(DiagnosticOperation.REFRESH_SESSION, error, "WEB")
            clearActive()
            complete(ticket, null)
        }
    }

    private fun finishActive(readCookies: Boolean) {
        val refresh = active ?: return
        val raw = if (enabled && readCookies) {
            runCatching { CookieManager.getInstance().getCookie(COOKIE_URL) }
                .onFailure { YonsoundDiagnostics.failure(DiagnosticOperation.REFRESH_SESSION, it, "WEB") }
                .getOrNull()
        } else {
            null
        }
        clearActive()
        if (enabled) complete(refresh.ticket, raw?.takeIf { YonsoundAuthSigner.parseSapisid(it) != null })
    }

    private fun clearActive() {
        val web = active?.web ?: return
        active = null
        main.removeCallbacks(finishRunnable)
        main.removeCallbacks(timeoutRunnable)
        web.stopLoading()
        web.destroy()
    }

    private fun complete(ticket: YonsoundSessionKeeper.WebRefresh, cookieHeader: String?) {
        scope.launch(Dispatchers.IO) {
            if (enabled) keeper.completeWebRefresh(ticket, cookieHeader)
        }
    }

    private companion object {
        const val PREFS_NAME = "yonsound_ytm_auth"
        const val KEY_LAST_ATTEMPT = "web_refresh_attempt_ms"
        const val START_URL = "https://music.youtube.com/"
        const val COOKIE_URL = "https://www.youtube.com"
        const val REFRESH_EVERY_MS = 3L * 24 * 60 * 60 * 1000
        const val SETTLE_MS = 8_000L
        const val TIMEOUT_MS = 60_000L
    }
}
