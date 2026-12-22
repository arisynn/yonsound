package com.yonsound.engine.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import com.yonsound.engine.api.AudioCacheStats
import com.yonsound.engine.api.AudioQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.TreeSet

/**
 * Singleton Media3 [SimpleCache] manager for remote streaming audio segments (`cacheDir/audio_stream`).
 *
 * Features:
 * - Configurable max cache size (default 150 MB; supports 0 / 50 MB / 150 MB / 300 MB).
 * - Automatic disk-space safeguard: clamps to 50 MB when usable space < 1 GB, and bypasses caching
 *   when usable space < 250 MB or configured limit == 0.
 * - Adaptive LRU eviction + non-blocking startup TTL sweep removing spans untouched > 10 days.
 * - Container-safe per-track eviction (`evictTrack`) and safe `clear()` via `Cache.removeResource`
 *   without ever deleting the directory underneath an open [SimpleCache].
 *
 * Invariant: Lives in `com.yonsound.engine.playback` (excluded from `desktop` pure-JVM build).
 */
@OptIn(UnstableApi::class)
internal object YonsoundAudioCache {
    const val DEFAULT_MAX_BYTES = AudioCacheStats.DEFAULT_MAX_BYTES
    const val LOW_SPACE_THRESHOLD_BYTES = 1024L * 1024L * 1024L // 1 GB
    const val LOW_SPACE_CAP_BYTES = 50L * 1024L * 1024L // 50 MB
    const val CRITICAL_SPACE_THRESHOLD_BYTES = 250L * 1024L * 1024L // 250 MB
    const val ENTRY_TTL_MS = 10L * 24L * 60L * 60L * 1000L // 10 days
    private const val CACHE_DIR_NAME = "audio_stream"
    private const val PREFS_NAME = "yonsound_audio_cache"
    private const val KEY_MAX_BYTES = "max_cache_bytes"

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var cacheRootDir: File? = null

    /** Single authoritative source of truth for the configured cache limit (CACHE-03). */
    @Volatile
    private var configuredMaxBytes: Long = DEFAULT_MAX_BYTES

    private var maxBytesExplicitlySet: Boolean = false

    @Volatile
    private var simpleCache: SimpleCache? = null

    private val evictor = AdaptiveLruCacheEvictor { effectiveMaxBytes() }

    fun init(appContext: Context) {
        val ctx = appContext.applicationContext
        if (simpleCache != null) return
        val initialized: SimpleCache? = synchronized(lock) {
            if (simpleCache != null) return@synchronized simpleCache
            val sharedPrefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sharedPrefs
            if (maxBytesExplicitlySet) {
                runCatching { sharedPrefs.edit().putLong(KEY_MAX_BYTES, configuredMaxBytes).apply() }
            } else {
                configuredMaxBytes = sharedPrefs.getLong(KEY_MAX_BYTES, DEFAULT_MAX_BYTES).coerceAtLeast(0L)
            }
            cacheRootDir = ctx.cacheDir
            val dir = File(ctx.cacheDir, CACHE_DIR_NAME)
            dir.mkdirs()
            runCatching {
                SimpleCache(dir, evictor, StandaloneDatabaseProvider(ctx))
            }.getOrNull()?.also { created ->
                simpleCache = created
            }
        }
        if (initialized != null) {
            ioScope.launch {
                sweepExpiredEntries(initialized)
                evictor.evictToCurrentLimit(initialized)
            }
        }
    }

    fun cacheKey(trackId: String, quality: AudioQuality): String = "${trackId}:${quality.name}"

    fun configuredMaxBytes(): Long = synchronized(lock) { configuredMaxBytes }

    fun effectiveMaxBytes(): Long {
        val configured = configuredMaxBytes()
        if (configured <= 0L) return 0L
        val usable = runCatching { cacheRootDir?.usableSpace }.getOrNull() ?: return configured
        return when {
            usable < CRITICAL_SPACE_THRESHOLD_BYTES -> 0L
            usable < LOW_SPACE_THRESHOLD_BYTES -> minOf(configured, LOW_SPACE_CAP_BYTES)
            else -> configured
        }
    }

    fun isCachingEnabled(): Boolean = simpleCache != null && effectiveMaxBytes() > 0L

    fun currentSizeBytes(): Long = runCatching {
        simpleCache?.cacheSpace ?: 0L
    }.getOrDefault(0L)

    fun setMaxSizeBytes(maxBytes: Long) {
        val safe = maxBytes.coerceAtLeast(0L)
        val active: SimpleCache?
        synchronized(lock) {
            configuredMaxBytes = safe
            maxBytesExplicitlySet = true
            runCatching { prefs?.edit()?.putLong(KEY_MAX_BYTES, safe)?.apply() }
            active = simpleCache
        }
        if (active == null) return
        ioScope.launch {
            if (safe == 0L) {
                clearInternal(active)
            } else {
                evictor.evictToCurrentLimit(active)
            }
        }
    }

    /**
     * Evicts all cached quality keys for [trackId] cleanly via [SimpleCache.removeResource].
     * Called on manual route switch or [androidx.media3.common.ParserException] to prevent
     * `audio/mp4` vs `audio/webm` container corruption.
     */
    fun evictTrack(trackId: String) {
        if (trackId.isBlank()) return
        val active = simpleCache ?: return
        val prefix = "$trackId:"
        val keysToEvict = LinkedHashSet<String>()
        AudioQuality.entries.forEach { q -> keysToEvict += cacheKey(trackId, q) }
        runCatching {
            active.keys.forEach { key ->
                if (key == trackId || key.startsWith(prefix)) keysToEvict += key
            }
        }
        keysToEvict.forEach { key ->
            runCatching { active.removeResource(key) }
        }
    }

