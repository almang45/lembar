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
}
