package org.coepoe.app.lembar.ui

import android.graphics.Rect
import android.os.Looper
import android.webkit.WebView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.pager.R2ViewPager
import org.readium.r2.shared.InternalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class CustomLookScreensTest : AppScreens() {
    @OptIn(InternalReadiumApi::class)
    private fun ActivityScenario<MainActivity>.pager(): R2ViewPager? {
        var pager: R2ViewPager? = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.waitForIdle()
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            // Readium knows its place once a page has loaded, and Robolectric loads none.
            views.filterIsInstance<WebView>().toList().forEach {
                shadowOf(it).setGlobalVisibleRect(Rect(0, 0, 400, 2_000))
                it.webViewClient.onPageFinished(it, it.url)
            }
            val pagers = views.filterIsInstance<R2ViewPager>()
            pager = pagers.singleOrNull()?.takeIf { it.allViews.any { view -> view is WebView } }
        }
        return pager
    }

    @OptIn(InternalReadiumApi::class)
    @Config(shadows = [LaidOutWebView::class])
    @Test
    fun `custom colours open the pages anew at the same chapter`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            // The button does nothing until there are pages.
            compose.waitUntil(TIMEOUT_MS) { scenario.pager() != null }
            clickIcon("Next chapter")
            compose.waitUntil(TIMEOUT_MS) { scenario.pager()?.currentItem == 1 }
            val before = scenario.pager()

            clickIcon("Display")
            click("Custom")
            awaitText("Link colour (hex)")
            compose.waitUntil(TIMEOUT_MS) { scenario.pager().let { it != null && it !== before } }
            assertEquals(1, scenario.pager()?.currentItem)

            val custom = scenario.pager()
            compose.onNodeWithText("Link colour (hex)").performTextReplacement("#cc0000")
            compose.waitUntilAtLeastOneExists(hasText("CC0000"), TIMEOUT_MS)
            compose.waitUntil(TIMEOUT_MS) { scenario.pager().let { it != null && it !== custom } }
            assertEquals(1, scenario.pager()?.currentItem)
            assertNotSame(before, scenario.pager())
        }
    }
}
