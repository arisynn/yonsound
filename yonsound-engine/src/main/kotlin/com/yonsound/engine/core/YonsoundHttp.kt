package com.yonsound.engine.core

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Konfigurasi [OkHttpClient] milik YonSound.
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

        private val sharedClient: OkHttpClient by lazy {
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

        fun defaultClient(): OkHttpClient = sharedClient
    }
}
