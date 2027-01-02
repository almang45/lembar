# PLAN: Lembar — Android Reader (Novel + Komik)

Status: **plan saja, belum ada implementasi.** Disusun 2026-12-19 dari hasil verifikasi `reader_app_plan.md` (selanjutnya "plan lama"). Dokumen ini menggantikan plan lama sebagai acuan kerja; plan lama tetap disimpan sebagai riwayat.

Label bukti yang dipakai di bawah:
- **[cek-lokal]** dicek langsung di mesin pengembang (direktori data lncrawl, folder output EPUB, skrip updater lncrawl, proyek Android pribadi yang sudah ada).
- **[web]** dari pencarian web 2026-12-19, sumber di Bagian 13.
- **[belum]** belum terverifikasi, harus dibuktikan di fase yang disebut.

---

## 1. Hasil verifikasi plan lama

### 1.1 Klaim yang benar

| Klaim | Bukti |
|---|---|
| Repo Kotatsu di-archive, jangan fork | [web] Di-archive 4 Nov 2025. Alasan Kakao + kebijakan sideload Google berasal dari pernyataan maintainer sendiri |
| Readium Kotlin Toolkit BSD-3, navigator berbasis Fragment | [web] Versi terbaru yang terlihat 3.4.0, **minSdk 24** (cocok dengan minSdk 26) |
| `junrar` hanya RAR4 | [web] README junrar: tidak ada dukungan RAR5 |
| ToS Cloudflare membatasi media berat lewat CDN | [web] Section 2.8 dipindah ke Service-Specific Terms (Mei 2023) dan masih berlaku untuk CDN |
| Layout lncrawl `novels/<uuid>/{artifacts,chapters,cover.jpg}` + `sqlite.db` | [cek-lokal] Persis seperti itu di direktori data lncrawl |
| Kavita menyimpan progress EPUB per "halaman", bukan CFI | [web] `pageNum` = indeks spine (0-based), `bookScrollId` = XPath elemen (nullable) |
| telephoto mendukung Coil 3 + subsampling | [web] Artifact `zoomable-image-coil3` (0.16.0 terlihat di docs) |

### 1.2 Yang salah atau sudah basi

| # | Di plan lama | Fakta | Koreksi |
|---|---|---|---|
| K1 | Developer verification "rollout bertahap, cek sebelum F7" | [web] **Sudah berlaku sejak 30 Sep 2026 di Indonesia** (plus Brasil, Singapura, Thailand) untuk device bersertifikasi. `adb install` dikecualikan; ada akun limited-distribution gratis dan "advanced flow" | Keputusan jalur install dipindah ke **F0**, bukan F7. Lihat D1 |
| K2 | SAST pakai CodeQL di repo private | [web] CodeQL di repo private butuh GitHub Team/Enterprise + lisensi Code Security (berbayar) | Selesai lewat D4: repo public, CodeQL gratis |
| K3 | Login Kavita menghasilkan JWT | [web] Kavita 0.9.x memakai **Auth Key** di header `x-api-key` (User Settings → 3rd Party Clients), tidak kedaluwarsa | Tidak perlu alur login/refresh JWT. Simpan satu Auth Key di Keystore |
| K4 | Identitas buku lewat pola path `novels/<uuid>/artifacts/*.epub` | [cek-lokal] `dc:identifier` di OPF **sama persis dengan UUID folder novel** (12 dari 12 EPUB). Pola path tidak akan bertahan setelah file disalin ke HP | Identitas = `dc:identifier`. Pola path dan hashing dibuang |
| K5 | lncrawl memecah novel jadi beberapa EPUB; perlu tombol "Volume berikutnya", natural sort `c1-100` | [cek-lokal] skrip updater lncrawl menghasilkan **satu EPUB per novel** (13 novel, flat di `<folder output>/<Judul>.epub`) | Fitur sambung-volume untuk novel dihapus dari MVP. Natural sort hanya untuk komik |
| K6 | Series novel dari `belongs-to-collection` | [cek-lokal] lncrawl mengisi `belongs-to-collection` = judul novel itu sendiri, `group-position` = angka acak besar (mis. `850723`) | Abaikan metadata series OPF kalau nilainya sama dengan judul. Novel lncrawl = buku tunggal |
| K7 | "Validasi di F2: href chapter stabil?" | [cek-lokal] Href berpola `chapter_00001.xhtml` (nomor serial chapter). Stabil selama nomor chapter tidak berubah | Risiko turun jadi rendah. Tetap ada satu test regenerasi di F2 |
| K8 | JUnit5 + Robolectric | Robolectric berjalan di runner JUnit4. Proyek Android pribadi yang sudah ada juga JUnit4 | JUnit4 |
| K9 | SAF dipilih karena `MANAGE_EXTERNAL_STORAGE` ditolak Play Store | A2 = tidak ada Play Store, jadi alasannya tidak berlaku | SAF tetap dipakai (izin sempit, tahan perubahan OS), alasannya diganti |
| K10 | `java.util.zip` untuk CBZ | `ZipFile` butuh path file; lewat SAF hanya dapat stream/FD, dan `ZipInputStream` sekuensial (lompat halaman lambat) | `commons-compress` `ZipFile` di atas `FileChannel` dari `ParcelFileDescriptor`. Dependensi ini sudah ada untuk CB7 |

### 1.3 Inkonsistensi internal

