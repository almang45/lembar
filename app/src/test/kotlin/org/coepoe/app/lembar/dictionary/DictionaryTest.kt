package org.coepoe.app.lembar.dictionary

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

private const val ANSWER = """[
  {"word":"hello","phonetics":[{"audio":"https://x/a.mp3"},{"text":"/həˈləʊ/","audio":""}],
   "meanings":[{"partOfSpeech":"noun","synonyms":["greeting"],
     "definitions":[{"definition":"A greeting.","example":"Hello, everyone.","synonyms":[]},{"definition":"A call."}]}],
   "license":{"name":"CC BY-SA 3.0"},"sourceUrls":["https://x"]},
  {"word":"hello","phonetic":null,"meanings":[]}
]"""

internal class FakeConnection(
    url: URL,
    private val status: Int,
    private val body: String = "",
) : HttpURLConnection(url) {
    override fun getResponseCode() = if (status < 0) throw IOException("offline") else status

    override fun getInputStream(): InputStream = body.byteInputStream()

    override fun connect() = Unit

    override fun disconnect() = Unit

    override fun usingProxy() = false
}

@RunWith(RobolectricTestRunner::class)
class DictionaryTest {
    private val requests = mutableListOf<HttpURLConnection>()

    private fun lookUp(
        status: Int,
        body: String = "",
        selection: String = "hello",
    ) = runBlocking { Dictionary { FakeConnection(it, status, body).also(requests::add) }.lookUp(selection) }

    @Test
    fun `selection is reduced to the word`() {
        assertEquals("Hello", dictionaryWord(" “Hello,”\n"))
        assertEquals("don't", dictionaryWord("don’t!"))
        assertEquals("well-being", dictionaryWord("—well-be\u00ADing…"))
        assertEquals("in front of", dictionaryWord("in  front\nof"))
        assertEquals("naïve", dictionaryWord("nai\u0308ve"))
        assertEquals("'em", dictionaryWord("“’em,”"))
        assertEquals("'cause", dictionaryWord("'cause"))
        assertEquals("hello", dictionaryWord("‘hello’"))
        assertEquals("hello", dictionaryWord("‘hello"))
        assertEquals("hello", dictionaryWord("'hello,'"))
        assertNull(dictionaryWord("’"))
        assertNull(dictionaryWord("in front of him"))
        assertNull(dictionaryWord("a".repeat(61)))
        assertNull(dictionaryWord(" …” "))
    }

    @Test
    fun `answer is read without what is not shown`() {
        val found = lookUp(200, ANSWER) as Lookup.Found
        val entry = found.entries.single()
        assertEquals("/həˈləʊ/", entry.pronunciation)
        assertEquals(
            listOf(Meaning("noun", listOf(Definition("A greeting.", "Hello, everyone."), Definition("A call.")))),
            entry.meanings,
        )
    }

    @Test
    fun `every other answer is not found or failed`() {
        assertEquals(Lookup.NotFound, lookUp(404))
        assertEquals(Lookup.NotFound, lookUp(200, "[]"))
        assertEquals(Lookup.Failed, lookUp(302))
        assertEquals(Lookup.Failed, lookUp(429))
        assertEquals(Lookup.Failed, lookUp(200, "<html>"))
        assertEquals(Lookup.Failed, lookUp(-1))
    }

    @Test
    fun `only the word is sent`() {
        lookUp(404, selection = "“ice cream?”")
        val request = requests.single()
        assertEquals("https://api.dictionaryapi.dev/api/v2/entries/en/ice%20cream", request.url.toString())
        assertEquals(mapOf("User-Agent" to listOf("Lembar")), request.requestProperties)
        assertEquals(false, request.instanceFollowRedirects)

        assertEquals(Lookup.NotFound, lookUp(200, ANSWER, selection = "a whole sentence of the book"))
        assertEquals(1, requests.size)
    }
}
