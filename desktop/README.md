# YonSound untuk Desktop (Windows & Linux)

> **Status saat ini:** Rilis publik desktop sementara ditangguhkan sambil menunggu perombakan antarmuka agar setara dengan versi Android.
>
> **Preview Studio:** UI utama memakai **Kotlin + Compose Multiplatform Desktop** dengan Blue Mist dan pemutar Vinyl. Backend audio JavaFX dan logika katalog/antrean yang ada dipertahankan. Windows x64 adalah target pertama; arsitektur dan OS lain belum dinyatakan lulus.
>
> [Status kesetaraan dan cara uji Studio](PARITY-STUDIO.md) · [Paket uji Windows](windows/README.md)

Unduh installer `Yonsound-v...-Windows-x64-Setup.exe` atau paket portabel `Yonsound-v...-Windows-x64-Portable.zip` dari [rilis GitHub terbaru](https://github.com/arisynn/yonsound/releases/latest) saat rilis desktop kembali tersedia. Jalankan installer (atau ekstrak paket ZIP lalu buka `YonSound.exe`) dan verifikasi integritas berkas menggunakan `sha256sums.txt`.

Gunakan Jelajah untuk mencari dan memutar lagu. Di panel kanan, Antrean menampilkan lagu berikutnya. Lirik memakai LRCLIB dan menyorot baris mengikuti pemutaran saat stempel waktu tersedia. Saat antrean hampir selesai, YonSound memilih lagu berikutnya dengan mencocokkan versi dan metadata unggahan. Lagu tanpa bukti versi yang cukup dilewati saat radio hanya mencari rekaman asli.

## Verifikasi & Privasi

- Windows Defender SmartScreen dapat menampilkan layar *"Unknown publisher"* pada installer yang belum bertanda tangan; pastikan hash file cocok dengan `sha256sums.txt` di GitHub Releases sebelum memilih **More info → Run anyway**, atau gunakan paket **Portable ZIP**.
- YonSound tidak mengumpulkan atau mengirim data pribadi pengguna ke server pihak ketiga mana pun milik pengembang; rinciannya tersedia di [kebijakan privasi Windows](PRIVACY.md).

## Impor playlist dengan Google

Provider Google dan YouTube Data API perlu diaktifkan pada proyek Supabase yang dipakai. Pada Google Cloud, daftarkan URL callback `https://<project-ref>.supabase.co/auth/v1/callback`. Tambahkan `http://127.0.0.1:14832/oauth/callback` ke daftar Redirect URLs di Supabase. Untuk distribusi, isi GitHub Actions Variables `YONSOUND_SUPABASE_URL` dan `YONSOUND_SUPABASE_PUBLISHABLE_KEY`. Pengguna dengan proyek sendiri juga bisa mengisinya di **Tentang → Pengaturan koneksi Google**.

Setelah dikonfigurasi, **Playlist → Impor dengan Google** membuka akun Google di browser default dan meminta akses baca saja ke playlist YouTube. Token Google dipakai selama impor dan disimpan di memori. Playlist hasil impor tersimpan secara lokal.

## Build

Siapkan JDK 21 dan Gradle 8.11.1, lalu jalankan `gradle --project-dir desktop test installDist` dari root repositori. Buka launcher di `desktop/build/install/YonSound/bin/`. Opsi `--classic` membuka UI pembanding. Target platform JavaFX otomatis mengikuti OS host atau bisa ditentukan lewat `-Pyonsound.targetPlatform=win|linux|linux-aarch64`. Workflow rilis Windows membundel runtime memakai `jpackage` (`desktop/build-app-image.ps1`) dan membuat installer EXE dengan Inno Setup (`desktop/setup.iss`) serta paket portabel ZIP.

## Microsoft Store

Workflow manual **Package for Microsoft Store** menghasilkan MSIX x64 untuk pengajuan ke Partner Center. Reservasi nama aplikasi di akun developer Microsoft Store, lalu gunakan nilai **Package/Identity/Name**, **Package/Identity/Publisher**, dan **Package/Properties/PublisherDisplayName** dari halaman Product identity sebagai input workflow.

Ajukan MSIX dari artefak workflow ke Partner Center dan sertakan [kebijakan privasi Windows](PRIVACY.md). Microsoft menandatangani paket yang disetujui dan mendistribusikannya melalui Store. Installer EXE dari GitHub memiliki reputasi SmartScreen terpisah.
