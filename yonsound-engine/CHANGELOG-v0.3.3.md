# v0.3.3 — pemeriksaan sesi saat app dibuka

Dibandingkan v0.3.2. Hasil audit: klien akun (TV_AUTH) baru dipanggil bila VISIONOS dan ANDROID_VR
gagal, jadi di pemakaian normal cookie jarang diperbarui dan sesi mati baru ketahuan saat akun
dibutuhkan.

## Perubahan
- `initialize()` kini memanggil `keepAlive()` di latar belakang: satu panggilan `account/account_menu`
  bila sesi belum dikonfirmasi server dalam 12 jam. Respons ikut menyerap `Set-Cookie` baru, dan
  sesi mati (401/403) ketahuan lebih awal, dengan `SESSION_EXPIRED` seperti di v0.3.2.
- Waktu konfirmasi terakhir disimpan di sesi (`lastCheckedAtEpochMs`, opsional, aman untuk data lama).
  Sesi yang ditolak tidak diberi cap, jadi dicek lagi tiap app dibuka sampai pengguna masuk ulang.
- Probe saat klien akun ditolak LOGIN_REQUIRED kini jalan di luar jalur resolve, jadi tidak menambah
  latensi lagu.
- Cap waktu disimpan dari salinan sesi terbaru, jadi cookie yang diserap saat probe tidak tertimpa.

## Tetap berlaku dari v0.3.2
Penyegaran WebView masih mati secara default. Koreksi: deteksi tidak lagi menunggu klien akun terpakai.

## Belum diuji
Sama seperti v0.3.2: belum di-compile dengan Gradle/Android SDK dan belum diuji di perangkat. Tes
pure-JVM kini 25 kasus (6 baru untuk `keepAlive`), lulus dengan kompiler Kotlin 2.0.21.
