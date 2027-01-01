package org.coepoe.app.lembar.data

import androidx.room3.Database
import androidx.room3.RoomDatabase

internal const val DATABASE_NAME = "lembar.db"
internal const val SCHEMA_VERSION = 4

@Database(
    entities = [
        SourceEntity::class,
        BookEntity::class,
        BookLocationEntity::class,
        IgnoredFileEntity::class,
        SeriesEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
    ],
    version = SCHEMA_VERSION,
    exportSchema = true,
)
abstract class LembarDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao

    abstract fun seriesDao(): SeriesDao

    abstract fun bookDao(): BookDao

    abstract fun bookLocationDao(): BookLocationDao

    abstract fun readingProgressDao(): ReadingProgressDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun libraryDao(): LibraryDao
}
