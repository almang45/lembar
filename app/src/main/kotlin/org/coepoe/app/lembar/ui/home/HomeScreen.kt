package org.coepoe.app.lembar.ui.home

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
import androidx.compose.material3.TextButton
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
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.ui.common.BookCard
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ScanButton
import org.coepoe.app.lembar.ui.common.ScanRefreshBox

@Composable
fun HomeScreen(
    onOpenBook: (id: String) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            LembarTopBar(stringResource(R.string.app_name), onBack = null) {
                ScanButton(scanning, onScan = { viewModel.scan() })
                TextButton(onClick = onOpenSources) { Text(stringResource(R.string.sources_title)) }
            }
        },
    ) { padding ->
        ScanRefreshBox(scanning, onScan = { viewModel.scan() }, Modifier.padding(padding)) {
            LazyColumn(Modifier.fillMaxSize()) {
                state?.let { shelves(it, onOpenBook, onOpenLibrary, onOpenSources) }
            }
        }
    }
}

private fun LazyListScope.shelves(
    state: HomeState,
    onOpenBook: (id: String) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSources: () -> Unit,
) {
    // Every book is in the second list, so when it is empty the library is too.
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
    if (state.continueReading.isNotEmpty()) {
        item { Shelf(stringResource(R.string.home_continue_reading), state.continueReading, onOpenBook) }
    }
    item { Shelf(stringResource(R.string.home_recently_added), state.recentlyAdded, onOpenBook) }
    item {
        Button(onClick = onOpenLibrary, modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.home_open_library))
        }
    }
}

@Composable
private fun Shelf(
    title: String,
    books: List<BookListItem>,
    onOpenBook: (id: String) -> Unit,
) {
    Column {
        Text(
            text = title,
            modifier = Modifier.padding(16.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
            items(books, key = { it.id }) { BookCard(it, onOpenBook, Modifier.width(128.dp)) }
        }
    }
}
