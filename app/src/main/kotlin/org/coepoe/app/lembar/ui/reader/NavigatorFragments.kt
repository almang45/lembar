package org.coepoe.app.lembar.ui.reader

import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.allViews
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.fragment.app.FragmentManager
import org.readium.r2.navigator.epub.EpubNavigatorFragment

/** Lets [fragments] create navigators with [factory], whose pages stay offline and open only tapped links. */
@Composable
internal fun NavigatorFragments(
    fragments: FragmentManager,
    factory: () -> FragmentFactory,
) {
    DisposableEffect(fragments) {
        fragments.fragmentFactory = factory()
        fragments.registerFragmentLifecycleCallbacks(GuardedPages, true)
        onDispose {
            fragments.unregisterFragmentLifecycleCallbacks(GuardedPages)
            fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        }
    }
}

private object GuardedPages : FragmentManager.FragmentLifecycleCallbacks() {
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
