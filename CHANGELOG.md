# Catatan rilis YonSound

## [1.2.0](https://github.com/arisynn/yonsound/releases/tag/v1.2.0) · Android

Rilis resmi **YonSound v1.2.0** (`versionCode 40`) — pembaruan antarmuka & mesin pemutar terbesar sejak `v1.1.0`, menghadirkan **Bottom Dock Morphing** dengan animasi piringan vinyl kontinu, **dukungan penuh Android 17 (HyperOS 4)**, **lirik offline `.lrc` & tertanam (FLAC/MP3/M4A)**, **mode offline instan**, **desain ulang widget adaptif Terang/Gelap + Live Lyrics**, serta rangkaian pembaruan keamanan, rute streaming, dan cadangan `.yonsound` yang jauh lebih ringkas.

### Antarmuka, Navigasi & Animasi Baru

- **Morphing Bottom Dock & Vinyl Kontinu**: bilah navigasi bawah baru dengan 2 tab utama (**Beranda** | **Pustaka**) + tombol bulat **Cari** di kanan yang menyusut mulus ke mode ringkas 1 baris saat menggulir, lengkap dengan *gesture* tahan/geser untuk memilih 3 tab tanpa memutus animasi sampul & piringan vinyl YonSound yang berputar.
- **Tampilan Mode Terang *Calm Porcelain* & Scroll Tembus Dock**: gradasi adaptif sampul di Mini-Player kini mendukung Mode Terang pastel lembut dan Mode Gelap sinematik, dengan konten daftar lagu yang benar-benar mengalir halus di belakang dock mengambang tanpa garis potong.
- **Kartu Tambah ke Playlist Mengembang ke Atas**: saat menambah lagu ke playlist, header setiap layar tetap bersih dan normal; kartu kontrol melayang tepat di atas Mini-Player ringkas dan dapat diketuk untuk mengembang ke atas menampilkan daftar lagu yang sudah masuk lengkap dengan tombol hapus cepat.
- **Widget Layar Utama Baru (Adaptif Terang/Gelap & Ubah Ukuran Bebas)**:
  - **YonSound Vinyl**: mendukung ubah ukuran bebas ke 4 tampilan (`4×1` kapsul tipis, `2×2` kotak sampul, `4×2` vinyl editorial dengan tombol **Suka**, dan `4×3+` vinyl + lirik tersinkronisasi langsung).
  - **YonSound Live Lyrics**: widget khusus lirik tersinkronisasi real-time (mendukung lirik offline `.lrc`/tertanam maupun online).
  - Keduanya otomatis mengikuti tema Terang/Gelap perangkat & pengaturan YonSound, dilengkapi tombol ganti tema langsung di widget (`Auto → Terang → Gelap`) serta pratinjau Day/Night yang rapi.
- **Splash Screen 2,2× Lebih Cepat**: animasi pembuka kini selesai dalam ~1,6 detik dengan tempo audio pembuka yang selaras.
- **Dialog Dukungan Pengembang yang Sopan**: muncul secara tidak mengganggu hanya setelah pemakaian rutin, dapat ditutup kapan saja, dan langsung membuka halaman Dukungan di dalam aplikasi.

### Audio Lokal, Lirik Offline & Mode Offline

- **Deteksi Lirik Offline (`.lrc` & Lirik Tertanam)**: otomatis membaca berkas `.lrc` pendamping satu folder maupun tag lirik tertanam di `.flac` (`VORBIS_COMMENT`), `.mp3` (ID3v2 `USLT`/`SYLT`), dan `.m4a` (`©lyr`), termasuk pembersihan format *Enhanced LRC* (`<mm:ss.xxx>` & prefix `v1:`/`bg:`) agar lirik tampil bersih dan sinkron 100% offline.
- **Metadata FLAC & Sampul Lokal Persisten**: pembacaan metadata native FLAC (`STREAMINFO`, `VORBIS_COMMENT`, `PICTURE`) dengan penyimpanan sampul permanen di penyimpanan internal serta fallback *cover* folder, tampil tajam di Mini-Player, Layar Pemutar, notifikasi media, hingga Widget.
- **Deteksi Offline Instan & Pil Sementara**: kegagalan koneksi langsung terdeteksi (*fail-fast*) tanpa menunggu *timeout* panjang atau merusak skor rute streaming, dengan pil status offline yang tampil sebentar (~3 detik) lalu menghilang otomatis.

