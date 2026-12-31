package org.coepoe.app.lembar.ui.reader

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R

@Composable
internal fun ColorFields(
    colors: PageColors,
    onChange: (PageColors) -> Unit,
) {
    ColorField(R.string.reader_color_page, colors.page) { onChange(colors.copy(page = it)) }
    ColorField(R.string.reader_color_text, colors.text) { onChange(colors.copy(text = it)) }
    ColorField(R.string.reader_color_link, colors.link) { onChange(colors.copy(link = it)) }
}

/** Six hexadecimal digits; [onChange] is not called while some are missing. */
@Composable
private fun ColorField(
    @StringRes label: Int,
    @ColorInt color: Int,
    onChange: (Int) -> Unit,
) {
    var hex by rememberSaveable(color) { mutableStateOf(hexOf(color)) }
    OutlinedTextField(
        value = hex,
        onValueChange = { typed ->
            hex = typed.filter { it.isHexDigit() }.take(HEX_DIGITS)
            parseColor(hex)?.takeIf { it != color }?.let(onChange)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        prefix = { Text("#") },
        trailingIcon = {
            Box(
                Modifier
                    .size(24.dp)
                    .background(Color(color), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
            )
        },
        isError = parseColor(hex) == null,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        singleLine = true,
    )
}

@Composable
internal fun FontImporter(viewModel: ReaderSettingsViewModel) {
    val state by viewModel.fontImport.collectAsStateWithLifecycle()
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { font -> font?.let(viewModel::importFont) }
    TextButton(
        onClick = {
            try {
                // Every type: many apps do not know that of a font, and the file itself is checked.
                picker.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                noPicker = true
            }
        },
        enabled = state != FontImport.RUNNING,
    ) { Text(stringResource(R.string.reader_font_import)) }
    val problem =
        when {
            noPicker -> R.string.reader_font_no_picker
            state == FontImport.FAILED -> R.string.reader_font_failed
            else -> return
        }
    Text(
        stringResource(problem),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
    )
}
