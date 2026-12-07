# Glosarium

| Istilah | Arti |
|---|---|
| Aktivasi | Langkah yang dijalankan sekali untuk setiap pengangkatan: pejabat memeriksa data sertifikat, mendaftarkan aplikasi _authenticator_, dan menyetujui pernyataan. Setelah itu _private key_ dan sertifikat jabatannya dibuat. |
| _API key_ | Kunci rahasia aplikasi kampus untuk memanggil REST API Tawqi. Tawqi hanya menyimpan sidiknya, sehingga _API key_ yang hilang diganti dengan yang baru. |
| _Audit log_ | Catatan setiap tindakan di Tawqi: pelaku, waktu, alamat IP, dan rinciannya. Tidak dapat diubah atau dihapus. |
| _Authenticator_ | Aplikasi di ponsel, misalnya Google Authenticator, yang menghasilkan kode enam digit setiap 30 detik (TOTP). |
| _Batch_ | Sekumpulan dokumen yang ditandatangani pejabat dengan satu tindakan dan satu kode _authenticator_. |
| CA (_certificate authority_) | Pihak yang menerbitkan sertifikat. Setiap institusi memiliki CA sendiri di OpenBao. |
| CRL (_certificate revocation list_) | Daftar sertifikat yang dicabut sebelum habis masa berlakunya, diterbitkan di `verify.<domain institusi>/crl`. |
| Jabatan | Kedudukan yang menandatangani dokumen, misalnya Wakil Ketua I. Memiliki kode tetap yang digunakan aplikasi, misalnya `waket1`. |
| Jenis dokumen | Kelompok dokumen dengan kode tetap, misalnya `SURAT_AKTIF_KULIAH`. Membatasi dokumen yang boleh ditandatangani setiap jabatan dan dikirim setiap aplikasi. |
| Kode dokumen | Nomor dokumen yang tercetak, misalnya `STMIK-2026-00123`. Digunakan untuk keperluan administrasi, tidak membuka halaman verifikasi. |
| OpenBao | Perangkat lunak sumber terbuka yang menyimpan CA institusi dan _private key_ di server institusi. |
| PAdES | Format standar tanda tangan elektronik di dalam file PDF, dapat diperiksa dengan Adobe Acrobat Reader. |
| Pemegang jabatan | Satu orang yang diangkat ke satu jabatan dengan satu SK untuk satu masa jabatan. |
| Penanda tangan perorangan | Jabatan yang tanda tangannya dibuat sendiri oleh pejabat di portal. |
| _Private key_ | Bagian rahasia dari pasangan kunci, digunakan untuk menandatangani. Di Tawqi tidak pernah keluar dari OpenBao. |
| PSrE | Penyelenggara Sertifikasi Elektronik yang diakui kementerian, penerbit tanda tangan elektronik tersertifikasi. |
| _Public key_ | Bagian terbuka dari pasangan kunci, digunakan untuk memeriksa tanda tangan. Tercantum di sertifikat. |
| Sertifikat | Pernyataan CA bahwa sebuah _public key_ milik pejabat atau layanan tertentu, dengan masa berlaku. |
| Tanda tangan otomatis | Tanda tangan atas nama unit atau layanan, dibuat aplikasi tanpa pejabat, terbatas pada jenis dokumen dalam SK. Disebut juga penanda tangan institusi. |
| Token verifikasi | Bilangan acak di kode QR yang membuka halaman verifikasi satu dokumen. |
| _Webhook_ | Panggilan dari Tawqi ke alamat aplikasi saat status dokumen berubah, misalnya `SIGNED` atau `REJECTED`. |
