package org.coepoe.app.lembar.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.ui.common.BookRow
import org.coepoe.app.lembar.ui.common.LembarTopBar

@Composable
fun SeriesScreen(
    onBack: () -> Unit,
    onOpenBook: (id: String) -> Unit,
    viewModel: SeriesViewModel = hiltViewModel(),
) {
    val books by viewModel.books.collectAsStateWithLifecycle()

    Scaffold(topBar = { LembarTopBar(viewModel.name, onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(books, key = { it.id }) { BookRow(it, onOpenBook) }
        }
    }
}
