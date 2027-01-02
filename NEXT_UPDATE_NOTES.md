# Next Update Notes — YonSound (Post `v1.2.1`)

Item prioritas utama dari audit teknis sudah diselesaikan di **`v1.2.1`** (`versionCode = 41`):
- [x] R8 Minification + Resource Shrinking (`app/build.gradle.kts`, `app/proguard-rules.pro`, `yonsound-engine/consumer-rules.pro`)
- [x] Isolasi *root state collection* di `YonsoundApp.kt` (`playback`, Search, Settings, Sesi sync) + anotasi `@Immutable` pada model UI utama
- [x] Hardening WebView `SupportScreen.kt` (`allowFileAccess = false`, `allowContentAccess = false`, `safeBrowsingEnabled = true`)
- [x] Trigger CI otomatis (`push` / `pull_request` di `.github/workflows/android.yml`)
- [x] 7 gaya Animasi Pembuka baru (default **Karaoke** + `Belah`, `Dentum`, `Goresan`, `Poster`, `Gema`, `Reel`) dengan pemilih ringkas & Pratinjau langsung di *Pengaturan → Tampilan*
- [x] Latar belakang solid **Blue Mist** + ambient glow lembut (menghapus tekstur `mist_grain_tile.webp`)
- [x] Aksesibilitas tombol urutkan lagu di `PlaylistDetailScreen.kt`

---

## Audit Perbaikan `v1.3.0-beta2` (`versionCode = 45` — Diterapkan 2 Jan 2027)

- [x] **P0 — Hilangkan rekomposisi 60–120 Hz di Pemutar Vinyl (`VinylTurntableHero.kt`)**: memindahkan pembacaan `recordRotation`, `angularVelocity`, `armAngleAnim`, dan `armLiftAnim` keluar dari fase komposisi ke `graphicsLayer` / `onDrawBehind` (plus optimasi serupa untuk `miniVinylAngle` di `BottomDock.kt`).
- [x] **P1 — Audio Focus & Kontrol Media/Widget (`MediaSessionCallbackHandler.kt`, `YonsoundMediaService.kt`)**: mengembalikan `Boolean` pada `onMediaButtonPlayIntent` agar penolakan fokus audio Android 16/17 tidak memicu flicker `prepare()/play()` ganda, mengubah toggle Play/Pause ke `player.playWhenReady` agar bisa menjeda saat buffering, menangani `KEYCODE_HEADSETHOOK` & fokus secara idempoten, dan men-cache `hasPlacedWidgets`.
- [x] **P1 — Sentralisasi Pengali Volume (`MediaServiceAudioEffects.kt`, `PlaybackEffectsController.kt`)**: menyatukan `normalizationLinearGain * duckFactor * sleepFadeFactor * crossfadeFactor` lewat custom session command `SET_VOLUME_FACTORS` agar ducking notifikasi dan normalisasi volume tidak tertimpa sleep timer atau crossfade.
- [x] **P1 — Integritas Urutan Shuffle (`YonsoundSessionPlayer.kt`, `MediaSessionCallbackHandler.kt`, `PlaybackSessionPersistence.kt`, `YonsoundPlayback.kt`)**: sinkronisasi `lastShuffleOrder` saat restore, append tail shuffle secara atomik di main thread service (`YonsoundSessionPlayer.addMediaItems`), mempertahankan urutan shuffle saat `performFullReload`/`setAudioQuality`, memindahkan latch `sessionRestored` ke setelah `store.load()`, dan memangkas autoplay basi jika dimatikan sebelum controller terhubung.
- [x] **P1 — Stabilitas Streaming, SABR, & Unduhan Offline (`YonsoundDataSource.kt`, `SabrAudioSession.kt`, `OfflineDownloadManager.kt`, `OfflineDownloadStore.kt`, `YonsoundMediaArtworkLoader.kt`)**: atribusi error terstruktur pada `TerminalStreamException`, validasi sidik kontainer/itag (`StreamFormatFingerprint`) sebelum resume byte-offset, menangkap `SecurityException` di `HybridLocalBypassDataSource`, invalidasi PO-Token SABR saat `sps == 3` menghasilkan 0 byte, menolak stream SABR-only di unduhan offline, indeks memori tanpa I/O disk sinkron di main thread (`OfflineDownloadStore`, `YonsoundMediaArtworkLoader`), serta timeout Binder artwork 1,5 detik (`YonsoundArtworkContentProvider`).
- [x] **P1 & P2 — Performa UI, Widget, Keamanan WebView & Parser Lokal**: cache `RenderEffect` terkuantisasi di `yonsoundBackdropBlur`, pre-blur Coil di `VinylBackdropRefractionLayer` (tanpa overdraw `.blur(48.dp)`), isolasi tick `positionMs` 500ms di `BottomDockCoordinator`/`BottomDock` dan `AppOverlaysAndDialogs`, cache bitmap idle + backdrop `RGB_565` `240×120` di `YonsoundWidgetProvider`, hardening `WebSettings` + allowlist host HTTPS Google/YouTube + inset sistem API 36 di `YonsoundLoginActivity`/`YonsoundWebRefresher`, cap Coil MemoryCache 15% + RGB_565, `getPixels` massal di `SmartCenterSquareTransformation`, `try/finally` recycle + pruning `shared_lyrics`, kunci stabil `LazyColumn` lirik, target sentuh 48dp + TalkBack di `BottomDock`, dukungan footer ID3v2.4 di `FlacMetadataReader`, dan `UTF-16BE` di `LocalLyricsReader`.

