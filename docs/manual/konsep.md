# Konsep Dasar

Bab ini menjelaskan istilah dan cara kerja yang dirujuk bab-bab panduan berikutnya. Daftar istilah singkat ada di [Glosarium](glosarium.md).

## _Private key_ dan sertifikat

Tanda tangan elektronik dibuat dengan sepasang kunci. _Private key_ digunakan untuk menandatangani dan harus dirahasiakan. _Public key_ digunakan untuk memeriksa tanda tangan dan boleh diketahui siapa saja. Tanda tangan yang dibuat dengan _private key_ hanya cocok dengan _public key_ pasangannya. Jika isi dokumen berubah satu karakter saja, tanda tangan tidak lagi cocok.

_Public key_ saja belum menyebut pemiliknya. Sertifikat mengikat _public key_ dengan identitas: sertifikat menyatakan bahwa _public key_ ini milik pejabat bernama X, dengan jabatan Y, di institusi Z, dan berlaku sampai tanggal T. Pernyataan itu ditandatangani _certificate authority_ (CA), yaitu pihak yang dipercaya untuk menerbitkan sertifikat.

Di Tawqi, _private key_ disimpan di OpenBao (mesin Transit) dan tidak pernah keluar dari sana. Saat pejabat menandatangani, Tawqi mengirim sidik (_hash_) dokumen ke OpenBao, lalu OpenBao mengembalikan tanda tangannya. Pengelola server dan admin Tawqi tidak dapat membaca _private key_ siapa pun.

## Rantai sertifikat

![Rantai sertifikat](diagram/rantai-sertifikat.svg)

- **Root CA** dibuat sekali dan disimpan _offline_. Tugasnya hanya menerbitkan CA institusi.
- **CA institusi** berada di OpenBao (mesin PKI) dan menerbitkan sertifikat setiap pemegang jabatan dan setiap tanda tangan otomatis. Satu institusi memiliki satu CA.
- **Sertifikat pemegang jabatan** berlaku sampai akhir hari terakhir masa jabatan dalam SK.
- **Sertifikat tanda tangan otomatis** atas nama unit atau layanan, berlaku satu tahun.
- **CRL** (_certificate revocation list_) adalah daftar sertifikat yang dicabut sebelum habis masa berlakunya. Tawqi menerbitkannya di `verify.<domain institusi>/crl`.

Pemeriksa dokumen menelusuri rantai ini dari sertifikat penanda tangan sampai root CA, lalu memeriksa bahwa sertifikat tersebut tidak tercantum di CRL.

## Tanda tangan di PDF dan kode QR

Setiap dokumen yang ditandatangani Tawqi membawa dua tanda.

| | Tanda tangan di dalam PDF | Kode QR |
|---|---|---|
| Bentuk | Tanda tangan PAdES yang tertanam di file PDF | Gambar di halaman, mengarah ke `verify.<domain institusi>/d/<token>` |
| Diperiksa dengan | Adobe Acrobat Reader, atau unggah PDF di halaman verifikasi | Kamera ponsel |
| Berguna untuk | File PDF yang diteruskan lewat email atau diunggah ke sistem lain | Dokumen yang dicetak |
| Membuktikan | Isi file sama persis dengan yang ditandatangani | Dokumen dengan kode tersebut tercatat di institusi, beserta statusnya |

Token di kode QR adalah bilangan acak 128 bit, bukan nomor urut dokumen. Orang yang memegang satu kode QR tidak dapat menebak alamat dokumen lain.

## Jabatan dan pemegang jabatan

Aplikasi kampus tidak mengirim dokumen kepada orang, tetapi kepada **kode jabatan**, misalnya `kaprodi.si` atau `waket1`. Tawqi mencatat jabatan dan pemegangnya secara terpisah.

![Jabatan dan pemegangnya](diagram/jabatan-pemegang.svg)

- **Jabatan** dibuat sekali. Kodenya tidak pernah berubah dan tidak digunakan ulang.
- **Pemegang jabatan** adalah satu orang yang diangkat dengan satu SK untuk satu masa jabatan. Masa jabatan dua pemegang pada jabatan yang sama tidak boleh tumpang tindih.
- **Pengangkatan kembali** untuk masa berikutnya adalah pemegang baru dengan SK baru, sehingga sertifikatnya juga baru.
- Saat dokumen dikirim, Tawqi mengikatnya ke pemegang yang menjabat hari itu. Jika pemegang tersebut berhenti sebelum menandatangani, dokumen ditolak dan aplikasi mengirim ulang ke pemegang berikutnya dengan kode jabatan yang sama.

Dengan cara ini, pergantian pejabat tidak mengubah apa pun di aplikasi kampus.

Satu orang dapat memegang beberapa jabatan, misalnya Wakil Ketua I dan Ketua Program Studi. Orang tersebut tetap memiliki satu akun dan satu aplikasi _authenticator_, tetapi setiap jabatan memiliki _private key_ dan sertifikat sendiri.

## Dua jenis penanda tangan

