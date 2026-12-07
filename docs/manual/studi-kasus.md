# Studi Kasus: STMIK Tazkia

Bab ini menggambarkan Tawqi di STMIK Tazkia dalam bentuk rancangan akhirnya: tiga aplikasi kampus terhubung ke satu instalasi Tawqi. Sebagian alur sudah berjalan dan sebagian masih rancangan. Status setiap bagian dirangkum di bagian Status implementasi di akhir bab. Nama pejabat dan nomor SK dalam bab ini adalah contoh.

Universitas Tazkia menggunakan rancangan yang sama pada instalasinya sendiri (`sign.tazkia.ac.id`, `verify.tazkia.ac.id`), dengan CA dan jabatannya sendiri.

## Gambaran sistem

STMIK Tazkia menjalankan satu instalasi Tawqi dengan dua alamat: `sign.stmik.tazkia.ac.id` untuk pejabat, admin, dan aplikasi, serta `verify.stmik.tazkia.ac.id` untuk publik. Tiga aplikasi dipilih sebagai contoh karena masing-masing mewakili satu pola integrasi.

| Aplikasi | Peran terhadap Tawqi | Pola |
|---|---|---|
| Aplikasi SDM | Sumber data pemegang jabatan: SK pengangkatan ditandatangani lewat Tawqi, lalu pemegangnya ditetapkan dari SK tersebut | A, ditambah penetapan pemegang jabatan |
| SPMB | Menerbitkan surat penerimaan mahasiswa baru per gelombang seleksi | A, _batch_ |
| Anjungan cetak dokumen | Mencetak surat aktif kuliah dan dokumen akademik lain untuk mahasiswa, tanpa petugas | B, tanda tangan otomatis |

![Konteks sistem](diagram/konteks.svg)

Jabatan yang digunakan dalam contoh ini:

| Kode | Jabatan | Menandatangani |
|---|---|---|
| `ketua` | Ketua | SK pengangkatan, surat penerimaan, SK kalender akademik, memo |
| `waket1` | Wakil Ketua I | Surat pengantar magang dan penelitian, surat tugas mengajar, memo |
| `kaprodi.si` | Ketua Program Studi Sistem Informasi | Surat rekomendasi, memo |
| `kaak` | Kepala Bagian Administrasi Akademik dan Kemahasiswaan | Surat aktif kuliah dan surat keterangan mahasiswa yang diajukan lewat SILINCAH |

Tanda tangan otomatis `stmik-layanan-akademik-mandiri` (Layanan Akademik Mandiri) digunakan anjungan untuk jenis dokumen yang tercantum di SK Ketua.

## Komponen Tawqi

![Komponen Tawqi](diagram/kontainer.svg)

| Komponen | Isi |
|---|---|
| Tawqi | Satu aplikasi Spring Boot yang melayani REST API, portal pejabat, halaman admin, dan halaman verifikasi. Alamat `verify.*` hanya melayani halaman verifikasi. |
| PostgreSQL | Dokumen, jabatan dan pemegangnya, aplikasi, _audit log_ |
| Penyimpanan file | PDF yang dikirim aplikasi, PDF bertanda tangan, file SK pengangkatan |
| OpenBao | CA institusi dan CRL (mesin PKI), _private key_ setiap pemegang jabatan dan layanan (mesin Transit) |

Aplikasi kampus hanya terhubung ke REST API dan tidak pernah mengakses OpenBao atau basis data Tawqi secara langsung.

## Aplikasi SDM: pengangkatan pejabat

Saat ini admin Tawqi menetapkan pemegang jabatan di halaman admin dengan mengunggah file SK ([Panduan Admin](01-admin.md), bagian 1.2). Pada rancangan akhir, data itu berasal dari aplikasi SDM, karena SK pengangkatan memang disusun di sana.

### Alur pengangkatan

![Alur pengangkatan pejabat](diagram/alur-pengangkatan.svg)

