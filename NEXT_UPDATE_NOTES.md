# Next Update Notes — YonSound

Master blueprint untuk rilis berikutnya (**`v1.2.0`**, uji coba lewat **`1.2.0-beta`** build GitHub Actions → pasang berdampingan `YonSound Beta` via `~/rish`) — menggabungkan hasil audit [Yonsound V1 1 3 Streaming Audit Plan.md](/storage/emulated/0/Download/Yonsound%20V1%201%203%20Streaming%20Audit%20Plan.md), verifikasi live dari jaringan Indonesia (22 Des 2026), serta prinsip **auto-reload penuh** dan **rotasi `visitorId` selektif & pintar**.

---

## Prioritas Utama (`v1.2.0` · Beta dulu via GitHub Actions)

### 0. Varian Beta Berdampingan (`com.yonsound.app.beta`)
- Tambah label khusus **`YonSound Beta`** (`src/beta/res/values/strings.xml`) agar mudah dibedakan dari aplikasi resmi di launcher.
- Tambah job/opsi build `assembleBeta` (upload artifact `Yonsound-v1.2.0-beta.apk`) di GitHub Actions agar bisa diunduh (~13 MB, 0 MB install Gradle di HP) dan dipasang langsung lewat `~/rish`.

### 1. Pembaruan Semua Jalur Streaming — Sistem 2 Peringkat (Anonim vs Login, Terverifikasi Live!)
Hasil verifikasi live terhadap `GtUVQei3nX4` (reguler), `eVRbaYq5Aw4` (*Sunsetz*), dan `XqZsoesa55w` (*Made for Kids*):
- **`VISIONOS` (`1.02`, `YonSound OS`)**: Pertahankan sebagai **#1 Anonim** (5 format audio langsung `139/140/249/250/251` termasuk Opus 160 kbps, tanpa cipher/PO-Token).
- **`IOS_PRODUCER` (`0.147.945`, `clientId = 92`) — BARU (Terverifikasi `HTTP 200` full-stream 2,55 MB!)**:
  - Berhasil 100% di **lagu reguler**, **Sunsetz**, DAN ***Made for Kids***!
  - Mengembalikan `itag=139` (48 kbps AAC) & `itag=140` (128 kbps AAC), **tanpa cipher (`usesCipher = false`)**, **tanpa `n`-param**, **tanpa PO-Token**!
  - Pasang sebagai **#2 Anonim** (dan prioritas #1 untuk *Made for Kids*).
- **`TV_SAMSUNG` (`TVHTML5` `5.20260707`, Samsung Tizen UA) — BARU (Menggantikan `TV_ANON` `7.x` yang SABR-only)**:
  - Terverifikasi live mengembalikan **4 format audio `signatureCipher`** (Opus + AAC) di lagu reguler, Sunsetz, dan Kids!
- **`TV_AUTH` (`TVHTML5` `5.20260707`, Cobalt UA / `tv_downgraded`) — DIPERBARUI**:
  - Pin versi ke `5.20260707` (terverifikasi mengembalikan 4 format audio `signatureCipher`, menggantikan `7.20260707.07.00` yang SABR-only).
  - Isolasi `X-Goog-Visitor-Id`: jangan kirim `visitorData` anonim saat `profile.requiresAuth == true && auth.visitorData == null`.
