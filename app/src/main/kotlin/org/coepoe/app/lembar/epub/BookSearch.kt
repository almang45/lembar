package org.coepoe.app.lembar.epub

import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.StringSearchService
import org.readium.r2.shared.publication.services.search.searchServiceFactory
import java.util.Locale

/** Each comes with the text around it: all those of one letter in a novel would not fit in the memory. */
internal const val MAX_SEARCH_HITS = 500

/** Readium's own search looks a whole chapter up at once, and a novel may be one chapter. */
@OptIn(ExperimentalReadiumApi::class)
internal fun Publication.Builder.limitSearch() {
    servicesBuilder.searchServiceFactory =
        StringSearchService.createDefaultFactory(searchAlgorithm = FirstHits(StringSearchService.IcuAlgorithm()))
}

@OptIn(ExperimentalReadiumApi::class)
private class FirstHits(
    private val algorithm: StringSearchService.Algorithm,
) : StringSearchService.Algorithm by algorithm {
    override suspend fun findRanges(
        query: String,
        options: SearchService.Options,
        text: String,
        locale: Locale,
    ) = algorithm.findRanges(query, options, text, locale).take(MAX_SEARCH_HITS)
}
