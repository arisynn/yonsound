# Catatan rilis YonSound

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
