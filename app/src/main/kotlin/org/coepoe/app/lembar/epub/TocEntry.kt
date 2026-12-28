package org.coepoe.app.lembar.epub

import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.Url

/**
 * A line of the table of contents. [chapter] is where its file is in the reading order, and [anchor] a place in that
 * file. Without a [locator] it is only a heading, or leads out of the book.
 */
data class TocEntry(
    val title: String,
    val depth: Int,
    val chapter: Int? = null,
    val anchor: String? = null,
    val locator: Locator? = null,
)

/** The table of contents from top to bottom, with every entry before the ones under it. */
internal suspend fun Publication.tocEntries(): List<TocEntry> =
    // Not the locators of Readium's links, which do not tell how far into the book they are.
    tocEntries(starts = positionsByReadingOrder().map { it.firstOrNull() })

/** How many entries lead into the book, without the positions, which take a look at every file. */
internal fun Publication.tocCount(): Int = tocEntries(starts = emptyList()).count { it.chapter != null }

private fun Publication.tocEntries(starts: List<Locator?>): List<TocEntry> {
    // Looking a link up in the reading order takes too long for thousands of chapters.
    val chapters = mutableMapOf<Url, Int>()
    readingOrder.forEachIndexed { index, link -> chapters.putIfAbsent(link.url().file(), index) }

    fun Link.toEntry(
        title: String,
        depth: Int,
    ): TocEntry {
        val chapter = chapters[url().file()]
        val anchor = url().fragment?.ifEmpty { null }
        val start = chapter?.let(starts::getOrNull)
        val locator = start?.copy(locations = start.locations.copy(fragments = listOfNotNull(anchor)))
        return TocEntry(title, depth, chapter, anchor, locator)
    }

    fun List<Link>.flatten(depth: Int): List<TocEntry> =
        flatMap { link ->
            val title = link.title?.trim()?.ifEmpty { null } ?: return@flatMap link.children.flatten(depth)
            listOf(link.toEntry(title, depth)) + link.children.flatten(depth + 1)
        }
    return tableOfContents.flatten(depth = 0)
}
