# Next Update Notes — YonSound v1.1.0

Catatan perbaikan & peningkatan untuk rilis **`v1.1.0`** (dikumpulkan dari pengujian langsung build `9131ce5`).

- **Target rilis:** **`v1.1.0`** (`versionCode = 33`, merge semua branch menjadi 1 branch **`main`** saja sebelum rilis).

---

## Konfirmasi Build v1.0.2 (`9131ce5`)
- Pemutaran lagu **Made for Kids** berjalan normal (terbukti di screenshot: *"We Don't Talk About Bruno"* aktif diputar).
- Pemasangan APK **tidak lagi diblokir Google Play Protect** setelah izin `REQUEST_INSTALL_PACKAGES` dan self-installer APK dihapus.

---

## Poin Perbaikan & Redesign

### 1. Redesign Header Panel Antrean (`VinylQueuePanel`)
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-18-36-49-664_com.yonsound.app.png`
- **Masalah yang terlihat:**
  - Judul lagu/konteks terpotong terlalu pendek (`"We Don't Talk About Br..."`) karena 3 kontrol di kanan (tombol lingkaran `PlaylistAdd`, `Switch` autoplay, dan teks `"Hapus"`) memakan ruang horizontal hampir setengah layar.
  - Tombol lingkaran `PlaylistAdd` menempel terlalu rapat ke `Switch` autoplay (jarak visual sempit, tinggi & gaya komponen tidak seragam).
  - Tombol teks `"Hapus"` terasa kurang rapi dan agak membingungkan di sebelah tombol simpan ke playlist.
- **Target redesign:**
  - Beri ruang penuh untuk judul/konteks + status `"Autoplay aktif"` (bisa dipisah menjadi baris judul + baris aksi kompak di bawahnya, atau pindahkan `"Simpan"` & `"Hapus"` menjadi pill aksi / menu kompak di baris sekunder sejajar/sebelum mood chips agar tidak memakan lebar judul).
  - Rapikan jarak antar elemen, tinggi komponen seragam, dan gunakan gaya *liquid glass* yang konsisten.
  - Terapkan penyelarasan serupa di `QueueSheetContent` ([AppDialogsAndSheets.kt](app/src/main/kotlin/com/yonsound/app/ui/components/AppDialogsAndSheets.kt)) bila perlu.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylQueuePanel.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/components/AppDialogsAndSheets.kt`

### 2. Bug Tombol Acak (Shuffle) Membuat Lagu Berhenti Saat Sedang Diputar
- **Gejala:** Saat lagu sedang diputar, menekan tombol **Acak / Shuffle** menyebabkan pemutaran malah berhenti.
- **Area awal investigasi:**
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/playback/YonsoundPlayback.kt` (`setShuffle` baris ~711: memanggil `autoplay.cancelRefill()` lalu mengubah `shuffleModeEnabled = enabled`).
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/playback/AutoplayQueueCoordinator.kt` (interaksi `shuffleModeEnabled` dengan queue refill / `repeatMode` / transisi Media3).
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/playback/MediaSessionCallbackHandler.kt` & `YonsoundMediaService.kt` (`onShuffleModeEnabledChanged`).
  - `app/src/main/kotlin/com/yonsound/app/state/PlaybackControlDelegate.kt` (`toggleShuffle`).
- **Target perbaikan:**
  - Mengaktifkan/mematikan mode acak saat lagu sedang berjalan **tidak boleh** menghentikan, mereset, atau memutus lagu yang sedang diputar.
  - Tambahkan unit test regresi untuk perubahan `shuffleModeEnabled` saat status `PLAYING`.

### 3. Posisi & Urutan Scroll Panel Antrean (Lagu Sedang Diputar Selalu di Paling Atas)
- **Keinginan UX:**
  - Setiap kali membuka panel antrean, item **paling atas yang terlihat** adalah **lagu yang sedang diputar** (`currentIndex`).
  - Lagu-lagu **sebelumnya** tetap ada di riwayat antrean dan bisa dilihat dengan **scroll ke bawah** *(periksa apakah maksudnya urutan tampil dibalik/riwayat ditaruh di bawah lagu aktif & berikutnya, atau auto-scroll sehingga saat dibuka lagu aktif di atas — konfirmasi lagi saat mulai implementasi!)*.
- **Catatan teknis:**
  - Saat ini `VinylQueuePanel` merender `playback.queue` dari indeks `0..lastIndex` dan `queueListState` selalu mulai dari indeks `0`, sehingga saat lagu aktif berada di tengah/bawah daftar, pengguna tidak langsung melihat lagu yang sedang diputar di atas.
  - Perhatikan interaksi dengan fitur drag-to-reorder (`onMoveQueueRow`) dan `queueRowKeys` agar urutan index asli di Media3 tetap sinkron & tidak melompat.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylQueuePanel.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylPlayerScreen.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/components/AppDialogsAndSheets.kt`

