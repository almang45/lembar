package org.coepoe.app.lembar.ui.reader

import android.graphics.Rect
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.allViews
import androidx.core.view.isVisible
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi

/** Answers questions about the text that a [NovelReader] shows. */
@OptIn(ExperimentalReadiumApi::class)
@Stable
class ShownPage {
    internal var navigator by mutableStateOf<EpubNavigatorFragment?>(null)

    /** Those of [anchors] that are on the screen or before it; none when the page does not answer. */
    suspend fun passed(anchors: List<String>): Set<String> {
        val shown = navigator?.takeIf { anchors.isNotEmpty() && it.shownPages().any() } ?: return emptySet()
        val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { shown.evaluate(passedAnchors(anchors)) }
        return parseAnchors(json)
    }
}

/** Readium hides a page until it has loaded. The neighbouring chapters are loaded as well, but not on the screen. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.shownPages() =
    view?.allViews.orEmpty().filter { it is WebView && it.isVisible && it.getGlobalVisibleRect(Rect()) }
