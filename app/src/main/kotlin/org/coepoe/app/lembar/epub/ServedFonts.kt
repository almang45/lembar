package org.coepoe.app.lembar.epub

import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.file.FileResource
import org.readium.r2.shared.util.resource.Resource
import java.io.File

/** On the host of the book: Readium serves its other one only from the assets of the app. */
private const val FONTS_URL = "https://readium_package/lembar-fonts/"

/** Where the pages of a book find [file] of the font directory. */
internal fun servedFontUrl(file: String): Url = checkNotNull(Url(FONTS_URL + file))

/** Also the fonts that come into [directory] while the book is open. */
internal fun Publication.Builder.serveFonts(directory: File) {
    container = FontContainer(container, directory)
}

private class FontContainer(
    private val container: Container<Resource>,
    private val directory: File,
) : Container<Resource> by container {
    override fun get(url: Url): Resource? {
        val name = url.toString().substringAfter(FONTS_URL, "").ifEmpty { return container[url] }
        // Looked up, not resolved: a book chooses the URLs it asks for.
        return directory.listFiles()?.find { it.name == name }?.let(::FileResource)
    }
}
