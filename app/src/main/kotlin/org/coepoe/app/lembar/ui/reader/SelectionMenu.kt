package org.coepoe.app.lembar.ui.reader

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.R
import org.json.JSONTokener
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import timber.log.Timber

private const val GOOGLE_TRANSLATE = "com.google.android.apps.translate"

/** As in Chromium's own menu: another app gets the text in one transaction, and too large a one crashes. */
private const val MAX_SELECTION = 100_000

internal enum class SelectionAction(
    @StringRes val label: Int,
) {
    DEFINE(R.string.selection_define),
    TRANSLATE(R.string.selection_translate),
    COPY(android.R.string.copy),
    SHARE(R.string.selection_share),
}

/** Takes the place of the menu of the web view, which lists every app that takes text. */
internal class SelectionMenu(
    private val context: Context,
    private val onAction: (SelectionAction) -> Unit,
) : ActionMode.Callback {
    override fun onCreateActionMode(
        mode: ActionMode,
        menu: Menu,
    ): Boolean {
        SelectionAction.entries
            .filter { it != SelectionAction.TRANSLATE || context.canTranslate() }
            .forEach { menu.add(Menu.NONE, it.ordinal, it.ordinal, it.label) }
        return true
    }

    override fun onPrepareActionMode(
        mode: ActionMode,
        menu: Menu,
    ) = false

    override fun onActionItemClicked(
        mode: ActionMode,
        item: MenuItem,
    ): Boolean {
        onAction(SelectionAction.entries[item.itemId])
        mode.finish()
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) = Unit
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
internal fun selectionMenu(
    navigator: () -> EpubNavigatorFragment?,
    onDefine: (String) -> Unit,
): SelectionMenu {
    val context = LocalContext.current
    val currentOnDefine by rememberUpdatedState(onDefine)
    return SelectionMenu(context) { action ->
        navigator()?.run {
            lifecycleScope.launch {
                val text = takeSelection() ?: return@launch
                when (action) {
                    SelectionAction.DEFINE -> currentOnDefine(text)
                    SelectionAction.TRANSLATE -> context.translate(text)
                    SelectionAction.COPY -> context.copy(text)
                    SelectionAction.SHARE -> context.share(text)
                }
            }
        }
    }
}

/** The selected text, which is then no longer selected. Not Readium's own, which joins the paragraphs. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun EpubNavigatorFragment.takeSelection(): String? {
    val json = evaluateJavascript("window.getSelection().toString()") ?: return null
    clearSelection()
    val text = JSONTokener(json).nextValue() as? String
    return text?.trim()?.take(MAX_SELECTION)?.ifEmpty { null }
}

private fun translateIntent(text: String) =
    Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .setPackage(GOOGLE_TRANSLATE)
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

internal fun Context.canTranslate() = translateIntent("").resolveActivity(packageManager) != null

internal fun Context.translate(text: String) {
    try {
        startActivity(translateIntent(text))
    } catch (e: ActivityNotFoundException) {
        // Uninstalled since the menu was opened.
        Timber.w("cannot open Google Translate: %s", e.javaClass.simpleName)
    }
}

internal fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))

internal fun Context.share(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}
