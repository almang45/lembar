package org.coepoe.app.lembar.epub

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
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
    fun `cover that inflates past its declared size is skipped`() {
        val bomb = understateCoverSize(epub(METADATA, 1, ByteArray(32 * 1024 * 1024 + 1)))
        assertNull(readBytes(bomb).cover)
    }

    @Test
    fun `structure files over 2 MiB fail instead of filling the memory`() {
        listOf("META-INF/container.xml", "content.opf").forEach { name ->
            fun readPadded(size: Int): EpubReadResult {
                val bytes = epub(METADATA, 1, cover = null, padding = mapOf(name to size))
                return read(Uri.fromFile(folder.newFile().apply { writeBytes(bytes) }))
            }
            assertTrue(name, readPadded(1024 * 1024) is EpubReadResult.Success)
            assertTrue(name, readPadded(2 * 1024 * 1024) is EpubReadResult.Failed)
        }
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
        return readBytes(epub(metadata, chapters, cover))
    }

    /** Through a content provider, as in the app: Readium reads content:// and file:// differently. */
    private fun readBytes(epub: ByteArray): EpubReadResult.Success {
        File(folder.root, "book.epub").writeBytes(epub)
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
        return read(Uri.parse("content://org.example.files/book.epub")) as EpubReadResult.Success
    }
}

/** Serves the files in [root], or throws [failure]; [opened] lets a test see whether they were closed. */
internal class FolderProvider : ContentProvider() {
    lateinit var root: File
    val opened = CopyOnWriteArrayList<ParcelFileDescriptor>()
    var failure: Throwable? = null
    val queried = CopyOnWriteArrayList<Uri>()

    /** Takes what is written instead of the document, as a provider does whose upload fails. */
    var lostWrites: File? = null
    var readFailure: Exception? = null

    /** Empties a document that is opened for writing, and then takes nothing, as on a full disk. */
    var full = false

    /** As DocumentsProvider does for DocumentsContract.deleteDocument. */
    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle? {
        check(method == "android:deleteDocument")
        @Suppress("DEPRECATION")
        val uri = checkNotNull(extras?.getParcelable<Uri>("uri"))
        check(File(root, checkNotNull(uri.lastPathSegment)).delete())
        return Bundle()
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        failure?.let { throw it }
        if (mode == "r") readFailure?.let { throw it }
        if (mode != "r" && full) {
            val file = File(root, checkNotNull(uri.lastPathSegment)).apply { writeBytes(ByteArray(0)) }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val file = lostWrites.takeIf { mode != "r" } ?: File(root, checkNotNull(uri.lastPathSegment))
        return ParcelFileDescriptor
            .open(file, ParcelFileDescriptor.parseMode(mode))
            .also(opened::add)
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        queried += uri
        val file = File(root, checkNotNull(uri.lastPathSegment)).takeIf { it.exists() } ?: return null
        return MatrixCursor(checkNotNull(projection)).apply {
            addRow(
                projection.map {
                    when (it) {
                        Document.COLUMN_SIZE -> file.length()
                        Document.COLUMN_LAST_MODIFIED -> file.lastModified()
                        else -> null
                    }
                },
            )
        }
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0
}

/** Rewrites the uncompressed size of the last entry, the cover, in the ZIP central directory. */
private fun understateCoverSize(epub: ByteArray): ByteArray {
    val header = String(epub, Charsets.ISO_8859_1).lastIndexOf("PK\u0001\u0002")
    ByteBuffer.wrap(epub).order(ByteOrder.LITTLE_ENDIAN).putInt(header + 24, 1000)
    return epub
}

internal const val METADATA = """<dc:identifier id="uid">$UUID</dc:identifier><dc:title>$TITLE</dc:title>"""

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

internal fun png(size: Int = 2): ByteArray =
    ByteArrayOutputStream()
        .also { out ->
            Bitmap.createBitmap(size, 3, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()

// Same shape as docs/spikes/fixtures/make_synthetic_epub.py plus lncrawl's non-linear cover page at the spine start.
internal fun epub(
    metadata: String,
    chapters: Int,
    cover: ByteArray?,
    itemAttributes: String = "",
    padding: Map<String, Int> = emptyMap(),
    coverFirst: Boolean = false,
    version: String = "3.0",
    spineAttributes: String = "",
    body: String = "<p>x</p>",
    // List items of the table of contents.
    toc: String? = null,
): ByteArray {
    val names = listOf("cover.xhtml") + (1..chapters).map { "chapter_%05d.xhtml".format(it) }
    val items =
        names.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml" $itemAttributes/>""" }
    val spine =
        names.joinToString("") { """<itemref idref="$it"${if (it == "cover.xhtml") " linear=\"no\"" else ""}/>""" }
    val nav =
        """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>"""
            .takeIf { toc != null }
            .orEmpty()
    val opf =
        """<package xmlns="http://www.idpf.org/2007/opf" version="$version" unique-identifier="uid">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">$metadata</metadata>
        <manifest><item id="img" href="cover.png" media-type="image/png" properties="cover-image"/>$nav$items</manifest>
        <spine $spineAttributes>$spine</spine></package>"""
    val container =
        """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
        <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
    val page = """<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>"""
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
                    // Trailing spaces keep the XML valid, so only its size can make it fail.
                    padding[name]?.let { zip.write(ByteArray(it) { ' '.code.toByte() }) }
                }
                if (coverFirst) cover?.let { put("cover.png", it) }
                (texts + names.associateWith { page }).forEach { (name, text) -> put(name, text.toByteArray()) }
                toc?.let {
                    val list = """<nav epub:type="toc" xmlns:epub="http://www.idpf.org/2007/ops"><ol>$it</ol></nav>"""
                    val html = """<html xmlns="http://www.w3.org/1999/xhtml"><body>$list</body></html>"""
                    put("nav.xhtml", html.toByteArray())
                }
                if (!coverFirst) cover?.let { put("cover.png", it) }
            }
        }.toByteArray()
}
