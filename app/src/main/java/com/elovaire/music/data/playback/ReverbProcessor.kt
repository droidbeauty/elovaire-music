package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

private const val MAX_REVERB_DURATION_MS = 500
private const val REVERB_STEP_MS = 50

internal data class ReverbConfig(
    val enabled: Boolean = false,
    val profile: ReverbProfile = ReverbProfile.Dry,
    val decayMs: Int = 0,
    val smoothingTimeMs: Int = 72,
) {
    fun sanitized(): ReverbConfig {
        return copy(
            decayMs = normalizeReverbDurationMs(decayMs),
            smoothingTimeMs = smoothingTimeMs.coerceIn(24, 140),
        )
    }
}

internal object ReverbProcessorModel {
    private const val FLAT_EPSILON = 0.0005f

    fun isBypassed(config: ReverbConfig): Boolean {
        return !config.enabled || config.decayMs <= 0
    }

    fun normalizedAmount(decayMs: Int): Float {
        val safeDecayMs = normalizeReverbDurationMs(decayMs)
        if (safeDecayMs <= 0) return 0f
        return (safeDecayMs / MAX_REVERB_DURATION_MS.toFloat()).toDouble().pow(0.96).toFloat().coerceIn(0f, 1f)
    }

    fun automaticHeadroomDb(
        profile: ReverbProfile,
        decayMs: Int,
    ): Float {
        val amount = normalizedAmount(decayMs)
        if (amount <= FLAT_EPSILON) return 0f
        val compensationDb = when (profile) {
            ReverbProfile.Dry -> 0.42f + (amount * 1.38f)
            ReverbProfile.Wet -> 0.82f + (amount * 2.42f)
        }
        return -compensationDb.coerceAtMost(3.45f)
    }

    fun wetMix(
        profile: ReverbProfile,
        decayMs: Int,
    ): Float {
        val amount = normalizedAmount(decayMs)
        if (amount <= FLAT_EPSILON) return 0f
        return when (profile) {
            ReverbProfile.Dry -> 0.12f + (amount * 0.28f)
            ReverbProfile.Wet -> 0.20f + (amount * 0.42f)
        }.coerceIn(0f, 0.64f)
    }

    fun feedback(
        profile: ReverbProfile,
        decayMs: Int,
    ): Float {
        val amount = normalizedAmount(decayMs)
        return when (profile) {
            ReverbProfile.Dry -> 0.32f + (amount * 0.30f)
            ReverbProfile.Wet -> 0.44f + (amount * 0.32f)
        }.coerceIn(0.2f, 0.79f)
    }

    fun crossMix(
        profile: ReverbProfile,
        decayMs: Int,
    ): Float {
        val amount = normalizedAmount(decayMs)
        return when (profile) {
            ReverbProfile.Dry -> 0.08f + (amount * 0.16f)
            ReverbProfile.Wet -> 0.16f + (amount * 0.24f)
        }.coerceIn(0f, 0.36f)
    }

    fun dampingFrequencyHz(
        profile: ReverbProfile,
        decayMs: Int,
    ): Float {
        val amount = normalizedAmount(decayMs)
        return when (profile) {
            ReverbProfile.Dry -> 6_400f - (amount * 1_550f)
            ReverbProfile.Wet -> 5_200f - (amount * 2_250f)
        }.coerceIn(2_600f, 8_400f)
    }

    fun tapDurationsMs(decayMs: Int): ReverbTapDurations {
        val safeDecay = normalizeReverbDurationMs(decayMs).coerceAtLeast(REVERB_STEP_MS)
        return ReverbTapDurations(
            primaryMs = (24f + (safeDecay * 0.18f)).toInt().coerceAtLeast(16),
            secondaryMs = (42f + (safeDecay * 0.37f)).toInt().coerceAtLeast(28),
            diffuseMs = (78f + (safeDecay * 0.66f)).toInt().coerceAtLeast(48),
            crossMs = (32f + (safeDecay * 0.24f)).toInt().coerceAtLeast(22),
        )
    }
}

internal class ReverbProcessor {
    @Volatile
    private var pendingConfig = ReverbConfig()

