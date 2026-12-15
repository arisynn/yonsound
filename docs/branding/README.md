# Branding kit YonSound

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="wordmark-dark.svg">
  <img src="wordmark-light.svg" alt="Wordmark YonSound" width="260">
</picture>

Emblem Vinyl-Wave mengisi huruf **o** pertama pada **yonsound**. Huruf **o** kedua memakai kontur oval dari font YonSound. Lockup menempatkan emblem di dalam kata agar keduanya bergerak sebagai satu identitas.

| Aset | Penggunaan |
| --- | --- |
| [Wordmark untuk latar terang](wordmark-light.svg) dan [latar gelap](wordmark-dark.svg) | Wordmark mandiri untuk header, kartu bagikan, dan poster. |
| [PNG 512 px](../../assets/branding/wordmark/wordmark-512.png) dan [PNG 1024 px](../../assets/branding/wordmark/wordmark-1024.png) | Wordmark transparan untuk latar gelap. |
| [Lockup terang](../../assets/branding/lockup/lockup-light.svg) dan [lockup gelap](../../assets/branding/lockup/lockup-dark.svg) | Wordmark dengan emblem di dalam huruf **o** pertama dan ruang tambahan di sekelilingnya. Tersedia pula sebagai PNG transparan 1200 px untuk [latar terang](../../assets/branding/lockup/lockup-light.png) dan [latar gelap](../../assets/branding/lockup/lockup-dark.png). |
| [YonSound Wordmark OpenType](../../assets/branding/wordmark/YonSoundWordmark-Regular.otf) | Font display dengan huruf `y o n s u d`, spasi, dan kerning khusus wordmark. Fitur OpenType `calt` menampilkan emblem pada huruf **o** pertama saat mengetik `yonsound`. |
| [YonSound Sans UI Typeface](../../assets/branding/fonts/specimen-preview.png) | Keluarga font UI penuh buatan YonSound sendiri (`Regular`, `Medium`, `SemiBold`, `Bold` — 239 glyph: Latin penuh, angka tabular `0–9`, tanda baca & simbol UI, diakritik Latin-1 & Latin Extended-A, serta 146 pasangan kerning `GPOS`). Dibangun dari skrip generator [build_yonsound_sans.py](../../tools/fonts/build_yonsound_sans.py). |
| [Ikon aplikasi](app-icon.png) | Emblem Vinyl-Wave dalam PNG transparan 512 × 512. |
| [Splash vertikal](splash.gif) dan [banner animasi](splash-banner.gif) | Pratinjau GIF untuk ponsel dan README. |
| [Outro horizontal](../../assets/branding/motion/yonsound-outro.mp4) | Master H.264 1280 × 720, 3,6 detik, 60 fps, dengan SFX stereo. Logo ditahan di akhir untuk penutup video. |

| Warna | Hex | Penggunaan |
| --- | --- | --- |
| Velvet Midnight | `#0E1722` | Kanvas latar gelap |
| Slate Card Dark | `#162434` | Kartu pastel solid gelap |
| Porcelain Mist | `#F2F7FB` | Kanvas latar terang |
| Powder Mist Edge | `#E5EFF7` | Tepi & gradasi latar terang |
| Ink | `#162633` | Teks & wordmark pada latar terang |
| Frost | `#EEF5FA` | Teks & wordmark pada latar gelap |
| Slate Blue | `#47687C` | Aksen utama mode terang |
| Ice Mist | `#93BCD6` | Aksen utama mode gelap |

Pertahankan rasio wordmark **58:13** dan ruang yang sudah ada pada kanvas SVG. Pada aplikasi Android, layar pembuka dirender secara vektor native (Jetpack Compose Canvas) mengikuti koordinat kanvas yang sama agar tampil edge-to-edge di semua rasio layar, di atas permukaan **Solid Pastel Blue Mist** bertekstur kabut halus. Seluruh teks antarmuka Android & Desktop menggunakan keluarga font custom **YonSound Sans** (`Regular`, `Medium`, `SemiBold`, `Bold`) dengan fallback otomatis font sistem untuk aksara non-Latin & emoji.


## Lisensi Aset Merek & Font

- **Nama "YonSound", logo, emblem Vinyl-Wave, ikon aplikasi, wordmark (`YonSoundWordmark-Regular.otf`), dan animasi branding** merupakan aset identitas merek dengan hak cipta & merek dagang terlindungi (*tidak* termasuk lisensi MPL-2.0). Fork atau rilis modifikasi wajib mengganti nama, logo, wordmark, dan ikon aplikasi. Distribusi rilis resmi YonSound tanpa modifikasi (termasuk oleh F-Droid) tetap diizinkan.
- **Font UI `YonSound Sans`** (`app/src/main/res/font/yonsound_sans_*.otf`) dilisensikan di bawah **SIL Open Font License 1.1 (OFL-1.1)** dengan **Reserved Font Name: `"YonSound Sans"`** agar kompatibel penuh dengan distribusi FOSS/F-Droid sambil melindungi nama font aslinya.
