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
