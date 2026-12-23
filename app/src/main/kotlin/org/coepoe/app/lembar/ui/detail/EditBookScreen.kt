package org.coepoe.app.lembar.ui.detail

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.book.BookEdit
import org.coepoe.app.lembar.cover.BookCover
import org.coepoe.app.lembar.data.BookDetails
import org.coepoe.app.lembar.source.comic.parseIndex
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ShowMessage
import org.coepoe.app.lembar.ui.common.formatIndex

private const val MAX_FIELD_LENGTH = 500

@Composable
fun EditBookScreen(
    onBack: () -> Unit,
    viewModel: EditBookViewModel = hiltViewModel(),
) {
    val details by viewModel.details.collectAsStateWithLifecycle()
    val saveState by viewModel.saveState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Saveable: the process may die while the picker is open.
    var cover by rememberSaveable { mutableStateOf<String?>(null) }
    val pickCover =
        rememberCoverPicker(
            onPicked = { cover = it.toString() },
            onNoPicker = { viewModel.showMessage(R.string.edit_error_no_picker) },
        )

    ShowMessage(
        message = message,
        snackbar = snackbar,
        onShown = {
            // Kept, the rejected image would fail every further save.
            if (message == R.string.edit_error_cover) cover = null
            viewModel.messageShown()
        },
    )
    LaunchedEffect(saveState) { if (saveState == SaveState.SAVED) onBack() }

    Scaffold(
        topBar = { LembarTopBar(stringResource(R.string.edit_title), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        details?.let {
            Column(
                modifier =
                    Modifier
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding()
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BookCover(
                    coverPath = cover ?: it.book.coverPath,
                    contentDescription = stringResource(R.string.cover_of, it.book.title),
                    modifier = Modifier.width(128.dp),
                )
                // A cover picked during a save would be dropped when that save fails.
                OutlinedButton(onClick = pickCover, enabled = saveState == SaveState.EDITING) {
                    Text(stringResource(R.string.edit_pick_cover))
                }
                Fields(it, enabled = saveState == SaveState.EDITING) { edit ->
                    viewModel.save(edit.copy(cover = cover?.toUri()))
                }
            }
        }
    }
}

@Composable
private fun rememberCoverPicker(
    onPicked: (Uri) -> Unit,
    onNoPicker: () -> Unit,
): () -> Unit {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { image -> image?.let(onPicked) }
    return {
        try {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            onNoPicker()
        }
    }
}

/** The fields start from the first [details]; a scan that changes the book meanwhile does not touch what is typed. */
@Composable
private fun Fields(
    details: BookDetails,
    enabled: Boolean,
    onSave: (BookEdit) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(details.book.title) }
    var authors by rememberSaveable { mutableStateOf(details.book.authors.orEmpty()) }
    var series by rememberSaveable { mutableStateOf(details.seriesName.orEmpty()) }
    var number by rememberSaveable { mutableStateOf(details.book.seriesIndex?.let { formatIndex(it) } ?: "") }
    // Indonesian keyboards offer a decimal comma.
    val index = parseIndex(number.trim().replace(',', '.'))
    val numberIsValid = number.isBlank() || index != null

    Field(R.string.edit_field_title, title, isError = title.isBlank()) { title = it }
    Field(R.string.edit_field_authors, authors) { authors = it }
    Field(R.string.edit_field_series, series) { series = it }
    Field(R.string.edit_field_number, number, !numberIsValid, KeyboardType.Decimal) { number = it }
    Text(stringResource(R.string.edit_lock_note))
    Button(
        onClick = { onSave(BookEdit(title, authors, series, index)) },
        enabled = enabled && title.isNotBlank() && numberIsValid,
    ) {
        Text(stringResource(R.string.edit_save))
    }
}

/** [value] is only the start; from then on the field holds the text itself, together with the cursor. */
@Composable
private fun Field(
    label: Int,
    value: String,
    isError: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(value)) }
    OutlinedTextField(
        value = field,
        onValueChange = {
            // Refused whole, cursor included: a longer value from a file keeps its end, and Backspace its place.
            if (it.text.length <= maxOf(MAX_FIELD_LENGTH, field.text.length)) {
                field = it
                onChange(it.text)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        singleLine = true,
    )
}
