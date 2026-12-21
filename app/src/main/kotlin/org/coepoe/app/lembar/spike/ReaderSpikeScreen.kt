package org.coepoe.app.lembar.spike

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.AndroidFragment
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import timber.log.Timber
import kotlin.math.roundToInt

private const val FONT_STEP = 0.25
private const val FONT_MIN = 0.5
private const val FONT_MAX = 3.0
private const val PERCENT = 100

@OptIn(ExperimentalReadiumApi::class)
@Composable
fun ReaderSpikeScreen(
    viewModel: ReaderSpikeViewModel,
    installNavigatorFactory: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            // Persisted so the book reopens after process death without asking again.
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            viewModel.store.uri = uri
            viewModel.store.locator = null
            viewModel.open(uri)
        }
    var barsVisible by rememberSaveable { mutableStateOf(true) }
    var fontSize by remember { mutableDoubleStateOf(viewModel.store.fontSize) }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    var progression by remember { mutableStateOf<Double?>(null) }
    var tocVisible by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        val publication = state.publication
        if (publication != null) {
            key(publication) {
                // Effects run in composition order, so the factory is in place before AndroidFragment instantiates.
                DisposableEffect(publication) {
                    installNavigatorFactory()
                    onDispose {}
                }
                AndroidFragment<EpubNavigatorFragment>(Modifier.fillMaxSize()) { nav ->
                    installInputs(nav) { barsVisible = !barsVisible }
                    navigator = nav
                }
            }
        }

        LaunchedEffect(navigator) {
            navigator?.currentLocator?.collect { locator ->
                viewModel.store.locator = locator
                progression = locator.locations.totalProgression
                val loc = locator.locations
                Timber.i("locator ${locator.href} total=${loc.totalProgression} p=${loc.progression}")
            }
        }

        if (tocVisible && publication != null) {
            TocPanel(publication.tableOfContents.flattenToc()) { tocVisible = !(navigator?.go(it) ?: false) }
        }

        AnimatedVisibility(
            visible = barsVisible || publication == null,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            SpikeBar(
                status = state.error ?: if (state.opening) "Opening…" else statusText(state, progression, fontSize),
                fontEnabled = navigator != null,
                onOpen = { picker.launch(arrayOf("application/epub+zip")) },
                onToc = { tocVisible = !tocVisible },
                onFontStep = { step ->
                    fontSize = (fontSize + step).coerceIn(FONT_MIN, FONT_MAX)
                    viewModel.store.fontSize = fontSize
                    navigator?.submitPreferences(EpubPreferences(fontSize = fontSize))
                },
            )
        }
    }
}

private fun statusText(
    state: SpikeState,
    progression: Double?,
    fontSize: Double,
): String {
    val percent = progression?.let { (it * PERCENT).roundToInt().toString() } ?: "-"
    return "open=${state.openMillis ?: "-"}ms · $percent% · font=$fontSize"
}

@Composable
private fun SpikeBar(
    status: String,
    fontEnabled: Boolean,
    onOpen: () -> Unit,
    onToc: () -> Unit,
    onFontStep: (Double) -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
            Text(text = status, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen) { Text("Open") }
                Button(enabled = fontEnabled, onClick = onToc) { Text("TOC") }
                Button(enabled = fontEnabled, onClick = { onFontStep(-FONT_STEP) }) { Text("A−") }
                Button(enabled = fontEnabled, onClick = { onFontStep(FONT_STEP) }) { Text("A+") }
            }
        }
    }
}

@Composable
private fun TocPanel(
    toc: List<Link>,
    onSelect: (Link) -> Unit,
) {
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyColumn {
            items(toc) { link ->
                Text(
                    text = link.title ?: link.href.toString(),
                    modifier = Modifier.fillMaxWidth().clickable { onSelect(link) }.padding(12.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
private fun installInputs(
    nav: EpubNavigatorFragment,
    onCenterTap: () -> Unit,
) {
    // Edges first: DirectionalNavigationAdapter consumes edge taps, so only center taps reach the toggle.
    nav.addInputListener(DirectionalNavigationAdapter(nav))
    nav.addInputListener(
        object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                onCenterTap()
                return true
            }
        },
    )
}

// lncrawl nav is nested (volume -> chapters); Readium keeps the tree in Link.children.
private fun List<Link>.flattenToc(): List<Link> = flatMap { listOf(it) + it.children.flattenToc() }
