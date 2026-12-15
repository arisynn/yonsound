package com.yonsound.engine.api

enum class ProxyType { HTTP, SOCKS5 }

/**
 * Satu jalur keluar (egress) milik pengguna. Tiap proxy = satu IP publik yang berbeda.
 *
 * Catatan: SOCKS5 dengan username/password belum didukung oleh OkHttp tanpa socket factory khusus,
 * jadi untuk SOCKS5 pakai proxy tanpa autentikasi (atau pakai HTTP proxy yang mendukung autentikasi).
 */
data class ProxyEndpoint(
    val host: String,
    val port: Int,
    val type: ProxyType = ProxyType.HTTP,
    val username: String? = null,
    val password: String? = null
) {
    init {
        require(host.isNotBlank()) { "Host proxy kosong" }
        require(port in 1..65535) { "Port proxy tidak valid: $port" }
        require((username == null) == (password == null)) { "Username dan password proxy harus diisi berpasangan" }
        require(type == ProxyType.HTTP || username == null) {
            "SOCKS5 dengan autentikasi belum didukung; pakai HTTP proxy atau SOCKS5 tanpa login"
        }
    }

    /** Label aman untuk log/UI (tanpa kredensial). */
    val label: String get() = "$host:$port"

    override fun toString(): String = "ProxyEndpoint(${type.name} $host:$port)"
}

enum class IdentityMode {
    /** Tidak pernah mengganti ID maupun IP, apa pun yang terjadi (perilaku v0.3.0). */
    STABLE,

    /**
     * Default. Visitor ID stabil dan IP asli dipakai terus. Baru saat YouTube meminta verifikasi
     * (atau membatasi permintaan): (1) visitor ID diganti dulu; (2) kalau masih kena, pindah ke
     * proxy sebagai cadangan IP.
     */
    ON_VERIFICATION
}

/** Tahap jalur saat ini; dipakai UI untuk menampilkan jalur mana yang sedang aktif. */
enum class IdentityStage {
    /** Visitor ID stabil + IP asli. */
    DEFAULT,

    /** IP asli, tetapi visitor ID sudah diganti karena kena verifikasi. */
    NEW_ID,

    /** Lewat proxy (IP cadangan) dengan visitor ID yang diminta lewat proxy itu. */
    PROXY
}

/**
 * Pengaturan identitas sesi.
 *
 * @param proxies daftar proxy milik pengguna, dipakai sebagai cadangan IP. Kosong = tidak ada
 * cadangan IP; saat kena verifikasi hanya visitor ID yang diganti.
 * @param proxyHoldMinutes berapa lama tetap di proxy sebelum mencoba IP asli lagi.
 */
data class IdentityConfig(
    val mode: IdentityMode = IdentityMode.ON_VERIFICATION,
    val proxies: List<ProxyEndpoint> = emptyList(),
    val proxyHoldMinutes: Int = 30
) {
    init {
        require(proxyHoldMinutes >= 1) { "proxyHoldMinutes minimal 1" }
    }
}
