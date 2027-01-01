package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrossfadeSettingsInstrumentedTest {
    @Test
    fun nonFinitePlaybackVolumeCannotReachThePlayer() {
        for (invalid in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            assertEquals(1f, SettingsSnapshot(mapOf("playback_volume" to invalid)).loadPlaybackVolume(), 0f)
        }
        assertEquals(0f, SettingsSnapshot(mapOf("playback_volume" to 0f)).loadPlaybackVolume(), 0f)
    }


    @Test
    fun crossfadeChangesPersistWhenTheStoreIsReleased(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dataStore = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(dataStore.data.first())
        val settings = PreferenceStore(context, initialSettings = original)
        try {
            settings.setCrossfadeEnabled(true)
            settings.setCrossfadeDurationMs(2_000L)
            settings.setCrossfadeDurationMs(4_000L)
            settings.setCrossfadeSilenceThresholdDb(-65f)
            settings.setCrossfadeSilenceThresholdDb(-70f)
            assertTrue(settings.crossfadeEnabled.value)
            assertEquals(4_000L, settings.crossfadeDurationMs.value)
            assertEquals(-70f, settings.crossfadeSilenceThresholdDb.value, 0.001f)
            assertEquals(SettingsDrainResult.Drained, settings.release().await())
            val saved = SettingsSnapshot(dataStore.data.first())
            assertTrue(saved.getBoolean("crossfade_enabled", false))
            assertEquals(4_000L, saved.getLong("crossfade_duration_ms", 0L))
            assertEquals(-70f, saved.getFloat("crossfade_silence_threshold_db", 0f), 0.001f)
        } finally {
            settings.release().await()
            dataStore.editSettings {
                listOf("crossfade_enabled", "gapless_playback_enabled").forEach { key ->
                    if (original.contains(key)) putBoolean(key, original.getBoolean(key, false)) else remove(key)
                }
                val duration = "crossfade_duration_ms"
                if (original.contains(duration)) putLong(duration, original.getLong(duration, 0L)) else remove(duration)
                val threshold = "crossfade_silence_threshold_db"
                if (original.contains(threshold)) putFloat(threshold, original.getFloat(threshold, 0f)) else remove(threshold)
            }
        }
    }
}
