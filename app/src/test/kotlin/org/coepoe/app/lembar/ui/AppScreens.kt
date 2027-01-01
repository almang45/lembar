package org.coepoe.app.lembar.ui

import android.os.Looper
import android.webkit.WebView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.LembarApp
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView
import timber.log.Timber
import java.io.File

internal const val TIMEOUT_MS = 10_000L

internal const val PAGE_HEIGHT = 1_000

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

/** What the tests of the screens share. */
@OptIn(ExperimentalTestApi::class)
// The real application and activity: navigation, Hilt and the database together.
@Config(application = LembarApp::class, qualifiers = "w400dp-h2000dp")
open class AppScreens {
    /**
     * Compose has one dispatcher for all tests. What it has posted when a test ends, Robolectric drops, and then it
     * waits for that in every later test, where no frames move the clock any more. Must be around [compose], at whose
     * end a snackbar that is still open posts something.
     */
    @get:Rule(order = Rule.DEFAULT_ORDER - 1)
    val drained =
        object : ExternalResource() {
            override fun after() = shadowOf(Looper.getMainLooper()).idle()
        }

    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    // Robolectric does not run the startup provider that initializes WorkManager.
    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() = Timber.uprootAll()

    protected fun <T> withDatabase(block: suspend (LembarDatabase) -> T): T {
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

    protected fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MS)

    protected fun click(text: String) {
        awaitText(text)
        compose.onNodeWithText(text).performClick()
    }

    protected fun awaitIcon(name: String) = compose.waitUntilAtLeastOneExists(hasContentDescription(name), TIMEOUT_MS)

    protected fun clickIcon(name: String) {
        awaitIcon(name)
        compose.onNodeWithContentDescription(name).performClick()
    }

    protected fun addBook(toc: String = TOC) {
        val files = folder.root
        File(files, "book.epub").writeBytes(epub(METADATA, chapters = 4, cover = null, toc = toc))
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = files
        withDatabase { db ->
            db.sourceDao().insert(SourceEntity("s1", SourceKind.LOCAL_TREE, "Folder", "content://tree/1"))
            db.bookDao().insert(BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, "Alpha", addedAt = 1))
            db.bookLocationDao().upsert(BookLocationEntity("l1", "b1", "s1", "content://org.example.files/book.epub"))
        }
    }
}
