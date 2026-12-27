package org.coepoe.app.lembar.ui.reader

import kotlinx.serialization.Serializable
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.shared.ExperimentalReadiumApi

private const val PERCENT = 100.0
private const val REGULAR = 400
private const val BOLD = 700

/** Stored by name: a renamed one is forgotten. */
enum class ReaderFont(
    internal val family: FontFamily?,
) {
    LITERATA(FontFamily("Literata")),
    SANS_SERIF(FontFamily.SANS_SERIF),

    /** Comes with Readium. */
    OPEN_DYSLEXIC(FontFamily.OPEN_DYSLEXIC),

    /** What the book asks for. */
    BOOK(null),
}

/** Sizes are percentages. With [publisherStyles], [lineHeight], [justify] and [hyphens] have no effect. */
@Serializable
data class ReaderTypography(
    val font: ReaderFont = ReaderFont.LITERATA,
    val fontSize: Int = 100,
    val margins: Int = 100,
    val publisherStyles: Boolean = true,
    val lineHeight: Int = 150,
    val justify: Boolean = false,
    val hyphens: Boolean = false,
)

@OptIn(ExperimentalReadiumApi::class)
internal fun ReaderTypography.toPreferences(scroll: Boolean) =
    EpubPreferences(
        scroll = scroll,
        fontFamily = font.family,
        fontSize = fontSize / PERCENT,
        pageMargins = margins / PERCENT,
        publisherStyles = publisherStyles,
        lineHeight = lineHeight / PERCENT,
        // Not left, which would be wrong for a book written from right to left.
        textAlign = if (justify) TextAlign.JUSTIFY else TextAlign.START,
        hyphens = hyphens,
    )

/** A subset for Latin scripts; other letters come from the system's serif font. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.Configuration.addLiterata() {
    servedAssets += "fonts/.*"
    addFontFamilyDeclaration(checkNotNull(ReaderFont.LITERATA.family), alternates = listOf(FontFamily.SERIF)) {
        addFontFace {
            addSource("fonts/literata_regular.woff2", preload = true)
            setFontStyle(FontStyle.NORMAL)
            setFontWeight(REGULAR..BOLD)
        }
        addFontFace {
            addSource("fonts/literata_italic.woff2")
            setFontStyle(FontStyle.ITALIC)
            setFontWeight(REGULAR..BOLD)
        }
    }
}
