package org.coepoe.app.lembar.epub

import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.book.localBookIdentity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val UUID = "00000000-0000-4000-8000-000000000001"
private const val TITLE = "Synthetic Novel"

@RunWith(RobolectricTestRunner::class)
// Legacy graphics "decodes" any bytes, which would hide a broken cover.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EpubMetadataReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var reader: EpubMetadataReader

    @Before
    fun setUp() {
        reader = EpubMetadataReader(RuntimeEnvironment.getApplication())
    }

    @Test
    fun `reads all fields and the cover of an lncrawl shaped epub`() {
        val result = readEpub(extraMetadata = collection(TITLE, position = "850723"))

        assertEquals(
            EpubMetadata(UUID, TITLE, listOf("Author A", "Author B"), "A synthetic description.", series = null),
            result.metadata,
        )
        assertArrayEquals(png(), result.cover)
    }

    @Test
    fun `collection that differs from the title is the series`() {
        val expected = EpubSeries("Synthetic Saga", 2.0)
        assertEquals(expected, readEpub(extraMetadata = collection("Synthetic Saga", "2")).metadata.series)
        assertEquals(expected, readEpub(extraMetadata = collection("Synthetic Saga", "2", "series")).metadata.series)
    }

    @Test
    fun `collection equal to the title except for case and spaces is not a series`() {
        assertNull(readEpub(extraMetadata = collection(" synthetic NOVEL ", "1", "series")).metadata.series)
    }

    @Test
    fun `regenerated epub keeps its identity`() {
        val before = readEpub(chapters = 2)
        val after = readEpub(chapters = 3, extraMetadata = collection(TITLE, position = "99"))

        assertEquals("epub:$UUID", identity(before))
        assertEquals(identity(before), identity(after))
    }

    @Test
    fun `empty identifier is absent and falls back to the path`() {
        val result = readEpub(identifier = " ")

        assertNull(result.metadata.identifier)
        assertEquals("source-a:dir/book.epub", identity(result))
    }

    @Test
    fun `missing optional metadata and cover are not errors`() {
        val result = readEpub(title = "", details = "", cover = null)
        assertEquals(EpubMetadata(UUID, null, emptyList(), null, null), result.metadata)
        assertNull(result.cover)
    }

    @Test
    fun `oversized cover is skipped, the book is not`() {
        val result = readEpub(cover = ByteArray(32 * 1024 * 1024 + 1))
        assertEquals(TITLE, result.metadata.title)
        assertNull(result.cover)
    }

    @Test
    fun `corrupt file fails`() {
        val file = folder.newFile("broken.epub").apply { writeText("not a zip") }
        assertTrue(read(Uri.fromFile(file)) is EpubReadResult.Failed)
    }

    @Test
    fun `lost grant and vanished file are told apart`() {
        assertEquals(EpubReadResult.AccessLost, read(throwingUri("revoked") { throw SecurityException("no grant") }))
        assertTrue(read(throwingUri("gone") { throw FileNotFoundException("gone") }) is EpubReadResult.Failed)
    }

    @Test
    fun `document missing from its tree fails instead of stopping the scan`() {
        // DocumentsProvider reports a deleted or renamed child of a tree this way.
        val uri = throwingUri("moved") { throw IllegalArgumentException("Missing file for moved") }
        assertTrue(read(uri) is EpubReadResult.Failed)
    }

    @Test
    fun `manifest item that falls back to itself fails`() {
        val loop = """fallback="chapter_00001.xhtml""""
        val file = folder.newFile("loop.epub").apply { writeBytes(epub(METADATA, 1, png(), loop)) }
        assertTrue(read(Uri.fromFile(file)) is EpubReadResult.Failed)
    }

    private fun identity(result: EpubReadResult.Success) =
        localBookIdentity(result.metadata.identifier, sourceId = "source-a", relativePath = "dir/book.epub")

    private fun read(uri: Uri) = runBlocking { reader.read(uri) }

    private fun throwingUri(
        id: String,
        open: () -> Nothing,
    ): Uri =
        Uri.parse("content://org.example.documents/document/$id").also {
            shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStreamSupplier(it) { open() }
        }

    private fun readEpub(
        identifier: String = UUID,
        title: String = TITLE,
        details: String = DETAILS,
        extraMetadata: String = "",
        chapters: Int = 1,
        cover: ByteArray? = png(),
    ): EpubReadResult.Success {
        val metadata =
            """<dc:identifier id="uid">$identifier</dc:identifier><dc:title>$title</dc:title>$details$extraMetadata"""
        val file = File(folder.root, "book.epub").apply { writeBytes(epub(metadata, chapters, cover)) }
        return read(Uri.fromFile(file)) as EpubReadResult.Success
    }
}

private const val METADATA = """<dc:identifier id="uid">$UUID</dc:identifier><dc:title>$TITLE</dc:title>"""

private const val DETAILS =
    "<dc:creator>Author A</dc:creator><dc:creator>Author B</dc:creator>" +
        "<dc:description>A synthetic description.</dc:description>"

private fun collection(
    name: String,
    position: String,
    type: String? = null,
) = """<meta property="belongs-to-collection" id="c">$name</meta>""" +
    """<meta refines="#c" property="group-position">$position</meta>""" +
    type?.let { """<meta refines="#c" property="collection-type">$it</meta>""" }.orEmpty()

private fun png(): ByteArray =
    ByteArrayOutputStream()
        .also { out ->
            Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()

// Same shape as docs/spikes/fixtures/make_synthetic_epub.py plus lncrawl's non-linear cover page at the spine start.
private fun epub(
    metadata: String,
    chapters: Int,
    cover: ByteArray?,
    itemAttributes: String = "",
): ByteArray {
    val names = listOf("cover.xhtml") + (1..chapters).map { "chapter_%05d.xhtml".format(it) }
    val items =
        names.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml" $itemAttributes/>""" }
    val spine =
        names.joinToString("") { """<itemref idref="$it"${if (it == "cover.xhtml") " linear=\"no\"" else ""}/>""" }
    val opf =
        """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">$metadata</metadata>
        <manifest><item id="img" href="cover.png" media-type="image/png" properties="cover-image"/>$items</manifest>
        <spine>$spine</spine></package>"""
    val container =
        """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
        <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
    val page = """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>x</p></body></html>"""
    val texts = mapOf("mimetype" to "application/epub+zip", "META-INF/container.xml" to container, "content.opf" to opf)
    return ByteArrayOutputStream()
        .also { out ->
            ZipOutputStream(out).use { zip ->
                fun put(
                    name: String,
                    bytes: ByteArray,
                ) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                }
                (texts + names.associateWith { page }).forEach { (name, text) -> put(name, text.toByteArray()) }
                cover?.let { put("cover.png", it) }
            }
        }.toByteArray()
}
