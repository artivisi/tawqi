# Panduan Verifikasi Dokumen

Untuk penerima dokumen, misalnya perusahaan tempat magang atau instansi lain, yang ingin memastikan dokumen benar diterbitkan institusi dan isinya tidak diubah. Tidak perlu akun.

## 1. Dokumen tercetak

Kode QR verifikasi berada di kotak tanda tangan, bersama nama dan jabatan penanda tangan, nama institusi, dan kode dokumen. Kotak ini biasanya ada di bagian bawah halaman terakhir.

![Dokumen bertanda tangan dengan kode QR verifikasi](screenshots/verifikasi/dokumen-bertanda-tangan.png)

1. Pindai kode QR pada dokumen dengan kamera ponsel.
2. Pastikan alamat yang terbuka berada di domain institusi, misalnya `verify.stmik.tazkia.ac.id`. Alamat di domain lain bukan halaman verifikasi resmi. Bagian bawah halaman juga mencantumkan alamat resmi tersebut.
3. Cocokkan data di halaman dengan dokumen tercetak: jenis dokumen, kode dokumen, nama dan nomor identitas pemilik dokumen, tanggal terbit, nama dan jabatan penanda tangan.
4. Untuk pemeriksaan lebih teliti, pilih **Buka PDF asli** dan bandingkan isinya dengan dokumen tercetak.

![Halaman verifikasi dokumen yang sah](screenshots/verifikasi/dokumen-sah.png)

Kode QR asli dapat disalin ke dokumen palsu. Karena itu, langkah 3 tetap diperlukan walaupun halaman menyatakan dokumen sah.

## 2. Dokumen PDF

### 2.1 Memeriksa PDF di halaman verifikasi

1. Buka `verify.<domain institusi>/verify`, misalnya `verify.stmik.tazkia.ac.id/verify`.
2. Pilih file PDF yang diterima, lalu pilih **Periksa**. PDF hanya diperiksa dan tidak disimpan.
3. Jika PDF sama dengan dokumen yang diterbitkan institusi, halaman verifikasi dokumen tersebut terbuka. Lanjutkan dengan langkah 3 di bagian 1.
4. Jika tidak sama, halaman menampilkan salah satu hasil berikut.

![Formulir pemeriksaan PDF](screenshots/verifikasi/unggah-pdf.png)

| Hasil | Arti |
|---|---|
| Diubah | Isi PDF diubah setelah ditandatangani |
| Tanpa tanda tangan | PDF tidak memiliki tanda tangan elektronik |
| Bukan dari institusi ini | Tanda tangan elektronik pada PDF diterbitkan pihak lain |
| Tanda tangan tidak valid | Tanda tangan elektronik tidak cocok dengan isi PDF |
| Tidak terdaftar | Tanda tangan elektronik valid, tetapi PDF berbeda dengan dokumen yang tersimpan, misalnya versi sebelum semua penanda tangan selesai. Pindai kode QR pada dokumen untuk melihat versi yang diterbitkan |
| Bukan PDF | File tidak dapat dibaca sebagai PDF |

![Hasil pemeriksaan PDF yang diubah setelah ditandatangani](screenshots/verifikasi/unggah-diubah.png)

### 2.2 Memeriksa PDF dengan Adobe Acrobat Reader

Buka PDF dengan Adobe Acrobat Reader. Panel tanda tangan menampilkan penanda tangan dan menyatakan dokumen tidak berubah sejak ditandatangani. Acrobat dapat menandai identitas penanda tangan sebagai "tidak dikenal", karena sertifikat diterbitkan institusi, bukan PSrE. Untuk memastikan, gunakan bagian 2.1 atau pindai kode QR di dalam PDF dan ikuti bagian 1.

## 3. Arti status

| Status | Arti |
|---|---|
| Sah | Dokumen diterbitkan institusi dan masih berlaku, karena tidak dicabut |
| Dicabut | Dokumen dibatalkan atau diganti. Halaman menampilkan tanggal dan alasan pencabutan dokumen |
| Tidak ditemukan | Kode QR tidak dikenal. Dokumen tidak diterbitkan melalui layanan tanda tangan elektronik institusi ini |
| Tanda tangan tidak valid | Tanda tangan elektronik pada dokumen gagal diperiksa. Jangan gunakan dokumen sebelum mendapat konfirmasi dari institusi |

![Dokumen yang dicabut](screenshots/verifikasi/dokumen-dicabut.png)

![Kode QR yang tidak dikenal](screenshots/verifikasi/tidak-ditemukan.png)

Hubungi institusi penerbit jika status tidak sesuai atau data tidak cocok dengan dokumen tercetak.
