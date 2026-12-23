package org.coepoe.app.lembar.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LibrarySort
import org.coepoe.app.lembar.ui.common.BookCard
import org.coepoe.app.lembar.ui.common.BookRow
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ScanButton
import org.coepoe.app.lembar.ui.common.ScanRefreshBox
import org.coepoe.app.lembar.ui.common.label

@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    onOpenBook: (id: String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter()) }
    var asGrid by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(filter) { viewModel.show(filter) }

    Scaffold(
        topBar = {
            LembarTopBar(stringResource(R.string.library_title), onBack) {
                TextButton(onClick = { asGrid = !asGrid }) {
                    Text(stringResource(if (asGrid) R.string.library_as_list else R.string.library_as_grid))
                }
                ScanButton(scanning, onScan = { viewModel.scan() })
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            FilterControls(filter, onChange = { filter = it })
            ScanRefreshBox(scanning, onScan = { viewModel.scan() }) {
                state?.let { Books(it, asGrid, onOpenBook) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterControls(
    filter: LibraryFilter,
    onChange: (LibraryFilter) -> Unit,
) {
    OutlinedTextField(
        value = filter.query,
        onValueChange = { onChange(filter.copy(query = it)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        label = { Text(stringResource(R.string.library_search)) },
        singleLine = true,
    )
    val types = listOf(null) + BookType.entries
    PrimaryTabRow(selectedTabIndex = types.indexOf(filter.type)) {
        types.forEach { type ->
            Tab(
                selected = type == filter.type,
                onClick = { onChange(filter.copy(type = type)) },
                text = { Text(stringResource(type.tabLabel())) },
            )
        }
    }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChoiceChip(R.string.library_sort, LibrarySort.entries, filter.sort, { stringResource(it.label()) }) {
            onChange(filter.copy(sort = it))
        }
        ChoiceChip(
            title = R.string.library_status,
            choices = listOf(null) + BookStatus.entries,
            selected = filter.status,
            label = { stringResource(it?.label() ?: R.string.library_all) },
        ) { onChange(filter.copy(status = it)) }
        ChoiceChip(
            title = R.string.library_format,
            choices = listOf(null) + BookFormat.entries,
            selected = filter.format,
            label = { it?.name ?: stringResource(R.string.library_all) },
        ) { onChange(filter.copy(format = it)) }
    }
}

/** A chip reading "title: choice" that opens a menu; highlighted when a filter (a null choice means none) is set. */
@Composable
private fun <T> ChoiceChip(
    @StringRes title: Int,
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null && choices.any { it == null },
            onClick = { open = true },
            label = { Text(stringResource(R.string.library_choice, stringResource(title), label(selected))) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(label(choice)) },
                    onClick = {
                        open = false
                        onChoose(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun Books(
    state: LibraryState,
    asGrid: Boolean,
    onOpenBook: (id: String) -> Unit,
) {
    // Another filter starts at the top; the same one keeps its place on return from a book.
    val gridState = rememberSaveable(state.filter, saver = LazyGridState.Saver) { LazyGridState() }
    LazyVerticalGrid(
        columns = if (asGrid) GridCells.Adaptive(112.dp) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
    ) {
        if (state.books.isEmpty()) {
            val unfiltered = state.filter == LibraryFilter(sort = state.filter.sort)
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(if (unfiltered) R.string.library_empty else R.string.library_no_match),
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(state.books, key = { it.id }) { book ->
            if (asGrid) BookCard(book, onOpenBook) else BookRow(book, onOpenBook)
        }
    }
}

@StringRes
private fun BookType?.tabLabel(): Int =
    when (this) {
        null -> R.string.library_all
        BookType.NOVEL -> R.string.library_novels
        BookType.COMIC -> R.string.library_comics
    }

@StringRes
private fun LibrarySort.label(): Int =
    when (this) {
        LibrarySort.TITLE -> R.string.sort_title
        LibrarySort.SERIES -> R.string.sort_series
        LibrarySort.RECENTLY_ADDED -> R.string.sort_recently_added
        LibrarySort.RECENTLY_READ -> R.string.sort_recently_read
    }
