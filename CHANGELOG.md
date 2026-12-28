# Catatan rilis YonSound

## [1.3.0](https://github.com/arisynn/yonsound/releases/tag/v1.3.0) · Android

Pembaruan besar **YonSound v1.3.0** — memperbaiki tuntas masalah sampul notifikasi / layar kunci / Hyper Island di Android 17 & HyperOS, memperbarui mesin **Media3 ke `1.7.1`**, merombak halaman **Pengaturan** agar jauh lebih rapi dan mudah dicari, serta menambahkan 7 peningkatan kenyamanan untuk pemakaian harian.

### Perbaikan Sampul Notifikasi Android 17 / HyperOS & Media3 `1.7.1`

- **Sinkronisasi Sampul Lebih Tahan Banting**: menambahkan `YonsoundMediaNotificationProvider` berbasis *generation gate* untuk membuang callback notifikasi usang dari lagu sebelumnya saat skip cepat, memperpanjang *await timeout* provider sampul dari `1,2s` ke `4s` lengkap dengan pemicu muat ulang otomatis saat *cache miss*, menambahkan `grantUriPermissions`, `getStreamTypes`, dan `openTypedAssetFile`, serta melindungi sampul lagu aktif agar tidak pernah terhapus saat *cache pruning*.
- **Prioritas Metadata & Revisi Monotonik**: nomor revisi URI sampul (`?v=N`) kini selalu naik secara monotonik sepanjang sesi (termasuk saat kembali ke lagu lama), *queue item artwork URI* selalu menang atas tag tersemat yang kadang tidak cocok, dan `YonsoundMediaArtworkLoader.loadBitmapFromMetadata()` disatukan (batas resolusi ditingkatkan halus ke `384px`, tetap ringan `<= 180 KB`).
- **Pembaruan Media3 `1.7.1`**: naik dari `1.5.1` ke `1.7.1` untuk stabilitas sesi media, notifikasi, dan AudioSink yang lebih baik.

### Pengaturan Baru yang Rapi & Bisa Dicari

- **Hub Pengaturan 2-Kolom + Pencarian Instan**: halaman **Pengaturan** kini tampil ringkas dengan kartu **Akun & Sesi** di atas, kolom **Cari pengaturan…**, serta 6 ubin kategori (**Tampilan**, **Audio & Pemutaran**, **Musik Lokal**, **Data & Cache**, **Jaringan & Stream**, **Tentang & Privasi**) lengkap dengan ringkasan status langsung di tiap kartu.

### Fitur Pemakaian Harian

- **Sisa Waktu Lagu**: ketuk angka durasi di layar pemutar untuk berpindah antara total durasi (`3:33`) dan sisa waktu (`-1:42`), tersimpan otomatis.
- **Timer Tidur Meredup Lembut (+5 Menit)**: volume kini turun halus selama 10 detik terakhir sebelum dijeda (dan otomatis kembali normal saat lagu diputar lagi), lengkap dengan tombol cepat **`+5 mnt`**.
- **Pintasan Ikon Aplikasi (App Shortcuts)**: tekan tahan ikon YonSound untuk langsung membuka **Cari**, **Disukai**, atau **Putar Acak**.
- **Romaji sebagai Baris Utama**: saat romanisasi lirik aktif pada lagu non-Latin, ketuk **`Tukar Utama`** untuk membesarkan bacaan Romaji di atas teks asli.
- **Riwayat Dikelompokkan per Tanggal**: daftar *Riwayat* di Pustaka kini terbagi rapi menjadi **Hari Ini**, **Kemarin**, nama hari, dan tanggal.
- **Navigasi & Interaksi Lebih Enak**: mengetuk ulang tab **Pustaka** otomatis menggulir kembali ke atas, menggulir hasil **Cari** langsung menutup keyboard, dan menekan *Next* di lagu terakhir memberi hentakan + getar ringan.

## [1.2.3](https://github.com/arisynn/yonsound/releases/tag/v1.2.3) · Android

Pembaruan perbaikan cepat **YonSound v1.2.3** — menyelesaikan secara tuntas masalah sampul album yang nyangkut di notifikasi, layar kunci, dan **Hyper Island (HyperOS)** serta Android 13–17.

### Perbaikan Sampul Notifikasi, Layar Kunci & Hyper Island

- **Sampul Selalu Ikut Berganti di Notifikasi, Lock Screen & Hyper Island**: sampul lagu kini disajikan lewat `ContentProvider` lokal *read-only* (`content://…media_artwork/<hash>.jpg`) dan pembungkus sesi `YonsoundSessionPlayer`, sehingga SystemUI dan HyperOS langsung membaca URI lokal unik tiap lagu tanpa nyangkut di sampul lama.
- **Tanpa Bloat Antrean & Anti-Throttle Notifikasi**: menghapus mutasi `replaceMediaItem(artworkData)` pada antrean (yang sebelumnya menumpuk bitmap di Binder IPC `setQueue()`), menurunkan ukuran bitmap notifikasi ke batas ringan `<= 320px` dengan *disk cache* atomik terbatas (48 sampul), memperbaiki prioritas *prefetch* lagu aktif, serta menggabungkan pembaruan tombol notifikasi (`setCustomLayout`) agar tidak memicu *throttling* notifikasi.

