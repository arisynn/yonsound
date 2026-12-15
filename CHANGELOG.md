# Catatan rilis YonSound

## [1.0.0](https://github.com/arisynn/yonsound/releases/tag/v1.0.0) · Android & Desktop

Rilis publik perdana **YonSound v1.0.0** — 100% berlisensi **MPL-2.0** (kode sumber), **OFL-1.1** (`YonSound Sans`), dan bebas dependensi GPLv3 (`NewPipeExtractor` diganti sepenuhnya dengan engine modular internal + `Rhino 1.8.1`).

### Fitur & Pembaruan Utama (`v1.0.0`)
- **Folder Pustaka & Putar Berurutan**: kelompokkan campuran Playlist, Album, dan Artis dalam satu Folder di tab Pustaka, lengkap dengan aksi **Putar Berurutan**, **Acak Semua**, **Unduh Folder**, **Atur Ulang**, dan **Pin** (hemat ruang, bergabung di tombol `+`).
- **Mode Offline Internal**: unduh lagu, playlist, album, atau folder langsung ke penyimpanan internal aplikasi (`filesDir/downloads/`) dengan antrean latar belakang, opsi **Hanya Wi-Fi**, kualitas unduhan, dan prioritas putar offline otomatis (0 kuota & berjalan saat Mode Pesawat).
- **Mode "Tambah ke Playlist" Lintas Layar**: tambah banyak lagu ke playlist dengan header adaptif sementara (`Menambah ke "[Nama]" · X lagu [Selesai]`) dan tombol 1-ketuk `+` / `✓` di semua layar.
- **Performa Daftar Panjang (700+ Lagu Lokal) & Filter Cepat**: virtualisasi lazy penuh dengan kartu kaca menyatu, downsampling thumbnail adaptif, serta ikon cari cepat in-list di Musik Lokal, Detail Playlist, dan Suka.
- **Pemutar & Transisi Lebih Halus**: *Gapless Playback* saat `crossfade == 0`, label kualitas streaming yang lebih jujur + reload mulus saat mengganti kualitas, ketuk nama artis di Pemutar/Info Lagu untuk langsung membuka Profil Artis, swipe hapus antrean 1 arah + ambang `62%` + tombol *Urungkan*, emblem YonSound pada peek Mini-Player (sembunyi penuh saat jeda), dan lewati animasi splash otomatis saat musik aktif di latar belakang.
- **Web Resmi [`yonsound.my.id`](https://yonsound.my.id) & Layar Penuh "Dukung YonSound"**: dinding pendukung real-time (hanya nama di Android, nama + pesan opsional di Web, tanpa nominal), webhook SociaBuzz, statistik anonim harian (opt-out di Pengaturan), ringkasan penyimpanan & bersihkan cache, serta watermark halus `yonsound.my.id` di kartu bagikan Lirik & Rekap.
- **Desktop Windows x64**: migrasi penuh `desktop/` ke engine modular `yonsound-engine` tanpa `NewPipeExtractor`.

## [0.7.4](https://github.com/arisynn/yonsound/releases/tag/v0.7.4) · Android & Desktop

- **Perbaikan Scroll-Collapse Unified Bottom Dock Saat Scroll Pelan**: menghapus dead-zone per-frame `2f` yang sebelumnya membuang frame scroll pelan pada layar 90/120Hz, menghitung sisa momentum *fling* ke bawah selama konten benar-benar tergulir (`consumed.y < 0f`), menggunakan akumulasi kontinu anti-jitter jari, dan menurunkan ambang collapse ke `28dp` agar Bottom Dock selalu menyatu mulus.
- **Tata Letak & Urutan Playlist Lebih Fleksibel**: menambahkan pemilih tata letak daftar lagu di Detail Playlist (**Standar · Bernomor · Ringkas**) serta penyimpanan pilihan urutan (*Urutan asli · Terbaru · Judul A–Z/Z–A · Artis · Durasi*) dan tombol **Balik urutan** di mode Atur Ulang, ditambah toggle tampilan **Daftar ↔ Grid 2-Kolom** & sortir *Jumlah lagu* untuk daftar Playlist di tab Pustaka.
- **Sinkronisasi Link Playlist Publik**: menyimpan `remoteId` sumber link saat mengimpor playlist publik YouTube/YT Music agar impor ulang link yang sama langsung memperbarui playlist tanpa duplikat, ditambah tombol **Sinkron** manual di Detail Playlist dan auto-sync ringan di latar belakang (tetap aman saat offline).
- **Perbaikan Ikon Kontrol Audio di Header Pemutar**: memperbaiki status default tombol ikon Kontrol Audio agar tampil dalam versi **Line** sebelum di-tap dan baru beralih ke **Solid** saat ditekan atau ketika lembar Kontrol Audio terbuka.
- **Kartu Kualitas Audio Adaptif (Streaming vs File Lokal)**: di lembar Kontrol Audio, saat memutar file lokal pemilih bitrate streaming diganti dengan 1 baris kualitas file asli (mis. `FLAC · 1065 kbps · 44.1 kHz`), serta memperjelas label di Pengaturan menjadi **Kualitas Streaming**.
- **Ikon Folder Musik Lokal Bersyarat di Header Pustaka**: menambahkan tombol ikon Folder (`FolderMusic`) di samping tombol Link pada header Pustaka untuk langsung membuka daftar Musik Lokal (lengkap dengan Putar/Acak, filter folder, urutkan per Format/Judul/Artis, & Pindai ulang) — hanya tampil saat Musik Lokal aktif dan sudah memiliki lagu lokal.
- **Upgrade Chart Musik Multi-Kategori (Sumber Resmi Publik Live)**: mengganti etalase chart menjadi 4 kategori (**Global · Negara [13 negara] · Genre [12 genre] · Trending**) dari sumber publik resmi (**YouTube Music Charts**, **Apple Music Official RSS API**, dan **Deezer Public Chart API**) lengkap dengan halaman Detail Chart Top 50, *disk cache* 6 jam, dan resolusi putar *on-demand* otomatis.

## [0.7.3](https://github.com/arisynn/yonsound/releases/tag/v0.7.3) · Android & Desktop

- **Perbaikan Collapse Header Pemutar di Panel Antrean & Lirik**: memperbaiki `isMiniHeader` pada `VinylPlayerScreen.kt` yang sebelumnya terputus dari `NestedScrollConnection` saat berpindah panel (`NONE → QUEUE/LYRICS`), sehingga header pemutar kini kembali menyusut mulus saat daftar Antrean/Lirik digulir ke bawah dan mengembang kembali saat kembali ke puncak tanpa osilasi.
- **Perbaikan Scroll-Collapse Unified Dock Anti-Nyangkut**: memperbaiki `dockNestedScroll` di `YonsoundApp.kt` agar gerakan *fling* maupun tarik ke atas di puncak daftar (`consumed.y + available.y`) selalu mengembalikan Bottom Dock ke mode normal (tidak pernah nyangkut di mode collapse), sementara pemicu collapse tetap hanya aktif saat menggulir konten yang benar-benar bisa di-scroll.

## [0.7.2](https://github.com/arisynn/yonsound/releases/tag/v0.7.2) · Android & Desktop

- **Kembalikan Sakelar Autoplay Saat Memutar Artis**: sakelar & status **Autoplay** di panel Antrean kini selalu tampil saat memutar lagu dari halaman Artis (default nonaktif agar antrean murni berisi lagu artis tersebut, dan bisa dinyalakan manual kapan saja untuk melanjutkan radio seirama tanpa memotong sisa lagu artis).
- **Perbaikan Tombol Play Duplikat pada Sticky Header Detail Artis & Album**: menaikkan ambang munculnya judul sticky header serta membatasi tombol bulat **`▶`** di header atas agar baru tampil setelah seluruh blok hero (`[▶ Putar]`) tergulir keluar ke atas layar (dan tidak tampil ganda di mode landscape 2-kolom).
- **Perbaikan Duplikat Lagu Lokal & Total Durasi di Detail Album**: mencegah lagu lokal dengan judul terjemahan/romanisasi (seperti `GGUN` vs `꾼`) terduplikasi di akhir daftar lagu album remote, menambahkan parsing durasi fallback dari `flexColumns`, serta hanya menampilkan total durasi album ketika data durasi lagu lengkap.
- **Penyesuaian Sensitivitas Scroll-Collapse Bottom Dock**: mengganti ambang pixel tetap dengan ambang berbasis `dp` (`56dp` collapse / `32dp` expand) dan reset otomatis saat berpindah halaman Artis/Album agar dock tidak ikut menciut secara tidak sengaja pada daftar pendek.

## [0.7.1](https://github.com/arisynn/yonsound/releases/tag/v0.7.1) · Android & Desktop

- **Perbaikan Kritis Album Artis Kosong**: pembaruan `CLIENT_VERSION` `WEB_REMIX`, retry anonim otomatis (`gl="US"`, `hl="en"`), fallback `availableOnly = false`, ekstraksi `OLAK5uy_` dari respons `MPREb_` + fallback pencarian album NewPipe, perbaikan prefix `lib_album_` / `lib_alb_` di Pustaka, serta pelaporan error jujur (*"Gagal memuat · Coba lagi"*) ketika jaringan gagal.
- **Perbaikan `onTaskRemoved()` Layanan Media**: pemutaran aktif kini tetap berjalan mulus di latar belakang saat aplikasi dihapus dari *Recent Apps*, sedangkan saat jeda/idle/selesai kartu kontrol media di *Quick Settings* langsung hilang bersih tanpa memutus penyimpanan progres sesi.
- **Sistem Adaptive UI Proporsional (Anti-Gepeng)**: menambahkan `uiScale` (`0.82×–1.08×` berbasis lebar `384dp`) & `LocalYonsoundMetrics`, batas skala font terkendali untuk elemen padat (*chrome*), tinggi fleksibel `heightIn(min = 52.dp)` pada `SmartMixCard`, perbaikan kartu pintasan 2-kolom `Suka` & `Rekap` di layar kecil huruf besar, `verticalScroll` di `SupportDeveloperDialog`, serta penyembunyian tombol Pengaturan ganda di Beranda mode Landscape.
- **Baris Aksi Pemutar 1-Baris Adaptif & Anti-Osilasi Header Antrean**: 4 tombol aksi (`Suka · Lirik · Simpan · Info`) kini selalu sejajar 1 baris horizontal (otomatis *icon-only* di layar sempit/compact landscape agar piringan Vinyl lega tanpa tumpang tindih dengan readout volume), ditambah histeresis dead-band + cooldown pada header mini Antrean/Lirik & Scroll-Collapse Dock agar bebas pantulan naik-turun.
- **Konteks Sumber Pemutaran Editorial & Personal**: mengganti teks kaku `"Antrean · XX lagu"` dan label radio generik dengan nama sumber pemutaran dinamis persisten (`PlaybackContextType` + `playbackContextTitle`) — nama Playlist, Suka, Album, Artis, Mix, Chart, hingga nama Radio editorial adaptif ID/EN (*Radio Duka / Duka's Radio*, *Morning Waves / Radio Pagi*, *Sunset Drift / Radio Senja*, *Your Frequency / Frekuensimu*, dll.) di header Pemutar, panel Antrean, dan pegangan tarik bawah.
- **Mini-Player & Scroll-Collapse Dock Lebih Halus + Konsisten**: memperhalus animasi morph Normal ↔ Collapse, menambahkan tombol **Next Song** di mode Collapse (`CompactUnifiedBottomDock`), dan menghapus tombol Previous di `MiniPlayerBar` normal agar keduanya konsisten (`Play/Pause + Next`, gestur geser tetap mendukung lagu sebelumnya).
- **Pin 1-Ketuk di Pustaka & Ikon Dual-State `Line ↔ Solid` Menyeluruh**: mengganti menu titik tiga `⋮` dobel pada baris Playlist Pustaka menjadi tombol ikon **Pin 1-ketuk** langsung, serta menuntaskan penggunaan `PressableDualStateIcon` / `AnimatedDualStateIcon` (`Line ↔ Solid` saat aktif & saat ditekan) beserta seluruh ikon baru (`FolderMusic`, `BackupExport`, `RestoreImport`, `Language`, `FontTypography`, `ThemeMode`, `Equalizer`, `AudioQuality`, `Logout`, `ChartTrending`, `Morning/Afternoon/Evening/Night`) di seluruh layar.

## [0.7.0](https://github.com/arisynn/yonsound/releases/tag/v0.7.0) · Android & Desktop

- **Sistem Ikon Custom Orisinal 2 Versi (`Line ↔ Solid`)**: 65 pasangan ikon orisinal (130 SVG vektor `PathFillType.EvenOdd`) selaras DNA kurva Vinyl-Wave & YonSound Sans lengkap dengan animasi transisi `Line ↔ Solid` (`AnimatedDualStateIcon`) pada tab navigasi, pemutar, pin, suka, lirik, dan kontrol audio.
- **Multi-Bahasa (English & Bahasa Indonesia — Ikuti Sistem) + Audit Copywriting Minimalis**: bahasa otomatis mengikuti locale perangkat (`id/in` → Bahasa Indonesia, lainnya → English) dengan pemilih Bahasa di Pengaturan, serta penyingkatan teks antarmuka (`Suka`/`Liked`, `Rekap`/`Recap`, `Riwayat`/`Recent`) tanpa kalimat pengisi.
- **Bottom Nav Compact & Scroll-Collapse Unified Dock**: bilah navigasi bawah & Mini-Player lebih ramping, menyatu mulus menjadi 1 baris `[Tab] [Mini-Player] [Cari]` saat menggulir ke bawah dan kembali melebar saat menggulir ke atas.
- **Penyatuan "Musik yang Disukai" YouTube Music → "Suka"**: sinkronisasi akun YT Music otomatis menggabungkan playlist Liked Music (`VLLM`/`LM`/`FEmusic_liked_videos`) ke koleksi **Suka** tanpa duplikat di daftar Playlist, disertai sinkronisasi *best-effort* `like/like` & `like/removelike` serta indikator sinkron berputar di Pengaturan.
- **Engine Cari & Chart Dunia Adaptif Global**: menghapus hardcode wilayah `gl="ID"`, menghadirkan profil minat lintas negara dinamis (Global `ZZ`, US, UK, Korea, Jepang, Indonesia) serta etalase **Chart Dunia** yang langsung bisa diputar.
- **Perbaikan Bug Output Audio (Zero Dobel Popup & Zero Duplikat Bluetooth)**: menghapus pemicu popup switcher OS di dialog custom YonSound, menggabungkan alias headset Bluetooth `MediaRouter2` dengan perangkat `AudioManager` menjadi 1 entri yang selalu langsung bisa dipilih lewat `ExoPlayer`, termasuk perpindahan langsung ke Speaker Perangkat.
- **Refactor Beranda, Pin Playlist & Detail Mix**: menghapus strip Artis di Beranda, menyeragamkan tinggi semua kartu 100%, mengetuk kartu Mix kini membuka halaman Detail bergaya Playlist, menambahkan rak **Rilis Baru** artis favorit dan akses cepat **Playlist Disematkan (Pin)** yang selalu berada di urutan teratas Pustaka.
- **Autoplay Konteks Playlist**: memutar Playlist otomatis menonaktifkan Autoplay dan menampilkan nama playlist di header pemutar; bila Autoplay dinyalakan manual, seluruh sisa playlist tetap utuh dan dilanjutkan otomatis sesuai vibe keseluruhan isi playlist setelah selesai.
- **Restore Sesi, Normalisasi Volume, Romanisasi/Terjemahan Lirik, Sort, Reorder & Info Lagu**: pemulihan otomatis sesi terakhir (`last_playback_session.json`) dalam keadaan siap lanjut, sakelar **Normalisasi Volume** (`LoudnessEnhancer`/ReplayGain), tombol **Romanisasi** on-device (Hangul/Kana/Cyrillic) & **Terjemahan** di panel Lirik, **Sticky Collapsible Header** di Detail Artis/Album, **Urutkan (Sort)**, **Atur Ulang (Reorder)** lagu dalam Playlist, lembar **Info Lagu**, serta perampingan **Kontrol Audio** menjadi 4 menu inti (*Output Audio, Equalizer, Normalisasi Volume, Kualitas Audio*).

## [0.6.0](https://github.com/arisynn/yonsound/releases/tag/v0.6.0) · Android & Desktop

- **Modularisasi Engine Antrean (`:yonsound-queue`) & Autoplay Open-Source**: memisahkan sistem antrean/autoplay ke modul Kotlin/JVM mandiri yang memadukan pola **Metrolist** (automix native, `continuation` token, dan chip mood `chipCloudRenderer`), **ListenBrainz** (penemuan lintas katalog), **Navidrome + Feishin** (pembelajaran skip/dismiss, completion rate, artis disukai, ko-okurensi playlist, smart cooldown, jarak antar artis ≥ 3 lagu, konteks jam dengar), serta **Music Assistant** (buffer 6–8 lagu, adaptasi skip cepat 2× `< 20 detik`, rolling seed).
- **Perbaikan Nyata Pemindah Output Audio**: perpindahan output (*Headset Bluetooth ↔ Speaker Perangkat ↔ Headset Kabel/USB*) kini langsung di level `ExoPlayer.setPreferredAudioDevice` dengan auto-reset otomatis saat perangkat dilepas dan fallback jujur ke switcher OS untuk dual-Bluetooth.
- **Font Custom YonSound Sans + Pilihan Default Sistem**: menambahkan jenis huruf resmi **YonSound Sans** (Regular, Medium, SemiBold, Bold) sebagai bawaan di Android & Desktop, lengkap dengan pengaturan **Font** (*YonSound Sans* / *Default Sistem*) di Pengaturan → Tampilan.
- **Beranda & Pencarian Pintar**: menambahkan saran pencarian langsung (*autocomplete*) + riwayat pencarian lokal yang bisa dihapus per item, kartu **Hasil Terbaik** (*Top Result*) dengan tombol putar instan, pencarian lokal tahan typo on-device (*fuzzy search* berbobot Judul > Artis > Album), mix lokal Overtone (*Favorit Lama*, *Sedang Sering Diputar*, *Koleksi Mendalam*), dan chip *Moods & Genres*.
- **Refactor Pustaka, Detail Artis, Detail Album & Penyatuan Playlist**: tampilan **Pustaka** baru dengan chip filter cepat di tempat (`Semua · Playlist · Artis · Album · Disukai · Riwayat`), penyatuan semua playlist (lokal, impor, dan YouTube Music) dalam satu daftar bersih, serta tombol **Suka Artis** & **Suka/Simpan Album** lengkap dengan menu `⋯` dan ringkasan durasi album.
- **Hybrid Musik Lokal + Impor/Ekspor/Backup Playlist**: dukungan opt-in **Gabungkan Musik Lokal** berbasis folder pilihan pengguna (SAF, tanpa scan seluruh penyimpanan HP) untuk 10 format audio termasuk **FLAC lossless**, indeks cache instan inkremental, bypass pemutaran lokal prioritas (`ContentDataSource`) + badge format halus, impor/ekspor `.m3u` / `.m3u8` / `.txt`, serta cadangkan/pulihkan pustaka `.json` mode gabung aman.
- **Pengaturan Lebih Ringkas**: memindahkan bagian **Tentang** & cek pembaruan ke paling atas halaman Pengaturan.

## [0.5.1](https://github.com/arisynn/yonsound/releases/tag/v0.5.1) · Android & Desktop

- **Perbaikan Warna Tipografi Dialog di Mode Gelap**: menyuplai `LocalContentColor` (`onSurface` / `onBackground`) secara otomatis pada `YonsoundGlassDialog` dan `YonsoundTheme` serta warna teks input di `TextInputDialog` & `ProxyEditor` sehingga judul dialog (*Timer tidur*, *Buat playlist*, *Impor Playlist*, *Proxy cadangan*, dll.) selalu tampil cerah dan tajam di mode gelap.

## [0.5.0](https://github.com/arisynn/yonsound/releases/tag/v0.5.0) · Android & Desktop

- **Restrukturisasi Navigasi 3 Tab & Adaptive Layout**: pemisahan peran 3 tab yang jelas (**Beranda** khusus personal + pintasan Pengaturan bulat di kanan atas, **Pustaka** minimalis 5 kategori dalam kartu grup rapi, dan **Cari** mandiri dengan etalase *Hot / Trending* saat kosong serta hasil terkategori berikon `Semua · Lagu · Album · Artis` saat mengetik). Menyeragamkan ruang header atas (~12% layar portrait, otomatis ringkas di landscape) dan tata letak adaptif untuk HP landscape maupun tablet (Navigation Rail, grid 2–4 kolom, serta detail 2-kolom).
- **Popup Output Audio Custom Solid Pastel Blue Mist**: mengganti popup output audio sistem dengan dialog custom 100% senada **Solid Pastel Blue Mist + Mist Texture** lengkap dengan header mini lagu aktif, slider volume langsung (`STREAM_MUSIC`), daftar perangkat & speaker sekali ketuk untuk pindah output di dalam popup (`MediaRouter2` / `AudioManager`), serta tombol **Hubungkan perangkat** dan **Selesai**.
- **Realisme Pencahayaan Vinyl & Sinkronisasi Turun Jarum Tungkai**: peningkatan fisika cahaya piringan hitam (specular bowtie anisotropik berlapis non-linear, kontras alur & track-gap gloss, shimmer mikro-difraksi halus saat berputar, arah lampu studio konsisten, serta dimmer hangat-ke-terang saat Play ↔ Pause) dan penyelarasan kurva turun tungkai (~300 ms) dengan akselerasi putaran piringan serta momen mulai audio tepat saat *stylus touchdown*.
- **Kelola Antrean Lengkap & Perbaikan Bug Radio/Bersihkan**: menambahkan gestur **tahan & tarik (drag handle `≡`) untuk ubah urutan**, **geser samping untuk hapus** (lagu aktif terlindungi), dan menu opsi (`Putar berikutnya`, `Tambah ke playlist`, `Buka artis`). Memperbaiki filter mood Radio (*Seirama / Santai / Energi / Mix Selera / Penemuan*) agar benar-benar mengganti daftar lagu berikutnya lengkap dengan indikator muat, serta memperbaiki tombol **Bersihkan** agar tidak menghentikan lagu aktif maupun membuat layar terjebak blur.
- **Redesign Halaman Detail Artis, Detail Album, Pustaka & Perampingan Pengaturan/Kontrol Audio**: halaman **Detail Artis** kini memuat hero lebar, tombol aksi terpusat, kartu *Rilisan terbaru*, pager *Populer* (5 lagu/halaman + indikator titik), serta rak *Album* dan *Single & EP*; **Detail Album** tampil dengan cover hero terpusat dan tracklist bernomor rapi; **Pengaturan** & **Kontrol Audio** dirampingkan ke kartu grup padat-rapi dengan batas tinggi maksimum bottom sheet (~64% layar).
- **Kebersihan Storage Otomatis**: auto-cleanup otomatis sisa file APK & `.part` pembaruan in-app di `files/updates/` pada startup ketika versi terpasang sudah terbaru.

## [0.4.3](https://github.com/arisynn/yonsound/releases/tag/v0.4.3) · Android & Desktop

- **Pemindah Output Audio Native di Kontrol Audio**: mengembalikan header atas layar Pemutar ke tampilan bersih semula, lalu menempatkan kartu **Output audio** di bagian atas **Kontrol Audio** yang langsung membuka dialog **System Media Output Switcher** bawaan Android (`MediaRouter2.showSystemOutputSwitcher` pada Android 14+ / SystemUI pada Android 11–13) sehingga perpindahan audio antara headset Bluetooth/TWS dan speaker ponsel bisa dilakukan sekali ketuk tanpa membuka Setelan Bluetooth.
- **Perbaikan Auto-Scroll Equalizer & Ekspansi Penuh Kontrol Audio**: sheet **Kontrol Audio** kini langsung terbuka penuh (`skipPartiallyExpanded = true`), dan membuka dropdown **Equalizer** (baik di Kontrol Audio maupun Pengaturan) kini otomatis menggulir `ScrollState` langsung ke posisi kartu Equalizer agar seluruh preset & 5 slider langsung tampak.

## [0.4.2](https://github.com/arisynn/yonsound/releases/tag/v0.4.2) · Android & Desktop

- **Perbaikan Kontrol Headset & TWS Bluetooth**: menerima koneksi controller media sistem/Bluetooth legacy (`LEGACY_CONTROLLER` / OEM Bluetooth AVRCP seperti HyperOS/MIUI/Samsung) pada `YonsoundMediaService` serta menangani `KEYCODE_MEDIA_PLAY_PAUSE`, `NEXT`, `PREVIOUS`, dan `HEADSETHOOK` secara langsung agar tombol sentuh TWS/headset (seperti Baseus, AirPods, Galaxy Buds, headset kabel) langsung responsif.
- **Perbaikan Cover Vinyl Blur Setelah Buka Antrean/Lirik**: mengunci resolusi decode Coil ke `512×512` pada `TrackArtwork` sehingga sampul album di tengah vinyl selalu tajam dan tidak pernah ter-downsample saat panel Antrean/Lirik dibuka-tutup.
- **Posisi Indikator Perangkat Audio Lebih Rapi**: memindahkan indikator perangkat audio (*Baseus / Headset / Speaker*) dari bawah tombol Play/Pause ke header atas tepat di bawah *"Sedang diputar"* agar area kontrol pemutar tetap lega dan bersih.

## [0.4.1](https://github.com/arisynn/yonsound/releases/tag/v0.4.1) · Android & Desktop

- **Mendengarkan di Perangkat & Kontrol Tombol Headset**: menambahkan indikator langsung *"Mendengarkan di [Perangkat]"* (Speaker, Headset Kabel, Headset USB, maupun nama perangkat Bluetooth/TWS) di layar Pemutar lengkap dengan dialog daftar perangkat audio dan pintasan Bluetooth. Menambahkan dukungan penuh tombol media headset kabel & Bluetooth (`MediaButtonReceiver` + AVRCP: 1× ketuk Putar/Jeda, 2× Lagu berikutnya, 3× Sebelumnya, serta jeda otomatis saat headset dilepas).
- **Pencarian Bertab Lebih Luas (`Semua · Lagu · Artis · Album`)**: pencarian kini dikategorikan dengan tab geser yang bersih, jangkauan hasil lebih banyak (hingga 40 lagu, 16 artis, dan 16 album), serta halaman **Detail Album** baru lengkap dengan daftar lagu, Putar Semua, dan Acak.
- **Beranda Jelajah Lebih Beragam & Minimalis**: mengganti judul *"Status Artis"* menjadi **"Artis"**, menambahkan filter **Nuansa** (*Semua · Santai · Fokus · Energi · Malam · Indie*), rak **Putar Cepat** 2-baris horizontal yang ringkas, 4 Mix kurasi berbeda, dan bagian **Album Pilihan** tetap dalam tampilan Solid Pastel Blue Mist yang tenang.
- **Perbaikan Ripple Seluruh Tombol, Auto-Scroll Equalizer & Transisi Tab Baru**: seluruh tombol kapsul, chip, navigasi bawah, kontrol mini-player, dan segmented bar kini memakai `PastelClickableSurface` agar ripple menyatu 100% penuh mengikuti bentuk vektor tombol (bebas ripple terpotong setengah). Membuka dropdown **Equalizer** kini otomatis menggulir halaman dengan halus untuk menampilkan seluruh preset & slider, dan transisi perpindahan tab diganti ke *soft fade-through + micro-scale* yang jauh lebih tenang.

## [0.4.0](https://github.com/arisynn/yonsound/releases/tag/v0.4.0) · Android & Desktop

- **Identitas visual Blue Mist baru**: ikon aplikasi **Vinyl-Wave** (termasuk monochrome Material You, widget, & ikon notifikasi), ikon antarmuka custom bergaya Lucide ([YonsoundIcons](app/src/main/kotlin/com/yonsound/app/YonsoundIcons.kt)), serta tipografi wordmark `y[O]nsound` yang memadukan emblem vinyl langsung sebagai huruf `o` pertama.
- **Tema Solid Pastel Blue Mist + Tekstur Mist**: tampilan antarmuka beralih dari glassmorphism ke permukaan pastel solid yang tenang dan tajam (Porcelain Powder Mist di mode terang & Velvet Slate Mist di mode gelap) dengan tekstur kabut organik halus serta perapian border/ripple seluruh tombol dan chip.
- **Animasi Splash Native 1:1 (Jetpack Compose Canvas)**: animasi pembuka 3,6 detik kini dirender langsung secara vektor native edge-to-edge di semua rasio layar (mulus di 60/90/120Hz tanpa kotak hitam pada mode gelap dan ukuran APK lebih ringan ~1,5 MB) dengan efek suara ikonik tersinkronisasi.
- **Pembaruan Pemutar Vinyl & Fisika Turntable**: piringan vinyl full-hitam bertekstur micro-groove dengan fisika **Direct Studio Spotlight** (cahaya menyala halus saat Play, padam saat Pause), inersia motor putar realistis, animasi tungkai mekanik 2-tahap bebas konflik dengan dudukan U-notch presisi, **Smart Cover Auto-Crop** agar sampul album selalu pas presisi di tengah label, serta **Volume Fader interaktif** di papan turntable dengan readout persen tanam yang menyala saat disentuh.
- **Animasi & Transisi Menyeluruh**: perpindahan tab, pencarian, mini-player, slider pemutaran bergelombang, tombol navigasi sliding capsule, sheet, dan dialog kini menggunakan fisika spring & transisi halus di seluruh layar.
- Pembaruan aset ikon, wordmark, dan palet Blue Mist untuk versi Desktop Windows.

## [0.3.9](https://github.com/arisynn/yonsound/releases/tag/v0.3.9) · Android

- Merapikan fitur **Rekap Musik** agar menyatu dengan gaya antarmuka utama YonSound (ikon piringan, kartu Pustaka seragam, bahasa natural tanpa badge teknis).
- Story **Rekap Musik** kini mengikuti tema terang/gelap saat ini dengan latar dinamis dari warna sampul lagu #1 serta animasi piringan vinyl pada Slide 2.
- Menambahkan lebih banyak pilihan palet warna pada kartu **Bagikan Lirik** dan ringkasan **Rekap Musik**.
- Memastikan tampilan awal **Jelajah** selalu berada paling atas pada bagian **Mix untukmu**.

## [0.3.8](https://github.com/arisynn/yonsound/releases/tag/v0.3.8) · Android & Windows

- Fitur baru **Kilas Balik / YonSound Rewind** 100% lokal (tanpa server eksternal): melacak sesi putar minimal 30 detik (atau >50% durasi lagu) dan mengabaikan lagu yang langsung di-skip.
- Statistik periode **Bulan Ini**, **Tahun Ini**, dan **Semua Waktu**: total waktu mendengarkan, Top 5 Lagu, Top 5 Artis, serta Waktu Favorit Mendengarkan (*Pagi*, *Siang*, *Sore*, *Malam*).
- UI Story interaktif bertema Blue Mist dari kartu masuk **Kilas Balik YonSound** di halaman Pustaka lengkap dengan progress bar Story, navigasi tap/swipe, dan ekspor **kartu ringkasan PNG 9:16** siap Story dengan wordmark huruf sambung `yonsound`.
- Pelacakan riwayat lokal juga terintegrasi ke versi Desktop Windows (`yonsound-engine` & `desktop`) dan paket rilis Portable ZIP.

## [0.3.7](https://github.com/arisynn/yonsound/releases/tag/v0.3.7) · Android & Windows

- Header Jelajah kembali memakai tombol pencarian kecil agar tinggi dan irama halaman seragam dengan Pustaka dan Pengaturan.
- Always-On Display (AoD) kini bisa dinyalakan dan dimatikan dari Pengaturan maupun Kontrol Audio.
- Tata letak Kontrol Audio dan popup Pengaturan disederhanakan agar konsisten dengan tema Blue Mist.
- Mesin Mix Radio & Autoplay diperketat agar tetap seirama dengan lagu awal dan menyaring konten melenceng atau non-musik.
- Bagikan Lirik kini memilih maksimal 5 baris berurutan dengan desain kartu baru dan wordmark huruf sambung `yonsound`.
- Pembaruan ikon aplikasi bernuansa Blue Mist, ikon notifikasi selaras branding, widget dengan sampul album, splash tunggal dengan efek suara masuk, serta perbaikan build dan rilis Windows.

## [0.3.6](https://github.com/arisynn/yonsound/releases/tag/v0.3.6) · Android

- Always-On Display memakai susunan pemutar yang sama. Latar memudar menjadi hitam dan kontrol tersembunyi, sementara piringan, cover, tangkai, judul, dan artis tetap di tempatnya.
- Cover terus berputar dan tangkai mengikuti progres lagu selama Always-On Display aktif.
- Pengguna v0.3.5 dapat memperbarui secara manual. Ambang pembaruan wajib tetap di kode versi 13.

## [0.3.5](https://github.com/arisynn/yonsound/releases/tag/v0.3.5) · Android

- Piringan utama lebih besar dan menyesuaikan ruang pada layar pendek.
- Label cover bundar tampil utuh dan tangkai memiliki ruang untuk bergerak hingga kembali ke dudukan.
- Always-On Display menampilkan piringan redup, judul, dan artis.

## [0.3.4](https://github.com/arisynn/yonsound/releases/tag/v0.3.4) · Android

- Pemutar vinyl dengan tangkai yang mengikuti progres lagu, tampilan AMOLED, dan pengaturan audio yang lebih ringkas.
- Pencarian mempertahankan hasil sebelumnya saat kueri baru dimuat. Pengaturan menampilkan status sesi YouTube Music dan menyediakan proxy cadangan.
- Mesin menambahkan konfigurasi klien, diagnostik terstruktur, dan pemulihan sesi. [Catatan mesin](yonsound-engine/CHANGELOG-v0.3.4.md)

Versi sebelumnya tersedia di [GitHub Releases](https://github.com/arisynn/yonsound/releases).
