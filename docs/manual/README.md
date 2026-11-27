# Panduan Pengguna Tawqi (draf)

Draf panduan untuk institusi pengguna Tawqi. Halaman verifikasi publik, portal penanda tangan, dan halaman admin sudah tersedia, dan tangkapan layarnya diambil otomatis oleh _functional test_. Halaman admin belum memiliki antarmuka, sehingga panduan admin ditulis pada tingkat langkah kerja: apa yang dilakukan, oleh siapa, dan data apa yang dicatat.

Panduan ini sekaligus menjadi acuan antarmuka. Setiap langkah di sini harus dapat dijalankan di aplikasi, dan setiap catatan yang disebut harus tersimpan.

| Bagian | Pembaca |
|---|---|
| [01-admin.md](01-admin.md) | Admin Tawqi institusi: pendaftaran dan pencabutan penanda tangan, _key_ institusi untuk aplikasi |
| [02-penanda-tangan.md](02-penanda-tangan.md) | Pejabat penanda tangan: login dengan Google, aktivasi, menandatangani, menolak dokumen |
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

- `> **[Tangkapan layar]** …` menandai tempat gambar yang dipasang setelah halamannya tersedia.
- Gambar ditulis sebagai `![keterangan](screenshots/<bagian>/<nama>.png)`. File gambar dibuat oleh pemanggilan `manualScreenshot("<bagian>/<nama>")` di _functional test_. `UserManualCoverageTest` gagal jika gambar yang dirujuk tidak diambil oleh tes mana pun.
- Situs panduan dibuat dengan `./mvnw exec:java -Dexec.mainClass=id.artivisi.tawqi.manual.UserManualGenerator -Dexec.classpathScope=test` setelah _functional test_ berjalan, dan diterbitkan ke GitHub Pages oleh _workflow_ `publish-manual.yml`.
- `> **[Belum ada di aplikasi]** …` menandai langkah yang bergantung pada fitur yang belum dibuat. Daftar fitur: `PROGRESS.md`.
