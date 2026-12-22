package com.yonsound.engine.network

import com.yonsound.engine.api.IdentityConfig
import com.yonsound.engine.api.IdentityMode
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.ProxyType
import com.yonsound.engine.core.YonsoundHttp
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.SecureRandom
import java.util.Random

/**
 * Identitas jalur proxy: visitor ID yang diminta lewat proxy itu + proxy-nya. Stream yang di-resolve
 * lewat identitas ini harus diputar lewat proxy yang sama, karena URL stream terikat ke IP
 * yang meminta. Jalur default (ID stabil + IP asli) tidak punya [SessionIdentity] (null).
 */
internal data class SessionIdentity(
    /** Label pendek acak (hex), aman ditampilkan; dipakai juga sebagai kunci pencarian client. */
    val id: String,
    val visitorData: String?,
    val proxy: ProxyEndpoint
)

/**
 * Jalur aktif. [generation] naik tiap jalur berpindah, supaya dua resolve yang kena verifikasi
 * bersamaan tidak mengeskalasi dua kali. [identity] null = IP asli dengan visitor ID di
 * [VisitorDataStore].
 */
internal data class Route(
    val generation: Long,
    val stage: IdentityStage,
    val identity: SessionIdentity?
)

/**
 * Mengatur jalur keluar (ID + IP) saat layanan meminta verifikasi.
 *
 * - Default: visitor ID stabil dan IP asli ([IdentityStage.DEFAULT]).
 * - Kena verifikasi pertama: visitor ID diganti ([IdentityStage.NEW_ID]), IP tetap.
 * - Masih kena & ada proxy: pindah ke proxy ([IdentityStage.PROXY]) dengan visitor ID baru lewat
 *   proxy itu. Proxy gagal diistirahatkan [PROXY_COOLDOWN_MS] dan digantikan proxy lain.
 * - Tanpa proxy: jendela rotasi selektif terkontrol hingga [MAX_DIRECT_ROTATIONS] kali per
 *   [DIRECT_WINDOW_MS] (15 menit) dengan backoff singkat [directRotationBackoffMs] (default 15 dtk).
 * - Setelah [IdentityConfig.proxyHoldMinutes] di proxy, kembali ke IP asli.
 * - Reset otomatis pada pergantian jaringan, login manual, perubahan proxy, atau [resetToDefault].
 */
