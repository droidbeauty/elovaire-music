package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudiobookAndPlaylistSettingsInstrumentedTest {
    @Test
    fun updatesAreClampedAndPersisted(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dataStore = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(dataStore.data.first())
        val settings = PreferenceStore(context, initialSettings = original)
        try {
            settings.setAudiobookRewindSeconds(1)
            settings.setAudiobookForwardSeconds(100)
            settings.setAudiobookResumePlayback(false)
            settings.setAudiobookRewindOnResume(true)
            settings.setSmartPlaylistEnabled(BuiltInSmartPlaylistType.Favorites, false)
            settings.setSmartPlaylistEnabled(BuiltInSmartPlaylistType.Favorites, true)
            settings.setSmartPlaylistMaxSongs(100)
            assertEquals(5, settings.audiobookSettings.value.rewindSeconds)
            assertEquals(30, settings.audiobookSettings.value.forwardSeconds)
            assertFalse(settings.audiobookSettings.value.resumePlayback)
            assertTrue(settings.audiobookSettings.value.rewindOnResume)
            assertTrue(BuiltInSmartPlaylistType.Favorites in settings.smartPlaylistEnabledTypes.value)
            assertEquals(50, settings.smartPlaylistMaxSongs.value)
            assertEquals(SettingsDrainResult.Drained, settings.release().await())
            val saved = SettingsSnapshot(dataStore.data.first())
            assertEquals(5, saved.getInt("audiobook_rewind_seconds", 0))
            assertEquals(30, saved.getInt("audiobook_forward_seconds", 0))
            assertEquals(50, saved.getInt("smart_playlist_max_songs", 0))
            assertTrue(saved.getString("smart_playlist_enabled_types", "")!!.contains("Favorites"))
        } finally {
            settings.release().await()
            dataStore.editSettings {
                listOf("audiobook_rewind_seconds", "audiobook_forward_seconds", "smart_playlist_max_songs").forEach { key ->
                    if (original.contains(key)) putInt(key, original.getInt(key, 0)) else remove(key)
                }
                listOf("audiobook_resume_playback", "audiobook_rewind_on_resume").forEach { key ->
                    if (original.contains(key)) putBoolean(key, original.getBoolean(key, false)) else remove(key)
                }
                val types = "smart_playlist_enabled_types"
                if (original.contains(types)) original.getString(types, null)?.let { putString(types, it) } else remove(types)
            }
        }
    }
}
