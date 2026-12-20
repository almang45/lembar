# Spike C: webtoon 800×30.000 px tanpa OOM

Issue #8 · acuan `PLAN.md` §5.4 dan F3 · kode spike: branch `spike/webtoon` (tidak di-merge).

## Ringkasan

**Lolos, dengan syarat.** Strip 800×30.000 px tampil tanpa OOM selama scroll cepat dan zoom, asal
gambar tinggi tidak dipasang sebagai **satu** item `LazyColumn`. Dua bentuk yang lolos:

| Bentuk | Native heap | Hasil |
|---|---|---|
| Satu `ZoomableAsyncImage` (telephoto) layar penuh, `ContentScale.FillWidth` | 16–28 MB | Lolos: tajam, zoom/pan/double-tap jalan |
| `LazyColumn` berisi *slice* ≤ 2.000 px (`BitmapRegionDecoder`) | 38–94 MB | Lolos: tajam sampai ujung strip, zoom jalan, scroll saat ter-zoom belum |

Yang gagal: telephoto per item di `LazyColumn` dengan item 30.000 px (kosong, atau 245 MB native),
dan Coil tanpa subsampling (buram, atau 96–130 MB untuk satu gambar). Rekomendasi F3 ada di bagian
akhir: webtoon = `LazyColumn` of slices, bukan of pages.

## Setup

- Emulator AVD `Medium_Phone`, API 36 arm64 (Google Play image), headless (`-no-window -no-audio`),
  RAM 2 GB, 1080×2400 @ 420 dpi, `dalvik.vm.heapgrowthlimit=192m` (default tanpa `largeHeap`),
  GPU `swangle_indirect` (SwiftShader). RAM 2 GB lebih ketat dari HP 3 GB yang ditiru.
- Build debug (tanpa R8), Kotlin 2.4.21, Compose BOM 2026.12.00.
- Library: **Coil 3.6.3** dan **telephoto `zoomable-image-coil3` 0.19.0**. Coil 3.7.0 menuntut
  `kotlin-stdlib` 2.5.0, jadi 3.6.x adalah baris terakhir yang dibangun di atas Kotlin 2.4.
  telephoto 0.19.0 meminta `coil-compose` 3.2.0 dan ter-resolve ke 3.6.3 tanpa masalah;
  `kotlin-stdlib` tetap 2.4.21.
- Gambar uji sintetis dari `scripts/gen-webtoon-fixtures.py` (tidak di-commit): satu JPEG
  800×30.000 dan 20 JPEG 800×2.000, penanda `y=N` tiap 1.000 px, grid 50 px untuk melihat sambungan
  tile. Gambar disalin ke `filesDir` app lewat `run-as` (shell tidak bisa menulis ke
  `Android/data` yang terbaca app).
- Mode spike (`am start ... --es spike <MODE>`):

| Mode | Isi |
|---|---|
| `TALL` | strip 30.000 px saja, satu `ZoomableAsyncImage` layar penuh |
| `LIST` | `LazyColumn`: 20 halaman + strip, tiap item `ZoomableAsyncImage` |
| `SLICED` | `LazyColumn`: semua gambar dipotong ≤ 2.000 px, `Modifier.zoomable` di `LazyColumn` |
| `PLAIN_LIST` | seperti `LIST`, tiap item Coil `AsyncImage` (tanpa subsampling) |
| `PLAIN_TALL` | strip sebagai satu item Coil `AsyncImage`, setelan default |
| `PLAIN_TALL_FULL` | `PLAIN_TALL` dengan `maxBitmapSize(ORIGINAL)` + `allowHardware(false)` |

- Pengukuran (`spike-tools/measure.sh` di branch spike): app di-restart, lalu per putaran N flick
  ke bawah lalu N ke atas (`input swipe` 1.800 px dalam 60 ms; N = 15, dan 40 untuk mencapai strip di
  mode list), `dumpsys meminfo` (App Summary) di tiap ujung, `dumpsys gfxinfo` di-reset sebelum
  scroll. Lalu double-tap (dua `input tap` paralel), 6 pan diagonal, 6 flick, `meminfo` lagi.

