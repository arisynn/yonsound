# Lisensi, merek dagang, dan atribusi YonSound

Hak cipta © 2026 Karisyono dan kontributor YonSound. Atribusi setiap perubahan tercatat di [riwayat repositori](https://github.com/arisynn/yonsound/commits/main/).

## Ringkasan Lisensi Proyek

| Cakupan | Lisensi | Ketentuan Utama |
| --- | --- | --- |
| Kode sumber aplikasi, mesin pemutaran, dan ikon UI (`YonsoundIcons.kt`) | [Mozilla Public License 2.0 (MPL-2.0)](LICENSE) | Kode boleh dipakai, dimodifikasi, dan didistribusikan ulang; perubahan pada file berlisensi MPL-2.0 wajib tetap dibuka. |
| Font UI **YonSound Sans** (`app/src/main/res/font/yonsound_sans_*.otf` & `tools/fonts/build_yonsound_sans.py`) | [SIL Open Font License 1.1 (OFL-1.1)](https://openfontlicense.org/) | Boleh dibundel dan dimodifikasi untuk distribusi FOSS (termasuk F-Droid) dengan **Reserved Font Name: `"YonSound Sans"`** — versi modifikasi dilarang memakai nama `"YonSound Sans"`. |
| Nama **"YonSound"**, logo, emblem Vinyl-Wave, ikon aplikasi, wordmark (`YonSoundWordmark-Regular.otf`), animasi splash/outro, serta aset merek di [docs/branding](docs/branding/) & `assets/branding/` | **Hak Cipta & Merek Dagang Dilindungi** *(bukan MPL-2.0)* | Tidak termasuk lisensi kode terbuka. Pihak ketiga yang merilis versi modifikasi/fork wajib mengganti nama, logo, wordmark, dan ikon aplikasi. Distribusi rilis resmi YonSound tanpa modifikasi (termasuk oleh F-Droid) tetap diizinkan. |

[GitHub Releases](https://github.com/arisynn/yonsound/releases) menyediakan tautan ke rilis dan tag yang bersesuaian.

## Komponen pihak ketiga

| Komponen | Penggunaan | Pemberitahuan lisensi upstream |
| --- | --- | --- |
| Mozilla Rhino 1.8.1 | Eksekusi sandbox JavaScript cipher pemutar di mesin Android | [MPL-2.0](https://github.com/mozilla/rhino/blob/master/LICENSE.txt) |
| AndroidX dan Jetpack Compose | Antarmuka dan integrasi Android | [Apache 2.0](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt) |
| AndroidX Media3 1.5.1 | Pemutaran dan sesi media Android | [Apache 2.0](https://github.com/androidx/media/blob/1.5.1/LICENSE) |
| Coil 2.7.0 | Pemuatan sampul di Android | [Apache 2.0](https://github.com/coil-kt/coil/blob/2.7.0/LICENSE.txt) |
| Kotlin Coroutines 1.9.0 | Operasi asinkron di Android dan Windows | [Apache 2.0](https://github.com/Kotlin/kotlinx.coroutines/blob/1.9.0/LICENSE.txt) |
| OkHttp 4.12.0 | Koneksi HTTP di Android dan Windows | [Apache 2.0](https://github.com/square/okhttp/blob/parent-4.12.0/LICENSE.txt) |
| OpenJFX | Antarmuka dan pemutaran Windows | [GNU GPLv2 dengan pengecualian Classpath pada berkas yang ditetapkan](https://github.com/openjdk/jfx/blob/master/LICENSE) |
| Google desugar_jdk_libs | Dukungan API Java di Android | [GNU GPLv2 dengan pengecualian Classpath pada berkas yang ditetapkan](https://github.com/google/desugar_jdk_libs/blob/master/LICENSE) |
| JSON-java 20240303 | Pembacaan JSON di desktop dan pengujian JVM | [Public domain](https://github.com/stleary/JSON-java/blob/20240303/LICENSE) |

Versi dependensi didefinisikan di [aplikasi Android](app/build.gradle.kts), [mesin pemutaran](yonsound-engine/build.gradle.kts), dan [aplikasi desktop](desktop/build.gradle.kts).
