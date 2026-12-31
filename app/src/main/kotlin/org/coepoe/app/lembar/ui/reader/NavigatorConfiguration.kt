package org.coepoe.app.lembar.ui.reader

import org.coepoe.app.lembar.font.ImportedFont
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.css.Color
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Publication

/**
 * Set on the root of every chapter. The wrap is inherited: a long line of "=====" would run into the next page.
 * Not "anywhere", which also squeezes the columns of a table to one letter. The selection is light blue in every
 * theme, and would keep the light text of a dark one.
 */
@OptIn(ExperimentalReadiumApi::class)
private val READIUM_CSS_RS =
    RsProperties(
        selectionTextColor = Color.Hex("#121212"),
        overrides = mapOf("overflow-wrap" to "break-word"),
    )

@OptIn(ExperimentalReadiumApi::class)
internal fun navigatorConfiguration(
    publication: Publication,
    typography: ReaderTypography,
    importedFont: ImportedFont?,
    selectionMenu: SelectionMenu,
) = EpubNavigatorFragment
    .Configuration(
        readiumCssRsProperties = READIUM_CSS_RS.withColors(typography),
        // ChapterSwipe does it: Readium takes a slanted scroll for a swipe.
        disablePageTurnsWhileScrolling = true,
        // Readium cannot read the selection of a fixed layout, which keeps the menu of the web view.
        selectionActionModeCallback = selectionMenu.takeIf { publication.metadata.layout != Layout.FIXED },
    ).apply { addFonts(importedFont) }
