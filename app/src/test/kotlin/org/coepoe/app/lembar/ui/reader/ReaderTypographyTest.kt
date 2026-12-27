package org.coepoe.app.lembar.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderTypographyTest {
    @Test
    fun `the defaults are Literata in the publisher's styles`() =
        assertEquals(
            EpubPreferences(
                scroll = true,
                fontFamily = FontFamily("Literata"),
                fontSize = 1.0,
                pageMargins = 1.0,
                publisherStyles = true,
                lineHeight = 1.5,
                textAlign = TextAlign.START,
                hyphens = false,
            ),
            ReaderTypography().toPreferences(scroll = true),
        )

    @Test
    fun `every choice reaches Readium`() =
        assertEquals(
            EpubPreferences(
                scroll = false,
                fontFamily = null,
                fontSize = 1.3,
                pageMargins = 0.5,
                publisherStyles = false,
                lineHeight = 1.8,
                textAlign = TextAlign.JUSTIFY,
                hyphens = true,
            ),
            ReaderTypography(
                font = ReaderFont.BOOK,
                fontSize = 130,
                margins = 50,
                publisherStyles = false,
                lineHeight = 180,
                justify = true,
                hyphens = true,
            ).toPreferences(scroll = false),
        )

    @Test
    fun `the font files are where the pages look for them`() {
        val fonts =
            RuntimeEnvironment
                .getApplication()
                .assets
                .list("fonts")
                .orEmpty()
                .toList()
        assertTrue(fonts.containsAll(listOf("literata_regular.woff2", "literata_italic.woff2")))
    }
}
