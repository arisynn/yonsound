package com.yonsound.engine.core

import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Konfigurasi [OkHttpClient] milik YonSound (pure-JVM, dibagikan lintas Android & Desktop).
 */
internal class YonsoundHttp(
    private val client: OkHttpClient = defaultClient(),
    /** Dipakai untuk mengarahkan request lewat proxy identitas lagu yang sedang di-resolve. */
    private val clientOverride: () -> OkHttpClient? = { null }
) {

    /** Client identitas aktif kalau ada, selain itu client dasar. Dievaluasi setiap dipanggil. */
    fun activeClient(): OkHttpClient = clientOverride() ?: client

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        const val DEFAULT_HTTP_CACHE_BYTES = 10L * 1024L * 1024L
        private const val HTTP_CACHE_DIR_NAME = "http_api"

        private val cacheLock = Any()

        @Volatile
        private var httpCache: Cache? = null

        @Volatile
        private var configuredClient: OkHttpClient? = null

        private val baseClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .callTimeout(25, TimeUnit.SECONDS)
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .build()
        }

        fun defaultClient(): OkHttpClient = configuredClient ?: baseClient

        fun configureCacheDir(cacheDir: File, maxBytes: Long = DEFAULT_HTTP_CACHE_BYTES) {
            if (maxBytes <= 0L) return
            synchronized(cacheLock) {
                if (httpCache != null) return
                runCatching {
                    val dir = File(cacheDir, HTTP_CACHE_DIR_NAME)
                    dir.mkdirs()
                    val cache = Cache(dir, maxBytes)
                    httpCache = cache
                    configuredClient = baseClient.newBuilder()
                        .cache(cache)
                        .build()
                }
            }
        }

        fun httpCacheSizeBytes(): Long = runCatching {
            httpCache?.size() ?: 0L
        }.getOrDefault(0L)

        fun clearHttpCache() {
            synchronized(cacheLock) {
                runCatching { httpCache?.evictAll() }
            }
        }
    }
}
