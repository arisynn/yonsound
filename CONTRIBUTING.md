# Berkontribusi ke YonSound

Laporkan bug lewat [GitHub Issues](https://github.com/arisynn/yonsound/issues/new/choose). Sertakan versi YonSound, platform, langkah untuk memunculkan masalah, serta hasil yang diharapkan. Hapus informasi akun, token, dan kredensial proxy dari tangkapan layar atau log.

Untuk mengusulkan perubahan, buat cabang dari `main`. Jelaskan dampaknya pada Android atau Windows dan cantumkan pemeriksaan yang sudah dijalankan di pull request.

## Build pengembangan

### Android

Siapkan JDK 17, Android SDK Platform 35 dengan Build Tools 35.0.0, dan Gradle 8.11.1. Jalankan dari root repositori.

```sh
gradle :app:assembleDebug
```

APK debug dibuat di `app/build/outputs/apk/debug/`. Pemeriksaan unit untuk aplikasi tersedia lewat `gradle :app:testDebugUnitTest`. Pemeriksaan unit untuk mesin tersedia lewat `gradle :yonsound-engine:testDebugUnitTest`.

### Windows

Lihat [panduan Windows](desktop/README.md) untuk membangun dari sumber rilis Windows, membuat paket Microsoft Store, dan mengonfigurasi koneksi Google.

## Rilis GitHub

1. Naikkan `versionName` dan `versionCode` di [app/build.gradle.kts](app/build.gradle.kts) untuk versi aplikasi yang baru. Perbarui [catatan rilis](CHANGELOG.md).
2. Tentukan batas pembaruan wajib di [release/minimum-supported-version-code.txt](release/minimum-supported-version-code.txt). Jika rilis opsional untuk versi sebelumnya, pakai opsi `allow_older_min_version` saat menjalankan workflow.
3. Jalankan [Release builds](.github/workflows/release.yml) dari `main`. Workflow menghasilkan APK bertanda tangan secara default. Opsi `publish` memasang paket dan checksum di GitHub Releases. Saat opsi ini dimatikan, hasil build tersedia sebagai artefak Actions.

Workflow memeriksa nama paket, versi, sertifikat penandatanganan rilis, dan SHA-256 APK. Untuk memperbarui instalasi yang sudah terpasang, gunakan kunci rilis yang sama melalui GitHub Actions Secrets.
