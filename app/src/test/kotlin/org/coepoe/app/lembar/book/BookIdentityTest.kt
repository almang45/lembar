package org.coepoe.app.lembar.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BookIdentityTest {
    @Test
    fun `epub identifier wins and ignores the location`() {
        assertEquals("epub:id-1", localBookIdentity("id-1", 1, "a.epub"))
        assertEquals("epub:id-1", localBookIdentity(" id-1\n", 2, "moved/b.epub"))
    }

    @Test
    fun `missing or blank identifier falls back to source and path`() {
        listOf(null, "", " \n").forEach { assertEquals("7:dir/a.epub", localBookIdentity(it, 7, "dir/a.epub")) }
    }

    @Test
    fun `same path in two sources is two books`() {
        assertNotEquals(localBookIdentity(null, 1, "a.cbz"), localBookIdentity(null, 2, "a.cbz"))
    }
}
