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
 * lewat identitas ini harus diputar lewat proxy yang sama, karena URL stream YouTube terikat ke IP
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
 * Mengatur jalur keluar (ID + IP) saat YouTube meminta verifikasi.
 *
 * - Default: visitor ID stabil dan IP asli ([IdentityStage.DEFAULT]).
 * - Kena verifikasi pertama: visitor ID diganti ([IdentityStage.NEW_ID]), IP tetap.
 * - Masih kena: pindah ke proxy ([IdentityStage.PROXY]) dengan visitor ID baru yang diminta lewat
 *   proxy itu. Proxy yang gagal diistirahatkan [PROXY_COOLDOWN_MS] dan digantikan proxy lain.
 * - Setelah [IdentityConfig.proxyHoldMinutes] di proxy, kembali ke IP asli.
 * - Bila tenang lebih dari [STAGE_RESET_MS], verifikasi berikutnya mulai lagi dari ganti ID.
 */
internal class IdentityRotator(
    private val baseClient: OkHttpClient = YonsoundHttp.defaultClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val random: Random = SecureRandom(),
    private val visitorFetcher: (OkHttpClient) -> String? = VisitorDataStore::fetchFresh,
    private val directIdRotator: () -> Boolean = VisitorDataStore::rotate,
    /** Feature flag rotasi visitor ID/proxy: aktif otomatis secara default agar pemutaran tidak terganggu verifikasi, dan bisa dimatikan lewat config. */
    @Volatile
    private var rotationEnabled: Boolean = true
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
                changed = setRoute(directStage, null)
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
            if (route.generation == snapshot.generation) setRoute(directStage, null) else null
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

    private class Outcome(val retry: Boolean, val changed: Route? = null)

    private fun escalateLocked(failed: Route): Outcome {
        if (!isRotationEnabled()) return Outcome(false)
        val cfg = config
        if (cfg.mode != IdentityMode.ON_VERIFICATION) return Outcome(false)
        // Thread lain sudah memindahkan jalur; cukup coba ulang di jalur yang baru.
        if (route.generation != failed.generation) return Outcome(true)

        val now = clockMs()
        failed.identity?.proxy?.let { markBad(it) }
        if (failed.stage != IdentityStage.PROXY &&
            directStage == IdentityStage.NEW_ID && now - lastEscalationMs > STAGE_RESET_MS
        ) {
            directStage = IdentityStage.DEFAULT
        }

        // Tahap 1: ganti visitor ID, IP tetap.
        if (failed.stage != IdentityStage.PROXY && directStage == IdentityStage.DEFAULT) {
            val rotated = runCatching { directIdRotator() }.getOrDefault(false)
            if (rotated) {
                directStage = IdentityStage.NEW_ID
                lastEscalationMs = now
                return Outcome(true, setRoute(IdentityStage.NEW_ID, null))
            }
        }

        // Tahap 2: proxy sebagai cadangan IP.
        val proxyRoute = createProxyRouteLocked(cfg)
        if (proxyRoute != null) {
            lastEscalationMs = now
            return Outcome(true, proxyRoute)
        }

        // Tidak ada proxy yang bisa dipakai. Bila proxy sebelumnya baru saja gagal, kembali ke IP asli.
        val back = if (failed.stage == IdentityStage.PROXY) setRoute(directStage, null) else null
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

        /** Tenang selama ini = verifikasi berikutnya dianggap kasus baru (mulai lagi dari ganti ID). */
        const val STAGE_RESET_MS = 60L * 60L * 1000L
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
