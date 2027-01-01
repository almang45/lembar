package org.coepoe.app.lembar.data

import android.content.Context
import androidx.room3.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import org.coepoe.app.lembar.backup.CopyBeforeUpgradeDriver
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    // No destructive fallback: a missing migration must fail loudly, not wipe reading progress.
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): LembarDatabase =
        Room
            .databaseBuilder<LembarDatabase>(context, DATABASE_NAME)
            .setDriver(CopyBeforeUpgradeDriver(context))
            .addLembarMigrations()
            .build()

    @Provides
    fun sourceDao(db: LembarDatabase): SourceDao = db.sourceDao()

    @Provides
    fun seriesDao(db: LembarDatabase): SeriesDao = db.seriesDao()

    @Provides
    fun bookDao(db: LembarDatabase): BookDao = db.bookDao()

    @Provides
    fun bookLocationDao(db: LembarDatabase): BookLocationDao = db.bookLocationDao()

    @Provides
    fun readingProgressDao(db: LembarDatabase): ReadingProgressDao = db.readingProgressDao()

    @Provides
    fun bookmarkDao(db: LembarDatabase): BookmarkDao = db.bookmarkDao()

    @Provides
    fun libraryDao(db: LembarDatabase): LibraryDao = db.libraryDao()
}
