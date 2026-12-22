package org.coepoe.app.lembar.source.comic

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val MAX_COMIC_INFO_BYTES = 1 shl 20
private const val FIELD_DEPTH = 2
private val ARCHIVE_EXTENSION = Regex("""\.(cbz|cbr|cb7)$""", RegexOption.IGNORE_CASE)

/** What the library shows for one comic file or image folder. */
data class ComicMetadata(
    val title: String,
    val series: String?,
    val seriesIndex: Double?,
    val authors: List<String>,
    val description: String?,
)

/**
 * Builds metadata from [comicInfo] (the content of `ComicInfo.xml`, null when the comic has none), falling back to
 * [fileName] as the chapter title and [folderName] as the series. Pass a null [folderName] for a comic that sits
 * directly in the source root. Malformed XML keeps the fields read before the error. The caller closes the stream.
 *
 * @throws IOException when [comicInfo] cannot be read
 */
@Throws(IOException::class)
fun readComicMetadata(
    fileName: String,
    folderName: String?,
    comicInfo: InputStream?,
): ComicMetadata {
    val fields = comicInfo?.let { parseFields(it.readCapped(), fileName) }.orEmpty()

    fun text(name: String) = fields[name]?.trim()?.ifEmpty { null }

    // BigDecimal rejects what toDouble() lets through: "NaN", "Infinity", "1d".
    fun number(name: String) = text(name)?.toBigDecimalOrNull()?.toDouble()?.takeIf { it.isFinite() && it >= 0 }

    return ComicMetadata(
        title = text("Title") ?: fileName.replace(ARCHIVE_EXTENSION, ""),
        series = text("Series") ?: folderName,
        // Whole-volume archives carry only Volume; ComicInfo uses -1 for "unknown".
        seriesIndex = number("Number") ?: number("Volume"),
        authors =
            text("Writer")
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                .orEmpty(),
        description = text("Summary"),
    )
}

/** Text of every direct child of the root element, by element name. */
private fun parseFields(
    xml: ByteArray,
    fileName: String,
): Map<String, String> {
    val fields = mutableMapOf<String, String>()
    try {
        // Factory defaults leave DOCTYPE processing off, so no entity is declared, expanded or fetched (no XXE).
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(xml), null)
        var field = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.depth != FIELD_DEPTH) continue
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    field = parser.name
                    fields[field] = ""
                }

                XmlPullParser.TEXT -> {
                    fields[field] = fields[field].orEmpty() + parser.text
                }
            }
        }
    } catch (e: XmlPullParserException) {
        Timber.w(e, "Malformed ComicInfo.xml in %s", fileName)
    } catch (e: IOException) {
        // The bytes are already in memory, so this is a truncated document, not an I/O failure.
        Timber.w(e, "Truncated ComicInfo.xml in %s", fileName)
    }
    return fields
}

/** Reads at most about [MAX_COMIC_INFO_BYTES]: a zip bomb ends up as a truncated document instead of an OOM. */
private fun InputStream.readCapped(): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < MAX_COMIC_INFO_BYTES) {
        val count = read(buffer)
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
