# Next Update Notes — YonSound (`v1.2.0-beta4` → `v1.2.0`)

Catatan pembaruan berikutnya berdasarkan hasil pengujian langsung **`v1.2.0-beta3`** di perangkat (**Android 17 · HyperOS 4**).

---

## 1. Hapus Latar Belakang / Layer ke-0 di Belakang Bottom Dock (`BottomDockCoordinator.kt`)

- **Temuan screenshot:** Di belakang kapsul Mini-Player & Bottom Tab masih ada tirai gradient `scrimBrush` (`0.42f → 0.85f → 0.96f` warna background) di `YonsoundBottomDockBar`, sehingga tombol & pil kaca tidak terlihat benar-benar mengambang bebas di atas konten.
- **Perbaikan:** Hapus `drawBehind { drawRect(brush = scrimBrush, ...) }` (layer ke-0) agar Mini-Player, pil navigasi, dan orb benar-benar **floating transparan** di atas daftar konten yang bergulir.
- **File terkait:** `app/src/main/kotlin/com/yonsound/app/ui/home/BottomDockCoordinator.kt`

---

## 2. Perbaiki Warna Mini-Player di Mode Terang / Light Mode (`BottomDock.kt`)

- **Temuan screenshot:** Di Mode Terang (*Calm Porcelain*), kapsul Mini-Player terlihat terlalu gelap/kusam (mendekati hitam-hijau pekat) karena `rememberAdaptiveMiniGradient` me-lerp warna ke `#0A121C` dan 2-tone progress overlay memakai scrim hitam pekat `Color(0xFF060C14)` alpha `0.36f` / `0.70f`.
- **Perbaikan:** Pisahkan palet Mini-Player untuk **Light Mode** vs **Dark Mode**:
  - **Light Mode:** Gunakan latar **pastel lembut / frosted light artwork-tinted** (memakai `lightMutedSwatch` / `vibrantSwatch` yang di-blend cerah ke permukaan Calm Porcelain/putih lembut) + progress 2-tone halus bertema warna cover yang terang & segar + teks/ikon gelap kontras tinggi (`#162633`) dan tombol Play/Pause kontras harmonis.
  - **Dark Mode:** Pertahankan kapsul gelap adaptif sinematik yang sudah pas.
- **File terkait:** `app/src/main/kotlin/com/yonsound/app/ui/components/BottomDock.kt`

---

## 3. Beri Ruang Kanan Lebih Lega untuk Tombol Pause saat Mode Collapse (`BottomDock.kt`)

- **Temuan screenshot:** Saat mode ringkas (terutama ketika picker 3-tab dibuka dan tombol Next menyusut keluar), tombol **Play/Pause (`||`)** terlalu mepet ke tepi lengkungan kanan kapsul Mini-Player (`endPadding = 5.dp`).
- **Perbaikan:** Naikkan `endPadding` Mini-Player saat collapse & saat picker terbuka (sekitar `9–11.dp`, seimbang/konsentris dengan radius `23.dp` kapsul) supaya tombol Play/Pause duduk rapi dan tidak menempel ke pinggir kanan.
- **File terkait:** `app/src/main/kotlin/com/yonsound/app/ui/components/BottomDock.kt`

---

## 4. Deteksi Lirik Lokal (`.lrc` Se-Folder & Embedded Lyrics di Dalam `.flac` / `.mp3` / `.m4a`)

### Prinsip & Dukungan Format (100% Offline, 0 Dependensi Baru, MPL-2.0)
Lirik lokal didukung dari **kedua sumber sekaligus** dengan urutan prioritas offline-first:
1. **File `.lrc` sidecar se-folder** (prioritas #1):
   - Saat `SafLocalAudioScanner.discoverFiles()` menyusuri folder SAF, deteksi file `.lrc` di direktori yang sama dan pasangkan otomatis dengan file audio yang memiliki nama dasar (*stem*) sama (case-insensitive, mis. `Tulus - Monokrom.flac` ↔ `Tulus - Monokrom.lrc`).
   - Simpan `lrcUri: String?` pada `DiscoveredLocalFile` & `IndexedLocalFile` (atau `TrackItem` / lookup via `LocalAudioLibraryManager`).
2. **Embedded Lyrics di dalam file audio** (prioritas #2, bila tidak ada file `.lrc` terpisah):
   - **`.flac`**: Baca tag `LYRICS` & `UNSYNCEDLYRICS` (termasuk format LRC ber-timestamp `[mm:ss.xx]`) langsung dari blok `VORBIS_COMMENT` di `FlacMetadataReader.kt`.
   - **`.mp3`**: Baca frame **ID3v2 `USLT`** (sering berisi teks biasa maupun LRC `[mm:ss.xx]`) via parser header ID3v2 murni-Kotlin ringan (`LocalLyricsReader.kt`).
   - **`.m4a`**: Baca atom MP4 `©lyr` (opsional/ringan di `LocalLyricsReader.kt`).
3. **Fallback Online (`LyricsClient` / LRCLIB):**
   - Jika lagu tidak punya `.lrc` sidecar maupun embedded lyrics **dan** perangkat online, tetap lanjut cari lewat `LyricsClient.find(track)` seperti biasa.

### Perilaku Parsing & UI
- Gunakan ulang parser LRC timestamp (`[mm:ss.xx]` & `[offset:...]`) milik `LyricsClient`:
  - Jika mengandung timestamp valid → otomatis tampil sebagai **Synced Lyrics** (bergulir otomatis mengikuti lagu, 100% offline!).
  - Jika teks biasa tanpa timestamp → tampil rapi sebagai **Plain Lyrics**.
- Juga bekerja untuk lagu **hybrid local match** (lagu katalog/playlist yang dipadankan dengan file FLAC/MP3 lokal saat offline).
- **File terkait:**
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/local/FlacMetadataReader.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/local/LocalAudioIndex.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/local/LocalLyricsReader.kt` *(baru)*
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/lyrics/LyricsClient.kt`
  - `yonsound-engine/src/main/kotlin/com/yonsound/engine/YonsoundEngineImpl.kt` / `app/src/main/kotlin/com/yonsound/app/ui/player/` *(alur load lirik lokal → online)*