| # | Masalah | Keputusan di plan ini |
|---|---|---|
| I1 | A7 bilang **Kavita saja**, tapi Komga masih muncul di A1, A3, arsitektur, F6, risiko | Semua referensi Komga dihapus. OPDS generik juga dihapus (Kavita punya API sendiri yang sudah mencakup browse + download) |
| I2 | A4 bilang **smartphone dulu**, tapi ada screenshot test tablet, uji manual tablet/foldable, double-page "landscape/tablet" | Semua item tablet dipindah ke Later |
| I3 | MVP "setelah F2" (§7, §10) vs "setelah F3" (§9) | MVP = setelah novel reader (F2) |
| I4 | §12 bilang lncrawl "versi server/web" di home server | [cek-lokal] Yang jalan sekarang: CLI `lncrawl crawl` lewat launchd skrip updater lncrawl di mesin pengembang. Home server adalah mesin lain yang belum dipasang (D2) |

### 1.4 Celah yang tidak dibahas plan lama

1. **Pengiriman EPUB ke HP.** EPUB di-generate ulang tiap hari (13 novel). MVP plan lama hanya punya "salin manual ke HP", padahal Kavita baru masuk di fase paling akhir. Artinya MVP tidak bisa dipakai harian. Solusi di D3.
2. **File diganti saat buku sedang dibuka.** Sinkronisasi folder akan menimpa EPUB yang sedang dibaca. Perlu deteksi + buka ulang di Locator yang sama.
3. **Engine PDF.** Adapter PDF Readium bergantung pada PdfiumAndroid (library native). Ada laporan [web] `.so` bawaannya tidak selaras 16 KB page size, yang crash di device Android 15+ ber-page 16 KB. Belum ada bukti Readium sudah memperbaikinya [belum]. **Gugur lewat D5** (PDF tidak dikerjakan).
4. **Bridge Kavita tidak perlu script baru.** Skrip updater lncrawl sudah menyalin artifact ke `OUTPUT_DIR`. Cukup ubah tujuan jadi `<Judul>/<Judul>.epub` (struktur yang diminta Kavita). Script hardlink `lncrawl-to-kavita` dibatalkan.
5. **macOS TCC.** Gugur: home server memakai Linux (D2), jadi masalah `com.apple.macl` tidak berlaku di sana.
6. **Kavita setelah EPUB di-generate ulang.** Apakah progress di Kavita bertahan setelah scan ulang file yang berubah, dan bagaimana app tahu harus mengunduh ulang [belum]. Dibuktikan di F5.

---

## 2. Keputusan

### 2.1 Tetap berlaku (dari plan lama)

| # | Keputusan |
|---|---|
| A1 | Konten: file lokal (EPUB, CBZ/CBR/CB7, folder gambar) + server pribadi **Kavita** |
| A2 | Pemakaian pribadi, sideload. Tidak ada Play Store |
| A3 | Sync progress hanya lewat Kavita. Tidak ada backend sendiri |
| A4 | minSdk 26, smartphone saja di v1 |
| A5 | UI Indonesia + English |
| A6 | Novel dulu, baru komik |
| A7 | Kavita saja |
| A8 | Kavita diekspos lewat Cloudflare Tunnel + Access |

### 2.2 Keputusan baru (dijawab 2026-12-19)

| # | Pertanyaan | Keputusan | Dampak ke plan |
|---|---|---|---|
| D1 | Jalur install di HP setelah developer verification | Tidak dijawab → default: `adb install -r` (kabel atau wireless debugging). Auto-update Obtainium menyusul setelah akun limited-distribution didaftarkan | F0 spike B, F7 langkah 4 |
| D2 | Lokasi home server | **Mesin lain berbasis Linux** yang akan dipasang sebagai home server (belum ada) | Menyiapkan home server jadi prasyarat F5. Sampai mesin itu ada, mesin pengembang tetap sumber EPUB. Skrip updater lncrawl ikut pindah (5.7) |
| D3 | Cara EPUB sampai ke HP sebelum Kavita siap | **Syncthing atau salin manual**, dua-duanya sah. App hanya melihat folder SAF, jadi tidak ada kode yang bergantung pada pilihan ini | F1 langkah 8 |
| D4 | Visibilitas repo | **Public**, dengan syarat tidak ada secret/kredensial/data rahasia yang terekspos | CodeQL dan SonarQube Cloud jadi gratis. Tambah kontrol kebocoran (5.8) |
| D5 | PDF | **Tidak perlu** | PDF pindah ke "Tidak akan". Celah engine PDF (1.4 no. 3) gugur |


---

## 3. Scope

| Rilis | Isi | Fase |
|---|---|---|
| **v0.1 (MVP)** | Library lokal, novel reader EPUB (tipografi, tema, TOC, bookmark, search, progress), EPUB masuk lewat Syncthing atau salin manual | F0–F2 |
| **v0.2** | Comic reader (CBZ/CBR/CB7/folder; LTR, RTL, vertical, webtoon) | F3 |
| **v0.3** | Highlight + notes, collections, tag, backup/restore | F4 |
| **v0.4** | Kavita: browse, unduh, streaming halaman komik, sync progress dua arah, Cloudflare Access | F5 |
| **v1.0** | Stats, TTS, aksesibilitas, performa | F6–F7 |
| **Later** | Layout tablet/foldable, double-page spread, crop border otomatis, tracker AniList/MAL, widget, RAR5 |
| **Tidak akan** | PDF, backend sync sendiri, Play Store, parser situs, Komga, OPDS generik, sosial, AI summary, membaca `chapters/*.zst` atau `sqlite.db` lncrawl |

---

## 4. Tech stack

Titik awal: salin kerangka proyek Android pribadi yang sudah ada (version catalog, wrapper, `ci.yml`), lalu naikkan versinya. Semua nomor versi di-pin di F0 dari rilis stabil saat itu, bukan dari dokumen ini.

