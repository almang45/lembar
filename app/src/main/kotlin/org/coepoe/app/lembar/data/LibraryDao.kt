package org.coepoe.app.lembar.data

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

private const val ITEM_COLUMNS =
    "SELECT book.id, book.title, book.authors, book.coverPath, book.seriesIndex, series.name AS seriesName " +
        "FROM book LEFT JOIN series ON series.id = book.seriesId "

private const val MAX_SEARCH_LENGTH = 200

enum class LibrarySort { TITLE, SERIES, RECENTLY_ADDED, RECENTLY_READ }

/** A book as lists show it: without the description, which may be long. */
data class BookListItem(
    val id: String,
    val title: String,
    val authors: String?,
    val coverPath: String?,
    val seriesIndex: Double?,
    val seriesName: String?,
)

data class BookDetails(
    @Embedded val book: BookEntity,
    val seriesName: String?,
)

/** What the library screens show. */
@Dao
interface LibraryDao {
    /**
     * A null filter matches every book; [pattern] comes from [searchPattern].
     *
     * shortcut: loads the whole list without paging or an index on the sort columns, which is fine for a few
     * thousand of these small rows; add room3-paging when a real library scrolls or filters slowly.
     */
    @Query(
        ITEM_COLUMNS +
            "WHERE (:type IS NULL OR book.type = :type) " +
            "AND (:status IS NULL OR book.status = :status) " +
            "AND (:format IS NULL OR book.format = :format) " +
            "AND (book.title LIKE :pattern ESCAPE '\\' OR book.authors LIKE :pattern ESCAPE '\\' " +
            "OR series.name LIKE :pattern ESCAPE '\\') " +
            "ORDER BY CASE :sort WHEN 'RECENTLY_ADDED' THEN book.addedAt " +
            "WHEN 'RECENTLY_READ' THEN book.lastOpenedAt END DESC, " +
            "CASE WHEN :sort = 'SERIES' THEN series.name IS NULL END, " +
            "CASE WHEN :sort = 'SERIES' THEN series.name END COLLATE NOCASE, " +
            "CASE WHEN :sort = 'SERIES' THEN book.seriesIndex END, " +
            "book.title COLLATE NOCASE",
    )
    fun observeBooks(
        type: BookType?,
        status: BookStatus?,
        format: BookFormat?,
        pattern: String,
        sort: LibrarySort,
    ): Flow<List<BookListItem>>

    @Query(
        ITEM_COLUMNS + "WHERE book.lastOpenedAt IS NOT NULL AND book.status != 'FINISHED' " +
            "ORDER BY book.lastOpenedAt DESC LIMIT :limit",
    )
    fun observeContinueReading(limit: Int): Flow<List<BookListItem>>

    @Query("$ITEM_COLUMNS ORDER BY book.addedAt DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int): Flow<List<BookListItem>>

    @Query(
        ITEM_COLUMNS + "WHERE book.seriesId = :seriesId " +
            "ORDER BY book.seriesIndex IS NULL, book.seriesIndex, book.title COLLATE NOCASE",
    )
    fun observeSeriesBooks(seriesId: String): Flow<List<BookListItem>>

    @Query(
        "SELECT book.*, series.name AS seriesName FROM book LEFT JOIN series ON series.id = book.seriesId " +
            "WHERE book.id = :id",
    )
    fun observeDetails(id: String): Flow<BookDetails?>
}

/** The LIKE pattern for books containing [query]; SQLite rejects patterns past 50,000 bytes. */
fun searchPattern(query: String): String =
    "%" + query.trim().take(MAX_SEARCH_LENGTH).replace(Regex("""[\\%_]""")) { "\\" + it.value } + "%"
