package org.coepoe.app.lembar.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.HttpError
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class NavigatorListenerTest {
    @Test
    fun `only losing the file itself ends reading`() {
        var accessLost = 0
        val listener = NavigatorListener(ShownPage(), onAccessLost = { accessLost++ }, onPageSettled = {})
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
    fun `only links to the web are offered`() {
        val page = ShownPage()
        val listener = NavigatorListener(page, onAccessLost = {}, onPageSettled = {})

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
