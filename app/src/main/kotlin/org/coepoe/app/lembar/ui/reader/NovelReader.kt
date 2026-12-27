package org.coepoe.app.lembar.ui.reader

import android.graphics.Rect
import android.webkit.WebView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.allViews
import androidx.core.view.isVisible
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
import org.coepoe.app.lembar.source.classNames
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.Color
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.KeyEvent
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.html.cssSelector
import org.readium.r2.shared.publication.indexOfFirstWithHref
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import timber.log.Timber
import kotlin.math.abs

/** Far more than a loaded page needs to answer. */
private const val PAGE_TIMEOUT_MS = 300L

private const val LAYOUT_TIMEOUT_MS = 1_000L
private const val FRAME_MS = 16L

/** Up to here, going to the block skips no more than the nearest page can. */
private const val MAX_SCREENS_BELOW_TOP = 0.5

/** Of a chapter: less than a line, unless it is a very long one. */
private const val SAME_PLACE = 0.001

/**
 * Set on the root of every chapter. The wrap is inherited: a long line of "=====" would run into the next page.
 * Not "anywhere", which also squeezes the columns of a table to one letter. The selection is light blue in every
 * theme, and would keep the light text of a dark one.
 */
@OptIn(ExperimentalReadiumApi::class)
private val READIUM_CSS_RS =
    RsProperties(
        selectionTextColor = Color.Hex("#121212"),
        overrides = mapOf("overflow-wrap" to "break-word"),
    )

/** Answers questions about the text that a [NovelReader] shows. */
@OptIn(ExperimentalReadiumApi::class)
@Stable
class ShownPage {
    internal var navigator by mutableStateOf<EpubNavigatorFragment?>(null)

    /** Those of [anchors] that are on the screen or before it; none when the page does not answer. */
    suspend fun passed(anchors: List<String>): Set<String> {
        val shown = navigator?.takeIf { anchors.isNotEmpty() && it.shownPages().any() } ?: return emptySet()
        val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { shown.evaluate(passedAnchors(anchors)) }
        return parseAnchors(json)
    }
}

/**
 * The pages of [publication], and the only place that knows Readium's navigator. With [scroll] a chapter scrolls, and
 * a swipe to the side opens the start of the next or previous one; without, Readium turns pages on a swipe or a tap
 * near the edge, and [onPageTurned] follows. A change of [scroll] or [typography] keeps the place. [initialLocator] is
 * asked only when the navigator is created; null is the beginning. After that, [jumps] are followed. A new
 * [publication] needs a new [page].
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun NovelReader(
    publication: Publication,
    scroll: Boolean,
    typography: ReaderTypography,
    page: ShownPage,
    initialLocator: () -> Locator?,
    jumps: Flow<Locator>,
    onLocatorChanged: (Locator) -> Unit,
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

    key(publication) {
        val steps = remember { ChapterSteps() }
        val layout = remember { PageLayout(preferences, steps) }
        val selectionMenu = selectionMenu({ page.navigator }, onDefine)
        // Effects run in composition order: the factory is there before AndroidFragment needs it.
        NavigatorFragments(fragments) {
            layout.applied = preferences
            navigatorFactory(publication, preferences, initialLocator(), selectionMenu) { currentOnAccessLost() }
        }
        // Since the last layout: the locator also changes when a chapter has loaded, which turns no page.
        var touched by remember { mutableStateOf(false) }
        val touch = Modifier.onTouch { if (page.navigator?.shownPages()?.any() == true) touched = true }
        val swipe =
            Modifier.chapterSwipe(
                canPan = { page.navigator?.canPan(it) == true },
                onSwipe = { direction ->
                    // Pages, also those of a fixed layout, are turned by Readium itself.
                    page.navigator
                        ?.takeIf { it.overflow.value.scroll }
                        ?.run { lifecycleScope.launch { openChapter(publication, steps, direction) } }
                },
            )
        AndroidFragment<EpubNavigatorFragment>(
            modifier = modifier.then(swipe).then(touch),
            // Not saveable: a new navigator starts at initialLocator, not at a second copy of the position.
            fragmentState = remember { FragmentState() },
        ) { navigator ->
            navigator.addInputListener(
                FirstListener(
                    isLoaded = { navigator.shownPages().any() },
                    onTapUnloaded = { currentOnCenterTap() },
                    onKeyPressed = { touched = true },
                ),
            )
            // Before the centre tap, as it consumes the taps on the edges of pages; it ignores them while scrolling.
            navigator.addInputListener(DirectionalNavigationAdapter(navigator))
            navigator.addInputListener(CenterTapListener { currentOnCenterTap() })
            navigator.lifecycleScope.launch {
                navigator.currentLocator.collect {
                    steps.onReported(publication.readingOrder.indexOfFirstWithHref(it.href))
                    currentOnLocatorChanged(it)
                    if (touched && !navigator.overflow.value.scroll) currentOnPageTurned()
                }
            }
            page.navigator = navigator
        }
        LaunchedEffect(page.navigator) {
            val navigator = page.navigator ?: return@LaunchedEffect
            // One after the other: a change that is cut off would lose the place.
            snapshotFlow { preferences }.collect {
                if (it == layout.applied) return@collect
                touched = false
                layout.change(navigator, it)
            }
        }
        FollowJumps(jumps, page, publication, steps)
    }
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
private fun FollowJumps(
    jumps: Flow<Locator>,
    page: ShownPage,
    publication: Publication,
    steps: ChapterSteps,
) = LaunchedEffect(page.navigator) {
    val navigator = page.navigator ?: return@LaunchedEffect
    jumps.collect {
        steps.onJump(publication.readingOrder.indexOfFirstWithHref(it.href))
        navigator.go(it)
    }
}

/** Changes how the pages of a navigator look. */
@OptIn(ExperimentalReadiumApi::class)
private class PageLayout(
    var applied: EpubPreferences,
    private val steps: ChapterSteps,
) {
    private var leftPage: Locator? = null

    suspend fun change(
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
    selectionMenu: SelectionMenu,
    onAccessLost: () -> Unit,
) = EpubNavigatorFactory(publication).createFragmentFactory(
    initialLocator = initialLocator,
    initialPreferences = preferences,
    listener = NavigatorListener(onAccessLost),
    configuration =
        EpubNavigatorFragment
            .Configuration(
                readiumCssRsProperties = READIUM_CSS_RS,
                // ChapterSwipe does it: Readium takes a slanted scroll for a swipe.
                disablePageTurnsWhileScrolling = true,
                // Readium cannot read the selection of a fixed layout, which keeps the menu of the web view.
                selectionActionModeCallback = selectionMenu.takeIf { publication.metadata.layout != Layout.FIXED },
            ).apply { addFonts() },
)

private fun Modifier.onTouch(action: () -> Unit) =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            action()
        }
    }

