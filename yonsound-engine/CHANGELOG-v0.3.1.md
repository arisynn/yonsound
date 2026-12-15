# v0.3.1 — ganti ID saat verifikasi, proxy sebagai cadangan IP

Dibandingkan v0.3.0. Default tidak berubah: visitor ID stabil dan IP asli. Perubahan hanya terjadi
saat YouTube meminta verifikasi (cek bot / "sign in to confirm") atau membatasi permintaan (429).

## Alur saat kena verifikasi
1. **Ganti ID.** Visitor ID diganti dengan yang baru (lewat IP asli) dan disimpan, jadi semua
   permintaan berikutnya memakai ID baru itu. Lagu langsung dicoba ulang.
2. **Masih kena -> proxy.** Pindah ke proxy dari daftar milikmu. Visitor ID baru diminta lewat proxy
   itu, dan audio lagunya ikut lewat proxy yang sama (URL stream YouTube terikat ke IP yang meminta).
3. **Proxy gagal.** Proxy itu diistirahatkan 10 menit, lalu pindah ke proxy lain. Kalau tidak ada
   proxy sehat, kembali ke IP asli.
4. **Kembali ke IP asli.** Setelah `proxyHoldMinutes` (default 30 menit) di proxy, permintaan
   berikutnya kembali lewat IP asli. Kalau kena lagi, langsung ke proxy (ID tidak diganti dua kali).
5. **Tenang lama.** Kalau lebih dari 1 jam tidak ada verifikasi, kejadian berikutnya mulai lagi dari
   langkah 1.

Satu kali resolve naik tahap paling banyak 3 kali. Dua lagu yang kena bersamaan tidak membuat jalur
naik dua tahap sekaligus.

## Tanpa proxy
Daftar proxy kosong (default): hanya langkah 1 yang jalan. Kalau masih kena setelah ID diganti,
lagu gagal dengan pesan verifikasi seperti biasa.

## API
- `engine.setIdentityConfig(IdentityConfig(mode, proxies, proxyHoldMinutes))`
  - `mode = ON_VERIFICATION` (default) atau `STABLE` (tidak pernah ganti apa pun, perilaku v0.3.0).
  - `proxies` kosong (default) = tanpa cadangan IP.
  - `proxyHoldMinutes` = lama bertahan di proxy sebelum mencoba IP asli lagi (default 30, minimal 1).
- `ProxyEndpoint(host, port, type = HTTP | SOCKS5, username, password)`.
  SOCKS5 dengan login belum didukung (pakai HTTP proxy bila perlu login).
- `EngineFlags.identityMode`, `EngineFlags.identityStage` (`DEFAULT`, `NEW_ID`, `PROXY`), `EngineFlags.proxyPoolSize`.
- `EngineEvent.IdentityRotated(stage, proxyLabel)` dikirim tiap jalur berpindah.
- `ResolvedStream.identityId` hanya terisi bila stream di-resolve lewat proxy.

Konfigurasi tidak disimpan engine. Panggil `setIdentityConfig` saat aplikasi dibuka.

```kotlin
engine.setIdentityConfig(
    IdentityConfig(
        proxies = listOf(
            ProxyEndpoint("proxy1.contoh.id", 8080, username = "user", password = "pass"),
            ProxyEndpoint("proxy2.contoh.id", 8080, username = "user", password = "pass")
        ),
        proxyHoldMinutes = 30
    )
)
```

## Yang perlu diketahui
- Aplikasi tidak bisa mengganti IP sendiri; IP berbeda hanya terjadi lewat proxy.
- Selama di proxy, kuota proxy terpakai sebesar ukuran lagu yang diputar.
- Akun yang sedang login tidak ikut berpindah: klien TV_AUTH selalu koneksi langsung dengan
  visitorData akunnya (memindah-mindah IP/ID akun bisa memicu pengamanan akun).
- Pencarian, beranda, radio, dan sinkron library tetap koneksi langsung. Setelah langkah 1 mereka
  ikut memakai visitor ID yang baru.
- Unduhan NewPipe (jalur cadangan) ikut lewat proxy saat jalur sedang di proxy. Visitor ID di jalur
  ini tetap dibuat NewPipe sendiri.
- Error 403/410 dari server media tidak lagi mengganti jalur (sering cuma URL kedaluwarsa); lagu
  di-resolve ulang seperti biasa.

## Belum diuji
Belum di-compile atau dijalankan (lingkungan tanpa Android SDK/Gradle). Jalankan:
`./gradlew :yonsound-engine:testDebugUnitTest :yonsound-engine:assembleDebug`
Tes baru: `IdentityRotatorTest` (tahapan eskalasi, proxy cadangan, masa tahan) dan 3 kasus di
`InnerTubeStreamResolverTest`. Alur retry di `YtMusicExtractor` belum punya tes sendiri.
