package org.coepoe.app.lembar.book

import android.net.Uri
import androidx.core.net.toUri
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.epub.png
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookEditorTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val covers = CoverStore(app)
    private val editor = BookEditor(app, db, covers)
    private val book =
        BookEntity(
            id = "b1",
            identity = "epub:1",
            type = BookType.NOVEL,
            format = BookFormat.EPUB,
            title = "Judul",
            authors = "Penulis",
            status = BookStatus.READING,
            addedAt = 1,
        )
    private val edit = BookEdit(title = " Baru ", authors = " ", series = " Saga ", seriesIndex = 1.5)

    @Before
    fun setUp() = runBlocking { db.bookDao().insert(book) }

    @After
    fun close() = db.close()

    private fun stored() = runBlocking { checkNotNull(db.libraryDao().observeDetails("b1").first()) }

    private fun save(edit: BookEdit) = runBlocking { editor.save("b1", edit) }

    private fun image(bytes: ByteArray): Uri = temporary.newFile().apply { writeBytes(bytes) }.toUri()

    @Test
    fun `edit is trimmed, locked and leaves the reading state alone`() {
        save(edit)

        val details = stored()
        assertEquals("Saga", details.seriesName)
        assertEquals(
            book.copy(
                title = "Baru",
                authors = null,
                seriesId = details.book.seriesId,
                seriesIndex = 1.5,
                metadataLocked = true,
            ),
            details.book,
        )

        save(edit.copy(series = ""))
        assertEquals(null, stored().seriesName)
    }

    @Test
    fun `picked cover replaces the old file`() {
        save(edit.copy(cover = image(png())))
        val first = File(checkNotNull(stored().book.coverPath))
        assertTrue(first.isFile)

        save(edit)
        assertEquals(first.path, stored().book.coverPath)

        save(edit.copy(cover = image(png(size = 20))))
        assertTrue(File(checkNotNull(stored().book.coverPath)).isFile)
        assertFalse(first.exists())
    }

    @Test
    fun `unusable cover changes nothing`() {
        listOf(image("text".toByteArray()), File(temporary.root, "missing").toUri()).forEach {
            assertThrows(UnusableCoverException::class.java) { save(edit.copy(cover = it)) }
        }

        assertEquals(book, stored().book)
    }

    @Test
    fun `cover too large for the memory is unusable`() {
        val uri = "content://images/1".toUri()
        val stream =
            object : InputStream() {
                override fun read(): Int = throw OutOfMemoryError()
            }
        shadowOf(app.contentResolver).registerInputStream(uri, stream)

        assertThrows(UnusableCoverException::class.java) { save(edit.copy(cover = uri)) }

        assertEquals(book, stored().book)
    }
}
