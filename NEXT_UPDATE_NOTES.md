# Next Update Notes — YonSound (Post `v1.2.1`)

Item prioritas utama dari audit teknis sudah diselesaikan di **`v1.2.1`** (`versionCode = 41`):
- [x] R8 Minification + Resource Shrinking (`app/build.gradle.kts`, `app/proguard-rules.pro`, `yonsound-engine/consumer-rules.pro`)
- [x] Isolasi *root state collection* di `YonsoundApp.kt` (`playback`, Search, Settings, Sesi sync) + anotasi `@Immutable` pada model UI utama
- [x] Hardening WebView `SupportScreen.kt` (`allowFileAccess = false`, `allowContentAccess = false`, `safeBrowsingEnabled = true`)
- [x] Trigger CI otomatis (`push` / `pull_request` di `.github/workflows/android.yml`)
- [x] Durasi Splash Screen disesuaikan menjadi `2,0 detik` (`SPLASH_SPEED_MULTIPLIER = 1.8f`)
- [x] Aksesibilitas tombol urutkan lagu di `PlaylistDetailScreen.kt`

---

## Roadmap Berikutnya (`v1.2.2+` / `v1.3.0`)

- **Pecah Mega-File (`> 1.000 LOC`)**: pecah bertahap `YonsoundPlayback.kt`, `SettingsScreen.kt`, `FolderDetailScreen.kt`, `PlaylistDetailScreen.kt`, `AppOverlaysAndDialogs.kt`, `SearchDiscoverScreen.kt`, dan `BottomDock.kt` + perbarui `docs/CODE_MAP.yml`.
- **Modul `:yonsound-core` Pure-JVM**: pisahkan kode pure-JVM dari `yonsound-engine` agar modul Desktop (`desktop/`) tidak lagi memakai glob `srcDir` manual.
- **Audit Lanjutan TalkBack**: tinjau seluruh tombol/kartu kustom sekunder agar semakin ramah pembaca layar.
