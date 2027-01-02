package org.coepoe.app.lembar.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.media.AudioManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.net.toUri
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.pager.R2ViewPager
import org.readium.r2.shared.InternalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlin.concurrent.thread

/** How far a page can scroll. */
private const val LAST_SCREEN = 800

private const val CHAPTER_WIDTH = 1_200

private const val SCREEN = 100

private const val PARAGRAPH_TOP = 300

private const val PARAGRAPH =
    """{"href":"#","type":"application/xhtml+xml","locations":{"cssSelector":"p"},"text":{"highlight":"x"}}"""

/** Every scroll by a screen is past its end, and a jump into it moves it. */
@Implements(WebView::class)
class OneScreenWebView : LaidOutWebView() {
    @RealObject
    private lateinit var view: WebView

    /** The part of the screen that the last turn asked for. */
    var step = 0.0

    @Implementation
    override fun evaluateJavascript(
        script: String,
        callback: ValueCallback<String>?,
    ) {
        Regex(""" : (-?[\d.]+);""").find(script)?.let { step = it.groupValues[1].toDouble() }
        if ("scrollBy" in script) callback?.onReceiveValue("false")
        val place = Regex("""scrollToPosition\("(.+)"\)""").find(script) ?: return
        view.scrollTo(0, minOf((place.groupValues[1].toDouble() * PAGE_HEIGHT).toInt(), LAST_SCREEN))
    }
}

/** Room for several screens in a chapter. */
@Implements(WebView::class)
open class ManyScreensWebView : LaidOutWebView() {
    @RealObject
    private lateinit var view: WebView

    @Implementation
    override fun evaluateJavascript(
        script: String,
        callback: ValueCallback<String>?,
    ) {
        if ("scrollBy" !in script) return
        view.scrollTo(0, view.scrollY + SCREEN)
        callback?.onReceiveValue("true")
    }
}

/** Tells a paragraph at the top of the screen, and finds it again further down, as with another font. */
@Implements(WebView::class)
class ParagraphWebView : ManyScreensWebView() {
    @RealObject
    private lateinit var view: WebView

    @Implementation
    override fun evaluateJavascript(
        script: String,
        callback: ValueCallback<String>?,
    ) {
        when {
            "findFirstVisibleLocator" in script -> callback?.onReceiveValue(PARAGRAPH)
            "getBoundingClientRect().top / window" in script -> callback?.onReceiveValue("0")
            "document.fonts.status" in script -> callback?.onReceiveValue("\"loaded\"")
            "scrollToLocator" in script -> view.scrollTo(0, PARAGRAPH_TOP)
            else -> super.evaluateJavascript(script, callback)
        }
    }
}

/** Three pages in a chapter, when it is 400 wide. */
@Implements(WebView::class)
class ThreePagesWebView : LaidOutWebView() {
    @Implementation
    fun computeHorizontalScrollRange() = CHAPTER_WIDTH
}

/** Takes the focus like any view; Robolectric leaves that to the browser, which it does not have. */
@Implements(WebView::class)
class FocusableWebView : LaidOutWebView() {
    @RealObject
    private lateinit var view: WebView