| Layer | Pilihan | Catatan terhadap plan lama |
|---|---|---|
| Bahasa / build | Kotlin 2.x, AGP 9.x, Gradle 9.1+, JDK toolchain 21 | [web] AGP 9 butuh Gradle ≥ 9.1, Kotlin built-in. Mesin pengembang punya JDK 25 dan SDK platform 34/35/37; `ANDROID_HOME` belum di-set [cek-lokal] |
| UI | Jetpack Compose + Material 3, dynamic color | Tetap |
| Arsitektur | Single-activity, MVVM + StateFlow | Tetap |
| DI | Hilt | Tetap (sama dengan proyek Android pribadi yang sudah ada) |
| DB | Room | Tanpa FTS4: `LIKE` cukup untuk ribuan buku. Tambah FTS kalau search terasa lambat |
| Preferences | DataStore **Preferences** | Bukan Proto: tidak ada skema yang butuh protobuf |
| Background | WorkManager | Tetap |
| Image | Coil 3 (+ `coil-gif`) | AVIF hanya di API 31+ (decoder platform) |
| Zoom komik | telephoto `zoomable-image-coil3` | Tetap |
| EPUB | Readium Kotlin Toolkit 3.4+ (`shared`, `streamer`, `navigator`, lalu `navigator-media-tts` di F6) | Modul PDF tidak dipakai (D5) |
| Arsip | `commons-compress` (ZIP + 7z lewat `SeekableByteChannel`), `junrar` (RAR4) | `java.util.zip` diganti (K10) |
| Metadata komik | Parser `ComicInfo.xml` dengan `XmlPullParser` platform | Tetap |
| Network | OkHttp + kotlinx.serialization | **Tanpa Retrofit**: sekitar 10 endpoint Kavita, satu kelas klien |
| Navigation | Navigation Compose, type-safe routes | Tetap |
| Test | JUnit4, Turbine, Robolectric, Compose UI test | Roborazzi, Macrobenchmark, Baseline Profile ditunda ke F7 dan hanya kalau ada masalah terukur |
| Quality | ktlint, Detekt, Android Lint, CodeQL, SonarQube Cloud quality gate, gitleaks | Semua gratis untuk repo public (D4) |
| ID | `UUID.randomUUID()` | UUIDv7 dibuang: tanpa backend, urutan waktu tidak ada gunanya |

### Struktur modul

Mulai dengan **satu modul `:app`**, dipisah per package:

```
app/src/main/kotlin/<pkg>/
  data/        // Room, DataStore, repository
  source/      // local (SAF scanner), kavita (klien HTTP)
  library/     // home, library, detail, collections
  reader/novel/   // wrapper Readium + chrome
  reader/comic/   // PageProvider + pager/webtoon
  settings/
  ui/          // theme, komponen bersama
```

Pecah jadi modul Gradle hanya kalau build time mulai mengganggu. Batas package di atas sudah jadi garis potongnya.

---

## 5. Arsitektur

```mermaid
flowchart TD
    UI["Compose screens"] --> VM["ViewModel (StateFlow)"]
    VM --> REPO["Repository"]
    REPO --> DB["Room"]
    REPO --> PREF["DataStore"]
    REPO --> LOCAL["LocalSource (SAF)"]
    REPO --> KAVITA["KavitaClient (OkHttp)"]
    VM --> NOVEL["Readium EpubNavigatorFragment"]
    VM --> COMIC["PageProvider"]
    WM["WorkManager"] --> SCAN["ScanWorker"]
    WM --> DL["DownloadWorker"]
    WM --> PUSH["ProgressPushWorker"]
    SCAN --> DB
    DL --> KAVITA
    PUSH --> KAVITA
```

### 5.1 Akses file dan scan
- SAF: `ACTION_OPEN_DOCUMENT_TREE` + `takePersistableUriPermission`. Query lewat `DocumentsContract` langsung (bukan `DocumentFile`).
- Scan incremental: kunci perubahan = `documentId` + `lastModified` + `size`. Tanpa hashing konten.
- Pemicu scan: manual (pull-to-refresh), saat app ke foreground kalau scan terakhir > 15 menit, dan saat source ditambah.
- Izin dicabut atau folder hilang: source ditandai error, buku tetap tampil (abu-abu), ada tombol beri-izin-ulang. **Jangan hapus baris buku otomatis**: progress dan highlight ikut hilang.

### 5.2 Identitas buku (urutan prioritas)
1. Kavita: `kavita:<serverId>:<chapterId>`.
2. EPUB dengan `dc:identifier`: `epub:<identifier>`. Ini yang menjaga progress novel lncrawl saat file di-generate ulang (K4).
3. Lainnya (komik, EPUB tanpa identifier): `<sourceId>:<path relatif>`.

Buku lokal dan buku Kavita dengan `dc:identifier` sama dianggap **satu buku dengan dua lokasi**; progress digabung, yang terbaru menang.

### 5.3 Reader novel
- `EpubNavigatorFragment` di-embed lewat `AndroidFragment`, dibungkus **satu** composable. Chrome (top bar, bottom bar, panel Aa) adalah overlay Compose.
- Posisi = Readium `Locator` (JSON). Disimpan saat pindah halaman (debounce 2 detik) dan di `onPause`.
- File berubah di bawah reader (celah 1.4 no. 2): bandingkan `lastModified` di `onResume`; kalau beda, buka ulang publication lalu `go(locator)`. Kalau href sudah tidak ada, jatuh ke `totalProgression`.
- Preferensi tipografi = `EpubPreferences`, disimpan global dengan override per buku.