### 4. Kebijakan Popup Update Baru (Optional vs Force Update Berdasarkan SemVer)
- **Aturan versi (`MAJOR.MINOR.PATCH`):**
  - **Patch update** (digit ke-3 berubah, mis. `1.0.1` → `1.0.2`): tampilkan **popup update opsional** (bisa ditutup / *"Nanti saja"*), **bukan** force update layar penuh.
  - **Minor update** (digit ke-2 berubah, mis. `1.0.x` → `1.x.y`): masih ditoleransi sebagai **popup opsional** selama selisih minor **di bawah/sampai 5 kali update** (`latestMinor - installedMinor <= 5`, mis. `1.1.x` s.d. `1.5.x` dari `1.0.x`).
  - **Force update** otomatis aktif jika:
    - Update minor sudah mencapai **update ke-6 atau lebih** (`latestMinor - installedMinor >= 6`, contoh: terpasang `1.0.x`, rilis terbaru `1.6.3`).
    - **Major update** berubah (digit ke-1 berubah, mis. `1.x.x` → `2.0.0`).
    - Atau `installedVersionCode < minimumVersionCode` eksplisit dari metadata rilis GitHub.
- **UI:**
  - Popup update opsional memakai gaya *liquid glass* senada layar `RequiredUpdateScreen` (changelog singkat, tombol **`Unduh di yonsound.my.id`**, dan tombol **`Nanti`**).
  - Jangan ganggu pengguna dengan popup berulang untuk versi patch yang sama jika sudah memilih *"Nanti"* (simpan `dismissedUpdateTag` di prefs).
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/update/GitHubUpdate.kt`
  - `app/src/main/kotlin/com/yonsound/app/MainActivity.kt`

### 5. Popup Diagnostic Error Pemutaran + Lapor Email YonDev + Label Stream YonSound
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-08-59-17-654_com.yonsound.app.jpg` (notifikasi *"Lagu ini tidak tersedia dari sumber streaming saat ini."* hanya muncul sebagai snackbar/toast singkat).
- **Masalah:** Pengguna tidak bisa menyalin detail error atau langsung melaporkannya saat gagal putar, dan tidak terlihat jalur stream mana yang sedang dipakai.
- **Target fitur:**
  - Ganti snackbar error pemutaran menjadi **popup diagnostic** (*liquid glass* dialog) yang menampilkan ringkasan jelas:
    - Judul & ID lagu (jika ada)
    - Pesan error / alasan & kode status (tanpa membocorkan cookie/token sensitif!)
    - Jalur stream yang dicoba / aktif menggunakan **label YonSound** (jangan tampilkan nama internal mentah seperti `VISIONOS`, `ANDROID_VR`, `TVHTML5`, dll.):
      - `VISIONOS` → **`YonSound OS`**
      - `ANDROID_VR` → **`YonSound VR`**
      - `ANDROID_KIDS` → **`YonSound Kids`**
      - `IOS_KIDS` → **`YonSound Kids iOS`** *(atau disatukan `YonSound Kids`)*
      - `TV_ANON` / `TV_AUTH` → **`YonSound TV`**
      - `IOS` → **`YonSound iOS`**
      - `WEB_EMBEDDED` → **`YonSound Embed`**
      - `MWEB` → **`YonSound Mobile`**
      - `LOCAL` / `OFFLINE_DOWNLOAD` → **`YonSound Lokal`**
      - Sumber sekunder → **`YonSound Cadangan`**
    - Versi aplikasi (`1.0.2`), versi Android, & timestamp.
  - Sediakan 2 aksi utama + tutup:
    - **Salin detail** (`ClipboardManager`) untuk disalin manual.
    - **Laporkan via Email** menuju **`yondev.official@outlook.com`** (email resmi yang sudah dipakai di `SettingsStorageAndAboutCards.kt`) memakai `Intent.createChooser` dengan `Intent.ACTION_SENDTO` (`mailto:`) sehingga pengguna bisa memilih aplikasi email jika terpasang lebih dari satu.
  - Tampilkan juga **indikator/label stream YonSound aktif** (mis. `YonSound VR`, `YonSound OS`, `YonSound TV`, `YonSound Kids`) di UI info lagu / status pemutaran / diagnostic agar lebih informatif.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/state/PlaybackControlDelegate.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/home/AppOverlaysAndDialogs.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/player/TrackInfoAndArtistSheet.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/StreamingStatusUi.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/YonsoundEngineImpl.kt`

### 6. Sederhanakan / Sembunyikan Badge `FLAC · Lokal` di Now Playing
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-19-08-35-784_com.yonsound.app.png`
- **Masalah:** Pill badge **`FLAC · Lokal`** di sebelah nama artis terasa terlalu mencolok / *"sedikit lebay"* pada tampilan Now Playing utama.
- **Opsi perbaikan (pilih salah satu saat implementasi):**
  - *Opsi A (Paling bersih — rekomendasi):* **Sembunyikan** badge dari baris artis di Now Playing, dan tampilkan info format (`FLAC`, `MP3`, bitrate, `Lokal`/`YonSound VR`) secara rapi di dalam **Info Lagu** / **Kontrol Audio**.
  - *Opsi B (Minimalis):* Ganti pill kotak ber-background tebal menjadi teks halus satu warna sekunder (mis. `Ariana Grande · Lokal` tanpa box/border), atau ikon titik kecil saja.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylPlayerHeaderAndControls.kt` (baris `533–555`)

### 7. Pindahkan Tombol `Info` ke Dalam `Kontrol Audio`
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-19-08-22-066_com.yonsound.app.png`
- **Perubahan:**
  - Hapus pill tombol **`Info`** dari baris aksi utama Now Playing (`Suka`, `Lirik`, `Simpan`, ~~`Info`~~).
  - Pindahkan tombol **`Info Lagu`** ke bagian atas/bawah sheet **Kontrol Audio** (`AudioControlsSheetContent`).
  - **Keuntungan ganda:** baris aksi utama jadi lebih lega & seimbang (`Suka`, `Lirik`, `Simpan`, dan slot ke-4 bisa langsung dipakai untuk **`Bareng` / Denger Lagu Bareng**!).
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylPlayerHeaderAndControls.kt` (baris `390–411`)
  - `app/src/main/kotlin/com/yonsound/app/ui/player/VinylPlayerScreen.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/components/AppDialogsAndSheets.kt` (`AudioControlsSheetContent`)

### 8. Fitur Baru: **Sesi** (*Session* / *Listen Together*)
- **Nama & tombol:** 1 pintu **`Sesi`** (*EN:* **`Session`**) di slot ke-4 baris aksi Now Playing (`Suka`, `Lirik`, `Simpan`, **`Sesi`**) dengan **custom `DualStateIcon`** baru (`Line` + `Solid`) di `YonsoundIcons.kt` yang serasi dengan ikon YonSound yang ada.
- **Alur utama:**
  - Host tekan **`Mulai Sesi`** → langsung menghasilkan link **`https://yonsound.my.id/join/<KODE>`** (Android App Links via `assetlinks.json` + halaman fallback `/join/[code]` di `yonsound-web`) sehingga klik dari WhatsApp langsung membuka YonSound & otomatis terhubung.
  - **Gabung manual via kode disembunyikan** di balik toggle halus (*"Punya kode? Gabung manual"*) agar UI tetap bersih.
  - **Display Name khusus `Sesi` saja**, dapat diatur pengguna dan **disimpan secara lokal** di perangkat (`SharedPreferences`), tidak mengubah akun/profil lain.
