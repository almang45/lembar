package org.coepoe.app.lembar.data

import androidx.room3.Room
import androidx.room3.executeSQL
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DaoTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(RuntimeEnvironment.getApplication())
            .setDriver(AndroidSQLiteDriver())
            .build()

    private val source =
        SourceEntity(id = "s1", kind = SourceKind.LOCAL_TREE, name = "Folder", uriOrUrl = "content://tree/1")
    private val book =
        BookEntity(
            id = "b1",
            identity = "epub:1",
            type = BookType.NOVEL,
            format = BookFormat.EPUB,
            title = "Judul",
            addedAt = 1,
        )
    private val location =
        BookLocationEntity(id = "l1", bookId = "b1", sourceId = "s1", uri = "content://doc/1", size = 10)

    @After
    fun close() = db.close()

    private suspend fun insertProgress() =
        db.useWriterConnection {
            it.executeSQL("INSERT INTO reading_progress (bookId, percent, updatedAt) VALUES ('b1', 0.5, 1)")
        }

    private suspend fun progressCount(): Long =
        db.useReaderConnection { connection ->
            connection.usePrepared("SELECT COUNT(*) FROM reading_progress") {
                it.step()
                it.getLong(0)
            }
        }

    @Test
    fun sourceCrud() =
        runBlocking {
            val dao = db.sourceDao()
            dao.insert(source)
            assertEquals(source, dao.get("s1"))

            val failed = source.copy(state = SourceState.ERROR, lastScanAt = 5)
            dao.update(failed)
            assertEquals(listOf(failed), dao.observeAll().first())

            dao.delete("s1")
            assertNull(dao.get("s1"))
        }

    @Test
    fun bookmarksBelongToOneBook() =
        runBlocking {
            val dao = db.bookmarkDao()
            db.bookDao().insert(book)
            db.bookDao().insert(book.copy(id = "b2", identity = "epub:2"))
            val first = BookmarkEntity("m1", "b1", "{}", excerpt = "Teks", createdAt = 1)
            val second = BookmarkEntity("m2", "b1", "{}", createdAt = 2)
            listOf(second, first, BookmarkEntity("m3", "b2", "{}", createdAt = 3)).forEach { dao.insert(it) }
            assertEquals(listOf(first, second), dao.observe("b1").first())

            dao.delete("m1")
            assertEquals(listOf(second), dao.observe("b1").first())

            db.useWriterConnection { it.executeSQL("DELETE FROM book WHERE id = 'b1'") }
            assertEquals(emptyList<BookmarkEntity>(), dao.observe("b1").first())
            assertEquals(1, dao.observe("b2").first().size)
        }

    @Test
    fun rescanKeepsBookIdAndReadingState() =
        runBlocking {
            val dao = db.bookDao()
            assertEquals("b1", dao.upsertByIdentity(book))
            val opened = book.copy(status = BookStatus.READING, readingMode = ReadingMode.RTL, lastOpenedAt = 7)
            dao.update(opened)

            val rescanned = book.copy(id = "b2", title = "Judul Baru", addedAt = 9)

            assertEquals("b1", dao.upsertByIdentity(rescanned))
            assertEquals(listOf(opened.copy(title = "Judul Baru")), dao.observeAll().first())
        }

    private val edited =
        book.copy(
            title = "Suntingan",
            authors = "Penulis",
            description = "Ringkasan",
            seriesId = "seri-1",
            seriesIndex = 1.0,
        )
    private val scanned =
        book.copy(
            id = "b2",
            title = "Dari File",
            authors = "Lain",
            description = "Lain",
            seriesId = "seri-2",
            seriesIndex = 2.0,
        )

    private suspend fun rescan(existing: BookEntity): BookEntity? {
        listOf("seri-1", "seri-2").forEach {
            db.seriesDao().insert(SeriesEntity(id = it, name = it, type = BookType.NOVEL))
        }
        db.bookDao().insert(existing)
        return db.bookDao().get(db.bookDao().upsertByIdentity(scanned))
    }

    @Test
    fun rescanKeepsLockedMetadataButUpdatesLocation() =
        runBlocking {
            db.sourceDao().insert(source)
            val locked = edited.copy(metadataLocked = true)

            assertEquals(locked, rescan(locked))

            val dao = db.bookLocationDao()
            dao.upsertByUri(location)
            dao.upsertByUri(location.copy(id = "l2", size = 20))
            assertEquals(listOf(location.copy(size = 20)), dao.forSource("s1"))
        }

    @Test
    fun rescanReplacesUnlockedMetadata() =
        runBlocking {
            assertEquals(scanned.copy(id = "b1"), rescan(edited))
        }

    @Test
    fun rescanWithoutCoverKeepsTheOldOne() =
        runBlocking {
            val dao = db.bookDao()
            dao.insert(book.copy(coverPath = "old.webp"))

            dao.upsertByIdentity(book)
            assertEquals("old.webp", dao.findByIdentity("epub:1")?.coverPath)

            dao.upsertByIdentity(book.copy(coverPath = "new.webp"))
            assertEquals("new.webp", dao.findByIdentity("epub:1")?.coverPath)
        }

    @Test
    fun lockedBookKeepsItsCover() =
        runBlocking {
            val dao = db.bookDao()
            dao.insert(book.copy(coverPath = "picked.webp", metadataLocked = true))
            dao.insert(book.copy(id = "b2", identity = "epub:2", metadataLocked = true))

            dao.upsertByIdentity(book.copy(coverPath = "scanned.webp"))
            dao.upsertByIdentity(book.copy(identity = "epub:2", coverPath = "scanned.webp"))

            assertEquals("picked.webp", dao.get("b1")?.coverPath)
            assertEquals("scanned.webp", dao.get("b2")?.coverPath)
            assertEquals(0, dao.clearCoverIfUnlocated("b1"))
        }

    @Test
    fun addingTheSameFolderTwiceKeepsOneSource() =
        runBlocking {
            val dao = db.sourceDao()
            val id = dao.findOrCreate(SourceKind.LOCAL_TREE, "Folder", "content://tree/1")

            assertEquals(id, dao.findOrCreate(SourceKind.LOCAL_TREE, "Lain", "content://tree/1"))
            assertNotEquals(id, dao.findOrCreate(SourceKind.LOCAL_TREE, "Folder", "content://tree/2"))
            assertEquals(2, dao.observeAll().first().size)
            assertThrows(SQLiteException::class.java) {
                runBlocking { dao.insert(source) }
            }
            Unit
        }

    @Test
    fun readdingARemovedFolderReusesSourceBookAndProgress() =
        runBlocking {
            suspend fun addAndScan(newBookId: String): Pair<String, String> {
                val sourceId = db.sourceDao().findOrCreate(SourceKind.LOCAL_TREE, "Folder", "content://tree/1")
                val comic = book.copy(id = newBookId, identity = "$sourceId:Seri/01.cbz")
                val bookId = db.bookDao().upsertByIdentity(comic)
                db.bookLocationDao().upsertByUri(location.copy(bookId = bookId, sourceId = sourceId))
                return sourceId to bookId
            }
            val first = addAndScan("b1")
            insertProgress()
            db.sourceDao().delete(first.first)

            assertEquals(first, addAndScan("b2"))
            assertEquals(
                1,
                db
                    .bookDao()
                    .observeAll()
                    .first()
                    .size,
            )
            assertEquals(1, db.bookLocationDao().forSource(first.first).size)
            assertEquals(1, progressCount())
        }

    @Test
    fun libraryIsSortedByTitleIgnoringCase() =
        runBlocking {
            val dao = db.bookDao()
            listOf("b", "C", "a").forEach { dao.insert(book.copy(id = it, identity = it, title = it)) }

            assertEquals(listOf("a", "b", "C"), dao.observeAll().first().map { it.title })
        }

    @Test
    fun rescanUpdatesLocationInsteadOfAddingOne() =
        runBlocking {
            db.sourceDao().insert(source)
            db.bookDao().insert(book)
            val dao = db.bookLocationDao()

            dao.upsertByUri(location)
            dao.upsertByUri(location.copy(id = "l2", size = 20))
            dao.upsertByUri(location.copy(id = "l3", uri = "content://doc/2"))

            assertEquals(
                setOf(location.copy(size = 20), location.copy(id = "l3", uri = "content://doc/2")),
                dao.forSource("s1").toSet(),
            )
        }

    @Test
    fun deletingSourceKeepsBookAndProgress() =
        runBlocking {
            db.sourceDao().insert(source)
            db.bookDao().insert(book)
            db.bookLocationDao().upsertByUri(location)
            insertProgress()

            db.sourceDao().delete("s1")

            assertEquals(emptyList<BookLocationEntity>(), db.bookLocationDao().forSource("s1"))
            assertEquals(book, db.bookDao().get("b1"))
            assertEquals(1, progressCount())
        }

    @Test
    fun locationNeedsAnExistingBook() {
        runBlocking { db.sourceDao().insert(source) }

        assertThrows(SQLiteException::class.java) {
            runBlocking { db.bookLocationDao().upsertByUri(location) }
        }
    }

    @Test
    fun seriesIsReusedPerNameAndType() =
        runBlocking {
            val dao = db.seriesDao()
            val id = dao.findOrCreate("Seri", BookType.COMIC)

            assertEquals(id, dao.findOrCreate("Seri", BookType.COMIC))
            assertNotEquals(id, dao.findOrCreate("Seri", BookType.NOVEL))
        }
}
