package org.coepoe.app.lembar.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.coepoe.app.lembar.R
import org.readium.r2.shared.publication.Locator

private const val NO_ENTRY = -1

/** So that the entry being read is not cut off at the top. */
private const val ENTRIES_BEFORE = 2

/** Deeper ones are not moved further to the side, or a narrow screen has no room for the title. */
private const val MAX_INDENT = 4

@Composable
internal fun ContentsSheet(
    contents: List<TocEntry>,
    chapter: Int?,
    page: ShownPage,
    theme: ReaderTheme,
    onJump: (Locator) -> Unit,
    onDismiss: () -> Unit,
) {
    // Null until the page has answered, as the list opens at the entry.
    val current by produceState<Int?>(null) {
        value = chapter?.let { contents.currentIndex(it, page.passed(contents.anchorsIn(it))) } ?: NO_ENTRY
    }
    ReaderSheet(theme, onDismiss, scrollable = false) {
        if (contents.isEmpty()) Text(stringResource(R.string.reader_contents_empty))
        current?.let { TocList(contents, it, onJump) }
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
