# v0.3.0 — verifikasi dan login

## Perubahan
- Client stream baru: VISIONOS -> ANDROID_VR -> TV (login) -> IOS.
  WEB_REMIX_AUTH (format ter-cipher selalu dilewati) dan TV_EMBEDDED dibuang.
- Cookie akun dipakai di client TV, dengan signature/n deobfuscation dari NewPipeExtractor.
- visitorData stabil, disimpan, dan dikirim di semua request player.
- Layar login milik engine: `YtMusicLoginActivity`, dipanggil lewat `engine.openYtMusicLogin()`.
  Terbuka otomatis sekali saat diminta verifikasi (app di foreground, belum login).
- Setelah login, lagu yang gagal dicoba ulang otomatis.
- Kode event baru: `EngineEvent.Error(code = "VERIFICATION_REQUIRED")`.
- Setelah cek bot: prefetch berhenti 5 menit, client login diprioritaskan.
- Sign out sekarang juga menghapus cookie WebView (semua cookie WebView aplikasi).

## Integrasi UI
- Tombol "Masuk" cukup memanggil `engine.openYtMusicLogin()`.
- UI boleh menambah aksi "Masuk" di snackbar untuk code `VERIFICATION_REQUIRED`.

## Belum diuji
Belum di-compile atau dijalankan. Jalankan:
`./gradlew :yonsound-engine:testDebugUnitTest :yonsound-engine:assembleDebug`
