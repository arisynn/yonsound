# Plan Fitur: Sesi (*Listen Together*) — YonSound

> Dokumen ini ditulis dengan bahasa sederhana supaya mudah dipahami alur, biaya, dan batasannya sebelum mulai dibuat.

---

## 1. Gambaran Sederhana: Bagaimana Cara Kerjanya?

Bayangkan kamu dan temanmu **sama-sama punya YonSound**. Saat kamu jadi **Host** (pembuat sesi):

1. Kamu menekan tombol **Sesi** (slot ke-4 di Now Playing setelah tombol `Info` pindah ke Kontrol Audio).
2. Aplikasi membuat sebuah **Sesi** dengan kode pendek, misalnya **`YON482`**, dan langsung memberi link undangan **`https://yonsound.my.id/join/YON482`** (siap dibagikan ke WhatsApp).
3. Temanmu cukup klik link di WhatsApp → **YonSound langsung terbuka dan otomatis terhubung** ke sesi tersebut. *(Ada juga opsi **gabung pakai kode**, disembunyikan secara rapi di balik toggle kecil `"Punya kode? Gabung"` agar layar awal tetap bersih.)*
4. **Penting:** Aplikasi **TIDAK** mengirim suara/file lagu lewat internet dari HP kamu ke HP teman!
   - Server hanya menyimpan **"catatan kecil"** (kurang dari 1 KB), isinya:
     - Sedang memutar lagu apa (`trackId`, judul, artis, thumbnail)
     - Sedang **Play** atau **Pause**
     - Di detik keberapa (`positionMs`) + **jam server saat tombol ditekan** (`serverUpdatedAtMs`)
     - Antrean lagu bersama (opsional di Fase 2)
5. HP temanmu otomatis membuka `trackId` yang sama, memutar dari streaming-nya sendiri, lalu melompat ke detik yang sama denganmu!

> **Analogi gampang:** Kayak nonton YouTube bareng sambil teleponan — bukan kamu yang nge-share layar video, tapi server cuma kasih tahu *"Eh, semua sekarang buka video X, play di menit 01:20!"*.

---

## 2. Pakai Server Apa? (Biar Gratis & Cocok dengan Project Sekarang)

Karena YonSound **sudah migrasi ke Firebase (`yonsound-official`)**, kita **tidak perlu sewa server VPS** dan **tidak perlu bikin akun baru**.

Ada 2 pilihan di dalam Firebase (keduanya punya **Free Tier / Spark Plan gratis tanpa kartu kredit**):

| Pilihan | Kelebihan | Kekurangan | Rekomendasi |
|---|---|---|---|
| **Firebase Realtime Database** *(RTDB)* | **Paling pas untuk sinkronisasi cepat** (latensi ~50–150 ms), fitur **presence / otomatis hapus user saat koneksi putus** (`onDisconnect()`), kuota gratis 1 GB storage + 10 GB/bulan bandwidth (data teks cuma beberapa KB → bisa ribuan sesi/bulan!). | Perlu aktifkan Realtime Database (1 klik di Firebase Console) & rule terpisah dari Firestore. | **Rekomendasi Utama** |
| **Cloud Firestore** (yang sudah aktif) | Tidak perlu aktifkan layanan baru. | Tidak punya `onDisconnect()` bawaan, kuota *writes/reads* lebih ketat untuk sync detik-per-detik (50K read / 20K write per hari). | Cocok untuk MVP kecil saja |

> **Catatan teknis:** Tidak pakai login Google wajib — pakai **Firebase Anonymous Auth** (gratis, otomatis di belakang layar tanpa form login!) supaya tiap pengguna punya ID sementara yang aman tanpa menyimpan nama asli/email/HP.

---

## 3. Cara Menjaga Agar Lagu Tetap Kompak (Sinkronisasi Waktu)

Masalah paling umum di fitur *Listen Together* adalah *"Kok di HP teman agak telat 2 detik?"*. Solusinya gampang dan sudah standar dipakai di aplikasi musik besar:

1. **Rumus Posisi Saat Ini** (tidak perlu kirim update tiap detik!):
   - Saat Host tekan Play/Pause/Seek, Host menulis satu kali:
     ```json
     {
       "trackId": "dQw4w9WgXcQ",
       "isPlaying": true,
       "positionMs": 45000,
       "updatedAtServerMs": 1797855000000
     }
     ```
   - HP Pendengar menghitung posisi target:
     ```
     selisihWaktu = (jamServerSekarang - updatedAtServerMs)
     posisiTarget = isPlaying ? positionMs + selisihWaktu : positionMs
     ```
