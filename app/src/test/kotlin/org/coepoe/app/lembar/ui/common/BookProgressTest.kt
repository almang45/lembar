package org.coepoe.app.lembar.ui.common

import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookListItem
import org.coepoe.app.lembar.data.BookStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class BookProgressTest {
    private val resources get() = RuntimeEnvironment.getApplication().resources

    private fun book(
        percent: Double? = null,
        number: Int? = null,
        count: Int? = 260,
        status: BookStatus = BookStatus.READING,
        opened: Int? = null,
    ) = BookListItem(
        id = "b1",
        title = "Judul",
        authors = null,
        coverPath = null,
        seriesIndex = null,
        seriesName = null,
        format = BookFormat.EPUB,
        status = status,
        tocCount = count,
        tocCountOpened = opened,
        percent = percent,
        tocNumber = number,
        tocTitle = null,
    )

    private fun shown(book: BookListItem) =
        Triple(resources.bookProgressText(book), book.entriesLeft, resources.bookProgressDescription(book))

    @Test
    fun `entry, entries left and percent show what is known`() {
        assertEquals(
            Triple("14/260", 246, "4 percent, entry 14 of 260, 246 left"),
            shown(book(percent = 0.042, number = 14)),
        )
        assertEquals(
            "never read",
            Triple("0/260", 260, "0 percent, entry 0 of 260, 260 left"),
            shown(book(status = BookStatus.UNREAD)),
        )
        assertEquals(
            "finished before its end",
            Triple("260/260", null, "100 percent, entry 260 of 260"),
            shown(book(percent = 0.5, number = 14, status = BookStatus.FINISHED)),
        )
        assertEquals("entry not known", Triple("50%", null, "50 percent"), shown(book(percent = 0.5)))
        assertEquals("not counted", Triple("50%", null, "50 percent"), shown(book(0.5, number = 1, count = null)))
        assertEquals("without contents", Triple("0%", null, "0 percent"), shown(book(count = 0)))
        assertEquals(
            "fewer after an update",
            Triple("3/3", null, "50 percent, entry 3 of 3"),
            shown(book(percent = 0.5, number = 14, count = 3)),
        )
    }

    @Test
    fun `new entries are those since the book was last opened`() =
        assertEquals(
            listOf(3, null, null, null),
            listOf(book(opened = 257), book(opened = 260), book(opened = 300), book()).map { it.newEntries },
        )

    @Test
    @Config(qualifiers = "in")
    fun `progress is read out in Indonesian`() =
        assertEquals("4 persen, entri 1 dari 3, 2 lagi", resources.bookProgressDescription(book(0.04, 1, 3)))
}
