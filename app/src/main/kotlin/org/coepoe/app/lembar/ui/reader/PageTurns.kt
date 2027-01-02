package org.coepoe.app.lembar.ui.reader

import android.content.Context
import android.media.AudioManager
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.allViews
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.viewpager.widget.ViewPager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.InputModifier
import org.readium.r2.navigator.input.Key
import org.readium.r2.navigator.input.KeyEvent
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Publication
import android.view.KeyEvent as AndroidKeyEvent

/** Less than all of it, so that a line cut off at the bottom is shown whole on the next screen. */
private const val SCREEN_PART = 0.9

/** Under bars that cover nearly all of a small window; without a move, the chapter would be taken for read. */
private const val MIN_SCREEN_PART = 0.1

private const val TAP_ZONES = 3

/** Longer, and the reader would take the key or tap for lost. */
private const val NEIGHBOUR_TIMEOUT_MS = 2_000L
private const val FRAME_MS = 16L

/** 1 is the next screen, -1 the previous one. */
private val TURN_KEYS =
    mapOf(Key.ArrowUp to -1, Key.PageUp to -1, Key.ArrowDown to 1, Key.PageDown to 1, Key.Space to 1)

/** 1 is to the right, which is back in a book read from right to left. */
private val SIDE_KEYS = mapOf(Key.ArrowLeft to -1, Key.ArrowRight to 1)

/** Those that have another use, so that they turn pages only when chosen. */
private val VOLUME_KEYS =
    mapOf(
        Key.AudioVolumeUp to -1,
        Key.MediaTrackPrevious to -1,
        Key.AudioVolumeDown to 1,
        Key.MediaTrackNext to 1,
    )

/** Out of the page, whose script keeps them from Android. */
private val LEAVE_KEYS = setOf(Key.Tab, Key.Escape)

/** For the player, from which the script of the page keeps them. */
private val PLAYER_KEYS =
    mapOf(
        Key.MediaTrackPrevious to AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
        Key.MediaTrackNext to AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
        Key.MediaPlayPause to AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        Key.MediaStop to AndroidKeyEvent.KEYCODE_MEDIA_STOP,
    )

private val ANDROID_KEYS =
    mapOf(
        AndroidKeyEvent.KEYCODE_DPAD_UP to Key.ArrowUp,
        AndroidKeyEvent.KEYCODE_DPAD_DOWN to Key.ArrowDown,
        AndroidKeyEvent.KEYCODE_DPAD_LEFT to Key.ArrowLeft,
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT to Key.ArrowRight,
        AndroidKeyEvent.KEYCODE_PAGE_UP to Key.PageUp,
        AndroidKeyEvent.KEYCODE_PAGE_DOWN to Key.PageDown,
        AndroidKeyEvent.KEYCODE_SPACE to Key.Space,
        AndroidKeyEvent.KEYCODE_VOLUME_UP to Key.AudioVolumeUp,
        AndroidKeyEvent.KEYCODE_VOLUME_DOWN to Key.AudioVolumeDown,
        AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS to Key.MediaTrackPrevious,
        AndroidKeyEvent.KEYCODE_MEDIA_NEXT to Key.MediaTrackNext,
    )

/**
 * Whether the page moved; it does not at its end. Vertical text runs from right to left. The lines in the [covered]
 * part of the screen have not been read; those of vertical text run into it, so that a shorter step would not help.
 */
internal fun scrollScreen(
    by: Int,
    covered: Double,
) = """(function () {
  const page = document.scrollingElement;
  const vertical = getComputedStyle(document.documentElement).writingMode !== 'horizontal-tb';
  const left = page.scrollLeft;
  const top = page.scrollTop;
  const part = vertical ? ${by * SCREEN_PART} : ${by * (SCREEN_PART - covered).coerceAtLeast(MIN_SCREEN_PART)};
  page.scrollBy({
    left: vertical ? -part * window.innerWidth : 0,
    top: vertical ? 0 : part * window.innerHeight,
    behavior: 'instant',
  });
  return Math.abs(page.scrollLeft - left) >= 1 || Math.abs(page.scrollTop - top) >= 1;
})()"""

/** -1 on the left third, 1 on the right one, and null between them. */
internal fun tapZone(
    x: Float,
    width: Int,
): Int? =
    when {
        x * TAP_ZONES < width -> -1
        x * TAP_ZONES > width * (TAP_ZONES - 1) -> 1
        else -> null
    }

/** 1 for the next screen, -1 for the previous one, and null for a key that turns no page. */
internal fun keyTurn(
    key: Key,
    shift: Boolean = false,
    rtl: Boolean = false,
    volumeKeys: Boolean = false,
): Int? {
    if (shift) return if (key == Key.Space) -1 else null
    return TURN_KEYS[key] ?: SIDE_KEYS[key]?.let { if (rtl) -it else it } ?: VOLUME_KEYS[key]?.takeIf { volumeKeys }
}

