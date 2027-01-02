package org.coepoe.app.lembar.data

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface SourceDao {
    @Query("SELECT * FROM source ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source WHERE id = :id")
    suspend fun get(id: String): SourceEntity?

    @Query("SELECT id FROM source WHERE kind = :kind AND uriOrUrl = :uriOrUrl")
    suspend fun findId(
        kind: SourceKind,
        uriOrUrl: String,
    ): String?

    @Insert
    suspend fun insert(source: SourceEntity)

    @Update
    suspend fun update(source: SourceEntity)

    /** Leaves the other columns alone, so it cannot undo what a running scan writes. */
    @Query("UPDATE source SET state = :state WHERE id = :id")
    suspend fun setState(
        id: String,
        state: SourceState,
    )

    @Query("UPDATE source SET lastScanAt = :time WHERE id = :id")
    suspend fun setLastScanAt(
        id: String,
        time: Long,
    )

    /**
     * Returns the id of the source at this address, adding it when needed. The id is derived from the
     * address, so removing and re-adding a folder keeps the `<sourceId>:<path>` book identities valid.
     *
     * shortcut: re-adding the old address of a source whose address was edited fails on the primary key,
     * handle it when F5 makes the Kavita URL editable.
     */
    @Transaction
    suspend fun findOrCreate(
        kind: SourceKind,
        name: String,
        uriOrUrl: String,
    ): String =
        findId(kind, uriOrUrl)
            ?: UUID.nameUUIDFromBytes("$kind:$uriOrUrl".toByteArray()).toString().also {
                insert(SourceEntity(id = it, kind = kind, name = name, uriOrUrl = uriOrUrl))
            }

    @Query("DELETE FROM source WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SeriesDao {
    @Query("SELECT id FROM series WHERE name = :name AND type = :type LIMIT 1")
    suspend fun findId(
        name: String,
        type: BookType,
    ): String?

    @Insert
    suspend fun insert(series: SeriesEntity)

    @Transaction
    suspend fun findOrCreate(
        name: String,
        type: BookType,
    ): String =
        findId(name, type)
            ?: UUID.randomUUID().toString().also { insert(SeriesEntity(id = it, name = name, type = type)) }
}

@Dao
interface BookDao {
    @Query("SELECT * FROM book ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun get(id: String): BookEntity?

    @Query("SELECT * FROM book WHERE identity = :identity")
    suspend fun findByIdentity(identity: String): BookEntity?

    @Insert
    suspend fun insert(book: BookEntity)

    @Update
    suspend fun update(book: BookEntity)

    /**
     * Leaves the other columns alone, so it cannot undo an edit or a running scan. A finished book with new chapters
     * is being read again.
     */
    @Query(
        "UPDATE book SET lastOpenedAt = :time, tocCount = :tocCount, tocCountOpened = :tocCount, " +
            "status = CASE WHEN status = 'UNREAD' OR (status = 'FINISHED' AND :tocCount > tocCountOpened) " +
            "THEN 'READING' ELSE status END WHERE id = :id",
    )
    suspend fun setOpened(
        id: String,
        time: Long,
        tocCount: Int,
    )

    /**
     * A finished book has no new chapters until it gets more. Without [finished], it goes back to what it was: being
     * read once it has been opened.
     */
    @Query(
        "UPDATE book SET status = CASE WHEN :finished THEN 'FINISHED' " +
            "WHEN lastOpenedAt IS NULL THEN 'UNREAD' ELSE 'READING' END, " +
            "tocCountOpened = CASE WHEN :finished THEN tocCount ELSE tocCountOpened END WHERE id = :id",
    )
    suspend fun setFinished(
        id: String,
        finished: Boolean,
    )

    /** Also deletes its locations, position and bookmarks. */
    @Query("DELETE FROM book WHERE id = :id")
    suspend fun delete(id: String)

    /**
     * Stores scanned metadata and returns the id to use for the book's location. A known identity keeps
     * its id and reading state, its cover when the scan found none, and its metadata and cover when locked.
     * Not `@Upsert`: that matches on id, so a known identity under a new id would be dropped silently.
     */
    @Transaction
    suspend fun upsertByIdentity(book: BookEntity): String {
        val existing = findByIdentity(book.identity)
        if (existing == null) {
            insert(book)
            return book.id
        }
        val metadata = if (existing.metadataLocked) existing else book
        // Not for every changed file: the first count, or a file written again, brings nothing to read.
        val grown = existing.tocCount != null && book.tocCount != null && book.tocCount > existing.tocCount
        update(
            book.copy(
                id = existing.id,
                title = metadata.title,
                authors = metadata.authors,
                description = metadata.description,
                seriesId = metadata.seriesId,
                seriesIndex = metadata.seriesIndex,
                metadataLocked = existing.metadataLocked,
                coverPath =
                    if (existing.metadataLocked) {
                        existing.coverPath ?: book.coverPath
                    } else {
                        book.coverPath ?: existing.coverPath
                    },
                readingMode = existing.readingMode,
                status = existing.status,
                addedAt = existing.addedAt,
                lastOpenedAt = existing.lastOpenedAt,
                tocCountOpened = existing.tocCountOpened,
                updatedAt = if (grown) book.addedAt else existing.updatedAt,
            ),
        )
        return existing.id
    }

    /**
     * Clears the cover of a book that no file belongs to any more; returns the number of books changed. A locked
     * book keeps it: the user may have picked that cover, and no rescan could bring it back.
     */
    @Query(
        "UPDATE book SET coverPath = NULL " +
            "WHERE id = :id AND metadataLocked = 0 " +
            "AND NOT EXISTS (SELECT 1 FROM book_location WHERE bookId = :id)",
    )
    suspend fun clearCoverIfUnlocated(id: String): Int
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress WHERE bookId = :bookId")
    suspend fun get(bookId: String): ReadingProgressEntity?

    @Upsert
    suspend fun upsert(progress: ReadingProgressEntity)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmark WHERE bookId = :bookId ORDER BY createdAt")
    fun observe(bookId: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmark WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BookLocationDao {
    @Query("SELECT uri FROM book_location WHERE bookId = :bookId")
    suspend fun urisOf(bookId: String): List<String>

    @Query("SELECT * FROM book_location WHERE sourceId = :sourceId")
    suspend fun forSource(sourceId: String): List<BookLocationEntity>

    @Query("SELECT * FROM book_location WHERE sourceId = :sourceId AND uri = :uri LIMIT 1")
    suspend fun forUri(
        sourceId: String,
        uri: String,
    ): BookLocationEntity?

    @Query("SELECT id FROM book_location WHERE sourceId = :sourceId AND uri = :uri LIMIT 1")
    suspend fun findId(
        sourceId: String,
        uri: String,
    ): String?

    @Upsert
    suspend fun upsert(location: BookLocationEntity)

    /** One row per file: a rescan of the same source and uri updates it instead of adding another. */
    @Transaction
    suspend fun upsertByUri(location: BookLocationEntity) =
        upsert(location.copy(id = findId(location.sourceId, location.uri) ?: location.id))

    /** Makes the next scan read the files of this book again. */
    @Query("UPDATE book_location SET size = NULL, lastModified = NULL WHERE bookId = :bookId")
    suspend fun forgetStamps(bookId: String)

    @Delete
    suspend fun delete(locations: List<BookLocationEntity>)

    @Query("INSERT OR IGNORE INTO ignored_file SELECT sourceId, uri FROM book_location WHERE bookId = :bookId")
    suspend fun ignoreFilesOf(bookId: String)

    @Query("SELECT uri FROM ignored_file WHERE sourceId = :sourceId")
    suspend fun ignoredUris(sourceId: String): List<String>
}
