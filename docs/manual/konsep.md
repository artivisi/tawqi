# Konsep Dasar

Bab ini menjelaskan istilah dan cara kerja yang dirujuk bab-bab panduan berikutnya. Daftar istilah singkat ada di [Glosarium](glosarium.md).

## _Private key_ dan sertifikat

Tanda tangan elektronik dibuat dengan sepasang kunci. _Private key_ digunakan untuk menandatangani dan harus dirahasiakan. _Public key_ digunakan untuk memeriksa tanda tangan dan boleh diketahui siapa saja. Tanda tangan yang dibuat dengan _private key_ hanya cocok dengan _public key_ pasangannya. Jika isi dokumen berubah satu karakter saja, tanda tangan tidak lagi cocok.

_Public key_ saja belum menyebut pemiliknya. Sertifikat mengikat _public key_ dengan identitas: sertifikat menyatakan bahwa _public key_ ini milik pejabat bernama X, dengan jabatan Y, di institusi Z, dan berlaku sampai tanggal T. Pernyataan itu ditandatangani _certificate authority_ (CA), yaitu pihak yang dipercaya untuk menerbitkan sertifikat.

Tawqi tidak menyimpan _private key_ sendiri. _Private key_ disimpan di OpenBao, perangkat lunak _open source_ yang dirancang khusus untuk menyimpan kunci rahasia dan diinstal bersama Tawqi di server institusi. Di halaman admin, OpenBao disebut penyimpanan kunci tanda tangan. _Private key_ dibuat di dalam OpenBao (mesin Transit) dan tidak pernah keluar dari OpenBao. Saat pejabat menandatangani, Tawqi mengirim sidik (_hash_) dokumen ke OpenBao, lalu OpenBao mengembalikan tanda tangan. Pengelola server dan admin Tawqi tidak dapat membaca _private key_ siapa pun.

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

Aplikasi tidak pernah menandatangani dengan _private key_ pejabat, walaupun pejabat mengizinkan. Bila sebuah jenis dokumen harus terbit langsung dari aplikasi tanpa dibaca pejabat satu per satu, pimpinan lebih dahulu menetapkan tanda tangan otomatis untuk jenis dokumen tersebut melalui SK. Aplikasi lalu menandatangani dokumen atas nama unit, bukan atas nama pejabat. Tanda tangan dengan _private key_ pejabat berarti pejabat menyetujui isi dokumen, sehingga dokumen yang tidak pernah dibaca pejabat tidak boleh ditandatangani dengan _private key_ pejabat.

## Dua pola penandatanganan

| | Pola A: pejabat menandatangani | Pola B: tanda tangan otomatis |
|---|---|---|
| Alur | Aplikasi mengirim PDF. Pejabat menerima email, membaca, lalu menandatangani atau menolak. Tawqi memberi tahu aplikasi lewat _webhook_. | Aplikasi mengirim _request_ berupa PDF yang ingin ditandatangani dan langsung menerima _response_ berupa PDF yang sudah ditandatangani. |
| Waktu | Menit sampai hari, bergantung pejabat | Milidetik |
| Contoh | Surat penerimaan, SK, surat pengantar | Surat aktif kuliah dari Anjungan Cetak Mandiri |

Pada pola A, dokumen dapat ditandatangani beberapa pejabat. Aplikasi pengirim memilih salah satu alur: berurutan, yaitu Tawqi mengirim dokumen ke pejabat berikutnya setelah pejabat sebelumnya selesai, atau tanpa urutan, yaitu semua pejabat menerima dokumen sejak dikirim dan menandatangani kapan saja. Pada kedua alur, dokumen selesai setelah semua pejabat menandatangani, dan satu penolakan mengakhiri dokumen.

## Peran

