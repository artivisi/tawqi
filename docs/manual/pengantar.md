# Mengapa Tawqi

Tanda tangan elektronik tidak sama dengan gambar tanda tangan yang dipindai atau difoto, lalu ditempel ke dokumen. Gambar tanda tangan dapat disalin ke dokumen apa pun, dan isi dokumen dapat diubah setelah gambar ditempel tanpa meninggalkan jejak.

Tanda tangan elektronik dibuat dari isi dokumen menggunakan kunci rahasia (_private key_) yang hanya dikuasai penanda tangan. Dengan cara ini, tanda tangan elektronik memiliki sifat yang sama dengan tanda tangan basah:

- Menunjukkan siapa yang menandatangani, karena hanya pemilik kunci rahasia yang dapat membuat tanda tangan.
- Hanya berlaku untuk dokumen yang ditandatangani dan tidak dapat dipindahkan ke dokumen lain.
- Setiap perubahan isi dokumen setelah ditandatangani, sekecil apa pun, langsung diketahui.

![Cara kerja tanda tangan elektronik](diagram/cara-kerja-tanda-tangan.svg)

Selain itu, keaslian tanda tangan elektronik dapat diperiksa siapa saja dengan perangkat lunak, tanpa membandingkan bentuk tanda tangan seperti pada tanda tangan basah. Pemeriksaan ini memerlukan sertifikat, yaitu keterangan dari pihak tepercaya bahwa kunci tanda tangan memang milik orang tertentu.

Pihak yang menerbitkan sertifikat disebut CA (_certificate authority_). Peran CA mirip Dukcapil yang menerbitkan KTP: orang memercayai KTP karena mengetahui bahwa KTP diterbitkan Dukcapil. CA juga harus dapat dipercaya, sehingga sertifikat CA diterbitkan oleh CA yang lebih tinggi. Rantai penerbitan ini berujung pada Root CA, yaitu CA tertinggi yang dipercaya langsung tanpa diterbitkan pihak lain. Perangkat lunak pemeriksa menelusuri rantai sertifikat dari penanda tangan hingga Root CA.

Di Indonesia, sertifikat tanda tangan elektronik diterbitkan oleh Penyelenggara Sertifikasi Elektronik (PSrE), misalnya BSrE milik BSSN, Peruri, Privy, atau VIDA. PSrE diakui Kementerian Komunikasi dan Digital, dan sertifikat CA setiap PSrE diterbitkan oleh PSrE Induk, yaitu Root CA Indonesia yang dikelola kementerian. Kunci rahasia penanda tangan disimpan di server PSrE, dan dokumen ditandatangani di server PSrE atas permintaan penanda tangan. Tanda tangan yang dibuat melalui PSrE disebut tanda tangan elektronik tersertifikasi. Institusi pengguna layanan PSrE membayar per sertifikat atau per tanda tangan, dan menghubungkan aplikasi kampus ke API milik PSrE.

Kepercayaan pada tanda tangan PSrE berasal dari pemeriksaan bertingkat:

1. Kementerian, sebagai pengelola PSrE Induk, memeriksa PSrE sebagai badan hukum, termasuk perizinan, prosedur kerja, dan keamanan sistem PSrE. Setelah PSrE lolos pemeriksaan, kementerian menerbitkan sertifikat CA bagi PSrE. Sertifikat CA ini menjadi jaminan kementerian atas PSrE kepada setiap pemeriksa tanda tangan.
2. Saat pendaftaran, PSrE memeriksa setiap penanda tangan secara perorangan. Data e-KTP dicocokkan dengan data kependudukan, dan foto wajah (_selfie_) diperiksa dengan _liveness detection_ untuk memastikan pendaftar adalah pemilik KTP dan hadir langsung, bukan foto dari foto.
3. Setiap kali menandatangani, penanda tangan membuktikan kembali bahwa dirinya yang menandatangani, misalnya dengan kode OTP atau foto wajah.

