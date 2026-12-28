package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

private const val TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
class ReaderSettingsViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private suspend fun awaitThat(condition: suspend () -> Boolean) =
        withTimeout(TIMEOUT_MS) {
            while (!condition()) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }

    /** Each call is a new start of the app. */
    private suspend fun withStore(block: suspend (DataStore<Preferences>) -> Unit) {
        val job = Job()
        block(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                File(folder.root, "settings.preferences_pb")
            },
        )
        job.cancelAndJoin()
    }

    private fun viewModel(
        store: DataStore<Preferences>,
        book: String = "b1",
    ) = ReaderSettingsViewModel(SavedStateHandle(mapOf("id" to book, "title" to "Judul")), store)

    private suspend fun ReaderSettingsViewModel.loaded(): ReaderSettings {
        awaitThat { settings.value != null }
        return checkNotNull(settings.value)
    }

    @Test
    fun `scrolls at first and remembers another choice`() =
        runBlocking {
            withStore { store ->
                val settings = viewModel(store)
                awaitThat { settings.settings.value?.scroll == true }
                settings.setScroll(false)
                awaitThat {
                    store.data
                        .first()
                        .asMap()
                        .isNotEmpty()
                }
            }
            withStore { store ->
                val settings = viewModel(store)
                awaitThat { settings.settings.value?.scroll == false }
            }
        }

    @Test
    fun `volume keys are off and tap zones on until chosen otherwise`() =
        runBlocking {
            withStore { store ->
                val settings = viewModel(store)
                assertEquals(false, settings.loaded().volumeKeys)
                assertEquals(true, settings.loaded().tapZones)
                settings.setVolumeKeys(true)
                settings.setTapZones(false)
                awaitThat { viewModel(store).loaded().run { volumeKeys && !tapZones } }
            }
            withStore { store ->
                val stored = viewModel(store, book = "b2").loaded()
                assertEquals(ReaderSettings(volumeKeys = true, tapZones = false), stored)
            }
        }

    @Test
    fun `a book keeps its own typography until that is turned off`() =
        runBlocking {
            val shared = ReaderTypography(fontSize = 120)
            val own = shared.copy(theme = ReaderTheme.OLED, font = ReaderFont.BOOK, publisherStyles = false)
            withStore { store ->
                val settings = viewModel(store)
                assertEquals(ReaderTypography(), settings.loaded().typography)
                settings.setTypography(shared)
                settings.setBookOnly(true)
                assertEquals(shared, settings.loaded().typography)
                settings.setTypography(own)
                awaitThat { viewModel(store).loaded().ofBook == own }
            }
            withStore { store ->
                assertEquals(shared, viewModel(store, book = "b2").loaded().typography)
                val settings = viewModel(store)
                assertEquals(ReaderSettings(shared = shared, ofBook = own), settings.loaded())
                settings.setBookOnly(false)
                assertEquals(shared, settings.loaded().typography)
                awaitThat { viewModel(store).loaded().ofBook == null }
            }
        }

    @Test
    fun `typography stored before there were themes stays`() =
        runBlocking {
            withStore { store ->
                store.edit { it[stringPreferencesKey("reader_typography")] = """{"font":"BOOK","fontSize":120}""" }
                assertEquals(
                    ReaderTypography(theme = ReaderTheme.LIGHT, font = ReaderFont.BOOK, fontSize = 120),
                    viewModel(store).loaded().typography,
                )
            }
        }

    @Test
    fun `starts with the defaults when the stored typography is damaged`() =
        runBlocking {
            withStore { store ->
                store.edit { it[stringPreferencesKey("reader_typography")] = """{"font":"GONE"}""" }
                assertEquals(ReaderTypography(), viewModel(store).loaded().typography)
            }
        }

    @Test
    fun `works without storage`() =
        runBlocking {
            val broken =
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> = flow { throw IOException("damaged") }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                        throw IOException("disk full")
                }
            val settings = viewModel(broken)
            awaitThat { settings.settings.value?.scroll == true }
            settings.setScroll(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(false, settings.settings.value?.scroll)
        }
}
