package org.coepoe.app.lembar.book

/**
 * Stable identity of a local book (PLAN.md §5.2). An EPUB identifier survives regenerating or moving the file;
 * anything without one (comics, bare EPUBs) is identified by where it lives.
 */
fun localBookIdentity(
    epubIdentifier: String?,
    sourceId: String,
    relativePath: String,
): String {
    val identifier = epubIdentifier?.trim()
    return if (identifier.isNullOrEmpty()) "$sourceId:$relativePath" else "epub:$identifier"
}