Pemeriksaan pada setiap penandatanganan memang merepotkan, dan kerepotan ini disengaja. Banyak pejabat yang sibuk atau enggan repot menyerahkan kata sandi akun kepada staf, sehingga staf yang menandatangani atas nama pejabat. Tanda tangan seperti ini tidak lagi membuktikan bahwa pejabat sendiri yang menyetujui dokumen. Dengan pemeriksaan pada setiap penandatanganan, kata sandi saja tidak cukup untuk menandatangani.

Institusi juga dapat menerbitkan sendiri sertifikat bagi pejabat, menggunakan perangkat lunak yang diinstal dan dikelola di server milik institusi, baik server di kampus (_on-premise_) maupun VPS di penyedia _cloud_. Tawqi (توقيع, "tanda tangan") dibuat untuk keperluan ini. Dengan Tawqi, institusi memiliki Root CA dan CA sendiri untuk menerbitkan sertifikat pejabat, dan identitas pejabat dibuktikan dengan SK pengangkatan dari institusi. Tawqi juga memeriksa pejabat pada setiap penandatanganan: pejabat harus masuk dengan akun Google institusi dan memasukkan kode dari aplikasi _authenticator_ di ponsel pejabat. Pejabat menandatangani dokumen PDF yang dikirim aplikasi kampus, dan penerima dokumen dapat memeriksa keaslian dokumen di alamat resmi institusi.

![Rantai sertifikat PSrE dan Tawqi](diagram/rantai-kepercayaan.svg)

Perbedaan kedua rantai sertifikat mirip perbedaan KTP dan kartu pegawai. KTP diterbitkan negara dan diterima di mana saja. Kartu pegawai diterbitkan kampus dan sah sebagai tanda pengenal pegawai, tetapi penerima yang ragu perlu memastikan keabsahan kartu ke kampus penerbit. Tanda tangan Tawqi juga demikian: penerima memeriksa tanda tangan di halaman verifikasi milik institusi.

Karena sertifikat CA institusi tidak diterbitkan oleh PSrE Induk, tanda tangan Tawqi termasuk tanda tangan elektronik tidak tersertifikasi. Tanda tangan Tawqi tetap sah menurut UU ITE selama memenuhi syarat Pasal 11, tetapi pembuktian bergantung pada catatan yang disimpan institusi (bagian Kedudukan hukum). Di sisi lain, institusi tidak membayar per tanda tangan, kunci rahasia dan dokumen tetap berada di server institusi, dan penandatanganan dapat dihubungkan langsung dengan aplikasi kampus.

## Masalah yang diselesaikan

Saat ini surat dari institusi, misalnya surat keterangan aktif kuliah, surat pengantar magang, atau surat penerimaan mahasiswa baru, ditandatangani dengan salah satu dari dua cara berikut.

| Cara | Kelemahan |
|---|---|
| Tanda tangan basah | Pejabat harus hadir, sehingga surat menunggu sampai pejabat kembali ke kampus. Penerima di luar kampus tidak dapat memeriksa keaslian surat tanpa menghubungi institusi. |
| Gambar tanda tangan hasil pindai | Siapa pun yang memegang file gambar dapat menempelkan gambar ke dokumen apa pun. Isi dokumen dapat diubah setelah gambar ditempel tanpa meninggalkan jejak. Tidak ada catatan tentang siapa yang menempelkan gambar dan kapan. |

Tawqi menandatangani PDF dengan kunci rahasia yang dibuat khusus untuk setiap pemegang jabatan, lalu menambahkan kode QR. Penerima memindai kode QR dan melihat data dokumen di `verify.<domain institusi>`. Perubahan pada PDF setelah ditandatangani, walaupun hanya satu karakter, akan terdeteksi.

## Mengapa PDF

Tawqi hanya menandatangani dokumen PDF, karena tiga alasan:

