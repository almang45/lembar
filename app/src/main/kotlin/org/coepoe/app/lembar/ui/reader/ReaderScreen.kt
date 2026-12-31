package org.coepoe.app.lembar.ui.reader

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.common.LembarTopBar
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.indexOfFirstWithHref
import org.readium.r2.shared.publication.services.search.isSearchable

private enum class OpenSheet { CONTENTS, SEARCH, DISPLAY }

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
    settings: ReaderSettingsViewModel = hiltViewModel(),
    define: DefineViewModel = hiltViewModel(),
    bookmarks: BookmarksViewModel = hiltViewModel(),
    search: SearchViewModel = hiltViewModel(),
) {
    val shownSettings by settings.settings.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { viewModel.onPause() }
    }
    ReaderColors(shownSettings?.typography?.theme) {
        ReaderContent(onBack, onOpenSources, viewModel, settings, define, bookmarks, search, shownSettings)
    }
}

@Composable
private fun ReaderContent(
    onBack: () -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ReaderViewModel,
    settings: ReaderSettingsViewModel,
    define: DefineViewModel,
    bookmarks: BookmarksViewModel,
    search: SearchViewModel,
    shownSettings: ReaderSettings?,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locator by viewModel.locator.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<OpenSheet?>(null) }
    var chromeWanted by rememberSaveable { mutableStateOf(true) }
    val ready = state as? ReaderState.Ready
    val page = remember(ready) { ShownPage() }
    val highlight by search.shown.collectAsStateWithLifecycle()
    // Without pages there is nothing to tap that would bring the chrome back.
    val chromeVisible = chromeWanted || ready == null
    page.barsShown = chromeVisible

    if (!chromeVisible) HideSystemBars()
    LaunchedEffect(page.navigator, highlight) { page.highlight(highlight) }
    LaunchedEffect(page.barsAsked) { if (page.barsAsked) chromeWanted = true }

    Surface(Modifier.fillMaxSize().keepScreenOn()) {
        Box {
            ReaderPages(
                state = state,
                settings = shownSettings,
                viewModel = viewModel,
                page = page,
                onOpenSources = onOpenSources,
                onCenterTap = { chromeWanted = !chromeWanted },
                // The bars cover the first and last lines of a page.
                onPageTurned = { chromeWanted = false },
                onDefine = define::define,
            )
            ReaderBars(
                visible = chromeVisible,
                title = viewModel.title,
                onBack = onBack,
                book = ready,
                locator = locator,
                bookmarks = bookmarks,
                page = page,
                onEntryChanged = viewModel::onEntryChanged,
                onOpen = { sheet = it },
            )
            if (ready != null && shownSettings != null) {
                ReaderSheets(
                    open = sheet,
                    book = ready,
                    locator = locator,
                    bookmarks = bookmarks,
                    search = search,
                    page = page,
                    shownSettings = shownSettings,
                    settings = settings,
                    onJump = {
                        sheet = null
                        // The bars would cover the place.
                        chromeWanted = false
                        search.onJump(it)
                        viewModel.jumpTo(it)
                    },
                    onDismiss = { sheet = null },
                )
            }
            page.externalLink?.let { ExternalLinkDialog(it, onDismiss = { page.externalLink = null }) }
            DefineSheet(define, shownSettings?.typography?.theme ?: ReaderTheme.LIGHT)
        }
    }
}

