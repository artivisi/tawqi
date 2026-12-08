# Panduan Admin

Admin Tawqi ditunjuk institusi, misalnya dari bagian kepegawaian atau unit TI. Admin membuat jabatan, menetapkan dan mengakhiri pemegangnya, mendaftarkan aplikasi, dan mencabut dokumen, tetapi tidak dapat menandatangani atas nama pejabat lain.

Halaman admin ada di `sign.<domain institusi>/admin`. Admin masuk dengan akun Google institusi, sama seperti pejabat.

Admin yang juga pejabat bertindak dalam satu peran pada satu waktu. Setelah masuk, peran awalnya Pejabat: hanya dokumen dan aktivasi yang terbuka. Pilihan "Bertindak sebagai" di kepala halaman memindahkan peran ke Admin, dan sebaliknya. Halaman peran yang tidak aktif ditolak dengan keterangan peran yang dibutuhkan halaman tersebut dan tombol untuk pindah peran. Setiap perpindahan peran tercatat di _audit log_ (`ROLE_SWITCHED`).

![Pilihan peran](screenshots/admin/pilih-peran.png)

Admin pertama sebuah instalasi ditetapkan pengelola server lewat file _provisioning_ (bagian `admins`, `docs/deployment.md`). Admin berikutnya ditambahkan di halaman Admin (bagian 6).

Menu admin terbagi empat kelompok:

| Kelompok | Halaman |
|---|---|
| Ringkasan | Jumlah yang perlu ditindaklanjuti |
| Pengaturan tanda tangan | Jabatan, Pejabat, Tanda tangan otomatis, Jenis dokumen |
| Dokumen & audit | Dokumen, Audit log |
| Sistem & integrasi | Aplikasi, Pengiriman, Status sistem, Admin |

Setiap halaman memuat panduan singkat di kolom kanan.

![Ringkasan](screenshots/admin/ringkasan.png)

Halaman Ringkasan menampilkan jumlah jabatan tanpa pemegang hari ini, pejabat yang menunggu aktivasi, dokumen yang menunggu tanda tangan, serta email dan webhook yang gagal terkirim.

## 1. Jabatan dan pemegangnya

Dasarnya SK pengangkatan pejabat dan peraturan institusi tentang tanda tangan elektronik, yang menetapkan jabatan mana yang boleh menandatangani dokumen jenis apa.

Jabatan dan pemegangnya dicatat terpisah. Aplikasi mengirim dokumen ke kode jabatan, misalnya `kaprodi.si`. Saat pejabat berganti, admin menetapkan pemegang baru pada jabatan yang sama; aplikasi tidak perlu diubah.

Halaman Jabatan menampilkan setiap jabatan dengan kodenya, pemegang saat ini, dan masa jabatannya.

![Daftar jabatan](screenshots/admin/jabatan.png)

### 1.1 Membuat jabatan

Buka Jabatan, lalu Buat jabatan. Jabatan dibuat sekali.

| Data | Sumber |
|---|---|
| Nama jabatan | SK pengangkatan |
| Kode jabatan, misalnya `kaprodi.si` | Disepakati dengan pengelola aplikasi; digunakan aplikasi saat mengirim dokumen |
| Jenis dokumen yang boleh ditandatangani | Peraturan institusi tentang tanda tangan elektronik |
| Aplikasi yang boleh mengirim dokumen untuk jabatan ini | Keputusan pengelola layanan |

![Formulir jabatan baru](screenshots/admin/jabatan-baru.png)

Kode jabatan tidak dapat diubah dan tidak dapat digunakan lagi untuk jabatan lain.

### 1.2 Menetapkan pemegang jabatan dari SK

SK pengangkatan harus mencantumkan email Google institusi pejabat. Email itu dibuat unit TI berdasarkan SK, sehingga SK menjadi bukti bahwa pemilik akun Google adalah orang yang diangkat. Pejabat tidak perlu datang langsung.

Buka jabatan, lalu isi Tetapkan pemegang jabatan:

| Data | Sumber |
|---|---|
| File SK (PDF) | Hasil pindai atau PDF asli SK pengangkatan |
| Email Google institusi | SK pengangkatan |
| Nama lengkap dan gelar | SK pengangkatan |
| NIP | SK pengangkatan |
| NIDN (khusus dosen, 10 digit) | SK pengangkatan; kosongkan jika pejabat bukan dosen |
| Nomor dan tanggal SK | SK pengangkatan |
| Masa jabatan (mulai dan berakhir) | SK pengangkatan |

