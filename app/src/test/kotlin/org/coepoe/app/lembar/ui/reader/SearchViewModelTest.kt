package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.epub.MAX_SEARCH_HITS
import org.coepoe.app.lembar.epub.keepOffline
import org.coepoe.app.lembar.epub.searchPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Href
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.LocalizedString
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.LocatorCollection
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.PerResourcePositionsService
import org.readium.r2.shared.publication.services.search.SearchError
import org.readium.r2.shared.publication.services.search.SearchIterator
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.SearchTry
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.InMemoryResource
import org.readium.r2.shared.util.resource.Resource
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

private const val TIMEOUT_MS = 20_000L

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class SearchViewModelTest {
    private fun hit(text: Locator.Text) =
        Locator(checkNotNull(Url("a.xhtml")), MediaType.XHTML, title = "One", text = text)

    /** Finds [pages] one by one, and then ends or fails. */
    private class FakeSearch(
        private val pages: List<List<Locator>>,
        private val fails: Boolean,
    ) : SearchService {
        override val options = SearchService.Options()

        override suspend fun search(
            query: String,
            options: SearchService.Options?,
        ) = object : SearchIterator {
            private val left = ArrayDeque(pages)

            override suspend fun next(): SearchTry<LocatorCollection?> =
                when {
                    left.isNotEmpty() -> Try.success(LocatorCollection(locators = left.removeFirst()))
                    fails -> Try.failure(SearchError.Reading(ReadError.Decoding("damaged")))
                    else -> Try.success(null)
                }
        }
    }

    private fun publication(
        vararg pages: List<Locator>,
        fails: Boolean = false,
    ) = Publication(
        Manifest(metadata = Metadata(localizedTitle = LocalizedString("Judul"))),
        servicesBuilder = Publication.ServicesBuilder(search = { FakeSearch(pages.toList(), fails) }),
    )

    private fun book(chapters: List<String>): Publication {
        val names = chapters.indices.map { "chapter_$it.xhtml" }
        val files = names.map { checkNotNull(Url(it)) }.zip(chapters).toMap()
        val container =
            object : Container<Resource> {
                override val entries = files.keys

                override fun get(url: Url): Resource? =
                    files[url]?.let {
                        InMemoryResource("<html><head><title/></head><body>$it</body></html>".toByteArray())
                    }

                override fun close() = Unit
            }
        return Publication
            .Builder(
                Manifest(
                    metadata = Metadata(localizedTitle = LocalizedString("Judul")),
                    readingOrder = names.map { Link(checkNotNull(Href(it)), MediaType.XHTML) },
                ),
                container,
                Publication.ServicesBuilder(positions = PerResourcePositionsService.createFactory(MediaType.XHTML)),
            ).apply {
                keepOffline()
                searchPages()
            }.build()
    }

    @Test
    fun `hits come with the text around them, cut to a line`() {
        val long = hit(Locator.Text(before = "a".repeat(50), highlight = "kata", after = "b".repeat(90)))
        assertEquals(SearchHit(long, "…" + "a".repeat(40), "kata", "b".repeat(80) + "…"), long.toHit())

        val short = hit(Locator.Text(highlight = "kata", after = " lain"))
        assertEquals(SearchHit(short, "", "kata", " lain"), short.toHit())
    }

    @Test
    fun `hits add up until the end, a failure or the limit`() =
        runBlocking {
            val page = List(2) { hit(Locator.Text(before = "$it ", highlight = "kata")) }
            val states = publication(page, page).searchStates("kata").toList()
            assertEquals(listOf(2, 4, 4), states.map { it.hits.size })
            assertEquals(
                listOf(SearchStatus.RUNNING, SearchStatus.RUNNING, SearchStatus.DONE),
                states.map { it.status },
            )

            val failed = publication(page, fails = true).searchStates("kata").last()
            assertEquals(2 to SearchStatus.FAILED, failed.hits.size to failed.status)

            val many = List(MAX_SEARCH_HITS + 1) { page[0] }
            val limited = publication(many, page).searchStates("kata").last()
            assertEquals(MAX_SEARCH_HITS to SearchStatus.LIMITED, limited.hits.size to limited.status)
        }

    @Test
    fun `chapters are searched without regard to case and accents`() =
        runBlocking {
            val book = book(listOf("<p>Satu</p>", "<p>Di sebuah <b>Kafé</b> &amp; toko</p>", "<p>kafe</p>"))
            val state = book.searchStates("kafe").last()

            assertEquals(SearchStatus.DONE, state.status)
            assertEquals(listOf("Kafé", "kafe"), state.hits.map { it.match })
            assertEquals("Di sebuah " to " & toko", state.hits[0].before to state.hits[0].after)
            assertEquals(Url("chapter_1.xhtml"), state.hits[0].locator.href)
            val last = state.hits[1].locator
            assertTrue(checkNotNull(last.locations.totalProgression) in 2 / 3.0..1.0)
        }

    /** As the script of Readium gets it, read by another parser than that of the search. */
    private suspend fun Publication.servedText(): String {
        val page = checkNotNull(get(readingOrder[0])).read().getOrElse { error(it.message) }
        val source = InputSource(StringReader(page.decodeToString().removePrefix("\uFEFF")))
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(source)
        return document.getElementsByTagName("body").item(0).textContent
    }

    @Test
    fun `hits have the exact text of the page, however it is written`() =
        runBlocking {
            val spellings =
                mapOf(
                    "<p>Di rumah\nbesar itu.</p>" to "rumah\nbesar",
                    "<p>Di rumah\r\n    besar itu.</p>" to "rumah\n    besar",
                    "<p>Di rumah&#160;besar itu.</p>" to "rumah\u00A0besar",
                    "<p>Di ru&#173;mah be\u200Bsar itu.</p>" to "ru\u00ADmah be\u200Bsar",
                    "<p>Di <i>rumah</i> <b>be</b>sar itu.</p>" to "rumah besar",
                    "<p>Di rumah<br/>besar itu.</p>" to "rumahbesar",
                    "<p>Di rumah</p><p>besar itu.</p>" to "rumahbesar",
                    "<pre>Di rumah  \n besar itu.</pre>" to "rumah  \n besar",
                    "<style>rumah besar</style><p>Di <![CDATA[rumah]]> besar itu.</p>" to "rumah besar",
                )
            // The last one is what Readium would open for all the others, if their text were tidy.
            val decoy = "<p>Lain: rumah besar.</p>"
            spellings.forEach { (source, match) ->
                val book = book(listOf(source + decoy))
                val page = book.servedText()
                val hits = book.searchStates("rumah  besar").last().hits

                assertEquals(source, listOf(match, "rumah besar"), hits.map { it.locator.text.highlight })
                assertEquals(source, setOf("rumah besar"), hits.map { it.match }.toSet())
                assertTrue(source, hits[0].after.startsWith(" itu. Lain:"))
                hits.forEach {
                    val text = it.locator.text
                    assertTrue(source, page.contains(text.before + text.highlight + text.after))
                }
            }
        }

    @Test
    fun `thousands of chapters without a hit do not overflow the stack`() =
        runBlocking {
            val state = book(List(5_000) { "<p>x</p>" } + "<p>kata</p>").searchStates("kata").last()
            assertEquals(1 to SearchStatus.DONE, state.hits.size to state.status)
        }

    @Test
    fun `one chapter full of hits stops at the limit`() =
        runBlocking {
            val state = book(listOf("<p>${"a ".repeat(100_000)}</p>")).searchStates("a").last()
            assertEquals(MAX_SEARCH_HITS to SearchStatus.LIMITED, state.hits.size to state.status)
        }

    @Test
    fun `only an opened hit is highlighted, and a blank query clears everything`() {
        val target = hit(Locator.Text(highlight = "kata"))
        val viewModel = SearchViewModel()
        viewModel.search(publication(listOf(target)), " kata ")
        assertEquals("kata", viewModel.state.value?.query)
        runBlocking {
            withTimeout(TIMEOUT_MS) {
                while (viewModel.state.value?.status != SearchStatus.DONE) {
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10)
                }
            }
        }

        viewModel.onJump(target)
        assertEquals(target, viewModel.shown.value)
        viewModel.onJump(target.copy(text = Locator.Text()))
        assertNull(viewModel.shown.value)

        viewModel.onJump(target)
        viewModel.search(publication(), "  ")
        assertNull(viewModel.state.value)
        assertNull(viewModel.shown.value)
    }
}
