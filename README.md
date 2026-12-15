<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/branding/wordmark-dark.svg">
    <img src="docs/branding/wordmark-light.svg" alt="YonSound" width="300">
  </picture>
  <p>Pemutar musik sumber terbuka untuk Android dan Windows.</p>
  <p><a href="https://yonsound.my.id">Situs Resmi (yonsound.my.id)</a> · <a href="https://github.com/arisynn/yonsound/releases/latest">Unduh Android</a> · <a href="https://github.com/arisynn/yonsound/releases/latest">Unduh Windows</a> · <a href="CHANGELOG.md">Catatan rilis</a> · <a href="https://sociabuzz.com/karisyono/tribe">Dukung YonSound</a></p>
</div>

<div align="center">
  <img src="docs/branding/splash-banner.gif" alt="Emblem Vinyl-Wave bergerak masuk menjadi huruf o pada YonSound" width="560">
</div>

## Unduh dan pasang

| Platform | Paket | Cara pasang |
| --- | --- | --- |
| Android 8.0 ke atas | [APK terbaru](https://github.com/arisynn/yonsound/releases/latest) | Buka APK. Untuk memperbarui, pasang di atas YonSound yang sudah terpasang. |
| Windows x64 | [Installer / Portable terbaru](https://github.com/arisynn/yonsound/releases/latest) | Jalankan installer EXE atau ekstrak paket Portable ZIP lalu buka `YonSound.exe`. Verifikasi checksum memakai `sha256sums.txt`. [Panduan Windows](desktop/README.md) |

## Fitur

- Cari dan putar lagu, kelola playlist, lagu yang disukai, Rekap Musik lokal, serta lihat dan bagikan lirik tersinkron saat tersedia.
- Antarmuka **Solid Pastel Blue Mist** dengan tekstur kabut halus dan animasi splash vektor native `y[O]nsound` yang menyatu penuh di mode terang maupun gelap.
- Antrean dan radio otomatis memilih lagu berikutnya berdasarkan metadata dan versi rekaman.
- Di Android, pemutar vinyl tampil di atas papan turntable dengan sampul album center-crop presisi, fisika sorot cahaya langsung (menyala saat diputar, meredup saat jeda), tungkai mekanik 2-tahap yang mengikuti progres lagu, serta slider volume interaktif pada papan. Always-On Display meredupkan pemutar setelah delapan detik (dapat dinyalakan atau dimatikan lewat Pengaturan maupun Kontrol Audio), dengan animasi yang tetap berjalan. Ketuk layar atau tekan Kembali untuk memunculkan kontrol.

## Kode sumber

| Modul | Isi |
| --- | --- |
| [app](app/) | Aplikasi Android dengan Jetpack Compose. |
| [yonsound-engine](yonsound-engine/) | Mesin pemutaran Android, integrasi Media3, katalog, dan pustaka lokal. |
| [desktop](desktop/) | Aplikasi Windows dengan Kotlin dan JavaFX. |

Lihat [panduan kontribusi](CONTRIBUTING.md) untuk menyiapkan build, melaporkan masalah, dan menyiapkan rilis. Aset merek tersedia di [branding kit](docs/branding/README.md).

## Privasi dan Data Pengguna

YonSound tidak mengumpulkan, melacak, atau mengirim data pribadi pengguna ke server pihak ketiga mana pun milik pengembang maupun layanan analitik/iklan. Pustaka lokal, lagu yang disukai, playlist lokal, dan riwayat pemutaran hanya disimpan secara lokal di perangkat pengguna. Permintaan pencarian, pemutaran stream, dan pengambilan lirik dikirim langsung dari perangkat ke layanan terkait (YouTube/YouTube Music dan LRCLIB) hanya saat fitur tersebut digunakan; lihat [kebijakan privasi Windows](desktop/PRIVACY.md) untuk rincian lengkap.

## Lisensi

Kode sumber YonSound memakai [Mozilla Public License 2.0 (MPL-2.0)](LICENSE). Nama **YonSound**, logo, dan ikon aplikasi tidak termasuk dalam lisensi kode sumber — lihat [atribusi proyek, merek dagang, dan dependensi](NOTICE.md) untuk rincian lengkap.
