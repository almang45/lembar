package org.coepoe.app.lembar.dictionary

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.coepoe.app.lembar.source.comic.readCapped
import timber.log.Timber
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import javax.inject.Inject

private const val ENTRIES_URL = "https://api.dictionaryapi.dev/api/v2/entries/en/"
private const val TIMEOUT_MS = 10_000

/** The longest entries are a few dozen kilobytes. */
private const val MAX_ANSWER_BYTES = 1024 * 1024

/** "In front of" is in the dictionary; anything longer is a piece of the book, and stays on the device. */
private const val MAX_WORDS = 3
private const val MAX_LENGTH = 60

private val JSON = Json { ignoreUnknownKeys = true }
private val SPACES = Regex("\\s+")

@Serializable
data class DictionaryEntry(
    val word: String,
    val phonetic: String? = null,
    val phonetics: List<Phonetic> = emptyList(),
    val meanings: List<Meaning> = emptyList(),
) {
    val pronunciation get() = (listOf(phonetic) + phonetics.map { it.text }).firstOrNull { !it.isNullOrBlank() }
}

@Serializable
data class Phonetic(
    val text: String? = null,
)

@Serializable
data class Meaning(
    val partOfSpeech: String? = null,
    val definitions: List<Definition> = emptyList(),
)

@Serializable
data class Definition(
    val definition: String,
    val example: String? = null,
)

sealed interface Lookup {
    data object Loading : Lookup

    data class Found(
        val entries: List<DictionaryEntry>,
    ) : Lookup

    data object NotFound : Lookup

    /** Offline, or the dictionary does not work. */
    data object Failed : Lookup
}

/** The word or short phrase in a [selection], without the punctuation around it; null when there is none. */
internal fun dictionaryWord(selection: String): String? {
    val text =
        Normalizer
            .normalize(selection, Normalizer.Form.NFC)
            // Hyphenation hints, which cannot be seen.
            .replace("\u00AD", "")
            // The dictionary knows "don't" only with the plain one.
            .replace('’', '\'')
    val core = text.trim { !it.isLetterOrDigit() }
    // Of "'em" and "'cause"; one on both sides is a quotation mark.
    val apostrophe = if (text.substringBefore(core).endsWith('\'') && '\'' !in text.substringAfter(core)) "'" else ""
    val word = (apostrophe + core.replace(SPACES, " ")).takeIf { core.isNotEmpty() }
    return word?.takeIf { it.length <= MAX_LENGTH && it.count(' '::equals) < MAX_WORDS }
}

/** English words at dictionaryapi.dev, which gets the word and nothing else. */
class Dictionary internal constructor(
    private val connect: (URL) -> HttpURLConnection,
) {
    @Inject
    constructor() : this({ it.openConnection() as HttpURLConnection })

    suspend fun lookUp(selection: String): Lookup {
        val word = dictionaryWord(selection) ?: return Lookup.NotFound
        return withContext(Dispatchers.IO) {
            try {
                request(word)
            } catch (e: IOException) {
                failed(e.javaClass.simpleName)
            } catch (e: SerializationException) {
                failed(e.javaClass.simpleName)
            }
        }
    }

    private fun request(word: String): Lookup {
        val connection = connect(URL(ENTRIES_URL + Uri.encode(word)))
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // The word goes to no other server.
            connection.instanceFollowRedirects = false
            // Android's own names the model of the phone.
            connection.setRequestProperty("User-Agent", "Lembar")
            return when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> parse(connection.inputStream.use { it.readCapped(MAX_ANSWER_BYTES) })
                HttpURLConnection.HTTP_NOT_FOUND -> Lookup.NotFound
                else -> failed("status $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(answer: ByteArray): Lookup {
        val entries =
            JSON.decodeFromString<List<DictionaryEntry>>(answer.decodeToString()).filter { entry ->
                entry.meanings.any { it.definitions.isNotEmpty() }
            }
        return if (entries.isEmpty()) Lookup.NotFound else Lookup.Found(entries)
    }

    // Without the word or a message that may quote it.
    private fun failed(reason: String): Lookup {
        Timber.w("the dictionary failed: %s", reason)
        return Lookup.Failed
    }
}
