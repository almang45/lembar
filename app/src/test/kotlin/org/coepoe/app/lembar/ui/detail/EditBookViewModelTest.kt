package org.coepoe.app.lembar.ui.detail

import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.coepoe.app.lembar.book.BookEdit
import org.coepoe.app.lembar.book.BookEditor
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.epub.png
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditBookViewModelTest {
    init {
        // Before the fields: a ViewModel keeps the Main dispatcher it was created with.
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    private val app = RuntimeEnvironment.getApplication()
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val viewModel =
        EditBookViewModel(
            SavedStateHandle(mapOf("id" to "b1")),
            db.libraryDao(),
            BookEditor(app, db, CoverStore(app)),
        )

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `leaving during a save still stores the edit`() =
        runBlocking {
            db.bookDao().insert(BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Judul", addedAt = 1))
            // The save waits here until the screen is gone.
            val left = CountDownLatch(1)
            val cover = "content://images/1".toUri()
            shadowOf(app.contentResolver).registerInputStreamSupplier(cover) {
                left.await(10, TimeUnit.SECONDS)
                ByteArrayInputStream(png())
            }

            val saving = viewModel.save(BookEdit("Baru", authors = "", series = "", seriesIndex = null, cover = cover))
            ViewModelStore().apply { put("edit", viewModel) }.clear()
            left.countDown()
            saving.join()

            assertEquals("Baru", db.bookDao().get("b1")?.title)
        }
}
