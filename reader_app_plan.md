# Plan: Android Reader App (Novel + Comic)

Nama app: **Lembar** (lihat Bagian 11). Satu app untuk novel dan komik. Gaya library dan reader novel mengacu ke BookFusion, gaya reader komik mengacu ke Kotatsu.

> [!IMPORTANT]
> **Status Kotatsu (per Nov 2025):** repo resmi `KotatsuApp/Kotatsu`, `kotatsu-parsers`, dan `kotatsu-syncserver` sudah di-*archive* (read-only) setelah ada tekanan legal dari Kakao Entertainment. Karena itu, plan ini **tidak** mem-fork Kotatsu. App dibangun dari nol. Ide UX boleh diambil dari Kotatsu, tapi tanpa menyalin kodenya (kodenya GPL-3.0) dan tanpa parser situs bajakan.

---

## 1. Keputusan (sudah dikonfirmasi)

| # | Keputusan |
|---|---|
| A1 | Konten: **file lokal** (EPUB, PDF, CBZ/CBR/CB7, folder gambar, termasuk output EPUB `lncrawl`) + **server pribadi** (OPDS, Komga, Kavita) |
| A2 | **Pemakaian pribadi**, sideload APK. Tidak ada Play Store |
| A3 | **Sync hanya lewat Komga/Kavita**. Tidak ada backend sendiri |
| A4 | minSdk 26, **smartphone dulu**. Tablet/foldable di luar scope v1 |
| A5 | UI **Indonesia + English** |
| A6 | Urutan reader: **novel dulu**, baru komik |
| A7 | Server: **Kavita saja** (tanpa Komga) |
| A8 | lncrawl + Kavita jalan di **home server**, Kavita diekspos lewat **Cloudflare Tunnel + Cloudflare Access** |

---

## 2. Fitur yang diambil dari referensi

### Dari BookFusion (novel)
- Bookshelf grid/list dengan cover besar, **Collections** (shelf custom), tag, dan grouping berdasarkan series
- Bagian *Continue reading* di Home
- Kustomisasi tipografi: font (termasuk import font sendiri), ukuran, line height, margin, alignment, hyphenation
- Tema Light, Sepia, Dark, OLED Black, plus tema custom
- Mode **paginated** dan **scroll**
- **Highlight** multi-warna dengan **notes**, halaman Annotations per buku, export ke Markdown/JSON
- Bookmark, TOC, search full-text di dalam buku
- Dictionary/translate lewat intent `PROCESS_TEXT`, yang diteruskan ke app kamus atau Google Translate yang sudah terpasang
- Text-to-Speech dengan highlight kalimat yang sedang dibaca
- Statistik baca: waktu, halaman, streak, goal harian
- Edit metadata (judul, author, series, nomor urut, cover)
- Sync progress lintas device, khusus konten dari Komga/Kavita

### Dari Kotatsu (komik)
- Mode baca **LTR**, **RTL (manga)**, **Vertical**, dan **Webtoon (continuous scroll)**, bisa diatur per series
- **Tap zones** yang bisa dikonfigurasi, navigasi tombol volume
- Zoom/pan dengan subsampling, double-tap zoom
- **Double page spread** di landscape/tablet, crop border otomatis
- Color filter (brightness, contrast, grayscale, invert), keep screen on
- Preload halaman berikutnya, slider halaman, thumbnail strip
- Daftar chapter per series, tanda read/unread, *mark previous as read*
- **History**, **Favorites dengan kategori**, shelf *Continue reading*
- Material You (dynamic color)
- *(Opsional, fase akhir)* tracker AniList/MyAnimeList

---

## 3. Tech Stack

