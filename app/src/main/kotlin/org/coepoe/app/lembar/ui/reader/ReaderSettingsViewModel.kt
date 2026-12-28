package org.coepoe.app.lembar.ui.reader

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.coepoe.app.lembar.ui.ReaderRoute
import timber.log.Timber
import javax.inject.Inject

private val SCROLL = booleanPreferencesKey("reader_scroll")
private val TAP_ZONES = booleanPreferencesKey("reader_tap_zones")
private val VOLUME_KEYS = booleanPreferencesKey("reader_volume_keys")
private val TYPOGRAPHY = stringPreferencesKey("reader_typography")

// With the defaults, so that a later version with other ones does not change what was chosen.
private val JSON = Json { encodeDefaults = true }

/** [ofBook] is there when this book has its own typography, and then replaces the [shared] one. */
data class ReaderSettings(
    val scroll: Boolean = true,
    val tapZones: Boolean = true,
    val volumeKeys: Boolean = false,
    val shared: ReaderTypography = ReaderTypography(),
    val ofBook: ReaderTypography? = null,
) {
    val typography get() = ofBook ?: shared
}

/** How the book is shown. When the store fails, a choice still holds until the reader closes. */
@HiltViewModel
class ReaderSettingsViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val store: DataStore<Preferences>,
    ) : ViewModel() {
        private val bookTypography = stringPreferencesKey("reader_typography_${savedState.toRoute<ReaderRoute>().id}")

        private val _settings = MutableStateFlow<ReaderSettings?>(null)

        /** Null until they are read. */
        val settings: StateFlow<ReaderSettings?> = _settings.asStateFlow()

        init {
            viewModelScope.launch {
                val stored = orNull("reading") { store.data.first() }
                _settings.value =
                    ReaderSettings(
                        scroll = stored?.get(SCROLL) ?: true,
                        tapZones = stored?.get(TAP_ZONES) ?: true,
                        volumeKeys = stored?.get(VOLUME_KEYS) ?: false,
                        shared = stored?.get(TYPOGRAPHY)?.let(::decode) ?: ReaderTypography(),
                        ofBook = stored?.get(bookTypography)?.let(::decode),
                    )
            }
        }

        /** For every book. */
        fun setScroll(scroll: Boolean) = change({ it.copy(scroll = scroll) }) { it[SCROLL] = scroll }

        /** For every book. */
        fun setTapZones(on: Boolean) = change({ it.copy(tapZones = on) }) { it[TAP_ZONES] = on }

        /** For every book. */
        fun setVolumeKeys(on: Boolean) = change({ it.copy(volumeKeys = on) }) { it[VOLUME_KEYS] = on }

        /** For this book if it has its own typography, else for every book without one. */
        fun setTypography(typography: ReaderTypography) {
            val json = JSON.encodeToString(typography)
            if (_settings.value?.ofBook != null) {
                change({ it.copy(ofBook = typography) }) { it[bookTypography] = json }
            } else {
                change({ it.copy(shared = typography) }) { it[TYPOGRAPHY] = json }
            }
        }

        /** The book's own typography starts as the shared one, and is forgotten when it is turned off. */
        fun setBookOnly(bookOnly: Boolean) {
            val own = _settings.value?.typography.takeIf { bookOnly }
            change({ it.copy(ofBook = own) }) {
                if (own == null) it.remove(bookTypography) else it[bookTypography] = JSON.encodeToString(own)
            }
        }

        private fun change(
            show: (ReaderSettings) -> ReaderSettings,
            save: (MutablePreferences) -> Unit,
        ) {
            _settings.value = _settings.value?.let(show)
            // The screen may close right after.
            viewModelScope.launch {
                withContext(NonCancellable) { orNull("storing") { store.edit { save(it) } } }
            }
        }

        private fun decode(json: String): ReaderTypography? =
            try {
                JSON.decodeFromString<ReaderTypography>(json)
            } catch (e: SerializationException) {
                Timber.w("the stored typography cannot be used: %s", e.javaClass.simpleName)
                null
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
