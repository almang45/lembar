package org.coepoe.app.lembar.ui.reader

import android.graphics.Rect
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.allViews
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.FragmentState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.coepoe.app.lembar.source.classNames
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.indexOfFirstWithHref
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import timber.log.Timber

/** Far more than a loaded page needs to answer. */
private const val SELECTION_TIMEOUT_MS = 300L

/**
 * Set on the root of every chapter and inherited: a long line of "=====" would run into the next page.
 * Not "anywhere", which also squeezes the columns of a table to one letter.
 */
@OptIn(ExperimentalReadiumApi::class)
private val WRAP_LONG_WORDS = RsProperties(overrides = mapOf("overflow-wrap" to "break-word"))

/**
 * The pages of [publication], and the only place that knows Readium's navigator. With [scroll] a chapter scrolls, and
 * a swipe to the side opens the start of the next or previous one; without, Readium turns pages on a swipe or a tap
 * near the edge. [initialLocator] is asked only when the navigator is created; null is the beginning.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun NovelReader(
    publication: Publication,
    scroll: Boolean,
    initialLocator: () -> Locator?,
    onLocatorChanged: (Locator) -> Unit,
    onCenterTap: () -> Unit,
    onAccessLost: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fragments = FragmentManager.findFragmentManager(LocalView.current)
    val currentOnLocatorChanged by rememberUpdatedState(onLocatorChanged)
    val currentOnCenterTap by rememberUpdatedState(onCenterTap)
    val currentOnAccessLost by rememberUpdatedState(onAccessLost)

    key(publication) {
        // Effects run in composition order: the factory is there before AndroidFragment needs it.
        DisposableEffect(fragments) {
            fragments.fragmentFactory =
                EpubNavigatorFactory(publication).createFragmentFactory(
                    initialLocator = initialLocator(),
                    initialPreferences = EpubPreferences(scroll = scroll),
                    listener = NavigatorListener(onAccessLost = { currentOnAccessLost() }),
                    configuration =
                        EpubNavigatorFragment.Configuration(
                            readiumCssRsProperties = WRAP_LONG_WORDS,
                            // ChapterSwipe does it: Readium takes a slanted scroll for a swipe.
                            disablePageTurnsWhileScrolling = true,
                        ),
                )
            onDispose { fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory() }
        }
        var currentNavigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
        val steps = remember { ChapterSteps() }
        val swipe =
            Modifier.chapterSwipe(
                canPan = { currentNavigator?.canPan(it) == true },
                onSwipe = { direction ->
                    // Pages, also those of a fixed layout, are turned by Readium itself.
                    currentNavigator
                        ?.takeIf { it.overflow.value.scroll }
                        ?.run { lifecycleScope.launch { openChapter(publication, steps, direction) } }
                },
            )
        AndroidFragment<EpubNavigatorFragment>(
            modifier = modifier.then(swipe),
            // Not saveable: a new navigator starts at initialLocator, not at a second copy of the position.
            fragmentState = remember { FragmentState() },
        ) { navigator ->
            // First, as it consumes the taps on the edges when the book has pages; it ignores them while scrolling.
            navigator.addInputListener(DirectionalNavigationAdapter(navigator))
            navigator.addInputListener(
                object : InputListener {
                    override fun onTap(event: TapEvent): Boolean {
                        currentOnCenterTap()
                        return true
                    }
                },
            )
            navigator.lifecycleScope.launch {
                navigator.currentLocator.collect {
                    steps.onReported(publication.readingOrder.indexOfFirstWithHref(it.href))
                    currentOnLocatorChanged(it)
                }
            }
            currentNavigator = navigator
        }
        // Readium lays the chapter out again at the current locator, and ignores a mode it already has.
        LaunchedEffect(currentNavigator, scroll) {
            currentNavigator?.submitPreferences(EpubPreferences(scroll = scroll))
        }
    }
}

/** The neighbouring chapters are loaded as well, but not on the screen. */
@OptIn(ExperimentalReadiumApi::class)
private fun EpubNavigatorFragment.canPan(direction: Int) =
    view?.allViews.orEmpty().any {
        it is WebView && it.getGlobalVisibleRect(Rect()) && it.canScrollHorizontally(direction)
    }

@OptIn(ExperimentalReadiumApi::class)
private suspend fun EpubNavigatorFragment.openChapter(
    publication: Publication,
    steps: ChapterSteps,
    direction: Int,
) {
    // The finger is on the selection, not on the page. Readium answers only after the page has loaded, if ever.
    val selection = lifecycleScope.async { currentSelection() }
    if (withTimeoutOrNull(SELECTION_TIMEOUT_MS) { selection.await() } != null) return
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
