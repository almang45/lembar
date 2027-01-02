package org.coepoe.app.lembar.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.FragmentState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.coepoe.app.lembar.font.ImportedFont
import org.coepoe.app.lembar.source.classNames
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.html.cssSelector
import org.readium.r2.shared.publication.indexOfFirstWithHref
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.toUri
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Far more than a loaded page needs to answer. */
internal const val PAGE_TIMEOUT_MS = 300L

private const val LAYOUT_TIMEOUT_MS = 1_000L
private const val FRAME_MS = 16L

/** Up to here, going to the block skips no more than the nearest page can. */
private const val MAX_SCREENS_BELOW_TOP = 0.5

/** Of a chapter: less than a line, unless it is a very long one. */
private const val SAME_PLACE = 0.001

private val TOUCHES = setOf(PointerEventType.Press, PointerEventType.Scroll)

/**
 * The pages of [publication], and the only place that knows Readium's navigator. With [scroll] a chapter scrolls, and
 * a swipe to the side opens the start of the next or previous one; without, Readium turns pages on a swipe. With
 * [tapZones] a tap on the left or right third turns pages in both modes, and so do the keys of a keyboard, and with
 * [volumeKeys] those for volume and media. [onPageTurned] follows. A change of [scroll] or [typography] keeps the
 * place. [initialLocator] is asked only when the navigator is created; null is the beginning. After that, [jumps] are
 * followed. A new [publication], [importedFont] or custom colour needs a new [page], which gets a new navigator.
 * [onLocatorChanged] also gets whether the reader moved, as the pages move by themselves as well.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun NovelReader(
    publication: Publication,
    scroll: Boolean,
    typography: ReaderTypography,
    importedFont: ImportedFont?,
    tapZones: Boolean,
    volumeKeys: Boolean,
    page: ShownPage,
    initialLocator: () -> Locator?,
    jumps: Flow<Locator>,
    onLocatorChanged: (Locator, moved: Boolean) -> Unit,
    onCenterTap: () -> Unit,
    onPageTurned: () -> Unit,
    onAccessLost: () -> Unit,
    onDefine: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fragments = FragmentManager.findFragmentManager(LocalView.current)
    val preferences by rememberUpdatedState(typography.toPreferences(scroll))
    val currentOnLocatorChanged by rememberUpdatedState(onLocatorChanged)
    val currentOnCenterTap by rememberUpdatedState(onCenterTap)
    val currentOnPageTurned by rememberUpdatedState(onPageTurned)
    val currentOnAccessLost by rememberUpdatedState(onAccessLost)

    key(page) {
        val steps = page.steps
        val onTurn = {
            // A key moves the reader like a finger.
            page.onTouched()
            currentOnPageTurned()
        }
        val turner = remember { PageTurner(page, publication, onTurn, { currentOnCenterTap() }) }
        turner.tapZones = tapZones
        turner.volumeKeys = volumeKeys
        val layout = remember { PageLayout(preferences, steps) }
        val selectionMenu = selectionMenu({ page.navigator }, onDefine)
        val listener =
            remember {
                NavigatorListener(page, { currentOnAccessLost() }, { to, moved -> currentOnLocatorChanged(to, moved) })
            }
        // Effects run in composition order: the factory is there before AndroidFragment needs it.
        NavigatorFragments(fragments, listener::onChapterLoads) {
            layout.applied = preferences
            val configuration = navigatorConfiguration(publication, typography, importedFont, selectionMenu)
            navigatorFactory(publication, preferences, initialLocator(), listener, configuration)
        }
        val touch = Modifier.onTouch { page.onTouched() }
        val swipe =
            Modifier.chapterSwipe(
                canPan = { page.navigator?.canPan(it) == true },
                onSwipe = {
                    page.navigator?.let { navigator ->
                        // Also before the page shows, when a touch does not count yet.
                        if (navigator.overflow.value.scroll) page.start = null
                        navigator.swipeChapter(publication, steps, it)
                    }
                },
            )
        AndroidFragment<EpubNavigatorFragment>(
            modifier = modifier.then(swipe).then(touch),
            // Not saveable: a new navigator starts at initialLocator, not at a second copy of the position.
            fragmentState = remember { FragmentState() },
        ) { navigator ->
            navigator.addInputListener(turner)
            navigator.lifecycleScope.launch {
                navigator.currentLocator.collect {
                    steps.onReported(publication.readingOrder.indexOfFirstWithHref(it.href))
                    listener.report(it)
                    if (page.touched && !navigator.overflow.value.scroll) currentOnPageTurned()
                }
            }
            page.navigator = navigator
        }
        LaunchedEffect(page.navigator) { page.navigator?.let { layout.follow(it, page) { preferences } } }
        FollowJumps(jumps, page, publication, steps, listener)
        LaunchedEffect(listener.rested) { if (!page.barsShown || !page.barFocused) page.navigator?.focusPage() }
        UnusedKeys(turner)
    }
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
private fun FollowJumps(
    jumps: Flow<Locator>,
    page: ShownPage,
    publication: Publication,
    steps: ChapterSteps,
    listener: NavigatorListener,
) = LaunchedEffect(page.navigator) {
    val navigator = page.navigator ?: return@LaunchedEffect
    jumps.collect {
        page.start = null
        steps.onJump(publication.readingOrder.indexOfFirstWithHref(it.href))
        navigator.go(it)
        listener.onJump(it)
    }
}

/** Changes how the pages of a navigator look. */
@OptIn(ExperimentalReadiumApi::class)
private class PageLayout(
    var applied: EpubPreferences,
    private val steps: ChapterSteps,
) {
    private var leftPage: Locator? = null

    /** Each of the [preferences], once [navigator] is at the start of [page]. */
    suspend fun follow(
        navigator: EpubNavigatorFragment,
        page: ShownPage,
        preferences: () -> EpubPreferences,
    ) {
        navigator.goToStart(page)
        // One after the other: a change that is cut off would lose the place.
        snapshotFlow(preferences).collect {
            if (it == applied) return@collect
            page.touched = false
            change(navigator, it)
        }
    }

    private suspend fun change(
        navigator: EpubNavigatorFragment,
        preferences: EpubPreferences,
    ) {
        val scroll = preferences.scroll
        val modeChanged = scroll != applied.scroll
        applied = preferences
        if (!modeChanged) {
            leftPage = null
            navigator.changeTypography(preferences)
            return
        }
        val current = navigator.currentLocator.value
        // Back on the page left before, without a move: its number is exact, and a paragraph may start before it.
        val block = if (scroll == true || current.isAt(leftPage)) null else navigator.firstShownBlock()
        if (scroll == true) leftPage = current
        steps.onLayoutChanged()
        navigator.changeMode(preferences, block)
    }
}

