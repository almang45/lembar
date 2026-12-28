package org.coepoe.app.lembar.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.cover.BookCover
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.ui.common.bookProgressDescription
import org.coepoe.app.lembar.ui.common.bookProgressText
import org.coepoe.app.lembar.ui.common.entriesLeft
import org.coepoe.app.lembar.ui.common.progress

/** What can be done with a book in the library. */
internal class LibraryActions(
    val onOpen: (BookListItem) -> Unit,
    val onInfo: (BookListItem) -> Unit,
    val onFinished: (BookListItem, finished: Boolean) -> Unit,
    val onDelete: (BookListItem) -> Unit,
)

/** Comics get their reader in F3. */
internal fun BookListItem.canRead() = format == BookFormat.EPUB

/** What a tap does, for a screen reader. */
@StringRes
internal fun BookListItem.openLabel(): Int = if (canRead()) R.string.read else R.string.open_details

@Composable
internal fun LibraryCard(
    book: BookListItem,
    actions: LibraryActions,
) {
    val resources = LocalResources.current
    Column(
        Modifier
            .clickable(onClickLabel = stringResource(book.openLabel())) { actions.onOpen(book) }
            .padding(8.dp),
    ) {
        Box {
            // No description: the title is read right after it.
            BookCover(book.coverPath, contentDescription = null, Modifier.fillMaxWidth())
            // Read out with the progress.
            book.entriesLeft?.let {
                Badge(
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clearAndSetSemantics {},
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { Text(stringResource(R.string.library_left, it)) }
            }
        }
        Text(
            text = book.title,
            modifier = Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            // So that the bars of a row are in line.
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = { book.progress.toFloat() },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = resources.bookProgressText(book),
                modifier =
                    Modifier
                        .weight(1f)
                        .semantics { contentDescription = resources.bookProgressDescription(book) },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BookMenu(book, actions)
        }
    }
}

@Composable
internal fun BookMenu(
    book: BookListItem,
    actions: LibraryActions,
) {
    var open by remember { mutableStateOf(false) }
    val finished = book.status == BookStatus.FINISHED

    @Composable
    fun Item(
        @StringRes label: Int,
        action: () -> Unit,
    ) = DropdownMenuItem(
        text = { Text(stringResource(label)) },
        onClick = {
            open = false
            action()
        },
    )
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.library_menu, book.title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Item(R.string.library_info) { actions.onInfo(book) }
            Item(if (finished) R.string.library_mark_unfinished else R.string.library_mark_finished) {
                actions.onFinished(book, !finished)
            }
            Item(R.string.library_delete) { actions.onDelete(book) }
        }
    }
}

@Composable
internal fun DeleteDialog(
    book: BookListItem,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = {
        TextButton(
            onClick = {
                onDismiss()
                onDelete()
            },
        ) { Text(stringResource(R.string.library_delete)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(R.string.library_delete_title, book.title)) },
    text = { Text(stringResource(R.string.library_delete_text)) },
)
