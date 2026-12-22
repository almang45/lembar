package org.coepoe.app.lembar.source.comic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset

@RunWith(RobolectricTestRunner::class)
class ComicMetadataTest {
    private val fallback = ComicMetadata("Chapter 9.5", "Folder Series", null, emptyList(), null)

    private fun read(
        xml: String,
        charset: Charset = Charsets.UTF_8,
    ) = readComicMetadata("Chapter 9.5.cbz", "Folder Series", xml.byteInputStream(charset))

    @Test
    fun readsAllFields() {
        val metadata =
            read(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <ComicInfo xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                  <Title>Rain &amp; Tea</Title>
                  <Series> Synthetic Series </Series>
                  <Number>12.5</Number>
                  <Volume>3</Volume>
                  <Summary><![CDATA[First <line>]]>
                second line</Summary>
                  <Writer>Author One, Author Two,</Writer>
                  <PageCount>2</PageCount>
                  <Pages><Page Image="0" Type="FrontCover"/><Page Image="1"><Title>Nested</Title></Page></Pages>
                </ComicInfo>
                """.trimIndent(),
            )

        assertEquals(
            ComicMetadata(
                title = "Rain & Tea",
                series = "Synthetic Series",
                seriesIndex = 12.5,
                authors = listOf("Author One", "Author Two"),
                description = "First <line>\nsecond line",
            ),
            metadata,
        )
    }

    @Test
    fun missingComicInfoFallsBackToFileAndFolderNames() {
        assertEquals(fallback, readComicMetadata("Chapter 9.5.cbz", "Folder Series", null))
        assertNull(readComicMetadata("Chapter 1.cbz", null, null).series)
    }

    @Test
    fun onlyComicExtensionsAreStripped() {
        fun title(name: String) = readComicMetadata(name, null, null).title
        assertEquals("Vol 1", title("Vol 1.CBR"))
        assertEquals("Vol 1", title("Vol 1.cb7"))
        // An image folder: ".5" is part of the chapter number.
        assertEquals("Chapter 9.5", title("Chapter 9.5"))
    }

    @Test
    fun emptyOrMissingFieldsFallBack() {
        assertEquals(fallback, read("<ComicInfo><Title>  </Title><Series/><Writer> , </Writer></ComicInfo>"))
        assertEquals(fallback, read("<ComicInfo/>"))
    }

    @Test
    fun volumeIsTheIndexWhenNumberIsUnusable() {
        for (number in listOf("", "one", "NaN", "Infinity", "1d", "-1", "1e999")) {
            assertEquals(number, 4.0, read(numbered(number, "4")).seriesIndex)
        }
        assertNull(read(numbered("", "-1")).seriesIndex)
        assertEquals(0.0, read(numbered("0", "4")).seriesIndex)
    }

    private fun numbered(
        number: String,
        volume: String,
    ) = "<ComicInfo><Number>$number</Number><Volume>$volume</Volume></ComicInfo>"

    @Test
    fun malformedXmlKeepsFieldsReadBeforeTheError() {
        val metadata = read("<ComicInfo><Title>Kept</Title><Number>7</Number><Series></Wrong>")
        assertEquals(fallback.copy(title = "Kept", seriesIndex = 7.0), metadata)
        assertEquals(fallback, read("not xml"))
        assertEquals(fallback, read(""))
    }

    @Test
    fun honoursByteOrderMarkAndDeclaredEncoding() {
        assertEquals("Café", read("\uFEFF<ComicInfo><Title>Café</Title></ComicInfo>").title)
        val latin1 = """<?xml version="1.0" encoding="ISO-8859-1"?><ComicInfo><Title>Café</Title></ComicInfo>"""
        assertEquals("Café", read(latin1, Charsets.ISO_8859_1).title)
    }

    @Test
    fun doctypeEntitiesAreNeverExpanded() {
        val xml =
            """
            <!DOCTYPE ComicInfo [<!ENTITY ext SYSTEM "file:///etc/hosts"><!ENTITY int "expanded">]>
            <ComicInfo><Summary>safe</Summary><Title>&%s;</Title></ComicInfo>
            """.trimIndent()
        for (entity in listOf("ext", "int")) {
            assertEquals(fallback.copy(description = "safe"), read(xml.format(entity)))
        }
    }

    @Test
    fun oversizedComicInfoIsCutOff() {
        var served = 0L
        val endless =
            object : InputStream() {
                private val head = "<ComicInfo><Title>Kept</Title><Summary>".byteInputStream()

                override fun read(): Int {
                    served++
                    return head.read().takeIf { it >= 0 } ?: 'x'.code
                }
            }

        assertEquals("Kept", readComicMetadata("a.cbz", null, endless).title)
        assertEquals(1.0, served.toDouble() / (1 shl 20), 0.01)
    }

    @Test
    fun readFailureReachesTheCaller() {
        val broken =
            object : InputStream() {
                override fun read(): Int = throw IOException("source gone")
            }
        assertThrows(IOException::class.java) { readComicMetadata("a.cbz", null, broken) }
    }
}
