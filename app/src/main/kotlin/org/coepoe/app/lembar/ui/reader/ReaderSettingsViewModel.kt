package org.coepoe.app.lembar.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

private val SCROLL = booleanPreferencesKey("reader_scroll")

/** How every book is shown. When the store fails, a choice still holds until the reader closes. */
@HiltViewModel
class ReaderSettingsViewModel
    @Inject
    constructor(
        private val store: DataStore<Preferences>,
    ) : ViewModel() {
        private val _scroll = MutableStateFlow<Boolean?>(null)

        /** Chapters scroll, or have pages; null until it is read. */
        val scroll: StateFlow<Boolean?> = _scroll.asStateFlow()

        init {
            viewModelScope.launch { _scroll.value = orNull("reading") { store.data.first()[SCROLL] } ?: true }
        }

        fun setScroll(scroll: Boolean) {
            _scroll.value = scroll
            // The screen may close right after.
            viewModelScope.launch {
                withContext(NonCancellable) { orNull("storing") { store.edit { it[SCROLL] = scroll } } }
            }
        }

        private suspend fun <T> orNull(
            action: String,
            block: suspend () -> T,
        ): T? =
            try {
                block()
            } catch (e: IOException) {
                Timber.w("%s the reader settings failed: %s", action, e.javaClass.simpleName)
                null
            }
    }