### 5.4 Reader komik
- `interface PageProvider { val pageCount: Int; fun open(index: Int): InputStream; fun close() }`
- Implementasi: `ZipPageProvider` dan `SevenZPageProvider` (commons-compress di atas `FileChannel`), `RarPageProvider` (junrar; arsip disalin ke cache dulu karena junrar butuh akses acak), `FolderPageProvider`, `KavitaPageProvider` (F5).
- Urutan halaman: natural sort nama entri, hanya ekstensi gambar, abaikan `__MACOSX` dan dotfile.
- Paged: `HorizontalPager` (`reverseLayout` untuk RTL) / `VerticalPager`. Webtoon: `LazyColumn` full-width.
- Posisi = `pageIndex` (+ offset piksel untuk webtoon).

### 5.5 Kavita
Endpoint di bawah berasal dari sumber sekunder dan ingatan [belum]. **Langkah pertama F5: cocokkan dengan Swagger instance sendiri (`/swagger`) dan pin versi Kavita.**

| Kebutuhan | Endpoint (perkiraan) |
|---|---|
| Auth | Header `x-api-key: <Auth Key>` di semua request |
| Daftar library / series | `GET /api/Library/libraries`, `POST /api/Series/v2` |
| Volume + chapter | `GET /api/Series/volumes?seriesId=` |
| Info chapter | `GET /api/Reader/chapter-info?chapterId=` |
| Halaman komik | `GET /api/Reader/image?chapterId=&page=` |
| Unduh file (EPUB / arsip) | `GET /api/Download/chapter?chapterId=` |
| Cover | `GET /api/Image/series-cover?seriesId=` |
| Baca progress | `GET /api/Reader/get-progress?chapterId=` |
| Tulis progress | `POST /api/Reader/progress` body `{libraryId, seriesId, volumeId, chapterId, pageNum, bookScrollId}` |

- **EPUB dari Kavita selalu diunduh utuh** lalu dibuka Readium dari file lokal. API `book-page` Kavita (HTML per halaman) tidak dipakai.
- Pemetaan progress novel: `pageNum` = indeks `readingOrder` dari Locator, `bookScrollId = null`. Presisi lintas device = level chapter (untuk lncrawl, satu file spine = satu chapter, jadi cukup). Locator presisi tetap disimpan lokal.
- Arah sebaliknya: kalau `pageNum` server ≠ indeks spine lokal dan server lebih baru, lompat ke awal spine tersebut.
- Quirk `pageNum = 0` (sumber saling bertentangan soal apakah record progress dibuat) [belum]: jadikan kasus contract test.
- Konflik: last-write-wins berdasarkan timestamp; kalau selisih > 1 chapter, tanya "Lanjut dari posisi terjauh?".
- Offline: progress masuk tabel antrian, di-push `ProgressPushWorker` (constraint jaringan + backoff).

### 5.6 Cloudflare Access
- Source Kavita punya daftar **custom headers** (untuk `CF-Access-Client-Id` / `CF-Access-Client-Secret`), dienkripsi Android Keystore bersama Auth Key.
- **Satu `OkHttpClient` per server** dengan interceptor header, dipakai oleh klien API, Coil, dan `DownloadWorker`. Ini yang menjamin header ikut di request gambar.
- Respons Access (redirect ke `cloudflareaccess.com` atau 403 dengan body HTML) dipetakan ke error khusus "Service token Cloudflare tidak valid/kedaluwarsa", bukan error parsing JSON.
- Server: `cloudflared` sebagai service, ingress `kavita.<domain>` → `http://localhost:5000`, token di file env `600`, tidak di-commit. Hanya Kavita yang diekspos.
- Cadangan kalau ToS CDN jadi masalah untuk streaming komik: Tailscale. Di app hanya ganti URL.

### 5.7 Home server (D2)
Mesin terpisah berbasis **Linux**, belum dipasang.

- Isi: Kavita (Docker, versi di-pin), `cloudflared`, lncrawl + skrip updater lncrawl.
- Skrip updater lncrawl saat ini terikat macOS (launchd plist, penanganan `com.apple.macl`). Di home server: launchd diganti systemd timer, logika macl tidak diperlukan, `OUTPUT_DIR` diarahkan ke library Kavita dengan struktur `<Judul>/<Judul>.epub`.
- Pindahkan direktori data lncrawl utuh (`novels/`, `sqlite.db`, `sources/`), jangan crawl ulang: UUID novel = `dc:identifier` = identitas buku di app (K4). Crawl ulang membuat UUID baru dan memutus progress serta highlight.
- Sebelum home server ada (F1–F4): mesin pengembang tetap menjalankan skrip updater lncrawl; EPUB ke HP lewat Syncthing atau salin manual (D3).
- Setelah Kavita jalan (F5): jalur utama novel = unduh dari Kavita. Folder Syncthing boleh dimatikan; buku lokal dan buku Kavita dengan identitas sama otomatis digabung (5.2).

