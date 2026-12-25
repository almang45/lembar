package org.coepoe.app.lembar.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.cover.BookCover
import org.coepoe.app.lembar.data.BookDetails
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.label
import org.coepoe.app.lembar.ui.common.seriesLabel

@Composable
fun BookScreen(
    onBack: () -> Unit,
    onEdit: (id: String) -> Unit,
    onRead: (id: String, title: String) -> Unit,
    onOpenSeries: (id: String, name: String) -> Unit,
    viewModel: BookViewModel = hiltViewModel(),
) {
    val details by viewModel.details.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            LembarTopBar(stringResource(R.string.book_title), onBack) {
                details?.let { EditButton(it.book.title, onEdit = { onEdit(it.book.id) }) }
            }
        },
    ) { padding ->
        details?.let { Details(it, onRead, onOpenSeries, Modifier.padding(padding)) }
    }
}

@Composable
private fun EditButton(
    title: String,
    onEdit: () -> Unit,
) {
    val description = stringResource(R.string.edit_named, title)
    TextButton(onClick = onEdit, modifier = Modifier.semantics { contentDescription = description }) {
        Text(stringResource(R.string.edit))
    }
}

@Composable
private fun Details(
    details: BookDetails,
    onRead: (id: String, title: String) -> Unit,
    onOpenSeries: (id: String, name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val book = details.book
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            BookCover(book.coverPath, stringResource(R.string.cover_of, book.title), Modifier.width(128.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                book.authors?.let { Text(it) }
                Text(stringResource(R.string.book_status_format, stringResource(book.status.label()), book.format.name))
            }
        }
        // Comics get their reader in F3.
        if (book.format == BookFormat.EPUB) {
            Button(onClick = { onRead(book.id, book.title) }) { Text(stringResource(R.string.read)) }
        }
        if (book.seriesId != null && details.seriesName != null) {
            TextButton(onClick = { onOpenSeries(book.seriesId, details.seriesName) }) {
                Text(stringResource(R.string.book_series, seriesLabel(details.seriesName, book.seriesIndex)))
            }
        }
        book.description?.let { description -> Text(remember(description) { plainText(description) }) }
    }
}

/** EPUB descriptions often hold HTML. Parsing would join the lines of a text without any. */
private fun plainText(description: String): String =
    if ('<' in description) {
        HtmlCompat.fromHtml(description, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
    } else {
        description
    }
