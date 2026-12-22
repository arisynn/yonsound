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
private val ytimgThumbnailFiles = setOf(
    "default.jpg",
    "mqdefault.jpg",
    "hqdefault.jpg",
    "sddefault.jpg",
    "maxresdefault.jpg"
)
private const val ARTWORK_SIZE_PX = 768

/**
 * Resize supported catalog CDN artwork URLs to a target long-edge dimension [px], supporting both
 * upscaling and downscaling while preserving aspect ratio. Signed, non-HTTPS, unknown, or local
 * URLs are returned unchanged.
 */
fun String?.withArtworkSize(px: Int): String? {
    val artwork = this ?: return null
    if (px <= 0) return artwork
    val url = artwork.toHttpUrlOrNull() ?: return artwork
    if (!url.isHttps || url.query != null || url.username.isNotEmpty() || url.password.isNotEmpty()) {
        return artwork
    }

    if (url.host in musicArtworkHosts) {
        val path = url.encodedPath
        val size = musicArtworkSize.find(path) ?: return artwork
        val width = size.groupValues[1].toIntOrNull() ?: return artwork
        val height = size.groupValues[2].toIntOrNull() ?: return artwork
        val longEdge = maxOf(width, height)
        if (minOf(width, height) < 1 || longEdge > 16_384) return artwork
        val target = px.coerceIn(64, 1200)
        if (longEdge == target) return artwork
        val newWidth = (width * target / longEdge).coerceAtLeast(1)
        val newHeight = (height * target / longEdge).coerceAtLeast(1)
        val resized = path.replaceRange(size.range, "=w${newWidth}-h${newHeight}")
        return url.newBuilder().encodedPath(resized).build().toString()
    }

    if (url.host == "i.ytimg.com" || url.host == "img.youtube.com") {
        val segments = url.pathSegments
        if (segments.size == 3 && segments[0] == "vi" && segments[2] in ytimgThumbnailFiles) {
            val targetFile = if (px <= 240) "mqdefault.jpg" else "hqdefault.jpg"
            if (segments[2] == targetFile) return artwork
            return url.newBuilder().setPathSegment(2, targetFile).build().toString()
        }
    }

    return artwork
}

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

/** Resizable catalog CDNs only. Do not rewrite private, signed, unknown, or local paths. */
internal fun String.searchRendition(targetPx: Int): String {
    val url = toHttpUrlOrNull() ?: return this
    if (!url.isHttps || url.query != null || url.username.isNotEmpty() || url.password.isNotEmpty()) return this
    if (url.host in musicArtworkHosts) {
        val path = url.encodedPath
        val size = musicArtworkSize.find(path) ?: return this
        val w = size.groupValues[1].toIntOrNull() ?: return this
        val h = size.groupValues[2].toIntOrNull() ?: return this
        val bucket = when {
            targetPx <= 144 -> 144
            targetPx <= 192 -> 192
            targetPx <= 256 -> 256
            targetPx <= 384 -> 384
            else -> 512
        }
        val edge = minOf(w, h)
        if (edge <= bucket || maxOf(w, h) > 16_384) return this
        val smaller = path.replaceRange(size.range, "=w${w * bucket / edge}-h${h * bucket / edge}")
        return url.newBuilder().encodedPath(smaller).build().toString()
    }
    if (url.host == "i.ytimg.com" || url.host == "img.youtube.com") {
        val parts = url.pathSegments
        if (parts.size == 3 && parts[0] == "vi" && parts[2] == "hqdefault.jpg" && targetPx <= 180) {
            return url.newBuilder().setPathSegment(2, "mqdefault.jpg").build().toString()
        }
    }
    return this
}