### 5.8 Repo public (D4)
- Tidak pernah masuk repo: keystore dan password-nya, `local.properties`, `.env`, Auth Key Kavita, service token dan token tunnel Cloudflare, URL webhook, nama domain pribadi, EPUB/komik berhak cipta.
- Kontrol: `.gitignore` sejak commit pertama; GitHub secret scanning + push protection diaktifkan; job `gitleaks` di CI; cek `git diff --staged` sebelum commit.
- Signing di CI hanya dari Actions secrets, dan hanya untuk push ke `main`/tag. Workflow dari fork tidak mendapat secrets (pakai `pull_request`, bukan `pull_request_target`).
- Contoh konfigurasi memakai placeholder (`kavita.example.com`). Log dan screenshot di issue/README tidak boleh memuat URL server.
- Skrip sisi server (skrip updater lncrawl, config `cloudflared`) tetap di luar repo ini.
- Lisensi: **Apache-2.0** (diputuskan 2026-12-19). Alasan: sama dengan hampir semua dependensi (AndroidX, OkHttp, Coil, telephoto, commons-compress) dan memberi hibah paten eksplisit. MIT setara secara praktis, hanya tanpa klausul paten. GPL-3.0 tidak disarankan: `junrar` memakai lisensi UnRAR yang tidak kompatibel dengan GPL [belum, cek file LICENSE junrar], dan copyleft tidak memberi manfaat untuk app pribadi. Satu-satunya alasan memilih GPL-3.0 adalah kalau ingin memakai ulang kode Kotatsu.

---

## 6. Data model (Room)

Perubahan dari plan lama: `deletedAt` (tombstone) dibuang karena tidak ada sync buatan sendiri dan restore = timpa; `fileHash` dibuang (K4); kolom Kavita dan antrian progress ditambah.

| Tabel | Kolom |
|---|---|
| `source` | `id` PK, `kind` (LOCAL_TREE \| KAVITA), `name`, `uriOrUrl`, `secretRef` (alias Keystore), `lastScanAt`, `state` (OK \| ERROR) |
| `book` | `id` PK, `identity` UNIQUE (aturan 5.2), `type` (NOVEL \| COMIC), `format` (EPUB \| CBZ \| CBR \| CB7 \| FOLDER), `title`, `authors`, `description`, `seriesId` FK?, `seriesIndex`, `coverPath`, `readingMode` (override, nullable), `status` (UNREAD \| READING \| FINISHED), `addedAt`, `lastOpenedAt`, `metadataLocked` |
| `book_location` | `id` PK, `bookId` FK, `sourceId` FK, `uri`, `size`, `lastModified`, `remoteLibraryId`, `remoteSeriesId`, `remoteVolumeId`, `remoteChapterId`, `downloadedPath` |
| `series` | `id` PK, `name`, `type`, `readingMode` |
| `reading_progress` | `bookId` PK, `locatorJson`, `pageIndex`, `pageOffset`, `percent`, `updatedAt` |
| `progress_outbox` | `bookId` PK, `pageNum`, `updatedAt`, `attempts` |
| `bookmark` | `id` PK, `bookId` FK, `locatorJson`, `excerpt` (teks di posisi itu, nullable), `createdAt`; `pageIndex` untuk komik menyusul di F3 |
| `highlight` | `id` PK, `bookId` FK, `locatorJson`, `text`, `color`, `note`, `createdAt`, `updatedAt` |
| `collection`, `book_collection` | `id`, `name`, `sortOrder`; tabel silang |
| `tag`, `book_tag` | `id`, `name`; tabel silang |
| `reading_session` | `id` PK, `bookId` FK, `startedAt`, `endedAt`, `progressDelta` |

- `exportSchema = true`, setiap perubahan skema punya `Migration` + test `MigrationTestHelper`. Mulai dari versi 1 di F1; tabel ditambah di fase yang membutuhkannya, bukan semuanya di awal.
- `book.metadataLocked` (default false) di-set saat pengguna mengedit metadata. Selama true, scan ulang tidak menimpa `title`, `authors`, `description`, `seriesId`, `seriesIndex`, `coverPath` (buku tanpa cover tetap menerima cover hasil scan); lokasi tetap diperbarui.
- `source.id` diturunkan dari `kind` + `uriOrUrl` saat source dibuat (pengecualian dari UUID acak di §4). Folder yang dihapus lalu ditambah lagi mendapat ID yang sama, jadi identitas `<sourceId>:<path relatif>` (5.2) tetap cocok.
- Index: `source(kind, uriOrUrl)` UNIQUE, `book(identity)`, `book(lastOpenedAt)`, `book_location(sourceId, uri)`, semua FK.
- Rahasia (Auth Key, header Access) tidak pernah masuk DB atau backup; hanya `secretRef`.

---

## 7. Layar

| Layar | Isi | Fase |
|---|---|---|
| Home | Continue reading, Recently added | F1 |
| Library | Tab All / Novel / Komik, grid/list, sort, filter, search | F1 |
| Detail buku / series | Cover, metadata, progress, daftar chapter (komik), Read/Continue, edit metadata | F1, F3 |
| Sources | Folder lokal (F1), server Kavita + test koneksi (F5) | F1, F5 |
| Novel reader | Readium + overlay: progress, TOC, search, bookmark, panel Aa | F2 |
| Comic reader | Pager/webtoon + overlay: slider, mode baca, filter warna, tap zone | F3 |
| Annotations | Highlight/notes global dan per buku, filter warna, export | F4 |
| Collections | CRUD, urutkan | F4 |
| History | Timeline buku yang dibuka (query `lastOpenedAt`, bukan tabel baru) | F3 |
| Kavita browse | Library → series → chapter, unduh, status unduhan | F5 |
| Stats | Waktu baca, streak, goal harian | F6 |
| Settings | Tema, default reader, cache, backup/restore, about | F1 dst. |

Semua string lewat `strings.xml` (`values/` = English, `values-in/` = Indonesia) sejak F0, supaya A5 tidak jadi pekerjaan susulan.

---

## 8. Fase pengerjaan

Tiap fase punya milestone di https://github.com/almang45/lembar/milestones. Estimasi untuk 1 dev penuh waktu. Total sekitar **14–15 minggu**; MVP di akhir F2 (sekitar minggu ke-6).

