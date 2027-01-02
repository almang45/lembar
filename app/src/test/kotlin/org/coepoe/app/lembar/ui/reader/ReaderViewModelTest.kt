package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room3.Room
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationDao
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.ReadingProgressDao
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.epub.EpubOpener
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.coepoe.app.lembar.epub.png
import org.coepoe.app.lembar.source.LocalFolders
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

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
        progress: ReadingProgressDao = db.readingProgressDao(),
        savedState: SavedStateHandle = SavedStateHandle(mapOf("id" to "b1", "title" to "Judul")),
    ) = ReaderViewModel(
        savedState,
        books,
        locations,
        progress,
        LocalFolders(app),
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
                    override suspend fun setOpened(
                        id: String,
                        time: Long,
                        tocCount: Int,
                    ) = throw SQLiteException("disk full")
                }
            val locations =
                object : BookLocationDao by db.bookLocationDao() {
                    override suspend fun urisOf(bookId: String) = throw SQLiteException("disk full")
                }

            val progress =
                object : ReadingProgressDao {
                    override suspend fun get(bookId: String) = throw SQLiteException("disk full")

                    override suspend fun upsert(progress: ReadingProgressEntity) = throw SQLiteException("disk full")
                }

            assertTrue(viewModel(books = books).opened() is ReaderState.Ready)
            viewModel(progress = progress).run {
                assertTrue(opened() is ReaderState.Ready)
                onLocatorChanged(locator("chapter_00001.xhtml"))
                onPause()
            }
            assertEquals(ReaderState.Failed, viewModel(locations = locations).opened())
        }

    private fun locator(
        href: String,
        progression: Double = 0.4,
        totalProgression: Double = 0.5,
    ) = Locator(
        href = checkNotNull(Url(href)),
        mediaType = MediaType.XHTML,
        locations = Locator.Locations(progression = progression, totalProgression = totalProgression),
    )

    /** While reading. */
    private fun ReaderViewModel.onLocatorChanged(locator: Locator) = onLocatorChanged(locator, moved = true)

    private suspend fun awaitSaved(locator: Locator) =
        withTimeout(TIMEOUT_MS) {
            while (db.readingProgressDao().get("b1")?.locatorJson != locator.toJSON().toString()) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                delay(10)
            }
        }

    private fun writeBook(bytes: ByteArray) {
        val file = File(folder.root, "book.epub")
        val modified = file.lastModified()
        file.writeBytes(bytes)
        // Some file systems count in whole seconds.
        file.setLastModified(modified + 10_000)
    }

    @Test
    fun `position is stored while reading and when the screen closes`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            viewModel.opened()
            assertNull(viewModel.locator.value)

            val whileReading = locator("chapter_00002.xhtml", progression = 0.123456789)
            viewModel.onLocatorChanged(whileReading)
            awaitSaved(whileReading)
            assertEquals(0.5, db.readingProgressDao().get("b1")?.percent)

            val atTheEnd = locator("chapter_00003.xhtml", progression = 0.7)
            viewModel.onLocatorChanged(atTheEnd)
            viewModel.onPause()
            ViewModelStore().apply { put("reader", viewModel) }.clear()
            awaitSaved(atTheEnd)

            val reopened = viewModel()
            reopened.opened()
            assertEquals(atTheEnd, reopened.locator.value)
        }

    @Test
    fun `entry is stored with the position, and the number of entries with the book`() =
        runBlocking {
            val toc = """<li><a href="chapter_00001.xhtml">One</a></li><li><a href="chapter_00002.xhtml">Two</a></li>"""
            writeBook(epub(METADATA, chapters = 3, cover = null, toc = toc))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            viewModel.opened()
            val book = checkNotNull(db.bookDao().get("b1"))
            assertEquals(2 to BookStatus.READING, book.tocCount to book.status)

            val place = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(place)
            awaitSaved(place)
            // The page tells the entry only later.
            viewModel.onEntryChanged(TocPosition(2, 2, "Two"))
            viewModel.onPause()
            withTimeout(TIMEOUT_MS) { while (db.readingProgressDao().get("b1")?.tocNumber != 2) delay(10) }
            assertEquals("Two", db.readingProgressDao().get("b1")?.tocTitle)
        }

    @Test
    fun `book opens at the asked place, but only once`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            val stored = locator("chapter_00001.xhtml")
            val storedProgress = ReadingProgressEntity("b1", stored.toJSON().toString(), percent = 0.5, updatedAt = 1)
            db.readingProgressDao().upsert(storedProgress)
            val bookmark = locator("chapter_00003.xhtml", progression = 0.2, totalProgression = 0.7)
            val route = mapOf("id" to "b1", "title" to "Judul", "locatorJson" to bookmark.toJSON().toString())
            val savedState = SavedStateHandle(route)

            val viewModel = viewModel(savedState = savedState)
            viewModel.opened()
            assertEquals(bookmark, viewModel.locator.value)
            viewModel.onPause()
            awaitSaved(bookmark)

            db.readingProgressDao().upsert(storedProgress)
            val restored = viewModel(savedState = savedState)
            restored.opened()
            assertEquals(stored, restored.locator.value)
        }

    @Test
    fun `jump is stored before the page has loaded`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            viewModel.opened()
            viewModel.onLocatorChanged(locator("chapter_00001.xhtml"))
            val jumps = mutableListOf<Locator>()
            val pages = launch(Dispatchers.Unconfined) { viewModel.jumps.collect { jumps += it } }

            val target = locator("chapter_00003.xhtml", progression = 0.2, totalProgression = 0.7)
            viewModel.jumpTo(target)
            assertEquals(target, viewModel.locator.value)
            viewModel.onPause()
            awaitSaved(target)

            viewModel.jumpTo(locator("gone.xhtml", totalProgression = 0.0))
            pages.cancel()
            assertEquals(target, jumps.first())
            assertEquals(Url("chapter_00001.xhtml"), jumps.last().href)
        }

    @Test
    fun `position survives in every kind of epub`() =
        runBlocking {
            insertBook("$FILES/book.epub")
            val body = """<p><ruby>x<rt>y</rt></ruby></p><img src="cover.png" alt=""/>"""
            val books =
                listOf(
                    epub(METADATA, chapters = 2, cover = null, version = "2.0"),
                    epub(METADATA, chapters = 2, cover = png(), body = body),
                    epub(
                        METADATA,
                        chapters = 2,
                        cover = null,
                        spineAttributes = """page-progression-direction="rtl"""",
                    ),
                )
            books.forEachIndexed { index, bytes ->
                writeBook(bytes)
                val position = locator("chapter_00002.xhtml", progression = index / 10.0)
                viewModel().run {
                    assertTrue(opened() is ReaderState.Ready)
                    onLocatorChanged(position)
                    onPause()
                }
                awaitSaved(position)
                viewModel().run {
                    opened()
                    assertEquals(position, locator.value)
                }
            }
        }

    @Test
    fun `replaced file is opened again at the same place`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 2, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            val first = viewModel.opened()
            val position = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(position)

            // The same novel, generated again with more chapters.
            writeBook(epub(METADATA, chapters = 3, cover = null))
            viewModel.onResume()

            val second =
                withTimeout(TIMEOUT_MS) { viewModel.state.first { it is ReaderState.Ready && it !== first } }
            assertEquals(3, (second as ReaderState.Ready).publication.readingOrder.size)
            assertEquals(position, viewModel.locator.value)
        }

    @Test
    fun `position in a chapter that is gone becomes one as far into the book`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 4, cover = null))
            insertBook("$FILES/book.epub")

            suspend fun restored(json: String): Locator? {
                db.readingProgressDao().upsert(ReadingProgressEntity("b1", json, percent = 0.5, updatedAt = 1))
                val viewModel = viewModel()
                assertTrue(viewModel.opened() is ReaderState.Ready)
                return viewModel.locator.value
            }

            val moved = restored(locator("gone.xhtml").toJSON().toString())
            assertEquals(Url("chapter_00003.xhtml"), moved?.href)
            assertNull(restored(locator("gone.xhtml", totalProgression = 7.0).toJSON().toString()))
            assertNull(restored("damaged"))
        }

    @Test
    fun `file that is broken on resume opens at the same position once it is intact`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 2, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            viewModel.opened()
            val position = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(position)

            writeBook("half a file".toByteArray())
            viewModel.onResume()
            withTimeout(TIMEOUT_MS) { viewModel.state.first { it == ReaderState.Failed } }

            writeBook(epub(METADATA, chapters = 2, cover = null))
            viewModel.onResume()
            withTimeout(TIMEOUT_MS) { viewModel.state.first { it is ReaderState.Ready } }
            assertEquals(position, viewModel.locator.value)
        }

    @Test
    fun `provider that does not answer leaves the book open, lost access is tried again`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 2, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            val first = viewModel.opened()
            val position = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(position)

            val file = File(folder.root, "book.epub")
            val away = File(folder.root, "away.epub")
            assertTrue(file.renameTo(away))
            provider.queried.clear()
            viewModel.onResume()
            withTimeout(TIMEOUT_MS) { while (provider.queried.isEmpty()) delay(10) }
            // Time to close the book, which must not happen.
            delay(200)
            assertSame(first, viewModel.state.value)

            // The file comes back unchanged, but a page was asked for in between.
            viewModel.onAccessLost()
            assertTrue(away.renameTo(file))
            viewModel.onResume()
            withTimeout(TIMEOUT_MS) { viewModel.state.first { it is ReaderState.Ready } }
            assertEquals(position, viewModel.locator.value)
        }

    @Test
    fun `bookmark of a book that cannot open keeps the position`() =
        runBlocking {
            insertBook(REVOKED.toString())
            val stored = locator("chapter_00002.xhtml", totalProgression = 0.8)
            db.readingProgressDao().upsert(
                ReadingProgressEntity("b1", stored.toJSON().toString(), percent = 0.8, updatedAt = 1, tocNumber = 2),
            )
            val bookmark = locator("chapter_00001.xhtml", totalProgression = 0.1)
            val route = mapOf("id" to "b1", "title" to "Judul", "locatorJson" to bookmark.toJSON().toString())
            val viewModel = viewModel(savedState = SavedStateHandle(route))
            assertEquals(ReaderState.Failed, viewModel.opened())
            viewModel.onPause()
            delay(1_000)
            assertEquals(0.8, db.readingProgressDao().get("b1")?.percent)
        }

    /** Closing the screen starts the write at once, so that it is known here right after. */
    private class RecordedProgress(
        private val dao: ReadingProgressDao,
    ) : ReadingProgressDao by dao {
        val written = mutableListOf<ReadingProgressEntity>()

        override suspend fun upsert(progress: ReadingProgressEntity) {
            written += progress
            dao.upsert(progress)
        }
    }

    /** Opens a book that has only two of its four chapters for now, and was left in the last one. */
    private suspend fun openedShorter(
        stored: Locator,
        progress: ReadingProgressDao,
    ): ReaderViewModel {
        writeBook(epub(METADATA, chapters = 2, cover = null))
        insertBook("$FILES/book.epub")
        db.readingProgressDao().upsert(
            ReadingProgressEntity("b1", stored.toJSON().toString(), percent = 0.8, updatedAt = 1, tocNumber = 4),
        )
        val viewModel = viewModel(progress = progress)
        assertTrue(viewModel.opened() is ReaderState.Ready)
        assertEquals(Url("chapter_00002.xhtml"), viewModel.locator.value?.href)
        return viewModel
    }

    @Test
    fun `place in a chapter that is missing for a while comes back`() =
        runBlocking {
            val stored = locator("chapter_00004.xhtml", totalProgression = 0.8)
            val progress = RecordedProgress(db.readingProgressDao())
            val viewModel = openedShorter(stored, progress)
            val first = viewModel.state.value

            // The page reports the nearest screen once it has loaded.
            val shown = locator("chapter_00002.xhtml", progression = 0.55)
            viewModel.onLocatorChanged(shown, moved = false)
            viewModel.onEntryChanged(TocPosition(2, 2, "Two"))
            assertEquals(shown, viewModel.locator.value)
            viewModel.onPause()
            assertEquals(emptyList<ReadingProgressEntity>(), progress.written)

            writeBook(epub(METADATA, chapters = 4, cover = null))
            viewModel.onResume()
            withTimeout(TIMEOUT_MS) { viewModel.state.first { it is ReaderState.Ready && it !== first } }
            assertEquals(stored, viewModel.locator.value)
        }

    @Test
    fun `moving on from the nearest place stores the new one`() =
        runBlocking {
            val stored = locator("chapter_00004.xhtml", totalProgression = 0.8)
            val target = locator("chapter_00001.xhtml", progression = 0.2)
            val nextPage = locator("chapter_00002.xhtml", progression = 0.9)
            val moves =
                listOf<Pair<Locator, (ReaderViewModel) -> Unit>>(
                    nextPage to { it.onLocatorChanged(nextPage) },
                    target to { it.jumpTo(target) },
                )
            moves.forEach { (place, move) ->
                db.clearAllTables()
                val viewModel = openedShorter(stored, db.readingProgressDao())
                viewModel.onLocatorChanged(locator("chapter_00002.xhtml", progression = 0.55), moved = false)
                move(viewModel)
                viewModel.onPause()
                awaitSaved(place)
            }
        }

    @Test
    fun `asked place in a chapter that is missing for a while is stored, not the nearest one`() =
        runBlocking {
            val stored = locator("chapter_00001.xhtml", totalProgression = 0.1)
            val bookmark = locator("chapter_00004.xhtml", totalProgression = 0.8)
            val fromOutside = mapOf("locatorJson" to bookmark.toJSON().toString())
            for (route in listOf(fromOutside, emptyMap())) {
                db.clearAllTables()
                writeBook(epub(METADATA, chapters = 2, cover = null))
                insertBook("$FILES/book.epub")
                val json = stored.toJSON().toString()
                val progress = ReadingProgressEntity("b1", json, percent = 0.1, updatedAt = 1, tocNumber = 1)
                db.readingProgressDao().upsert(progress)
                val savedState = SavedStateHandle(mapOf("id" to "b1", "title" to "Judul") + route)
                val viewModel = viewModel(savedState = savedState)
                val first = viewModel.opened()
                if (route.isEmpty()) viewModel.jumpTo(bookmark)
                assertEquals(Url("chapter_00002.xhtml"), viewModel.locator.value?.href)
                viewModel.onLocatorChanged(locator("chapter_00002.xhtml", progression = 0.55), moved = false)
                viewModel.onEntryChanged(TocPosition(2, 2, "Two"))
                viewModel.onPause()
                awaitSaved(bookmark)
                assertNull(db.readingProgressDao().get("b1")?.tocNumber)

                writeBook(epub(METADATA, chapters = 4, cover = null))
                viewModel.onResume()
                withTimeout(TIMEOUT_MS) { viewModel.state.first { it is ReaderState.Ready && it !== first } }
                assertEquals(bookmark, viewModel.locator.value)
            }
        }

    @Test
    fun `position that could not be read is not overwritten`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            val progress = RecordedProgress(db.readingProgressDao())
            val unreadable =
                object : ReadingProgressDao by progress {
                    override suspend fun get(bookId: String) = throw SQLiteException("busy")
                }
            val viewModel = viewModel(progress = unreadable)
            assertTrue(viewModel.opened() is ReaderState.Ready)
            viewModel.onLocatorChanged(locator("chapter_00001.xhtml"))
            viewModel.onPause()
            assertEquals(emptyList<ReadingProgressEntity>(), progress.written)
        }

    @Test
    fun `damaged position is overwritten`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            db.readingProgressDao().upsert(ReadingProgressEntity("b1", "damaged", percent = 0.5, updatedAt = 1))
            val viewModel = viewModel()
            viewModel.opened()
            val position = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(position)
            viewModel.onPause()
            awaitSaved(position)
        }

    @Test
    fun `late report after a failure does not change the position`() =
        runBlocking {
            writeBook(epub(METADATA, chapters = 3, cover = null))
            insertBook("$FILES/book.epub")
            val viewModel = viewModel()
            viewModel.opened()
            val position = locator("chapter_00002.xhtml")
            viewModel.onLocatorChanged(position)
            viewModel.onAccessLost()
            viewModel.onLocatorChanged(locator("chapter_00001.xhtml"))
            assertEquals(position, viewModel.locator.value)
        }

    private companion object {
        const val FILES = "content://org.example.files"
        val REVOKED = "content://org.example.documents/document/revoked".toUri()
    }
}
