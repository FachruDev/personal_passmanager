# Brankas

Password manager pribadi untuk Android 9 ke atas. Bekerja sepenuhnya offline.

- Login dipisah per akun, jadi isi `fch1@gmail.com` tidak bercampur dengan `fch2@gmail.com`.
- Data pribadi: KTP, KK, NPWP, SIM, paspor, BPJS, akta, rekening, kendaraan, kartu, dan catatan.
- Kode cadangan 2FA per login, dibaca dari file unduhan atau teks yang ditempel, dengan tanda mana yang sudah terpakai.
- File lampiran di data apa pun, misalnya file kode cadangan atau foto KTP. Batasnya 2 MB per file dan 10 MB seluruhnya; foto yang lebih besar diperkecil.
- Kunci pemulihan layanan lain, frasa dompet kripto, WiFi, kunci API, kunci SSH, dan lisensi software.
- Password acak, kode verifikasi 2FA, isi otomatis di aplikasi dan browser, pemeriksaan password lemah atau berulang.
- Impor dari Bitwarden, Chrome, dan Firefox.

## Kalau lupa master password

1. **Sidik jari** di HP yang sama membuka brankas dan langsung meminta master password baru.
2. **Kunci pemulihan** dibuat saat pertama kali dipakai dan dipecah tiga. Dua bagian mana saja membuka brankas. Satu bagian tidak membocorkan apa pun.
3. HP hilang: pasang aplikasi di HP baru, pilih *Pulihkan dari backup*, lalu pakai master password atau dua bagian kunci.

Tidak ada jalan masuk lain. Tanpa master password, sidik jari, dan dua bagian kunci, isinya tidak bisa dibuka oleh siapa pun, termasuk pembuat aplikasi.

## Keamanan

| Bagian | Cara kerja |
| --- | --- |
| Isi brankas | AES-256-GCM dengan kunci acak 256 bit |
| Master password | Argon2id, 64 MiB, 3 putaran, hanya untuk membungkus kunci di atas. Password baru harus bertahan sekitar 10^12 tebakan |
| Kunci pemulihan | 120 bit acak, dibagi dengan Shamir's secret sharing (2 dari 3). Kunci brankas disegel ke pasangan X25519 miliknya |
| Sidik jari | Kunci di Android Keystore, hangus kalau sidik jari baru didaftarkan |
| Jaringan | Tidak ada izin `INTERNET`, jadi Android memblokir semua koneksi |
| Isi otomatis | Alamat situs hanya dipercaya dari browser yang tanda tangannya cocok, dan dicocokkan per bingkai halaman |
| Layar | Tangkapan layar diblokir, clipboard dikosongkan setelah 30 detik |
| Aplikasi pembaca layar | Mulai Android 14, layanan aksesibilitas yang bukan alat bantu disabilitas tidak bisa membaca atau mengetuk layar Brankas |
| Keyboard | Diminta tidak mempelajari ketikan, dan password manager lain tidak bisa menyimpan master password |

Format file dijelaskan di [`VaultCrypto.kt`](core/src/main/kotlin/id/fch/brankas/core/VaultCrypto.kt). File dari versi 1.0 tetap bisa dibuka dan ditulis ulang ke format baru saat master password diketik. Backup juga bisa dibuka di komputer tanpa aplikasi ini lewat [`tools/buka_brankas.py`](tools/buka_brankas.py).

Backup dari versi 1.2 bisa dibuka di versi 1.1, tetapi kode cadangan dan lampirannya hilang begitu disimpan di sana. Pakai versi terbaru untuk memulihkan.

## Kalau diserang

| Serangan | Hasilnya |
| --- | --- |
| File brankas atau backup dicuri | Isinya acak tanpa master password atau dua bagian kunci. Penyerang hanya bisa menebak, dan RTX 4090 mencoba sekitar 1.703 tebakan per detik pada pengaturan ini |
| APK dibongkar atau kode dibaca | Tidak ada kunci di dalamnya. Kodenya memang terbuka |
| APK dimodifikasi lalu disebar | Android menolak memasangnya di atas versi asli. Pasang hanya dari sumber yang Anda percaya |
| HP hilang dalam keadaan terkunci | Isi brankas tetap terenkripsi |
| Aplikasi jahat memakai izin aksesibilitas | Ditolak mulai Android 14. Di Android 9 sampai 13 masih bisa membaca layar yang sedang terbuka |
| Keyboard jahat | Bisa merekam yang diketik, termasuk master password |
| HP di-root atau sistemnya dikuasai | **Tidak terlindungi** saat brankas terbuka. Tidak ada aplikasi yang bisa mencegahnya |

Kode cadangan yang disimpan bersama password berarti keduanya terbuka kalau brankas terbuka. Untuk akun terpenting, simpan kode cadangannya di tempat lain.

Aplikasi ini belum diaudit pihak luar.

## Membangun

Butuh JDK 17 atau lebih baru dan Android SDK (platform 37.2, build-tools 37.0.0).

```
./gradlew :core:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Untuk APK bertanda tangan, letakkan `brankas.jks` dan `keystore.properties` di folder `signing/`. Folder itu sengaja tidak masuk Git. Tanpa kunci yang sama, versi baru tidak bisa dipasang di atas versi lama.

- `core`: enkripsi, format file, generator, impor. Kotlin murni tanpa Android.
- `app`: tampilan Jetpack Compose, sidik jari, isi otomatis.

## Lisensi pihak ketiga

Plus Jakarta Sans dan Geist Mono (SIL OFL 1.1), ikon Phosphor (MIT), daftar kata EFF Large Wordlist (CC BY 3.0 US), Bouncy Castle (MIT), zxcvbn4j (MIT).
