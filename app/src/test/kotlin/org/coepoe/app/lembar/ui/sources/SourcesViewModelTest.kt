package org.coepoe.app.lembar.ui.sources

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.room3.Room
import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

private const val AUTHORITY = "org.example.documents"

/** Answers like a DocumentsProvider: a missing folder has no cursor. */
class FakeDocuments : ContentProvider() {
    val names = mutableMapOf("root:Novel" to "Novel", "root:Komik" to "Komik")
    var failure: RuntimeException? = null

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        failure?.let { throw it }
        val name = names[DocumentsContract.getDocumentId(uri)] ?: return null
        return MatrixCursor(arrayOf(Document.COLUMN_DISPLAY_NAME)).apply { addRow(arrayOf(name)) }
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SourcesViewModelTest {
    init {
        // Before the fields: a ViewModel keeps the Main dispatcher it was created with.
        Dispatchers.setMain(Dispatchers.Unconfined)
        WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())
    }

    private val app = RuntimeEnvironment.getApplication()
    private val resolver = app.contentResolver
    private val documents = Robolectric.setupContentProvider(FakeDocuments::class.java, AUTHORITY)
    private val db =
        Room
            .inMemoryDatabaseBuilder<LembarDatabase>(app)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val viewModel = SourcesViewModel(db.sourceDao(), LocalFolders(app), ScanScheduler(app))
    private val novel = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root:Novel")
    private val komik = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root:Komik")

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun sources(): List<SourceEntity> = db.sourceDao().observeAll().first()

    private suspend fun states() = sources().map { it.state }

    private fun grants() = resolver.persistedUriPermissions.map { it.uri }

    private fun revoke(tree: Uri) =
        resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    @Test
    fun addingAFolderStartsAScan() =
        runTest {
            val works = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow("scan")
            assertEquals(0, works.first().size)

            viewModel.onFolderPicked(novel, null).join()

            assertEquals(1, works.first { it.isNotEmpty() }.size)
        }

    @Test
    fun addingAFolderTwiceKeepsOneSourceAndItsGrant() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()
            viewModel.onFolderPicked(novel, null).join()

            val source = sources().single()
            assertEquals("Novel" to novel.toString(), source.name to source.uriOrUrl)
            assertEquals(SourceState.OK, source.state)
            assertEquals(listOf(novel), grants())
        }

    @Test
    fun revokedGrantMarksOnlyThatSourceAndKeepsItsBooks() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()
            viewModel.onFolderPicked(komik, null).join()
            val id = sources().first { it.name == "Novel" }.id
            db.bookDao().insert(
                BookEntity("b1", "epub:1", BookType.NOVEL, BookFormat.EPUB, title = "Judul", addedAt = 1),
            )
            val location = BookLocationEntity("l1", bookId = "b1", sourceId = id, uri = "content://doc/1")
            db.bookLocationDao().upsert(location)

            revoke(novel)
            viewModel.refresh().join()

            assertEquals(
                mapOf("Novel" to SourceState.ERROR, "Komik" to SourceState.OK),
                sources().associate { it.name to it.state },
            )
            assertEquals(listOf(location), db.bookLocationDao().forSource(id))

            viewModel.onFolderPicked(novel, expectedUri = novel.toString()).join()

            assertEquals(listOf(SourceState.OK, SourceState.OK), states())
            assertEquals(listOf(location), db.bookLocationDao().forSource(id))
        }

    @Test
    fun missingFolderIsAnErrorUntilItComesBack() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()

            documents.names.remove("root:Novel")
            viewModel.refresh().join()
            assertEquals(listOf(SourceState.ERROR), states())

            documents.names["root:Novel"] = "Novel"
            viewModel.refresh().join()
            assertEquals(listOf(SourceState.OK), states())

            documents.failure = IllegalStateException("provider bug")
            viewModel.refresh().join()
            assertEquals(listOf(SourceState.ERROR), states())
        }

    @Test
    fun grantingAnotherFolderChangesNothing() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()
            revoke(novel)
            viewModel.refresh().join()

            viewModel.onFolderPicked(komik, expectedUri = novel.toString()).join()

            assertEquals(R.string.sources_error_other_folder, viewModel.message.value)
            assertEquals(listOf("Novel" to SourceState.ERROR), sources().map { it.name to it.state })
            assertEquals(emptyList<Uri>(), grants())
        }

    @Test
    fun removingASourceReleasesItsGrantOnly() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()
            viewModel.onFolderPicked(komik, null).join()

            viewModel.remove(sources().first { it.name == "Novel" }).join()

            assertEquals(listOf("Komik"), sources().map { it.name })
            assertEquals(listOf(komik), grants())
        }

    private suspend fun failOn(operation: String) =
        db.useWriterConnection {
            it.executeSQL(
                "CREATE TRIGGER fail BEFORE $operation ON source BEGIN SELECT RAISE(ABORT, 'disk full'); END",
            )
        }

    @Test
    fun failedAddShowsAnErrorAndGivesTheGrantBack() =
        runTest {
            failOn("INSERT")

            viewModel.onFolderPicked(novel, null).join()

            assertEquals(R.string.sources_error_generic, viewModel.message.value)
            assertEquals(emptyList<SourceEntity>(), sources())
            assertEquals(emptyList<Uri>(), grants())
        }

    @Test
    fun failedAddKeepsAGrantThatWasAlreadyThere() =
        runTest {
            resolver.takePersistableUriPermission(novel, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            failOn("INSERT")

            viewModel.onFolderPicked(novel, null).join()

            assertEquals(R.string.sources_error_generic, viewModel.message.value)
            assertEquals(listOf(novel), grants())
        }

    @Test
    fun failedRemoveKeepsTheSourceAndItsGrant() =
        runTest {
            viewModel.onFolderPicked(novel, null).join()
            failOn("DELETE")

            viewModel.remove(sources().single()).join()

            assertEquals(R.string.sources_error_generic, viewModel.message.value)
            assertEquals(listOf(SourceState.OK), states())
            assertEquals(listOf(novel), grants())
        }

    @Test
    fun kavitaSourcesAreNotCheckedAsFolders() =
        runTest {
            db.sourceDao().insert(
                SourceEntity("k1", SourceKind.KAVITA, name = "Server", uriOrUrl = "https://kavita.example.com"),
            )

            viewModel.refresh().join()

            assertEquals(listOf(SourceState.OK), states())
        }
}
