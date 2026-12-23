package org.coepoe.app.lembar.source.scan

import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanDiffTest {
    private fun known(
        uri: String,
        size: Long? = 1,
        lastModified: Long? = 1,
    ) = BookLocationEntity("l-$uri", "b", "s", uri, size, lastModified)

    private fun found(
        uri: String,
        size: Long? = 1,
        lastModified: Long? = 1,
    ) = ScannedFile(uri, "$uri.epub", BookFormat.EPUB, size, lastModified)

    private fun changed(
        known: BookLocationEntity,
        found: ScannedFile,
    ) = diff(listOf(known), listOf(found)).changed.isNotEmpty()

    @Test
    fun `new, changed and missing files are told apart`() {
        val diff =
            diff(
                known = listOf(known("same"), known("bigger"), known("newer"), known("gone")),
                found = listOf(found("same"), found("bigger", 2), found("newer", 1, 2), found("new")),
            )

        assertEquals(listOf("bigger", "newer", "new"), diff.changed.map { it.uri })
        assertEquals(listOf("gone"), diff.missing.map { it.uri })
    }

    @Test
    fun `one reported value is enough to skip a file, none is not`() {
        assertEquals(false, changed(known("a", size = null), found("a", size = null)))
        assertEquals(false, changed(known("a", lastModified = null), found("a", lastModified = null)))
        assertEquals(true, changed(known("a", null, null), found("a", null, null)))
        assertEquals(true, changed(known("a", null, 1), found("a", 1, 1)))
    }

    @Test
    fun `folder is the parent, absent in the source root`() {
        fun file(path: String) = ScannedFile("u", path, BookFormat.CBZ, null, null)

        assertEquals("c.cbz" to "b", file("a/b/c.cbz").run { name to folder })
        assertEquals("c.cbz" to null, file("c.cbz").run { name to folder })
    }
}
