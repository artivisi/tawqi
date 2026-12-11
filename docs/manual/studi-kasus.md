# Studi Kasus: STMIK Tazkia

Bab ini menggambarkan Tawqi di STMIK Tazkia dalam bentuk rancangan akhirnya: empat aplikasi kampus terhubung ke satu instalasi Tawqi. Sebagian alur sudah berjalan dan sebagian masih rancangan. Status setiap bagian dirangkum di bagian Status implementasi di akhir bab. Nama pejabat dan nomor SK dalam bab ini adalah contoh.

Universitas Tazkia menggunakan rancangan yang sama pada instalasinya sendiri (`sign.tazkia.ac.id`, `verify.tazkia.ac.id`), dengan CA dan jabatannya sendiri.

## Gambaran sistem

STMIK Tazkia menjalankan satu instalasi Tawqi dengan dua alamat: `sign.stmik.tazkia.ac.id` untuk pejabat, admin, dan aplikasi, serta `verify.stmik.tazkia.ac.id` untuk publik. Empat aplikasi kampus terhubung ke Tawqi.

| Aplikasi | Peran terhadap Tawqi | Pola penandatanganan |
|---|---|---|
| Sistem Informasi Administrasi Akademik (SIAKAD) | Menerbitkan dokumen akademik yang ditandatangani pejabat: surat aktif kuliah, surat keterangan mahasiswa, surat pengantar magang dan penelitian, transkrip nilai, SK kalender akademik | Pola A (pejabat menandatangani), satu dokumen per tindakan: pejabat membaca dan menandatangani setiap dokumen sendiri-sendiri |
| Aplikasi Penerimaan Mahasiswa Baru (PMB) | Menerbitkan surat penerimaan mahasiswa baru per gelombang seleksi | Pola A (pejabat menandatangani), secara _batch_: ratusan surat dikirim sekaligus dan ditandatangani Ketua dengan satu tindakan |
| Aplikasi SDM | Menerbitkan SK pengangkatan pejabat. Setelah SK ditandatangani Ketua lewat Tawqi, aplikasi SDM meminta Tawqi menetapkan orang yang diangkat dalam SK sebagai pemegang jabatan. | Pola A (pejabat menandatangani), ditambah penetapan pemegang jabatan |
| Anjungan Cetak Mandiri | Mencetak surat aktif kuliah dan dokumen akademik lain untuk mahasiswa, tanpa petugas | Pola B (tanda tangan otomatis) |

Pola A dan pola B dijelaskan di [Konsep Dasar](konsep.md), bagian Dua pola penandatanganan.

![Konteks sistem](diagram/konteks.svg)

Jabatan yang digunakan dalam contoh ini:

| Kode | Jabatan | Menandatangani |
|---|---|---|
| `ketua` | Ketua | SK pengangkatan, surat penerimaan, SK kalender akademik, memo |
| `waket1` | Wakil Ketua I | Surat pengantar magang dan penelitian, transkrip nilai, surat tugas mengajar, memo |
| `kaprodi.si` | Ketua Program Studi Sistem Informasi | Surat rekomendasi, memo |
| `kabag.aak` | Kepala Bagian Administrasi Akademik dan Kemahasiswaan | Surat aktif kuliah dan surat keterangan mahasiswa yang diajukan mahasiswa di SIAKAD |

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

## SIAKAD: dokumen akademik

SIAKAD menyimpan data mahasiswa, registrasi, dan nilai, sehingga sebagian besar dokumen akademik terbit dari SIAKAD.

1. Mahasiswa mengajukan surat di SIAKAD, misalnya surat aktif kuliah atau surat pengantar magang. Dokumen lain disiapkan staf akademik, misalnya transkrip nilai dan SK kalender akademik.
2. Bila jenis dokumen memerlukan persetujuan, misalnya dari Ketua Program Studi, persetujuan diberikan di SIAKAD. Persetujuan ini bukan tanda tangan di Tawqi.
3. SIAKAD membuat PDF, lalu mengirimkannya ke kode jabatan penanda tangan (pola A).
4. Pejabat menerima email, membaca dokumen, lalu menandatangani atau menolak di portal Tawqi.
5. Setelah menerima _webhook_ `SIGNED`, SIAKAD mengunduh PDF yang sudah ditandatangani dan menyediakannya bagi mahasiswa.

