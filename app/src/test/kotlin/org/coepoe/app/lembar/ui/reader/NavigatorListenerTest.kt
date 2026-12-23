package org.coepoe.app.lembar.ui.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.HttpError
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class NavigatorListenerTest {
    private val started = mutableListOf<String?>()
    private var accessLost = 0

    private fun listener(start: (Intent) -> Unit = { started += it.dataString }): NavigatorListener {
        val context: Context =
            object : ContextWrapper(RuntimeEnvironment.getApplication()) {
                override fun startActivity(intent: Intent) = start(intent)
            }
        return NavigatorListener(context, onAccessLost = { accessLost++ })
    }

    private fun NavigatorListener.open(url: String) = onExternalLinkActivated(checkNotNull(AbsoluteUrl(url)))

    @Test
    fun `only losing the file itself ends reading`() {
        val href = checkNotNull(Url("chapter.xhtml"))
        listener().onResourceLoadFailed(href, ReadError.Decoding("damaged"))
        listener().onResourceLoadFailed(href, ReadError.Access(HttpError.IO(IOException("offline"))))
        assertEquals(0, accessLost)

        listener().onResourceLoadFailed(href, ReadError.Access(ContentResolverError.Forbidden(SecurityException())))
        assertEquals(1, accessLost)
    }

    @Test
    fun `web links open, others do not`() {
        listOf("https://example.org/a", "file:///sdcard/a", "content://books/1").forEach { listener().open(it) }
        assertEquals(listOf<String?>("https://example.org/a"), started)
    }

    @Test
    fun `link without an app does not crash`() {
        listener { throw ActivityNotFoundException() }.open("https://example.org")
    }
}
