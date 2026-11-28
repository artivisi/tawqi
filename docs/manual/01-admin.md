# Panduan Admin

Admin Tawqi ditunjuk institusi, misalnya dari bagian kepegawaian atau unit TI. Admin mendaftarkan dan menghentikan penanda tangan, mendaftarkan aplikasi, dan mencabut dokumen, tetapi tidak dapat menandatangani atas nama pejabat lain.

Halaman admin ada di `sign.<domain institusi>/admin`. Admin masuk dengan akun Google institusi, sama seperti pejabat.

Admin yang juga pejabat bertindak dalam satu peran pada satu waktu. Setelah masuk, peran awalnya Pejabat: hanya dokumen dan aktivasi yang terbuka. Pilihan "Bertindak sebagai" di kepala halaman memindahkan peran ke Admin, dan sebaliknya. Halaman peran yang tidak aktif ditolak, dan setiap perpindahan peran tercatat di _audit log_ (`ROLE_SWITCHED`).

![Pilihan peran](screenshots/admin/pilih-peran.png)

Admin pertama sebuah instalasi ditetapkan pengelola server lewat berkas _provisioning_ (bagian `admins`, `docs/deployment.md`). Admin berikutnya ditambahkan di halaman Admin (bagian 6).

Menu admin terbagi empat kelompok:

| Kelompok | Halaman |
|---|---|
| Ringkasan | Jumlah yang perlu ditindaklanjuti |
| Pengaturan tanda tangan | Pejabat, Tanda tangan otomatis, Jenis dokumen |
| Dokumen & audit | Dokumen, Audit log |
| Sistem & integrasi | Aplikasi, Pengiriman, Status sistem, Admin |

Setiap halaman memuat panduan singkat di kolom kanan.

![Ringkasan](screenshots/admin/ringkasan.png)

Halaman Ringkasan menampilkan jumlah akun yang belum diperiksa identitasnya, jabatan yang menunggu aktivasi, dokumen yang menunggu tanda tangan, serta email dan webhook yang gagal terkirim.

## 1. Mendaftarkan pejabat penanda tangan

Dasar pendaftaran adalah SK pengangkatan pejabat dan peraturan institusi tentang tanda tangan elektronik, yang menetapkan jabatan mana yang boleh menandatangani dokumen jenis apa.

### 1.1 Mendaftarkan jabatan

Buka Pejabat, lalu Daftarkan jabatan. Satu pendaftaran untuk satu jabatan. Pejabat dengan dua jabatan didaftarkan dua kali dengan email yang sama; kedua jabatan masuk ke satu akun.

| Data | Sumber |
|---|---|
| Email Google institusi | Data kepegawaian |
| Nama lengkap dan gelar | SK pengangkatan |
| Jabatan | SK pengangkatan |
| Kode jabatan, misalnya `waket1` | Disepakati dengan pengelola aplikasi; dipakai aplikasi saat mengirim dokumen |
| Nomor dan tanggal SK pengangkatan | SK pengangkatan |
| Masa jabatan (mulai dan berakhir) | SK pengangkatan |
| Jenis dokumen yang boleh ditandatangani | Peraturan institusi tentang tanda tangan elektronik |
| Aplikasi yang boleh mengirim dokumen untuk jabatan ini | Keputusan pengelola layanan |

![Formulir pendaftaran jabatan](screenshots/admin/pejabat-baru.png)

Email harus berdomain institusi yang diizinkan instalasi (`tawqi.portal.allowed-email-domains`). Kode jabatan tidak dapat diubah setelah disimpan.

Tawqi mengirim email undangan aktivasi ke pejabat. Jabatan berstatus "Menunggu aktivasi" sampai pejabat menyelesaikan aktivasi (`02-penanda-tangan.md`, bagian 1). Pada saat itu kunci tanda tangan pejabat dibuat dan sertifikat atas nama pejabat, jabatan, dan institusi terbit.

### 1.2 Memeriksa identitas secara langsung

Pejabat tidak dapat mengaktifkan tanda tangan sebelum pemeriksaan identitas tercatat. Pemeriksaan dicatat sekali per orang, berlaku untuk semua jabatannya.

