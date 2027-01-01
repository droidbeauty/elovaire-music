package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqValuePolicyTest {
    @Test
    fun firstSpaciousnessStepIsActiveButOffAndSubStepValuesAreNeutral() {
        val first = EqSettings(spaciousness = EqValuePolicy.MACRO_STEP)
        assertEquals(SpaciousnessMode.StereoWidth, EqValuePolicy.sanitize(first).spaciousnessMode)
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(first))
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(first.copy(spaciousnessMode = SpaciousnessMode.Off)))
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(first.copy(spaciousness = 0.001f)))
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(EqSettings(bands = listOf(Float.NaN, 0.001f))))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(bands = listOf(-0.2f))))
    }

    @Test
    fun harmonicEnhancementIsOptionalAndZeroAmountIsNeutral() {
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(EqSettings()))
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(EqSettings(harmonicEnabled = true, harmonicAmount = 0f)))
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(EqSettings(harmonicEnabled = false, harmonicAmount = 1f)))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(harmonicEnabled = true, harmonicAmount = 0.5f)))
        assertEquals(0f, EqValuePolicy.sanitize(EqSettings(harmonicAmount = Float.NaN)).harmonicAmount)
    }

    @Test
    fun sanitize_clampsAndQuantizesAllValues() {
        val sanitized = EqValuePolicy.sanitize(
            EqSettings(
                bands = listOf(-2f, 0.14f, 2f),
                bass = 2f,
                midrange = -2f,
                treble = 0.126f,
                spaciousness = -1f,
                spaciousnessMode = SpaciousnessMode.StereoWidth,
                reverbDurationMs = 523,
            ),
        )

        assertEquals(EqualizerDspModel.BAND_COUNT, sanitized.bands.size)
        assertEquals(-1f, sanitized.bands[0], 0f)
        assertEquals(0.125f, sanitized.bands[1], 0f)
        assertEquals(1f, sanitized.bands[2], 0f)
        assertEquals(1f, sanitized.bass, 0f)
        assertEquals(-1f, sanitized.midrange, 0f)
        assertEquals(0.13f, sanitized.treble, 0f)
        assertEquals(0f, sanitized.spaciousness, 0f)
        assertEquals(SpaciousnessMode.Off, sanitized.spaciousnessMode)
        assertEquals(500, sanitized.reverbDurationMs)
    }

    @Test
    fun signalAlteringEffects_neutralStateIsEligibleForDirectPlayback() {
        assertFalse(EqValuePolicy.hasSignalAlteringEffects(EqSettings()))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(preampDb = 0.005f)))
    }

    @Test
    fun preamp_isSnappedToHalfDecibelStepsIncludingExactZero() {
        assertEquals(-5.5f, EqValuePolicy.snapPreamp(-5.74f), 0f)
        assertEquals(0f, EqValuePolicy.snapPreamp(0.24f), 0f)
        assertEquals(0.5f, EqValuePolicy.snapPreamp(0.26f), 0f)
    }

    @Test
    fun magneticPreamp_hasSymmetricCenterWithoutTrappingAdjacentSteps() {
        for (value in listOf(-0.35f, -0.3f, 0f, 0.3f, 0.35f)) {
            assertEquals(0f, EqValuePolicy.snapPreamp(value, magnetizeCenter = true), 0f)
        }
        assertEquals(-0.5f, EqValuePolicy.snapPreamp(-0.36f, magnetizeCenter = true), 0f)
        assertEquals(0.5f, EqValuePolicy.snapPreamp(0.36f, magnetizeCenter = true), 0f)
        assertEquals(6f, EqValuePolicy.snapPreamp(99f, magnetizeCenter = true), 0f)
        assertEquals(-6f, EqValuePolicy.snapPreamp(-99f, magnetizeCenter = true), 0f)
        assertEquals(0f, EqValuePolicy.snapPreamp(Float.NaN, magnetizeCenter = true), 0f)
    }

    @Test
    fun signalAlteringEffects_detectsEveryEffectFamily() {
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(bands = listOf(0.1f))))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(bass = 0.1f)))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(midrange = -0.1f)))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(treble = 0.1f)))
        assertTrue(EqValuePolicy.hasSignalAlteringEffects(EqSettings(reverbDurationMs = 50)))
        assertTrue(
            EqValuePolicy.hasSignalAlteringEffects(
                EqSettings(spaciousness = 0.1f, spaciousnessMode = SpaciousnessMode.StereoWidth),
            ),
        )
    }

    @Test
    fun sanitize_replacesNonFiniteValuesWithNeutralDefaults() {
        val sanitized = EqValuePolicy.sanitize(
            EqSettings(
                bands = listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY),
                preampDb = Float.NaN,
                bass = Float.POSITIVE_INFINITY,
                midrange = Float.NEGATIVE_INFINITY,
                treble = Float.NaN,
                spaciousness = Float.POSITIVE_INFINITY,
            ),
        )

        assertTrue(sanitized.bands.all(Float::isFinite))
        assertTrue(sanitized.preampDb.isFinite())
        assertTrue(sanitized.bass.isFinite())
        assertTrue(sanitized.midrange.isFinite())
        assertTrue(sanitized.treble.isFinite())
        assertTrue(sanitized.spaciousness.isFinite())
        assertEquals(0f, sanitized.preampDb, 0f)
        assertEquals(0f, sanitized.bass, 0f)
        assertEquals(0f, sanitized.midrange, 0f)
        assertEquals(0f, sanitized.treble, 0f)
    }
}
