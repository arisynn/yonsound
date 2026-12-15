package com.yonsound.engine.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val musicArtworkHosts = setOf(
    "lh3.googleusercontent.com",
    "lh4.googleusercontent.com",
    "lh5.googleusercontent.com",
    "lh6.googleusercontent.com",
    "yt3.ggpht.com",
    "yt3.googleusercontent.com"
)
private val musicArtworkSize = Regex("=w([0-9]+)-h([0-9]+)(?=-|$)")
private const val ARTWORK_SIZE_PX = 768

/** Keep the original cover and aspect ratio while requesting a larger CDN rendition. */
internal fun String?.withHighResolutionArtwork(): String? {
    val artwork = this ?: return null
    val url = artwork.toHttpUrlOrNull() ?: return artwork
    if (!url.isHttps) return artwork

    if (url.host in musicArtworkHosts) {
        val path = url.encodedPath
        val size = musicArtworkSize.find(path) ?: return artwork
        val width = size.groupValues[1].toIntOrNull() ?: return artwork
        val height = size.groupValues[2].toIntOrNull() ?: return artwork
        val longEdge = maxOf(width, height)
        if (minOf(width, height) < 1 || longEdge >= ARTWORK_SIZE_PX) return artwork
        val newWidth = (width * ARTWORK_SIZE_PX / longEdge).coerceAtLeast(1)
        val newHeight = (height * ARTWORK_SIZE_PX / longEdge).coerceAtLeast(1)
        val upgraded = path.replaceRange(size.range, "=w${newWidth}-h${newHeight}")
        return url.newBuilder().encodedPath(upgraded).build().toString()
    }

    // YouTube serves hqdefault for standard video thumbnail paths.
    if (url.host == "i.ytimg.com" || url.host == "img.youtube.com") {
        val segments = url.pathSegments
        if (segments.size == 3 && segments[0] == "vi" && segments[2] in setOf("default.jpg", "mqdefault.jpg")) {
            return url.newBuilder().setPathSegment(2, "hqdefault.jpg").build().toString()
        }
    }

    return artwork
}
