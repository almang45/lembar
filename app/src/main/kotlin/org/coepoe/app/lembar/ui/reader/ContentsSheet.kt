package org.coepoe.app.lembar.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.epub.TocEntry
import org.readium.r2.shared.publication.Locator

private const val NO_ENTRY = -1

/** So that the entry being read is not cut off at the top. */
private const val ENTRIES_BEFORE = 2

/** Deeper ones are not moved further to the side, or a narrow screen has no room for the title. */
private const val MAX_INDENT = 4

@Composable
internal fun ContentsSheet(
    contents: List<TocEntry>,
    bookmarks: BookmarksViewModel,
    chapter: Int?,
    page: ShownPage,
    theme: ReaderTheme,
    onJump: (Locator) -> Unit,
    onDismiss: () -> Unit,
) {
    // Null until the page has answered, as the list opens at the entry.
    val current by produceState<Int?>(null) {
        value = chapter?.let { page.currentEntry(contents, it) } ?: NO_ENTRY
    }
    var showBookmarks by rememberSaveable { mutableStateOf(false) }
    ReaderSheet(theme, onDismiss, scrollable = false) {
        TwoChoices(
            selected = showBookmarks,
            labels = listOf(false to R.string.reader_contents, true to R.string.reader_bookmarks),
            onSelect = { showBookmarks = it },
        )
        if (showBookmarks) {
            BookmarkList(bookmarks, onJump)
        } else {
            if (contents.isEmpty()) Text(stringResource(R.string.reader_contents_empty))
            current?.let { TocList(contents, it, onJump) }
        }
    }
}

@Composable
private fun TocList(
    contents: List<TocEntry>,
    current: Int,
    onJump: (Locator) -> Unit,
) {
    val list = rememberLazyListState((current - ENTRIES_BEFORE).coerceAtLeast(0))
    LazyColumn(state = list) {
        itemsIndexed(contents) { index, entry -> TocRow(entry, index == current, onJump) }
    }
}

@Composable
private fun TocRow(
    entry: TocEntry,
    isCurrent: Boolean,
    onJump: (Locator) -> Unit,
) {
    Text(
        entry.title,
        Modifier
            .fillMaxWidth()
            .clickable(enabled = entry.locator != null) { entry.locator?.let(onJump) }
            .semantics { selected = isCurrent }
            .heightIn(min = 48.dp)
            .wrapContentHeight()
            .padding(start = 16.dp * entry.depth.coerceAtMost(MAX_INDENT), top = 8.dp, bottom = 8.dp),
        // Not the colour alone, which is hard to tell apart in some themes.
        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        fontWeight = if (isCurrent) FontWeight.Bold else null,
    )
}

@Composable
private fun BookmarkList(
    viewModel: BookmarksViewModel,
    onJump: (Locator) -> Unit,
) {
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    if (bookmarks.isEmpty()) Text(stringResource(R.string.reader_bookmarks_empty))
    LazyColumn {
        items(bookmarks, key = { it.id }) { bookmark ->
            BookmarkRow(bookmark, onJump, onRemove = { viewModel.remove(bookmark.id) })
        }
    }
}

@Composable
private fun BookmarkRow(
    bookmark: Bookmark,
    onJump: (Locator) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BookmarkText(bookmark, onJump, Modifier.weight(1f))
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_bookmark_filled), stringResource(R.string.reader_bookmark_remove))
        }
    }
}

/** Where [bookmark] is and the text there; the [inset] at the sides can be tapped as well. */
@Composable
internal fun BookmarkText(
    bookmark: Bookmark,
    onOpen: (Locator) -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = 0.dp,
) {
    val locator = bookmark.locator
    val percent = LocalResources.current.progressText(locator.locations.totalProgression)
    Column(modifier.clickable { onOpen(locator) }.padding(horizontal = inset, vertical = 8.dp)) {
        Text(listOfNotNull(percent.ifEmpty { null }, locator.title).joinToString(" · "))
        bookmark.excerpt?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
