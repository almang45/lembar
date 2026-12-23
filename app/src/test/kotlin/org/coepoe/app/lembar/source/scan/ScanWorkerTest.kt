package org.coepoe.app.lembar.source.scan

import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.LembarApp
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test
    fun `worker gets its scanner from Hilt`() {
        val worker = TestListenableWorkerBuilder<ScanWorker>(RuntimeEnvironment.getApplication()).build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
    }
}