    @Volatile
    private var activeConfig = pendingConfig.sanitized()
    private var sampleRateHz = 48_000
    private var samplesPerMillisecond = 48f
    private var channelCount = 2
    private var currentWetMix = 0f
    private var targetWetMix = 0f
    private var currentFeedback = 0f
    private var targetFeedback = 0f
    private var currentCrossMix = 0f
    private var targetCrossMix = 0f
    private var currentDampingFrequencyHz = 6_400f
    private var targetDampingFrequencyHz = 6_400f
    private var configuredDampingFrequencyHz = Float.NaN
    private var configuredDampingSampleRateHz = 0
    private var dampingAlpha = 0f
    private var activeTapDurations = ReverbTapDurations(
        primaryMs = 24,
        secondaryMs = 42,
        diffuseMs = 78,
        crossMs = 32,
    )
    private var activeTapSamples = ReverbTapSamples(
        primary = 1,
        secondary = 1,
        diffuse = 1,
        cross = 1,
    )
    private var previousTapSamples = activeTapSamples
    private var requestedTapSamples = activeTapSamples
    private var tapBlend = 1f
    private var tapBlendStep = 1f
    private var smoothingAlpha = 1f
    private val emptyDelay = FloatArray(0)
    private var leftDelay = emptyDelay
    private var rightDelay = emptyDelay
    private var writeIndex = 0
    private val leftDamping = ReverbLowPassState()
    private val rightDamping = ReverbLowPassState()
    private val monoDamping = ReverbLowPassState()

    fun setConfig(config: ReverbConfig) {
        pendingConfig = config.sanitized()
    }

    fun configure(
        sampleRateHz: Int,
        channelCount: Int,
    ) {
        // A new stream must not inherit a wet level or delay history from the previous format.
        activeConfig = ReverbConfig()
        currentWetMix = 0f
        targetWetMix = 0f
        this.sampleRateHz = sampleRateHz.coerceAtLeast(8_000)
        samplesPerMillisecond = this.sampleRateHz / 1_000f
        this.channelCount = channelCount.coerceAtLeast(1)
        activeTapSamples = activeTapDurations.toSamples(samplesPerMillisecond)
        previousTapSamples = activeTapSamples
        requestedTapSamples = activeTapSamples
        tapBlend = 1f
        smoothingAlpha = smoothingAlpha(
            sampleRateHz = this.sampleRateHz,
            smoothingTimeMs = activeConfig.smoothingTimeMs,
        )
        leftDelay = emptyDelay
        rightDelay = emptyDelay
        reset()
    }

    fun reset() {
        leftDelay.fill(0f)
        rightDelay.fill(0f)
        currentFeedback = 0f
        currentCrossMix = 0f
        currentDampingFrequencyHz = 6_400f
        writeIndex = 0
        leftDamping.reset()
        rightDamping.reset()
        monoDamping.reset()
    }

    fun isBypassed(): Boolean {
        return ReverbProcessorModel.isBypassed(pendingConfig) && ReverbProcessorModel.isBypassed(activeConfig) &&
            currentWetMix == 0f && targetWetMix == 0f
    }

