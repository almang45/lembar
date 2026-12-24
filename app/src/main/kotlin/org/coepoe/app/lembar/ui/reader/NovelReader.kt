package org.coepoe.app.lembar.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.FragmentState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.source.classNames
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.data.ReadError
import timber.log.Timber

/** Set on the root of every chapter and inherited: a long line of "=====" would run into the next page. */
@OptIn(ExperimentalReadiumApi::class)
private val WRAP_LONG_WORDS = RsProperties(overrides = mapOf("overflow-wrap" to "anywhere"))

/**
 * The pages of [publication], and the only place that knows Readium's navigator. A chapter scrolls, and a
 * swipe to the side opens the next one. [initialLocator] counts only when the navigator is created; null is the
 * beginning.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
fun NovelReader(
    publication: Publication,
    initialLocator: Locator?,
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
                    initialLocator = initialLocator,
                    initialPreferences = EpubPreferences(scroll = true),
                    listener = NavigatorListener(onAccessLost = { currentOnAccessLost() }),
                    configuration = EpubNavigatorFragment.Configuration(readiumCssRsProperties = WRAP_LONG_WORDS),
                )
            onDispose { fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory() }
        }
        AndroidFragment<EpubNavigatorFragment>(
            modifier = modifier,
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
            navigator.lifecycleScope.launch { navigator.currentLocator.collect { currentOnLocatorChanged(it) } }
        }
    }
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
