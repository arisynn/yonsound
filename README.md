<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/branding/wordmark-dark.svg">
    <img src="docs/branding/wordmark-light.svg" alt="YonSound" width="300">
  </picture>
  <p>Pemutar musik open-source buat Android. Simpel, tanpa iklan, dan nggak ngumpulin data pribadi.</p>
  <p><a href="https://yonsound.my.id">yonsound.my.id</a> · <a href="https://github.com/arisynn/yonsound/releases/latest">Unduh APK</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="https://sociabuzz.com/karisyono/tribe">Traktir Kopi</a></p>
</div>

<div align="center">
  <img src="docs/branding/splash-banner.gif" alt="Animasi splash emblem Vinyl-Wave YonSound" width="560">
</div>

## Unduh

| Platform | Paket | Catatan |
| --- | --- | --- |
| Android 8.0+ | [APK Terbaru](https://github.com/arisynn/yonsound/releases/latest) | Langsung install APK-nya. Kalau update, tinggal timpa versi sebelumnya. |
| Desktop (Windows &amp; Linux) | Menyusul | Lagi ditahan dulu karena tampilannya mau dirombak ulang biar sebanding sama versi Android. [Catatan desktop](desktop/README.md) |

## Tampilan Aplikasi

<div align="center">
  <img src="docs/screenshots/preview-showcase.png" alt="Pratinjau YonSound Android v1.0.0 — Beranda, Pemutar Vinyl, dan Lirik Tersinkron" width="100%">
</div>

<table align="center">
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-01-vinyl.png" alt="Pemutar Vinyl dan AOD" width="240"><br>
      <sub><b>Pemutar Vinyl &amp; AOD</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-02-home.png" alt="Beranda Pastel Blue Mist" width="240"><br>
      <sub><b>Beranda</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-03-lyrics.png" alt="Lirik Tersinkron" width="240"><br>
      <sub><b>Lirik Tersinkron</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-04-library.png" alt="Pustaka dan Rekap" width="240"><br>
      <sub><b>Pustaka &amp; Rekap</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-05-search.png" alt="Cari dan Chart Dunia" width="240"><br>
      <sub><b>Cari &amp; Chart</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/preview-06-privacy.png" alt="Musik Lokal dan Privasi" width="240"><br>
      <sub><b>Lokal &amp; Bebas Pelacak</b></sub>
    </td>
  </tr>
</table>

## Yang ada di dalamnya

- **Streaming YouTube Music + Musik Lokal:** Cari lagu, lihat chart, dan putar audio yang bersumber dari **YouTube Music**, atau gabungkan koleksi lokal (FLAC, MP3, M4A, OGG, WAV) dari folder pilihanmu sendiri tanpa nyampur rekaman suara/WA.
- **Mode Offline & Folder Pustaka:** Kelompokkan playlist, album, atau artis ke dalam folder, lalu simpan offline ke penyimpanan internal aplikasi biar tetap jalan tanpa kuota.
- **Pemutar Vinyl & Always-On Display:** Piringan vinyl yang muter lengkap dengan sorot lampu, jarum/tonearm yang ngikutin progres lagu, dan slider volume di papan. Kalau didiamkan 8 detik, layar masuk mode redup AOD yang tetap hidup animasinya—tinggal ketuk atau tekan Kembali buat munculin kontrol lagi.
- **Lirik Tersinkron & Rekap:** Lirik jalan dari LRCLIB (plus romanisasi di HP & kartu bagikan lirik), lagu yang disukai, serta Rekap Musik lokal.
- **Radio & Antrean Pintar:** Otomatis nyari lagu lanjutan yang nyambung berdasarkan metadata dan versi rekamannya.

## Struktur Repo

| Modul | Isi |
| --- | --- |
| [app](app/) | Aplikasi Android (Jetpack Compose). |
| [yonsound-engine](yonsound-engine/) | Mesin katalog, cipher, streaming, Media3, dan pustaka lokal. |
| [yonsound-queue](yonsound-queue/) | Logika antrean dan Smart Radio. |
| [desktop](desktop/) | Versi desktop (Windows &amp; Linux, sedang dalam rencana perombakan UI). |

Kalau mau ikut kontribusi atau build sendiri, cek [CONTRIBUTING.md](CONTRIBUTING.md). Aset logo & ikon ada di [docs/branding](docs/branding/README.md).

## Sumber Layanan & Privasi

YonSound adalah proyek independen (tidak berafiliasi dengan YouTube maupun Google). Pencarian lagu, chart, sampul album, dan stream audio daring diambil langsung dari **YouTube / YouTube Music**, sedangkan lirik tersinkron diambil dari **LRCLIB**.

YonSound nggak pakai iklan, tracker, atau SDK analitik pihak ketiga. Playlist, lagu yang disukai, folder lokal, dan riwayat putar semuanya disimpan di perangkat kamu sendiri. Permintaan cari lagu, streaming, dan lirik cuma dikirim langsung dari HP ke YouTube Music dan LRCLIB pas kamu lagi pakai fiturnya.

Untuk memantau apakah versi rilis berjalan normal tanpa melacak siapa pun, aplikasi Android cuma kirim maksimal **1 ping anonim per hari (UTC)** ke `https://yonsound.my.id/api/pulse` berisi `platform`, `version`, dan `dailyToken` acak yang ganti tiap hari (di-hash satu arah bersama tanggal UTC di server). Nggak ada IP, User-Agent, ID HP, akun, atau riwayat lagu yang dicatat. Kalau tetap nggak nyaman, tinggal matikan kapan saja di **Pengaturan → Statistik Anonim Harian**. Detail lengkap ada di [yonsound.my.id/privacy](https://yonsound.my.id/privacy).

## Lisensi

Kode sumbernya memakai lisensi [MPL-2.0](LICENSE). Nama **YonSound**, logo, dan ikon aplikasi tidak termasuk dalam lisensi kode sumber — cek [NOTICE.md](NOTICE.md) untuk detail merek dan dependensi pihak ketiga.
