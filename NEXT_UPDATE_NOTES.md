# Next Update Notes — YonSound (`v1.2.0-beta3` → `v1.2.0`)

Catatan rencana pembaruan berikutnya berdasarkan pengujian perangkat langsung di **Android 17 (API 37) · HyperOS 4 (`OS4.0`, `24117RK2CG`)** serta pemeriksaan diagnostik via `~/rish`.

---

## 1. Perbaikan Notifikasi Media di Android 17 / HyperOS 4 (`POST_NOTIFICATIONS` & MediaSession)

### Temuan Diagnostik Perangkat (`~/rish`)
- Pada instalasi baru `com.yonsound.app.beta` (`targetSdk = 35`) di **Android 17 / HyperOS 4**:
  - `android.permission.POST_NOTIFICATIONS: granted=false`
  - `AppSettings: com.yonsound.app.beta importance=NONE userSet=false`
  - `cmd appops: POST_NOTIFICATION: ignore`
- **Akar masalah:**
  1. `app/src/main/AndroidManifest.xml` mendeklarasikan `POST_NOTIFICATIONS`, tetapi `MainActivity.kt` / `YonsoundApp.kt` **belum pernah meminta izin runtime `POST_NOTIFICATIONS`** (Android 13–17). Akibatnya sistem otomatis mengunci aplikasi ke `importance=NONE`, sehingga kontrol media di panel notifikasi, layar kunci, dan HyperOS **Control Center / Super Island** (`support_dynamic_island=1`, `notification_focus_protocol=3`, `volume_panel_support_miplay=1`) tidak pernah muncul.
  2. Pada `YonsoundMediaService.kt`, channel `yonsound_playback_channel` dibuat otomatis oleh Media3 dengan `mImportance=2`, `mLockscreenVisibility=-1000`, `mShowBadge=true`, dan `mSound=content://settings/system/notification_sound` (belum dikonfigurasi eksplisit sebagai silent public media channel).

### Rencana Perbaikan
- **Permintaan izin runtime `POST_NOTIFICATIONS` (Android 13+ / API 33–37):**
  - Minta izin `Manifest.permission.POST_NOTIFICATIONS` secara halus saat pertama kali pengguna menekan **Putar** (atau saat `YonsoundApp` siap untuk pengguna baru) tanpa mengganggu splash screen.
  - Simpan status agar tidak terus-menerus memunculkan popup bila pengguna menolak.
- **Deteksi & pintasan Pengaturan Notifikasi Sistem (Android 17 / HyperOS 4):**
  - Periksa `NotificationManagerCompat.from(context).areNotificationsEnabled()` dan status channel `yonsound_playback_channel` (`importance == IMPORTANCE_NONE`).
  - Jika notifikasi masih nonaktif/diblokir sistem atau pengaturan media HyperOS, tampilkan kartu/banner ringan di **Pengaturan → Audio & Pemutaran** (dan 1× pengingat non-intrusif saat pemutaran dimulai) dengan tombol **"Aktifkan Notifikasi Media"** yang membuka langsung `Settings.ACTION_APP_NOTIFICATION_SETTINGS` (atau `ACTION_CHANNEL_NOTIFICATION_SETTINGS` untuk `yonsound_playback_channel`).
- **Konfigurasi eksplisit Channel & MediaMetadata di `YonsoundMediaService.kt`:**
  - Buat channel `yonsound_playback_channel` secara eksplisit di `onCreate()` (sebelum `setMediaNotificationProvider`) dengan:
    - `importance = NotificationManager.IMPORTANCE_LOW`
    - `lockscreenVisibility = Notification.VISIBILITY_PUBLIC`
    - `setShowBadge(false)`
    - `setSound(null, null)` & `enableVibration(false)`
  - Pastikan `MediaItem.mediaMetadata` selalu menyertakan `title`, `artist`, `albumTitle`, dan `artworkUri` / `artworkData` agar kartu kontrol media Android 17 & HyperOS 4 (MiPlay / Lockscreen / Super Island) selalu tampil konsisten.
