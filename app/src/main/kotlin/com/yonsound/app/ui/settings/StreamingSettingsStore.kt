package com.yonsound.app.ui.settings

import android.content.Context
import androidx.compose.runtime.Immutable

internal const val DEFAULT_AUDIO_CACHE_LIMIT_MB = 150
internal val ALLOWED_AUDIO_CACHE_LIMITS_MB = listOf(0, 50, 150, 300)

internal fun sanitizeAudioCacheLimitMb(rawMb: Int): Int =
    if (rawMb in ALLOWED_AUDIO_CACHE_LIMITS_MB) rawMb else DEFAULT_AUDIO_CACHE_LIMIT_MB

@Immutable
internal data class StreamingSettings(
    val rotationEnabled: Boolean = true,
    val secondarySourceUrl: String = "",
    val audioCacheLimitMb: Int = DEFAULT_AUDIO_CACHE_LIMIT_MB,
    val enableSabrFallback: Boolean = false
) {
    val secondarySourceUrls: List<String>
        get() = secondarySourceUrl
            .split(',', '\n')
            .map { it.trim().trimEnd('/') }
            .filter { it.startsWith("https://") && it.length <= 256 && it.all { ch -> ch in '!'..'~' } }
            .distinct()

    val audioCacheLimitBytes: Long
        get() = sanitizeAudioCacheLimitMb(audioCacheLimitMb).toLong() * 1024L * 1024L
}

internal class StreamingSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): StreamingSettings = StreamingSettings(
        rotationEnabled = prefs.getBoolean(KEY_ROTATION_ENABLED, true),
        secondarySourceUrl = prefs.getString(KEY_SECONDARY_URL, "").orEmpty(),
        audioCacheLimitMb = sanitizeAudioCacheLimitMb(
            prefs.getInt(KEY_AUDIO_CACHE_LIMIT_MB, DEFAULT_AUDIO_CACHE_LIMIT_MB)
        ),
        enableSabrFallback = prefs.getBoolean(KEY_ENABLE_SABR_FALLBACK, false)
    )

    fun save(settings: StreamingSettings) {
        prefs.edit()
            .putBoolean(KEY_ROTATION_ENABLED, settings.rotationEnabled)
            .putString(KEY_SECONDARY_URL, settings.secondarySourceUrl.trim())
            .putInt(KEY_AUDIO_CACHE_LIMIT_MB, sanitizeAudioCacheLimitMb(settings.audioCacheLimitMb))
            .putBoolean(KEY_ENABLE_SABR_FALLBACK, settings.enableSabrFallback)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "yonsound_streaming_prefs"
        const val KEY_ROTATION_ENABLED = "rotation_enabled"
        const val KEY_SECONDARY_URL = "secondary_url"
        const val KEY_AUDIO_CACHE_LIMIT_MB = "audio_cache_limit_mb"
        const val KEY_ENABLE_SABR_FALLBACK = "enable_sabr_fallback"
    }
}