```mermaid
flowchart LR
    F0["F0 Setup + spike<br/>1 mgg"] --> F1["F1 Library lokal<br/>1,5 mgg"]
    F1 --> F2["F2 Novel reader<br/>3 mgg · v0.1"]
    F2 --> F3["F3 Comic reader<br/>3 mgg · v0.2"]
    F3 --> F4["F4 Anotasi + backup<br/>2 mgg · v0.3"]
    F4 --> F5["F5 Kavita + sync<br/>2,5 mgg · v0.4"]
    F5 --> F6["F6 Stats + TTS<br/>1,5 mgg"]
    F6 --> F7["F7 Hardening<br/>0,5 mgg · v1.0"]
```

### F0. Setup + spike (1 minggu)
Tujuan: membuang risiko terbesar sebelum menulis fitur.

1. Repo **public** baru di folder `lembar/` (git init, remote SSH akun `almang45`, `.gitignore` Android, LICENSE, secret scanning + push protection aktif). Lihat 5.8.
2. Salin kerangka proyek Android pribadi yang sudah ada, naikkan ke AGP 9 / Gradle 9.1+ / Kotlin terbaru, set `ANDROID_HOME`, toolchain 21.
3. `applicationId` final + **signing key release** dibuat sekarang (backup offline). Mengganti keduanya nanti berarti uninstall dan kehilangan data.
4. CI GitHub Actions, action di-pin per commit SHA: `lint (ktlint, detekt, lintRelease) → test → assembleRelease → SAST (CodeQL + gitleaks + SonarQube Cloud quality gate) → upload APK`. Keystore dan token dari Actions secrets; PR dari fork build tanpa signing.
5. Logging: Timber dengan formatter JSON ke logcat + file bergulir lokal. Tanpa analytics pihak ketiga.
6. **Spike A (Readium):** buka EPUB lncrawl contoh (255 file, ~2 MB) lewat URI SAF di `EpubNavigatorFragment` dalam Compose; ganti ukuran font; simpan dan pulihkan Locator.
7. **Spike B (install):** pasang APK release ke HP sendiri lewat jalur D1. Catat langkah persisnya di README.
8. **Spike C (webtoon):** satu gambar 800×30.000 px di `LazyColumn` + telephoto, pantau memori.

**Selesai kalau:** CI hijau menghasilkan APK release bertanda tangan, APK terpasang di HP, ketiga spike punya hasil tertulis (lolos, atau gagal + rencana pengganti).

### F1. Library lokal (1,5 minggu)
1. Layar Sources: tambah/hapus folder SAF, status izin.
2. `ScanWorker` incremental (5.1) dengan notifikasi progres.
3. Metadata EPUB lewat Readium (`title`, `authors`, `description`, `dc:identifier`, cover). Series dari OPF hanya kalau nama koleksi ≠ judul (K6).
4. Metadata komik: `ComicInfo.xml`, fallback nama folder = series, nama file = chapter, natural sort.
5. Cover → thumbnail WebP di cache internal.
6. Room v1: `source`, `book`, `book_location`, `series`, `reading_progress`.
7. Home + Library (grid/list, sort, filter status/format, search `LIKE`) + Detail + edit metadata.
8. Masukkan EPUB ke HP lewat Syncthing Mac → HP atau salin manual (D3), lalu tambahkan folder itu sebagai source.

**Test:** natural sort, diff scanner (baru/berubah/hilang), aturan identitas, parser ComicInfo, migration test.
**Selesai kalau:** 13 EPUB lncrawl muncul dengan judul dan cover benar; scan ulang setelah skrip updater lncrawl jalan tidak membuat duplikat dan tidak mengubah `book.id`; 1.000 file fixture selesai di-scan < 60 detik di HP sendiri.

### F2. Novel reader (3 minggu) → v0.1
1. Wrapper Readium + chrome overlay (tap tengah untuk munculkan/sembunyikan, immersive).
2. Mode paginated dan scroll.
3. Panel Aa: font, ukuran, line height, margin, alignment, hyphenation, publisher styles on/off.
4. Tema Light / Sepia / Dark / OLED. Tema custom dan import font (TTF/OTF) dikerjakan terakhir di fase ini; boleh geser ke F4 kalau waktu habis.
5. TOC, bookmark (tabel `bookmark`), search dalam buku, indikator progres (persen, posisi chapter).
6. Simpan/pulihkan Locator; penanganan file berubah (5.3).
7. Tombol volume untuk pindah halaman, keep screen on.

**Test:** round-trip Locator, pemetaan preferensi, fixture EPUB2 / EPUB3 (ruby, gambar, RTL) / EPUB korup; satu test regenerasi: dua versi EPUB lncrawl dari novel yang sama, Locator versi lama harus valid di versi baru (K7).
**Selesai kalau:** posisi baca sama setelah ganti font, rotasi, kill app, dan setelah EPUB ditimpa Syncthing; dipakai membaca harian selama 3 hari tanpa kehilangan posisi.

### F3. Comic reader (3 minggu) → v0.2
1. `PageProvider` untuk CBZ, CB7, CBR (RAR4), folder. RAR5 → pesan error jelas + saran konversi ke CBZ.
2. Mode LTR, RTL, Vertical, Webtoon; default global + override per series.
3. Zoom/pan/double-tap, preload ±2 halaman.
4. Tap zone (3 preset dulu; editor custom ditunda), tombol volume, immersive, keep screen on.
5. Filter warna (brightness, grayscale, invert) lewat `ColorMatrix`.
6. Slider halaman, lanjut otomatis ke chapter berikutnya, mark read, *mark previous as read*, layar History.
7. Daftar chapter di detail series.

