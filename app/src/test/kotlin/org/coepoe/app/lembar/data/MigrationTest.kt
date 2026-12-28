package org.coepoe.app.lembar.data

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val TEST_DB = "migration-test.db"

/**
 * Every schema version bump adds its Migration here: create the old version, insert rows, then
 * `helper.runMigrationsAndValidate(newVersion, listOf(MIGRATION_X_Y))` and check the rows.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper =
        MigrationTestHelper(
            instrumentation = instrumentation,
            file = instrumentation.targetContext.getDatabasePath(TEST_DB),
            driver = AndroidSQLiteDriver(),
            databaseClass = LembarDatabase::class,
        )

    @Test
    fun exportedVersion1OpensWithCurrentDatabase() =
        runBlocking {
            helper.createDatabase(1).close()

            val db =
                Room
                    .databaseBuilder<LembarDatabase>(instrumentation.targetContext, TEST_DB)
                    .setDriver(AndroidSQLiteDriver())
                    .addLembarMigrations()
                    .build()
            try {
                // Opening validates the file against the compiled schema and fails on any drift.
                assertEquals(emptyList<BookEntity>(), db.bookDao().observeAll().first())
            } finally {
                db.close()
            }
        }

    @Test
    fun version2KeepsTheBooksAndAddsBookmarks() =
        runBlocking {
            helper.createDatabase(1).use {
                it.execSQL(
                    "INSERT INTO book (id, identity, type, format, title, status, addedAt, metadataLocked) " +
                        "VALUES ('b1', 'epub:1', 'NOVEL', 'EPUB', 'Judul', 'READING', 1, 0)",
                )
                it.execSQL("INSERT INTO reading_progress (bookId, percent, updatedAt) VALUES ('b1', 0.5, 1)")
            }

            helper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { connection ->
                connection.execSQL(
                    "INSERT INTO bookmark (id, bookId, locatorJson, createdAt) " +
                        "SELECT 'm1', bookId, '{}', 2 FROM reading_progress WHERE percent = 0.5",
                )
                connection.prepare("SELECT title FROM book JOIN bookmark ON bookId = book.id").use {
                    assertTrue(it.step())
                    assertEquals("Judul", it.getText(0))
                }
            }
        }

    @Test
    fun version3KeepsThePositionsAndReadsEveryFileOnceMore() =
        runBlocking {
            helper.createDatabase(2).use {
                it.execSQL(
                    "INSERT INTO source (id, kind, name, uriOrUrl, state) VALUES ('s1', 'LOCAL_TREE', '', '', 'OK')",
                )
                it.execSQL(
                    "INSERT INTO book " +
                        "(id, identity, type, format, title, status, addedAt, lastOpenedAt, metadataLocked) " +
                        "VALUES ('b1', 'epub:1', 'NOVEL', 'EPUB', 'Dibuka', 'UNREAD', 1, 2, 0), " +
                        "('b2', 'epub:2', 'NOVEL', 'EPUB', 'Baru', 'UNREAD', 1, NULL, 0)",
                )
                it.execSQL(
                    "INSERT INTO book_location (id, bookId, sourceId, uri, size, lastModified) " +
                        "VALUES ('l1', 'b1', 's1', 'uri', 5, 6)",
                )
                it.execSQL("INSERT INTO reading_progress (bookId, percent, updatedAt) VALUES ('b1', 0.5, 1)")
            }

            helper.runMigrationsAndValidate(3, listOf(MIGRATION_2_3)).use { connection ->
                connection.execSQL("INSERT INTO ignored_file (sourceId, uri) VALUES ('s1', 'other')")
                val rows =
                    "SELECT title, status, tocCount, percent, tocNumber, size, lastModified FROM book " +
                        "LEFT JOIN reading_progress ON reading_progress.bookId = book.id " +
                        "LEFT JOIN book_location ON book_location.bookId = book.id ORDER BY book.id"
                connection.prepare(rows).use {
                    assertTrue(it.step())
                    assertEquals(listOf("Dibuka", "READING"), listOf(it.getText(0), it.getText(1)))
                    assertEquals(0.5, it.getDouble(3), 0.0)
                    assertEquals(listOf(true, true, true, true), listOf(2, 4, 5, 6).map(it::isNull))
                    assertTrue(it.step())
                    assertEquals(listOf("Baru", "UNREAD"), listOf(it.getText(0), it.getText(1)))
                }
            }
        }

    @Test
    fun version4KeepsTheCountsAndKnowsNoNewChapters() =
        runBlocking {
            helper.createDatabase(3).use {
                it.execSQL(
                    "INSERT INTO book (id, identity, type, format, title, status, addedAt, metadataLocked, tocCount) " +
                        "VALUES ('b1', 'epub:1', 'NOVEL', 'EPUB', 'Judul', 'READING', 1, 0, 260)",
                )
                it.execSQL(
                    "INSERT INTO reading_progress (bookId, percent, updatedAt, tocNumber) VALUES ('b1', 0.5, 1, 14)",
                )
            }

            helper.runMigrationsAndValidate(4, listOf(MIGRATION_3_4)).use { connection ->
                val rows =
                    "SELECT tocCount, tocNumber, tocCountOpened, book.updatedAt, tocTitle FROM book " +
                        "JOIN reading_progress ON bookId = book.id"
                connection.prepare(rows).use {
                    assertTrue(it.step())
                    assertEquals(listOf(260L, 14L), listOf(it.getLong(0), it.getLong(1)))
                    assertEquals(listOf(true, true, true), listOf(2, 3, 4).map(it::isNull))
                }
            }
        }
}
