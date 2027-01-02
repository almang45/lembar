# lembar

[![CI](https://github.com/almang45/lembar/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/almang45/lembar/actions/workflows/ci.yml)

Lembar adalah aplikasi pembaca Android untuk novel (EPUB) dan komik (CBZ/CBR/CB7) dari file lokal dan server Kavita pribadi, dengan sinkronisasi progress baca lewat Kavita.

**Status:** F0, kerangka build. Acuan kerja ada di [PLAN.md](PLAN.md); [reader_app_plan.md](reader_app_plan.md) adalah plan lama yang disimpan sebagai riwayat.

## Build

Prasyarat:

- JDK 17+ untuk menjalankan Gradle. Toolchain kompilasi JDK 21 diunduh otomatis kalau belum ada.
- Android SDK dengan `ANDROID_HOME` di-set (atau `sdk.dir` di `local.properties`, yang tidak di-commit). Platform `android-37.1` dan build-tools diunduh otomatis oleh AGP kalau lisensi SDK sudah diterima.

```sh
./gradlew assembleDebug              # APK debug
./gradlew ktlintCheck detekt lintRelease testDebugUnitTest   # gate yang sama dengan CI
./gradlew assembleRelease            # APK release (R8 aktif), signed kalau signing tersedia
```

Build debug memakai `applicationId` `org.coepoe.app.lembar.debug`, jadi bisa terpasang berdampingan dengan release.

## Install di HP

APK release dipasang lewat `adb`, bukan dibuka langsung di HP: developer verification Android sudah berlaku di Indonesia dan `adb install` dikecualikan ([PLAN.md](PLAN.md) K1, D1).

1. **Siapkan HP.** Aktifkan Developer options dan USB debugging, sambungkan kabel USB, lalu setujui dialog RSA di HP ("Always allow from this computer").

   ```sh
   adb devices   # harus berstatus "device"
   ```

   Status `unauthorized` berarti dialog belum disetujui: cabut-colok kabel, atau pilih "Revoke USB debugging authorizations" di Developer options lalu sambungkan ulang.

2. **Ambil APK** dari run CI `master` terakhir yang sukses (atau unduh artifact `lembar-<sha>` dari halaman [Actions](https://github.com/almang45/lembar/actions/workflows/ci.yml?query=branch%3Amaster+event%3Apush)). Artifact kedaluwarsa setelah 14 hari, dan artifact dari PR tidak signed.

   ```sh
   gh run list -R almang45/lembar --branch master --event push --workflow ci.yml --status success -L 1
   gh run download <id> -R almang45/lembar
   cd lembar-<sha>
   ```

3. **Verifikasi tanda tangan** (`apksigner` ada di `$ANDROID_HOME/build-tools/<versi>/`).

   ```sh
   apksigner verify --print-certs app-release.apk
   ```

   SHA-256 sertifikat harus sama persis dengan nilai ini. Kalau beda, jangan dipasang.

   ```text
   21c921c7ada5a852fb6ad01d1dff270417356e8970d2daf1b449e029afa4b752
   ```

4. **Pasang atau update.**

   ```sh
   adb install -r app-release.apk
   ```

   Tanpa kabel (**belum diuji**): aktifkan Wireless debugging, lalu jalankan ini sebelum `adb install`. Port untuk `pair` dan `connect` berbeda; keduanya tampil di layar Wireless debugging.

   ```sh
   adb pair <ip:port>
   adb connect <ip:port>
   ```

Catatan:

- Update harus di-sign dengan keystore yang sama. Kalau beda, `adb` menolak dengan `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, dan satu-satunya jalan adalah uninstall, yang **menghapus data app**.
- Log build release tidak bisa diambil lewat `run-as`; itu hanya untuk build debug (lihat [Log](#log)).

Terverifikasi 22 Des 2026 di Pixel 6, Android 17 (API 37), lewat kabel USB dengan versi 0.0.1 (versionCode 1): pasang baru dan update `-r` sukses tanpa blokir developer verification, cold start 131 ms tanpa crash.

## Memasukkan EPUB ke HP

Lembar hanya membaca folder yang dipilih di layar **Sumber**, termasuk subfoldernya; cara file sampai ke folder itu bebas ([PLAN.md](PLAN.md) D3). Contoh di bawah memakai `Documents/Lembar` di penyimpanan bersama HP. Jangan pakai root penyimpanan, folder `Download` langsung, atau `Android/data`: pemilih folder Android menolaknya.

Nama tombol ditulis dalam bahasa Indonesia; di HP berbahasa lain: Setelan = Settings, Sumber = Sources, Tambah folder = Add folder, Pindai = Scan now, Beri izin ulang = Grant access again.

Langkah di bagian ini disusun dari kode app dan dokumentasi Syncthing, **belum diuji di HP**.

### Opsi A: Syncthing (untuk EPUB yang sering diperbarui)

1. Pasang [Syncthing](https://syncthing.net/downloads/) di mesin sumber dan Syncthing-Fork di HP (Google Play atau F-Droid; app Android resminya sudah dihentikan). Di HP, beri izin akses semua file dan kecualikan dari optimasi baterai.
2. Pasangkan kedua perangkat lewat Device ID.
3. Di mesin sumber, tambahkan folder berisi EPUB (`<folder-epub>`), set **Folder Type** ke **Send Only**, dan bagikan ke HP.
4. Masih di mesin sumber, isi **Ignore Patterns** folder itu supaya file sementara dari alat pembuat EPUB tidak ikut terkirim. Sesuaikan polanya; daftar ini berlaku per perangkat dan tidak ikut tersinkron.

   ```text
   *.tmp
   *.part
   .DS_Store
   ```

5. Di HP, terima folder itu, arahkan ke `Documents/Lembar`, dan set **Folder Type** ke **Receive Only**.
6. Tunggu sampai status folder di HP **Up to Date**, lalu lanjut ke [Tambahkan ke Lembar](#tambahkan-ke-lembar).

File yang dihapus di mesin sumber juga terhapus di HP. Bukunya tetap ada di pustaka Lembar beserta progresnya, tetapi filenya tidak ada lagi.

### Opsi B: salin manual

Lewat `adb` (HP sudah disiapkan seperti di [Install di HP](#install-di-hp)):

```sh
adb shell mkdir -p /sdcard/Documents/Lembar
adb push <folder-epub>/. /sdcard/Documents/Lembar/
```

Lewat USB/MTP: sambungkan kabel, pilih mode **File transfer** di notifikasi USB HP, lalu salin EPUB ke `Documents/Lembar`. macOS butuh aplikasi MTP tambahan; `adb push` lebih sederhana di sana.

Untuk memperbarui buku, timpa file dengan nama yang sama. Pilih satu opsi per folder: file yang disalin manual ke folder Receive Only dianggap perubahan lokal, dan terhapus kalau **Revert Local Changes** dipakai.

### Tambahkan ke Lembar

1. Buka **Setelan** → **Sumber** (atau **Pilih folder** di beranda kalau pustaka masih kosong).
2. Ketuk **Tambah folder**, pilih `Documents/Lembar`, lalu setujui izin aksesnya. Folder tampil dengan status **Izin aktif** dan langsung dipindai.
3. Setelah ada file baru, ketuk **Pindai** di beranda, Pustaka, atau Sumber (atau tarik layar ke bawah di beranda atau Pustaka). Tanpa itu, Lembar memindai sendiri saat dibuka kalau pemindaian terakhir sudah lebih dari 15 menit. Hanya file baru atau berubah yang dibaca ulang.

### Kalau ada masalah

**Buku tidak muncul**

- **Sumber menampilkan "Folder tidak bisa dibuka: izin dicabut atau folder hilang":** pastikan foldernya masih ada, ketuk **Beri izin ulang**, lalu pilih folder yang **sama**; folder lain ditolak. Buku dan progres tetap tersimpan.
- **Folder berstatus "Izin aktif":** pastikan file ada di HP (`adb shell ls -R /sdcard/Documents/Lembar`) dan berekstensi `.epub`. File dan folder yang namanya diawali titik dilewati.
- **Buku pernah dihapus lewat menu ⋮ di Pustaka:** filenya tetap ada di folder, tetapi dilewati saat pemindaian, juga setelah diperbarui. Untuk mengembalikan buku itu, hapus foldernya di **Sumber**, lalu tambahkan lagi. Posisi baca dan penandanya sudah terhapus.
- **File tidak sampai ke HP:** cek daftar item gagal di Syncthing. Penyimpanan Android menolak nama file yang memuat `" * / : < > ? \ |`; ganti namanya di mesin sumber.
- **Dua file tampil sebagai satu buku:** `dc:identifier` keduanya sama. Lembar menganggapnya buku yang sama, jadi beri identifier yang berbeda.
- **File rusak** dilewati tanpa pesan di layar dan dicoba lagi pada pemindaian berikutnya. Alasannya hanya ada di [Log](#log), yang cuma bisa diambil dari build debug.

**Judul atau sampul salah**

- Judul diambil dari metadata EPUB (nama file kalau kosong), sampul dari gambar yang ditandai sebagai cover di EPUB. Perbaiki EPUB di mesin sumber, kirim ulang, lalu **Pindai**.
- Bisa juga diperbaiki di HP: buka detail buku, **Edit**, ubah **Judul** atau **Pilih sampul**, lalu **Simpan**. Setelah itu metadata buku terkunci (`metadataLocked`): pemindaian tidak lagi mengubah judul, penulis, deskripsi, seri, dan sampulnya, walaupun EPUB diperbarui. Belum ada tombol untuk membuka kunci; perubahan berikutnya harus lewat **Edit** lagi. Isi buku tetap mengikuti file terbaru.

**File sedang disinkron atau disalin**

- Syncthing menulis ke file sementara `.syncthing.<nama>.tmp` dan baru mengganti namanya setelah lengkap. Lembar melewati file itu, jadi buku baru muncul setelah sinkronisasi selesai; tunggu **Up to Date**, lalu **Pindai**.
- `adb push` dan MTP bisa menulis langsung ke nama akhir, jadi file yang baru tersalin sebagian bisa gagal dibaca. Tunggu salinan selesai, lalu **Pindai**.

## Cadangan

**Setelan** → **Cadangan** → **Cadangkan** menyimpan satu file ZIP di tempat yang dipilih: database (pustaka, posisi baca, penanda, perubahan metadata, daftar folder, file yang diabaikan), setelan, font impor, dan sampul. Buku, izin folder, dan rahasia tidak ikut. File ini tidak dienkripsi.

**Pulihkan** menimpa semua data setelah konfirmasi, lalu app dimulai ulang. Cadangan dari versi lama dimigrasikan; cadangan dari versi yang lebih baru, atau file yang rusak, ditolak tanpa mengubah apa pun. Kalau database yang sekarang rusak sehingga salinannya tidak bisa dipulihkan, Lembar bertanya sekali lagi sebelum menimpanya. Di instalasi baru, buka **Sumber** dan beri izin ulang untuk folder yang sama.

Lembar juga membuat salinan sendiri sebelum pemulihan dan sebelum migrasi skema, masing-masing 3 yang terakhir, di `files/backup/copies`. Salinan database yang rusak disimpan terpisah (hanya 1) dan tidak bisa dipulihkan. Salinan itu hilang kalau app dihapus: simpan dulu lewat layar yang sama sebelum turun versi.

## Arti kata dan jaringan

Di buku dengan tata letak biasa (bukan fixed layout), menu seleksi teks berisi **Arti**, **Terjemahkan** (hanya kalau Google Translate terpasang), **Salin**, dan **Bagikan**.

**Arti** adalah satu-satunya fitur yang memakai izin `INTERNET`. Setelah diketuk, hanya kata yang diseleksi (tanpa tanda baca di tepinya) yang dikirim lewat HTTPS ke kamus bahasa Inggris [dictionaryapi.dev](https://dictionaryapi.dev), tanpa judul buku, posisi baca, atau data lain; seperti pada koneksi apa pun, server melihat alamat IP. Seleksi lebih dari tiga kata tidak dikirim dan tampil sebagai "tidak ditemukan". Kata itu tidak dicatat di log. Halaman buku sendiri tetap offline: skrip dari buku dan tautan yang membuka koneksi (misalnya `preconnect`) dibuang, Content-Security-Policy hanya mengizinkan skrip Readium, dan WebView memblokir unduhan. Akibatnya, buku interaktif yang bergantung pada JavaScript tampil tanpa interaksinya.

Tautan web di buku hanya terbuka setelah diketuk dan dikonfirmasi: dialog menampilkan host tujuannya, lalu app lain (biasanya browser) membukanya. Navigasi keluar tanpa ketukan dan tautan selain `http`/`https` diabaikan.

**Terjemahkan** dan **Bagikan** memberikan teks yang diseleksi ke app yang dipilih.

## Log

Timber menulis satu objek JSON per baris (`ts`, `level`, `tag`, `msg`, `thread`, `error`) ke `files/logs/lembar.log` di storage internal app, maksimal 1 MB, lalu digulir ke `lembar.log.1` (jadi paling banyak 2 file). Build debug juga ke logcat; build release tidak mencatat level VERBOSE/DEBUG. Tidak ada analytics atau crash reporter pihak ketiga, dan log tidak boleh memuat rahasia (token, Auth Key, header, URL server).

Ambil log build debug:

```sh
adb shell run-as org.coepoe.app.lembar.debug cat files/logs/lembar.log.1 files/logs/lembar.log > lembar.log
```

`cat` melapor error kalau `lembar.log.1` belum ada; itu wajar. `run-as` hanya bisa untuk build debuggable; build release tidak bisa dibaca lewat adb tanpa root.

## Release signing

Keystore dan password tidak pernah masuk repo. Gradle membaca signing release dengan urutan:

1. **Env var (CI):** `LEMBAR_KEYSTORE_FILE` (path ke keystore, misalnya hasil decode secret base64), `LEMBAR_KEYSTORE_PASSWORD`, `LEMBAR_KEY_ALIAS`, `LEMBAR_KEY_PASSWORD`.
2. **File properties lokal:** set `lembar.signing.properties=<path ke file>` di `~/.gradle/gradle.properties` (bukan di repo). File itu berisi:

   ```properties
   storeFile=<path absolut ke keystore>
   storePassword=...
   keyAlias=...
   keyPassword=...
   ```

Kalau keduanya tidak ada, `assembleRelease` tetap jalan dan menghasilkan `app-release-unsigned.apk` dengan satu warning Gradle (misalnya untuk PR dari fork). Cek tanda tangan dengan `apksigner verify --print-certs <apk>`.

## CI

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) berjalan di `pull_request`, push ke `master`, dan tag `v*`. Semua action di-pin ke commit SHA (Dependabot memperbaruinya tiap minggu).

| Job | Isi |
|---|---|
| `lint` | `ktlintCheck`, `detekt`, `lintRelease` (semua warning Android Lint = error) |
| `test` | `testDebugUnitTest` |
| `build` | `assembleRelease` unsigned |
| `codeql`, `gitleaks`, `sonar` | SAST: CodeQL `java-kotlin`, gitleaks (diff PR / seluruh riwayat saat push), quality gate SonarQube Cloud |
| `apk` | `assembleRelease`, signed hanya saat push ke `master`/tag, diunggah sebagai artifact (14 hari) |

Actions secrets yang dibutuhkan (nilai tidak pernah di repo):

- `LEMBAR_KEYSTORE_BASE64`, `LEMBAR_KEYSTORE_PASSWORD`, `LEMBAR_KEY_ALIAS`, `LEMBAR_KEY_PASSWORD`: signing release, hanya dipakai di job `apk` untuk push.
- `SONAR_TOKEN`: kalau belum di-set (atau PR dari fork), job `sonar` dilewati dengan notice.

## Lisensi

[Apache License 2.0](LICENSE). Font Plus Jakarta Sans memakai [SIL Open Font License 1.1](licenses/PlusJakartaSans-OFL.txt), begitu juga [Literata](licenses/Literata-OFL.txt) dan [JetBrains Mono](licenses/JetBrainsMono-OFL.txt) (subset huruf Latin).
