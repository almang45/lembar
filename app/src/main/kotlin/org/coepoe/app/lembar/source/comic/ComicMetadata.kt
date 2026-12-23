package org.coepoe.app.lembar.source.comic

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val MAX_COMIC_INFO_BYTES = 256 * 1024
private const val FIELD_DEPTH = 2

// Real files nest three levels; parsing time grows quadratically with depth.
private const val MAX_DEPTH = 16

// BigDecimal parsing is quadratic in the digit count.
private const val MAX_NUMBER_LENGTH = 32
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
    val fields = comicInfo?.let { parseFields(it.readCapped(MAX_COMIC_INFO_BYTES)) }.orEmpty()

    fun text(name: String) = fields[name]?.trim()?.ifEmpty { null }

    // ComicInfo uses -1 for "unknown".
    val number = text("Number")?.takeIf { it != "-1" }

    return ComicMetadata(
        title = text("Title") ?: fileName.replace(ARCHIVE_EXTENSION, ""),
        series = text("Series") ?: folderName,
        // Whole-volume archives carry only Volume. It may be a year, so it never replaces an unreadable Number.
        seriesIndex = parseIndex(number ?: text("Volume")),
        authors =
            text("Writer")
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                .orEmpty(),
        description = text("Summary"),
    )
}

// BigDecimal rejects what toDouble() lets through: "NaN", "Infinity", "1d".
internal fun parseIndex(value: String?): Double? =
    value
        ?.takeIf { it.length <= MAX_NUMBER_LENGTH }
        ?.toBigDecimalOrNull()
        ?.toDouble()
        ?.takeIf { it.isFinite() && it >= 0 }

/** Text of every direct child of the root element, by element name. */
private fun parseFields(xml: ByteArray): Map<String, String> {
    val fields = mutableMapOf<String, String>()
    try {
        // Factory defaults leave DOCTYPE processing off, so no entity is declared, expanded or fetched (no XXE).
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(xml), null)
        var field = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.depth > MAX_DEPTH) throw XmlPullParserException("nested deeper than $MAX_DEPTH elements")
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
        // Class names only here: file names and book texts stay out of the logs.
        Timber.w("malformed ComicInfo.xml: %s", e.javaClass.simpleName)
    } catch (e: IOException) {
        // The bytes are already in memory, so this is a truncated document, not an I/O failure.
        Timber.w("truncated ComicInfo.xml: %s", e.javaClass.simpleName)
    }
    return fields
}

/** Reads at most about [MAX_COMIC_INFO_BYTES]: a zip bomb ends up as a truncated document instead of an OOM. */
/** Reads little more than [limit] bytes at most. */
internal fun InputStream.readCapped(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val count = read(buffer)
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