## PMB: surat penerimaan

Satu gelombang seleksi dapat menghasilkan ratusan surat penerimaan. Isi surat sama, hanya nama dan nomor pendaftaran yang berbeda, sehingga menandatangani surat satu per satu tidak praktis. Karena itu PMB mengirim seluruh surat satu gelombang sebagai satu _batch_. Ketua memeriksa contoh surat dan daftar penerima, lalu menandatangani seluruh _batch_ dengan satu tindakan dan satu kode _authenticator_. Setiap surat tetap mendapat tanda tangan dan kode QR sendiri, sehingga setiap surat dapat diverifikasi dan dicabut sendiri-sendiri.

![Alur surat penerimaan](diagram/alur-spmb.svg)

1. Hasil seleksi satu gelombang ditetapkan di PMB.
2. PMB membuat satu PDF surat penerimaan untuk setiap pendaftar yang diterima, sekali saja. Surat tidak dibuat ulang setiap kali diunduh, karena setiap pembuatan ulang menghasilkan PDF berbeda yang tidak bertanda tangan.
3. PMB mengirim seluruh surat sebagai satu _batch_ untuk ditandatangani Ketua.
4. Ketua memeriksa contoh surat dan daftar penerima, lalu menandatangani seluruh _batch_ dengan satu kode _authenticator_.
5. Untuk setiap surat, Tawqi mengirim _webhook_ `SIGNED`. PMB mengunduh PDF bertanda tangan dan menyimpannya. Pendaftar mengunduh file yang disimpan PMB.
6. Jika penerimaan dibatalkan, misalnya pendaftar mengundurkan diri atau hasil seleksi dikoreksi, PMB mencabut surat tersebut dengan alasannya. Halaman verifikasi langsung menampilkan status dicabut.

Sampai _webhook_ `SIGNED` diterima, PMB menampilkan surat sebagai "menunggu tanda tangan" dan tidak memberikan PDF yang belum ditandatangani.

## Aplikasi SDM: pengangkatan pejabat

Tawqi dapat digunakan tanpa aplikasi lain. Admin Tawqi menetapkan pemegang jabatan di halaman admin dengan mengunggah file SK ([Panduan Admin](01-admin.md), bagian 1.2).

Institusi yang memiliki aplikasi SDM sendiri dapat mengintegrasikannya dengan Tawqi. Aplikasi SDM mengirim SK pengangkatan ke Tawqi lewat API secara _host-to-host_ (H2H), yaitu langsung dari server aplikasi SDM ke server Tawqi. Admin tidak perlu lagi mengunggah SK dan mengetik ulang datanya. Rancangan STMIK Tazkia menggunakan cara ini, karena SK pengangkatan memang disusun di aplikasi SDM.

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

_API key_ aplikasi SDM dapat menetapkan pejabat, sehingga _API key_ yang bocor berisiko lebih besar dibandingkan _API key_ aplikasi lain. Risiko ini dimitigasi dengan empat cara:

- Penetapan hanya dari SK yang sudah ditandatangani di Tawqi oleh jabatan yang berwenang mengangkat. _API key_ saja tidak cukup untuk mengangkat siapa pun.
- Email pejabat harus berdomain institusi, dan aktivasi tetap memerlukan login akun Google pejabat tersebut.
- Setiap aktivasi dilaporkan lewat email ke pejabat, IT, dan SDM.
- Admin tetap dapat mengakhiri pemegang jabatan dan mencabut _API key_ aplikasi SDM.

## Anjungan Cetak Mandiri

Anjungan Cetak Mandiri adalah unit komputer dengan layar sentuh, pemindai QR, dan printer A4 di area kampus. Seperti ATM (Anjungan Tunai Mandiri), mahasiswa mencetak sendiri surat aktif kuliah dan dokumen akademik lain tanpa menunggu petugas. API anjungan adalah modul SIAKAD, karena SIAKAD menyimpan semua data yang diperiksa: status mahasiswa, registrasi, dan nilai. Setiap unit menjalankan agen cetak yang menghubungi SIAKAD dari dalam jaringan kampus.

