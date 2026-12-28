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

## Rencana Perapihan Minimalis & Pemutar Clean (Dicatat 28 Des 2026 — Diterapkan di `v1.3.0-beta3`)

> **Prinsip utama:** *Rapikan, bukan rombak total.* Pertahankan ciri khas YonSound (**Blue Mist**, mood chip **Seirama / Santai / Energi / Mix Selera**, tombol **Sleep Timer** & **Audio Controls**, serta bahasa Indonesia yang ramah).

### Batasan (Yang **Tidak** Diubah)
- **Bottom Dock** (`BottomDock.kt`, `BottomDockCoordinator.kt`) tetap 100% utuh.
- **Palet warna**: tetap setia **Blue Mist** (Light & Dark mode), tanpa override palet acak.
- **Fitur harian `v1.3.0-beta1` & fix verifikasi SABR/WebView** tetap dipertahankan.
- **Layout besar Beranda / Pustaka / Search / Setelan** tidak dirombak ulang — hanya dirapikan spacing & konsistensi seperlunya.
- **Invariant `190ms` *stylus-touchdown*** di `VinylPlayerScreen.kt` tetap dijaga saat mode Turntable Vinyl aktif.

### 1. Now Playing Default: *Clean Full-Bleed* + Opsi *Turntable Vinyl*
- Referensi utama: `/storage/emulated/0/mockup clean.jpg`.
- Tambah preferensi di `yonsound_ui_prefs` (mis. `player_style = CLEAN | VINYL`, **default: `CLEAN`**) dengan pemilih ringkas di **Setelan → Tampilan → Gaya Pemutar**.
- Elemen mode **Clean**:
  - **Artwork full-bleed** tepi ke tepi di bagian atas (±55–60% tinggi layar, tanpa bingkai kartu/chrome berlebih) yang memudar halus ke bawah dengan *gradient scrim* lembut ke latar Blue Mist.
  - **Baris info lagu ringkas**: Judul tebal + Artis di kiri; ikon **Like (hati)** dan **Menu (`•••`)** di kanan.
  - **Seek bar kapsul minimalis** rata & tebal dengan timestamp **elapsed** (`2:10`) di kiri dan **sisa waktu** (`-1:46`) di kanan bawah bar (tetap dukung tap untuk toggle tampilan waktu).
  - **Kontrol putar polos tanpa lingkaran**: `Prev` (`<<`), `Play/Pause` besar, `Next` (`>>`) terpusat.
  - **Baris bawah ringkas**: switcher **Lirik** (kiri), **Output/EQ** atau kontrol audio cepat (tengah, opsional), dan **Antrean** (kanan) dengan lingkaran indikator tipis di tab aktif.
- File terkait: `VinylPlayerScreen.kt`, `VinylPlayerHeaderAndControls.kt`, `VinylTurntableHero.kt` (tetap dipakai untuk mode `VINYL`), `SettingsScreen.kt` / `SettingsHub.kt`.

### 2. Footer & Header Mini yang Konsisten (Cover / Lirik / Antrean)
- Referensi pendukung ringan (Mornye, hanya ambil kerapiannya saja):
  - `Screenshot_2026-12-28-19-38-40-380_com.zarz.mornye.jpg` (Antrean)
  - `Screenshot_2026-12-28-19-38-41-985_com.zarz.mornye.jpg` (Lirik)
- **Footer pemutar tetap di posisi yang sama** saat berpindah antara Cover, Lirik, dan Antrean agar transisi terasa satu kesatuan.
- **Badge kualitas audio tipis di tengah bawah seek bar** (antara elapsed & sisa waktu, mis. *Opus High* / *FLAC* / *Lokal*) — tidak ramai, dan bisa di-tap untuk membuka sheet Audio Controls/EQ.
- **Mini-header seragam di mode Lirik & Antrean**: *drag handle* tipis + thumbnail kecil + judul/artis + Like + `•••` supaya area konten utama dapat ruang vertikal maksimal.

