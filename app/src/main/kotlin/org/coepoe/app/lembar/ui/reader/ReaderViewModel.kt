package org.coepoe.app.lembar.ui.reader

import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookLocationDao
import org.coepoe.app.lembar.epub.EpubOpener
import org.coepoe.app.lembar.ui.ReaderRoute
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import javax.inject.Inject

sealed interface ReaderState {
    data object Opening : ReaderState

    /** No location of the book can be opened. */
    data object Failed : ReaderState

    class Ready(
        val publication: Publication,
    ) : ReaderState
}

/** Holds the open book across a rotation; after process death it is opened again. */
@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val books: BookDao,
        private val locations: BookLocationDao,
        private val opener: EpubOpener,
    ) : ViewModel() {
        private val route = savedState.toRoute<ReaderRoute>()

        val title: String = route.title

        private val _state = MutableStateFlow<ReaderState>(ReaderState.Opening)
        val state: StateFlow<ReaderState> = _state.asStateFlow()

        private val _locator = MutableStateFlow<Locator?>(null)

        /** Where the reader is; null until the first page shows. */
        val locator: StateFlow<Locator?> = _locator.asStateFlow()

        init {
            // EpubOpener asks for IO.
            viewModelScope.launch(Dispatchers.IO) { hold() }
        }

        // shortcut: kept in memory only, so a book starts at its beginning; #22 stores it.
        fun onLocatorChanged(locator: Locator) {
            _locator.value = locator
        }

        private suspend fun hold() {
            val publication = locations.urisOf(route.id).firstNotNullOfOrNull { opener.open(it.toUri()) }
            if (publication == null) {
                _state.value = ReaderState.Failed
                return
            }
            try {
                books.setLastOpenedAt(route.id, System.currentTimeMillis())
                _state.value = ReaderState.Ready(publication)
                awaitCancellation()
            } finally {
                publication.close()
            }
        }
    }