1. Staf SDM menyusun SK pengangkatan di aplikasi SDM, lengkap dengan nama, NIP, NIDN, email institusi, dan masa jabatan.
2. Aplikasi SDM mengirim SK tersebut ke Tawqi untuk ditandatangani Ketua (pola A, jenis dokumen `SK_PENGANGKATAN`).
3. Setelah menerima _webhook_ `SIGNED`, aplikasi SDM meminta Tawqi menetapkan pemegang jabatan dari dokumen SK tersebut.
4. Tawqi memeriksa bahwa SK berstatus sah, ditandatangani jabatan yang berwenang mengangkat, dan email pejabat berdomain institusi. File SK sudah tersimpan di Tawqi, sehingga tidak perlu diunggah ulang.
5. Pejabat menerima undangan aktivasi, lalu mengaktifkan tanda tangannya ([Panduan Penanda Tangan](02-penanda-tangan.md), bagian 2).

Dengan alur ini, bukti identitas pejabat (Pasal 11 huruf e) berupa SK yang ditandatangani dan diverifikasi di sistem yang sama. Admin tidak lagi mengetik ulang data dari SK.

Pengangkatan Ketua sendiri berasal dari SK Yayasan, yang tidak diterbitkan lewat Tawqi STMIK. Karena itu halaman admin tetap diperlukan untuk penetapan semacam ini dan untuk koreksi.

### Pemberhentian dan mutasi

![Pergantian pejabat di tengah proses](diagram/alur-pergantian.svg)

Saat SK pemberhentian atau mutasi terbit, aplikasi SDM meminta Tawqi mengakhiri pemegang jabatan. Tawqi mencabut sertifikatnya. Dokumen yang masih menunggu tanda tangan pemegang tersebut ditolak dengan `rejectionKind` `HOLDER_ENDED`, dan aplikasi pengirim mengirim ulang ke pemegang berikutnya dengan kode jabatan yang sama. Masa jabatan yang habis sesuai SK tidak memerlukan tindakan: Tawqi memeriksanya setiap hari pukul 00.05 dan menolak dokumen yang tertunda dengan `TERM_ENDED`.

### Batas kewenangan aplikasi SDM

_API key_ aplikasi SDM dapat menetapkan pejabat, sehingga _API key_ yang bocor berisiko lebih besar dibandingkan _API key_ aplikasi lain. Rancangan membatasinya dengan empat pengaman:

- Penetapan hanya dari SK yang sudah ditandatangani di Tawqi oleh jabatan yang berwenang mengangkat. _API key_ saja tidak cukup untuk mengangkat siapa pun.
- Email pejabat harus berdomain institusi, dan aktivasi tetap memerlukan login akun Google pejabat tersebut.
- Setiap aktivasi dilaporkan lewat email ke pejabat, IT, dan SDM.
- Admin tetap dapat mengakhiri pemegang jabatan dan mencabut _API key_ aplikasi SDM.

## SPMB: surat penerimaan

![Alur surat penerimaan](diagram/alur-spmb.svg)

1. Hasil seleksi satu gelombang ditetapkan di SPMB.
2. SPMB membuat satu PDF surat penerimaan untuk setiap pendaftar yang diterima, sekali saja. Surat tidak dibuat ulang setiap kali diunduh, karena setiap pembuatan ulang menghasilkan PDF berbeda yang tidak bertanda tangan.
3. SPMB mengirim seluruh surat sebagai satu _batch_ untuk ditandatangani Ketua.
4. Ketua memeriksa contoh surat dan daftar penerima, lalu menandatangani seluruh _batch_ dengan satu kode _authenticator_.
5. Untuk setiap surat, Tawqi mengirim _webhook_ `SIGNED`. SPMB mengunduh PDF bertanda tangan dan menyimpannya. Pendaftar mengunduh file yang disimpan SPMB.
6. Jika penerimaan dibatalkan, misalnya pendaftar mengundurkan diri atau hasil seleksi dikoreksi, SPMB mencabut surat tersebut dengan alasannya. Halaman verifikasi langsung menampilkan status dicabut.

