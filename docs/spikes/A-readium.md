# Spike A: Readium `EpubNavigatorFragment` di Compose

Issue: #6 · Acuan: `PLAN.md` §5.3, §8 F0 langkah 6, F2.
Kode spike: branch `spike/readium` (tidak di-merge). Dokumen ini satu-satunya hasil yang masuk `master`.

**Kesimpulan: LOLOS dengan catatan.** Readium 3.4.0 bisa dipakai apa adanya untuk F2. Ada empat hal yang wajib ditangani wrapper (lihat [Rekomendasi](#rekomendasi-untuk-f2)). Satu kriteria belum diuji: EPUB lncrawl *asli* (lihat [Belum diuji](#belum-diuji)).

## Pertanyaan

1. Apakah Readium Kotlin Toolkit stabil terbaru cocok dengan toolchain kita (Kotlin 2.4.21, AGP 9.5, compileSdk 37.1, minSdk 26)?
2. Apakah `EpubNavigatorFragment` bisa di-embed lewat `AndroidFragment` dengan chrome overlay Compose, tanpa konflik gesture, inset, atau fokus?
3. Apakah EPUB sebesar lncrawl (sekitar 255 file spine, sekitar 2 MB) yang dibuka lewat URI SAF cukup cepat?
4. Apakah `Locator` (JSON) bisa disimpan dan dipulihkan setelah ganti ukuran font, rotasi, dan process death?
5. Berapa tambahan ukuran APK release, dan apakah R8 butuh aturan tambahan?

## Setup

| | |
|---|---|
| Library | `org.readium.kotlin-toolkit:readium-{shared,streamer,navigator}:3.4.0` (rilis stabil terbaru, Sep 2026), `androidx.fragment:fragment-compose:1.9.2` |
| Toolchain | Kotlin 2.4.21, AGP 9.5.3, compileSdk 37.1, targetSdk 37, minSdk 26 |
| Perangkat | Emulator arm64 Google APIs Play Store, API 36, 1080×2400 @ 420 dpi, di Mac Apple silicon. Bukan HP fisik, jadi angka waktu hanya indikatif |
| Layar spike | `MainActivity : FragmentActivity` → `ReaderSpikeScreen` (Compose). `ACTION_OPEN_DOCUMENT` (`application/epub+zip`) + `takePersistableUriPermission` → `AssetRetriever.retrieve(AbsoluteUrl)` → `PublicationOpener(DefaultPublicationParser).open()` → `AndroidFragment<EpubNavigatorFragment>`. Overlay: bar bawah (Open, A−, A+, status). Tap tengah = tampil/sembunyi bar, tap tepi kiri/kanan = pindah halaman (`DirectionalNavigationAdapter`) |
| Penyimpanan | `Locator.toJSON()` ke `SharedPreferences` di setiap emisi `currentLocator` (spike; F2 pakai Room + debounce) |
| Fixture | `fixtures/make_synthetic_epub.py` membuat EPUB 3 berbentuk lncrawl (satu `chapter_NNNNN.xhtml` per bab, teks acak dari suku kata, bebas hak cipta). `fixtures/synthetic-small.epub` = 12 bab, 45 KB (di-commit). Fixture besar = 255 bab, 1,75 MB (dibuat ulang dengan `python3 make_synthetic_epub.py out.epub 255 40`, tidak di-commit) |
| Build | `debug` dan `release` (R8 + shrinkResources, ditandatangani debug key untuk dipasang) |

## Hasil per kriteria

| # | Kriteria | Hasil | Catatan |
|---|---|---|---|
| 1 | Kompatibilitas toolchain | **Lolos dengan syarat** | Readium 3.4.0 dibangun dengan Kotlin 2.4.20 (≤ 2.4.21, aman untuk pin CodeQL), minSdk AAR 24. **Wajib `isCoreLibraryDesugaringEnabled = true`** + `desugar_jdk_libs` 2.1.5; tanpa itu `checkDebugAarMetadata` gagal |
| 2 | Buka EPUB lewat URI SAF | **Lolos** | Fixture kecil dan fixture 255 bab terbuka di debug dan release |
| 3 | Waktu buka (255 bab, 1,75 MB, release, cold process, 5 kali) | **Lolos** | `retrieve + open`: 272 / 352 / 405 / 591 / 704 ms (dibuka pertama lewat picker: 849 ms). Halaman pertama tampil (`onPageLoaded`) 626–2637 ms setelah factory dibuat, median 966 ms; sebagian besar inisialisasi WebView. Debug: 841–1762 ms untuk open |
| 4 | Ganti ukuran font | **Lolos dengan catatan** | `submitPreferences(EpubPreferences(fontSize))` langsung diterapkan. Tidak ada drift kumulatif (A+ A+ A− A− kembali ke progression yang sama persis). **Tapi** halaman yang tampil bisa mundur sampai sekitar 1 halaman, dan `currentLocator` **tidak** memancarkan nilai baru sampai pengguna pindah halaman |
| 5 | Rotasi | **Lolos** | Fragment dibuat ulang lewat factory, posisi kembali ke halaman yang memuat Locator. 6× rotasi bolak-balik: progression berganti persis antara dua nilai (0,3125 ↔ 0,3333), tanpa drift |
| 6 | Process death (`am kill` saat di background) | **Lolos** setelah workaround | Debug dan release: halaman yang tampil identik dengan sebelum kill (dibandingkan per piksel). Butuh workaround dummy factory, lihat Masalah 2 |
| 7 | Gesture dan overlay | **Lolos** | Tap tengah, tap tepi, dan swipe ditangani WebView Readium; tombol Compose di atas fragment menerima tap tanpa bocor ke WebView. Tidak ada konflik |
| 8 | Inset | **Lolos dengan catatan** | `R2WebView` memasang padding system bar sendiri; overlay memakai `WindowInsets.safeDrawing`. Di landscape baris pertama teks sangat dekat dengan status bar |
| 9 | Fokus / keyboard / tombol volume | **Tidak diuji** | Tidak ada keyboard atau D-pad di emulator headless; tombol volume dikerjakan di F2 langkah 7 |
| 10 | Crash / warning | **1 crash ditemukan dan diatasi** | `SecurityException` dari SAF tidak ditangkap Readium (Masalah 3). Selain itu hanya warning sistem/WebView (`tile memory limits exceeded` di font besar; verifikasi kelas ART 250–380 ms saat cold start) |
| 11 | Ukuran APK release | **Diukur** | 1.057.887 → 2.465.806 byte (**+1,41 MB**): dex +0,93 MB, `assets/readium` +0,34 MB (terkompresi), `resources.arsc` +0,12 MB |
| 12 | Aturan R8 tambahan | **Tidak perlu** | AAR Readium tidak membawa consumer rules, dan build release (open, pindah halaman, font, rotasi, process death) tetap jalan dengan `proguard-android-optimize.txt` saja |
| 13 | EPUB lncrawl asli | **Belum diuji** | Lihat [Belum diuji](#belum-diuji) |

## Masalah dan workaround

1. **Core library desugaring wajib.** AAR Readium menyatakannya di metadata AAR. Tambah `compileOptions { isCoreLibraryDesugaringEnabled = true }` dan `coreLibraryDesugaring(libs.desugar.jdk.libs)`.

2. **`FragmentManager` membuat ulang navigator sebelum `Publication` ada.** `AndroidFragment` tidak menghapus fragment saat state disimpan, jadi pada rotasi dan process death `FragmentManager` meng-instantiate `EpubNavigatorFragment` di `super.onCreate()`. Fragment ini tidak punya konstruktor kosong.
   - Rotasi: `Publication` disimpan di `ViewModel`, lalu `supportFragmentManager.fragmentFactory = EpubNavigatorFactory(pub).createFragmentFactory(initialLocator = <locator tersimpan terbaru>, …)` dipasang **sebelum** `super.onCreate()`.
   - Process death: `Publication` belum ada, jadi pasang `EpubNavigatorFragment.createDummyFactory()` sebelum `super.onCreate()`, lalu **hapus fragment dummy hasil restore** (`commitNow(allowStateLoss = true) { remove(...) }`). Kalau tidak dihapus, `AndroidFragment` menemukannya lewat `findFragmentById` dan memakai navigator dummy. Setelah publication dibuka ulang dari URI tersimpan, factory asli dipasang (`DisposableEffect(publication)` yang diletakkan sebelum `AndroidFragment`; effect berjalan sesuai urutan komposisi) baru kemudian `AndroidFragment` dikomposisi.
   - `by viewModels()` sebelum `super.onCreate()` aman, juga dengan `@AndroidEntryPoint`.

3. **Grant SAF yang hilang membuat crash loop.** URI dari root "Recent" di picker adalah `MediaDocumentsProvider` (`document:<id MediaStore>`). Saat file ditimpa (adb push; Syncthing melakukan hal serupa), id MediaStore berganti dan izin persisten tidak berlaku lagi. Readium membiarkan `SecurityException` dari `ContentResolver.openInputStream` lolos (tidak dibungkus `ReadError`) sehingga app crash di **setiap** start, karena URI dibuka ulang otomatis. Workaround: bungkus `retrieve` + `open` dengan `try/catch (SecurityException)`, hapus URI tersimpan, tampilkan "pilih ulang file". URI root Downloads (`downloads.documents/document/raw:…`) tetap valid setelah file ditimpa.

4. **`currentLocator` diam setelah ganti preferensi.** Readium menaruh ulang halaman berdasarkan `progression` di dalam resource. Locator tersimpan tetap titik baca yang asli (ini justru bagus: tidak drift), tapi halaman yang tampil bisa sekitar 1 halaman lebih awal dan UI progres tidak ter-update sampai pindah halaman.

5. **Readium membawa Timber di scope `runtime`.** Aturan lint `LogNotTimber` milik Timber ikut aktif, dan karena `warningsAsErrors = true` setiap `android.util.Log` membuat `lintRelease` gagal. Ini sejalan dengan F0.5 (Timber); deklarasikan Timber secara eksplisit.

6. **Granularitas `position` / `totalProgression` = panjang entri ZIP *terkompresi* / 1024 byte** (`EpubPositionsService.ReflowableStrategy.recommended`). Teks yang sangat mudah dikompresi menghasilkan satu posisi per bab, sehingga `totalProgression` = 0 di seluruh bab pertama. Teks prosa normal aman (fixture 255 bab: sekitar 7 posisi per bab). Jangan pakai `position` untuk presisi di dalam bab; pakai `locations.progression`.

7. **File ditimpa saat reader terbuka**: `Publication` lama tetap menampilkan konten cache tanpa error. Ini membenarkan rencana §5.3 (cek `lastModified` di `onResume`, buka ulang, lalu `go(locator)`). Href Locator lama (`chapter_00001.xhtml`) tetap valid di versi file baru (mendukung K7).

## Rekomendasi untuk F2

Struktur wrapper:

- **Satu composable `NovelReader(publication, initialLocator, preferences, onLocatorChanged, onTap…)`** yang membungkus `AndroidFragment<EpubNavigatorFragment>`. Chrome tetap overlay Compose di atasnya.
- **`ReaderViewModel` memegang `Publication`** (bertahan saat rotasi) dan membukanya di `Dispatchers.IO` (`ContentResource` Readium membaca stream SAF di thread pemanggil).
- **Activity reader** memasang factory sebelum `super.onCreate()`: factory asli kalau `Publication` ada, kalau tidak dummy factory + hapus fragment hasil restore (Masalah 2). Kode ini kecil, tapi kalau ditaruh di tempat lain hasilnya crash `InstantiationException`, jadi letakkan di satu tempat dengan komentar.
- **Input**: `DirectionalNavigationAdapter` dulu, lalu listener "tap tengah = toggle chrome" yang selalu `return true`. Urutan ini membuat tap tepi tidak ikut men-toggle chrome.
- **Simpan Locator**: collect `currentLocator` → debounce 2 detik → Room, plus simpan di `onPause` (§5.3). Setelah `submitPreferences`, jangan anggap `currentLocator` sudah baru.
- **Error SAF**: tangkap `SecurityException` di batas open; jadikan state "akses hilang, pilih ulang folder". Di F1 source memakai `OPEN_DOCUMENT_TREE` + `DocumentsContract` child URI (provider ExternalStorage, id berbasis path), yang tidak berubah saat file ditimpa. Jangan simpan URI dari root "Recent" / Media.
- **Progres UI**: tampilkan `totalProgression` (cukup akurat untuk prosa) dan nomor bab dari indeks `readingOrder`; jangan menghitung dari `position`.

Hal yang dihindari:

- `remember { sideEffect() }` (lint `RememberReturnType`); pakai `DisposableEffect`/`SideEffect`.
- `android.util.Log` (lint `LogNotTimber` aktif karena Readium).
- Mengandalkan `EpubNavigatorFragment` dibuat ulang tanpa factory: dijamin crash.

Ukuran APK: +1,41 MB bisa diterima. Kalau nanti perlu, `assets/readium/divina/divinaPlayer.js` (415 KB tak terkompresi, untuk komik Divina yang tidak kita pakai) bisa dibuang lewat `packaging.resources.excludes`. Ini belum diuji.

## Bagian kode spike yang layak dipakai ulang di F2

Semuanya di branch `spike/readium`:

- `MainActivity.onCreate` + `navigatorFactory()`: pola factory sebelum `super.onCreate`, plus dummy factory dan penghapusan fragment hasil restore (Masalah 2). Dipakai hampir apa adanya.
- `ReaderSpikeViewModel.open/openNow`: `AssetRetriever` + `PublicationOpener`, `Dispatchers.IO`, penanganan `SecurityException`, pengukuran waktu open.
- `ReaderSpikeScreen`: `DisposableEffect(publication)` sebelum `AndroidFragment`, pemasangan `InputListener` (tepi + tengah), `collect` `currentLocator`.
- `app/build.gradle.kts` + `libs.versions.toml`: blok desugaring, Readium, fragment-compose, Timber.
- `SpikeStore` **tidak** dipakai ulang (SharedPreferences satu buku); F2 pakai Room.

## Belum diuji

- **EPUB lncrawl asli.** Folder EPUB lokal di Mac pengembang tidak bisa dibaca proses agen (izin privasi macOS / TCC), jadi tidak ada file asli yang di-push ke emulator. Fixture sintetis 255 bab / 1,75 MB dibuat meniru bentuknya (nama file spine, jumlah bab, ukuran, rasio kompresi prosa). Risiko sisa: CSS/gambar/encoding khusus lncrawl. Langkah: buka satu file asli di build `spike/readium` sebelum F2 dimulai.
- HP fisik (angka waktu di atas dari emulator).
- Fokus keyboard/D-pad, TalkBack, tombol volume.
- Mode scroll (`EpubPreferences(scroll = true)`), tema, TOC, search, dekorasi.
