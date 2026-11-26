# Panduan Penanda Tangan

Untuk pejabat yang sudah didaftarkan admin. Semua langkah dijalankan di `sign.<domain institusi>`.

## 1. Aktivasi akun

Dijalankan satu kali, setelah identitas diperiksa admin dan undangan aktivasi diterima di email institusi.

1. Buka tautan di email undangan. Tautan berlaku 72 jam; jika kedaluwarsa, minta undangan baru ke admin.
2. Buat kata sandi.
3. Daftarkan aplikasi _authenticator_ di ponsel (Google Authenticator, Microsoft Authenticator, atau sejenisnya) dengan memindai kode QR di layar, lalu masukkan kode enam digit dari aplikasi tersebut.
4. Periksa data yang akan tercantum di sertifikat: nama, jabatan, institusi, masa jabatan. Jika ada yang salah, hentikan aktivasi dan hubungi admin.
5. Baca dan setujui pernyataan berikut:

   > Saya menyatakan bahwa setiap dokumen yang saya tandatangani melalui Tawqi saya setujui isinya, dan tanda tangan elektronik tersebut memiliki maksud yang sama dengan tanda tangan basah saya.

   Persetujuan ini dicatat beserta waktunya dan menjadi bukti persetujuan penanda tangan (UU ITE Pasal 11 butir f).

6. Unggah gambar tanda tangan atau paraf, jika institusi menampilkannya pada dokumen. Gambar ini hanya tampilan; keabsahan dokumen ditentukan tanda tangan elektronik di dalam PDF.

> **[Tangkapan layar]** Langkah 3, 4, dan 5.

> **[Belum ada di aplikasi]** Aktivasi akun, TOTP, dan pernyataan persetujuan (`docs/legal-and-usage.md`, persyaratan produk 5 dan 6).

## 2. Menandatangani dokumen

1. Login dengan email institusi dan kata sandi.
2. Buka daftar dokumen yang menunggu tanda tangan.
3. Baca dokumen di pratinjau sampai halaman terakhir.
4. Pilih tanda tangan, lalu masukkan kode enam digit dari aplikasi _authenticator_.
5. Tawqi menandatangani PDF, menambahkan kode QR verifikasi, dan meneruskan dokumen ke penanda tangan berikutnya atau ke pemohon.

> **[Tangkapan layar]** Daftar dokumen, pratinjau, dan dialog kode.

Untuk banyak dokumen sejenis, misalnya surat tugas satu kegiatan, tanda tangan sekaligus tersedia setelah memeriksa contoh dokumen dan daftar penerimanya. Kode dari aplikasi _authenticator_ diminta satu kali untuk satu kelompok dokumen.

## 3. Menolak dokumen

Tolak dokumen yang isinya salah atau tidak sesuai kewenangan. Isi alasan penolakan; pembuat dokumen menerima alasan tersebut dan dapat mengajukan dokumen yang sudah diperbaiki.

## 4. Ponsel hilang atau ganti ponsel

Kode dari aplikasi _authenticator_ hanya ada di ponsel yang didaftarkan.

- Ganti ponsel: login di ponsel lama masih memungkinkan, pindahkan pendaftaran dari halaman profil.
- Ponsel hilang: segera hubungi admin. Admin menonaktifkan akun sementara, lalu pejabat mendaftarkan ponsel baru setelah identitas diperiksa ulang.

## 5. Masa jabatan berakhir

Admin mencabut sertifikat pada tanggal masa jabatan berakhir. Dokumen yang ditandatangani sebelum tanggal tersebut tetap sah.