| Layer | Pilihan | Alasan |
|---|---|---|
| Bahasa | Kotlin 2.x | Standar Android |
| UI | Jetpack Compose + Material 3 | Dynamic color, adaptive layout |
| Arsitektur | Single-activity, MVVM + UDF (StateFlow) | Pola standar, mudah dites |
| DI | Hilt | — |
| DB | Room (+ FTS4 untuk search library) | Relasi, migration, Flow |
| Preferences | DataStore (Proto) | Pengganti SharedPreferences yang type-safe |
| Background | WorkManager | Scan library, generate cover, sync |
| Image | Coil 3 | Cover dan thumbnail |
| Zoom komik | `telephoto` (saket) `ZoomableImage` + subsampling | Gambar webtoon besar tidak OOM |
| EPUB/PDF engine | **Readium Kotlin Toolkit** (BSD-3) | EPUB2/3, PDF, Locator API, Decorations untuk highlight, TTS module, OPDS parser |
| Arsip komik | `java.util.zip` (CBZ), `junrar` (CBR, hanya RAR4), Apache `commons-compress` (CB7) | Lihat Risiko soal RAR5 |
| Metadata komik | Parser `ComicInfo.xml` (custom, kecil) | Standar de facto CBZ |
| Network | OkHttp + Kotlinx Serialization (+ Retrofit untuk Komga/Kavita API) | — |
| Navigation | Navigation Compose (type-safe routes) | — |
| Testing | JUnit5, Turbine, Robolectric, Compose UI test, Roborazzi (screenshot), Macrobenchmark | — |
| Lint/Quality | ktlint/Spotless, Detekt, Android Lint, SonarQube | Sesuai standar kamu |

### Struktur modul (dibuat seminimal mungkin dulu)
```
:app                  // nav host, DI root, theme
:core                 // model, database, datastore, designsystem, util
:reader-novel         // wrapper Readium + UI reader novel
:reader-comic         // archive provider + UI reader komik
```
> Modul baru dipecah hanya kalau build time atau batas ownership mulai jadi masalah, bukan dari awal.

---

## 4. Arsitektur

```mermaid
flowchart TD
    UI["Compose Screens"] --> VM["ViewModels (StateFlow)"]
    VM --> REPO["Repositories"]
    REPO --> DB["Room DB"]
    REPO --> DS["DataStore Prefs"]
    REPO --> SRC["Content Sources"]
    SRC --> LOCAL["Local SAF Provider"]
    SRC --> OPDS["OPDS Client"]
    SRC --> KOMGA["Komga / Kavita API"]
    VM --> NOVEL["Readium Navigator (EPUB/PDF)"]
    VM --> COMIC["Comic Page Provider (CBZ/CBR/CB7/Folder)"]
    WM["WorkManager"] --> SCAN["Library Scanner"]
    WM --> SYNC["Progress Sync Worker"]
    SCAN --> DB
    SYNC --> DB
    SYNC --> KOMGA
```

### Akses file
- Memakai **Storage Access Framework**: user memilih folder lewat `ACTION_OPEN_DOCUMENT_TREE`, lalu app menyimpan izinnya dengan `takePersistableUriPermission`.
- **Tidak** memakai `MANAGE_EXTERNAL_STORAGE`, karena permission ini ditolak Play Store untuk reader app.
- Scanner melakukan query `DocumentsContract` secara langsung, bukan lewat `DocumentFile`. `DocumentFile` sangat lambat untuk library ribuan file.
- Scan bersifat incremental: perbandingan `lastModified` + size, hash (xxHash dari 64KB pertama + size) untuk deteksi duplikat dan file yang dipindah.

### Reader novel
- Readium `EpubNavigatorFragment` di-embed ke Compose (`AndroidFragment` / `AndroidView`). Navigator ini belum native Compose, jadi chrome reader (top bar, bottom bar, panel setting) dibangun dengan Compose overlay di atasnya.
- Posisi baca disimpan sebagai **Readium `Locator` (JSON)**, yang stabil walaupun font atau ukuran layar berubah.
- Highlight memakai Decorations API. Pilihan teks memunculkan custom action mode: Highlight, Note, Copy, Define, Translate, Share.
- Preferences memakai Readium `EpubPreferences`, yang dipetakan ke UI setting ala BookFusion.

### Reader komik
- Satu interface `PageProvider`: `pageCount`, `openPage(i): InputStream`, `metadata`. Ada implementasi `ZipPageProvider`, `RarPageProvider`, `SevenZPageProvider`, `FolderPageProvider`, dan `RemotePageProvider` (Komga/Kavita).
- Mode Paged memakai `HorizontalPager` (dengan `reverseLayout` untuk RTL) atau `VerticalPager`.
- Mode Webtoon memakai `LazyColumn` dengan gambar full-width, plus subsampling untuk gambar yang sangat tinggi.
- Preload N halaman di depan dan belakang, disimpan di cache disk (kunci: `bookId+page`).
- Posisi baca disimpan sebagai `pageIndex` + offset (untuk webtoon).

