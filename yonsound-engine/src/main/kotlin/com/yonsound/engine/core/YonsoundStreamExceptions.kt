package com.yonsound.engine.core

import java.io.IOException

/**
 * Hierarki exception internal YonSound untuk jalur streaming, cipher, dan katalog.
 *
 * Prioritas error pada resolver:
 *   StreamRateLimitedException (4) > StreamSignInRequiredException (3) > StreamUnavailableException (2) > lainnya (1)
 */

internal open class YonsoundStreamException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/** Konten memang tidak bisa diputar (UNPLAYABLE / ERROR / LIVE_STREAM_OFFLINE / tak ada stream audio). */
internal open class StreamUnavailableException(message: String, cause: Throwable? = null) :
    YonsoundStreamException(message, cause)

/** Layanan menolak klien dengan LOGIN_REQUIRED ("confirm you're not a bot" / sesi akun tidak valid). */
internal class StreamSignInRequiredException(message: String) : StreamUnavailableException(message)

/** HTTP 429 rate-limit. Tetap [IOException] agar ikut jalur error jaringan & eskalasi identitas. */
internal class StreamRateLimitedException(message: String, val url: String? = null) : IOException(message)

/** Script player tidak bisa diambil/diurai, atau fungsi transformasinya gagal dieksekusi. */
internal class PlayerScriptException(message: String, cause: Throwable? = null) :
    YonsoundStreamException(message, cause)

/** Respons HTTP non-2xx dari endpoint layanan media. */
internal class YonsoundHttpException(val endpoint: String, val code: Int) :
    IOException("Yonsound endpoint $endpoint failed with HTTP $code")

/** Perangkat tidak memiliki koneksi internet — fail-fast tanpa mengotori metrik rute/circuit breaker. */
internal class StreamOfflineException(
    message: String = "Perangkat sedang offline",
    cause: Throwable? = null
) : IOException(message, cause)