    /**
     * Safely empties the cache through Media3's official API without deleting the folder while
     * [SimpleCache] is open.
     */
    fun clear() {
        val active = simpleCache ?: return
        clearInternal(active)
    }

    private fun clearInternal(cache: SimpleCache) {
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        keys.forEach { key ->
            runCatching { cache.removeResource(key) }
        }
    }

    private fun sweepExpiredEntries(cache: SimpleCache) {
        val now = System.currentTimeMillis()
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        for (key in keys) {
            val spans = runCatching { cache.getCachedSpans(key).toList() }.getOrDefault(emptyList())
            if (spans.isEmpty()) continue
            val newestTouch = spans.maxOfOrNull { it.lastTouchTimestamp } ?: 0L
            if (newestTouch > 0L && now - newestTouch > ENTRY_TTL_MS) {
                runCatching { cache.removeResource(key) }
            }
        }
    }

    fun createCacheDataSourceFactory(upstreamFactory: DataSource.Factory): DataSource.Factory? {
        val active = simpleCache ?: return null
        return CacheDataSource.Factory()
            .setCache(active)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheKeyFactory(CacheKeyFactory { dataSpec -> dataSpec.key ?: dataSpec.uri.toString() })
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @OptIn(UnstableApi::class)
    internal class AdaptiveLruCacheEvictor(
        private val maxBytesProvider: () -> Long
    ) : CacheEvictor {
        private val lock = Any()
        private val leastRecentlyUsed = TreeSet<CacheSpan> { lhs, rhs ->
            val diff = lhs.lastTouchTimestamp.compareTo(rhs.lastTouchTimestamp)
            if (diff != 0) diff else lhs.compareTo(rhs)
        }
        /** Spans currently locked / non-removable; kept counted in [currentSize] and retried on [onSpanRemoved] (CACHE-01). */
        private val lockedSpans = LinkedHashSet<CacheSpan>()
        private var currentSize = 0L
        private val inEvictLoop = ThreadLocal.withInitial { false }

        internal fun trackedSizeBytes(): Long = synchronized(lock) { currentSize }
        internal fun lockedSpanCount(): Int = synchronized(lock) { lockedSpans.size }

        override fun requiresCacheSpanTouches(): Boolean = true

        override fun onCacheInitialized() = Unit

        override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
            if (length != C.LENGTH_UNSET.toLong()) {
                evictCache(cache, length)
            }
        }

        override fun onSpanAdded(cache: Cache, span: CacheSpan) {
            synchronized(lock) {
                if (leastRecentlyUsed.add(span)) {
                    currentSize += span.length
                }
            }
            evictCache(cache, 0L)
        }

        override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
            var shouldRetryEviction = false
            synchronized(lock) {
                val removedLru = leastRecentlyUsed.remove(span)
                val removedLocked = lockedSpans.remove(span)
                if (removedLru || removedLocked) {
                    currentSize = (currentSize - span.length).coerceAtLeast(0L)
                }
                if (lockedSpans.isNotEmpty() && !inEvictLoop.get()) {
                    leastRecentlyUsed.addAll(lockedSpans)
                    lockedSpans.clear()
                    shouldRetryEviction = currentSize > maxBytesProvider().coerceAtLeast(0L)
                }
            }
            if (shouldRetryEviction) {
                evictCache(cache, 0L)
            }
        }

        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
            synchronized(lock) {
                val removedLru = leastRecentlyUsed.remove(oldSpan)
                val removedLocked = lockedSpans.remove(oldSpan)
                if (removedLru || removedLocked) {
                    currentSize = (currentSize - oldSpan.length).coerceAtLeast(0L)
                }
                if (leastRecentlyUsed.add(newSpan)) {
                    currentSize += newSpan.length
                }
            }
            evictCache(cache, 0L)
        }

        fun evictToCurrentLimit(cache: Cache) {
            synchronized(lock) {
                if (lockedSpans.isNotEmpty()) {
                    leastRecentlyUsed.addAll(lockedSpans)
                    lockedSpans.clear()
                }
            }
            evictCache(cache, 0L)
        }

        private fun evictCache(cache: Cache, requiredSpace: Long) {
            if (inEvictLoop.get()) return
            inEvictLoop.set(true)
            try {
                val limit = maxBytesProvider().coerceAtLeast(0L)
                while (true) {
                    val oldest = synchronized(lock) {
                        if (currentSize + requiredSpace <= limit || leastRecentlyUsed.isEmpty()) {
                            null
                        } else {
                            leastRecentlyUsed.first()
                        }
                    } ?: break
                    runCatching { cache.removeSpan(oldest) }
                    synchronized(lock) {
                        // If removeSpan did not trigger onSpanRemoved (span is locked/in-use),
                        // move it to lockedSpans WITHOUT decrementing currentSize so accounting stays exact.
                        if (leastRecentlyUsed.remove(oldest)) {
                            lockedSpans.add(oldest)
                        }
                    }
                }
            } finally {
                inEvictLoop.set(false)
            }
        }
    }
}
