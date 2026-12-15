package com.yonsound.app.ui.settings

import android.content.Context

internal data class StreamingSettings(
    val rotationEnabled: Boolean = true,
    val secondarySourceUrl: String = ""
) {
    val secondarySourceUrls: List<String>
        get() = secondarySourceUrl
            .split(',', '\n')
            .map { it.trim().trimEnd('/') }
            .filter { it.startsWith("https://") && it.length <= 256 && it.all { ch -> ch in '!'..'~' } }
            .distinct()
}

internal class StreamingSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): StreamingSettings = StreamingSettings(
        rotationEnabled = prefs.getBoolean(KEY_ROTATION_ENABLED, true),
        secondarySourceUrl = prefs.getString(KEY_SECONDARY_URL, "").orEmpty()
    )

    fun save(settings: StreamingSettings) {
        prefs.edit()
            .putBoolean(KEY_ROTATION_ENABLED, settings.rotationEnabled)
            .putString(KEY_SECONDARY_URL, settings.secondarySourceUrl.trim())
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "yonsound_streaming_prefs"
        const val KEY_ROTATION_ENABLED = "rotation_enabled"
        const val KEY_SECONDARY_URL = "secondary_url"
    }
}
