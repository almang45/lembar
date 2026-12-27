package org.coepoe.app.lembar.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.map
import java.nio.charset.Charset

private const val XHTML_NAMESPACE = "http://www.w3.org/1999/xhtml"

private const val XLINK_NAMESPACE = "http://www.w3.org/1999/xlink"

/** HTML knows them from the name of the element. */
private val FOREIGN_NAMESPACES =
    mapOf(
        "svg" to "http://www.w3.org/2000/svg",
        "math" to "http://www.w3.org/1998/Math/MathML",
        "foreignObject > *" to XHTML_NAMESPACE,
    )

/** Wins over every encoding that the page or the book declares. */
private const val BYTE_ORDER_MARK = "\uFEFF"

private val READIUM_SCRIPTS = listOf("readium-reflowable.js", "readium-fixed.js")

/**
 * Readium serves its scripts from https://readium_assets, but Chromium ignores a host with an underscore here. So any
 * host, with the paths of Readium and of the app's fonts; a book cannot have files named like the scripts.
 */
private val POLICY =
    listOf(
        "default-src 'none'",
        "script-src " + READIUM_SCRIPTS.joinToString(" ") { "https://*/readium/scripts/$it" },
        "connect-src 'none'",
        "style-src 'self' 'unsafe-inline' https://*/readium/",
        "font-src 'self' data: https://*/readium/ https://*/fonts/",
        "img-src 'self' data: blob:",
        "media-src 'self' data: blob:",
        "base-uri 'self'",
        "form-action 'none'",
    ).joinToString("; ")

/** Browsers look for a meta element in as many. */
private const val DECLARATION_BYTES = 1024

private val MARKED_CHARSETS = listOf(Charsets.UTF_8, Charsets.UTF_16BE, Charsets.UTF_16LE)
private val XML_ENCODING = Regex("""^\s*<\?xml[^>]*\sencoding\s*=\s*["']([^"']+)""")
private val META_CHARSET = Regex("""<meta[^>]*charset\s*=\s*["']?([^"'\s/>;]+)""", RegexOption.IGNORE_CASE)

private val STYLE_LINKS = setOf("stylesheet", "alternate")

/**
 * Books stay offline: a page could tell its server who reads it. The web view blocks downloads, but not the connections
 * that a script or a link like "preconnect" opens.
 */
internal fun Publication.Builder.keepOffline() {
    // Also a page of another type, like SVG, can hold scripts.
    val pages = manifest.readingOrder.filter { it.mediaType?.isBitmap != true }
    container = OfflineContainer(container, pages.associate { it.url().file() to it.isXml() })
    // Everything is served as the XHTML that offlinePage writes. Readium also takes the type of an alternate.
    manifest =
        manifest.copy(
            readingOrder =
                manifest.readingOrder.map {
                    val type = if (it in pages) MediaType.XHTML else it.mediaType
                    it.copy(mediaType = type, alternates = emptyList(), children = emptyList())
                },
        )
}

private fun Link.isXml() = mediaType?.matches(MediaType.HTML) != true

/** The same for every link into one file of the book. */
internal fun Url.file() = removeFragment().removeQuery().normalize()

private class OfflineContainer(
    private val container: Container<Resource>,
    private val pages: Map<Url, Boolean>,
) : Container<Resource> by container {
    override fun get(url: Url): Resource? {
        val resource = container[url].takeUnless { url.path?.substringAfterLast('/') in READIUM_SCRIPTS }
        val isXml = pages[url.file()] ?: return resource
        return resource?.map { Try.success(offlinePage(it, isXml)) }
    }
}

/**
 * Written anew as XHTML, so that the web view reads the page exactly as it was understood here: how HTML is
 * read depends on whether scripts run, among others.
 */
