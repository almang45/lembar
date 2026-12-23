package org.coepoe.app.lembar.source.scan

import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.LembarApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
// The real application, because the worker takes the scanner from its Hilt graph.
@Config(application = LembarApp::class)
class ScanWorkerTest {
    @After
    fun tearDown() = Timber.uprootAll()

    private val app = RuntimeEnvironment.getApplication()
    private val logs = mutableListOf<String>()

    private fun run(): ListenableWorker.Result {
        Timber.plant(
            object : Timber.Tree() {
                override fun log(
                    priority: Int,
                    tag: String?,
                    message: String,
                    t: Throwable?,
                ) {
                    logs += message
                }
            },
        )
        return runBlocking { TestListenableWorkerBuilder<ScanWorker>(app).build().doWork() }
    }

    @Test
    fun `worker gets its scanner from Hilt`() {
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(listOf("scan done: 0 stored, 0 failed, 0 missing"), logs)
    }

    @Test
    fun `broken database is logged and does not fail the scans queued behind`() {
        // A directory in place of the file: the database cannot be opened.
        app.getDatabasePath("lembar.db").mkdirs()

        assertEquals(ListenableWorker.Result.success(), run())
        assertTrue(logs.toString(), logs.any { it.startsWith("scan failed: ") })
    }
}