---

## 5. Data Model (Room)

```mermaid
erDiagram
    BOOK ||--o| READING_PROGRESS : has
    BOOK ||--o{ HIGHLIGHT : has
    BOOK ||--o{ BOOKMARK : has
    BOOK ||--o{ READING_SESSION : logs
    BOOK }o--o{ COLLECTION : in
    BOOK }o--o| SERIES : belongs
    BOOK }o--o{ TAG : tagged
    SOURCE ||--o{ BOOK : provides

    BOOK {
        string id PK
        string type "NOVEL | COMIC"
        string format "EPUB | PDF | CBZ | CBR | CB7 | FOLDER"
        string title
        string authors
        string seriesId FK
        float seriesIndex
        string sourceId FK
        string uri
        string fileHash
        string coverPath
        string readingMode "per-book override"
        long addedAt
        long lastOpenedAt
        string status "UNREAD | READING | FINISHED"
    }
    READING_PROGRESS {
        string bookId PK
        string locatorJson
        int pageIndex
        float percent
        long updatedAt
    }
    HIGHLIGHT {
        string id PK
        string bookId FK
        string locatorJson
        string text
        string color
        string note
        long createdAt
        long updatedAt
        long deletedAt "tombstone untuk sync"
    }
    BOOKMARK {
        string id PK
        string bookId FK
        string locatorJson
        string label
        long updatedAt
        long deletedAt
    }
    READING_SESSION {
        string id PK
        string bookId FK
        long startedAt
        long endedAt
        float progressDelta
    }
    COLLECTION {
        string id PK
        string name
        int sortOrder
    }
    SERIES {
        string id PK
        string name
        string type
    }
    SOURCE {
        string id PK
        string kind "LOCAL_TREE | OPDS | KOMGA | KAVITA"
        string uriOrUrl
        string credentialRef "Android Keystore alias"
    }
```

- Semua ID memakai **UUIDv7**, dibuat di client.
- **Identitas buku** ditentukan berurutan: (1) `dc:identifier` OPF + path relatif terhadap source, (2) path relatif, (3) `fileHash`. Tujuannya supaya EPUB `lncrawl` yang di-generate ulang (hash berubah) tetap dikenali sebagai buku yang sama, sehingga progress dan highlight tidak hilang.
- Untuk buku dari Komga/Kavita, simpan `remoteId` + `progressUpdatedAt` supaya bisa sync progress dua arah dengan last-write-wins.
- Kolom `updatedAt` + `deletedAt` tetap ada. Biayanya kecil, dan dibutuhkan untuk merge saat backup/restore.
- Kredensial server (Komga/Kavita/OPDS) dienkripsi dengan **Android Keystore**, tidak disimpan plaintext di DB.

---

## 6. Screens

| Screen | Isi |
|---|---|
| **Home** | Continue reading (carousel cover besar), Recently added, goal harian |
| **Library** | Tab All / Novels / Comics, grid/list, sort (title, added, last read, progress), filter (status, format, tag, collection), search (FTS) |
| **Series / Book Detail** | Cover, metadata, deskripsi, progress, daftar chapter/volume (komik), tombol Read/Continue, edit metadata |
| **Novel Reader** | Konten Readium + overlay: progress, TOC, search, bookmarks, panel Aa (tipografi/tema), TTS controls |
| **Comic Reader** | Pager/webtoon + overlay: slider halaman, thumbnail strip, mode baca, color filter, tap-zone config |
| **Annotations** | Semua highlight/notes (global dan per buku), filter warna, export |
| **Collections** | CRUD collection, drag-reorder |
| **History** | Timeline buku/chapter yang dibuka |
| **Stats** | Waktu baca per hari/minggu, streak, buku selesai |
| **Sources** | Folder lokal, server OPDS/Komga/Kavita (tambah, test koneksi, browse) |
| **Settings** | Tampilan (tema, dynamic color), reader default, storage/cache, backup/restore, sync, about |

Layout hanya untuk smartphone (portrait + landscape). Adaptive layout tablet ditunda.

---

## 7. Fase Pengerjaan

Estimasi di bawah dihitung untuk **1 dev full-time**. Kalau dikerjakan bersama aku, bagian coding bisa lebih cepat. Bottleneck-nya ada di testing di device nyata dan keputusan UX.

