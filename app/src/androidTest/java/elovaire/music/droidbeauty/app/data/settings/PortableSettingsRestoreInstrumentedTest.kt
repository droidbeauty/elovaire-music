package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortableSettingsRestoreInstrumentedTest {
    @Test
    fun startupLanguageIgnoresMistypedMigratedValues() {
        assertEquals(null, preferencesOf(booleanPreferencesKey(KEY_APP_LANGUAGE) to true).savedLanguageName())
        assertEquals("German", preferencesOf(stringPreferencesKey(KEY_APP_LANGUAGE) to "German").savedLanguageName())
    }

    @Test
    fun existingSettingsWinAndEmptySettingsRestoreTheBackup() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "settings-restore-${UUID.randomUUID()}-"
        val directory = File(target.cacheDir, prefix).apply { check(mkdirs()) }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                target.getSharedPreferences(prefix + name, mode)
        }
        val key = stringPreferencesKey("app_language")
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { directory.resolve("test.preferences_pb") }
        fun newOwner() = PortableSettingsBackup(context, ownerScope = scope, settingsDataStore = store)
        val backup = context.getSharedPreferences("portable_settings", Context.MODE_PRIVATE)
        val mirrored = CompletableDeferred<Unit>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, changed ->
            if (changed == key.name && preferences.getString(key.name, null) == "English") {
                mirrored.complete(Unit)
            }
        }
        backup.registerOnSharedPreferenceChangeListener(listener)
        var owner: PortableSettingsBackup? = null
        try {
            check(backup.edit().putString(key.name, "Polish").commit())
            store.edit { it[key] = "English" }
            owner = newOwner().also { it.start() }
            withTimeout(10_000) { mirrored.await() }
            assertEquals("English", store.data.first()[key])
            owner.release().await()

            store.edit { it.clear() }
            check(backup.edit().clear().putString(key.name, "Polish").commit())
            owner = newOwner().also { it.start() }
            val restored = withTimeout(10_000) { store.data.first { it[key] == "Polish" } }
            assertEquals("Polish", restored[key])
            owner.release().await()
            owner = newOwner()
            owner.checkpointBootSettings(mapOf(key.name to "German"))
            owner.flushBootSnapshot()
            owner.release().await()

            store.edit { it.clear() }
            check(backup.edit().clear().putString(key.name, "Polish").commit())
            owner = newOwner().also { it.start() }
            val bootRestored = withTimeout(10_000) { store.data.first { it[key] == "German" } }
            assertEquals("German", bootRestored[key])
            owner.release().await()

            store.edit { it.clear() }
            val boot = context.getSharedPreferences("settings_boot_snapshot", Context.MODE_PRIVATE)
            owner = newOwner()
            owner.checkpointBootSettings(emptyMap())
            owner.release().await()
            newOwner().also { it.start() }.release().await()
            assertEquals(null, store.data.first()[key])

            check(boot.edit().clear().commit())
            check(backup.edit().clear().putString(key.name, "Polish")
                .putString("_format_version", "broken").putBoolean("_checksum", false).commit())
            newOwner().also { it.start() }.release().await()
            assertEquals(null, store.data.first()[key])

            for (file in listOf(backup, boot)) {
                check(file.edit().clear().putInt("_format_version", 99).putString(key.name, "Future").commit())
            }
            owner = newOwner().also { it.start() }
            owner.checkpointBootSettings(mapOf(key.name to "German"))
            owner.release().await()
            for (file in listOf(backup, boot)) {
                assertEquals(99, file.getInt("_format_version", 0))
                assertEquals("Future", file.getString(key.name, null))
                check(file.edit().clear().commit())
            }

            val style = stringPreferencesKey("now_playing_bar_style")
            val selected = booleanPreferencesKey("album_collection_layout_mode_user_selected")
            store.edit {
                it[style] = "Floating"
                it[selected] = true
                it[key] = "German"
            }
            newOwner().also { it.start() }.release().await()
            store.edit { it.clear() }
            newOwner().also { it.start() }.release().await()
            assertEquals("Floating", store.data.first()[style])
            assertEquals(true, store.data.first()[selected])
            store.edit { it.clear() }
            val committed = CompletableDeferred<Preferences>()
            val concurrentStore = object : DataStore<Preferences> by store {
                override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                    store.edit { it[key] = "English" }
                    return store.updateData(transform).also { committed.complete(it) }
                }
            }
            owner = PortableSettingsBackup(context, ownerScope = scope, settingsDataStore = concurrentStore)
            owner.start()
            assertEquals("English", withTimeout(10_000) { committed.await() }[key])
        } finally {
            owner?.release()?.await()
            job.cancelAndJoin()
            backup.unregisterOnSharedPreferenceChangeListener(listener)
            target.deleteSharedPreferences(prefix + "portable_settings")
            target.deleteSharedPreferences(prefix + "settings_boot_snapshot")
            directory.deleteRecursively()
        }
    }
}
