package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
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

    @Test
    fun `scrolls at first and remembers another choice`() =
        runBlocking {
            withStore { store ->
                val settings = ReaderSettingsViewModel(store)
                awaitThat { settings.scroll.value == true }
                settings.setScroll(false)
                awaitThat {
                    store.data
                        .first()
                        .asMap()
                        .isNotEmpty()
                }
            }
            withStore { store ->
                val settings = ReaderSettingsViewModel(store)
                awaitThat { settings.scroll.value == false }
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
            val settings = ReaderSettingsViewModel(broken)
            awaitThat { settings.scroll.value == true }
            settings.setScroll(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(false, settings.scroll.value)
        }
}