- **Kepatuhan Penuh Android 17 (API 37) — *Background Audio Hardening* & Izin:**
  - **Izin wajib (sudah terdeklarasi di manifest):** `POST_NOTIFICATIONS` *(ditambah runtime request di update ini)*, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, serta `YonsoundMediaService` dengan `android:foregroundServiceType="mediaPlayback"` berbasis **AndroidX Media3**.
  - **Aturan baru Android 17 (*Background Audio Hardening* & *While-In-Use / WIU FGS*):** Android 17 memblokir diam-diam (`AUDIOFOCUS_REQUEST_FAILED` / silent fail) pemutaran audio atau perubahan volume dari latar belakang tanpa Activity terlihat atau FGS `mediaPlayback` yang dimulai dari aksi pengguna. Pastikan pemutaran / `YonsoundMediaService` selalu dimulai dari interaksi eksplisit pengguna (UI / notifikasi / MediaButton / widget yang sudah mengecek `activeInstance` atau membuka `MainActivity`), dan pertahankan `DefaultMediaNotificationProvider` standar Media3 (hindari custom `RemoteViews` berat yang dibatasi memori di Android 17).
  - **Izin baru Android 17 yang TIDAK diperlukan YonSound (tetap bersih & ramah Play Protect):** `ACCESS_LOCAL_NETWORK` (hanya untuk mDNS/Cast/LAN saat `targetSdk >= 37`), `BYPASS_CONCURRENT_RECORD_AUDIO_RESTRICTION` (khusus perekam suara/mikrofon), `READ_MEDIA_AUDIO` (musik lokal sudah pakai SAF `ACTION_OPEN_DOCUMENT_TREE` tanpa izin penyimpanan luas).

---

## 2. Metadata & Sampul (Cover Art) File Lokal (FLAC / MP3 / M4A / OPUS) + Mode Offline

### Temuan Audit Kode (`LocalAudioIndex.kt` & `PlaybackMediaMapper.kt`)
1. **`MediaMetadataRetriever` sering gagal baca tag & cover FLAC lewat SAF `content://`:**
   - `SafLocalAudioScanner.extractMetadata()` (`LocalAudioIndex.kt:525-560`) memakai `retriever.setDataSource(context, Uri.parse(file.uri))` lalu menelan semua error di `catch (_: Throwable)`. Pada file `.flac` (Vorbis Comment + `METADATA_BLOCK_PICTURE`), `embeddedPicture` sering mengembalikan `null` atau melempar exception sehingga jatuh ke nama file tanpa sampul/album.
2. **Cover lokal disimpan di `cacheDir/local_artwork/` (mudah terhapus!) & tidak pernah dicek ulang:**
   - Saat pengguna menekan **Bersihkan Cache** atau Android membersihkan `cacheDir`, file `local_artwork/*.jpg` ikut hilang sementara `local_audio_index.json` masih menyimpan path `file://` yang mati.
   - `LocalAudioMetadataUtils.incrementalDiff()` (`LocalAudioIndex.kt:199-227`) hanya membandingkan `lastModifiedMs`, `sizeBytes`, dan `fileName` — **tidak memeriksa apakah file `artworkUri` masih ada di disk**, sehingga sampul tidak pernah diekstrak ulang meskipun di-rescan.
3. **Fallback URL internet saat offline:**
   - Track lokal yang dipadankan (*hybrid local match*) atau diputar saat offline masih mencoba memuat `thumbnailUrl` HTTPS yang gagal saat tidak ada internet, padahal file FLAC lokal sudah memiliki sampul tertanam (*embedded artwork*).

### Rencana Perbaikan
- **Pindahkan penyimpanan sampul lokal ke direktori persisten (`filesDir/local_artwork/`):**
  - Tidak lagi ikut terhapus saat tombol **Bersihkan Cache** ditekan atau saat OS membersihkan `cacheDir`.
  - Tambahkan pembersihan otomatis berkas gambar yatim (*orphan cleanup*) saat `rescan()` atau `removeFolder()`.