Sampai _webhook_ `SIGNED` diterima, SPMB menampilkan surat sebagai "menunggu tanda tangan" dan tidak memberikan PDF yang belum ditandatangani.

## Anjungan cetak dokumen

Anjungan cetak dokumen adalah unit komputer dengan layar sentuh, pemindai QR, dan printer A4 di area kampus. Mahasiswa mencetak sendiri surat aktif kuliah dan dokumen akademik lain tanpa menunggu petugas. API anjungan adalah modul SILINCAH, karena SILINCAH menyimpan semua data yang diperiksa: status mahasiswa, registrasi, dan nilai. Setiap unit menjalankan agen cetak yang menghubungi SILINCAH dari dalam jaringan kampus.

![Alur anjungan](diagram/alur-anjungan.svg)

1. Mahasiswa memindai e-KTM dari ponselnya di unit anjungan.
2. SILINCAH memeriksa token e-KTM, status mahasiswa, syarat dokumen, dan kuota cetak, lalu membuat PDF.
3. Sebelum menandatangani, SILINCAH memastikan unit dan printernya siap.
4. SILINCAH memanggil `POST /documents/sign-now` dengan tanda tangan otomatis Layanan Akademik Mandiri. Tawqi memeriksa bahwa jenis dokumen tercantum di SK, menandatangani, dan mengembalikan PDF bertanda tangan dalam jawaban yang sama.
5. Agen cetak mencetak PDF tersebut.

Anjungan menerapkan prinsip _fail closed_: jika SILINCAH, Tawqi, atau printer bermasalah, layar menampilkan penyebabnya, petugas menerima peringatan, dan tidak ada yang dicetak. Tidak ada antrean cetak yang keluar belakangan di anjungan tanpa penjaga. Jika printer gagal setelah dokumen ditandatangani, SILINCAH mencabut dokumen tersebut dengan alasan "gagal cetak", sehingga tidak ada dokumen sah yang tidak dipegang mahasiswa.

Anjungan menggunakan _API key_ sendiri, terpisah dari _API key_ SILINCAH untuk surat yang ditandatangani pejabat. Mencabut salah satunya tidak menghentikan yang lain. _API key_ hanya ada di server SILINCAH, tidak di unit anjungan.

## Verifikasi oleh penerima

![Alur verifikasi](diagram/alur-verifikasi.svg)

Perusahaan tempat magang menerima surat pengantar, atau sekolah asal menerima salinan surat penerimaan. Penerima memindai kode QR dan memastikan alamatnya `verify.stmik.tazkia.ac.id`. Halaman verifikasi menampilkan status, jenis dan kode dokumen, nama pemilik dokumen, penanda tangan, dan tanggal terbit, serta menyediakan PDF asli untuk dibandingkan. Dokumen yang diterima sebagai file dapat diunggah untuk memeriksa bahwa isinya tidak berubah ([Panduan Verifikasi](03-verifikasi.md)).

## Keputusan arsitektur

