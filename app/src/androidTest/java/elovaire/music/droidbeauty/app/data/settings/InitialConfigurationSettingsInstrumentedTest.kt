package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InitialConfigurationSettingsInstrumentedTest {
    @Test
    fun configurationChoiceAndCompletionPersist(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dataStore = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(dataStore.data.first())
        val settings = PreferenceStore(context, initialSettings = original)
        try {
            settings.finishInitialConfiguration()
            settings.beginInitialConfiguration()
            assertEquals(true, settings.initialConfigurationPending.value)
            assertFalse(settings.initialConfigurationOnlineChoiceMade.value)
            settings.chooseOnlineServices(false)
            assertFalse(settings.onlineServicesEnabled.value)
            assertTrue(settings.initialConfigurationOnlineChoiceMade.value)
            settings.finishInitialConfiguration()
            assertEquals(false, settings.initialConfigurationPending.value)
            assertEquals(SettingsDrainResult.Drained, settings.release().await())
            val saved = SettingsSnapshot(dataStore.data.first())
            assertFalse(saved.getBoolean("initial_configuration_pending", true))
            assertTrue(saved.getBoolean("initial_configuration_online_choice_made", false))
            assertFalse(saved.getBoolean("online_services_enabled", true))
        } finally {
            settings.release().await()
            dataStore.editSettings {
                listOf("initial_configuration_pending", "initial_configuration_online_choice_made", "online_services_enabled")
                    .forEach { key ->
                        if (original.contains(key)) putBoolean(key, original.getBoolean(key, false)) else remove(key)
                    }
            }
        }
    }
}
