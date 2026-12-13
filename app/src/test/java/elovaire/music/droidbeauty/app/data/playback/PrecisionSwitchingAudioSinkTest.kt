package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class PrecisionSwitchingAudioSinkTest {
    private class Target {
        val configs = mutableListOf<AudioSink.AudioSinkConfig>()
        val bytes = ByteArrayOutputStream()
        var lastBuffer: ByteBuffer? = null
        var shortWrite = false
        var writeLimit = Int.MAX_VALUE
        var floatSupported = true
        var pcm16Supported = true
        var failConfiguration = false
        val sink: AudioSink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
            when (method.name) {
                "configure" -> {
                    val config = args!![0] as AudioSink.AudioSinkConfig
                    if (failConfiguration) throw AudioSink.ConfigurationException("injected failure", config.format)
                    configs += config
                    null
                }
                "getFormatSupport" -> {
                    val format = args!![0] as Format
                    if ((format.pcmEncoding == C.ENCODING_PCM_16BIT && pcm16Supported) ||
                        (format.pcmEncoding != C.ENCODING_PCM_16BIT && floatSupported)
                    ) {
                        AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                    } else AudioSink.SINK_FORMAT_UNSUPPORTED
                }
                "getFormatOffloadSupport" -> AudioOffloadSupport.Builder().setIsFormatSupported(true).build()
                "handleBuffer" -> {
                    val input = args!![0] as ByteBuffer
                    lastBuffer = input
                    val available = if (shortWrite) input.remaining() / 2 else input.remaining()
                    val count = minOf(available, writeLimit)
                    val data = ByteArray(count)
                    input.get(data)
                    bytes.write(data)
                    !input.hasRemaining()
                }
                "toString" -> "test sink"
                else -> null
            }
        } as AudioSink
    }

    @Test fun selectionAndInputOwnershipFollowLiveEffectChanges() {
        val target = Target()
        var active = false
        var settled = true
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { settled })
        sink.configure(config())
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertArrayEquals(byteArrayOf(1,2,3,4,5,6), target.bytes.toByteArray())
        active = true
        target.shortWrite = true
        val buffer = pcm()
        assertFalse(sink.handleBuffer(buffer, 1000, 1))
        assertEquals(3, buffer.position())
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
        active = false
        settled = false
        target.shortWrite = false
        assertTrue(sink.handleBuffer(buffer, 1000, 1))
        assertEquals(buffer.limit(), buffer.position())
        assertEquals(2, target.configs.size)
        assertTrue(sink.handleBuffer(pcm(), 2000, 1))
        assertEquals(2, target.configs.size)
        settled = true
        assertTrue(sink.handleBuffer(pcm(), 3000, 1))
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
    }

    @Test fun excessivePaddingIsRejectedBeforeAllocatingTheTailAndTheNextTrackCanPlay() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        val frameBytes = 2 * 3 // Stereo PCM24
        val padding = DefaultLoadControl.DEFAULT_AUDIO_BUFFER_SIZE / frameBytes + 1
        assertThrows(AudioSink.ConfigurationException::class.java) {
            sink.configure(config(padding = padding))
        }
        assertTrue(target.configs.isEmpty())
        sink.configure(config())
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertEquals(frameBytes, target.bytes.size())
    }

    @Test fun encoderTrimSurvivesPrecisionSwitchesAndPartialWrites() {
        val target = Target()
        var active = false
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        sink.configure(config(1, 1))
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
        assertEquals(0, target.configs.last().format.encoderDelay)
        assertEquals(0, target.configs.last().format.encoderPadding)
        fun frame(value: Int) = pcm().apply { put(1, value.toByte()) }
        assertTrue(sink.handleBuffer(frame(10), 0, 1))
        assertTrue(sink.handleBuffer(frame(20), 21, 1))
        assertEquals(0, target.bytes.size())
        active = true
        target.writeLimit = 2
        val pending = frame(30)
        assertFalse(sink.handleBuffer(pending, 42, 1))
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
        active = false
        assertTrue(sink.handleBuffer(pending, 42, 1))
        assertEquals(pending.limit(), pending.position())
        target.writeLimit = Int.MAX_VALUE
        assertTrue(sink.handleBuffer(frame(40), 63, 1))
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
        sink.playToEndOfStream()
        assertArrayEquals(byteArrayOf(20, 3, 5, 6, 1, 30, 3, 4, 5, 6), target.bytes.toByteArray())
    }

    @Test fun initialMidItemSeekSkipsNoMusicAndStillTrimsPadding() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        sink.setOutputStreamOffsetUs(5_000_000L)
        sink.configure(config(delay = 2, padding = 1))
        assertTrue(sink.handleBuffer(pcm(), 5_500_000L, 1))
        assertTrue(sink.handleBuffer(pcm().apply { put(0, 9) }, 5_500_021L, 1))
        sink.playToEndOfStream()
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), target.bytes.toByteArray())
    }

    @Test fun delayOnlyDoesNotCopyTheRestOfTheTrack() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        sink.configure(config(delay = 1))
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        val music = pcm()
        target.writeLimit = 3
        assertFalse(sink.handleBuffer(music, 21, 1))
        assertTrue(target.lastBuffer === music)
        assertEquals(3, music.position())
        assertTrue(sink.handleBuffer(music, 21, 1))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), target.bytes.toByteArray())
    }

    @Test fun seekReappliesEncoderDelayOnlyAtTheStreamStart() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        val offset = 5_000_000L
        sink.setOutputStreamOffsetUs(offset)
        sink.configure(config(delay = 1))
        assertTrue(sink.handleBuffer(pcm(), offset, 1))
        assertTrue(sink.handleBuffer(pcm(), offset + 21, 1))
        assertEquals(6, target.bytes.size())
        sink.flush()
        assertTrue(sink.handleBuffer(pcm(), offset + 500_000, 1))
        assertEquals(12, target.bytes.size())
        sink.flush()
        assertTrue(sink.handleBuffer(pcm(), offset, 1))
        assertEquals(12, target.bytes.size())
        assertTrue(sink.handleBuffer(pcm(), offset + 21, 1))
        assertEquals(18, target.bytes.size())
    }

    @Test fun partialWritesAdvanceOnlyCompleteConvertedSamplesFromTheInitialPosition() {
        val target = Target().apply { writeLimit = 1 }
        val sink = PrecisionSwitchingAudioSink(target.sink, { true }, { true })
        sink.configure(config())
        val input = ByteBuffer.allocateDirect(10).order(ByteOrder.LITTLE_ENDIAN)
        input.put(byteArrayOf(99, 98, 1, 2, 3, 4, 5, 6, 97, 96)).position(2).limit(8)
        assertFalse(sink.handleBuffer(input, 0, 1))
        assertEquals(2, input.position())
        assertFalse(sink.handleBuffer(input, 0, 1))
        assertEquals(5, input.position())
        assertFalse(sink.handleBuffer(input, 0, 1))
        assertEquals(5, input.position())
        assertTrue(sink.handleBuffer(input, 0, 1))
        assertEquals(8, input.position())
        assertArrayEquals(byteArrayOf(2, 3, 5, 6), target.bytes.toByteArray())
    }

    @Test fun speedRequiresProcessing() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        sink.configure(config())
        sink.setPlaybackParameters(PlaybackParameters(1.5f))
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
    }

    @Test fun speedChangeWaitsForTheCurrentFloatBufferToDrain() {
        val target = Target().apply { shortWrite = true }
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        sink.configure(config())
        val input = pcm()
        assertFalse(sink.handleBuffer(input, 0, 1))
        assertEquals(3, input.position())
        sink.setPlaybackParameters(PlaybackParameters(1.5f))
        target.shortWrite = false
        assertTrue(sink.handleBuffer(input, 0, 1))
        assertEquals(1, target.configs.size)
        assertTrue(sink.handleBuffer(pcm(), 1000, 1))
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 2, 3, 5, 6), target.bytes.toByteArray())
    }

    @Test fun silenceSkippingRequiresTheProcessingChain() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        sink.configure(config())
        sink.setSkipSilenceEnabled(true)
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
    }

    @Test fun unsupportedFloatUsesPcm16() {
        val target = Target().apply { floatSupported = false }
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, sink.getFormatSupport(config().format))
        assertTrue(sink.supportsFormat(config().format))
        sink.configure(config())
        assertEquals(C.ENCODING_PCM_16BIT, target.configs.last().format.pcmEncoding)
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertArrayEquals(byteArrayOf(2, 3, 5, 6), target.bytes.toByteArray())
    }

    @Test fun activeProcessingReportsFloatAsTranscoded() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { true }, { true })
        val format = config().format.buildUpon().setPcmEncoding(C.ENCODING_PCM_FLOAT).build()
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, sink.getFormatSupport(format))
    }

    @Test fun requestedProcessingDoesNotAdvertiseEncodedBypassOrOffload() {
        val target = Target()
        var active = false
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        assertTrue(sink.supportsFormat(encoded))
        assertTrue(sink.getFormatOffloadSupport(encoded).isFormatSupported)
        active = true
        assertFalse(sink.supportsFormat(encoded))
        assertFalse(sink.getFormatOffloadSupport(encoded).isFormatSupported)
        active = false
        sink.setPlaybackParameters(PlaybackParameters(1.5f))
        assertFalse(sink.supportsFormat(encoded))
        assertFalse(sink.getFormatOffloadSupport(encoded).isFormatSupported)
    }

    @Test fun encodedOnlyGainRequirementDoesNotForcePcm16ForRawAudio() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true }, { true })
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        assertFalse(sink.supportsFormat(encoded))
        assertFalse(sink.getFormatOffloadSupport(encoded).isFormatSupported)
        sink.configure(config())
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
    }

    @Test fun regularOutputStillRejectsEncodedBypassWhenProcessingIsRequested() {
        val target = Target()
        val sink = PrecisionSwitchingAudioSink(target.sink, { true }, { true }, floatOutputEnabled = false)
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        assertFalse(sink.supportsFormat(encoded))
        sink.configure(config())
        assertEquals(C.ENCODING_PCM_24BIT, target.configs.last().format.pcmEncoding)
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), target.bytes.toByteArray())
    }

    @Test fun enablingProcessingOnAnEncodedStreamRequestsReselectionOnce() {
        val target = Target()
        var active = false
        var changes = 0
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        sink.setListener(object : AudioSink.Listener {
            override fun onPositionDiscontinuity() = Unit
            override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) = Unit
            override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = Unit
            override fun onAudioCapabilitiesChanged() { changes++ }
        })
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        sink.configure(AudioSink.AudioSinkConfig.Builder(encoded).build())
        assertTrue(sink.handleBuffer(pcm(), 0, 1))
        assertEquals(0, changes)
        active = true
        val pending = pcm()
        assertFalse(sink.handleBuffer(pending, 1000, 1))
        assertEquals(0, pending.position())
        repeat(3) {
            assertFalse(sink.handleBuffer(pending, 1000, 1))
            assertEquals(0, pending.position())
        }
        assertEquals(1, changes)
        active = false
        assertTrue(sink.handleBuffer(pending, 1000, 1))
        active = true
        assertFalse(sink.handleBuffer(pcm(), 2000, 1))
        assertEquals(2, changes)
    }

    @Test fun encodedReselectionFailureDoesNotSilentlyBypassProcessing() {
        val target = Target()
        var active = false
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        sink.configure(AudioSink.AudioSinkConfig.Builder(encoded).build())
        active = true
        val pending = pcm()
        assertFalse(sink.handleBuffer(pending, 0, 1))
        val failure = assertThrows(AudioSink.InitializationException::class.java) {
            sink.handleBuffer(pending, 0, 1)
        }
        assertTrue(failure.isRecoverable)
        assertEquals(0, pending.position())
        assertEquals(0, target.bytes.size())
    }

    @Test fun flushDiscardsABlockedEncodedBuffer() {
        val target = Target()
        var active = true
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        val encoded = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).build()
        sink.configure(AudioSink.AudioSinkConfig.Builder(encoded).build())
        assertFalse(sink.handleBuffer(pcm(), 0, 1))
        sink.flush()
        active = false
        val replacement = pcm()
        assertTrue(sink.handleBuffer(replacement, 1000, 1))
        assertEquals(replacement.limit(), replacement.position())
    }

    @Test fun unsupportedPcm16IsNotReportedAsAValidFallback() {
        val target = Target().apply { floatSupported = false; pcm16Supported = false }
        val sink = PrecisionSwitchingAudioSink(target.sink, { false }, { true })
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(config().format))
        assertFalse(sink.supportsFormat(config().format))
    }

    @Test fun configurationFailureDuringASwitchIsReportedToThePlayer() {
        val target = Target()
        var active = false
        val sink = PrecisionSwitchingAudioSink(target.sink, { active }, { true })
        sink.configure(config())
        active = true
        target.failConfiguration = true
        val failure = assertThrows(AudioSink.InitializationException::class.java) {
            sink.handleBuffer(pcm(), 0, 1)
        }
        assertTrue(failure.isRecoverable)
        assertTrue(failure.cause is AudioSink.ConfigurationException)
        assertEquals(C.ENCODING_PCM_24BIT, failure.format.pcmEncoding)
    }
}

@UnstableApi
private fun config(delay: Int = 0, padding: Int = 0): AudioSink.AudioSinkConfig {
    val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setSampleRate(48_000).setChannelCount(2).setPcmEncoding(C.ENCODING_PCM_24BIT)
        .setEncoderDelay(delay).setEncoderPadding(padding).build()
    return AudioSink.AudioSinkConfig.Builder(format).build()
}

private fun pcm(): ByteBuffer = ByteBuffer.allocateDirect(6).order(ByteOrder.LITTLE_ENDIAN).apply {
    put(byteArrayOf(1, 2, 3, 4, 5, 6)).flip()
}
