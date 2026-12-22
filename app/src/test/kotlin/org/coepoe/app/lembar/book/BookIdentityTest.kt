package org.coepoe.app.lembar.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BookIdentityTest {
    @Test
    fun `epub identifier wins and ignores the location`() {
        assertEquals("epub:id-1", localBookIdentity("id-1", "source-a", "a.epub"))
        assertEquals("epub:id-1", localBookIdentity(" id-1\n", "source-b", "moved/b.epub"))
    }

    @Test
    fun `missing or blank identifier falls back to source and path`() {
        listOf(null, "", " \n").forEach {
            assertEquals("source-a:dir/a.epub", localBookIdentity(it, "source-a", "dir/a.epub"))
        }
    }

    @Test
    fun `same path in two sources is two books`() {
        assertNotEquals(localBookIdentity(null, "source-a", "a.cbz"), localBookIdentity(null, "source-b", "a.cbz"))
    }
}
