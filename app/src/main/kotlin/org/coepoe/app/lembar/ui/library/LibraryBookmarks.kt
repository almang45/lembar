package org.coepoe.app.lembar.ui.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.reader.BookmarkText
import org.readium.r2.shared.publication.Locator

@Composable
internal fun LibraryBookmarks(
    onOpen: (BookBookmarks, Locator) -> Unit,
    viewModel: LibraryBookmarksViewModel = hiltViewModel(),
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        if (books?.isEmpty() == true) {
            item { Text(stringResource(R.string.library_bookmarks_empty), Modifier.padding(16.dp)) }
        }
        books.orEmpty().forEach { book ->
            item(key = book.bookId) {
                Text(
                    text = book.title,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(book.bookmarks, key = { it.id }) { bookmark ->
                BookmarkText(bookmark, onOpen = { onOpen(book, it) }, Modifier.fillMaxWidth(), inset = 16.dp)
            }
        }
    }
}
