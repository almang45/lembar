package org.coepoe.app.lembar.ui.library

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.book.BookEditor
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LibraryDao
import org.coepoe.app.lembar.data.LibrarySort
import org.coepoe.app.lembar.data.inSeriesOrder
import org.coepoe.app.lembar.data.searchPattern
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.coepoe.app.lembar.ui.common.stateWhileShown
import org.coepoe.app.lembar.ui.reader.orNull
import java.io.Serializable
import javax.inject.Inject

private val SORT = stringPreferencesKey("library_sort")

/** A null filter shows every book. Serializable so the screen can save it. */
data class LibraryFilter(
    val query: String = "",
    val type: BookType? = null,
    val status: BookStatus? = null,
    val format: BookFormat? = null,
) : Serializable {
    companion object {
        private const val serialVersionUID = 2L
    }
}

/** [filter] and [sort] are those that gave [books]; the screen may already hold newer ones. */
data class LibraryState(
    val filter: LibraryFilter,
    val sort: LibrarySort,
    val books: List<BookListItem>,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        library: LibraryDao,
        private val books: BookDao,
        private val editor: BookEditor,
        private val store: DataStore<Preferences>,
        private val scans: ScanScheduler,
    ) : ViewModel() {
        private val filter = MutableStateFlow<LibraryFilter?>(null)

        private val _sort = MutableStateFlow<LibrarySort?>(null)

        /** Null until it is read. When the store fails, a choice still holds until the app closes. */
        val sort: StateFlow<LibrarySort?> = _sort.asStateFlow()

        private val _message = MutableStateFlow<Int?>(null)

        /** String resource of the error to show once. */
        val message: StateFlow<Int?> = _message.asStateFlow()

        /** Null until the first load, so the empty text does not flash. */
        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<LibraryState?> =
            combine(filter.filterNotNull(), _sort.filterNotNull(), ::Pair)
                .flatMapLatest { (filter, sort) ->
                    library
                        .observeBooks(
                            type = filter.type,
                            status = filter.status,
                            format = filter.format,
                            pattern = searchPattern(filter.query),
                            sort = sort,
                        ).let { if (sort == LibrarySort.SERIES) it.inSeriesOrder() else it }
                        .map { LibraryState(filter, sort, it) }
                }.stateWhileShown(viewModelScope, null)

        val scanning: StateFlow<Boolean> = scans.scanning.stateWhileShown(viewModelScope, false)

        init {
            viewModelScope.launch {
                val stored = orNull("reading the sort order") { store.data.first()[SORT] }
                // Not over a choice made in the meantime.
                _sort.compareAndSet(null, LibrarySort.entries.find { it.name == stored } ?: LibrarySort.RECENTLY_READ)
            }
        }

        fun show(filter: LibraryFilter) {
            this.filter.value = filter
        }

        fun setSort(sort: LibrarySort) {
            _sort.value = sort
            change("storing the sort order") { store.edit { it[SORT] = sort.name } }
        }

        fun setFinished(
            id: String,
            finished: Boolean,
        ) = change("marking a book") { books.setFinished(id, finished) }

        fun delete(id: String) = change("deleting a book") { editor.delete(id) }

        fun messageShown() {
            _message.value = null
        }

        fun scan() = scans.scanNow()

        private fun change(
            action: String,
            write: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                // The screen may close right after.
                withContext(NonCancellable) { orNull(action, write) } ?: run { _message.value = R.string.error_generic }
            }
        }
    }
