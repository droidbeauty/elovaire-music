package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode

private const val COEFFICIENT_UPDATE_STRIDE_FRAMES = 256

internal data class EqualizerPreset(
    val name: String,
    val bandGainsDb: List<Float>,
    val preampDb: Float = 0f,
) {
    fun sanitized(config: EqualizerDspConfig = EqualizerDspConfig()): EqualizerPreset {
        val safeBands = List(config.bandCenterFrequenciesHz.size) { index ->
            bandGainsDb.getOrElse(index) { 0f }.coerceIn(config.minBandGainDb, config.maxBandGainDb)
        }
        return copy(
            bandGainsDb = safeBands,
            preampDb = preampDb.coerceIn(config.minPreampDb, config.maxPreampDb),
        )
    }
}

internal data class EqualizerDspConfig(
    val bandCenterFrequenciesHz: FloatArray = EqualizerDspModel.BAND_CENTER_FREQUENCIES_HZ,
    val minBandGainDb: Float = -8f,
    val maxBandGainDb: Float = 8f,
    val minPreampDb: Float = -12f,
    val maxPreampDb: Float = 6f,
    val smoothingTimeMs: Int = 42,
    val bassConfig: HighQualityBassConfig = HighQualityBassConfig(),
    val midrangeCenterFrequencyHz: Float = 1_550f,
    val midrangeQ: Float = 0.76f,
    val midrangeMaxBoostDb: Float = 4.1f,
    val trebleShelfFrequencyHz: Float = 7_600f,
    val trebleShelfSlope: Float = 0.72f,
    val trebleMaxBoostDb: Float = 4.4f,
    val spaciousnessMidCutDb: Float = 1.25f,
    val spaciousnessPresenceBoostDb: Float = 1.1f,
    val spaciousnessAirBoostDb: Float = 0.75f,
    val spaciousnessMidCutFrequencyHz: Float = 290f,
    val spaciousnessPresenceFrequencyHz: Float = 2_350f,
    val spaciousnessAirFrequencyHz: Float = 8_500f,
    val headroomSafetyMarginDb: Float = 0.5f,
    val headroomBlend: Float = 0.76f,
    val limiterThreshold: Float = 0.891f,
    val limiterKnee: Float = 0.035f,
    val updateStrideFrames: Int = 16,
) {
    fun sanitized(): EqualizerDspConfig {
        return copy(
            minBandGainDb = minBandGainDb.coerceIn(-18f, -3f),
            maxBandGainDb = maxBandGainDb.coerceIn(3f, 15f),
            minPreampDb = minPreampDb.coerceIn(-24f, 0f),
            maxPreampDb = maxPreampDb.coerceIn(0f, 12f),
            smoothingTimeMs = smoothingTimeMs.coerceIn(20, 140),
            midrangeCenterFrequencyHz = midrangeCenterFrequencyHz.coerceIn(850f, 2_800f),
            midrangeQ = midrangeQ.coerceIn(0.45f, 1.4f),
            midrangeMaxBoostDb = midrangeMaxBoostDb.coerceIn(0f, 7f),
            trebleShelfFrequencyHz = trebleShelfFrequencyHz.coerceIn(3_500f, 14_000f),
            trebleShelfSlope = trebleShelfSlope.coerceIn(0.35f, 1.4f),
            trebleMaxBoostDb = trebleMaxBoostDb.coerceIn(0f, 8f),
            spaciousnessMidCutDb = spaciousnessMidCutDb.coerceIn(0f, 4f),
            spaciousnessPresenceBoostDb = spaciousnessPresenceBoostDb.coerceIn(0f, 4f),
            spaciousnessAirBoostDb = spaciousnessAirBoostDb.coerceIn(0f, 3f),
            spaciousnessMidCutFrequencyHz = spaciousnessMidCutFrequencyHz.coerceIn(180f, 600f),
            spaciousnessPresenceFrequencyHz = spaciousnessPresenceFrequencyHz.coerceIn(1_200f, 4_200f),
            spaciousnessAirFrequencyHz = spaciousnessAirFrequencyHz.coerceIn(4_500f, 12_000f),
            headroomSafetyMarginDb = headroomSafetyMarginDb.coerceIn(0.2f, 2.5f),
            headroomBlend = headroomBlend.coerceIn(0.4f, 1.1f),
            limiterThreshold = limiterThreshold.coerceIn(0.82f, 0.98f),
            limiterKnee = limiterKnee.coerceIn(0.008f, 0.08f),
            updateStrideFrames = updateStrideFrames.coerceIn(8, 96),
        )
    }
}

internal data class EqBandDefinition(
    val frequencyHz: Float,
    val q: Float,
)

internal object EqualizerDspModel {
    private val BAND_FREQUENCIES_HZ = listOf(
        30f,
        60f,
        120f,
        250f,
        350f,
        500f,
        750f,
        1_000f,
        1_500f,
        2_000f,
        3_000f,
        4_000f,
        5_000f,
        6_000f,
        8_000f,
        10_000f,
        12_000f,
        16_000f,
    )
    val BAND_DEFINITIONS: List<EqBandDefinition> = BAND_FREQUENCIES_HZ.mapIndexed { index, frequencyHz ->
        EqBandDefinition(
            frequencyHz = frequencyHz,
            q = deriveBandQ(index, BAND_FREQUENCIES_HZ),
        )
    }
    const val BAND_COUNT = 18
    val BAND_CENTER_FREQUENCIES_HZ: FloatArray = BAND_DEFINITIONS.map { it.frequencyHz }.toFloatArray()
    private const val FLAT_EPSILON = 0.0005f

    fun bandDefinition(index: Int): EqBandDefinition =
        BAND_DEFINITIONS.getOrElse(index.coerceIn(0, BAND_DEFINITIONS.lastIndex)) { BAND_DEFINITIONS.last() }

    fun normalizedBandToDb(
        normalized: Float,
        config: EqualizerDspConfig = EqualizerDspConfig(),
    ): Float {
        return normalizedBandToDbForSanitizedConfig(normalized, config.sanitized())
    }

    fun normalizedBandToDbForSanitizedConfig(normalized: Float, safeConfig: EqualizerDspConfig): Float {
        val clamped = normalized.coerceIn(-1f, 1f)
        val curvedMagnitude = abs(clamped).toDouble().pow(0.86).toFloat()
        return if (clamped >= 0f) {
            curvedMagnitude * safeConfig.maxBandGainDb
        } else {
            curvedMagnitude * safeConfig.minBandGainDb
        }
    }

    fun bandGraphFraction(
        normalized: Float,
        config: EqualizerDspConfig = EqualizerDspConfig(),
    ): Float {
        val safeConfig = config.sanitized()
        val dbValue = normalizedBandToDbForSanitizedConfig(normalized, safeConfig)
        return ((dbValue - safeConfig.minBandGainDb) / (safeConfig.maxBandGainDb - safeConfig.minBandGainDb))
            .coerceIn(0f, 1f)
    }

    fun graphFractionToNormalized(
        fraction: Float,
        config: EqualizerDspConfig = EqualizerDspConfig(),
    ): Float {
        val safeConfig = config.sanitized()
        val clampedFraction = fraction.coerceIn(0f, 1f)
        val dbValue = safeConfig.minBandGainDb +
            ((safeConfig.maxBandGainDb - safeConfig.minBandGainDb) * clampedFraction)
        val magnitude = if (dbValue >= 0f) {
            (dbValue / safeConfig.maxBandGainDb).coerceIn(0f, 1f)
        } else {
            (dbValue / safeConfig.minBandGainDb).coerceIn(0f, 1f)
        }
        val normalizedMagnitude = magnitude.toDouble().pow(1.0 / 0.86).toFloat().coerceIn(0f, 1f)
        return if (dbValue >= 0f) normalizedMagnitude else -normalizedMagnitude
    }

    fun activeBandFrequencies(sampleRateHz: Int): FloatArray {
        val nyquistSafeLimit = sampleRateHz.coerceAtLeast(8_000) / 2f * 0.9f
        return BAND_DEFINITIONS.map { definition ->
            if (definition.frequencyHz < nyquistSafeLimit) definition.frequencyHz else -1f
        }.toFloatArray()
    }

    fun lowBandBoostSafetyDb(
        bandGainsDb: FloatArray,
    ): Float {
        var weightedBoost = 0f
        BAND_DEFINITIONS.forEachIndexed { index, definition ->
            val gain = bandGainsDb.getOrElse(index) { 0f }.coerceAtLeast(0f)
            val weight = when {
                definition.frequencyHz <= 120f -> 1f
                definition.frequencyHz <= 250f -> 0.55f
                definition.frequencyHz <= 350f -> 0.24f
                else -> 0f
            }
            weightedBoost += gain * weight
        }
        return weightedBoost.coerceIn(0f, 10f)
    }

