package org.coepoe.app.lembar.ui.reader

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.ActionMode
import androidx.core.view.children
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val TRANSLATE = "com.google.android.apps.translate"

@RunWith(RobolectricTestRunner::class)
class SelectionMenuTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val actions = mutableListOf<SelectionAction>()
    private val menu = SelectionMenu(activity, actions::add)

    private fun open(): ActionMode = checkNotNull(activity.startActionMode(menu))

    private fun ActionMode.titles() = menu.children.map { it.title.toString() }.toList()

    private fun installTranslate() {
        val component = ComponentName(TRANSLATE, "$TRANSLATE.ProcessText")
        shadowOf(activity.packageManager).run {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_PROCESS_TEXT, "text/plain").apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
    }

    @Test
    fun `Translate is offered only when it is installed`() {
        assertEquals(listOf("Define", "Copy", "Share"), open().titles())
        installTranslate()
        assertEquals(listOf("Define", "Translate", "Copy", "Share"), open().titles())
    }

    @Test
    fun `an item runs its action`() {
        installTranslate()
        val mode = open()
        mode.menu.children.forEach { menu.onActionItemClicked(mode, it) }
        assertEquals(SelectionAction.entries, actions)
    }

    @Test
    fun `Translate gets the text and no other app does`() {
        installTranslate()
        activity.translate("kata")
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(TRANSLATE, intent.`package`)
        assertEquals("kata", intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
    }
}
