package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room3.Room
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationDao
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.epub.EpubOpener
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

private const val TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
class ReaderViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private lateinit var provider: FolderProvider

    @Before
    fun setUp() {
        provider = Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files")
        provider.root = folder.root
        shadowOf(app.contentResolver).registerInputStreamSupplier(REVOKED) { throw SecurityException("no grant") }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun insertBook(vararg uris: String) {
        db.sourceDao().insert(SourceEntity("s1", SourceKind.LOCAL_TREE, "Folder", "content://tree/1"))
        db.bookDao().insert(BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Judul", addedAt = 1))
        uris.forEach { db.bookLocationDao().upsert(BookLocationEntity(it, "b1", "s1", it)) }
    }

    private fun viewModel(
        books: BookDao = db.bookDao(),
        locations: BookLocationDao = db.bookLocationDao(),
    ) =
        ReaderViewModel(
            SavedStateHandle(mapOf("id" to "b1", "title" to "Judul")),
            books,
            locations,
            EpubOpener(app),
        )

    private suspend fun ReaderViewModel.opened() = withTimeout(TIMEOUT_MS) { state.first { it != ReaderState.Opening } }

    @Test
    fun `opens the first location that works and closes it with the screen`() =
        runBlocking {
            File(folder.root, "broken.epub").writeText("not a zip")
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 2, cover = null))
            insertBook(REVOKED.toString(), "$FILES/broken.epub", "$FILES/book.epub")

            val viewModel = viewModel()
            val state = viewModel.opened()

            val chapters = (state as ReaderState.Ready).publication.readingOrder.map { it.href.toString() }
            assertEquals(listOf("chapter_00001.xhtml", "chapter_00002.xhtml"), chapters)
            assertNotNull(db.bookDao().get("b1")?.lastOpenedAt)

            assertTrue(provider.opened.any { it.fileDescriptor.valid() })
            ViewModelStore().apply { put("reader", viewModel) }.clear()
            withTimeout(TIMEOUT_MS) {
                while (provider.opened.any { it.fileDescriptor.valid() }) {
                    // Readium closes the stream there.
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10)
                }
            }
        }

    @Test
    fun `book without a usable location fails and is not marked as opened`() =
        runBlocking {
            insertBook(REVOKED.toString())

            assertEquals(ReaderState.Failed, viewModel().opened())
            assertNull(db.bookDao().get("b1")?.lastOpenedAt)
        }

    @Test
    fun `book without a first page fails`() =
        runBlocking {
            // Only the cover page, which is not part of the reading order.
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 0, cover = null))
            insertBook("$FILES/book.epub")

            assertEquals(ReaderState.Failed, viewModel().opened())
        }

    @Test
    fun `database failures do not crash`() =
        runBlocking {
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 1, cover = null))
            insertBook("$FILES/book.epub")
            val books =
                object : BookDao by db.bookDao() {
                    override suspend fun setLastOpenedAt(
                        id: String,
                        time: Long,
                    ) = throw SQLiteException("disk full")
                }
            val locations =
                object : BookLocationDao by db.bookLocationDao() {
                    override suspend fun urisOf(bookId: String) = throw SQLiteException("disk full")
                }

            assertTrue(viewModel(books = books).opened() is ReaderState.Ready)
            assertEquals(ReaderState.Failed, viewModel(locations = locations).opened())
        }

    private companion object {
        const val FILES = "content://org.example.files"
        val REVOKED = "content://org.example.documents/document/revoked".toUri()
    }
}