1. Pejabat datang langsung dengan KTP asli dan salinan SK pengangkatan.
2. Cocokkan nama dan foto di KTP dengan orang yang hadir.
3. Cocokkan nama, jabatan, dan nomor SK dengan data jabatan di halaman akun pejabat.
4. Isi waktu pemeriksaan, nama dan jabatan pemeriksa, serta dokumen yang diperiksa, lalu Catat pemeriksaan.

![Pencatatan pemeriksaan identitas](screenshots/admin/pemeriksaan-identitas.png)

Pemeriksaan ini menjadi bukti identitas penanda tangan (UU ITE Pasal 11 huruf e), karena sertifikat Tawqi tidak diterbitkan oleh PSrE. Catatan tidak dapat diubah setelah disimpan.

Admin dapat mencatat pemeriksaan atas akunnya sendiri, tetapi _audit log_ menandainya sebagai `SELF_ACTION`. Pemeriksaan admin yang juga pejabat sebaiknya dilakukan admin lain.

### 1.3 Ponsel pejabat hilang atau diganti

Periksa identitas pejabat seperti bagian 1.2, buka akun pejabat, lalu Hapus authenticator. Pejabat mendaftarkan ponsel baru di halaman aktivasi. Sertifikat jabatan tidak berubah.

### 1.4 Mengubah jenis dokumen sebuah jabatan

Buka jabatan dari halaman akun pejabat, ubah pilihan jenis dokumen, lalu Simpan jenis dokumen. Dokumen yang sudah dikirim tidak terpengaruh.

## 2. Menghentikan penanda tangan

Jalankan saat masa jabatan berakhir, pejabat pindah jabatan, atau ada dugaan akun disalahgunakan.

1. Buka jabatan (dari akun pejabat) atau tanda tangan otomatis.
2. Isi alasan, lalu Hentikan dan cabut sertifikat.
3. Sertifikat dicabut dan masuk daftar sertifikat yang dicabut (CRL), sehingga pemeriksa dokumen dapat melihatnya.

![Menghentikan jabatan](screenshots/admin/hentikan-jabatan.png)

Dokumen yang ditandatangani sebelum pencabutan tetap sah. Dokumen yang masih menunggu tanda tangan jabatan tersebut tidak dapat lagi ditandatangani olehnya.

Pejabat pengganti didaftarkan sebagai jabatan baru dengan kode baru (bagian 1). Pejabat yang pindah ke jabatan lain juga didaftarkan ulang, karena jabatan tercantum di sertifikat. Akun pejabat tidak ikut dihapus.

Dugaan penyalahgunaan: setelah menghentikan, laporkan ke pimpinan beserta daftar dokumen yang ditandatangani sejak waktu dugaan, dari _audit log_.

## 3. Tanda tangan otomatis dan aplikasi

Aplikasi seperti anjungan layanan mandiri menandatangani dokumen tanpa pejabat yang menekan tombol tanda tangan. Aplikasi tersebut memakai tanda tangan otomatis atas nama unit kerja, misalnya "Layanan Akademik Mandiri", bukan tanda tangan pejabat.

### 3.1 Membuat tanda tangan otomatis

Dasarnya SK pimpinan yang menetapkan jenis dokumen yang ditandatangani otomatis, format isinya, dan syarat penerbitannya.

1. Buka Tanda tangan otomatis, lalu Buat tanda tangan otomatis.
2. Isi nama layanan, unit dan jabatan penanggung jawab, nomor dan tanggal SK, serta kode yang dipakai aplikasi (`institutionalKey`).
3. Pilih jenis dokumen sesuai SK dan aplikasi yang boleh memakainya. Permintaan dengan jenis dokumen lain ditolak.
4. Sertifikat atas nama unit dan institusi langsung terbit.

### 3.2 Mendaftarkan aplikasi

1. Buka Aplikasi, lalu Daftarkan aplikasi.
2. Isi nama aplikasi, jenis dokumen yang boleh dikirim, dan tautan kembali ke aplikasi bila aplikasi memiliki tombol "Setup tanda tangan Tawqi" (`/aktivasi?client=<nama>`).
3. Tawqi menampilkan _API key_ dan _webhook secret_ satu kali. Salin keduanya ke tempat penyimpanan rahasia aplikasi, lalu serahkan kepada pengelola aplikasi melalui saluran aman.
4. Di halaman aplikasi, pilih penanda tangan yang boleh dituju aplikasi tersebut. Pilihan ini juga dapat diberikan saat mendaftarkan jabatan.