internal fun offlinePage(
    page: ByteArray,
    isXml: Boolean,
): ByteArray {
    val document = Jsoup.parse(decode(page), "", if (isXml) Parser.xmlParser() else Parser.htmlParser())
    document
        .outputSettings()
        .prettyPrint(false)
        .charset(Charsets.UTF_8)
        .syntax(Document.OutputSettings.Syntax.xml)
        .escapeMode(Entities.EscapeMode.xhtml)
    document.allElements.filter { it.isDropped() }.forEach {
        // Of a link that is not closed, the text after it is a child. That of noscript is for a page without scripts.
        if (it.localName() == "script") it.remove() else it.unwrap()
    }
    document.allElements.forEach { it.removeAttr("srcdoc") }
    // Then written with an end tag: Readium's search reads the page as HTML, where all that follows would be in them.
    document.select("title, style, textarea, iframe").filter { it.childNodeSize() == 0 }.forEach { it.appendText("") }
    if (!isXml) document.toXml()

    val html = document.children().firstOrNull { it.tagName() == "html" } ?: document.wrapped()
    html.attr("xmlns", XHTML_NAMESPACE)
    // Readium adds its own, and XML with the same attribute twice is not shown.
    html.removeAttr("style")
    val head = html.children().firstOrNull { it.tagName() == "head" } ?: Element("head")
    head.removeAttr("xmlns")
    head.prependChild(meta("Content-Security-Policy", POLICY))
    head.prependChild(meta("x-dns-prefetch-control", "off"))
    html.prependChild(head)
    // Without the rest of the document: a doctype can define text that becomes elements, and a stylesheet can too.
    return (BYTE_ORDER_MARK + "<!DOCTYPE html>" + html.outerHtml()).toByteArray()
}

/** Like a browser, but a meta element, which is often left over from a conversion, does not win over valid UTF-8. */
private fun decode(page: ByteArray): String {
    val start = String(page, 0, minOf(page.size, DECLARATION_BYTES), Charsets.ISO_8859_1)
    val marked =
        MARKED_CHARSETS.firstOrNull { start.startsWith(String(BYTE_ORDER_MARK.toByteArray(it), Charsets.ISO_8859_1)) }
    val declared = marked ?: charset(XML_ENCODING, start)
    val text =
        if (declared != null) {
            page.toString(declared)
        } else {
            try {
                page.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                page.toString(charset(META_CHARSET, start) ?: Charsets.UTF_8)
            }
        }
    return text.removePrefix(BYTE_ORDER_MARK)
}

private fun charset(
    declaration: Regex,
    start: String,
): Charset? {
    val name = declaration.find(start)?.groupValues?.get(1)
    // A declaration that can be read as ASCII is not in UTF-16.
    return name?.takeUnless { it.startsWith("UTF-16", ignoreCase = true) }?.let {
        try {
            Charset.forName(it)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/** What HTML allows and XML does not, or reads in another way. */
private fun Document.toXml() {
    nodeStream(Comment::class.java).toList().forEach { it.remove() }
    // Jsoup writes the text of a style as CDATA, which must not end early.
    nodeStream(DataNode::class.java).forEach {
        it.setWholeData(it.wholeData.replace("<![CDATA[", " ").replace("]]>", "]] "))
    }
    FOREIGN_NAMESPACES.forEach { (tag, namespace) -> select(tag).attr("xmlns", namespace) }
    val names = allElements.flatMap { element -> element.attributes().map { it.key } + element.tagName() }
    val prefixes = names.filter { ':' in it }.map { it.substringBefore(':') }.toSet() - setOf("", "xml", "xmlns")
    val html = select("html")
    prefixes.filterNot { html.hasAttr("xmlns:$it") }.forEach {
        html.attr("xmlns:$it", if (it.equals("xlink", ignoreCase = true)) XLINK_NAMESPACE else "urn:$it")
    }
}

/** XML can name an element with a prefix. */
private fun Element.localName() = tagName().substringAfter(':').lowercase()

private fun Element.isDropped() =
    when (localName()) {
        "script", "noscript" -> true
        "link" -> !STYLE_LINKS.containsAll(attr("rel").trim().lowercase().split(Regex("\\s+")))
        "meta" -> hasAttr("http-equiv")
        else -> false
    }

private fun meta(
    name: String,
    content: String,
) = Element("meta").attr("http-equiv", name).attr("content", content)

private fun Document.wrapped(): Element {
    val body = Element("body")
    children().forEach { body.appendChild(it) }
    return Element("html").appendChild(body).also { appendChild(it) }
}
