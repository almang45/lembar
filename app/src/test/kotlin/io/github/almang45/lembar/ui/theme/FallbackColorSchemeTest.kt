package io.github.almang45.lembar.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class FallbackColorSchemeTest {
    @Test
    fun lightSchemeUsesSeedAsPrimary() {
        assertEquals(LembarSeed, fallbackColorScheme(darkTheme = false).primary)
    }

    @Test
    fun darkSchemeUsesAccentAsTertiaryAndSeedAsPrimaryContainer() {
        val dark = fallbackColorScheme(darkTheme = true)
        assertEquals(LembarAccent, dark.tertiary)
        assertEquals(LembarSeed, dark.primaryContainer)
    }
}
