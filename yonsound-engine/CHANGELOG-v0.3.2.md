# v0.3.2 — cookie sesi tetap segar, deteksi sesi kedaluwarsa

Dibandingkan v0.3.1. Sebelumnya salinan cookie akun disimpan sekali saat login dan tidak pernah
diperbarui. Google memutar cookie secara berkala, jadi salinan itu lama-lama basi. Gejalanya: lagu
akun gagal, dan pesan yang muncul adalah "perlu verifikasi", padahal yang rusak adalah sesinya.

## Yang berubah

### 1. Cookie diserap dari respons (selalu aktif)
- Setiap respons yang berhasil dari klien akun (TV_AUTH) dan dari permintaan InnerTube yang memakai
  sesi, `Set-Cookie`-nya digabung ke sesi tersimpan (`YtMusicCookies.mergeSetCookie`).
- Aturannya hanya menambah atau mengganti. Cookie tidak pernah dihapus: baris dengan `Max-Age<=0`,
  nilai kosong, atau domain selain youtube.com / google.com diabaikan.
- `SAPISID` ikut diperbarui bila berubah.
- Disk ditulis paling sering tiap 10 menit. Perubahan di antaranya disimpan di memori dan ditulis
  saat `release()`.
- Sinkronisasi library kini memakai salinan terbaru saat menyimpan `lastSyncedAt`, supaya cookie
  yang baru diserap tidak tertimpa.

### 2. Deteksi sesi kedaluwarsa
- Sebelumnya `LOGIN_REQUIRED` dari klien akun diperlakukan sama dengan verifikasi bot (ganti ID,
  lalu proxy). Sekarang, setiap kali klien akun ditolak `LOGIN_REQUIRED`, sesi dicek ke server
  (`account/account_menu`), paling sering tiap 15 menit.
- Sesi ditandai kedaluwarsa hanya jika server menjawab HTTP 401 atau 403. Jawaban lain (termasuk
  jaringan putus) dianggap tidak pasti dan perilakunya sama seperti v0.3.1.
- Setelah ditandai kedaluwarsa:
  - klien akun dilewati, jadi lagu memakai klien anonim saja tanpa membuang waktu ke klien akun;
  - `AuthState.isSessionExpired = true`;
  - event `EngineEvent.Error(code = "SESSION_EXPIRED")` dikirim;
  - layar masuk ulang dibuka otomatis, sekali per instance engine, bila aplikasi di foreground.
- `saveYtMusicSession` (masuk ulang) dan `signOutYtMusic` menghapus status kedaluwarsa.
- Status kedaluwarsa tidak disimpan antar-sesi app. Deteksi dan penyerapan cookie (poin 1) hanya
  berjalan saat klien akun (TV_AUTH) benar-benar dipanggil. Urutan klien: VISIONOS, ANDROID_VR,
  TV_AUTH, IOS, jadi TV_AUTH baru terpakai bila dua klien anonim di depannya gagal (mis. kena cek
  bot). Artinya di pemakaian normal lapis 1 jarang jalan dan sesi mati baru ketahuan saat akun
  dibutuhkan. Penyegaran proaktif hanya dari lapis 3 (WebView) yang mati secara default.

### 3. Penyegaran lewat WebView tersembunyi (opsional, MATI secara default)
- `engine.setWebCookieRefreshEnabled(true)` mengaktifkannya. Saat aktif, WebView memuat
  music.youtube.com, lalu cookie di CookieManager dibaca dan diserap ke sesi (lewat jalur yang sama
  dengan poin 1).
- Dijalankan paling sering tiap 3 hari. Percobaan dicatat saat dimulai, jadi kegagalan tidak membuat
  WebView dimuat ulang setiap kali app dibuka. Timeout 60 detik.
- Dibuat mati karena perilaku Google tidak terdokumentasi dan belum diuji di perangkat. Aktifkan
  setelah lulus tes di bawah.

## API
- `AuthState.isSessionExpired: Boolean = false` (field baru di akhir, default aman).
- `EngineEvent.Error(code = "SESSION_EXPIRED", ...)`. UI boleh menampilkan tombol "Masuk ulang" yang
  memanggil `engine.openYtMusicLogin()`.
- `engine.setWebCookieRefreshEnabled(enabled: Boolean)`. Default `false`.
- Tidak ada perubahan API lain. `YtMusicAuthStore` kini mengimplementasikan
  `SessionStorage` dan punya `remember()` (memori saja).

## Yang perlu diketahui
- Layer 1 hanya bekerja jika Google memang mengirim `Set-Cookie` pada respons yang dipakai aplikasi.
  Belum diverifikasi. Jika tidak pernah ada rotasi pada respons itu, layer 1 tidak berbuat apa-apa,
  dan layer 2 (WebView) adalah jalur yang relevan.
- Penanda kedaluwarsa hanya 401/403. Jika Google ternyata menjawab 200 tanpa nama akun untuk sesi
  yang mati, sesi tidak akan ditandai dan perilakunya tetap seperti v0.3.1. Sengaja dibuat
  konservatif supaya sesi yang sehat tidak dipaksa masuk ulang.
- Penanda kedaluwarsa dan penyegaran tidak menghapus sesi tersimpan. Pengguna tetap bisa keluar
  manual dari akun.

## Belum diuji
- Belum di-compile dengan Android SDK / Gradle. Tes pure-JVM (`YtMusicCookiesTest`,
  `YtMusicSessionKeeperTest`, 19 kasus) sudah dikompilasi dan lulus dengan kompiler Kotlin 2.0.21.
  Berkas Android (`YtMusicWebRefresher`) sudah dikompilasi terhadap stub minimal. File lain yang
  disentuh (`InnerTubeClient`, `InnerTubeStreamResolver`, `YtMusicExtractor`, `YonsoundSourceBridge`,
  `YonsoundEngineImpl`, `YtMusicAuthStore`) baru dicek dengan membaca diff.
- Belum diuji di perangkat: poin 2 dan 3 sama sekali.

Jalankan:
`./gradlew :yonsound-engine:testDebugUnitTest :yonsound-engine:assembleDebug`

Uji di perangkat yang disarankan:
1. Login, lalu putar beberapa lagu akun. Lihat di log apakah ada cookie yang berubah dan kapan
   disimpan (tambahkan log sementara di `YtMusicSessionKeeper.absorbSetCookie` bila perlu).
2. Simulasikan sesi mati: hapus cookie `SAPISID` dan `__Secure-3PAPISID` dari salinan tersimpan
   (atau tunggu sesi benar-benar kedaluwarsa). Harus muncul `SESSION_EXPIRED` dan layar masuk ulang
   terbuka sekali.
3. Aktifkan `setWebCookieRefreshEnabled(true)` di build debug. Pastikan WebView selesai dalam 60 detik
   dan cookie di CookieManager terbaca ulang tanpa membuat UI macet.