/**
 * Turns the pages of [page] for taps and keys. Readium reports no tap on a link, on a selection or after a long press,
 * and no key pressed in a text field of the page.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class PageTurner(
    private val page: ShownPage,
    private val publication: Publication,
    private val onTurn: () -> Unit,
    private val onCenterTap: () -> Unit,
) : InputListener {
    var tapZones = false
    var volumeKeys = false
    private var turning: Job? = null

    override fun onTap(event: TapEvent): Boolean {
        val navigator = page.navigator?.takeIf { tapZones && it.shownPages().any() }
        val side = navigator?.let { tapZone(event.point.x, it.publicationView.width) }
        if (side == null) onCenterTap() else turn(navigator.inReadingOrder(side))
        return true
    }

    /** From the page, when it has the focus, on a thread of the web view. */
    override fun onKey(event: KeyEvent): Boolean {
        val plain = event.type == KeyEvent.Type.Down && (event.modifiers - InputModifier.Shift).isEmpty()
        val navigator = page.navigator?.takeIf { plain } ?: return false
        navigator.lifecycleScope.launch {
            if (onKey(event.key, shift = InputModifier.Shift in event.modifiers)) return@launch
            if (event.key in LEAVE_KEYS) page.barsAsked = true
            PLAYER_KEYS[event.key]?.let { navigator.context?.sendToPlayer(it) }
        }
        return true
    }

    /** From elsewhere, and the volume keys always. Only the down: Android sends the up to who took the down. */
    fun onKey(event: AndroidKeyEvent): Boolean {
        val key = ANDROID_KEYS[event.keyCode]?.takeIf { event.action == AndroidKeyEvent.ACTION_DOWN } ?: return false
        val shift = event.hasModifiers(AndroidKeyEvent.META_SHIFT_ON)
        return (shift || event.hasNoModifiers()) && onKey(key, shift, isRepeat = event.repeatCount > 0)
    }

    private fun onKey(
        key: Key,
        shift: Boolean,
        isRepeat: Boolean = false,
    ): Boolean {
        val rtl = page.navigator?.inReadingOrder(1) == -1
        val by = keyTurn(key, shift, rtl, volumeKeys) ?: return false
        // Holding the key turns once.
        if (!isRepeat) turn(by)
        return true
    }

    private fun turn(by: Int) {
        // At the end of a chapter a second turn before the first is done would skip the next one.
        if (turning?.isActive == true) return
        // Before the bars go.
        val covered = page.covered(by)
        onTurn()
        page.start = null
        turning = page.navigator?.run { lifecycleScope.launch { turn(publication, page.steps, by, covered) } }
    }
}

private fun Context.sendToPlayer(keyCode: Int) {
    val audio = getSystemService<AudioManager>() ?: return
    audio.dispatchMediaKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, keyCode))
    audio.dispatchMediaKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, keyCode))
}

/**
 * Gives [turner] the keys that nothing else on the screen used. A sheet or dialog has a window of its own, which then
 * gets the keys instead.
 */
@Composable
internal fun UnusedKeys(turner: PageTurner) {
    val view = LocalView.current
    DisposableEffect(view, turner) {
        val listener =
            ViewCompat.OnUnhandledKeyEventListenerCompat { _, event -> !view.showsKeyboard() && turner.onKey(event) }
        ViewCompat.addOnUnhandledKeyEventListener(view, listener)
        onDispose { ViewCompat.removeOnUnhandledKeyEventListener(view, listener) }
    }
}

private fun View.showsKeyboard() =
    ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true

/** Without the focus, the first arrow key would only move it to a button. */
internal fun EpubNavigatorFragment.focusPage() {
    if (shownPages().none { it.hasFocus() }) shownPages().firstOrNull()?.requestFocus()
}

/**
 * While scrolling, about one screen, and at the end of a chapter the start of the next one, like a swipe. Back from the
 * start of a chapter leads to the end of the one before, so that reading goes on backwards.
 */
@OptIn(ExperimentalReadiumApi::class)
private suspend fun EpubNavigatorFragment.turn(
    publication: Publication,
    steps: ChapterSteps,
    by: Int,
    covered: Double,
) {
    // Readium would skip a chapter that is still loading.
    if (shownPages().none()) return
    if (overflow.value.scroll) {
        val moved = withTimeoutOrNull(PAGE_TIMEOUT_MS) { evaluate(scrollScreen(by, covered)) }
        if (moved == "false") openChapter(publication, steps, by, atEnd = by < 0)
    } else if (by > 0) {
        goForward()
    } else {
        val reflowable = publication.metadata.layout != Layout.FIXED
        val waits = reflowable && !canPan(inReadingOrder(by))
        if (!waits || awaitNeighbours()) goBackward()
    }
}

/**
 * Readium finds the last page of the chapter before only once that has loaded, and hides it until then. False when the
 * reader has gone elsewhere in the meantime.
 */
private suspend fun EpubNavigatorFragment.awaitNeighbours(): Boolean {
    val pager = view?.allViews.orEmpty().firstNotNullOfOrNull { it as? ViewPager }
    val pages = shownPages().toList()

    fun place() = pager?.currentItem to pages.map { it.scrollX }
    val before = place()
    withTimeoutOrNull(NEIGHBOUR_TIMEOUT_MS) {
        while (place() == before && view?.allViews.orEmpty().any { it is WebView && !it.isVisible }) delay(FRAME_MS)
    }
    return place() == before
}