```mermaid
flowchart LR
    P0["F0 Setup<br/>1 mgg"] --> P1["F1 Library<br/>2 mgg"]
    P1 --> P2["F2 Novel Reader<br/>3-4 mgg"]
    P2 --> P3["F3 Comic Reader<br/>3 mgg"]
    P3 --> P4["F4 Organisasi & Anotasi<br/>2 mgg"]
    P4 --> P5["F5 Stats, TTS, Polish<br/>1-2 mgg"]
    P5 --> P6["F6 OPDS/Komga/Kavita + Sync<br/>2-3 mgg"]
    P6 --> P7["F7 Rilis Pribadi<br/>2-3 hari"]
```

Total sekitar 15–17 minggu. **MVP yang sudah bisa dipakai sehari-hari selesai setelah F2 (novel reader)**, sekitar 6–7 minggu.

### F0. Setup proyek (1 minggu)
- Gradle version catalog, modul dasar, Hilt, Room, Compose theme (Material 3 + dynamic color)
- Build types `debug`/`release`, R8, signing dari CI secret
- GitHub Actions dengan action di-pin per commit SHA: **lint → test → build → SAST (CodeQL + SonarQube quality gate) → artifact APK**
- Detekt, ktlint, Android Lint (warnings as errors pada rule kritis)
- Crash/log: Timber + structured logging lokal (tanpa analytics pihak ketiga, default privacy-first)
- **Done:** app kosong ter-build di CI, dan APK release bisa di-install.

### F1. Library core (2 minggu)
- Tambah folder lewat SAF, scan via WorkManager (incremental, progress notification)
- Ekstraksi metadata: EPUB (OPF via Readium), PDF (info dict), CBZ (`ComicInfo.xml`, fallback ke nama folder/file)
- Grouping series berlaku untuk **novel dan komik**: folder = series, file = volume/chapter, natural sort (`Vol 2` < `Vol 10`, `c1-100` < `c101-200`). Ini menangani output `lncrawl` yang memecah satu novel jadi beberapa EPUB
- Metadata series dari OPF (`belongs-to-collection` / `calibre:series`) diprioritaskan di atas nama folder
- Re-scan mengenali EPUB yang di-generate ulang memakai aturan identitas di Bagian 5
- Generate cover dan thumbnail ke cache internal
- Library screen: grid/list, sort, filter, search FTS, tab Novel/Comic
- Book detail + edit metadata
- **Done:** folder berisi 1.000+ file selesai di-scan dalam < 60 detik di device mid-range, dan scroll library lancar tanpa jank.

### F2. Novel reader (3–4 minggu) — MVP
- Integrasi Readium (EPUB2/3, PDF), Compose overlay chrome
- Paginated dan scroll mode, panel Aa: font, ukuran, line height, margin, alignment, hyphenation, publisher styles on/off
- Tema Light/Sepia/Dark/OLED/custom, import font (TTF/OTF)
- TOC, bookmark, search in-book, progress (persen, "x menit tersisa di bab ini")
- Simpan progress berbasis Locator
- Tombol "Volume berikutnya" di akhir EPUB, mengikuti urutan series dari F1 (penting untuk output `lncrawl` yang terpecah)
- **Done:** posisi baca tetap sama setelah ganti font/ukuran/rotasi, EPUB 3 dengan CSS kompleks (furigana/ruby, gambar) ter-render benar, dan novel `lncrawl` multi-file bisa dibaca bersambung.

### F3. Comic reader (3 minggu)
- `PageProvider` untuk CBZ, CBR (RAR4), CB7, folder gambar; format JPEG/PNG/WebP/AVIF/GIF
- Mode LTR, RTL, Vertical, Webtoon, plus override per series
- Zoom/pan/double-tap (telephoto), preload, disk cache
- Tap zones (preset + custom), tombol volume, fullscreen immersive, keep screen on
- Double-page spread di landscape, crop border, color filter
- Slider + thumbnail strip, auto lanjut ke chapter berikutnya
- Simpan progress per halaman, mark read, History
- **Done:** webtoon berukuran 800×30.000 px tidak OOM, page turn < 16ms frame time (diukur dengan Macrobenchmark), dan progress tersimpan setelah app di-kill.

