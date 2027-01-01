package org.coepoe.app.lembar.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.epub.FolderProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BackupScreensTest : AppScreens() {
    private fun ActivityScenario<MainActivity>.pick(
        action: String,
        file: String,
    ) {
        compose.waitForIdle()
        onActivity {
            val request = shadowOf(it).nextStartedActivityForResult.intent
            assertEquals(action, request.action)
            val document = Intent().setData("content://org.example.files/$file".toUri())
            shadowOf(it).receiveResult(request, Activity.RESULT_OK, document)
        }
    }

    @Test
    fun `backup is saved, and a wrong file refused after the question`() {
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
        File(folder.root, "wrong").writeText("no backup")
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Settings")
            click("Back up")
            it.pick(Intent.ACTION_CREATE_DOCUMENT, "backup.zip")
            awaitText("Backup saved.")
            assertTrue(File(folder.root, "backup.zip").length() > 0)

            click("Restore")
            it.pick(Intent.ACTION_OPEN_DOCUMENT, "wrong")
            awaitText("Replace everything?")
            compose.onNodeWithText("Replace").performClick()
            awaitText("This file is damaged or is no backup of Lembar. Nothing was changed.")
        }
    }

    @Test
    fun `home tells that a folder needs access again`() {
        withDatabase { db ->
            db.sourceDao().insert(
                SourceEntity("s1", SourceKind.LOCAL_TREE, "Novel", "content://tree/1", state = SourceState.ERROR),
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Open sources")
            awaitText("Grant access again")
        }
    }
}
