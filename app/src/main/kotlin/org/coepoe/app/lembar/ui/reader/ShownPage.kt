package org.coepoe.app.lembar.ui.reader

import android.graphics.Rect
import android.net.Uri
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
import org.coepoe.app.lembar.epub.TocEntry
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

private const val HIGHLIGHT = "search"

/** Readium makes it transparent, so that it suits every theme. */
private const val HIGHLIGHT_TINT = 0xFFFFC107.toInt()

/**
 * Answers questions about the text that a [NovelReader] shows, and marks it. The page goes to [start] once it has
 * loaded; null stays where the navigator starts.
 */
@OptIn(ExperimentalReadiumApi::class)
@Stable
class ShownPage(
    internal var start: Locator? = null,
) {
    internal var navigator by mutableStateOf<EpubNavigatorFragment?>(null)

    /** Grows each time the page has come to rest. */
    internal var settled by mutableIntStateOf(0)

    /** Tapped, and not yet confirmed. */
    internal var externalLink by mutableStateOf<Uri?>(null)

    internal val steps = ChapterSteps()

    /** Since the last layout: the locator also changes when a chapter has loaded, which turns no page. */
    internal var touched = false

    /** Whether the bars are over the page, or on their way there. */
    internal var barsShown = false

    /** In pixels. */
    internal var topBar = 0
    internal var bottomBar = 0

    /** Whether a control in the bars has the focus. */
    internal var barFocused = false

    /** For the bars to show and take the focus from the page. */
    internal var barsAsked by mutableStateOf(false)

    /** The part of the screen, up to 1, under the bar that a turn moves towards: the bottom one when [by] is 1. */
    internal fun covered(by: Int): Double {
        val view = navigator?.shownPages()?.firstOrNull()?.takeIf { barsShown && it.height > 0 } ?: return 0.0
        val top = IntArray(2).also(view::getLocationInWindow)[1]
        // Readium keeps the page clear of a cutout, which the bars cover as well.
        val covered = if (by > 0) top + view.height - (view.rootView.height - bottomBar) else topBar - top
        return covered.coerceAtLeast(0).toDouble() / view.height
    }

    /** For a button: also with text selected, and the bars stay. */
    internal fun stepChapter(
        publication: Publication,
        by: Int,
    ) {
        touched = false
        start = null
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