### Android 17, Streaming, Cadangan & Keamanan

- **Dukungan Android 17 & HyperOS 4**: permintaan izin notifikasi media (`POST_NOTIFICATIONS`) secara eksplisit, kanal notifikasi pemutaran senyap yang tampil di layar kunci, serta pintasan pengaturan cepat jika notifikasi dinonaktifkan.
- **Pemilih Jalur Streaming & SABR Anonim (Beta)**: sakelar opt-in **Jalur backup SABR (Beta)**, pembaruan pemilih rute reaktif (*Route Picker*), serta manajemen cache 3 kategori (`Audio`, `Sampul`, `Lainnya`) dengan batas cache audio terkonfigurasi (`Mati` / `50` / `150` / `300 MB`).
- **Cadangan `.yonsound` GZIP & Lisensi Open Source**: kompresi GZIP (hemat ~80–90%), buka langsung dari File Manager, dan halaman **Lisensi Open Source** lengkap di *Pengaturan → Tentang*.
- **Pengerasan Keamanan & Play Protect**: alur verifikasi *opt-in* aman, isolasi receiver broadcast widget (`exported="false"`), dan hardening WebView login.

## [1.2.0-beta2] · Android

Pembaruan pra-rilis **YonSound v1.2.0-beta2** (`versionCode 37`) yang memoles seluruh temuan audit `v1.2.0-beta`, memperkenalkan jalur cadangan **SABR Anonim (Beta)**, alur verifikasi *opt-in* aman Google Play Protect, kompresi cadangan `.yonsound` GZIP + buka langsung dari File Manager, serta halaman **Lisensi Open Source** lengkap di aplikasi.

### Fitur & Peningkatan Baru

- **Jalur Backup SABR Anonim (Beta)**: sakelar opt-in **Jalur backup SABR (Beta)** di *Status YonSound Stream → Sumber cadangan & diagnostik* (mati secara default) yang aktif otomatis hanya ketika seluruh jalur Direct URL utama buntu, tetap anonim dan terintegrasi dengan label **`YonSound SABR`**.
- **Alur Verifikasi Opt-In Aman Play Protect**: ketika seluruh jalur normal benar-benar terblokir, YonSound menampilkan dialog persetujuan di dalam aplikasi (atau notifikasi *Lanjutkan / Verifikasi* saat di latar belakang) sebelum membuka modal `WebView` berukuran normal yang terlihat & diperketat, dengan *overlay* loading yang otomatis menghilang setelah 3,5 detik jika butuh interaksi langsung.
- **Cadangan `.yonsound` Lebih Ringkas (GZIP) & Buka dari File Manager**: berkas cadangan `.yonsound` kini dikompresi GZIP (*lossless*, hemat ~80–90%) dan menghapus `thumbnailUrl` berulang di riwayat (tetap 100% kompatibel dengan cadangan lama), serta mendukung ketuk file `.yonsound` langsung dari pengelola berkas dengan dialog konfirmasi pratinjau sebelum pemulihan.
- **Halaman Lisensi Open Source di Pengaturan → Tentang**: menampilkan seluruh 9 komponen Android yang dibundel (termasuk **Mozilla Rhino 1.8.1** MPL-2.0 dan **YonSound Sans** OFL-1.1), tautan cepat repositori/lapor bug/usul fitur GitHub, serta catatan merek dagang resmi YonSound.

### Perbaikan Keamanan, Rute & Keandalan