- **Kapasitas:** Rekomendasi ideal **2–10 orang/sesi** (maks. **20 orang/sesi** di rules; total **100 koneksi bersamaan** di Firebase Realtime Database Spark Plan gratis).
- **Teknis:** Tidak mengirim audio — hanya sync metadata kecil (~1 KB) + Anonymous Auth + `onDisconnect()` (**Rp 0**, 0 permission Android berbahaya baru).
- **Rencana lengkap:** `PLAN_DENGER_LAGU_BARENG_YonSound.md` (di `Download/` dan `PLAN_DENGER_LAGU_BARENG.md` di repo).

### 9. Backup & Restore Lengkap Format 1 File `.yonsound`
- **Masalah:** Backup saat ini masih berupa `.json` lama yang hanya mencakup sebagian data pustaka (belum mencakup pengaturan, riwayat dengar/Rewind, statistik, dll.).
- **Target format baru:** **1 file tunggal berekstensi `.yonsound`** (mis. `yonsound-backup-YYYYMMDD.yonsound`, **tanpa ZIP** — payload tunggal terstruktur dengan metadata + checksum SHA-256).
- **Struktur isi 1 file `.yonsound`:**
  - `format`: `"yonsound-backup"`, `schemaVersion`, `appVersion`, `exportedAtEpochMs`, dan `checksumSha256` untuk validasi integritas sebelum restore.
  - `library` — seluruh playlist (termasuk urutan & pin), lagu disukai, artis disukai, album tersimpan, dan folder pustaka.
  - `history` — riwayat putar / data Rewind (`ListeningHistoryStore`).
  - `preferences` — pengaturan tampilan & audio (tema, font, bahasa, AOD, EQ preset/band, kualitas streaming, autoplay, crossfade, display name **`Sesi`** lokal, dll.).
  - `queueSession` — snapshot antrean & state pemutaran terakhir (opsional).
  - *(**Jangan** ikutkan cookie/sesi login Google atau file MP3/FLAC lokal berukuran besar agar aman & ukuran tetap ringan.)*
