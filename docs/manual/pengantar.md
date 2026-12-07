# Mengapa Tawqi

Tawqi (توقيع, "tanda tangan") adalah layanan tanda tangan elektronik yang dipasang di server institusi sendiri. Pejabat menandatangani dokumen PDF dari aplikasi kampus, dan siapa pun yang menerima dokumen tersebut dapat memeriksa keasliannya di alamat resmi institusi.

## Masalah yang diselesaikan

Surat dari institusi, misalnya surat keterangan aktif kuliah, surat pengantar magang, atau surat penerimaan mahasiswa baru, sekarang ditandatangani dengan salah satu dari dua cara berikut.

| Cara | Kelemahan |
|---|---|
| Tanda tangan basah | Pejabat harus hadir. Surat menunggu sampai pejabat kembali ke kampus. Penerima di luar kampus tidak dapat memeriksa keaslian surat tanpa menghubungi institusi. |
| Gambar tanda tangan hasil pindai | Siapa pun yang memegang file gambar dapat menempelkannya ke dokumen apa pun. Isi dokumen dapat diubah setelah gambar ditempel, dan perubahan itu tidak meninggalkan jejak. Tidak ada catatan siapa yang menempelkan gambar dan kapan. |

Tawqi menandatangani PDF secara kriptografis dengan _private key_ milik jabatan pejabat, lalu menambahkan kode QR. Penerima memindai kode QR tersebut dan melihat data dokumen di `verify.<domain institusi>`. Perubahan satu karakter pun pada PDF setelah ditandatangani terdeteksi.

## Yang dijamin dan yang tidak

| Dijamin tanda tangan Tawqi | Cara |
|---|---|
| Dokumen diterbitkan institusi | Sertifikat penanda tangan diterbitkan CA institusi. Halaman verifikasi berada di domain institusi. |
| Isi tidak berubah sejak ditandatangani | Tanda tangan mencakup seluruh isi PDF. |
| Siapa yang menandatangani, dengan jabatan apa | Nama dan jabatan tercantum di sertifikat. Pemegang jabatan ditetapkan dari SK pengangkatan. |
| Kapan ditandatangani | Waktu tanda tangan tercatat di PDF dan di _audit log_. |
| Dokumen masih berlaku | Halaman verifikasi menampilkan status dicabut beserta tanggal dan alasannya. |

Yang tidak dijamin:

- Kebenaran isi dokumen. Isi tetap tanggung jawab unit penerbit dan pejabat yang menandatangani.
- Keaslian salinan kertas. Kode QR dapat disalin ke kertas lain, sehingga penerima tetap mencocokkan data di halaman verifikasi dengan dokumen yang dipegangnya (`03-verifikasi.md`).

## Dipasang sendiri atau layanan PSrE

Penyelenggara Sertifikasi Elektronik (PSrE) berinduk, misalnya BSrE atau PSrE komersial, menerbitkan tanda tangan elektronik tersertifikasi. Perbandingannya dengan Tawqi:

| | Tawqi | PSrE berinduk |
|---|---|---|
| Jenis tanda tangan | Tidak tersertifikasi (CA institusi) | Tersertifikasi (CA yang diakui kementerian) |
| Biaya | Server dan pengelolaannya, tanpa biaya per tanda tangan | Biaya per sertifikat atau per tanda tangan |
| Letak _private key_ dan dokumen | Server institusi | Penyelenggara |
| Integrasi dengan aplikasi kampus | REST API dan _webhook_, satu kontrak untuk semua aplikasi | Sesuai API penyelenggara |
| Penandatanganan otomatis oleh layanan, misalnya anjungan cetak dokumen | Ada, dibatasi jenis dokumen dalam SK | Bergantung penyelenggara |
| Cocok untuk | Surat akademik dan administrasi dalam jumlah besar | Dokumen yang mensyaratkan tanda tangan tersertifikasi |

Keduanya dapat digunakan bersama. Institusi menetapkan dalam peraturannya dokumen mana yang ditandatangani lewat Tawqi dan dokumen mana yang tetap lewat PSrE atau tanda tangan basah.

## Kedudukan hukum

