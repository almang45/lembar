package org.coepoe.app.lembar.data

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.coepoe.app.lembar.source.comic.NaturalOrder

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
     * A null filter matches every book; [pattern] comes from [searchPattern]. For [LibrarySort.SERIES] the caller
     * adds [inSeriesOrder].
     *
     * shortcut: loads the whole list without paging or an index on the sort columns, which is fine for a few
     * thousand of these small rows; add room3-paging when a real library scrolls or filters slowly.
     */
    @Query(
        ITEM_COLUMNS +
            "WHERE (:type IS NULL OR book.type = :type) " +
            "AND (:status IS NULL OR book.status = :status) " +
            "AND (:format IS NULL OR book.format = :format) " +
            "AND (book.title LIKE :pattern ESCAPE '!' OR book.authors LIKE :pattern ESCAPE '!' " +
            "OR series.name LIKE :pattern ESCAPE '!') " +
            "ORDER BY CASE :sort WHEN 'RECENTLY_ADDED' THEN book.addedAt " +
            "WHEN 'RECENTLY_READ' THEN book.lastOpenedAt END DESC, " +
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

    /** Unordered: the caller adds [inSeriesOrder]. */
    @Query("$ITEM_COLUMNS WHERE book.seriesId = :seriesId")
    fun observeSeriesBooks(seriesId: String): Flow<List<BookListItem>>

    @Query(
        "SELECT book.*, series.name AS seriesName FROM book LEFT JOIN series ON series.id = book.seriesId " +
            "WHERE book.id = :id",
    )
    fun observeDetails(id: String): Flow<BookDetails?>
}

private val SERIES_ORDER =
    compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER), BookListItem::seriesName)
        .thenBy(nullsLast(), BookListItem::seriesIndex)
        .thenBy(NaturalOrder, BookListItem::title)

/** By series, number and title. Not in SQL, which would put an unnumbered "Chapter 10" before "Chapter 2". */
fun Flow<List<BookListItem>>.inSeriesOrder(): Flow<List<BookListItem>> =
    map { it.sortedWith(SERIES_ORDER) }.flowOn(Dispatchers.Default)

/** The LIKE pattern for books containing [query]; SQLite rejects patterns past 50,000 bytes. */
fun searchPattern(query: String): String =
    "%" + query.trim().take(MAX_SEARCH_LENGTH).replace(Regex("[!%_]")) { "!" + it.value } + "%"
