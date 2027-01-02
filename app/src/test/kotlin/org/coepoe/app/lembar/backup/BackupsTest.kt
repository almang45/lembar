package org.coepoe.app.lembar.backup

import android.app.Application
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room3.testing.MigrationTestHelper
import androidx.room3.withWriteTransaction
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.coepoe.app.lembar.data.BookEntity
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.data.BookLocationEntity
import org.coepoe.app.lembar.data.BookType
import org.coepoe.app.lembar.data.BookmarkEntity
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.DatabaseModule
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.coepoe.app.lembar.data.SCHEMA_VERSION
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.epub.FolderProvider
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.coepoe.app.lembar.ui.sources.FakeDocuments
import org.coepoe.app.lembar.ui.sources.SourcesViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val COVER = "0a-1b.webp"
private const val FONT = "2c-3d.ttf"
private const val OLD_DATABASE = "old.db"
private val THEME = stringPreferencesKey("reader_typography")
private val TREE: Uri = DocumentsContract.buildTreeDocumentUri("org.example.documents", "root:Novel")

/** Empties the index of the bookmarks, which must have one, in [database]; only a check finds that. */
internal fun damageIndex(database: File) {
    val page =
        AndroidSQLiteDriver().open(database.path).use {
            it.text("PRAGMA journal_mode = DELETE")
            val index = "SELECT rootpage FROM sqlite_master WHERE name = 'index_bookmark_bookId'"
            val size = checkNotNull(it.text("PRAGMA page_size")).toLong()
            (checkNotNull(it.text(index)).toLong() - 1) * size
        }
    RandomAccessFile(database, "rw").use {
        it.seek(page + 3)
        it.write(ByteArray(2))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Suppress("LargeClass") // Its tests share the setup of a whole install.
class BackupsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app: Application = RuntimeEnvironment.getApplication()

    @get:Rule
    val older =
        MigrationTestHelper(
            instrumentation = InstrumentationRegistry.getInstrumentation(),
            file = app.getDatabasePath(OLD_DATABASE),
            driver = AndroidSQLiteDriver(),
            databaseClass = LembarDatabase::class,
        )

    private val target = "content://org.example.files/backup.zip".toUri()
    private val zip get() = File(folder.root, "backup.zip")
    private lateinit var provider: FolderProvider
    private var db = DatabaseModule.database(app)
    private val backups get() = Backups(app, db, LocalFolders(app))

    @Before
    fun setUp() {
        provider = Robolectric.setupContentProvider(FolderProvider::class.java, "org.example.files")
        provider.root = folder.root
    }

    @After
    fun tearDown() = db.close()

    private fun data(path: String) = File(app.filesDir, path)

    private suspend fun setPreference(value: String) = onPreferences { store -> store.edit { it[THEME] = value } }

    private suspend fun preference() = onPreferences { it.data.first()[THEME] }

    private suspend fun <T> onPreferences(
        file: File = data(PREFERENCES),
        block: suspend (DataStore<Preferences>) -> T,
    ): T {
        val job = Job()
        try {
            return block(
                PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file },
            )
        } finally {
            job.cancelAndJoin()
        }
    }

    /** Data that tells by [name] whose it is, and has a part in every place. */
    private suspend fun fill(name: String) {
        val source = db.sourceDao().findOrCreate(SourceKind.LOCAL_TREE, "Novel", TREE.toString())
        db.sourceDao().setLastScanAt(source, 5)
        db.bookDao().insert(
            BookEntity(
                id = name,
                identity = "epub:$name",
                type = BookType.NOVEL,
                format = BookFormat.EPUB,
                title = name,
                // As another install or user of the phone has it.
                coverPath = "/data/user/10/other/files/thumbs/$name-$COVER",
                addedAt = 1,
                metadataLocked = true,
            ),
        )
        db.bookLocationDao().upsert(BookLocationEntity("l-$name", name, source, "$TREE/$name", 5, 6))
        db.readingProgressDao().upsert(ReadingProgressEntity(name, "{}", percent = 0.5, updatedAt = 1, tocNumber = 2))
        db.bookmarkDao().insert(BookmarkEntity("m-$name", name, "{}", "excerpt", createdAt = 1))
        db.bookLocationDao().ignoreFilesOf(name)
        setPreference(name)
        listOf("thumbs/$name-$COVER", "fonts/$name-$FONT").forEach {
            checkNotNull(data(it).parentFile).mkdirs()
            data(it).writeText(name)
        }
    }

    /** All of [fill], and nothing of anything else. */
    private suspend fun assertHolds(
        name: String,
        coverPath: String = data("thumbs/$name-$COVER").path,
    ) {
        val book =
            db
                .bookDao()
                .observeAll()
                .first()
                .single()
        assertEquals(name to true, book.title to book.metadataLocked)
        assertEquals(coverPath, book.coverPath)
        val source =
            db
                .sourceDao()
                .observeAll()
                .first()
                .single()
                .id
        assertEquals(
            listOf(BookLocationEntity("l-$name", name, source, "$TREE/$name", 5, 6)),
            db.bookLocationDao().forSource(source),
        )
        assertEquals(listOf("$TREE/$name"), db.bookLocationDao().ignoredUris(source))
        assertEquals(2, db.readingProgressDao().get(name)?.tocNumber)
        assertEquals(
            listOf("excerpt"),
            db
                .bookmarkDao()
                .observe(name)
                .first()
                .map { it.excerpt },
        )
        assertEquals(name, preference())
        assertEquals(listOf("$name-$COVER"), data("thumbs").list()?.toList())
        assertEquals(listOf("$name-$FONT"), data("fonts").list()?.toList())
        assertEquals(name, data("thumbs/$name-$COVER").readText())
        assertEquals(name, data("fonts/$name-$FONT").readText())
    }

    private fun restartApp(): Boolean {
        db.close()
        val restored = finishRestore(app).getOrThrow()
        db = DatabaseModule.database(app)
        return restored
    }

    private fun reinstall() {
        db.close()
        app.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        checkNotNull(app.getDatabasePath(DATABASE_NAME).parentFile).deleteRecursively()
        db = DatabaseModule.database(app)
    }

    private fun entries(file: File) = ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }

    private fun entry(
        file: File,
        name: String,
    ) = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry(name)).readBytes() }

    @Test
    fun `backup of an open database comes back on a clean install`() =
        runBlocking {
            fill("a")
            data("secret").writeText("hunter2")
            app
                .getSharedPreferences("keys", 0)
                .edit()
                .putString("token", "hunter2")
                .commit()
            assertTrue(File(app.getDatabasePath(DATABASE_NAME).path + "-wal").length() > 0)

            backups.create(target)

            assertEquals(
                setOf("manifest.json", PREFERENCES, "fonts/a-$FONT", "thumbs/a-$COVER", DATABASE_NAME),
                entries(zip).toSet(),
            )
            entries(zip).forEach { assertFalse(it, String(entry(zip, it), Charsets.ISO_8859_1).contains("hunter2")) }
            assertEquals(emptyList<String>(), data("backup/work").list()?.toList())

            reinstall()
            backups.restore(target)
            assertTrue(restartApp())
            assertHolds("a")
            assertFalse(restartApp())
            assertHolds("a")
        }

    @Test
    fun `restored folder needs access again and then gets its books back`() =
        runBlocking {
            Dispatchers.setMain(Dispatchers.Unconfined)
            WorkManagerTestInitHelper.initializeTestWorkManager(app)
            Robolectric.setupContentProvider(FakeDocuments::class.java, "org.example.documents")
            try {
                fill("a")
                backups.create(target)
                reinstall()
                backups.restore(target)
                restartApp()
                val restored =
                    db
                        .sourceDao()
                        .observeAll()
                        .first()
                        .single()
                assertEquals(SourceState.ERROR to null, restored.state to restored.lastScanAt)

                // As with the button that adds a new folder.
                SourcesViewModel(
                    db.sourceDao(),
                    LocalFolders(app),
                    ScanScheduler(app),
                ).onFolderPicked(TREE, null).join()

                assertEquals(listOf(restored.copy(state = SourceState.OK)), db.sourceDao().observeAll().first())
                assertHolds("a")
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `restore replaces everything at the next start and keeps a copy of what was there`() =
        runBlocking {
            fill("a")
            backups.create(target)
            reinstall()
            fill("b")

            backups.restore(target)
            assertHolds("b", coverPath = "/data/user/10/other/files/thumbs/b-$COVER")

            restartApp()
            assertHolds("a")
            val copy = backups.copies().single()
            assertEquals(BackupCopy.Reason.RESTORE, copy.reason)

            backups.save(copy.file, target)
            assertEquals(entries(copy.file), entries(zip))

            backups.restore(copy.file.toUri())
            restartApp()
            assertHolds("b")
        }

    @Test
    fun `backup without preferences, font and covers removes those of now`() =
        runBlocking {
            backups.create(target)
            fill("b")
            backups.restore(target)
            restartApp()
            assertEquals(emptyList<BookEntity>(), db.bookDao().observeAll().first())
            assertNull(preference())
            assertEquals(listOf(0, 0), listOf("thumbs", "fonts").map { data(it).list()?.size })
        }

    @Test
    fun `cover that is missing from the backup is made by the next scan`() =
        runBlocking {
            fill("a")
            data("thumbs/a-$COVER").delete()
            backups.create(target)
            backups.restore(target)
            restartApp()
            assertNull(db.bookDao().get("a")?.coverPath)
            val source =
                db
                    .sourceDao()
                    .observeAll()
                    .first()
                    .single()
                    .id
            val location = db.bookLocationDao().forSource(source).single()
            assertEquals(null to null, location.size to location.lastModified)
        }

    private suspend fun backupOfVersion(version: Int): File {
        older.createDatabase(version).use {
            it.execSQL(
                "INSERT INTO book (id, identity, type, format, title, status, addedAt, metadataLocked) " +
                    "VALUES ('b1', 'epub:1', 'NOVEL', 'EPUB', 'Judul', 'READING', 1, 0)",
            )
            it.execSQL("INSERT INTO reading_progress (bookId, percent, updatedAt) VALUES ('b1', 0.5, 1)")
        }
        writeBackup(app, app.getDatabasePath(OLD_DATABASE), version, zip)
        return zip
    }

    @Test
    fun `backup of every older version is upgraded on a clean install`() =
        (1 until SCHEMA_VERSION).forEach { version ->
            runBlocking {
                reinstall()
                backupOfVersion(version)
                backups.restore(target)
                restartApp()
                assertEquals("$version", "Judul", db.bookDao().get("b1")?.title)
                assertEquals("$version", 0.5, checkNotNull(db.readingProgressDao().get("b1")).percent, 0.0)
            }
        }

    /** The backup with each entry replaced by what [change] makes of it; null leaves it out. */
    private fun changed(
        backup: ByteArray,
        extra: Map<String, ByteArray> = emptyMap(),
        change: (name: String, content: ByteArray) -> ByteArray? = { _, content -> content },
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { target ->
            val source = ZipInputStream(backup.inputStream())
            val entries = generateSequence { source.nextEntry?.name }.map { it to source.readBytes() }
            (entries.mapNotNull { (name, content) -> change(name, content)?.let { name to it } } + extra.toList())
                .forEach { (name, content) ->
                    target.putNextEntry(ZipEntry(name))
                    target.write(content)
                }
        }
        return out.toByteArray()
    }

    private fun changedDatabase(
        backup: ByteArray,
        vararg sql: String,
    ) = changed(backup) { name, content ->
        if (name != DATABASE_NAME) return@changed content
        val file = folder.newFile().apply { writeBytes(content) }
        AndroidSQLiteDriver().open(file.path).use { db -> sql.forEach { db.execSQL(it) } }
        file.readBytes()
    }

    private suspend fun changedPreferences(
        backup: ByteArray,
        change: (MutablePreferences) -> Unit,
    ): ByteArray {
        val file = File(folder.newFolder(), "changed.preferences_pb")
        onPreferences(file) { store -> store.edit { change(it) } }
        return changed(backup) { name, content -> if (name == PREFERENCES) file.readBytes() else content }
    }

    private suspend fun refusal(content: ByteArray): UnusableBackupException {
        zip.writeBytes(content)
        val error = runCatching { backups.restore(target) }.exceptionOrNull()
        assertTrue("$error", error is UnusableBackupException)
        return error as UnusableBackupException
    }

    @Test
    fun `backup of a newer version is refused`() =
        runBlocking {
            fill("a")
            backups.create(target)
            val good = zip.readBytes()
            val newerFormat =
                changed(good) { name, content ->
                    if (name ==
                        "manifest.json"
                    ) {
                        """{"format":2,"new":1,"schema":1,"app":"9","createdAt":1}""".toByteArray()
                    } else {
                        content
                    }
                }
            // The manifest still tells the version of this app.
            val newerSchema = changedDatabase(good, "PRAGMA user_version = ${SCHEMA_VERSION + 1}")

            listOf(newerFormat, newerSchema).forEach { assertTrue(refusal(it).newer) }

            assertFalse(restartApp())
            assertHolds("a", coverPath = "/data/user/10/other/files/thumbs/a-$COVER")
            assertEquals(emptyList<BackupCopy>(), backups.copies())
        }

    @Test
    fun `damaged and hostile files are refused`() =
        runBlocking {
            fill("a")
            backups.create(target)
            val good = zip.readBytes()
            val end = String(good, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
            val flipped = good.copyOf().also { it[end / 2] = (it[end / 2] + 1).toByte() }
            val bad =
                mapOf(
                    "empty" to ByteArray(0),
                    "text" to "no backup".toByteArray(),
                    "other ZIP" to changed(ByteArray(0), mapOf("book.xhtml" to ByteArray(9))),
                    "flipped bit" to flipped,
                    "cut in half" to good.copyOf(end / 2),
                    "cut near the end" to good.copyOf(end - 20),
                    "no database" to changed(good) { name, content -> content.takeIf { name != DATABASE_NAME } },
                    "no manifest" to changed(good) { name, content -> content.takeIf { name != "manifest.json" } },
                    "path traversal" to changed(good, mapOf("fonts/../../evil.ttf" to ByteArray(9))),
                    "absolute path" to changed(good, mapOf("/evil.ttf" to ByteArray(9))),
                    "unknown entry" to changed(good, mapOf("fonts/evil.sh" to ByteArray(9))),
                    "too large" to changed(good, mapOf("thumbs/ff.webp" to ByteArray(3 shl 20))),
                    "no SQLite" to
                        changed(good) { name, content -> if (name == DATABASE_NAME) ByteArray(4096) else content },
                    "damaged pages" to
                        changed(good) { name, content ->
                            if (name == DATABASE_NAME) content.also { it.fill(7, 4096, it.size) } else content
                        },
                    "damaged preferences" to
                        changed(good) { name, content -> if (name == PREFERENCES) "x".toByteArray() else content },
                    "other tables" to changedDatabase(good, "ALTER TABLE bookmark RENAME COLUMN excerpt TO quote"),
                    "no version" to changedDatabase(good, "PRAGMA user_version = 0"),
                    "trigger" to
                        changedDatabase(
                            good,
                            "CREATE TRIGGER t AFTER UPDATE ON book BEGIN DELETE FROM bookmark; END",
                        ),
                    "trigger in capitals" to
                        changedDatabase(
                            good,
                            "CREATE TRIGGER t AFTER UPDATE ON book BEGIN DELETE FROM bookmark; END",
                            "PRAGMA writable_schema = ON",
                            "UPDATE sqlite_master SET type = 'TRIGGER' WHERE type = 'trigger'",
                        ),
                    "switch that is a text" to
                        changedPreferences(good) { it[stringPreferencesKey("reader_scroll")] = "x" },
                    "text that is a switch" to
                        changedPreferences(good) { it[booleanPreferencesKey("reader_typography_b1")] = true },
                    "font outside its directory" to
                        changedPreferences(good) {
                            it[stringPreferencesKey("reader_imported_font")] =
                                """{"file":"../datastore/settings.preferences_pb","name":"x"}"""
                        },
                    "unknown value" to changedDatabase(good, "UPDATE book SET type = 'FILM'"),
                )

            bad.forEach { (name, content) -> assertFalse(name, refusal(content).newer) }

            assertEquals(emptyList<String>(), data("backup/work").list()?.toList())
            assertFalse(restartApp())
            assertHolds("a", coverPath = "/data/user/10/other/files/thumbs/a-$COVER")
            assertEquals(emptyList<BackupCopy>(), backups.copies())
        }

    @Test
    fun `failure of the provider or the safety copy is no damage and changes nothing`() =
        runBlocking {
            fill("a")
            backups.create(target)
            provider.failure = SecurityException("revoked")
            assertThrows(SecurityException::class.java) { runBlocking { backups.restore(target) } }
            assertThrows(SecurityException::class.java) { runBlocking { backups.create(target) } }
            provider.failure = null
            // A file where the directory of the copies should be.
            data("backup/copies").writeText("")
            backups.restore(target)
            db.close()
            assertTrue(finishRestore(app).isFailure)
            db = DatabaseModule.database(app)
            assertHolds("a", coverPath = "/data/user/10/other/files/thumbs/a-$COVER")
        }

    @Test
    fun `existing document survives when nothing can be written`() =
        runBlocking {
            zip.writeText("an earlier backup")
            provider.failure = FileNotFoundException("offline")
            assertThrows(FileNotFoundException::class.java) { runBlocking { backups.create(target) } }
            provider.failure = null
            assertThrows(FileNotFoundException::class.java) {
                runBlocking { backups.save(data("backup/copies/gone.zip"), target) }
            }
            assertEquals("an earlier backup", zip.readText())
        }

    @Test
    fun `empty document goes when nothing can be written`() =
        runBlocking {
            provider.failure = FileNotFoundException("offline")
            zip.writeText("")
            assertThrows(FileNotFoundException::class.java) { runBlocking { backups.create(target) } }
            assertFalse(zip.exists())
        }

    @Test
    fun `damaged preferences are left out of a backup`() =
        runBlocking {
            fill("a")
            val good = data(PREFERENCES).readBytes()
            onPreferences { store -> store.edit { it[stringPreferencesKey("reader_scroll")] = "x" } }
            val wrongType = data(PREFERENCES).readBytes()
            onPreferences { store -> store.edit { it[stringPreferencesKey("reader_imported_font")] = "x" } }
            val noFont = data(PREFERENCES).readBytes()
            listOf("x".toByteArray(), good.copyOf(good.size - 1), wrongType, noFont).forEach { damaged ->
                data(PREFERENCES).writeBytes(damaged)
                assertTrue(backups.create(target))
                assertFalse(PREFERENCES in entries(zip))

                backups.restore(target)
                assertTrue(restartApp())
                assertNull(preference())
                assertEquals("a", db.bookDao().get("a")?.title)
                assertFalse(PREFERENCES in entries(backups.copies().first().file))
            }
        }

    private fun oldCopies() =
        (1..3).map { time ->
            val copy = folder.newFile().apply { setLastModified(time * 1_000L) }
            keepCopy(app, copy, BackupCopy.Reason.RESTORE, "$time")
            "restore-$time.zip"
        }

    @Test
    fun `damaged copy is the only one and pushes out no sound one`() =
        runBlocking {
            val sound = oldCopies()
            fill("a")
            backups.create(target)
            repeat(2) {
                damage()
                backups.restore(target, evenIfDamaged = true)
                assertTrue(restartApp())
            }
            assertEquals((sound + "damaged-library.zip").toSet(), data("backup/copies").list()?.toSet())
        }

    @Test
    fun `only a restore that was applied adds a copy and deletes an old one`() =
        runBlocking {
            val sound = oldCopies().toSet()
            fill("a")
            backups.create(target)
            repeat(3) {
                backups.restore(target)
                db.close()
                assertTrue(finishWith(it to IOException("step")).first?.isFailure == true)
                db = DatabaseModule.database(app)
                assertEquals(sound, data("backup/copies").list()?.toSet())
            }
            backups.restore(target)
            assertEquals(sound, data("backup/copies").list()?.toSet())
            restartApp()
            val names = backups.copies().map { it.file.name }
            assertEquals(3 to setOf("restore-2.zip", "restore-3.zip"), names.size to names.toSet().intersect(sound))
        }

    @Test
    fun `document that cannot be written is deleted only when it was new`() =
        runBlocking {
            provider.full = true
            zip.writeText("an earlier backup")
            assertThrows(IncompleteBackupException::class.java) { runBlocking { backups.create(target) } }
            assertTrue(zip.exists())

            // As the picker makes a new document.
            val error = assertThrows(IOException::class.java) { runBlocking { backups.create(target) } }
            assertFalse(error is IncompleteBackupException)
            assertFalse(zip.exists())
        }

    @Test
    fun `document that differs without an error is kept and not called checked`() =
        runBlocking {
            provider.lostWrites = folder.newFile()
            // Nothing in it yet, as of a provider that is still storing it.
            zip.writeText("")
            assertFalse(backups.create(target))
            assertTrue(zip.exists())
        }

    @Test
    fun `backup that was cut off by a kill is noted at the next start`() =
        runBlocking {
            assertTrue(backups.create(target))
            provider.failure = IOException("offline")
            assertTrue(runCatching { backups.create(target) }.isFailure)
            noteInterruptedBackup(app)
            assertFalse(interruptedMark(app).exists())

            // The provider has emptied the document by then.
            provider.failure = Killed()
            assertThrows(Killed::class.java) { runBlocking { backups.create(target) } }
            assertFalse(interruptedMark(app).exists())
            noteInterruptedBackup(app)
            assertTrue(interruptedMark(app).exists())
            assertFalse(writingMark(app).exists())
        }

    @Test
    fun `provider that does not let the backup be read is no failure`() =
        runBlocking {
            assertTrue(backups.create(target))
            provider.readFailure = SecurityException("write only")
            assertFalse(backups.create(target))
            provider.readFailure = null
            backups.restore(target)
        }

    private fun damage() {
        db.close()
        damageIndex(app.getDatabasePath(DATABASE_NAME))
        db = DatabaseModule.database(app)
    }

    @Test
    fun `damaged database is not backed up and replaced only when told so`() =
        runBlocking {
            fill("a")
            backups.create(target)
            damage()

            // As the picker makes it.
            File(folder.root, "other.zip").createNewFile()
            val other = "content://org.example.files/other.zip".toUri()
            assertThrows(DamagedDatabaseException::class.java) { runBlocking { backups.create(other) } }
            assertFalse(File(folder.root, "other.zip").exists())

            assertThrows(DamagedDatabaseException::class.java) { runBlocking { backups.restore(target) } }
            assertEquals(emptyList<BackupCopy>(), backups.copies())
            assertFalse(restartApp())

            backups.restore(target, evenIfDamaged = true)
            restartApp()
            assertHolds("a")
            val copy = backups.copies().single()
            assertEquals(BackupCopy.Reason.DAMAGED, copy.reason)
            assertThrows(UnusableBackupException::class.java) { runBlocking { backups.restore(copy.file.toUri()) } }
            Unit
        }

    @Test
    fun `database that cannot be copied is replaced only when told so`() =
        runBlocking {
            fill("a")
            backups.create(target)
            db.bookDao().get("a")
            // The app has it open, so Android does not put an empty one in its place.
            val database = app.getDatabasePath(DATABASE_NAME)
            listOf("", "-wal").forEach { File(database.path + it).writeBytes(ByteArray(8192) { 7 }) }

            assertThrows(DamagedDatabaseException::class.java) { runBlocking { backups.restore(target) } }
            assertFalse(waitingRestore(app).exists())
            assertEquals("a", preference())

            backups.restore(target, evenIfDamaged = true)
            assertEquals(emptyList<BackupCopy>(), backups.copies())
            assertTrue(restartApp())
            assertHolds("a")
        }

    @Test
    fun `restore takes the place of settled ones that could not be deleted`() =
        runBlocking {
            fill("a")
            backups.create(target)
            listOf(undoneRestore(app), waitingRestore(app)).forEach { settled ->
                File(settled, "previous").mkdirs()
                File(settled, "previous/$DATABASE_NAME").writeText("old")
            }
            backups.restore(target)
            assertFalse(undoneRestore(app).exists())
            assertFalse(File(waitingRestore(app), "previous").exists())
            assertTrue(restartApp())
            assertHolds("a")
            assertFalse(restartApp())
        }

    @Test
    fun `database that cannot be opened for want of space is no damaged backup`() =
        runBlocking {
            fill("a")
            backups.create(target)
            val good = zip.readBytes()
            val end = String(good, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
            val source = ByteArrayInputStream(good)
            var blocked = false
            val stream =
                object : InputStream() {
                    override fun read() = source.read()

                    override fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        // All is unpacked, so what fails now is the journal of the database.
                        if (!blocked && good.size - source.available() >= end) {
                            val database = data("backup/work").walk().single { it.name == DATABASE_NAME }
                            val journal = File(database.path + "-journal").toPath()
                            // It cannot be created, as its place is a link into nowhere.
                            Files.createSymbolicLink(journal, File(folder.root, "none/journal").toPath())
                            blocked = true
                        }
                        return source.read(buffer, offset, minOf(length, 16))
                    }
                }
            shadowOf(app.contentResolver).registerInputStream(target, stream)
            assertThrows(SQLiteCantOpenDatabaseException::class.java) { runBlocking { backups.restore(target) } }
            assertTrue(blocked)
        }

    @Test
    fun `backup that does not fit in the memory is refused`() {
        val stream =
            object : InputStream() {
                override fun read(): Int = throw OutOfMemoryError()

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int = throw OutOfMemoryError()
            }
        shadowOf(app.contentResolver).registerInputStream(target, stream)
        assertThrows(UnusableBackupException::class.java) { runBlocking { backups.restore(target) } }
    }

    @Test
    fun `backup during writes holds only whole transactions`() =
        runBlocking {
            var written = 0
            val writer =
                launch(Dispatchers.IO) {
                    while (isActive) {
                        val id = "b${written++}"
                        db.withWriteTransaction {
                            db.bookDao().insert(BookEntity(id, id, BookType.NOVEL, BookFormat.EPUB, id, addedAt = 1))
                            db.readingProgressDao().upsert(ReadingProgressEntity(id, percent = 0.5, updatedAt = 1))
                        }
                    }
                }
            val counts =
                List(10) {
                    backups.create(target)
                    val copy = folder.newFile().apply { writeBytes(entry(zip, DATABASE_NAME)) }
                    AndroidSQLiteDriver().open(copy.path).use {
                        assertEquals("ok", it.text("PRAGMA integrity_check"))
                        val books = it.text("SELECT COUNT(*) FROM book")
                        assertEquals(books, it.text("SELECT COUNT(*) FROM reading_progress"))
                        checkNotNull(books).toInt()
                    }
                }
            writer.cancelAndJoin()
            assertEquals(counts.sorted(), counts)
            assertTrue("$counts", counts.last() > counts.first())
        }

    /** Like a kill, this is not caught anywhere. */
    private class Killed : Error()

    /** Has the moves with the numbers in [errors], from 0, fail; returns the result and how many moves were begun. */
    private fun finishWith(vararg errors: Pair<Int, Throwable>): Pair<Result<Boolean>?, Int> {
        var moves = 0
        val result =
            try {
                finishRestore(app) { file, target ->
                    val error = errors.toMap()[moves++]
                    if (error != null) throw error
                    moveTo(file, target)
                }
            } catch (_: Killed) {
                null
            }
        return result to moves
    }

    @Test
    fun `restore ends complete after a kill and undone after a failure at any step`() =
        runBlocking {
            fill("a")
            backups.create(target)
            reinstall()
            fill("b")
            backups.restore(target)
            val database = app.getDatabasePath(DATABASE_NAME)
            val log = File(database.path + "-wal")
            // As after a kill: the old data is partly in the log.
            val killed = listOf(database, log).associateWith { it.readBytes() }
            assertTrue(log.length() > 0)
            db.close()
            killed.forEach { (file, content) -> file.writeBytes(content) }
            val places = listOf(app.filesDir, checkNotNull(database.parentFile))
            val saved = places.associateWith { place -> folder.newFolder().also { place.copyRecursively(it, true) } }

            fun reset() {
                db.close()
                saved.forEach { (place, copy) ->
                    place.deleteRecursively()
                    copy.copyRecursively(place)
                }
            }

            suspend fun assertEnd(
                step: String,
                name: String,
                result: Result<Boolean>?,
            ) {
                assertEquals(step, name == "a", result?.getOrNull() == true)
                assertEquals(step, name == "b", failureMark(app).exists())
                assertEquals(
                    step,
                    if (name == "a") listOf("copies") else emptyList(),
                    data("backup").list()?.toList().orEmpty() - listOf("work", "failed"),
                )
                db = DatabaseModule.database(app)
                if (name == "a") assertHolds("a") else assertHolds("b", "/data/user/10/other/files/thumbs/b-$COVER")
            }

            reset()
            val (done, steps) = finishWith()
            assertEnd("no error", "a", done)
            // Two for each of 4 parts, one for the log, and the last one clears up.
            assertTrue("$steps", steps >= 10)

            for (step in 0 until steps) {
                reset()
                assertNull(finishWith(step to Killed()).first.takeIf { step < steps - 1 })
                assertEnd("killed at $step", "a", finishRestore(app))
            }
            for (step in 0 until steps - 1) {
                reset()
                val (undone, all) = finishWith(step to IOException("step"))
                assertEnd("failed at $step", "b", undone)
                // From the move that turns it around.
                for (next in step + 1 until all) {
                    reset()
                    assertNull(finishWith(step to IOException("step"), next to Killed()).first)
                    val turned = next > step + 1
                    assertEnd("failed at $step, killed at $next", if (turned) "b" else "a", finishRestore(app))
                }
            }
        }

    @Test
    fun `old data that cannot be deleted does not stop a restore`() =
        runBlocking {
            fill("a")
            backups.create(target)
            backups.restore(target)
            val locked = data("thumbs/locked").apply { mkdir() }
            File(locked, "x").writeText("x")
            locked.setWritable(false)
            try {
                repeat(2) { assertEquals(it == 0, restartApp()) }
                assertHolds("a")
            } finally {
                data("backup/work").walk().forEach { it.setWritable(true) }
            }
        }

    @Test
    fun `kill before the last step of the preparation leaves the old data`() =
        runBlocking {
            fill("a")
            data("backup/work/123/data/thumbs").mkdirs()
            assertFalse(restartApp())
            assertHolds("a", coverPath = "/data/user/10/other/files/thumbs/a-$COVER")
            assertFalse(data("backup/work").exists())
        }

    /** Leaves a database of [version] as a killed app does: the book is only in the log. */
    private suspend fun killedAt(version: Int) {
        db.close()
        val database = app.getDatabasePath(DATABASE_NAME)
        val old = app.getDatabasePath(OLD_DATABASE)
        older.createDatabase(version).close()
        AndroidSQLiteDriver().open(old.path).use {
            assertEquals("wal", it.text("PRAGMA journal_mode = WAL"))
            it.execSQL(
                "INSERT INTO book (id, identity, type, format, title, status, addedAt, metadataLocked) " +
                    "VALUES ('b1', 'epub:1', 'NOVEL', 'EPUB', 'Judul', 'READING', 1, 0)",
            )
            assertFalse(String(old.readBytes(), Charsets.ISO_8859_1).contains("Judul"))
            listOf("", "-wal").forEach { part ->
                File(old.path + part).copyTo(File(database.path + part), overwrite = true)
            }
        }
        db = DatabaseModule.database(app)
    }

    @Test
    fun `app copies its data with the log before it upgrades the database`() =
        runBlocking {
            data("fonts").mkdirs()
            data("fonts/a-$FONT").writeText("a")
            killedAt(3)

            assertEquals("Judul", db.bookDao().get("b1")?.title)

            val copy = backups.copies().single()
            assertEquals(BackupCopy.Reason.UPGRADE, copy.reason)
            val copied = folder.newFile().apply { writeBytes(entry(copy.file, DATABASE_NAME)) }
            AndroidSQLiteDriver().open(copied.path).use {
                assertEquals(3, it.schemaVersion())
                assertEquals("Judul", it.text("SELECT title FROM book"))
            }
            assertTrue("fonts/a-$FONT" in entries(copy.file))

            // Nothing to upgrade any more.
            copy.file.delete()
            restartApp()
            db.bookDao().get("b1")
            assertEquals(emptyList<BackupCopy>(), backups.copies())
        }

    @Test
    fun `upgrade goes on when the copy fails`() =
        runBlocking {
            killedAt(3)
            data("backup").writeText("a file where the directory should be")
            assertEquals("Judul", db.bookDao().get("b1")?.title)
        }

    @Test
    fun `only the newest copies of each reason stay`() {
        fun keep(
            reason: BackupCopy.Reason,
            name: String,
            time: Long,
        ) = keepCopy(app, folder.newFile().apply { setLastModified(time) }, reason, name)

        keep(BackupCopy.Reason.UPGRADE, "3", time = 1_000)
        (2..5).forEach { keep(BackupCopy.Reason.RESTORE, "$it", time = it * 1_000L) }
        // The clock was set back.
        keep(BackupCopy.Reason.RESTORE, "6", time = 500)

        assertEquals(
            listOf("restore-5.zip", "restore-4.zip", "upgrade-3.zip", "restore-6.zip"),
            listCopies(app).map { it.file.name },
        )
    }
}
