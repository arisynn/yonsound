package com.yonsound.engine.streaming

import com.yonsound.engine.api.AudioQuality
import com.yonsound.engine.api.ResolvedStream

/** Bounded, thread-safe cache for signed audio URLs. */
class YonsoundStreamCache(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class CacheKey(val trackId: String, val quality: AudioQuality)
    private val entries = LinkedHashMap<CacheKey, ResolvedStream>(16, 0.75f, true)

    @Synchronized
    fun get(trackId: String, quality: AudioQuality): ResolvedStream? {
        val key = CacheKey(trackId, quality)
        val cached = entries[key] ?: return null
        if (clockMs() >= cached.expiresAtEpochMs) {
            entries.remove(key)
            return null
        }
        return cached
    }

    @Synchronized
    fun put(quality: AudioQuality, stream: ResolvedStream) {
        entries[CacheKey(stream.trackId, quality)] = stream
        if (entries.size > 128) {
            val oldest = entries.keys.iterator()
            oldest.next()
            oldest.remove()
        }
    }

    @Synchronized
    fun invalidate(trackId: String) {
        entries.keys.removeAll { it.trackId == trackId }
    }

    @Synchronized
    internal fun invalidate(quality: AudioQuality, expired: ResolvedStream) {
        val key = CacheKey(expired.trackId, quality)
        if (entries[key] == expired) entries.remove(key)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