Ditunda ke Later: double-page spread, crop border otomatis, thumbnail strip (I2 dan pemangkasan scope).

**Test:** tiap `PageProvider` dengan fixture kecil (termasuk arsip korup dan entri non-gambar), urutan halaman, pemetaan RTL.
**Selesai kalau:** webtoon 800×30.000 px tidak OOM di HP sendiri; lompat ke halaman 200 dari CBZ 300 halaman < 500 ms; progress bertahan setelah app di-kill.

### F4. Anotasi, organisasi, backup (2 minggu) → v0.3
1. Highlight 4 warna + note lewat Readium Decorations; tambah Highlight dan Note ke menu seleksi yang sudah berisi Define (dictionaryapi.dev), Translate, Copy, Share (#92).
2. Layar Annotations (global + per buku), export Markdown dan JSON.
3. Collections, tag, filter library berdasarkan keduanya.
4. Backup: zip berisi salinan file database + preferensi, font impor, dan sampul, tanpa rahasia. Restore = timpa setelah konfirmasi, divalidasi versi skema.
5. Room: migrasi untuk `highlight`, `collection`, `tag`, tabel silang.

**Test:** round-trip backup → restore, export Markdown, migrasi.
**Selesai kalau:** highlight tetap di teks yang benar setelah ganti font dan setelah EPUB di-generate ulang; backup dari build lama bisa di-restore di install bersih.

### F5. Kavita + sync (2,5 minggu) → v0.4
**Prasyarat:** home server sudah terpasang dan menyala (D2). Kalau belum siap saat F4 selesai, kerjakan F6 dulu; F5 dan F6 tidak saling bergantung.

**Sisi server (dikerjakan dulu, di luar repo app, rincian di 5.7):**
1. Kavita via Docker, versi di-pin.
2. Pindahkan direktori data lncrawl + skrip updater lncrawl ke home server (systemd timer), output ke library Kavita sebagai `<Judul>/<Judul>.epub` (celah 1.4 no. 4).
3. `cloudflared` + policy Access + Service Token (5.6).
4. Buktikan: setelah EPUB di-generate ulang dan Kavita scan, progress di web Kavita masih ada (celah 1.4 no. 6).

**Sisi app:**
5. Cocokkan tabel endpoint 5.5 dengan Swagger; tulis `KavitaClient`.
6. Tambah source Kavita: URL, Auth Key, custom headers, tombol test koneksi dengan error terpisah untuk DNS / Access / Auth Key / versi.
7. Browse library → series → chapter; cover lewat Coil dengan client ber-header.
8. Unduh EPUB/arsip lewat `DownloadWorker` (antrian, resume, hanya Wi-Fi opsional). Deteksi file server berubah → tawarkan unduh ulang.
9. `KavitaPageProvider`: baca komik tanpa unduh, cache disk terbatas.
10. Sync progress dua arah (5.5): push saat reader pause/tutup, pull saat buku dibuka dan app ke foreground, `progress_outbox` untuk offline.
11. Penggabungan buku lokal + Kavita dengan identitas sama (5.2).

**Test:** logika merge/konflik (unit), pemetaan Locator ↔ `pageNum`, contract test `KavitaClient` terhadap Kavita Docker lokal (termasuk kasus `pageNum = 0`), deteksi respons Access.
**Selesai kalau:** baca di HP lewat jaringan seluler → buka web Kavita → chapter yang benar; arah sebaliknya juga; mode pesawat lalu online lagi → progress ter-push; service token salah menghasilkan pesan yang benar.

### F6. Stats + TTS (1,5 minggu)
1. `reading_session`: waktu aktif (berhenti saat idle 60 detik atau app di background), layar Stats, streak, goal harian di Home.
2. TTS lewat Readium `navigator-media-tts`: highlight kalimat aktif, notifikasi media, sleep timer.
3. Aksesibilitas: label TalkBack, target sentuh ≥ 48dp, kontras tiap tema.

**Selesai kalau:** TTS jalan dengan layar mati dan berhenti saat headphone dicabut; TalkBack bisa membuka buku dan mengganti halaman.

### F7. Hardening → v1.0 (0,5 minggu)
1. Ukur cold start dan scroll library di HP sendiri. Baseline Profile / Macrobenchmark **hanya** kalau angka buruk (cold start > 1,5 detik atau jank terlihat).
2. Aturan R8 untuk Readium/junrar diverifikasi di build release (buka EPUB, CBR, Kavita).
3. Changelog, tag versi, pengingat backup berkala.
4. Kalau mau auto-update: daftarkan akun limited-distribution, lalu Obtainium dari GitHub Releases (repo public, tanpa token).

---

## 9. Strategi testing

| Level | Cakupan |
|---|---|
| Unit (JVM) | Natural sort, diff scanner, aturan identitas, parser ComicInfo, `PageProvider`, pemetaan Locator ↔ Kavita, merge/konflik progress, backup round-trip |
| Robolectric | DAO Room, migrasi (`MigrationTestHelper`), ViewModel dengan Turbine |
| Instrumented | Readium dengan fixture EPUB, alur reader inti (buka → pindah halaman → kill → pulih) |
| Contract | `KavitaClient` terhadap Kavita Docker lokal (dijalankan manual / job CI terpisah, tidak memblokir PR) |
| Fixture | EPUB2, EPUB3 (ruby, RTL, gambar), dua versi EPUB lncrawl dari novel yang sama, CBZ + ComicInfo, CBR RAR4, CBR RAR5, CB7, webtoon panjang, arsip korup |
| Manual | HP sendiri di tiap akhir fase, mengikuti kriteria "Selesai kalau" |

Fixture berhak cipta (EPUB lncrawl asli) **tidak di-commit**; buat EPUB sintetis dengan struktur yang sama (`chapter_NNNNN.xhtml`, `dc:identifier` UUID).

---

## 10. Risiko

| Risiko | Peluang | Dampak | Mitigasi | Dibuktikan di |
|---|---|---|---|---|
| Developer verification memblokir install | Pasti (sudah berlaku) | Tidak bisa pasang | `adb install`; akun limited-distribution untuk auto-update | F0 spike B |
| Readium Fragment janggal di Compose (fokus, inset, gesture bentrok dengan overlay) | Sedang | Reader terasa rusak | Satu wrapper; spike sebelum fitur | F0 spike A |
| Highlight/Locator bergeser setelah EPUB di-generate ulang | Rendah (K7) | Anotasi salah tempat | Href serial stabil; fallback `totalProgression`; test regenerasi | F2, F4 |
| Kehilangan data lokal (highlight, progress file lokal) | Sedang | Tinggi | Backup/restore F4 + pengingat; baris buku tidak dihapus otomatis | F4 |
| API Kavita berbeda dari tabel 5.5 / berubah antar versi | Sedang | Sync rusak | Pin versi server, cocokkan Swagger dulu, contract test | F5 langkah 5 |
| Progress Kavita hilang saat file di-generate ulang | Belum diketahui | Sync novel tidak berguna | Uji di sisi server sebelum menulis kode app | F5 langkah 4 |
| OOM webtoon / gambar besar | Sedang | Crash | Subsampling telephoto, batas cache memori | F0 spike C, F3 |
| CBR RAR5 | Pasti untuk sebagian file | Tidak terbuka | Pesan jelas + saran konversi; libarchive JNI hanya kalau benar-benar perlu | F3 |
| ToS CDN Cloudflare untuk streaming komik | Rendah (1 pengguna) | Akses dibatasi | Tailscale sebagai pengganti, tanpa perubahan app | F5 |
| Rahasia bocor di repo public (Auth Key, service token, keystore, domain) | Sedang | Tinggi | Kontrol 5.8: push protection, gitleaks, secrets hanya di Actions, placeholder di contoh. Kalau bocor: rotasi dulu, baru bersihkan riwayat | Tiap fase |
| Home server belum siap saat F5 dimulai | Sedang | F5 tertunda | F6 dikerjakan dulu; novel tetap terbaca lewat folder lokal | Akhir F4 |
| UUID lncrawl berubah saat pindah ke home server | Rendah | Progress dan highlight novel terputus | Pindahkan direktori data lncrawl utuh, jangan crawl ulang (5.7) | F5 |
| Scope creep | Tinggi | Proyek mandek | Rilis per fase (v0.1 … v1.0); daftar Later dan Tidak akan di Bagian 3 | — |

Rollback: tiap rilis = APK bertag di GitHub Releases. Turun versi = pasang APK lama; karena Room tidak mendukung downgrade, **backup dibuat otomatis sebelum migrasi skema** (mulai F4) dan di-restore setelah install bersih.

---

## 11. Identitas visual

Tidak berubah dari plan lama: nama **Lembar**, seed `#3E4A89` + aksen `#C8873A`, UI Plus Jakarta Sans, font baca default Literata, adaptive + monochrome icon dua lembar bertumpuk. Dikerjakan di F0 (tema dasar) dan F2 (font baca).

---

## 12. Langkah pertama

1. Mulai F0 langkah 1–3: repo public, kerangka build, `applicationId` + signing key.
2. Tentukan jadwal pasang home server Linux (menentukan kapan F5 bisa mulai).
3. Jalankan tiga spike F0 sebelum menyentuh F1.

---

## 13. Sumber verifikasi

- Kotatsu di-archive: https://github.com/KotatsuApp/Kotatsu
- Readium Kotlin Toolkit 3.4.0: https://blog.readium.org/release-note-kotlin-toolkit-version-3-4-0/ · https://github.com/readium/kotlin-toolkit/blob/develop/CHANGELOG.md
- Readium PDF adapter: https://readium.org/kotlin-toolkit/2.4.0/guides/pdf/
- Pdfium 16 KB: https://github.com/DImuthuUpe/AndroidPdfViewer/issues/1191 · https://developer.android.com/guide/practices/page-sizes
- Developer verification: https://android-developers.googleblog.com/2026/03/android-developer-verification-rolling-out-to-all-developers.html · https://www.androidauthority.com/android-sideloading-changes-timeline-3679204/ · https://www.androidauthority.com/how-to-bypass-android-developer-verification-sideloading-rules-3718002/
- Kavita progress API: https://deepwiki.com/Kareadita/Kavita/6.1-reader-api-and-services · https://github.com/koustavdg/sutra-support/issues/61 · https://github.com/sgerner/turnleaf/pull/341
- Kavita Auth Key: https://jentic.com/apis/kavitareader.com/kavita
- junrar: https://www.github.com/junrar/junrar
- Cloudflare ToS: https://blog.cloudflare.com/updated-tos/
- telephoto: https://saket.github.io/telephoto/zoomableimage
- AGP 9: https://developer.android.com/build/releases/agp-9-0-0-release-notes
- CodeQL repo private: https://docs.github.com/en/code-security/reference/code-scanning/troubleshoot-analysis-errors/private-repository-enablement
- lncrawl: https://github.com/lncrawl/lightnovel-crawler