    @Implementation
    fun requestFocus(
        direction: Int,
        previous: Rect?,
    ): Boolean {
        view.isFocusableInTouchMode = true
        return Shadow.directlyOn(
            view,
            View::class.java,
            "requestFocus",
            ClassParameter.from(Int::class.java, direction),
            ClassParameter.from(Rect::class.java, previous),
        )
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class PageTurnScreensTest : AppScreens() {
    /** To the window in front, as Android does. Returns the chapter on the screen after the turn. */
    private fun ActivityScenario<MainActivity>.press(keyCode: Int): Int? {
        loadPages()
        onActivity { activity ->
            val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
            // Through the whole input pipeline, which a call of dispatchKeyEvent leaves out.
            val window = BaseInputConnection((dialog?.window ?: activity.window).decorView, false)
            window.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            window.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        return chapterAfterTurn()
    }

    private fun ActivityScenario<MainActivity>.tap(x: Int): Int? {
        loadPages()
        callFromPage("onTap", """{"defaultPrevented":false,"x":$x,"y":500}""")
        return chapterAfterTurn()
    }

    /** As the script of Readium in the page does, which has a thread of its own. */
    private fun ActivityScenario<MainActivity>.callFromPage(
        name: String,
        json: String,
    ) {
        var script: Any? = null
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            script = shadowOf(views.filterIsInstance<WebView>().first()).getJavascriptInterface("Android")
        }
        val method = checkNotNull(script).javaClass.getMethod(name, String::class.java)
        val call = thread { method.invoke(script, json) }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !call.isAlive
        }
    }

    private fun ActivityScenario<MainActivity>.loadPages() {
        // Readium hides a page until it has loaded, and Robolectric loads none.
        onActivity { activity ->
            val pages =
                activity.window.decorView.allViews
                    .filterIsInstance<WebView>()
                    .toList()
            pages.forEach { page ->
                shadowOf(page).setGlobalVisibleRect(Rect(0, 0, 400, 2_000))
                page.webViewClient.onPageFinished(page, page.url)
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    @OptIn(InternalReadiumApi::class)
    private fun ActivityScenario<MainActivity>.chapterAfterTurn(): Int? {
        var chapter: Int? = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.waitForIdle()
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            chapter = views.filterIsInstance<R2ViewPager>().firstOrNull()?.currentItem
        }
        return chapter
    }

    @Config(shadows = [OneScreenWebView::class])
    @Test
    fun `volume keys turn pages only when chosen and with no sheet open`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitIcon("Display")
            assertEquals("off", 0, scenario.press(KeyEvent.KEYCODE_VOLUME_DOWN))
            clickIcon("Display")
            click("Turn pages with the volume and media keys")
            assertEquals("sheet", 0, scenario.press(KeyEvent.KEYCODE_VOLUME_DOWN))
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitUntilDoesNotExist(hasText("Font size"), TIMEOUT_MS)

            assertEquals(1, scenario.press(KeyEvent.KEYCODE_VOLUME_DOWN))
            compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
            assertEquals(2, scenario.press(KeyEvent.KEYCODE_VOLUME_DOWN))
            assertEquals(1, scenario.press(KeyEvent.KEYCODE_VOLUME_UP))
            assertEquals("other key", 1, scenario.press(KeyEvent.KEYCODE_VOLUME_MUTE))
            assertEquals("page turner", 2, scenario.press(KeyEvent.KEYCODE_PAGE_DOWN))
        }
    }

    @Config(shadows = [OneScreenWebView::class])
    @Test
    fun `taps on the sides turn pages until that is turned off`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitIcon("Display")
            assertEquals(1, scenario.tap(390))
            compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
            assertEquals(0, scenario.tap(10))
            assertEquals("middle", 0, scenario.tap(200))
            clickIcon("Display")
            click("Tap the left or right side to turn pages")
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitUntilDoesNotExist(hasText("Font size"), TIMEOUT_MS)
            assertEquals("off", 0, scenario.tap(390))
            compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
        }
    }

    @Config(shadows = [OneScreenWebView::class])
    @Test
    fun `a turn is shorter by the part of the page under the bars`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun stepAfterTap(x: Int): Double {
                val steps = mutableListOf<Double>()

                fun forPages(action: (WebView) -> Unit) =
                    scenario.onActivity { activity ->
                        activity.window.decorView.allViews
                            .filterIsInstance<WebView>()
                            .forEach(action)
                    }
                forPages {
                    // Robolectric gives a page no height.
                    it.bottom = 2_000
                    Shadow.extract<OneScreenWebView>(it).step = 0.0
                }
                scenario.tap(x)
                forPages { steps += Shadow.extract<OneScreenWebView>(it).step }
                return steps.single { it != 0.0 }
            }
            click("Alpha")
            click("Read")
            awaitIcon("Display")
            // The bottom bar is 80 high and the top one 64.
            assertEquals(0.9 - 80 / 2_000.0, stepAfterTap(390), 0.001)
            compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
            assertEquals("no bars", 0.9, stepAfterTap(390), 0.001)
            scenario.tap(200)
            awaitIcon("Display")
            assertEquals(-0.9 + 64 / 2_000.0, stepAfterTap(10), 0.001)
        }
    }

    @Config(shadows = [FocusableWebView::class])
    @Test
    fun `tab and escape lead from the page to the bars, which keep the focus`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun pageHasFocus(): Boolean {
                var focused = false
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    focused = views.filterIsInstance<WebView>().any { it.hasFocus() }
                }
                return focused
            }

            fun pressInPage(code: String) {
                scenario.callFromPage("onKey", """{"type":"down","code":"$code"}""")
                scenario.chapterAfterTurn()
            }
            click("Alpha")
            click("Read")
            awaitIcon("Display")
            for (code in listOf("Tab", "Escape")) {
                scenario.tap(200)
                compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    val pages = views.filterIsInstance<WebView>()
                    // Android gives no focus to a view without a size.
                    pages.forEach { it.right = 400 }
                    pages.forEach { it.bottom = 2_000 }
                    pages.first().requestFocus()
                }
                assertEquals(true, pageHasFocus())
                pressInPage(code)
                awaitIcon("Display")
                compose.onNodeWithContentDescription("Back").assertIsFocused()
                // As Enter does; a touch would take the focus away. The next page then comes to rest.
                compose.onNodeWithContentDescription("Next chapter").performSemanticsAction(SemanticsActions.OnClick)
                scenario.chapterAfterTurn()
                scenario.loadPages()
                scenario.chapterAfterTurn()
                assertEquals("$code, then the next chapter", false, pageHasFocus())
                compose.onNodeWithContentDescription("Back").assertIsFocused()
            }

            pressInPage("MediaTrackNext")
            val audio = shadowOf(RuntimeEnvironment.getApplication().getSystemService(AudioManager::class.java))
            assertEquals(
                listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_NEXT),
                audio.dispatchedMediaKeyEvents.map { it.keyCode },
            )
        }
    }

    /** The stored chapter and how far into it, after the delay of a save. */
    private fun savedPlace(): Pair<String, Double> {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        var place = "" to -1.0
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            val json = withDatabase { it.readingProgressDao().get("b1") }?.locatorJson ?: return@waitUntil false
            val locator = JSONObject(json)
            val last = place
            place = locator.getString("href") to locator.getJSONObject("locations").getDouble("progression")
            place == last
        }
        return place
    }

    @Config(shadows = [OneScreenWebView::class])
    @Test
    fun `back from the start of a chapter leads to the end of the one before, and that is stored`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            clickIcon("Next chapter")
            assertEquals(0, scenario.tap(10))
            assertEquals("chapter_00001.xhtml" to 0.8, savedPlace())
            assertEquals(1, scenario.press(KeyEvent.KEYCODE_PAGE_DOWN))
            assertEquals("next opens at the start", "chapter_00002.xhtml" to 0.0, savedPlace())
            assertEquals(0, scenario.press(KeyEvent.KEYCODE_PAGE_UP))
            assertEquals("chapter_00001.xhtml" to 0.8, savedPlace())

            // The bars are gone; a tap in the middle brings them back.
            scenario.tap(200)
            clickIcon("Next chapter")
            assertEquals(1, scenario.chapterAfterTurn())
            clickIcon("Previous chapter")
            assertEquals(0, scenario.chapterAfterTurn())
            assertEquals("a button is a jump", "chapter_00001.xhtml" to 0.0, savedPlace())
        }
    }

    /** Opens a book whose stored chapter is missing, does [move], and returns the place that is stored then. */
    private fun placeAfter(move: ActivityScenario<MainActivity>.() -> Unit): Pair<String, Double> {
        addBook()
        val stored =
            """{"href":"gone.xhtml","type":"application/xhtml+xml","locations":{"progression":0.4,"totalProgression":0}}"""
        val progress = ReadingProgressEntity("b1", stored, percent = 0.0, updatedAt = 1)
        withDatabase { it.readingProgressDao().upsert(progress) }
        return ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            scenario.awaitPages()
            scenario.loadPages()
            scenario.move()
            scenario.chapterAfterTurn()
            savedPlace()
        }
    }

    private fun ActivityScenario<MainActivity>.awaitPages() =
        compose.waitUntil(TIMEOUT_MS) {
            var found = false
            onActivity { activity ->
                val views = activity.window.decorView.allViews
                found = views.any { it is WebView }
            }
            found
        }

    private fun ActivityScenario<MainActivity>.scrollPage() =
        onActivity { activity ->
            val page =
                activity.window.decorView.allViews
                    .filterIsInstance<WebView>()
                    .first()
            page.scrollBy(0, SCREEN)
        }

    @Config(shadows = [ManyScreensWebView::class])
    @Test
    fun `page that moves by itself keeps the place in a missing chapter`() =
        assertEquals("gone.xhtml" to 0.4, placeAfter { scrollPage() })

    @Config(shadows = [ManyScreensWebView::class])
    @Test
    fun `turn of a page, as by a key, counts as a move`() =
        // From the script of the page, so that no finger is on the screen.
        assertEquals("chapter_00001.xhtml" to 0.1, placeAfter { tap(390) })

    @Config(shadows = [ManyScreensWebView::class])
    @Test
    fun `finger counts as a move`() =
        assertEquals(
            "chapter_00001.xhtml" to 0.1,
            placeAfter {
                compose.onRoot().performTouchInput { down(center) }
                scrollPage()
            },
        )

    @Config(shadows = [ManyScreensWebView::class])
    @Test
    fun `mouse wheel counts as a move`() =
        assertEquals(
            "chapter_00001.xhtml" to 0.1,
            placeAfter {
                compose.onRoot().performMouseInput {
                    moveTo(center)
                    scroll(1f)
                }
                scrollPage()
            },
        )

    /** Through the sheet, and until the new pages have gone to their start. */
    private fun ActivityScenario<MainActivity>.importFont() {
        fun page(): WebView? {
            var page: WebView? = null
            onActivity { activity ->
                val views = activity.window.decorView.allViews
                page = views.filterIsInstance<WebView>().firstOrNull()
            }
            return page
        }
        File(folder.root, "font.otf").writeText("OTTO")
        val before = page()
        clickIcon("Display")
        click("Import font (TTF or OTF)")
        onActivity { activity ->
            val picker = shadowOf(activity).nextStartedActivityForResult.intent
            val picked = Intent().setData("content://org.example.files/font.otf".toUri())
            shadowOf(activity).receiveResult(picker, Activity.RESULT_OK, picked)
        }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            page().let { it != null && it !== before }
        }
        compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
        compose.waitUntilDoesNotExist(hasText("Font size"), TIMEOUT_MS)
        loadPages()
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            page()?.scrollY == PARAGRAPH_TOP
        }
    }

    @Config(shadows = [ParagraphWebView::class])
    @Test
    fun `imported font keeps the place in a missing chapter`() =
        assertEquals("gone.xhtml" to 0.4, placeAfter { importFont() })

    @Config(shadows = [ParagraphWebView::class])
    @Test
    fun `turn after an imported font counts as a move from its paragraph`() =
        assertEquals(
            "chapter_00001.xhtml" to 0.4,
            placeAfter {
                importFont()
                tap(390)
            },
        )

    /** Asks for the chapter like a web view, which Robolectric does not do. */
    private fun ActivityScenario<MainActivity>.failToRead(chapter: String) {
        var response: WebResourceResponse? = null
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            val page = views.filterIsInstance<WebView>().first { it.url.orEmpty().endsWith(chapter) }
            val request =
                object : WebResourceRequest {
                    override fun getUrl() = checkNotNull(page.url).toUri()

                    override fun isForMainFrame() = true

                    override fun isRedirect() = false

                    override fun hasGesture() = false

                    override fun getMethod() = "GET"

                    override fun getRequestHeaders() = emptyMap<String, String>()
                }
            response = page.webViewClient.shouldInterceptRequest(page, request)
        }
        // Readium cannot serve its error page either.
        assertThrows(IOException::class.java) { checkNotNull(response).data.use { it.readBytes() } }
    }

    @Config(shadows = [OneScreenWebView::class])
    @Test
    fun `chapter that failed is a place again once it has been loaded anew`() {
        // More than a chapter may have.
        addBook(padding = mapOf("chapter_00002.xhtml" to 17 * 1024 * 1024))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun go(button: String) {
                scenario.loadPages()
                clickIcon(button)
                scenario.chapterAfterTurn()
                scenario.loadPages()
            }
            click("Alpha")
            click("Read")
            scenario.awaitPages()
            scenario.loadPages()
            scenario.failToRead("chapter_00002.xhtml")
            go("Next chapter")
            assertEquals("chapter_00001.xhtml" to 0.0, savedPlace())
            // Far enough for Readium to drop the page.
            repeat(2) { go("Next chapter") }
            assertEquals("chapter_00004.xhtml" to 0.0, savedPlace())
            repeat(2) { go("Previous chapter") }
            assertEquals("chapter_00002.xhtml" to 0.0, savedPlace())
        }
    }

    @OptIn(InternalReadiumApi::class)
    @Config(shadows = [ThreePagesWebView::class])
    @Test
    fun `back in pages waits for the chapter before and opens its last page`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun page(chapter: Int): WebView {
                var page: WebView? = null
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    page = views.filterIsInstance<WebView>().first { it.url.orEmpty().endsWith("_0000$chapter.xhtml") }
                }
                return checkNotNull(page)
            }
            click("Alpha")
            click("Read")
            clickIcon("Display")
            click("Pages")
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitUntilDoesNotExist(hasText("Font size"), TIMEOUT_MS)
            clickIcon("Next chapter")
            assertEquals(1, scenario.chapterAfterTurn())
            scenario.loadPages()
            compose.runOnUiThread {
                // Robolectric gives a page no width, and Readium counts the pages by it.
                page(1).right = 400
                page(1).visibility = View.INVISIBLE
            }
            assertEquals("still loading", 1, scenario.tap(10))
            compose.runOnUiThread { page(1).visibility = View.VISIBLE }
            assertEquals(0, scenario.chapterAfterTurn())
            assertEquals(800, page(1).scrollX)

            // The reader goes on while the turn back waits.
            scenario.tap(200)
            clickIcon("Next chapter")
            assertEquals(1, scenario.chapterAfterTurn())
            scenario.loadPages()
            compose.runOnUiThread { page(1).visibility = View.INVISIBLE }
            assertEquals("still loading", 1, scenario.tap(10))
            scenario.onActivity { activity ->
                val views = activity.window.decorView.allViews
                views.filterIsInstance<R2ViewPager>().first().currentItem = 2
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            assertEquals("not back from the new place", 2, scenario.chapterAfterTurn())
        }
    }

    @Test
    fun `buttons pass the chapters and stop at the first and last one`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitIcon("Next chapter")
            compose.onNodeWithContentDescription("Previous chapter").assertIsNotEnabled()
            repeat(3) { clickIcon("Next chapter") }
            assertEquals(3, scenario.chapterAfterTurn())
            compose.onNodeWithContentDescription("Next chapter").assertIsNotEnabled()
            clickIcon("Previous chapter")
            assertEquals(2, scenario.chapterAfterTurn())
        }
    }

    @Config(shadows = [LaidOutWebView::class])
    @Test
    fun `volume keys turn pages that do not scroll`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            clickIcon("Display")
            click("Pages")
            click("Turn pages with the volume and media keys")
            compose.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            compose.waitUntilDoesNotExist(hasText("Font size"), TIMEOUT_MS)
            // No page is wider than the screen here, so each one is the last of its chapter.
            assertEquals(1, scenario.press(KeyEvent.KEYCODE_VOLUME_DOWN))
            assertEquals(0, scenario.press(KeyEvent.KEYCODE_VOLUME_UP))
        }
    }
}