---

## Rencana Desain Pemutar Baru — Editorial Dial Player (Dicatat 2 Jan 2027 — Belum Dikerjakan)

Referensi visual tersimpan di: [`docs/design/player-editorial-dial-concept.jpg`](docs/design/player-editorial-dial-concept.jpg)

![Konsep Desain Editorial Dial Player](docs/design/player-editorial-dial-concept.jpg)

### Spesifikasi Tata Letak & Interaksi
- [ ] **Header Editorial (Kiri Atas — mengikuti mode mirror)**
  - Judul lagu besar dengan tipografi editorial tegas (*display serif / bold*, adaptif untuk judul panjang), nama artis huruf kapital bersih di bawahnya, dan label konteks pemutaran (*playlist / album / radio / antrean*, mis. *`i go back to you.`*) berformat miring.
  - **Logo Antrean pada baris konteks**: tambahkan ikon antrean (mis. ikon *queue list*) di samping teks konteks miring tersebut; ketuk untuk membuka panel/sheet **Antrean** (*Queue*).
- [ ] **Sampul Lingkaran Asimetris & Seekbar Busur Dial (Statis, Tanpa Putaran)**
  - Sampul album berbentuk lingkaran besar yang sedikit terpotong (*bleed*) di sisi kanan (default) dengan **cover statis / tidak berputar** (berbeda dari piringan vinyl sebelumnya).
  - **Curved Radial Tick-Mark Seekbar**: garis busur melingkari sisi tepi sampul lengkap dengan *tick marks* halus, indikator posisi aktif bercahaya lembut beserta stempel waktu berjalan (mis. `0:43`), serta durasi total/sisa waktu (mis. `3:21`) di ujung busur; mendukung geser (*scrub*) langsung sepanjang busur.
- [ ] **Kapsul Kontrol Vertikal Mengambang (Default di Kiri, Bisa di-Mirror ke Kanan)**
  - Kapsul vertikal mengambang berisi 5 kontrol inti: **Sebelumnya (`|<`)**, tombol bulat menonjol **Putar/Jeda**, **Berikutnya (`>|`)**, **Suka (`♡`)**, dan **Lainnya (`...`)**.
  - **Menu Titik Tiga (`...`)**: menampung seluruh kontrol sekunder yang disesuaikan rapi agar tidak ada fitur yang hilang — *Acak (Shuffle)*, *Ulangi (Repeat)*, *Simpan / Tambah ke Playlist*, *Bagikan*, *Sleep Timer*, *Audio / EQ / Output*, *Info Lagu & Ganti Jalur*, *Sesi (Denger Bareng)*, dan *AOD / opsi pemutar*.
  - **Opsi Mirror di Pengaturan**: tambahkan pengaturan (di *Pengaturan → Tampilan / Pemutar*) untuk membalik sisi tata letak (**default: kontrol vertikal di kiri**, sampul di kanan; **mirror: kontrol vertikal di kanan**, sampul + busur seekbar di kiri dengan perataan header & lirik ikut menyesuaikan untuk kenyamanan satu tangan).
- [ ] **Pratinjau Lirik Live di Bagian Bawah**
  - Di bawah sampul lingkaran, tampilkan **lirik tersinkron langsung (live)** — baris aktif tebal kontras tinggi + baris berikutnya lebih redup.
  - **Ketuk untuk buka layar penuh**: saat pratinjau lirik diketuk, langsung membuka tampilan **Lirik Penuh** seperti layar sebelumnya (mendukung romanisasi, ketuk baris untuk lompat waktu, dan kartu bagikan lirik).
- [ ] **Animasi Ganti Lagu yang Halus & Sinematik**
  - Tambahkan transisi ganti lagu yang terasa hidup namun tetap elegan untuk cover statis: animasi masuk/keluar sampul lingkaran sesuai arah (*next/prev* — mis. *directional slide + soft scale/crossfade*), transisi teks judul/artis/konteks yang berjenjang (*staggered*), *sweep* halus pada jarum/indikator busur waktu, dan *crossfade* lirik live — tetap menghormati pengaturan animator sistem (`areSystemAnimatorsEnabled`).
- [ ] **Pertahankan Desain Pemutar Lama (Vinyl) di Pengaturan (Jangan Dihapus)**
  - Desain **Pemutar Vinyl** lama tetap dipertahankan utuh (jangan dihapus) dan dapat dipilih melalui opsi **Gaya Pemutar** di *Pengaturan → Tampilan / Pemutar* (pengguna bebas berpindah antara **Editorial Dial** dan **Vinyl Klasik**).
