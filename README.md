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

## Pratinjau aplikasi

<div align="center">
  <img src="docs/screenshots/preview-showcase.png" alt="Pratinjau YonSound Android v1.0.0 — Beranda, Pemutar Vinyl, dan Lirik Tersinkron" width="100%">
</div>

<table align="center">
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-01-vinyl.png" alt="Pemutar Vinyl Tactile & Dinamis" width="240"><br>
      <sub><b>Pemutar Vinyl &amp; AOD</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-02-home.png" alt="Beranda Solid Pastel Blue Mist" width="240"><br>
      <sub><b>Beranda Terkurasi</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-03-lyrics.png" alt="Lirik Tersinkron & Terjemahan" width="240"><br>
      <sub><b>Lirik Tersinkron</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-04-library.png" alt="Pustaka Rapi & Rekap Musik" width="240"><br>
      <sub><b>Pustaka &amp; Rekap</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-05-search.png" alt="Jelajah Mood & Chart Dunia" width="240"><br>
      <sub><b>Jelajah &amp; Chart</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-06-privacy.png" alt="Musik Lokal & Privasi Tanpa Pelacak" width="240"><br>
      <sub><b>Lokal &amp; Tanpa Pelacak</b></sub>
    </td>
  </tr>
</table>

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

YonSound tidak memuat iklan, SDK pelacak, maupun analitik pihak ketiga. Pustaka lokal, lagu yang disukai, playlist lokal, dan riwayat pemutaran hanya disimpan secara lokal di perangkat pengguna. Permintaan pencarian, pemutaran stream, dan pengambilan lirik dikirim langsung dari perangkat ke layanan terkait (YouTube/YouTube Music dan LRCLIB) hanya saat fitur tersebut digunakan.

Untuk memantau kesehatan rilis tanpa melacak pengguna, aplikasi Android mengirim maksimal **1 ping anonim per hari (UTC)** ke `https://yonsound.my.id/api/pulse` yang hanya berisi `platform`, `version`, dan `dailyToken` acak yang dirotasi setiap hari di perangkat (di-hash satu arah dengan tanggal UTC di server). Tidak ada alamat IP, User-Agent, ID perangkat permanen, akun, maupun riwayat lagu yang dicatat atau disimpan. Fitur ini bersifat **opt-out** dan dapat dimatikan kapan saja melalui **Pengaturan → Statistik Anonim Harian**. Lihat [kebijakan privasi lengkap](https://yonsound.my.id/privacy) dan [kebijakan privasi Windows](desktop/PRIVACY.md) untuk rincian lebih lanjut.

## Lisensi

Kode sumber YonSound memakai [Mozilla Public License 2.0 (MPL-2.0)](LICENSE). Nama **YonSound**, logo, dan ikon aplikasi tidak termasuk dalam lisensi kode sumber — lihat [atribusi proyek, merek dagang, dan dependensi](NOTICE.md) untuk rincian lengkap.
