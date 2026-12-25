package com.yonsound.engine.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.withArtworkSize
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Computes a stable SHA-256 cache key for inline `artworkData` bytes so Media3's
 * `MediaSessionLegacyStub` gets synchronous cache hits from `decodeBitmap` instead of
 * flashing `ALBUM_ART = null` on background track transitions.
 */
internal fun artworkBytesCacheKey(data: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(data)
    val hex = CharArray(digest.size * 2)
    val chars = "0123456789abcdef"
    for (i in digest.indices) {
        val v = digest[i].toInt() and 0xFF
        hex[i * 2] = chars[v ushr 4]
        hex[i * 2 + 1] = chars[v and 0x0F]
    }
    return String(hex)
}

/**
 * Fast, OkHttp-backed, memory-bounded [BitmapLoader] for Media3's [androidx.media3.session.MediaSession].
 *
 * Key guarantees for background / lock-screen skipping (HyperOS & Android 13-17):
 * - Separate executors so background prefetching never starves the active track's artwork.
 * - In-flight request deduplication so `MediaSessionLegacyStub`, `DefaultMediaNotificationProvider`,
 *   and `YonsoundMediaService` share one HTTP download per cover URL.
 * - Synchronous `decodeBitmap(data)` hits for already-decoded `artworkData` bytes so
 *   `MediaSessionLegacyStub.updateMetadataIfChanged()` never clears `ALBUM_ART` to `null`.
 */