Centang pernyataan bahwa SK mencantumkan email tersebut, lalu Tetapkan.

![Formulir penetapan pemegang jabatan](screenshots/admin/tetapkan-pemegang.png)

Email harus berdomain institusi yang diizinkan instalasi (`tawqi.portal.allowed-email-domains`). File SK disimpan beserta sidik SHA-256-nya, yang tercatat di _audit log_ (`APPOINTED`). File SK dapat dibuka lagi dari daftar pemegang jabatan.

Nama, NIP, dan NIDN diberikan kepada aplikasi yang diberi akses ke jabatan, agar aplikasi mencetak data pejabat yang sama dengan yang menandatangani. NIP tidak tampil di halaman verifikasi publik.

Satu orang dapat memegang beberapa jabatan; semuanya masuk ke satu akun. Masa jabatan dua pemegang dari jabatan yang sama tidak boleh tumpang tindih.

Daftar pemegang di halaman jabatan memuat pemegang saat ini dan pemegang sebelumnya beserta SK, masa jabatan, dan statusnya. Pada contoh berikut, Ketua Program Studi Sistem Informasi berganti karena pemegang lama diangkat ke jabatan lain sebelum masa jabatannya selesai.

![Pemegang jabatan saat ini dan sebelumnya](screenshots/admin/jabatan-detail.png)

Tawqi mengirim email undangan aktivasi ke pejabat. Pemegang berstatus "Menunggu aktivasi" sampai pejabat menyelesaikan aktivasi (`02-penanda-tangan.md`, bagian 1). Pada saat itu _private key_ pejabat dibuat dan sertifikat atas nama pejabat, jabatan, dan institusi terbit, berlaku sampai akhir masa jabatan. Setiap aktivasi dilaporkan lewat email ke pejabat dan ke alamat IT dan SDM yang ditetapkan instalasi (`tawqi.mail.security-notice-recipients`).

Admin yang menetapkan dirinya sendiri sebagai pemegang jabatan langsung mendapat peran Pejabat tanpa login ulang. Pilih Pejabat pada "Bertindak sebagai" di kepala halaman, lalu lakukan aktivasi.

Admin dapat menetapkan dirinya sendiri, tetapi _audit log_ menandainya sebagai `SELF_ACTION`. Penetapan admin yang juga pejabat sebaiknya dilakukan admin lain.

### 1.3 Ponsel pejabat hilang atau diganti

Halaman Pejabat menampilkan semua akun pejabat dan admin beserta jabatannya, status _authenticator_, dan waktu masuk terakhir.

![Daftar pejabat](screenshots/admin/pejabat.png)

Halaman akun menampilkan jabatan yang pernah dan sedang dipegang beserta SK dan masa jabatannya, peran admin, dan _audit log_ akun tersebut.

![Akun pejabat](screenshots/admin/pejabat-detail.png)

Atas permintaan pejabat, buka akun pejabat, lalu Hapus authenticator. Pejabat mendaftarkan ponsel baru di halaman aktivasi; pendaftaran itu dilaporkan lewat email ke pejabat, IT, dan SDM. Sertifikat jabatan tidak berubah.

![Menghapus authenticator](screenshots/admin/hapus-authenticator.png)

### 1.4 Mengubah jenis dokumen sebuah jabatan

Buka jabatan, ubah pilihan jenis dokumen, lalu Simpan jenis dokumen. Dokumen yang sudah dikirim tidak terpengaruh.

![Jenis dokumen sebuah jabatan](screenshots/admin/jenis-dokumen-jabatan.png)

### 1.5 Mengubah nama, NIP, atau NIDN pemegang jabatan

Untuk pejabat yang memperoleh gelar baru, atau data yang salah ketik saat penetapan. Pemegang jabatan tidak diakhiri dan dokumen yang menunggu tanda tangannya tidak ditolak. Alasan perubahan, misalnya nomor ijazah, dicatat di _audit log_ beserta nilai lama dan nilai baru.

NIP atau NIDN: buka jabatan, lalu di daftar pemegang pilih Koreksi NIP atau NIDN. NIP dan NIDN tidak tercantum di sertifikat dan di PDF yang ditandatangani, sehingga sertifikat tidak berubah (`IDENTIFIERS_CORRECTED`).

Nama dan gelar: pilih Ubah nama dan gelar, isi nama baru dan alasannya.