- **Kompatibilitas mundur:**
  - Saat **Restore**, terima file **`.yonsound`** sekaligus tetap dukung file backup **`.json` lama**, supaya pengguna lama tetap bisa memulihkan backup sebelumnya tanpa gagal.
  - Validasi `format`, `checksumSha256`, dan batas ukuran file sebelum restore.
- **UI & Laporan:**
  - Tampilkan ringkasan sebelum/sesudah restore (jumlah playlist, lagu disukai, riwayat, folder, dan pengaturan yang dipulihkan).
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/home/YonsoundApp.kt` (`handleExportBackupToUri` / `handleRestoreBackupFromUri`)
  - `app/src/main/kotlin/com/yonsound/app/state/LibraryAndFoldersController.kt`
  - `app/src/main/kotlin/com/yonsound/app/state/PlayerViewModel.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/LocalMusicSettingsSection.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/EngineImportExportCoordinator.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/library/LocalLibraryJsonCodec.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/library/ListeningHistoryStore.kt`

### 10. Redesign Halaman Pengaturan (`SettingsScreen` & Kartu Pendukung)
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-19-28-47-293_com.yonsound.app.jpg`
- **Masalah yang terlihat:**
  - Terlalu banyak **border kotak berlapis** (*card di dalam card*, tombol ber-border, nested container) sehingga terasa ramai & ketinggalan jaman dibanding Beranda, Pustaka, Cari, dan Vinyl Player.
  - **`Tentang & Privasi`** ditaruh di paling atas — padahal pengguna membuka Pengaturan untuk tampilan, audio, musik lokal, dan backup.
  - **Paragraf penjelasan terlalu panjang inline** (mis. 4 baris di bawah *"Gabungkan Musik Lokal"*, 3 baris di bawah *"Statistik Anonim Harian"*).
  - **`Switch`** bawaan Material terasa terlalu besar/bongsor dibanding proporsi mini player & bottom dock.
  - Gaya tombol aksi tidak seragam (`Lapor bug`/`Usul fitur` outlined lebar vs `Tambah folder`/`Pindai ulang` filled-tonal).