UU ITE (UU 11/2008 beserta perubahannya) dan PP 71/2019 mengenal tanda tangan elektronik tersertifikasi dan tidak tersertifikasi. Tanda tangan Tawqi tergolong tidak tersertifikasi. Tanda tangan ini sah sepanjang memenuhi enam syarat Pasal 11 UU ITE. Kekuatan pembuktiannya lebih lemah dibandingkan tanda tangan tersertifikasi, sehingga institusi harus dapat menunjukkan cara tanda tangan dibuat. Tawqi menyimpan bukti tersebut.

| Syarat Pasal 11 ayat (1) | Pemenuhan di Tawqi |
|---|---|
| a. Data pembuatan tanda tangan hanya terkait dengan penanda tangan | Setiap pemegang jabatan memiliki _private key_ dan sertifikat sendiri. Tidak ada _private key_ bersama. |
| b. Data pembuatan tanda tangan hanya dikuasai penanda tangan pada saat penandatanganan | _Private key_ tidak pernah keluar dari OpenBao. Setiap tanda tangan memerlukan login akun Google institusi pejabat dan kode _authenticator_ dari ponselnya. |
| c. Perubahan tanda tangan setelah penandatanganan dapat diketahui | Tanda tangan yang diubah tidak lagi cocok dengan _public key_ di sertifikat penanda tangan, sehingga pemeriksaan tanda tangan gagal. |
| d. Perubahan dokumen setelah penandatanganan dapat diketahui | Tanda tangan mencakup seluruh isi PDF. Halaman verifikasi menyediakan PDF asli. |
| e. Ada cara untuk mengidentifikasi penanda tangan | Sertifikat atas nama pejabat dan jabatannya, diterbitkan berdasarkan SK pengangkatan yang mencantumkan email institusi pejabat. File SK disimpan beserta sidik SHA-256-nya. |
| f. Ada cara untuk menunjukkan persetujuan penanda tangan | Pernyataan persetujuan saat aktivasi dan tindakan tanda tangan per dokumen, tercatat di _audit log_. Untuk tanda tangan otomatis, persetujuan diberikan di muka oleh SK yang menetapkannya. |

Kajian ini disusun dari sisi teknis. Bagian hukum institusi perlu memeriksa rumusan peraturan dan SK sebelum Tawqi digunakan untuk dokumen resmi.

## Dokumen yang cocok

| Dokumen | Lewat Tawqi | Catatan |
|---|---|---|
| Memo internal, pengumuman | Ya | Pengirim dan penerima berada di institusi yang sama, atau yang dibutuhkan hanya bukti asal pengumuman. |
| Surat keterangan, surat tugas, undangan | Ya | |
| Surat pengantar magang dan penelitian | Ya, pada umumnya | Sebagian instansi pemerintah atau BUMN mensyaratkan tanda tangan basah atau tersertifikasi. Tangani per kasus. |
| Surat penerimaan mahasiswa baru | Ya | Biasanya diterbitkan dalam _batch_ per gelombang. |
| Dokumen akademik layanan mandiri: surat aktif kuliah, salinan transkrip | Ya | Ditandatangani otomatis atas nama unit, terbatas pada jenis dokumen dalam SK. |
| Dokumen untuk instansi yang mensyaratkan tanda tangan tersertifikasi | Tidak | Melalui PSrE atau tanda tangan basah. |
| Kontrak, MoU, perjanjian | Tidak | Melalui PSrE atau tanda tangan basah. |
| Dokumen yang akan dilegalisasi | Tidak | Mengikuti syarat lembaga yang melegalisasi. |

## Peraturan institusi

Sebelum Tawqi digunakan untuk dokumen resmi, pimpinan institusi menerbitkan peraturan tentang tanda tangan elektronik. Tanpa peraturan, tanda tangan tetap sah secara teknis, tetapi tidak ada kebijakan tertulis yang mendasarinya. Peraturan tersebut memuat:

1. Jenis dokumen yang boleh ditandatangani secara elektronik, dan jabatan yang menandatanganinya.
2. Jenis dokumen yang boleh ditandatangani otomatis atas nama unit, bila ada.
3. Cara penerbitan dan pencabutan sertifikat pejabat, termasuk saat pejabat berhenti.
4. Pernyataan bahwa halaman verifikasi di domain institusi adalah bukti resmi keaslian dokumen.
5. Dokumen yang tetap memerlukan tanda tangan tersertifikasi atau tanda tangan basah.
