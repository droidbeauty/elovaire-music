package elovaire.music.droidbeauty.app.domain.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeNormalizationPolicyTest {
    @Test
    fun localizedGainAndPeakAndInvalidFixedPointValues() {
        assertEquals(-6.5f, VolumeNormalizationPolicy.parseGain("−6,5 dB"))
        assertEquals(0.875f, VolumeNormalizationPolicy.parsePeak("0,875"))
        assertEquals(null, VolumeNormalizationPolicy.parseGain("2.5", r128 = true))
        assertEquals(null, VolumeNormalizationPolicy.parseGain("R128: -512", r128 = true))
        assertEquals(-2f, VolumeNormalizationPolicy.parseGain(" -512 ", r128 = true))
        assertEquals(2f, VolumeNormalizationPolicy.parseGain("+512", r128 = true))
        assertEquals(null, VolumeNormalizationPolicy.parseGain("4294967297", r128 = true))
        assertEquals(null, VolumeNormalizationPolicy.parseGain(" - ", r128 = true))
        assertEquals(0.1f, VolumeNormalizationPolicy.parsePeak("1e−1"))
    }

    @Test
    fun numericTagsAreBoundedAndRequireCompleteExponents() {
        assertEquals(null, VolumeNormalizationPolicy.parseGain("gain: -6e+ dB"))
        assertEquals(null, VolumeNormalizationPolicy.parsePeak("2E-"))
        assertEquals(null, VolumeNormalizationPolicy.parsePeak(" ".repeat(8192) + "0.5"))
        assertEquals(-0.25f, VolumeNormalizationPolicy.parseGain("gain: -2.5e-1dB"))
    }

    @Test
    fun corruptedStoredValuesUseAlbumFallback() {
        val metadata = VolumeNormalizationMetadata(99f, 6f, Float.MAX_VALUE, 0.8f)
        assertEquals(1.25f, VolumeNormalizationPolicy.multiplierFor(metadata), 0.001f)
    }

    @Test
    fun gainParsingPreservesFirstNumberAndRejectsOutOfRangeValues() {
        assertEquals(-3.25f, VolumeNormalizationPolicy.parseGain(" -3.25 DB "))
        assertEquals(0.5f, VolumeNormalizationPolicy.parseGain("gain: +.5 dB"))
        assertEquals(12f, VolumeNormalizationPolicy.parseGain("12.0.4"))
        assertEquals(null, VolumeNormalizationPolicy.parseGain("9".repeat(512)))
        assertEquals(null, VolumeNormalizationPolicy.parseGain("+ dB"))
    }

    @Test
    fun invalidTrackValuesFallBackToValidAlbumMetadata() {
        val metadata = VolumeNormalizationMetadata(
            trackGainDb = Float.NaN, albumGainDb = 6f,
            trackPeak = Float.NaN, albumPeak = 0.8f,
        )
        assertEquals(1.25f, VolumeNormalizationPolicy.multiplierFor(metadata), 0.001f)
    }

    @Test
    fun peakProtectionCanReduceGainBelowNormalFloor() {
        val metadata = VolumeNormalizationMetadata(trackGainDb = -30f, trackPeak = 8f)
        assertEquals(0.125f, VolumeNormalizationPolicy.multiplierFor(metadata), 0.001f)
    }

    @Test
    fun peakParsingSupportsScientificNotation() {
        assertEquals(0.125f, VolumeNormalizationPolicy.parsePeak("1.25e-1") ?: 0f, 0.0001f)
    }

    @Test
    fun parseGain_acceptsReplayGainDbValues() {
        assertEquals(-7.5f, VolumeNormalizationPolicy.parseGain("-7.50 dB") ?: 0f, 0.001f)
        assertEquals(3.25f, VolumeNormalizationPolicy.parseGain("+3.25 dB") ?: 0f, 0.001f)
    }

    @Test
    fun parseGain_acceptsR128FixedPointValues() {
        assertEquals(-5f, VolumeNormalizationPolicy.parseGain("-1280", r128 = true) ?: 0f, 0.001f)
        assertEquals(0.0234375f, VolumeNormalizationPolicy.parseGain("6", r128 = true) ?: 0f, 0.0001f)
    }

    @Test
    fun multiplier_usesNeutralGainForMissingOrMalformedMetadata() {
        assertEquals(1f, VolumeNormalizationPolicy.multiplierFor(null), 0.001f)
        assertEquals(null, VolumeNormalizationPolicy.parseGain("not a gain"))
    }

    @Test
    fun multiplier_limitsClippingWhenPeakIsPresent() {
        val multiplier = VolumeNormalizationPolicy.multiplierFor(
            VolumeNormalizationMetadata(
                trackGainDb = 6f,
                trackPeak = 0.8f,
            ),
        )
        assertEquals(1.25f, multiplier, 0.001f)
    }

    @Test
    fun multiplier_reducesNegativeGain() {
        val multiplier = VolumeNormalizationPolicy.multiplierFor(
            VolumeNormalizationMetadata(trackGainDb = -6f),
        )
        assertTrue(abs(multiplier - 0.501f) < 0.01f)
    }

    @Test
    fun multiplier_prefersTrackGainAndPeakOverAlbumValues() {
        val multiplier = VolumeNormalizationPolicy.multiplierFor(
            VolumeNormalizationMetadata(
                trackGainDb = -6f,
                albumGainDb = 6f,
                trackPeak = 0.5f,
                albumPeak = 2f,
            ),
        )

        assertTrue(abs(multiplier - 0.501f) < 0.01f)
    }

    @Test
    fun effectiveGain_appliesPositiveNormalizationWhenHeadroomExists() {
        val gain = VolumeNormalizationPolicy.effectivePlayerGain(
            baseGain = 0.5f,
            metadata = VolumeNormalizationMetadata(trackGainDb = 6f),
            enabled = true,
            softwareGainAllowed = true,
        )

        assertTrue(gain > 0.5f)
    }

    @Test
    fun effectiveGain_usesNeutralGainWhenSoftwareGainIsBypassed() {
        val gain = VolumeNormalizationPolicy.effectivePlayerGain(
            baseGain = 0.5f,
            metadata = VolumeNormalizationMetadata(trackGainDb = -6f),
            enabled = true,
            softwareGainAllowed = false,
        )

        assertEquals(1f, gain, 0.001f)
    }

    @Test
    fun activeNormalizationIsSignalAlteringOnlyForNonNeutralGain() {
        assertTrue(
            VolumeNormalizationPolicy.isSignalAltering(
                metadata = VolumeNormalizationMetadata(trackGainDb = -3f),
                enabled = true,
            ),
        )
        assertTrue(
            !VolumeNormalizationPolicy.isSignalAltering(
                metadata = VolumeNormalizationMetadata(trackGainDb = 0f),
                enabled = true,
            ),
        )
    }
}
