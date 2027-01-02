package org.coepoe.app.lembar.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.coepoe.app.lembar.ui.common.ShowMessage

@Composable
fun SettingsScreen(
    onOpenSources: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    ShowMessage(message, snackbar, onShown = { viewModel.messageShown() })

    Scaffold(
        topBar = { LembarTopBar(stringResource(R.string.settings_title), onBack = null) },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(
                modifier = Modifier.clickable(onClick = onOpenSources),
                supportingContent = { Text(stringResource(R.string.settings_sources_hint)) },
            ) { Text(stringResource(R.string.sources_title)) }
            BackupSection(viewModel)
        }
    }
}
