# Panduan Admin

Admin Tawqi ditunjuk institusi, misalnya dari bagian kepegawaian atau unit TI. Admin mendaftarkan dan mencabut penanda tangan, tetapi tidak dapat menandatangani atas nama pejabat lain.

Semua langkah dijalankan di `sign.<domain institusi>`.

## 1. Mendaftarkan pejabat penanda tangan

Dasar pendaftaran adalah SK pengangkatan pejabat dan peraturan institusi tentang tanda tangan elektronik, yang menetapkan jabatan mana yang boleh menandatangani dokumen jenis apa.

> **[Belum ada di aplikasi]** Halaman admin. Sampai halaman admin tersedia, pendaftaran dijalankan pengelola server dengan berkas _provisioning_ (`deploy/ansible/README.md`, bagian _Provisioning_). Data dan urutan langkahnya sama.

### 1.1 Memeriksa identitas secara langsung

Pejabat datang langsung ke admin dengan membawa KTP asli dan salinan SK pengangkatan.

1. Cocokkan nama dan foto di KTP dengan pejabat yang hadir.
2. Cocokkan nama, jabatan, dan nomor SK dengan data pendaftaran.
3. Catat pemeriksaan: waktu, nama admin, dan dokumen yang diperiksa.

Pemeriksaan ini menjadi bukti identitas penanda tangan (UU ITE Pasal 11 huruf e), karena sertifikat Tawqi tidak diterbitkan oleh PSrE. Pejabat tidak dapat mengaktifkan tanda tangan sebelum pemeriksaan tercatat.

### 1.2 Mendaftarkan jabatan

Satu pendaftaran untuk satu jabatan. Pejabat dengan dua jabatan didaftarkan dua kali dengan email yang sama.

| Data | Sumber |
|---|---|
| Nama lengkap dan gelar | SK pengangkatan |
| Jabatan | SK pengangkatan |
| Nomor dan tanggal SK pengangkatan | SK pengangkatan |
| Masa jabatan (mulai dan berakhir) | SK pengangkatan |
| Email Google institusi | Data kepegawaian |
| Jenis dokumen yang boleh ditandatangani | Peraturan institusi tentang tanda tangan elektronik |
| Aplikasi yang boleh mengirim dokumen untuk jabatan ini | Keputusan pengelola layanan |
| Catatan pemeriksaan identitas | Bagian 1.1 |

Email harus berdomain institusi yang diizinkan instalasi (`tawqi.portal.allowed-email-domains`). Tawqi mengirim email undangan aktivasi ke alamat tersebut. Langkah berikutnya dijalankan pejabat sendiri (`02-penanda-tangan.md`, bagian 2).

Jabatan aktif setelah pejabat menyelesaikan aktivasi. Pada saat itu OpenBao membuat _key_ penandatanganan dan menerbitkan sertifikat atas nama pejabat, jabatan, dan institusi.

### 1.3 Ponsel pejabat hilang atau diganti

Periksa identitas pejabat seperti bagian 1.1, lalu hapus pendaftaran _authenticator_ pejabat tersebut (_provisioning_ `totp-resets`). Pejabat mendaftarkan ponsel baru di halaman aktivasi. Sertifikat jabatan tidak berubah.

## 2. Menghentikan penanda tangan

Jalankan saat masa jabatan berakhir, pejabat pindah jabatan, atau ada dugaan akun disalahgunakan.

1. Pilih akun dan isi alasan serta tanggal berlaku.
2. Tawqi mencabut sertifikat pejabat dan mencantumkannya di daftar sertifikat yang dicabut (CRL).
3. Dokumen yang ditandatangani sebelum tanggal pencabutan tetap sah dan halaman verifikasi menampilkannya sebagai "ditandatangani saat jabatan masih berlaku".

> **[Tangkapan layar]** Dialog pencabutan.

Pejabat pengganti didaftarkan dari awal (bagian 1). Pejabat yang pindah ke jabatan lain juga didaftarkan ulang, karena jabatan tercantum di sertifikat.

Dugaan penyalahgunaan: setelah mencabut, laporkan ke pimpinan beserta daftar dokumen yang ditandatangani sejak waktu dugaan, dari _audit log_.

## 3. _Key_ institusi untuk aplikasi

Aplikasi seperti anjungan layanan mandiri menandatangani dokumen tanpa pejabat yang menekan tombol tanda tangan. Aplikasi tersebut memakai _key_ institusi, misalnya "STMIK Tazkia — Layanan Akademik Mandiri", bukan _key_ pejabat.

> **[Belum ada di aplikasi]** Penandatanganan otomatis dengan _key_ institusi (`docs/legal-and-usage.md`, persyaratan produk 4).

### 3.1 Membuat _key_ institusi

Dasarnya SK pimpinan yang menetapkan jenis dokumen yang ditandatangani otomatis, format isinya, dan syarat penerbitannya.

1. Isi nama _key_ institusi, unit penanggung jawab, serta nomor dan tanggal SK.
2. Pilih _template_ dokumen yang diizinkan, sesuai SK. Permintaan dengan _template_ lain ditolak.
3. Tawqi membuat _key_ di OpenBao dan menerbitkan sertifikat atas nama unit dan institusi.

> **[Tangkapan layar]** Formulir _key_ institusi dan daftar _template_ yang diizinkan.

### 3.2 Memberi akses kepada aplikasi

1. Buat _API key_ untuk aplikasi, terikat pada satu _key_ institusi.
2. Serahkan _API key_ kepada pengelola aplikasi melalui saluran aman. Tawqi hanya menampilkan _API key_ satu kali.
3. Setiap dokumen yang ditandatangani aplikasi tercatat di _audit log_ beserta nama aplikasi dan identitas pemohon, misalnya NIM mahasiswa.

Cabut _API key_ bila aplikasi dihentikan atau _API key_ diduga bocor, lalu buat yang baru.

## 4. Mencabut dokumen

Dokumen yang diterbitkan ulang atau dibatalkan dicabut satu per satu tanpa mencabut sertifikat penanda tangan.

1. Cari dokumen dengan kode dokumen yang tercetak, misalnya `STMIK-2026-00123`.
2. Isi alasan pencabutan.
3. Halaman verifikasi menampilkan dokumen tersebut berstatus "dicabut" beserta tanggal dan alasannya.

> **[Belum ada di aplikasi]** Pencabutan dokumen (`docs/legal-and-usage.md`, persyaratan produk 3).

## 5. Memeriksa _audit log_

_Audit log_ mencatat setiap pendaftaran, aktivasi, tanda tangan, penolakan, dan pencabutan: siapa, kapan, dari alamat IP mana, dan _hash_ dokumen. Catatan tidak dapat diubah atau dihapus.

Ekspor _audit log_ untuk keperluan audit internal atau akreditasi dengan filter rentang tanggal dan penanda tangan.

> **[Tangkapan layar]** Halaman _audit log_ dan ekspor.
