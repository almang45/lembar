package org.coepoe.app.lembar.data

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(
    entities = [
        SourceEntity::class,
        BookEntity::class,
        BookLocationEntity::class,
        SeriesEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
    ],
    version = 2,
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
