package org.coepoe.app.lembar.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.coepoe.app.lembar.data.LibraryDao
import org.coepoe.app.lembar.ui.common.stateWhileShown
import org.coepoe.app.lembar.ui.reader.Bookmark
import org.coepoe.app.lembar.ui.reader.toBookmarks
import javax.inject.Inject

/** The [bookmarks] of a book, in its order. */
data class BookBookmarks(
    val bookId: String,
    val title: String,
    val bookmarks: List<Bookmark>,
)

@HiltViewModel
class LibraryBookmarksViewModel
    @Inject
    constructor(
        library: LibraryDao,
    ) : ViewModel() {
        /** Null until the first load, so the empty text does not flash. */
        val books: StateFlow<List<BookBookmarks>?> =
            library
                .observeBookmarks()
                .map { all ->
                    all
                        .groupBy({ it.bookmark.bookId to it.bookTitle }, { it.bookmark })
                        .map { (book, stored) -> BookBookmarks(book.first, book.second, stored.toBookmarks()) }
                        // Damaged ones are left out.
                        .filter { it.bookmarks.isNotEmpty() }
                }.flowOn(Dispatchers.Default)
                .stateWhileShown(viewModelScope, null)
    }