@OptIn(ExperimentalReadiumApi::class)
private fun navigatorFactory(
    publication: Publication,
    preferences: EpubPreferences,
    initialLocator: Locator?,
    listener: NavigatorListener,
    configuration: EpubNavigatorFragment.Configuration,
) = EpubNavigatorFactory(publication).createFragmentFactory(
    initialLocator = initialLocator,
    initialPreferences = preferences,
    listener = listener,
    paginationListener = listener,
    configuration = configuration,
)

private fun Modifier.onTouch(action: () -> Unit) =
    pointerInput(Unit) {
        awaitPointerEventScope {
            // The second is of a mouse wheel.
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type in TOUCHES) action()
        }
    }

@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.canPan(direction: Int) = shownPages().any { it.canScrollHorizontally(direction) }

/** shortcut: a place moves a little with the font size, and is then another one; compare text if that bothers. */
internal fun Locator.isAt(other: Locator?): Boolean {
    val here = locations.progression
    val there = other?.locations?.progression
    if (here == null || there == null) return false
    return href == other.href && abs(here - there) < SAME_PLACE
}

/**
 * Where the text at the top of the screen starts. Null when Readium found no such block, or when the page does not
 * answer.
 */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.firstShownBlock(): Locator? {
    if (shownPages().none()) return null
    var block: Locator? = null
    // Joined, not awaited: that would throw when the page closes in the meantime.
    val job =
        lifecycleScope.launch {
            block = firstVisibleElementLocator()?.takeIf { it.isBlockAtTop(::evaluateJavascript) }
        }
    withTimeoutOrNull(PAGE_TIMEOUT_MS) { job.join() }
    return block
}

/**
 * Whether Readium can go to this block without losing the place. Not without text: it takes the start of the chapter
 * for it. Not more than a screen above, as in a chapter without paragraphs. And not far below the top, as Readium looks
 * past a table there.
 */
internal suspend fun Locator.isBlockAtTop(evaluate: suspend (script: String) -> String?): Boolean {
    val selector = locations.cssSelector
    if (selector == null || text.highlight.isNullOrBlank()) return false
    val element = "document.querySelector(${JSONObject.quote(selector)})"
    val screensDown = evaluate("$element.getBoundingClientRect().top / window.innerHeight")?.toDoubleOrNull()
    return screensDown != null && screensDown > -1 && screensDown <= MAX_SCREENS_BELOW_TOP
}

