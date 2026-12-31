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
        val listener = NavigatorListener(ShownPage(), onAccessLost = { accessLost++ }, onLocatorChanged = {})
        val href = checkNotNull(Url("chapter.xhtml"))

        listener.onResourceLoadFailed(href, ReadError.Decoding("damaged"))
        listener.onResourceLoadFailed(href, ReadError.Access(HttpError.IO(IOException("offline"))))
        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.IO(IOException("busy"))))
        assertEquals(0, accessLost)

        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.Forbidden(SecurityException())))
        listener.onResourceLoadFailed(href, ReadError.Access(ContentResolverError.FileNotFound(IOException("gone"))))
        assertEquals(2, accessLost)
    }

    @Test
    fun `chapter that failed to load does not report its error page as the place`() {
        val reported = mutableListOf<Locator>()
        val listener = NavigatorListener(ShownPage(), onAccessLost = {}, onLocatorChanged = { reported += it })
        val failed = checkNotNull(Url("chapter_00002.xhtml"))
        val other = checkNotNull(Url("chapter_00003.xhtml"))

        fun at(
            href: Url,
            progression: Double,
        ) = Locator(href, MediaType.XHTML, locations = Locator.Locations(progression = progression))

        listener.onResourceLoadFailed(failed, ReadError.Access(ContentResolverError.IO(IOException("busy"))))
        listener.onPageChanged(0, 1, at(failed, 0.0))
        listener.report(at(failed, 0.0))
        assertEquals(emptyList<Locator>(), reported)

        // Another chapter, and the same one once it has loaded.
        val places = listOf(at(other, 0.0), at(failed, 0.4), at(failed, 0.0))
        places.forEach(listener::report)
        assertEquals(places, reported)
    }

    @Test
    fun `only links to the web are offered`() {
        val page = ShownPage()
        val listener = NavigatorListener(page, onAccessLost = {}, onLocatorChanged = {})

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
