package org.coepoe.app.lembar

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentFactory
import androidx.fragment.app.commitNow
import dagger.hilt.android.AndroidEntryPoint
import org.coepoe.app.lembar.spike.ReaderSpikeScreen
import org.coepoe.app.lembar.spike.ReaderSpikeViewModel
import org.coepoe.app.lembar.ui.theme.LembarTheme
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import timber.log.Timber

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val spike: ReaderSpikeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super.onCreate: the FragmentManager re-creates the navigator there (rotation, process death).
        supportFragmentManager.fragmentFactory = navigatorFactory()
        super.onCreate(savedInstanceState)
        if (spike.state.value.publication == null) {
            // After process death the restored navigator is Readium's dummy; drop it so Compose adds a real one.
            val stale = supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
            if (stale.isNotEmpty()) {
                Timber.i("removing ${stale.size} restored dummy navigator(s)")
                supportFragmentManager.commitNow(allowStateLoss = true) { stale.forEach(::remove) }
            }
            if (!spike.state.value.opening) spike.store.uri?.let(spike::open)
        }
        enableEdgeToEdge()
        setContent {
            LembarTheme {
                ReaderSpikeScreen(spike) { supportFragmentManager.fragmentFactory = navigatorFactory() }
            }
        }
    }

    @OptIn(ExperimentalReadiumApi::class)
    private fun navigatorFactory(): FragmentFactory {
        val publication = spike.state.value.publication ?: return EpubNavigatorFragment.createDummyFactory()
        val locator = spike.store.locator
        val createdAt = SystemClock.elapsedRealtime()
        Timber.i("navigator factory initialLocator=${locator?.href} total=${locator?.locations?.totalProgression}")
        return EpubNavigatorFactory(publication).createFragmentFactory(
            initialLocator = locator,
            initialPreferences = EpubPreferences(fontSize = spike.store.fontSize),
            paginationListener =
                object : EpubNavigatorFragment.PaginationListener {
                    override fun onPageLoaded() {
                        Timber.i("page loaded ${SystemClock.elapsedRealtime() - createdAt}ms after factory")
                    }
                },
        )
    }
}
