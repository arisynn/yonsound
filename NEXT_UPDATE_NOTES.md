# Next Update Notes — YonSound

Catatan rencana untuk rilis berikutnya (post-**`v1.1.2`**).

---

## Yang Belum Dikerjakan (Ditangguhkan Sengaja)

### 1. Redesign & Hardening `yonsound-web` (`projects/yonsound-web/`)
- Dikerjakan terpisah saat redesign website resmi `yonsound.my.id`.
- Sekaligus evaluasi migrasi daftar supporter Android (`SupportScreen.kt`) agar lewat endpoint `yonsound.my.id` (`SEC-02`) dan hardening halaman web/session API (`WEB-01`–`WEB-04`).

### 2. Perbaikan & Redesign Modul Desktop (`desktop/`)
- Dikerjakan saat pengembangan Desktop (Compose Multiplatform) dilanjutkan kembali (`DSK-01`–`DSK-09`):
  - Pindahkan I/O disk `DesktopPlayer` ke `Dispatchers.IO`.
  - Gunakan occurrence key untuk `QueueOrigin` + `QueueDecision.RefillGate` di `extendQueue`.
  - Guard `::audio.isInitialized` di `StudioEngine`.
  - Tambahkan parameter `state` pada alur OAuth PKCE di `GooglePlaylists`.

### 3. Optimasi Lanjutan Engine & CI (P2/P3)
- Deduplikasi panggilan `FEmusic_home` di `SmartMixCurator.kt`, optimasi regex `YonsoundScriptParser`, propagasi sisa `deadlineMs` ke per-request `callTimeout` + `Call.cancel()`, serta pembersihan dead code ringan.
- Pin GitHub Actions pihak ketiga ke commit SHA penuh (`CI-01`) dan migrasi kepemilikan `SesiClient` ke `PlayerViewModel` agar tahan rotasi layar (`APP-07`).
