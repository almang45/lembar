package org.coepoe.app.lembar.ui.reader

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlockAtTopTest {
    /** [screensDown] is the answer of the page. */
    private fun isAtTop(
        screensDown: String?,
        text: String? = "Text",
        selector: String? = "#a > p",
    ) = runBlocking {
        Locator(
            href = checkNotNull(Url("chapter.xhtml")),
            mediaType = MediaType.XHTML,
            locations = Locator.Locations(otherLocations = selector?.let { mapOf("cssSelector" to it) }.orEmpty()),
            text = Locator.Text(highlight = text),
        ).isBlockAtTop { screensDown }
    }

    @Test
    fun `block without text or selector is not used`() {
        listOf(null, "", "\n", " \u00a0\t").forEach { assertEquals(false, isAtTop("0", text = it)) }
        assertEquals(false, isAtTop("0", selector = null))
    }

    @Test
    fun `block has to start near the top of the screen`() {
        listOf("0", "-0.9", "0.25").forEach { assertEquals(it, true, isAtTop(it)) }
        // A whole chapter in one block, the paragraph after a table, and a page that fails.
        listOf("-1", "-7.5", "0.3", "null", null).forEach { assertEquals(it, false, isAtTop(it)) }
    }
}
