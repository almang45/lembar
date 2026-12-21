# Spike A: Readium `EpubNavigatorFragment` di Compose

Issue: #6 · Acuan: `PLAN.md` §5.3, §8 F0 langkah 6, F2.
Kode spike: branch `spike/readium` (tidak di-merge). Dokumen ini satu-satunya hasil yang masuk `master`.

**Kesimpulan: LOLOS dengan catatan.** Readium 3.4.0 bisa dipakai apa adanya untuk F2. Ada empat hal yang wajib ditangani wrapper (lihat [Rekomendasi](#rekomendasi-untuk-f2)). Hasil diuji ulang dengan tiga EPUB lncrawl asli (254, 444, dan 968 file spine) dan konsisten dengan fixture sintetis; lihat [Hasil dengan EPUB lncrawl asli](#hasil-dengan-epub-lncrawl-asli).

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
| 13 | EPUB lncrawl asli | **Lolos** | Tiga file, lihat bagian berikut |

## Hasil dengan EPUB lncrawl asli

Tiga EPUB lncrawl dari koleksi pribadi, disebut "EPUB lncrawl #1/#2/#3". File tidak di-commit dan tidak ada screenshot yang dipublikasikan. File di-push ke emulator read-only (API 36) dengan nama netral lalu dibuka lewat SAF di build **release**.

Struktur (dibaca dari OPF):

| | #1 | #2 | #3 | Sintetis |
|---|---|---|---|---|
| Ukuran file | 1,7 MB | 3,4 MB | 4,2 MB | 1,75 MB |
| `<itemref>` spine / `readingOrder` Readium | 254 / 253 | 444 / 443 | 968 / 967 | 255 / 255 |
| Rata-rata bab (XHTML tak terkompresi / terkompresi) | 14,0 / 5,4 KB | 17,9 / 7,0 KB | 9,8 / 4,1 KB | 15,0 / 6,6 KB |
| TOC (nav + NCX) | 5 entri teratas, bersarang (volume → bab) | 7 teratas, bersarang | 12 teratas, bersarang; `nav.xhtml` 135 KB | datar |
| Positions Readium (waktu hitung) | 1.471 (22–227 ms) | 3.254 (40–167 ms) | 4.408 (29–92 ms) | ±1.785 |
| `dc:identifier` | UUID v4 | UUID v4 | UUID v4 | `urn:uuid` tetap |

Hasil (release, emulator sudah tenang, cold process, 3 kali per buku):

| Kriteria | #1 | #2 | #3 | Banding sintetis |
|---|---|---|---|---|
| `retrieve + open` | 192 / 312 / 534 ms | 561 / 794 / 923 ms | 617 / 625 / 754 ms | 272–849 ms: setara, naik sedikit seiring ukuran |
| Halaman pertama (`onPageLoaded` setelah factory) | 581–806 ms | 529–1595 ms | 401–519 ms | 626–2637 ms: setara |
| Render (cover, teks, CSS lncrawl) | Lolos | Lolos | Lolos | – |
| Lompat lewat TOC (bab awal dan bab ke-245 / 427 / 824) | Lolos | Lolos | Lolos | – |
| Pindah bab dengan tap tepi | Lolos | Lolos | Lolos | Sama |
| Rotasi 4× | Satu langkah position lalu stabil | Stabil | Stabil | Sama |
| Process death (piksel area teks dibandingkan) | Identik | Identik | Identik bila Locator segar; bergeser sekitar ½ halaman bila sebelumnya ada ganti font (Masalah 4) | Sama |
| Ganti font memancarkan Locator baru | Tidak | Tidak | Tidak | Sama |

Memori proses app (PSS, tanpa proses renderer WebView): sekitar 115 MB saat membaca #1.
Jumlah bab yang besar tidak jadi masalah: waktu open dan hitung positions tidak tumbuh linear dengan jumlah spine (#3 dengan 967 entri dibuka lebih cepat daripada #2).

Temuan yang **hanya** muncul di file asli:

- **Item spine pertama `linear="no"`** (cover) di ketiga file. Readium memindahkannya keluar dari `readingOrder`, jadi indeks `readingOrder` = indeks spine − 1, dan bab ke-N **bukan** `readingOrder[N]` (ada halaman depan/intro/volume sebelum bab 1). Pemetaan Kavita `pageNum` = indeks `readingOrder` (§5.5) harus diverifikasi terhadap cara Kavita menghitung (F5).
- **TOC bersarang**: `publication.tableOfContents` hanya berisi level atas (5/7/12 entri); bab ada di `Link.children`. Panel TOC F2 harus menelusuri tree (spike: `flattenToc()`).
- **`dc:identifier` = UUID v4 acak.** Unik di antara ketiga file, tapi belum terbukti tetap sama saat lncrawl membangun ulang EPUB yang sama. Kalau berubah, aturan identitas §5.2 no. 1 membuat duplikat. Uji dua generasi file yang sama sebelum F1 langkah 3 dikunci (bersama test regenerasi K7).
- Locator dan href (`chapter_NNNNN.xhtml`) berperilaku sama seperti sintetis. Positions untuk prosa nyata sekitar 5–7 per bab, jadi `totalProgression` berguna untuk progres UI.

## Masalah dan workaround

1. **Core library desugaring wajib.** AAR Readium menyatakannya di metadata AAR. Tambah `compileOptions { isCoreLibraryDesugaringEnabled = true }` dan `coreLibraryDesugaring(libs.desugar.jdk.libs)`.

2. **`FragmentManager` membuat ulang navigator sebelum `Publication` ada.** `AndroidFragment` tidak menghapus fragment saat state disimpan, jadi pada rotasi dan process death `FragmentManager` meng-instantiate `EpubNavigatorFragment` di `super.onCreate()`. Fragment ini tidak punya konstruktor kosong.
   - Rotasi: `Publication` disimpan di `ViewModel`, lalu `supportFragmentManager.fragmentFactory = EpubNavigatorFactory(pub).createFragmentFactory(initialLocator = <locator tersimpan terbaru>, …)` dipasang **sebelum** `super.onCreate()`.
   - Process death: `Publication` belum ada, jadi pasang `EpubNavigatorFragment.createDummyFactory()` sebelum `super.onCreate()`, lalu **hapus fragment dummy hasil restore** (`commitNow(allowStateLoss = true) { remove(...) }`). Kalau tidak dihapus, `AndroidFragment` menemukannya lewat `findFragmentById` dan memakai navigator dummy. Setelah publication dibuka ulang dari URI tersimpan, factory asli dipasang (`DisposableEffect(publication)` yang diletakkan sebelum `AndroidFragment`; effect berjalan sesuai urutan komposisi) baru kemudian `AndroidFragment` dikomposisi.
   - `by viewModels()` sebelum `super.onCreate()` aman, juga dengan `@AndroidEntryPoint`.

3. **Grant SAF yang hilang membuat crash loop.** URI dari root "Recent" di picker adalah `MediaDocumentsProvider` (`document:<id MediaStore>`). Saat file ditimpa (adb push; Syncthing melakukan hal serupa), id MediaStore berganti dan izin persisten tidak berlaku lagi. Readium membiarkan `SecurityException` dari `ContentResolver.openInputStream` lolos (tidak dibungkus `ReadError`) sehingga app crash di **setiap** start, karena URI dibuka ulang otomatis. Workaround: bungkus `retrieve` + `open` dengan `try/catch (SecurityException)`, hapus URI tersimpan, tampilkan "pilih ulang file". URI root Downloads (`downloads.documents/document/raw:…`) tetap valid setelah file ditimpa.

4. **`currentLocator` diam setelah ganti preferensi.** Readium menaruh ulang halaman berdasarkan `progression` di dalam resource. Locator tersimpan tetap titik baca yang lama, tapi halaman yang tampil bisa sekitar 1 halaman lebih awal dan UI progres tidak ter-update sampai pindah halaman. Dampaknya terlihat dengan EPUB asli #3: setelah ganti font lalu process death, halaman yang dipulihkan bergeser sekitar ½ halaman dari yang terakhir terlihat (progression tersimpan 0,455 → tampil 0,417), lalu stabil. Tanpa ganti font, hasilnya identik. Belum diuji: menyimpan Locator dari `PaginationListener.onPageChanged` setelah `submitPreferences` sebagai perbaikan.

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
- **Progres UI**: tampilkan `totalProgression` (cukup akurat untuk prosa); judul bab ambil dari TOC (`Link.title`, telusuri `children`), bukan dari indeks `readingOrder` (ada item non-bab di depan). Jangan menghitung dari `position`.
- **TOC**: tree, bukan list; LazyColumn dengan sekitar 1.000 entri lancar di spike.

Hal yang dihindari:

- `remember { sideEffect() }` (lint `RememberReturnType`); pakai `DisposableEffect`/`SideEffect`.
- `android.util.Log` (lint `LogNotTimber` aktif karena Readium).
- Mengandalkan `EpubNavigatorFragment` dibuat ulang tanpa factory: dijamin crash.

Ukuran APK: +1,41 MB bisa diterima. Kalau nanti perlu, `assets/readium/divina/divinaPlayer.js` (415 KB tak terkompresi, untuk komik Divina yang tidak kita pakai) bisa dibuang lewat `packaging.resources.excludes`. Ini belum diuji.

## Bagian kode spike yang layak dipakai ulang di F2

Semuanya di branch `spike/readium`:

- `MainActivity.onCreate` + `navigatorFactory()`: pola factory sebelum `super.onCreate`, plus dummy factory dan penghapusan fragment hasil restore (Masalah 2). Dipakai hampir apa adanya.
- `ReaderSpikeViewModel.open/openNow`: `AssetRetriever` + `PublicationOpener`, `Dispatchers.IO`, penanganan `SecurityException`, pengukuran waktu open.
- `ReaderSpikeScreen`: `DisposableEffect(publication)` sebelum `AndroidFragment`, `installInputs` (tepi + tengah), `collect` `currentLocator`, `flattenToc()` + `navigator.go(link)`.
- `app/build.gradle.kts` + `libs.versions.toml`: blok desugaring, Readium, fragment-compose, Timber.
- `SpikeStore` **tidak** dipakai ulang (SharedPreferences satu buku); F2 pakai Room.

## Belum diuji

- HP fisik (angka waktu di atas dari emulator).
- Dua generasi lncrawl dari novel yang sama (stabilitas `dc:identifier` dan href; K7).
- Fokus keyboard/D-pad, TalkBack, tombol volume.
- Mode scroll (`EpubPreferences(scroll = true)`), tema, search, dekorasi.
