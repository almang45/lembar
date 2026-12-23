package org.coepoe.app.lembar.cover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.epub.png
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
import java.nio.ByteBuffer
import java.util.zip.CRC32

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
    fun `cover is turned upright by its EXIF orientation`() {
        // Red on the left half; a quarter turn clockwise brings it to the top.
        val bitmap = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        Canvas(bitmap).drawRect(0f, 0f, 500f, 500f, Paint().apply { color = Color.RED })
        val image = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()

        val thumbnail = checkNotNull(decodeThumbnail(withOrientation(image, 6)))

        assertEquals(480 to 960, thumbnail.width to thumbnail.height)
        assertTrue(Color.red(thumbnail.getPixel(240, 100)) > 200)
        assertTrue(Color.blue(thumbnail.getPixel(240, 860)) > 200)
    }

    @Test
    fun `damaged EXIF length does not cost the cover`() {
        val image = png(size = 20)
        // An eXIf chunk that claims 2 GB, in front of the closing IEND chunk of 12 bytes.
        val chunk = byteArrayOf(0x7F, -1, -1, -1) + "eXIf".toByteArray()
        val damaged = image.copyOfRange(0, image.size - 12) + chunk + image.copyOfRange(image.size - 12, image.size)

        assertEquals(20 to 3, decodeThumbnail(damaged)?.run { width to height })
    }

    @Test
    fun `deeply chained EXIF directories do not cost the cover`() {
        val image = png(size = 20)
        val directories = 100_000
        // Each directory: one entry with an unknown tag, then the offset of the next directory.
        val exif =
            ByteBuffer
                .allocate(8 + directories * 18)
                .put("MM".toByteArray())
                .putShort(42)
                .putInt(8)
        repeat(directories) { exif.putShort(1).put(ByteArray(12)).putInt(exif.position() + 4) }
        val typeAndData = "eXIf".toByteArray() + exif.array()
        val checksum = CRC32().apply { update(typeAndData) }.value.toInt()
        val chunk =
            ByteBuffer
                .allocate(typeAndData.size + 8)
                .putInt(exif.capacity())
                .put(typeAndData)
                .putInt(checksum)
                .array()
        val chained = image.copyOfRange(0, image.size - 12) + chunk + image.copyOfRange(image.size - 12, image.size)

        assertEquals(20 to 3, decodeThumbnail(chained)?.run { width to height })
    }

    /** Puts a minimal EXIF segment, holding the orientation only, behind the JPEG start marker. */
    private fun withOrientation(
        jpeg: ByteArray,
        orientation: Int,
    ): ByteArray {
        val tiff =
            byteArrayOf(0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1) +
                byteArrayOf(0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0) + ByteArray(4)
        val body = "Exif".toByteArray() + ByteArray(2) + tiff
        val header = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (body.size + 2).toByte())
        return jpeg.copyOfRange(0, 2) + header + body + jpeg.copyOfRange(2, jpeg.size)
    }

    @Test
    fun `path changes with the image and the book only`() {
        val first = save(jpeg(20, 30))
        val other = save(jpeg(20, 30), identity = "epub:other")
        val second = save(jpeg(40, 60))

        assertEquals(first, save(jpeg(20, 30)))
        assertEquals(3, setOf(first, other, second).size)
        assertEquals(40 to 60, size(File(checkNotNull(second))))
        assertEquals(3, directory.list()?.size)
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

        assertThrows(IOException::class.java) { save(jpeg(20, 30)) }
        assertArrayEquals(before, stored.readBytes())
        assertTrue(!temporary.exists())
    }

    @Test
    fun `delete removes that cover only`() {
        val path = checkNotNull(save(jpeg(20, 30)))
        val other = save(jpeg(20, 30), identity = "epub:other")

        runBlocking {
            store.delete(path)
            store.delete(path)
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
