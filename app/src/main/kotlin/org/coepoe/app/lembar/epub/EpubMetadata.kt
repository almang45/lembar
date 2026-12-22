package org.coepoe.app.lembar.epub

/** What a scan needs from an EPUB; blank values in the file are reported as absent. */
data class EpubMetadata(
    val identifier: String?,
    val title: String?,
    val authors: List<String>,
    val description: String?,
    val series: EpubSeries?,
)

data class EpubSeries(
    val name: String,
    val index: Double?,
)

/** lncrawl names the collection after the novel itself, with a random index: that is not a series (PLAN.md K6). */
internal fun seriesOf(
    title: String?,
    collections: List<EpubSeries>,
): EpubSeries? = collections.firstOrNull { it.name.isNotBlank() && !it.name.trim().equals(title?.trim(), true) }
