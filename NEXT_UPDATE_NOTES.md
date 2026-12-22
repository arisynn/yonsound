# Next Update Notes — YonSound

## Status Update `v1.1.1` (`versionCode = 34`) — Terimplementasi

Catatan temuan bug & perbaikan UX dari pengujian langsung **`v1.1.0`** (`369d171`) pada perangkat **Xiaomi 24117RK2CG (Android SDK 36)** tanggal **22 Desember 2026** — seluruh poin A–D (plus tombol *Cek pembaruan*, bagikan Sesi lewat system chooser, ringkas teks UI, dan popup verifikasi tanpa auto-WebView) sudah diterapkan di `v1.1.1`.

---

### A. Bug `Sesi` (Denger Bareng): Klik Link Join Muter Terus & Tidak Pernah Bergabung
- **Gejala:** Saat membuka tautan `https://yonsound.my.id/join/<KODE>`, bottom sheet `Sesi` terbuka tetapi indikator loading muter terus dan tidak pernah masuk ke sesi.
- **Akar masalah (terkonfirmasi di kode):**
  - Di [YonsoundApp.kt](app/src/main/kotlin/com/yonsound/app/ui/home/YonsoundApp.kt#L241-L250), `LaunchedEffect(pendingDeepLink)` langsung memanggil `onConsumeDeepLink()` di baris pertama, yang mengubah `pendingDeepLink` menjadi `null`.
  - Perubahan key dari `JoinSession(code)` menjadi `null` membuat **Compose langsung membatalkan (`CancellationException`) coroutine `LaunchedEffect`** tepat saat `sesiClient.joinSession(...)` sedang berjalan (setelah `isBusy = true` diset).
  - Akibatnya `response.fold(...)` di [SesiClient.kt](app/src/main/kotlin/com/yonsound/app/session/SesiClient.kt#L270-L328) tidak pernah selesai, sehingga `isBusy` **terkunci `true` selamanya** dan sheet terus berputar.
  - Verifikasi backend live (`POST https://yonsound.my.id/api/session` dan SSE RTDB `sessions/<CODE>.json`) **normal / tidak bermasalah** — bug murni di sisi klien Android.
- **Rencana perbaikan:**
  - Jalankan aksi deep-link `joinSession` di `CoroutineScope` yang tidak terikat pada key `pendingDeepLink` (mis. `fileIoScope.launch`), atau panggil `onConsumeDeepLink()` setelah request selesai.
  - Di `SesiClient.createSession` & `SesiClient.joinSession`: rethrow `CancellationException` secara benar dan pastikan `finally` selalu mengembalikan `isBusy = false` bila sesi tidak aktif (serta cegah `runCatching` menelan `CancellationException` di `postJson`).
  - Di [SesiSheet.kt](app/src/main/kotlin/com/yonsound/app/session/SesiSheet.kt): saat `state.isBusy && !state.isActive` (khususnya proses join dari link), tampilkan state loading yang jelas (mis. *"Menghubungkan ke sesi..."*), jangan hanya spinner di dalam tombol *"Mulai Sesi"*.

### B. Bug `Sesi` (Denger Bareng): Tidak Sinkron Antar Host & Pendengar
- **Gejala:** Saat host dan pendengar berada di sesi yang sama, lagu / posisi detik / status play-pause menjadi tidak sinkron.
- **Catatan terkait pertanyaan *"apa karena join dan create sesi di lagu yang berbeda?"*:**
  - **Tidak harus** di lagu yang sama (protokol server memang dirancang agar pendengar otomatis pindah ke lagu host). Namun ada beberapa bug di klien yang menyebabkan tidak sinkron justru **saat mulai join** maupun saat lagu berganti:
- **Akar masalah (terkonfirmasi di kode):**
  1. **Join ke sesi yang sudah aktif tidak memutar lagu host:** Di [SesiClient.kt](app/src/main/kotlin/com/yonsound/app/session/SesiClient.kt#L410-L419), `activateSession()` langsung mengisi `lastDispatchedPlaybackSignature = parsed.state.playback?.dispatchSignature()` **tanpa pernah memanggil `onRemotePlaybackChanged`**. Akibatnya pendengar tetap di lagunya sendiri sampai host melakukan play/pause/skip/seek berikutnya.
  2. **Pindah lagu selalu mulai dari `0:00`:** Di [YonsoundApp.kt](app/src/main/kotlin/com/yonsound/app/ui/home/YonsoundApp.kt#L215-L224), saat `currentTrack?.id != snap.trackId`, pendengar hanya memanggil `viewModel.play(track, ...)` tanpa melakukan seek ke `targetPositionMs()` setelah lagu siap (`READY`) dan tanpa menerapkan status `snap.isPlaying` (jika host sedang pause, pendengar tetap auto-play).
  3. **Seek dari luar Now Playing / Lyrics tidak pernah dikirim host:** `publishPlayback` saat ini hanya dipanggil dari `LaunchedEffect` (yang hanya mengamati `currentTrack?.id` dan `status`, bukan `positionMs`) serta dari slider `VinylNowPlayingScreen` dan `LyricsScreen`. Seek dari notifikasi media, widget, headset, atau MiniPlayer tidak terkirim ke server, dan belum ada sinkronisasi periodik ringan untuk koreksi drift.
  4. **Toggle play/pause rawan terbalik:** Di [YonsoundApp.kt](app/src/main/kotlin/com/yonsound/app/ui/home/YonsoundApp.kt#L225-L229), pendengar memakai `viewModel.togglePlayPause()` (dan menganggap `BUFFERING` sebagai `playing`). Saat state lokal telat 1 frame, status play/pause justru bisa kebalik. Seharusnya pakai perintah eksplisit (`play()` / `pause()`).
  5. **Callback SSE dipanggil di thread `Dispatchers.IO`:** `onRemotePlaybackChanged` dipanggil langsung dari thread IO listener SSE ([SesiClient.kt](app/src/main/kotlin/com/yonsound/app/session/SesiClient.kt#L603-L609)) alih-alih di-dispatch ke `Dispatchers.Main`.
- **Rencana perbaikan:**
  - Di `activateSession()` untuk non-host: bila `playback != null`, langsung dispatch `onRemotePlaybackChanged(playback)` (atau reset `lastDispatchedPlaybackSignature = null` agar event `put` awal SSE ikut memicu sinkronisasi).
  - Simpan `pendingRemoteSyncTarget` (trackId, `isPlaying`, `targetPositionMs` dinamis): begitu player pendengar selesai resolve/buffer (`READY`) pada `trackId` tersebut, langsung seek ke posisi target server dan terapkan status `play`/`pause` eksplisit.
  - Gunakan perintah eksplisit `viewModel.resume()` / `viewModel.pause()` (bukan `togglePlayPause()`) untuk sinkronisasi remote.
  - Pada sisi host: kirim snapshot playback juga saat terjadi seek dari sumber mana pun (hubungkan ke `EngineEvent`/callback Media3) + tambah resync periodik ringan (mis. tiap 10–15 detik saat sedang `PLAYING`).
  - Dispatch `onRemotePlaybackChanged` dan `onSessionClosed` di `Main` thread.
  - Pastikan host tidak mengirim snapshot `positionMs` basi ketika transisi `PLAYING` ↔ `BUFFERING` ↔ `READY`.

### C. Evaluasi UX: Pindahkan Menu `Sesi` Keluar dari Baris Aksi Now Playing
- **Masukan pengguna:** Menempatkan tombol `Sesi` hanya di dalam halaman **Now Playing** (`VinylPlayerActionPills`) terasa kurang pas — pengguna bisa ingin **membuat/gabung sesi sebelum memutar lagu** atau saat berada di layar utama.
- **Catatan kondisi saat ini:**
  - Tombol `Sesi` saat ini hanya ada di slot ke-4 `VinylPlayerActionPills` ([VinylPlayerHeaderAndControls.kt](app/src/main/kotlin/com/yonsound/app/ui/player/VinylPlayerHeaderAndControls.kt#L392-L413)). Jika belum ada lagu diputar (atau player sedang tertutup), menu `Sesi` sama sekali tidak terlihat/tidak bisa diakses.
- **Rencana penempatan ulang (pilih opsi final saat implementasi):**
  - **Rekomendasi:** Pindahkan pintu utama **`Sesi`** ke **header Beranda (`HomeScreen`)** di sebelah ikon Pengaturan (dan/atau chip/bar status sesi aktif yang terlihat di atas dok saat sesi sedang berlangsung), serta sediakan shortcut di **Pengaturan → Akun & Sesi**.
  - Bila sesi sedang aktif, tampilkan badge indikator kecil (`N terhubung`) agar status dengar bareng tetap terlihat tanpa harus membuka Now Playing.
  - Di Now Playing, slot ke-4 bisa dikembalikan ke tombol yang kontekstual terhadap lagu (`Info` atau `Bagikan`) — konfirmasi final sebelum eksekusi.

### D. Bug Playback `Sunsetz` — Cigarettes After Sex (`eVRbaYq5Aw4`) & Muncul Prompt Verifikasi Saat Denger Bareng
- **Laporan diagnostic pengguna:**
  ```text
  Waktu       : 2026-12-22 10:34:56 GMT+07:00
  Versi App   : 1.1.0
  Perangkat   : Xiaomi 24117RK2CG (Android SDK 36)
  Judul Lagu  : Sunsetz
  Artis       : Cigarettes After Sex
  Track ID    : eVRbaYq5Aw4
  Alasan      : Lagu ini tidak tersedia dari sumber streaming saat ini.
  Jalur Dicoba: YonSound Kids, YonSound Kids iOS, YonSound TV, YonSound Embed
  ```
- **Temuan uji langsung InnerTube pada `eVRbaYq5Aw4` (22 Des 2026):**
  | Klien | Kondisi | Hasil |
  |---|---|---|
  | `VISIONOS` (`1.02`) | **Tanpa** `visitorData` | `LOGIN_REQUIRED` (*"bukan bot"*) |
  | `VISIONOS` (`1.02`) | **Dengan** `visitorData` segar | **`OK` — 5 format audio** (uji HTTP `Range` sempat dapat `206` sampai EOF, tetapi di percobaan lain sempat `403` di offset `1.5MB`/EOF; `&range=` konsisten `200` sampai EOF) |
  | `ANDROID_VR` (`1.60.19`) | Dengan/tanpa `visitorData` | `LOGIN_REQUIRED` (*"bukan bot"*) |
  | `ANDROID_KIDS` (`9.34.2`) | Semua | `ERROR` (*"Video ini tidak tersedia"* — lagu non-Kids) |
  | `IOS_KIDS` (`9.34.2`) | Semua | `ERROR` (*"Video ini tidak tersedia"* — lagu non-Kids) |
  | `TV_ANON` (`TVHTML5`) | Tanpa cookie | `LOGIN_REQUIRED` (*"bukan bot"*) |
  | `IOS` (`21.26.4`) | Tanpa PO token | `OK` tetapi **0 format audio** |
  | `WEB_EMBEDDED` | Semua | `ERROR` (*"Video ini tidak tersedia"*) |
  | `MWEB` | Semua | `UNPLAYABLE` (*"Halaman perlu dimuat ulang."*) |
  | `ANDROID` (`20.10.38`, uji tambahan) | Tanpa PO token | `OK` (6 audio), tetapi **HTTP 403 di `1.5MB` & EOF** (jangan dipakai mentah) |
- **Akar masalah kenapa `Jalur Dicoba` hanya menampilkan Kids/TV/Embed & kenapa muncul "minta verifikasi" saat Denger Bareng:**
  1. **`ClientCircuitBreaker` tidak di-reset saat `visitorData` dirotasi:** Di [YonsoundStreamCoordinator.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/streaming/YonsoundStreamCoordinator.kt#L250-L266), saat `identities.escalate(route)` berhasil mengganti `visitorData` baru (setelah `StreamSignInRequiredException`), kode **tidak memanggil `resolver.resetCircuitBreaker()`**. Akibatnya `VISIONOS` (satu-satunya jalur yang berhasil dengan `visitorData` segar) tetap terkunci `OPEN` dan dilewati!
  2. **Circuit breaker terlalu mudah mengunci `VISIONOS` / `IOS`:** `shouldTripCircuit()` di [YonsoundStreamResolver.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/streaming/YonsoundStreamResolver.kt#L275-L280) menganggap `StreamSignInRequiredException` (yang bisa dipicu `visitorData` basi atau per-lagu) sebagai kerusakan klien, dan `parsePlayerResponse()` yang mengembalikan `null` (`IOS` `OK` tanpa format audio) juga ikut membuka circuit breaker.
  3. **Budget waktu terlalu sempit:** `INTERACTIVE_BUDGET_MS = 9_000L` ([YonsoundStreamCoordinator.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/streaming/YonsoundStreamCoordinator.kt#L330)) dan `INTERACTIVE_RESOLVE_TIMEOUT_MS = 10_000L` ([YonsoundDataSource.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/playback/YonsoundDataSource.kt#L283)) rawan habis sebelum seluruh jalur + retry `visitorData` baru selesai.
  4. **Auto-buka WebView tanpa izin pengguna & catatan urutan eskalasi (`visitorId` → `Proxy` → `Login`):**
     - Urutan di kode saat ini ([IdentityRotator.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/network/IdentityRotator.kt#L167-L183)) sudah **`visitorId` → `Proxy` (jika dikonfigurasi) → `Login`** — ini **sebaiknya dipertahankan** demi privasi akun pengguna (akun Google tidak disentuh selama jalur anonim/proxy masih bisa jalan). Untuk pengguna tanpa proxy, tahap proxy otomatis dilewati sehingga efektif `visitorId` → `Login`.
     - Masalah sebenarnya:
       - `visitorId` yang gagal tidak mereset `ClientCircuitBreaker`, sehingga tahap 1 gagal terlalu cepat.
       - [YonsoundAccount.kt](yonsound-engine/src/main/kotlin/com/yonsound/engine/session/YonsoundAccount.kt#L226-L229) (`onVerificationRequired`) langsung memanggil `openYtMusicLogin()` **otomatis tanpa popup** (dan [baris 209–214](yonsound-engine/src/main/kotlin/com/yonsound/engine/session/YonsoundAccount.kt#L209-L214) `onSessionExpired` juga auto-buka WebView). Ini penyebab pengguna bingung tiba-tiba diarahkan ke halaman YouTube saat mau putar lagu.
  5. **Inkonsistensi label `IOS_KIDS`:** Di [PlaybackDiagnosticDialog.kt](app/src/main/kotlin/com/yonsound/app/ui/components/PlaybackDiagnosticDialog.kt#L62) tertulis `"YonSound Kids Plus"`, sedangkan di `YonsoundStreamLabels` tertulis `"YonSound Kids iOS"`.
- **Rencana perbaikan:**
  - **Perbaiki rolling `visitorId` + reset circuit breaker:**
    - Panggil `resolver.resetCircuitBreaker()` setiap kali `identities.escalate(route)` berhasil merotasi `visitorData` / pindah proxy, supaya `VISIONOS` langsung dicoba ulang dengan `visitorData` segar.
    - Bila `VISIONOS` gagal `LOGIN_REQUIRED` saat memakai `visitorData` lama, izinkan rotasi ulang (jangan ditahan penuh 1 jam oleh `STAGE_RESET_MS`). Pastikan juga `FAILURE_BACKOFF_MS` tidak memblokir pemulihan terlalu lama.
    - Jangan langsung trip circuit breaker `VISIONOS` dari satu kali `LOGIN_REQUIRED` sebelum rotasi `visitorData` dicoba, dan cek ulang apakah `IOS` tanpa audio perlu di-circuit-skip atau cukup ditandai per-lagu.
    - Tingkatkan `INTERACTIVE_BUDGET_MS` (mis. `14_000L`) dan `INTERACTIVE_RESOLVE_TIMEOUT_MS` (mis. `15_000L`) agar retry pasca-rotasi `visitorData` sempat selesai.
  - **Pertahankan urutan `visitorId` → `Proxy` → `Login` & hapus auto-redirect WebView:**
    - Pertahankan urutan di `IdentityRotator` (`visitorId` → `Proxy` bila diisi pengguna → fallback `Login`).
    - **Hapus pemanggilan otomatis `openYtMusicLogin()`** di `YonsoundAccount.onVerificationRequired()` dan `onSessionExpired()` (jangan langsung melempar user ke WebView YouTube!).
    - Ganti dengan **popup pemberitahuan *liquid glass*** yang menjelaskan dengan bahasa awam bahwa lagu ini sedang memerlukan verifikasi agar bisa diputar, lengkap dengan tombol **`Login sekarang`**, **`Atur Proxy`** (opsi lanjutan), dan **`Nanti`** (menutup popup tanpa mengganggu layar).
    - Saat sesi `Sesi` (Denger Bareng) aktif, jangan memutus layar pengguna dengan redirect paksa.
  - Pada `YonsoundDataSource`: pertimbangkan fallback query param `&range=` hanya jika `Range:` header terkena `403` mid-stream/EOF (setelah validasi kompatibilitas Media3 & pengujian lagu panjang).
  - Samakan label `IOS_KIDS` di `PlaybackDiagnosticDialog.kt` menjadi `"YonSound Kids iOS"` agar konsisten dengan `YonsoundStreamLabels`.

---

## Arsip: Notes Rilis Sebelumnya — YonSound v1.1.0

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
