package org.coepoe.app.lembar.ui.reader

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ColorInt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import org.coepoe.app.lembar.ui.theme.LembarTheme
import org.readium.r2.navigator.preferences.Theme

private const val DARK_PAGE = 0xFF1C1C1C.toInt()
private const val DARK_TEXT = 0xFFD6D6D6.toInt()
private const val GREY_TEXT = 0xFF9E9E9E.toInt()

/** How much of the text colour is in the bars and the panel, and in the controls on them. */
private const val BAR_TINT = 0.08f
private const val CONTROL_TINT = 0.16f

/** Stored by name: a renamed one is forgotten. [readium] also colours the links and drops the book's own colours. */
enum class ReaderTheme(
    internal val readium: Theme,
    @ColorInt internal val page: Int = readium.backgroundColor,
    @ColorInt internal val text: Int = readium.contentColor,
) {
    LIGHT(Theme.LIGHT),
    SEPIA(Theme.SEPIA),
    DARK(Theme.DARK, DARK_PAGE, DARK_TEXT),
    OLED(Theme.DARK),
    GREY_ON_BLACK(Theme.DARK, text = GREY_TEXT),
    ;

    internal val isDark get() = readium == Theme.DARK
}

/** The colours of the page for everything around it. A null [theme] is not read yet and leaves the app's own. */
@Composable
internal fun ReaderColors(
    theme: ReaderTheme?,
    content: @Composable () -> Unit,
) {
    if (theme != null) SystemBarIcons(theme.isDark)
    LembarTheme(darkTheme = theme?.isDark ?: isSystemInDarkTheme()) {
        val app = MaterialTheme.colorScheme
        MaterialTheme(colorScheme = theme?.let(app::on) ?: app, content = content)
    }
}

internal fun ColorScheme.on(theme: ReaderTheme): ColorScheme {
    val page = Color(theme.page)
    val text = Color(theme.text)
    val bar = lerp(page, text, BAR_TINT)
    return copy(
        background = page,
        onBackground = text,
        surface = page,
        onSurface = text,
        onSurfaceVariant = text,
        surfaceContainerLow = bar,
        surfaceContainer = bar,
        surfaceContainerHighest = lerp(page, text, CONTROL_TINT),
    )
}

/** The rest of the app follows the system again when the reader closes. */
@Composable
private fun SystemBarIcons(onDark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity, onDark) {
        val clear = Color.Transparent.toArgb()
        val style = if (onDark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity.enableEdgeToEdge(style, style)
        onDispose { activity.enableEdgeToEdge() }
    }
}