- **Target redesign (modern, lega, selaras *Solid Pastel Blue Mist*):**
  - **Urutan kategori yang logis (dari sering dipakai → jarang):**
    1. **Akun & Sesi** — status login YT Music + **Display Name `Sesi`** lokal.
    2. **Tampilan** — Tema, Font, Bahasa, Mode AOD.
    3. **Audio & Pemutaran** — Kualitas streaming, EQ, Crossfade, Autoplay, indikator jalur stream berlabel **YonSound** (`YonSound VR/OS/TV/Kids`).
    4. **Musik Lokal** — baris toggle ringkas + daftar folder bersih tanpa kotak berlapis.
    5. **Data & Backup** — Export/Restore 1 file **`.yonsound`**, bersihkan cache.
    6. **Lanjutan (terlipat / sub-halaman)** — Proxy, sumber cadangan, diagnostik.
    7. **Privasi & Tentang YonSound** *(di paling bawah!)* — Statistik Anonim ringkas + kartu brand v1.x + aksi kompak (`Lapor bug`, `Usul fitur`, `Dukung YonSound`, salin `yondev.official@outlook.com`).
  - **Gaya visual:**
    - Permukaan *grouped inset* lembut tanpa border bertumpuk (andalkan kontras permukaan halus & divider tipis).
    - Baris ringkas (judul + subjudul 1 baris); penjelasan panjang dipindah ke ikon `(i)` / expandable.
    - Toggle switch lebih ramping & proporsional.
    - Padding atas header dirapikan agar tidak menyisakan ruang kosong berlebih.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/SettingsScreen.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/SettingsStorageAndAboutCards.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/LocalMusicSettingsSection.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/StreamingStatusUi.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/ProxySettingsUi.kt`

### 11. Perhalus Area Mini Player & Bottom Dock (Fade Scrim / Frosted Blur)
- **Referensi screenshot:** `/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-21-19-30-50-705_com.yonsound.app.png`
- **Masalah yang terlihat:**
  - `.liquidGlass(...)` pada `MiniPlayerBar` & `FloatingGlassNavigationBar` saat ini hanya berupa permukaan semi-transparan datar (belum ada efek blur/fade sungguhan di belakangnya).
  - Konten daftar & sampul album di belakang mini player terlihat terpotong tajam tepat di tepi atas mini player sehingga terasa kurang menyatu.
- **Target perbaikan:**
  - **Rekomendasi utama (ringan & mulus di semua versi Android 8–15):**
    1. Tambahkan **gradasi fade vertikal (*bottom scrim*)** lembut di belakang `YonsoundBottomDockBar` (transparan di atas → memudar ke warna background di bawah) agar kartu yang lewat di belakang dock tidak terpotong kasar.
    2. Sempurnakan opacity *fill*, highlight tepi atas halus, dan bayangan lembut pada `MiniPlayerBar`, `CompactUnifiedBottomDock`, dan `FloatingGlassNavigationBar`.
  - **Opsi tambahan (API 31+ / Android 12+):** efek *frosted backdrop blur* sungguhan (dengan fallback scrim halus di API 26–30) bila tidak membebani performa scroll.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/home/BottomDockCoordinator.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/components/BottomDock.kt`
  - `app/src/main/kotlin/com/yonsound/app/ui/theme/YonsoundGlassMotion.kt`

### 12. Universal Share Links `yonsound.my.id` (Playlist, Lagu, Album, Artis, & Sesi)
- **Tujuan:** Semua fitur *Share* di YonSound memakai domain resmi **`yonsound.my.id`** (bukan `music.youtube.com`), termasuk playlist hasil impor/link atau sinkronisasi YT Music, playlist lokal, album, lagu, artis, dan **`Sesi`**.
- **Skema URL pendek (Android App Links — 1 `assetlinks.json` yang sama dengan `Sesi`):**
  - Playlist: **`https://yonsound.my.id/p/<id>`**
    - Playlist dari YT Music (impor/sync, punya `remoteId`): cukup pakai `remoteId` (tidak perlu simpan data tambahan di server).
    - Playlist lokal buatan sendiri (tanpa `remoteId`): simpan snapshot ringan read-only (`title`, daftar `videoId`/judul/artis/durasi/thumbnail — **tanpa data pribadi & tanpa file audio**) ke Firestore `yonsound_shared_playlists/{shortId}` (~5 KB → ~200.000 playlist gratis di Spark Plan!). *(Lagu lokal FLAC/MP3 tanpa `videoId` dilewati dengan pemberitahuan ramah.)*
  - Lagu / Musik: **`https://yonsound.my.id/t/<videoId>`**
  - Album: **`https://yonsound.my.id/a/<albumId>`**
  - Artis: **`https://yonsound.my.id/ar/<artistId>`**
  - Sesi: **`https://yonsound.my.id/join/<code>`**
- **Perilaku saat link diklik (mis. dari WhatsApp):**
  - **Jika YonSound terpasang:** Android App Links (`<intent-filter android:autoVerify="true">`) langsung membuka aplikasi ke **halaman preview** (playlist/album/lagu/artis) dengan tombol **Putar** & **Simpan ke Koleksi**!
  - **Jika belum terpasang:** `yonsound.my.id` menampilkan **halaman preview web** (lengkap dengan Open Graph card agar pratinjau di WA cakep!) + tombol **Buka di YonSound** dan **Unduh APK** langsung dari `/api/download/android`.
