package org.coepoe.app.lembar.font

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.epub.EpubOpener
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.coepoe.app.lembar.epub.servedFontUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.util.getOrElse
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
// Legacy graphics take any file for a font.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app: Application = RuntimeEnvironment.getApplication()
    private val store = FontStore(app)
    private lateinit var provider: FolderProvider
    private lateinit var otf: ByteArray

    @Before
    fun setUp() {
        otf = app.assets.open("readium/fonts/OpenDyslexic-Regular.otf").use { it.readBytes() }
        provider = Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files")
        provider.root = folder.root
    }

    private fun picked(font: ByteArray): Uri {
        File(folder.root, "font").writeBytes(font)
        return "content://org.example.files/font".toUri()
    }

    private fun stored() = fontDirectory(app).list().orEmpty().toList()

    @Test
    fun `an open book serves an imported font and nothing else of the app`() =
        runBlocking {
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 1, cover = null))
            val book = checkNotNull(EpubOpener(app).open("content://org.example.files/book.epub".toUri()))
            val font = checkNotNull(store.import(picked(otf)))
            assertEquals(listOf(font.file), stored())
            File(app.filesDir, "secret").writeText("secret")

            assertArrayEquals(otf, book.get(servedFontUrl(font.file))?.read()?.getOrElse { error(it.message) })
            listOf("../secret", "%2E%2E%2Fsecret", "gone.ttf").forEach { assertNull(it, book.get(servedFontUrl(it))) }
            book.close()
        }

    @Test
    fun `a file that is no usable font leaves nothing behind`() =
        runBlocking {
            val broken =
                mapOf(
                    "empty" to ByteArray(0),
                    "text" to "not a font".toByteArray(),
                    "collection" to "ttcf".toByteArray() + otf,
                    "only the start" to otf.copyOf(64),
                    "too large" to otf.copyOf(32 * 1024 * 1024),
                )
            broken.forEach { (name, bytes) -> assertNull(name, store.import(picked(bytes))) }
            listOf(SecurityException("revoked"), IllegalArgumentException("gone")).forEach {
                provider.failure = it
                assertNull(store.import(picked(otf)))
            }
            assertTrue(stored().isEmpty())
        }
}