### F4. Organisasi & anotasi (2 minggu)
- Highlight 4–6 warna + notes, edit/hapus, tap highlight untuk membuka note
- Halaman Annotations (global dan per buku), export Markdown/JSON
- Collections, tag, series view, Favorites dengan kategori untuk komik
- Action `Define` / `Translate` via `PROCESS_TEXT`
- Backup/restore lokal (zip berisi DB export JSON + settings)
- **Done:** highlight bertahan setelah reflow, dan backup bisa di-restore di device lain.

### F5. Stats, TTS, polish (1–2 minggu)
- Reading sessions: hitung waktu aktif (pause saat idle atau app di background), halaman Stats, streak, goal harian
- TTS via Readium `navigator-media-tts` (Android TTS engine), highlight kalimat aktif, media notification, sleep timer
- Animasi transisi cover ke reader
- Accessibility: TalkBack labels, touch target ≥ 48dp, kontras tema
- Baseline Profile untuk startup dan scroll
- **Done:** cold start < 1 detik di device mid-range, dan TalkBack bisa dipakai di library + reader.

### F6. Server pribadi + sync (2–3 minggu)
- Client OPDS 1.2/2.0 (parser Readium): browse, search, download ke library
- Komga & Kavita: login, browse series, **streaming halaman** tanpa download, sync progress dua arah via API mereka
- Mode offline: download chapter/buku, antrian download via WorkManager
- **Sync progress:** push saat reader ditutup atau di-pause, pull saat app ke foreground dan saat buku dibuka. Konflik diselesaikan last-write-wins, dengan prompt "Lanjut dari posisi terjauh?" kalau selisihnya besar. Progress yang dibuat saat offline masuk antrian dan di-push ulang (WorkManager + backoff)
- Novel EPUB: Kavita menyimpan progress per halaman/chapter, bukan Locator CFI. Simpan Locator lokal dan petakan ke chapter + persen saat push. Presisi lintas device di level chapter + persen, dan itu cukup
- **Done:** bisa membaca series dari Komga/Kavita tanpa download, progress terlihat di web UI-nya, dan membaca di HP lalu membuka web Kavita langsung lanjut di chapter yang benar.

> [!NOTE]
> **Batas sync:** progress dari file lokal murni (bukan dari Komga/Kavita) dan semua **highlight/notes** tidak di-sync. Data ini disimpan di device dan diamankan lewat backup/restore di F4. Kalau nanti butuh sync untuk novel `lncrawl`, cara paling murah adalah memasukkan folder output-nya ke library Kavita, sehingga novelnya ikut sync progress.

### F7. Rilis pribadi (2–3 hari)
- Signing key release disimpan di luar repo (CI secret + backup offline)
- Versioning + changelog, ProGuard rules untuk Readium/junrar
- Build release APK dari GitHub Actions (repo private), install via `adb install` atau file APK
- Opsional: pakai Obtainium untuk auto-update dari GitHub Releases private

---

## 8. Strategi Testing

| Level | Cakupan |
|---|---|
| Unit | Parser ComicInfo, natural sort, `PageProvider`, scanner diff logic, sync merge/conflict logic, mapping Locator |
| Integration | Room DAO + migration tests (`MigrationTestHelper`), Readium dengan fixture EPUB/PDF |
| UI | Compose UI tests untuk library, reader controls, settings |
| Screenshot | Roborazzi untuk tema Light/Dark/Sepia, phone/tablet |
| Performance | Macrobenchmark: cold start, library scroll, comic page turn, webtoon scroll |
| Fixtures | Set file uji: EPUB2, EPUB3 (ruby, RTL, gambar), PDF besar, CBZ dengan ComicInfo, CBR RAR4, webtoon panjang, file korup |
| Manual | Minimal 3 device: low-end (3GB RAM), mid-range, tablet/foldable |

---

## 9. Risiko & Mitigasi

