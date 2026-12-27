package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HarmonicSettingsInstrumentedTest {
    @Test
    fun settingsAndPresetsRoundTripAndLegacyPresetsRemainDisabled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val legacy = """[{"name":"Legacy","settings":{"bass":0.2}}]"""
        val first = PreferenceStore(context, initialSettings = SettingsSnapshot(mapOf("eq_custom_presets" to legacy)))
        assertFalse(first.eqSettings.value.harmonicEnabled)
        assertFalse(first.eqCustomPresets.value.single().settings.harmonicEnabled)
        first.updateBand(0, 0.4f)
        assertEquals(0.375f, first.eqSettings.value.bands[0], 0.0001f)
        first.updateSpaciousnessMode(SpaciousnessMode.StereoWidth)
        assertEquals(SpaciousnessMode.StereoWidth, first.eqSettings.value.spaciousnessMode)
        first.updateSpaciousnessMode(SpaciousnessMode.StereoWidth)
        assertEquals(SpaciousnessMode.Off, first.eqSettings.value.spaciousnessMode)
        val selected = EqSettings(harmonicEnabled = true, harmonicAmount = 0.63f)
        first.setEqSettings(selected)
        first.saveEqCustomPreset("Enhanced", selected)
        first.renameEqCustomPreset("Enhanced", "legacy")
        assertEquals(2, first.eqCustomPresets.value.size)
        first.renameEqCustomPreset("Enhanced", "Evening")
        assertFalse(first.eqCustomPresets.value.any { it.name == "Enhanced" })
        val drain = first.release()
        assertSame(drain, first.release())
        assertEquals(SettingsDrainResult.Drained, drain.await())
        val restored = PreferenceStore(context, initialSettings = SettingsSnapshot(context.elovaireSettingsDataStore().data.first()))
        assertTrue(restored.eqSettings.value.harmonicEnabled)
        assertEquals(0.63f, restored.eqSettings.value.harmonicAmount, 0.0001f)
        assertFalse(restored.eqCustomPresets.value.first { it.name == "Legacy" }.settings.harmonicEnabled)
        assertEquals(EqValuePolicy.sanitize(selected), restored.eqCustomPresets.value.first { it.name == "Evening" }.settings)
        assertEquals(SettingsDrainResult.Drained, restored.release().await())
    }
}
