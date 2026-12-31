package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Streaming, linear-phase Blackman-windowed sinc interpolation, independent for each channel. */
@UnstableApi
internal class UpscalerAudioProcessor(
    settings: UpscalerSettings,
    private val supportsOutput: (Int, Int) -> Boolean = { rate, channels ->
        val mask = Util.getAudioTrackChannelConfig(channels)
        mask != 0 && AudioTrack.getMinBufferSize(rate, mask, C.ENCODING_PCM_16BIT) > 0
    },
) : BaseAudioProcessor() {
    private var settings = settings.sanitized()
    @Volatile private var requested = this.settings
    internal val enabled: Boolean get() = requested.enabled
    private var radius = if (settings.highPrecision) 32 else 16
    private var lookahead = radius
    private var gain = 10.0.pow(-this.settings.headroomDb / 20.0).toFloat()
    private var targetGain = gain
    private var gainRampFrames = 0
    internal var preferFloatOutput: Boolean = false
    internal var supportsFloatOutput: (Int, Int) -> Boolean = { rate, channels ->
        val mask = Util.getAudioTrackChannelConfig(channels)
        mask != 0 && AudioTrack.getMinBufferSize(rate, mask, C.ENCODING_PCM_FLOAT) > 0
    }
    private var factor = 1
    private var pendingFactor = 1
    @Volatile private var configurationGeneration = 0L
    @Volatile internal var effectiveFactor: Int? = null
        private set
    @Volatile internal var onEffectiveFactorChanged: ((Int?, Long) -> Unit)? = null
    private var kernels = emptyArray<FloatArray>()
    private var history = emptyArray<FloatArray>()
    private var inputFrames = 0L
    private var nextCenter = 0L
    private var tailOutput = AudioProcessor.EMPTY_BUFFER
    private var partialFrame = AudioProcessor.EMPTY_BUFFER
    // Retain the full window even in standard mode so precision can change mid-stream.
    private val capacity = 65

    internal fun requestSettings(value: UpscalerSettings) {
        requested = value.sanitized()
    }

    // Only the playback thread changes DSP state, between complete input buffers.
    internal fun applyRequestedSettings(): Boolean {
        val next = requested
        if (next === settings) return false
        val previous = settings
        settings = next
        if (previous.headroomDb != next.headroomDb) {
            targetGain = 10.0.pow(-next.headroomDb / 20.0).toFloat()
            gainRampFrames = (inputAudioFormat.sampleRate / 500).coerceAtLeast(1)
        }
        if (previous.highPrecision != next.highPrecision) {
            radius = if (next.highPrecision) 32 else 16
            // Never drop or repeat frames when switching back to a shorter filter.
            lookahead = maxOf(lookahead, radius)
            kernels = if (factor > 1) Array(factor) { kernel(it.toDouble() / factor) } else emptyArray()
        }
        if (previous.enabled != next.enabled) return true
        if (!next.enabled || previous.multiplier == next.multiplier) return false
        // Different requests can resolve to the same hardware-limited rate.
        return factor == 1 || selectOutput(inputAudioFormat) != outputAudioFormat
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        configurationGeneration++
        val output = selectOutput(inputAudioFormat)
        pendingFactor = if (output == AudioProcessor.AudioFormat.NOT_SET) 1 else output.sampleRate / inputAudioFormat.sampleRate
        return output
    }

    internal fun reportBypass() {
        configurationGeneration++
        effectiveFactor = 1
        onEffectiveFactorChanged?.invoke(1, configurationGeneration)
    }

    internal fun selectOutput(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!settings.enabled || inputAudioFormat.channelCount !in 1..8 ||
            inputAudioFormat.sampleRate <= 0 || inputAudioFormat.encoding !in SUPPORTED_ENCODINGS
        ) return AudioProcessor.AudioFormat.NOT_SET
        var candidate = settings.multiplier
        while (candidate >= 2) {
            val rate = inputAudioFormat.sampleRate.toLong() * candidate
            if (rate <= MAX_OUTPUT_RATE) {
                val floatSupported = preferFloatOutput && supportsFloatOutput(rate.toInt(), inputAudioFormat.channelCount)
                if (floatSupported || supportsOutput(rate.toInt(), inputAudioFormat.channelCount)) {
                    val encoding = if (floatSupported) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
                    return AudioProcessor.AudioFormat(rate.toInt(), inputAudioFormat.channelCount, encoding)
                }
            }
            candidate /= 2
        }
        return AudioProcessor.AudioFormat.NOT_SET
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        tailOutput = AudioProcessor.EMPTY_BUFFER
        factor = pendingFactor
        gain = targetGain
        gainRampFrames = 0
        lookahead = radius
        inputFrames = 0
        nextCenter = 0
        val frameSize = if (factor > 1) inputAudioFormat.bytesPerFrame else 0
        if (frameSize == 0) {
            partialFrame = AudioProcessor.EMPTY_BUFFER
        } else if (partialFrame.capacity() != frameSize) {
            partialFrame = ByteBuffer.allocateDirect(frameSize).order(ByteOrder.nativeOrder())
        } else {
            partialFrame.clear()
        }
        // Tap bounds exclude every slot that hasn't been written since this flush.
        val channels = if (factor > 1) inputAudioFormat.channelCount else 0
        if (history.size != channels) {
            history = Array(channels) { FloatArray(capacity * 2) }
        }
        kernels = when {
            factor <= 1 -> emptyArray()
            kernels.size == factor -> kernels
            else -> Array(factor) { phase -> kernel(phase.toDouble() / factor) }
        }
        effectiveFactor = factor
        onEffectiveFactorChanged?.invoke(factor, configurationGeneration)
    }

    internal fun isConfigurationCurrent(generation: Long): Boolean = configurationGeneration == generation

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = inputAudioFormat.channelCount
        val frameSize = inputAudioFormat.bytesPerFrame
        check(frameSize > 0) { "Upscaler requires a configured PCM format" }
        if (partialFrame.position() == 0 && inputBuffer.remaining() % frameSize == 0) {
            queueAlignedInput(inputBuffer, channels, frameSize)
            return
        }
        val frames = ((partialFrame.position().toLong() + inputBuffer.remaining()) / frameSize)
            .coerceAtMost(BLOCK_FRAMES.toLong()).toInt()
        val output = replaceOutputBuffer(frames * factor * channels * outputBytesPerSample())
        if (frames == 0) {
            partialFrame.put(inputBuffer)
            output.flip()
            return
        }
        var slot = (inputFrames % capacity).toInt()
        var processedFrames = 0
        if (partialFrame.position() > 0) {
            val previousLimit = inputBuffer.limit()
            inputBuffer.limit(inputBuffer.position() + partialFrame.remaining())
            try {
                partialFrame.put(inputBuffer)
            } finally {
                inputBuffer.limit(previousLimit)
            }
            partialFrame.flip()
            readFrame(partialFrame, slot)
            partialFrame.clear()
            inputFrames++
            if (++slot == capacity) slot = 0
            if (nextCenter + lookahead < inputFrames) writeInterpolatedFrames(output)
            processedFrames++
        }
        repeat(frames - processedFrames) {
            readFrame(inputBuffer, slot)
            inputFrames++
            if (++slot == capacity) slot = 0
            if (nextCenter + lookahead < inputFrames) writeInterpolatedFrames(output)
        }
        if (inputBuffer.remaining() < frameSize) partialFrame.put(inputBuffer)
        output.flip()
    }

    // Keep the common aligned loop inline to avoid per-frame dispatch.
    private fun queueAlignedInput(inputBuffer: ByteBuffer, channels: Int, frameSize: Int) {
        val frames = (inputBuffer.remaining() / frameSize).coerceAtMost(BLOCK_FRAMES)
        if (frames == 0) return
        val output = replaceOutputBuffer(frames * factor * channels * outputBytesPerSample())
        var slot = (inputFrames % capacity).toInt()
        repeat(frames) {
            repeat(channels) { channel ->
                val sample = when (inputAudioFormat.encoding) {
                    C.ENCODING_PCM_FLOAT -> inputBuffer.float.let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
                    C.ENCODING_PCM_24BIT -> {
                        val value = (inputBuffer.get().toInt() and 0xff) or
                            ((inputBuffer.get().toInt() and 0xff) shl 8) or
                            (inputBuffer.get().toInt() shl 16)
                        value / 8_388_608f
                    }
                    C.ENCODING_PCM_32BIT -> inputBuffer.int / 2_147_483_648f
                    else -> inputBuffer.short / 32768f
                }
                history[channel][slot] = sample
                history[channel][slot + capacity] = sample
            }
            inputFrames++
            if (++slot == capacity) slot = 0
            if (nextCenter + lookahead < inputFrames) writeInterpolatedFrames(output)
        }
        output.flip()
    }

    private fun readFrame(inputBuffer: ByteBuffer, slot: Int) {
        for (channel in history.indices) {
            val sample = when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_FLOAT -> inputBuffer.float.let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
                C.ENCODING_PCM_24BIT -> {
                    val value = (inputBuffer.get().toInt() and 0xff) or
                        ((inputBuffer.get().toInt() and 0xff) shl 8) or
                        (inputBuffer.get().toInt() shl 16)
                    value / 8_388_608f
                }
                C.ENCODING_PCM_32BIT -> inputBuffer.int / 2_147_483_648f
                else -> inputBuffer.short / 32768f
            }
            history[channel][slot] = sample
            history[channel][slot + capacity] = sample
        }
    }

    override fun onQueueEndOfStream() {
        check(partialFrame.position() == 0) { "PCM input ended with an incomplete frame" }
        // Lookahead is zero-padded; exactly N * factor frames are emitted, without an added tail.
        val remaining = (inputFrames - nextCenter) * factor
        // Keep the tail separate: the caller may still hold the previous output buffer.
        tailOutput = ByteBuffer.allocateDirect((remaining * inputAudioFormat.channelCount * outputBytesPerSample()).toInt())
            .order(ByteOrder.nativeOrder())
        while (nextCenter < inputFrames) writeInterpolatedFrames(tailOutput)
        tailOutput.flip()
    }

    override fun getOutput(): ByteBuffer {
        val output = super.getOutput()
        if (output.hasRemaining()) return output
        return tailOutput.also { tailOutput = AudioProcessor.EMPTY_BUFFER }
    }

    override fun isEnded(): Boolean = super.isEnded() && !tailOutput.hasRemaining()

    private fun writeInterpolatedFrames(output: ByteBuffer) {
        if (gainRampFrames > 0) {
            gain += (targetGain - gain) / gainRampFrames
            gainRampFrames--
        }
        val windowStart = nextCenter - radius + 1
        val firstTap = (-windowStart).coerceAtLeast(0).toInt()
        val lastTap = (inputFrames - windowStart).coerceAtMost(2L * radius).toInt()
        val firstSlot = ((windowStart + firstTap) % capacity).toInt()
        if (history.size == 2) {
            // Share the coefficient loads while keeping each channel's accumulation order.
            val left = history[0]
            val right = history[1]
            for (coefficients in kernels) {
                var l = 0f
                var r = 0f
                var slot = firstSlot
                for (tap in firstTap until lastTap) {
                    val weight = coefficients[tap]
                    l += left[slot] * weight
                    r += right[slot] * weight
                    slot++
                }
                writeSample(output, l)
                writeSample(output, r)
            }
        } else {
            for (coefficients in kernels) {
                for (channel in history) {
                    var sample = 0f
                    var slot = firstSlot
                    var tap = firstTap
                    while (tap + 3 < lastTap) {
                        sample += channel[slot++] * coefficients[tap++]
                        sample += channel[slot++] * coefficients[tap++]
                        sample += channel[slot++] * coefficients[tap++]
                        sample += channel[slot++] * coefficients[tap++]
                    }
                    while (tap < lastTap) sample += channel[slot++] * coefficients[tap++]
                    writeSample(output, sample)
                }
            }
        }
        nextCenter++
    }

    private fun writeSample(output: ByteBuffer, sample: Float) {
        val scaled = sample * gain
        if (outputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            output.putFloat(scaled.coerceIn(-1f, 1f))
        } else {
            output.putShort((scaled * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
    }

    private fun outputBytesPerSample(): Int = if (outputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 4 else 2

    private fun kernel(fraction: Double): FloatArray {
        val weights = DoubleArray(radius * 2) { tap ->
            val distance = tap - radius + 1 - fraction
            val sinc = if (distance == 0.0) 1.0 else sin(PI * distance) / (PI * distance)
            val window = 0.42 + 0.5 * cos(PI * distance / radius) + 0.08 * cos(2 * PI * distance / radius)
            sinc * window
        }
        val sum = weights.sum()
        return FloatArray(weights.size) { (weights[it] / sum).toFloat() }
    }

    override fun onReset() {
        configurationGeneration++
        history = emptyArray()
        kernels = emptyArray()
        inputFrames = 0
        nextCenter = 0
        factor = 1
        pendingFactor = 1
        tailOutput = AudioProcessor.EMPTY_BUFFER
        partialFrame = AudioProcessor.EMPTY_BUFFER
        effectiveFactor = null
        onEffectiveFactorChanged?.invoke(null, configurationGeneration)
    }

    private companion object {
        val SUPPORTED_ENCODINGS = intArrayOf(
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT,
        )
        const val BLOCK_FRAMES = 256
        const val MAX_OUTPUT_RATE = 384_000L
    }
}