- **Perkuat ekstraksi metadata & cover art lokal (100% MPL-2.0, 0 dependensi baru, 100% offline):**
  - Buka SAF URI menggunakan `contentResolver.openFileDescriptor(uri, "r")` → `retriever.setDataSource(pfd.fileDescriptor)` sebagai jalur utama (lebih stabil untuk FLAC/M4A/OPUS di SAF).
  - Tambahkan **`FlacMetadataReader.kt`** (parser biner murni-Kotlin ringan untuk header `fLaC`): baca blok `STREAMINFO` (durasi, sample rate), `VORBIS_COMMENT` (`TITLE`, `ARTIST`, `ALBUMARTIST`, `ALBUM`), dan `PICTURE` (`blockType == 6` untuk embedded cover JPEG/PNG/WebP) sebagai fallback otomatis ketika `MediaMetadataRetriever` gagal atau mengembalikan tag/cover kosong.
  - Tambahkan fallback sampul folder lokal (`cover.jpg`, `folder.jpg`, `front.jpg`, `album.jpg`, `.png`, `.webp`) bila file audio tidak punya embedded cover.
  - Pastikan `MediaMetadata` MediaSession untuk lagu lokal juga menyertakan `artworkData` (bytes terkompresi) atau `artworkUri` valid agar cover FLAC tampil penuh di layar Now Playing, antrean, widget, dan notifikasi media saat offline.
- **Perbaiki `incrementalDiff()` & migrasi indeks otomatis:**
  - Tandai entri lokal untuk **re-extract** bila `artworkUri` menunjuk ke file yang tidak ada di disk atau masih berada di `cacheDir/local_artwork/`.
  - Naikkan `LocalAudioIndexStore.INDEX_SCHEMA_VERSION` dari `1` → `2` sehingga file lokal (termasuk FLAC yang sudah terindeks sebelumnya) otomatis dipindai ulang satu kali untuk mengisi metadata & sampul lengkap.
- **Prioritas sampul lokal saat offline / hybrid match:**
  - Di `LocalAudioLibraryManager.resolveLocalMatch()` / `YonsoundPlayback.kt`, gunakan `localTrack.artworkUri` apabila `thumbnailUrl` kosong **atau** perangkat sedang offline.

---

## 3. Deteksi Mode Offline / Tanpa Internet (Jangan Dianggap Bug Streaming)

### Temuan Audit Kode (`YonsoundDataSource.kt`, `YonsoundStreamCoordinator.kt`, `PlayerViewModel.kt`)
- Saat perangkat offline (Mode Pesawat / Wi-Fi & Data nonaktif), mencoba memutar lagu streaming tetap menjalankan seluruh rantai eskalasi 9 klien (`VISIONOS` → `IOS_PRODUCER` → `TV_SAMSUNG` → ... → `SABR`) hingga semua gagal `UnknownHostException`/`ConnectException`.
- Semua kegagalan tersebut ikut mengotori *failure metrics*, *circuit breaker*, dan pemicu rotasi `visitorId`.
- `PlayerViewModel.kt:238-241` langsung membuka **`PlaybackDiagnosticDialog` ("Lapor bug")** untuk semua error pemutaran, sehingga kondisi tidak ada internet keliru diperlakukan sebagai bug aplikasi atau blokir YouTube.

### Rencana Perbaikan
- **State konektivitas reaktif di `yonsound-engine` (`EngineFlags.isOffline`):**
  - Pantau jaringan real-time lewat `ConnectivityManager.registerDefaultNetworkCallback` (`NET_CAPABILITY_INTERNET` & `NET_CAPABILITY_VALIDATED`) dan ekspos `isOffline: Boolean` di `EngineFlags`.
  - Tambahkan pengecekan sinkron cepat `isNetworkAvailable()` di `YonsoundSourceBridge`.
- **Fail-fast & jaga kesehatan rute saat offline:**
  - Di `HybridLocalBypassDataSource` / `YonsoundDataSource` / `YonsoundStreamCoordinator`:
    1. Tetap utamakan urutan **File Lokal → Unduhan Offline (`filesDir/downloads/`) → Cache Audio (`SimpleCache`)** sehingga lagu yang sudah tersedia di perangkat langsung berputar **0 KB & 100% lancar saat offline**.
    2. Jika lagu butuh internet tetapi `!isNetworkAvailable()` (atau terjadi `UnknownHostException` / `ConnectException` saat offline): **fail-fast segera** dengan exception khusus **`StreamOfflineException`** (`DiagnosticReason.OFFLINE`, kode event `"NO_INTERNET"`).
    3. **DILARANG** menaikkan *failure count*, membuka *circuit breaker*, mem-blacklist klien (*hard-exclusion*), merotasi `visitorId`, atau memicu popup verifikasi/`PoTokenProvider` ketika penyebabnya adalah offline.
