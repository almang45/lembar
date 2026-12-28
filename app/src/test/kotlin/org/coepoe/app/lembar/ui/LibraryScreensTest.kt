package org.coepoe.app.lembar.ui

import android.graphics.Rect
import android.media.AudioManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.core.view.allViews
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ActivityScenario
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.LembarApp
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.pager.R2ViewPager
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.InternalReadiumApi
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWebView
import org.robolectric.util.ReflectionHelpers.ClassParameter
import timber.log.Timber
import java.io.File
import java.time.Duration
import kotlin.concurrent.thread

private const val TIMEOUT_MS = 10_000L

private const val PAGE_HEIGHT = 1_000

/** How far a page can scroll. */
private const val LAST_SCREEN = 800

private const val CHAPTER_WIDTH = 1_200

private const val TOC =
    """<li><a href="chapter_00001.xhtml">One</a></li><li><a href="chapter_00003.xhtml">Three</a></li>"""

/** Readium waits for the layout of a page, and asks for its height; Robolectric has neither. */
@Implements(WebView::class)
open class LaidOutWebView : ShadowWebView() {
    @Implementation
    fun postVisualStateCallback(
        requestId: Long,
        callback: WebView.VisualStateCallback,
    ) = callback.onComplete(requestId)

    @Implementation
    fun computeVerticalScrollRange() = PAGE_HEIGHT
}

