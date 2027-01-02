package com.yonsound.engine.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.yonsound.engine.core.YonsoundHttp
import com.yonsound.engine.core.withArtworkSize
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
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
 * Fast, OkHttp-backed, memory- and disk-bounded [BitmapLoader] for Media3's
 * [androidx.media3.session.MediaSession].
 *
 * Key guarantees for background / lock-screen skipping and Hyper Island (HyperOS & Android 13-17):
 * - Separate executors so background prefetching never starves the active track's artwork.
 * - Hash-keyed in-flight deduplication and immutable <=320px bitmaps shared across source URIs,
 *   [YonsoundArtworkContentProvider] `content://` URIs, and embedded `artworkData` bytes.
 * - Atomic disk JPEG cache populated before completing shared futures, paired with
 *   [YonsoundArtworkContentProvider.inFlightAwaiter] so SystemUI Binder reads wait for active fetches.
 */
@OptIn(UnstableApi::class)
internal class YonsoundMediaArtworkLoader(
    context: Context,
    private val maxDimensionPx: Int = MAX_NOTIFICATION_ARTWORK_PX
) : BitmapLoader {
    private val appContext = context.applicationContext
    private val diskCacheDir: File = YonsoundArtworkContentProvider.artworkCacheDir(appContext)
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

    private val hashToSourceUri = ConcurrentHashMap<String, Uri>()
    private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val decodedBytesCache = object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val inFlightLoads = ConcurrentHashMap<String, SettableFuture<Bitmap>>()
    private val cachedDiskHashes = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var activeProtectedHash: String? = null

    private val awaiter: (String, Long) -> Unit = { hash, timeoutMs ->
        runCatching {
            inFlightLoads[hash]?.get(timeoutMs, TimeUnit.MILLISECONDS)
        }
    }

    private val coldTrigger: (String) -> Unit = { hash ->
        if (!isCachedOnDisk(hash) && !inFlightLoads.containsKey(hash)) {
            val sourceUri = hashToSourceUri[hash]
            if (sourceUri != null) {
                loadBitmapInternal(sourceUri, highPriority = true)
            }
        }
    }

    init {
        YonsoundArtworkContentProvider.inFlightAwaiter = awaiter
        YonsoundArtworkContentProvider.coldLoadTrigger = coldTrigger
        runCatching {
            prefetchExecutor.execute { refreshDiskHashIndex() }
        }
    }

    private fun refreshDiskHashIndex() {
        val files = runCatching { diskCacheDir.listFiles() }.getOrNull() ?: return
        val live = HashSet<String>(files.size)
        for (file in files) {
            val name = file.name
            if (isValidArtworkFileName(name) && file.isFile && file.length() > 0L) {
                live.add(name.removeSuffix(".jpg"))
            }
        }
        cachedDiskHashes.retainAll(live)
        cachedDiskHashes.addAll(live)
    }

    private fun isOnMainThread(): Boolean = runCatching {
        val main = android.os.Looper.getMainLooper()
        main != null && android.os.Looper.myLooper() == main
    }.getOrDefault(false)

    fun setActiveProtectedHash(hash: String?) {
        activeProtectedHash = hash
    }

    fun getCachedBitmap(hash: String): Bitmap? {
        synchronized(bitmapCache) {
            bitmapCache.get(hash)?.takeUnless { it.isRecycled }?.let { return it }
        }
        synchronized(decodedBytesCache) {
            decodedBytesCache.get(hash)?.takeUnless { it.isRecycled }?.let { return it }
        }
        return null
    }

    /**
     * Registers a non-provider artwork source [uri] and returns its SHA-256 hash key.
     * Never overwrites [hashToSourceUri] with a [YonsoundArtworkContentProvider] URI.
     */
    fun registerSourceUri(uri: Uri): String {
        val raw = uri.toString()
        val providerHash = extractArtworkHashFromProviderUriString(raw, appContext.packageName)
        if (providerHash != null) return providerHash
        val hash = artworkSourceHash(raw)
        hashToSourceUri[hash] = uri
        return hash
    }

    fun isCachedOnDisk(hash: String): Boolean {
        if (!isValidArtworkFileName("$hash.jpg")) return false
        if (cachedDiskHashes.contains(hash)) return true
        if (isOnMainThread()) return false
        val exists = File(diskCacheDir, "$hash.jpg").let { it.isFile && it.length() > 0L }
        if (exists) cachedDiskHashes.add(hash)
        return exists
    }

    fun isInFlight(hash: String): Boolean = inFlightLoads.containsKey(hash)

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
        return decodeAndCacheEmbeddedBytes(bytesKey, data)
    }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        metadata.artworkUri?.let { uri ->
            return loadBitmap(uri)
        }
        metadata.artworkData?.takeIf { it.isNotEmpty() }?.let { bytes ->
            return decodeBitmap(bytes)
        }
        return null
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        loadBitmapInternal(uri, highPriority = true)

    fun prefetchActive(uri: Uri?) {
        val target = uri ?: return
        if (target.toString().isBlank()) return
        loadBitmapInternal(target, highPriority = true)
    }

    fun prefetch(uri: Uri?) {
        val target = uri ?: return
        val raw = target.toString()
        if (raw.isBlank()) return
        val hash = extractArtworkHashFromProviderUriString(raw, appContext.packageName)
            ?: artworkSourceHash(raw)
        synchronized(bitmapCache) {
            if (bitmapCache.get(hash)?.isRecycled == false) return
        }
        if (inFlightLoads.containsKey(hash)) return
        loadBitmapInternal(target, highPriority = false)
    }

    fun loadForActiveTrack(sourceUri: Uri, onDiskReady: (hash: String) -> Unit) {
        if (sourceUri.toString().isBlank()) return
        val hash = registerSourceUri(sourceUri)
        val wasOnDisk = isCachedOnDisk(hash)
        val cachedInMemory = synchronized(bitmapCache) {
            bitmapCache.get(hash)?.takeUnless { it.isRecycled }
        }
        if (cachedInMemory != null && !wasOnDisk) {
            val existing = inFlightLoads[hash]
            val targetFuture: SettableFuture<Bitmap>
            if (existing != null) {
                targetFuture = existing
            } else {
                val created = SettableFuture.create<Bitmap>()
                val winner = inFlightLoads.putIfAbsent(hash, created)
                if (winner != null) {
                    targetFuture = winner
                } else {
                    targetFuture = created
                    try {
                        activeExecutor.execute {
                            try {
                                writeBitmapToDiskAtomic(hash, cachedInMemory)
                                created.set(cachedInMemory)
                            } catch (error: Throwable) {
                                created.setException(error)
                            } finally {
                                inFlightLoads.remove(hash, created)
                            }
                        }
                    } catch (rejected: Throwable) {
                        inFlightLoads.remove(hash, created)
                        created.setException(rejected)
                    }
                }
            }
            targetFuture.addListener(
                {
                    if (targetFuture.isDone && !targetFuture.isCancelled && isCachedOnDisk(hash)) {
                        onDiskReady(hash)
                    }
                },
                activeExecutor
            )
            return
        }
        val future = loadBitmapInternal(sourceUri, highPriority = true)
        if (!wasOnDisk) {
            future.addListener(
                {
                    if (future.isDone && !future.isCancelled && isCachedOnDisk(hash)) {
                        onDiskReady(hash)
                    }
                },
                activeExecutor
            )
        }
    }

    fun ensureEmbeddedBytesCached(data: ByteArray, onDiskReady: (hash: String) -> Unit): String {
        val hash = artworkBytesCacheKey(data)
        if (data.isEmpty()) return hash
        val hasMemory = synchronized(decodedBytesCache) {
            decodedBytesCache.get(hash)?.isRecycled == false
        }
        if (hasMemory && isCachedOnDisk(hash)) return hash
        val future = decodeAndCacheEmbeddedBytes(hash, data)
        future.addListener(
            {
                if (future.isDone && !future.isCancelled && isCachedOnDisk(hash)) {
                    onDiskReady(hash)
                }
            },
            activeExecutor
        )
        return hash
    }

    private fun decodeAndCacheEmbeddedBytes(
        bytesKey: String,
        data: ByteArray
    ): ListenableFuture<Bitmap> {
        inFlightLoads[bytesKey]?.let { existing ->
            return existing
        }
        val created = SettableFuture.create<Bitmap>()
        val raceWinner = inFlightLoads.putIfAbsent(bytesKey, created)
        if (raceWinner != null) {
            return raceWinner
        }
        try {
            activeExecutor.execute {
                try {
                    val existing = synchronized(decodedBytesCache) {
                        decodedBytesCache.get(bytesKey)?.takeUnless { it.isRecycled }
                    }
                    val bitmap = existing
                        ?: decodeDownsampledBitmap(data, maxDimensionPx)?.let(::ensureImmutable)
                        ?: throw IOException("Could not decode notification artwork bytes")
                    if (!isCachedOnDisk(bytesKey)) {
                        writeBitmapToDiskAtomic(bytesKey, bitmap)
                    }
                    synchronized(decodedBytesCache) {
                        decodedBytesCache.put(bytesKey, bitmap)
                    }
                    synchronized(bitmapCache) {
                        bitmapCache.put(bytesKey, bitmap)
                    }
                    created.set(bitmap)
                } catch (error: Throwable) {
                    created.setException(error)
                } finally {
                    inFlightLoads.remove(bytesKey, created)
                }
            }
        } catch (rejected: Throwable) {
            inFlightLoads.remove(bytesKey, created)
            created.setException(rejected)
        }
        return created
    }

    private fun loadBitmapInternal(uri: Uri, highPriority: Boolean): ListenableFuture<Bitmap> {
        val rawUri = uri.toString()
        if (rawUri.isBlank()) {
            return Futures.immediateFailedFuture(IOException("Blank artwork URI"))
        }
        val providerHash = extractArtworkHashFromProviderUriString(rawUri, appContext.packageName)
        val hash: String
        val sourceUri: Uri?
        if (providerHash != null) {
            hash = providerHash
            sourceUri = hashToSourceUri[providerHash]
        } else {
            hash = registerSourceUri(uri)
            sourceUri = uri
        }
        synchronized(bitmapCache) {
            bitmapCache.get(hash)?.takeUnless { it.isRecycled }?.let { cached ->
                return Futures.immediateFuture(cached)
            }
        }
        inFlightLoads[hash]?.let { existing ->
            return existing
        }
        val created = SettableFuture.create<Bitmap>()
        val raceWinner = inFlightLoads.putIfAbsent(hash, created)
        if (raceWinner != null) {
            return raceWinner
        }
        // Re-check cache after claiming in-flight slot to eliminate any finish/check race.
        synchronized(bitmapCache) {
            bitmapCache.get(hash)?.takeUnless { it.isRecycled }?.let { cached ->
                inFlightLoads.remove(hash, created)
                created.set(cached)
                return created
            }
        }
        val targetExecutor = if (highPriority) activeExecutor else prefetchExecutor
        try {
            targetExecutor.execute {
                try {
                    val bitmap = loadAndCacheBitmap(hash, sourceUri)
                        ?: throw IOException("Could not load artwork for $uri")
                    created.set(bitmap)
                } catch (error: Throwable) {
                    created.setException(error)
                } finally {
                    inFlightLoads.remove(hash, created)
                }
            }
        } catch (rejected: Throwable) {
            inFlightLoads.remove(hash, created)
            created.setException(rejected)
        }
        return created
    }

    private fun loadAndCacheBitmap(hash: String, sourceUri: Uri?): Bitmap? {
        val diskFile = File(diskCacheDir, "$hash.jpg")
        if (diskFile.isFile && diskFile.length() > 0L) {
            cachedDiskHashes.add(hash)
            val diskBytes = runCatching {
                diskFile.inputStream().use { readBoundedBytes(it, MAX_DOWNLOAD_BYTES) }
            }.getOrNull()
            if (diskBytes != null && diskBytes.isNotEmpty()) {
                val diskBitmap = decodeDownsampledBitmap(diskBytes, maxDimensionPx)?.let(::ensureImmutable)
                if (diskBitmap != null) {
                    runCatching { diskFile.setLastModified(System.currentTimeMillis()) }
                    synchronized(bitmapCache) {
                        bitmapCache.put(hash, diskBitmap)
                    }
                    return diskBitmap
                }
            }
        }

        if (sourceUri == null) return null
        val bytes = when (sourceUri.scheme?.lowercase()) {
            "http", "https" -> fetchRemoteBytesWithFallback(sourceUri.toString())
            "content", "file" -> readLocalUriBytes(sourceUri)
            else -> null
        } ?: return null

        val bitmap = decodeDownsampledBitmap(bytes, maxDimensionPx)?.let(::ensureImmutable) ?: return null
        // Write disk file and populate memory cache BEFORE completing the shared future so any
        // awaiting ContentProvider.openFile() or MediaSession listener sees ready state immediately.
        writeBitmapToDiskAtomic(hash, bitmap)
        synchronized(bitmapCache) {
            bitmapCache.put(hash, bitmap)
        }
        return bitmap
    }

    private fun writeBitmapToDiskAtomic(hash: String, bitmap: Bitmap): Boolean {
        if (!isValidArtworkFileName("$hash.jpg")) return false
        return runCatching {
            if (!diskCacheDir.exists()) {
                diskCacheDir.mkdirs()
            }
            val jpegBytes = compressToBoundedJpeg(bitmap, MAX_DISK_JPEG_BYTES) ?: return@runCatching false
            val target = File(diskCacheDir, "$hash.jpg")
            val tmpFile = File(diskCacheDir, "$hash.${Thread.currentThread().id}.tmp")
            try {
                FileOutputStream(tmpFile).use { out ->
                    out.write(jpegBytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                if (!tmpFile.renameTo(target)) {
                    tmpFile.copyTo(target, overwrite = true)
                    tmpFile.delete()
                }
            } catch (error: Throwable) {
                runCatching { tmpFile.delete() }
                throw error
            }
            val written = target.isFile && target.length() > 0L
            if (written) {
                cachedDiskHashes.add(hash)
            }
            val protected = activeProtectedHash?.let { setOf(it) } ?: emptySet()
            pruneOldestArtworkFiles(diskCacheDir, MAX_DISK_CACHE_FILES, protected)
            if (cachedDiskHashes.size > MAX_DISK_CACHE_FILES) {
                refreshDiskHashIndex()
            }
            written
        }.getOrDefault(false)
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

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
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

    private fun ensureImmutable(bitmap: Bitmap): Bitmap {
        if (!bitmap.isMutable) return bitmap
        val immutable = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        if (immutable != null && immutable !== bitmap) {
            bitmap.recycle()
            return immutable
        }
        return bitmap
    }

    private fun compressToBoundedJpeg(bitmap: Bitmap, maxBytes: Int): ByteArray? = runCatching {
        var quality = 86
        while (quality >= 38) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= maxBytes) return@runCatching bytes
            quality -= 12
        }
        null
    }.getOrNull()

    fun release() {
        if (YonsoundArtworkContentProvider.inFlightAwaiter === awaiter) {
            YonsoundArtworkContentProvider.inFlightAwaiter = null
        }
        if (YonsoundArtworkContentProvider.coldLoadTrigger === coldTrigger) {
            YonsoundArtworkContentProvider.coldLoadTrigger = null
        }
        activeProtectedHash = null
        activeExecutor.shutdownNow()
        prefetchExecutor.shutdownNow()
        inFlightLoads.values.forEach { it.cancel(false) }
        inFlightLoads.clear()
        cachedDiskHashes.clear()
        hashToSourceUri.clear()
        synchronized(bitmapCache) { bitmapCache.evictAll() }
        synchronized(decodedBytesCache) { decodedBytesCache.evictAll() }
    }

    private companion object {
        const val MAX_NOTIFICATION_ARTWORK_PX = 384
        const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
        const val MAX_DISK_CACHE_FILES = 48
        const val MAX_DISK_JPEG_BYTES = 180 * 1024
        const val CACHE_MAX_ENTRIES = 24
    }
}
