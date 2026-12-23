package org.coepoe.app.lembar.cover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

private const val IDENTITY = "source-a:dir/book.epub"

@RunWith(RobolectricTestRunner::class)
// Legacy graphics "decodes" any bytes and writes no real WebP.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverStoreTest {
    private val directory = File(RuntimeEnvironment.getApplication().filesDir, "thumbs")
    private val store = CoverStore(RuntimeEnvironment.getApplication())

    @Test
    fun `large cover becomes a small webp`() {
        val file = File(checkNotNull(save(jpeg(5000, 7500))))

        val bytes = file.readBytes()
        assertEquals("RIFF" to "WEBP", String(bytes, 0, 4) to String(bytes, 8, 4))
        assertTrue("lossy", "VP8 " in String(bytes, Charsets.ISO_8859_1))
        assertEquals(480 to 720, size(file))
        assertTrue("${bytes.size} bytes", bytes.size < 100_000)
        assertEquals(listOf(file), directory.listFiles()?.toList())
    }

    @Test
    fun `large cover is never decoded at full size`() {
        val options = BitmapFactory.Options()
        decodeThumbnail(jpeg(5000, 7500), options)

        // BitmapFactory reports the size it decoded to: 2 MB instead of 150 MB.
        assertEquals(625 to 938, options.outWidth to options.outHeight)
    }

    @Test
    fun `thumbnail fits the box and is never enlarged`() {
        fun thumbnail(
            width: Int,
            height: Int,
        ) = decodeThumbnail(jpeg(width, height))?.run { this.width to this.height }

        assertEquals(480 to 240, thumbnail(1000, 500))
        assertEquals(26 to 960, thumbnail(800, 30_000))
        assertEquals(100 to 150, thumbnail(100, 150))
    }

    @Test
    fun `new cover replaces the old one of the same book only`() {
        val first = save(jpeg(20, 30))
        val other = save(jpeg(20, 30), identity = "epub:other")
        val second = save(jpeg(40, 60))

        assertEquals(first, second)
        assertNotEquals(first, other)
        assertEquals(40 to 60, size(File(checkNotNull(second))))
        assertEquals(2, directory.list()?.size)
    }

    @Test
    fun `missing or undecodable cover is null and keeps the stored one`() {
        val stored = File(checkNotNull(save(jpeg(20, 30))))
        val before = stored.readBytes()

        assertNull(save(null))
        assertNull(save(ByteArray(0)))
        assertNull(save("not an image".toByteArray()))
        assertArrayEquals(before, stored.readBytes())
    }

    @Test
    fun `failed write throws, keeps the stored cover and leaves no partial file`() {
        val stored = File(checkNotNull(save(jpeg(20, 30))))
        val before = stored.readBytes()
        // A directory in the way of the temporary file makes opening it fail on every platform.
        val temporary = File(directory, "${stored.nameWithoutExtension}.tmp").apply { mkdir() }

        assertThrows(IOException::class.java) { save(jpeg(40, 60)) }
        assertArrayEquals(before, stored.readBytes())
        assertTrue(!temporary.exists())
    }

    @Test
    fun `delete removes the cover of that book only`() {
        save(jpeg(20, 30))
        val other = save(jpeg(20, 30), identity = "epub:other")

        runBlocking {
            store.delete(IDENTITY)
            store.delete(IDENTITY)
        }

        assertEquals(listOf(other), directory.listFiles()?.map { it.path })
    }

    private fun save(
        image: ByteArray?,
        identity: String = IDENTITY,
    ) = runBlocking { store.save(identity, image) }

    private fun size(file: File) = BitmapFactory.decodeFile(file.path).run { width to height }

    private fun jpeg(
        width: Int,
        height: Int,
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565).apply { eraseColor(Color.BLUE) }
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            .toByteArray()
            .also { bitmap.recycle() }
    }
}
