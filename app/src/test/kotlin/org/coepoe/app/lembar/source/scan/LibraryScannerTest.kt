package org.coepoe.app.lembar.source.scan

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.book.BookEditor
import org.coepoe.app.lembar.cover.CoverStore
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookStatus
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.epub.EpubMetadataReader
import org.coepoe.app.lembar.epub.epub
import org.coepoe.app.lembar.epub.png
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.source.comic.ComicInfoReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
import org.robolectric.annotation.GraphicsMode
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

private const val AUTHORITY = "org.example.tree"

/** A DocumentsProvider over a real folder; document ids are paths relative to it. */
class FakeTree : ContentProvider() {
    lateinit var root: File
    val opened = mutableListOf<String>()
    val unlistable = mutableSetOf<String>()
    var onOpen: () -> Unit = {}
    var childrenExtras: Bundle = Bundle.EMPTY

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        val id = DocumentsContract.getDocumentId(uri)
        val file = File(root, id)
        check(id !in unlistable) { "cannot list $uri" }
        if (!file.exists()) return null
        val rows = if (uri.lastPathSegment == "children") file.listFiles().orEmpty().toList() else listOf(file)
        return MatrixCursor(projection).apply {
            extras = childrenExtras
            rows.sorted().forEach { row ->
                val values =
                    mapOf(
                        Document.COLUMN_DOCUMENT_ID to row.relativeTo(root).path,
                        Document.COLUMN_DISPLAY_NAME to row.name,
                        Document.COLUMN_MIME_TYPE to if (row.isDirectory) Document.MIME_TYPE_DIR else "x/y",
                        Document.COLUMN_SIZE to row.length(),
                        Document.COLUMN_LAST_MODIFIED to row.lastModified(),
                    )
                addRow(columnNames.map(values::get))
            }
        }
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        val id = DocumentsContract.getDocumentId(uri)
        opened += id
        onOpen()
        return ParcelFileDescriptor.open(File(root, id), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryScannerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val provider = Robolectric.setupContentProvider(FakeTree::class.java, AUTHORITY)
    private val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "Books")
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val scanner =
        LibraryScanner(db, LocalFolders(app), EpubMetadataReader(app), ComicInfoReader(app), CoverStore(app))
    private val logs = mutableListOf<String>()
    private var onLog: (message: String) -> Unit = {}
    private lateinit var sourceId: String

    @Before
    fun setUp() {
        provider.root = temporary.root
        temporary.newFolder("Books")
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        sourceId = runBlocking { db.sourceDao().findOrCreate(SourceKind.LOCAL_TREE, "Books", tree.toString()) }
        Timber.plant(
            object : Timber.Tree() {
                override fun log(
                    priority: Int,
                    tag: String?,
                    message: String,
                    t: Throwable?,
                ) {
                    logs += message
                    onLog(message)
                }
            },
        )
    }

    @After
    fun tearDown() {
        Timber.uprootAll()
        db.close()
    }

    private fun write(
        path: String,
        bytes: ByteArray,
    ) = File(temporary.root, "Books/$path").run {
        checkNotNull(parentFile).mkdirs()
        writeBytes(bytes)
    }

    private fun novel(
        id: String,
        title: String = "Title $id",
        extra: String = "",
        cover: ByteArray? = png(),
        coverFirst: Boolean = false,
    ) = epub(
        """<dc:identifier id="uid">$id</dc:identifier><dc:title>$title</dc:title>$extra""",
        1,
        cover,
        coverFirst = coverFirst,
    )

    /**
     * Readium loads a file under 5 MiB whole. In a larger one, going back to the first entry opens it a third time.
     */
    private fun largeCover() = png(size = 20) + Random(1).nextBytes(6 * 1024 * 1024)

