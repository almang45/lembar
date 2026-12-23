package org.coepoe.app.lembar.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
import java.io.Serializable
import javax.inject.Inject

/** A null filter shows every book. Serializable so the screen can save it. */
data class LibraryFilter(
    val query: String = "",
    val type: BookType? = null,
    val status: BookStatus? = null,
    val format: BookFormat? = null,
    val sort: LibrarySort = LibrarySort.TITLE,
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L
    }
}

/** [filter] is the one that found [books]; the screen may already hold a newer one. */
data class LibraryState(
    val filter: LibraryFilter,
    val books: List<BookListItem>,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        library: LibraryDao,
        private val scans: ScanScheduler,
    ) : ViewModel() {
        private val filter = MutableStateFlow<LibraryFilter?>(null)

        /** Null until the first load, so the empty text does not flash. */
        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<LibraryState?> =
            filter
                .filterNotNull()
                .flatMapLatest { filter ->
                    library
                        .observeBooks(
                            type = filter.type,
                            status = filter.status,
                            format = filter.format,
                            pattern = searchPattern(filter.query),
                            sort = filter.sort,
                        ).let { if (filter.sort == LibrarySort.SERIES) it.inSeriesOrder() else it }
                        .map { LibraryState(filter, it) }
                }.stateWhileShown(viewModelScope, null)

        val scanning: StateFlow<Boolean> = scans.scanning.stateWhileShown(viewModelScope, false)

        fun show(filter: LibraryFilter) {
            this.filter.value = filter
        }

        fun scan() = scans.scanNow()
    }
