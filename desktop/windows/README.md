# YonSound Studio • Pratinjau Windows x64

**Hanya untuk pengujian internal.** Build lokal tidak menerbitkan rilis, tidak menjalankan build Android, dan tidak menyentuh Microsoft Store. Tidak perlu Java terpasang di komputer tujuan. Build membawa runtime Java dari JDK 21, bukan seluruh toolchain.

## Buat paket

Di root repositori yang memuat perubahan Compose, pakai **Windows x64**, PowerShell x64 7.4+, JDK 21 x64 (`JAVA_HOME`), Gradle 8.11.1 (`gradle.bat` di PATH), dan Inno Setup 6.3+ (`ISCC.exe` di lokasi standar atau PATH). Jika berbeda, tambahkan `-InnoCompiler 'C:\lokasi\ISCC.exe'`. Untuk build tanpa konfigurasi Google bawaan, gunakan lingkungan bersih tanpa variabel Supabase.

```powershell
./desktop/windows/build-preview.ps1 -ValidateOnly
$out = ./desktop/windows/build-preview.ps1
Get-ChildItem -LiteralPath $out
Get-Content -LiteralPath "$out/sha256sums.txt"
```

`-ValidateOnly` hanya memeriksa berkas masukan dan versi, bisa di Linux. Build penuh menjalankan `test installDist` pada proyek `desktop` saja, memeriksa versi JAR, launcher, JavaFX Media dan Skiko Windows, lalu membuat app image serta installer melalui `setup.iss` asli. Versi mengikuti `versionName` Android, bukan nomor rilis desktop baru. Versi yang sama **bukan** bukti upgrade dari versi lama.

Folder unik `desktop/build/windows-preview/<id>/` berisi:

* `Yonsound-v<versi>-Windows-x64-Setup.exe` dan `...-Portable.zip`. Ekstrak seluruh ZIP sebelum membuka `YonSound/YonSound.exe`. Keduanya memakai folder data per pengguna yang sama.
* `build-info.json`: versi, sumber versi, revisi Git dan status perubahan lokal (null bila tanpa Git), toolchain, hash JAR dan status tanda tangan.
* `sha256sums.txt`: SHA-256 kedua paket dan metadata. Cocokkan dengan catatan tepercaya yang terpisah. Hash bersama berkas tidak membuktikan identitas penerbit.

Default **tanpa tanda tangan**. Pertahankan SmartScreen. Bila sudah ada layanan penandatanganan tepercaya, pemilik dapat memberikan script block lokal `-SignFile` yang menerima satu path, menandatangani berkas di tempat, dan memberi timestamp. Skrip memeriksa Authenticode launcher dan installer sebelum membuat hash; uninstaller tidak ditandatangani hook ini. Tidak ada kunci atau login di workflow. Jangan bagikan build pengujian ini sebagai rilis resmi.

## Uji di Windows sekali pakai

Gunakan profil/VM kosong dengan desktop interaktif dan **tanpa data YonSound asli**. Script menolak profil yang terdeteksi sudah dipakai. Ia memasang program, menulis playlist dan riwayat sintetis, menjalankan program dari installer dan ZIP tanpa Java sistem di PATH, lalu mencopot instalasi dan memeriksa kedua penanda tetap tersimpan. Jika gagal, buang VM, jangan ulangi pada profil berisi data.

```powershell
# Uji instalasi baru dan pasang ulang versi yang sama
./desktop/windows/smoke-preview.ps1 -Artifacts $out -DisposableProfile
```

Uji upgrade pada **VM kosong lain**, dengan installer Inno resmi lebih lama dan SHA-256 yang sudah diverifikasi secara terpisah. Isi `$out`, `$oldSetup`, `$trustedHash` sesuai lokasi di VM kedua:

```powershell
./desktop/windows/smoke-preview.ps1 -Artifacts $out -DisposableProfile -BaselineInstaller $oldSetup -BaselineSHA256 $trustedHash
```

Pastikan juga secara manual: jalankan tanpa JDK terpasang, cek audio lokal dan jaringan, buka ulang aplikasi, cek playlist dan Rewind dari UI, uji DPI 100%/150%, pintasan, dan uninstall tanpa menyentuh `%LOCALAPPDATA%\YonSound`. Identitas Inno dan jalur instalasi `%LOCALAPPDATA%\Programs\YonSound` dipertahankan. Uji otomatis hanya memeriksa jendela responsif dan persistensi berkas; tidak menilai suara atau tampilan.

## Workflow opsional

`.github/workflows/desktop-windows-preview.yml` hanya merespons **Run workflow** manual setelah diintegrasikan pemilik ke default branch. Pilih ref tepercaya yang memuat seluruh perubahan desktop. Job Windows menjalankan build unsigned dan uji instal/pasang ulang, menyimpan artefak 7 hari hanya jika lulus; tidak membuat tag, rilis GitHub, paket Store, atau APK. Upgrade lintas versi tetap perlu baseline tepercaya terpisah. Tidak ada workflow yang perlu dijalankan untuk menggunakan skrip lokal.
