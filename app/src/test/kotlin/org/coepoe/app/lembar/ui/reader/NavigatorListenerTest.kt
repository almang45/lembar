package org.coepoe.app.lembar.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class NavigatorListenerTest {
    @Test
    fun `only losing the file itself ends reading`() {
        var accessLost = 0
        val listener = NavigatorListener(ShownPage(), onAccessLost = { accessLost++ }, onLocatorChanged = { _, _ -> })
        val href = checkNotNull(Url("chapter.xhtml"))

        listener.onResourceLoadFailed(href, ReadError.Decoding("damaged"))
        listener.onResourceLoadFailed(href, ReadError.Access(HttpError.IO(IOException("offline"))))
        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.IO(IOException("busy"))))
        assertEquals(0, accessLost)

        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.Forbidden(SecurityException())))
        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.FileNotFound(IOException("gone"))))
        assertEquals(2, accessLost)
    }

    private val reported = mutableListOf<Pair<Locator, Boolean>>()
    private val page = ShownPage()
    private val listener =
        NavigatorListener(page, onAccessLost = {}, onLocatorChanged = { to, moved -> reported += to to moved })

    private fun at(
        chapter: Int,
        progression: Double,
    ) = Locator(
        checkNotNull(Url("chapter_$chapter.xhtml")),
        MediaType.XHTML,
        locations = Locator.Locations(progression = progression),
    )

    private fun fail(chapter: Int) =
        listener.onResourceLoadFailed(
            at(chapter, 0.0).href,
            ReadError.Access(ContentResolverError.IO(IOException("busy"))),
        )

    /** The flow of locators and the listener both tell. Returns what is new, and whether that is a move. */
    private fun settle(locator: Locator): List<Pair<Locator, Boolean>> {
        reported.clear()
        listener.report(locator)
        listener.onPageChanged(0, 1, locator)
        return reported.distinctBy { it.first }
    }

    @Test
    fun `error page of a chapter is not a place, wherever it is scrolled to`() {
        listener.report(at(1, 0.7))
        fail(1)
        fail(2)
        for (progression in listOf(0.0, 1.0)) {
            assertEquals(emptyList<Any>(), settle(at(1, progression)))
            assertEquals(emptyList<Any>(), settle(at(2, progression)))
        }
        assertEquals("no other entry", 0, page.settled)
        assertEquals("for the focus", 4, listener.rested)
        assertEquals(listOf(at(3, 0.0) to true), settle(at(3, 0.0)))
    }

    @Test
    fun `chapter that loads after a failure counts again, also at its start`() {
        listener.report(at(1, 0.7))
        fail(2)
        settle(at(2, 0.0))
        listener.onChapterLoads(at(2, 0.0).href)
        assertEquals(listOf(at(2, 0.0) to true), settle(at(2, 0.0)))
        assertEquals(1, page.settled)
    }

    @Test
    fun `chapter before one that failed counts at once`() {
        listener.report(at(1, 0.7))
        fail(2)
        settle(at(2, 0.0))
        assertEquals(listOf(at(1, 0.0)), settle(at(1, 0.0)).map { it.first })
    }

    @Test
    fun `chapter laid out again after a failure keeps the place until the reader moves`() {
        listener.report(at(1, 0.7))
        fail(1)
        settle(at(1, 0.0))
        // Readium goes to where the error page was.
        listener.onChapterLoads(at(1, 0.0).href)
        assertEquals(emptyList<Any>(), settle(at(1, 0.0)))
        // A tap for the bars does not move it.
        page.touched = true
        assertEquals(emptyList<Any>(), settle(at(1, 0.0)))
    }

    @Test
    fun `first place after a load or a jump is not a move, whatever was touched`() {
        listener.report(at(1, 0.7))
        page.touched = true
        assertEquals(listOf(at(1, 0.66) to false), settle(at(1, 0.66)))
        assertEquals("only the bars", listOf(at(1, 0.66) to false), settle(at(1, 0.66)))
        assertEquals(listOf(at(1, 0.8) to true), settle(at(1, 0.8)))

        listener.onJump(at(4, 0.2))
        assertEquals(listOf(at(4, 0.25) to false), settle(at(4, 0.25)))
        assertEquals("laid out again", listOf(at(4, 0.3) to false), settle(at(4, 0.3)))
        assertEquals("the button", listOf(at(5, 0.0) to true), settle(at(5, 0.0)))

        listener.onJump(at(4, 0.2))
        page.touched = true
        assertEquals("touched on the way", listOf(at(4, 0.25) to false), settle(at(4, 0.25)))
    }

    @Test
    fun `only links to the web are offered`() {
        val page = ShownPage()
        val listener = NavigatorListener(page, onAccessLost = {}, onLocatorChanged = { _, _ -> })

        fun offered(url: String): String? {
            listener.onExternalLinkActivated(checkNotNull(AbsoluteUrl(url)))
            return page.externalLink?.toString()
        }
        assertEquals("https://example.org/a?b=c", offered("https://example.org/a?b=c"))
        assertEquals("http://example.org/", offered("http://example.org/"))
        assertNull(offered("https://readium_package/gone.xhtml"))
        assertNull(offered("https://readium_assets/gone.js"))
        assertNull(offered("intent://example.org/#Intent;scheme=https;end"))
        assertNull("too long for an intent", offered("https://example.org/" + "a".repeat(100_000)))
    }
}