- Tampilan PDF tetap. Dokumen yang dibaca pejabat sebelum menandatangani tampil sama di perangkat penerima dan saat dicetak.
- PDF memiliki standar tanda tangan elektronik, yaitu PAdES. Tanda tangan tersimpan di dalam file PDF dan dapat diperiksa siapa saja dengan Adobe Acrobat Reader, tanpa akun dan tanpa aplikasi khusus.
- Satu file melayani dokumen digital dan dokumen cetak. Tanda tangan di dalam file berlaku untuk PDF yang diteruskan lewat email, dan kode QR di halaman berlaku untuk dokumen yang dicetak.

Dokumen Word juga dapat ditandatangani secara elektronik, tetapi tampilan dokumen Word berubah sesuai perangkat dan versi aplikasi, dan pemeriksaan tanda tangan memerlukan Microsoft Word. Karena itu, aplikasi kampus mengubah surat menjadi PDF sebelum mengirim surat ke Tawqi.

| Dokumen | Cara |
|---|---|
| Surat yang disusun di Word atau dibuat aplikasi kampus | Diubah menjadi PDF oleh aplikasi, lalu dikirim ke Tawqi |
| Lembar kerja Excel, misalnya daftar nilai | Dicetak menjadi PDF, lalu dikirim ke Tawqi |
| Dokumen kertas yang sudah ditandatangani basah | Tidak menjadi dokumen elektronik dengan dipindai. Dokumen diterbitkan ulang dari aplikasi dan ditandatangani melalui Tawqi |

## Tawqi dan layanan PSrE

Tabel berikut membandingkan Tawqi dengan layanan PSrE.

| | Layanan PSrE | Tawqi |
|---|---|---|
| Tempat instalasi | Server PSrE | Server yang dikelola institusi, _on-premise_ atau VPS |
| Jenis tanda tangan | Tersertifikasi (CA yang sertifikatnya diterbitkan PSrE Induk) | Tidak tersertifikasi (CA institusi) |
| Pemeriksaan identitas saat pendaftaran | PSrE memeriksa e-KTP dan foto wajah dengan _liveness detection_ | Admin institusi memeriksa SK pengangkatan |
| Pemeriksaan setiap kali menandatangani | Kode OTP atau foto wajah, sesuai PSrE | Login akun Google institusi dan kode _authenticator_ dari ponsel pejabat |
| Biaya | Per sertifikat atau per tanda tangan | Server dan pengelolaan server, tanpa biaya per tanda tangan |
| Tempat penyimpanan kunci rahasia dan dokumen | Server PSrE | Server yang dikelola institusi |
| Integrasi dengan aplikasi kampus | Mengikuti API masing-masing PSrE | REST API dan _webhook_ yang sama untuk semua aplikasi |
| Penandatanganan otomatis oleh layanan, misalnya Anjungan Cetak Mandiri | Bergantung pada PSrE | Tersedia, terbatas pada jenis dokumen dalam SK |
| Cocok untuk | Dokumen yang mensyaratkan tanda tangan tersertifikasi | Surat akademik dan administrasi dalam jumlah besar |

Bila Tawqi diinstal di VPS, kunci rahasia memang berada di server penyedia _cloud_, tetapi tersimpan terenkripsi di penyimpanan kunci tanda tangan, yaitu perangkat lunak terpisah yang diinstal bersama Tawqi khusus untuk menyimpan kunci rahasia dan CA institusi. Kunci pembuka penyimpanan dipegang pengelola server institusi. Setiap kali server di-_restart_, penyimpanan kunci terkunci sampai pengelola server melakukan _unseal_ (`docs/deployment.md`).

Institusi dapat menggunakan Tawqi dan layanan PSrE sekaligus. Peraturan institusi menetapkan dokumen yang ditandatangani melalui Tawqi, melalui PSrE, atau dengan tanda tangan basah.

### Tawqi tidak menggunakan foto wajah dan _liveness detection_

PSrE dapat memeriksa foto wajah karena memiliki pembanding, yaitu data kependudukan. Tawqi tidak menggunakan cara yang sama, karena keadaan di institusi berbeda:

