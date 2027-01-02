package org.coepoe.app.lembar.backup

import android.content.Context
import androidx.core.net.toUri
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.LembarApp
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.DatabaseModule
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.source.LocalFolders
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import timber.log.Timber
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = LembarApp::class)
class RestoreAtStartTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() = Timber.uprootAll()

    private suspend fun <T> withDatabase(block: suspend (LembarDatabase) -> T): T {
        val db = DatabaseModule.database(app)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun `application puts a restore in place before the content providers start`() =
        runBlocking {
            Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files").root = folder.root
            val target = "content://org.example.files/backup.zip".toUri()
            withDatabase { db ->
                val backups = Backups(app, db, LocalFolders(app))
                db.bookDao().insert(BookEntity("a", "a", BookType.NOVEL, BookFormat.EPUB, "a", addedAt = 1))
                backups.create(target)
                db.bookDao().delete("a")
                backups.restore(target)
            }
            val waiting = File(app.filesDir, "backup/restore")
            assertTrue(waiting.exists())
            writingMark(app).createNewFile()

            // What Android calls first; the providers, with WorkManager, come next, and onCreate last.
            val context = ClassParameter.from(Context::class.java, app.baseContext)
            ReflectionHelpers.callInstanceMethod<Unit>(LembarApp(), "attach", context)

            assertFalse(waiting.exists())
            assertTrue(interruptedMark(app).exists())
            assertEquals("a", withDatabase { it.bookDao().get("a") }?.title)
        }
}
