package org.coepoe.app.lembar.data

import androidx.room3.Dao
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

    @Upsert
    suspend fun upsert(source: SourceEntity)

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
    fun observe(id: String): Flow<BookEntity?>

    @Query("SELECT * FROM book WHERE identity = :identity")
    suspend fun findByIdentity(identity: String): BookEntity?

    @Insert
    suspend fun insert(book: BookEntity)

    @Update
    suspend fun update(book: BookEntity)

    /**
     * Stores scanned metadata and returns the id to use for the book's location. A known identity keeps
     * its id and reading state. Not `@Upsert`: that matches on id, so a known identity under a new id
     * would be dropped silently.
     */
    @Transaction
    suspend fun upsertByIdentity(book: BookEntity): String {
        val existing = findByIdentity(book.identity)
        if (existing == null) {
            insert(book)
            return book.id
        }
        update(
            book.copy(
                id = existing.id,
                readingMode = existing.readingMode,
                status = existing.status,
                addedAt = existing.addedAt,
                lastOpenedAt = existing.lastOpenedAt,
            ),
        )
        return existing.id
    }
}

@Dao
interface BookLocationDao {
    @Query("SELECT * FROM book_location WHERE sourceId = :sourceId")
    suspend fun forSource(sourceId: String): List<BookLocationEntity>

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
}
