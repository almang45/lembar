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
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner

/** What WCAG asks for text. */
private const val READABLE = 4.5

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderThemeTest {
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
        ReaderTheme.entries.forEach { theme ->
            val colors = fallbackColorScheme(theme.isDark).on(theme)
            assertEquals(theme.page, colors.surface.toArgb())
            listOf(
                colors.onSurface to colors.surface,
                colors.onSurface to colors.surfaceContainer,
                colors.primary to colors.surfaceContainer,
                colors.onSurfaceVariant to colors.surfaceContainerLow,
            ).forEach { (text, behind) ->
                val contrast = ColorUtils.calculateContrast(text.toArgb(), behind.toArgb())
                assertTrue("$theme: $contrast", contrast >= READABLE)
            }
        }
}