@OptIn(UnstableApi::class)
internal class YonsoundMediaArtworkLoader(
    context: Context,
    private val maxDimensionPx: Int = MAX_NOTIFICATION_ARTWORK_PX
) : BitmapLoader {
    private val appContext = context.applicationContext
    private val httpClient = YonsoundHttp.defaultClient().newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val activeExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "yonsound-art-active").apply { isDaemon = true }
    }
    private val prefetchExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "yonsound-art-prefetch").apply { isDaemon = true }
    }

    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val decodedBytesCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val jpegBytesCache = object : LruCache<String, ByteArray>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: ByteArray): Int = 1
    }
    private val inFlightLoads = ConcurrentHashMap<String, SettableFuture<Bitmap>>()

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/", ignoreCase = true)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        if (data.isEmpty()) {
            return Futures.immediateFailedFuture(IOException("Empty artwork bytes"))
        }
        val bytesKey = artworkBytesCacheKey(data)
        synchronized(decodedBytesCache) {
            decodedBytesCache.get(bytesKey)?.takeUnless { it.isRecycled }?.let { cached ->
                return Futures.immediateFuture(cached)
            }
        }
        val future = SettableFuture.create<Bitmap>()
        activeExecutor.execute {
            try {
                val bitmap = decodeDownsampledBitmap(data, maxDimensionPx)
                    ?: throw IOException("Could not decode notification artwork bytes")
                synchronized(decodedBytesCache) {
                    decodedBytesCache.put(bytesKey, bitmap)
                }
                future.set(bitmap)
            } catch (error: Throwable) {
                future.setException(error)
            }
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        loadBitmapInternal(uri, highPriority = true)

    private fun loadBitmapInternal(uri: Uri, highPriority: Boolean): ListenableFuture<Bitmap> {
        val cacheKey = uri.toString()
        if (cacheKey.isBlank()) {
            return Futures.immediateFailedFuture(IOException("Blank artwork URI"))
        }
        synchronized(bitmapCache) {
            bitmapCache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { cached ->
                return Futures.immediateFuture(cached)
            }
        }
        inFlightLoads[cacheKey]?.let { existing ->
            return existing
        }
        val created = SettableFuture.create<Bitmap>()
        val raceWinner = inFlightLoads.putIfAbsent(cacheKey, created)
        if (raceWinner != null) {
            return raceWinner
        }
        // Re-check cache after claiming in-flight slot to eliminate any finish/check race.
        synchronized(bitmapCache) {
            bitmapCache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { cached ->
                inFlightLoads.remove(cacheKey, created)
                created.set(cached)
                return created
            }
        }
        val targetExecutor = if (highPriority) activeExecutor else prefetchExecutor
        try {
            targetExecutor.execute {
                try {
                    val bitmap = loadAndCacheBitmap(uri, cacheKey)
                        ?: throw IOException("Could not load artwork for $uri")
                    created.set(bitmap)
                } catch (error: Throwable) {
                    created.setException(error)
                } finally {
                    inFlightLoads.remove(cacheKey, created)
                }
            }
        } catch (rejected: Throwable) {
            inFlightLoads.remove(cacheKey, created)
            created.setException(rejected)
        }
        return created
    }

    fun getCachedJpegBytes(uri: Uri?): ByteArray? {
        val key = uri?.toString()?.takeIf { it.isNotBlank() } ?: return null
        return synchronized(jpegBytesCache) { jpegBytesCache.get(key) }
    }

    fun prefetch(uri: Uri?) {
        val target = uri ?: return
        val key = target.toString()
        if (key.isBlank()) return
        synchronized(bitmapCache) {
            if (bitmapCache.get(key)?.isRecycled == false) return
        }
        if (inFlightLoads.containsKey(key)) return
        loadBitmapInternal(target, highPriority = false)
    }

    fun loadJpegBytesAsync(uri: Uri, onLoaded: (ByteArray?) -> Unit) {
        val key = uri.toString()
        if (key.isBlank()) {
            onLoaded(null)
            return
        }
        synchronized(jpegBytesCache) {
            jpegBytesCache.get(key)?.let { cached ->
                onLoaded(cached)
                return
            }
        }
        val future = loadBitmapInternal(uri, highPriority = true)
        future.addListener(
            {
                val bytes = if (future.isDone && !future.isCancelled) {
                    synchronized(jpegBytesCache) { jpegBytesCache.get(key) }
                } else {
                    null
                }
                onLoaded(bytes)
            },
            activeExecutor
        )
    }

    private fun loadAndCacheBitmap(uri: Uri, cacheKey: String): Bitmap? {
        val bytes = when (uri.scheme?.lowercase()) {
            "http", "https" -> fetchRemoteBytesWithFallback(uri.toString())
            "content", "file" -> readLocalUriBytes(uri)
            else -> null
        } ?: return null

        val bitmap = decodeDownsampledBitmap(bytes, maxDimensionPx) ?: return null
        val compactJpeg = compressToBoundedJpeg(bitmap, MAX_METADATA_ARTWORK_BYTES)
        // Populate all caches BEFORE completing the shared future so any immediate
        // MediaSessionLegacyStub decodeBitmap() call returns a synchronous hit.
        if (compactJpeg != null) {
            val bytesKey = artworkBytesCacheKey(compactJpeg)
            synchronized(decodedBytesCache) {
                decodedBytesCache.put(bytesKey, bitmap)
            }
            synchronized(jpegBytesCache) {
                jpegBytesCache.put(cacheKey, compactJpeg)
            }
        }
        synchronized(bitmapCache) {
            bitmapCache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    private fun fetchRemoteBytesWithFallback(originalUrl: String): ByteArray? {
        val sizedUrl = originalUrl.withArtworkSize(maxDimensionPx) ?: originalUrl
        val candidates = if (sizedUrl != originalUrl) listOf(sizedUrl, originalUrl) else listOf(originalUrl)
        for (url in candidates) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "YonSound-Android")
                .build()
            val bytes = runCatching {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body ?: return@use null
                    val contentLength = body.contentLength()
                    if (contentLength > MAX_DOWNLOAD_BYTES) return@use null
                    body.byteStream().use { input -> readBoundedBytes(input, MAX_DOWNLOAD_BYTES) }
                }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        return null
    }

    private fun readLocalUriBytes(uri: Uri): ByteArray? = runCatching {
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            readBoundedBytes(input, MAX_DOWNLOAD_BYTES)
        }
    }.getOrNull()

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun decodeDownsampledBitmap(bytes: ByteArray, maxPx: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null
        var sampleSize = 1
        while (maxOf(srcW / sampleSize, srcH / sampleSize) > maxPx * 2) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return null
        val maxSide = maxOf(decoded.width, decoded.height)
        if (maxSide <= maxPx) return decoded
        val scale = maxPx.toFloat() / maxSide.toFloat()
        val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
        val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun compressToBoundedJpeg(bitmap: Bitmap, maxBytes: Int): ByteArray? = runCatching {
        var quality = 86
        while (quality >= 50) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= maxBytes) return@runCatching bytes
            quality -= 12
        }
        null
    }.getOrNull()

    fun release() {
        activeExecutor.shutdownNow()
        prefetchExecutor.shutdownNow()
        inFlightLoads.values.forEach { it.cancel(false) }
        inFlightLoads.clear()
        synchronized(bitmapCache) { bitmapCache.evictAll() }
        synchronized(decodedBytesCache) { decodedBytesCache.evictAll() }
        synchronized(jpegBytesCache) { jpegBytesCache.evictAll() }
    }

    private companion object {
        const val MAX_NOTIFICATION_ARTWORK_PX = 512
        const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
        const val MAX_METADATA_ARTWORK_BYTES = 256 * 1024
        const val CACHE_MAX_ENTRIES = 24
    }
}
