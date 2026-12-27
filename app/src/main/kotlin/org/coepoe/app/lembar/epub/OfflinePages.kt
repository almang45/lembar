package org.coepoe.app.lembar.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.map

private const val XHTML_NAMESPACE = "http://www.w3.org/1999/xhtml"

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

private val STYLE_LINKS = setOf("stylesheet", "alternate")

/**
 * Books stay offline: a page could tell its server who reads it. The web view blocks downloads, but not the connections
 * that a script or a link like "preconnect" opens.
 */
internal fun Publication.Builder.keepOffline() {
    // Also a page of another type, like SVG, can hold scripts. As XHTML it gets the policy.
    val pages =
        manifest.readingOrder.map {
            val type = it.mediaType
            when {
                type?.isBitmap == true -> it
                type?.matches(MediaType.HTML) == true -> it.copy(mediaType = MediaType.HTML)
                else -> it.copy(mediaType = MediaType.XHTML)
            }
        }
    manifest = manifest.copy(readingOrder = pages)
    container =
        OfflineContainer(
            container,
            pages.filter { it.mediaType?.isBitmap != true }.associate { it.url().file() to it.mediaType },
        )
}

private fun Url.file() = removeFragment().removeQuery().normalize()

private class OfflineContainer(
    private val container: Container<Resource>,
    private val pages: Map<Url, MediaType?>,
) : Container<Resource> by container {
    override fun get(url: Url): Resource? {
        if (url.path?.substringAfterLast('/') in READIUM_SCRIPTS) return null
        val resource = container[url]
        val type = pages[url.file()] ?: return resource
        return resource?.map { Try.success(offlinePage(it, isXml = type != MediaType.HTML)) }
    }
}

/** Written anew, so that the web view reads the page exactly as it was understood here. */
internal fun offlinePage(
    page: ByteArray,
    isXml: Boolean,
): ByteArray {
    val parser = if (isXml) Parser.xmlParser() else Parser.htmlParser()
    val document = Jsoup.parse(page.inputStream(), null, "", parser)
    document.outputSettings().prettyPrint(false).charset(Charsets.UTF_8)
    if (isXml) {
        document
            .outputSettings()
            .syntax(Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml)
    }
    document.allElements.filter { it.reachesOut() }.forEach {
        // Of a link that is not closed, the text after it is a child.
        if (it.localName() == "script") it.remove() else it.unwrap()
    }
    document.allElements.forEach { it.removeAttr("srcdoc") }

    val html = document.children().firstOrNull { it.tagName() == "html" } ?: document.wrapped()
    if (isXml) html.attr("xmlns", XHTML_NAMESPACE)
    val head = html.children().firstOrNull { it.tagName() == "head" } ?: Element("head")
    head.removeAttr("xmlns")
    head.prependChild(meta("Content-Security-Policy", POLICY))
    head.prependChild(meta("x-dns-prefetch-control", "off"))
    html.prependChild(head)
    // Without the rest of an XML document: its doctype can define text that becomes elements, and a stylesheet can too.
    val doctype = document.documentType()?.takeUnless { isXml }?.outerHtml() ?: "<!DOCTYPE html>"
    return (BYTE_ORDER_MARK + doctype + html.outerHtml()).toByteArray()
}

/** XML can name an element with a prefix. */
private fun Element.localName() = tagName().substringAfter(':').lowercase()

private fun Element.reachesOut() =
    when (localName()) {
        "script" -> true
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
