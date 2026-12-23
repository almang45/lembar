package org.coepoe.app.lembar.source

import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import java.io.IOException

class ZipContentTest {
    private fun read(error: ReadError) = Try.failure(error).orNullIfDamaged("cover")

    @Test
    fun `damaged entry is absent, unreadable file is an error`() {
        assertNull(read(ReadError.Decoding(DebugError("bad deflate data"))))
        assertNull(read(ReadError.UnsupportedOperation(DebugError("too large"))))
        assertThrows(IOException::class.java) { read(ReadError.Access(ContentResolverError.IO(IOException()))) }
        assertThrows(IOException::class.java) { read(ReadError.OutOfMemory(OutOfMemoryError())) }
    }
}
