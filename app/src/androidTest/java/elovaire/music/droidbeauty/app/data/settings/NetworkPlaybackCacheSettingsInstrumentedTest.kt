package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkPlaybackCacheSettingsInstrumentedTest {
    @Test
    fun settingsPersistAndRestoreWithBoundedSize(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(store.data.first())
        val enabledKey = "network_playback_cache_enabled"
        val sizeKey = "network_playback_cache_size_mib"
        try {
            val legacy = PreferenceStore(context, initialSettings = SettingsSnapshot(mapOf(sizeKey to 1_000)))
            assertEquals(1_024, legacy.networkPlaybackCacheSizeMiB.value)
            assertEquals(SettingsDrainResult.Drained, legacy.release().await())
            val first = PreferenceStore(context, initialSettings = original)
            first.setNetworkPlaybackCacheEnabled(false)
            first.setNetworkPlaybackCacheSizeMiB(64)
            assertEquals(256, first.networkPlaybackCacheSizeMiB.value)
            first.setNetworkPlaybackCacheSizeMiB(Int.MAX_VALUE)
            assertEquals(SettingsDrainResult.Drained, first.release().await())
            val restored = PreferenceStore(context, initialSettings = SettingsSnapshot(store.data.first()))
            assertEquals(false, restored.networkPlaybackCacheEnabled.value)
            assertEquals(NetworkPlaybackCacheSizePolicy.MAX_MIB, restored.networkPlaybackCacheSizeMiB.value)
            assertEquals(SettingsDrainResult.Drained, restored.release().await())
        } finally {
            store.editSettings {
                if (original.contains(enabledKey)) putBoolean(enabledKey, original.getBoolean(enabledKey, true))
                else remove(enabledKey)
                if (original.contains(sizeKey)) putInt(sizeKey, original.getInt(sizeKey, NetworkPlaybackCacheSizePolicy.DEFAULT_MIB))
                else remove(sizeKey)
            }
        }
    }
}
