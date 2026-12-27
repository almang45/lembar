package org.coepoe.app.lembar.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.epub.MAX_SEARCH_HITS
import org.readium.r2.shared.publication.Locator

@Composable
internal fun SearchSheet(
    viewModel: SearchViewModel,
    theme: ReaderTheme,
    onSearch: (String) -> Unit,
    onJump: (Locator) -> Unit,
    onDismiss: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shown by viewModel.shown.collectAsStateWithLifecycle()
    ReaderSheet(theme, onDismiss, scrollable = false) {
        SearchField(state?.query.orEmpty(), onSearch)
        state?.let {
            StatusText(it)
            // A new list for a new search, which starts at the top.
            HitList(it, shown, onJump)
        }
    }
}

@Composable
private fun SearchField(
    initial: String,
    onSearch: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(initial) }
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        // It covers the results.
        keyboard?.hide()
        onSearch(query)
    }
    OutlinedTextField(
        value = query,
        onValueChange = {
            query = it
            if (it.isEmpty()) onSearch(it)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.reader_search_label)) },
        trailingIcon = {
            IconButton(onClick = search) {
                Icon(painterResource(R.drawable.ic_search), stringResource(R.string.reader_search))
            }
        },
        // Not on every letter: each search reads the whole book.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        singleLine = true,
    )
}

@Composable
private fun StatusText(state: SearchState) {
    val text =
        when (state.status) {
            SearchStatus.RUNNING -> null
            SearchStatus.DONE -> if (state.hits.isEmpty()) stringResource(R.string.reader_search_nothing) else null
            SearchStatus.LIMITED -> stringResource(R.string.reader_search_limited, MAX_SEARCH_HITS)
            SearchStatus.FAILED -> stringResource(R.string.reader_search_failed)
        }
    if (state.status == SearchStatus.RUNNING) LinearProgressIndicator(Modifier.fillMaxWidth())
    text?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

@Composable
private fun HitList(
    state: SearchState,
    shown: Locator?,
    onJump: (Locator) -> Unit,
) = key(state.query) {
    val list = rememberLazyListState(state.hits.indexOfFirst { it.locator == shown }.coerceAtLeast(0))
    LazyColumn(state = list) {
        items(state.hits) { HitRow(it, onJump) }
    }
}

@Composable
private fun HitRow(
    hit: SearchHit,
    onJump: (Locator) -> Unit,
) {
    val percent = LocalResources.current.progressText(hit.locator.locations.totalProgression)
    Column(Modifier.fillMaxWidth().clickable { onJump(hit.locator) }.padding(vertical = 8.dp)) {
        Text(
            listOfNotNull(percent.ifEmpty { null }, hit.locator.title).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            buildAnnotatedString {
                append(hit.before)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(hit.match) }
                append(hit.after)
            },
        )
    }
}