- **Perbaikan Route Picker Reaktif (`ROUTE-UI-01`) & Pintasan Login (`UI-01`)**: mengetuk jalur di pemilih rute kini langsung memperbarui status aktif dan menyelaraskan ulang secara reaktif saat stream baru terbuka, menyatukan pemetaan label jalur (`YonSound SABR`, dll.), serta menambahkan pintasan **Masuk** langsung pada baris jalur yang membutuhkan akun.
- **Isolasi Broadcast Widget (`SEC-01`) & Bersihkan Cache RAM Widget (`CACHE-02`)**: memisahkan aksi internal widget ke receiver `YonsoundWidgetActionReceiver` (`exported="false"`) agar tidak dapat dipicu aplikasi luar, dan mengosongkan cache memori sampul widget saat tombol *Bersihkan Cache* ditekan.
- **Hardening WebView Login (`SEC-02`)**: menonaktifkan akses `file://`/`content://` dan multi-window, mengaktifkan Safe Browsing (Android 8+), serta menerapkan allowlist host HTTPS khusus Google/YouTube di `shouldOverrideUrlLoading`.
- **Pengerasan CI (`CI-1`)**: seluruh GitHub Actions dipin ke commit SHA terverifikasi dengan penamaan artefak APK beta dinamis dari `app/build.gradle.kts` serta opsi `run_device_tests` pada `workflow_dispatch`.

## [1.2.0-beta] · Android

Pembaruan pra-rilis **YonSound v1.2.0-beta** (`versionCode 36`) dengan pemilih jalur streaming langsung (*Route Picker*), pembaruan pembersihan cache 3-kategori (`Audio`, `Sampul`, `Lainnya`) dengan batas cache audio terkonfigurasi (`Mati` / `50` / `150` / `300 MB`), serta pembaruan mesin streaming dan diagnostik `yonsound-engine`.

## [1.1.2](https://github.com/arisynn/yonsound/releases/tag/v1.1.2) · Android

Pembaruan minor (opsional) **YonSound v1.1.2**. Sangat disarankan memperbarui untuk perbaikan tampilan tautan bagikan lagu, popup verifikasi bagi pengguna yang sudah masuk akun, serta peningkatan stabilitas streaming, mode offline, keamanan, dan performa di balik layar.

### Perbaikan Pemutaran, Tautan & Verifikasi

- **Tautan Bagikan Lagu (`/t/<id>`) Selalu Sinkron**: membuka tautan lagu `yonsound.my.id/t/<id>` kini langsung memuat judul, artis, dan sampul vinyl lengkap dari katalog atau metadata YouTube (tidak lagi tampil kosong dengan judul *"YonSound"*).
- **Popup Verifikasi Sadar Status Akun**: saat pengguna sudah masuk akun YouTube Music tetapi jaringan tetap meminta verifikasi, popup kini menampilkan pesan khusus yang akurat dengan tombol utama **Atur Proxy** dan opsi **Masuk Ulang** (tidak lagi menyarankan login seolah-olah masih anonim).
- **Stabilitas Jalur Streaming & Circuit Breaker**: memperbaiki potensi deadlock `HALF_OPEN` pada circuit breaker streaming, mencegah rotasi `visitorId` tertahan terus-menerus tanpa proxy, mengaktifkan fallback cipher *last-known-good*, serta membagikan satu `OkHttpClient` terpusat untuk hemat memori dan koneksi.
- **Perbaikan Mode Offline & Pemutaran**: fallback otomatis ke streaming jika berkas offline terhapus di disk, perbaikan pembatalan & duplikasi unduhan offline (dengan retry otomatis pada HTTP 403/410), mencegah *play count* terhitung ganda, memindahkan penulisan riwayat/pustaka ke latar belakang, membatasi *Sleep at End of Track* khusus untuk akhir lagu alami, serta memastikan tombol widget selalu menyiapkan pemutar dari kondisi *idle*.

### Perbaikan Keamanan, Sesi, Cadangan & Antrean

- **Keamanan & Validasi Lebih Ketat**: menghapus sisa kunci Supabase di halaman Dukung (sekarang mengambil daftar pendukung Firebase lewat `yonsound.my.id/api/supporters`), memperketat penanganan `intent:` pada WebView halaman Dukung, validasi HTTPS + batas ukuran & downsampling sampul widget, batas ukuran aman pembacaan file SAF (15 MB), serta pemulihan cadangan `.yonsound` yang kini hanya menerapkan preferensi setelah pemulihan pustaka berhasil.
- **Sesi & Smart Radio Lebih Andal**: mencegah balapan permintaan buat/gabung Sesi, menolak token sesi kosong, menjaga urutan antrean chart eksternal (Apple Music/Deezer) tanpa memotong lagu sebelumnya, serta memperbaiki *caching* & *escaping* pencarian artis di *queue engine*.

