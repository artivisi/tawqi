# Panduan Pengguna Tawqi

Tawqi adalah layanan tanda tangan elektronik yang dipasang di server institusi. Pejabat menandatangani dokumen PDF yang dikirim aplikasi kampus, aplikasi seperti anjungan cetak dokumen menandatangani otomatis atas nama unit, dan penerima dokumen memeriksa keasliannya lewat kode QR.

| Bab | Isi | Pembaca |
|---|---|---|
| [Mengapa Tawqi](pengantar.md) | Masalah yang diselesaikan, perbandingan dengan PSrE, kedudukan hukum, dokumen yang cocok, peraturan institusi | Pimpinan, bagian hukum, semua pembaca |
| [Konsep Dasar](konsep.md) | _Private key_ dan sertifikat, kode QR, jabatan dan pemegangnya, jenis penanda tangan, pengaman | Semua pembaca |
| [Studi Kasus: STMIK Tazkia](studi-kasus.md) | Aplikasi SDM, SPMB, dan anjungan cetak dokumen terhubung ke Tawqi; keputusan arsitektur | Pimpinan, unit TI, pengembang aplikasi, mahasiswa |
| [Panduan Admin](01-admin.md) | Jabatan dan pemegangnya, aplikasi, tanda tangan otomatis, pencabutan dokumen, _audit log_ | Admin Tawqi |
| [Panduan Penanda Tangan](02-penanda-tangan.md) | Login, aktivasi, menandatangani dan menolak dokumen | Pejabat |
| [Panduan Verifikasi](03-verifikasi.md) | Memeriksa keaslian dokumen kertas dan PDF | Penerima dokumen di luar institusi |
| [Glosarium](glosarium.md) | Daftar istilah | Semua pembaca |

Pengembang aplikasi yang menghubungkan aplikasinya ke Tawqi membaca `docs/developer-guide/README.md`. Pengelola server membaca `docs/deployment.md`.

## Alamat

Setiap institusi memiliki satu instalasi dengan dua alamat:

| Alamat | Contoh | Digunakan untuk |
|---|---|---|
| `sign.<domain institusi>` | `sign.stmik.tazkia.ac.id` | Login pejabat dan admin, penandatanganan, REST API untuk aplikasi |
| `verify.<domain institusi>` | `verify.stmik.tazkia.ac.id` | Pemeriksaan keaslian dokumen oleh publik |

## Tentang panduan ini

Tangkapan layar diambil otomatis oleh _functional test_ dari aplikasi yang sedang diuji, dengan warna dan logo contoh. Tampilan di institusi mengikuti warna dan logo institusi tersebut. Situs panduan diterbitkan ulang setiap kali panduan atau tampilan aplikasi berubah.