/** Whatever it is asked, this place in it has been read. */
@Implements(WebView::class)
class SecondAnchorWebView : LaidOutWebView() {
    @Implementation
    override fun evaluateJavascript(
        script: String,
        callback: ValueCallback<String>?,
    ) {
        callback?.onReceiveValue("""["c2"]""")
    }
}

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
// The real application and activity: navigation, Hilt and the database together.
@Config(application = LembarApp::class, qualifiers = "w400dp-h2000dp")
class LibraryScreensTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    // Robolectric does not run the startup provider that initializes WorkManager.
    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() = Timber.uprootAll()

    private fun <T> withDatabase(block: suspend (LembarDatabase) -> T): T {
        val db =
            Room
                .databaseBuilder<LembarDatabase>(RuntimeEnvironment.getApplication(), "lembar.db")
                .setDriver(AndroidSQLiteDriver())
                .build()
        return try {
            runBlocking { block(db) }
        } finally {
            db.close()
        }
    }

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MS)

    private fun click(text: String) {
        awaitText(text)
        compose.onNodeWithText(text).performClick()
    }

    private fun awaitIcon(name: String) = compose.waitUntilAtLeastOneExists(hasContentDescription(name), TIMEOUT_MS)

    private fun clickIcon(name: String) {
        awaitIcon(name)
        compose.onNodeWithContentDescription(name).performClick()
    }

    @Test
    fun `empty library points to the folders`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Choose folders")
            awaitText("Add folder")
        }
    }

    @Test
    fun `book is found, edited and shown with its new details`() {
        withDatabase { db ->
            listOf("Alpha", "Beta").forEach {
                db.bookDao().insert(BookEntity(it, it, BookType.NOVEL, BookFormat.EPUB, title = it, addedAt = 1))
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Alpha")
            click("Open library")
            awaitText("Beta")
            compose.onNodeWithText("Search title, author or series").performTextInput("alp")
            compose.waitUntilDoesNotExist(hasText("Beta"), TIMEOUT_MS)
            click("List")
            click("Alpha")
            awaitText("Unread · EPUB")
            click("Edit")

            awaitText("Number in series")
            compose.onNodeWithText("Number in series").performTextInput("x")
            compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Number in series").performTextReplacement("2,5")
            compose.onNodeWithText("Series").performTextInput("Saga")
            compose.onNodeWithText("Title").performTextReplacement("Gamma")
            compose.onNodeWithText("Save").performClick()

            click("Series: Saga #2.5")
            awaitText("Saga #2.5")
            awaitText("Gamma")
        }

        val book = withDatabase { db -> db.bookDao().get("Alpha") }
        assertEquals("Gamma" to true, book?.run { title to metadataLocked })
    }

    @Test
    fun `back gesture can be cancelled or finished`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun swipeBack(end: OnBackPressedDispatcher.() -> Unit) {
                val event = BackEventCompat(0f, 0f, 0.5f, BackEventCompat.EDGE_LEFT)
                scenario.onActivity { it.onBackPressedDispatcher.dispatchOnBackStarted(event) }
                compose.waitForIdle()
                scenario.onActivity { it.onBackPressedDispatcher.dispatchOnBackProgressed(event) }
                compose.waitForIdle()
                scenario.onActivity { it.onBackPressedDispatcher.end() }
                compose.waitForIdle()
            }
            click("Choose folders")
            awaitText("Add folder")
            swipeBack { dispatchOnBackCancelled() }
            compose.onNodeWithText("Add folder").assertIsDisplayed()
            compose.onNodeWithText("Choose folders").assertDoesNotExist()
            swipeBack { onBackPressed() }
            compose.onNodeWithText("Choose folders").assertIsDisplayed()
            compose.onNodeWithText("Add folder").assertDoesNotExist()
        }
    }

    @Test
    fun `book that cannot be opened leads to the folders`() {
        withDatabase { db ->
            db.bookDao().insert(BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Alpha", addedAt = 1))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Alpha")
            click("Read")
            click("Open sources")
            awaitText("Add folder")
        }
    }

    private fun addBook(toc: String = TOC) {
        val files = folder.root
        File(files, "book.epub").writeBytes(epub(METADATA, chapters = 4, cover = null, toc = toc))
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = files
        withDatabase { db ->
            db.sourceDao().insert(SourceEntity("s1", SourceKind.LOCAL_TREE, "Folder", "content://tree/1"))
            db.bookDao().insert(BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Alpha", addedAt = 1))
            db.bookLocationDao().upsert(BookLocationEntity("l1", "b1", "s1", "content://org.example.files/book.epub"))
        }
    }

    @OptIn(InternalReadiumApi::class)
    @Test
    fun `swipes pass chapters that do not load`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")

            // Robolectric loads no page, so Readium has no script there and reports no chapter.
            fun awaitChapter(index: Int) =
                compose.waitUntil(TIMEOUT_MS) {
                    var current: Int? = null
                    scenario.onActivity { activity ->
                        val views = activity.window.decorView.allViews
                        current = views.filterIsInstance<R2ViewPager>().firstOrNull()?.currentItem
                    }
                    current == index
                }
            awaitChapter(0)
            scenario.onActivity { activity ->
                val pages =
                    activity.window.decorView.allViews
                        .filterIsInstance<WebView>()
                        .toList()
                assertEquals(setOf(true), pages.map { it.settings.blockNetworkLoads }.toSet())
            }
            compose.onRoot().performTouchInput {
                down(centerRight - Offset(20f, 0f))
                moveTo(centerLeft)
                cancel()
            }
            compose.onRoot().performTouchInput { swipeLeft() }
            awaitChapter(1)
            compose.onRoot().performTouchInput { swipeLeft() }
            awaitChapter(2)
            compose.onRoot().performTouchInput { swipeRight() }
            awaitChapter(1)
        }
    }

    @OptIn(InternalReadiumApi::class)
    @Test
    fun `entry of the contents, bookmark and search hit open their chapter`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            clickIcon("Contents")
            awaitText("One")
            click("Three")
            compose.waitUntil(TIMEOUT_MS) {
                var current: Int? = null
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    current = views.filterIsInstance<R2ViewPager>().firstOrNull()?.currentItem
                }
                current == 2
            }
            compose.waitUntilDoesNotExist(hasText("One"), TIMEOUT_MS)
            // The bars are gone; a tap on a page that has not loaded brings them back.
            compose.onRoot().performTouchInput { click(center) }
            awaitText("50% · 2/2")

            compose.onNodeWithContentDescription("Add bookmark").performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Remove bookmark"), TIMEOUT_MS)
            clickIcon("Contents")
            click("One")
            compose.waitUntilDoesNotExist(hasText("Three"), TIMEOUT_MS)
            compose.onRoot().performTouchInput { click(center) }
            awaitText("0% · 1/2")
            clickIcon("Contents")
            click("Bookmarks")
            click("50%")
            compose.waitUntilDoesNotExist(hasText("Bookmarks"), TIMEOUT_MS)
            compose.onRoot().performTouchInput { click(center) }
            awaitText("50% · 2/2")
            compose.onNodeWithContentDescription("Remove bookmark").performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Add bookmark"), TIMEOUT_MS)

            compose.onNodeWithContentDescription("Search").performClick()
            awaitText("Search in this book")
            compose.onNodeWithText("Search in this book").performTextInput("x")
            compose.onNodeWithText("Search in this book").performImeAction()
            click("35%")
            compose.waitUntilDoesNotExist(hasText("Search in this book"), TIMEOUT_MS)
            compose.onRoot().performTouchInput { click(center) }
            awaitText("35% · 1/2")
        }
    }

    private fun ActivityScenario<MainActivity>.loadThirdPage() =
        onActivity { activity ->
            val views = activity.window.decorView.allViews
            val page = views.filterIsInstance<WebView>().first { it.url.orEmpty().endsWith("chapter_00003.xhtml") }
            page.scrollTo(0, 430)
            shadowOf(page).setGlobalVisibleRect(Rect(0, 0, 400, 2_000))
            page.webViewClient.onPageFinished(page, page.url)
        }

    @Config(shadows = [SecondAnchorWebView::class])
    @Test
    fun `chapters in one file are told apart once the page has loaded`() {
        addBook(
            """<li><a href="chapter_00003.xhtml#c1">C1</a></li><li><a href="chapter_00003.xhtml#c2">C2</a></li>""",
        )
        val json = """{"href":"chapter_00003.xhtml","type":"application/xhtml+xml"}"""
        withDatabase { it.readingProgressDao().upsert(ReadingProgressEntity("b1", json, percent = 0.5, updatedAt = 1)) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitText("1/2")
            scenario.loadThirdPage()
            // Readium waits a moment before it reports a place.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            awaitText("50% · 2/2")
        }
    }

    // Otherwise text has no real width.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `progress in the bar fits on one line and is read out with the title`() {
        val title = "Natural Performance ".repeat(50).trim()
        addBook("""<li><a href="chapter_00001.xhtml">$title</a></li>""")
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Alpha")
            click("Read")
            awaitIcon("entry 1 of 1, $title")
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithContentDescription(title, substring = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(1 to false, layout.lineCount to layout.isLineEllipsized(0))
        }
    }

    @Config(shadows = [LaidOutWebView::class])
    @Test
    fun `jump that does not move the page stores where the page is`() {
        addBook()
        val json = """{"href":"chapter_00003.xhtml","type":"application/xhtml+xml"}"""
        withDatabase { it.readingProgressDao().upsert(ReadingProgressEntity("b1", json, percent = 0.5, updatedAt = 1)) }

        fun savedProgression() =
            withDatabase { JSONObject(checkNotNull(it.readingProgressDao().get("b1")).locatorJson) }
                .optJSONObject("locations")
                ?.optDouble("progression")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitIcon("Contents")
            scenario.loadThirdPage()
            compose.waitUntil(TIMEOUT_MS) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                savedProgression() == 0.43
            }
            clickIcon("Contents")
            // Robolectric runs no script, so the page stays where it is.
            click("Three")
            compose.waitUntilDoesNotExist(hasText("One"), TIMEOUT_MS)
            // Longer than the delay of a save.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        }
        assertEquals(0.43, savedProgression())
    }

    @Test
    fun `rotating an open book leaves one navigator that scrolls at the stored position`() {
        addBook()
        val json =
            """{"href":"chapter_00003.xhtml","type":"application/xhtml+xml","locations":{"progression":0.4}}"""
        withDatabase { it.readingProgressDao().upsert(ReadingProgressEntity("b1", json, percent = 0.6, updatedAt = 1)) }

        fun awaitOneNavigator(scenario: ActivityScenario<MainActivity>) =
            compose.waitUntil(TIMEOUT_MS) {
                var navigators = emptyList<EpubNavigatorFragment>()
                scenario.onActivity { activity ->
                    navigators = activity.supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
                }
                navigators.singleOrNull()?.let {
                    val locator = it.currentLocator.value
                    it.isResumed && it.settings.value.scroll && locator.href.toString() == "chapter_00003.xhtml" &&
                        locator.locations.progression == 0.4
                } == true
            }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            awaitOneNavigator(scenario)
            scenario.recreate()
            awaitOneNavigator(scenario)
        }
    }

    @OptIn(InternalReadiumApi::class, ExperimentalReadiumApi::class)
    @Test
    fun `pages keep the place, stay chosen and do not skip a chapter that is loading`() {
        addBook()
        val json =
            """{"href":"chapter_00003.xhtml","type":"application/xhtml+xml","locations":{"progression":0.4}}"""
        withDatabase { it.readingProgressDao().upsert(ReadingProgressEntity("b1", json, percent = 0.6, updatedAt = 1)) }

        fun ActivityScenario<MainActivity>.awaitReader(
            scroll: Boolean,
            chapter: Int,
        ) = compose.waitUntil(TIMEOUT_MS) {
            var found = false
            onActivity { activity ->
                val navigators = activity.supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
                val pager =
                    activity.window.decorView.allViews
                        .filterIsInstance<R2ViewPager>()
                        .firstOrNull()
                val overflow = navigators.singleOrNull()?.overflow?.value
                found = overflow?.scroll == scroll && pager?.currentItem == chapter
            }
            found
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Alpha")
            click("Read")
            scenario.awaitReader(scroll = true, chapter = 2)
            clickIcon("Display")
            click("Pages")
            scenario.awaitReader(scroll = false, chapter = 2)
            click("Scroll")
            scenario.awaitReader(scroll = true, chapter = 2)
            click("Pages")
            scenario.awaitReader(scroll = false, chapter = 2)
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitText("Alpha")
            // Also under Continue reading by now.
            compose.onAllNodesWithText("Alpha").onFirst().performClick()
            click("Read")
            scenario.awaitReader(scroll = false, chapter = 2)
            // The page has not loaded: Readium must not skip it for a tap on the edge, which a swipe is to it as well,
            // nor must the swipe between scrolling chapters.
            compose.onRoot().performTouchInput { click(centerRight - Offset(20f, 0f)) }
            compose.waitUntilDoesNotExist(hasContentDescription("Display"), TIMEOUT_MS)
            compose.onRoot().performTouchInput { swipeRight() }
            awaitIcon("Display")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            scenario.awaitReader(scroll = false, chapter = 2)
        }
    }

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
                    val pages = activity.window.decorView.allViews.filterIsInstance<WebView>()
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

    @Test
    fun `screen stays on only in the reader`() {
        addBook()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun staysOn(): Boolean {
                var on = false
                compose.waitForIdle()
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    on = views.any { it.keepScreenOn }
                }
                return on
            }
            click("Alpha")
            awaitText("Read")
            assertEquals(false, staysOn())
            click("Read")
            awaitIcon("Display")
            assertEquals(true, staysOn())
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitText("Read")
            assertEquals(false, staysOn())
        }
    }

    @Test
    fun `typing into a value over the limit changes neither text nor cursor`() {
        val authors = "a".repeat(600) + " end"
        withDatabase { db ->
            db.bookDao().insert(
                BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Alpha", authors = authors, addedAt = 1),
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Alpha")
            click("Edit")

            awaitText("Number in series")
            compose.onNodeWithText("Authors").performTextInputSelection(TextRange(10))
            compose.onNodeWithText("Authors").performTextInput("x")
            compose
                .onNodeWithText("Authors")
                .assertTextContains(authors)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(10)))
        }
    }
}
