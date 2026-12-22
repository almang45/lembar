package org.coepoe.app.lembar.source.comic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    private fun assertOrder(vararg expected: String) {
        assertEquals(expected.toList(), expected.reversed().sortedWith(NaturalOrder))
        assertEquals(expected.toList(), expected.sorted().sortedWith(NaturalOrder))
    }

    @Test
    fun numbersCompareByValue() = assertOrder("Vol 1", "Vol 2", "Vol 10", "Vol 100")

    @Test
    fun decimalChapterSitsBetweenItsNeighbours() {
        assertOrder("Chapter 9", "Chapter 9.5", "Chapter 10")
        assertOrder("Chapter 9.cbz", "Chapter 9.5.cbz", "Chapter 10.cbz")
    }

    @Test
    fun dottedPartsCompareAsIntegers() = assertOrder("1.2", "1.10", "2.1")

    @Test
    fun leadingZerosDoNotChangeTheValue() = assertOrder("page 001", "page 2", "page 010", "page 11")

    @Test
    fun caseIsIgnored() = assertOrder("alpha 1", "Alpha 2", "alpha 3", "Beta 1")

    @Test
    fun laterNumbersDecideWhenEarlierOnesMatch() = assertOrder("v1 c2", "v1 c10", "v2 c1")

    @Test
    fun numbersSortBeforeTextAndShorterNamesFirst() = assertOrder("", "1", "1 extra", "a", "a1")

    @Test
    fun hugeNumbersDoNotOverflow() =
        assertOrder("99999999999999999998", "99999999999999999999", "100000000000000000000")

    @Test
    fun onlyIdenticalNamesAreEqual() {
        assertEquals(0, NaturalOrder.compare("Vol 1", "Vol 1"))
        assertTrue(NaturalOrder.compare("Vol 1", "vol 1") != 0)
        assertTrue(NaturalOrder.compare("Vol 1", "Vol 01") != 0)
    }
}