## Hasil

Angka dalam MB (dibulatkan dari KB). Rentang = min–maks dari semua sampel satu run.

| Mode | Java heap | Native heap | Total PSS | Setelah zoom + pan (native / PSS) | Render | OOM/crash |
|---|---|---|---|---|---|---|
| `TALL` | 15–17 | 16–28 | 104–124 | 16 / 104 | tajam, zoom 2× tajam (tile) | tidak |
| `LIST` (15 dan 40 flick) | 13–19 | 20–152 | 106–250 | 42–52 / 142–149 | 20 halaman OK, **strip kosong** | tidak |
| `LIST` + `allowHardware(false)` | 6 | **245** | 317 | – | strip tampil | tidak (tapi lihat lmkd) |
| `SLICED` (40 flick) | 14–18 | 38–94 | 126–188 | 55–94 / 144–188 | tajam sampai y=18.000+ | tidak |
| `PLAIN_LIST` | 15–16 | 16–49 | 103–137 | 37 / 119 | halaman OK | tidak |
| `PLAIN_TALL` | 7–16 | 15–16 | 89–107 | 2 / 80 | **buram, teks tak terbaca** | tidak |
| `PLAIN_TALL_FULL` | 8–14 | 81–101 | 178–184 | 81 / 183 | tajam | tidak, tapi lmkd membunuh proses lain |
| `PLAIN_TALL_FULL`, strip 1080×30.000 | – | 134 | – | – | tajam | tidak |

Jank (`gfxinfo`): semua mode 40–94 % *janky frames*, p90 53–150 ms, p99 85–800 ms, dan p90 GPU
selalu 4.950 ms (nilai mentok). Ini karena render SwiftShader di emulator headless, bukan karena
mode tertentu: tidak ada mode yang jelas lebih buruk. **Jank tidak bisa dinilai dari spike ini**;
ukur ulang di HP fisik (kriteria selesai F3 memang "di HP sendiri").

Java heap tidak pernah lewat 19 MB di mode mana pun: sejak API 26 piksel `Bitmap` ada di native heap,
jadi `heapgrowthlimit`/`largeHeap` tidak membatasi gambar. Risiko nyata di HP 3 GB adalah total PSS
yang memicu lmkd (terlihat di `PLAIN_TALL_FULL`: lmkd membunuh `com.android.localtransport`,
"low watermark is breached"), bukan `OutOfMemoryError` Java.

## Masalah dan workaround

1. **Strip 30.000 px sebagai satu item telephoto di `LazyColumn` tidak tampil.** Item berukuran
   1080×40.500 px dan telephoto meminta preview Coil seukuran kanvas. Bitmap hardware sebesar itu
   melewati batas tekstur GPU sehingga kosong tanpa error (terbukti: dengan `allowHardware(false)`
   gambar tampil). Tapi native heap lalu 245 MB; dugaan: subsampling telephoto memakai ukuran layout
   item sebagai viewport, bukan bagian yang terlihat di layar, jadi seluruh strip dianggap terlihat.
   *Workaround:* potong strip jadi slice (mode `SLICED`), atau tampilkan strip di viewer layar
   penuh (mode `TALL`).
2. **Coil tanpa subsampling.** Default Coil 3 membatasi bitmap ke 4.096 px (`maxBitmapSize`), jadi
   strip 800×30.000 di-decode ±109×4.096: tidak OOM, tapi buram total. Mengangkat batas itu memberi
   gambar tajam dengan biaya 96 MB (800 lebar) sampai 130 MB (1080 lebar) untuk **satu** gambar;
   bitmap hardware sebesar itu kembali kosong. Satu chapter berisi beberapa strip seperti ini akan
   kena lmkd di HP 3 GB. Jadi decode per wilayah (subsampling atau slice) memang dibutuhkan.
