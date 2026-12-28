package org.coepoe.app.lembar.ui.reader

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VolumeKeysTest {
    @Test
    fun `volume down is the next screen and volume up the previous one`() {
        assertEquals(1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN).turn())
        assertEquals(-1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP).turn())
    }

    @Test
    fun `other keys and a key going up turn nothing`() {
        assertNull(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE).turn())
        assertNull(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN).turn())
    }
}
