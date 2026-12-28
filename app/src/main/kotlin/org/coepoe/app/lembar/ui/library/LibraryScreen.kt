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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LibrarySort
import org.coepoe.app.lembar.ui.common.BookRow
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ScanButton
import org.coepoe.app.lembar.ui.common.ScanRefreshBox
import org.coepoe.app.lembar.ui.common.ShowMessage
import org.coepoe.app.lembar.ui.common.label

private const val GRID_COLUMNS = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onRead: (id: String, title: String, locatorJson: String?) -> Unit,
    onOpenDetails: (id: String) -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var asGrid by rememberSaveable { mutableStateOf(true) }
    var showBookmarks by rememberSaveable { mutableStateOf(false) }
    // Keeps the filter and the scroll position of the tab that is not shown.
    val tabs = rememberSaveableStateHolder()

    ShowMessage(message, snackbar, onShown = { viewModel.messageShown() })
    Scaffold(
        topBar = {
            LembarTopBar(stringResource(R.string.library_title), onBack = null) {
                if (!showBookmarks) {
                    TextButton(onClick = { asGrid = !asGrid }) {
                        Text(stringResource(if (asGrid) R.string.library_as_list else R.string.library_as_grid))
                    }
                }
                ScanButton(scanning, onScan = { viewModel.scan() })
            }
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(selectedTabIndex = if (showBookmarks) 1 else 0) {
                listOf(false to R.string.library_reading, true to R.string.reader_bookmarks).forEach { (tab, label) ->
                    Tab(
                        selected = tab == showBookmarks,
                        onClick = { showBookmarks = tab },
                        text = { Text(stringResource(label)) },
                    )
                }
            }
            tabs.SaveableStateProvider(showBookmarks) {
                if (showBookmarks) {
                    LibraryBookmarks(onOpen = { book, at -> onRead(book.bookId, book.title, at.toJSON().toString()) })
                } else {
                    Reading(viewModel, scanning, asGrid, onRead = { onRead(it.id, it.title, null) }, onOpenDetails)
                }
            }
        }
    }
}

@Composable
private fun Reading(
    viewModel: LibraryViewModel,
    scanning: Boolean,
    asGrid: Boolean,
    onRead: (BookListItem) -> Unit,
    onOpenDetails: (id: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter()) }
    var toDelete by remember { mutableStateOf<BookListItem?>(null) }
    LaunchedEffect(filter) { viewModel.show(filter) }

    FilterControls(filter, onChange = { filter = it }, sort, onSort = { viewModel.setSort(it) })
    ScanRefreshBox(scanning, onScan = { viewModel.scan() }) {
        val actions =
            LibraryActions(
                onOpen = { if (it.canRead()) onRead(it) else onOpenDetails(it.id) },
                onInfo = { onOpenDetails(it.id) },
                onFinished = { book, finished -> viewModel.setFinished(book.id, finished) },
                onDelete = { toDelete = it },
            )
        state?.let { Books(it, asGrid, actions) }
    }
    toDelete?.let {
        DeleteDialog(it, onDelete = { viewModel.delete(it.id) }, onDismiss = { toDelete = null })
    }
}

@Composable
private fun FilterControls(
    filter: LibraryFilter,
    onChange: (LibraryFilter) -> Unit,
    sort: LibrarySort?,
    onSort: (LibrarySort) -> Unit,
) {
    OutlinedTextField(
        value = filter.query,
        onValueChange = { onChange(filter.copy(query = it)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        label = { Text(stringResource(R.string.library_search)) },
        singleLine = true,
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sort?.let { ChoiceChip(R.string.library_sort, LibrarySort.entries, it, { stringResource(it.label()) }, onSort) }
        ChoiceChip(
            title = R.string.library_type,
            choices = listOf(null) + BookType.entries,
            selected = filter.type,
            label = { stringResource(it.label()) },
        ) { onChange(filter.copy(type = it)) }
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
    actions: LibraryActions,
) {
    // Another filter or order starts at the top; the same one keeps its place on return from a book.
    val gridState = rememberSaveable(state.filter, state.sort, saver = LazyGridState.Saver) { LazyGridState() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (asGrid) GRID_COLUMNS else 1),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
    ) {
        if (state.books.isEmpty()) {
            val unfiltered = state.filter == LibraryFilter()
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(if (unfiltered) R.string.library_empty else R.string.library_no_match),
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(state.books, key = { it.id }) { book ->
            if (asGrid) {
                LibraryCard(book, actions)
            } else {
                BookRow(book, { actions.onOpen(book) }, openLabel = book.openLabel()) { BookMenu(book, actions) }
            }
        }
    }
}

@StringRes
private fun BookType?.label(): Int =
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
        LibrarySort.PROGRESS -> R.string.sort_progress
    }