- **Saat ini yang masih pakai URL YouTube Music (akan diganti):**
  - `app/src/main/kotlin/com/yonsound/app/ui/detail/AlbumDetailScreen.kt` (baris `194–196`)
  - `app/src/main/kotlin/com/yonsound/app/ui/detail/ArtistDetailScreen.kt` (baris `180`)
  - `app/src/main/kotlin/com/yonsound/app/ui/home/AppRouteContentHost.kt` (baris `830`)
  - Plus tambah aksi *Share* di menu lagu / Now Playing bila belum ada.
- **File terkait (Android + Web):**
  - Android: `app/src/main/AndroidManifest.xml`, `MainActivity.kt` (deep link router), `AlbumDetailScreen.kt`, `ArtistDetailScreen.kt`, `AppRouteContentHost.kt`, `PlaylistDetailScreen.kt`, `TrackInfoAndArtistSheet.kt`
  - Web (`projects/yonsound-web`): `public/.well-known/assetlinks.json`, `src/app/p/[id]/page.tsx`, `src/app/t/[id]/page.tsx`, `src/app/a/[id]/page.tsx`, `src/app/ar/[id]/page.tsx`, `src/app/join/[code]/page.tsx`, `src/app/api/share/playlist/route.ts`

### 13. Fallback Durasi `track.durationMs` Sebelum Buffer Selesai
- **Masalah:** Saat lagu baru ditekan dan belum selesai resolve/buffer (terlihat di screenshot `10-41-55`), durasi sempat tampil `0:00 / 0:00`.
- **Target perbaikan:** Gunakan `track.durationMs` dari katalog sebagai fallback tampilan durasi & seek bar sampai durasi asli dari Media3 tersedia.

### 14. Tombol *"Refresh / Ganti Jalur Stream"* di `Info Lagu`
- **Target fitur:** Di sebelah indikator jalur stream berlabel **YonSound** (`YonSound VR/OS/TV/Kids`) di `TrackInfoSheet` (yang diakses dari Kontrol Audio), tambahkan 1 tombol aksi cepat untuk menginvalidasi stream saat ini dan otomatis me-resolve ulang lewat jalur lain bila buffering lambat/tersendat.

### 15. Auto-Fallback `HTTP 403` / `410` Saat Seek / Tengah Lagu
- **Masalah:** Beberapa client stream bisa lolos di awal pemutaran (`open()`), namun terkena `HTTP 403` di pertengahan atau ujung file saat seek/buffering lanjutan.
- **Target perbaikan:** Saat Media3 menerima `403`/`410` di tengah lagu, otomatis invalidasi client bermasalah, re-resolve lewat jalur lain, lalu lanjutkan pemutaran di posisi detik (`positionMs`) yang sama tanpa memutus lagu.

### 16. Proteksi Anti-Spam & Auto-Expire (`Sesi` + Share Playlist Lokal)
- **Endpoint `/api/share/playlist`:** tambahkan rate limit, batas ukuran payload, dan batas maksimal lagu (mis. `200` lagu per playlist share) agar kuota gratis Firebase Spark tetap aman dari spam bot.
- **Auto-expire `Sesi`:** tutup/bersihkan otomatis sesi yang tidak memiliki aktivitas Host selama e.g. **6 jam**.

### 17. Rapikan Branch Git, Env Var Vercel, & CI API 29
- **Git:** Gabungkan (merge) semua branch aktif (`fix/v1.0.2`, dll.) menjadi **1 branch `main` saja**, lalu rilis **`v1.1.0`** dari `main`.
- **Vercel (`yonsound-web`):** Hapus env var Supabase lama yang sudah tidak terpakai (`SUPABASE_URL`, `NEXT_PUBLIC_SUPABASE_URL`, `NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY`, `YONSOUND_DB_INGEST_SECRET`) setelah migrasi Firebase dinyatakan stabil.
- **CI (`.github/workflows/android.yml`):** Perbaiki hang `adb shell am start -W` pada emulator API 29 (ganti dengan `am start -n ...` + `sleep` atau bungkus `timeout`) agar seluruh job CI hijau penuh tanpa timeout 28 menit.

---

## Catatan Tambahan (Opsional)
- Saat rilis `v1.1.0`, sinkronkan `app/build.gradle.kts` (`versionName = "1.1.0"`, `versionCode = 33`) dan `release/minimum-supported-version-code.txt` sesuai kebijakan SemVer Poin 4.
