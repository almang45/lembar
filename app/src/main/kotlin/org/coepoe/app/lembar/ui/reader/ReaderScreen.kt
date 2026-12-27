package org.coepoe.app.lembar.ui.reader

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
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
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.indexOfFirstWithHref

private enum class OpenSheet { CONTENTS, DISPLAY }

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
    settings: ReaderSettingsViewModel = hiltViewModel(),
    define: DefineViewModel = hiltViewModel(),
) {
    val shownSettings by settings.settings.collectAsStateWithLifecycle()
    ReaderColors(shownSettings?.typography?.theme) {
        ReaderContent(onBack, onOpenSources, viewModel, settings, define, shownSettings)
    }
}

@Composable
private fun ReaderContent(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ReaderViewModel,
    settings: ReaderSettingsViewModel,
    define: DefineViewModel,
    shownSettings: ReaderSettings?,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locator by viewModel.locator.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<OpenSheet?>(null) }
    var chromeWanted by rememberSaveable { mutableStateOf(true) }
    val ready = state as? ReaderState.Ready
    val page = remember(ready) { ShownPage() }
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
                    shownSettings?.let {
                        NovelReader(
                            publication = current.publication,
                            scroll = it.scroll,
                            typography = it.typography,
                            page = page,
                            // Not the collected one, which may still be from before the book was opened again.
                            initialLocator = { viewModel.locator.value },
                            jumps = viewModel.jumps,
                            onLocatorChanged = viewModel::onLocatorChanged,
                            onCenterTap = { chromeWanted = !chromeWanted },
                            // The bars cover the first and last lines of a page.
                            onPageTurned = { chromeWanted = false },
                            onAccessLost = viewModel::onAccessLost,
                            onDefine = define::define,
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
                ReaderBottomBar(ready?.publication, locator, hasPanel, onOpen = { sheet = it })
            }
            if (ready != null && shownSettings != null) {
                when (sheet) {
                    OpenSheet.CONTENTS -> {
                        ContentsSheet(
                            contents = ready.contents,
                            chapter = locator?.let { ready.publication.chapterOf(it) },
                            page = page,
                            theme = shownSettings.typography.theme,
                            onJump = {
                                sheet = null
                                // The bars would cover the place.
                                chromeWanted = false
                                viewModel.jumpTo(it)
                            },
                            onDismiss = { sheet = null },
                        )
                    }

                    OpenSheet.DISPLAY -> {
                        if (hasPanel) ReaderPanel(shownSettings, settings, onDismiss = { sheet = null })
                    }

                    null -> {}
                }
            }
            DefineSheet(define, shownSettings?.typography?.theme ?: ReaderTheme.LIGHT)
        }
    }
}

@Composable
private fun ReaderBottomBar(
    publication: Publication?,
    locator: Locator?,
    hasPanel: Boolean,
    onOpen: (OpenSheet) -> Unit,
) {
    // The chapters are looked through one by one.
    val chapter = remember(publication, locator?.href) { locator?.let { publication?.chapterOf(it) } }
    val progression = locator?.locations?.totalProgression
    BottomAppBar {
        Text(
            LocalResources.current.progressText(progression, chapter, publication?.readingOrder.orEmpty().size),
            Modifier.weight(1f).padding(horizontal = 16.dp),
        )
        TextButton(onClick = { onOpen(OpenSheet.CONTENTS) }) { Text(stringResource(R.string.reader_contents)) }
        if (hasPanel) {
            TextButton(onClick = { onOpen(OpenSheet.DISPLAY) }) { Text(stringResource(R.string.reader_display)) }
        }
    }
}

private fun Publication.chapterOf(locator: Locator) = readingOrder.indexOfFirstWithHref(locator.href)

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
