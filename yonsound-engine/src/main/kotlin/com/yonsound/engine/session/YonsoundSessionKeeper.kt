package com.yonsound.engine.session

import com.yonsound.engine.api.DiagnosticOperation
import com.yonsound.engine.api.DiagnosticReason
import com.yonsound.engine.core.YonsoundDiagnostics

/** Tempat sesi tersimpan. Diisi adaptor Android (YonsoundAuthStore) dan oleh tes (fake). */
internal interface SessionStorage {
    fun load(): YonsoundSession?

    /** Simpan hanya di memori: cepat dan tanpa tulis disk. */
    fun remember(session: YonsoundSession)

    /** Simpan ke memori dan disk. */
    fun persist(session: YonsoundSession)
}

/** Cek ke server apakah sesi masih diterima. */
internal fun interface AccountProbe {
    /** true = diterima; false = ditolak (HTTP 401/403); null = tidak pasti (jaringan, error lain). */
    fun check(session: YonsoundSession): Boolean?
}

/**
 * Menjaga salinan cookie tetap segar dan mendeteksi sesi yang sudah mati.
 *
 * 1. [absorbSetCookie]: cookie baru dari respons akun diserap ke sesi tersimpan. Disk ditulis paling
 *    sering tiap [persistIntervalMs]; sisanya tetap di memori sampai [flush].
 * 2. [onAccountRejected]: klien akun ditolak LOGIN_REQUIRED. Sesi dicek ke server, paling sering tiap
 *    [probeIntervalMs]. Sesi hanya ditandai kedaluwarsa bila server menolaknya (false). Kalau masih
 *    diterima atau tidak pasti, kejadian itu dianggap verifikasi bot seperti sebelumnya.
 */