| # | Keputusan | Alternatif | Alasan | Konsekuensi |
|---|---|---|---|---|
| 1 | Satu instalasi untuk setiap institusi | Satu instalasi untuk banyak institusi (_multi-tenant_) | CA, domain verifikasi, pejabat, dan peraturan berbeda di setiap institusi. Kebocoran atau gangguan di satu institusi tidak merembet ke institusi lain. | STMIK dan Universitas Tazkia mengelola dua instalasi. Pembaruan aplikasi dipasang dua kali. |
| 2 | Satu aplikasi (_monolith_) untuk API, portal, admin, dan verifikasi | Layanan terpisah untuk setiap bagian | Tim kecil, satu kali pemasangan, satu basis data. Pemisahan yang penting, yaitu permukaan publik, dicapai lewat alamat `sign.*` dan `verify.*`. | Lonjakan akses verifikasi, misalnya saat wisuda, membebani proses yang sama dengan penandatanganan. |
| 3 | Aplikasi mengirim dokumen ke kode jabatan | Ke akun orang | Pergantian pejabat tidak mengubah aplikasi. | Dokumen yang tertunda saat pergantian ditolak dan dikirim ulang. Aplikasi harus menangani `HOLDER_ENDED` dan `TERM_ENDED`. |
| 4 | _Private key_ di OpenBao Transit | _Private key_ di basis data atau file, terenkripsi | _Private key_ tidak pernah keluar, termasuk ke admin dan pengelola server. Syarat Pasal 11 huruf b. | Setelah server dinyalakan ulang, OpenBao terkunci sampai pemegang kunci membukanya. Selama itu tidak ada tanda tangan. |
| 5 | Login Google institusi ditambah kode _authenticator_ per tindakan | Kata sandi Tawqi sendiri | Tawqi tidak menyimpan kata sandi. Akun Google saja tidak membuktikan penguasaan tunggal saat tanda tangan, sehingga diperlukan faktor kedua dari ponsel pejabat. | Pejabat yang kehilangan ponsel tidak dapat menandatangani sampai admin menghapus pendaftaran _authenticator_ dan pejabat mendaftar ulang. |
| 6 | Pola A asinkron dengan _webhook_ | Aplikasi menanyakan status berkala (_polling_) | Pejabat dapat menandatangani berjam-jam kemudian. _Webhook_ memberi tahu aplikasi tepat saat status berubah. | Aplikasi menyediakan alamat _webhook_ yang memeriksa HMAC. Tawqi mencoba ulang pengiriman yang gagal dan menampilkannya di halaman admin. |
| 7 | Pola B sinkron dan _fail closed_ untuk anjungan | Antrean tanda tangan dan cetak | Mahasiswa menunggu di depan anjungan. Dokumen yang tercetak belakangan tanpa penjaga dapat diambil orang lain. | Gangguan Tawqi langsung menghentikan anjungan. |
| 8 | Tanda tangan otomatis terpisah dari tanda tangan pejabat | Aplikasi menggunakan _private key_ pejabat dengan izinnya | Sertifikat tidak boleh menyatakan pejabat menyetujui dokumen yang tidak pernah dilihatnya. | Setiap layanan otomatis memerlukan SK yang menetapkan jenis dokumennya. |
| 9 | Token acak 128 bit di kode QR | Kode dokumen berurutan | Alamat dokumen lain tidak dapat ditebak. | Kode dokumen tetap tercetak untuk keperluan administrasi, tetapi tidak membuka halaman verifikasi. |
| 10 | Aplikasi SDM sebagai sumber pengangkatan, dari SK yang ditandatangani di Tawqi | Admin mengetik ulang data SK | Satu sumber data. Bukti identitas pejabat berupa dokumen yang terverifikasi. | _API key_ aplikasi SDM berisiko lebih besar dan harus dibatasi seperti di bagian aplikasi SDM. |
| 11 | Satu _API key_ untuk setiap aplikasi, dibatasi jenis dokumen dan jabatan | Satu _API key_ untuk semua aplikasi | Pencabutan satu _API key_ tidak menghentikan aplikasi lain. _Audit log_ mencatat aplikasi pengirim. | Admin mengelola daftar aplikasi dan izinnya. |

## Atribut kualitas

