package org.coepoe.app.lembar.ui.settings

import android.content.ActivityNotFoundException
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.backup.BackupCopy
import org.coepoe.app.lembar.backup.failureMark
import org.coepoe.app.lembar.backup.interruptedMark
import java.io.File
import java.time.LocalDate

@Composable
internal fun BackupSection(viewModel: BackupViewModel) {
    val copies by viewModel.copies.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val unsafe by viewModel.unsafeRestore.collectAsStateWithLifecycle()

    // Saveable: the process may die while a picker is open.
    var savedCopy by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val saver =
        rememberLauncherForActivityResult(CreateDocument("application/zip")) { target ->
            if (target != null) viewModel.save(savedCopy?.let(::File), target)
        }
    val opener = rememberLauncherForActivityResult(OpenDocument()) { source -> chosen = source?.toString() }

    fun <T> ManagedActivityResultLauncher<T, *>.open(input: T) =
        try {
            launch(input)
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage(R.string.reader_font_no_picker)
        }

    fun save(copy: BackupCopy?) {
        savedCopy = copy?.file?.path
        saver.open("lembar-${LocalDate.now()}.zip")
    }

    SectionText(R.string.backup_title, R.string.backup_hint)
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { save(null) }) { Text(stringResource(R.string.backup_create)) }
        // Every type: a provider may not know that of a ZIP file, and the file itself is checked.
        OutlinedButton(onClick = { opener.open(arrayOf("*/*")) }) { Text(stringResource(R.string.backup_restore)) }
    }
    if (copies.isNotEmpty()) SectionText(R.string.backup_copies, R.string.backup_copies_hint)
    copies.forEach { copy ->
        CopyRow(copy, onSave = { save(copy) }, onRestore = { chosen = copy.file.toUri().toString() })
    }

    chosen?.let { source ->
        ReplaceDialog(
            R.string.backup_replace_title,
            R.string.backup_replace_text,
            onReplace = { viewModel.restore(source.toUri()) },
            onDismiss = { chosen = null },
        )
    }
    unsafe?.let { source ->
        ReplaceDialog(
            R.string.backup_damaged_title,
            R.string.backup_damaged_text,
            onReplace = { viewModel.restore(source, evenIfDamaged = true) },
            onDismiss = viewModel::cancelUnsafeRestore,
        )
    }
    // Keeps the user from changing what a restore is about to replace.
    if (running) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = { Text(stringResource(R.string.backup_running)) },
        )
    }
}

@Composable
private fun SectionText(
    @StringRes title: Int,
    @StringRes text: Int,
) {
    Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
        Text(
            stringResource(title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CopyRow(
    copy: BackupCopy,
    onSave: () -> Unit,
    onRestore: () -> Unit,
) {
    val context = LocalContext.current
    val reason =
        stringResource(
            when (copy.reason) {
                BackupCopy.Reason.RESTORE -> R.string.backup_copy_restore
                BackupCopy.Reason.DAMAGED -> R.string.backup_copy_damaged
                BackupCopy.Reason.UPGRADE -> R.string.backup_copy_upgrade
            },
        )
    val time =
        DateUtils.formatDateTime(
            context,
            copy.createdAt,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME,
        )
    ListItem(
        supportingContent = {
            Text(stringResource(R.string.backup_copy_details, time, Formatter.formatShortFileSize(context, copy.size)))
        },
        trailingContent = {
            Row {
                val restore = (R.string.backup_restore to onRestore).takeIf { copy.reason != BackupCopy.Reason.DAMAGED }
                listOfNotNull(R.string.backup_save to onSave, restore).forEach { (label, onClick) ->
                    val action = stringResource(label)
                    val description = stringResource(R.string.backup_named, action, reason, time)
                    TextButton(onClick, Modifier.semantics { contentDescription = description }) { Text(action) }
                }
            }
        },
    ) { Text(reason) }
}

@Composable
private fun ReplaceDialog(
    @StringRes title: Int,
    @StringRes text: Int,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = {
        TextButton(
            onClick = {
                onDismiss()
                onReplace()
            },
        ) { Text(stringResource(R.string.backup_replace)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(text)) },
)

/** What the user does not know yet of a restore that was undone or a backup that was cut off. */
@Composable
internal fun BackupNotices() {
    val context = LocalContext.current
    Notice(failureMark(context), R.string.backup_undone)
    Notice(interruptedMark(context), R.string.backup_interrupted)
}

/** Shown while [mark] exists. */
@Composable
private fun Notice(
    mark: File,
    @StringRes text: Int,
) {
    var shown by remember { mutableStateOf(mark.exists()) }
    if (!shown) return
    val dismiss = {
        mark.delete()
        shown = false
    }
    AlertDialog(
        onDismissRequest = dismiss,
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.ok)) } },
        text = { Text(stringResource(text)) },
    )
}
