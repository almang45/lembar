package org.coepoe.app.lembar.source.scan

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import timber.log.Timber
import javax.inject.Inject

private const val WORK_NAME = "scan"
private const val STALE_ONLY = "staleOnly"

/** Starts [ScanWorker]. All scans share one unique work, so two never run at the same time. */
class ScanScheduler
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val workManager get() = WorkManager.getInstance(context)

        val scanning: Flow<Boolean>
            get() =
                workManager
                    .getWorkInfosForUniqueWorkFlow(WORK_NAME)
                    .map { works -> works.any { !it.state.isFinished } }

        /** Queued behind a running scan, which may have started before the source at hand was added. */
        fun scanNow() = enqueue(staleOnly = false, ExistingWorkPolicy.APPEND_OR_REPLACE)

        /** For every return to the foreground: does nothing for sources scanned in the last 15 minutes. */
        fun scanIfStale() = enqueue(staleOnly = true, ExistingWorkPolicy.KEEP)

        private fun enqueue(
            staleOnly: Boolean,
            policy: ExistingWorkPolicy,
        ) {
            val request =
                OneTimeWorkRequestBuilder<ScanWorker>().setInputData(workDataOf(STALE_ONLY to staleOnly)).build()
            workManager.enqueueUniqueWork(WORK_NAME, policy, request)
        }
    }

/**
 * shortcut: not a foreground service, so the system may stop a scan after 10 minutes; WorkManager then starts it
 * again and it skips what is already stored. Revisit if a first scan of a real library takes longer.
 */
class ScanWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun scanner(): LibraryScanner
    }

    // A database failure must end in our log, not only in WorkManager's.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun doWork(): Result {
        val scanner = EntryPointAccessors.fromApplication<Dependencies>(applicationContext).scanner()
        val notification = ScanNotification(applicationContext)
        return try {
            val report = scanner.scan(inputData.getBoolean(STALE_ONLY, false), notification::show)
            Timber.i("scan done: %d stored, %d failed, %d missing", report.stored, report.failed, report.missing)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e("scan failed: %s", e.javaClass.simpleName)
            // A failure would also cancel the scans queued behind this one.
            Result.success()
        } finally {
            notification.cancel()
        }
    }
}
