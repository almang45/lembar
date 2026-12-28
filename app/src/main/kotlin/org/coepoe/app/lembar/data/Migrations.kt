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

internal val MIGRATION_2_3 =
    object : Migration(2, 3) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `book` ADD COLUMN `tocCount` INTEGER")
            connection.execSQL("ALTER TABLE `reading_progress` ADD COLUMN `tocNumber` INTEGER")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `ignored_file` (`sourceId` TEXT NOT NULL, `uri` TEXT NOT NULL, " +
                    "PRIMARY KEY(`sourceId`, `uri`), " +
                    "FOREIGN KEY(`sourceId`) REFERENCES `source`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            // Without size and time the next scan reads every file once more, which counts the entries.
            connection.execSQL("UPDATE `book_location` SET `size` = NULL, `lastModified` = NULL")
            // Until now, opening a book left it unread.
            connection.execSQL(
                "UPDATE `book` SET `status` = 'READING' WHERE `status` = 'UNREAD' AND `lastOpenedAt` IS NOT NULL",
            )
        }
    }

internal val MIGRATION_3_4 =
    object : Migration(3, 4) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `book` ADD COLUMN `tocCountOpened` INTEGER")
            connection.execSQL("ALTER TABLE `book` ADD COLUMN `updatedAt` INTEGER")
            connection.execSQL("ALTER TABLE `reading_progress` ADD COLUMN `tocTitle` TEXT")
        }
    }

/** One for every version of the schema. */
internal fun RoomDatabase.Builder<LembarDatabase>.addLembarMigrations() =
    addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
