package org.coepoe.app.lembar.data

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

// Ids are random UUID strings; every *At / lastModified value is epoch milliseconds.

enum class SourceKind { LOCAL_TREE, KAVITA }

enum class SourceState { OK, ERROR }

enum class BookType { NOVEL, COMIC }

enum class BookFormat { EPUB, CBZ, CBR, CB7, FOLDER }

enum class BookStatus { UNREAD, READING, FINISHED }

enum class ReadingMode { LTR, RTL, VERTICAL, WEBTOON }

@Entity(tableName = "source", indices = [Index("kind", "uriOrUrl", unique = true)])
data class SourceEntity(
    @PrimaryKey val id: String,
    val kind: SourceKind,
    val name: String,
    val uriOrUrl: String,
    /** Keystore alias only; the secret itself never enters the database. */
    val secretRef: String? = null,
    val lastScanAt: Long? = null,
    val state: SourceState = SourceState.OK,
)

@Entity(tableName = "series")
data class SeriesEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: BookType,
    val readingMode: ReadingMode? = null,
)

@Entity(
    tableName = "book",
    foreignKeys = [
        ForeignKey(
            entity = SeriesEntity::class,
            parentColumns = ["id"],
            childColumns = ["seriesId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("identity", unique = true), Index("lastOpenedAt"), Index("seriesId")],
)
data class BookEntity(
    @PrimaryKey val id: String,
    /** Stable across rescans and regenerated files, see PLAN.md 5.2. */
    val identity: String,
    val type: BookType,
    val format: BookFormat,
    val title: String,
    val authors: String? = null,
    val description: String? = null,
    val seriesId: String? = null,
    /** Fractional because chapters like 10.5 exist. */
    val seriesIndex: Double? = null,
    val coverPath: String? = null,
    val readingMode: ReadingMode? = null,
    val status: BookStatus = BookStatus.UNREAD,
    val addedAt: Long,
    val lastOpenedAt: Long? = null,
    /** Set once the user edits the book; a rescan then leaves title, authors, description, series and cover alone. */
    val metadataLocked: Boolean = false,
    /** The entries of the table of contents that lead into the book; null until a scan or the reader counted them. */
    val tocCount: Int? = null,
    /** What [tocCount] was when the reader last opened the book: more by now means new chapters. */
    val tocCountOpened: Int? = null,
    /** When a scan last found more entries than before. */
    val updatedAt: Long? = null,
)

@Entity(
    tableName = "book_location",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
        // Removing a source drops its locations only: the books stay, with their progress.
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sourceId", "uri"), Index("bookId")],
)
data class BookLocationEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val sourceId: String,
    val uri: String,
    /** Null when the document provider does not report it; the same goes for [lastModified]. */
    val size: Long? = null,
    val lastModified: Long? = null,
    val remoteLibraryId: Int? = null,
    val remoteSeriesId: Int? = null,
    val remoteVolumeId: Int? = null,
    val remoteChapterId: Int? = null,
    val downloadedPath: String? = null,
)

/** A file whose book the user deleted: scans pass it by, until its folder is removed and added again. */
@Entity(
    tableName = "ignored_file",
    primaryKeys = ["sourceId", "uri"],
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class IgnoredFileEntity(
    val sourceId: String,
    val uri: String,
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingProgressEntity(
    @PrimaryKey val bookId: String,
    val locatorJson: String? = null,
    val pageIndex: Int? = null,
    val pageOffset: Int? = null,
    /** 0.0 to 1.0, the scale of Readium's totalProgression. */
    val percent: Double,
    val updatedAt: Long,
    /** Which of [BookEntity.tocCount] is being read, from 1; null before the first and when it is not known. */
    val tocNumber: Int? = null,
    val tocTitle: String? = null,
)

@Entity(
    tableName = "bookmark",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val locatorJson: String,
    /** The text at the place; null when the page did not tell. */
    val excerpt: String? = null,
    val createdAt: Long,
)
