package org.coepoe.app.lembar.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import org.coepoe.app.lembar.data.BookDetails
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.LibraryDao
import org.coepoe.app.lembar.data.inSeriesOrder
import org.coepoe.app.lembar.ui.BookRoute
import org.coepoe.app.lembar.ui.SeriesRoute
import org.coepoe.app.lembar.ui.common.stateWhileShown
import javax.inject.Inject

@HiltViewModel
class BookViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        library: LibraryDao,
    ) : ViewModel() {
        /** Null until the first load. */
        val details: StateFlow<BookDetails?> =
            library.observeDetails(savedState.toRoute<BookRoute>().id).stateWhileShown(viewModelScope, null)
    }

@HiltViewModel
class SeriesViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        library: LibraryDao,
    ) : ViewModel() {
        private val route = savedState.toRoute<SeriesRoute>()

        val name: String = route.name

        val books: StateFlow<List<BookListItem>> =
            library.observeSeriesBooks(route.id).inSeriesOrder().stateWhileShown(viewModelScope, emptyList())
    }