    fun processFrame(
        frame: FloatArray,
        channels: Int,
    ) {
        syncConfig()
        if (frame.isEmpty() || channels <= 0) return
        currentWetMix = smooth(currentWetMix, targetWetMix, smoothingAlpha)
        if (ReverbProcessorModel.isBypassed(activeConfig) && currentWetMix <= 0.0005f) {
            if (currentWetMix != 0f) {
                currentWetMix = 0f
                reset()
            }
            return
        }
        currentFeedback = smooth(currentFeedback, targetFeedback, smoothingAlpha)
        currentCrossMix = smooth(currentCrossMix, targetCrossMix, smoothingAlpha)
        currentDampingFrequencyHz = smooth(currentDampingFrequencyHz, targetDampingFrequencyHz, smoothingAlpha)
        if (currentWetMix <= 0.0005f) return
        updateDampingAlpha()

        if (channelCount == 1 || channels == 1 || frame.size == 1) {
            val monoDelay = leftDelay
            val dry = sanitize(frame[0])
            val primary = readTap(monoDelay, previousTapSamples.primary, activeTapSamples.primary)
            val secondary = readTap(monoDelay, previousTapSamples.secondary, activeTapSamples.secondary)
            val diffuse = readTap(monoDelay, previousTapSamples.diffuse, activeTapSamples.diffuse)
            val wet = shapeWetSignal(monoDamping.process(
                (primary * 0.34f) + (secondary * 0.28f) + (diffuse * 0.22f),
                dampingAlpha,
            ))
            monoDelay[writeIndex] = sanitizeDelayState(dry + (wet * currentFeedback * 0.72f))
            frame[0] = sanitize(dry + (wet * currentWetMix))
            advanceWriteIndex()
            advanceTapTransition()
            return
        }

        val dryLeft = sanitize(frame[0])
        val dryRight = sanitize(frame[1])
        val leftPrimary = readTap(leftDelay, previousTapSamples.primary, activeTapSamples.primary)
        val leftSecondary = readTap(leftDelay, previousTapSamples.secondary, activeTapSamples.secondary)
        val leftDiffuse = readTap(leftDelay, previousTapSamples.diffuse, activeTapSamples.diffuse)
        val rightPrimary = readTap(rightDelay, previousTapSamples.primary, activeTapSamples.primary)
        val rightSecondary = readTap(rightDelay, previousTapSamples.secondary, activeTapSamples.secondary)
        val rightDiffuse = readTap(rightDelay, previousTapSamples.diffuse, activeTapSamples.diffuse)
        val leftCross = readTap(rightDelay, previousTapSamples.cross, activeTapSamples.cross)
        val rightCross = readTap(leftDelay, previousTapSamples.cross, activeTapSamples.cross)

        val wetLeft = shapeWetSignal(leftDamping.process(
            (leftPrimary * 0.34f) +
                (leftSecondary * 0.24f) +
                (leftDiffuse * 0.20f) +
                (leftCross * (0.06f + (currentCrossMix * 0.72f))),
            dampingAlpha,
        ))
        val wetRight = shapeWetSignal(rightDamping.process(
            (rightPrimary * 0.34f) +
                (rightSecondary * 0.24f) +
                (rightDiffuse * 0.20f) +
                (rightCross * (0.06f + (currentCrossMix * 0.72f))),
            dampingAlpha,
        ))

        leftDelay[writeIndex] = sanitizeDelayState(dryLeft + (wetLeft * currentFeedback * 0.76f) + (wetRight * currentCrossMix * 0.62f))
        rightDelay[writeIndex] = sanitizeDelayState(dryRight + (wetRight * currentFeedback * 0.76f) + (wetLeft * currentCrossMix * 0.62f))
        frame[0] = sanitize(dryLeft + (wetLeft * currentWetMix))
        frame[1] = sanitize(dryRight + (wetRight * currentWetMix))
        advanceWriteIndex()
        advanceTapTransition()
    }

    private fun syncConfig() {
        if (pendingConfig === activeConfig) return
        activeConfig = pendingConfig
        smoothingAlpha = smoothingAlpha(
            sampleRateHz = sampleRateHz,
            smoothingTimeMs = activeConfig.smoothingTimeMs,
        )
        if (ReverbProcessorModel.isBypassed(activeConfig)) {
            // Retain the active taps and feedback while the existing wet signal fades out.
            targetWetMix = 0f
            return
        }
        if (leftDelay.isEmpty()) {
            // All taps read before the current frame overwrites the oldest sample.
            val taps = ReverbProcessorModel.tapDurationsMs(MAX_REVERB_DURATION_MS).toSamples(samplesPerMillisecond)
            val size = maxOf(taps.primary, taps.secondary, taps.diffuse, taps.cross)
            leftDelay = FloatArray(size)
            if (channelCount > 1) rightDelay = FloatArray(size)
        }
        targetWetMix = ReverbProcessorModel.wetMix(activeConfig.profile, activeConfig.decayMs)
        targetFeedback = ReverbProcessorModel.feedback(activeConfig.profile, activeConfig.decayMs)
        targetCrossMix = ReverbProcessorModel.crossMix(activeConfig.profile, activeConfig.decayMs)
        targetDampingFrequencyHz = ReverbProcessorModel.dampingFrequencyHz(activeConfig.profile, activeConfig.decayMs)
        activeTapDurations = ReverbProcessorModel.tapDurationsMs(activeConfig.decayMs)
        requestedTapSamples = activeTapDurations.toSamples(samplesPerMillisecond)
        if (currentWetMix <= 0.0005f) {
            activeTapSamples = requestedTapSamples
            previousTapSamples = activeTapSamples
            tapBlend = 1f
        } else if (tapBlend >= 1f && requestedTapSamples != activeTapSamples) {
            startTapTransition()
        }
    }

    private fun startTapTransition() {
        previousTapSamples = activeTapSamples
        activeTapSamples = requestedTapSamples
        tapBlend = 0f
        tapBlendStep = 1f / (sampleRateHz * (activeConfig.smoothingTimeMs / 1_000f))
    }