| | Penanda tangan perorangan | Tanda tangan otomatis |
|---|---|---|
| Mewakili | Satu jabatan, dipegang bergantian oleh pejabat | Unit atau layanan, misalnya "Layanan Akademik Mandiri" |
| Dasar | SK pengangkatan pejabat dan peraturan institusi | SK pimpinan yang menetapkan layanan dan jenis dokumennya |
| Yang memicu tanda tangan | Pejabat, di portal, per dokumen atau per _batch_ | Aplikasi, lewat `POST /documents/sign-now` |
| Bukti di saat tanda tangan | Login Google institusi dan kode _authenticator_ | _API key_ aplikasi yang terikat ke layanan tersebut |
| Jenis dokumen | Yang diizinkan peraturan untuk jabatan tersebut | Hanya yang tercantum di SK. Jenis lain ditolak. |
| Tercantum di sertifikat | Nama dan jabatan pejabat | Nama layanan dan unit, tanpa nama orang |

Aturannya tegas: aplikasi tidak pernah menandatangani dengan _private key_ pejabat, walaupun pejabat mengizinkan. Dokumen yang harus terbit tanpa pejabat menekan tombol memerlukan tanda tangan otomatis dan SK. Tanpa aturan ini, sertifikat menyatakan seorang pejabat menyetujui dokumen yang tidak pernah dilihatnya.

## Dua pola penandatanganan

| | Pola A: pejabat menandatangani | Pola B: tanda tangan otomatis |
|---|---|---|
| Alur | Aplikasi mengirim PDF. Pejabat menerima email, membaca, lalu menandatangani atau menolak. Tawqi memberi tahu aplikasi lewat _webhook_. | Aplikasi mengirim PDF dan langsung menerima PDF bertanda tangan dalam jawaban yang sama. |
| Waktu | Menit sampai hari, bergantung pejabat | Milidetik |
| Contoh | Surat penerimaan, SK, surat pengantar | Surat aktif kuliah dari anjungan cetak dokumen |

Pada pola A, dokumen dapat ditandatangani beberapa pejabat berurutan. Tawqi mengirim dokumen ke pejabat berikutnya setelah pejabat sebelumnya selesai.

## Peran

| Peran | Masuk dengan | Pekerjaan |
|---|---|---|
| Pejabat | Akun Google institusi dan kode _authenticator_ | Aktivasi, menandatangani, menolak dokumen |
| Admin Tawqi | Akun Google institusi | Jabatan, pemegang jabatan, aplikasi, jenis dokumen, pencabutan dokumen, _audit log_ |
| Aplikasi kampus | _API key_ | Mengirim dokumen, menerima _webhook_, mengunduh PDF bertanda tangan |
| Penerima dokumen | Tanpa akun | Memindai kode QR, mengunggah PDF |
| Pengelola server | Akses server dan token OpenBao, di luar Tawqi | Pemasangan, membuka OpenBao setelah server dinyalakan ulang, cadangan data |

Orang yang menjadi pejabat sekaligus admin bertindak dalam satu peran pada satu waktu dan berpindah peran secara eksplisit. Setiap perpindahan tercatat.

## Pengaman dan alasannya

| Pengaman | Risiko yang dicegah |
|---|---|
| SK pengangkatan wajib mencantumkan email institusi pejabat, dan file SK disimpan | Orang lain diaktifkan sebagai pejabat. SK menjadi bukti bahwa pemilik akun Google adalah orang yang diangkat. |
| Kode _authenticator_ untuk setiap tindakan tanda tangan, satu kode untuk satu tindakan, terkunci 15 menit setelah lima kode salah | Akun Google pejabat yang dibobol cukup untuk menandatangani. |
| Email laporan setiap aktivasi ke pejabat, IT, dan SDM | Aktivasi oleh orang lain tidak diketahui. |
| Email laporan setiap tanda tangan ke pejabat | Tanda tangan yang tidak dilakukan pejabat tidak diketahui. |
| Konfirmasi bahwa dokumen sudah dibaca sebelum menandatangani | Pejabat menandatangani tanpa membaca isi. |
| Jenis dokumen dibatasi per jabatan dan per aplikasi | Aplikasi atau pejabat menerbitkan dokumen di luar kewenangannya. |
| _Private key_ tidak pernah keluar dari OpenBao | _Private key_ tersalin dari server dan digunakan di luar Tawqi. |
| Alamat verifikasi di domain institusi | Situs palsu yang meniru halaman verifikasi. Penerima memeriksa domain alamatnya. |
| _Audit log_ yang tidak dapat diubah | Tidak ada bukti siapa melakukan apa, kapan, dan dari alamat IP mana. |

## Pencabutan

Ada dua pencabutan yang berbeda.

| | Pencabutan dokumen | Pencabutan sertifikat |
|---|---|---|
| Digunakan untuk | Satu dokumen salah terbit, dibatalkan, atau diganti | Pejabat berhenti sebelum masa jabatannya habis, nama berubah, atau _private key_ diduga disalahgunakan |
| Akibat | Dokumen tersebut tampil "dicabut" di halaman verifikasi. Dokumen lain tidak terpengaruh. | Sertifikat masuk CRL. Pejabat tidak dapat lagi menandatangani dengan sertifikat tersebut. Dokumen yang ditandatangani sebelum pencabutan tetap sah. |
| Oleh | Admin, atau aplikasi pengirim lewat API | Admin, saat mengakhiri pemegang jabatan |