![Alur anjungan](diagram/alur-anjungan.svg)

1. Mahasiswa memindai e-KTM dari ponselnya di unit anjungan.
2. SIAKAD memeriksa token e-KTM, status mahasiswa, syarat dokumen, dan kuota cetak, lalu membuat PDF.
3. Sebelum menandatangani, SIAKAD memastikan unit dan printernya siap.
4. SIAKAD memanggil `POST /documents/sign-now` dengan tanda tangan otomatis Layanan Akademik Mandiri. Tawqi memeriksa bahwa jenis dokumen tercantum di SK, menandatangani, lalu mengirim _response_ berupa PDF yang sudah ditandatangani.
5. Agen cetak mencetak PDF tersebut.

Anjungan menerapkan prinsip _fail closed_: jika SIAKAD, Tawqi, atau printer bermasalah, layar menampilkan penyebabnya, petugas menerima peringatan, dan tidak ada yang dicetak. Anjungan tidak menyimpan antrean cetak. Anjungan tidak dijaga petugas, sehingga dokumen yang tercetak belakangan, setelah mahasiswa pergi, dapat diambil siapa saja. Jika printer gagal setelah dokumen ditandatangani, SIAKAD mencabut dokumen tersebut dengan alasan "gagal cetak", sehingga tidak ada dokumen sah yang tidak dipegang mahasiswa.

Anjungan menggunakan _API key_ sendiri, terpisah dari _API key_ yang digunakan SIAKAD untuk mengirim surat ke pejabat. Bila _API key_ anjungan dicabut, SIAKAD tetap dapat mengirim surat ke pejabat. Bila _API key_ SIAKAD dicabut, anjungan tetap dapat mencetak dokumen. _API key_ anjungan hanya disimpan di server SIAKAD, tidak di unit anjungan.

## Verifikasi oleh penerima

Dokumen yang ditandatangani lewat Tawqi akhirnya sampai ke pihak di luar kampus, misalnya perusahaan tempat magang yang menerima surat pengantar, sekolah asal yang menerima salinan surat penerimaan, atau orang tua mahasiswa yang menerima transkrip nilai anaknya. Penerima tidak memiliki akun Tawqi dan tidak perlu menghubungi STMIK Tazkia. Penerima memeriksa keaslian dokumen sendiri lewat halaman verifikasi, baik dari dokumen cetak maupun dari file PDF.

![Alur verifikasi](diagram/alur-verifikasi.svg)

Penerima memindai kode QR dan memastikan alamatnya `verify.stmik.tazkia.ac.id`. Halaman verifikasi menampilkan status, jenis dan kode dokumen, nama pemilik dokumen, penanda tangan, dan tanggal terbit, serta menyediakan PDF asli untuk dibandingkan. Dokumen yang diterima sebagai file dapat diunggah untuk memeriksa bahwa isinya tidak berubah ([Panduan Verifikasi](03-verifikasi.md)).

## Keputusan arsitektur

