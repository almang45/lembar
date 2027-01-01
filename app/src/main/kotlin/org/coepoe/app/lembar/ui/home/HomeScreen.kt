package org.coepoe.app.lembar.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.ui.common.BookCard
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ScanButton
import org.coepoe.app.lembar.ui.common.ScanRefreshBox
import org.coepoe.app.lembar.ui.common.newEntries
import org.coepoe.app.lembar.ui.common.progress
import org.coepoe.app.lembar.ui.reader.progressText

@Composable
fun HomeScreen(
    onRead: (BookListItem) -> Unit,
    onOpenDetails: (id: String) -> Unit,
    onOpenSources: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            LembarTopBar(stringResource(R.string.app_name), onBack = null) {
                ScanButton(scanning, onScan = { viewModel.scan() })
            }
        },
        bottomBar = bottomBar,
    ) { padding ->
        ScanRefreshBox(scanning, onScan = { viewModel.scan() }, Modifier.padding(padding)) {
            LazyColumn(Modifier.fillMaxSize()) {
                state?.let { shelves(it, onRead, onOpenDetails, onOpenSources) }
            }
        }
    }
}

private fun LazyListScope.shelves(
    state: HomeState,
    onRead: (BookListItem) -> Unit,
    onOpenDetails: (id: String) -> Unit,
    onOpenSources: () -> Unit,
) {
    if (state.folderLost) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.home_folder_lost), color = MaterialTheme.colorScheme.error)
                Button(onClick = onOpenSources, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.reader_open_sources))
                }
            }
        }
    }
    // Every book is in the last list, so when it is empty the library is too.
    if (state.recentlyAdded.isEmpty()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.library_empty))
                Button(onClick = onOpenSources, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.home_choose_folders))
                }
            }
        }
        return
    }
    shelf(R.string.home_continue_reading, state.continueReading) { book ->
        val percent = LocalResources.current.progressText(book.progress)
        BookCard(
            book,
            onOpen = { onRead(book) },
            modifier = Modifier.width(176.dp),
            openLabel = R.string.read,
            details = listOfNotNull(percent, book.tocTitle),
        )
    }
    shelf(R.string.home_new_chapters, state.newChapters) { book ->
        BookCard(
            book,
            onOpen = { onRead(book) },
            modifier = Modifier.width(128.dp),
            openLabel = R.string.read,
            badge = book.newEntries?.let { stringResource(R.string.home_new, it) },
        )
    }
    shelf(R.string.home_recently_added, state.recentlyAdded) { book ->
        BookCard(book, onOpenDetails, Modifier.width(128.dp))
    }
}

/** Nothing without [books]. */
private fun LazyListScope.shelf(
    @StringRes title: Int,
    books: List<BookListItem>,
    card: @Composable (BookListItem) -> Unit,
) {
    if (books.isEmpty()) return
    item(key = title) {
        Text(
            text = stringResource(title),
            modifier = Modifier.padding(16.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
            items(books, key = { it.id }) { card(it) }
        }
    }
}