    fun isFlat(settings: EqSettings): Boolean {
        return settings.bands.none { abs(it) > FLAT_EPSILON } &&
            settings.preampDb == 0f &&
            abs(settings.midrange) <= FLAT_EPSILON &&
            abs(settings.treble) <= FLAT_EPSILON &&
            settings.bass.coerceAtLeast(0f) <= FLAT_EPSILON &&
            settings.spaciousness.coerceAtLeast(0f) <= FLAT_EPSILON &&
            (!settings.harmonicEnabled || settings.harmonicAmount <= FLAT_EPSILON) &&
            settings.reverbDurationMs <= 0
    }

    fun automaticHeadroomDb(
        bandGainsDb: FloatArray,
        bassShelfDb: Float,
        bassBodyDb: Float,
        bassAccentDb: Float,
        bassTrimDb: Float,
        midrangeToneDb: Float,
        bassPregainDb: Float,
        trebleBoostDb: Float,
        spaciousnessAmount: Float,
        sampleRateHz: Int,
        reverbHeadroomDb: Float = 0f,
        config: EqualizerDspConfig = EqualizerDspConfig(),
    ): Float {
        val safeConfig = config.sanitized()
        val peakResponseDb = estimatePeakResponseDb(
            bandGainsDb = bandGainsDb,
            bassShelfDb = bassShelfDb,
            bassBodyDb = bassBodyDb,
            bassAccentDb = bassAccentDb,
            bassTrimDb = bassTrimDb,
            midrangeToneDb = midrangeToneDb,
            trebleBoostDb = trebleBoostDb,
            spaciousnessAmount = spaciousnessAmount,
            sampleRateHz = sampleRateHz,
            config = safeConfig,
        )
        val combinedPositiveBoostDb = (peakResponseDb + bassPregainDb).coerceAtLeast(0f)
        val responseHeadroomDb = if (combinedPositiveBoostDb <= 0f) {
            0f
        } else {
            -((combinedPositiveBoostDb * safeConfig.headroomBlend) + safeConfig.headroomSafetyMarginDb)
                .coerceIn(0f, abs(safeConfig.minPreampDb))
        }
        val bassHeadroomDb = HighQualityBassProcessorModel.automaticHeadroomDb(
            shelfDb = bassShelfDb,
            bodyDb = bassBodyDb,
            punchDb = bassAccentDb,
            lowBandEqBoostSafetyDb = lowBandBoostSafetyDb(bandGainsDb),
            trebleBoostDb = trebleBoostDb,
            spaciousnessAmount = spaciousnessAmount,
        )
        return combineHeadroomDb(
            responseHeadroomDb = responseHeadroomDb,
            bassHeadroomDb = bassHeadroomDb,
            reverbHeadroomDb = reverbHeadroomDb,
        )
    }

    fun smoothingAlpha(
        sampleRateHz: Int,
        smoothingTimeMs: Int,
        strideFrames: Int,
    ): Float {
        val safeSampleRate = sampleRateHz.coerceAtLeast(8_000).toDouble()
        val safeTimeSeconds = smoothingTimeMs.coerceAtLeast(20) / 1_000.0
        val stride = strideFrames.coerceAtLeast(1).toDouble()
        return (1.0 - exp(-stride / (safeSampleRate * safeTimeSeconds))).toFloat().coerceIn(0.01f, 1f)
    }

    private fun deriveBandQ(
        index: Int,
        frequenciesHz: List<Float>,
    ): Float {
        val center = frequenciesHz[index].toDouble()
        val lowerBoundary = if (index == 0) {
            val nextRatio = frequenciesHz[index + 1] / frequenciesHz[index]
            center / sqrt(nextRatio.toDouble())
        } else {
            sqrt((frequenciesHz[index - 1] * frequenciesHz[index]).toDouble())
        }
        val upperBoundary = if (index == frequenciesHz.lastIndex) {
            val previousRatio = frequenciesHz[index] / frequenciesHz[index - 1]
            center * sqrt(previousRatio.toDouble())
        } else {
            sqrt((frequenciesHz[index] * frequenciesHz[index + 1]).toDouble())
        }
        val bandwidth = (upperBoundary - lowerBoundary).coerceAtLeast(center * 0.16)
        return (center / bandwidth).toFloat().coerceIn(0.9f, 4.2f)
    }

    private fun estimatePeakResponseDb(
        bandGainsDb: FloatArray,
        bassShelfDb: Float,
        bassBodyDb: Float,
        bassAccentDb: Float,
        bassTrimDb: Float,
        midrangeToneDb: Float,
        trebleBoostDb: Float,
        spaciousnessAmount: Float,
        sampleRateHz: Int,
        config: EqualizerDspConfig,
    ): Float {
        val safeSampleRate = sampleRateHz.coerceAtLeast(8_000)
        val activeFrequencies = activeBandFrequencies(safeSampleRate)
        val bandCoefficients = bandGainsDb.mapIndexed { index, gainDb ->
            val frequencyHz = activeFrequencies.getOrElse(index) { -1f }
            if (frequencyHz > 0f && abs(gainDb) > 0.01f) {
                BiquadCoefficients.peaking(
                    sampleRateHz = safeSampleRate.toFloat(),
                    centerFrequencyHz = frequencyHz,
                    q = bandDefinition(index).q,
                    gainDb = gainDb,
                )
            } else {
                BiquadCoefficients.identity()
            }
        }
        val bassCoefficient = BiquadCoefficients.lowShelf(
            sampleRateHz = safeSampleRate.toFloat(),
            cornerFrequencyHz = config.bassConfig.shelfFrequencyHz,
            slope = config.bassConfig.shelfSlope,
            gainDb = bassShelfDb,
        )
        val bassAccentCoefficient = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.bassConfig.punchCenterHz,
            q = config.bassConfig.punchQ,
            gainDb = bassAccentDb,
        )
        val bassBodyCoefficient = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.bassConfig.bodyCenterHz,
            q = config.bassConfig.bodyQ,
            gainDb = bassBodyDb,
        )
        val bassTrimCoefficient = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.bassConfig.mudTrimCenterHz,
            q = config.bassConfig.mudTrimQ,
            gainDb = bassTrimDb,
        )
        val midrangeCoefficient = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.midrangeCenterFrequencyHz,
            q = config.midrangeQ,
            gainDb = midrangeToneDb,
        )
        val trebleCoefficient = BiquadCoefficients.highShelf(
            sampleRateHz = safeSampleRate.toFloat(),
            cornerFrequencyHz = config.trebleShelfFrequencyHz,
            slope = config.trebleShelfSlope,
            gainDb = trebleBoostDb,
        )
        val spaciousMid = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.spaciousnessMidCutFrequencyHz,
            q = 0.7f,
            gainDb = -(config.spaciousnessMidCutDb * spaciousnessAmount),
        )
        val spaciousPresence = BiquadCoefficients.peaking(
            sampleRateHz = safeSampleRate.toFloat(),
            centerFrequencyHz = config.spaciousnessPresenceFrequencyHz,
            q = 0.78f,
            gainDb = config.spaciousnessPresenceBoostDb * spaciousnessAmount,
        )
        val spaciousAir = BiquadCoefficients.highShelf(
            sampleRateHz = safeSampleRate.toFloat(),
            cornerFrequencyHz = config.spaciousnessAirFrequencyHz,
            slope = 0.72f,
            gainDb = config.spaciousnessAirBoostDb * spaciousnessAmount,
        )
        val maxFrequencyHz = (safeSampleRate / 2f * 0.88f).coerceAtLeast(4_000f)
        val responseSampleCount = 72
        var peakDb = 0f
        repeat(responseSampleCount) { sampleIndex ->
            val t = sampleIndex.toFloat() / (responseSampleCount - 1).coerceAtLeast(1).toFloat()
            val frequencyHz = 20f * ((maxFrequencyHz / 20f).toDouble().pow(t.toDouble())).toFloat()
            var totalDb = 0f
            bandCoefficients.forEach { totalDb += it.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat()) }
            totalDb += bassCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += bassBodyCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += bassAccentCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += bassTrimCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += midrangeCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += trebleCoefficient.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += spaciousMid.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += spaciousPresence.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            totalDb += spaciousAir.magnitudeResponseDb(frequencyHz, safeSampleRate.toFloat())
            peakDb = max(peakDb, totalDb)
        }
        return peakDb
    }

    private fun combineHeadroomDb(
        responseHeadroomDb: Float,
        bassHeadroomDb: Float,
        reverbHeadroomDb: Float,
    ): Float {
        if (reverbHeadroomDb < responseHeadroomDb && reverbHeadroomDb < bassHeadroomDb) {
            return reverbHeadroomDb.coerceAtLeast(-6f)
        }
        return max(responseHeadroomDb, bassHeadroomDb)
            .coerceAtMost(0f)
            .coerceAtLeast(-6f)
    }
}

