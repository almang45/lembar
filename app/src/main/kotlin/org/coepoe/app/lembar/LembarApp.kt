package org.coepoe.app.lembar

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

@HiltAndroidApp
class LembarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // shortcut: spike logs in release too (for R8 measurements); F0.5 replaces this with the JSON tree.
        Timber.plant(Timber.DebugTree())
    }
}