/** Goes before the listener that turns pages. */
@OptIn(ExperimentalReadiumApi::class)
private class FirstListener(
    private val isLoaded: () -> Boolean,
    private val onTapUnloaded: () -> Unit,
    private val onKeyPressed: () -> Unit,
) : InputListener {
    /** On an edge of a page that has not loaded, Readium would skip the whole chapter. */
    override fun onTap(event: TapEvent): Boolean {
        if (isLoaded()) return false
        onTapUnloaded()
        return true
    }

    override fun onKey(event: KeyEvent): Boolean {
        onKeyPressed()
        return false
    }
}

/** Goes last, and gets the taps that turned no page. */
@OptIn(ExperimentalReadiumApi::class)
private class CenterTapListener(
    private val onCenterTap: () -> Unit,
) : InputListener {
    override fun onTap(event: TapEvent): Boolean {
        onCenterTap()
        return true
    }
}

/** Readium hides a page until it has loaded. The neighbouring chapters are loaded as well, but not on the screen. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.shownPages() =
    view?.allViews.orEmpty().filter { it is WebView && it.isVisible && it.getGlobalVisibleRect(Rect()) }

@OptIn(ExperimentalReadiumApi::class)
private fun EpubNavigatorFragment.canPan(direction: Int) = shownPages().any { it.canScrollHorizontally(direction) }

private fun Locator.isAt(other: Locator?): Boolean {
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
private suspend fun EpubNavigatorFragment.firstShownBlock(): Locator? {
    if (shownPages().none()) return null
    val block =
        lifecycleScope.async {
            firstVisibleElementLocator()?.takeIf { it.isBlockAtTop(::evaluateJavascript) }
        }
    return withTimeoutOrNull(PAGE_TIMEOUT_MS) { block.await() }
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

@OptIn(ExperimentalReadiumApi::class)
private suspend fun EpubNavigatorFragment.openChapter(
    publication: Publication,
    steps: ChapterSteps,
    direction: Int,
) {
    // The finger is on the selection, not on the page. Readium answers only after the page has loaded, if ever.
    val selection = lifecycleScope.async { currentSelection() }
    if (withTimeoutOrNull(PAGE_TIMEOUT_MS) { selection.await() } != null) return
    val by = if (overflow.value.readingProgression == ReadingProgression.RTL) -direction else direction
    val chapters = publication.readingOrder
    steps.step(by, chapters.size)?.let { go(chapters[it]) }
}

@OptIn(ExperimentalReadiumApi::class)
internal class NavigatorListener(
    private val onAccessLost: () -> Unit,
) : EpubNavigatorFragment.Listener {
    /** Called on a thread of the web view. */
    override fun onResourceLoadFailed(
        href: Url,
        error: ReadError,
    ) {
        Timber.w("cannot load a part of the book: %s", error.classNames())
        // Not every Access error: an IO error may pass, and a remote image fails with one, as books stay offline.
        val cause = (error as? ReadError.Access)?.cause
        if (cause is ContentResolverError.Forbidden || cause is ContentResolverError.FileNotFound) onAccessLost()
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        // Not opened: Readium also calls this without a tap, so a book could open the browser and leak the IP address.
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
