package org.coepoe.app.lembar.ui.library

import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.book.BookEditor
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.LibrarySort
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

private const val TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
class LibraryViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking {
            listOf("Alpha" to 1L, "Beta" to 2L).forEach { (title, opened) ->
                val book = BookEntity(title, title, BookType.NOVEL, BookFormat.EPUB, title, addedAt = 1)
                db.bookDao().insert(book.copy(lastOpenedAt = opened))
            }
        }
    }

    /** Those that would still query the database after the test. */
    private val viewModels = mutableListOf<ViewModel>()

    @After
    fun close() {
        runBlocking {
            val jobs = viewModels.map { it.viewModelScope.coroutineContext.job }
            jobs.forEach { it.cancel() }
            withTimeout(TIMEOUT_MS) {
                while (!jobs.all { it.isCompleted }) {
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10)
                }
            }
        }
        db.close()
    }

    /** Each call is a new start of the app. */
    private fun withStore(block: suspend CoroutineScope.(DataStore<Preferences>) -> Unit) =
        runBlocking {
            val job = Job()
            val store =
                PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                    File(folder.root, "settings.preferences_pb")
                }
            block(store)
            job.cancelAndJoin()
        }

    private fun viewModel(
        store: DataStore<Preferences>,
        books: BookDao = db.bookDao(),
    ) = LibraryViewModel(db.libraryDao(), books, BookEditor(app, db, CoverStore(app)), store, ScanScheduler(app))
        .apply { show(LibraryFilter()) }
        .also { viewModels += it }

    /** Collects meanwhile, as a screen does. */
    private suspend fun <T> CoroutineScope.await(
        flow: StateFlow<T>,
        condition: suspend (T) -> Boolean,
    ) {
        val shown = launch { flow.collect {} }
        withTimeout(TIMEOUT_MS) {
            while (!condition(flow.value)) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
        shown.cancelAndJoin()
    }

    private fun LibraryState?.titles() = this?.books?.map { it.title }

    @Test
    fun `books are sorted by the last read until another order is chosen, which stays`() {
        withStore { store ->
            val viewModel = viewModel(store)
            await(viewModel.state) { it.titles() == listOf("Beta", "Alpha") }
            assertEquals(LibrarySort.RECENTLY_READ, viewModel.sort.value)
            viewModel.setSort(LibrarySort.TITLE)
            await(viewModel.state) { it.titles() == listOf("Alpha", "Beta") }
            await(viewModel.state) {
                store.data
                    .first()
                    .asMap()
                    .values
                    .contains("TITLE")
            }
        }
        withStore { store ->
            val viewModel = viewModel(store)
            await(viewModel.state) { it?.sort == LibrarySort.TITLE && it.titles() == listOf("Alpha", "Beta") }
        }
    }

    @Test
    fun `books are marked and deleted`() =
        withStore { store ->
            val viewModel = viewModel(store)
            viewModel.setFinished("Alpha", true)
            await(viewModel.state) { state ->
                state?.books?.associate { it.id to it.status } ==
                    mapOf("Alpha" to BookStatus.FINISHED, "Beta" to BookStatus.UNREAD)
            }
            viewModel.delete("Beta")
            await(viewModel.state) { it.titles() == listOf("Alpha") }
            assertEquals(null, viewModel.message.value)
        }

    @Test
    fun `failure is told once`() =
        withStore { store ->
            val broken =
                object : BookDao by db.bookDao() {
                    override suspend fun setFinished(
                        id: String,
                        finished: Boolean,
                    ) = throw SQLiteException("disk full")
                }
            val viewModel = viewModel(store, broken)
            viewModel.setFinished("Alpha", true)
            await(viewModel.message) { it == R.string.error_generic }
            viewModel.messageShown()
            assertEquals(null, viewModel.message.value)
        }

    @Test
    fun `bookmarks are grouped by book in the order of each`() =
        runBlocking {
            fun json(progression: Double) =
                """{"href":"a.xhtml","type":"application/xhtml+xml","locations":{"totalProgression":$progression}}"""
            db.bookmarkDao().insert(BookmarkEntity("late", "Beta", json(0.9), createdAt = 1))
            db.bookmarkDao().insert(BookmarkEntity("damaged", "Alpha", "{", createdAt = 2))
            val viewModel = LibraryBookmarksViewModel(db.libraryDao()).also { viewModels += it }
            await(viewModel.books) { books -> books?.map { it.title } == listOf("Beta") }

            db.bookmarkDao().insert(BookmarkEntity("early", "Beta", json(0.1), createdAt = 3))
            db.bookmarkDao().insert(BookmarkEntity("other", "Alpha", json(0.5), createdAt = 4))
            await(viewModel.books) { books ->
                books?.map { book -> book.title to book.bookmarks.map { it.id } } ==
                    listOf("Alpha" to listOf("other"), "Beta" to listOf("early", "late"))
            }
        }
}
