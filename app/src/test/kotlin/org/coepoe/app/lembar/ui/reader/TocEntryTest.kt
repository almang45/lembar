package org.coepoe.app.lembar.ui.reader

import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.epub.TocEntry
import org.coepoe.app.lembar.epub.tocCount
import org.coepoe.app.lembar.epub.tocEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Href
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.LocalizedString
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.PerResourcePositionsService
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class TocEntryTest {
    private fun link(
        href: String,
        title: String? = null,
        vararg children: Link,
    ) = Link(checkNotNull(Href(href)), MediaType.XHTML, title, children = children.toList())

    private fun publication(vararg toc: Link) =
        Publication(
            Manifest(
                metadata = Metadata(localizedTitle = LocalizedString("Judul")),
                readingOrder = listOf("a.xhtml", "b.xhtml", "c.xhtml", "d.xhtml").map { link(it) },
                tableOfContents = toc.toList(),
            ),
            servicesBuilder =
                Publication.ServicesBuilder(positions = PerResourcePositionsService.createFactory(MediaType.XHTML)),
        )

    private fun contents(vararg toc: Link): List<TocEntry> = runBlocking { publication(*toc).tocEntries() }

    @Test
    fun `nested entries become one list with the place each leads to`() {
        val contents =
            contents(
                link("#", "Part", link("b.xhtml", " One ", link("b.xhtml#s2", "Section")), link("./c.xhtml", "Two")),
                link("d.xhtml", null, link("d.xhtml#x", "Under an entry without a title")),
                link("gone.xhtml", "Gone"),
            )

        assertEquals(
            listOf(
                Triple("Part", 0, null),
                Triple("One", 1, 1),
                Triple("Section", 2, 1),
                Triple("Two", 1, 2),
                Triple("Under an entry without a title", 0, 3),
                Triple("Gone", 0, null),
            ),
            contents.map { Triple(it.title, it.depth, it.chapter) },
        )
        assertNull(contents[0].locator)
        assertNull(contents[5].locator)
        val section = checkNotNull(contents[2].locator)
        assertEquals(Url("b.xhtml"), section.href)
        assertEquals(listOf("s2"), section.locations.fragments)
        assertEquals(0.25, section.locations.totalProgression)
    }

    @Test
    fun `current entry is the last one the reader has passed`() {
        val contents =
            contents(
                link("a.xhtml", "Part", link("a.xhtml", "One", link("a.xhtml#s1", "S1"), link("a.xhtml#s2", "S2"))),
                link("c.xhtml#x", "X"),
                link("c.xhtml#y", "Y"),
            )

        assertEquals(listOf("s1", "s2"), contents.anchorsIn(0))
        assertEquals(1, contents.currentIndex(0, emptySet()))
        assertEquals(2, contents.currentIndex(0, setOf("s1")))
        assertEquals("goes on in a file without an entry", 3, contents.currentIndex(1, emptySet()))
        assertEquals("before the first anchor", 4, contents.currentIndex(2, emptySet()))
        assertEquals(5, contents.currentIndex(2, setOf("x", "y")))
        assertEquals(5, contents.currentIndex(3, emptySet()))
        assertNull(contents(link("c.xhtml", "C")).currentIndex(1, emptySet()))
        assertNull(contents().currentIndex(0, emptySet()))
    }

    /** What the bar shows after the percent in each file of the reading order. */
    private fun titles(vararg toc: Link): List<String?> {
        val contents = contents(*toc)
        return (0..3).map { file -> contents.currentIndex(file, emptySet())?.let { contents[it].title } }
    }

    @Test
    fun `title is that of the deepest entry being read, and none before the first`() {
        assertEquals(
            listOf(null, null, "Chapter 1", "Chapter 2"),
            titles(link("c.xhtml", "Chapter 1"), link("d.xhtml", "Chapter 2")),
        )
        assertEquals(
            listOf("Chapter 1", "Chapter 1", "Chapter 2", "Chapter 3"),
            titles(
                link("a.xhtml", "Volume 1", link("a.xhtml", "Chapter 1")),
                link("#", "Volume 2", link("c.xhtml", "Chapter 2"), link("d.xhtml", "Chapter 3")),
            ),
        )
        assertEquals(List(4) { null }, titles())
        assertEquals(List(4) { null }, titles(link("gone.xhtml", "Gone")))
    }

    @Test
    fun `answer of the page is read, and none is no anchor`() {
        assertEquals(setOf("s1", "it's"), parseAnchors("""["s1","it's"]"""))
        listOf(null, "", "null", "{}").forEach { assertEquals(emptySet<String>(), parseAnchors(it)) }
    }

    @Test
    fun `progress shows what is known`() {
        val resources = RuntimeEnvironment.getApplication().resources
        val entry = TocPosition(14, 260, "Chapter 12: Rain")
        assertEquals("4% · 14/260", resources.progressText(0.042, entry))
        assertEquals("14/260", resources.progressText(null, entry))
        assertEquals("0%", resources.progressText(0.0))
        assertEquals("", resources.progressText(null))
        assertEquals("4 percent, entry 14 of 260, Chapter 12: Rain", resources.progressDescription(0.042, entry))
        assertEquals("0 percent", resources.progressDescription(0.0, null))
    }

    @Test
    @Config(qualifiers = "in")
    fun `progress is read out in Indonesian`() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals("4 persen, entri 1 dari 2, Bab", resources.progressDescription(0.04, TocPosition(1, 2, "Bab")))
    }

    @Test
    fun `only entries that lead into the book are counted`() {
        val toc =
            arrayOf(link("#", "Part", link("a.xhtml", "One")), link("gone.xhtml", "Gone"), link("b.xhtml", "Two"))
        assertEquals("by a scan", 2, publication(*toc).tocCount())
        val contents = contents(*toc)
        assertEquals(
            listOf(null, TocPosition(1, 2, "One"), null, TocPosition(2, 2, "Two")),
            contents.indices.map(contents::positionOf),
        )
    }
}
