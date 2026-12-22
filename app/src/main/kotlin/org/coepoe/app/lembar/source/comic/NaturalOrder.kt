package org.coepoe.app.lembar.source.comic

import java.math.BigInteger

// "9.5" is one token, so "Chapter 9.cbz" still sorts before "Chapter 9.5.cbz". [0-9] because \d is Unicode on Android.
private val TOKEN = Regex("""[0-9]+(?:\.[0-9]+)*|[^0-9]+""")

/**
 * Orders names the way people read them: `Vol 2` < `Vol 10`, `Chapter 9` < `Chapter 9.5` < `Chapter 10`.
 * Case and leading zeros only break ties. Dotted numbers compare part by part, so `1.2` < `1.10`.
 */
val NaturalOrder: Comparator<String> = Comparator(::compareNatural).then(naturalOrder())

private fun compareNatural(
    a: String,
    b: String,
): Int = compareLists(tokens(a), tokens(b), ::compareTokens)

private fun tokens(name: String): List<String> = TOKEN.findAll(name).map { it.value }.toList()

private fun compareTokens(
    a: String,
    b: String,
): Int {
    val aIsNumber = a[0] in '0'..'9'
    val bIsNumber = b[0] in '0'..'9'
    return when {
        aIsNumber && bIsNumber -> compareLists(numberParts(a), numberParts(b), BigInteger::compareTo)
        aIsNumber -> -1
        bIsNumber -> 1
        else -> a.compareTo(b, ignoreCase = true)
    }
}

// BigInteger: file names may hold digit runs (timestamps, hashes) that overflow Long.
private fun numberParts(token: String): List<BigInteger> = token.split('.').map(::BigInteger)

private fun <T> compareLists(
    a: List<T>,
    b: List<T>,
    compare: (T, T) -> Int,
): Int =
    a
        .asSequence()
        .zip(b.asSequence(), compare)
        .firstOrNull { it != 0 }
        ?: a.size.compareTo(b.size)
