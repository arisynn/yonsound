# v0.3.4 — konfigurasi klien dan kesehatan jalur

## Diagnostik dan struktur engine

Pasang logger dengan `engine.setDiagnosticsLogger { event -> ... }`. Event memuat operasi,
alasan, nama profil klien bila tersedia, tahap identitas, dan status HTTP bila diketahui.
Cookie, URL permintaan, dan pesan mentah dari pengecualian tidak dicantumkan. Berikan `null`
untuk mematikan logger.

`engine.flags.value.routeHealth` merangkum tahap identitas, kumpulan dan label proxy aktif,
status serta waktu pemeriksaan sesi, dan klien terakhir yang berhasil membuka audio. Sesi
tersimpan tanpa konfirmasi server dilaporkan sebagai `UNCONFIRMED`. Engine mendelegasikan
pemutaran dan antrean ke `YonsoundPlayback`, akun ke `YtMusicAccount`, serta operasi pustaka
ke `YonsoundLibrary`.

## Cadangan penyegaran sesi

Saat penyegaran WebView diaktifkan dan tidak menghasilkan cookie sesi baru, engine memeriksa
sesi yang tersimpan melalui permintaan profil akun yang sudah ada. Pemeriksaan dilakukan
paling sering sekali per 15 menit. Penolakan HTTP 401 atau 403 menandai sesi kedaluwarsa
dan mengaktifkan alur masuk ulang. Timeout dan gangguan jaringan tidak mengubah status sesi.

## Konfigurasi klien YouTube

Versi klien dan User-Agent untuk `VISIONOS`, `ANDROID_VR`, `TV_AUTH`, `IOS`, `WEB_REMIX`, dan `WEB`
dapat diganti dari konfigurasi engine. Setiap kolom dan profil yang tidak dicantumkan memakai
nilai bawaan. Gunakan versi dan User-Agent yang sesuai satu sama lain, terutama untuk `IOS`
dan `ANDROID_VR` karena User-Agent bawaannya memuat nomor versi.

Simpan `youtube-clients.json` di direktori yang dikembalikan oleh
`context.getExternalFilesDir(null)`, misalnya `Android/data/com.yonsound.app/files/`, lalu
mulai ulang aplikasi. Engine membaca berkas sebelum permintaan pertama. Jika berkas tidak ada
atau gagal dibaca, engine memakai nilai bawaan. Host juga dapat menerapkan konfigurasi saat
berjalan lewat `engine.setYouTubeClientConfig(YouTubeClientConfig.fromJson(json))`. Berikan
`YouTubeClientConfig()` untuk kembali ke nilai bawaan selama proses berjalan.

Contoh format dengan pasangan bawaan iOS saat ini

```json
{
  "IOS": {
    "clientVersion": "21.26.4",
    "userAgent": "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
  }
}
```

Permintaan pemutar memakai pasangan yang sama pada header dan payload, lalu membawa
User-Agent yang dipakai ke permintaan audio. Resolve berikutnya memuat ulang URL stream
dengan konfigurasi baru. Stream yang sedang diputar tetap memakai header asalnya.
Profil internal dari dependensi NewPipe dikelola oleh versi dependensi tersebut.