| | Layanan PSrE | Tawqi |
|---|---|---|
| Pembanding foto wajah | Data kependudukan, yang dapat diakses PSrE sebagai penyelenggara yang diakui | Tidak ada. Institusi harus merekam foto pembanding sendiri saat aktivasi, sehingga foto pembanding hanya dapat dipercaya sejauh pemeriksaan saat aktivasi |
| Pencocokan wajah dan _liveness detection_ | Layanan khusus yang dikembangkan atau dibeli PSrE | Harus diinstal dan dirawat di server institusi. _Liveness detection_ sederhana, misalnya meminta pejabat berkedip atau menoleh, dapat dikelabui dengan video pejabat yang diputar di ponsel lain |
| Data biometrik | Dikelola PSrE sebagai bagian dari layanan | Institusi menjadi pengelola data biometrik pejabat. UU PDP menggolongkan data biometrik sebagai data pribadi yang bersifat spesifik, dengan kewajiban perlindungan yang lebih berat |
| Beban pejabat | Sepadan untuk dokumen yang mensyaratkan tanda tangan tersertifikasi | Pejabat menandatangani surat dalam jumlah besar, misalnya surat penerimaan mahasiswa baru untuk satu gelombang. Foto wajah pada setiap tanda tangan justru mendorong pejabat menyerahkan pekerjaan kepada staf |

Tawqi memeriksa pejabat pada setiap penandatanganan dengan login akun Google institusi dan kode _authenticator_ dari ponsel pejabat. Pejabat yang sengaja menyerahkan akun dan ponsel kepada staf tidak dapat dicegah sepenuhnya dengan cara teknis, termasuk dengan foto wajah: pejabat cukup hadir di samping staf saat foto diambil. Karena itu, larangan menyerahkan akses akun dimuat dalam peraturan institusi (bagian Peraturan institusi). Setiap tanda tangan juga dilaporkan lewat email ke pejabat, sehingga pejabat mengetahui setiap tanda tangan yang dibuat atas nama pejabat dan bertanggung jawab atas tanda tangan tersebut.

## Jaminan tanda tangan Tawqi

| Yang dijamin | Dasar jaminan |
|---|---|
| Dokumen diterbitkan institusi | Sertifikat penanda tangan diterbitkan CA institusi, dan halaman verifikasi berada di domain institusi. |
| Isi tidak berubah sejak ditandatangani | Tanda tangan mencakup seluruh isi PDF. |
| Siapa yang menandatangani dan dengan jabatan apa | Nama dan jabatan tercantum di sertifikat. Pemegang jabatan ditetapkan berdasarkan SK pengangkatan. |
| Kapan dokumen ditandatangani | Waktu tanda tangan tercatat di PDF dan di _audit log_. |
| Dokumen masih berlaku | Halaman verifikasi menampilkan status dicabut beserta tanggal dan alasan pencabutan dokumen. |

Tanda tangan Tawqi tidak menjamin:

- Kebenaran isi dokumen. Isi dokumen tetap menjadi tanggung jawab unit penerbit dan pejabat yang menandatangani.
- Keaslian salinan tercetak. Kode QR dapat disalin ke dokumen lain, sehingga penerima perlu mencocokkan data di halaman verifikasi dengan dokumen yang diterima (`03-verifikasi.md`).

## Kedudukan hukum

UU ITE (UU 11/2008 beserta perubahan) dan PP 71/2019 membedakan tanda tangan elektronik tersertifikasi dan tidak tersertifikasi. Tanda tangan Tawqi termasuk yang tidak tersertifikasi, dan tetap sah selama memenuhi enam syarat dalam Pasal 11 UU ITE. Kekuatan pembuktian tanda tangan tidak tersertifikasi lebih lemah, sehingga institusi harus dapat menunjukkan bagaimana setiap tanda tangan dibuat. Tabel berikut merinci bukti yang disimpan Tawqi untuk setiap syarat.

