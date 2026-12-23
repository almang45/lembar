package org.coepoe.app.lembar.source.scan

import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity

/** A book file in a source folder. [path] holds the display names from the source root down, joined by `/`. */
data class ScannedFile(
    val uri: String,
    val path: String,
    val format: BookFormat,
    val size: Long?,
    val lastModified: Long?,
) {
    val name: String get() = path.substringAfterLast('/')

    /** Name of the folder holding the file, null in the source root. */
    val folder: String? get() = path.substringBeforeLast('/', "").substringAfterLast('/').ifEmpty { null }
}

/** [changed] holds new files too. */
internal class ScanDiff(
    val changed: List<ScannedFile>,
    val missing: List<BookLocationEntity>,
)

/** The uri stands for the document id: it is built from it. */
internal fun diff(
    known: List<BookLocationEntity>,
    found: List<ScannedFile>,
): ScanDiff {
    val knownByUri = known.associateBy { it.uri }
    val foundUris = found.mapTo(mutableSetOf()) { it.uri }
    return ScanDiff(
        changed = found.filterNot { file -> knownByUri[file.uri]?.let { isUnchanged(it, file) } ?: false },
        missing = known.filter { it.uri !in foundUris },
    )
}

private fun isUnchanged(
    known: BookLocationEntity,
    file: ScannedFile,
): Boolean =
    // A provider that reports neither value gives no way to tell, so its files are read every time.
    (file.size != null || file.lastModified != null) &&
        known.size == file.size &&
        known.lastModified == file.lastModified
