# lembar

Lembar adalah aplikasi pembaca Android untuk novel (EPUB) dan komik (CBZ/CBR/CB7) dari file lokal dan server Kavita pribadi, dengan sinkronisasi progress baca lewat Kavita.

**Status:** F0, kerangka build. Acuan kerja ada di [PLAN.md](PLAN.md); [reader_app_plan.md](reader_app_plan.md) adalah plan lama yang disimpan sebagai riwayat.

## Build

Prasyarat:

- JDK 17+ untuk menjalankan Gradle. Toolchain kompilasi JDK 21 diunduh otomatis kalau belum ada.
- Android SDK dengan `ANDROID_HOME` di-set (atau `sdk.dir` di `local.properties`, yang tidak di-commit). Platform `android-37.1` dan build-tools diunduh otomatis oleh AGP kalau lisensi SDK sudah diterima.

```sh
./gradlew assembleDebug              # APK debug
./gradlew testDebugUnitTest lintDebug
./gradlew assembleRelease            # APK release unsigned (R8 aktif)
```

## Lisensi

[Apache License 2.0](LICENSE). Font Plus Jakarta Sans memakai [SIL Open Font License 1.1](licenses/PlusJakartaSans-OFL.txt).
