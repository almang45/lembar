package org.coepoe.app.lembar.ui.reader

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.readium.r2.shared.publication.Layout
import kotlin.math.roundToInt

private const val PERCENT = 100

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
    settings: ReaderSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locator by viewModel.locator.collectAsStateWithLifecycle()
    val scroll by settings.scroll.collectAsStateWithLifecycle()
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var chromeWanted by rememberSaveable { mutableStateOf(true) }
    val ready = state as? ReaderState.Ready
    // Without pages there is nothing to tap that would bring the chrome back.
    val chromeVisible = chromeWanted || ready == null
    // A fixed layout is always shown in pages.
    val hasPanel = ready != null && ready.publication.metadata.layout != Layout.FIXED

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { viewModel.onPause() }
    }
    if (!chromeVisible) HideSystemBars()

    Surface(Modifier.fillMaxSize()) {
        Box {
            when (val current = state) {
                ReaderState.Opening -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }

                ReaderState.Failed -> {
                    OpenError(onOpenSources, Modifier.align(Alignment.Center))
                }

                is ReaderState.Ready -> {
                    scroll?.let {
                        NovelReader(
                            publication = current.publication,
                            scroll = it,
                            // Not the collected one, which may still be from before the book was opened again.
                            initialLocator = { viewModel.locator.value },
                            onLocatorChanged = viewModel::onLocatorChanged,
                            onCenterTap = { chromeWanted = !chromeWanted },
                            // The bars cover the first and last lines of a page.
                            onPageTurned = { chromeWanted = false },
                            onAccessLost = viewModel::onAccessLost,
                            // Readium itself only keeps clear of a cutout at the top and bottom.
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                        )
                    }
                }
            }
            AnimatedVisibility(chromeVisible, Modifier.align(Alignment.TopCenter)) {
                LembarTopBar(viewModel.title, onBack)
            }
            AnimatedVisibility(
                visible = chromeVisible && ready != null,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReaderBottomBar(locator?.locations?.totalProgression, hasPanel, onOpenPanel = { panelOpen = true })
            }
            scroll?.takeIf { hasPanel && panelOpen }?.let {
                ReaderPanel(it, onScrollChange = settings::setScroll, onDismiss = { panelOpen = false })
            }
        }
    }
}

@Composable
private fun ReaderBottomBar(
    progression: Double?,
    hasPanel: Boolean,
    onOpenPanel: () -> Unit,
) {
    BottomAppBar {
        progression?.let {
            Text(
                stringResource(R.string.reader_progress, (it * PERCENT).roundToInt()),
                Modifier.padding(horizontal = 16.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        if (hasPanel) TextButton(onClick = onOpenPanel) { Text(stringResource(R.string.reader_display)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderPanel(
    scroll: Boolean,
    onScrollChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val modes = listOf(true to R.string.reader_mode_scroll, false to R.string.reader_mode_pages)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
            modes.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = scroll == value,
                    onClick = { onScrollChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                ) { Text(stringResource(label)) }
            }
        }
    }
}

@Composable
private fun OpenError(
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.reader_error))
        Button(onClick = onOpenSources) { Text(stringResource(R.string.reader_open_sources)) }
    }
}

/** Immersive while in the composition; a swipe from the edge shows the bars for a moment. */
@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