/** Readium lays the chapter out again at the nearest page, which may be past [block]. */
@OptIn(ExperimentalReadiumApi::class)
private suspend fun EpubNavigatorFragment.changeMode(
    preferences: EpubPreferences,
    block: Locator?,
) {
    val progression = currentLocator.value.locations.progression
    val oldPage = shownPages().firstOrNull()
    submitPreferences(preferences)
    if (block == null || oldPage == null) return
    // Readium goes to its own page in the same step in which it drops the old one, so this comes after.
    withTimeoutOrNull(LAYOUT_TIMEOUT_MS) { while (oldPage.isAttachedToWindow) delay(FRAME_MS) } ?: return
    // The progression is for a block that is not found again.
    go(block.copy(locations = block.locations.copy(progression = progression)))
}

/** [by] is 1 for the next chapter and -1 for the previous one, which opens at its last screen when [atEnd]. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.openChapter(
    publication: Publication,
    steps: ChapterSteps,
    by: Int,
    atEnd: Boolean = false,
) {
    // The finger is on the selection, not on the page. Readium answers only after the page has loaded, if ever.
    val selection = lifecycleScope.async { currentSelection() }
    if (withTimeoutOrNull(PAGE_TIMEOUT_MS) { selection.await() } != null) return
    stepChapter(publication, steps, by, atEnd)
}

@OptIn(ExperimentalReadiumApi::class)
internal class NavigatorListener(
    private val page: ShownPage,
    private val onAccessLost: () -> Unit,
    private val onLocatorChanged: (Locator, moved: Boolean) -> Unit,
) : EpubNavigatorFragment.Listener,
    EpubNavigatorFragment.PaginationListener {
    /** Resources that did not load, chapters among them. Filled on a thread of the web view. */
    private val failed = ConcurrentHashMap.newKeySet<Url>()

    /** Grows each time a page has come to rest, also one that shows an error. */
    var rested by mutableIntStateOf(0)
        private set

    private var last: Locator? = null

    /** Whether [last] is from a loaded page. The first one after a load is where that starts, not a move. */
    private var isPlaced = false

    /** The chapter of the error page shown last, until the reader has moved on from it. */
    private var error: Url? = null

    /** The chapter is asked for, again if it failed before. */
    fun onChapterLoads(href: Url) {
        failed -= href
    }

    /** The pages are told to go to [target], which they report once they are there. */
    fun onJump(target: Locator) {
        last = target
        page.touched = false
        isPlaced = false
        error = null
    }

    /**
     * Passes [locator] on, unless it is of the error page that is shown for a chapter that failed. Without a move,
     * such a chapter then also loads at the place of the error page, and not at that of the reader.
     */
    fun report(locator: Locator): Boolean {
        val isError = locator.href in failed
        val moved = !isError && isMove(locator)
        if (!isError) last = locator
        error = locator.href.takeIf { isError || (it == error && !moved) }
        if (error == null) onLocatorChanged(locator, moved)
        return error == null
    }

    private fun isMove(locator: Locator): Boolean {
        val before = last ?: return false
        // Another chapter never comes by itself, but the button for it is no touch of the page.
        return locator.href != before.href || (isPlaced && page.touched && locator != before)
    }

    /** Also after a jump that did not move the page, which the flow of locators leaves out as nothing new. */
    override fun onPageChanged(
        pageIndex: Int,
        totalPages: Int,
        locator: Locator,
    ) {
        rested++
        if (report(locator)) page.settled++
        isPlaced = locator.href !in failed
    }

    /** Called on a thread of the web view. */
    override fun onResourceLoadFailed(
        href: Url,
        error: ReadError,
    ) {
        Timber.w("cannot load a part of the book: %s", error.classNames())
        failed += href
        // Not every Access error: an IO error may pass, and a remote image fails with one, as books stay offline.
        val cause = (error as? ReadError.Access)?.cause
        if (cause is ContentResolverError.Forbidden || cause is ContentResolverError.FileNotFound) onAccessLost()
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        // Only after a tap, see TappedLinksClient.
        page.externalLink = url.toUri().takeIf { it.isWebLink() }
    }
}

/**
 * Runs the activity's `super.onCreate` in [create] and drops the navigators it restores after a rotation or process
 * death. They have no empty constructor and their book is not open yet, so without the dummy factory the restore
 * crashes, and a dummy that stays crashes on resume. [NovelReader] adds a new one.
 */
fun FragmentManager.onCreateWithoutNavigators(create: () -> Unit) {
    fragmentFactory = EpubNavigatorFragment.createDummyFactory()
    create()
    val restored = fragments.filterIsInstance<EpubNavigatorFragment>()
    if (restored.isNotEmpty()) commitNow(allowStateLoss = true) { restored.forEach(::remove) }
}
