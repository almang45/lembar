package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.sqlite.SQLiteException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.data.BookmarkDao
import org.coepoe.app.lembar.data.BookmarkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
class BookmarksViewModelTest {
    private class FakeDao : BookmarkDao {
        val stored = MutableStateFlow(emptyList<BookmarkEntity>())

        override fun observe(bookId: String): Flow<List<BookmarkEntity>> = stored

        override suspend fun insert(bookmark: BookmarkEntity) = stored.update { it + bookmark }

        override suspend fun delete(id: String) = stored.update { list -> list.filter { it.id != id } }
    }

    private val dao = FakeDao()

    private fun viewModel(dao: BookmarkDao = this.dao) =
        BookmarksViewModel(SavedStateHandle(mapOf("id" to "b1", "title" to "Judul")), dao)

    private fun locator(
        progression: Double,
        totalProgression: Double,
    ) = Locator(
        href = checkNotNull(Url("chapter.xhtml")),
        mediaType = MediaType.XHTML,
        locations = Locator.Locations(progression = progression, totalProgression = totalProgression),
    )

    private suspend fun BookmarksViewModel.await(condition: (List<Bookmark>) -> Boolean) =
        withTimeout(TIMEOUT_MS) { bookmarks.first(condition) }

    @Test
    fun `bookmarks are listed in the order of the book and can be removed`() =
        runBlocking {
            val viewModel = viewModel()
            dao.insert(BookmarkEntity("damaged", "b1", "{", createdAt = 1))
            viewModel.add(locator(0.9, 0.5)) { "  Teks " + "x".repeat(500) }
            viewModel.add(locator(0.2, 0.5)) { " " }
            viewModel.add(locator(0.7, 0.1)) { null }

            val listed = viewModel.await { it.size == 3 }
            assertEquals(listOf(0.7, 0.2, 0.9), listed.map { it.locator.locations.progression })
            assertEquals(listOf(null, null, "Teks " + "x".repeat(195)), listed.map { it.excerpt })
            assertEquals(setOf("b1"), dao.stored.value.map { it.bookId }.toSet())

            viewModel.remove(listed[1].id)
            assertEquals(listOf(listed[0], listed[2]), viewModel.await { it.size == 2 })
        }

    @Test
    fun `database failures do not crash`() =
        runBlocking {
            val broken =
                object : BookmarkDao {
                    override fun observe(bookId: String) =
                        flow<List<BookmarkEntity>> { throw SQLiteException("disk full") }

                    override suspend fun insert(bookmark: BookmarkEntity) = throw SQLiteException("disk full")

                    override suspend fun delete(id: String) = throw SQLiteException("disk full")
                }
            viewModel(broken).run {
                add(locator(0.1, 0.1)) { null }
                remove("m1")
                assertEquals(emptyList<Bookmark>(), await { true })
            }
            delay(100)
            shadowOf(Looper.getMainLooper()).idle()
        }

    @Test
    fun `place is the same up to a rounding of the page`() {
        assertTrue(locator(0.4, 0.5).isAt(locator(0.4004, 0.5)))
        assertFalse(locator(0.4, 0.5).isAt(locator(0.41, 0.5)))
        assertFalse(locator(0.4, 0.5).isAt(locator(0.4, 0.5).copy(href = checkNotNull(Url("other.xhtml")))))
    }
}
