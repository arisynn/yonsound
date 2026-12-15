package com.yonsound.app.ui.settings

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Privacy-first anonymous daily active pulse (B.5).
 *
 * - Transparent opt-out toggle in Settings (default enabled).
 * - Sends at most 1 lightweight JSON POST per UTC day.
 * - Uses a fresh random daily UUID that rotates every UTC day and is discarded the next day,
 *   so it cannot track users across days. No IP retention, no device ID, no account/history data.
 * - Swallows all network/DNS/IO failures silently so UX is never impacted.
 */
internal object AnonymousPulseClient {
    const val PREFS_NAME = "yonsound_pulse_prefs"
    private const val KEY_ENABLED = "pulse_enabled"
    private const val KEY_LAST_SENT_DAY = "last_sent_day"
    private const val KEY_DAILY_TOKEN_DAY = "daily_token_day"
    private const val KEY_DAILY_TOKEN = "daily_token"
    private const val PULSE_ENDPOINT = "https://yonsound.my.id/api/pulse"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun isEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    suspend fun sendDailyPulseIfDue(context: Context, appVersion: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val appContext = context.applicationContext
                if (!isEnabled(appContext)) return@runCatching

                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val todayUtc = currentUtcDateString()
                if (prefs.getString(KEY_LAST_SENT_DAY, null) == todayUtc) {
                    return@runCatching
                }

                val dailyToken = resolveTodayRotatingToken(prefs, todayUtc)
                val payload = JSONObject().apply {
                    put("platform", "android")
                    put("version", appVersion.ifBlank { "unknown" })
                    put("dailyToken", dailyToken)
                }.toString()

                val request = Request.Builder()
                    .url(PULSE_ENDPOINT)
                    .post(payload.toRequestBody(jsonMediaType))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        prefs.edit().putString(KEY_LAST_SENT_DAY, todayUtc).apply()
                    }
                }
            }
        }
    }

    private fun resolveTodayRotatingToken(
        prefs: android.content.SharedPreferences,
        todayUtc: String
    ): String {
        val savedDay = prefs.getString(KEY_DAILY_TOKEN_DAY, null)
        val savedToken = prefs.getString(KEY_DAILY_TOKEN, null)
        if (savedDay == todayUtc && !savedToken.isNullOrBlank()) {
            return savedToken
        }
        val freshToken = UUID.randomUUID().toString()
        prefs.edit()
            .putString(KEY_DAILY_TOKEN_DAY, todayUtc)
            .putString(KEY_DAILY_TOKEN, freshToken)
            .apply()
        return freshToken
    }

    private fun currentUtcDateString(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }
}