- **Tampilan UX Mode Offline yang ramah di `app/` (Bukan Dialog Bug!):**
  - Saat menerima error `"NO_INTERNET"` / `isOffline == true`:
    - **Jangan** tampilkan `PlaybackDiagnosticDialog` (*Lapor bug*).
    - Tampilkan pesan/sheet ramah **"Kamu sedang offline"**: *"Tidak ada koneksi internet. Kamu tetap bisa memutar Musik Lokal, Unduhan Offline, atau lagu yang tersimpan di cache."* dengan tombol pintasan **"Musik Lokal & Unduhan"** dan **"Coba Lagi"**.
  - Tampilkan indikator banner/pil tipis **"Offline"** yang tidak mengganggu saat koneksi terputus, dan otomatis hilangkan (serta izinkan pemulihan pemutaran) saat internet kembali tersambung.

---

## 4. Redesign Bottom Dock & Morphing Collapse (Prototype `YonSound_Bottom_Dock.html` → Kotlin Compose)

Acuan visual & interaksi: [YonSound_Bottom_Dock.html](/storage/emulated/0/Download/YonSound_Bottom_Dock.html) dengan penyesuaian khusus mekanik vinyl & koreografi animasi halus di Jetpack Compose.

### Bentuk & Mekanik Utama
- **Mode Biasa (Expanded):**
  - **Baris Atas — Mini-Player Kapsul (`~52–54dp`, radius penuh `26dp`):**
    - Latar gradien warna adaptif dari artwork/palette lagu + **indikator progress 2-tone langsung pada latar kapsul** (mengisi dari kiri ke kanan secara halus; tetap mendukung scrub/ketuk/geser sesuai ergonomi YonSound).
    - **Mekanik Cover + Vinyl Berputar TETAP DIPERTAHANKAN (tidak dihapus):** miniatur sleeve album + piringan emblem YonSound yang menyembul & berputar dengan inersia motor saat `PLAYING` lalu masuk penuh ke balik cover saat `PAUSED`.
    - Isi kanan: Judul & Artis (dengan **gestur geser kiri/kanan = Next / Prev lagu** tetap utuh + animasi slide teks), tombol **Suka (❤️)**, tombol **Play/Pause** kontras (`CircleShape` / morphing squircle), dan tombol **Next**.
  - **Baris Bawah — Liquid Glass Nav (`46dp`, gap `6dp`):**
    - Kiri (`weight(1f)`): Pil kaca mengambang berisi **2 tab (`Beranda` | `Pustaka`)** dengan sliding active pill (`primaryContainer`) yang meluncur mulus (spring), dan menyembunyikan pill (`alpha = 0`) saat tab aktif adalah `Cari`.
    - Kanan: Tombol **Orb bulat kaca terpisah (`46dp × 46dp`)** untuk **`Cari` (🔍)** — berubah ke fill `primaryContainer` saat aktif.
- **Mode Ringkas / Collapse (Saat Scroll ke Bawah — 1 Baris Sejajar `46dp`):**
  - **Sisi Kiri (`weight(1f)`):** **Mini-Player Slim (`46dp`, radius `23dp`)** dengan latar gradien & progress 2-tone, **cover + vinyl berputar versi ringkas tetap ada dan berputar tanpa putus/reset** (sudut rotasi kontinu saat morph!), judul & artis, tombol Play/Pause (`32dp`), dan tombol Next (tombol **Suka** dilipat/disembunyikan mulus agar lega). Gestur geser kiri/kanan = Next / Prev tetap utuh.
  - **Sisi Kanan (`46dp × 46dp`):** **1 Orb Tab Aktif (`.orb.wheel`)** menampilkan ikon tab yang sedang aktif (`Beranda` / `Pustaka` / `Cari`):
    - **Ketuk singkat (tap):** membuka kembali ke Mode Biasa (Expanded).
    - **Tahan (~250ms) atau langsung geser jari ke kiri:** membuka **Floating Tab Picker 3-Opsi (`Beranda` | `Pustaka` | `Cari`)** yang mekar dari kanan ke kiri, pengguna cukup menggeser jari ke tab tujuan lalu melepas → langsung berpindah tab dengan *haptic tick* tiap pergantian opsi.