| Risiko | Dampak | Mitigasi |
|---|---|---|
| **Sumber online / parser situs** (alasan Kotatsu ditutup) | Takedown, akun developer di-ban | Tidak ada parser bawaan. Hanya file lokal + server milik user (OPDS/Komga/Kavita) |
| **Android developer verification** (Google mewajibkan app sideload berasal dari developer terverifikasi, rollout bertahap mulai 2026) | Install APK biasa di HP sendiri mungkin diblokir | Untuk pemakaian pribadi: `adb install` atau jalur akun hobbyist/limited-distribution dari Google. Cek aturan terbaru sebelum F7 |
| Highlight & progress file lokal tidak ter-sync | Data hilang kalau HP ganti/rusak | Backup/restore (F4) + pengingat backup berkala. Konten penting simpan di Kavita |
| Kavita/Komga API berubah antar versi | Sync atau browse rusak | Pin versi server yang didukung, contract test terhadap instance Docker lokal |
| CBR **RAR5** tidak didukung `junrar` | Sebagian file CBR gagal dibuka | Tampilkan error yang jelas + saran konversi ke CBZ. Opsi lanjutan: libarchive via JNI (menambah ukuran APK dan kompleksitas) |
| Readium Navigator berbasis View/Fragment | Integrasi dengan Compose agak janggal | Batasi ke satu wrapper composable, chrome dibuat di Compose overlay |
| OOM pada gambar webtoon/PDF besar | Crash | Subsampling, `inSampleSize`, batas cache memori, uji di device 3GB |
| SAF lambat untuk library besar | Scan lama | Query `DocumentsContract` langsung, incremental scan, index di Room |
| Perubahan scoped storage / kebijakan OS | Akses folder hilang | Persistable URI + deteksi izin yang dicabut, dengan UI untuk re-grant |
| Scope creep (menyamai 2 app matang sekaligus) | Proyek tidak selesai | Rilis setelah F3 sebagai MVP yang sudah bisa dipakai, sisanya iteratif |

---

## 10. MVP vs Later

**MVP (F0–F2, sekitar 6–7 minggu):** library lokal (termasuk output `lncrawl`), novel reader dengan tipografi dan tema, progress tersimpan.

**v0.2 (F3):** comic reader lengkap.

**v1.0 (F4–F7):** highlight/notes, collections, stats, TTS, OPDS/Komga/Kavita + sync progress.

**Later (opsional):** tracker AniList/MAL, widget "continue reading", layout tablet.

**Sengaja tidak dimasukkan:** backend sync sendiri, Play Store, toko buku/marketplace, social/sharing, cloud upload file buku, parser situs manga, AI summary.

---

## 11. Nama & Identitas Visual

**Lembar** artinya lembar/halaman. Nama ini pendek, cocok untuk novel maupun komik, dan mudah diucapkan dalam bahasa Indonesia maupun Inggris.

- **Icon:** dua lembar yang bertumpuk. Lembar depan berisi garis teks (novel), lembar belakang yang sedikit miring berisi grid panel (komik). Bentuk adaptive icon + monochrome icon untuk themed icons di Android 13+
- **Warna:** seed Material 3 `#3E4A89` (ink indigo) + aksen `#C8873A` (amber halaman tua). Dynamic color tetap aktif secara default, dan palet ini dipakai sebagai fallback dan untuk tema Sepia
- **Font UI:** Plus Jakarta Sans (dibuat oleh Tokotype, studio Indonesia, open license)
- **Font baca default:** Literata (dirancang Google untuk Play Books), dengan opsi tambahan Merriweather, Atkinson Hyperlegible, dan font import user
- **Nada UI:** tenang dan dominan cover. Chrome reader hilang total saat membaca, dan muncul dengan satu tap

---

## 12. Integrasi lncrawl (berdasarkan output aktual)

lncrawl yang kamu pakai adalah **versi server/web** (multi-user, job queue, metadata di `sqlite.db` dengan migrasi Alembic). Layout per novel:

```
novels/<uuid>/
  artifacts/<Judul>.epub   # satu EPUB per novel, di-generate ulang saat ada chapter baru
  chapters/000001.zst ...  # konten chapter, terkompresi zstd (format internal)
  cover.jpg
  images/                  # gambar di dalam chapter (opsional)
```