3. **Zoom di webtoon kontinu.** `Modifier.zoomable` (telephoto) di `LazyColumn` memberi double-tap
   zoom 2× dan pan, tapi saat ter-zoom swipe vertikal hanya menggeser di dalam area zoom; list tidak
   ikut scroll. Telephoto tidak meneruskan pan ke scrollable di dalamnya.
4. **Memori slice turun lambat.** Di `SLICED` native heap naik sampai 94 MB walau yang terlihat hanya
   1–2 slice (6,4 MB masing-masing): bitmap dari `produceState` baru dibebaskan saat GC. Spike tidak
   me-`recycle()` atau memakai cache berbatas.
5. **Uji gesture.** Pinch tidak bisa diotomasi: `input` hanya satu pointer, `sendevent` ditolak di
   image Google Play (non-root), dan `emu event send` tidak meneruskan posisi dengan andal. Zoom
   diuji lewat double-tap (ke zoom maksimum default 2×); pinch belum diuji.
6. **Sumber dari arsip.** Subsampling telephoto hanya aktif untuk model `File`/`Uri` yang bisa
   di-seek. Entri CBZ/CB7/CBR adalah stream, jadi F3 perlu mengekstrak entri ke file cache dulu, atau
   memakai `BitmapRegionDecoder.newInstance(InputStream)` (stream terkompresi ±1–3 MB per halaman,
   aman disalin ke memori).

## Rekomendasi untuk F3

1. **Webtoon = `LazyColumn` of slices.** `PageProvider` menyediakan ukuran halaman (decode bounds,
   murah) sebelum render. Halaman yang tingginya > 4.096 px dipecah jadi slice ≤ 2.000 px dengan
   `BitmapRegionDecoder` (satu decoder per halaman, dipakai ulang antar slice); halaman biasa tetap
   lewat Coil dengan ukuran = lebar layar. Posisi baca tetap `pageIndex` + offset piksel (§5.4),
   dihitung dari slice.
2. **Batasi memori slice.** Decode slice lewat Coil (`Fetcher`/`Decoder` kustom dengan key
   `file#halaman@top`) supaya memory cache Coil yang membatasi, atau `recycle()` saat item di-dispose.
   Target: native heap < 60 MB saat scroll di HP 3 GB.
3. **Mode paged (LTR/RTL/vertical)** pakai `ZoomableAsyncImage` telephoto per halaman di
   `HorizontalPager`/`VerticalPager`. Strip tinggi dalam mode paged aman di viewer layar penuh
   (`TALL`: native 16–28 MB, zoom tajam).
4. **Zoom webtoon:** untuk v0.2, double-tap pada webtoon membuka halaman itu di viewer telephoto layar
   penuh (pola `TALL`), sehingga zoom/pan/double-tap tetap ada tanpa konflik scroll. Zoom langsung di
   list kontinu (skala `graphicsLayer` + teruskan delta vertikal ke `LazyListState.scrollBy`) masuk
   Later bila ternyata dibutuhkan.
5. **Pin library:** Coil 3.6.3 + telephoto 0.19.0 selama Kotlin dipin di 2.4.x; naikkan Coil ke 3.7+
   bersamaan dengan Kotlin 2.5.
6. **Ukur ulang di HP fisik** sebelum menutup F3: jank (`gfxinfo framestats`), pinch, dan native heap
   mode slice dengan chapter webtoon nyata milik sendiri (tidak di-commit).

## Cara mengulang

```bash
uv run scripts/gen-webtoon-fixtures.py /tmp/webtoon
adb push /tmp/webtoon /data/local/tmp/webtoon
adb shell run-as org.coepoe.app.lembar.debug cp -r /data/local/tmp/webtoon files/
git switch spike/webtoon && ./gradlew installDebug
spike-tools/measure.sh emulator-5554 SLICED 40 2
```