## [1.2.2](https://github.com/arisynn/yonsound/releases/tag/v1.2.2) · Android

Pembaruan perbaikan **YonSound v1.2.2** — fokus pada sinkronisasi sampul di layar kunci, penanganan notifikasi/audio focus yang lebih aman, perbaikan mode putar acak (shuffle), serta penguatan stabilitas untuk Android 12–17 (termasuk HyperOS dan Android stok).

### Perbaikan Pemutaran, Sampul & Shuffle

- **Sampul Lagu di Layar Kunci / Notifikasi Selalu Sinkron**: pemuatan sampul media kini memakai loader OkHttp yang lebih cepat dan dibatasi memorinya (`<= 512px`), melakukan *prefetch* sampul lagu berikutnya, serta menyematkan data sampul ringkas per lagu sehingga sampul lama tidak lagi nyangkut di layar kunci atau panel notifikasi (HyperOS & Android 13–17).
- **Musik Tidak Lagi Menyala Sendiri Saat Ada Notifikasi**: manajemen *audio focus* kini ditangani secara eksplisit — suara notifikasi atau sinyal fokus dari sistem/OEM tidak akan pernah menyalakan ulang lagu yang sedang di-pause atau di-stop manual. Pemulihan otomatis saat terjadi error jaringan juga kini menghormati status jeda pengguna.
- **Perbaikan Putar Acak (Shuffle) Berhenti Otomatis**: mengaktifkan mode acak kini tidak lagi memutus isi ulang antrean Radio/Autoplay. Sisa antrean dihitung sesuai urutan acak sebenarnya, lagu yang sedang diputar selalu dikunci di posisi awal saat antrean dimuat ulang, dan lagu Radio baru selalu dimasukkan setelah lagu yang sedang berjalan.

### Stabilitas & Kesiapan Android 17

- **Lebih Tahan Terhadap Penutupan Tiba-Tiba**: menangani pembatasan *foreground service* Android 12–17 tanpa crash, menjaga pemutaran tetap hidup saat aplikasi digeser dari Recents selama jeda fokus sementara, menghapus pengecekan null yang berisiko di `YonsoundDataSource`, dan mengurangi broadcast latar belakang yang tidak perlu saat widget tidak terpasang.
- **Manajemen Memori Lebih Aman**: membersihkan cache memori gambar aplikasi dan widget secara otomatis saat sistem memberi sinyal tekanan memori (`onTrimMemory`) serta menangani penolakan fokus audio latar belakang Android 17 dengan rapi.

## [1.2.1](https://github.com/arisynn/yonsound/releases/tag/v1.2.1) · Android

Pembaruan besar **YonSound v1.2.1** — **sangat disarankan segera memperbarui!** Dibanding seri sebelumnya (`v1.1.2`), pembaruan ini jauh lebih hemat kuota internet (**hemat ~40–65%**), ukuran aplikasi lebih ringan & lebih mulus saat memutar musik, membawa tampilan navigasi bawah dan widget layar utama yang sepenuhnya baru, lirik otomatis untuk musik lokal, serta pemutaran yang makin stabil.

### Hemat Kuota Internet hingga 40–65%

- **Jauh Lebih Hemat Kuota**: pemakaian data saat memutar musik dipangkas **40–65% lebih hemat** dibanding versi sebelumnya.
- **Putar Ulang Lagu Tanpa Boros Kuota**: lagu yang baru diputar disimpan otomatis di *cache* sementara (batasnya bisa kamu atur di Pengaturan: `Mati`, `50 MB`, `150 MB`, atau `300 MB`), jadi memutar ulang lagu atau menggeser detik ke belakang tidak perlu mengunduh ulang.
- **Lebih Cerdas Saat *Skip* & Buka Halaman**: YonSound tidak lagi mengunduh kualitas gambar atau *buffer* berlebihan saat kamu sering ganti lagu atau menjelajahi katalog, dan kini kamu bisa membersihkan *cache* per kategori (`Audio`, `Sampul`, `Lainnya`) dengan rapi di Pengaturan.

### Tampilan, Navigasi & Animasi Baru