- **Modifikasi Khusus dari Prototype (Choreographed Fluid Motion ala Motion Graphics / Remotion):**
  1. **Mini-Player Ikut Tergeser Mulus saat Picker Menu Dibuka (Mode Ringkas):**
     - Tidak sekadar ditimpa kaku oleh picker overlay. Saat orb kanan ditekan/digeser untuk memekarkan picker 3-tab (`46dp` → `~164dp`), **Mini-Player di sebelah kiri ikut tergeser/menyusut mulus ke kiri** (digerakkan 1 kurva spring `pickerProgress: 0f..1f` yang sama — kombinasi *horizontal shift/push* + redup/scale halus), lalu otomatis meluncur balik memenuhi ruang begitu jari dilepas.
  2. **Animasi Morph Kontinu Mode Biasa ↔ Mode Ringkas (Single-Timeline Spring Choreography):**
     - Bukan swap `AnimatedContent` fade-in/out biasa, melainkan **1 timeline progress kontinu** (`collapseProgress: 0f → 1f` dengan *tuned spring physics* tanpa potongan linear) sehingga seluruh komponen bermorfosis serempak dan mulus:
       - Mini-Player bertransformasi langsung (tinggi `54dp → 46dp`, radius `26dp → 23dp`, posisi vertikal turun ke baris bawah, lebar penuh → berbagi ruang dengan orb kanan, cover+vinyl mengecil proporsional tanpa reset sudut putar, tombol **Suka** fade+shrink keluar).
       - Baris navigasi bawah (pil 2-tab + orb `Cari`) menyusut/mengalir masuk ke kanan dan bermorfosis menjadi 1 Orb Tab Aktif secara sinkron (staggered scale/alpha/translation, zero flicker, respects `areSystemAnimatorsEnabled()`).
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/components/BottomDock.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/home/BottomDockCoordinator.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/home/YonsoundApp.kt` (wire state `isLiked` & `onToggleLike` untuk tombol **Suka** + `onSeekTo` jika scrubbing aktif ke `YonsoundBottomDockBar`)

---

## 5. Percepat Animasi Splash Screen (`YonsoundSplash.kt`)

### Temuan Saat Ini
- `YonsoundSplash.kt` menjalankan `SPLASH_TOTAL_FRAMES = 216f` pada `SPLASH_FPS = 60f` → total durasi **`3,6 detik`** (terasa terlalu lambat setiap kali membuka aplikasi).

### Rencana Perbaikan
- **Percepat durasi total splash** dari `3,6 detik` menjadi **`~1,5–1,7 detik`** (snappy, langsung masuk ke aplikasi namun semua beat animasi — assemble, vinyl spin, dock, shine, exit — tetap terbaca jelas dan mulus).
- **Sinkronisasi Audio SFX (`yonsound_splash_sfx`):** sesuaikan tempo/kecepatan `MediaPlayer` (`playbackParams.setSpeed(...)`, dengan `pitch` tetap natural / `1.0f`) dan fade-out lembut saat selesai agar suara splash tetap sinkron 1:1 dengan visual tanpa terpotong kasar.
- **File terkait:** `app/src/main/kotlin/com/yonsound/app/ui/theme/YonsoundSplash.kt`

---

## 6. Redesign Widget Home Screen Premium & Responsif (`YonsoundWidgetProvider`)

### Temuan Saat Ini
- `widget_yonsound_player.xml` masih 1 layout polos (`4×1`) dengan warna latar statis (`widget_bg_blue_mist.xml`), tanpa `previewLayout`, tanpa tombol **Suka**, tidak beradaptasi saat diperbesar ke `4×2` atau `2×2`, dan `isSafeArtworkUrl()` hanya menerima `https://` sehingga **sampul file musik lokal (FLAC/MP3) tidak pernah tampil di widget**.

