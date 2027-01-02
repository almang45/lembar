package org.coepoe.app.lembar.ui.reader

import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.os.BundleCompat
import androidx.core.view.allViews
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.fragment.app.FragmentManager
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.Url

/**
 * Lets [fragments] create navigators with [factory], whose pages stay offline and open only tapped links.
 * [onChapterLoads] is called before a page asks for its chapter, also when it did so before.
 */
@Composable
internal fun NavigatorFragments(
    fragments: FragmentManager,
    onChapterLoads: (Url) -> Unit,
    factory: () -> FragmentFactory,
) {
    DisposableEffect(fragments) {
        fragments.fragmentFactory = factory()
        val pages = GuardedPages(onChapterLoads)
        fragments.registerFragmentLifecycleCallbacks(pages, true)
        onDispose {
            fragments.unregisterFragmentLifecycleCallbacks(pages)
            fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        }
    }
}

/** The arguments in which Readium's page fragments, which are internal, have their one or two chapters. */
private val CHAPTERS = listOf("link", "firstLink", "secondLink")

private class GuardedPages(
    private val onChapterLoads: (Url) -> Unit,
) : FragmentManager.FragmentLifecycleCallbacks() {
    override fun onFragmentCreated(
        fm: FragmentManager,
        f: Fragment,
        savedInstanceState: Bundle?,
    ) {
        val arguments = f.arguments ?: return
        CHAPTERS
            .mapNotNull { BundleCompat.getParcelable(arguments, it, Link::class.java) }
            .forEach { onChapterLoads(it.url()) }
    }

    override fun onFragmentViewCreated(
        fm: FragmentManager,
        f: Fragment,
        v: View,
        savedInstanceState: Bundle?,
    ) = v.allViews.filterIsInstance<WebView>().forEach {
        // What the pages of EpubOpener still ask for. The INTERNET permission, for the dictionary, turned this off.
        it.settings.blockNetworkLoads = true
        it.webViewClient = TappedLinksClient(it.webViewClient)
    }
}
