package org.coepoe.app.lembar.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test
import org.readium.r2.navigator.input.Key

class PageTurnsTest {
    @Test
    fun `outer thirds turn the page and the middle does not`() {
        assertEquals(listOf(-1, -1, null, null, 1, 1), listOf(0f, 99f, 101f, 199f, 201f, 300f).map { tapZone(it, 300) })
    }

    @Test
    fun `keys of a keyboard or page turner always turn pages`() {
        val back = listOf(Key.ArrowUp, Key.ArrowLeft, Key.PageUp)
        val next = listOf(Key.ArrowDown, Key.ArrowRight, Key.PageDown, Key.Space)
        assertEquals(setOf(-1), back.map { keyTurn(it) }.toSet())
        assertEquals(setOf(1), next.map { keyTurn(it) }.toSet())
        assertEquals(-1, keyTurn(Key.Space, shift = true))
        assertEquals(null, keyTurn(Key.ArrowDown, shift = true))
        assertEquals(null, keyTurn(Key.Enter))
    }

    @Test
    fun `only the keys to the side follow the reading direction`() {
        assertEquals(1, keyTurn(Key.ArrowLeft, rtl = true))
        assertEquals(-1, keyTurn(Key.ArrowRight, rtl = true))
        assertEquals(1, keyTurn(Key.PageDown, rtl = true))
    }

    @Test
    fun `volume and media keys turn pages only when chosen`() {
        val keys = listOf(Key.AudioVolumeUp, Key.MediaTrackPrevious, Key.AudioVolumeDown, Key.MediaTrackNext)
        assertEquals(listOf(-1, -1, 1, 1), keys.map { keyTurn(it, volumeKeys = true) })
        assertEquals(listOf(null, null, null, null), keys.map { keyTurn(it) })
        assertEquals(null, keyTurn(Key.AudioVolumeMute, volumeKeys = true))
    }
}
