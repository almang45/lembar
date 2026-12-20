package org.coepoe.app.lembar.spike

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import timber.log.Timber

// shortcut: one book, SharedPreferences; F2 keeps Locator JSON per book in Room (`reading_progress`).
class SpikeStore(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("readium_spike", Context.MODE_PRIVATE)

    var uri: Uri?
        get() = prefs.getString(KEY_URI, null)?.toUri()
        set(value) = prefs.edit { putString(KEY_URI, value?.toString()) }

    var locator: Locator?
        get() =
            prefs.getString(KEY_LOCATOR, null)?.let { json ->
                try {
                    Locator.fromJSON(JSONObject(json))
                } catch (e: JSONException) {
                    Timber.w(e, "Stored locator is not valid JSON, ignoring it")
                    null
                }
            }
        set(value) = prefs.edit { putString(KEY_LOCATOR, value?.toJSON()?.toString()) }

    var fontSize: Double
        get() = prefs.getFloat(KEY_FONT_SIZE, 1f).toDouble()
        set(value) = prefs.edit { putFloat(KEY_FONT_SIZE, value.toFloat()) }

    private companion object {
        const val KEY_URI = "uri"
        const val KEY_LOCATOR = "locator"
        const val KEY_FONT_SIZE = "font_size"
    }
}
