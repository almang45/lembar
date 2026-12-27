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

/** Lets [fragments] create navigators with [factory], whose pages load nothing from the network. */
@Composable
internal fun NavigatorFragments(
    fragments: FragmentManager,
    factory: () -> FragmentFactory,
) {
    DisposableEffect(fragments) {
        fragments.fragmentFactory = factory()
        fragments.registerFragmentLifecycleCallbacks(OfflinePages, true)
        onDispose {
            fragments.unregisterFragmentLifecycleCallbacks(OfflinePages)
            fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        }
    }
}

/** Books stay offline: a page could tell its server who reads it. The dictionary needs the INTERNET permission. */
private object OfflinePages : FragmentManager.FragmentLifecycleCallbacks() {
    override fun onFragmentViewCreated(
        fm: FragmentManager,
        f: Fragment,
        v: View,
        savedInstanceState: Bundle?,
    ) = v.allViews.filterIsInstance<WebView>().forEach { it.settings.blockNetworkLoads = true }
}