@Composable
private fun BoxScope.ReaderPages(
    state: ReaderState,
    settings: ReaderSettings?,
    viewModel: ReaderViewModel,
    page: ShownPage,
    onOpenSources: () -> Unit,
    onCenterTap: () -> Unit,
    onPageTurned: () -> Unit,
    onDefine: (String) -> Unit,
) {
    when (state) {
        ReaderState.Opening -> {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        ReaderState.Failed -> {
            OpenError(onOpenSources, Modifier.align(Alignment.Center))
        }

        is ReaderState.Ready -> {
            settings?.let {
                NovelReader(
                    publication = state.publication,
                    scroll = it.scroll,
                    typography = it.typography,
                    tapZones = it.tapZones,
                    volumeKeys = it.volumeKeys,
                    page = page,
                    // Not the collected one, which may still be from before the book was opened again.
                    initialLocator = { viewModel.locator.value },
                    jumps = viewModel.jumps,
                    onLocatorChanged = viewModel::onLocatorChanged,
                    onCenterTap = onCenterTap,
                    onPageTurned = onPageTurned,
                    onAccessLost = viewModel::onAccessLost,
                    onDefine = onDefine,
                    // Readium itself only keeps clear of a cutout at the top and bottom.
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                )
            }
        }
    }
}

/** Over the pages; the bottom one only when there are any. */
@OptIn(ExperimentalReadiumApi::class)
@Composable
private fun BoxScope.ReaderBars(
    visible: Boolean,
    title: String,
    onBack: () -> Unit,
    book: ReaderState.Ready?,
    locator: Locator?,
    bookmarks: BookmarksViewModel,
    page: ShownPage,
    onEntryChanged: (TocPosition?) -> Unit,
    onOpen: (OpenSheet) -> Unit,
) {
    // The files are looked through one by one.
    val file = remember(book, locator?.href) { locator?.let { book?.publication?.chapterOf(it) } }
    // Also while the bars are hidden, as it is stored. Not from the file alone, as one can hold many chapters.
    val entry by produceState<TocPosition?>(null, book, file, page.settled) {
        if (book == null || file == null) return@produceState
        value = page.currentEntry(book.contents, file)?.let(book.contents::positionOf)
        onEntryChanged(value)
    }
    // The first button in the order of Tab, which would not come to one before it.
    val back = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    Box(Modifier.matchParentSize().onFocusChanged { page.barFocused = it.hasFocus }) {
        AnimatedVisibility(
            visible,
            Modifier.align(Alignment.TopCenter).onSizeChanged { page.topBar = it.height },
        ) {
            LembarTopBar(title, onBack, back) {
                if (book?.publication?.isSearchable == true) {
                    IconButton(onClick = { onOpen(OpenSheet.SEARCH) }) {
                        Icon(painterResource(R.drawable.ic_search), stringResource(R.string.reader_search))
                    }
                }
                if (book != null) locator?.let { BookmarkButton(bookmarks, it, page) }
            }
            LaunchedEffect(page.barsAsked) {
                if (!page.barsAsked) return@LaunchedEffect
                // Buttons take no focus in touch mode, which Escape does not end.
                inputMode.requestInputMode(InputMode.Keyboard)
                back.requestFocus()
                page.barsAsked = false
            }
        }
        AnimatedVisibility(
            visible && book != null,
            Modifier.align(Alignment.BottomCenter).onSizeChanged { page.bottomBar = it.height },
        ) {
            book?.let { ReaderBottomBar(it, locator, entry, page, onOpen) }
        }
    }
}

@Composable
private fun ReaderSheets(
    open: OpenSheet?,
    book: ReaderState.Ready,
    locator: Locator?,
    bookmarks: BookmarksViewModel,
    search: SearchViewModel,
    page: ShownPage,
    shownSettings: ReaderSettings,
    settings: ReaderSettingsViewModel,
    onJump: (Locator) -> Unit,
    onDismiss: () -> Unit,
) {
    when (open) {
        OpenSheet.CONTENTS -> {
            ContentsSheet(
                contents = book.contents,
                bookmarks = bookmarks,
                chapter = locator?.let { book.publication.chapterOf(it) },
                page = page,
                theme = shownSettings.typography.theme,
                onJump = onJump,
                onDismiss = onDismiss,
            )
        }

        OpenSheet.SEARCH -> {
            SearchSheet(
                viewModel = search,
                theme = shownSettings.typography.theme,
                onSearch = { search.search(book.publication, it) },
                onJump = onJump,
                onDismiss = onDismiss,
            )
        }

        OpenSheet.DISPLAY -> {
            if (book.publication.hasPanel) ReaderPanel(shownSettings, settings, onDismiss)
        }

        null -> {}
    }
}

/** Adds a bookmark at [locator], or removes the one that is there. */
@Composable
private fun BookmarkButton(
    viewModel: BookmarksViewModel,
    locator: Locator,
    page: ShownPage,
) {
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val here = bookmarks.filter { it.locator.isAt(locator) }
    IconButton(
        onClick = {
            if (here.isEmpty()) {
                viewModel.add(locator, page::firstText)
            } else {
                here.forEach { viewModel.remove(it.id) }
            }
        },
    ) {
        if (here.isEmpty()) {
            Icon(painterResource(R.drawable.ic_bookmark), stringResource(R.string.reader_bookmark_add))
        } else {
            Icon(painterResource(R.drawable.ic_bookmark_filled), stringResource(R.string.reader_bookmark_remove))
        }
    }
}

@Composable
private fun ReaderBottomBar(
    book: ReaderState.Ready,
    locator: Locator?,
    entry: TocPosition?,
    page: ShownPage,
    onOpen: (OpenSheet) -> Unit,
) {
    val publication = book.publication
    val progression = locator?.locations?.totalProgression
    val description = LocalResources.current.progressDescription(progression, entry)
    BottomAppBar {
        ChapterButton(publication, page, -1, R.drawable.ic_chapter_previous, R.string.reader_chapter_previous)
        Text(
            LocalResources.current.progressText(progression, entry),
            Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = description },
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
        ChapterButton(publication, page, 1, R.drawable.ic_chapter_next, R.string.reader_chapter_next)
        IconButton(onClick = { onOpen(OpenSheet.CONTENTS) }) {
            Icon(painterResource(R.drawable.ic_contents), stringResource(R.string.reader_contents))
        }
        if (publication.hasPanel) {
            val display = stringResource(R.string.reader_display)
            TextButton(onClick = { onOpen(OpenSheet.DISPLAY) }) {
                Text("Aa", Modifier.clearAndSetSemantics { contentDescription = display })
            }
        }
    }
}

@Composable
private fun ChapterButton(
    publication: Publication,
    page: ShownPage,
    by: Int,
    @DrawableRes icon: Int,
    @StringRes label: Int,
) = IconButton(
    onClick = { page.stepChapter(publication, by) },
    enabled = page.steps.target(by, publication.readingOrder.size) != null,
) { Icon(painterResource(icon), stringResource(label)) }

/** A fixed layout is always shown in pages. */
private val Publication.hasPanel get() = metadata.layout != Layout.FIXED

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
