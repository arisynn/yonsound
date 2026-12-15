package com.yonsound.engine.network

import com.yonsound.engine.api.YouTubeClientConfig
import java.io.File

/** Shared by the catalog, account client and background player within the process. */
internal object ClientProfileConfigs {
    @Volatile
    private var snapshot = lazyOf(YouTubeClientConfig())

    val current: YouTubeClientConfig get() = snapshot.value

    fun set(config: YouTubeClientConfig) {
        snapshot = lazyOf(config)
    }

    fun loadOnFirstUse(loader: () -> YouTubeClientConfig) {
        snapshot = lazy(loader)
    }
}

internal fun readClientProfileConfig(file: File): YouTubeClientConfig {
    // Leave room for one byte beyond the limit to reject oversized input.
    val bytes = ByteArray(16 * 1024 + 1)
    var length = 0
    file.inputStream().use { input ->
        while (length < bytes.size) {
            val count = input.read(bytes, length, bytes.size - length)
            if (count == -1) break
            length += count
        }
    }
    require(length < bytes.size) { "YouTube client configuration exceeds 16 KiB" }
    return YouTubeClientConfig.fromJson(bytes.decodeToString(endIndex = length, throwOnInvalidSequence = true))
}