![Mengubah nama dan gelar pemegang jabatan](screenshots/admin/ubah-nama-pemegang.png)

Nama tercantum di sertifikat, sehingga:

1. Sertifikat lama dicabut dengan alasan "Nama diubah" (`RENAMED`). Pencabutan sertifikat ini bukan pemberhentian: pemegang tetap menjabat.
2. Tawqi mengirim email aktivasi ulang ke pejabat. Pejabat masuk ke halaman aktivasi dan memasukkan kode authenticator yang sudah terdaftar. Kunci dan sertifikat baru atas nama baru terbit.
3. Sebelum aktivasi ulang, dokumen yang menunggu tetap menunggu dan dokumen baru ditolak dengan alasan pejabat belum aktivasi. Setelah aktivasi ulang, pejabat menandatangani dokumen yang menunggu dengan nama baru.

Dokumen yang ditandatangani sebelum perubahan tetap sah dan tetap mencantumkan nama lama, baik di PDF maupun di halaman verifikasi.

### 1.6 Mengubah nama jabatan

Untuk jabatan yang berganti nama dengan tugas yang sama, misalnya Wakil Ketua I menjadi Wakil Ketua Bidang Akademik karena perubahan statuta. Buka jabatan, isi Ubah nama jabatan beserta alasannya, misalnya nomor statuta.

![Mengubah nama jabatan](screenshots/admin/ubah-nama-jabatan.png)

Kode jabatan, aplikasi yang diberi akses, pemegang, dan dokumen yang menunggu tidak berubah, sehingga aplikasi tidak perlu diubah. Nama jabatan tercantum di sertifikat, sehingga sertifikat pemegangnya dicabut dengan alasan "Nama jabatan diubah" dan pemegang mengaktifkan ulang tanda tangannya seperti pada bagian 1.5 (`POSITION_RENAMED`). Dokumen yang ditandatangani sebelumnya tetap mencantumkan nama jabatan lama.

Jika tugas jabatan dipecah atau digabung, jabatan itu bukan berganti nama: buat jabatan baru dengan kode baru (bagian 1.1), tetapkan pemegangnya, akhiri pemegang jabatan lama, lalu hapus jabatan lama (bagian 2.3). Pengelola aplikasi mengganti kode jabatan yang dikirim aplikasinya.

### 1.7 Penetapan dari kumpulan SK dengan token API admin

Untuk banyak SK sekaligus, misalnya awal periode jabatan, penetapan dapat dijalankan alat seperti Claude Code melalui API admin. Hasilnya sama dengan penetapan di halaman admin: akun dibuat, SK disimpan, dan email undangan aktivasi dikirim ke setiap pejabat. Pejabat tetap mengaktifkan jabatan sendiri.

1. Buka Sistem & integrasi, lalu Token API admin. Isi Keterangan, misalnya alat dan pekerjaannya, dan Masa berlaku dalam jam, lalu pilih Buat token.
2. Salin token yang ditampilkan ke file yang hanya dapat dibaca pemiliknya. Token hanya ditampilkan sekali.
3. Serahkan folder SK dan lokasi file token ke alat. Alat membaca setiap SK, memeriksanya ke Tawqi tanpa menyimpan apa pun, lalu menampilkan satu tabel: file SK, jabatan, nama, email, NIP, NIDN, masa jabatan, dan hasil pemeriksaan.
4. Periksa tabel tersebut dengan SK aslinya. Setelah disetujui, alat menetapkan setiap pemegang jabatan.
5. Cabut token di halaman Token API admin setelah pekerjaan selesai.

Alat hanya menandai email tercantum di SK jika email tersebut memang tertulis di SK. SK tanpa email pejabat ditolak dan dilaporkan di tabel. Menjalankan ulang alat pada folder yang sama tidak menetapkan pemegang dua kali. Audit log mencatat admin pemilik token sebagai pelaku. Token tidak dapat mengaktifkan jabatan, menghapus pendaftaran _authenticator_, memberi peran admin, mengakhiri pemegang jabatan, atau mencabut sertifikat.

## 2. Pergantian pejabat

### 2.1 Masa jabatan selesai

Tidak perlu tindakan admin. Sertifikat pemegang habis masa berlakunya pada akhir hari terakhir masa jabatan. Setiap pukul 00.05, dokumen yang masih menunggu pemegang yang masa jabatannya selesai ditolak dengan alasan "Masa jabatan berakhir", dan aplikasi pengirim menerima pemberitahuannya. Tetapkan pemegang baru dari SK berikutnya (bagian 1.2).

