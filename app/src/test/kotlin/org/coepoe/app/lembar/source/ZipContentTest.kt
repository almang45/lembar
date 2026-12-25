package org.coepoe.app.lembar.source

import androidx.core.net.toUri
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.epub.METADATA
import org.coepoe.app.lembar.epub.epub
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.use
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class ZipContentTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun read(error: ReadError) = Try.failure(error).orNullIfDamaged("cover")

    @Test
    fun `damaged entry is absent, unreadable file is an error`() {
        assertNull(read(ReadError.Decoding(DebugError("bad deflate data"))))
        assertNull(read(ReadError.UnsupportedOperation(DebugError("too large"))))
        assertThrows(IOException::class.java) { read(ReadError.Access(ContentResolverError.IO(IOException()))) }
        assertThrows(IOException::class.java) { read(ReadError.OutOfMemory(OutOfMemoryError())) }
    }

    @Test
    fun `reading goes on after a failure`() =
        runBlocking {
            val bytes = Random(0).nextBytes(100)
            File(folder.root, "book.epub").writeBytes(bytes)
            val provider = Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files")
            provider.root = folder.root
            val resolver = RuntimeEnvironment.getApplication().contentResolver

            UncachedContent("content://org.example.files/book.epub".toUri(), resolver).use { content ->
                suspend fun read(range: IntRange) = content.read(range.first.toLong()..range.last.toLong()).getOrNull()
                assertArrayEquals(bytes.sliceArray(0..9), read(0..9))

                // The stream breaks, the file is fine.
                provider.opened.forEach { it.close() }
                assertArrayEquals(bytes.sliceArray(10..19), read(10..19))

                provider.opened.forEach { it.close() }
                provider.failure = IllegalArgumentException("Missing file")
                assertNull(read(20..29))
                assertNull(content.length().getOrNull())
                provider.failure = null
                assertEquals(100L, content.length().getOrNull())
                assertArrayEquals(bytes.sliceArray(20..29), read(20..29))
            }
        }

    @Test
    fun `document that vanishes after opening is not found, not damaged`() =
        runBlocking {
            // Over 5 MiB: Readium keeps a smaller file in memory.
            val cover = Random(0).nextBytes(6 * 1024 * 1024)
            File(folder.root, "book.epub").writeBytes(epub(METADATA, chapters = 1, cover = cover))
            val provider = Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files")
            provider.root = folder.root
            val resolver = RuntimeEnvironment.getApplication().contentResolver

            listOf(IllegalArgumentException("Missing file"), FileNotFoundException("gone")).forEach { failure ->
                provider.failure = null
                UncachedContent("content://org.example.files/book.epub".toUri(), resolver).use { content ->
                    val archive = checkNotNull(BoundedZipOpener().sniffOpen(content).getOrNull()).container
                    provider.failure = failure
                    val chapter = checkNotNull(archive[checkNotNull(Url("chapter_00001.xhtml"))])

                    val error = chapter.read().failureOrNull()
                    assertTrue(
                        "$failure: ${error?.classNames()}",
                        (error as? ReadError.Access)?.cause is ContentResolverError.FileNotFound,
                    )
                }
            }
        }
}