@UnstableApi
internal class EqualizerAudioProcessor(
    private val config: EqualizerDspConfig = EqualizerDspConfig(),
) : BaseAudioProcessor() {
    private val safeConfig = config.sanitized()
    private val safeBassConfig = safeConfig.bassConfig.sanitized()
    private class EffectiveSettings(val settings: EqSettings) {
        val active = EqValuePolicy.hasSignalAlteringEffects(settings)
    }

    private class Request(val settings: EqSettings) {
        // Resolve eligibility before the sink decides whether to copy PCM.
        private val stereo = EffectiveSettings(settings)
        private val mono = if (settings.spaciousness == 0f) stereo else {
            EffectiveSettings(settings.copy(spaciousness = 0f, spaciousnessMode = SpaciousnessMode.Off))
        }
        private val surround = if (settings.reverbDurationMs == 0) mono else {
            EffectiveSettings(mono.settings.copy(reverbDurationMs = 0, reverbProfile = ReverbProfile.Dry))
        }

        fun forChannels(count: Int) = when {
            count == 1 -> mono
            count > 2 -> surround
            else -> stereo
        }
    }

    @Volatile private var request = Request(EqSettings())
    @Volatile private var settled = true
    val isSettledForBypass: Boolean get() = settled && !request.forChannels(inputAudioFormat.channelCount).active
    private var settingsHaveSignalAlteringEffects = false

    private var manualPreampDb = 0f
    private var targetPreampDb = 0f
    private var headroomSettings: EqSettings? = null
    private var headroomRateHz = 0
    private var cachedHeadroomDb = 0f
    private var appliedSettings: EqSettings? = null

    private var channelCount = 0
    private var sampleRateHz = 48_000
    private var currentWetMix = 0f
    private var targetWetMix = 0f
    private var currentBassShelfDb = 0f
    private var targetBassShelfDb = 0f
    private var currentBassBodyDb = 0f
    private var targetBassBodyDb = 0f
    private var currentBassAccentDb = 0f
    private var targetBassAccentDb = 0f
    private var currentBassTrimDb = 0f
    private var targetBassTrimDb = 0f
    private var currentBassPregainDb = 0f
    private var targetBassPregainDb = 0f
    private var currentBassAmount = 0f
    private var targetBassAmount = 0f
    private var currentBassDynamicReductionDb = 0f
    private var currentMidrangeDb = 0f
    private var targetMidrangeDb = 0f
    private var currentTrebleDb = 0f
    private var targetTrebleDb = 0f
    private var currentAutoHeadroomDb = 0f
    private var targetAutoHeadroomDb = 0f
    private val currentBandGainsDb = FloatArray(EqualizerDspModel.BAND_COUNT)
    private val targetBandGainsDb = FloatArray(EqualizerDspModel.BAND_COUNT)
    private var currentBandGainsActive = false
    private var targetBandGainsActive = false
    private var activeBandFrequenciesHz = EqualizerDspModel.BAND_CENTER_FREQUENCIES_HZ.copyOf()
    private var activeBandIndices = IntArray(EqualizerDspModel.BAND_COUNT)
    private var activeBandCount = 0
    private enum class Tone { HighPass, Detector, Shelf, Body, Accent, Trim, Midrange, Treble }

    private val appliedToneGains = FloatArray(Tone.entries.size)
    private val appliedBandGainsDb = FloatArray(EqualizerDspModel.BAND_COUNT)
    private var bandFilters: Array<Array<BiquadFilterState>> = emptyArray()
    private var bassHighPassFilters: Array<BiquadFilterState> = emptyArray()
    private var bassDetectorFilters: Array<BiquadFilterState> = emptyArray()
    private var bassFilters: Array<BiquadFilterState> = emptyArray()
    private var bassBodyFilters: Array<BiquadFilterState> = emptyArray()
    private var bassAccentFilters: Array<BiquadFilterState> = emptyArray()
    private var bassTrimFilters: Array<BiquadFilterState> = emptyArray()
    private var midrangeFilters: Array<BiquadFilterState> = emptyArray()
    private var trebleFilters: Array<BiquadFilterState> = emptyArray()
    private val spaciousnessProcessor = SpaciousnessProcessor()
    private val reverbProcessor = ReverbProcessor()
    private val harmonicEnhancer = HarmonicEnhancer()
    private var smoothingAlpha = 1f
    private var configInitialized = false
    private var limiterPeakReduction = 0f
    private var limiterEvents = 0L
    private var limiterGain = 1f
    private var limiterGainReductionDb = 0f
    private var currentInputGainLinear = 1f
    private var currentInputGainDb = Float.NaN
    private var bassEnvelopeAttackAlpha = 0f
    private var bassEnvelopeReleaseAlpha = 0f
    private var limiterReleaseAlpha = 0f
    private var bassEnergyEnvelope = FloatArray(0)
    private var scratchDryFrame = FloatArray(2)
    private var scratchWetFrame = FloatArray(2)
    private var partialFrame = AudioProcessor.EMPTY_BUFFER
    private var controlFramesRemaining = 0
    // Smooth targets every audio block, but rebuild trigonometric filter coefficients at a bounded cadence.
    private var framesSinceCoefficientUpdate = COEFFICIENT_UPDATE_STRIDE_FRAMES
    private var coefficientUpdatePending = true
    private var controlsSettled = false
    private var toneFiltersIdle = false
    private var coefficientPlanBuilds = 0L
    private var coefficientApplications = 0L

    fun updateSettings(settings: EqSettings) {
        if (settings == request.settings) return
        fun Float.safeControl() = if (isFinite()) coerceIn(-1f, 1f) else 0f
        val spaciousness = if (settings.spaciousnessMode == SpaciousnessMode.Off) {
            0f
        } else EqValuePolicy.clampPositiveMacro(settings.spaciousness)
        val duration = normalizeReverbDurationMs(settings.reverbDurationMs)
        val harmonic = if (settings.harmonicEnabled) EqValuePolicy.clampPositiveMacro(settings.harmonicAmount) else 0f
        val normalized = settings.copy(
            bands = List(EqualizerDspModel.BAND_COUNT) { index ->
                settings.bands.getOrElse(index) { 0f }.safeControl()
            },
            preampDb = settings.preampDb.takeIf(Float::isFinite) ?: 0f,
            bass = settings.bass.safeControl(),
            midrange = settings.midrange.safeControl(),
            treble = settings.treble.safeControl(),
            spaciousness = spaciousness,
            spaciousnessMode = if (spaciousness > 0f) settings.spaciousnessMode else SpaciousnessMode.Off,
            reverbDurationMs = duration,
            reverbProfile = if (duration > 0) settings.reverbProfile else ReverbProfile.Dry,
            harmonicEnabled = harmonic > 0f,
            harmonicAmount = harmonic,
        )
        if (normalized != request.settings) request = Request(normalized)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0 || inputAudioFormat.bytesPerFrame <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT,
            -> inputAudioFormat
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val inputSize = inputBuffer.remaining()
        val encoding = inputAudioFormat.encoding
        if (!configInitialized) {
            resetProcessingState()
        }
        updateTargets()
        val frameSize = inputAudioFormat.bytesPerFrame
        if (frameSize <= 0) {
            val outputBuffer = replaceOutputBuffer(inputSize)
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }
        val completeBytes = ((partialFrame.position().toLong() + inputSize) / frameSize) * frameSize
        check(completeBytes <= Int.MAX_VALUE) { "PCM input buffer is too large" }
        val outputBuffer = replaceOutputBuffer(completeBytes.toInt())
        val bypass = canBypassProcessing()
        settled = bypass && completeBytes == partialFrame.position().toLong() + inputSize
        if (bypass) controlFramesRemaining = 0

        if (partialFrame.position() > 0) {
            transferBytes(inputBuffer, partialFrame, min(inputBuffer.remaining(), partialFrame.remaining()))
            if (!partialFrame.hasRemaining()) {
                partialFrame.flip()
                if (bypass) outputBuffer.put(partialFrame) else processFrames(partialFrame, outputBuffer, 1, encoding)
                partialFrame.clear()
            }
        }

        val completeInputBytes = (inputBuffer.remaining() / frameSize) * frameSize
        if (completeInputBytes > 0) {
            if (bypass) {
                transferBytes(inputBuffer, outputBuffer, completeInputBytes)
            } else {
                processFrames(inputBuffer, outputBuffer, completeInputBytes / frameSize, encoding)
            }
        }
        if (inputBuffer.hasRemaining()) partialFrame.put(inputBuffer)
        outputBuffer.flip()
    }

    private fun processFrames(
        inputBuffer: java.nio.ByteBuffer,
        outputBuffer: java.nio.ByteBuffer,
        totalFrames: Int,
        encoding: Int,
    ) {
        var processedFrames = 0
        while (processedFrames < totalFrames) {
            if (controlFramesRemaining == 0) {
                if (coefficientUpdatePending || !controlsSettled) stepTowardsTargets()
                if (coefficientUpdatePending || framesSinceCoefficientUpdate >= COEFFICIENT_UPDATE_STRIDE_FRAMES) {
                    if (coefficientUpdatePending || !controlsSettled) rebuildCoefficients()
                    framesSinceCoefficientUpdate = 0
                    coefficientUpdatePending = false
                }
                controlFramesRemaining = safeConfig.updateStrideFrames
            }
            val blockFrames = min(controlFramesRemaining, totalFrames - processedFrames)
            val processSpatial = !spaciousnessProcessor.isBypassed()
            val processReverb = !reverbProcessor.isBypassed()
            val processHarmonics = !harmonicEnhancer.isBypassed()
            if (channelCount == 2 && !processSpatial && !processReverb && !processHarmonics) {
                repeat(blockFrames) {
                    val dryLeft = readSample(inputBuffer, encoding)
                    val dryRight = readSample(inputBuffer, encoding)
                    val left = mixDryWet(dryLeft, processChannelSample(0, dryLeft), currentWetMix)
                    val right = mixDryWet(dryRight, processChannelSample(1, dryRight), currentWetMix)
                    val gain = frameLimiterGain(max(abs(left), abs(right)))
                    writeSample(outputBuffer, encoding, limitSample(left, gain))
                    writeSample(outputBuffer, encoding, limitSample(right, gain))
                }
            } else {
                repeat(blockFrames) {
                    for (channelIndex in 0 until channelCount) {
                        val drySample = readSample(inputBuffer, encoding)
                        scratchDryFrame[channelIndex] = drySample
                        scratchWetFrame[channelIndex] = processChannelSample(channelIndex, drySample)
                    }
                    if (processSpatial) spaciousnessProcessor.processFrame(scratchWetFrame, channelCount)
                    if (processReverb) reverbProcessor.processFrame(scratchWetFrame, channelCount)
                    if (processHarmonics) harmonicEnhancer.processFrame(scratchWetFrame, channelCount)
                    var peak = 0f
                    for (channelIndex in 0 until channelCount) {
                        val mixed = mixDryWet(scratchDryFrame[channelIndex], scratchWetFrame[channelIndex], currentWetMix)
                        scratchWetFrame[channelIndex] = mixed
                        peak = max(peak, abs(mixed))
                    }
                    val gain = frameLimiterGain(peak)
                    for (channelIndex in 0 until channelCount) {
                        writeSample(outputBuffer, encoding, limitSample(scratchWetFrame[channelIndex], gain))
                    }
                }
            }
            processedFrames += blockFrames
            framesSinceCoefficientUpdate += blockFrames
            controlFramesRemaining -= blockFrames
        }
    }

    private fun transferBytes(source: java.nio.ByteBuffer, target: java.nio.ByteBuffer, count: Int) {
        val previousLimit = source.limit()
        source.limit(source.position() + count)
        try {
            target.put(source)
        } finally {
            source.limit(previousLimit)
        }
    }

    override fun onQueueEndOfStream() {
        check(partialFrame.position() == 0) { "PCM input ended with an incomplete frame" }
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        // A neutral stream may never need the filters or delay lines.
        configInitialized = false
        partialFrame.clear()
        settled = true
    }

    override fun onReset() {
        resetRuntimeStates()
        resetFilterMemory()
        spaciousnessProcessor.reset()
        harmonicEnhancer.reset()
        reverbProcessor.reset()
        headroomSettings = null
        settled = true
        configInitialized = false
        channelCount = 0
        sampleRateHz = 48_000
        activeBandFrequenciesHz = EqualizerDspModel.BAND_CENTER_FREQUENCIES_HZ.copyOf()
        activeBandCount = 0
        coefficientPlanBuilds = 0L
        coefficientApplications = 0L
        partialFrame = AudioProcessor.EMPTY_BUFFER
        controlFramesRemaining = 0
    }

    private fun resetProcessingState() {
        val frameSize = inputAudioFormat.bytesPerFrame.coerceAtLeast(0)
        if (partialFrame.capacity() != frameSize) {
            partialFrame = java.nio.ByteBuffer.allocateDirect(frameSize).order(java.nio.ByteOrder.nativeOrder())
        } else {
            partialFrame.clear()
        }
        controlFramesRemaining = 0
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        activeBandFrequenciesHz = EqualizerDspModel.activeBandFrequencies(sampleRateHz)
        smoothingAlpha = EqualizerDspModel.smoothingAlpha(
            sampleRateHz = sampleRateHz,
            smoothingTimeMs = safeConfig.smoothingTimeMs,
            strideFrames = safeConfig.updateStrideFrames,
        )
        bassEnvelopeAttackAlpha = envelopeAlpha(sampleRateHz, 0.028)
        bassEnvelopeReleaseAlpha = envelopeAlpha(sampleRateHz, 0.16)
        limiterReleaseAlpha = envelopeAlpha(sampleRateHz, 0.11)
        if (bandFilters.size != channelCount) {
            allocateChannels()
        } else {
            resetFilterMemory()
        }
        spaciousnessProcessor.configure(sampleRateHz = sampleRateHz, channelCount = channelCount)
        harmonicEnhancer.configure(sampleRateHz, channelCount)
        reverbProcessor.configure(sampleRateHz = sampleRateHz, channelCount = channelCount)
        resetRuntimeStates()
        framesSinceCoefficientUpdate = COEFFICIENT_UPDATE_STRIDE_FRAMES
        coefficientUpdatePending = true
        appliedSettings = null
        configInitialized = true
    }

    private fun allocateChannels() {
        bandFilters = Array(channelCount) {
            Array(EqualizerDspModel.BAND_COUNT) { BiquadFilterState() }
        }
        bassHighPassFilters = Array(channelCount) { BiquadFilterState() }
        bassDetectorFilters = Array(channelCount) { BiquadFilterState() }
        bassFilters = Array(channelCount) { BiquadFilterState() }
        bassBodyFilters = Array(channelCount) { BiquadFilterState() }
        bassAccentFilters = Array(channelCount) { BiquadFilterState() }
        bassTrimFilters = Array(channelCount) { BiquadFilterState() }
        midrangeFilters = Array(channelCount) { BiquadFilterState() }
        trebleFilters = Array(channelCount) { BiquadFilterState() }
        bassEnergyEnvelope = FloatArray(channelCount)
        scratchDryFrame = FloatArray(channelCount)
        scratchWetFrame = FloatArray(channelCount)
    }

    private fun resetRuntimeStates() {
        manualPreampDb = 0f
        targetPreampDb = 0f
        currentWetMix = 0f
        targetWetMix = 0f
        currentBassShelfDb = 0f
        targetBassShelfDb = 0f
        currentBassBodyDb = 0f
        targetBassBodyDb = 0f
        currentBassAccentDb = 0f
        targetBassAccentDb = 0f
        currentBassTrimDb = 0f
        targetBassTrimDb = 0f
        currentBassPregainDb = 0f
        targetBassPregainDb = 0f
        currentBassAmount = 0f
        targetBassAmount = 0f
        currentBassDynamicReductionDb = 0f
        currentMidrangeDb = 0f
        targetMidrangeDb = 0f
        currentTrebleDb = 0f
        targetTrebleDb = 0f
        currentAutoHeadroomDb = 0f
        targetAutoHeadroomDb = 0f
        limiterPeakReduction = 0f
        limiterGain = 1f
        limiterGainReductionDb = 0f
        bassEnergyEnvelope.fill(0f)
        appliedToneGains.fill(Float.NaN)
        appliedBandGainsDb.fill(Float.NaN)
        currentBandGainsActive = false
        targetBandGainsActive = false
        currentBandGainsDb.fill(0f)
        targetBandGainsDb.fill(0f)
        activeBandCount = 0
    }

    private fun resetFilterMemory() {
        bandFilters.forEach { channelFilters -> channelFilters.forEach(BiquadFilterState::reset) }
        bassHighPassFilters.forEach(BiquadFilterState::reset)
        bassDetectorFilters.forEach(BiquadFilterState::reset)
        bassFilters.forEach(BiquadFilterState::reset)
        bassBodyFilters.forEach(BiquadFilterState::reset)
        bassAccentFilters.forEach(BiquadFilterState::reset)
        bassTrimFilters.forEach(BiquadFilterState::reset)
        midrangeFilters.forEach(BiquadFilterState::reset)
        trebleFilters.forEach(BiquadFilterState::reset)
    }

    private fun updateTargets() {
        val current = request.forChannels(channelCount)
        val settingsSnapshot = current.settings
        if (settingsSnapshot === appliedSettings) return
        if (settingsSnapshot == appliedSettings) {
            appliedSettings = settingsSnapshot
            return
        }
        targetPreampDb = settingsSnapshot.preampDb.coerceIn(safeConfig.minPreampDb, safeConfig.maxPreampDb)
        settingsHaveSignalAlteringEffects = current.active
        harmonicEnhancer.setAmount(if (settingsSnapshot.harmonicEnabled) settingsSnapshot.harmonicAmount else 0f)
        val flat = EqualizerDspModel.isFlat(settingsSnapshot)
        targetWetMix = if (flat) 0f else 1f
        var hasActiveTargetBand = false
        settingsSnapshot.bands.forEachIndexed { index, normalized ->
            val bandFrequencyHz = activeBandFrequenciesHz.getOrElse(index) { -1f }
            targetBandGainsDb[index] = if (bandFrequencyHz > 0f) {
                EqualizerDspModel.normalizedBandToDbForSanitizedConfig(normalized, safeConfig)
            } else {
                0f
            }
            if (abs(targetBandGainsDb[index]) > 0.0001f) hasActiveTargetBand = true
        }
        targetBandGainsActive = hasActiveTargetBand
        val bassAmount = settingsSnapshot.bass.coerceAtLeast(0f).coerceIn(0f, 1f)
        val bassConfig = safeConfig.bassConfig.copy(
            enabled = bassAmount > 0.0005f,
            amountNormalized = bassAmount,
        ).sanitized()
        targetMidrangeDb = settingsSnapshot.midrange.coerceIn(-1f, 1f) * safeConfig.midrangeMaxBoostDb
        targetTrebleDb = settingsSnapshot.treble.coerceIn(-1f, 1f) * safeConfig.trebleMaxBoostDb
        val spaciousnessAmount = settingsSnapshot.spaciousness.coerceAtLeast(0f).coerceIn(0f, 1f)
        val lowBandEqBoostSafetyDb = EqualizerDspModel.lowBandBoostSafetyDb(targetBandGainsDb)
        val bassCurve = HighQualityBassProcessorModel.curveFor(
            amountNormalized = bassAmount,
            config = bassConfig,
            lowBandEqBoostSafetyDb = lowBandEqBoostSafetyDb,
            trebleBoostDb = targetTrebleDb,
            spaciousnessAmount = spaciousnessAmount,
        )
        targetBassAmount = bassCurve.amount
        targetBassShelfDb = bassCurve.shelfDb
        targetBassBodyDb = bassCurve.bodyDb
        targetBassAccentDb = bassCurve.punchDb
        targetBassTrimDb = bassCurve.mudTrimDb
        targetBassPregainDb = 0f
        spaciousnessProcessor.setConfig(
            SpaciousnessConfig(
                enabled = spaciousnessAmount > 0.0005f,
                mode = settingsSnapshot.spaciousnessMode,
                amountNormalized = spaciousnessAmount,
                preserveBassMono = true,
                smoothingTimeMs = safeConfig.smoothingTimeMs,
            ),
        )
        val reverbDurationMs = normalizeReverbDurationMs(settingsSnapshot.reverbDurationMs)
        reverbProcessor.setConfig(
            ReverbConfig(
                enabled = reverbDurationMs > 0,
                profile = settingsSnapshot.reverbProfile,
                decayMs = reverbDurationMs,
                smoothingTimeMs = safeConfig.smoothingTimeMs,
            ),
        )
        // A seek resets signal history, but the peak response depends only on settings and rate.
        if (settingsSnapshot != headroomSettings || sampleRateHz != headroomRateHz) {
            val reverbHeadroomDb = ReverbProcessorModel.automaticHeadroomDb(
                profile = settingsSnapshot.reverbProfile,
                decayMs = reverbDurationMs,
            )
            cachedHeadroomDb = EqualizerDspModel.automaticHeadroomDb(
                bandGainsDb = targetBandGainsDb,
                bassShelfDb = targetBassShelfDb,
                bassBodyDb = targetBassBodyDb,
                bassAccentDb = targetBassAccentDb,
                bassTrimDb = targetBassTrimDb,
                midrangeToneDb = targetMidrangeDb,
                bassPregainDb = targetBassPregainDb,
                trebleBoostDb = targetTrebleDb,
                spaciousnessAmount = spaciousnessAmount,
                sampleRateHz = sampleRateHz,
                reverbHeadroomDb = reverbHeadroomDb,
                config = safeConfig,
            )
            headroomSettings = settingsSnapshot
            headroomRateHz = sampleRateHz
        }
        targetAutoHeadroomDb = cachedHeadroomDb
        coefficientUpdatePending = true
        appliedSettings = settingsSnapshot
    }

    private fun canBypassProcessing(): Boolean {
        return !settingsHaveSignalAlteringEffects &&
            limiterGain == 1f &&
            abs(manualPreampDb) <= 0.0001f &&
            abs(currentWetMix) <= 0.0001f &&
            abs(targetWetMix) <= 0.0001f &&
            abs(currentBassAmount) <= 0.0001f &&
            abs(targetBassAmount) <= 0.0001f &&
            abs(currentBassShelfDb) <= 0.0001f &&
            abs(currentBassBodyDb) <= 0.0001f &&
            abs(currentBassAccentDb) <= 0.0001f &&
            abs(currentBassTrimDb) <= 0.0001f &&
            abs(currentBassPregainDb) <= 0.0001f &&
            abs(currentMidrangeDb) <= 0.0001f &&
            abs(currentTrebleDb) <= 0.0001f &&
            abs(currentAutoHeadroomDb) <= 0.0001f &&
            !currentBandGainsActive &&
            !targetBandGainsActive &&
            reverbProcessor.isBypassed() &&
            harmonicEnhancer.isBypassed() &&
            spaciousnessProcessor.isBypassed()
    }

    private fun stepTowardsTargets() {
        manualPreampDb = smooth(manualPreampDb, targetPreampDb, smoothingAlpha)
        currentWetMix = smooth(currentWetMix, targetWetMix, smoothingAlpha)
        currentBassShelfDb = smooth(currentBassShelfDb, targetBassShelfDb, smoothingAlpha)
        currentBassBodyDb = smooth(currentBassBodyDb, targetBassBodyDb, smoothingAlpha)
        currentBassAccentDb = smooth(currentBassAccentDb, targetBassAccentDb, smoothingAlpha)
        currentBassTrimDb = smooth(currentBassTrimDb, targetBassTrimDb, smoothingAlpha)
        currentBassPregainDb = smooth(currentBassPregainDb, targetBassPregainDb, smoothingAlpha)
        val detectorWasActive = currentBassAmount > 0.0005f
        currentBassAmount = smooth(currentBassAmount, targetBassAmount, smoothingAlpha)
        if (currentBassAmount > 0.0005f) {
            val reduction = HighQualityBassProcessorModel.dynamicReductionDbForSanitizedConfig(
                lowBandEnvelope = bassEnergyEnvelope.sum() / bassEnergyEnvelope.size,
                amountNormalized = currentBassAmount,
                safeConfig = safeBassConfig,
            )
            currentBassDynamicReductionDb = smooth(currentBassDynamicReductionDb, reduction, smoothingAlpha * 0.55f)
        } else if (detectorWasActive) {
            bassEnergyEnvelope.fill(0f)
            bassDetectorFilters.forEach(BiquadFilterState::reset)
            currentBassDynamicReductionDb = 0f
        }
        currentMidrangeDb = smooth(currentMidrangeDb, targetMidrangeDb, smoothingAlpha)
        currentTrebleDb = smooth(currentTrebleDb, targetTrebleDb, smoothingAlpha)
        currentAutoHeadroomDb = smooth(currentAutoHeadroomDb, targetAutoHeadroomDb, smoothingAlpha)
        val inputGainDb = manualPreampDb + currentBassPregainDb + currentAutoHeadroomDb
        if (inputGainDb != currentInputGainDb) {
            currentInputGainDb = inputGainDb
            currentInputGainLinear = dbToLinear(inputGainDb)
        }
        var hasActiveCurrentBand = false
        for (index in currentBandGainsDb.indices) {
            currentBandGainsDb[index] = smooth(currentBandGainsDb[index], targetBandGainsDb[index], smoothingAlpha)
            if (abs(currentBandGainsDb[index]) > 0.0001f) hasActiveCurrentBand = true
        }
        currentBandGainsActive = hasActiveCurrentBand
    }

    private fun rebuildCoefficients() {
        coefficientPlanBuilds += 1L
        updateBandFilters()
        val bassEnabled = if (currentBassAmount > 0.0005f) 1f else 0f
        val effectiveShelfDb = (currentBassShelfDb + currentBassDynamicReductionDb).coerceAtLeast(0f)
        val effectiveBodyDb = (currentBassBodyDb + (currentBassDynamicReductionDb * 0.35f)).coerceAtLeast(0f)
        val effectivePunchDb = (currentBassAccentDb + (currentBassDynamicReductionDb * 0.5f)).coerceAtLeast(0f)
        updateTone(Tone.HighPass, bassHighPassFilters, bassEnabled) {
            if (bassEnabled != 0f) {
                BiquadCoefficients.highPass(
                    sampleRateHz = sampleRateHz.toFloat(),
                    cutoffFrequencyHz = safeConfig.bassConfig.highPassFrequencyHz,
                    q = 0.707f,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Detector, bassDetectorFilters, bassEnabled) {
            if (bassEnabled != 0f) {
                BiquadCoefficients.lowPass(
                    sampleRateHz = sampleRateHz.toFloat(),
                    cutoffFrequencyHz = safeConfig.bassConfig.detectorLowPassFrequencyHz,
                    q = 0.707f,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Shelf, bassFilters, effectiveShelfDb) {
            BiquadCoefficients.lowShelf(
                sampleRateHz = sampleRateHz.toFloat(),
                cornerFrequencyHz = safeConfig.bassConfig.shelfFrequencyHz,
                slope = safeConfig.bassConfig.shelfSlope,
                gainDb = effectiveShelfDb,
            )
        }
        updateTone(Tone.Body, bassBodyFilters, effectiveBodyDb) {
            if (abs(effectiveBodyDb) > 0.01f) {
                BiquadCoefficients.peaking(
                    sampleRateHz = sampleRateHz.toFloat(),
                    centerFrequencyHz = safeConfig.bassConfig.bodyCenterHz,
                    q = safeConfig.bassConfig.bodyQ,
                    gainDb = effectiveBodyDb,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Accent, bassAccentFilters, effectivePunchDb) {
            if (abs(effectivePunchDb) > 0.01f) {
                BiquadCoefficients.peaking(
                    sampleRateHz = sampleRateHz.toFloat(),
                    centerFrequencyHz = safeConfig.bassConfig.punchCenterHz,
                    q = safeConfig.bassConfig.punchQ,
                    gainDb = effectivePunchDb,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Trim, bassTrimFilters, currentBassTrimDb) {
            if (abs(currentBassTrimDb) > 0.01f) {
                BiquadCoefficients.peaking(
                    sampleRateHz = sampleRateHz.toFloat(),
                    centerFrequencyHz = safeConfig.bassConfig.mudTrimCenterHz,
                    q = safeConfig.bassConfig.mudTrimQ,
                    gainDb = currentBassTrimDb,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Midrange, midrangeFilters, currentMidrangeDb) {
            if (abs(currentMidrangeDb) > 0.01f) {
                BiquadCoefficients.peaking(
                    sampleRateHz = sampleRateHz.toFloat(),
                    centerFrequencyHz = safeConfig.midrangeCenterFrequencyHz,
                    q = safeConfig.midrangeQ,
                    gainDb = currentMidrangeDb,
                )
            } else BiquadCoefficients.identity()
        }
        updateTone(Tone.Treble, trebleFilters, currentTrebleDb) {
            BiquadCoefficients.highShelf(
                sampleRateHz = sampleRateHz.toFloat(),
                cornerFrequencyHz = safeConfig.trebleShelfFrequencyHz,
                slope = safeConfig.trebleShelfSlope,
                gainDb = currentTrebleDb,
            )
        }
        updateSettledState()
    }

    private fun updateBandFilters() {
        activeBandCount = 0
        for (bandIndex in currentBandGainsDb.indices) {
            val frequencyHz = activeBandFrequenciesHz.getOrElse(bandIndex) { -1f }
            val bandIsActive = frequencyHz > 0f && abs(currentBandGainsDb[bandIndex]) > 0.01f
            if (bandIsActive) activeBandIndices[activeBandCount++] = bandIndex
            // Dynamic bass keeps updating even after the equalizer bands settle.
            val gainDb = if (bandIsActive) currentBandGainsDb[bandIndex] else 0f
            if (appliedBandGainsDb[bandIndex] == gainDb) continue
            val coefficients = if (bandIsActive) {
                BiquadCoefficients.peaking(
                    sampleRateHz = sampleRateHz.toFloat(),
                    centerFrequencyHz = frequencyHz,
                    q = EqualizerDspModel.bandDefinition(bandIndex).q,
                    gainDb = gainDb,
                )
            } else {
                BiquadCoefficients.identity()
            }
            for (channel in bandFilters) {
                if (!bandIsActive) channel[bandIndex].reset()
                channel[bandIndex].setCoefficients(coefficients)
                coefficientApplications += 1L
            }
            appliedBandGainsDb[bandIndex] = gainDb
        }
    }

    // Rate and filter shape are fixed until flush. Only the effective gain can change within a stream.
    private inline fun updateTone(
        tone: Tone,
        filters: Array<BiquadFilterState>,
        gain: Float,
        build: () -> BiquadCoefficients,
    ) {
        if (appliedToneGains[tone.ordinal] == gain) return
        val coefficients = build()
        appliedToneGains[tone.ordinal] = gain
        for (filter in filters) filter.setCoefficients(coefficients)
        coefficientApplications += filters.size
    }

    private fun updateSettledState() {
        toneFiltersIdle = true
        for (channelIndex in 0 until channelCount) {
            // Identity filters still carry up to two samples of delay after a settings change.
            toneFiltersIdle = toneFiltersIdle && bassHighPassFilters[channelIndex].isIdle &&
                bassFilters[channelIndex].isIdle && bassBodyFilters[channelIndex].isIdle &&
                bassAccentFilters[channelIndex].isIdle && bassTrimFilters[channelIndex].isIdle &&
                midrangeFilters[channelIndex].isIdle && trebleFilters[channelIndex].isIdle
        }
        // Positive bass uses a signal-dependent envelope. Keep its original control cadence.
        controlsSettled = currentWetMix == targetWetMix && currentAutoHeadroomDb == targetAutoHeadroomDb &&
            manualPreampDb == targetPreampDb &&
            currentBassPregainDb == targetBassPregainDb && currentBassAmount == 0f && targetBassAmount == 0f &&
            currentBassDynamicReductionDb == 0f && currentBassShelfDb == targetBassShelfDb &&
            currentBassBodyDb == targetBassBodyDb && currentBassAccentDb == targetBassAccentDb &&
            currentBassTrimDb == targetBassTrimDb && currentMidrangeDb == targetMidrangeDb &&
            currentTrebleDb == targetTrebleDb && currentBandGainsDb.contentEquals(targetBandGainsDb)
    }

    private fun processChannelSample(
        channelIndex: Int,
        sample: Float,
    ): Float {
        var processed = sample * currentInputGainLinear
        var activeIndex = 0
        while (activeIndex < activeBandCount) {
            processed = bandFilters[channelIndex][activeBandIndices[activeIndex]].process(processed)
            activeIndex += 1
        }
        if (toneFiltersIdle && currentBassAmount <= 0.0005f) return processed
        val bassDetectorInput = if (currentBassAmount > 0.0005f) {
            bassDetectorFilters[channelIndex].process(processed)
        } else {
            0f
        }
        processed = bassHighPassFilters[channelIndex].process(processed)
        processed = bassFilters[channelIndex].process(processed)
        processed = bassBodyFilters[channelIndex].process(processed)
        processed = bassAccentFilters[channelIndex].process(processed)
        processed = bassTrimFilters[channelIndex].process(processed)
        processed = midrangeFilters[channelIndex].process(processed)
        processed = trebleFilters[channelIndex].process(processed)
        updateBassEnergyEnvelope(channelIndex, bassDetectorInput)
        return processed
    }

    private fun updateBassEnergyEnvelope(
        channelIndex: Int,
        sample: Float,
    ) {
        if (channelIndex !in bassEnergyEnvelope.indices || currentBassAmount <= 0.0005f) return
        val detectorSample = abs(sample).coerceIn(0f, 1f)
        val current = bassEnergyEnvelope[channelIndex]
        val alpha = if (detectorSample > current) bassEnvelopeAttackAlpha else bassEnvelopeReleaseAlpha
        bassEnergyEnvelope[channelIndex] = current + ((detectorSample - current) * alpha)
    }

    private fun mixDryWet(
        dry: Float,
        wet: Float,
        wetMix: Float,
    ): Float {
        return dry + ((wet - dry) * wetMix.coerceIn(0f, 1f))
    }

    private fun readSample(
        inputBuffer: java.nio.ByteBuffer,
        encoding: Int,
    ): Float {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> (inputBuffer.short.toInt() / 32768f).coerceIn(-1f, 1f)
            C.ENCODING_PCM_24BIT -> {
                val b0 = inputBuffer.get().toInt() and 0xFF
                val b1 = inputBuffer.get().toInt() and 0xFF
                val b2 = inputBuffer.get().toInt() and 0xFF
                var value = b0 or (b1 shl 8) or (b2 shl 16)
                if (value and 0x00800000 != 0) {
                    value = value or -0x01000000
                }
                (value / 8_388_608f).coerceIn(-1f, 1f)
            }
            C.ENCODING_PCM_32BIT -> (inputBuffer.int / 2_147_483_648f).coerceIn(-1f, 1f)
            C.ENCODING_PCM_FLOAT -> inputBuffer.float.let { sample ->
                if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
            }
            else -> 0f
        }
    }

    private fun writeSample(
        outputBuffer: java.nio.ByteBuffer,
        encoding: Int,
        sample: Float,
    ) {
        val clamped = sample.coerceIn(-1f, 1f)
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                outputBuffer.putShort((clamped * 32_768f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
            C.ENCODING_PCM_24BIT -> {
                val value = (clamped * 8_388_608f).roundToInt().coerceIn(-8_388_608, 8_388_607)
                outputBuffer.put((value and 0xFF).toByte())
                outputBuffer.put(((value shr 8) and 0xFF).toByte())
                outputBuffer.put(((value shr 16) and 0xFF).toByte())
            }
            C.ENCODING_PCM_32BIT -> {
                outputBuffer.putInt((clamped * Int.MAX_VALUE.toFloat()).roundToInt())
            }
            C.ENCODING_PCM_FLOAT -> outputBuffer.putFloat(clamped)
        }
    }

    private fun smooth(
        current: Float,
        target: Float,
        alpha: Float,
    ): Float {
        if (abs(current - target) <= 0.0001f) return target
        return current + ((target - current) * alpha.coerceIn(0f, 1f))
    }

    private fun dbToLinear(db: Float): Float {
        return 10f.pow(db / 20f)
    }

    private fun frameLimiterGain(peak: Float): Float {
        // Once the wet path fades out, dry peaks must not keep the limiter engaged.
        return safetyLimiterGain(if (currentWetMix == 0f && targetWetMix == 0f) 0f else peak)
    }

    private fun limitSample(mixed: Float, gain: Float): Float {
        if (gain == 1f) return mixed
        val limited = mixed * gain
        val reduction = abs(mixed) - abs(limited)
        if (reduction > 0.00001f) {
            limiterPeakReduction = max(limiterPeakReduction, reduction)
            limiterEvents += 1
        }
        return limited
    }

    private fun safetyLimiterGain(sampleAbs: Float): Float {
        val threshold = safeConfig.limiterThreshold
        if (limiterGain == 1f && sampleAbs <= threshold) return 1f
        val knee = safeConfig.limiterKnee
        val targetGain = if (sampleAbs <= threshold) {
            1f
        } else {
            // The previous knee curve was capped at the threshold before calculating gain.
            val cappedThreshold = if (knee.isNaN()) Float.NaN else threshold
            cappedThreshold / sampleAbs.coerceAtLeast(1e-9f)
        }
        val attack = 0.42f
        limiterGain = if (targetGain < limiterGain) {
            limiterGain + ((targetGain - limiterGain) * attack)
        } else {
            val released = limiterGain + ((targetGain - limiterGain) * limiterReleaseAlpha)
            // At high sample rates the last release step can round back to the same float.
            if (released == limiterGain) targetGain else released
        }.coerceIn(0f, 1f)
        // Link channels to the frame peak so their relative levels do not depend on channel order.
        return min(limiterGain, targetGain)
    }

    internal fun debugSnapshot(): EqualizerDiagnosticsSnapshot {
        limiterGainReductionDb = if (limiterGain < 0.9999f) {
            20f * kotlin.math.log10(limiterGain.coerceAtLeast(1e-6f))
        } else {
            0f
        }
        return EqualizerDiagnosticsSnapshot(
            sampleRateHz = sampleRateHz,
            computedHeadroomDb = currentAutoHeadroomDb,
            activeFilterCount = activeBandCount +
                (if (currentBassAmount > 0.0005f) 1 else 0) +
                (if (abs(currentBassShelfDb) > 0.01f) 1 else 0) +
                (if (abs(currentBassBodyDb) > 0.01f) 1 else 0) +
                (if (abs(currentBassAccentDb) > 0.01f) 1 else 0) +
                (if (abs(currentBassTrimDb) > 0.01f) 1 else 0) +
                (if (abs(currentMidrangeDb) > 0.01f) 1 else 0) +
                (if (abs(currentTrebleDb) > 0.01f) 1 else 0) +
                (if ((appliedSettings?.reverbDurationMs ?: 0) > 0) 1 else 0) +
                (if (!spaciousnessProcessor.isBypassed()) 1 else 0),
            bassShelfGainDb = currentBassShelfDb,
            bassBodyGainDb = currentBassBodyDb,
            bassPunchGainDb = currentBassAccentDb,
            bassMudTrimDb = currentBassTrimDb,
            bassDynamicReductionDb = currentBassDynamicReductionDb,
            limiterPeakReduction = limiterPeakReduction,
            limiterGainReductionDb = limiterGainReductionDb,
            limiterEvents = limiterEvents,
            dspBypassed = targetWetMix == 0f,
            coefficientPlanBuilds = coefficientPlanBuilds,
            coefficientApplications = coefficientApplications,
        )
    }

    private fun envelopeAlpha(
        sampleRateHz: Int,
        seconds: Double,
    ): Float {
        val safeSampleRate = sampleRateHz.coerceAtLeast(8_000).toDouble()
        return (1.0 - exp(-1.0 / (safeSampleRate * seconds))).toFloat().coerceIn(0.0001f, 1f)
    }
}

internal data class EqualizerDiagnosticsSnapshot(
    val sampleRateHz: Int,
    val computedHeadroomDb: Float,
    val activeFilterCount: Int,
    val bassShelfGainDb: Float,
    val bassBodyGainDb: Float,
    val bassPunchGainDb: Float,
    val bassMudTrimDb: Float,
    val bassDynamicReductionDb: Float,
    val limiterPeakReduction: Float,
    val limiterGainReductionDb: Float,
    val limiterEvents: Long,
    val dspBypassed: Boolean,
    val coefficientPlanBuilds: Long,
    val coefficientApplications: Long,
)

private data class BiquadCoefficients(
    val b0: Float,
    val b1: Float,
    val b2: Float,
    val a1: Float,
    val a2: Float,
) {
    companion object {
        private val IDENTITY = BiquadCoefficients(
            b0 = 1f,
            b1 = 0f,
            b2 = 0f,
            a1 = 0f,
            a2 = 0f,
        )

        fun identity(): BiquadCoefficients = IDENTITY

        fun peaking(
            sampleRateHz: Float,
            centerFrequencyHz: Float,
            q: Float,
            gainDb: Float,
        ): BiquadCoefficients {
            if (abs(gainDb) <= 0.0001f) return identity()
            val safeSampleRate = sampleRateHz.coerceAtLeast(8_000f)
            val nyquist = safeSampleRate / 2f
            val safeFrequency = centerFrequencyHz.coerceIn(10f, nyquist * 0.92f)
            val safeQ = q.coerceIn(0.2f, 12f)
            val a = 10.0.pow(gainDb / 40.0).toFloat()
            val w0 = (2.0 * PI * safeFrequency / safeSampleRate).toFloat()
            val alpha = (sin(w0) / (2f * safeQ)).coerceAtLeast(1e-6f)
            val cosW0 = kotlin.math.cos(w0)
            val b0 = 1f + (alpha * a)
            val b1 = -2f * cosW0
            val b2 = 1f - (alpha * a)
            val a0 = 1f + (alpha / a)
            val a1 = -2f * cosW0
            val a2 = 1f - (alpha / a)
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }

        fun highPass(
            sampleRateHz: Float,
            cutoffFrequencyHz: Float,
            q: Float,
        ): BiquadCoefficients {
            val safeSampleRate = sampleRateHz.coerceAtLeast(8_000f)
            val nyquist = safeSampleRate / 2f
            val safeCutoff = cutoffFrequencyHz.coerceIn(10f, nyquist * 0.72f)
            val safeQ = q.coerceIn(0.2f, 4f)
            val w0 = (2.0 * PI * safeCutoff / safeSampleRate).toFloat()
            val cosW0 = kotlin.math.cos(w0)
            val sinW0 = sin(w0)
            val alpha = (sinW0 / (2f * safeQ)).coerceAtLeast(1e-6f)
            val b0 = (1f + cosW0) / 2f
            val b1 = -(1f + cosW0)
            val b2 = (1f + cosW0) / 2f
            val a0 = 1f + alpha
            val a1 = -2f * cosW0
            val a2 = 1f - alpha
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }

        fun lowPass(
            sampleRateHz: Float,
            cutoffFrequencyHz: Float,
            q: Float,
        ): BiquadCoefficients {
            val safeSampleRate = sampleRateHz.coerceAtLeast(8_000f)
            val nyquist = safeSampleRate / 2f
            val safeCutoff = cutoffFrequencyHz.coerceIn(20f, nyquist * 0.72f)
            val safeQ = q.coerceIn(0.2f, 4f)
            val w0 = (2.0 * PI * safeCutoff / safeSampleRate).toFloat()
            val cosW0 = kotlin.math.cos(w0)
            val sinW0 = sin(w0)
            val alpha = (sinW0 / (2f * safeQ)).coerceAtLeast(1e-6f)
            val b0 = (1f - cosW0) / 2f
            val b1 = 1f - cosW0
            val b2 = (1f - cosW0) / 2f
            val a0 = 1f + alpha
            val a1 = -2f * cosW0
            val a2 = 1f - alpha
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }

        fun lowShelf(
            sampleRateHz: Float,
            cornerFrequencyHz: Float,
            slope: Float,
            gainDb: Float,
        ): BiquadCoefficients {
            if (abs(gainDb) <= 0.0001f) return identity()
            val safeSampleRate = sampleRateHz.coerceAtLeast(8_000f)
            val safeCorner = cornerFrequencyHz.coerceIn(20f, safeSampleRate / 2.4f)
            val safeSlope = slope.coerceIn(0.35f, 1.4f)
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * safeCorner / safeSampleRate
            val cosW0 = kotlin.math.cos(w0).toFloat()
            val sinW0 = kotlin.math.sin(w0).toFloat()
            val alpha = (sinW0 / 2f) * sqrt(((a + (1.0 / a)) * ((1f / safeSlope) - 1f)) + 2.0).toFloat()
            val beta = 2f * sqrt(a).toFloat() * alpha
            val b0 = (a * ((a + 1.0) - ((a - 1.0) * cosW0) + beta)).toFloat()
            val b1 = (2.0 * a * ((a - 1.0) - ((a + 1.0) * cosW0))).toFloat()
            val b2 = (a * ((a + 1.0) - ((a - 1.0) * cosW0) - beta)).toFloat()
            val a0 = ((a + 1.0) + ((a - 1.0) * cosW0) + beta).toFloat()
            val a1 = (-2.0 * ((a - 1.0) + ((a + 1.0) * cosW0))).toFloat()
            val a2 = ((a + 1.0) + ((a - 1.0) * cosW0) - beta).toFloat()
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }

        fun highShelf(
            sampleRateHz: Float,
            cornerFrequencyHz: Float,
            slope: Float,
            gainDb: Float,
        ): BiquadCoefficients {
            if (abs(gainDb) <= 0.0001f) return identity()
            val safeSampleRate = sampleRateHz.coerceAtLeast(8_000f)
            val safeCorner = cornerFrequencyHz.coerceIn(400f, safeSampleRate / 2.4f)
            val safeSlope = slope.coerceIn(0.35f, 1.4f)
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * safeCorner / safeSampleRate
            val cosW0 = kotlin.math.cos(w0).toFloat()
            val sinW0 = kotlin.math.sin(w0).toFloat()
            val alpha = (sinW0 / 2f) * sqrt(((a + (1.0 / a)) * ((1f / safeSlope) - 1f)) + 2.0).toFloat()
            val beta = 2f * sqrt(a).toFloat() * alpha
            val b0 = (a * ((a + 1.0) + ((a - 1.0) * cosW0) + beta)).toFloat()
            val b1 = (-2.0 * a * ((a - 1.0) + ((a + 1.0) * cosW0))).toFloat()
            val b2 = (a * ((a + 1.0) + ((a - 1.0) * cosW0) - beta)).toFloat()
            val a0 = ((a + 1.0) - ((a - 1.0) * cosW0) + beta).toFloat()
            val a1 = (2.0 * ((a - 1.0) - ((a + 1.0) * cosW0))).toFloat()
            val a2 = ((a + 1.0) - ((a - 1.0) * cosW0) - beta).toFloat()
            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }
    }

    fun magnitudeResponseDb(
        frequencyHz: Float,
        sampleRateHz: Float,
    ): Float {
        if (isIdentity()) return 0f
        val omega = 2.0 * PI * frequencyHz.coerceAtLeast(0.1f).toDouble() / sampleRateHz.coerceAtLeast(1f).toDouble()
        val cos1 = kotlin.math.cos(omega)
        val sin1 = kotlin.math.sin(omega)
        val cos2 = kotlin.math.cos(omega * 2.0)
        val sin2 = kotlin.math.sin(omega * 2.0)
        val numeratorReal = b0 + (b1 * cos1).toFloat() + (b2 * cos2).toFloat()
        val numeratorImag = (-(b1 * sin1) - (b2 * sin2)).toFloat()
        val denominatorReal = 1f + (a1 * cos1).toFloat() + (a2 * cos2).toFloat()
        val denominatorImag = (-(a1 * sin1) - (a2 * sin2)).toFloat()
        val numeratorMagnitude = sqrt((numeratorReal * numeratorReal) + (numeratorImag * numeratorImag))
        val denominatorMagnitude = sqrt((denominatorReal * denominatorReal) + (denominatorImag * denominatorImag))
        val magnitude = (numeratorMagnitude / denominatorMagnitude.coerceAtLeast(1e-12f)).coerceAtLeast(1e-12f)
        return (20.0 * kotlin.math.log10(magnitude.toDouble())).toFloat()
    }

    fun isIdentity(): Boolean {
        return abs(b0 - 1f) <= 0.00001f &&
            abs(b1) <= 0.00001f &&
            abs(b2) <= 0.00001f &&
            abs(a1) <= 0.00001f &&
            abs(a2) <= 0.00001f
    }
}

private class BiquadFilterState {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f

    val isIdle: Boolean
        get() = b0 == 1f && b1 == 0f && b2 == 0f && a1 == 0f && a2 == 0f && z1 == 0f && z2 == 0f

    fun setCoefficients(coefficients: BiquadCoefficients) {
        b0 = coefficients.b0
        b1 = coefficients.b1
        b2 = coefficients.b2
        a1 = coefficients.a1
        a2 = coefficients.a2
    }

    fun process(sample: Float): Float {
        val output = (b0 * sample) + z1
        z1 = (b1 * sample) - (a1 * output) + z2
        z2 = (b2 * sample) - (a2 * output)
        return output
    }

    fun reset() {
        z1 = 0f
        z2 = 0f
    }
}
