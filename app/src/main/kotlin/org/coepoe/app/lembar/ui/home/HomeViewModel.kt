package org.coepoe.app.lembar.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.LibraryDao
import org.coepoe.app.lembar.data.SourceDao
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.coepoe.app.lembar.ui.common.stateWhileShown
import javax.inject.Inject

private const val SHELF_SIZE = 20

data class HomeState(
    val continueReading: List<BookListItem>,
    val newChapters: List<BookListItem>,
    val recentlyAdded: List<BookListItem>,
    /** A folder cannot be opened, as after a restore on a new install. */
    val folderLost: Boolean,
)

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        library: LibraryDao,
        sources: SourceDao,
        private val scans: ScanScheduler,
    ) : ViewModel() {
        /** Null until the first load, so the empty text does not flash. */
        val state: StateFlow<HomeState?> =
            combine(
                library.observeContinueReading(SHELF_SIZE),
                library.observeNewChapters(SHELF_SIZE),
                library.observeRecentlyAdded(SHELF_SIZE),
                sources.observeAll().map { all -> all.any { it.state == SourceState.ERROR } },
                ::HomeState,
            ).stateWhileShown(viewModelScope, null)

        val scanning: StateFlow<Boolean> = scans.scanning.stateWhileShown(viewModelScope, false)

        fun scan() = scans.scanNow()
    }
