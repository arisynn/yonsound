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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Fast, OkHttp-backed, memory-bounded [BitmapLoader] for Media3's [androidx.media3.session.MediaSession].
 *
 * Ensures lock-screen and notification-shade artwork stays sharp, loads reliably over mobile data,
 * prefetches cleanly ahead of track transitions, and respects Android 17 notification bitmap memory limits.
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

    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "yonsound-artwork-loader").apply { isDaemon = true }
    }

    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    private val jpegBytesCache = object : LruCache<String, ByteArray>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: ByteArray): Int = 1
    }

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/", ignoreCase = true)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        executor.execute {
            try {
                val bitmap = decodeDownsampledBitmap(data, maxDimensionPx)
                    ?: throw IOException("Could not decode notification artwork bytes")
                future.set(bitmap)
            } catch (error: Throwable) {
                future.setException(error)
            }
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val cacheKey = uri.toString()
        synchronized(bitmapCache) {
            bitmapCache.get(cacheKey)?.takeUnless { it.isRecycled }?.let { cached ->
                return Futures.immediateFuture(cached)
            }
        }
        val future = SettableFuture.create<Bitmap>()
        executor.execute {
            try {
                val bitmap = loadAndCacheBitmap(uri, cacheKey)
                    ?: throw IOException("Could not load artwork for $uri")
                future.set(bitmap)
            } catch (error: Throwable) {
                future.setException(error)
            }
        }
        return future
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
        executor.execute {
            runCatching { loadAndCacheBitmap(target, key) }
        }
    }

    fun loadJpegBytesAsync(uri: Uri, onLoaded: (ByteArray?) -> Unit) {
        val key = uri.toString()
        synchronized(jpegBytesCache) {
            jpegBytesCache.get(key)?.let { cached ->
                onLoaded(cached)
                return
            }
        }
        executor.execute {
            val bytes = runCatching {
                loadAndCacheBitmap(uri, key)
                synchronized(jpegBytesCache) { jpegBytesCache.get(key) }
            }.getOrNull()
            onLoaded(bytes)
        }
    }

    private fun loadAndCacheBitmap(uri: Uri, cacheKey: String): Bitmap? {
        val bytes = when (uri.scheme?.lowercase()) {
            "http", "https" -> fetchRemoteBytesWithFallback(uri.toString())
            "content", "file" -> readLocalUriBytes(uri)
            else -> null
        } ?: return null

        val bitmap = decodeDownsampledBitmap(bytes, maxDimensionPx) ?: return null
        val compactJpeg = compressToBoundedJpeg(bitmap, MAX_METADATA_ARTWORK_BYTES)
        synchronized(bitmapCache) {
            bitmapCache.put(cacheKey, bitmap)
        }
        if (compactJpeg != null) {
            synchronized(jpegBytesCache) {
                jpegBytesCache.put(cacheKey, compactJpeg)
            }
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
        executor.shutdownNow()
        synchronized(bitmapCache) { bitmapCache.evictAll() }
        synchronized(jpegBytesCache) { jpegBytesCache.evictAll() }
    }

    private companion object {
        const val MAX_NOTIFICATION_ARTWORK_PX = 512
        const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
        const val MAX_METADATA_ARTWORK_BYTES = 256 * 1024
        const val CACHE_MAX_ENTRIES = 16
    }
}
