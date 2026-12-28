package org.coepoe.app.lembar.ui

import android.graphics.Rect
import android.os.Looper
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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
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
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.pager.R2ViewPager
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.InternalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.time.Duration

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

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class LibraryScreensTest : AppScreens() {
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
            click("Library")
            awaitText("Beta")
            compose.onNodeWithText("Search title, author or series").performTextInput("alp")
            compose.waitUntilDoesNotExist(hasText("Beta"), TIMEOUT_MS)
            click("List")
            clickIcon("Options for Alpha")
            click("Details")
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
    fun `card tells the progress, marks as finished and deletes after a question`() {
        withDatabase { db ->
            db.bookDao().insert(
                BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Alpha", addedAt = 1, tocCount = 260),
            )
            db.readingProgressDao().upsert(ReadingProgressEntity("b1", percent = 0.04, updatedAt = 1, tocNumber = 14))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            awaitText("14/260")
            awaitIcon("4 percent, entry 14 of 260, 246 left")
            clickIcon("Options for Alpha")
            click("Mark as finished")
            awaitIcon("100 percent, entry 260 of 260")

            clickIcon("Options for Alpha")
            click("Delete")
            click("Cancel")
            compose.waitUntilDoesNotExist(hasText("Cancel"), TIMEOUT_MS)
            awaitText("Alpha")
            clickIcon("Options for Alpha")
            click("Delete")
            awaitText("Delete “Alpha”?")
            click("Delete")
            compose.waitUntilDoesNotExist(hasText("Alpha"), TIMEOUT_MS)
        }
        assertEquals(null, withDatabase { it.bookDao().get("b1") })
    }

    @OptIn(InternalReadiumApi::class)
    @Test
    fun `bookmark in the library opens its place, the card the stored one`() {
        addBook()

        fun json(chapter: Int) =
            """{"href":"chapter_0000$chapter.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"totalProgression":0.5}}"""
        withDatabase { db ->
            db.readingProgressDao().upsert(ReadingProgressEntity("b1", json(2), percent = 0.3, updatedAt = 1))
            db.bookmarkDao().insert(BookmarkEntity("m1", "b1", json(3), excerpt = "Some text", createdAt = 1))
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun awaitChapter(index: Int) =
                compose.waitUntil(TIMEOUT_MS) {
                    var current: Int? = null
                    scenario.onActivity { activity ->
                        val views = activity.window.decorView.allViews
                        current = views.filterIsInstance<R2ViewPager>().firstOrNull()?.currentItem
                    }
                    current == index
                }
            click("Library")
            click("Alpha")
            awaitChapter(1)
            clickIcon("Back")
            click("Bookmarks")
            awaitText("Alpha")
            click("Some text")
            awaitChapter(2)
        }
    }

    @OptIn(InternalReadiumApi::class)
    @Test
    fun `home continues a book where it was left`() {
        addBook()
        val json = """{"href":"chapter_00003.xhtml","type":"application/xhtml+xml"}"""
        withDatabase { db ->
            db.bookDao().setOpened("b1", time = 1, tocCount = 1)
            val book = checkNotNull(db.bookDao().get("b1"))
            db.bookDao().update(book.copy(title = "Beta", tocCount = 2))
            db.readingProgressDao().upsert(
                ReadingProgressEntity("b1", json, percent = 0.5, updatedAt = 1, tocNumber = 1, tocTitle = "Chapter 7"),
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            listOf("Continue reading", "50%", "New chapters", "1 new", "Recently added").forEach(::awaitText)
            click("Chapter 7")
            compose.waitUntil(TIMEOUT_MS) {
                var current: Int? = null
                scenario.onActivity { activity ->
                    val views = activity.window.decorView.allViews
                    current = views.filterIsInstance<R2ViewPager>().firstOrNull()?.currentItem
                }
                current == 2
            }
            clickIcon("Back")
            awaitText("Continue reading")
            // It has been opened since.
            compose.waitUntilDoesNotExist(hasText("New chapters"), TIMEOUT_MS)
        }
    }

    @Test
    fun `settings lead to the folders and back leads home`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Settings")
            click("Sources")
            awaitText("Add folder")
            clickIcon("Back")
            awaitText("The folders that hold your books")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitText("Choose folders")
        }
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
            // Under Continue reading by now, which leads to the page.
            compose.onAllNodesWithText("Alpha").onFirst().performClick()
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

    @Test
    fun `filter and scroll position survive the bookmarks tab`() {
        withDatabase { db ->
            (listOf("Beta") + (10..69).map { "Alpha $it" }).forEach {
                db.bookDao().insert(BookEntity(it, it, BookType.NOVEL, BookFormat.EPUB, it, addedAt = 1))
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            awaitText("Alpha 10")
            compose.onNodeWithText("Search title, author or series").performTextInput("alp")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Alpha 69"))
            click("Bookmarks")
            awaitText("No bookmarks yet.")
            click("Reading")
            awaitText("Alpha 69")
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            awaitText("Alpha 10")
            compose.onNodeWithText("Beta").assertDoesNotExist()
        }
    }
}