## [1.1.1](https://github.com/arisynn/yonsound/releases/tag/v1.1.1) · Android

Pembaruan minor (opsional) **YonSound v1.1.1**. Versi `v1.1.0` tetap bisa dipakai, namun **sangat disarankan memperbarui** jika kamu mengalami lagu gagal diputar, permintaan verifikasi tiba-tiba, atau kendala gabung/sinkronisasi pada fitur **Sesi** (dengar bareng).

### Perbaikan Pemutaran & Verifikasi

- **Pemulihan Rotasi `visitorId` Otomatis**: saat jalur streaming anonim (`YonSound OS`) terkena batas verifikasi, circuit breaker kini di-reset setelah rotasi `visitorId` / proxy berhasil sehingga lagu yang sebelumnya gagal tersedia (seperti *Sunsetz*) dapat langsung diputar kembali.
- **Tidak Lagi Auto-Redirect ke YouTube**: menghapus pengalihan otomatis ke WebView YouTube saat verifikasi atau sesi akun berakhir; kini tampil **popup pemberitahuan** yang ramah dengan pilihan **Masuk Akun**, **Atur Proxy**, atau **Nanti** (tetap menjaga urutan privasi `visitorId → Proxy → Login`).
- **Diagnostik Pemutaran Lebih Ringkas**: menyederhanakan tampilan kartu diagnostik dan tombol aksi (**Salin** & **Laporkan**) agar tidak terpotong di layar kecil, serta menyamakan label **`YonSound Kids iOS`**.

### Perbaikan Sesi (Dengar Bareng) & Tampilan

- **Perbaikan Tautan Join Muter Terus**: membuka tautan `yonsound.my.id/join/<KODE>` kini langsung bergabung ke ruang sesi tanpa terhenti di indikator loading.
- **Sinkronisasi Real-Time Lebih Akurat**: pendengar langsung menyelaraskan lagu, status putar/jeda, dan posisi detik host segera setelah bergabung maupun saat lagu berganti, ditambah deteksi seek dan resync berkala dari host.
- **Pindah Pintu Masuk `Sesi`**: tombol **Sesi** kini berada di **header Beranda** (dengan indikator aktif saat tersambung), **Navigation Rail** (tablet), dan **Pengaturan → Akun & Sesi** sehingga bisa diakses sebelum memutar lagu; slot ke-4 layar pemutar kini menjadi tombol **Bagikan** lagu (atau **Info** untuk lagu lokal).
- **Bagikan Tautan Sesi Lebih Bebas**: tombol **Bagikan** di lembar Sesi kini membuka menu berbagi sistem agar kamu bebas memilih aplikasi (WhatsApp, Telegram, dll.), tidak lagi langsung terkunci ke WhatsApp.
- **Tombol Cek Pembaruan**: menambahkan tombol **Cek pembaruan** di **Pengaturan → Privasi & Tentang YonSound** untuk memeriksa rilis terbaru kapan saja secara manual.

## [1.1.0](https://github.com/arisynn/yonsound/releases/tag/v1.1.0) · Android

Pembaruan besar **YonSound v1.1.0** — pembaruan wajib untuk memastikan kompatibilitas **Sesi** (dengar bareng), tautan universal **`yonsound.my.id`**, perbaikan pemutaran *Made for Kids*, penghapusan izin instalasi mandiri (aman Google Play Protect), dan format cadangan lengkap **`.yonsound`**.

### Fitur Baru

