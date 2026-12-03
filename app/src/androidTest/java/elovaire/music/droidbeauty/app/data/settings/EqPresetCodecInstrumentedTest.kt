package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.EqCustomPreset
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EqPresetCodecInstrumentedTest {
    @Test
    fun currentPresetRoundTripsWithoutChangingEnhancementSettings() {
        val expected = listOf(EqCustomPreset("Warm", EqSettings(spaciousness = 0.25f, harmonicEnabled = true, harmonicAmount = 0.63f)))
        assertEquals(expected, EqPresetCodec.decode(EqPresetCodec.encode(expected), 18))
    }

    @Test
    fun legacyAndInvalidPresetsKeepTheirExistingFallbacks() {
        val legacy = """[{"name":" Legacy ","settings":{"bands":[0.25]}}]"""
        val decoded = EqPresetCodec.decode(legacy, 18)
        assertEquals("Legacy", decoded.single().name)
        assertEquals(18, decoded.single().settings.bands.size)
        assertEquals(0.25f, decoded.single().settings.bands.first(), 0.0001f)
        assertFalse(decoded.single().settings.harmonicEnabled)
        assertEquals(0.5f, decoded.single().settings.harmonicAmount, 0.0001f)
        assertTrue(EqPresetCodec.decode("not json", 18).isEmpty())
        assertTrue(EqPresetCodec.decode(null, 18).isEmpty())
    }
}