- [ ] **Dukungan Mode Terang & Gelap**: pertahankan estetika **Blue Mist** lembut untuk Mode Terang (sesuai desain referensi) dan padanan gelap kontras nyaman untuk Mode Gelap.

---

## Bug & Permintaan Baru (Dicatat 24 Des 2026 — Perbaikan Diterapkan)

- [x] **Bug: Cover art tidak ikut ter-update di Lock Screen / Notification Shade**
  - Temuan screenshot (Xiaomi/HyperOS, 24 Des 2026 17:26 — *Hannah Montana / Rex Orange County*):
    - Pemutar vinyl di aplikasi (`0:56 / 3:33`) dan kartu media **Control Center** sudah menampilkan cover yang benar (foto hitam-putih).
    - Kartu media **Lock Screen / Notifikasi** (`01.04 / 03.33`) masih menampilkan **cover lama/berbeda** meski judul & artis sudah berubah.
  - Perbaikan: menambahkan `YonsoundMediaArtworkLoader` (OkHttp-backed, downsampled `<= 512px`, `LruCache`), prefetch cover lagu berikutnya, dan menyisipkan `artworkData` JPEG ringkas (`<= 256 KB`) secara atomik per `mediaId` + `queueOccurrence` lewat `replaceMediaItem` agar Lock Screen/Notification Shade selalu sinkron tanpa merusak audio.
- [x] **Bug: Musik tiba-tiba nyala sendiri saat ada notifikasi masuk**
  - Gejala: saat notifikasi masuk, musik tiba-tiba menyala/resume sendiri.
  - Perbaikan: mengganti audio focus internal ExoPlayer dengan `YonsoundAudioFocusController` + `AudioFocusStateMachine` (diuji unit test) sehingga `AUDIOFOCUS_GAIN` dari notifikasi/OEM (termasuk HyperOS) **tidak pernah** menyalakan ulang musik yang sedang di-pause/stop manual. Juga mengubah recovery error otomatis di `YonsoundPlayback.kt` dari `forcePlay = true` menjadi `forcePlay = player.playWhenReady`.
- [x] **Bug: Suka mati tiba-tiba atau close tiba-tiba**
  - Gejala: aplikasi atau pemutaran suka berhenti / tertutup sendiri secara tiba-tiba.
  - Perbaikan: menambahkan `MediaSessionService.Listener.onForegroundServiceStartNotAllowedException()`, menjaga service tetap hidup di `onTaskRemoved` saat jeda fokus sementara, membuang operator `!!` berisiko NPE di `YonsoundDataSource.kt`, membungkus `sendBroadcast` dengan `runCatching`, dan menghentikan broadcast tick widget 2,5 detik saat tidak ada widget terpasang.
- [x] **Bug & update sistem putar acak (Shuffle)**
  - Gejala sebenarnya: saat mode putar acak aktif, **lagu justru berhenti otomatis** (playback tidak lanjut ke lagu berikutnya).
  - Perbaikan: `QueueDecision.refillAllowed` & `AutoplayQueueCoordinator` kini mendukung refill berbasis urutan shuffle aktual (`remainingUpcomingInPlayOrder`), menambahkan `ACTION_REANCHOR_SHUFFLE` di `startQueue`/reload/ubah kualitas agar lagu awal tidak jatuh ke slot terakhir, serta `ACTION_APPEND_SHUFFLED_TAIL` (`buildAppendedShuffleOrder`) agar lagu Radio baru selalu masuk setelah playhead.
- [x] **Hardening kompatibilitas Android 17 (API 37) (tanpa menaikkan SDK CI dulu)**
  - Menangani `AUDIOFOCUS_REQUEST_FAILED` secara aman di `YonsoundAudioFocusController`, membatasi memori bitmap notifikasi (`<= 512px`), menambahkan `onTrimMemory` di `YonsoundApplication.kt` untuk cache gambar Coil & widget, dan `onForegroundServiceStartNotAllowedException()`.
  - *Tersisa untuk rilis SDK berikutnya:* naikkan `compileSdk`/`targetSdk` ke 36/37 bersamaan dengan update `android.yml` (`platforms;android-36/37`), audit Rhino/Media3/OkHttp untuk 16 KB page size & reflection, dan uji langsung di emulator Android 17 (API 37).

---

## Roadmap Berikutnya (`v1.2.2+` / `v1.3.0`)

- **Pecah Mega-File (`> 1.000 LOC`)**: pecah bertahap `YonsoundPlayback.kt`, `SettingsScreen.kt`, `FolderDetailScreen.kt`, `PlaylistDetailScreen.kt`, `AppOverlaysAndDialogs.kt`, `SearchDiscoverScreen.kt`, dan `BottomDock.kt` + perbarui `docs/CODE_MAP.yml`.
- **Modul `:yonsound-core` Pure-JVM**: pisahkan kode pure-JVM dari `yonsound-engine` agar modul Desktop (`desktop/`) tidak lagi memakai glob `srcDir` manual.
- **Audit Lanjutan TalkBack**: tinjau seluruh tombol/kartu kustom sekunder agar semakin ramah pembaca layar.
