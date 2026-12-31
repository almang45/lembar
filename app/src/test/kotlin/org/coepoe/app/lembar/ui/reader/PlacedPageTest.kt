package org.coepoe.app.lembar.ui.reader

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.coepoe.app.lembar.font.ImportedFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

private val FONT = ImportedFont(file = "a.ttf", name = "A")

@RunWith(RobolectricTestRunner::class)
class PlacedPageTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val block = Locator(checkNotNull(Url("chapter.xhtml")), MediaType.XHTML)
    private var book by mutableStateOf("book")
    private var settings by mutableStateOf<ReaderSettings?>(ReaderSettings())
    private var answer = CompletableDeferred<Locator?>()
    private val asked = mutableListOf<ShownPage>()
    private lateinit var shown: PlacedPage

    private fun onScreen(test: () -> Unit) =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent {
                shown =
                    rememberPlacedPage(book, settings) {
                        asked += it
                        answer.await()
                    }
            }
            compose.waitForIdle()
            test()
        }

    private fun change(to: ReaderSettings) {
        settings = to
        compose.waitForIdle()
    }

    @Test
    fun `an imported font waits for the place on the old page and the new one starts there`() =
        onScreen {
            val old = shown
            val imported =
                ReaderSettings(
                    shared = ReaderTypography(font = ReaderFont.IMPORTED),
                    importedFont = FONT,
                )
            change(imported)
            assertEquals(old, shown)

            answer.complete(block)
            compose.waitForIdle()
            assertEquals(listOf(old.page), asked)
            assertNotSame(old.page, shown.page)
            assertEquals(block, shown.page.start)
            assertEquals(imported, shown.settings)
        }

    @Test
    fun `other settings keep the page, and colours only need a new one`() =
        onScreen {
            val old = shown.page
            change(ReaderSettings(scroll = false))
            assertSame(old, shown.page)
            assertEquals(false, shown.settings?.scroll)

            change(ReaderSettings(shared = ReaderTypography(theme = ReaderTheme.CUSTOM)))
            assertNotSame(old, shown.page)
            assertNull(shown.page.start)
            assertEquals(emptyList<ShownPage>(), asked)
        }

    @Test
    fun `a change while the page of an import loads keeps the place`() =
        onScreen {
            answer.complete(block)
            change(ReaderSettings(importedFont = FONT))
            val imported = shown.page

            val custom = ReaderTypography(theme = ReaderTheme.CUSTOM)
            change(ReaderSettings(shared = custom, importedFont = FONT))
            assertNotSame(imported, shown.page)
            assertEquals(block, shown.page.start)

            answer = CompletableDeferred(value = null)
            change(ReaderSettings(shared = custom, importedFont = FONT.copy(file = "b.ttf")))
            assertEquals(block, shown.page.start)
        }

    @Test
    fun `a touched page does not pass on the place of an import`() =
        onScreen {
            answer.complete(block)
            change(ReaderSettings(importedFont = FONT))
            shown.page.touched = true

            change(ReaderSettings(shared = ReaderTypography(theme = ReaderTheme.CUSTOM), importedFont = FONT))
            assertNull(shown.page.start)
        }

    @Test
    fun `a book that is opened again does not go to the place of an import`() =
        onScreen {
            answer.complete(block)
            change(ReaderSettings(importedFont = FONT))
            assertEquals(block, shown.page.start)

            book = "again"
            compose.waitForIdle()
            assertNull(shown.page.start)
            assertEquals(FONT, shown.settings?.importedFont)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `waits for the imported font to load`() =
        runTest {
            awaitFonts { if (currentTime < 1_000) FONTS_LOADING else "\"loaded\"" }
            assertTrue(currentTime >= 1_000)
        }
}
