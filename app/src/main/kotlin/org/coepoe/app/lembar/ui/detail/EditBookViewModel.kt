package org.coepoe.app.lembar.ui.detail

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.book.BookEdit
import org.coepoe.app.lembar.book.BookEditor
import org.coepoe.app.lembar.book.UnusableCoverException
import org.coepoe.app.lembar.data.BookDetails
import org.coepoe.app.lembar.data.LibraryDao
import org.coepoe.app.lembar.ui.EditBookRoute
import org.coepoe.app.lembar.ui.common.stateWhileShown
import timber.log.Timber
import javax.inject.Inject

enum class SaveState { EDITING, SAVING, SAVED }

@HiltViewModel
class EditBookViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        library: LibraryDao,
        private val editor: BookEditor,
    ) : ViewModel() {
        private val bookId = savedState.toRoute<EditBookRoute>().id

        /** Null until the first load. */
        val details: StateFlow<BookDetails?> = library.observeDetails(bookId).stateWhileShown(viewModelScope, null)

        private val _saveState = MutableStateFlow(SaveState.EDITING)
        val saveState: StateFlow<SaveState> = _saveState.asStateFlow()

        private val _message = MutableStateFlow<Int?>(null)

        /** String resource of the error to show once. */
        val message: StateFlow<Int?> = _message.asStateFlow()

        fun showMessage(
            @StringRes text: Int,
        ) {
            _message.value = text
        }

        fun messageShown() {
            _message.value = null
        }

        // Whatever Room or an image provider throws must not crash the app.
        @Suppress("TooGenericExceptionCaught")
        fun save(edit: BookEdit) =
            viewModelScope.launch {
                _saveState.value = SaveState.SAVING
                try {
                    // Leaving right after Save must not lose the edit.
                    withContext(NonCancellable) { editor.save(bookId, edit) }
                    _saveState.value = SaveState.SAVED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Class name only: the message may hold a file name.
                    Timber.w("saving metadata failed: %s", e.javaClass.simpleName)
                    showMessage(
                        if (e is UnusableCoverException) R.string.edit_error_cover else R.string.error_generic,
                    )
                    _saveState.value = SaveState.EDITING
                }
            }
    }