internal class IdentityRotator(
    private val baseClient: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val random: Random = SecureRandom(),
    private val visitorFetcher: (OkHttpClient) -> String? = VisitorDataStore::fetchFresh,
    private val directIdRotator: () -> Boolean = VisitorDataStore::rotate,
    /** Feature flag rotasi visitor ID/proxy: aktif otomatis secara default agar pemutaran tidak terganggu verifikasi, dan bisa dimatikan lewat config. */
    @Volatile
    private var rotationEnabled: Boolean = true,
    private val directRotationBackoffMs: Long = DIRECT_ROTATION_BACKOFF_MS
) {
    /** Melindungi peta kecil di bawah. Tidak pernah dipegang sambil menunggu jaringan. */
    private val lock = Any()

    /** Melindungi perpindahan jalur. Boleh dipegang sambil meminta visitor ID. Urutan: ini dulu, lalu [lock]. */
    private val escalateLock = Any()
    private val notificationLock = Any()

    @Volatile
    private var config = IdentityConfig()

    @Volatile
    private var route = Route(0L, IdentityStage.DEFAULT, null)

    /** DEFAULT atau NEW_ID: tahap jalur langsung. Dijaga [escalateLock]. */
    private var directStage = IdentityStage.DEFAULT
    private var lastEscalationMs = 0L
    private var lastProxyReleaseMs = Long.MIN_VALUE
    private val directRotationTimestamps = ArrayDeque<Long>()

    @Volatile
    private var proxySinceMs = 0L

    private val byId = lruMap<String, SessionIdentity>(MAX_IDENTITIES)
    private val badUntilMs = HashMap<ProxyEndpoint, Long>()
    private val lastUsedTick = HashMap<String, Long>()
    private var tick = 0L
    private val proxyClients = HashMap<ProxyEndpoint, OkHttpClient>()
    private val scope = ThreadLocal<String?>()

    /** Dipanggil tiap kali jalur berpindah (ganti ID, pindah ke proxy, atau kembali ke IP asli). */
    @Volatile
    var onRouteChanged: ((IdentityStage, SessionIdentity?) -> Unit)? = null

    fun currentConfig(): IdentityConfig = config

    fun isRotationEnabled(): Boolean = rotationEnabled && ClientProfileConfigs.current.rotationEnabled

    fun setRotationEnabled(enabled: Boolean) {
        rotationEnabled = enabled
    }

    fun configure(newConfig: IdentityConfig) {
        val proxies = newConfig.proxies.distinctBy(::keyOf)
        val keys = proxies.map(::keyOf).toSet()
        var changed: Route? = null
        synchronized(escalateLock) {
            synchronized(lock) {
                config = newConfig.copy(proxies = proxies)
                proxyClients.clear()
                badUntilMs.keys.retainAll(proxies.toSet())
                lastUsedTick.keys.retainAll(keys)
                // byId tetap, supaya stream yang sedang diputar masih bisa menemukan jalurnya.
            }
            val current = route
            val proxy = current.identity?.proxy
            if (current.stage == IdentityStage.PROXY &&
                (newConfig.mode != IdentityMode.ON_VERIFICATION || proxy !in proxies)
            ) {
                lastProxyReleaseMs = clockMs()
                changed = setRoute(directStage, null)
            }
        }
        changed?.let { notifyChanged(it) }
    }

    /**
     * Reset jendela rotasi langsung & cooldown proxy (dipanggil pada Login manual, Reset jalur,
     * atau pemulihan manual).
     */
    fun resetToDefault() {
        val changed: Route? = synchronized(escalateLock) {
            synchronized(lock) {
                badUntilMs.clear()
            }
            directRotationTimestamps.clear()
            directStage = IdentityStage.DEFAULT
            lastEscalationMs = 0L
            lastProxyReleaseMs = Long.MIN_VALUE
            if (route.stage != IdentityStage.DEFAULT || route.identity != null) {
                setRoute(IdentityStage.DEFAULT, null)
            } else {
                null
            }
        }
        changed?.let { notifyChanged(it) }
    }

    /**
     * Dipanggil saat jaringan berpindah (mis. Wi-Fi <-> Data Seluler): me-reset kuota rotasi
     * visitorId langsung agar IP baru mulai dari kondisi bersih.
     */
    fun onNetworkChanged() {
        val changed: Route? = synchronized(escalateLock) {
            directRotationTimestamps.clear()
            directStage = IdentityStage.DEFAULT
            lastEscalationMs = 0L
            lastProxyReleaseMs = Long.MIN_VALUE
            if (route.stage == IdentityStage.NEW_ID) {
                setRoute(IdentityStage.DEFAULT, null)
            } else {
                null
            }
        }
        changed?.let { notifyChanged(it) }
    }

    /**
     * Jalur yang dipakai untuk resolve sekarang. Bila masa tahan proxy sudah lewat, kembali ke IP asli.
     */
    fun currentRoute(): Route {
        val snapshot = route
        if (snapshot.stage != IdentityStage.PROXY) return snapshot
        val activeProxy = snapshot.identity?.proxy
        val isProxyBad = activeProxy != null && synchronized(lock) {
            (badUntilMs[activeProxy] ?: 0L) > clockMs()
        }
        if (!isProxyBad && clockMs() - proxySinceMs < config.proxyHoldMinutes * 60_000L) return snapshot
        val changed: Route? = synchronized(escalateLock) {
            if (route.generation == snapshot.generation) {
                lastProxyReleaseMs = clockMs()
                setRoute(directStage, null)
            } else {
                null
            }
        }
        changed?.let { notifyChanged(it) }
        return route
    }

    /**
     * Dipanggil saat [failed] (jalur yang baru dipakai) kena verifikasi, batas laju, atau proxy-nya
     * gagal. Memindahkan jalur ke tahap berikutnya dan mengembalikan true bila mencoba ulang
     * layak dilakukan, yaitu jalur benar-benar berbeda dari [failed].
     */
    fun escalate(failed: Route): Boolean {
        val outcome = synchronized(escalateLock) { escalateLocked(failed) }
        outcome.changed?.let { notifyChanged(it) }
        return outcome.retry
    }

    /**
     * Rotasi visitor ID langsung yang disengaja untuk loop-back dari klien akun (`TV_AUTH`/`WEB_REMIX_AUTH`)
     * gagal kembali ke jalur anonim. Menghormati batas [MAX_DIRECT_ROTATIONS] per jendela 15 menit.
     */
    fun rotateDirectForLoopback(bypassBackoff: Boolean = true): Boolean {
        val outcome = synchronized(escalateLock) {
            if (!isRotationEnabled()) return@synchronized Outcome(false)
            if (config.mode != IdentityMode.ON_VERIFICATION) return@synchronized Outcome(false)
            val now = clockMs()
            pruneDirectWindowLocked(now)
            if (!canRotateDirectLocked(now, bypassBackoff)) return@synchronized Outcome(false)
            val rotated = runCatching { directIdRotator() }.getOrDefault(false)
            if (!rotated) return@synchronized Outcome(false)
            directRotationTimestamps.addLast(now)
            directStage = IdentityStage.NEW_ID
            lastEscalationMs = now
            Outcome(true, setRoute(IdentityStage.NEW_ID, null))
        }
        outcome.changed?.let { notifyChanged(it) }
        return outcome.retry
    }

    internal fun remainingDirectRotations(): Int = synchronized(escalateLock) {
        pruneDirectWindowLocked(clockMs())
        (MAX_DIRECT_ROTATIONS - directRotationTimestamps.size).coerceAtLeast(0)
    }

    private class Outcome(val retry: Boolean, val changed: Route? = null)

    private fun pruneDirectWindowLocked(now: Long) {
        while (directRotationTimestamps.isNotEmpty() && now - directRotationTimestamps.first() > DIRECT_WINDOW_MS) {
            directRotationTimestamps.removeFirst()
        }
        val recentlyLeftProxy = lastProxyReleaseMs != Long.MIN_VALUE && now - lastProxyReleaseMs <= DIRECT_WINDOW_MS
        if (directRotationTimestamps.isEmpty() && !recentlyLeftProxy && directStage == IdentityStage.NEW_ID) {
            directStage = IdentityStage.DEFAULT
        }
    }

    private fun canRotateDirectLocked(now: Long, bypassBackoff: Boolean = false): Boolean {
        if (directRotationTimestamps.size >= MAX_DIRECT_ROTATIONS) return false
        val lastRotation = directRotationTimestamps.lastOrNull() ?: return true
        return bypassBackoff || (now - lastRotation) >= directRotationBackoffMs
    }

    private fun escalateLocked(failed: Route): Outcome {
        if (!isRotationEnabled()) return Outcome(false)
        val cfg = config
        if (cfg.mode != IdentityMode.ON_VERIFICATION) return Outcome(false)
        // Thread lain sudah memindahkan jalur; cukup coba ulang di jalur yang baru.
        if (route.generation != failed.generation) return Outcome(true)

        val now = clockMs()
        failed.identity?.proxy?.let { markBad(it) }
        if (failed.stage != IdentityStage.PROXY) {
            pruneDirectWindowLocked(now)
        }

        // Tahap 1: ganti visitor ID di IP asli (pertama kali di jendela aktif).
        if (failed.stage != IdentityStage.PROXY && directStage == IdentityStage.DEFAULT) {
            val rotated = runCatching { directIdRotator() }.getOrDefault(false)
            if (rotated) {
                directRotationTimestamps.addLast(now)
                directStage = IdentityStage.NEW_ID
                lastEscalationMs = now
                return Outcome(true, setRoute(IdentityStage.NEW_ID, null))
            }
        }

        // Tahap 2: proxy sebagai cadangan IP bila dikonfigurasi.
        val proxyRoute = createProxyRouteLocked(cfg)
        if (proxyRoute != null) {
            lastEscalationMs = now
            return Outcome(true, proxyRoute)
        }

        // Tahap 1b (tanpa proxy): izinkan hingga MAX_DIRECT_ROTATIONS rotasi visitorId per 15 menit
        // dengan backoff adaptif singkat, alih-alih mengunci 60 menit penuh setelah 1 kali rotasi.
        if (failed.stage != IdentityStage.PROXY && cfg.proxies.isEmpty() && canRotateDirectLocked(now)) {
            val rotated = runCatching { directIdRotator() }.getOrDefault(false)
            if (rotated) {
                directRotationTimestamps.addLast(now)
                directStage = IdentityStage.NEW_ID
                lastEscalationMs = now
                return Outcome(true, setRoute(IdentityStage.NEW_ID, null))
            }
        }

        // Tidak ada proxy yang bisa dipakai. Bila proxy sebelumnya baru saja gagal, kembali ke IP asli.
        val back = if (failed.stage == IdentityStage.PROXY) {
            lastProxyReleaseMs = now
            setRoute(directStage, null)
        } else {
            null
        }
        return Outcome(false, back)
    }

    private fun createProxyRouteLocked(cfg: IdentityConfig): Route? {
        var failures = 0
        while (failures < MAX_PROXY_ATTEMPTS) {
            val proxy = pickProxy(cfg) ?: return null
            val visitor: String? = try {
                visitorFetcher(clientFor(proxy))
            } catch (error: Exception) {
                markBad(proxy)
                failures++
                continue
            }
            val identity = synchronized(lock) {
                SessionIdentity(newIdLocked(), visitor, proxy).also { byId[it.id] = it }
            }
            proxySinceMs = clockMs()
            return setRoute(IdentityStage.PROXY, identity)
        }
        return null
    }

    private fun setRoute(stage: IdentityStage, identity: SessionIdentity?): Route {
        val next = Route(route.generation + 1, stage, identity)
        route = next
        return next
    }

    private fun notifyChanged(changed: Route) {
        synchronized(notificationLock) {
            if (route.generation == changed.generation) {
                runCatching { onRouteChanged?.invoke(changed.stage, changed.identity) }
            }
        }
    }

    fun observeRoutes(listener: (IdentityStage, SessionIdentity?) -> Unit) {
        synchronized(notificationLock) {
            onRouteChanged = listener
            val current = route
            listener(current.stage, current.identity)
        }
    }

    /** Istirahatkan proxy yang gagal koneksi, ditolak (407), atau kena batas laju (429). */
    fun reportProxyFailure(proxy: ProxyEndpoint) = markBad(proxy)

    /** Client OkHttp untuk identitas ini, atau null bila identitas sudah tidak dikenal. */
    fun clientForId(identityId: String): OkHttpClient? {
        val identity = synchronized(lock) { byId[identityId] } ?: return null
        return clientFor(identity.proxy)
    }

    fun clientFor(proxy: ProxyEndpoint?): OkHttpClient {
        if (proxy == null) return baseClient
        return synchronized(lock) { proxyClients.getOrPut(proxy) { buildProxyClient(proxy) } }
    }

    /**
     * Menjalankan [block] dengan identitas aktif di thread ini, supaya unduhan ber-scope
     * ikut lewat proxy yang sama.
     */
    fun <T> withScope(identity: SessionIdentity?, block: () -> T): T {
        val previous = scope.get()
        scope.set(identity?.id)
        try {
            return block()
        } finally {
            scope.set(previous)
        }
    }

    /** Client untuk scope thread saat ini, atau null bila tidak ada scope. */
    fun scopedClient(): OkHttpClient? {
        val id = scope.get() ?: return null
        return clientForId(id)
    }

    private fun pickProxy(cfg: IdentityConfig): ProxyEndpoint? {
        synchronized(lock) {
            val now = clockMs()
            val usable = cfg.proxies.filter { (badUntilMs[it] ?: 0L) <= now }
            if (usable.isEmpty()) return null
            val oldest = usable.minOf { lastUsedTick[keyOf(it)] ?: -1L }
            val candidates = usable.filter { (lastUsedTick[keyOf(it)] ?: -1L) == oldest }
            val chosen = candidates[random.nextInt(candidates.size)]
            lastUsedTick[keyOf(chosen)] = ++tick
            return chosen
        }
    }

    private fun markBad(proxy: ProxyEndpoint) {
        synchronized(lock) {
            if (proxy in config.proxies) badUntilMs[proxy] = clockMs() + PROXY_COOLDOWN_MS
        }
    }

    private fun newIdLocked(): String {
        while (true) {
            val id = Integer.toString(random.nextInt(1 shl 24), 16).padStart(6, '0')
            if (!byId.containsKey(id)) return id
        }
    }

    private fun buildProxyClient(proxy: ProxyEndpoint): OkHttpClient {
        val type = if (proxy.type == ProxyType.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP
        // createUnresolved + proxy eksplisit: DNS tujuan diselesaikan oleh proxy, dan OkHttp tidak
        // diam-diam jatuh ke koneksi langsung bila proxy mati.
        val builder = baseClient.newBuilder()
            .proxy(Proxy(type, InetSocketAddress.createUnresolved(proxy.host, proxy.port)))
        val user = proxy.username
        val pass = proxy.password
        if (user != null && pass != null) {
            val credential = Credentials.basic(user, pass)
            builder.proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) {
                    null
                } else {
                    response.request.newBuilder().header("Proxy-Authorization", credential).build()
                }
            }
        }
        return builder.build()
    }

    companion object {
        const val PROXY_COOLDOWN_MS = 10L * 60L * 1000L

        /** Jendela rotasi visitorId langsung (15 menit, maks [MAX_DIRECT_ROTATIONS] kali). */
        const val DIRECT_WINDOW_MS = 15L * 60L * 1000L

        /** Alias kompatibilitas untuk jendela reset tahap langsung. */
        const val STAGE_RESET_MS = DIRECT_WINDOW_MS

        const val MAX_DIRECT_ROTATIONS = 3
        const val DIRECT_ROTATION_BACKOFF_MS = 15_000L
        private const val MAX_PROXY_ATTEMPTS = 3

        // Lebih besar dari YonsoundStreamCache (128) supaya stream yang masih di-cache tidak kehilangan jalurnya.
        private const val MAX_IDENTITIES = 512

        internal fun keyOf(proxy: ProxyEndpoint): String =
            "${proxy.type.name}://${proxy.username.orEmpty()}@${proxy.host}:${proxy.port}"

        private fun <K, V> lruMap(max: Int): LinkedHashMap<K, V> =
            object : LinkedHashMap<K, V>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > max
            }
    }
}

/**
 * Call.Factory untuk pemutar: membaca header internal [IDENTITY_HEADER] dari stream yang sudah
 * di-resolve dan mengirim permintaan lewat jalur (proxy) yang sama dengan saat resolve.
 * Gagal tertutup: identitas tak dikenal tidak pernah jatuh ke koneksi langsung.
 */
internal class IdentityCallFactory(
    private val base: OkHttpClient,
    private val identities: IdentityRotator
) : Call.Factory {
    override fun newCall(request: Request): Call {
        val id = request.header(IDENTITY_HEADER) ?: return base.newCall(request)
        val client = identities.clientForId(id)
            ?: throw IOException("Identitas sesi sudah kedaluwarsa; stream perlu di-resolve ulang")
        return client.newCall(request.newBuilder().removeHeader(IDENTITY_HEADER).build())
    }

    companion object {
        const val IDENTITY_HEADER = "X-Yonsound-Identity"
    }
}
