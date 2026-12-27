package org.coepoe.app.lembar.data

import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `bookmark` (`id` TEXT NOT NULL, `bookId` TEXT NOT NULL, " +
                    "`locatorJson` TEXT NOT NULL, `excerpt` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`bookId`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmark_bookId` ON `bookmark` (`bookId`)")
        }
    }

/** One for every version of the schema. */
internal fun RoomDatabase.Builder<LembarDatabase>.addLembarMigrations() = addMigrations(MIGRATION_1_2)
