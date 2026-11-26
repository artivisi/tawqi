# Panduan Pengguna Tawqi (draf)

Draf panduan untuk institusi pengguna Tawqi. Aplikasi belum memiliki antarmuka, sehingga panduan ini ditulis pada tingkat langkah kerja: apa yang dilakukan, oleh siapa, dan data apa yang dicatat. Nama tombol dan menu diisi setelah antarmuka tersedia.

Panduan ini sekaligus menjadi acuan antarmuka. Setiap langkah di sini harus dapat dijalankan di aplikasi, dan setiap catatan yang disebut harus tersimpan.

| Bagian | Pembaca |
|---|---|
| [01-admin.md](01-admin.md) | Admin Tawqi institusi: pendaftaran dan pencabutan penanda tangan, _key_ institusi untuk aplikasi |
| [02-penanda-tangan.md](02-penanda-tangan.md) | Pejabat penanda tangan: login pertama, menandatangani, menolak dokumen |
| [03-verifikasi.md](03-verifikasi.md) | Penerima dokumen di luar institusi: memeriksa keaslian dokumen |

## Jenis penanda tangan

- *Penanda tangan perorangan*: pejabat dengan jabatan tertentu, menandatangani sendiri melalui portal.
- *Penanda tangan institusi*: unit atau layanan, misalnya "Layanan Akademik Mandiri", dipakai aplikasi untuk menandatangani otomatis jenis dokumen yang ditetapkan SK.

Perbandingan lengkap: `docs/signer-types.md`.

## Alamat

Setiap institusi memiliki dua alamat (lihat `docs/deployment.md`):

| Alamat | Contoh | Dipakai untuk |
|---|---|---|
| `sign.<domain institusi>` | `sign.stmik.tazkia.ac.id` | Login, pendaftaran penanda tangan, penandatanganan, admin |
| `verify.<domain institusi>` | `verify.stmik.tazkia.ac.id` | Pemeriksaan keaslian dokumen oleh publik |

## Konvensi draf

- `> **[Tangkapan layar]** …` menandai tempat gambar yang dipasang setelah aplikasi selesai.
- `> **[Belum ada di aplikasi]** …` menandai langkah yang bergantung pada fitur yang belum dibuat. Daftar fitur: `PROGRESS.md`.