2. **Koreksi Halus (supaya tidak patah-patah):**
   - Kalau meleset **< 350 ms** → **biarkan** (telinga manusia hampir tidak merasa, musik tetap mulus).
   - Kalau meleset **350 ms – 1.500 ms** → percepat/perlambat sedikit kecepatan putar (`1.04x` / `0.96x`) selama beberapa detik sampai pas (atau seek halus).
   - Kalau meleset **> 1.500 ms** → langsung **seek** ke `posisiTarget`.
3. **Koreksi Beda Jam HP (*Clock Offset*):**
   - Saat baru masuk ruang, aplikasi membaca selisih jam HP dengan jam server Firebase (`/.info/serverTimeOffset`) supaya walaupun jam HP teman maju/mundur 2 menit, lagu tetap sinkron akurat!

---

## 4. Aturan Main & Kasus Khusus (Supaya Tidak Bingung)

| Situasi | Apa yang terjadi? |
|---|---|
| **Lagu lokal (FLAC/MP3 di HP Host)** | File lokal tidak ada di HP teman! Jadi Host harus pakai lagu streaming — jika Host memutar file lokal, tampilkan pemberitahuan lembut *"Lagu lokal hanya diputar di perangkatmu"* atau coba cari padanan streaming (`youtubeId`) jika ada. |
| **Koneksi teman sempat putus / buffering** | Begitu online lagi, HP teman otomatis menghitung ulang `posisiTarget` lalu menyusul ke detik Host sekarang (tidak perlu keluar-masuk ruang). |
| **Siapa yang boleh kontrol lagu?** | Di **MVP (Fase 1)**: **hanya Host** yang bisa Play/Pause/Next/Seek (lebih stabil & tidak rebutan). Di **Fase 2**: bisa ditambah saklar *"Izinkan teman ikut atur lagu"*. |
| **Host menutup aplikasi / keluar ruang** | Ruang otomatis ditandai selesai (atau pindah Host ke pendengar berikutnya jika diinginkan). Ruang lama otomatis dibersihkan (mis. lewat TTL 6 jam). |
| **Nama & privasi** | Tidak butuh akun, tidak menyimpan riwayat lagu ruang setelah ruang ditutup. Pengguna cukup pakai nama panggilan opsional (mis. *"Kari"* / *"Tamu 2"*). |
| **Kuota internet & Play Protect** | Tetap aman untuk Play Protect — **tidak butuh permission berbahaya baru** (cukup `INTERNET` yang sudah ada). |

---

## 5. Tampilan UI, Nama, & Link WhatsApp (Minimalis & Konsisten)

- **Satu pintu saja (simple & tidak penuh):**
  - Cukup **1 tombol** bernama **`Sesi`** (*EN:* **`Session`**) di slot ke-4 baris aksi Now Playing (setelah `Info` pindah ke Kontrol Audio).
  - **Custom Icon:** buat ikon baru `DualStateIcon` (`Line` + `Solid`) di `YonsoundIcons.kt` yang serasi dengan garis & ketebalan ikon YonSound lainnya (mis. dua lingkaran/headphone atau gelombang sinyal sinkron — minimalis 24dp).
- **Display Name khusus `Sesi` (disimpan lokal):**
  - Pengguna bisa mengatur **Display Name** (nama tampilan) yang **hanya dipakai di dalam fitur `Sesi`**, tidak mempengaruhi akun/profil lain.
  - Disimpan **100% lokal di HP** (`SharedPreferences`, mis. `yonsound_session_prefs` → `session_display_name`). Tidak butuh login Google dan tidak disimpan permanen di server.
- **Berbagi Link ke WhatsApp (Android App Links):**
  - Karena **`yonsound.my.id`** sudah live di Vercel, kita pakai **Android App Links resmi**:
    - Format link pendek: **`https://yonsound.my.id/join/YON482`**
    - Di **`yonsound-web`**:
      - Tambahkan `public/.well-known/assetlinks.json` (`package_name: com.yonsound.app` + SHA-256 keystore rilis resmi `B7:E1:4C:39:4B:2E:8C:2D:10:5F:40:CA:A9:B7:FE:43:47:67:04:44:AF:87:08:7E:AE:90:F5:35:11:13:BD:3C`).
      - Tambahkan halaman fallback **`/join/[code]`** dengan Open Graph preview (biar di WhatsApp muncul kartu pratinjau bagus!). Jika teman belum install YonSound, otomatis tampil tombol **Unduh APK** langsung dari `yonsound.my.id`.
    - Di **Android `AndroidManifest.xml`**:
      - Tambahkan `<intent-filter android:autoVerify="true">` untuk `https://yonsound.my.id/join/*` (**0 permission tambahan**, tetap aman Play Protect!).
      - Klik link di WA → Android **langsung membuka YonSound** dan **otomatis terhubung** ke sesi tersebut.
