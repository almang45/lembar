package org.coepoe.app.lembar.ui.reader

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import timber.log.Timber

private const val KEEP_TIMEOUT_MS = 300L

/** Long, as a slow page that is given up on does not report its new progression. */
internal const val RESTORE_TIMEOUT_MS = 5_000L

/** Two frames: Readium itself corrects the page one frame after a new layout. */
internal const val SETTLE_MS = 32L

internal const val FONT_STATUS = "document.fonts.status"

/** As JSON. */
internal const val FONTS_LOADING = "\"loading\""

internal const val PAGE_VALUES = """
  const root = document.documentElement;
  const page = document.scrollingElement;
  const width = root.getBoundingClientRect().width;
  const scrolls = root.style.getPropertyValue('--USER__view').trim() === 'readium-scroll-on';
  const settings = Array.from(root.style).filter((name) => name.startsWith('--USER__'))
    .map((name) => name + root.style.getPropertyValue(name)).join();
"""

/**
 * Remembers the first letter on the screen. While the reader has not moved since the last change it stays the same
 * letter, or every change would go back a little further.
 */
internal const val KEEP_PLACE = """(function () {
  $PAGE_VALUES
  const old = window.lembarPlace;
  if (old && old.letter && Math.abs(old.left - page.scrollLeft) < 2 && Math.abs(old.top - page.scrollTop) < 2) {
    old.settings = settings;
    return;
  }
  const place = { settings: settings, left: page.scrollLeft, top: page.scrollTop, letter: null };
  window.lembarPlace = place;
  if (getComputedStyle(root).writingMode !== 'horizontal-tb') return;
  const isShown = (box) => box.width > 0 && box.right > 1 && box.left < width - 1 &&
    box.bottom > 1 && box.top < window.innerHeight;
  const texts = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  const letter = document.createRange();
  while (texts.nextNode()) {
    const text = texts.currentNode;
    letter.selectNodeContents(text);
    if (!text.data.trim() || !isShown(letter.getBoundingClientRect())) continue;
    for (let i = 0; i < text.length; i++) {
      letter.setStart(text, i);
      letter.setEnd(text, i + 1);
      const box = letter.getBoundingClientRect();
      if (text.data[i].trim() && isShown(box)) {
        place.letter = letter;
        place.y = box.top;
        return;
      }
    }
  }
})()"""

/**
 * Puts that letter back on the screen. Returns the progression there, -1 when there was no letter, and null as long as
 * the new settings are not there.
 */
internal const val RESTORE_PLACE = """(function () {
  $PAGE_VALUES
  const place = window.lembarPlace;
  if (!place || place.settings === settings) return null;
  if (!place.letter) return -1;
  const box = place.letter.getBoundingClientRect();
  if (scrolls) page.scrollTop += box.top - place.y;
  else page.scrollLeft = Math.floor((page.scrollLeft + box.left + 1) / width) * width;
  place.left = page.scrollLeft;
  place.top = page.scrollTop;
  return scrolls ? page.scrollTop / page.scrollHeight : Math.abs(page.scrollLeft) / page.scrollWidth;
})()"""

/** Readium only changes the styles of the page, and the text then moves away under the same scroll offset. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.changeTypography(preferences: EpubPreferences) {
    if (shownPages().none()) {
        // The chapter is still loading and goes to its own place; the locator may be from the one before.
        submitPreferences(preferences)
        return
    }
    val oldProgression = currentLocator.value.locations.progression
    withTimeoutOrNull(KEEP_TIMEOUT_MS) { evaluate(KEEP_PLACE) }
    submitPreferences(preferences)
    val restored = awaitSettled(::evaluate)
    if (restored == null) {
        // Not to the old progression: the page may still put the letter back, or already be another chapter.
        Timber.w("the page did not settle after a change of its typography")
        return
    }
    // Already there, but only this makes Readium report the new progression.
    go(
        currentLocator.value.copy(
            locations = Locator.Locations(progression = restored.takeIf { it >= 0 } ?: oldProgression),
            text = Locator.Text(),
        ),
    )
}

/** What [RESTORE_PLACE] returns once it is the same twice in a row with the fonts loaded; null if it takes long. */
internal suspend fun awaitSettled(evaluate: suspend (script: String) -> String?): Double? =
    withTimeoutOrNull(RESTORE_TIMEOUT_MS) {
        var restored: Double? = null
        do {
            delay(SETTLE_MS)
            val last = restored
            restored = evaluate(RESTORE_PLACE)?.toDoubleOrNull()
        } while (restored == null || restored != last || evaluate(FONT_STATUS) == FONTS_LOADING)
        restored
    }

/** In its own job, as a page that never answers cannot be cancelled. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.evaluate(script: String): String? =
    lifecycleScope.async { evaluateJavascript(script) }.await()
