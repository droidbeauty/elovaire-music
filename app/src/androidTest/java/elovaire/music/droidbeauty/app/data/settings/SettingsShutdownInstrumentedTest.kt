package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsShutdownInstrumentedTest {
    @Test
    fun interleavedSettingsAndConcurrentReleasePreserveEveryFinalValue() = withStore { context, store ->
        val seed = 0x15c0de
        val random = Random(seed)
        val preferences = PreferenceStore(context, settingsDataStore = store)
        var volume = 0.25f
        var awake = true
        var crossfade = true
        var normalization = true
        try {
            preferences.setPlaybackVolume(volume)
            preferences.setKeepScreenAwake(awake)
            preferences.setCrossfadeEnabled(crossfade)
            preferences.setVolumeNormalizationEnabled(normalization)
            repeat(1024) { step ->
                when (random.nextInt(4)) {
                    0 -> {
                        volume = random.nextInt(1, 64) / 64f
                        preferences.setPlaybackVolume(volume)
                    }
                    1 -> {
                        awake = !awake
                        preferences.setKeepScreenAwake(awake)
                    }
                    2 -> {
                        crossfade = !crossfade
                        preferences.setCrossfadeEnabled(crossfade)
                    }
                    else -> {
                        normalization = !normalization
                        preferences.setVolumeNormalizationEnabled(normalization)
                    }
                }
                val trace = "seed=$seed step=$step"
                assertEquals(trace, awake, preferences.keepScreenAwake.value)
                assertEquals(trace, crossfade, preferences.crossfadeEnabled.value)
                assertEquals(trace, normalization, preferences.volumeNormalizationEnabled.value)
            }
            val drains = coroutineScope {
                List(8) { async(Dispatchers.Default) { preferences.release() } }.awaitAll()
            }
            drains.forEach { assertSame(drains.first(), it) }
            assertEquals(SettingsDrainResult.Drained, drains.first().await())
            val saved = store.data.first()
            assertEquals(volume, saved[floatPreferencesKey("playback_volume")])
            assertEquals(awake, saved[booleanPreferencesKey("keep_screen_awake")])
            assertEquals(crossfade, saved[booleanPreferencesKey("crossfade_enabled")])
            assertEquals(normalization, saved[booleanPreferencesKey("volume_normalization_enabled")])
            assertFalse(saved.asMap().keys.any { it.name == "gapless_playback_enabled" })
        } finally {
            preferences.release().await()
        }
    }

    @Test
    fun blockedPersistencePreservesLastValuesAndClosesAdmission() = withStore { context, store ->
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val writes = AtomicInteger()
        val delayed = object : DataStore<Preferences> by store {
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                writes.incrementAndGet()
                entered.complete(Unit)
                resume.await()
                return store.updateData(transform)
            }
        }
        val preferences = PreferenceStore(context, settingsDataStore = delayed)
        try {
            preferences.setPlaybackVolume(0.25f)
            entered.await()
            repeat(256) { index ->
                preferences.setPlaybackVolume(index / 256f)
                if (index == 30) preferences.setKeepScreenAwake(true)
            }
            val drain = preferences.release()
            assertSame(drain, preferences.release())
            assertFalse(drain.isCompleted)
            resume.complete(Unit)
            assertEquals(SettingsDrainResult.Drained, drain.await())
            val stored = store.data.first()
            assertEquals(255 / 256f, stored[floatPreferencesKey("playback_volume")])
            assertEquals(true, stored[booleanPreferencesKey("keep_screen_awake")])
            preferences.setKeepScreenAwake(false)
            assertEquals(true, preferences.keepScreenAwake.value)
            assertTrue("Expected a bounded burst, got ${writes.get()} writes", writes.get() <= 4)
        } finally {
            resume.complete(Unit)
            preferences.release().await()
        }
    }

    @Test
    fun releaseMirrorsTheLastDurableEditBeforeOwnerFinishes() = withStore { context, store ->
        val language = stringPreferencesKey("app_language")
        store.edit { it[language] = "English" }
        val parent = SupervisorJob()
        val owner = PortableSettingsBackup(context, ownerScope = CoroutineScope(parent), settingsDataStore = store)
        try {
            owner.start()
            store.edit { it[language] = "German" }
            val result = owner.release()
            assertSame(result, owner.release())
            result.await()
            parent.complete()
            parent.join()
            val mirror = context.getSharedPreferences("portable_settings", Context.MODE_PRIVATE)
            assertEquals("German", mirror.getString(language.name, null))
        } finally {
            parent.cancelAndJoin()
        }
    }

    private fun withStore(block: suspend (Context, DataStore<Preferences>) -> Unit): Unit = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "shutdown-${UUID.randomUUID()}-"
        val names = mutableSetOf<String>()
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                synchronized(names) { names.add(prefix + name) }
                return target.getSharedPreferences(prefix + name, mode)
            }
        }
        val job = SupervisorJob()
        val file = target.cacheDir.resolve("$prefix.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
        try {
            withTimeout(20_000) { block(context, store) }
        } finally {
            job.cancelAndJoin()
            names.forEach { target.deleteSharedPreferences(it) }
            file.delete()
        }
    }
}