### Rencana Perbaikan
- **3 Tata Letak Responsif Otomatis (mengikuti ukuran grid di launcher Android 12–17 / HyperOS 4):**
  - **`4×1` Compact Bar:** Kapsul bertema warna adaptif dari cover lagu (`Palette` + dark scrim terbaca), miniatur cover + siluet vinyl signature YonSound, judul/artis, serta Prev · Play/Pause · Next.
  - **`4×2` Editorial Now Playing Card (Hero):** Latar ambient gradient/blur lembut dari artwork lagu + hairline specular border, artwork besar + **peeking vinyl disc** khas YonSound, badge status/merek rapi, judul & artis lega, plus baris kontrol lengkap (**Suka ❤️** · Prev · Play/Pause kontras · Next).
  - **`2×2` Square Vinyl Tile:** Artwork full-bleed dengan vignette bawah, judul/artis, dan tombol Play/Pause mengambang di pojok.
- **Tampilan Idle yang Elegan:** Saat belum memutar lagu, tampilkan emblem vinyl YonSound + salam/ajakan putar yang bersih & modern (bukan teks kosong kaku).
- **Support Cover Art Lokal & Offline:** Izinkan pemuatan cover dari `filesDir/local_artwork/` (file lokal terverifikasi) selain `https://`, agar sampul FLAC/MP3 dan lagu offline tetap tampil tajam di widget.
- **Preview Widget Launcher (`android:previewLayout`):** Sediakan layout preview yang rapi di picker widget Android 12–17 / HyperOS 4.
- **Hemat Memori & Aman Android 17:** Ukuran bitmap latar/artwork di-downsample ringan agar sesuai batas memori RemoteViews Android 17, dan aksi tombol saat service tidak aktif tetap membuka `MainActivity` (WIU-safe).
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/YonsoundWidgetProvider.kt`
  - `app/src/main/res/layout/widget_yonsound_player.xml` (+ varian `4×2` & `2×2` serta `previewLayout`)
  - `app/src/main/res/xml/yonsound_widget_info.xml` & drawable widget terkait

---

## 7. Hidupkan Kembali & Redesign Popup Dukungan yang Sopan (`SupportDeveloperDialog`)

### Temuan Saat Ini
- `SupportDeveloperDialog` di `SettingsStorageAndAboutCards.kt` masih memakai teks lama (*"Traktir Kopi via Saweria"*, hardcoded ID) dan **tidak lagi dipanggil di mana pun** (`0` caller sejak `v1.0.0`); pengguna saat ini hanya bisa menemukan dukungan jika membuka Pengaturan → Tentang secara manual.

### Rencana Perbaikan & Redesign
- **Redesign Visual Hangat, Ringkas, & Tidak Terkesan Maksa:**
  - Ubah menjadi **soft glass bottom sheet / compact modal** bergaya Blue Mist yang tenang & lega: ikon hati/emblem YonSound lembut, judul ramah (*"Menikmati YonSound?"* / *"Enjoying YonSound?"*), dan 1–2 kalimat singkat jujur bahwa YonSound gratis, bebas iklan, dan dirawat secara independen.
  - **Dwibahasa penuh (`ID` / `EN`)** via `LocalYonsoundStrings`, dan hapus referensi Saweria lama.
  - **Alur tanpa paksaan:** tombol utama (*"Dukung YonSound"*) membuka **`SupportScreen`** di dalam aplikasi terlebih dahulu (menampilkan transparansi tujuan dukungan, daftar pendukung, & tautan SociaBuzz) — bukan langsung melempar keluar ke browser.
  - Sediakan tombol sekunder yang jelas & santai (**"Nanti saja"**) serta opsi kecil **"Jangan tampilkan lagi"** (bukan tombol tutup tersembunyi).
- **Aturan Pemicu Sopan (Zero-Annoyance Trigger):**
  - **Tidak pernah muncul** saat buka pertama, saat splash, saat sedang di layar Now Playing / pencarian aktif, saat ada dialog lain terbuka, atau saat offline.
  - Baru muncul sekali di layar Beranda/Pustaka setelah pengguna sudah nyaman memakai aplikasi (**≥ 3 hari sejak pertama pakai** DAN **≥ 5× buka aplikasi**).
  - **Cooldown & batas keras:**
    - Ketuk **"Dukung YonSound"** atau **"Jangan tampilkan lagi"** → tidak muncul lagi.
    - Ketuk **"Nanti saja"** / tutup → cooldown **30 hari**, dengan batas **maksimal 2× seumur hidup** agar tidak pernah terasa spam.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/SettingsStorageAndAboutCards.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/home/AppOverlaysAndDialogs.kt` & `YonsoundApp.kt`
