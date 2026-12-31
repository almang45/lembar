package org.coepoe.app.lembar.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import org.coepoe.app.lembar.ui.theme.fallbackColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner

/** What WCAG asks for text. */
private const val READABLE = 4.5

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderThemeTest {
    private fun custom(
        page: Long,
        text: Long,
    ) = ReaderTypography(ReaderTheme.CUSTOM, colors = PageColors(page.toInt(), text.toInt(), link = 0xFFCC0000.toInt()))

    /** With custom ones that cannot be read themselves. */
    private val looks =
        ReaderTheme.entries.map { ReaderTypography(theme = it) } +
            listOf(custom(0xFFFFFF00, 0xFFFFFFFF), custom(0xFF000040, 0xFF000000))

    @Test
    fun `custom colours reach the page, with the link`() {
        val light = custom(0xFFFFEEDD, 0xFF112233)
        val properties = RsProperties().withColors(light)
        assertEquals("#FFEEDD", properties.backgroundColor?.toCss())
        assertEquals("#112233", properties.textColor?.toCss())
        assertEquals("#CC0000", properties.linkColor?.toCss())
        val preferences = light.toPreferences(scroll = true)
        assertEquals(Theme.SEPIA, preferences.theme)
        assertEquals(light.colors.page, preferences.backgroundColor?.int)
        // Readium would give it to the links as well.
        assertNull(preferences.textColor)

        val dark = custom(0xFF112233, 0xFFFFEEDD).toPreferences(scroll = true)
        assertEquals(Theme.DARK, dark.theme)
        assertEquals(0xFFFFEEDD.toInt(), dark.textColor?.int)
        assertEquals(RsProperties(), RsProperties().withColors(light.copy(theme = ReaderTheme.SEPIA)))
    }

    @Test
    fun `a colour is six digits`() {
        assertEquals(0xFF00AAFF.toInt(), parseColor("00aaFF"))
        assertEquals("00AAFF", hexOf(0xFF00AAFF.toInt()))
        listOf("", "00AAF", "00AAFF0", "-0AAFF", "GGGGGG").forEach { assertNull(it, parseColor(it)) }
    }

    @Test
    fun `OLED and grey are on pure black`() =
        listOf(ReaderTheme.OLED, ReaderTheme.GREY_ON_BLACK).forEach {
            assertEquals(Color.Black.toArgb(), it.page)
        }

    @Test
    fun `OLED sends its colours`() {
        val oled = ReaderTypography(theme = ReaderTheme.OLED).toPreferences(scroll = true)
        assertEquals(0xFF000000.toInt(), oled.backgroundColor?.int)
        assertEquals(0xFFFEFEFE.toInt(), oled.textColor?.int)
    }

    @Test
    fun `light and sepia leave the text colour to the book and Readium`() =
        listOf(ReaderTheme.LIGHT, ReaderTheme.SEPIA).forEach {
            assertNull(ReaderTypography(theme = it).toPreferences(scroll = true).textColor)
        }

    /** KeepPlace waits until the settings of the page differ. */
    @Test
    fun `every theme gives the page other settings`() {
        val preferences = ReaderTheme.entries.map { ReaderTypography(theme = it).toPreferences(scroll = true) }
        assertEquals(preferences.size, preferences.toSet().size)
    }

    @Test
    fun `the chrome has the colour of the page and is readable`() =
        looks.forEach { look ->
            val colors = fallbackColorScheme(look.isDark).on(look)
            assertEquals(look.page, colors.surface.toArgb())
            listOf(
                colors.onSurface to colors.surface,
                colors.onSurface to colors.surfaceContainer,
                colors.primary to colors.surfaceContainer,
                colors.onSurfaceVariant to colors.surfaceContainerLow,
            ).forEach { (text, behind) ->
                val contrast = ColorUtils.calculateContrast(text.toArgb(), behind.toArgb())
                assertTrue("$look: $contrast", contrast >= READABLE)
            }
        }
}