    private fun comic(info: String?) =
        ByteArrayOutputStream()
            .also { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry("001.png"))
                    info?.let {
                        zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                        zip.write(it.toByteArray())
                    }
                }
            }.toByteArray()

    private fun scan(staleOnly: Boolean = false) = runBlocking { scanner.scan(staleOnly) }

    private fun books() = runBlocking { db.bookDao().observeAll().first() }

    private fun book(identity: String): BookEntity =
        checkNotNull(runBlocking { db.bookDao().findByIdentity(identity) }) { "no $identity" }

    private fun locations() = runBlocking { db.bookLocationDao().forSource(sourceId) }

    private fun source() = runBlocking { checkNotNull(db.sourceDao().get(sourceId)) }

    private fun revoke() =
        app.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    @Test
    fun `rescan reads only changed files and keeps book ids`() {
        write("same.epub", novel("same"))
        write("sub/changing.epub", novel("changing"))
        write("gone.epub", novel("gone"))
        assertEquals(ScanReport(stored = 3), scan())
        val id = book("epub:changing").id
        runBlocking { db.bookDao().update(book("epub:changing").copy(status = BookStatus.READING)) }

        write("sub/changing.epub", novel("changing", title = "A new title"))
        write("new.epub", novel("new"))
        File(temporary.root, "Books/gone.epub").delete()
        provider.opened.clear()

        assertEquals(ScanReport(stored = 2, missing = 1), scan())
        assertEquals(setOf("Books/new.epub", "Books/sub/changing.epub"), provider.opened.toSet())
        val changed = book("epub:changing")
        assertEquals(Triple(id, "A new title", BookStatus.READING), changed.run { Triple(this.id, title, status) })
        // The book of a missing file stays, without a location.
        assertEquals(4, books().size)
        assertFalse(book("epub:gone").id in locations().map { it.bookId })

        assertEquals(ScanReport(), scan())
    }

    @Test
    fun `update brings new chapters until the book is opened and keeps the position`() {
        fun writeNovel(
            chapters: Int,
            title: String = "A",
        ) {
            val metadata = """<dc:identifier id="uid">a</dc:identifier><dc:title>$title</dc:title>"""
            val toc = (1..chapters).joinToString("") { """<li><a href="chapter_0000$it.xhtml">$it</a></li>""" }
            write("a.epub", epub(metadata, chapters, png(), toc = toc))
        }
        writeNovel(chapters = 1)
        scan()
        val id = book("epub:a").id
        assertEquals(1, book("epub:a").tocCount)
        val progress = ReadingProgressEntity(id, percent = 0.9, updatedAt = 1, tocNumber = 1)
        runBlocking {
            db.readingProgressDao().upsert(progress)
            db.bookDao().setOpened(id, time = 1, tocCount = 1)
            db.bookDao().setFinished(id, true)
        }

        fun newChapters() = runBlocking { db.libraryDao().observeNewChapters(20).first() }.map { it.id }

        write("b.epub", novel("b"))
        writeNovel(chapters = 1, title = "Longer than before")
        scan()
        assertEquals("written again", null to emptyList<String>(), book("epub:a").updatedAt to newChapters())

        writeNovel(chapters = 3)
        scan()

        assertEquals(Triple(id, 3, 1), book("epub:a").run { Triple(this.id, tocCount, tocCountOpened) })
        assertEquals(listOf(id), newChapters())
        val added = runBlocking { db.libraryDao().observeRecentlyAdded(20).first() }
        assertEquals("on top again", id, added.first().id)
        runBlocking { db.bookDao().setOpened(id, time = 2, tocCount = 3) }
        assertEquals(emptyList<String>() to BookStatus.READING, newChapters() to book("epub:a").status)
        assertEquals(progress, runBlocking { db.readingProgressDao().get(id) })
    }

    @Test
    fun `deleted book does not come back, even updated, until its folder is added again`() {
        write("a.epub", novel("a"))
        write("b.epub", novel("b"))
        scan()
        val deleted = book("epub:a")
        runBlocking {
            db.readingProgressDao().upsert(ReadingProgressEntity(deleted.id, percent = 0.5, updatedAt = 1))
            db.bookmarkDao().insert(BookmarkEntity("m1", deleted.id, "{}", createdAt = 1))
            BookEditor(app, db, CoverStore(app)).delete(deleted.id)

            assertNull(db.readingProgressDao().get(deleted.id))
            assertEquals(emptyList<BookmarkEntity>(), db.bookmarkDao().observe(deleted.id).first())
        }
        assertFalse(File(checkNotNull(deleted.coverPath)).exists())
        assertTrue(File(temporary.root, "Books/a.epub").exists())

        write("a.epub", novel("a", title = "Longer than before"))
        assertEquals(ScanReport(), scan())
        assertEquals(listOf("Title b"), books().map { it.title })

        runBlocking {
            db.sourceDao().delete(sourceId)
            db.sourceDao().findOrCreate(SourceKind.LOCAL_TREE, "Books", tree.toString())
        }
        scan()
        assertEquals(2, books().size)
    }

    @Test
    fun `novel metadata is mapped to the columns`() {
        val series =
            """<meta property="belongs-to-collection" id="c">Saga</meta>
            <meta refines="#c" property="group-position">2</meta>"""
        write("a.epub", novel("a", extra = "<dc:creator>A</dc:creator><dc:creator>B</dc:creator>$series"))
        write("No title.epub", novel("b", title = ""))
        scan()

        val book = book("epub:a")
        assertEquals("A, B" to 2.0, book.authors to book.seriesIndex)
        assertNotNull(book.seriesId)
        assertTrue(File(checkNotNull(book.coverPath)).isFile)
        assertEquals("No title" to null, book("epub:b").run { title to authors })
    }

    @Test
    fun `comics use ComicInfo, then folder and file name`() {
        write("Saga/Ch 1.cbz", comic("<ComicInfo><Title>One</Title><Writer>W</Writer></ComicInfo>"))
        write("Saga/Ch 2.cbz", comic(null))
        write("Ch 3.cbr", ByteArray(3))
        write(".stversions/old.cbz", comic(null))
        write("notes.txt", ByteArray(3))
        assertEquals(ScanReport(stored = 3), scan())

        val (one, two) = listOf(1, 2).map { book("$sourceId:Saga/Ch $it.cbz") }
        assertEquals("One" to "W", one.title to one.authors)
        assertEquals("Ch 2", two.title)
        assertNotNull(one.seriesId)
        assertEquals(one.seriesId, two.seriesId)
        val three = book("$sourceId:Ch 3.cbr")
        assertEquals(Triple("Ch 3", null, BookFormat.CBR), three.run { Triple(title, seriesId, format) })
    }

    @Test
    fun `damaged files do not stop the scan and are tried again`() {
        write("a broken.epub", "not a zip".toByteArray())
        write("b broken.cbz", "not a zip".toByteArray())
        write("c.epub", novel("c"))

        assertEquals(ScanReport(stored = 1, failed = 2), scan())
        assertEquals(SourceState.OK, source().state)
        assertEquals(ScanReport(failed = 2), scan())

        write("a broken.epub", novel("a"))
        assertEquals(ScanReport(stored = 1, failed = 1), scan())
    }

    @Test
    fun `failures are logged without uri, path or file name`() {
        write("secret.epub", "not a zip".toByteArray())
        write("secret.cbz", comic("<ComicInfo><Title>secret</Oops>"))
        write("folder secret/x.epub", novel("x"))
        provider.unlistable += "Books/folder secret"
        scan()

        assertTrue(logs.toString(), logs.size >= 4)
        assertEquals(emptyList<String>(), logs.filter { "secret" in it || "content:" in it || "Books" in it })
    }

    @Test
    fun `revoked grant marks the source until the folder opens again`() {
        write("a.epub", novel("a"))
        scan()
        revoke()

        assertEquals(ScanReport(), scan())
        assertEquals(SourceState.ERROR, source().state)
        assertEquals(1, locations().size)

        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        write("b.epub", novel("b"))
        assertEquals(ScanReport(stored = 1), scan())
        assertEquals(SourceState.OK, source().state)
        assertEquals(2, books().size)
    }

    @Test
    fun `file that exhausts the memory does not stop the scan`() {
        write("a.cbz", comic("<ComicInfo><Title>x</Oops>"))
        write("b.epub", novel("b"))
        // Readium handles this error while it opens a file, so raise it where XML is parsed: from the parser's log.
        onLog = { if (it.startsWith("malformed ComicInfo.xml")) throw OutOfMemoryError() }

        assertEquals(ScanReport(stored = 1, failed = 1), scan())
        assertEquals(SourceState.OK, source().state)
        assertEquals(listOf("Title b"), books().map { it.title })
    }

    @Test
    fun `book whose thumbnail cannot be written appears at once and gets its cover later`() {
        write("a.epub", novel("a"))
        val thumbnails = File(app.filesDir, "thumbs").apply { writeText("in the way of the folder") }
        assertEquals(ScanReport(stored = 1), scan())
        val id = book("epub:a").id
        assertNull(book("epub:a").coverPath)

        assertTrue(thumbnails.delete())
        assertEquals(ScanReport(stored = 1), scan())
        assertNotNull(book("epub:a").coverPath)
        assertEquals(id, book("epub:a").id)
        assertEquals(ScanReport(), scan())
    }

    @Test
    fun `cover that cannot be read keeps the old one and is tried again`() {
        write("a.epub", novel("a"))
        scan()
        val first = checkNotNull(book("epub:a").coverPath)

        val large = largeCover()
        write("a.epub", novel("a", title = "Longer title", cover = large, coverFirst = true))
        provider.opened.clear()
        provider.onOpen = { if (provider.opened.size == 3) throw FileNotFoundException("offline") }
        assertEquals(ScanReport(stored = 1), scan())
        assertEquals(3, provider.opened.size)
        assertEquals("Longer title" to first, book("epub:a").run { title to coverPath })
        assertTrue(File(first).isFile)

        provider.onOpen = {}
        assertEquals(ScanReport(stored = 1), scan())
        assertNotEquals(first, book("epub:a").coverPath)
        assertEquals(ScanReport(), scan())
    }

    @Test
    fun `cover that exhausts the memory is tried again, a damaged one is not`() {
        write("a.epub", novel("a", cover = "not an image".toByteArray()))
        onLog = { if (it.startsWith("undecodable cover")) throw OutOfMemoryError() }
        assertEquals(ScanReport(stored = 1), scan())
        assertEquals(listOf("Title a"), books().map { it.title })

        onLog = {}
        assertEquals(ScanReport(stored = 1), scan())
        assertNull(book("epub:a").coverPath)
        assertEquals(ScanReport(), scan())
    }

    @Test
    fun `partial listing removes no location and leaves the source due`() {
        write("a.epub", novel("a"))
        write("b.epub", novel("b"))
        scan()
        runBlocking { db.sourceDao().setLastScanAt(sourceId, 1) }
        File(temporary.root, "Books/b.epub").delete()

        listOf(
            Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) },
            Bundle().apply { putString(DocumentsContract.EXTRA_ERROR, "offline") },
        ).forEach {
            provider.childrenExtras = it
            assertEquals(ScanReport(), scan())
            assertEquals(2, locations().size)
            assertEquals(1L, source().lastScanAt)
        }

        provider.childrenExtras = Bundle.EMPTY
        assertEquals(ScanReport(missing = 1), scan())
        assertEquals(1, locations().size)
    }

    @Test
    fun `grant lost while scanning stops at that file`() {
        write("a.epub", novel("a"))
        write("b.epub", novel("b"))
        provider.onOpen = {
            revoke()
            throw SecurityException("revoked")
        }
        scan()

        assertEquals(SourceState.ERROR, source().state)
        assertEquals(setOf("Books/a.epub"), provider.opened.toSet())
        assertNull(source().lastScanAt)
    }

    @Test
    fun `grant lost while reading the cover of the only file marks the source and keeps the book`() {
        write("a.epub", novel("a", cover = largeCover(), coverFirst = true))
        provider.onOpen = {
            if (provider.opened.size == 3) {
                revoke()
                throw FileNotFoundException("revoked")
            }
        }
        scan()

        assertEquals(3, provider.opened.size)
        assertEquals(SourceState.ERROR, source().state)
        assertNull(source().lastScanAt)
        assertEquals(listOf("Title a"), books().map { it.title })
        assertEquals(1, locations().size)
    }

    @Test
    fun `unlistable subfolder does not count its files as missing`() {
        write("sub/a.epub", novel("a"))
        write("b.epub", novel("b"))
        scan()
        provider.unlistable += "Books/sub"
        File(temporary.root, "Books/b.epub").delete()

        assertEquals(ScanReport(), scan())
        assertEquals(2, locations().size)
    }

    @Test
    fun `locked metadata survives a rescan`() {
        write("a.epub", novel("a"))
        scan()
        val edited = book("epub:a").copy(title = "Mine", authors = "Me", metadataLocked = true)
        runBlocking { db.bookDao().update(edited) }

        val extra = """<dc:creator>X</dc:creator><meta property="belongs-to-collection">Saga</meta>"""
        write("a.epub", novel("a", title = "Theirs", extra = extra))
        assertEquals(ScanReport(stored = 1), scan())

        assertEquals(edited, book("epub:a"))
    }

    @Test
    fun `cover stays when the new file has none and goes with a changed identity`() {
        write("a.epub", novel("a"))
        write("copy.epub", novel("a"))
        scan()
        val cover = File(checkNotNull(book("epub:a").coverPath))

        write("a.epub", novel("a", title = "Longer title", cover = null))
        scan()
        assertEquals(cover.path, book("epub:a").coverPath)

        // The copy still belongs to the old book.
        write("a.epub", novel("another"))
        scan()
        assertTrue(cover.isFile)

        write("copy.epub", novel("another"))
        scan()
        assertFalse(cover.exists())
        assertNull(book("epub:a").coverPath)
        assertNotNull(book("epub:another").coverPath)
    }

    @Test
    fun `changed cover gets a new path and leaves no unused file`() {
        val thumbnails = File(app.filesDir, "thumbs")
        write("a.epub", novel("a"))
        scan()
        val first = book("epub:a").coverPath

        write("a.epub", novel("a", title = "Longer title", cover = png(size = 20)))
        scan()
        val second = checkNotNull(book("epub:a").coverPath)
        assertNotEquals(first, second)
        assertEquals(listOf(File(second)), thumbnails.listFiles()?.toList())

        // Once the user edited the book, a scanned cover is not used either.
        runBlocking { db.bookDao().update(book("epub:a").copy(metadataLocked = true)) }
        write("a.epub", novel("a", title = "Short"))
        scan()
        assertEquals(second, book("epub:a").coverPath)
        assertEquals(listOf(File(second)), thumbnails.listFiles()?.toList())
    }

    @Test
    fun `stale only skips a source scanned just now`() {
        assertEquals(ScanReport(), scan(staleOnly = true))
        write("a.epub", novel("a"))
        assertEquals(ScanReport(), scan(staleOnly = true))

        runBlocking { db.sourceDao().setLastScanAt(sourceId, System.currentTimeMillis() - 16 * 60 * 1000) }
        assertEquals(ScanReport(stored = 1), scan(staleOnly = true))
    }

    @Test
    fun `deleted during a scan stays deleted`() {
        write("a.epub", novel("a"))
        write("b.epub", novel("b"))
        scan()
        runBlocking {
            locations().forEach { db.bookLocationDao().upsert(it.copy(size = null, lastModified = null)) }
            val id = book("epub:b").id
            scanner.scan(staleOnly = false) { done, _ ->
                if (done == 0) runBlocking { BookEditor(app, db, CoverStore(app)).delete(id) }
            }
        }
        val after = books().map { it.title }
        assertEquals("covers", 1, File(app.filesDir, "thumbs").list()?.size)
        scan()
        assertEquals("then ${books().map { it.title }} with ${locations().size} locations", listOf("Title a"), after)
    }
}
