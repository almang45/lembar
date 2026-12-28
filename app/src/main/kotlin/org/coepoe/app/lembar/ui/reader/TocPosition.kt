package org.coepoe.app.lembar.ui.reader

import org.coepoe.app.lembar.epub.TocEntry
import org.json.JSONArray
import org.json.JSONException

/** The entry called [title] is the [number]th, from 1, of the [count] entries that lead into the book. */
internal data class TocPosition(
    val number: Int,
    val count: Int,
    val title: String,
)

/** The anchors of the entries that lead into [chapter]. */
internal fun List<TocEntry>.anchorsIn(chapter: Int) = filter { it.chapter == chapter }.mapNotNull { it.anchor }

/** The entry being read in [chapter], where the reader is past the anchors in [passed]. */
internal fun List<TocEntry>.currentIndex(
    chapter: Int,
    passed: Set<String>,
): Int? {
    // A long chapter may go on in files that have no entry.
    val listed = mapNotNull { it.chapter }.filter { it <= chapter }.maxOrNull() ?: return null
    val entries = withIndex().filter { it.value.chapter == listed }
    val current =
        if (listed < chapter) {
            entries.last()
        } else {
            entries.lastOrNull { it.value.anchor == null || it.value.anchor in passed } ?: entries.first()
        }
    return current.index
}

/** Where the entry at [index] is among those that lead into the book; null when it does not itself. */
internal fun List<TocEntry>.positionOf(index: Int): TocPosition? {
    val entry = get(index)
    if (entry.locator == null) return null
    return TocPosition(take(index + 1).count { it.locator != null }, count { it.locator != null }, entry.title)
}

/** Returns those of [anchors] that start on the page on the screen or before it. */
internal fun passedAnchors(anchors: List<String>) =
    """(function () {
  $PAGE_VALUES
  const rightToLeft = getComputedStyle(root).direction === 'rtl';
  return ${JSONArray(anchors)}.filter((id) => {
    const element = document.getElementById(id);
    if (!element) return false;
    const box = element.getBoundingClientRect();
    if (scrolls) return box.top < window.innerHeight / 2;
    return rightToLeft ? box.right > 1 : box.left < width - 1;
  });
})()"""

internal fun parseAnchors(json: String?): Set<String> =
    try {
        val anchors = JSONArray(json.orEmpty())
        List(anchors.length()) { anchors.getString(it) }.toSet()
    } catch (_: JSONException) {
        // No answer, or the script failed.
        emptySet()
    }
