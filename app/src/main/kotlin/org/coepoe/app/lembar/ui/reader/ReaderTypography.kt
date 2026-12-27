package org.coepoe.app.lembar.ui.reader

import kotlinx.serialization.Serializable
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.preferences.Color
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
    JETBRAINS_MONO(FontFamily("JetBrains Mono")),

    /** What the book asks for. */
    BOOK(null),
}

/**
 * With the theme, as both are stored and overridden for a book together. Sizes are percentages. With
 * [publisherStyles], [lineHeight], [justify] and [hyphens] have no effect.
 */
@Serializable
data class ReaderTypography(
    val theme: ReaderTheme = ReaderTheme.LIGHT,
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
        theme = theme.readium,
        // Also Readium's own dark colours: without them a link target, as in a title, keeps the black of the book.
        // Not in the others: light keeps the colours of the book, and links in sepia would lose theirs.
        backgroundColor = Color(theme.page).takeIf { theme.isDark },
        textColor = Color(theme.text).takeIf { theme.isDark },
        fontFamily = font.family,
        fontSize = fontSize / PERCENT,
        pageMargins = margins / PERCENT,
        publisherStyles = publisherStyles,
        lineHeight = lineHeight / PERCENT,
        // Not left, which would be wrong for a book written from right to left.
        textAlign = if (justify) TextAlign.JUSTIFY else TextAlign.START,
        hyphens = hyphens,
    )

/** Subsets for Latin scripts; other letters come from the system's fonts. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.Configuration.addFonts() {
    servedAssets += "fonts/.*"
    addFont(ReaderFont.LITERATA, "literata", FontFamily.SERIF, preload = true)
    addFont(ReaderFont.JETBRAINS_MONO, "jetbrains_mono", FontFamily.MONOSPACE)
}

@OptIn(ExperimentalReadiumApi::class)
private fun EpubNavigatorFragment.Configuration.addFont(
    font: ReaderFont,
    file: String,
    alternate: FontFamily,
    preload: Boolean = false,
) {
    addFontFamilyDeclaration(checkNotNull(font.family), alternates = listOf(alternate)) {
        addFontFace {
            addSource("fonts/${file}_regular.woff2", preload = preload)
            setFontStyle(FontStyle.NORMAL)
            setFontWeight(REGULAR..BOLD)
        }
        addFontFace {
            addSource("fonts/${file}_italic.woff2")
            setFontStyle(FontStyle.ITALIC)
            setFontWeight(REGULAR..BOLD)
        }
    }
}
