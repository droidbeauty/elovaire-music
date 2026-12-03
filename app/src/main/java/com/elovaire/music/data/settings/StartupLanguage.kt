package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import java.io.IOException
import kotlinx.coroutines.flow.first

/** Reads only the existing language preference without constructing the normal app container. */
internal suspend fun startupLanguage(context: Context): AppLanguage {
    val deviceLanguage = appLanguageForDeviceLocale(context.resources.configuration.locales[0])
    val saved = try {
        context.elovaireSettingsDataStore().data.first()[stringPreferencesKey(KEY_APP_LANGUAGE)]
    } catch (_: IOException) {
        null
    }
    return resolveSavedAppLanguage(saved) { deviceLanguage }
}
