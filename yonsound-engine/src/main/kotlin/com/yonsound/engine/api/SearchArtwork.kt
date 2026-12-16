package com.yonsound.engine.api

import com.yonsound.engine.core.searchRendition
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Select the URL **before** the image loader fetches the bytes. Never replace the URL in
 * TrackItem: the player, notification and library need the original full size artwork.
 */
fun searchArtworkUrl(url: String?, targetPx: Int): String? {
    if (url == null || targetPx !in 1..512) return url
    val available = ThumbnailVariants.smallestFit(url, targetPx)
    if (available != null && available.first <= maxOf(256, targetPx * 2)) return available.second
    val resized = url.searchRendition(targetPx)
    return if (resized != url) resized else available?.second ?: url
}

/** Small, memory-only index for opaque CDN variants supplied together in a catalog response. */
internal object ThumbnailVariants {
    private val variants = object : LinkedHashMap<String, List<Pair<Int, String>>>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<Int, String>>>?) =
            size > 512
    }

    fun remember(full: String, options: List<Pair<Int, String>>) {
        if (options.size < 2) return
        val source = full.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return
        val safe = options.asSequence().filter { (edge, raw) ->
            val candidate = raw.toHttpUrlOrNull()
            edge > 0 && candidate != null && candidate.isHttps &&
                candidate.host == source.host && candidate.port == source.port &&
                candidate.username.isEmpty() && candidate.password.isEmpty()
        }.sortedBy { it.first }.take(12).toList()
        if (safe.size >= 2) synchronized(variants) { variants[full] = safe }
    }

    fun smallestFit(full: String, target: Int): Pair<Int, String>? = synchronized(variants) {
        variants[full]?.firstOrNull { it.first >= target }
    }
}
