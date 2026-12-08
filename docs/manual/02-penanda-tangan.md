# Panduan Penanda Tangan

Untuk pejabat yang sudah didaftarkan admin. Semua langkah dijalankan di `sign.<domain institusi>`, misalnya `sign.stmik.tazkia.ac.id`, dari komputer atau ponsel.

Yang perlu disiapkan:

- Akun Google institusi, misalnya `nama@tazkia.ac.id`. Akun Google pribadi (`@gmail.com`) ditolak.
- Aplikasi _authenticator_ di ponsel, misalnya Google Authenticator atau Microsoft Authenticator.

## 1. Login

Buka `sign.<domain institusi>`, tautan di email dari Tawqi, atau tombol "Setup tanda tangan Tawqi" di aplikasi kampus, misalnya Sistem Informasi Administrasi Akademik (SIAKAD). Pilih **Masuk dengan Google**, lalu pilih akun Google institusi.

![Halaman masuk](screenshots/penanda-tangan/masuk.png)

Login ditolak jika akun Google tersebut tidak terdaftar sebagai penanda tangan. Hubungi admin untuk pendaftaran.

![Akun yang belum terdaftar](screenshots/penanda-tangan/belum-terdaftar.png)

## 2. Aktivasi

Dijalankan satu kali untuk setiap pengangkatan. Email undangan aktivasi dikirim saat admin menetapkan pejabat sebagai pemegang jabatan dari SK pengangkatan, yang mencantumkan email Google institusi pejabat. Jabatan yang masa jabatannya belum mulai tercantum di halaman aktivasi dan baru dapat diaktifkan pada hari pertama masa jabatan.

1. Periksa data yang akan tercantum di sertifikat: nama, jabatan, institusi, nomor dan tanggal SK, masa jabatan. Jika ada yang salah, hentikan aktivasi dan hubungi admin.
2. Pindai kode QR dengan aplikasi _authenticator_. Tanpa kamera, masukkan kunci yang tertulis di bawah kode QR. Entri baru di aplikasi _authenticator_ diberi judul sesuai instalasi, misalnya "Tanda Tangan STMIK Tazkia".
3. Masukkan kode enam digit dari aplikasi _authenticator_.
4. Baca dan setujui pernyataan berikut:

   > Saya menyatakan bahwa setiap dokumen yang saya tandatangani melalui layanan ini saya setujui isinya, dan tanda tangan elektronik tersebut memiliki maksud yang sama dengan tanda tangan basah saya.

5. Pilih **Aktifkan**. Tawqi membuat _private key_ dan menerbitkan sertifikat untuk jabatan tersebut.

![Halaman aktivasi](screenshots/penanda-tangan/aktivasi.png)

![Aktivasi selesai](screenshots/penanda-tangan/aktivasi-selesai.png)

Persetujuan dicatat beserta waktunya dan menjadi bukti persetujuan penanda tangan (UU ITE Pasal 11 huruf f). Jika aktivasi dibuka dari aplikasi kampus, halaman selesai aktivasi menampilkan tombol untuk kembali ke aplikasi tersebut.

Setiap aktivasi, termasuk pendaftaran ulang _authenticator_ setelah ganti ponsel, dilaporkan lewat email ke pemilik akun dan ke alamat IT dan SDM institusi. Jika menerima email aktivasi yang tidak dilakukan sendiri, segera hubungi admin.

Pejabat dengan dua jabatan, misalnya Wakil Ketua I dan Ketua Program Studi, menggunakan satu akun Google dan satu aplikasi _authenticator_. Setiap jabatan memiliki sertifikat sendiri.

## 3. Menandatangani dokumen

Saat sebuah dokumen menunggu tanda tangan, Tawqi mengirim email berisi jenis dokumen, judul, nama pemilik dokumen, aplikasi pengirim, dan tautan ke dokumen. Pada alur berurutan, email dikirim setelah penanda tangan sebelumnya selesai. Pada alur tanpa urutan, semua penanda tangan menerima email saat dokumen dikirim, dan halaman dokumen mencantumkan "Semua penanda tangan dapat menandatangani tanpa menunggu urutan."

