package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.TrimmingAudioProcessor
import java.nio.ByteBuffer

/** Preserves native PCM for live EQ and switches only when the delegate requires PCM16. */
@UnstableApi
internal class PrecisionSwitchingAudioSink(
    sink: AudioSink,
    private val processingRequired: () -> Boolean,
    private val processorsSettled: () -> Boolean,
    private val encodedProcessingRequired: () -> Boolean = processingRequired,
    private val floatOutputEnabled: Boolean = true,
    private val processorChain: FloatCompatibleAudioProcessorChain? = null,
) : ForwardingAudioSink(sink) {
    private var inputEqualizer: EqualizerAudioProcessor? = null
    private var nativeProcessing = false
    private val converter = ToInt16PcmAudioProcessor()
    private var trimmer: TrimmingAudioProcessor? = null
    private var outputStreamOffsetUs = C.TIME_UNSET
    private var remainingDelayFrames = 0
    private var withheldFrames = 0L
    private var pendingTimeUs = 0L
    private var originalConfig: AudioSink.AudioSinkConfig? = null
    private var nextConfig: AudioSink.AudioSinkConfig? = null
    private var highResolution = false
    private var maySwitch = false
    private var converted = false
    @Volatile private var playbackParameters = PlaybackParameters.DEFAULT
    @Volatile private var skipSilence = false
    private var pendingInput: ByteBuffer? = null
    private var pendingOutput = AudioProcessor.EMPTY_BUFFER
    private var pendingInputStart = 0
    private var inputBytesPerSample = 0
    private var sinkListener: AudioSink.Listener? = null
    private var blockedEncodedInput: ByteBuffer? = null

    override fun setListener(listener: AudioSink.Listener) {
        sinkListener = listener
        super.setListener(listener)
    }

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW && needsDecodedOutput()) {
            return AudioSink.SINK_FORMAT_UNSUPPORTED
        }
        val originalSupport = super.getFormatSupport(format)
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW || !Util.isEncodingHighResolutionPcm(format.pcmEncoding)) {
            return originalSupport
        }
        if (!floatOutputEnabled) return originalSupport
        val requiresConversion = originalSupport == AudioSink.SINK_FORMAT_UNSUPPORTED ||
            requiresPcm16(canProcessInput(format) && canBypassDelegate(format))
        if (!requiresConversion) return originalSupport
        val pcm16 = format.buildUpon().setPcmEncoding(C.ENCODING_PCM_16BIT).build()
        return if (super.getFormatSupport(pcm16) == AudioSink.SINK_FORMAT_UNSUPPORTED) {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        } else {
            AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
        }
    }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
        if (needsDecodedOutput()) AudioOffloadSupport.DEFAULT_UNSUPPORTED else super.getFormatOffloadSupport(format)

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        // A non-flushing format change must not invalidate a partially accepted
        // delegate buffer or reset the processors that own its remaining bytes.
        if (pendingInput != null) {
            nextConfig = audioSinkConfig
            return
        }
        nextConfig = null
        originalConfig = audioSinkConfig
        processorChain?.upscaler?.applyRequestedSettings()
        val format = audioSinkConfig.format
        // Channel mapping must precede DSP. For already ordered PCM, run the EQ directly
        // on its native representation and keep it out of Media3's PCM16-only chain.
        inputEqualizer = processorChain?.equalizer?.takeIf {
            audioSinkConfig.outputChannelMapping == null && canProcessInput(format)
        }
        processorChain?.equalizerAtInput = inputEqualizer != null
        inputEqualizer?.apply {
            configure(AudioProcessor.AudioFormat(format))
            flush(AudioProcessor.StreamMetadata.DEFAULT)
        }
        highResolution = floatOutputEnabled && format.sampleMimeType == MimeTypes.AUDIO_RAW &&
            Util.isEncodingHighResolutionPcm(format.pcmEncoding)
        maySwitch = highResolution && super.getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED
        nativeProcessing = maySwitch && audioSinkConfig.outputChannelMapping == null &&
            canProcessInput(format) && canBypassDelegate(format)
        // Keep the padding upstream of precision changes. Media3 1.11.1 otherwise emits
        // the held tail when draining the final item without a subsequent configuration.
        withheldFrames = 0
        remainingDelayFrames = 0
        trimmer = if (format.sampleMimeType == MimeTypes.AUDIO_RAW &&
            (format.encoderDelay > 0 || format.encoderPadding > 0)
        ) {
            val pcm = AudioProcessor.AudioFormat(format)
            if (pcm.bytesPerFrame <= 0 || format.sampleRate <= 0 ||
                format.encoderDelay !in 0..Int.MAX_VALUE / pcm.bytesPerFrame ||
                // Unlike the start delay, the entire tail is allocated from metadata on flush.
                format.encoderPadding !in 0..DefaultLoadControl.DEFAULT_AUDIO_BUFFER_SIZE / pcm.bytesPerFrame
            ) throw AudioSink.ConfigurationException("Invalid PCM trim", format)
            remainingDelayFrames = format.encoderDelay
            if (format.encoderPadding == 0) null else TrimmingAudioProcessor().apply {
                setTrimFrameCount(0, format.encoderPadding)
                configure(pcm)
                flush(AudioProcessor.StreamMetadata.DEFAULT)
            }
        } else null
        pendingInput = null
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        blockedEncodedInput = null
        converted = highResolution && (!maySwitch || requiresPcm16(nativeProcessing))
        configureDelegate(audioSinkConfig, converted)
        if (nativeProcessing && !converted) processorChain?.upscaler?.reportBypass()
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        this.outputStreamOffsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
        super.setPlaybackParameters(playbackParameters)
    }

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        skipSilence = skipSilenceEnabled
        super.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    private fun canSubmitEncoded(buffer: ByteBuffer, format: Format): Boolean {
        val blocked = blockedEncodedInput
        check(blocked == null || blocked === buffer) { "Encoded input buffer changed before it was consumed" }
        if (needsDecodedOutput()) {
            // The renderer posts reselection to the playback looper. Retrying the
            // same access unit before that message runs is normal backpressure.
            if (blocked == null) {
                blockedEncodedInput = buffer
                sinkListener?.onAudioCapabilitiesChanged()
            } else if (sinkListener == null) {
                throw AudioSink.InitializationException(
                    "No renderer available to reselect encoded playback", AudioTrack.STATE_UNINITIALIZED,
                    format, true, null,
                )
            }
            return false
        }
        blockedEncodedInput = null
        return true
    }

    private fun preparePcmProcessing(config: AudioSink.AudioSinkConfig, presentationTimeUs: Long) {
        val rateChanged = config.format.sampleMimeType == MimeTypes.AUDIO_RAW &&
            processorChain?.upscaler?.applyRequestedSettings() == true
        if (rateChanged) {
            nativeProcessing = maySwitch && config.outputChannelMapping == null &&
                canProcessInput(config.format) && canBypassDelegate(config.format)
        }
        val nextConverted = highResolution && (!maySwitch || requiresPcm16(nativeProcessing))
        if (rateChanged || nextConverted != converted) {
            try {
                configureDelegate(config, nextConverted)
            } catch (failure: AudioSink.ConfigurationException) {
                throw AudioSink.InitializationException(
                    "Unable to switch PCM processing format", AudioTrack.STATE_UNINITIALIZED,
                    config.format, true, failure,
                )
            }
            converted = nextConverted
            if (nativeProcessing && !converted) processorChain?.upscaler?.reportBypass()
        }
        pendingTimeUs = if (withheldFrames == 0L) presentationTimeUs else
            presentationTimeUs - Util.sampleCountToDurationUs(withheldFrames, config.format.sampleRate)
    }

    // Only the stream origin contains encoder priming. Advance the source in place
    // so a delay-only stream can pass every remaining buffer directly to Media3.
    private fun skipEncoderDelay(buffer: ByteBuffer, format: Format, presentationTimeUs: Long) {
        if (withheldFrames == 0L && outputStreamOffsetUs != C.TIME_UNSET && presentationTimeUs > outputStreamOffsetUs) {
            remainingDelayFrames = 0
            return
        }
        val frameSize = Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)
        check(buffer.remaining() % frameSize == 0) { "PCM input is not frame aligned" }
        val skipped = minOf(remainingDelayFrames, buffer.remaining() / frameSize)
        buffer.position(buffer.position() + skipped * frameSize)
        remainingDelayFrames -= skipped
        withheldFrames += skipped
    }

    private fun applyPendingConfiguration() {
        val next = nextConfig ?: return
        try {
            configure(next)
        } catch (failure: AudioSink.ConfigurationException) {
            throw AudioSink.InitializationException(
                "Unable to apply pending audio format", AudioTrack.STATE_UNINITIALIZED,
                next.format, true, failure,
            )
        }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (pendingInput == null) {
            applyPendingConfiguration()
            val config = checkNotNull(originalConfig)
            if (config.format.sampleMimeType != MimeTypes.AUDIO_RAW && !canSubmitEncoded(buffer, config.format)) {
                return false
            }
            preparePcmProcessing(config, presentationTimeUs)
            if (remainingDelayFrames > 0) {
                skipEncoderDelay(buffer, config.format, presentationTimeUs)
                if (!buffer.hasRemaining()) return true
            }
            val trim = trimmer
            val equalizer = inputEqualizer?.takeUnless { it.isSettledForBypass }
            if (converted || trim != null || equalizer != null) {
                val bytesPerFrame = Util.getPcmFrameSize(config.format.pcmEncoding, config.format.channelCount)
                check(bytesPerFrame > 0 && buffer.remaining() % bytesPerFrame == 0) {
                    "PCM input is not frame aligned"
                }
                pendingInputStart = buffer.position()
                inputBytesPerSample = bytesPerFrame / config.format.channelCount
                try {
                    var pcm = buffer
                    if (trim != null) {
                        val frames = buffer.remaining() / bytesPerFrame
                        trim.queueInput(buffer)
                        pcm = trim.output
                        withheldFrames += frames - pcm.remaining() / bytesPerFrame
                    }
                    if (equalizer != null && pcm.hasRemaining()) {
                        equalizer.queueInput(pcm)
                        pcm = equalizer.output
                    }
                    pendingOutput = if (converted && pcm.hasRemaining()) {
                        converter.queueInput(pcm)
                        converter.output
                    } else pcm
                } finally {
                    buffer.position(pendingInputStart)
                }
                if (!pendingOutput.hasRemaining()) {
                    buffer.position(buffer.limit())
                    return true
                }
            }
            pendingInput = buffer
        } else {
            check(pendingInput === buffer) { "Audio input buffer changed before it was consumed" }
        }
        val output = if (pendingOutput === AudioProcessor.EMPTY_BUFFER) buffer else pendingOutput
        val complete = super.handleBuffer(output, pendingTimeUs, encodedAccessUnitCount)
        if (trimmer != null) {
            // A trimmed block may contain bytes held from a previous input. Commit the
            // source only once its corresponding output has been fully accepted.
            if (complete) buffer.position(buffer.limit())
        } else if (converted) {
            val consumed = if (complete) buffer.limit() - pendingInputStart else
                (output.position() / 2) * inputBytesPerSample
            buffer.position(pendingInputStart + consumed)
        } else if (output !== buffer) {
            buffer.position(if (complete) buffer.limit() else pendingInputStart + output.position())
        }
        if (complete) {
            pendingInput = null
            pendingOutput = AudioProcessor.EMPTY_BUFFER
        }
        return complete
    }

    override fun flush() {
        inputEqualizer?.flush(AudioProcessor.StreamMetadata.DEFAULT)
        trimmer?.flush(AudioProcessor.StreamMetadata.DEFAULT)
        remainingDelayFrames = originalConfig?.format?.takeIf { it.sampleMimeType == MimeTypes.AUDIO_RAW }?.encoderDelay ?: 0
        withheldFrames = 0
        pendingInput = null
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        blockedEncodedInput = null
        if (converted) converter.flush(AudioProcessor.StreamMetadata.DEFAULT)
        super.flush()
    }

    override fun reset() {
        inputEqualizer?.reset()
        inputEqualizer = null
        trimmer = null
        remainingDelayFrames = 0
        outputStreamOffsetUs = C.TIME_UNSET
        withheldFrames = 0
        pendingInput = null
        pendingOutput = AudioProcessor.EMPTY_BUFFER
        originalConfig = null
        nextConfig = null
        highResolution = false
        maySwitch = false
        converted = false
        blockedEncodedInput = null
        converter.reset()
        super.reset()
    }

    private fun canProcessInput(format: Format): Boolean =
        format.sampleMimeType == MimeTypes.AUDIO_RAW && when (format.pcmEncoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> true
            else -> false
        }

    private fun canBypassDelegate(format: Format): Boolean {
        val chain = processorChain ?: return false
        if (!chain.hasDelegatedProcessors) return true
        val upscaler = chain.upscaler ?: return false
        return upscaler.selectOutput(AudioProcessor.AudioFormat(format)) == AudioProcessor.AudioFormat.NOT_SET
    }

    private fun requiresPcm16(nativeProcessing: Boolean): Boolean =
        playbackParameters != PlaybackParameters.DEFAULT || skipSilence ||
            (!nativeProcessing && (processingRequired() || !processorsSettled()))

    private fun needsDecodedOutput(): Boolean = requiresPcm16(false) || encodedProcessingRequired()

    @Suppress("DEPRECATION")
    private fun configureDelegate(config: AudioSink.AudioSinkConfig, convert: Boolean) {
        val format = config.format
        if (!convert && (format.sampleMimeType != MimeTypes.AUDIO_RAW ||
                (format.encoderDelay == 0 && format.encoderPadding == 0))
        ) {
            super.configure(config)
            return
        }
        val output = format.buildUpon().setEncoderDelay(0).setEncoderPadding(0)
        if (convert) {
            converter.configure(AudioProcessor.AudioFormat(format))
            converter.flush(AudioProcessor.StreamMetadata.DEFAULT)
            output.setPcmEncoding(C.ENCODING_PCM_16BIT)
        }
        val mapped = AudioSink.AudioSinkConfig.Builder(output.build())
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
            .setOutputChannelMapping(config.outputChannelMapping)
            .setTimeline(config.timeline)
            .setMediaPeriodId(config.mediaPeriodId)
            .build()
        super.configure(mapped)
    }
}