**Keputusan:**
- **Sumber utama: `artifacts/*.epub`.** Format standar, langsung dibaca Readium. Judul diambil dari OPF, dengan nama file sebagai fallback.
- **Identitas buku = `<uuid>` folder novel.** Ini stabil saat EPUB di-generate ulang, jadi progress dan highlight tetap aman. Aturan identitas di Bagian 5 mendapat prioritas baru di posisi teratas: pola path `novels/<uuid>/artifacts/*.epub` → `lncrawl:<uuid>`.
- **Tidak membaca `chapters/*.zst` atau `sqlite.db` secara langsung.** Keduanya format internal lncrawl, dan skema DB bisa berubah antar versi (lihat tabel `alembic_version`). Provider JSON/incremental dibatalkan.
- **Validasi di F2:** pastikan href chapter di EPUB tetap sama setelah di-generate ulang (bandingkan dua versi EPUB novel yang sama). Kalau href berubah, Locator dipetakan ulang berdasarkan judul chapter + progression.

**Jembatan ke Kavita (F6):** folder bernama UUID dan subfolder `artifacts/` tidak cocok dengan struktur yang diharapkan Kavita. Solusinya script kecil `lncrawl-to-kavita` yang dijalankan via cron/systemd timer di home server setelah crawl:
- Untuk setiap `novels/<uuid>/artifacts/*.epub`, buat **hardlink** ke `<kavita-library>/<Judul>/<Judul>.epub` dan salin `cover.jpg`. Hardlink dipakai karena symlink sering putus di dalam container Docker, dan hardlink tidak memakan ruang disk tambahan (syarat: berada di filesystem yang sama).
- Idempotent: lewati file yang inode-nya sudah sama, dan hapus entri yang novelnya sudah dihapus dari lncrawl.
- Sanitasi nama folder (`/`, `:`, karakter ilegal) dan tangani judul duplikat dengan suffix UUID pendek.

```mermaid
flowchart LR
    LN["lncrawl server"] --> ART["novels/uuid/artifacts/*.epub"]
    ART --> BR["lncrawl-to-kavita (cron)"]
    BR --> KL["Kavita library/Judul/Judul.epub"]
    KL --> KV["Kavita"]
    KV --> APP["Lembar (browse, baca, sync progress)"]
    ART -.-> |"opsional: salin manual ke HP"| APP
```

> [!NOTE]
> lncrawl server punya tabel `read_history` sendiri. Lembar tidak sync ke sana. Sumber kebenaran progress adalah Kavita, supaya hanya ada satu jalur sync.

---

## 13. Akses Remote: Cloudflare Tunnel

```mermaid
flowchart LR
    APP["Lembar (HP)"] -->|"HTTPS + CF-Access headers + Kavita JWT"| CF["Cloudflare Edge + Access"]
    CF --> T["cloudflared (home server)"]
    T --> KV["Kavita :5000"]
    LN["lncrawl"] -.->|"LAN only"| T
```

- **Hanya Kavita yang diekspos.** lncrawl tetap di LAN, karena ia punya akun user dan antrian job yang tidak perlu terbuka ke internet.
- **Cloudflare Access di depan Kavita:**
  - Browser: policy email OTP / Google login.
  - App Lembar: **Service Token** (`CF-Access-Client-Id` + `CF-Access-Client-Secret`), dikirim sebagai header di setiap request. Login Access interaktif tidak bisa dilakukan dari OkHttp, jadi service token adalah jalur resminya.
- **Dua lapis auth:** Access di edge, lalu login Kavita (JWT) di aplikasi. Kalau salah satu bocor, yang lain masih menahan.
- **Dampak ke app (F6):**
  - Konfigurasi server mendukung **custom headers**, dan nilainya dienkripsi dengan Android Keystore.
  - Deteksi respons Access (redirect ke halaman login / 403) lalu tampilkan error "Service token Cloudflare tidak valid/kedaluwarsa", jangan sampai error itu dikira error parsing.
  - Header Access juga harus ikut dikirim di request gambar (Coil) dan request streaming halaman, bukan hanya di request API.
- **Setup di server:** `cloudflared` sebagai service (systemd atau container) dengan config ingress `kavita.<domain>` → `http://localhost:5000`. Token tunnel disimpan di file env dengan permission `600`, tidak di-commit.

> [!WARNING]
> **Batas Cloudflare:** ToS Cloudflare membatasi penggunaan CDN untuk menyajikan konten media berat. Trafik EPUB untuk satu orang aman, tapi streaming komik (banyak gambar besar) termasuk area abu-abu. Kalau nanti bermasalah, alternatifnya **Tailscale** (tanpa ekspos publik, tanpa batas ToS). Di sisi app tidak perlu perubahan, cukup ganti URL server.
