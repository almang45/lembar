package org.coepoe.app.lembar.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.dictionary.Dictionary
import org.coepoe.app.lembar.dictionary.Lookup
import javax.inject.Inject

data class DefineState(
    val selection: String,
    val lookup: Lookup,
)

@HiltViewModel
class DefineViewModel
    @Inject
    constructor(
        private val dictionary: Dictionary,
    ) : ViewModel() {
        private val _state = MutableStateFlow<DefineState?>(null)
        private var job: Job? = null

        /** Null while nothing is looked up. */
        val state: StateFlow<DefineState?> = _state.asStateFlow()

        fun define(selection: String) {
            job?.cancel()
            _state.value = DefineState(selection, Lookup.Loading)
            job = viewModelScope.launch { _state.value = DefineState(selection, dictionary.lookUp(selection)) }
        }

        fun close() {
            job?.cancel()
            _state.value = null
        }
    }
