package org.coepoe.app.lembar.data

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
                    .build()
            try {
                // Opening validates the file against the compiled schema and fails on any drift.
                assertEquals(emptyList<BookEntity>(), db.bookDao().observeAll().first())
            } finally {
                db.close()
            }
        }
}
