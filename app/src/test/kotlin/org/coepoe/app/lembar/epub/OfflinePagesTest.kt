package org.coepoe.app.lembar.epub

import android.app.Application
import androidx.core.net.toUri
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.LocalizedString
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.SingleResourceContainer
import org.readium.r2.shared.util.resource.StringResource
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import java.nio.charset.Charset
import javax.xml.parsers.DocumentBuilderFactory

private const val HTML = """<html xmlns="http://www.w3.org/1999/xhtml">"""

@RunWith(RobolectricTestRunner::class)
class OfflinePagesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun page(
        source: String,
        isXml: Boolean = true,
    ) = offlinePage(source.toByteArray(), isXml).decodeToString()

    private fun assertPolicyFirst(page: String) {
        val head = page.substringAfter("<head>")
        assertTrue(page, page.startsWith("\uFEFF<!DOCTYPE html><html"))
        assertTrue(page, head.startsWith("""<meta http-equiv="x-dns-prefetch-control" content="off""""))
        assertTrue(page, head.substringAfter('>').startsWith("<meta http-equiv=\"Content-Security-Policy\""))
        assertEquals(page, 1, page.split("<head>").size - 1)
    }

    @Test
    fun `links that connect, scripts and other policies are gone`() {
        val source =
            """$HTML<head><title>T</title><link rel="preconnect" href="https://x"/><link rel="DNS-Prefetch" href="//x"/>
            <link rel="stylesheet prefetch" href="https://x"/><link rel="prerender" href="https://x"/>
            <link rel="stylesheet" href="book.css"/><meta http-equiv="x-dns-prefetch-control" content="on"/>
            <meta http-equiv="refresh" content="0;url=https://x"/><script src="book.js"></script></head>
            <body><h:link xmlns:h="http://www.w3.org/1999/xhtml" rel="preconnect" href="https://x"/>
            <svg xmlns="http://www.w3.org/2000/svg"><script>1</script></svg><p>x</p></body></html>"""
        listOf(page(source), page(source, isXml = false)).forEach { page ->
            assertPolicyFirst(page)
            assertEquals(listOf("book.css"), Jsoup.parse(page).select("link").map { it.attr("href") })
            assertFalse(page, page.contains("<script") || page.contains("https://x") || page.contains("\"on\""))
            assertTrue(page, page.contains("<p>x</p>"))
        }
    }

    @Test
    fun `the policy lets only the scripts of Readium run`() {
        val policy = Jsoup.parse(page("$HTML<body/></html>")).select("meta[http-equiv=Content-Security-Policy]")
        val directives = policy.attr("content").split("; ")
        assertTrue(directives.containsAll(listOf("default-src 'none'", "connect-src 'none'")))
        assertEquals(
            "script-src https://*/readium/scripts/readium-reflowable.js https://*/readium/scripts/readium-fixed.js",
            directives.single { it.startsWith("script-src") },
        )
        val assets = RuntimeEnvironment.getApplication().assets
        val scripts = checkNotNull(assets.list("readium/scripts")).toSet()
        assertEquals(setOf("readium-reflowable.js", "readium-fixed.js"), scripts)
    }

    @Test
    fun `a page cannot hide its head from the policy`() {
        listOf(
            "<!-- <html><head></head> -->$HTML<head></head><body/></html>",
            "$HTML<body><p>x</p></body></html>",
            "$HTML<script/><head xmlns=\"urn:x\"></head><body/></html>",
            "<?xml-stylesheet href='x.xsl' type='text/xsl'?>$HTML<head/><body/></html>",
            "<!DOCTYPE html [<!ENTITY a '<b/>'>]>$HTML<head/><body>&a;</body></html>",
            "<svg xmlns='http://www.w3.org/2000/svg'><script>1</script><text>x</text></svg>",
            "",
        ).forEach {
            val page = page(it)
            assertPolicyFirst(page)
            assertFalse(page, page.contains("<?") || page.contains("ENTITY") || page.contains("<script"))
        }
    }

    /** As the web view reads it: also proves that the page is well-formed. */
    private fun read(page: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(InputSource(StringReader(page.removePrefix("\uFEFF"))))
    }

    private fun Document.count(
        name: String,
        namespace: String = "http://www.w3.org/1999/xhtml",
    ) = getElementsByTagNameNS(namespace, name).length

    @Test
    fun `HTML has no second reading that connects`() {
        val link = "<link rel=preconnect href=https://x>"
        listOf(
            "<body><noscript><!-- </noscript>$link --></noscript><p>x",
            "<body><noscript><p>x</noscript>",
            "<style>a]]></style>$link</style><p>x",
            "<style>/*<![CDATA[*/ a /*]]>*/ ]]]]>>$link</style><p>x",
            "<body><xmp>]]>$link</xmp><iframe>]]>$link</iframe><p>x",
            "<body><![CDATA[ $link ]]><p>x",
        ).forEach {
            val page = page(it, isXml = false)
            assertPolicyFirst(page)
            val document = read(page)
            assertEquals(it, 0, document.count("link") + document.count("noscript"))
            assertEquals(it, 1, document.count("p"))
        }
    }

    @Test
    fun `HTML that is not XML can still be read`() {
        val source =
            """<HTML><BODY><P ID=a epub:type=z>x${'\b'}<br>y&nbsp;<o:p>z</o:p><!-- a -- b -->
            <svg viewBox="0 0 1 1"><image xlink:href="i.png"/>
            <foreignObject><div>d</div></foreignObject></svg></BODY>"""
        val document = read(page(source, isXml = false))
        assertEquals(1, document.count("svg", "http://www.w3.org/2000/svg"))
        assertEquals(1, document.count("div"))
        val image = document.getElementsByTagNameNS("http://www.w3.org/2000/svg", "image").item(0)
        assertEquals("i.png", image.attributes.getNamedItemNS("http://www.w3.org/1999/xlink", "href").nodeValue)
    }

    @Test
    fun `the root leaves its style to Readium`() {
        val source = """<html style="color: red"><body style="margin: 0"><p>x</p></body></html>"""
        listOf(true, false).forEach { isXml ->
            val document = read(page(source, isXml))
            assertFalse(document.documentElement.hasAttribute("style"))
            assertEquals(1, document.count("p"))
        }
    }

    @Test
    fun `text is read in its encoding`() {
        fun text(
            source: String,
            charset: Charset,
        ) = Jsoup.parse(offlinePage(source.toByteArray(charset), isXml = true).decodeToString()).select("p").text()
        val meta = """$HTML<head><meta charset="windows-1252"/></head><body><p>Café</p></body></html>"""
        val declared = "<?xml version='1.0' encoding='ISO-8859-1'?>$HTML<body><p>Café</p></body></html>"
        assertEquals("Café", text(meta, Charsets.UTF_8))
        assertEquals("Café", text(meta, charset("windows-1252")))
        assertEquals("Café", text(declared, Charsets.ISO_8859_1))
        assertEquals("Café", text("\uFEFF$declared", Charsets.UTF_8))
        assertEquals("Café", text("\uFEFF$declared", Charsets.UTF_16LE))
    }

    @Test
    fun `a page has one type, however often it is listed`() =
        runBlocking {
            val source = "$HTML<body><![CDATA[<link rel='preconnect' href='https://x'/>]]><p>x</p></body></html>"
            val url = checkNotNull(Url("a.xhtml"))
            val other = Link(url, mediaType = MediaType.XML)
            val order =
                listOf(
                    Link(checkNotNull(Url("i.png")), mediaType = MediaType.PNG, alternates = listOf(other)),
                    Link(url, mediaType = MediaType.HTML, alternates = listOf(other), children = listOf(other)),
                    Link(url, mediaType = MediaType.XHTML),
                )
            val manifest = Manifest(metadata = Metadata(localizedTitle = LocalizedString("T")), readingOrder = order)
            val container = SingleResourceContainer(url, StringResource(source))
            val book = Publication.Builder(manifest, container).apply { keepOffline() }.build()

            assertEquals(MediaType.XHTML, book.linkWithHref(url)?.mediaType)
            assertTrue(book.readingOrder.all { it.alternates.isEmpty() && it.children.isEmpty() })
            val page = checkNotNull(book.get(url)).read().getOrElse { error(it.message) }.decodeToString()
            assertEquals(0, read(page).count("link"))
            assertEquals(1, read(page).count("p"))
        }

    @Test
    fun `text survives and stays well-formed`() {
        val text = "<p id=\"a\">Café &amp; &lt;b&gt;&nbsp;<br/>— <i>“x”</i></p>"
        val page = page("$HTML<head><title>T</title></head><body>$text</body></html>")
        assertEquals("Café & <b>\u00a0— “x”", read(page).getElementsByTagName("p").item(0).textContent)
        assertEquals("T", Jsoup.parse(page, Parser.xmlParser()).select("title").text())
    }

    @Test
    fun `an opened book serves its pages that way`() =
        runBlocking {
            val body = "<script>1</script><p>Text</p>"
            val cover = byteArrayOf(1, 2, 3)
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 1, cover = cover, body = body))
            Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
            val opener = EpubOpener(RuntimeEnvironment.getApplication() as Application)
            val book = checkNotNull(opener.open("content://org.example.files/book.epub".toUri()))

            suspend fun read(href: String) = book.get(checkNotNull(Url(href)))?.read()?.getOrElse { error(it.message) }
            listOf("chapter_00001.xhtml", "%63hapter_00001.xhtml").forEach {
                val page = checkNotNull(read(it)).decodeToString()
                assertPolicyFirst(page)
                assertTrue(page.contains("<p>Text</p>") && !page.contains("<script"))
            }
            assertArrayEquals(cover, read("cover.png"))
            assertNull(read("readium/scripts/readium-reflowable.js"))
            book.close()
        }
}
