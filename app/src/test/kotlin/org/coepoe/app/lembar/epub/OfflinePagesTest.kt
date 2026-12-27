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
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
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
            <script src="book.js"></script></head>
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

    @Test
    fun `text survives and stays well-formed`() {
        val text = "<p id=\"a\">Caf\u00e9 &amp; &lt;b&gt;&nbsp;<br/>— <i>“x”</i></p>"
        val source = "<?xml version='1.0' encoding='ISO-8859-1'?>$HTML<head><title>T</title></head><body>"
        val latin = "$source<p>Caf\u00e9</p></body></html>".toByteArray(Charsets.ISO_8859_1)
        assertTrue(offlinePage(latin, isXml = true).decodeToString().contains("<p>Caf\u00e9</p>"))

        val page = page("$HTML<head><title>T</title></head><body>$text</body></html>")
        val xml =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(InputSource(StringReader(page.removePrefix("\uFEFF"))))
        assertEquals("Caf\u00e9 & <b>\u00a0— “x”", xml.getElementsByTagName("p").item(0).textContent)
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