internal class YonsoundSessionKeeper(
    private val storage: SessionStorage,
    private val probe: AccountProbe,
    private val onExpired: () -> Unit = {},
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val persistIntervalMs: Long = DEFAULT_PERSIST_INTERVAL_MS,
    private val probeIntervalMs: Long = DEFAULT_PROBE_INTERVAL_MS,
    private val keepAliveIntervalMs: Long = DEFAULT_KEEP_ALIVE_INTERVAL_MS,
    private val onConfirmed: (Long) -> Unit = {}
) {
    private val lock = Any()
    private var lastPersistMs = 0L
    private var lastProbeMs: Long? = null
    private var dirty = false
    private var generation = 0L

    @Volatile
    var isExpired = false
        private set

    fun absorbSetCookie(setCookieLines: List<String>, requestSession: YonsoundSession? = null) {
        synchronized(lock) {
            val current = storage.load() ?: return
            if (requestSession != null && requestSession.sapisid != current.sapisid) return
            mergeCookies(current, setCookieLines)
        }
    }

    /** Atomically transforms the active stored session under the keeper lock (avoids clobbering concurrent rotations). */
    fun updateSession(transform: (YonsoundSession) -> YonsoundSession) {
        synchronized(lock) {
            val current = storage.load() ?: return
            val updated = transform(current)
            storage.persist(updated)
            lastPersistMs = clockMs()
            dirty = false
        }
    }

    private fun mergeCookies(current: YonsoundSession, lines: List<String>): Boolean {
        val merged = YonsoundCookies.mergeSetCookie(current.cookieHeader, lines) ?: return false
        val updated = current.copy(
            cookieHeader = merged,
            sapisid = YonsoundAuthSigner.parseSapisid(merged) ?: current.sapisid
        )
        val now = clockMs()
        if (now - lastPersistMs >= persistIntervalMs) {
            storage.persist(updated)
            lastPersistMs = now
            dirty = false
        } else {
            storage.remember(updated)
            dirty = true
        }
        return true
    }

    internal class WebRefresh(val generation: Long, val sapisid: String, val sessionCookies: String)

    fun beginWebRefresh(): WebRefresh? = synchronized(lock) {
        if (isExpired) null else storage.load()?.let { WebRefresh(generation, it.sapisid, it.cookieHeader) }
    }

    /** If the WebView didn't return new cookies, check whether the saved session is still accepted. */
    fun completeWebRefresh(refresh: WebRefresh, cookieHeader: String?) {
        val rotated = synchronized(lock) {
            if (generation != refresh.generation || isExpired) return
            val current = storage.load() ?: return
            if (current.sapisid != refresh.sapisid) return
            val lines = cookieHeader?.let(YonsoundCookies::parseHeader).orEmpty()
                .filter { (name, _) -> name in WEB_SESSION_COOKIES }
                .map { (name, value) -> "$name=$value" }
            mergeCookies(current, lines)
        }
        YonsoundDiagnostics.report(
            DiagnosticOperation.REFRESH_SESSION,
            if (rotated) DiagnosticReason.COOKIES_REFRESHED else DiagnosticReason.COOKIES_UNCHANGED,
            "WEB"
        )
        if (!rotated) probeIfAllowed(requireStale = false, expectedGeneration = refresh.generation)
    }

    /** Tulis ke disk bila ada perubahan yang belum tersimpan. Dipanggil saat engine dilepas. */
    fun flush() {
        synchronized(lock) {
            if (!dirty) return
            storage.load()?.let { storage.persist(it) }
            lastPersistMs = clockMs()
            dirty = false
        }
    }

    /** Dipanggil saat klien akun ditolak dengan LOGIN_REQUIRED. */
    fun onAccountRejected() {
        probeIfAllowed(requireStale = false)
    }

    /**
     * Dipanggil saat app dibuka. Menyentuh akun sekali bila sesi belum dikonfirmasi server dalam
     * [keepAliveIntervalMs]. Respons ikut menyerap cookie baru, dan sesi mati ketahuan lebih awal.
     */
    fun keepAlive() {
        probeIfAllowed(requireStale = true)
    }

    private fun probeIfAllowed(requireStale: Boolean, expectedGeneration: Long? = null) {
        val (session, requestGeneration) = synchronized(lock) {
            if (isExpired || (expectedGeneration != null && generation != expectedGeneration)) return
            val current = storage.load() ?: return
            val now = clockMs()
            val checked = current.lastCheckedAtEpochMs
            if (requireStale && checked != null && now - checked < keepAliveIntervalMs) return
            val last = lastProbeMs
            if (last != null && now - last < probeIntervalMs) return
            lastProbeMs = now
            current to generation
        }
        val accepted = probe.check(session)
        synchronized(lock) {
            if (generation != requestGeneration || isExpired) return
            val latest = storage.load() ?: return
            when (accepted) {
                false -> {
                    // A response for older cookies cannot invalidate a refreshed session.
                    if (latest.cookieHeader != session.cookieHeader) return
                    isExpired = true
                    if (latest.lastCheckedAtEpochMs != null) {
                        // A future engine instance should recheck this session immediately.
                        storage.persist(latest.copy(lastCheckedAtEpochMs = null))
                        lastPersistMs = clockMs()
                        dirty = false
                    }
                    onExpired()
                }
                true -> {
                    val checkedAt = clockMs()
                    storage.persist(latest.copy(lastCheckedAtEpochMs = checkedAt))
                    lastPersistMs = checkedAt
                    dirty = false
                    onConfirmed(checkedAt)
                }
                null -> Unit
            }
        }
    }

    /** Change the stored session and retire outstanding probes and WebView results atomically. */
    fun onSessionReset(update: () -> Unit = {}) {
        synchronized(lock) {
            update()
            generation++
            isExpired = false
            lastProbeMs = null
            dirty = false
        }
    }

    companion object {
        private val WEB_SESSION_COOKIES = setOf(
            "SID", "HSID", "SSID", "APISID", "SAPISID", "SIDCC", "LOGIN_INFO",
            "__Secure-1PAPISID", "__Secure-3PAPISID", "__Secure-1PSID", "__Secure-3PSID",
            "__Secure-1PSIDTS", "__Secure-3PSIDTS", "__Secure-1PSIDCC", "__Secure-3PSIDCC"
        )
        const val DEFAULT_PERSIST_INTERVAL_MS = 10 * 60_000L
        const val DEFAULT_PROBE_INTERVAL_MS = 15 * 60_000L
        const val DEFAULT_KEEP_ALIVE_INTERVAL_MS = 12 * 60 * 60_000L
    }
}