### 2.2 Mengakhiri sebelum masa jabatan selesai

Untuk pejabat yang diganti sebelum masa jabatannya selesai, pindah jabatan, atau dugaan akun disalahgunakan.

1. Buka jabatan, lalu di daftar pemegang pilih Akhiri sebelum masa jabatan selesai.
2. Isi alasan, misalnya nomor SK pemberhentian, lalu Akhiri dan cabut sertifikat.
3. Sertifikat dicabut dan masuk daftar sertifikat yang dicabut (CRL), sehingga pemeriksa dokumen dapat melihatnya.
4. Dokumen yang menunggu tanda tangan pemegang itu ditolak. Aplikasi pengirim menerima pemberitahuan dan mengirim ulang; dokumen yang dikirim ulang sampai ke pemegang berikutnya.

![Mengakhiri pemegang jabatan](screenshots/admin/akhiri-pemegang.png)

Dokumen yang ditandatangani sebelum pencabutan sertifikat tetap sah. Akun pejabat tidak ikut dihapus.

Pejabat yang diangkat lagi, ke jabatan yang sama atau jabatan lain, ditetapkan dari SK barunya (bagian 1.2) dan melakukan aktivasi lagi. Akun Google dan authenticator yang sudah terdaftar tetap digunakan.

Dugaan penyalahgunaan: setelah mengakhiri, laporkan ke pimpinan beserta daftar dokumen yang ditandatangani sejak waktu dugaan, dari _audit log_.

### 2.3 Menghapus jabatan

Untuk jabatan yang dihapus dari struktur organisasi. Akhiri pemegangnya lebih dahulu, lalu di halaman jabatan isi alasan dan pilih Hapus jabatan. Kode jabatan tidak dapat digunakan lagi.

### 2.4 Menghentikan tanda tangan otomatis

Buka tanda tangan otomatis, isi alasan, lalu Hentikan dan cabut sertifikat. Sertifikatnya masuk CRL; dokumen yang sudah ditandatangani tetap sah.

## 3. Tanda tangan otomatis dan aplikasi

Aplikasi seperti Anjungan Cetak Mandiri menandatangani dokumen tanpa pejabat yang menekan tombol tanda tangan. Aplikasi tersebut menggunakan tanda tangan otomatis atas nama unit kerja, misalnya "Layanan Akademik Mandiri", bukan tanda tangan pejabat.

Halaman Tanda tangan otomatis menampilkan setiap layanan beserta kode, SK dasar, dan jenis dokumennya.

![Daftar tanda tangan otomatis](screenshots/admin/tanda-tangan-otomatis.png)

### 3.1 Membuat tanda tangan otomatis

Dasarnya SK pimpinan yang menetapkan jenis dokumen yang ditandatangani otomatis, format isinya, dan syarat penerbitannya.

1. Buka Tanda tangan otomatis, lalu Buat tanda tangan otomatis.
2. Isi nama layanan, unit dan jabatan penanggung jawab, nomor dan tanggal SK, serta kode yang digunakan aplikasi (`institutionalKey`).
3. Pilih jenis dokumen sesuai SK dan aplikasi yang boleh memakainya. Permintaan dengan jenis dokumen lain ditolak.
4. Sertifikat atas nama unit dan institusi langsung terbit.

![Formulir tanda tangan otomatis](screenshots/admin/tanda-tangan-otomatis-baru.png)

### 3.2 Mendaftarkan aplikasi

Halaman Aplikasi menampilkan aplikasi yang terdaftar beserta awalan _API key_, jenis dokumen yang boleh dikirim, dan penanda tangan yang boleh dituju.

![Daftar aplikasi](screenshots/admin/aplikasi.png)

1. Buka Aplikasi, lalu Daftarkan aplikasi.
2. Isi nama aplikasi, jenis dokumen yang boleh dikirim, dan tautan kembali ke aplikasi bila aplikasi memiliki tombol "Setup tanda tangan Tawqi" (`/aktivasi?client=<nama>`).
3. Tawqi menampilkan _API key_ dan _webhook secret_ satu kali. Salin keduanya ke tempat penyimpanan rahasia aplikasi, lalu serahkan kepada pengelola aplikasi melalui saluran aman.
4. Di halaman aplikasi, pilih penanda tangan yang boleh dituju aplikasi tersebut. Pilihan ini juga dapat diberikan saat mendaftarkan jabatan.

