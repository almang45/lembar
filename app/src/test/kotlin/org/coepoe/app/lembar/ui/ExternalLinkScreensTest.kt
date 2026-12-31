package org.coepoe.app.lembar.ui

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.core.net.toUri
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val LINK = "https://example.org/page"
private const val QUESTION = "Open example.org?"

private class Navigation(
    private val tapped: Boolean,
) : WebResourceRequest {
    override fun getUrl(): Uri = LINK.toUri()

    override fun isForMainFrame() = true

    override fun isRedirect() = false

    override fun hasGesture() = tapped

    override fun getMethod() = "GET"

    override fun getRequestHeaders() = emptyMap<String, String>()
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ExternalLinkScreensTest : AppScreens() {
    /** As the web view does for a link, or for a meta refresh when not [tapped]. */
    private fun ActivityScenario<MainActivity>.leaveBook(tapped: Boolean) {
        var page: WebView? = null
        compose.waitUntil(TIMEOUT_MS) {
            onActivity { activity ->
                val views = activity.window.decorView.allViews
                page = views.filterIsInstance<WebView>().firstOrNull()
            }
            page != null
        }
        onActivity {
            val shown = checkNotNull(page)
            assertEquals(true, shown.webViewClient.shouldOverrideUrlLoading(shown, Navigation(tapped)))
        }
        compose.waitForIdle()
    }

    private val application get() = shadowOf(RuntimeEnvironment.getApplication())

    @Config(shadows = [LaidOutWebView::class])
    @Test
    fun `a link opens the browser only when tapped and confirmed`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitIcon("Display")
            application.clearNextStartedActivities()

            scenario.leaveBook(tapped = false)
            compose.onNodeWithText(QUESTION).assertDoesNotExist()

            scenario.leaveBook(tapped = true)
            awaitText(QUESTION)
            click("Cancel")
            compose.waitUntilDoesNotExist(hasText(QUESTION), TIMEOUT_MS)
            assertNull(application.nextStartedActivity)

            scenario.leaveBook(tapped = true)
            click("Open")
            compose.waitUntilDoesNotExist(hasText(QUESTION), TIMEOUT_MS)
            val intent = application.nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent?.action)
            assertEquals(LINK, intent?.dataString)
        }
    }
}
