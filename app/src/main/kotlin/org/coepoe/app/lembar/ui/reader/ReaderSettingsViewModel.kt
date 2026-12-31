package org.coepoe.app.lembar.ui.reader

import android.net.Uri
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
import org.coepoe.app.lembar.font.FontStore
import org.coepoe.app.lembar.font.ImportedFont
import org.coepoe.app.lembar.ui.ReaderRoute
import timber.log.Timber
import javax.inject.Inject

private val SCROLL = booleanPreferencesKey("reader_scroll")
private val TAP_ZONES = booleanPreferencesKey("reader_tap_zones")
private val VOLUME_KEYS = booleanPreferencesKey("reader_volume_keys")
private val TYPOGRAPHY = stringPreferencesKey("reader_typography")
private val IMPORTED_FONT = stringPreferencesKey("reader_imported_font")

// With the defaults, so that a later version with other ones does not change what was chosen.
private val JSON = Json { encodeDefaults = true }

/** [ofBook] is there when this book has its own typography, and then replaces the [shared] one. */
data class ReaderSettings(
    val scroll: Boolean = true,
    val tapZones: Boolean = true,
    val volumeKeys: Boolean = false,
    val shared: ReaderTypography = ReaderTypography(),
    val ofBook: ReaderTypography? = null,
    val importedFont: ImportedFont? = null,
) {
    val typography get() = ofBook ?: shared

    /** What Readium takes only for a new navigator. */
    internal val fixed get() = typography.colors.takeIf { typography.theme == ReaderTheme.CUSTOM } to importedFont
}

enum class FontImport { IDLE, RUNNING, FAILED }

/** How the book is shown. When the store fails, a choice still holds until the reader closes. */
@HiltViewModel
class ReaderSettingsViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val store: DataStore<Preferences>,
        private val fonts: FontStore,
    ) : ViewModel() {
        private val bookTypography = stringPreferencesKey("reader_typography_${savedState.toRoute<ReaderRoute>().id}")

        private val _settings = MutableStateFlow<ReaderSettings?>(null)

        /** Null until they are read. */
        val settings: StateFlow<ReaderSettings?> = _settings.asStateFlow()

        private val _fontImport = MutableStateFlow(FontImport.IDLE)
        val fontImport: StateFlow<FontImport> = _fontImport.asStateFlow()

        init {
            viewModelScope.launch {
                val stored = orNull("reading") { store.data.first() }
                _settings.value =
                    ReaderSettings(
                        scroll = stored?.get(SCROLL) ?: true,
                        tapZones = stored?.get(TAP_ZONES) ?: true,
                        volumeKeys = stored?.get(VOLUME_KEYS) ?: false,
                        shared = stored?.get(TYPOGRAPHY)?.let { decode<ReaderTypography>(it) } ?: ReaderTypography(),
                        ofBook = stored?.get(bookTypography)?.let { decode<ReaderTypography>(it) },
                        importedFont = stored?.get(IMPORTED_FONT)?.let { decode<ImportedFont>(it) },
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

        /** For every book, instead of the font imported before; and chosen as by [setTypography]. */
        fun importFont(uri: Uri) {
            if (_fontImport.value == FontImport.RUNNING) return
            _fontImport.value = FontImport.RUNNING
            viewModelScope.launch {
                val font = fonts.import(uri)
                if (font != null) use(font)
                // Only now: the end of this import would delete the font of a next one.
                _fontImport.value = if (font == null) FontImport.FAILED else FontImport.IDLE
            }
        }

        private suspend fun use(font: ImportedFont) {
            val settings = _settings.value ?: return
            _settings.value = settings.copy(importedFont = font)
            setTypography(settings.typography.copy(font = ReaderFont.IMPORTED))
            withContext(NonCancellable) {
                val saved = orNull("storing") { store.edit { it[IMPORTED_FONT] = JSON.encodeToString(font) } }
                // Else the next start still needs the one before.
                if (saved != null) fonts.keepOnly(font)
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

        private inline fun <reified T> decode(json: String): T? =
            try {
                JSON.decodeFromString<T>(json)
            } catch (e: SerializationException) {
                Timber.w("a stored reader setting cannot be used: %s", e.javaClass.simpleName)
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
