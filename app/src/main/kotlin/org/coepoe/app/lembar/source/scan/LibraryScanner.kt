package org.coepoe.app.lembar.source.scan

import androidx.core.net.toUri
import androidx.room3.withWriteTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.coepoe.app.lembar.book.localBookIdentity
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.epub.EpubMetadataReader
import org.coepoe.app.lembar.epub.EpubReadResult
import org.coepoe.app.lembar.source.FolderListing
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.source.comic.ComicInfoReader
import org.coepoe.app.lembar.source.comic.readComicMetadata
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

private const val STALE_AFTER_MS = 15 * 60 * 1000L

/** Counts of files; the reason of each failure is in the log. */
data class ScanReport(
    val stored: Int = 0,
    val failed: Int = 0,
    val missing: Int = 0,
) {
    operator fun plus(other: ScanReport) =
        ScanReport(stored + other.stored, failed + other.failed, missing + other.missing)
}

/**
 * Brings the library in line with the local folders, reading only new and changed files. Files are read one at a
 * time, because a single cover can take tens of megabytes. Each file is stored on its own, so an interrupted scan
 * continues where it stopped.
 */
class LibraryScanner
    @Inject
    constructor(
        private val db: LembarDatabase,
        private val folders: LocalFolders,
        private val epubReader: EpubMetadataReader,
        private val comicInfoReader: ComicInfoReader,
        private val covers: CoverStore,
    ) {
        /**
         * With [staleOnly], skips the sources scanned in the last 15 minutes. Sources in error are tried too: their
         * folder may be back.
         */
        suspend fun scan(
            staleOnly: Boolean,
            onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        ): ScanReport =
            db
                .sourceDao()
                .observeAll()
                .first()
                .filter { it.kind == SourceKind.LOCAL_TREE }
                .filter { !staleOnly || it.isStale() }
                .fold(ScanReport()) { report, source -> report + scanSource(source, onProgress) }

        // A last scan in the future means the clock was set back.
        private fun SourceEntity.isStale() =
            lastScanAt == null || System.currentTimeMillis() - lastScanAt !in 0..STALE_AFTER_MS

        private suspend fun scanSource(
            source: SourceEntity,
            onProgress: (done: Int, total: Int) -> Unit,
        ): ScanReport {
            val listing = folders.listBooks(source.uriOrUrl.toUri())
            if (listing != null && source.state == SourceState.ERROR) {
                db.sourceDao().setState(source.id, SourceState.OK)
            }
            val report = listing?.let { update(source, it, onProgress) }
            if (report == null) db.sourceDao().setState(source.id, SourceState.ERROR)
            return report ?: ScanReport()
        }

        /** Null when the folder became unreachable on the way. */
        private suspend fun update(
            source: SourceEntity,
            listing: FolderListing,
            onProgress: (done: Int, total: Int) -> Unit,
        ): ScanReport? {
            val ignored = db.bookLocationDao().ignoredUris(source.id).toSet()
            val diff = diff(db.bookLocationDao().forSource(source.id), listing.files.filter { it.uri !in ignored })
            var failed = 0
            diff.changed.forEachIndexed { index, file ->
                onProgress(index, diff.changed.size)
                val outcome = tryStore(source, file)
                if (outcome == StoreOutcome.FAILED) failed++
                // Without this check a lost folder would fail every remaining file one by one.
                if (outcome != StoreOutcome.STORED && folders.findName(source.uriOrUrl.toUri()) == null) return null
            }
            // An incomplete listing proves no file missing, and leaves the source due for another scan.
            val missing = if (listing.complete) diff.missing else emptyList()
            // Only the location goes: the book stays, with its progress (PLAN.md 5.1).
            db.bookLocationDao().delete(missing)
            if (listing.complete) db.sourceDao().setLastScanAt(source.id, System.currentTimeMillis())
            return ScanReport(diff.changed.size - failed, failed, missing.size)
        }

        /**
         * Whatever a damaged file triggers in a parser or provider must not stop the scan. A failed file keeps its
         * old size and time in the database, so the next scan tries it again.
         */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun tryStore(
            source: SourceEntity,
            file: ScannedFile,
        ): StoreOutcome =
            try {
                val scanned = if (file.format == BookFormat.EPUB) readEpub(source, file) else readComic(source, file)
                store(source, file, scanned)
                if (scanned.coverFailed) StoreOutcome.STORED_COVER_UNREAD else StoreOutcome.STORED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure(file, e)
                StoreOutcome.FAILED
            } catch (e: OutOfMemoryError) {
                // Parsing one oversized file; its memory is free again here.
                logFailure(file, e)
                StoreOutcome.FAILED
            }

        private fun logFailure(
            file: ScannedFile,
            error: Throwable,
        ) {
            // Hashed: a URI holds folder and file names.
            val id = UUID.nameUUIDFromBytes(file.uri.toByteArray())
            Timber.w("scan failed for file %s: %s", id, error.javaClass.simpleName)
        }

        private suspend fun store(
            source: SourceEntity,
            file: ScannedFile,
            scanned: ScannedBook,
        ) {
            var coverFailed = scanned.coverFailed
            val coverPath =
                try {
                    covers.save(scanned.book.identity, scanned.cover)
                } catch (e: IOException) {
                    logFailure(file, e)
                    coverFailed = true
                    null
                } catch (e: OutOfMemoryError) {
                    logFailure(file, e)
                    coverFailed = true
                    null
                }
            val book = scanned.book.copy(coverPath = coverPath)
            val unusedCovers =
                db.withWriteTransaction {
                    val replaced = db.bookLocationDao().forUri(source.id, file.uri)?.let { db.bookDao().get(it.bookId) }
                    val existing = db.bookDao().findByIdentity(book.identity)
                    // Its book was deleted while this scan was running.
                    if (file.uri in db.bookLocationDao().ignoredUris(source.id)) {
                        return@withWriteTransaction setOfNotNull(book.coverPath) - setOfNotNull(existing?.coverPath)
                    }
                    val locked = existing?.metadataLocked == true
                    // A locked book keeps its series, so do not create one that would stay empty.
                    val seriesId =
                        scanned.series?.takeUnless { locked }?.let { db.seriesDao().findOrCreate(it, book.type) }
                    val bookId = db.bookDao().upsertByIdentity(book.copy(seriesId = seriesId))
                    db.bookLocationDao().upsertByUri(
                        BookLocationEntity(
                            id = UUID.randomUUID().toString(),
                            bookId = bookId,
                            sourceId = source.id,
                            uri = file.uri,
                            // Without size and time the next scan reads the file again, for its cover.
                            size = file.size.takeUnless { coverFailed },
                            lastModified = file.lastModified.takeUnless { coverFailed },
                        ),
                    )
                    // The file now holds another book; the previous one stays for its progress, without its thumbnail.
                    val orphan =
                        replaced?.takeIf { it.id != bookId && db.bookDao().clearCoverIfUnlocated(it.id) > 0 }
                    setOfNotNull(existing?.coverPath, book.coverPath, orphan?.coverPath) -
                        setOfNotNull(db.bookDao().get(bookId)?.coverPath)
                }
            unusedCovers.forEach { covers.delete(it) }
        }

        private suspend fun readEpub(
            source: SourceEntity,
            file: ScannedFile,
        ): ScannedBook {
            val result =
                when (val result = epubReader.read(file.uri.toUri())) {
                    is EpubReadResult.Success -> result
                    is EpubReadResult.Failed -> throw IOException(result.reason)
                    EpubReadResult.AccessLost -> throw SecurityException("access lost")
                }
            val metadata = result.metadata
            val book =
                BookEntity(
                    id = UUID.randomUUID().toString(),
                    identity = localBookIdentity(metadata.identifier, source.id, file.path),
                    type = BookType.NOVEL,
                    format = file.format,
                    title = metadata.title ?: file.name.substringBeforeLast('.'),
                    authors = metadata.authors.toColumn(),
                    description = metadata.description,
                    seriesIndex = metadata.series?.index,
                    addedAt = System.currentTimeMillis(),
                    tocCount = result.tocCount,
                )
            return ScannedBook(book, metadata.series?.name, result.cover, result.coverFailed)
        }

        /** shortcut: CBR and CB7 go by file and folder name only, read their ComicInfo.xml when F3 opens them. */
        private suspend fun readComic(
            source: SourceEntity,
            file: ScannedFile,
        ): ScannedBook {
            val comicInfo = if (file.format == BookFormat.CBZ) comicInfoReader.read(file.uri.toUri()) else null
            val metadata = readComicMetadata(file.name, file.folder, comicInfo?.inputStream())
            val book =
                BookEntity(
                    id = UUID.randomUUID().toString(),
                    identity = localBookIdentity(null, source.id, file.path),
                    type = BookType.COMIC,
                    format = file.format,
                    title = metadata.title,
                    authors = metadata.authors.toColumn(),
                    description = metadata.description,
                    seriesIndex = metadata.seriesIndex,
                    addedAt = System.currentTimeMillis(),
                )
            return ScannedBook(book, metadata.series, cover = null)
        }
    }

private enum class StoreOutcome { STORED, STORED_COVER_UNREAD, FAILED }

/** [series] is a name: its row is made only when the book is stored. */
private class ScannedBook(
    val book: BookEntity,
    val series: String?,
    val cover: ByteArray?,
    val coverFailed: Boolean = false,
)

private fun List<String>.toColumn(): String? = joinToString(", ").ifEmpty { null }