- **Kapasitas Pengguna per Sesi (Firebase Spark Gratis):**
  - **Batas keras Spark Plan (seluruh database):** **100 koneksi bersamaan** (*simultaneous connections*), 1 GB storage, 10 GB/bulan download.
  - **Rekomendasi ideal per sesi:** **2–10 orang** (paling responsif & rapi).
  - **Batas aman yang disarankan di rules:** **maks. 20 orang per sesi** (contoh: 50 sesi × 2 orang, 10 sesi × 10 orang, atau 5 sesi × 20 orang aktif bersamaan — gratis Rp 0).
  - Jika nanti ramai >100 pengguna aktif di sesi **pada detik yang sama**, tinggal naik ke Blaze Plan (RTDB kuat hingga 200.000 koneksi bersamaan).
- **Isi bottom sheet `Sesi`:**
  1. **Belum di sesi:**
     - Field ringkas **Display Name** (opsional, otomatis teringat secara lokal di HP)
     - Tombol utama **`Mulai Sesi`** (langsung aktif & membuat link `https://yonsound.my.id/join/<KODE>`)
     - Toggle teks tersembunyi/collapsible: **`Punya kode? Gabung manual`** → saat diketuk baru membuka kolom kode 6 karakter + tombol **`Gabung`**
  2. **Sedang di sesi:**
     - Link/kode sesi + tombol **`Bagikan ke WhatsApp`** & **`Salin Link`**
     - Badge jumlah pendengar (mis. `2 terhubung`) + titik hijau status sinkron
     - Daftar peserta memakai **Display Name** masing-masing + label peran **`Host`** / **`Pendengar`**
     - Tombol **`Keluar`** (atau **`Tutup Sesi`** untuk Host)
- **Indikator halus di Now Playing:** Titik hijau kecil + jumlah peserta di dekat label konteks/antrean (tidak lebay).

---

## 6. Tahapan Pengerjaan (Biar Aman & Cepat Jadi)

### Fase 1 — MVP (Paling Penting, Langsung Bisa Dipakai)
- Buat/gabung ruang pakai kode 6 karakter (`YON482`).
- Sync **1 arah**: Host → Pendengar (`trackId`, `isPlaying`, `positionMs`, `skip`).
- Koreksi beda jam server (`serverTimeOffset`) + auto-resync saat selisih > 1.5 detik.
- Status pendengar aktif (online/offline) + tombol `Keluar / Tutup Ruang`.
- Tolak / beri tahu ramah bila Host memutar lagu lokal tanpa ID streaming.

### Fase 2 — Nyaman Dipakai Sehari-hari
- Link undangan `https://yonsound.my.id/join/YON482` (buka langsung ke aplikasi lewat Android App Links / intent filter).
- Saklar **Mode Kolaborasi** (semua peserta bisa tambah lagu ke antrean bersama / ikut kontrol).
- Reaksi emoji ringan mengambang di layar vinyl (mis. ❤️ 🔥 😭) tanpa mengganggu audio.

### Fase 3 — Penyempurnaan (Opsional)
- Koreksi speed ramping (`0.96x`–`1.04x`) agar *resync* benar-benar tidak terasa.
- Otomatis alih peran Host (*host transfer*) jika Host putus koneksi.
- Fallback otomatis jika `ANDROID_VR` / `VISIONOS` gagal pada salah satu HP (sudah sangat terbantu dengan klien `ANDROID_KIDS`/`IOS_KIDS` yang baru kita tambahkan!).

---

## 7. Yang Perlu Disiapkan Sebelum Coding

1. **Aktifkan Firebase Realtime Database** di project `yonsound-official` (`region: asia-southeast1` Singapura biar ping rendah untuk Indonesia).
2. **Aktifkan Anonymous Sign-in** di Firebase Console → Authentication → Sign-in method → Anonymous.
3. **Aturan keamanan (`database.rules.json`):**
   - Hanya pengguna terautentikasi anonim yang bisa baca/tulis ruang dengan kode valid.
   - Hanya `hostUid` yang boleh mengubah status playback / menutup ruang (di Fase 1).
   - Validasi panjang field (`trackId`, `nickname`, `positionMs`) supaya tidak bisa disalahgunakan untuk spam data.
4. **Cek ukuran dependency:** jika memakai Firebase Android SDK (`firebase-database` + `firebase-auth`), cek dulu estimasi ukuran download/APK (+ ~1–2 MB setelah R8/packaging) — atau gunakan WebSocket/REST SSE ringan jika ingin ukuran APK super ramping!

---

## 8. Ringkasan Singkat

- **Biaya:** **Rp 0** (Spark Free Tier Firebase).
- **Server VPS baru?** **Tidak perlu.**
- **Kirim suara antar HP?** **Tidak** (cuma metadata sinkronisasi ~1 KB).
- **Aman untuk Play Protect?** **Ya** (tidak tambah izin Android berbahaya).
- **Langkah awal paling gampang:** Mulai dari **Fase 1 (MVP)** pakai kode 6 karakter + kontrol Host.