| Syarat Pasal 11 ayat (1) | Pemenuhan di Tawqi |
|---|---|
| a. Data pembuatan tanda tangan hanya terkait dengan penanda tangan | Setiap pemegang jabatan memiliki _private key_ dan sertifikat sendiri. Tidak ada _private key_ yang digunakan bersama. |
| b. Data pembuatan tanda tangan hanya dikuasai penanda tangan pada saat penandatanganan | _Private key_ tidak pernah keluar dari penyimpanan kunci tanda tangan. Setiap tanda tangan memerlukan login dengan akun Google institusi pejabat dan kode _authenticator_ dari ponsel pejabat. |
| c. Perubahan tanda tangan setelah penandatanganan dapat diketahui | Tanda tangan yang diubah tidak lagi cocok dengan _public key_ di sertifikat penanda tangan, sehingga pemeriksaan tanda tangan gagal. |
| d. Perubahan dokumen setelah penandatanganan dapat diketahui | Tanda tangan mencakup seluruh isi PDF, dan halaman verifikasi menyediakan PDF asli. |
| e. Ada cara untuk mengidentifikasi penanda tangan | Sertifikat diterbitkan atas nama dan jabatan pejabat, berdasarkan SK pengangkatan yang mencantumkan email institusi pejabat. File SK disimpan bersama sidik SHA-256. |
| f. Ada cara untuk menunjukkan persetujuan penanda tangan | Pejabat menyetujui pernyataan saat aktivasi, lalu menandatangani setiap dokumen sendiri. Persetujuan dan setiap tanda tangan tercatat di _audit log_. Persetujuan untuk tanda tangan otomatis diberikan lebih dahulu dalam SK penetapan tanda tangan otomatis. |

Kajian ini disusun dari sisi teknis. Bagian hukum institusi perlu memeriksa rumusan peraturan dan SK sebelum Tawqi digunakan untuk dokumen resmi.

## Dokumen yang cocok

| Dokumen | Melalui Tawqi | Catatan |
|---|---|---|
| Memo internal, pengumuman | Ya | Pengirim dan penerima berada di institusi yang sama, atau penerima hanya memerlukan bukti asal pengumuman. |
| Surat keterangan, surat tugas, undangan | Ya | |
| Surat pengantar magang dan penelitian | Ya, pada umumnya | Sebagian instansi pemerintah atau BUMN mensyaratkan tanda tangan basah atau tersertifikasi. Diputuskan kasus per kasus. |
| Surat penerimaan mahasiswa baru | Ya | Biasanya diterbitkan sekaligus dalam _batch_ untuk setiap gelombang. |
| Dokumen akademik layanan mandiri: surat aktif kuliah, salinan transkrip | Ya | Ditandatangani otomatis atas nama unit, terbatas pada jenis dokumen dalam SK. |
| Dokumen untuk instansi yang mensyaratkan tanda tangan tersertifikasi | Tidak | Melalui PSrE atau dengan tanda tangan basah. |
| Kontrak, MoU, perjanjian | Tidak | Melalui PSrE atau dengan tanda tangan basah. |
| Dokumen yang akan dilegalisasi | Tidak | Mengikuti syarat lembaga yang melegalisasi. |

## Peraturan institusi

Sebelum Tawqi digunakan untuk dokumen resmi, pimpinan institusi menerbitkan peraturan tentang tanda tangan elektronik. Tanpa peraturan, tanda tangan elektronik tetap sah secara teknis, tetapi penggunaan Tawqi tidak didasari kebijakan tertulis. Peraturan memuat:

1. Jenis dokumen yang boleh ditandatangani secara elektronik, beserta jabatan penanda tangan.
2. Jenis dokumen yang boleh ditandatangani otomatis atas nama unit, bila ada.
3. Cara penerbitan dan pencabutan sertifikat elektronik pejabat, termasuk saat pejabat berhenti.
4. Larangan menyerahkan akses akun dan ponsel _authenticator_ kepada orang lain, dan tanggung jawab pejabat atas setiap tanda tangan yang dibuat dengan akun pejabat.
5. Pernyataan bahwa halaman verifikasi di domain institusi merupakan bukti resmi keaslian dokumen.
6. Dokumen yang tetap memerlukan tanda tangan tersertifikasi atau tanda tangan basah.
