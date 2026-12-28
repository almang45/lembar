package org.coepoe.app.lembar.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.cover.BookCover
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus

/** Without a description: the title is read right after it. */
@Composable
internal fun BadgedCover(
    coverPath: String?,
    badge: String?,
    badgeModifier: Modifier = Modifier,
) = Box {
    BookCover(coverPath, contentDescription = null, Modifier.fillMaxWidth())
    badge?.let {
        Badge(
            modifier = badgeModifier.align(Alignment.TopEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) { Text(it) }
    }
}

/** Cover above title and [details], for shelves. */
@Composable
fun BookCard(
    book: BookListItem,
    onOpen: (id: String) -> Unit,
    modifier: Modifier = Modifier,
    @StringRes openLabel: Int = R.string.open_details,
    badge: String? = null,
    details: List<String> = listOfNotNull(book.subtitle()),
) {
    Column(modifier.opensBook(book, onOpen, openLabel).padding(8.dp)) {
        BadgedCover(book.coverPath, badge)
        Text(
            text = book.title,
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        details.forEach {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun BookRow(
    book: BookListItem,
    onOpen: (id: String) -> Unit,
    modifier: Modifier = Modifier,
    @StringRes openLabel: Int = R.string.open_details,
    menu: @Composable (() -> Unit)? = null,
) {
    ListItem(
        modifier = modifier.opensBook(book, onOpen, openLabel),
        supportingContent =
            book.subtitle()?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { BookCover(book.coverPath, contentDescription = null, Modifier.width(48.dp)) },
        trailingContent = menu,
    ) {
        Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** "Series #10.5", or the name alone for a book without a number. */
@Composable
fun seriesLabel(
    name: String,
    index: Double?,
): String = if (index == null) name else stringResource(R.string.series_numbered, name, formatIndex(index))

/** Without the ".0" of whole numbers. */
fun formatIndex(index: Double): String =
    index
        .toBigDecimal()
        .stripTrailingZeros()
        .toPlainString()

@Composable
private fun BookListItem.subtitle(): String? = seriesName?.let { seriesLabel(it, seriesIndex) } ?: authors

@Composable
private fun Modifier.opensBook(
    book: BookListItem,
    onOpen: (id: String) -> Unit,
    @StringRes label: Int = R.string.open_details,
): Modifier = clickable(onClickLabel = stringResource(label)) { onOpen(book.id) }

@StringRes
fun BookStatus.label(): Int =
    when (this) {
        BookStatus.UNREAD -> R.string.status_unread
        BookStatus.READING -> R.string.status_reading
        BookStatus.FINISHED -> R.string.status_finished
    }
