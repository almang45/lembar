package org.coepoe.app.lembar.ui.reader

import android.graphics.Rect
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.allViews
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

private const val HIGHLIGHT = "search"

/** Readium makes it transparent, so that it suits every theme. */
private const val HIGHLIGHT_TINT = 0xFFFFC107.toInt()

/** Answers questions about the text that a [NovelReader] shows, and marks it. */
@OptIn(ExperimentalReadiumApi::class)
@Stable
class ShownPage {
    internal var navigator by mutableStateOf<EpubNavigatorFragment?>(null)

    /** Grows each time the page has come to rest. */
    internal var settled by mutableIntStateOf(0)

    internal val steps = ChapterSteps()

    /** Since the last layout: the locator also changes when a chapter has loaded, which turns no page. */
    internal var touched = false

    /** For a button: also with text selected, and the bars stay. */
    internal fun stepChapter(
        publication: Publication,
        by: Int,
    ) {
        touched = false
        navigator?.stepChapter(publication, steps, by)
    }

    /** The index of the entry being read in [chapter], as far as the page tells. */
    internal suspend fun currentEntry(
        contents: List<TocEntry>,
        chapter: Int,
    ) = contents.currentIndex(chapter, passed(contents.anchorsIn(chapter)))

    /** Those of [anchors] that are on the screen or before it; none when the page does not answer. */
    private suspend fun passed(anchors: List<String>): Set<String> {
        val shown = navigator?.takeIf { anchors.isNotEmpty() && it.shownPages().any() } ?: return emptySet()
        val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { shown.evaluate(passedAnchors(anchors)) }
        return parseAnchors(json)
    }

    /** The paragraph at the top of the screen; null when the page does not answer. */
    suspend fun firstText(): String? {
        val shown = navigator?.takeIf { it.shownPages().any() } ?: return null
        var text: String? = null
        // Joined, not awaited: that would throw when the page closes in the meantime.
        val job = shown.lifecycleScope.launch { text = shown.firstVisibleElementLocator()?.text?.highlight }
        withTimeoutOrNull(PAGE_TIMEOUT_MS) { job.join() }
        return text
    }

    /** Marks the text of [locator], also when its chapter loads later; null removes the mark. */
    suspend fun highlight(locator: Locator?) {
        val mark = locator?.let { Decoration(HIGHLIGHT, it, Decoration.Style.Highlight(HIGHLIGHT_TINT)) }
        navigator?.applyDecorations(listOfNotNull(mark), HIGHLIGHT)
    }
}

/** Readium hides a page until it has loaded. The neighbouring chapters are loaded as well, but not on the screen. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.shownPages() =
    view?.allViews.orEmpty().filter { it is WebView && it.isVisible && it.getGlobalVisibleRect(Rect()) }