| # | Keputusan | Alternatif | Alasan | Konsekuensi |
|---|---|---|---|---|
| 1 | Satu instalasi untuk setiap institusi | Satu instalasi untuk banyak institusi (_multi-tenant_) | CA, domain verifikasi, pejabat, dan peraturan berbeda di setiap institusi. Kebocoran atau gangguan di satu institusi tidak merembet ke institusi lain. | STMIK dan Universitas Tazkia mengelola dua instalasi. Pembaruan aplikasi diinstal dua kali. |
| 2 | Satu aplikasi (_monolith_) untuk API, portal, admin, dan verifikasi | Layanan terpisah untuk setiap bagian | Tim kecil, satu kali instalasi, satu basis data. Alamat `verify.*` hanya melayani halaman verifikasi, yang terbuka untuk publik tanpa login. Alamat `sign.*` melayani portal pejabat dan halaman admin, yang mewajibkan login untuk setiap pejabat dan admin, serta API untuk aplikasi. | Lonjakan akses verifikasi, misalnya saat wisuda, membebani proses yang sama dengan penandatanganan. |
| 3 | Aplikasi mengirim dokumen ke kode jabatan | Ke akun orang | Pergantian pejabat tidak mengubah aplikasi. | Dokumen yang tertunda saat pergantian ditolak dan dikirim ulang. Aplikasi harus menangani `HOLDER_ENDED` dan `TERM_ENDED`. |
| 4 | _Private key_ di OpenBao Transit | _Private key_ di basis data atau file, terenkripsi | _Private key_ tidak pernah keluar, termasuk ke admin dan pengelola server. Syarat Pasal 11 huruf b. | Setelah server di-_restart_, OpenBao terkunci sampai pemegang kunci melakukan _unseal_. Selama OpenBao terkunci, tidak ada dokumen yang dapat ditandatangani. |
| 5 | Login Google institusi ditambah kode _authenticator_ per tindakan | Kata sandi Tawqi sendiri | Tawqi tidak menyimpan kata sandi. Akun Google dapat digunakan orang lain, misalnya staf yang diberi kata sandi oleh pejabat atau penyerang yang membobol akun. Karena itu setiap tanda tangan juga memerlukan kode _authenticator_ dari ponsel pejabat. | Pejabat yang kehilangan ponsel tidak dapat menandatangani sampai admin menghapus pendaftaran _authenticator_ dan pejabat mendaftar ulang. |
| 6 | Pola A: aplikasi tidak menunggu tanda tangan, dan Tawqi mengirim hasilnya lewat _webhook_ | Aplikasi menanyakan status berkala (_polling_) | Pejabat dapat menandatangani berjam-jam kemudian. _Webhook_ memberi tahu aplikasi tepat saat status berubah. | Aplikasi menyediakan alamat _webhook_ yang memeriksa HMAC. Tawqi mencoba ulang pengiriman yang gagal dan menampilkannya di halaman admin. |
| 7 | Pola B untuk anjungan: anjungan menunggu PDF yang sudah ditandatangani dalam _response_ yang sama, dan tidak mencetak apa pun bila terjadi gangguan (_fail closed_) | Antrean tanda tangan dan cetak | Mahasiswa menunggu di depan anjungan. Anjungan tidak dijaga petugas, sehingga dokumen yang tercetak belakangan, setelah mahasiswa pergi, dapat diambil orang yang tidak berhak. | Gangguan Tawqi langsung menghentikan anjungan. |
| 8 | Tanda tangan otomatis terpisah dari tanda tangan pejabat | Aplikasi menggunakan _private key_ pejabat dengan izinnya | Sertifikat tidak boleh menyatakan pejabat menyetujui dokumen yang tidak pernah dilihatnya. | Daftar jenis dokumen yang dapat ditandatangani secara otomatis, tanpa tindakan pejabat, ditetapkan melalui SK. |
| 9 | Token acak 128 bit di kode QR | Kode dokumen berurutan | Alamat dokumen lain tidak dapat ditebak. | Kode dokumen tetap tercetak untuk keperluan administrasi, tetapi tidak membuka halaman verifikasi. |
| 10 | Aplikasi SDM sebagai sumber pengangkatan, dari SK yang ditandatangani di Tawqi | Admin mengetik ulang data SK | Satu sumber data. Bukti identitas pejabat berupa dokumen yang terverifikasi. | _API key_ aplikasi SDM berisiko lebih besar dan harus dibatasi seperti di bagian aplikasi SDM. |
| 11 | Satu _API key_ untuk setiap aplikasi, dibatasi jenis dokumen dan jabatan | Satu _API key_ untuk semua aplikasi | Pencabutan satu _API key_ tidak menghentikan aplikasi lain. _Audit log_ mencatat aplikasi pengirim. | Admin mengelola daftar aplikasi dan izinnya. |

## Atribut kualitas

