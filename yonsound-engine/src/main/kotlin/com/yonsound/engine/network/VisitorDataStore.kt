package com.yonsound.engine.network

import com.yonsound.engine.api.YouTubeClient
import com.yonsound.engine.core.YonsoundHttp
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.CountDownLatch

/**
 * Menyimpan satu visitor ID anonim yang stabil dengan pola single-flight dan backoff kegagalan.
 *
 * HTTP fetch TIDAK pernah dijalankan di dalam lock (F3): panggilan paralel menunggu satu request
 * yang sedang berjalan, dan kegagalan menahan percobaan ulang selama [FAILURE_BACKOFF_MS].
 */
internal object VisitorDataStore {
    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000L
    internal const val FAILURE_BACKOFF_MS = 45_000L

    private val client: OkHttpClient by lazy { YonsoundHttp.defaultClient() }
    private val lock = Any()

    @Volatile private var storageReader: (() -> Pair<String, Long>?)? = null
    @Volatile private var storageWriter: ((String, Long) -> Unit)? = null
    @Volatile private var cached: String? = null
    @Volatile private var cachedAt = 0L
    @Volatile private var storageLoaded = false
    @Volatile private var lastFailureAt = Long.MIN_VALUE

    @Volatile internal var clockMs: () -> Long = { System.currentTimeMillis() }
    @Volatile internal var fetcher: (OkHttpClient) -> String? = ::fetchFresh

    private class InFlight {
        val done = CountDownLatch(1)
        @Volatile var result: String? = null
    }

    private var activeFetch: InFlight? = null

    fun attachStorage(
        load: () -> Pair<String, Long>?,
        save: (String, Long) -> Unit
    ) {
        synchronized(lock) {
            storageReader = load
            storageWriter = save
            storageLoaded = false
        }
    }

    fun get(): String? {
        val now = clockMs()
        var leader: InFlight? = null
        var follower: InFlight? = null
        var fallback: String? = null

        synchronized(lock) {
            if (!storageLoaded && cached == null) {
                storageLoaded = true
                runCatching { storageReader?.invoke() }.getOrNull()?.let { (id, at) ->
                    cached = id
                    cachedAt = at
                }
            }
            val current = cached
            if (current != null && now - cachedAt < TTL_MS) return current
            fallback = current

            val existing = activeFetch
            if (existing != null) {
                follower = existing
            } else {
                if (lastFailureAt != Long.MIN_VALUE && now - lastFailureAt < FAILURE_BACKOFF_MS) {
                    return fallback
                }
                val created = InFlight()
                activeFetch = created
                leader = created
            }
        }

        if (follower != null) {
            try {
                follower!!.done.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return follower!!.result ?: cached ?: fallback
        }

        val flight = leader!!
        var fresh: String? = null
        try {
            fresh = runCatching { fetcher(client) }.getOrNull()
        } finally {
            val doneAt = clockMs()
            synchronized(lock) {
                if (fresh != null) {
                    cached = fresh
                    cachedAt = doneAt
                    lastFailureAt = Long.MIN_VALUE
                } else {
                    lastFailureAt = doneAt
                }
                flight.result = fresh ?: cached
                if (activeFetch === flight) activeFetch = null
            }
            flight.done.countDown()
        }

        if (fresh != null) {
            runCatching { storageWriter?.invoke(fresh, cachedAt) }
            return fresh
        }
        return cached ?: fallback
    }

    /**
     * Mengganti visitor ID tersimpan lewat koneksi langsung (dipanggil saat eskalasi identitas aktif).
     * Mengembalikan false bila gagal; ID lama tetap dipertahankan.
     */
    fun rotate(): Boolean {
        val fresh = runCatching { fetcher(client) }.getOrNull() ?: return false
        val now = clockMs()
        synchronized(lock) {
            cached = fresh
            cachedAt = now
            lastFailureAt = Long.MIN_VALUE
        }
        runCatching { storageWriter?.invoke(fresh, now) }
        return true
    }

    /**
     * Meminta visitor ID baru lewat [client] (boleh client berproxy).
     * Versi klien diambil dari sumber tunggal [YonsoundClientVersions.WEB_VERSION].
     */
    fun fetchFresh(client: OkHttpClient): String? {
        val overrides = ClientProfileConfigs.current[YouTubeClient.WEB]
        val body = JSONObject().put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", "WEB")
                    .put("clientVersion", overrides?.clientVersion ?: YonsoundClientVersions.WEB_VERSION)
            )
        )
        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
            .header("User-Agent", overrides?.userAgent ?: YonsoundHttp.USER_AGENT)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return JSONObject(response.body?.string().orEmpty())
                .optJSONObject("responseContext")
                ?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
        }
    }

    internal fun resetForTests(
        customClock: () -> Long = { System.currentTimeMillis() },
        customFetcher: (OkHttpClient) -> String? = ::fetchFresh
    ) {
        synchronized(lock) {
            storageReader = null
            storageWriter = null
            cached = null
            cachedAt = 0L
            storageLoaded = false
            lastFailureAt = Long.MIN_VALUE
            activeFetch = null
            clockMs = customClock
            fetcher = customFetcher
        }
    }
}