| Atribut | Bentuknya di STMIK Tazkia |
|---|---|
| Keamanan | Faktor kedua per tanda tangan, _private key_ tidak keluar dari OpenBao, izin per jabatan dan per aplikasi, laporan email setiap aktivasi dan tanda tangan |
| Keterlacakan | _Audit log_ Tawqi mencatat pelaku, waktu, alamat IP, aplikasi, dan sidik dokumen. Aplikasi menyimpan ID dokumen Tawqi, sehingga dokumen dapat ditelusuri dari kedua sisi. |
| Ketersediaan | Satu server. OpenBao terkunci setelah server dinyalakan ulang, dan selama terkunci pejabat tidak dapat menandatangani dan anjungan berhenti melayani. _Webhook_ dan email yang gagal dicoba ulang otomatis. |
| Kinerja | `sign-now` terukur 16 ms median untuk PDF dua halaman, dengan OpenBao di server yang sama |
| Kemudahan perubahan | Pergantian pejabat, penambahan jenis dokumen, dan penambahan aplikasi dilakukan di halaman admin tanpa mengubah kode |
| Interoperabilitas | Tanda tangan PAdES dapat diperiksa di Adobe Acrobat Reader tanpa Tawqi |

## Status implementasi

Per Desember 2026:

| Bagian | Status |
|---|---|
| Instalasi STMIK Tazkia (`sign.stmik.tazkia.ac.id`, `verify.stmik.tazkia.ac.id`) | Berjalan |
| Pengiriman dokumen, penandatanganan tunggal dan berurutan, penolakan, _webhook_, pencabutan | Sudah dibuat |
| Portal pejabat: login Google, aktivasi, kode _authenticator_, laporan email | Sudah dibuat |
| Halaman admin: jabatan, pemegang jabatan dari SK, aplikasi, tanda tangan otomatis, _audit log_ | Sudah dibuat |
| `sign-now` dan pencabutan untuk anjungan | Sudah dibuat |
| Daftar jabatan dan pemegangnya untuk aplikasi (`GET /positions`) | Sudah dibuat |
| Penandatanganan _batch_ (`POST /batches`) | Belum dibuat |
| Penetapan dan pengakhiran pemegang jabatan oleh aplikasi SDM | Rancangan |
| Integrasi SPMB | Rancangan (`docs/developer-guide/spmb.md`) |
| Anjungan: agen cetak dan penyiapan unit | Sudah dibuat, belum diuji di perangkat sebenarnya |
| Anjungan: modul API dan layar di SILINCAH | Belum dibuat |

## Bahan diskusi

Pertanyaan berikut dapat digunakan untuk mata kuliah perancangan arsitektur perangkat lunak.

1. Aplikasi SDM menetapkan pejabat dari SK yang ditandatangani di Tawqi, bukan dari data yang dikirim bersama _API key_. Apa yang dapat dilakukan penyerang yang memegang _API key_ aplikasi SDM pada masing-masing rancangan?
2. Anjungan memilih _fail closed_ tanpa antrean. Dalam keadaan apa antrean justru lebih tepat, dan apa yang harus ditambahkan agar antrean aman?
3. Aplikasi SPMB mati selama satu hari saat Ketua menandatangani _batch_. Apa yang terjadi pada _webhook_, dan bagaimana SPMB memulihkan statusnya?
4. OpenBao terkunci pada Senin pukul 08.00 setelah server dinyalakan ulang. Gambarkan dampaknya pada aplikasi SDM, SPMB, dan anjungan.
5. STMIK Tazkia berubah bentuk menjadi bagian dari Universitas Tazkia. Apa yang terjadi pada dokumen yang sudah ditandatangani CA STMIK, dan apakah dua instalasi perlu digabung?
6. Pada keputusan 2, kapan halaman verifikasi layak dipisah menjadi layanan sendiri? Ukuran apa yang digunakan untuk memutuskannya?
7. Ketua menandatangani _batch_ ratusan surat setelah memeriksa contoh dan daftar penerima. Apakah itu cukup sebagai bukti persetujuan untuk setiap surat (Pasal 11 huruf f)? Rancang alternatifnya.
8. Pilih satu atribut kualitas pada tabel di atas, lalu rancang pengujian yang membuktikan atribut tersebut terpenuhi.