![API key yang ditampilkan sekali](screenshots/admin/aplikasi-kredensial.png)

Tawqi hanya menyimpan _hash_ _API key_, sehingga _API key_ yang hilang tidak dapat ditampilkan lagi. Terbitkan API key baru di halaman aplikasi bila _API key_ hilang atau diduga bocor. _API key_ lama langsung tidak berlaku, dan aplikasi gagal memanggil Tawqi sampai kredensial baru dipasang.

Cabut API key bila aplikasi dihentikan. Nama aplikasi yang dicabut tidak dapat dipakai lagi.

### 3.3 Jenis dokumen

Buka Jenis dokumen untuk menambah jenis dokumen atau mengubah namanya. Kode jenis dokumen dipakai aplikasi dan tidak dapat diubah. Nama tampil di halaman verifikasi.

## 4. Mencabut dokumen

Dokumen yang diterbitkan ulang atau dibatalkan dicabut satu per satu tanpa mencabut sertifikat penanda tangan.

1. Buka Dokumen dan cari dengan kode dokumen yang tercetak, misalnya `STMIK-2026-00123`.
2. Buka dokumen, isi alasan pencabutan, lalu Cabut dokumen.
3. Halaman verifikasi menampilkan dokumen tersebut berstatus "dicabut" beserta tanggal dan alasannya. Aplikasi pengirim menerima _webhook_ `REVOKED`.

![Mencabut dokumen](screenshots/admin/cabut-dokumen.png)

Halaman dokumen juga menampilkan PDF yang dikirim atau yang sudah ditandatangani, urutan penanda tangan, _webhook_, email, dan _audit log_ dokumen tersebut.

## 5. Memeriksa _audit log_

_Audit log_ mencatat setiap pendaftaran, aktivasi, tanda tangan, penolakan, pencabutan, dan perubahan oleh admin: siapa, kapan, dari alamat IP mana, dan rinciannya. Catatan tidak dapat diubah atau dihapus.

Saring dengan rentang tanggal, pelaku, atau kode aksi, lalu Ekspor CSV untuk keperluan audit internal atau akreditasi.

![Audit log](screenshots/admin/audit.png)

## 6. Admin lain

Buka Sistem & integrasi, lalu Admin. Isi email di Tambah admin, lalu Jadikan admin. Orang yang tidak memegang jabatan tetap mendapat akun dan masuk dengan Google seperti pejabat.

![Halaman admin](screenshots/admin/admin.png)

Cabut peran admin dari halaman Admin atau dari halaman akun. Admin terakhir tidak dapat dicabut. Peran admin diperiksa pada setiap permintaan, sehingga pencabutan langsung berlaku walaupun admin tersebut sedang masuk.

## 7. Email dan _webhook_ yang gagal

Tawqi mencoba ulang pengiriman email dan _webhook_ secara otomatis. Yang sudah habis percobaannya tercantum di halaman Pengiriman beserta galat terakhirnya.

1. Perbaiki penyebabnya, misalnya aturan SMTP relay, alamat email, atau URL _webhook_ aplikasi.
2. Kirim ulang dari halaman Pengiriman.

![Pengiriman yang gagal](screenshots/admin/pengiriman.png)

## 8. Status sistem

Halaman Status sistem menampilkan status penyimpanan kunci tanda tangan, kesehatan aplikasi terhubung (dokumen terakhir diterima, pemberitahuan terakhir berhasil, jumlah yang gagal), masa berlaku sertifikat penerbit, waktu pembaruan daftar sertifikat yang dicabut (CRL), dan daftar semua sertifikat penanda tangan. Penyimpanan kunci terkunci setiap kali server dinyalakan ulang; selama terkunci, aktivasi dan penandatanganan gagal. Pengelola server membukanya menurut `docs/deployment.md` (OpenBao _unseal_).
