package org.coepoe.app.lembar.ui.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.font.ImportedFont

private val FONT_SIZES = 50..300 step 10
private val MARGINS = 0..400 step 50
private val LINE_HEIGHTS = 100..250 step 10

@Composable
internal fun ReaderPanel(
    settings: ReaderSettings,
    viewModel: ReaderSettingsViewModel,
    onDismiss: () -> Unit,
) {
    ReaderSheet(onDismiss) {
        TwoChoices(
            selected = settings.scroll,
            labels = listOf(true to R.string.reader_mode_scroll, false to R.string.reader_mode_pages),
            onSelect = viewModel::setScroll,
        )
        SwitchRow(R.string.reader_tap_zones, settings.tapZones, onChange = viewModel::setTapZones)
        SwitchRow(R.string.reader_volume_keys, settings.volumeKeys, onChange = viewModel::setVolumeKeys)
        SwitchRow(R.string.reader_typography_book_only, settings.ofBook != null, onChange = viewModel::setBookOnly)
        TypographyControls(settings.typography, viewModel::setTypography, settings.importedFont) {
            FontImporter(viewModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSheet(
    onDismiss: () -> Unit,
    // Not for a lazy list, which scrolls by itself.
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val lightBars = !MaterialTheme.colorScheme.surface.isDark
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Its own guess is dark icons for grey text, also on black.
        properties =
            ModalBottomSheetProperties(
                isAppearanceLightStatusBars = lightBars,
                isAppearanceLightNavigationBars = lightBars,
            ),
    ) {
        Column(
            modifier = (if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun TypographyControls(
    typography: ReaderTypography,
    onChange: (ReaderTypography) -> Unit,
    importedFont: ImportedFont?,
    fontImporter: @Composable () -> Unit,
) {
    val ownStyles = !typography.publisherStyles
    Chips(R.string.reader_theme, ReaderTheme.entries, typography.theme, { it.label() }) {
        onChange(typography.copy(theme = it))
    }
    if (typography.theme == ReaderTheme.CUSTOM) {
        ColorFields(typography.colors) { onChange(typography.copy(colors = it)) }
    }
    val fonts = ReaderFont.entries.filter { it != ReaderFont.IMPORTED || importedFont != null }
    Chips(R.string.reader_font, fonts, typography.font, { it.label(importedFont) }) {
        onChange(typography.copy(font = it))
    }
    fontImporter()
    Stepper(R.string.reader_font_size, typography.fontSize, FONT_SIZES) { onChange(typography.copy(fontSize = it)) }
    Stepper(R.string.reader_margins, typography.margins, MARGINS) { onChange(typography.copy(margins = it)) }
    SwitchRow(R.string.reader_publisher_styles, typography.publisherStyles) {
        onChange(typography.copy(publisherStyles = it))
    }
    if (typography.publisherStyles) {
        Text(stringResource(R.string.reader_publisher_styles_hint), style = MaterialTheme.typography.bodySmall)
    }
    Stepper(R.string.reader_line_height, typography.lineHeight, LINE_HEIGHTS, ownStyles) {
        onChange(typography.copy(lineHeight = it))
    }
    TwoChoices(
        selected = typography.justify,
        labels = listOf(false to R.string.reader_align_start, true to R.string.reader_align_justify),
        enabled = ownStyles,
        onSelect = { onChange(typography.copy(justify = it)) },
    )
    SwitchRow(R.string.reader_hyphens, typography.hyphens, enabled = ownStyles) {
        onChange(typography.copy(hyphens = it))
    }
}

@Composable
private fun ReaderTheme.label() =
    when (this) {
        ReaderTheme.LIGHT -> stringResource(R.string.reader_theme_light)
        ReaderTheme.SEPIA -> stringResource(R.string.reader_theme_sepia)
        ReaderTheme.DARK -> stringResource(R.string.reader_theme_dark)
        ReaderTheme.OLED -> "OLED"
        ReaderTheme.GREY_ON_BLACK -> stringResource(R.string.reader_theme_grey_on_black)
        ReaderTheme.CUSTOM -> stringResource(R.string.reader_theme_custom)
    }

@Composable
private fun ReaderFont.label(imported: ImportedFont?) =
    when (this) {
        ReaderFont.LITERATA -> "Literata"
        ReaderFont.SANS_SERIF -> stringResource(R.string.reader_font_sans_serif)
        ReaderFont.OPEN_DYSLEXIC -> "OpenDyslexic"
        ReaderFont.JETBRAINS_MONO -> "JetBrains Mono"
        ReaderFont.IMPORTED -> imported?.name.orEmpty()
        ReaderFont.BOOK -> stringResource(R.string.reader_font_book)
    }

@Composable
private fun <T> Chips(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(stringResource(title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                leadingIcon = if (option == selected) ({ CheckIcon() }) else null,
            )
        }
    }
}

/** The colour alone is hard to tell apart in some themes. */
@Composable
private fun CheckIcon() =
    Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(FilterChipDefaults.IconSize))

@Composable
private fun Stepper(
    @StringRes label: Int,
    percent: Int,
    range: IntProgression,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    val name = stringResource(label)
    val decrease = stringResource(R.string.reader_decrease, name)
    val increase = stringResource(R.string.reader_increase, name)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        TextButton(
            onClick = { onChange(percent - range.step) },
            enabled = enabled && percent > range.first,
            modifier = Modifier.semantics { contentDescription = decrease },
        ) { Text("−") }
        Text(
            stringResource(R.string.reader_progress, percent),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        TextButton(
            onClick = { onChange(percent + range.step) },
            enabled = enabled && percent < range.last,
            modifier = Modifier.semantics { contentDescription = increase },
        ) { Text("+") }
    }
}

@Composable
private fun SwitchRow(
    @StringRes label: Int,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun TwoChoices(
    selected: Boolean,
    labels: List<Pair<Boolean, Int>>,
    enabled: Boolean = true,
    onSelect: (Boolean) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                enabled = enabled,
            ) { Text(stringResource(label)) }
        }
    }
}
