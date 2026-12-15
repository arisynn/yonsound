# Kebijakan privasi YonSound untuk Windows

YonSound dibuat oleh Karisyono. Untuk pertanyaan tentang privasi, hubungi **yondev.official@outlook.com**.

## Pemutaran dan lirik

Saat Anda mencari atau memutar lagu, YonSound mengirim istilah pencarian atau ID lagu ke layanan YouTube untuk mengambil hasil, audio, dan sampul. Saat Anda membuka lirik, judul dan nama artis dikirim ke LRCLIB untuk mencari lirik yang sesuai. Layanan tersebut menerima informasi koneksi yang lazim, seperti alamat IP dan waktu permintaan. YonSound untuk Windows tidak memasang pelacak iklan atau analitik penggunaan di aplikasi.

## Impor playlist Google

Fitur ini opsional. Saat Anda memilih **Impor dengan Google**, browser membuka alur izin Google melalui proyek Supabase yang digunakan. Google dan proyek Supabase tersebut menangani autentikasi dan dapat memproses identitas akun, alamat email, dan informasi sesi sesuai kebijakan masing-masing. YonSound memakai token Google di memori untuk membaca daftar playlist yang Anda miliki dan mengambil lagu dari playlist yang Anda pilih. Anda dapat mencabut izin akses melalui pengaturan akun Google.

## Data di perangkat

YonSound menyimpan lagu yang disukai, riwayat pemutaran, dan playlist yang diimpor dalam pustaka lokal. Pengaturan koneksi Supabase, jika Anda masukkan sendiri, disimpan di preferensi Windows. YonSound tidak mengirim pustaka lokal itu ke server sinkronisasi YonSound.

Untuk menghapus data lokal pada instalasi biasa, tutup aplikasi dan hapus folder **YonSound** dari **%LOCALAPPDATA%**. Untuk versi Microsoft Store, gunakan opsi reset data aplikasi di pengaturan Windows jika tersedia. Hubungi alamat dukungan di atas jika Anda perlu bantuan menghapus data atau memiliki pertanyaan tentang informasi yang Anda kirim melalui email.
