package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.audio.ToFloatPcmAudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Media3's standard processor order, with float preserved when silence skipping is inactive. */
@UnstableApi
internal class FloatCompatibleAudioProcessorChain(processors: Array<AudioProcessor>) : AudioProcessorChain {
    private val silence = FloatCompatibleSilenceSkippingProcessor()
    private val sonic = SonicAudioProcessor()
    private val chain = processors + arrayOf(silence, sonic)
    val equalizer = processors.firstOrNull() as? EqualizerAudioProcessor
    private val delegatedStart = if (equalizer == null) 0 else 1
    val hasDelegatedProcessors = processors.size > delegatedStart
    val upscaler = if (processors.size == delegatedStart + 1) processors[delegatedStart] as? UpscalerAudioProcessor else null
    private val withoutEqualizer = if (equalizer == null) chain else chain.copyOfRange(1, chain.size)
    var equalizerAtInput = false

    override fun getAudioProcessors(): Array<AudioProcessor> = if (equalizerAtInput) withoutEqualizer else chain

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        sonic.setSpeed(playbackParameters.speed)
        sonic.setPitch(playbackParameters.pitch)
        return playbackParameters
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean {
        silence.setEnabled(skipSilenceEnabled)
        return skipSilenceEnabled
    }

    override fun getMediaDuration(playoutDuration: Long): Long =
        if (sonic.isActive) sonic.getMediaDuration(playoutDuration) else playoutDuration

    override fun getSkippedOutputFrameCount(): Long = silence.skippedFrames
}

/** The stock silence skipper accepts PCM16; convert only while it is actually enabled. */
@UnstableApi
internal class FloatCompatibleSilenceSkippingProcessor : AudioProcessor {
    private val silence = SilenceSkippingAudioProcessor()
    private val floatPipeline = AudioProcessingPipeline(
        ImmutableList.of(FloatToPcm16Processor(), silence, ToFloatPcmAudioProcessor()),
    )
    private var configured = false
    private var enabled = false
    private var pendingFloat = false
    private var activeFloat = false

    val skippedFrames: Long get() = silence.skippedFrames

    fun setEnabled(value: Boolean) {
        enabled = value
        silence.setEnabled(value)
    }

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        pendingFloat = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> false
            C.ENCODING_PCM_FLOAT -> true
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (pendingFloat) floatPipeline.configure(inputAudioFormat) else silence.configure(inputAudioFormat)
        configured = true
        return inputAudioFormat
    }

    override fun isActive(): Boolean = configured && enabled

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (activeFloat) floatPipeline.queueInput(inputBuffer) else silence.queueInput(inputBuffer)
    }

    override fun queueEndOfStream() {
        if (activeFloat) floatPipeline.queueEndOfStream() else silence.queueEndOfStream()
    }

    override fun getOutput(): ByteBuffer = if (activeFloat) floatPipeline.output else silence.output

    override fun isEnded(): Boolean = if (activeFloat) floatPipeline.isEnded else silence.isEnded

    @Deprecated("Use flush with stream metadata")
    override fun flush() = flush(AudioProcessor.StreamMetadata.DEFAULT)

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (!configured) return
        activeFloat = pendingFloat
        if (activeFloat) floatPipeline.flush(streamMetadata) else silence.flush(streamMetadata)
    }

    override fun reset() {
        floatPipeline.reset()
        configured = false
        pendingFloat = false
        activeFloat = false
        enabled = false
    }
}

@UnstableApi
private class FloatToPcm16Processor : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        check(inputBuffer.remaining() % 4 == 0) { "Float PCM input is not sample aligned" }
        val output = replaceOutputBuffer(inputBuffer.remaining() / 2)
        while (inputBuffer.hasRemaining()) {
            val value = inputBuffer.float.let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            output.putShort((value * 32_768f).roundToInt().coerceIn(-32_768, 32_767).toShort())
        }
        output.flip()
    }
}