![API key yang ditampilkan sekali](screenshots/admin/aplikasi-kredensial.png)

Tawqi hanya menyimpan _hash_ _API key_, sehingga _API key_ yang hilang tidak dapat ditampilkan lagi. Terbitkan API key baru di halaman aplikasi bila _API key_ hilang atau diduga bocor. _API key_ lama langsung tidak berlaku, dan aplikasi gagal memanggil Tawqi sampai kredensial baru dipasang.

Halaman aplikasi memuat pengaturan akses (jenis dokumen dan penanda tangan), Terbitkan API key baru, Cabut API key, dan _audit log_ aplikasi tersebut.

![Halaman aplikasi](screenshots/admin/aplikasi-detail.png)

Cabut API key bila aplikasi dihentikan. Nama aplikasi yang dicabut tidak dapat digunakan lagi.

### 3.3 Jenis dokumen

Buka Jenis dokumen untuk menambah jenis dokumen atau mengubah namanya. Kode jenis dokumen digunakan aplikasi dan tidak dapat diubah. Nama tampil di halaman verifikasi.

![Jenis dokumen](screenshots/admin/jenis-dokumen.png)

## 4. Mencabut dokumen

Dokumen yang diterbitkan ulang atau dibatalkan dicabut satu per satu tanpa mencabut sertifikat penanda tangan.

1. Buka Dokumen dan cari dengan kode dokumen yang tercetak, misalnya `STMIK-2026-00123`.

   ![Daftar dokumen](screenshots/admin/dokumen.png)

2. Buka dokumen, isi alasan pencabutan dokumen, lalu Cabut dokumen.
3. Halaman verifikasi menampilkan dokumen tersebut berstatus "dicabut" beserta tanggal dan alasannya. Aplikasi pengirim menerima _webhook_ `REVOKED`.

![Mencabut dokumen](screenshots/admin/cabut-dokumen.png)

Halaman dokumen juga menampilkan PDF yang dikirim atau yang sudah ditandatangani, urutan penanda tangan, _webhook_, email, dan _audit log_ dokumen tersebut.

![Halaman dokumen](screenshots/admin/dokumen-detail.png)

## 5. Memeriksa _audit log_

_Audit log_ mencatat setiap pendaftaran, aktivasi, tanda tangan, penolakan, pencabutan dokumen, pencabutan sertifikat elektronik, dan perubahan oleh admin: siapa, kapan, dari alamat IP mana, dan rinciannya. Catatan tidak dapat diubah atau dihapus.

Saring dengan rentang tanggal, pelaku, atau kode aksi, lalu Ekspor CSV untuk keperluan audit internal atau akreditasi.

![Audit log](screenshots/admin/audit.png)

## 6. Admin lain

Buka Sistem & integrasi, lalu Admin. Isi email di Tambah admin, lalu Jadikan admin. Orang yang tidak memegang jabatan tetap mendapat akun dan masuk dengan Google seperti pejabat.

![Halaman admin](screenshots/admin/admin.png)

Cabut peran admin dari halaman Admin atau dari halaman akun. Admin terakhir tidak dapat dicabut. Peran admin diperiksa pada setiap permintaan, sehingga pencabutan peran admin langsung berlaku walaupun admin tersebut sedang masuk.

## 7. Email dan _webhook_ yang gagal

Tawqi mencoba ulang pengiriman email dan _webhook_ secara otomatis. Yang sudah habis percobaannya tercantum di halaman Pengiriman beserta galat terakhirnya.

1. Perbaiki penyebabnya, misalnya aturan SMTP relay, alamat email, atau URL _webhook_ aplikasi.
2. Kirim ulang dari halaman Pengiriman.

![Pengiriman yang gagal](screenshots/admin/pengiriman.png)

## 8. Status sistem

Halaman Status sistem menampilkan status penyimpanan kunci tanda tangan, kesehatan aplikasi terhubung (dokumen terakhir diterima, pemberitahuan terakhir berhasil, jumlah yang gagal), masa berlaku sertifikat penerbit, waktu pembaruan daftar sertifikat yang dicabut (CRL), dan daftar semua sertifikat penanda tangan. Penyimpanan kunci terkunci (_sealed_) setiap kali server di-_restart_; selama terkunci, aktivasi dan penandatanganan gagal. Pengelola server melakukan _unseal_ OpenBao menurut `docs/deployment.md`.

![Status sistem](screenshots/admin/status-sistem.png)
