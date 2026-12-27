package org.coepoe.app.lembar.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.dictionary.DictionaryEntry
import org.coepoe.app.lembar.dictionary.Lookup
import org.coepoe.app.lembar.dictionary.Meaning
import org.coepoe.app.lembar.dictionary.dictionaryWord

@Composable
internal fun DefineSheet(
    viewModel: DefineViewModel,
    theme: ReaderTheme,
) {
    val shown by viewModel.state.collectAsStateWithLifecycle()
    val state = shown ?: return
    val context = LocalContext.current
    ReaderSheet(theme, onDismiss = viewModel::close) {
        if (state.lookup !is Lookup.Found) Title(dictionaryWord(state.selection) ?: state.selection)
        when (val lookup = state.lookup) {
            Lookup.Loading -> {
                CircularProgressIndicator()
            }

            is Lookup.Found -> {
                lookup.entries.forEach { Entry(it) }
                Text(stringResource(R.string.define_source), style = MaterialTheme.typography.bodySmall)
            }

            Lookup.NotFound -> {
                Message(stringResource(R.string.define_not_found))
            }

            Lookup.Failed -> {
                Message(stringResource(R.string.define_failed))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.lookup == Lookup.Failed) {
                Button(onClick = { viewModel.define(state.selection) }) { Text(stringResource(R.string.define_retry)) }
            }
            if (context.canTranslate()) {
                TextButton(onClick = { context.translate(state.selection) }) {
                    Text(stringResource(R.string.selection_translate))
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) =
    Text(
        text,
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )

@Composable
private fun Message(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
private fun Entry(entry: DictionaryEntry) {
    Title(entry.word)
    entry.pronunciation?.let { Text(it) }
    entry.meanings.filter { it.definitions.isNotEmpty() }.forEach { MeaningText(it) }
}

@Composable
private fun MeaningText(meaning: Meaning) {
    meaning.partOfSpeech?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    meaning.definitions.forEachIndexed { index, definition ->
        Text("${index + 1}. ${definition.definition}")
        definition.example?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
        }
    }
}
