package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectiveDspStateTest {
    @Test
    fun requestedChangesBlockDirectPlaybackEvenWhenCurrentPathBypassesThem() {
        val metadata = VolumeNormalizationMetadata(trackGainDb = -6f)
        assertTrue(requestedAudioProcessing(false, true, metadata).requiresProcessing)
        assertTrue(requestedAudioProcessing(true, false, null).requiresProcessing)
        assertTrue(requestedAudioProcessing(false, false, null, softwareGainActive = true).requiresProcessing)
        assertTrue(requestedAudioProcessing(false, false, null, playbackParametersActive = true).requiresProcessing)
        assertFalse(requestedAudioProcessing(false, false, null).requiresProcessing)
        assertFalse(requestedAudioProcessing(false, true, null).requiresProcessing)
        assertFalse(requestedAudioProcessing(false, true, VolumeNormalizationMetadata(trackGainDb = 0f)).requiresProcessing)
        assertTrue(requestedAudioProcessing(false, false, null, crossfadeEnabled = true).requiresProcessing)
    }

    @Test
    fun directPlaybackDisablesAllSoftwareSignalChanges() {
        val state = resolveEffectiveDspState(
            effectsRequested = true,
            normalizationRequested = true,
            normalizationMetadata = VolumeNormalizationMetadata(trackGainDb = -6f),
            directPlaybackActive = true,
            softwareGainAllowed = true,
            baseGain = 0.5f,
        )

        assertFalse(state.processorsEnabled)
        assertFalse(state.normalizationEnabled)
        assertFalse(state.altersSignal)
        assertEquals(1f, state.fineGain)
    }

    @Test
    fun normalizationContributesToEffectiveGainOnlyWhenAllowed() {
        val state = resolveEffectiveDspState(
            effectsRequested = false,
            normalizationRequested = true,
            normalizationMetadata = VolumeNormalizationMetadata(trackGainDb = -6f),
            directPlaybackActive = false,
            softwareGainAllowed = true,
            baseGain = 1f,
        )

        assertTrue(state.normalizationEnabled)
        assertTrue(state.altersSignal)
        assertTrue(state.fineGain < 1f)
    }
}