| Atribut | Bentuknya di STMIK Tazkia |
|---|---|
| Keamanan | Setiap tanda tangan memerlukan login Google dan kode _authenticator_ dari ponsel pejabat. _Private key_ tidak keluar dari OpenBao. Izin diatur per jabatan dan per aplikasi. Setiap aktivasi dan tanda tangan dilaporkan lewat email. |
| Keterlacakan | _Audit log_ Tawqi mencatat pelaku, waktu, alamat IP, aplikasi, dan sidik dokumen. Aplikasi menyimpan ID dokumen Tawqi, sehingga dokumen dapat ditelusuri dari kedua sisi. |
| Ketersediaan | Satu server. OpenBao terkunci setelah server di-_restart_, dan selama terkunci pejabat tidak dapat menandatangani dan anjungan berhenti melayani. _Webhook_ dan email yang gagal dicoba ulang otomatis. |
| Kinerja | Penandatanganan otomatis untuk anjungan selesai dalam waktu kurang dari sepersepuluh detik untuk surat dua halaman, sehingga waktu tunggu mahasiswa di depan anjungan hampir seluruhnya waktu mencetak. |
| Kemudahan perubahan | Pergantian pejabat, penambahan jenis dokumen, dan penambahan aplikasi dilakukan di halaman admin tanpa mengubah kode |
| Interoperabilitas | Tanda tangan PAdES dapat diperiksa di Adobe Acrobat Reader tanpa Tawqi |

## Status implementasi

Per Desember 2026, Tawqi sudah terinstal di STMIK Tazkia (`sign.stmik.tazkia.ac.id`, `verify.stmik.tazkia.ac.id`) dan sedang dalam fase testing. Bagian yang masih dalam fase desain sudah memiliki rancangan, tetapi belum dibuat.

| Bagian | Status |
|---|---|
| Pengiriman dokumen, penandatanganan tunggal, berurutan, dan tanpa urutan, penolakan, _webhook_, pencabutan dokumen | Fase testing |
| Portal pejabat: login Google, aktivasi, kode _authenticator_, laporan email | Fase testing |
| Halaman admin: jabatan, pemegang jabatan dari SK, aplikasi, tanda tangan otomatis, _audit log_ | Fase testing |
| `sign-now` dan pencabutan dokumen untuk anjungan | Fase testing |
| Daftar jabatan dan pemegangnya untuk aplikasi (`GET /positions`) | Fase testing |
| Integrasi SIAKAD: surat mahasiswa | Fase testing |
| Anjungan: agen cetak dan penyiapan unit | Fase testing, belum diuji di perangkat sebenarnya |
| Penandatanganan _batch_ (`POST /batches`) | Fase desain |
| Integrasi PMB | Fase desain (`docs/developer-guide/spmb.md`) |
| Penetapan dan pengakhiran pemegang jabatan oleh aplikasi SDM | Fase desain |
| Integrasi SIAKAD: transkrip nilai dan SK kalender akademik | Fase desain |
| Anjungan: modul API dan layar di SIAKAD | Fase desain |

## Bahan diskusi

Pertanyaan berikut dapat digunakan untuk mata kuliah perancangan arsitektur perangkat lunak.

1. Aplikasi SDM menetapkan pejabat dari SK yang ditandatangani di Tawqi, bukan dari data yang dikirim bersama _API key_. Apa yang dapat dilakukan penyerang yang memegang _API key_ aplikasi SDM pada masing-masing rancangan?
2. Anjungan memilih _fail closed_ tanpa antrean. Dalam keadaan apa antrean justru lebih tepat, dan apa yang harus ditambahkan agar antrean aman?
3. Aplikasi PMB mati selama satu hari saat Ketua menandatangani _batch_. Apa yang terjadi pada _webhook_, dan bagaimana PMB memulihkan statusnya?
4. OpenBao terkunci pada Senin pukul 08.00 setelah server di-_restart_. Gambarkan dampaknya pada aplikasi SDM, PMB, SIAKAD, dan anjungan.
5. STMIK Tazkia berubah bentuk menjadi bagian dari Universitas Tazkia. Apa yang terjadi pada dokumen yang sudah ditandatangani CA STMIK, dan apakah dua instalasi perlu digabung?
6. Pada keputusan 2, kapan halaman verifikasi layak dipisah menjadi layanan sendiri? Ukuran apa yang digunakan untuk memutuskannya?
7. Ketua menandatangani _batch_ ratusan surat setelah memeriksa contoh dan daftar penerima. Apakah itu cukup sebagai bukti persetujuan untuk setiap surat (Pasal 11 huruf f)? Rancang alternatifnya.
8. Pilih satu atribut kualitas pada tabel di atas, lalu rancang pengujian yang membuktikan atribut tersebut terpenuhi.
