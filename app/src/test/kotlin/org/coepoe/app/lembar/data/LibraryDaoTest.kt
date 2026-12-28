package org.coepoe.app.lembar.data

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LibraryDaoTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(RuntimeEnvironment.getApplication())
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val dao = db.libraryDao()

    private suspend fun insert(
        title: String,
        change: BookEntity.() -> BookEntity = { this },
    ) = db.bookDao().insert(
        BookEntity(title, title, BookType.NOVEL, BookFormat.EPUB, title = title, addedAt = 0).change(),
    )

    @Before
    fun setUp() =
        runBlocking {
            db.seriesDao().insert(SeriesEntity("s", "Saga", BookType.COMIC))
            insert("beta") { copy(addedAt = 3, authors = "Ani", status = BookStatus.READING, lastOpenedAt = 5) }
            insert("Alpha 100%") { copy(addedAt = 1, status = BookStatus.FINISHED, lastOpenedAt = 9) }
            insert("Ch 10") {
                copy(type = BookType.COMIC, format = BookFormat.CBZ, seriesId = "s", seriesIndex = 10.0, addedAt = 2)
            }
            insert("Ch 9") {
                copy(type = BookType.COMIC, format = BookFormat.CBR, seriesId = "s", seriesIndex = 9.5, addedAt = 4)
            }
            insert("snake_case") { copy(lastOpenedAt = 7) }
        }

    @After
    fun close() = db.close()

    private fun books(
        type: BookType? = null,
        status: BookStatus? = null,
        format: BookFormat? = null,
        query: String = "",
        sort: LibrarySort = LibrarySort.TITLE,
    ) = runBlocking { dao.observeBooks(type, status, format, searchPattern(query), sort).first() }.map { it.title }

    @Test
    fun `filters combine`() {
        assertEquals(5, books().size)
        assertEquals(listOf("Ch 10", "Ch 9"), books(type = BookType.COMIC))
        assertEquals(listOf("Ch 9"), books(type = BookType.COMIC, format = BookFormat.CBR))
        assertEquals(listOf("beta"), books(status = BookStatus.READING))
        assertEquals(emptyList<String>(), books(status = BookStatus.READING, format = BookFormat.CBZ))
    }

    @Test
    fun `search covers title, author and series and takes wildcards literally`() {
        assertEquals(listOf("beta"), books(query = " BET "))
        assertEquals(listOf("beta"), books(query = "ani"))
        assertEquals(listOf("Ch 10", "Ch 9"), books(query = "saga"))
        assertEquals(listOf("Alpha 100%"), books(query = "%"))
        assertEquals(listOf("snake_case"), books(query = "_"))
        // The escape character itself.
        assertEquals(emptyList<String>(), books(query = "!"))
        // Past SQLite's own limit.
        assertEquals(emptyList<String>(), books(query = "x".repeat(60_000)))
    }

    @Test
    fun `sorts put books without the value last`() {
        assertEquals(listOf("Alpha 100%", "beta", "Ch 10", "Ch 9", "snake_case"), books())
        assertEquals(
            listOf("Ch 9", "beta", "Ch 10", "Alpha 100%", "snake_case"),
            books(sort = LibrarySort.RECENTLY_ADDED),
        )
        assertEquals(
            listOf("Alpha 100%", "snake_case", "beta", "Ch 10", "Ch 9"),
            books(sort = LibrarySort.RECENTLY_READ),
        )
    }

    @Test
    fun `progress sort takes finished books first and never read ones last`() =
        runBlocking {
            db.readingProgressDao().upsert(ReadingProgressEntity("beta", percent = 0.2, updatedAt = 1))
            db.readingProgressDao().upsert(ReadingProgressEntity("snake_case", percent = 0.7, updatedAt = 1))
            assertEquals(
                listOf("Alpha 100%", "snake_case", "beta", "Ch 10", "Ch 9"),
                books(sort = LibrarySort.PROGRESS),
            )
        }

    @Test
    fun `book is unread again only when it was never opened`() =
        runBlocking {
            suspend fun toggled(id: String): List<BookStatus?> =
                listOf(true, false).map {
                    db.bookDao().setFinished(id, it)
                    db.bookDao().get(id)?.status
                }
            assertEquals(listOf(BookStatus.FINISHED, BookStatus.READING), toggled("beta"))
            assertEquals(listOf(BookStatus.FINISHED, BookStatus.UNREAD), toggled("Ch 9"))
        }

    @Test
    fun `finished book has no new chapters and stays finished when it is opened`() =
        runBlocking {
            insert("novel") { copy(status = BookStatus.READING, lastOpenedAt = 1, tocCount = 3, tocCountOpened = 1) }
            assertEquals(listOf("novel"), dao.observeNewChapters(20).first().map { it.title })
            db.bookDao().setFinished("novel", true)
            assertEquals(emptyList<BookListItem>(), dao.observeNewChapters(20).first())
            db.bookDao().setOpened("novel", time = 2, tocCount = 3)
            assertEquals(BookStatus.FINISHED, db.bookDao().get("novel")?.status)
        }

    @Test
    fun `series order takes numbers first, then titles the way people read them`() =
        runBlocking {
            listOf("Ch 11", "Ch 2", "Ch 1").forEach { insert(it) { copy(seriesId = "s") } }
            val chapters = listOf("Ch 9", "Ch 10", "Ch 1", "Ch 2", "Ch 11")

            val series = dao.observeSeriesBooks("s").inSeriesOrder().first()
            assertEquals(chapters, series.map { it.title })
            val all = dao.observeBooks(null, null, null, searchPattern(""), LibrarySort.SERIES)
            assertEquals(
                chapters + listOf("Alpha 100%", "beta", "snake_case"),
                all.inSeriesOrder().first().map { it.title },
            )
        }

    @Test
    fun `shelves and details`() =
        runBlocking {
            assertEquals(listOf("snake_case", "beta"), dao.observeContinueReading(20).first().map { it.title })
            assertEquals(listOf("Ch 9", "beta"), dao.observeRecentlyAdded(2).first().map { it.title })
            assertEquals("Saga", dao.observeDetails("Ch 9").first()?.seriesName)
        }
}