- **Sesi (Dengar Lagu Bareng Real-Time)**: mulai sesi langsung dari tombol **Sesi** di layar pemutar, bagikan tautan `yonsound.my.id/join/<KODE>` ke WhatsApp atau aplikasi chat lain, dan sinkronkan lagu, play/pause, serta posisi putar secara real-time (maksimal 20 peserta per sesi, kedaluwarsa otomatis 6 jam). Tersedia juga opsi gabung manual dengan kode tersembunyi dan nama tampilan lokal.
- **Tautan Universal `yonsound.my.id`**: bagikan Playlist (`/p/`), Lagu (`/t/`), Album (`/a/`), Artis (`/ar/`), dan Sesi (`/join/`) menggunakan tautan web resmi lengkap dengan halaman pratinjau web dan Android App Links yang langsung membuka aplikasi.
- **Cadangan & Pulihkan Satu File (`.yonsound`)**: simpan dan pulihkan pustaka, riwayat putar/Rewind, dan preferensi utama dalam satu file `.yonsound` dengan validasi checksum SHA-256 (tetap kompatibel dengan file `.json` lama).
- **Simpan Radio / Antrean ke Playlist**: ubah susunan radio otomatis atau antrean saat ini menjadi playlist baru langsung dari header antrean atau sheet antrean.
- **Kebijakan Pembaruan SemVer Cerdas**: pembaruan patch dan minor kecil (`1..5`) tampil sebagai dialog opsional yang bisa ditunda; lompatan minor besar (`>=6`), versi mayor, atau di bawah batas versi minimum memicu pembaruan wajib melalui `yonsound.my.id/#unduh`.

### Pembaruan Tampilan

- **Redesign Pengaturan**: susunan kategori lebih logis (Akun & Sesi, Tampilan, Audio & Pemutaran, Musik Lokal, Data & Cadangan, Lanjutan yang dapat dilipat, serta Privasi & Tentang di bawah) dengan kartu grup rapi, sakelar ringkas, dan subjudul satu baris.
- **Header Antrean 2 Tingkat**: susunan lagu aktif selalu di paling atas, lagu berikutnya di bawahnya, lalu pemisah ke lagu sebelumnya saat digulir ke bawah. Dilengkapi pil `Autoplay`, `Simpan`, dan `Bersihkan` kaca `32dp` yang lebih bersih.
- **Mini-Player & Dock Bawah Lebih Halus**: gradasi fade vertikal 4 lapis dan sentuhan kaca buram agar konten di belakangnya menyatu mulus.
- **Layar Pemutar Lebih Bersih**: badge `FLAC · Lokal` yang berlebihan disembunyikan, tombol **Info Lagu** dipindah ke lembar **Kontrol Audio**, dan slot ke-4 diisi tombol **Sesi** dengan ikon kustom.
- **Dialog Diagnostik Pemutaran**: menggantikan toast singkat saat lagu gagal diputar dengan popup diagnostik lengkap yang dapat disalin atau dikirim ke `yondev.official@outlook.com`, menggunakan label jalur resmi YonSound (`YonSound OS/VR/Kids/Kids iOS/TV/iOS/Embed/Mobile/Lokal/Offline/Cadangan`).
- **Tombol Ganti Jalur**: muat ulang dan coba jalur streaming alternatif langsung dari lembar Info Lagu.

### Perbaikan Bug & Keandalan

- **Perbaikan Lagu *Made for Kids***: menambahkan jalur pemutaran anonim `YonSound Kids` dan `YonSound Kids iOS` sehingga lagu anak-anak dapat diputar penuh tanpa error.
- **Aman Google Play Protect**: menghapus izin `REQUEST_INSTALL_PACKAGES` dan pengunduh APK internal; seluruh pembaruan resmi diarahkan ke situs resmi `yonsound.my.id/#unduh`.
- **Perbaikan Tombol Acak (Shuffle)**: mengaktifkan atau mematikan Acak saat musik diputar kini mempertahankan lagu aktif di posisi awal urutan tanpa menghentikan pemutaran.
- **Fallback Durasi & Pemulihan HTTP 403/410**: menggunakan durasi katalog sebelum Media3 selesai buffer (mencegah `0:00 / 0:00`), serta otomatis mencoba jalur ulang saat terjadi HTTP 403/410 di tengah pemutaran dengan mempertahankan posisi lagu.
- **Perbaikan Antarmuka Web & Backend**: migrasi data resmi dari Supabase ke Firebase Firestore, unduhan APK langsung melalui `yonsound.my.id/api/download/android`, serta Firebase Realtime Database untuk fitur Sesi.

