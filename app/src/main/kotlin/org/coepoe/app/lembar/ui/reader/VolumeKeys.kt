package org.coepoe.app.lembar.ui.reader

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication

/** Less than all of it, so that a line cut off at the bottom is shown whole on the next screen. */
private const val SCREEN_PART = 0.9

/** Whether the page moved; it does not at its end. Vertical text runs from right to left. */
internal fun scrollScreen(by: Int) =
    """(function () {
  const page = document.scrollingElement;
  const vertical = getComputedStyle(document.documentElement).writingMode !== 'horizontal-tb';
  const left = page.scrollLeft;
  const top = page.scrollTop;
  const part = ${by * SCREEN_PART};
  page.scrollBy({
    left: vertical ? -part * window.innerWidth : 0,
    top: vertical ? 0 : part * window.innerHeight,
    behavior: 'instant',
  });
  return Math.abs(page.scrollLeft - left) >= 1 || Math.abs(page.scrollTop - top) >= 1;
})()"""

/**
 * While in the composition, the volume keys turn the pages of [page]. A sheet or dialog has a window of its own, which
 * then gets the keys instead, so they change the volume there.
 */
@Composable
internal fun VolumeKeys(
    page: ShownPage,
    publication: Publication,
    steps: ChapterSteps,
    onTurn: () -> Unit,
) {
    val view = LocalView.current
    val currentOnTurn by rememberUpdatedState(onTurn)
    DisposableEffect(view, page, publication, steps) {
        var turning: Job? = null
        val listener =
            ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
                val by = event.turn()?.takeUnless { view.showsKeyboard() }
                // Not while the last turn is under way, which at the end of a chapter would skip the next one. Holding
                // the key turns once.
                if (by != null && event.repeatCount == 0 && turning?.isActive != true) {
                    currentOnTurn()
                    turning = page.navigator?.run { lifecycleScope.launch { turn(publication, steps, by) } }
                }
                by != null
            }
        ViewCompat.addOnUnhandledKeyEventListener(view, listener)
        onDispose { ViewCompat.removeOnUnhandledKeyEventListener(view, listener) }
    }
}

/** 1 is the next screen, -1 the previous one. Only for a key going down: Android sends the up to who took the down. */
internal fun KeyEvent.turn(): Int? =
    when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_DOWN -> 1
        KeyEvent.KEYCODE_VOLUME_UP -> -1
        else -> null
    }.takeIf { action == KeyEvent.ACTION_DOWN }

private fun View.showsKeyboard() =
    ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true

/** Like a tap on the edge of a page; while scrolling, about one screen, and at the end of a chapter like a swipe. */
@OptIn(ExperimentalReadiumApi::class)
private suspend fun EpubNavigatorFragment.turn(
    publication: Publication,
    steps: ChapterSteps,
    by: Int,
) {
    // Readium would skip a chapter that is still loading.
    if (shownPages().none()) return
    if (overflow.value.scroll) {
        val moved = withTimeoutOrNull(PAGE_TIMEOUT_MS) { evaluate(scrollScreen(by)) }
        if (moved == "false") openChapter(publication, steps, by)
    } else if (by > 0) {
        goForward()
    } else {
        goBackward()
    }
}
