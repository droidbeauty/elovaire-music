package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationPolicy

internal data class EffectiveDspState(
    val processorsEnabled: Boolean,
    val normalizationEnabled: Boolean,
    val fineGain: Float,
    val altersSignal: Boolean,
    val configurationKey: String,
)

internal fun requestedAudioProcessing(
    effectsRequested: Boolean,
    normalizationRequested: Boolean,
    normalizationMetadata: VolumeNormalizationMetadata?,
    softwareGainActive: Boolean = false,
    playbackParametersActive: Boolean = false,
    crossfadeEnabled: Boolean = false,
): AudioProcessingRequirements = AudioProcessingRequirements(
    signalAlteringEffectsActive = effectsRequested || softwareGainActive || playbackParametersActive,
    normalizationActive = VolumeNormalizationPolicy.isSignalAltering(normalizationMetadata, normalizationRequested),
    crossfadeActive = crossfadeEnabled,
)

internal fun resolveEffectiveDspState(
    effectsRequested: Boolean,
    normalizationRequested: Boolean,
    normalizationMetadata: VolumeNormalizationMetadata?,
    directPlaybackActive: Boolean,
    softwareGainAllowed: Boolean,
    baseGain: Float,
): EffectiveDspState {
    val softwareProcessingAllowed = softwareGainAllowed && !directPlaybackActive
    val processorsEnabled = effectsRequested && softwareProcessingAllowed
    val normalizationEnabled = normalizationRequested && softwareProcessingAllowed
    val gain = VolumeNormalizationPolicy.effectivePlayerGain(
        baseGain = baseGain,
        metadata = normalizationMetadata,
        enabled = normalizationEnabled,
        softwareGainAllowed = softwareProcessingAllowed,
    )
    val normalizationAltersSignal = VolumeNormalizationPolicy.isSignalAltering(
        metadata = normalizationMetadata,
        enabled = normalizationEnabled,
    )
    return EffectiveDspState(
        processorsEnabled = processorsEnabled,
        normalizationEnabled = normalizationEnabled,
        fineGain = gain,
        altersSignal = processorsEnabled || normalizationAltersSignal,
        configurationKey = "processors=$processorsEnabled;normalization=$normalizationEnabled",
    )
}