### Perubahan sebelumnya

- Lagu dari pencarian diputar langsung; pilihan manual yang belum diputar tetap antre sesuai urutan.
- Putar, pindah, hapus, dan urungkan mengikuti masing-masing baris termasuk saat lagu muncul berkali-kali.
- Autoplay mencoba kembali satu kali saat koneksi pulih. Posisi gulir Cari tersimpan per filter.
- Ketuk lagi tab Beranda atau Cari untuk kembali ke atas. Tombol Kembali dari halaman utama Cari dan Pustaka kembali ke Beranda.

## [1.0.0](https://github.com/arisynn/yonsound/releases/tag/v1.0.0) · Android (Desktop Segera Hadir)

Rilis publik perdana **YonSound v1.0.0** — 100% berlisensi **MPL-2.0** (kode sumber), **OFL-1.1** (`YonSound Sans`), dan bebas dependensi GPLv3 (`NewPipeExtractor` diganti sepenuhnya dengan engine modular internal + `Rhino 1.8.1`).

### Fitur & Pembaruan Utama (`v1.0.0`)
- **Folder Pustaka & Putar Berurutan**: kelompokkan campuran Playlist, Album, dan Artis dalam satu Folder di tab Pustaka, lengkap dengan aksi **Putar Berurutan**, **Acak Semua**, **Unduh Folder**, **Atur Ulang**, dan **Pin** (hemat ruang, bergabung di tombol `+`).
- **Mode Offline Internal**: unduh lagu, playlist, album, atau folder langsung ke penyimpanan internal aplikasi (`filesDir/downloads/`) dengan antrean latar belakang, opsi **Hanya Wi-Fi**, kualitas unduhan, dan prioritas putar offline otomatis (0 kuota & berjalan saat Mode Pesawat).
- **Mode "Tambah ke Playlist" Lintas Layar**: tambah banyak lagu ke playlist dengan header adaptif sementara (`Menambah ke "[Nama]" · X lagu [Selesai]`) dan tombol 1-ketuk `+` / `✓` di semua layar.
- **Performa Daftar Panjang (700+ Lagu Lokal) & Filter Cepat**: virtualisasi lazy penuh dengan kartu kaca menyatu, downsampling thumbnail adaptif, serta ikon cari cepat in-list di Musik Lokal, Detail Playlist, dan Suka.
- **Pemutar & Transisi Lebih Halus**: *Gapless Playback* saat `crossfade == 0`, label kualitas streaming yang lebih jujur + reload mulus saat mengganti kualitas, ketuk nama artis di Pemutar/Info Lagu untuk langsung membuka Profil Artis, swipe hapus antrean 1 arah + ambang `62%` + tombol *Urungkan*, emblem YonSound pada peek Mini-Player (sembunyi penuh saat jeda), dan lewati animasi splash otomatis saat musik aktif di latar belakang.
- **Web Resmi [`yonsound.my.id`](https://yonsound.my.id) & Layar Penuh "Dukung YonSound"**: dinding pendukung real-time (hanya nama di Android, nama + pesan opsional di Web, tanpa nominal), webhook SociaBuzz, statistik anonim harian (opt-out di Pengaturan), ringkasan penyimpanan & bersihkan cache, serta watermark halus `yonsound.my.id` di kartu bagikan Lirik & Rekap.
- **Desktop (Windows & Linux — Ditangguhkan Sementara)**: modul `desktop/` telah dimigrasikan ke `yonsound-engine` tanpa `NewPipeExtractor` dan mendukung target Linux (`x64` / `aarch64`), namun rilis publik desktop sementara ditangguhkan untuk perombakan total UI menuju **Kotlin + Compose Multiplatform Desktop** agar tampilannya setara dengan versi Android (**Solid Pastel Blue Mist** & **Vinyl Turntable**).