- **Navigasi Bawah Baru & Piringan Vinyl Mulus**: bilah bawah kini tampil lebih lega dengan 2 tab utama (**Beranda** & **Pustaka**) plus tombol bulat **Cari** di kanan, dan otomatis menyusut ringkas saat menggulir layar tanpa memutus putaran piringan vinyl Mini-Player. Tahan dan geser tombol kanan untuk berpindah menu dengan cepat.
- **Mode Terang Lebih Lembut & Latar Blue Mist Lebih Bersih**: latar belakang kini menggunakan warna solid **Blue Mist** dengan *glow* lembut (tanpa tekstur bintik) sehingga tampak jauh lebih bersih dan ringan; warna Mini-Player konsisten **Blue Mist** di Mode Terang maupun Gelap, daftar lagu mengalir mulus di belakang bilah bawah, dan tombol **Suka** tersedia langsung di Mini-Player.
- **Tambah Lagu ke Playlist Lebih Nyaman**: saat menambah lagu ke playlist, bagian atas layar tetap bersih seperti biasa; panel tambah lagu kini berada di bawah dan bisa diketuk untuk langsung melihat atau menghapus lagu yang sudah kamu pilih.
- **7 Pilihan Animasi Pembuka Baru (+ Pratinjau Langsung)**: hadir dengan animasi pembuka baru **Karaoke** sebagai bawaan lengkap dengan efek suara serasi, plus 6 gaya lain (**Belah**, **Dentum**, **Goresan**, **Poster**, **Gema**, **Reel**) yang bisa dipilih dan dicoba langsung di *Pengaturan → Tampilan*.

### Widget Layar Utama Baru (Bisa Ubah Ukuran & Ada Lirik!)

- **Widget YonSound Vinyl**: bisa diubah ukurannya bebas sesuai selera — mulai dari bentuk tipis ringkas, kotak sampul album, pemutar lengkap dengan tombol **Suka**, sampai ukuran besar yang otomatis menampilkan **lirik lagu langsung**.
- **Widget YonSound Live Lyrics**: widget khusus yang menampilkan lirik berjalan langsung di layar utama lengkap dengan tombol putar cepat.
- **Otomatis Terang/Gelap + Tombol Ganti Tema**: widget otomatis mengikuti tema HP atau Pengaturan YonSound, dan kamu juga bisa mengganti tema Terang/Gelap langsung dari tombol di widget.

### Musik Lokal, Lirik Offline & Mode Offline

- **Lirik Otomatis untuk Musik Lokal**: YonSound kini bisa membaca lirik offline dari file `.lrc` di folder yang sama maupun lirik yang tersimpan di dalam file lagu (`.flac`, `.mp3`, `.m4a`) dengan tampilan teks yang bersih dan sinkron.
- **Sampul & Info Lagu FLAC Lebih Akurat**: membaca judul, artis, album, dan gambar sampul lagu lokal (termasuk FLAC) secara langsung, serta otomatis memakai gambar sampul folder bila tersedia.
- **Mode Offline Lebih Responsif**: saat tidak ada internet, YonSound langsung mengenalinya tanpa menunggu lama, dan penanda status *Offline* di atas layar otomatis menghilang setelah beberapa detik agar tidak mengganggu.

### Pemutaran Lebih Stabil, Cadangan Lebih Ringkas & Android 17

- **Pilihan Jalur Pemutaran Lebih Lengkap**: ketuk **Ganti jalur** di Info Lagu untuk melihat jalur yang sedang sehat (hijau/kuning/merah), menyegarkan jalur, atau berpindah jalur langsung tanpa mengulang lagu dari awal. Tersedia juga jalur cadangan tambahan di Pengaturan bila dibutuhkan.
- **Cadangan `.yonsound` 80–90% Lebih Kecil**: ukuran berkas cadangan pustaka jauh lebih ringkas dan sekarang bisa langsung diketuk dari pengelola file untuk memulihkan data (tetap kompatibel dengan cadangan lama).
- **Siap untuk Android 17 & Login Lebih Nyaman**: dukungan penuh notifikasi pemutar musik di Android 17 / HyperOS terbaru, masuk akun Google kini menampilkan nama HP aslimu, serta tambahan halaman informasi lisensi di *Pengaturan → Tentang*.

### Penyempurnaan Performa (`v1.2.1`)

- **Ukuran Aplikasi Lebih Ringan & Buka Lebih Cepat**: pemangkasan dan optimasi ukuran aplikasi rilis membuat ukuran APK jauh lebih ramping dan terbuka lebih responsif.
- **Gulir & Animasi Lebih Mulus Saat Musik Berputar**: halaman Beranda, Pustaka, Cari, dan Pengaturan kini tidak ikut diperbarui tiap detik saat lagu berjalan — lebih halus dan lebih hemat baterai.
- **Keamanan & Aksesibilitas**: peningkatan perlindungan tampilan halaman Dukungan serta pelengkapan label pembaca layar (TalkBack) pada tombol urutkan lagu di playlist.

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
