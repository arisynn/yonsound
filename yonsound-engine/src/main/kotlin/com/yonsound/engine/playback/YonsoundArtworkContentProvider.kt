package com.yonsound.engine.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

internal const val ARTWORK_DISK_CACHE_DIR = "media_artwork"
internal const val ARTWORK_AUTHORITY_SUFFIX = ".media_artwork"
internal const val ARTWORK_OPEN_FILE_AWAIT_TIMEOUT_MS = 4_000L

private const val STALE_TMP_FILE_AGE_MS = 60_000L
private val ARTWORK_FILE_NAME_REGEX = Regex("^[0-9a-f]{64}\\.jpg$")

/**
 * Computes a deterministic lowercase 64-character SHA-256 hex digest for an artwork source key.
 * Pure-JVM safe (no Android framework calls).
 */
internal fun artworkSourceHash(sourceKey: String): String =
    artworkBytesCacheKey(sourceKey.toByteArray(Charsets.UTF_8))

/**
 * Validates that [name] is strictly a lowercase 64-hex SHA-256 filename ending in `.jpg`.
 */
internal fun isValidArtworkFileName(name: String?): Boolean =
    name != null && name.length == 68 && ARTWORK_FILE_NAME_REGEX.matches(name)

/**
 * Builds the `content://` URI string served by [YonsoundArtworkContentProvider].
 * Positive [revision] values append `?v=<revision>` to bust SystemUI / Hyper Island URI caches.
 */
internal fun buildArtworkProviderUriString(
    packageName: String,
    hash: String,
    revision: Int = 0
): String {
    val base = "content://$packageName$ARTWORK_AUTHORITY_SUFFIX/$hash.jpg"
    return if (revision <= 0) base else "$base?v=$revision"
}

/**
 * Extracts a validated 64-hex artwork hash from a matching provider `content://` URI string,
 * ignoring optional `?query` and `#fragment` suffixes. Pure-JVM safe (does not call `Uri.parse`).
 */
internal fun extractArtworkHashFromProviderUriString(
    uriString: String?,
    packageName: String
): String? {
    if (uriString.isNullOrBlank()) return null
    val prefix = "content://$packageName$ARTWORK_AUTHORITY_SUFFIX/"
    if (!uriString.startsWith(prefix)) return null
    val fileName = uriString.substring(prefix.length)
        .substringBefore('?')
        .substringBefore('#')
    if (!isValidArtworkFileName(fileName)) return null
    return fileName.removeSuffix(".jpg")
}

/**
 * Prunes the oldest `.jpg` files in [dir] so at most [maxFiles] remain (ascending by
 * `lastModified()`, tie-breaking by `name`). Any hash in [protectedHashes] is never evicted.
 * Unrelated non-`.jpg` files are ignored, while stale `.tmp` files older than 60 seconds are deleted.
 */
internal fun pruneOldestArtworkFiles(
    dir: File,
    maxFiles: Int,
    protectedHashes: Set<String> = emptySet()
) {
    if (!dir.isDirectory) return
    val children = dir.listFiles() ?: return
    val nowMs = System.currentTimeMillis()
    val jpgFiles = ArrayList<File>(children.size)
    for (file in children) {
        if (!file.isFile) continue
        when {
            file.name.endsWith(".jpg") -> jpgFiles.add(file)
            file.name.endsWith(".tmp") && (nowMs - file.lastModified()) > STALE_TMP_FILE_AGE_MS -> {
                runCatching { file.delete() }
            }
        }
    }
    val safeMax = maxFiles.coerceAtLeast(0)
    if (jpgFiles.size <= safeMax) return
    jpgFiles.sortWith(compareBy<File>({ it.lastModified() }, { it.name }))
    var toDelete = jpgFiles.size - safeMax
    for (file in jpgFiles) {
        if (toDelete <= 0) break
        val hash = file.name.removeSuffix(".jpg")
        if (hash in protectedHashes) continue
        if (runCatching { file.delete() }.getOrDefault(false)) {
            toDelete--
        }
    }
}

private fun acceptsJpegMimeFilter(mimeTypeFilter: String?): Boolean {
    if (mimeTypeFilter.isNullOrBlank()) return false
    val normalized = mimeTypeFilter.trim().lowercase()
    return normalized == "*/*" || normalized == "image/*" || normalized == "image/jpeg" || normalized == "image/jpg"
}

/**
 * Read-only exported [ContentProvider] serving cached JPEG track artwork by SHA-256 key so
 * SystemUI, HyperOS lock screen, and Hyper Island can fetch album art reliably via `content://`
 * URIs without IPC bitmap drops or inline `artworkData` Binder churn.
 *
 * Invariant: FQCN `com.yonsound.engine.playback.YonsoundArtworkContentProvider` is registered in
 * `AndroidManifest.xml` with authority `${applicationId}.media_artwork` and kept in `consumer-rules.pro`.
 */
class YonsoundArtworkContentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (uri.pathSegments.size == 1 && isValidArtworkFileName(uri.lastPathSegment)) "image/jpeg" else null

    override fun getStreamTypes(uri: Uri, mimeTypeFilter: String): Array<String>? =
        if (uri.pathSegments.size == 1 &&
            isValidArtworkFileName(uri.lastPathSegment) &&
            acceptsJpegMimeFilter(mimeTypeFilter)
        ) {
            arrayOf("image/jpeg")
        } else {
            null
        }

    override fun openTypedAssetFile(
        uri: Uri,
        mimeTypeFilter: String,
        opts: Bundle?
    ): AssetFileDescriptor? {
        if (!acceptsJpegMimeFilter(mimeTypeFilter)) {
            throw FileNotFoundException("Unsupported mime type: $mimeTypeFilter")
        }
        val pfd = openFile(uri, "r")
        return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("Read-only artwork provider")
        }
        val pathSegments = uri.pathSegments
        val fileName = uri.lastPathSegment
        if (pathSegments.size != 1 || !isValidArtworkFileName(fileName)) {
            throw FileNotFoundException("Invalid artwork key")
        }
        val ctx = context ?: throw FileNotFoundException("Missing provider context")
        val baseDir = artworkCacheDir(ctx).canonicalFile
        val target = File(baseDir, fileName!!).canonicalFile
        if (target.parentFile != baseDir) {
            throw SecurityException("Path traversal blocked")
        }
        if (!target.isFile || target.length() <= 0L) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                val hash = fileName.removeSuffix(".jpg")
                coldLoadTrigger?.invoke(hash)
                inFlightAwaiter?.invoke(
                    hash,
                    ARTWORK_OPEN_FILE_AWAIT_TIMEOUT_MS
                )
            }
        }
        if (!target.isFile || target.length() <= 0L) {
            throw FileNotFoundException("Artwork not cached")
        }
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Read-only artwork provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only artwork provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Read-only artwork provider")

    companion object {
        @Volatile
        internal var inFlightAwaiter: ((hash: String, timeoutMs: Long) -> Unit)? = null

        @Volatile
        internal var coldLoadTrigger: ((hash: String) -> Unit)? = null

        internal fun artworkCacheDir(context: Context): File =
            File(context.applicationContext.cacheDir, ARTWORK_DISK_CACHE_DIR)
    }
}
