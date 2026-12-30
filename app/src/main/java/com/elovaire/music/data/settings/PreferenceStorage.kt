package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.content.SharedPreferences

internal class PreferenceStorage(context: Context) {
    val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCE_FILE_NAME, Context.MODE_PRIVATE)

    companion object {
        const val PREFERENCE_FILE_NAME = "elovaire_preferences"
    }
}

// KTX edit(commit = true) discards the result needed by durable writes.
internal inline fun SharedPreferences.Editor.commitChanges(change: SharedPreferences.Editor.() -> Unit): Boolean {
    change()
    return commit()
}