1. Buka tautan di email, atau buka menu **Dokumen**.

   ![Daftar dokumen](screenshots/penanda-tangan/daftar-dokumen.png)

2. Periksa data dokumen di bagian atas halaman: jenis dan kode dokumen, nama pemilik dokumen, aplikasi pengirim, dan jabatan yang menandatangani.

   ![Data dokumen](screenshots/penanda-tangan/dokumen.png)

   Gulir ke bawah, lalu baca seluruh halaman dokumen di bagian **Isi dokumen**. **Buka PDF** menampilkan PDF utuh.

   ![Isi dokumen](screenshots/penanda-tangan/isi-dokumen.png)

3. Centang konfirmasi bahwa dokumen sudah dibaca, masukkan kode enam digit dari aplikasi _authenticator_, lalu pilih **Tanda tangani**.

   ![Konfirmasi dan kode authenticator](screenshots/penanda-tangan/tanda-tangani.png)

4. Tawqi menandatangani PDF, menambahkan kode QR verifikasi, lalu meneruskan dokumen ke penanda tangan berikutnya atau ke aplikasi pengirim.

   ![Dokumen sudah ditandatangani](screenshots/penanda-tangan/ditandatangani.png)

PDF sebelum ditandatangani (kiri) dan sesudah ditandatangani (kanan):

![PDF sebelum ditandatangani](screenshots/penanda-tangan/pdf-sebelum.png) ![PDF sesudah ditandatangani](screenshots/penanda-tangan/pdf-sesudah.png)

Isi dokumen tidak berubah. Tawqi menambahkan kotak tanda tangan berisi kode QR verifikasi, nama dan jabatan penanda tangan, nama institusi, dan kode dokumen. Letak kotak ditentukan aplikasi pengirim, biasanya di bawah tanggal pada halaman terakhir. Pada dokumen dengan beberapa penanda tangan, kode QR hanya ada di kotak tanda tangan yang dibubuhkan pertama.

Setiap tanda tangan dilaporkan lewat email ke pemilik akun, berisi judul dan kode dokumen, waktu, dan alamat IP. Jika ada email tanda tangan untuk dokumen yang tidak ditandatangani sendiri, segera hubungi admin untuk mencabut sertifikat.

Satu kode hanya berlaku untuk satu tindakan. Untuk tanda tangan berikutnya, tunggu kode baru di aplikasi _authenticator_. Lima kode salah berturut-turut mengunci tanda tangan selama 15 menit.

## 4. Menolak dokumen

Tolak dokumen yang isinya salah atau di luar kewenangan jabatan. Isi alasan penolakan di halaman dokumen, lalu pilih **Tolak dokumen**. Aplikasi pengirim menerima alasan tersebut dan dapat mengirim dokumen yang sudah diperbaiki.

![Menolak dokumen](screenshots/penanda-tangan/tolak.png)

## 5. Ponsel hilang atau ganti ponsel

Kode dari aplikasi _authenticator_ hanya ada di ponsel yang didaftarkan. Jika ponsel hilang atau diganti, hubungi admin. Admin menghapus pendaftaran _authenticator_ atas permintaan pejabat. Setelah itu buka **Aktivasi** dan daftarkan aplikasi _authenticator_ di ponsel baru. Sertifikat jabatan tidak berubah.

## 6. Masa jabatan berakhir

Sertifikat jabatan berlaku sampai akhir hari terakhir masa jabatan di SK. Setelah itu pejabat tidak dapat lagi menandatangani sebagai jabatan tersebut, dan dokumen yang masih menunggu ditolak agar aplikasi pengirim mengirimkannya ke pemegang berikutnya. Dokumen yang ditandatangani sebelumnya tetap sah. Pengangkatan kembali untuk masa jabatan berikutnya memerlukan aktivasi baru.
