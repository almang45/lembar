package org.coepoe.app.lembar.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

/** What a [NovelReader] shows: a new [page] comes together with the [settings] that need one. */
internal data class PlacedPage(
    val page: ShownPage,
    val settings: ReaderSettings?,
)

/**
 * The page of [book] with [settings]. An imported font has to wait until the old page has told its [firstBlock], where
 * the new one then goes. Custom colours do not move the text, so the progression is enough for them.
 */
@Composable
internal fun rememberPlacedPage(
    book: Any?,
    settings: ReaderSettings?,
    firstBlock: suspend (ShownPage) -> Locator? = ShownPage::firstBlock,
): PlacedPage {
    var shown by remember(book) { mutableStateOf(PlacedPage(ShownPage(), settings)) }
    LaunchedEffect(book, settings) {
        val old = shown
        // Of an import whose page is still loading, and does not show the place yet.
        val pending = old.page.start.takeUnless { old.page.touched }
        val page =
            when {
                old.settings?.fixed == settings?.fixed -> old.page
                old.settings?.importedFont == settings?.importedFont -> ShownPage(start = pending)
                else -> ShownPage(start = pending ?: firstBlock(old.page))
            }
        shown = PlacedPage(page, settings)
    }
    return shown
}

/** With the progression, for a block that is not found again. */
@OptIn(ExperimentalReadiumApi::class)
private suspend fun ShownPage.firstBlock(): Locator? {
    val shown = navigator ?: return null
    val progression = shown.currentLocator.value.locations.progression
    return shown.firstShownBlock()?.let { it.copy(locations = it.locations.copy(progression = progression)) }
}

/** Goes to the start of [page], unless the reader has moved on while the page was loading. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.goToStart(page: ShownPage) {
    if (page.start == null) return
    withTimeoutOrNull(RESTORE_TIMEOUT_MS) {
        while (shownPages().none()) delay(SETTLE_MS)
        awaitFonts(::evaluate)
    }
    val start = page.start ?: return
    page.start = null
    if (!page.touched) go(start)
}

/** The text still moves when the imported font arrives. */
internal suspend fun awaitFonts(evaluate: suspend (script: String) -> String?) {
    do {
        // First, as a font is only asked for once the page is laid out.
        delay(SETTLE_MS)
    } while (evaluate(FONT_STATUS) == FONTS_LOADING)
}
