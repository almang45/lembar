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

[Apache License 2.0](LICENSE). Font Plus Jakarta Sans memakai [SIL Open Font License 1.1](licenses/PlusJakartaSans-OFL.txt).
