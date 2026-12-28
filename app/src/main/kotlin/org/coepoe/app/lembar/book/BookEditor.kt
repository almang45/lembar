package org.coepoe.app.lembar.book

import android.content.Context
import android.net.Uri
import androidx.room3.withWriteTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.source.comic.readCapped
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// Bounds what a picked file can make the app load into memory.
private const val MAX_COVER_BYTES = 32 * 1024 * 1024

/** What the user typed. [cover] is a picked image, null to keep the present one. */
data class BookEdit(
    val title: String,
    val authors: String,
    val series: String,
    val seriesIndex: Double?,
    val cover: Uri? = null,
)

/** The picked cover cannot be read or is not an image. */
class UnusableCoverException : IOException()

@Singleton
class BookEditor
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val db: LembarDatabase,
        private val covers: CoverStore,
    ) {
        private val resolver = context.contentResolver

        // A save outlives its screen; without this, a slow one could overwrite a newer one.
        private val mutex = Mutex()

        /**
         * Stores [edit] and locks the book's metadata, so that no rescan overwrites it.
         *
         * @throws UnusableCoverException before anything is stored
         */
        suspend fun save(
            bookId: String,
            edit: BookEdit,
        ) = mutex.withLock { store(bookId, edit) }

        /**
         * Deletes the book with its position and bookmarks. Its files stay in their folders, to which there is no write
         * access, and scans pass them by from now on.
         */
        suspend fun delete(bookId: String) =
            mutex.withLock {
                val cover =
                    db.withWriteTransaction {
                        val book = db.bookDao().get(bookId)
                        db.bookLocationDao().ignoreFilesOf(bookId)
                        db.bookDao().delete(bookId)
                        book?.coverPath
                    }
                cover?.let { covers.delete(it) }
            }

        private suspend fun store(
            bookId: String,
            edit: BookEdit,
        ) {
            val identity = db.bookDao().get(bookId)?.identity ?: return
            val coverPath = edit.cover?.let { saveCover(identity, it) ?: throw UnusableCoverException() }
            val unusedCover =
                db.withWriteTransaction {
                    // Read again: a scan may have changed the book meanwhile.
                    db.bookDao().get(bookId)?.let { book ->
                        val series = edit.series.trim().ifEmpty { null }
                        db.bookDao().update(
                            book.copy(
                                title = edit.title.trim(),
                                authors = edit.authors.trim().ifEmpty { null },
                                seriesId = series?.let { db.seriesDao().findOrCreate(it, book.type) },
                                seriesIndex = edit.seriesIndex,
                                coverPath = coverPath ?: book.coverPath,
                                metadataLocked = true,
                            ),
                        )
                        book.coverPath.takeIf { coverPath != null && it != coverPath }
                    }
                }
            unusedCover?.let { covers.delete(it) }
        }

        private suspend fun saveCover(
            identity: String,
            uri: Uri,
        ): String? =
            try {
                covers.save(identity, readImage(uri))
            } catch (e: OutOfMemoryError) {
                // Loading or decoding one oversized image; its memory is free again here.
                unreadable(e)
            }

        private suspend fun readImage(uri: Uri): ByteArray? =
            withContext(Dispatchers.IO) {
                try {
                    resolver
                        .openInputStream(uri)
                        ?.use { it.readCapped(MAX_COVER_BYTES) }
                        ?.takeIf { it.size < MAX_COVER_BYTES }
                } catch (e: IOException) {
                    unreadable(e)
                } catch (e: SecurityException) {
                    // The picker's grant ends with the process.
                    unreadable(e)
                }
            }

        private fun unreadable(error: Throwable): Nothing? {
            // Class name only: the message holds the URI.
            Timber.w("cannot read picked cover: %s", error.javaClass.simpleName)
            return null
        }
    }
