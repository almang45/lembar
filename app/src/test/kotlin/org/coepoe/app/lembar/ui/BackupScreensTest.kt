package org.coepoe.app.lembar.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.backup.Backups
import org.coepoe.app.lembar.backup.copyDirectory
import org.coepoe.app.lembar.backup.damageIndex
import org.coepoe.app.lembar.backup.failureMark
import org.coepoe.app.lembar.backup.interruptedMark
import org.coepoe.app.lembar.backup.waitingRestore
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.source.LocalFolders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

@OptIn(ExperimentalTestApi::class)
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
    fun `backup is saved to the picked document`() {
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Settings")
            click("Back up")
            it.pick(Intent.ACTION_CREATE_DOCUMENT, "backup.zip")
            awaitText("Backup saved and checked. A cloud folder may still be uploading it.")
            assertTrue(File(folder.root, "backup.zip").length() > 0)
        }
    }

    @Test
    fun `wrong file is refused after the question`() {
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
        File(folder.root, "wrong").writeText("no backup")
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Settings")
            click("Restore")
            it.pick(Intent.ACTION_OPEN_DOCUMENT, "wrong")
            awaitText("Replace everything?")
            compose.onNodeWithText("Replace").performClick()
            awaitText("This file is damaged or is no backup of Lembar. Nothing was changed.")
        }
    }

    @Test
    fun `damaged library is replaced only after a second question`() {
        val app = RuntimeEnvironment.getApplication()
        addBook()
        withDatabase { db ->
            db.bookmarkDao().insert(BookmarkEntity("m1", "b1", "{}", "excerpt", createdAt = 1))
            Backups(app, db, LocalFolders(app)).create("content://org.example.files/backup.zip".toUri())
        }
        damageIndex(app.getDatabasePath(DATABASE_NAME))
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Settings")
            click("Restore")
            it.pick(Intent.ACTION_OPEN_DOCUMENT, "backup.zip")
            click("Replace")
            awaitText("Replace the damaged library?")
            click("Cancel")
            compose.waitUntilDoesNotExist(hasText("Replace the damaged library?"), TIMEOUT_MS)
        }
        assertFalse(waitingRestore(app).exists())
        assertFalse(copyDirectory(app).exists())
    }

    @Test
    fun `damaged copy can be saved, not restored, and is not called a backup`() {
        Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
        val copy = File(copyDirectory(RuntimeEnvironment.getApplication()), "damaged-library.zip")
        checkNotNull(copy.parentFile).mkdirs()
        copy.writeText("x")
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Settings")
            awaitText("Damaged library, cannot be restored")
            val action = hasContentDescription("Damaged library", substring = true)
            compose.onNode(action).assert(hasContentDescription("Save", substring = true)).performClick()
            it.pick(Intent.ACTION_CREATE_DOCUMENT, "copy.zip")
            awaitText("Copy of the damaged library handed over. It is not a usable backup: Lembar cannot restore it.")
        }
    }

    private fun assertToldOnce(
        mark: File,
        text: String,
    ) {
        checkNotNull(mark.parentFile).mkdirs()
        mark.createNewFile()
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText(text)
            click("OK")
            compose.waitUntilDoesNotExist(hasText("OK"), TIMEOUT_MS)
        }
        assertFalse(mark.exists())
    }

    @Test
    fun `start tells once that a restore was undone`() =
        assertToldOnce(
            failureMark(RuntimeEnvironment.getApplication()),
            "The backup could not be restored. Your data from before is back, and nothing was changed.",
        )

    @Test
    fun `start tells once that a backup was cut off`() =
        assertToldOnce(
            interruptedMark(RuntimeEnvironment.getApplication()),
            "The last backup was not completed, because Lembar was closed while writing it. " +
                "Do not rely on the file you chose: back up again.",
        )

    @Test
    fun `home tells that a folder needs access again`() {
        withDatabase { db ->
            db.sourceDao().insert(
                SourceEntity("s1", SourceKind.LOCAL_TREE, "Novel", "content://tree/1", state = SourceState.ERROR),
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText(
                "Lembar cannot open some of your folders. Check them under Sources. Your books and progress are kept.",
            )
            click("Open sources")
            awaitText("Grant access again")
        }
    }
}
