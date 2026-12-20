package org.coepoe.app.lembar.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val LembarSeed = Color(0xFF3E4A89)
internal val LembarAccent = Color(0xFFC8873A)

// Fallback for API < 31, where dynamic color is unavailable. Tones are hand-derived from the seed
// (primary) and the accent (tertiary); light tertiary is darkened for contrast on white.
internal val LembarLightColors =
    lightColorScheme(
        primary = LembarSeed,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDEE0FF),
        onPrimaryContainer = Color(0xFF242F6F),
        secondary = Color(0xFF5B5D72),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0E1F9),
        onSecondaryContainer = Color(0xFF434659),
        tertiary = Color(0xFF8B5413),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDCBE),
        onTertiaryContainer = Color(0xFF6D3D00),
        background = Color(0xFFFBF8FF),
        onBackground = Color(0xFF1B1B21),
        surface = Color(0xFFFBF8FF),
        onSurface = Color(0xFF1B1B21),
        surfaceVariant = Color(0xFFE3E1EC),
        onSurfaceVariant = Color(0xFF46464F),
        outline = Color(0xFF777680),
    )

internal val LembarDarkColors =
    darkColorScheme(
        primary = Color(0xFFBAC3FF),
        onPrimary = Color(0xFF0B1858),
        primaryContainer = Color(0xFF3E4A89),
        onPrimaryContainer = Color(0xFFDEE0FF),
        secondary = Color(0xFFC4C5DD),
        onSecondary = Color(0xFF2D2F42),
        secondaryContainer = Color(0xFF434659),
        onSecondaryContainer = Color(0xFFE0E1F9),
        tertiary = LembarAccent,
        onTertiary = Color(0xFF2E1500),
        tertiaryContainer = Color(0xFF6D3D00),
        onTertiaryContainer = Color(0xFFFFDCBE),
        background = Color(0xFF121318),
        onBackground = Color(0xFFE4E1E9),
        surface = Color(0xFF121318),
        onSurface = Color(0xFFE4E1E9),
        surfaceVariant = Color(0xFF46464F),
        onSurfaceVariant = Color(0xFFC7C5D0),
        outline = Color(0xFF91909A),
    )
