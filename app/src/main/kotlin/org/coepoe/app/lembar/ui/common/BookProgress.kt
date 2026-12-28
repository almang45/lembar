package org.coepoe.app.lembar.ui.common

import android.content.res.Resources
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.ui.reader.progressText
import kotlin.math.roundToInt

private const val PERCENT = 100

/** From 0 to 1. */
internal val BookListItem.progress: Double
    get() = if (status == BookStatus.FINISHED) 1.0 else percent ?: 0.0

/** The number of the entry being read, 0 in a book that was never read; null when it is not known. */
internal val BookListItem.entry: Int?
    get() {
        val count = tocCount?.takeIf { it > 0 } ?: return null
        return when {
            status == BookStatus.FINISHED -> count

            percent == null -> 0

            // An update may have taken entries away.
            else -> tocNumber?.coerceAtMost(count)
        }
    }

/** How many entries come after the one being read; null when there are none or it is not known. */
internal val BookListItem.entriesLeft: Int?
    get() = entry?.let { tocCount?.minus(it) }?.takeIf { it > 0 }

/** How many entries came since the book was last opened; null when there are none or it is not known. */
internal val BookListItem.newEntries: Int?
    get() = tocCountOpened?.let { tocCount?.minus(it) }?.takeIf { it > 0 }

/** "14/260" like the reader's bar, or the percent when the entry is not known. */
internal fun Resources.bookProgressText(book: BookListItem): String =
    book.entry?.let { getString(R.string.reader_progress_entry, it, book.tocCount) } ?: progressText(book.progress)

/** All that a card shows about the progress, in words for a screen reader. */
internal fun Resources.bookProgressDescription(book: BookListItem): String =
    listOfNotNull(
        getString(R.string.reader_progress_spoken, (book.progress * PERCENT).roundToInt()),
        book.entry?.let { getString(R.string.library_entry_spoken, it, book.tocCount) },
        book.entriesLeft?.let { getString(R.string.library_left, it) },
    ).joinToString(", ")