- **`WEB_REMIX_AUTH` (`WEB_REMIX`, `music.youtube.com` + `SAPISIDHASH` / `1P` / `3P`) — BARU (Cadangan Akun #2):**
  - Menambah pilihan jalur berbasis `SAPISID` yang cocok 1:1 dengan sesi login `music.youtube.com` pengguna (`Origin`/`Referer: https://music.youtube.com` + `YonsoundAuthSigner.computeAuthorization(...)` penuh `SAPISIDHASH` + `SAPISID1PHASH` + `SAPISID3PHASH`).
  - **Aturan keamanan akun mutlak:** selalu diletakkan di **paling belakang setelah seluruh jalur anonim** (`VISIONOS` → `IOS_PRODUCER` → `TV_SAMSUNG` → ... → `TV_AUTH` → `WEB_REMIX_AUTH`), **hanya lewat koneksi langsung (tidak pernah lewat proxy)**, dan hanya dipakai sebagai cadangan terakhir (atau dipilih manual di Popup Jalur) agar akun pengguna tetap aman.
- **`ANDROID_KIDS` & `IOS_KIDS` (`9.34.2`)**: Pertahankan sebagai cadangan khusus *Made for Kids* (dipindah ke belakang grup reguler agar tidak membuang 2 request gagal pada tiap lagu reguler).
- **`WEB_EMBEDDED` (`2.20260708.00.00`) & `MWEB` (`2.20260708.05.00`)**: Perbarui versi + tambahkan header `Origin` & `Referer` (`https://www.youtube.com/embed/$videoId` / `https://m.youtube.com/watch?v=$videoId`), simpan di posisi belakang.
- **`ANDROID_VR` & `IOS`**: Deprioritaskan/nonaktifkan dari jalur anonim default (karena butuh GVS PO-Token / SABR-only; siapkan untuk roadmap SABR `v1.2.0`).
- **Urutan baru optimal:** `VISIONOS` → `IOS_PRODUCER` → `TV_SAMSUNG` → `WEB_EMBEDDED` → `MWEB` → `ANDROID_KIDS` → `IOS_KIDS` → `TV_AUTH` → `WEB_REMIX_AUTH` (plus jalur lokal/offline/sekunder; seluruh klien anonim selalu diprioritaskan lebih dulu sebelum klien `SAPISID`).
- **Branded label UI (`formatYonsoundStreamLabel`):** petakan `IOS_PRODUCER` → `"YonSound Studio"`, `TV_SAMSUNG` → `"YonSound TV"`, `TV_AUTH` → `"YonSound TV (Akun)"`, `WEB_REMIX_AUTH` → `"YonSound Music (Akun)"`, `VISIONOS` → `"YonSound OS"`, agar tombol **Ganti jalur** terlihat jelas berpindah jalur hidup!
- **Perbaikan cipher & jalur sekunder:**
  - `YonsoundStreamResolver.kt`: jalankan transformasi `n`-param secara kondisional bila `n=` ditemukan di URL meskipun `usesCipher == false`.
  - `YonsoundCipher.kt`: jangan cache `LoadedPlayer` parsial (salah satu komponen gagal) selama 30 menit; pakai TTL singkat (2 menit) atau fallback per-komponen dari `lastKnownGood`.
  - `SecondaryInstanceStreamSource.kt`: pisah circuit breaker **per `baseUrl`**, cache tipe protokol (Piped/Invidious/Cobalt) per `baseUrl`, cek `allowsMimeType` pada respons Cobalt, dan dukung opsional `Authorization: Api-Key` untuk BYO self-hosted Cobalt.

### 2. Auto-Reload Penuh Setelah Aksi Pemulihan (Login / Simpan Proxy / Reset Jalur / Play dari Error)
- **Akar masalah (terkonfirmasi di perangkat):**
  - Setelah **Login** (`YonsoundAccount.saveYtMusicSession()`), `clearFailedClients()` sudah jalan, tetapi hanya memanggil `playback.resume()` (`seekTo` + `prepare`, bukan reload penuh `setMediaItems`) dan hanya saat `retryAfterLogin == true`. Akibatnya lagu yang baru gagal tetap macet sampai user ganti ke lagu lain lalu balik lagi.
  - Setelah **Simpan Proxy** (`updateProxySettings`) dan **Reset Jalur** (`resetStreamingRoutes`), pemutaran yang sedang gagal juga tidak otomatis di-reload.
- **Rencana perbaikan:**
  - Tambah helper reload penuh di `YonsoundPlayback.kt` (`invalidateTrackStream(trackId)` + `setMediaItems(items, idx, savedPos)` + `prepare()` + `play()`) dan pakai saat `resume()` mendeteksi `playerError != null || failedPositionMs != null`.
  - Panggil otomatis setelah **Login berhasil**, **Simpan Proxy**, dan **Reset Jalur** (bila player sedang error/terhenti karena gagal stream).

### 3. Popup Pemilih Jalur (🟢/🟡/🔴) + Segarkan Jalur Nyata & Rotasi `visitorId` Selektif-Pintar
- **Prinsip utama:** Pertahankan 1 `visitorId` stabil selama jalur masih sehat (jangan spam ganti `visitorId` yang justru mempercepat IP ditandai bot), sekaligus beri kendali penuh dan transparan kepada pengguna saat memilih jalur.
- **Popup Pemilih Jalur ("Ganti jalur" di Info Lagu):**
  - Ketuk **"Ganti jalur"** membuka **popup daftar jalur** bergaya *liquid glass* (bukan lagi tebak-tebakan 1-klik yang bikin bingung).
  - Setiap jalur menampilkan **indikator warna status** yang jelas:
    - **🟢 Hijau:** sehat & siap pakai (plus tanda **Aktif** untuk jalur yang sedang memutar lagu saat ini).
    - **🟡 Kuning:** dalam pemulihan / *cooldown* / perlu login / sedang dicek.
    - **🔴 Merah:** tidak tersedia / gagal / *circuit open* pada lagu atau jaringan ini.
  - **Pilih jalur langsung:** ketuk salah satu jalur di daftar untuk langsung memindahkan pemutaran lagu aktif ke jalur tersebut (mempertahankan posisi detik lagu & *soft-skip* tanpa mem-blacklist jalur sebelumnya selama 15 menit).
  - **Segarkan jalur (manual & otomatis):**
    - Tombol **Segarkan** di popup (dan di Pengaturan → Lanjutan) **benar-benar melakukan penyegaran nyata**: membersihkan *exclusion* & *circuit breaker*, lalu mengecek ulang ketersediaan jalur secara paralel/ringan sehingga warna 🟢/🟡/🔴 langsung ter-update sesuai kondisi live.
    - Popup juga mendukung **segarkan otomatis** saat dibuka jika data status jalur belum ada atau sudah lewat batas waktu segar (mis. > 2 menit).
- **Perbaikan Engine (`YonsoundStreamCoordinator` & `IdentityRotator`):**
  - **Pisah *Soft-Skip* / Manual Pick vs *Hard-Exclusion*:**
    - Pemilihan jalur manual (`selectStreamRoute(trackId, clientName)`) memprioritaskan jalur pilihan user tanpa memasukkan jalur lain ke blacklist 15 menit.
    - *Hard-exclusion* hanya untuk error fatal nyata (`403`/`410`, `UNPLAYABLE`, cipher rusak) dengan TTL diperpendek **15 menit → 3 menit** (`CLIENT_EXCLUSION_TTL_MS`), dan otomatis dibersihkan saat eskalasi identitas berhasil, saat tombol **Segarkan** ditekan, atau saat *exhaustion* (1× pemulihan darurat).
  - **Rotasi `visitorId` selektif & adaptif di `IdentityRotator`:**
    - Hanya rotate saat sinyal verifikasi/bot-check nyata (`LOGIN_REQUIRED`, `429`, atau `403` CDN) setelah jalur klien sehat lain gagal — jangan rotate pada `UNPLAYABLE`/regional atau timeout jaringan.
    - Ganti kunci kaku 60 menit tanpa proxy menjadi kuota selektif terkontrol (maks `3×` per jendela 15 menit dengan backoff adaptif singkat ~15–30 detik; reset saat ganti jaringan atau aksi manual Login/Proxy/Reset).
    - Jika sudah login tapi `TV_AUTH` tetap ditolak (`LOGIN_REQUIRED`/401/403), lakukan 1× *loop-back* terstruktur ke jalur anonim + `visitorId` bersih (tanpa auto-redirect WebView).

### 4. Penghematan Kuota Data Besar-Besaran (Target Hemat 40–65% — Setara Spotify / YT Music)
Berdasarkan audit pemakaian data (`v1.1.2` @ `3350600`), penyebab utama kuota boros adalah absennya disk cache audio, tie-breaker bitrate 256k + fallback video `itag 18`, buffer 60 detik, artwork `=w768-h768` di semua ukuran, dan fan-out request Home/Search/Queue:
- **A. Arsitektur 3-Folder Cache Terukur ("Sweet Spot" ~160–200 MB) + `YonsoundAudioCache` Singleton:**
  - Pisahkan ke 3 direktori terkelola di `cacheDir` (terpisah penuh dari `filesDir/downloads/` offline permanen):
    1. `cacheDir/audio_stream` (`SimpleCache` Media3): default **150 MB** (~35–40 lagu @ 128 kbps), pilihan di Pengaturan: `Mati` / `50 MB` / `150 MB` (default) / `300 MB` — otomatis turun ke `50 MB` bila `usableSpace < 1 GB` dan bypass bila `< 250 MB`.
    2. `cacheDir/coil_art` (`DiskCache` Coil via custom `ImageLoaderFactory`): cap **35 MB** (~800–1.200 cover ukuran `w180–w300`).
    3. `cacheDir/http_api` (`okhttp3.Cache` pada `YonsoundHttp.defaultClient()`): cap **10 MB** untuk metadata katalog, chart, lirik, dan update check.
  - **Kunci Cache Aman & Anti-Korup Container:**
    - Pasang `CacheDataSource` **hanya** membungkus `streamingSource` (setelah bypass lokal/offline di `HybridLocalBypassDataSource`), dengan `customCacheKey = "${trackId}:${quality.name}"` sehingga repeat, putar ulang, dan seek mundur = **0 KB kuota & 0 request InnerTube**.
    - Panggil `YonsoundAudioCache.evictTrack(trackId)` saat user mengganti jalur manual (`selectStreamRoute` / `refreshCurrentStream`) atau saat `ParserException` agar tidak pernah terjadi tabrakan container `audio/mp4` vs `audio/webm`.
  - **Eviction Pintar (LRU + Sweep TTL 10 Hari + Back Buffer 30 dtk):**
    - `LeastRecentlyUsedCacheEvictor` adaptif + sweep latar belakang saat startup untuk menghapus entri audio yang tidak tersentuh `> 10 hari` (tidak memblokir thread playback).
    - Tambah `setBackBuffer(30_000, false)` di `DefaultLoadControl`.
  - **Pembersihan Cache Aman di Pengaturan (Anti-Crash Media3):**
    - Tombol **Bersihkan cache** WAJIB memakai API resmi (`YonsoundAudioCache.clear()`, `imageLoader.diskCache?.clear()`, `okHttpClient.cache?.evictAll()`) — **jangan** `cacheDir.deleteRecursively()` mentah saat `SimpleCache` masih terbuka (mencegah korup `cached_content_index.exi`), dan pertahankan `cacheDir/player-cipher/` (< 50 KB) agar tidak mengunduh ulang `base.js` 2,5 MB.
    - Tampilkan ringkasan 1 baris di Pengaturan: `Audio X MB · Sampul Y MB · Lainnya Z MB` + pemilih batas `Mati / 50 MB / 150 MB / 300 MB`.
- **B. Perbaikan Seleksi Bitrate & Blokir Video+Audio Fallback (`itag 18`):**
  - Di `YonsoundStreamResolver.kt:548-550`, ubah tie-breaker dari `.thenByDescending { it.bitrateKbps }` menjadi `.thenBy { it.bitrateKbps }` (pilih 128 kbps daripada 256 kbps saat jarak sama).
  - Blokir `progressiveFallback()` (MP4 360p video+audio ~12–24 MB/lagu!) pada jaringan seluler / metered (atau izinkan hanya bila `mimeType` benar-benar `audio/`).
- **C. Buffer Depan Adaptif (`maxBufferMs` 60 dtk → 20–25 dtk):**
  - Di `YonsoundMediaService.kt:67-75`, turunkan `maxBufferMs` dari `60_000` ke `25_000` ms (`minBufferMs = 10_000`, `bufferForPlaybackMs = 600`, `bufferForPlaybackAfterRebufferMs = 1_500`) untuk memangkas pemborosan buffer saat user sering skip lagu di 5–10 detik pertama.
- **D. Ukuran URL Artwork Adaptif + Disk Cache Widget:**
  - Tambah helper `withArtworkSize(px)` di `YonsoundArtwork.kt` (tidak lagi memaksa semua thumbnail ke `=w768-h768`):
    - `=w180-h180` untuk list lagu, antrean, mini-player, dan widget.
    - `=w300-h300` untuk kartu Home / Discover / Album grid.
    - `=w544-h544` khusus untuk layar penuh Now Playing / vinyl.
  - Tambah disk cache ringan di `YonsoundWidgetProvider.kt` (mis. `cacheDir/widget_art/` LRU max ~15 file) agar tidak mengunduh ulang artwork tiap >6 lagu atau restart proses.
  - Pastikan "Bersihkan cache" di Pengaturan tetap melaporkan & membersihkan ukuran cache audio/gambar secara akurat.
- **E. Lazy-Load Explore/Chart & Pangkas Fan-Out Search + Queue:**
  - Di `PlayerViewModel.kt`, tunda `refreshDiscoverFeed()` + `selectChart()` sampai pengguna membuka tab Cari/Explore (tidak ditembak otomatis saat cold-start Beranda).
  - Di `EngineCatalogCoordinator.kt`, deduplikasi panggilan ganda `FEmusic_explore` / `FEmusic_charts`.
  - Di `SearchController.kt`, naikkan debounce ke ~500 ms dan hentikan fan-out 5 request paralel — muat tab aktif dulu (dengan cache query singkat di RAM).
  - Di `DefaultQueueRecommendationEngine.kt`, jalankan `ListenBrainzProvider` & seed sekunder secara **lazy** (hanya jika provider primer mengembalikan `< desiredCount`).
- **F. OkHttp Disk Cache (10 MB) + Interval Resync Sesi 30 Detik:**
  - Pasang `okhttp3.Cache` (10 MB) pada `YonsoundHttp.defaultClient()` saat inisialisasi `cacheDir`.
  - Naikkan interval resync berkala host Sesi dari `12_000L` → `30_000L` ms di `YonsoundApp.kt`.
- **File terkait:**
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/playback/YonsoundMediaService.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/streaming/YonsoundStreamResolver.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/core/YonsoundArtwork.kt` & `YonsoundHttp.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/EngineCatalogCoordinator.kt`
  - `yonsound-queue/src/main/kotlin/com/yonsound/queue/DefaultQueueRecommendationEngine.kt`
  - `app/src/main/kotlin/com/yonsound/app/state/PlayerViewModel.kt` & `SearchController.kt`
  - `app/src/main/kotlin/com/yonsound/app/YonsoundWidgetProvider.kt` & `YonsoundApp.kt`

### 5. Rebranding Penuh Inti Kode → 100% YonSound (Hapus Penamaan Legacy Pihak Ketiga)
- **Hasil scan repo saat ini:** `NewPipe` sudah `0` di seluruh kode produksi; tersisa **~161 kemunculan** penamaan internal lama (`InnerTube*`, `Metrolist*`, `Navidrome*`, `Feishin`, `Troi*`, `Overtone`) di ~26 file `yonsound-engine/` & `yonsound-queue/`.
- **Rencana pembersihan total (tetap menjaga protokol HTTP `/youtubei/v1/...` & JSON `clientName` agar API tetap jalan 100%):**
  - `InnerTubeBrowseParsers.kt` → `YonsoundBrowseParsers.kt`
  - `InnerTubeJsonHelpers.kt` → `YonsoundJsonHelpers.kt`
  - `innerTubeClient` / `postInnerTube(...)` → `catalogClient` / `postCatalogRequest(...)` (di `YonsoundCatalogClient`, `YonsoundSmartFeed`, `YonsoundNextFeed`, `YonsoundEngineImpl`, `EngineCatalogCoordinator`, `YonsoundLibrary`, `YonsoundAccount`, `YonsoundSession`).
  - `MetrolistAutomixProvider.kt` & `MetrolistNextGateway` → `YonsoundAutomixProvider.kt` & `YonsoundNextGateway` (`PROVIDER_ID = "yonsound_automix"`).
  - `NavidromeTasteReranker.kt` → `YonsoundTasteReranker.kt`.
  - `TroiRecommendationPipeline.kt` → `YonsoundRecommendationPipeline.kt`, dan `TroiContext` / `runTroiPipeline` → `YonsoundMixContext` / `runMixPipeline`.
  - Bersihkan seluruh komentar KDoc/teks internal & unit test agar murni beridentitas **YonSound** dari UI hingga inti engine.

### 6. Deteksi Perangkat Asli Saat Login Google (Hapus Hardcode `Pixel 8`)
- **Akar masalah:** Di `app/src/main/kotlin/com/yonsound/app/ui/settings/YonsoundAccountDialog.kt:153-154`, WebView login meng-hardcode User-Agent `"Linux; Android 14; Pixel 8"`, sehingga notifikasi keamanan Google / daftar perangkat menampilkan **"Pixel 8"** dan berisiko membuat pengguna curiga.
- **Rencana perbaikan:**
  - Ambil User-Agent asli perangkat dari `settings.userAgentString` (yang sudah memuat versi Android, model HP asli via `Build.MODEL`, dan versi Chrome WebView terpasang), lalu cukup hapus penanda `; wv` dan `Version/x.x ` agar tetap lolos kebijakan Google Sign-In tanpa *disallowed_useragent*.
  - Terapkan helper yang sama di seluruh WebView login/refresh (`YonsoundAccountDialog.kt`, `YonsoundLoginActivity.kt`, `YonsoundWebRefresher.kt`) dan bersihkan sisa string `Pixel 8` di `YonsoundClientVersions.kt`.
- **File terkait:**
  - `app/src/main/kotlin/com/yonsound/app/ui/settings/YonsoundAccountDialog.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/session/YonsoundLoginActivity.kt` & `YonsoundWebRefresher.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/network/YonsoundClientVersions.kt`

---

## Roadmap & Yang Ditangguhkan Sementara

### 7. Roadmap `v1.3.0` — SABR Audio-Only & Evaluasi PO-Token (Tetap MPL-2.0, Terisolasi)
- Port bersih SABR audio-only ke Kotlin/Media3 dari spek `LuanRT/googlevideo` (`MIT`, **bukan** salinan GPL-3.0) di belakang feature flag (`enableSabrFallback = false` default).
- Evaluasi `PoTokenProvider` opsional berbasis spek `LuanRT/BgUtils` (`MIT`) dengan memperhatikan keamanan Google Play Protect.

### 8. Redesign & Hardening `yonsound-web` (`projects/yonsound-web/`)
- Dikerjakan terpisah saat redesign website resmi `yonsound.my.id`, sekaligus hardening halaman web/session API (`WEB-01`–`WEB-04`).

### 9. Perbaikan & Redesign Modul Desktop (`desktop/`)
- Dikerjakan saat pengembangan Desktop (Compose Multiplatform) dilanjutkan (`DSK-01`–`DSK-09`).

### 10. Optimasi Lanjutan Engine & CI (P2/P3)
- Deduplikasi `FEmusic_home` di `SmartMixCurator.kt`, optimasi regex `YonsoundScriptParser`, propagasi sisa `deadlineMs` ke `callTimeout` + `Call.cancel()`, pin GitHub Actions ke commit SHA penuh (`CI-01`), dan migrasi `SesiClient` ke `PlayerViewModel` (`APP-07`).
