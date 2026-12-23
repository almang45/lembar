package org.coepoe.app.lembar.ui.sources

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.source.LocalFolders

@Composable
fun SourcesScreen(
    onBack: () -> Unit,
    viewModel: SourcesViewModel = hiltViewModel(),
) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Saveable: the process may die while the picker is open.
    var expectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    val picker =
        rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
            if (tree != null) viewModel.onFolderPicked(tree, expectedUri)
        }

    fun pickFolder(source: SourceEntity?) {
        expectedUri = source?.uriOrUrl
        try {
            picker.launch(source?.let { LocalFolders.documentUri(it.uriOrUrl.toUri()) })
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage(R.string.sources_error_no_picker)
        }
    }

    // Grants can be revoked, and folders deleted, while the app is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    message?.let { id ->
        val text = stringResource(id)
        LaunchedEffect(id) {
            snackbar.showSnackbar(text)
            viewModel.messageShown()
        }
    }

    SourcesContent(
        sources = sources,
        snackbar = snackbar,
        onBack = onBack,
        onPickFolder = ::pickFolder,
        onRemove = { viewModel.remove(it) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcesContent(
    sources: List<SourceEntity>?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onPickFolder: (SourceEntity?) -> Unit,
    onRemove: (SourceEntity) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sources_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
            if (sources?.isEmpty() == true) {
                item { Text(stringResource(R.string.sources_empty), Modifier.padding(16.dp)) }
            }
            items(sources.orEmpty(), key = { it.id }) { source ->
                SourceRow(source, onGrantAgain = { onPickFolder(source) }, onRemove = { onRemove(source) })
            }
            item {
                Button(onClick = { onPickFolder(null) }, modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.sources_add))
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    source: SourceEntity,
    onGrantAgain: () -> Unit,
    onRemove: () -> Unit,
) {
    val removeDescription = stringResource(R.string.sources_remove_named, source.name)
    ListItem(
        headlineContent = { Text(source.name) },
        supportingContent = {
            if (source.state == SourceState.OK) {
                Text(stringResource(R.string.sources_status_ok))
            } else {
                Column {
                    Text(stringResource(R.string.sources_status_error), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onGrantAgain) { Text(stringResource(R.string.sources_grant_again)) }
                }
            }
        },
        trailingContent = {
            TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = removeDescription }) {
                Text(stringResource(R.string.sources_remove))
            }
        },
    )
}