| Peran | Masuk dengan | Pekerjaan |
|---|---|---|
| Pejabat | Akun Google institusi; kode _authenticator_ untuk setiap tanda tangan | Mengaktifkan tanda tangan untuk setiap jabatan yang dipegang, membaca dokumen, lalu menandatangani atau menolak dokumen |
| Admin Tawqi | Akun Google institusi | Membuat jabatan, menetapkan dan mengakhiri pemegang jabatan berdasarkan SK, membuat tanda tangan otomatis, mendaftarkan aplikasi, mengelola jenis dokumen, mencabut dokumen, memeriksa _audit log_ |
| Aplikasi kampus | _API key_ | Mengirim dokumen, menerima _webhook_, mengunduh PDF yang sudah ditandatangani |
| Penerima dokumen | Tanpa akun | Memeriksa keaslian dokumen dengan memindai kode QR atau mengunggah PDF |
| Pengelola server | Akses server dan token OpenBao, di luar Tawqi | Menginstal Tawqi, melakukan _unseal_ OpenBao setelah server di-_restart_, melakukan _backup_ data |

Orang yang menjadi pejabat sekaligus admin bertindak dalam satu peran pada satu waktu dan berpindah peran secara eksplisit. Setiap perpindahan tercatat.

## Risiko dan mitigasi

| Risiko | Mitigasi |
|---|---|
| Akun Google yang didaftarkan admin bukan milik orang yang diangkat | SK pengangkatan wajib mencantumkan email institusi pejabat, dan file SK disimpan. SK menjadi bukti bahwa pemilik akun Google adalah orang yang diangkat. |
| Akun Google pejabat dibobol, lalu digunakan untuk menandatangani | Setiap tanda tangan memerlukan kode _authenticator_ dari ponsel pejabat. Satu kode hanya berlaku untuk satu tindakan, dan tanda tangan terkunci 15 menit setelah lima kode salah. |
| Orang yang tidak berhak menggunakan akun Google pejabat untuk aktivasi atau untuk mendaftarkan _authenticator_ baru | Setiap aktivasi dan pendaftaran _authenticator_ dilaporkan lewat email ke pejabat, IT, dan SDM. |
| Orang yang tidak berhak menandatangani atas nama pejabat tanpa sepengetahuan pejabat | Setiap tanda tangan dilaporkan lewat email ke pejabat. |
| Pejabat menandatangani tanpa membaca isi dokumen | Tanda tangan ditolak bila pejabat tidak mencentang pernyataan bahwa dokumen sudah dibaca dan disetujui. Centang ini tidak membuktikan bahwa pejabat membaca dokumen, tetapi pejabat bertanggung jawab atas pernyataan yang dicentang. Teks pernyataan dicatat di _audit log_ setiap tanda tangan, bersama _hash_ PDF yang ditampilkan kepada pejabat. |
| Aplikasi atau pejabat menerbitkan dokumen di luar kewenangan | Jenis dokumen dibatasi per jabatan dan per aplikasi. |
| _Private key_ tersalin dari server dan digunakan di luar Tawqi | _Private key_ dibuat dan digunakan di dalam OpenBao, dan tidak pernah keluar dari OpenBao. |
| Situs palsu meniru halaman verifikasi | Halaman verifikasi hanya berada di domain institusi, sehingga penerima dapat memeriksa domain alamat halaman. |
| Saat terjadi sengketa atau audit, institusi tidak dapat menunjukkan siapa yang menandatangani, mengubah data, atau mencabut dokumen, dan kapan | _Audit log_ mencatat pelaku, waktu, dan alamat IP setiap tindakan, dan catatan tidak dapat diubah atau dihapus. |

## Pencabutan dokumen dan pencabutan sertifikat elektronik

Dokumen atau sertifikat elektronik yang dicabut tidak berlaku sejak tanggal pencabutan. Tanda tangan yang dibuat sebelum tanggal pencabutan tetap sah.

| | Pencabutan dokumen | Pencabutan sertifikat elektronik |
|---|---|---|
| Digunakan untuk | Satu dokumen salah terbit, dibatalkan, atau diganti | Pejabat berhenti sebelum masa jabatannya habis, nama berubah, atau _private key_ diduga disalahgunakan |
| Akibat | Dokumen tersebut tampil "dicabut" di halaman verifikasi. Dokumen lain tidak terpengaruh. | Sertifikat masuk CRL. Pejabat tidak dapat lagi menandatangani dengan sertifikat tersebut. Dokumen yang ditandatangani sebelum pencabutan sertifikat tetap sah. |
| Oleh | Admin, atau aplikasi pengirim lewat API | Admin, saat mengakhiri pemegang jabatan |