### 3. Perapihan Panel Antrean (`VinylQueuePanel.kt`)
- **Hapus kotak/border pada tiap baris lagu** — ubah menjadi baris *flat* menyatu dengan background; cukup beri highlight tipis hanya pada lagu yang sedang diputar + *drag handle* `≡` ringan di kanan.
- **Ringkas header atas dari 3 baris bertumpuk menjadi 1 baris judul + 1 baris mood chip**:
  - Gabungkan nama konteks (`petal Radio`) & jumlah lagu dengan ikon aksi ringkas di kanan (**Autoplay `∞`**, **Simpan**, **Bersihkan**) menggantikan pil teks besar + switch lebar yang memakan tempat.
  - **Pertahankan mood chip ciri khas YonSound** (`Seirama`, `Santai`, `Energi`, `Mix Selera`, `Penemuan`) dengan gaya border lebih halus & konsisten.
- *(Opsional ringan)* Pertimbangkan baris 4 ikon mode putar ringkas (*Shuffle / Repeat / Autoplay / Sleep*) hanya bila memang terasa lebih lega dibanding menaruhnya di area kontrol bawah.

### 4. Perapihan Panel Lirik (`PlayerLyricsComponents.kt`)
- **Tombol bulat kecil mengambang di pojok kanan bawah area lirik** (ikon globe/teks) untuk toggle cepat **Romanisasi / Terjemahan** tanpa memenuhi header.
- ***Gradient fade* halus** di tepi atas & bawah daftar lirik agar baris aktif makin fokus dan rapi.
- Tetap dukung *romanization-as-main-line swap* & *share lyric card* (`VinylLyricShareOverlays.kt`) yang sudah ada.

### 5. Perapihan Ringan & Konsistensi Lintas Layar (Tanpa Rombak)
- Samakan ritme visual kecil di layar yang sudah ada (`HomeScreen.kt`, `LibraryScreen.kt`, `SearchDiscoverScreen.kt`, `SettingsScreen.kt`):
  - Padding horizontal, jarak antar bagian, dan radius sudut kartu/thumbnail yang seragam.
  - Kurangi tumpukan border berlapis (baris daftar di dalam kartu tidak perlu diberi border kedua).
  - Pastikan semua perubahan kecil diuji tetap rapi di **mode Terang & Gelap** serta ukuran font default maupun diperbesar.

### Kriteria Selesai Sebelum Build Beta
- [x] Mode default terbuka sebagai **Clean Full-Bleed** dan saklar **Setelan → Tampilan → Gaya Pemutar** berhasil bolak-balik ke **Turntable Vinyl** (tersimpan setelah restart).
- [x] Pindah **Cover ↔ Lirik ↔ Antrean** terasa mulus dengan posisi footer stabil.
- [x] Baris antrean *flat* bebas kotak berat, drag-reorder & swipe-to-remove + undo tetap berfungsi mulus.
- [x] Mood chip Autoplay, Sleep Timer, Audio Controls, Romanisasi, dan **Bottom Dock** tetap normal 100%.
- [ ] Test lokal/CI hijau, tanpa menyentuh `BottomDock.kt` / `BottomDockCoordinator.kt`.

---

## Roadmap Berikutnya (`v1.2.2+` / `v1.3.0`)

- **Pecah Mega-File (`> 1.000 LOC`)**: pecah bertahap `YonsoundPlayback.kt`, `SettingsScreen.kt`, `FolderDetailScreen.kt`, `PlaylistDetailScreen.kt`, `AppOverlaysAndDialogs.kt`, `SearchDiscoverScreen.kt`, dan `BottomDock.kt` + perbarui `docs/CODE_MAP.yml`.
- **Modul `:yonsound-core` Pure-JVM**: pisahkan kode pure-JVM dari `yonsound-engine` agar modul Desktop (`desktop/`) tidak lagi memakai glob `srcDir` manual.
- **Audit Lanjutan TalkBack**: tinjau seluruh tombol/kartu kustom sekunder agar semakin ramah pembaca layar.
