package elovaire.music.droidbeauty.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferenceStoreOrderingInstrumentedTest {
    @Test
    fun delayedEmissionDoesNotReplacePersistedLocalEdit(): Unit = runBlocking {
        val rewind = intPreferencesKey("audiobook_rewind_seconds")
        val online = booleanPreferencesKey("online_services_enabled")
        val initial = preferencesOf(
            rewind to 15,
            online to true,
            stringPreferencesKey("library_folders") to "",
        )
        val dataStore = ControllableSettingsDataStore(initial)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = PreferenceStore(context, initialSettings = SettingsSnapshot(initial), settingsDataStore = dataStore)
        try {
            dataStore.updateData { it.toMutablePreferences().apply { this[online] = false } }
            withTimeout(10_000) { settings.onlineServicesEnabled.first { !it } }
            dataStore.updateData { it.toMutablePreferences().apply { this[online] = true } }
            withTimeout(10_000) { settings.onlineServicesEnabled.first { it } }
            settings.setAudiobookRewindSeconds(1)
            withTimeout(10_000) { dataStore.latest.first { it[rewind] == 5 } }
            dataStore.publishDelayed(
                latest = dataStore.latest.value.toMutablePreferences().apply { this[online] = false },
                delayed = initial.toMutablePreferences().apply { this[online] = false },
            )
            withTimeout(10_000) { settings.onlineServicesEnabled.first { !it } }
            assertEquals(5, settings.audiobookSettings.value.rewindSeconds)
        } finally {
            settings.release().await()
        }
    }

    @Test
    fun externalUpdateConvergesAfterPendingLocalWrite(): Unit = runBlocking {
        val rewind = intPreferencesKey("audiobook_rewind_seconds")
        val online = booleanPreferencesKey("online_services_enabled")
        val initial = preferencesOf(
            rewind to 15,
            online to true,
            stringPreferencesKey("library_folders") to "",
        )
        val dataStore = ControllableSettingsDataStore(initial)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = PreferenceStore(context, initialSettings = SettingsSnapshot(initial), settingsDataStore = dataStore)
        val write = dataStore.blockNextWrite()
        try {
            settings.setAudiobookRewindSeconds(1)
            withTimeout(10_000) { write.started.await() }
            dataStore.updateData { it.toMutablePreferences().apply { this[online] = false } }
            write.resume.complete(Unit)
            withTimeout(10_000) { settings.onlineServicesEnabled.first { !it } }
            withTimeout(10_000) { dataStore.latest.first { it[rewind] == 5 } }
            assertEquals(5, settings.audiobookSettings.value.rewindSeconds)
        } finally {
            write.resume.complete(Unit)
            settings.release().await()
        }
    }
}

private class ControllableSettingsDataStore(initial: Preferences) : DataStore<Preferences> {
    class BlockedWrite(val started: CompletableDeferred<Unit>, val resume: CompletableDeferred<Unit>)

    val latest = MutableStateFlow(initial)
    private val changes = MutableSharedFlow<Preferences>(extraBufferCapacity = 16)
    private val mutex = Mutex()
    private val nextWrite = AtomicReference<BlockedWrite?>(null)
    override val data: Flow<Preferences> = changes.onSubscription { emit(latest.value) }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        nextWrite.getAndSet(null)?.let { write ->
            write.started.complete(Unit)
            write.resume.await()
        }
        return mutex.withLock {
            transform(latest.value).also { updated ->
                latest.value = updated
                changes.emit(updated)
            }
        }
    }

    fun blockNextWrite(): BlockedWrite = BlockedWrite(CompletableDeferred(), CompletableDeferred()).also {
        check(nextWrite.compareAndSet(null, it))
    }

    suspend fun publishDelayed(latest: Preferences, delayed: Preferences) {
        mutex.withLock { this.latest.value = latest }
        changes.emit(delayed)
    }
}
