package org.coepoe.app.lembar.ui.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.data.BookmarkDao
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.ui.ReaderRoute
import org.coepoe.app.lembar.ui.common.stateWhileShown
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

private const val MAX_EXCERPT = 200

data class Bookmark(
    val id: String,
    val locator: Locator,
    val excerpt: String?,
)

@HiltViewModel
class BookmarksViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val dao: BookmarkDao,
    ) : ViewModel() {
        private val bookId = savedState.toRoute<ReaderRoute>().id

        /** In the order of the book. */
        val bookmarks: StateFlow<List<Bookmark>> =
            dao
                .observe(bookId)
                .map { it.toBookmarks() }
                .catch {
                    Timber.w("reading the bookmarks failed: %s", it.javaClass.simpleName)
                    emit(emptyList())
                }.stateWhileShown(viewModelScope, emptyList())

        /** Not lost when the reader closes before [excerpt] has the text from the page. */
        fun add(
            locator: Locator,
            excerpt: suspend () -> String?,
        ) = change("adding a bookmark") {
            dao.insert(
                BookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    bookId = bookId,
                    locatorJson = locator.toJSON().toString(),
                    excerpt = excerpt()?.trim()?.take(MAX_EXCERPT)?.ifEmpty { null },
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }

        fun remove(id: String) = change("removing a bookmark") { dao.delete(id) }

        private fun change(
            action: String,
            write: suspend () -> Unit,
        ) {
            // The screen may close right after.
            viewModelScope.launch { withContext(NonCancellable) { orNull(action, write) } }
        }
    }

// The first alone is the same for all places on about a page.
private val IN_BOOK_ORDER =
    compareBy<Bookmark>({ it.locator.locations.totalProgression }, { it.locator.locations.progression })

/** In the order of the book, without those that cannot be read. */
internal fun List<BookmarkEntity>.toBookmarks(): List<Bookmark> =
    mapNotNull { stored -> parseLocator(stored.locatorJson)?.let { Bookmark(stored.id, it, stored.excerpt) } }
        .sortedWith(IN_BOOK_ORDER)

/** Null when it is damaged. */
internal fun parseLocator(json: String): Locator? =
    try {
        Locator.fromJSON(JSONObject(json))
    } catch (e: JSONException) {
        Timber.w("a stored place cannot be read: %s", e.javaClass.simpleName)
        null
    }