    private fun advanceTapTransition() {
        if (tapBlend >= 1f) return
        tapBlend = (tapBlend + tapBlendStep).coerceAtMost(1f)
        if (tapBlend == 1f && requestedTapSamples != activeTapSamples) startTapTransition()
    }

    private fun readTap(buffer: FloatArray, previous: Int, current: Int): Float {
        val next = readDelay(buffer, current)
        if (tapBlend >= 1f || previous == current) return next
        val old = readDelay(buffer, previous)
        return old + (next - old) * tapBlend
    }

    private fun readDelay(
        buffer: FloatArray,
        delaySamples: Int,
    ): Float {
        val readIndex = wrapIndex(writeIndex - delaySamples, buffer.size)
        return buffer[readIndex]
    }

    private fun wrapIndex(index: Int, size: Int): Int {
        return if (index < 0) index + size else index
    }

    private fun advanceWriteIndex() {
        writeIndex += 1
        if (writeIndex >= leftDelay.size) {
            writeIndex = 0
        }
    }

    private fun shapeWetSignal(value: Float): Float {
        val safeValue = if (value.isFinite()) value else 0f
        return sanitize(safeValue / (1f + (abs(safeValue) * 0.85f)))
    }

    private fun updateDampingAlpha() {
        if (
            sampleRateHz == configuredDampingSampleRateHz &&
            currentDampingFrequencyHz == configuredDampingFrequencyHz
        ) return
        val safeSampleRate = sampleRateHz.coerceAtLeast(8_000)
        val safeCutoff = currentDampingFrequencyHz.coerceIn(400f, safeSampleRate / 2f * 0.8f)
        dampingAlpha = (1f - exp((-2f * Math.PI.toFloat() * safeCutoff) / safeSampleRate.toFloat()))
            .coerceIn(0.01f, 1f)
        configuredDampingSampleRateHz = sampleRateHz
        configuredDampingFrequencyHz = currentDampingFrequencyHz
    }

    private fun smooth(
        current: Float,
        target: Float,
        alpha: Float,
    ): Float {
        if (abs(current - target) <= 0.0001f) return target
        return current + ((target - current) * alpha.coerceIn(0f, 1f))
    }

    private fun sanitize(sample: Float): Float {
        return if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
    }

    private fun sanitizeDelayState(sample: Float): Float {
        val safe = sanitize(sample)
        return if (abs(safe) < java.lang.Float.MIN_NORMAL) 0f else safe
    }
}

internal data class ReverbTapDurations(
    val primaryMs: Int,
    val secondaryMs: Int,
    val diffuseMs: Int,
    val crossMs: Int,
)

private data class ReverbTapSamples(
    val primary: Int,
    val secondary: Int,
    val diffuse: Int,
    val cross: Int,
)

private fun ReverbTapDurations.toSamples(samplesPerMillisecond: Float): ReverbTapSamples {
    return ReverbTapSamples(
        primary = (samplesPerMillisecond * primaryMs).toInt().coerceAtLeast(1),
        secondary = (samplesPerMillisecond * secondaryMs).toInt().coerceAtLeast(1),
        diffuse = (samplesPerMillisecond * diffuseMs).toInt().coerceAtLeast(1),
        cross = (samplesPerMillisecond * crossMs).toInt().coerceAtLeast(1),
    )
}

internal fun normalizeReverbDurationMs(valueMs: Int): Int {
    return ((valueMs.coerceIn(0, MAX_REVERB_DURATION_MS) + (REVERB_STEP_MS / 2)) / REVERB_STEP_MS) * REVERB_STEP_MS
}

private fun smoothingAlpha(
    sampleRateHz: Int,
    smoothingTimeMs: Int,
): Float {
    val safeSampleRate = sampleRateHz.coerceAtLeast(8_000).toDouble()
    val safeTimeSeconds = smoothingTimeMs.coerceAtLeast(20) / 1_000.0
    return (1.0 - exp(-1.0 / (safeSampleRate * safeTimeSeconds))).toFloat().coerceIn(0f, 1f)
}

private class ReverbLowPassState {
    private var output = 0f

    fun reset() {
        output = 0f
    }

    fun process(input: Float, alpha: Float): Float {
        output += (input - output) * alpha
        if (abs(output) < java.lang.Float.MIN_NORMAL) output = 0f
        return output
    }
}
