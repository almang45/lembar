package org.coepoe.app.lembar

import android.app.Application
import android.content.Context
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import org.coepoe.app.lembar.backup.finishRestore
import org.coepoe.app.lembar.log.JsonFileTree
import org.coepoe.app.lembar.log.RollingLogFile
import timber.log.Timber
import java.io.File

private const val LOG_FILE_MAX_BYTES = 1L shl 20

@HiltAndroidApp
class LembarApp : Application() {
    private var restored = false

    // Not in onCreate: WorkManager starts before it, and its scan opens the database.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        restored = finishRestore(this)
    }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        Timber.plant(
            JsonFileTree(
                file = RollingLogFile(File(filesDir, "logs"), LOG_FILE_MAX_BYTES),
                minPriority = if (BuildConfig.DEBUG) Log.VERBOSE else Log.INFO,
            ),
        )
        Timber.i("app started %s", BuildConfig.VERSION_NAME)
        if (restored) Timber.i("restore finished")
    }
}
