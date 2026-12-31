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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import kotlinx.serialization.Serializable
import org.coepoe.app.lembar.ui.theme.LembarTheme
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import java.util.Locale
import org.readium.r2.navigator.epub.css.Color as CssColor

private const val DARK_PAGE = 0xFF1C1C1C.toInt()
private const val DARK_TEXT = 0xFFD6D6D6.toInt()
private const val GREY_TEXT = 0xFF9E9E9E.toInt()

/** Where the reader starts from. */
private const val CUSTOM_PAGE = 0xFFE3EDE0.toInt()
private const val CUSTOM_TEXT = 0xFF1F2A1F.toInt()
private const val CUSTOM_LINK = 0xFF1A56A8.toInt()

/** How much of the text colour is in the bars and the panel, and in the controls on them. */
private const val BAR_TINT = 0.08f
private const val CONTROL_TINT = 0.16f

/** Black and white have the same contrast here. */
private const val DARK_LUMINANCE = 0.179f

/** What WCAG asks for text. */
private const val READABLE = 4.5

internal const val HEX_DIGITS = 6
private const val OPAQUE = 0xFF000000.toInt()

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

    /** Of the colours in [ReaderTypography.colors] instead of these. */
    CUSTOM(Theme.LIGHT),
}

/** Those of [ReaderTheme.CUSTOM], opaque. */
@Serializable
data class PageColors(
    @ColorInt val page: Int = CUSTOM_PAGE,
    @ColorInt val text: Int = CUSTOM_TEXT,
    @ColorInt val link: Int = CUSTOM_LINK,
)

@get:ColorInt
internal val ReaderTypography.page get() = if (theme == ReaderTheme.CUSTOM) colors.page else theme.page

@get:ColorInt
internal val ReaderTypography.text get() = if (theme == ReaderTheme.CUSTOM) colors.text else theme.text

internal val ReaderTypography.isDark get() = Color(page).isDark

/** Sepia for a light custom page: in its light theme, Readium leaves text and links to the book. */
internal val ReaderTypography.readiumTheme
    get() =
        when {
            theme != ReaderTheme.CUSTOM -> theme.readium
            isDark -> Theme.DARK
            else -> Theme.SEPIA
        }

/** Whether white is easier to read on it than black. */
internal val Color.isDark get() = luminance() < DARK_LUMINANCE

/** Null when [hex] is not six digits. */
@ColorInt
internal fun parseColor(hex: String): Int? =
    hex.takeIf { it.length == HEX_DIGITS && it.all(Char::isHexDigit) }?.let { it.toInt(radix = 16) or OPAQUE }

internal fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

internal fun hexOf(
    @ColorInt color: Int,
) = "%06X".format(Locale.ROOT, color and OPAQUE.inv())

/** Readium has no setting for the colour of links, only these properties, which it takes for a new navigator. */
@OptIn(ExperimentalReadiumApi::class)
internal fun RsProperties.withColors(typography: ReaderTypography): RsProperties {
    if (typography.theme != ReaderTheme.CUSTOM) return this
    val (page, text, link) = typography.colors
    return copy(
        backgroundColor = CssColor.Int(page),
        textColor = CssColor.Int(text),
        linkColor = CssColor.Int(link),
        visitedColor = CssColor.Int(link),
    )
}

/** The colours of the page for everything around it. A null [typography] is not read yet and leaves the app's own. */
@Composable
internal fun ReaderColors(
    typography: ReaderTypography?,
    content: @Composable () -> Unit,
) {
    if (typography != null) SystemBarIcons(typography.isDark)
    LembarTheme(darkTheme = typography?.isDark ?: isSystemInDarkTheme()) {
        val app = MaterialTheme.colorScheme
        MaterialTheme(colorScheme = typography?.let(app::on) ?: app, content = content)
    }
}

internal fun ColorScheme.on(typography: ReaderTypography): ColorScheme {
    val page = Color(typography.page)
    val isCustom = typography.theme == ReaderTheme.CUSTOM
    // Custom colours that cannot be read must not hide the panel that changes them.
    val text =
        when {
            ColorUtils.calculateContrast(typography.text, typography.page) >= READABLE -> Color(typography.text)
            typography.isDark -> Color.White
            else -> Color.Black
        }
    val bar = lerp(page, text, BAR_TINT)
    return copy(
        // The app's own colour is only sure to be readable on a very light or dark page.
        primary = if (isCustom) text else primary,
        onPrimary = if (isCustom) page else onPrimary,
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
