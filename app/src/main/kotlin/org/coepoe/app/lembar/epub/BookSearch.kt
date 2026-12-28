package org.coepoe.app.lembar.epub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.parser.Tag
import org.jsoup.select.NodeVisitor
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.StringSearchService
import org.readium.r2.shared.publication.services.search.searchServiceFactory
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.content.ResourceContentExtractor
import java.util.Locale

/** Each comes with the text around it: all those of one letter in a novel would not fit in the memory. */
internal const val MAX_SEARCH_HITS = 500

/** Where a block or a line ends, which the text of the page does not show. No page has it, as XML cannot. */
private const val BREAK = '\u0000'

/** Where a word may be broken; not seen otherwise. */
private const val SOFT_HYPHEN = '\u00AD'
private const val ZERO_WIDTH_SPACE = '\u200B'

/**
 * Readium opens a hit by looking for its exact text in the page, line breaks included. Its own search tidies the text
 * up before, and the page would then open at another place that is written like that. So the hits here have the text
 * as it is in the page, and only the comparison with the query is tidy.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun Publication.Builder.searchPages() {
    servicesBuilder.searchServiceFactory =
        StringSearchService.createDefaultFactory(
            searchAlgorithm = TidySearch(StringSearchService.IcuAlgorithm()),
            extractorFactory = PageText,
        )
}

/** Readium looks a whole chapter up at once, and a novel may be one chapter; so this one stops at the limit. */
@OptIn(ExperimentalReadiumApi::class)
private class TidySearch(
    private val algorithm: StringSearchService.Algorithm,
) : StringSearchService.Algorithm by algorithm {
    override suspend fun findRanges(
        query: String,
        options: SearchService.Options,
        text: String,
        locale: Locale,
    ): List<IntRange> {
        val origins = IntArray(text.length)
        val hits = algorithm.findRanges(query.tidy(), options, text.tidy(origins), locale)
        return hits.take(MAX_SEARCH_HITS).map { origins[it.first]..origins[it.last] }
    }
}

/** As a reader sees it: any space is one space. [origins] gets the index in this text of each character. */
internal fun String.tidy(origins: IntArray? = null): String {
    val tidy = StringBuilder(length)
    forEachIndexed { index, original ->
        val char = if (original == BREAK || original.isWhitespace()) ' ' else original
        val isUnseen = char == SOFT_HYPHEN || char == ZERO_WIDTH_SPACE || (char == ' ' && tidy.endsWith(' '))
        if (!isUnseen) {
            origins?.set(tidy.length, index)
            tidy.append(char)
        }
    }
    return tidy.toString()
}

/** Exactly what is in the page. */
internal fun Locator.Text.withoutBreaks(): Locator.Text {
    fun String.clean() = replace(BREAK.toString(), "")
    return Locator.Text(before = before?.clean(), highlight = highlight?.clean(), after = after?.clean())
}

@OptIn(ExperimentalReadiumApi::class)
private object PageText :
    ResourceContentExtractor,
    ResourceContentExtractor.Factory {
    override suspend fun createExtractor(
        resource: Resource,
        mediaType: MediaType,
    ) = takeIf { mediaType == MediaType.XHTML }

    override suspend fun extractText(resource: Resource): Try<String, ReadError> =
        withContext(Dispatchers.IO) { resource.read().map { pageText(it.decodeToString()) } }
}

/** What a script gets as the text of the body of an [offlinePage], with each [BREAK]. */
private fun pageText(page: String): String {
    // A browser reads every line end as this one.
    val lines = page.replace("\r\n", "\n").replace('\r', '\n')
    val document = Jsoup.parse(lines, "", Parser.xmlParser())
    val body = document.allElements.firstOrNull { it.localName() == "body" } ?: return ""
    body.select("style").remove()
    val text = StringBuilder()
    body.traverse(
        object : NodeVisitor {
            override fun head(
                node: Node,
                depth: Int,
            ) {
                when {
                    node is TextNode -> text.append(node.wholeText)
                    node.isBreak() -> text.append(BREAK)
                }
            }

            override fun tail(
                node: Node,
                depth: Int,
            ) {
                if (node.isBreak()) text.append(BREAK)
            }
        },
    )
    return text.toString()
}

private fun Node.isBreak() = this is Element && localName().let { it == "br" || Tag.valueOf(it).isBlock }
