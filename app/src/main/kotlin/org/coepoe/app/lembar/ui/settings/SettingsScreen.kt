package org.coepoe.app.lembar.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.common.LembarTopBar

@Composable
fun SettingsScreen(
    onOpenSources: () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    Scaffold(
        topBar = { LembarTopBar(stringResource(R.string.settings_title), onBack = null) },
        bottomBar = bottomBar,
    ) { padding ->
        ListItem(
            modifier = Modifier.padding(padding).clickable(onClick = onOpenSources),
            supportingContent = { Text(stringResource(R.string.settings_sources_hint)) },
        ) { Text(stringResource(R.string.sources_title)) }
    }
}
